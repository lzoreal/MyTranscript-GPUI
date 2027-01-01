//! QuickJS 插件运行时。
//!
//! 每个 [`PluginRuntime`] 持有独立的 QuickJS `Runtime` / `Context`，并且：
//! - 只接受包内单文件 ES Module 入口；
//! - 通过宿主虚拟模块 `mytranscript` 暴露 `http` / `storage` / `credentials` /
//!   `events` / `sources` / `commands` / `ui`；
//! - 所有宿主能力调用都回到 [`HostBridge`]；
//! - 通过堆上限、栈上限与中断处理器限制单次调用。

use std::cell::{Cell, RefCell};
use std::rc::Rc;
use std::sync::Arc;
use std::time::Instant;

use rquickjs::loader::{ImportAttributes, Loader, Resolver};
use rquickjs::{Context, Ctx, Exception, Function, Module, Object, Runtime, Value};
use serde_json::{Value as JsonValue, json};

use mt_plugin_protocol::RpcError;
use mt_plugin_protocol::host_methods::{
    CREDENTIALS_DELETE, CREDENTIALS_GET, CREDENTIALS_SET, EVENTS_SUBSCRIBE, HTTP_REQUEST,
    STORAGE_GET, STORAGE_REMOVE, STORAGE_SET,
};

use crate::error::RuntimeError;
use crate::host::{HostBridge, HostCallContext};
use crate::limits::RuntimeLimits;

/// 入口脚本体积上限（P0 的包内单文件入口）。
const MAX_ENTRY_SOURCE_BYTES: usize = 4 * 1024 * 1024;
const VIRTUAL_MODULE_NAME: &str = "mytranscript";

const BOOTSTRAP_JS: &str = r#"
(() => {
  "use strict";
  const state = {
    plugin: null,
    sources: null,
    commands: new Map(),
    triggers: new Map(),
    ui: null,
    providers: new Map(),
  };
  globalThis.__myt_state = state;

  function hostCall(method, params) {
    const raw = globalThis.__myt_host_call(method, JSON.stringify(params === undefined ? {} : params));
    const env = JSON.parse(raw);
    if (!env.ok) {
      const code = env.error && env.error.code ? env.error.code : "host_error";
      const message = env.error && env.error.message ? env.error.message : "host call failed";
      const err = new Error("[" + code + "] " + message);
      err.code = code;
      throw err;
    }
    return env.value;
  }
  globalThis.__myt_host = hostCall;

  const http = {
    request(request) {
      return hostCall("http.request", request || {});
    },
    get(url, options) {
      return hostCall("http.request", Object.assign({ method: "GET", url }, options || {}));
    },
    post(url, body, options) {
      return hostCall("http.request", Object.assign({ method: "POST", url, body }, options || {}));
    },
  };

  const storage = {
    get(key) {
      return hostCall("storage.get", { key });
    },
    set(key, value) {
      return hostCall("storage.set", { key, value });
    },
    remove(key) {
      return hostCall("storage.remove", { key });
    },
    getSchemaVersion() {
      return hostCall("storage.schema.get", {});
    },
    setSchemaVersion(version) {
      if (!Number.isInteger(version) || version < 0) {
        throw new TypeError("storage schema version must be a non-negative integer");
      }
      return hostCall("storage.schema.set", { version });
    },
    async migrate(targetVersion, steps) {
      if (!Number.isInteger(targetVersion) || targetVersion < 0) {
        throw new TypeError("storage targetVersion must be a non-negative integer");
      }
      let current = await storage.getSchemaVersion();
      if (current > targetVersion) {
        throw new Error("storage schema is newer than plugin expects: " + current + " > " + targetVersion);
      }
      const table = steps || {};
      for (let next = current + 1; next <= targetVersion; next++) {
        const step = table[next] !== undefined ? table[next] : table[String(next)];
        if (typeof step !== "function") {
          throw new Error("missing storage migration step to version " + next);
        }
        await step(storage, current);
        await storage.setSchemaVersion(next);
        current = next;
      }
      return current;
    },
  };

  const credentials = {
    get(key) {
      return hostCall("credentials.get", { key });
    },
    set(key, value) {
      return hostCall("credentials.set", { key, value });
    },
    delete(key) {
      return hostCall("credentials.delete", { key });
    },
  };

  const events = {
    subscribe(topic) {
      return hostCall("events.subscribe", { topic });
    },
  };

  const log = {
    write(level, message) {
      const text = typeof message === "string" ? message : String(message);
      return hostCall("log.write", { level: String(level || "info"), message: text });
    },
    debug(message) { return log.write("debug", message); },
    info(message) { return log.write("info", message); },
    warn(message) { return log.write("warn", message); },
    error(message) { return log.write("error", message); },
  };
  globalThis.console = {
    log(...args) { return log.info(args.map(String).join(" ")); },
    info(...args) { return log.info(args.map(String).join(" ")); },
    warn(...args) { return log.warn(args.map(String).join(" ")); },
    error(...args) { return log.error(args.map(String).join(" ")); },
    debug(...args) { return log.debug(args.map(String).join(" ")); },
  };

  const library = {
    list(params) { return hostCall("library.list", params || {}); },
    get(id) { return hostCall("library.get", { id }); },
    update(id, patch) { return hostCall("library.update", { id, patch: patch === undefined ? {} : patch }); },
  };
  const transcript = {
    get(episodeId) { return hostCall("transcript.get", { episodeId }); },
    set(episodeId, data) { return hostCall("transcript.set", { episodeId, data }); },
  };
  const player = {
    getState() { return hostCall("player.getState", {}); },
    control(action, value) { return hostCall("player.control", { action, value }); },
  };
  const settings = {
    get(key) { return hostCall("settings.get", { key }); },
    set(key, value) { return hostCall("settings.set", { key, value }); },
  };
  const notes = {
    list(episodeId) { return hostCall("notes.list", episodeId === undefined ? {} : { episodeId }); },
    get(id) { return hostCall("notes.get", { id }); },
  };

  const api = {
    http,
    storage,
    credentials,
    events,
    log,
    library,
    transcript,
    player,
    settings,
    notes,
    sources: {
      register(impl) {
        if (!impl || typeof impl !== "object") {
          throw new TypeError("sources.register expects a source implementation object");
        }
        state.sources = impl;
      },
    },
    commands: {
      register(command) {
        if (!command || typeof command.id !== "string" || !command.id) {
          throw new TypeError("commands.register expects a command with a non-empty id");
        }
        if (typeof command.handler !== "function") {
          throw new TypeError("commands.register expects command.handler to be a function");
        }
        state.commands.set(command.id, command);
      },
    },
    triggers: {
      register(trigger) {
        if (!trigger || typeof trigger.id !== "string" || !trigger.id) {
          throw new TypeError("triggers.register expects a trigger with a non-empty id");
        }
        if (typeof trigger.handler !== "function") {
          throw new TypeError("triggers.register expects trigger.handler to be a function");
        }
        state.triggers.set(trigger.id, trigger);
      },
    },
    ui: {
      register(view) {
        state.ui = view;
      },
    },
    providers: {
      register(role, impl) {
        if (typeof role !== "string" || !role) {
          throw new TypeError("providers.register expects a non-empty role");
        }
        if (!impl || typeof impl !== "object") {
          throw new TypeError("providers.register expects an implementation object");
        }
        state.providers.set(role, impl);
      },
    },
  };
  globalThis.__myt_api = api;

  // ---- 浏览器/Node 常用定时器与编码全局对象（真实 LX 源脚本依赖）----
  (function () {
    const timers = new Map();
    let seq = 0;
    let pumping = false;
    function ensurePump() {
      if (pumping) return;
      pumping = true;
      Promise.resolve().then(async function tick() {
        const now = Date.now();
        for (const [id, timer] of Array.from(timers.entries())) {
          if (!timer.active || timer.due > now) continue;
          if (timer.interval) timer.due = now + timer.interval; else { timer.active = false; timers.delete(id); }
          try { timer.fn.apply(null, timer.args); } catch (_) { /* 定时回调异常不影响调用方 */ }
        }
        await Promise.resolve();
        const alive = Array.from(timers.values()).some((t) => t.active);
        if (alive) { Promise.resolve().then(tick); } else { pumping = false; }
      });
    }
    function addTimer(fn, delay, args, interval) {
      const id = ++seq;
      const ms = Math.max(0, Math.min(60000, Number(delay) || 0));
      const callback = typeof fn === "function" ? fn : function () { (0, eval)(String(fn)); };
      timers.set(id, { fn: callback, args: args || [], due: Date.now() + ms, interval: interval ? Math.max(1, ms) : 0, active: true });
      ensurePump();
      return id;
    }
    globalThis.setTimeout = function (fn, delay) { return addTimer(fn, delay, Array.prototype.slice.call(arguments, 2), false); };
    globalThis.setInterval = function (fn, delay) { return addTimer(fn, delay, Array.prototype.slice.call(arguments, 2), true); };
    globalThis.clearTimeout = globalThis.clearInterval = function (id) { const t = timers.get(Number(id)); if (t) { t.active = false; timers.delete(Number(id)); } };
    globalThis.queueMicrotask = function (fn) { Promise.resolve().then(fn); };
    if (typeof globalThis.TextEncoder === "undefined") {
      globalThis.TextEncoder = function () {};
      globalThis.TextEncoder.prototype.encode = function (text) { return lxUtf8Encode(String(text)); };
    }
    if (typeof globalThis.TextDecoder === "undefined") {
      globalThis.TextDecoder = function () {};
      globalThis.TextDecoder.prototype.decode = function (bytes) { return lxUtf8Decode(bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes || [])); };
    }
    globalThis.btoa = function (text) { return lxBase64Encode(lxUtf8Encode(String(text))); };
    globalThis.atob = function (text) { return lxUtf8Decode(lxBase64Decode(String(text))); };
    globalThis.URLSearchParams = function (init) {
      const pairs = [];
      if (typeof init === "string") {
        String(init).replace(/^\?/, "").split("&").forEach(function (part) {
          if (!part) return;
          const i = part.indexOf("=");
          const k = i >= 0 ? part.slice(0, i) : part;
          const v = i >= 0 ? part.slice(i + 1) : "";
          try { pairs.push([decodeURIComponent(k.replace(/\+/g, " ")), decodeURIComponent(v.replace(/\+/g, " "))]); } catch (_) { pairs.push([k, v]); }
        });
      } else if (init && typeof init === "object") {
        Object.keys(init).forEach(function (k) { pairs.push([String(k), String(init[k])]); });
      }
      this.get = function (key) { const p = pairs.find(function (x) { return x[0] === String(key); }); return p ? p[1] : null; };
      this.set = function (key, value) { const p = pairs.find(function (x) { return x[0] === String(key); }); if (p) p[1] = String(value); else pairs.push([String(key), String(value)]); };
      this.append = function (key, value) { pairs.push([String(key), String(value)]); };
      this.has = function (key) { return pairs.some(function (x) { return x[0] === String(key); }); };
      this.delete = function (key) { for (let i = pairs.length - 1; i >= 0; i--) if (pairs[i][0] === String(key)) pairs.splice(i, 1); };
      this.toString = function () { return pairs.map(function (x) { return encodeURIComponent(x[0]) + "=" + encodeURIComponent(x[1]); }).join("&"); };
    };
  })();

  // ---- LX Music 自定义源兼容层（globalThis.lx）----
  const lxState = {
    handlers: [],
    requestPending: null,
    ready: false,
    declaredSources: [],
  };
  const LX_SOURCES = ["kw", "kg", "tx", "wy", "mg"];
  const LX_ACTIONS = ["musicUrl", "search", "lyric", "pic"];
  const LX_QUALITIES = ["128k", "320k", "flac", "flac24bit", "hires", "atmos", "wav"];

  function lxUtf8Encode(text) {
    const out = [];
    for (let i = 0; i < text.length; i++) {
      let code = text.charCodeAt(i);
      if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
        const next = text.charCodeAt(++i);
        code = 0x10000 + ((code - 0xd800) << 10) + (next - 0xdc00);
      }
      if (code < 0x80) out.push(code);
      else if (code < 0x800) out.push(0xc0 | (code >> 6), 0x80 | (code & 63));
      else if (code < 0x10000) out.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 63), 0x80 | (code & 63));
      else out.push(0xf0 | (code >> 18), 0x80 | ((code >> 12) & 63), 0x80 | ((code >> 6) & 63), 0x80 | (code & 63));
    }
    return new Uint8Array(out);
  }
  function lxUtf8Decode(bytes) {
    let text = "";
    for (let i = 0; i < bytes.length;) {
      const b = bytes[i++];
      if (b < 0x80) text += String.fromCharCode(b);
      else if (b < 0xe0) text += String.fromCharCode(((b & 31) << 6) | (bytes[i++] & 63));
      else if (b < 0xf0) text += String.fromCharCode(((b & 15) << 12) | ((bytes[i++] & 63) << 6) | (bytes[i++] & 63));
      else {
        const cp = ((b & 7) << 18) | ((bytes[i++] & 63) << 12) | ((bytes[i++] & 63) << 6) | (bytes[i++] & 63);
        const u = cp - 0x10000;
        text += String.fromCharCode(0xd800 + (u >> 10), 0xdc00 + (u & 1023));
      }
    }
    return text;
  }
  const LX_B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  function lxBase64Encode(bytes) {
    let out = "";
    for (let i = 0; i < bytes.length; i += 3) {
      const b0 = bytes[i], b1 = i + 1 < bytes.length ? bytes[i + 1] : 0, b2 = i + 2 < bytes.length ? bytes[i + 2] : 0;
      out += LX_B64[b0 >> 2];
      out += LX_B64[((b0 & 3) << 4) | (b1 >> 4)];
      out += i + 1 < bytes.length ? LX_B64[((b1 & 15) << 2) | (b2 >> 6)] : "=";
      out += i + 2 < bytes.length ? LX_B64[b2 & 63] : "=";
    }
    return out;
  }
  function lxBase64Decode(text) {
    const clean = String(text).replace(/[^A-Za-z0-9+/=]/g, "");
    const out = [];
    for (let i = 0; i < clean.length; i += 4) {
      const c0 = LX_B64.indexOf(clean[i]), c1 = LX_B64.indexOf(clean[i + 1]);
      const c2 = clean[i + 2] === "=" ? -1 : LX_B64.indexOf(clean[i + 2]);
      const c3 = clean[i + 3] === "=" ? -1 : LX_B64.indexOf(clean[i + 3]);
      if (c0 < 0 || c1 < 0) break;
      out.push((c0 << 2) | (c1 >> 4));
      if (c2 >= 0) out.push(((c1 & 15) << 4) | (c2 >> 2));
      if (c2 >= 0 && c3 >= 0) out.push(((c2 & 3) << 6) | c3);
    }
    return new Uint8Array(out);
  }
  function lxToBytes(data, encoding) {
    if (data instanceof Uint8Array) return data;
    if (data instanceof ArrayBuffer) return new Uint8Array(data);
    if (Array.isArray(data)) return new Uint8Array(data);
    const text = data === undefined || data === null ? "" : String(data);
    const enc = String(encoding || "utf8").toLowerCase();
    if (enc === "hex") {
      const out = [];
      for (let i = 0; i + 1 < text.length; i += 2) out.push(parseInt(text.slice(i, i + 2), 16));
      return new Uint8Array(out);
    }
    if (enc === "base64") return lxBase64Decode(text);
    return lxUtf8Encode(text);
  }
  function lxFromBytes(bytes, encoding) {
    const enc = String(encoding || "utf8").toLowerCase();
    if (enc === "hex") {
      let out = "";
      for (let i = 0; i < bytes.length; i++) out += (bytes[i] < 16 ? "0" : "") + bytes[i].toString(16);
      return out;
    }
    if (enc === "base64") return lxBase64Encode(bytes);
    return lxUtf8Decode(bytes);
  }
  function lxMd5(input) {
    const bytes = lxToBytes(input);
    const len = bytes.length;
    const padded = ((len + 9 + 63) & ~63);
    const data = new Uint8Array(padded);
    data.set(bytes);
    data[len] = 0x80;
    const bitLen = len * 8;
    data[padded - 8] = bitLen & 255;
    data[padded - 7] = (bitLen >>> 8) & 255;
    data[padded - 6] = (bitLen >>> 16) & 255;
    data[padded - 5] = (bitLen >>> 24) & 255;
    const high = Math.floor(bitLen / 0x100000000);
    data[padded - 4] = high & 255;
    const S = [7,12,17,22,7,12,17,22,7,12,17,22,7,12,17,22,5,9,14,20,5,9,14,20,5,9,14,20,5,9,14,20,4,11,16,23,4,11,16,23,4,11,16,23,4,11,16,23,6,10,15,21,6,10,15,21,6,10,15,21,6,10,15,21];
    const K = new Array(64);
    for (let i = 0; i < 64; i++) K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296) | 0;
    let a0 = 0x67452301, b0 = 0xefcdab89 | 0, c0 = 0x98badcfe | 0, d0 = 0x10325476;
    for (let off = 0; off < padded; off += 64) {
      const M = new Array(16);
      for (let j = 0; j < 16; j++) M[j] = data[off + j * 4] | (data[off + j * 4 + 1] << 8) | (data[off + j * 4 + 2] << 16) | (data[off + j * 4 + 3] << 24);
      let A = a0, B = b0, C = c0, D = d0;
      for (let i = 0; i < 64; i++) {
        let F, g;
        if (i < 16) { F = (B & C) | (~B & D); g = i; }
        else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16; }
        else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
        else { F = C ^ (B | ~D); g = (7 * i) % 16; }
        F = (F + A + K[i] + M[g]) | 0;
        A = D; D = C; C = B;
        B = (B + ((F << S[i]) | (F >>> (32 - S[i])))) | 0;
      }
      a0 = (a0 + A) | 0; b0 = (b0 + B) | 0; c0 = (c0 + C) | 0; d0 = (d0 + D) | 0;
    }
    let out = "";
    for (const word of [a0, b0, c0, d0]) {
      for (let i = 0; i < 4; i++) {
        const b = (word >>> (i * 8)) & 255;
        out += (b < 16 ? "0" : "") + b.toString(16);
      }
    }
    return out;
  }

  const lx = globalThis.lx && typeof globalThis.lx === "object" ? globalThis.lx : {};
  lx.EVENT_NAMES = { request: "request", inited: "inited", updateAlert: "updateAlert" };
  lx.version = lx.version || "2.0.0";
  lx.env = lx.env || "desktop";
  lx.currentScriptInfo = lx.currentScriptInfo || { name: "MyTranscript LX Plugin", version: "1.0.0" };
  lx.on = function (event, handler) {
    if (event === "request" && typeof handler === "function") lxState.handlers.push(handler);
  };
  lx.send = function (event, data) {
    if (event === "inited") {
      lxState.ready = !data || data.status !== false;
      if (data && data.sources && typeof data.sources === "object") {
        lxState.declaredSources = Object.keys(data.sources);
      }
      return;
    }
    if (event === "request") {
      const pending = lxState.requestPending;
      if (!pending || pending.resolved) return;
      if (data && typeof data === "object" && data.action && data.action !== pending.action) return;
      pending.resolve(data && typeof data === "object" && data.data !== undefined ? data.data : data);
    }
  };
  lx.request = function (url, options, callback) {
    const opts = options || {};
    const safeUrl = String(url).replace(/^http:\/\//i, "https://");
    const params = { method: String(opts.method || "GET").toUpperCase(), url: safeUrl };
    if (opts.headers && typeof opts.headers === "object") params.headers = opts.headers;
    if (opts.body !== undefined) params.body = typeof opts.body === "string" ? opts.body : JSON.stringify(opts.body);
    if (opts.timeout) params.timeoutMs = opts.timeout;
    const promise = Promise.resolve().then(() => {
      const resp = hostCall("http.request", params);
      const result = {
        statusCode: resp.status,
        status: resp.status,
        headers: resp.headers || {},
        body: resp.body || "",
        url: resp.url || safeUrl,
      };
      if (typeof callback === "function") callback(null, result, result.body);
      return result;
    }).catch((err) => {
      if (typeof callback === "function") { callback(err); return undefined; }
      throw err;
    });
    return promise;
  };
  function lxAesGfMul(a, b) {
    let p = 0;
    for (let i = 0; i < 8; i++) {
      if (b & 1) p ^= a;
      const hi = a & 0x80;
      a = (a << 1) & 0xff;
      if (hi) a ^= 0x1b;
      b >>= 1;
    }
    return p;
  }
  let lxAesSboxCache = null;
  function lxAesSbox() {
    if (lxAesSboxCache) return lxAesSboxCache;
    const box = new Uint8Array(256);
    for (let x = 0; x < 256; x++) {
      let inv = 0;
      if (x) {
        for (let y = 1; y < 256; y++) {
          if (lxAesGfMul(x, y) === 1) { inv = y; break; }
        }
      }
      const rot = (n) => (((inv << n) | (inv >>> (8 - n))) & 0xff);
      box[x] = (inv ^ rot(1) ^ rot(2) ^ rot(3) ^ rot(4) ^ 0x63) & 0xff;
    }
    lxAesSboxCache = box;
    return box;
  }
  function lxAes128ExpandKey(key) {
    const sbox = lxAesSbox();
    const w = new Uint8Array(176);
    w.set(key);
    let rcon = 1;
    for (let i = 16; i < 176; i += 4) {
      let t0 = w[i - 4], t1 = w[i - 3], t2 = w[i - 2], t3 = w[i - 1];
      if (i % 16 === 0) {
        const tmp = t0;
        t0 = sbox[t1] ^ rcon;
        t1 = sbox[t2];
        t2 = sbox[t3];
        t3 = sbox[tmp];
        rcon = lxAesGfMul(rcon, 2);
      }
      w[i] = w[i - 16] ^ t0;
      w[i + 1] = w[i - 15] ^ t1;
      w[i + 2] = w[i - 14] ^ t2;
      w[i + 3] = w[i - 13] ^ t3;
    }
    return w;
  }
  function lxAes128EncryptBlock(input, w, sbox) {
    const s = new Uint8Array(16);
    const tmp = new Uint8Array(16);
    for (let i = 0; i < 16; i++) s[i] = input[i] ^ w[i];
    const xtime = (v) => ((v << 1) ^ ((v & 0x80) ? 0x1b : 0)) & 0xff;
    for (let round = 1; round <= 10; round++) {
      for (let i = 0; i < 16; i++) s[i] = sbox[s[i]];
      // ShiftRows：状态按列主序 s[row + 4*col] 存放。
      for (let r = 1; r < 4; r++) {
        for (let c = 0; c < 4; c++) tmp[r + 4 * c] = s[r + 4 * ((c + r) % 4)];
      }
      for (let r = 0; r < 1; r++) for (let c = 0; c < 4; c++) tmp[r + 4 * c] = s[r + 4 * c];
      s.set(tmp);
      if (round < 10) {
        for (let c = 0; c < 4; c++) {
          const i = 4 * c;
          const a0 = s[i], a1 = s[i + 1], a2 = s[i + 2], a3 = s[i + 3];
          const t = a0 ^ a1 ^ a2 ^ a3;
          tmp[i] = a0 ^ t ^ xtime(a0 ^ a1);
          tmp[i + 1] = a1 ^ t ^ xtime(a1 ^ a2);
          tmp[i + 2] = a2 ^ t ^ xtime(a2 ^ a3);
          tmp[i + 3] = a3 ^ t ^ xtime(a3 ^ a0);
        }
        s.set(tmp);
      }
      for (let i = 0; i < 16; i++) s[i] ^= w[round * 16 + i];
    }
    return s;
  }
  function lxAes128EcbEncrypt(data, key) {
    const sbox = lxAesSbox();
    const keyBytes = lxToBytes(key, "utf8");
    if (keyBytes.length !== 16) throw new Error("AES-128 key must be 16 bytes, got " + keyBytes.length);
    const plain = lxToBytes(data);
    const pad = 16 - (plain.length % 16);
    const padded = new Uint8Array(plain.length + pad);
    padded.set(plain);
    for (let i = plain.length; i < padded.length; i++) padded[i] = pad;
    const roundKeys = lxAes128ExpandKey(keyBytes);
    const out = new Uint8Array(padded.length);
    for (let off = 0; off < padded.length; off += 16) {
      out.set(lxAes128EncryptBlock(padded.subarray(off, off + 16), roundKeys, sbox), off);
    }
    return out;
  }
  lx.utils = {
    crypto: {
      md5(input) { return lxMd5(input); },
      randomBytes(len) {
        const n = Math.max(0, Math.min(65536, Number(len) || 0));
        const out = new Uint8Array(n);
        for (let i = 0; i < n; i++) out[i] = Math.floor(Math.random() * 256);
        return out;
      },
      aesEncrypt(data, mode, key) {
        const m = String(mode || "").toLowerCase();
        if (m === "aes-128-ecb") return lxAes128EcbEncrypt(data, key);
        throw new Error("LX utils.crypto.aesEncrypt only supports aes-128-ecb, got " + String(mode));
      },
      rsaEncrypt() { throw new Error("LX utils.crypto.rsaEncrypt is not supported; bundle crypto-js inside the script"); },
    },
    buffer: {
      from(data, encoding) { return lxToBytes(data, encoding); },
      toBuffer(data) { return lxToBytes(data); },
      fromBuffer(data, encoding) { return lxFromBytes(lxToBytes(data), encoding); },
      bufToString(data, encoding) { return lxFromBytes(lxToBytes(data), encoding); },
    },
    zlib: {
      inflate() { throw new Error("LX utils.zlib.inflate is not available in MyTranscript host"); },
    },
  };
  globalThis.lx = lx;

  async function lxCall(action, source, info, quality) {
    if (!LX_ACTIONS.includes(action)) throw new Error("LX action is not allowed: " + String(action));
    if (!LX_SOURCES.includes(source)) throw new Error("LX source is not allowed: " + String(source));
    if (quality !== undefined && !LX_QUALITIES.includes(quality)) {
      throw new Error("LX quality is not allowed: " + String(quality));
    }
    if (lxState.handlers.length === 0) throw new Error("LX script did not register a request handler");
    const result = await new Promise((resolve, reject) => {
      const pending = { action, source, resolved: false };
      pending.resolve = (value) => {
        if (pending.resolved) return;
        pending.resolved = true;
        if (lxState.requestPending === pending) lxState.requestPending = null;
        resolve(value);
      };
      lxState.requestPending = pending;
      const baseInfo = info && typeof info === "object" ? info : {};
      // LX Music 的 request 事件约定：musicUrl/lyric/pic 的 info 为 { musicInfo, type }，
      // 而不是扁平歌曲字段；search 保留 keyword/query。
      const payload = action === "search"
        ? { action, source, info: Object.assign({}, baseInfo) }
        : { action, source, info: { musicInfo: Object.assign({}, baseInfo, { source }), type: quality || baseInfo.type || "128k" } };
      Promise.resolve().then(async () => {
        try {
          for (const handler of lxState.handlers) {
            let ret = handler(payload);
            if (ret && typeof ret.then === "function") ret = await ret;
            if (pending.resolved) return;
            if (ret !== undefined) { pending.resolve(ret); return; }
          }
          await Promise.resolve();
          await Promise.resolve();
          if (!pending.resolved) {
            pending.resolved = true;
            if (lxState.requestPending === pending) lxState.requestPending = null;
            reject(new Error("LX source did not send a response for action `" + action + "`"));
          }
        } catch (err) {
          if (!pending.resolved) {
            pending.resolved = true;
            if (lxState.requestPending === pending) lxState.requestPending = null;
            reject(err);
          }
        }
      });
    });
    return result;
  }

  // LX 自定义源协议只定义 musicUrl/lyric/pic，搜索目录由宿主提供。
  // 这里内置酷我/网易/QQ/酷狗公共搜索，并把歌曲平台与 musicInfo 编成不透明 id，
  // 这样桌面/Android 只传 track.id 也能找回原始 musicInfo。
  function lxEncodeToken(source, info, cover, duration) {
    const json = JSON.stringify({ s: source, i: info || {}, c: cover || "", d: duration || 0 });
    return "lx1." + lxBase64Encode(lxUtf8Encode(json)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }
  function lxDecodeToken(token) {
    if (typeof token !== "string" || token.indexOf("lx1.") !== 0) return null;
    let b = token.slice(4).replace(/-/g, "+").replace(/_/g, "/");
    while (b.length % 4) b += "=";
    try { return JSON.parse(lxUtf8Decode(lxBase64Decode(b))); } catch (_) { return null; }
  }
  function lxGetJson(url, headers) {
    const resp = hostCall("http.request", { method: "GET", url, headers: headers || {}, timeoutMs: 8000 });
    if (!resp || resp.status < 200 || resp.status >= 300) throw new Error("搜索接口返回 " + (resp && resp.status));
    const body = typeof resp.body === "string" ? resp.body : JSON.stringify(resp.body || {});
    return JSON.parse(body);
  }
  function lxMakeItem(source, info, cover, duration, title, artist, album) {
    return {
      id: lxEncodeToken(source, info, cover, duration),
      source,
      info,
      title: title || info.name || "",
      artist: artist || info.singer || "",
      album: album || info.albumName || "",
      coverUrl: cover || "",
      duration: Number(duration) || undefined,
    };
  }
  async function lxBuiltinSearch(query, source) {
    const src = String(source || "kw").toLowerCase();
    const kw = String(query || "").trim();
    if (!kw) return { items: [] };
    if (src === "kw") {
      const url = "https://search.kuwo.cn/r.s?client=kt&all=" + encodeURIComponent(kw) +
        "&pn=0&rn=20&uid=0&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&mobi=1";
      const data = lxGetJson(url, { "User-Agent": "Mozilla/5.0", Referer: "https://www.kuwo.cn/" });
      const list = Array.isArray(data.abslist) ? data.abslist : [];
      const items = list.map(function (it) {
        const rid = String(it.DC_TARGETID || it.MUSICRID || "").replace(/^MUSIC_/i, "");
        if (!rid) return null;
        const name = it.NAME || it.SONGNAME || "";
        const singer = it.ARTIST || "";
        const album = it.ALBUM || "";
        const duration = Number(it.DURATION) || 0;
        const cover = it.hts_MVPIC || (it.web_albumpic_short ? "https://img2.kuwo.cn/star/albumcover/" + it.web_albumpic_short : "");
        const info = { id: rid, songmid: rid, rid, name, singer, albumName: album, albumId: String(it.ALBUMID || ""), interval: String(duration) };
        return lxMakeItem("kw", info, cover, duration, name, singer, album);
      }).filter(Boolean);
      return { items, source: "kw", total: items.length };
    }
    if (src === "wy") {
      const url = "https://music.163.com/api/search/get/web?type=1&limit=20&offset=0&s=" + encodeURIComponent(kw);
      const data = lxGetJson(url, { "User-Agent": "Mozilla/5.0", Referer: "https://music.163.com/" });
      const list = (data && data.result && Array.isArray(data.result.songs)) ? data.result.songs : [];
      const items = list.map(function (s) {
        const id = String(s.id || "");
        if (!id) return null;
        const name = s.name || "";
        const singer = (Array.isArray(s.artists) ? s.artists.map(function (a) { return a && a.name ? a.name : ""; }).filter(Boolean).join(" / ") : "");
        const album = (s.album && s.album.name) || "";
        const duration = Math.round(Number(s.duration || 0) / 1000);
        let cover = (s.album && s.album.picUrl) || "";
        if (cover.indexOf("http://") === 0) cover = "https://" + cover.slice(7);
        const info = { id, songmid: id, name, singer, albumName: album, interval: String(duration) };
        return lxMakeItem("wy", info, cover, duration, name, singer, album);
      }).filter(Boolean);
      return { items, source: "wy", total: items.length };
    }
    if (src === "tx") {
      const url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?ct=24&qqmusic_ver=1298&new_json=1&remoteplace=txt.yqq.song&t=0&aggr=1&cr=1&catZhida=1&lossless=0&flag_qc=0&p=1&n=20&w=" + encodeURIComponent(kw) + "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
      const data = lxGetJson(url, { "User-Agent": "Mozilla/5.0", Referer: "https://y.qq.com/" });
      const list = (data && data.data && data.data.song && Array.isArray(data.data.song.list)) ? data.data.song.list : [];
      const items = list.map(function (s) {
        const mid = String(s.mid || s.songmid || "");
        if (!mid) return null;
        const name = s.name || s.title || "";
        const singer = (Array.isArray(s.singer) ? s.singer.map(function (a) { return a && a.name ? a.name : ""; }).filter(Boolean).join(" / ") : "");
        const album = (s.album && s.album.name) || "";
        const albumMid = (s.album && s.album.mid) || "";
        const duration = Number(s.interval) || 0;
        const cover = albumMid ? "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg" : "";
        const info = { songmid: mid, mid, strMediaMid: mid, name, singer, albumName: album, interval: String(duration) };
        return lxMakeItem("tx", info, cover, duration, name, singer, album);
      }).filter(Boolean);
      return { items, source: "tx", total: items.length };
    }
    if (src === "kg") {
      const url = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&page=1&pagesize=20&showtype=1&keyword=" + encodeURIComponent(kw);
      const data = lxGetJson(url, { "User-Agent": "Mozilla/5.0", Referer: "https://www.kugou.com/" });
      const list = (data && data.data && Array.isArray(data.data.info)) ? data.data.info : [];
      const items = list.map(function (s) {
        const hash = String(s.hash || "");
        if (!hash) return null;
        const name = s.songname || "";
        const singer = s.singername || "";
        const album = s.album_name || "";
        const duration = Number(s.duration) || 0;
        const info = { hash, songmid: hash, name, singer, albumName: album, albumId: String(s.album_id || ""), interval: String(duration) };
        return lxMakeItem("kg", info, "", duration, name, singer, album);
      }).filter(Boolean);
      return { items, source: "kg", total: items.length };
    }
    throw new Error("平台 " + src + " 的内置搜索暂不可用");
  }
  function lxTrackFromId(workId, payload) {
    const token = lxDecodeToken(workId) || lxDecodeToken(payload && payload.id);
    if (!token) return null;
    const info = token.i || {};
    return {
      id: workId,
      source: token.s,
      info,
      title: info.name || "",
      artist: info.singer || "",
      album: info.albumName || "",
      coverUrl: token.c || "",
      duration: Number(token.d) || undefined,
    };
  }
  function lxResolveTrack(track, payload) {
    const t = track && typeof track === "object" ? track : {};
    const p = payload && typeof payload === "object" ? payload : {};
    const token = lxDecodeToken(t.id) || lxDecodeToken(p.workId) || lxDecodeToken(t.workId) ||
      lxDecodeToken(t.work && t.work.id);
    let source = t.source || t.provider || p.source || (token && token.s) || lxState.declaredSources[0] || "kw";
    let info = t.info && typeof t.info === "object" ? t.info : (token && token.i) || (p.info && typeof p.info === "object" ? p.info : null);
    if (!info) {
      info = Object.assign({}, t);
      if (info.title && !info.name) info.name = info.title;
      if (info.artist && !info.singer) info.singer = info.artist;
      if (info.album && !info.albumName) info.albumName = info.album;
    }
    return { source, info };
  }

  const lxSourceAdapter = {
    async search(query, options) {
      const opts = options || {};
      const source = opts.source || lxState.declaredSources[0] || "kw";
      try {
        return await lxBuiltinSearch(query, source);
      } catch (builtinErr) {
        if (lxState.handlers.length === 0) throw builtinErr;
        const data = await lxCall("search", source, { keyword: query, query });
        if (Array.isArray(data)) return { items: data };
        if (data && typeof data === "object" && Array.isArray(data.items)) return data;
        return { items: [] };
      }
    },
    async getTracks(workId, payload) {
      const track = lxTrackFromId(workId, payload);
      return { items: track ? [track] : [] };
    },
    async getDetail(id, payload) {
      const track = lxTrackFromId(id, payload);
      return { items: track ? [track] : [] };
    },
    async getStream(track, quality, payload) {
      const resolved = lxResolveTrack(track, payload);
      const rawQuality = String(quality || (track && track.quality) || "128k").toLowerCase();
      const qualityMap = { standard: "128k", high: "320k", lossless: "flac", hires: "flac24bit", hq: "320k", sq: "flac" };
      const q = LX_QUALITIES.includes(rawQuality) ? rawQuality : (qualityMap[rawQuality] || "128k");
      const data = await lxCall("musicUrl", resolved.source, resolved.info, q);
      let url = typeof data === "string" ? data : data && (data.url || data.musicUrl);
      if (typeof url === "string" && /^http:\/\//i.test(url)) url = "https://" + url.slice(7);
      if (typeof url !== "string" || !/^https:\/\//i.test(url)) {
        throw new Error("LX musicUrl 必须返回 HTTPS 直链，实际返回：" + String(url).slice(0, 120));
      }
      return { stream: url, url, streamUrl: url };
    },
    async getLyrics(track, payload) {
      const resolved = lxResolveTrack(track, payload);
      const data = await lxCall("lyric", resolved.source, resolved.info);
      return { lyrics: typeof data === "string" ? data : (data && (data.lyrics || data.lyric || data.data)) || "" };
    },
    async getCover(track, payload) {
      const resolved = lxResolveTrack(track, payload);
      const data = await lxCall("pic", resolved.source, resolved.info);
      let url = typeof data === "string" ? data : data && (data.url || data.pic || data.data);
      if (typeof url === "string" && /^http:\/\//i.test(url)) url = "https://" + url.slice(7);
      if (typeof url === "string" && url && !/^https:\/\//i.test(url)) {
        throw new Error("LX pic 必须返回 HTTPS 地址");
      }
      return { url: typeof url === "string" ? url : "" };
    },
  };
  globalThis.__myt_lx_export = function () {
    return { activate() {}, sources: lxSourceAdapter };
  };

  // ---- MusicFree 兼容层：CommonJS 入口 + 常用 npm 依赖的宿主替身 ----
  function mfQuery(params) {
    if (!params || typeof params !== "object") return "";
    return Object.keys(params)
      .filter((k) => params[k] !== undefined && params[k] !== null)
      .map((k) => encodeURIComponent(k) + "=" + encodeURIComponent(String(params[k])))
      .join("&");
  }
  function mfAxiosRequest(config) {
    const c = config && typeof config === "object" ? config : {};
    let url = String(c.url || (c.baseURL ? c.baseURL + (c.url || "") : ""));
    const qs = mfQuery(c.params);
    if (qs) url += (url.indexOf("?") >= 0 ? "&" : "?") + qs;
    const method = String(c.method || "GET").toUpperCase();
    const params = { method, url };
    if (c.headers && typeof c.headers === "object") params.headers = c.headers;
    let data = c.data;
    if (data !== undefined && data !== null && method !== "GET" && method !== "HEAD") {
      if (typeof data === "string" || data instanceof Uint8Array) params.body = typeof data === "string" ? data : lxFromBytes(data, "utf8");
      else if (typeof data === "object" && typeof c.transformRequest !== "function") params.body = JSON.stringify(data);
      else if (typeof data === "object") params.body = JSON.stringify(data);
    }
    if (c.timeout) params.timeoutMs = c.timeout;
    const resp = hostCall("http.request", params);
    const status = (resp && (resp.status || resp.statusCode)) || 200;
    let body = resp && resp.body;
    if (typeof body === "string" && body.length && c.responseType !== "text") {
      try { body = JSON.parse(body); } catch (err) { /* 保留原始文本 */ }
    }
    const result = {
      data: body,
      status,
      statusText: status >= 200 && status < 300 ? "OK" : "",
      headers: (resp && resp.headers) || {},
      config: c,
    };
    if (status < 200 || status >= 300) {
      const error = new Error("Request failed with status code " + status);
      error.response = result;
      error.isAxiosError = true;
      throw error;
    }
    return result;
  }
  function mfMakeAxios(defaults) {
    const base = defaults && typeof defaults === "object" ? defaults : {};
    function axios(config) {
      const merged = Object.assign({}, base, config && typeof config === "object" ? config : {});
      if (merged.headers && base.headers) merged.headers = Object.assign({}, base.headers, merged.headers);
      return Promise.resolve().then(() => mfAxiosRequest(merged));
    }
    axios.request = axios;
    axios.get = function (url, config) { return axios(Object.assign({}, config || {}, { url, method: "GET" })); };
    axios.post = function (url, data, config) { return axios(Object.assign({}, config || {}, { url, data, method: "POST" })); };
    axios.put = function (url, data, config) { return axios(Object.assign({}, config || {}, { url, data, method: "PUT" })); };
    axios.delete = function (url, config) { return axios(Object.assign({}, config || {}, { url, method: "DELETE" })); };
    axios.create = function (more) {
      const merged = Object.assign({}, base, more || {});
      if (base.headers && more && more.headers) merged.headers = Object.assign({}, base.headers, more.headers);
      return mfMakeAxios(merged);
    };
    axios.defaults = base;
    axios.interceptors = { request: { use() {} }, response: { use() {} } };
    return axios;
  }
  function mfMd5Result(input) {
    const hex = lxMd5(input);
    return { toString() { return hex; }, toUpperCase() { return String(hex).toUpperCase(); } };
  }
  function mfDecodeEntities(text) {
    return String(text)
      .replace(/&amp;/g, "&").replace(/&lt;/g, "<").replace(/&gt;/g, ">")
      .replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'")
      .replace(/&#(\d+);/g, function (_m, d) { return String.fromCodePoint(Number(d)); });
  }
  const mfShims = {
    axios: function () { return mfMakeAxios({}); },
    "crypto-js": function () {
      return {
        MD5: mfMd5Result,
        md5: mfMd5Result,
        enc: {
          Hex: { stringify(v) { return typeof v === "string" ? v : lxFromBytes(lxToBytes(v), "hex"); } },
          Base64: { stringify(v) { return typeof v === "string" ? v : lxFromBytes(lxToBytes(v), "base64"); } },
          Utf8: { stringify(v) { return typeof v === "string" ? v : lxFromBytes(lxToBytes(v), "utf8"); } },
        },
      };
    },
    he: function () { return { decode: mfDecodeEntities, encode: function (s) { return String(s); } }; },
    "js-base64": function () {
      return {
        Base64: {
          encode(v) { return lxFromBytes(lxToBytes(v), "base64"); },
          decode(v) { return lxFromBytes(lxBase64Decode(v), "utf8"); },
        },
      };
    },
    qs: function () {
      return {
        stringify(obj) { return mfQuery(obj); },
        parse(text) {
          const out = {};
          String(text || "").replace(/^\?/, "").split("&").forEach(function (pair) {
            if (!pair) return;
            const i = pair.indexOf("=");
            const k = decodeURIComponent(i < 0 ? pair : pair.slice(0, i));
            const v = i < 0 ? "" : decodeURIComponent(pair.slice(i + 1).replace(/\+/g, " "));
            out[k] = v;
          });
          return out;
        },
      };
    },
    buffer: function () {
      return {
        Buffer: {
          from(v, enc) { return lxToBytes(v, enc); },
          isBuffer(v) { return v instanceof Uint8Array; },
          concat(list) {
            let n = 0;
            for (const part of list) n += part.length;
            const out = new Uint8Array(n);
            let at = 0;
            for (const part of list) { out.set(part, at); at += part.length; }
            return out;
          },
        },
      };
    },
  };
  const mfModuleCache = {};
  globalThis.__myt_mf_require = function (name) {
    const key = String(name || "");
    if (mfModuleCache[key]) return mfModuleCache[key];
    if (mfShims[key]) {
      const factory = mfShims[key];
      const value = typeof factory === "function" && /^[a-z]/.test(key) && key !== "axios" ? factory() : (key === "axios" ? factory() : factory());
      mfModuleCache[key] = value;
      return value;
    }
    throw new Error("MusicFree 插件依赖 `" + key + "` 尚未由宿主提供，请将该依赖打包进单文件插件");
  };
  function mfPickTrack(track, payload) {
    const t = track && typeof track === "object" ? track : {};
    const p = payload && typeof payload === "object" ? payload : {};
    return t.musicfree || t.info || p.item || t;
  }
  function mfNormalizeItem(item) {
    const it = item && typeof item === "object" ? item : {};
    const artist = typeof it.artist === "string" ? it.artist : (it.singer || it.author || "");
    return Object.assign({}, it, {
      id: it.id === undefined ? it.songmid || it.hash || it.url : it.id,
      title: it.title || it.name || "",
      artist,
      album: it.album || "",
      cover: it.artwork || it.cover || it.pic || "",
      musicfree: it,
      info: it,
      source: "musicfree",
    });
  }
  globalThis.__myt_mf_export = function (exported) {
    const plugin = exported && exported.default && typeof exported.default === "object" ? exported.default : (exported && typeof exported === "object" ? exported : null);
    if (!plugin) throw new TypeError("MusicFree 入口必须导出插件对象");
    const adapter = {
      async search(query, options) {
        const opts = options && typeof options === "object" ? options : {};
        if (typeof plugin.search !== "function") throw new Error("MusicFree 插件未实现 search");
        const type = opts.type || "music";
        const page = Number(opts.page) || 1;
        const raw = await plugin.search(String(query || ""), page, type);
        const list = Array.isArray(raw) ? raw : (raw && Array.isArray(raw.list) ? raw.list : (raw && Array.isArray(raw.data) ? raw.data : []));
        return {
          items: list.map(mfNormalizeItem),
          total: raw && typeof raw === "object" && !Array.isArray(raw) ? (raw.total || list.length) : list.length,
          page,
          source: "musicfree",
          platform: plugin.platform || "musicfree",
        };
      },
      async getStream(track, quality, payload) {
        if (typeof plugin.getMediaSource !== "function") throw new Error("MusicFree 插件未实现 getMediaSource");
        const item = mfPickTrack(track, payload);
        const q = quality || (item && item.qualitys && item.qualitys[0]) || "standard";
        let raw = await plugin.getMediaSource(item, q);
        let url = typeof raw === "string" ? raw : raw && (raw.url || raw.src);
        if (typeof url !== "string" || !/^https:\/\//i.test(url)) {
          throw new Error("MusicFree 音源必须返回 HTTPS 直链");
        }
        const result = { stream: url, url, streamUrl: url };
        if (raw && typeof raw === "object" && raw.headers && typeof raw.headers === "object") result.headers = raw.headers;
        return result;
      },
      async getLyrics(track, payload) {
        if (typeof plugin.getLyric !== "function") return { lyrics: "" };
        const item = mfPickTrack(track, payload);
        const raw = await plugin.getLyric(item);
        if (typeof raw === "string") return { lyrics: raw };
        return { lyrics: (raw && (raw.lyric || raw.rawLrc || raw.lrc || raw.data)) || "" };
      },
      async getCover(track, payload) {
        const item = mfPickTrack(track, payload);
        const url = item && (item.artwork || item.cover || item.pic);
        if (typeof url === "string" && url && !/^https:\/\//i.test(url)) {
          throw new Error("MusicFree 封面必须为 HTTPS 地址");
        }
        return { url: typeof url === "string" ? url : "" };
      },
    };
    return {
      activate() {},
      sources: adapter,
    };
  };

  globalThis.__myt_activate = async function () {
    const plugin = globalThis.__myt_plugin;
    if (!plugin || typeof plugin !== "object") {
      throw new TypeError("plugin entry must default-export an object");
    }
    state.plugin = plugin;
    if (plugin.storage && typeof plugin.storage === "object" && Number.isInteger(plugin.storage.schemaVersion)) {
      await storage.migrate(plugin.storage.schemaVersion, plugin.storage.migrations || {});
    }
    if (typeof plugin.activate === "function") {
      await plugin.activate(api);
    }
    if (!state.sources && plugin.sources && typeof plugin.sources === "object") {
      state.sources = plugin.sources;
    }
    if (Array.isArray(plugin.commands)) {
      for (const command of plugin.commands) {
        api.commands.register(command);
      }
    }
    if (Array.isArray(plugin.triggers)) {
      for (const trigger of plugin.triggers) {
        api.triggers.register(trigger);
      }
    }
    if (!state.ui && plugin.ui && typeof plugin.ui === "object") {
      state.ui = plugin.ui;
    }
    if (plugin.providers && typeof plugin.providers === "object") {
      for (const [role, impl] of Object.entries(plugin.providers)) {
        if (typeof role === "string" && role && impl && typeof impl === "object") {
          state.providers.set(role, impl);
        }
      }
    }
    return true;
  };

  globalThis.__myt_invoke = async function (method, payloadJson) {
    const payload = payloadJson ? JSON.parse(payloadJson) : {};
    if (method === "commands.list") {
      const list = [];
      for (const [id, command] of state.commands.entries()) {
        list.push({
          id,
          title: typeof command.title === "string" ? command.title : id,
          description: typeof command.description === "string" ? command.description : "",
        });
      }
      return JSON.stringify(list);
    }
    if (method === "commands.invoke") {
      const command = state.commands.get(payload.id);
      if (!command) {
        throw new Error("unknown command: " + String(payload.id));
      }
      const result = await command.handler(payload.args === undefined ? {} : payload.args);
      return JSON.stringify(result === undefined ? null : result);
    }
    const providerRoles = Array.from(state.providers.keys()).sort((a, b) => b.length - a.length);
    for (const role of providerRoles) {
      const prefix = role + ".";
      if (!method.startsWith(prefix)) continue;
      const impl = state.providers.get(role);
      const name = method.slice(prefix.length);
      const fn = impl[name];
      if (typeof fn !== "function") {
        throw new Error("provider `" + role + "` does not implement `" + name + "`");
      }
      const result = await fn(payload);
      return JSON.stringify(result === undefined ? null : result);
    }
    if (method.startsWith("sources.")) {
      if (!state.sources) {
        throw new Error("plugin did not register an audio source");
      }
      const name = method.slice("sources.".length);
      const fn = state.sources[name];
      if (typeof fn !== "function") {
        throw new Error("source does not implement `" + name + "`");
      }
      let result;
      switch (name) {
        case "search":
          result = await fn(payload.query, payload.options === undefined ? payload : payload.options);
          break;
        case "getDetail":
          result = await fn(payload.id, payload);
          break;
        case "getTracks":
          result = await fn(payload.workId, payload.page === undefined ? payload : payload.page);
          break;
        case "getStream":
          result = await fn(payload.track, payload.quality, payload);
          break;
        case "getLyrics":
        case "getCover":
          result = await fn(payload.track, payload);
          break;
        case "getPlaylists":
          result = await fn(payload.query, payload);
          break;
        default:
          result = await fn(payload);
          break;
      }
      return JSON.stringify(result === undefined ? null : result);
    }
    if (method === "triggers.run") {
      const trigger = state.triggers.get(payload.triggerId);
      if (!trigger) {
        throw new Error("unknown trigger: " + String(payload.triggerId));
      }
      const result = await trigger.handler(payload);
      return JSON.stringify(result === undefined ? null : result);
    }
    if (method === "ui.render") {
      if (!state.ui || typeof state.ui.render !== "function") {
        throw new Error("plugin did not register a UI view");
      }
      const tree = await state.ui.render(payload);
      return JSON.stringify(tree === undefined ? null : tree);
    }
    if (method === "ui.event") {
      if (!state.ui || typeof state.ui.onEvent !== "function") {
        throw new Error("plugin did not register a UI event handler");
      }
      const result = await state.ui.onEvent(payload);
      return JSON.stringify(result === undefined ? null : result);
    }
    throw new Error("unknown plugin method: " + String(method));
  };
})();
"#;

const VIRTUAL_MODULE_JS: &str = r#"
const api = globalThis.__myt_api;
export const http = api.http;
export const storage = api.storage;
export const credentials = api.credentials;
export const events = api.events;
export const library = api.library;
export const transcript = api.transcript;
export const player = api.player;
export const settings = api.settings;
export const notes = api.notes;
export const sources = api.sources;
export const commands = api.commands;
export const triggers = api.triggers;
export const ui = api.ui;
export const providers = api.providers;
export default api;
"#;

/// 只解析 `mytranscript` 虚拟模块的模块名解析器。
struct PluginModuleResolver;

impl Resolver for PluginModuleResolver {
    fn resolve<'js>(
        &mut self,
        _ctx: &Ctx<'js>,
        base: &str,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<String> {
        if name == VIRTUAL_MODULE_NAME {
            return Ok(VIRTUAL_MODULE_NAME.to_string());
        }
        Err(rquickjs::Error::Resolving {
            base: base.to_string(),
            name: name.to_string(),
            message: Some(
                "P0 plugins are single-file ES modules; only `mytranscript` can be imported"
                    .to_string(),
            ),
        })
    }
}

/// 装载 `mytranscript` 虚拟模块的 loader。
struct PluginModuleLoader;

impl Loader for PluginModuleLoader {
    fn load<'js>(
        &mut self,
        ctx: &Ctx<'js>,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<Module<'js, rquickjs::module::Declared>> {
        if name == VIRTUAL_MODULE_NAME {
            Module::declare(ctx.clone(), name, VIRTUAL_MODULE_JS)
        } else {
            Err(rquickjs::Error::Loading {
                name: name.to_string(),
                message: Some("virtual module is not available".to_string()),
            })
        }
    }
}

/// QuickJS 写出的 `Promise::finish` 等错误对应的可读消息。
fn take_js_error(ctx: &Ctx<'_>) -> String {
    let value = ctx.catch();
    if let Some(obj) = value.as_object() {
        let name: Option<String> = obj.get("name").ok();
        let message: Option<String> = obj.get("message").ok();
        let stack: Option<String> = obj.get("stack").ok();
        let name = name.unwrap_or_else(|| "Error".to_string());
        let head = match message {
            Some(message) if !message.is_empty() => format!("{name}: {message}"),
            _ => name,
        };
        return match stack {
            Some(stack) if !stack.is_empty() && !stack.starts_with(&head) => {
                format!("{head}\n{stack}")
            }
            _ => head,
        };
    }
    if let Some(text) = value.as_string().and_then(|s| s.to_string().ok()) {
        return text;
    }
    format!("{value:?}")
}

fn map_engine_error(ctx: &Ctx<'_>, error: rquickjs::Error, stage: &str) -> String {
    match error {
        rquickjs::Error::Exception => take_js_error(ctx),
        other => format!("{stage}: {other:?}"),
    }
}

fn reject_js(ctx: &Ctx<'_>, message: &str) -> String {
    let _ = Exception::throw_type(ctx, message);
    take_js_error(ctx)
}

/// 为洛雪（LX Music）自定义源脚本补上 ESM 默认导出，使其能由 QuickJS 模块加载器执行。
///
/// 脚本本身在模块顶层从 `globalThis.lx` 解构宿主兼容层；末尾导出的对象把 LX `request`
/// 事件映射为 `sources.getStream/search/getLyrics/getCover`。
pub fn wrap_lx_entry_source(source: &str) -> String {
    let mut out = String::with_capacity(source.len() + 96);
    out.push_str(source);
    out.push_str("\n;export default globalThis.__myt_lx_export();\n");
    out
}

/// 为 MusicFree 插件（CommonJS `module.exports` / `require`）补上 ESM 包装，
/// 让入口在 QuickJS 模块加载器中执行，并把导出的对象适配为 `sources.*`。
pub fn wrap_musicfree_entry_source(source: &str) -> String {
    let mut out = String::with_capacity(source.len() + 320);
    out.push_str("const __myt_mf_module = { exports: {} };\n");
    out.push_str("(function (module, exports, require, __filename, __dirname) {\n");
    out.push_str(source);
    out.push_str("\n})(__myt_mf_module, __myt_mf_module.exports, globalThis.__myt_mf_require, \"entry.js\", \".\");\n");
    out.push_str("export default globalThis.__myt_mf_export(__myt_mf_module.exports);\n");
    out
}

/// 一个插件运行时的 QuickJS 实例。
pub struct PluginRuntime {
    // Context 持有 Runtime 的引用；必须先于 `_runtime` 字段释放。
    context: Context,
    _runtime: Runtime,
    limits: RuntimeLimits,
    host_slot: Rc<RefCell<Option<Arc<dyn HostBridge>>>>,
    call_context_slot: Rc<RefCell<Option<HostCallContext>>>,
    deadline: Rc<Cell<Option<Instant>>>,
    timed_out: Rc<Cell<bool>>,
    loaded: Cell<bool>,
}

impl PluginRuntime {
    /// 创建隔离的 QuickJS Runtime，并安装宿主调用桥、虚拟模块加载器和超时中断器。
    pub fn new(limits: RuntimeLimits) -> Result<Self, RuntimeError> {
        limits.validate().map_err(RuntimeError::InvalidLimits)?;

        let runtime = Runtime::new().map_err(|e| RuntimeError::EngineInit(e.to_string()))?;
        runtime.set_memory_limit(limits.memory_limit_bytes);
        runtime.set_max_stack_size(limits.stack_size_bytes);

        let deadline: Rc<Cell<Option<Instant>>> = Rc::new(Cell::new(None));
        let timed_out: Rc<Cell<bool>> = Rc::new(Cell::new(false));
        {
            let deadline = deadline.clone();
            let timed_out = timed_out.clone();
            runtime.set_interrupt_handler(Some(Box::new(move || {
                if let Some(limit) = deadline.get()
                    && Instant::now() >= limit
                {
                    timed_out.set(true);
                    return true;
                }
                false
            })));
        }
        runtime.set_loader(PluginModuleResolver, PluginModuleLoader);

        let context =
            Context::full(&runtime).map_err(|e| RuntimeError::EngineInit(e.to_string()))?;

        let host_slot: Rc<RefCell<Option<Arc<dyn HostBridge>>>> = Rc::new(RefCell::new(None));
        let call_context_slot: Rc<RefCell<Option<HostCallContext>>> = Rc::new(RefCell::new(None));

        {
            let host_slot_cb = host_slot.clone();
            let call_context_cb = call_context_slot.clone();
            let install = context.with(|ctx| -> rquickjs::Result<()> {
                let callback = Function::new(
                    ctx.clone(),
                    move |method: String, params_json: String| -> String {
                        let outcome = (|| {
                            let host = match host_slot_cb.borrow().clone() {
                                Some(host) => host,
                                None => {
                                    return EnvelopeResult::Error(RpcError::new(
                                        "host_error",
                                        "plugin host bridge is not attached",
                                    ));
                                }
                            };
                            let call_context = match call_context_cb.borrow().clone() {
                                Some(context) => context,
                                None => {
                                    return EnvelopeResult::Error(RpcError::new(
                                        "host_error",
                                        "plugin call context is not set",
                                    ));
                                }
                            };
                            let params: JsonValue = match serde_json::from_str(&params_json) {
                                Ok(params) => params,
                                Err(err) => {
                                    return EnvelopeResult::Error(RpcError::invalid_request(
                                        format!("invalid host call params: {err}"),
                                    ));
                                }
                            };
                            match host.call_host(&call_context, &method, params) {
                                Ok(value) => EnvelopeResult::Value(value),
                                Err(error) => EnvelopeResult::Error(error),
                            }
                        })();
                        encode_envelope(outcome)
                    },
                )?;
                ctx.globals().set("__myt_host_call", callback)?;
                Ok(())
            });
            if let Err(err) = install {
                return Err(RuntimeError::EngineInit(err.to_string()));
            }
        }

        {
            let bootstrap = context.with(|ctx| -> Result<(), String> {
                ctx.eval::<(), _>(BOOTSTRAP_JS)
                    .map_err(|_| take_js_error(&ctx))
            });
            if let Err(message) = bootstrap {
                return Err(RuntimeError::EngineInit(message));
            }
        }

        Ok(Self {
            context,
            _runtime: runtime,
            limits,
            host_slot,
            call_context_slot,
            deadline,
            timed_out,
            loaded: Cell::new(false),
        })
    }

    /// 当前运行时的限制配置。
    pub fn limits(&self) -> &RuntimeLimits {
        &self.limits
    }

    /// 是否已经成功加载并激活了一个插件。
    pub fn is_loaded(&self) -> bool {
        self.loaded.get()
    }

    /// 加载单文件 ES Module 入口并调用默认导出的 `activate(ctx)`（如果存在）。
    ///
    /// 入口必须 `export default` 一个对象；插件可以在 `activate` 中调用
    /// `ctx.sources.register(...)` / `ctx.commands.register(...)` / `ctx.ui.register(...)`，
    /// 也可以直接在默认导出对象上提供 `sources` / `commands` / `ui`。
    pub fn load_plugin(
        &mut self,
        plugin_id: impl Into<String>,
        entry_source: &str,
        host: Arc<dyn HostBridge>,
    ) -> Result<(), RuntimeError> {
        if self.loaded.get() {
            return Err(RuntimeError::AlreadyLoaded);
        }
        if entry_source.len() > MAX_ENTRY_SOURCE_BYTES {
            return Err(RuntimeError::Load(format!(
                "entry source exceeds {MAX_ENTRY_SOURCE_BYTES} bytes"
            )));
        }
        let plugin_id = plugin_id.into();
        if plugin_id.trim().is_empty() {
            return Err(RuntimeError::Load("plugin id is empty".to_string()));
        }

        *self.host_slot.borrow_mut() = Some(host);
        *self.call_context_slot.borrow_mut() = Some(HostCallContext::new(plugin_id.clone()));

        let module_name = format!("{plugin_id}/entry.js");
        self.begin_execution();
        let result: Result<(), String> = self.context.with(|ctx| {
            let declared = Module::declare(ctx.clone(), module_name.as_bytes(), entry_source)
                .map_err(|err| map_engine_error(&ctx, err, "module compile"))?;
            let (module, promise) = declared
                .eval()
                .map_err(|err| map_engine_error(&ctx, err, "module evaluate"))?;
            promise
                .finish::<()>()
                .map_err(|err| map_engine_error(&ctx, err, "module execution"))?;

            let namespace: Object = module
                .namespace()
                .map_err(|err| map_engine_error(&ctx, err, "module namespace"))?;
            let default_export: Value = namespace
                .get("default")
                .map_err(|err| map_engine_error(&ctx, err, "module default export"))?;
            if !default_export.is_object() {
                return Err(reject_js(
                    &ctx,
                    "plugin entry must default-export an object",
                ));
            }
            ctx.globals()
                .set("__myt_plugin", default_export)
                .map_err(|err| map_engine_error(&ctx, err, "plugin handoff"))?;

            let activation_value: Value = ctx
                .eval("globalThis.__myt_activate()")
                .map_err(|err| map_engine_error(&ctx, err, "activate"))?;
            let activation = activation_value
                .into_promise()
                .ok_or_else(|| "activate did not return a promise".to_string())?;
            activation
                .finish::<bool>()
                .map_err(|err| map_engine_error(&ctx, err, "activate"))?;
            Ok(())
        });
        self.end_execution();

        match result {
            Ok(()) => {
                self.loaded.set(true);
                Ok(())
            }
            Err(message) => {
                *self.host_slot.borrow_mut() = None;
                *self.call_context_slot.borrow_mut() = None;
                if self.timed_out.get() {
                    Err(RuntimeError::Timeout {
                        method: "load".to_string(),
                        timeout: self.limits.invocation_timeout,
                    })
                } else {
                    Err(RuntimeError::Load(message))
                }
            }
        }
    }

    /// 按方法名调用插件并返回 JSON 结果。
    ///
    /// 方法名与插件 API 对齐，例如 `sources.search`、`sources.getStream`、
    /// `commands.list`、`commands.invoke`、`ui.render`。
    pub fn invoke(&mut self, method: &str, params: JsonValue) -> Result<JsonValue, RuntimeError> {
        if !self.loaded.get() {
            return Err(RuntimeError::NotLoaded);
        }
        let payload = serde_json::to_string(&params)
            .map_err(|err| RuntimeError::InvalidResult(format!("params serialization: {err}")))?;

        self.context
            .with(|ctx| -> Result<(), String> {
                ctx.globals()
                    .set("__myt_method", method.to_string())
                    .map_err(|_| take_js_error(&ctx))?;
                ctx.globals()
                    .set("__myt_payload", payload)
                    .map_err(|_| take_js_error(&ctx))?;
                Ok(())
            })
            .map_err(RuntimeError::InvalidResult)?;

        self.begin_execution();
        let result: Result<String, String> = self.context.with(|ctx| {
            let value: Value = ctx
                .eval("globalThis.__myt_invoke(globalThis.__myt_method, globalThis.__myt_payload)")
                .map_err(|err| map_engine_error(&ctx, err, "invoke"))?;
            let promise = value
                .into_promise()
                .ok_or_else(|| "plugin method did not return a promise".to_string())?;
            promise
                .finish::<String>()
                .map_err(|err| map_engine_error(&ctx, err, "invoke"))
        });
        self.end_execution();

        let output = match result {
            Ok(output) => output,
            Err(message) => {
                if self.timed_out.get() {
                    return Err(RuntimeError::Timeout {
                        method: method.to_string(),
                        timeout: self.limits.invocation_timeout,
                    });
                }
                return Err(RuntimeError::Plugin {
                    method: method.to_string(),
                    message,
                });
            }
        };

        serde_json::from_str(&output)
            .map_err(|err| RuntimeError::InvalidResult(format!("{err}; raw: {output}")))
    }

    /// 解除当前加载的插件。之后需要重新创建运行时才能加载新插件。
    pub fn unload(&mut self) {
        self.loaded.set(false);
        *self.host_slot.borrow_mut() = None;
        *self.call_context_slot.borrow_mut() = None;
    }

    fn begin_execution(&self) {
        self.timed_out.set(false);
        let deadline = Instant::now()
            .checked_add(self.limits.invocation_timeout)
            .unwrap_or_else(|| Instant::now() + std::time::Duration::from_secs(365 * 24 * 3600));
        self.deadline.set(Some(deadline));
    }

    fn end_execution(&self) {
        self.deadline.set(None);
    }
}

enum EnvelopeResult {
    Value(JsonValue),
    Error(RpcError),
}

fn encode_envelope(result: EnvelopeResult) -> String {
    match result {
        EnvelopeResult::Value(value) => json!({ "ok": true, "value": value }).to_string(),
        EnvelopeResult::Error(error) => json!({
            "ok": false,
            "error": { "code": error.code, "message": error.message }
        })
        .to_string(),
    }
}

/// 供主程序侧复用的宿主方法名常量检查。
pub fn is_known_host_method(method: &str) -> bool {
    matches!(
        method,
        HTTP_REQUEST
            | STORAGE_GET
            | STORAGE_SET
            | STORAGE_REMOVE
            | CREDENTIALS_GET
            | CREDENTIALS_SET
            | CREDENTIALS_DELETE
            | EVENTS_SUBSCRIBE
    )
}

#[cfg(test)]
#[allow(clippy::arc_with_non_send_sync)]
mod tests {
    use std::cell::RefCell;
    use std::sync::Arc;
    use std::time::Duration;

    use mt_plugin_protocol::RpcError;
    use serde_json::{Value, json};

    use super::*;
    use crate::host::HostBridge;

    #[derive(Default)]
    struct MockHost {
        calls: RefCell<Vec<(String, Value)>>,
    }

    impl MockHost {
        fn calls(&self) -> Vec<(String, Value)> {
            self.calls.borrow().clone()
        }
    }

    impl HostBridge for MockHost {
        fn call_host(
            &self,
            _context: &HostCallContext,
            method: &str,
            params: Value,
        ) -> Result<Value, RpcError> {
            self.calls
                .borrow_mut()
                .push((method.to_string(), params.clone()));
            match method {
                "http.request" => {
                    if params.get("method").and_then(Value::as_str) == Some("DELETE") {
                        return Err(RpcError::new("permission_denied", "DELETE is not allowed"));
                    }
                    if params
                        .get("url")
                        .and_then(Value::as_str)
                        .is_some_and(|u| u.contains("search.kuwo.cn"))
                    {
                        return Ok(json!({
                            "status": 200,
                            "headers": { "content-type": "application/json" },
                            "body": "{\"abslist\":[{\"DC_TARGETID\":\"228908\",\"NAME\":\"晴天\",\"ARTIST\":\"周杰伦\",\"ALBUM\":\"叶惠美\",\"DURATION\":\"269\"}]}"
                        }));
                    }
                    Ok(json!({
                        "status": 200,
                        "headers": { "content-type": "application/json" },
                        "body": "{\"items\":[{\"id\":\"1\",\"title\":\"Hello\"}]}"
                    }))
                }
                "storage.get" => Ok(params
                    .get("key")
                    .cloned()
                    .map(|k| {
                        if k == "token" {
                            json!("stored-token")
                        } else {
                            Value::Null
                        }
                    })
                    .unwrap_or(Value::Null)),
                "storage.set" => Ok(json!(true)),
                "storage.remove" => Ok(json!(true)),
                "credentials.get" => Ok(json!("secret-value")),
                "credentials.set" => Ok(json!(true)),
                "credentials.delete" => Ok(json!(true)),
                "events.subscribe" => Ok(json!({"subscriptionId": "sub-1"})),
                _ => Err(RpcError::new("permission_denied", "method not allowed")),
            }
        }
    }

    const SAMPLE_PLUGIN: &str = r#"
        import { http, storage, commands } from "mytranscript";

        export default {
            async activate(ctx) {
                const token = storage.get("token");
                if (token !== "stored-token") throw new Error("storage bridge failed");
                ctx.sources.register({
                    async search(query) {
                        const response = await http.get("https://example.test/search?q=" + encodeURIComponent(query));
                        const data = JSON.parse(response.body);
                        return { items: data.items.map((item) => ({ ...item, query })) };
                    },
                    async getStream(track, quality) {
                        return { url: "https://cdn.example.test/" + track.id + "?q=" + (quality || "standard") };
                    },
                });
                commands.register({
                    id: "sync",
                    title: "Sync",
                    async handler(args) {
                        return { synced: args.full === true };
                    },
                });
            },
        };
    "#;

    fn runtime_with(limits: RuntimeLimits) -> PluginRuntime {
        PluginRuntime::new(limits).expect("runtime initializes")
    }

    #[test]
    fn loads_esm_plugin_and_calls_sources_and_host_bridge() {
        let mut runtime = runtime_with(RuntimeLimits::default());
        let host = Arc::new(MockHost::default());
        runtime
            .load_plugin("demo.source", SAMPLE_PLUGIN, host.clone())
            .expect("plugin loads");
        assert!(runtime.is_loaded());

        let result = runtime
            .invoke("sources.search", json!({ "query": "jazz" }))
            .expect("search succeeds");
        assert_eq!(result["items"][0]["title"], "Hello");
        assert_eq!(result["items"][0]["query"], "jazz");

        let stream = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": { "id": "track-9" }, "quality": "lossless" }),
            )
            .expect("stream succeeds");
        assert_eq!(stream["url"], "https://cdn.example.test/track-9?q=lossless");

        let calls = host.calls();
        assert_eq!(calls[0].0, "storage.get");
        assert_eq!(calls[0].1, json!({ "key": "token" }));
        assert_eq!(calls[1].0, "http.request");
        assert_eq!(calls[1].1["method"], "GET");
        assert_eq!(calls[1].1["url"], "https://example.test/search?q=jazz");
        assert_eq!(calls.len(), 2);
    }

    #[test]
    fn commands_list_and_invoke() {
        let mut runtime = runtime_with(RuntimeLimits::default());
        runtime
            .load_plugin("demo.source", SAMPLE_PLUGIN, Arc::new(MockHost::default()))
            .expect("plugin loads");

        let list = runtime
            .invoke("commands.list", json!({}))
            .expect("commands list");
        assert_eq!(list[0]["id"], "sync");
        assert_eq!(list[0]["title"], "Sync");

        let result = runtime
            .invoke(
                "commands.invoke",
                json!({ "id": "sync", "args": { "full": true } }),
            )
            .expect("command runs");
        assert_eq!(result["synced"], true);

        let err = runtime
            .invoke("commands.invoke", json!({ "id": "missing" }))
            .expect_err("unknown command fails");
        assert!(matches!(err, RuntimeError::Plugin { .. }));
    }

    #[test]
    fn host_error_is_thrown_to_js_and_surfaced() {
        let mut runtime = runtime_with(RuntimeLimits::default());
        let plugin = r#"
            import { http } from "mytranscript";
            export default {
                sources: {
                    async search() {
                        return http.request({ method: "DELETE", url: "https://example.test/nope" });
                    },
                },
            };
        "#;
        runtime
            .load_plugin("demo.source", plugin, Arc::new(MockHost::default()))
            .expect("plugin loads");

        let err = runtime
            .invoke("sources.search", json!({ "query": "x" }))
            .expect_err("host rejection surfaces");
        match err {
            RuntimeError::Plugin { message, .. } => {
                assert!(message.contains("permission_denied"), "message: {message}");
            }
            other => panic!("unexpected error: {other:?}"),
        }
    }

    #[test]
    fn busy_loop_times_out() {
        let limits = RuntimeLimits {
            invocation_timeout: Duration::from_millis(50),
            ..RuntimeLimits::default()
        };
        let mut runtime = runtime_with(limits);
        let plugin = r#"
            export default {
                sources: {
                    async search() {
                        while (true) {}
                    },
                },
            };
        "#;
        runtime
            .load_plugin("demo.source", plugin, Arc::new(MockHost::default()))
            .expect("plugin loads");
        let err = runtime
            .invoke("sources.search", json!({ "query": "x" }))
            .expect_err("busy loop should time out");
        assert!(matches!(err, RuntimeError::Timeout { .. }), "err: {err:?}");
    }

    #[test]
    fn rejects_missing_default_export_and_unknown_import() {
        let mut runtime = runtime_with(RuntimeLimits::default());
        let err = runtime
            .load_plugin(
                "bad.one",
                "export const x = 1;",
                Arc::new(MockHost::default()),
            )
            .expect_err("missing default export rejected");
        assert!(matches!(err, RuntimeError::Load(_)), "err: {err:?}");

        let mut runtime2 = runtime_with(RuntimeLimits::default());
        let err2 = runtime2
            .load_plugin(
                "bad.two",
                "import x from 'left-pad'; export default { x };",
                Arc::new(MockHost::default()),
            )
            .expect_err("unknown module rejected");
        assert!(matches!(err2, RuntimeError::Load(_)), "err: {err2:?}");
    }

    #[test]
    fn unloaded_runtime_rejects_invocation() {
        let mut runtime = runtime_with(RuntimeLimits::default());
        let err = runtime
            .invoke("sources.search", json!({ "query": "x" }))
            .expect_err("not loaded");
        assert_eq!(err, RuntimeError::NotLoaded);
    }

    #[test]
    fn invalid_limits_are_rejected() {
        let bad = RuntimeLimits {
            memory_limit_bytes: 1024,
            ..RuntimeLimits::default()
        };
        let err = match PluginRuntime::new(bad) {
            Ok(_) => panic!("invalid memory limit should be rejected"),
            Err(err) => err,
        };
        assert!(matches!(err, RuntimeError::InvalidLimits(_)));
    }

    #[test]
    fn known_host_methods_include_protocol_contract() {
        for method in [
            "http.request",
            "storage.get",
            "storage.set",
            "storage.remove",
            "credentials.get",
            "credentials.set",
            "credentials.delete",
            "events.subscribe",
        ] {
            assert!(is_known_host_method(method), "missing {method}");
        }
        assert!(!is_known_host_method("fs.read"));
    }
    #[test]
    fn music_home_embeds_lx_kernel_as_single_plugin() {
        let source = include_str!("../../../assets/plugin-samples/music-home/main.mjs");
        let mut runtime = runtime_with(RuntimeLimits::default());
        runtime
            .load_plugin("music-home", source, Arc::new(MockHost::default()))
            .expect("music-home loads with embedded LX kernel");
        let accounts = runtime
            .invoke("media.home.accounts", json!({}))
            .expect("media.home provider registered");
        assert_eq!(accounts["accounts"].as_array().unwrap().len(), 3);
        let stream = runtime
            .invoke(
                "sources.getStream",
                json!({
                    "track": { "id": "archive:demo/track.mp3", "source": "archive", "provider": "archive" },
                    "quality": "standard"
                }),
            )
            .expect("archive stream still works");
        assert_eq!(
            stream["url"].as_str().unwrap(),
            "https://archive.org/download/demo/track.mp3"
        );

        struct OfflineHost;
        impl HostBridge for OfflineHost {
            fn call_host(
                &self,
                _context: &HostCallContext,
                _method: &str,
                _params: Value,
            ) -> Result<Value, RpcError> {
                Err(RpcError::new("network_offline", "offline"))
            }
        }
        let mut online = runtime_with(RuntimeLimits {
            invocation_timeout: Duration::from_secs(5),
            ..RuntimeLimits::default()
        });
        online
            .load_plugin("music-home", source, Arc::new(OfflineHost))
            .expect("music-home loads without network");
        let err = online
            .invoke(
                "sources.getStream",
                json!({
                    "track": {
                        "id": "12345",
                        "source": "wy",
                        "provider": "netease",
                        "info": { "id": 12345, "name": "测试", "singer": "歌手" }
                    },
                    "quality": "standard"
                }),
            )
            .expect_err("offline LX resolution fails");
        let RuntimeError::Plugin { message, .. } = err else {
            panic!("expected plugin error, got {err:?}");
        };
        assert!(
            !message.contains("did not register a request handler"),
            "embedded LX kernel must register handler: {message}"
        );
        assert!(
            !message.contains("未初始化"),
            "kernel wiring failed: {message}"
        );
    }

    #[test]
    fn lx_compat_exposes_search_stream_and_crypto_md5() {
        let lx_source = r#"
            const { EVENT_NAMES, request, on, send } = globalThis.lx;
            const md5 = globalThis.lx.utils.crypto.md5;
            on(EVENT_NAMES.request, async ({ action, source, info }) => {
                if (action === "search") {
                    return { items: [{ id: "s1", title: info.keyword, source }] };
                }
                if (action === "musicUrl") {
                    const resp = await request("https://api.example.test/url", {
                        method: "POST",
                        headers: { "content-type": "application/json" },
                        body: JSON.stringify({ id: info.musicInfo.id, source }),
                    });
                    const data = JSON.parse(resp.body);
                    return { url: "https://cdn.example.test/" + data.items[0].id + "?md5=" + md5("hello") + "&q=" + info.type };
                }
                if (action === "pic") return { url: "http://insecure.example.test/cover.jpg" };
                return null;
            });
            send(EVENT_NAMES.inited, { status: true, sources: { kw: { name: "kw" } } });
        "#;
        let wrapped = wrap_lx_entry_source(lx_source);
        let mut runtime = runtime_with(RuntimeLimits::default());
        let host = Arc::new(MockHost::default());
        runtime
            .load_plugin("demo.lx", &wrapped, host.clone())
            .expect("lx plugin loads");

        let search = runtime
            .invoke(
                "sources.search",
                json!({ "query": "晴天", "options": { "source": "kw" } }),
            )
            .expect("lx search");
        assert_eq!(search["items"][0]["title"], "晴天");
        assert_eq!(search["items"][0]["artist"], "周杰伦");
        assert_eq!(search["items"][0]["source"], "kw");
        let work_id = search["items"][0]["id"]
            .as_str()
            .expect("token id")
            .to_string();
        assert!(work_id.starts_with("lx1."));

        // 桌面/Android 真实链路：只传 workId 取音轨，再只凭 track.id 取直链。
        let tracks = runtime
            .invoke("sources.getTracks", json!({ "workId": work_id }))
            .expect("lx tracks");
        assert_eq!(tracks["items"][0]["title"], "晴天");
        let stream = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": { "id": tracks["items"][0]["id"], "title": "晴天" }, "quality": "standard" }),
            )
            .expect("lx stream");
        assert_eq!(
            stream["url"],
            "https://cdn.example.test/1?md5=5d41402abc4b2a76b9719d911017c592&q=128k"
        );
        let calls = host.calls();
        let api = calls
            .iter()
            .find(|(method, params)| {
                method == "http.request" && params["url"] == "https://api.example.test/url"
            })
            .expect("script musicUrl request");
        assert_eq!(api.1["method"], "POST");

        let bad_source = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": { "source": "unknown", "info": {} }, "quality": "320k" }),
            )
            .expect_err("unknown source rejected");
        assert!(matches!(bad_source, RuntimeError::Plugin { .. }));
        // 未知音质回退到 128k；http 封面自动升级为 HTTPS。
        let fallback_quality = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": { "source": "kw", "info": { "id": "abc" } }, "quality": "8k" }),
            )
            .expect("unknown quality falls back");
        assert!(
            fallback_quality["url"]
                .as_str()
                .unwrap_or("")
                .ends_with("q=128k")
        );
        let cover = runtime
            .invoke(
                "sources.getCover",
                json!({ "track": { "source": "kw", "info": {} } }),
            )
            .expect("insecure cover upgraded");
        assert_eq!(cover["url"], "https://insecure.example.test/cover.jpg");
    }

    #[test]
    fn lx_compat_aes_128_ecb_matches_reference_vector() {
        let lx_source = r#"
            const { EVENT_NAMES, on, send } = globalThis.lx;
            on(EVENT_NAMES.request, async ({ action }) => {
                if (action === "musicUrl") {
                    const buf = globalThis.lx.utils.crypto.aesEncrypt("hello", "aes-128-ecb", "0123456789abcdef", "");
                    return { url: "https://cdn.example.test/" + globalThis.lx.utils.buffer.bufToString(buf, "hex") };
                }
                return null;
            });
            send(EVENT_NAMES.inited, { status: true, sources: { kw: { name: "kw" } } });
        "#;
        let wrapped = wrap_lx_entry_source(lx_source);
        let mut runtime = runtime_with(RuntimeLimits::default());
        runtime
            .load_plugin("demo.lx.aes", &wrapped, Arc::new(MockHost::default()))
            .expect("lx aes plugin loads");
        let stream = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": { "source": "kw", "info": {} }, "quality": "128k" }),
            )
            .expect("lx aes stream");
        assert_eq!(
            stream["url"],
            "https://cdn.example.test/674c7ef38e78cabd9cec9c125823a639"
        );
    }

    #[test]
    fn ui_render_and_event_roundtrip_updates_view() {
        let plugin = r#"
export default {
  activate() {},
  ui: {
    _count: 0,
    render() {
      return {
        component: "page",
        props: {},
        children: [
          { component: "button", props: { id: "inc", label: "点击 " + this._count }, children: [] }
        ]
      };
    },
    onEvent(event) {
      if (event.nodeId === "inc" && event.event === "click") this._count += 1;
      return { count: this._count };
    }
  }
};
"#;
        let mut runtime = runtime_with(RuntimeLimits::default());
        runtime
            .load_plugin("demo.ui", plugin, Arc::new(MockHost::default()))
            .expect("ui plugin loads");
        let tree = runtime.invoke("ui.render", json!({})).expect("render");
        assert_eq!(tree["children"][0]["props"]["label"], "点击 0");
        let result = runtime
            .invoke(
                "ui.event",
                json!({ "component": "button", "nodeId": "inc", "event": "click" }),
            )
            .expect("event");
        assert_eq!(result["count"], 1);
        let tree = runtime.invoke("ui.render", json!({})).expect("re-render");
        assert_eq!(tree["children"][0]["props"]["label"], "点击 1");
    }

    #[test]
    fn musicfree_compat_wraps_commonjs_and_axios() {
        let source = r#"
            const axios = require("axios");
            const CryptoJS = require("crypto-js");
            module.exports = {
                platform: "demo",
                async search(query, page) {
                    const res = await axios.get("https://api.example.test/search", { params: { q: query, page: page || 1 } });
                    return res.data.items.map((it) => ({
                        id: it.id,
                        title: it.title,
                        artist: "歌手",
                        album: "专辑",
                        artwork: "https://img.example.test/" + it.id + ".jpg",
                        qualitys: ["standard"],
                    }));
                },
                getMediaSource(item, quality) {
                    return "https://cdn.example.test/" + item.id + "?q=" + quality + "&md5=" + CryptoJS.MD5(String(item.id)).toString();
                },
            };
        "#;
        let wrapped = wrap_musicfree_entry_source(source);
        let mut runtime = runtime_with(RuntimeLimits::default());
        let host = Arc::new(MockHost::default());
        runtime
            .load_plugin("demo.musicfree", &wrapped, host.clone())
            .expect("musicfree plugin loads");

        let search = runtime
            .invoke("sources.search", json!({ "query": "Hello", "options": {} }))
            .expect("musicfree search");
        assert_eq!(search["items"][0]["title"], "Hello");
        assert_eq!(search["items"][0]["artist"], "歌手");
        assert_eq!(search["items"][0]["source"], "musicfree");
        let url = search["items"][0]["cover"].as_str().unwrap();
        assert!(url.starts_with("https://img.example.test/"));

        let stream = runtime
            .invoke(
                "sources.getStream",
                json!({ "track": search["items"][0], "quality": "standard" }),
            )
            .expect("musicfree stream");
        assert_eq!(
            stream["url"],
            "https://cdn.example.test/1?q=standard&md5=c4ca4238a0b923820dcc509a6f75849b"
        );
        let calls = host.calls();
        assert_eq!(calls[0].0, "http.request");
        assert_eq!(
            calls[0].1["url"],
            "https://api.example.test/search?q=Hello&page=1"
        );
        assert_eq!(calls[0].1["method"], "GET");
    }
}
