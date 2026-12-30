import { http, credentials, storage, music } from "mytranscript";

const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";
const PROVIDERS = ["netease", "qq"];

function req(method, url, opts = {}) {
  const headers = Object.assign({ "User-Agent": UA }, opts.headers || {});
  return http.request({
    method,
    url,
    headers,
    body: opts.body,
    timeoutMs: opts.timeoutMs || 12000,
    followRedirects: opts.followRedirects !== false,
    responseEncoding: opts.responseEncoding,
  });
}

function jsonBody(res) {
  const raw = typeof res.body === "string" ? res.body : JSON.stringify(res.body || {});
  try { return JSON.parse(raw); } catch (_) { throw new Error("服务返回不是 JSON"); }
}

function parseCookies(header, jar) {
  const map = jar || {};
  if (!header) return map;
  const parts = String(header).split(/\n|,(?=\s*[a-zA-Z_]+=)/);
  for (const part of parts) {
    const pair = part.split(";")[0].trim();
    const i = pair.indexOf("=");
    if (i <= 0) continue;
    const name = pair.slice(0, i).trim();
    const value = pair.slice(i + 1).trim();
    if (name && value) map[name] = value;
  }
  return map;
}

function jarFromCookieHeader(header) {
  const jar = {};
  const text = String(header || "");
  const parts = text.split(";");
  for (let i = 0; i < parts.length; i++) {
    const pair = parts[i].trim();
    const pos = pair.indexOf("=");
    if (pos <= 0) continue;
    const name = pair.slice(0, pos).trim();
    const value = pair.slice(pos + 1).trim();
    if (name && value) jar[name] = value;
  }
  return jar;
}

function cookieString(jar) {
  return Object.keys(jar || {}).map((k) => k + "=" + jar[k]).join("; ");
}

function getAuth(provider) {
  try {
    const raw = credentials.get("auth." + provider);
    if (!raw) return null;
    const obj = typeof raw === "string" ? JSON.parse(raw) : raw;
    if (!obj || !obj.cookie) return null;
    return obj;
  } catch (_) { return null; }
}

function setAuth(provider, value) {
  credentials.set("auth." + provider, JSON.stringify(value));
}

function clearAuth(provider) {
  credentials.delete("auth." + provider);
}

function hash33(text) {
  let h = 0;
  for (let i = 0; i < text.length; i++) h += (h << 5) + text.charCodeAt(i);
  return h & 0x7fffffff;
}

function gtkFromKey(pSkey) {
  let hash = 5381;
  for (let i = 0; i < pSkey.length; i++) hash += (hash << 5) + pSkey.charCodeAt(i);
  return hash & 0x7fffffff;
}

function guid() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  }).toUpperCase();
}

function randomBase62(length) {
  const alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
  let out = "";
  for (let i = 0; i < length; i++) out += alphabet.charAt(Math.floor(Math.random() * alphabet.length));
  return out;
}

function utf8Bytes(text) {
  if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(String(text));
  const out = [];
  const str = String(text);
  for (let i = 0; i < str.length; i++) {
    let c = str.charCodeAt(i);
    if (c < 0x80) out.push(c);
    else if (c < 0x800) { out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f)); }
    else if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
      const c2 = str.charCodeAt(++i);
      const cp = 0x10000 + ((c - 0xd800) << 10) + (c2 - 0xdc00);
      out.push(0xf0 | (cp >> 18), 0x80 | ((cp >> 12) & 0x3f), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
    } else {
      out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
    }
  }
  return new Uint8Array(out);
}

function base64FromBytes(bytes) {
  const table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const has1 = i + 1 < bytes.length;
    const has2 = i + 2 < bytes.length;
    const b1 = has1 ? bytes[i + 1] : 0;
    const b2 = has2 ? bytes[i + 2] : 0;
    out += table.charAt(b0 >> 2);
    out += table.charAt(((b0 & 3) << 4) | (b1 >> 4));
    out += has1 ? table.charAt(((b1 & 15) << 2) | (b2 >> 6)) : "=";
    out += has2 ? table.charAt(b2 & 63) : "=";
  }
  return out;
}

let aesSboxCache = null;
function aesSbox() {
  if (aesSboxCache) return aesSboxCache;
  const mul = (a, b) => {
    let p = 0;
    for (let i = 0; i < 8; i++) {
      if (b & 1) p ^= a;
      const hi = a & 0x80;
      a = (a << 1) & 0xff;
      if (hi) a ^= 0x1b;
      b >>= 1;
    }
    return p;
  };
  const box = new Uint8Array(256);
  for (let x = 0; x < 256; x++) {
    let inv = 0;
    if (x) {
      for (let y = 1; y < 256; y++) {
        if (mul(x, y) === 1) { inv = y; break; }
      }
    }
    const rot = (n) => (((inv << n) | (inv >>> (8 - n))) & 0xff);
    box[x] = (inv ^ rot(1) ^ rot(2) ^ rot(3) ^ rot(4) ^ 0x63) & 0xff;
  }
  aesSboxCache = box;
  return box;
}

function aes128ExpandKey(key) {
  const sbox = aesSbox();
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
      rcon = ((rcon << 1) ^ ((rcon & 0x80) ? 0x1b : 0)) & 0xff;
    }
    w[i] = w[i - 16] ^ t0;
    w[i + 1] = w[i - 15] ^ t1;
    w[i + 2] = w[i - 14] ^ t2;
    w[i + 3] = w[i - 13] ^ t3;
  }
  return w;
}

function aes128EncryptBlock(input, w, sbox) {
  const s = new Uint8Array(16);
  const tmp = new Uint8Array(16);
  for (let i = 0; i < 16; i++) s[i] = input[i] ^ w[i];
  const xtime = (v) => ((v << 1) ^ ((v & 0x80) ? 0x1b : 0)) & 0xff;
  for (let round = 1; round <= 10; round++) {
    for (let i = 0; i < 16; i++) s[i] = sbox[s[i]];
    for (let r = 1; r < 4; r++) {
      for (let c = 0; c < 4; c++) tmp[r + 4 * c] = s[r + 4 * ((c + r) % 4)];
    }
    for (let c = 0; c < 4; c++) tmp[4 * c] = s[4 * c];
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

function aesCbcPkcs7(plainBytes, keyBytes, ivBytes) {
  const pad = 16 - (plainBytes.length % 16);
  const padded = new Uint8Array(plainBytes.length + pad);
  padded.set(plainBytes);
  for (let i = plainBytes.length; i < padded.length; i++) padded[i] = pad;
  const sbox = aesSbox();
  const roundKeys = aes128ExpandKey(keyBytes);
  const out = new Uint8Array(padded.length);
  let prev = ivBytes;
  for (let off = 0; off < padded.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) block[i] = padded[off + i] ^ prev[i];
    const enc = aes128EncryptBlock(block, roundKeys, sbox);
    out.set(enc, off);
    prev = enc;
  }
  return out;
}

function aesEcbPkcs7(plainBytes, keyBytes) {
  const pad = 16 - (plainBytes.length % 16);
  const padded = new Uint8Array(plainBytes.length + pad);
  padded.set(plainBytes);
  for (let i = plainBytes.length; i < padded.length; i++) padded[i] = pad;
  const sbox = aesSbox();
  const roundKeys = aes128ExpandKey(keyBytes);
  const out = new Uint8Array(padded.length);
  for (let off = 0; off < padded.length; off += 16) {
    const block = new Uint8Array(16);
    for (let i = 0; i < 16; i++) block[i] = padded[off + i];
    out.set(aes128EncryptBlock(block, roundKeys, sbox), off);
  }
  return out;
}

function bytesToHexUpper(bytes) {
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += (bytes[i] < 16 ? "0" : "") + bytes[i].toString(16).toUpperCase();
  }
  return out;
}

const MD5_SHIFTS = [
  7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
  5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
  4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
  6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
];
let md5KCache = null;
function md5K() {
  if (md5KCache) return md5KCache;
  const k = new Uint32Array(64);
  for (let i = 0; i < 64; i++) k[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296) >>> 0;
  md5KCache = k;
  return k;
}

function md5Hex(text) {
  const bytes = utf8Bytes(text);
  const len = bytes.length;
  const paddedLen = (((len + 8) >>> 6) + 1) << 6;
  const data = new Uint8Array(paddedLen);
  data.set(bytes);
  data[len] = 0x80;
  const bitLo = (len << 3) >>> 0;
  const bitHi = Math.floor(len / 0x20000000) >>> 0;
  for (let i = 0; i < 4; i++) {
    data[paddedLen - 8 + i] = (bitLo >>> (8 * i)) & 0xff;
    data[paddedLen - 4 + i] = (bitHi >>> (8 * i)) & 0xff;
  }
  let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
  const k = md5K();
  const m = new Uint32Array(16);
  for (let off = 0; off < paddedLen; off += 64) {
    for (let i = 0; i < 16; i++) {
      const p = off + i * 4;
      m[i] = (data[p] | (data[p + 1] << 8) | (data[p + 2] << 16) | (data[p + 3] << 24)) >>> 0;
    }
    let A = a0, B = b0, C = c0, D = d0;
    for (let i = 0; i < 64; i++) {
      let F, g;
      if (i < 16) { F = (B & C) | (~B & D); g = i; }
      else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16; }
      else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16; }
      else { F = C ^ (B | ~D); g = (7 * i) % 16; }
      F = F >>> 0;
      const sum = (A + F + k[i] + m[g]) >>> 0;
      const s = MD5_SHIFTS[(i >> 4) * 16 + (i % 4)];
      const rot = ((sum << s) | (sum >>> (32 - s))) >>> 0;
      const oldD = D;
      D = C;
      C = B;
      B = (B + rot) >>> 0;
      A = oldD;
    }
    a0 = (a0 + A) >>> 0;
    b0 = (b0 + B) >>> 0;
    c0 = (c0 + C) >>> 0;
    d0 = (d0 + D) >>> 0;
  }
  const out = new Uint8Array(16);
  const words = [a0, b0, c0, d0];
  for (let w = 0; w < 4; w++) {
    for (let i = 0; i < 4; i++) out[w * 4 + i] = (words[w] >>> (8 * i)) & 0xff;
  }
  let hex = "";
  for (let i = 0; i < out.length; i++) hex += (out[i] < 16 ? "0" : "") + out[i].toString(16);
  return hex;
}

const WEAPI_PRESET_KEY = utf8Bytes("0CoJUm6Qyw8W8jud");
const WEAPI_IV = utf8Bytes("0102030405060708");
const EAPI_KEY = utf8Bytes("e82ckenh8dichen8");
const NETEASE_APP_VER = "3.1.17.204416";
const NETEASE_APP_OSVER = "Microsoft-Windows-10-Professional-build-19045-64bit";
const NETEASE_APP_UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/" + NETEASE_APP_VER;
const NETEASE_DEVICE_COOKIE_KEYS = {
  os: true,
  appver: true,
  osver: true,
  channel: true,
  deviceId: true,
  versioncode: true,
  resolution: true,
};

function eapiEncrypt(path, payload) {
  const data = JSON.stringify(payload || {});
  const apiPath = String(path).replace("/eapi", "/api");
  const digest = md5Hex("nobody" + apiPath + "use" + data + "md5forencrypt");
  const message = apiPath + "-36cd479b6b5-" + data + "-36cd479b6b5-" + digest;
  return bytesToHexUpper(aesEcbPkcs7(utf8Bytes(message), EAPI_KEY));
}

function randomDeviceId() {
  const alphabet = "0123456789ABCDEF";
  let out = "";
  for (let i = 0; i < 52; i++) out += alphabet.charAt(Math.floor(Math.random() * 16));
  return out;
}

function neteaseEapiHeader(jar, deviceId) {
  const snapshot = cleanJar(jar);
  const id = String(deviceId || snapshot.deviceId || randomDeviceId());
  const now = Date.now();
  return {
    os: snapshot.os || "pc",
    appver: snapshot.appver || NETEASE_APP_VER,
    osver: snapshot.osver || NETEASE_APP_OSVER,
    channel: snapshot.channel || "netease",
    deviceId: id,
    versioncode: snapshot.versioncode || "140",
    resolution: snapshot.resolution || "1920x1080",
    mobilename: "",
    buildver: String(Math.floor(now / 1000)),
    __csrf: "",
    requestId: now + "_" + String(now % 1000).padStart(4, "0"),
  };
}

function stripNeteaseDeviceCookies(jar) {
  const out = {};
  Object.keys(jar || {}).forEach((key) => {
    if (!NETEASE_DEVICE_COOKIE_KEYS[key]) out[key] = jar[key];
  });
  return cleanJar(out);
}
const WEAPI_RSA_MODULUS = BigInt("0x00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7");
const WEAPI_RSA_EXPONENT = 65537n;

function modPow(base, exp, mod) {
  let result = 1n;
  let b = base % mod;
  let e = exp;
  while (e > 0n) {
    if ((e & 1n) === 1n) result = (result * b) % mod;
    b = (b * b) % mod;
    e >>= 1n;
  }
  return result;
}

function weapiRsaEncrypt(secretKey) {
  const reversed = secretKey.split("").reverse().join("");
  const bytes = utf8Bytes(reversed);
  let hex = "";
  for (let i = 0; i < bytes.length; i++) hex += bytes[i].toString(16).padStart(2, "0");
  const value = BigInt("0x" + hex);
  return modPow(value, WEAPI_RSA_EXPONENT, WEAPI_RSA_MODULUS).toString(16).padStart(256, "0");
}

function weapiEncrypt(payload) {
  const text = JSON.stringify(payload);
  const secretKey = randomBase62(16);
  const first = base64FromBytes(aesCbcPkcs7(utf8Bytes(text), WEAPI_PRESET_KEY, WEAPI_IV));
  const encText = base64FromBytes(aesCbcPkcs7(utf8Bytes(first), utf8Bytes(secretKey), WEAPI_IV));
  return { params: encText, encSecKey: weapiRsaEncrypt(secretKey) };
}

function headerValue(res, name) {
  const headers = (res && res.headers) || {};
  const target = String(name || "").toLowerCase();
  const keys = Object.keys(headers);
  for (let i = 0; i < keys.length; i++) {
    if (keys[i].toLowerCase() === target) return String(headers[keys[i]] || "");
  }
  return "";
}

function mergeResponseCookies(res, jar) {
  const raw = headerValue(res, "set-cookie");
  if (raw) parseCookies(raw, jar);
  return jar;
}

function cleanJar(jar) {
  const out = {};
  Object.keys(jar || {}).forEach((key) => {
    const name = String(key || "").trim();
    const value = jar[key] === undefined || jar[key] === null ? "" : String(jar[key]).trim();
    if (!name || !value) return;
    if (!/^[A-Za-z0-9_.-]+$/.test(name)) return;
    out[name] = value;
  });
  return out;
}

function neteaseCookieHeader(jar, extras) {
  const merged = Object.assign({}, cleanJar(jar));
  const extra = extras || {};
  Object.keys(extra).forEach((k) => { if (extra[k]) merged[k] = extra[k]; });
  return cookieString(merged);
}

function neteaseWeapiPost(path, params, jar, extraHeaders, timeoutMs) {
  const encrypted = weapiEncrypt(params || {});
  const body = "params=" + encodeURIComponent(encrypted.params) + "&encSecKey=" + encodeURIComponent(encrypted.encSecKey);
  const csrf = (jar && jar.__csrf) || "";
  const sep = path.indexOf("?") >= 0 ? "&" : "?";
  const url = "https://music.163.com" + path + sep + "csrf_token=" + encodeURIComponent(csrf) + "&_=" + Date.now();
  const headers = Object.assign({
    Referer: "https://music.163.com/",
    "Content-Type": "application/x-www-form-urlencoded",
    Cookie: neteaseCookieHeader(jar, { os: "pc", appver: "8.10.35" }),
  }, extraHeaders || {});
  return req("POST", url, { headers, body, timeoutMs: timeoutMs || 12000 });
}

function neteaseEapiPost(path, payload, jar, timeoutMs) {
  const encrypted = eapiEncrypt(path, payload);
  const body = "params=" + encodeURIComponent(encrypted);
  const headers = {
    Accept: "*/*",
    "Accept-Language": "zh-CN,zh-Hans;q=0.9",
    Referer: "https://music.163.com/",
    Origin: "https://music.163.com",
    "Content-Type": "application/x-www-form-urlencoded",
    "User-Agent": NETEASE_APP_UA,
    Cookie: cookieString(cleanJar(jar)),
  };
  return req("POST", "https://interface.music.163.com" + path, { headers, body, timeoutMs: timeoutMs || 12000 });
}

function neteaseApiGet(path, jar, extraHeaders) {
  const headers = Object.assign({
    Referer: "https://music.163.com/",
    Cookie: neteaseCookieHeader(jar, { os: "pc" }),
  }, extraHeaders || {});
  return req("GET", "https://music.163.com" + path + (path.indexOf("?") >= 0 ? "&" : "?") + "_=" + Date.now(), { headers });
}

function safeDurationSeconds(v) {
  const n = Number(v);
  if (!isFinite(n) || n <= 0) return 0;
  return n > 10000 ? Math.round(n / 1000) : Math.round(n);
}

function neteaseTrack(s) {
  const id = String(s.id || "");
  if (!id) return null;
  const artists = Array.isArray(s.ar) ? s.ar : (Array.isArray(s.artists) ? s.artists : []);
  const singer = artists.map((a) => (a && (a.name || "")) || "").filter(Boolean).join(" / ");
  const album = (s.al && s.al.name) || (s.album && s.album.name) || "";
  const coverRaw = (s.al && s.al.picUrl) || (s.album && s.album.picUrl) || "";
  const cover = coverRaw.startsWith("http://") ? "https://" + coverRaw.slice(7) : coverRaw;
  const duration = safeDurationSeconds(s.dt || s.duration);
  const name = s.name || "";
  const albumId = String((s.al && s.al.id) || (s.album && s.album.id) || "");
  return {
    id: "wy:" + id,
    source: "wy",
    provider: "netease",
    info: { id, songmid: id, name, singer, albumName: album, albumId, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

function qqTrack(s) {
  const mid = String(s.mid || s.songmid || s.smid || "");
  if (!mid) return null;
  const singers = Array.isArray(s.singer) ? s.singer : [];
  let singer = singers.map((a) => (a && (a.name || "")) || "").filter(Boolean).join(" / ");
  if (!singer) singer = String(s.singer || s.singername || s.singerName || s.singer_name || "");
  const album = (s.album && s.album.name) || s.albumname || s.albumName || "";
  const albumMid = (s.album && s.album.mid) || s.albummid || s.albumMid || "";
  const name = s.name || s.title || s.songname || s.songName || "";
  const duration = safeDurationSeconds(s.interval);
  const cover = albumMid ? "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg" : "";
  return {
    id: "tx:" + mid,
    source: "tx",
    provider: "qq",
    info: { songmid: mid, mid, strMediaMid: mid, name, singer, albumName: album, interval: String(duration) },
    title: name,
    artist: singer,
    album,
    coverUrl: cover,
    duration,
  };
}

function accountFromNeteasePayload(data) {
  if (!data || !data.account || !data.account.id) throw new Error("网易云登录状态已失效");
  const profile = data.profile || {};
  return {
    provider: "netease",
    loggedIn: true,
    uid: String(data.account.id),
    nickname: profile.nickname || ("用户 " + data.account.id),
    avatarUrl: profile.avatarUrl || "",
  };
}

async function fetchNeteaseAccount(cookie) {
  const jar = jarFromCookieHeader(cookie);
  let firstError = null;
  try {
    const res = await req("GET", "https://music.163.com/api/nuser/account/get?_=" + Date.now(), {
      headers: { Referer: "https://music.163.com/", Cookie: neteaseCookieHeader(jar, { os: "pc" }) },
      timeoutMs: 6000,
    });
    if (res.status < 200 || res.status >= 300) throw new Error("网易云账号接口返回 " + res.status);
    return accountFromNeteasePayload(jsonBody(res));
  } catch (err) {
    firstError = err;
  }
  try {
    const res = await neteaseWeapiPost("/weapi/w/nuser/account/get", {}, jar, {}, 6000);
    if (res.status < 200 || res.status >= 300) throw new Error("网易云账号接口返回 " + res.status);
    return accountFromNeteasePayload(jsonBody(res));
  } catch (_) {
    throw firstError || new Error("网易云账号校验失败");
  }
}

function qqUinFromCookie(jar) {
  let uin = jar.uin || jar.p_uin || jar.loginUin || "";
  return String(uin).replace(/^o/, "");
}

async function neteaseQrApp() {
  const deviceId = randomDeviceId();
  const jar = {
    os: "pc",
    appver: NETEASE_APP_VER,
    osver: NETEASE_APP_OSVER,
    channel: "netease",
    deviceId,
    versioncode: "140",
    resolution: "1920x1080",
  };
  const res = await neteaseEapiPost(
    "/eapi/login/qrcode/unikey",
    { type: 3, header: neteaseEapiHeader(jar, deviceId) },
    jar,
  );
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error(String(data.message || data.msg || "网易云没有返回二维码 key"));
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "app", deviceId };
}

async function neteaseQrWeapi() {
  const jar = {};
  const res = await neteaseWeapiPost("/weapi/login/qrcode/unikey", { type: 1, noCheckToken: true }, jar, { "x-loginmethod": "QrCode" });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error("网易云没有返回二维码 key");
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "weapi" };
}

async function neteaseQrApi() {
  const jar = {};
  const res = await neteaseApiGet("/api/login/qrcode/unikey?type=1", jar, { "Content-Type": "application/x-www-form-urlencoded" });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云二维码接口返回 " + res.status);
  const data = jsonBody(res);
  const key = String(data.unikey || "");
  if (!key) throw new Error("网易云没有返回二维码 key");
  mergeResponseCookies(res, jar);
  return { key, jar: cleanJar(jar), channel: "api" };
}

async function neteaseLoginQr() {
  let created;
  let firstError = null;
  try {
    // 客户端（EAPI）通道不需要易盾设备令牌，扫码后状态回报最稳定，优先使用。
    created = await neteaseQrApp();
  } catch (err) {
    firstError = err;
    try {
      created = await neteaseQrWeapi();
    } catch (weapiError) {
      try {
        created = await neteaseQrApi();
      } catch (apiError) {
        throw apiError || weapiError || firstError;
      }
    }
  }
  const jar = cleanJar(created.jar);
  const pending = {
    key: created.key,
    jar,
    cookie: cookieString(jar),
    channel: created.channel,
    deviceId: created.deviceId || jar.deviceId || "",
    chainId: created.channel === "weapi" ? "v1_" + randomBase62(16) + "_web_login_" + Date.now() : "",
    createdAt: Date.now(),
    glitches: 0,
    confirmed: 0,
  };
  storage.set("login.netease", pending);
  const qrUrl = "https://music.163.com/login?codekey=" + encodeURIComponent(created.key);
  return {
    provider: "netease",
    kind: "url",
    imageUrl: "https://api.qrserver.com/v1/create-qr-code/?size=240x240&data=" + encodeURIComponent(qrUrl),
    url: qrUrl,
    key: created.key,
    tip: "使用网易云音乐 App 扫码登录",
  };
}

function loadNeteasePending(payload) {
  let raw = null;
  try { raw = storage.get("login.netease"); } catch (_) { return null; }
  if (!raw) return null;
  let pending;
  try { pending = typeof raw === "string" ? JSON.parse(raw) : raw; } catch (_) { return null; }
  if (!pending || !pending.key) return null;
  if (!pending.jar) pending.jar = jarFromCookieHeader(pending.cookie || "");
  pending.jar = cleanJar(pending.jar);
  if (!pending.channel) pending.channel = "api";
  if (!pending.deviceId) pending.deviceId = pending.jar.deviceId || "";
  pending.glitches = Number(pending.glitches) || 0;
  pending.confirmed = Number(pending.confirmed) || 0;
  const requestKey = String((payload && payload.key) || "");
  if (requestKey && requestKey !== String(pending.key)) return { stale: true };
  return pending;
}

async function buildNeteaseAuth(jar) {
  const clean = stripNeteaseDeviceCookies(jar);
  const cookie = cookieString(clean) + (Object.keys(clean).length ? "; os=pc; appver=8.10.35" : "os=pc; appver=8.10.35");
  let account = null;
  let warning = "";
  try {
    account = await fetchNeteaseAccount(cookie);
  } catch (err) {
    warning = String((err && err.message) || err);
  }
  if (!account) {
    account = { provider: "netease", loggedIn: true, uid: "", nickname: "网易云音乐用户", avatarUrl: "" };
  }
  const auth = {
    cookie,
    jar: clean,
    uid: account.uid || "",
    nickname: account.nickname || "网易云音乐用户",
    avatarUrl: account.avatarUrl || "",
  };
  setAuth("netease", auth);
  return { auth, account, warning };
}

async function pollNetease(payload) {
  const pending = loadNeteasePending(payload);
  if (!pending) return { state: "expired" };
  if (pending.stale) return { state: "stale" };
  let res;
  let data;
  try {
    if (pending.channel === "app") {
      const header = neteaseEapiHeader(pending.jar, pending.deviceId);
      res = await neteaseEapiPost(
        "/eapi/login/qrcode/client/login",
        { key: pending.key, type: 3, header },
        pending.jar,
      );
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    } else if (pending.channel === "weapi") {
      const weapiHeaders = { "x-loginmethod": "QrCode" };
      if (pending.chainId) weapiHeaders["x-login-chain-id"] = pending.chainId;
      res = await neteaseWeapiPost(
        "/weapi/login/qrcode/client/login",
        { type: 1, noCheckToken: true, key: pending.key },
        pending.jar,
        weapiHeaders,
      );
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    } else {
      res = await req("GET", "https://music.163.com/api/login/qrcode/client/login?type=1&key=" +
        encodeURIComponent(pending.key) + "&_=" + Date.now(), {
        headers: {
          Referer: "https://music.163.com/",
          Cookie: neteaseCookieHeader(pending.jar, { os: "pc" }),
          "Cache-Control": "no-cache, no-store",
          Pragma: "no-cache",
        },
      });
      if (res.status < 200 || res.status >= 300) throw new Error("网易云登录状态接口返回 " + res.status);
      data = jsonBody(res);
    }
  } catch (err) {
    pending.glitches += 1;
    if (pending.glitches <= 8) {
      storage.set("login.netease", pending);
      return { state: "retry", message: "网络波动，正在重试…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: String((err && err.message) || err || "网易云登录状态查询失败") };
  }
  const code = Number(data.code || 0);
  if (code === 800) {
    storage.set("login.netease", null);
    return { state: "expired" };
  }
  if (code === 801) {
    pending.glitches = 0;
    pending.confirmed = 0;
    storage.set("login.netease", pending);
    return { state: "waiting" };
  }
  if (code === 802) {
    pending.glitches = 0;
    storage.set("login.netease", pending);
    return { state: "scanned" };
  }
  if (code === -462 || code === -460 || code === 8810 || code === 8821) {
    storage.set("login.netease", null);
    return { state: "error", message: "网易云拒绝了本次登录请求（" + code + "），请稍后重新扫码" };
  }
  if (code !== 803) {
    pending.glitches += 1;
    if (pending.glitches <= 8) {
      storage.set("login.netease", pending);
      return { state: "retry", message: "登录状态同步中，正在重试…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: "网易云登录状态异常（" + (code || "未知") + "）：" + String(data.message || data.msg || "") };
  }
  const jar = Object.assign({}, pending.jar);
  mergeResponseCookies(res, jar);
  const refreshToken = headerValue(res, "x-refresh-token") || String(data.refreshToken || data.refresh_token || "");
  if (!jar.MUSIC_U && refreshToken) jar.MUSIC_U = refreshToken;
  if (!jar.MUSIC_U) {
    pending.confirmed += 1;
    pending.jar = cleanJar(jar);
    pending.cookie = cookieString(pending.jar);
    if (pending.confirmed < 3) {
      storage.set("login.netease", pending);
      return { state: "scanned", message: "已确认登录，正在获取登录凭据…" };
    }
    storage.set("login.netease", null);
    return { state: "error", message: "登录已确认，但没有拿到网易云登录凭据，请重新扫码" };
  }
  const built = await buildNeteaseAuth(jar);
  storage.set("login.netease", null);
  return { state: "success", account: built.account, warning: built.warning || undefined };
}

async function qqLoginQr() {
  const url = "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4&t=" +
    Date.now() + "&daid=383&pt_3rd_aid=100497308&u1=" + encodeURIComponent("https://graph.qq.com/oauth2.0/login_jump");
  const res = await req("GET", url, {
    headers: { Referer: "https://y.qq.com/" },
    responseEncoding: "base64",
  });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐二维码接口返回 " + res.status);
  const jar = {};
  mergeResponseCookies(res, jar);
  const qrsig = jar.qrsig || "";
  if (!qrsig) throw new Error("QQ 音乐没有返回 qrsig");
  const b64 = res.bodyBase64 || "";
  if (!b64) throw new Error("QQ 音乐二维码图片为空");
  const ptqrtoken = hash33(qrsig);
  storage.set("login.qq", { qrsig, ptqrtoken, jar: cleanJar(jar), createdAt: Date.now(), glitches: 0 });
  return {
    provider: "qq",
    kind: "image",
    imageData: "data:image/png;base64," + b64,
    key: String(ptqrtoken),
    tip: "使用 QQ 扫码登录",
  };
}

function parsePtuiCb(text) {
  const match = String(text || "").match(/ptuiCB\(\s*'([^']*)'\s*,\s*'([^']*)'\s*,\s*'([^']*)'\s*,\s*'([^']*)'\s*,\s*'([^']*)'(?:\s*,\s*'([^']*)')?/);
  if (!match) return null;
  return { code: match[1], code2: match[2], url: match[3], code4: match[4], message: match[5], nickname: match[6] || "" };
}

function findValueDeep(value, names) {
  if (!value || typeof value !== "object") return "";
  for (let i = 0; i < names.length; i++) {
    const found = value[names[i]];
    if (typeof found === "string" && found) return found;
    if (typeof found === "number" && isFinite(found)) return found;
  }
  const keys = Object.keys(value);
  for (let i = 0; i < keys.length; i++) {
    const found = findValueDeep(value[keys[i]], names);
    if (found !== "") return found;
  }
  return "";
}

function qqExpiryFromCredential(credential) {
  const createdAt = Number(credential && credential.musickeyCreateTime) || 0;
  const lifetime = Number(credential && credential.keyExpiresIn) || 0;
  const now = Date.now();
  if (createdAt > 0 && lifetime > 0) {
    const expiresAt = createdAt > 100000000000 ? createdAt + lifetime * 1000 : createdAt * 1000 + lifetime * 1000;
    if (expiresAt > now + 60 * 60 * 1000 && expiresAt <= now + 7 * 24 * 60 * 60 * 1000) return expiresAt;
  }
  return now + 24 * 60 * 60 * 1000;
}

function loadQqPending(payload) {
  let raw = null;
  try { raw = storage.get("login.qq"); } catch (_) { return null; }
  if (!raw) return null;
  let pending;
  try { pending = typeof raw === "string" ? JSON.parse(raw) : raw; } catch (_) { return null; }
  if (!pending || !pending.qrsig || !pending.ptqrtoken) return null;
  if (!pending.jar) pending.jar = jarFromCookieHeader(pending.cookie || "");
  pending.jar = cleanJar(pending.jar);
  pending.glitches = Number(pending.glitches) || 0;
  const requestKey = String((payload && payload.key) || "");
  if (requestKey && requestKey !== String(pending.ptqrtoken)) return { stale: true };
  return pending;
}

async function pollQq(payload) {
  const pending = loadQqPending(payload);
  if (!pending) return { state: "expired" };
  if (pending.stale) return { state: "stale" };
  const jar = cleanJar(pending.jar);
  jar.qrsig = pending.qrsig;
  const now = Date.now();
  const url = "https://ssl.ptlogin2.qq.com/ptqrlogin?u1=" + encodeURIComponent("https://graph.qq.com/oauth2.0/login_jump") +
    "&ptqrtoken=" + pending.ptqrtoken +
    "&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052&action=0-0-" + now +
    "&js_ver=23111510&js_type=1&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308&pt_js_version=v1.48.1&_=" + now;
  let res;
  let text;
  try {
    res = await req("GET", url, { headers: { Referer: "https://xui.ptlogin2.qq.com/", Cookie: cookieString(jar) } });
    if (res.status < 200 || res.status >= 300) throw new Error("QQ 登录状态接口返回 " + res.status);
    text = String(res.body || "");
    mergeResponseCookies(res, jar);
  } catch (err) {
    pending.glitches += 1;
    pending.jar = cleanJar(jar);
    if (pending.glitches <= 8) {
      storage.set("login.qq", pending);
      return { state: "retry", message: "网络波动，正在重试…" };
    }
    storage.set("login.qq", null);
    return { state: "error", message: String((err && err.message) || err || "QQ 登录状态查询失败") };
  }
  pending.jar = cleanJar(jar);
  const cb = parsePtuiCb(text);
  let status = "";
  if (cb) {
    if (cb.code === "66") status = "waiting";
    else if (cb.code === "67") status = "scanned";
    else if (cb.code === "65") {
      storage.set("login.qq", null);
      return { state: "expired" };
    } else if (cb.code === "0") status = "success";
    else {
      storage.set("login.qq", null);
      return { state: "error", message: "QQ 登录失败：" + (cb.message || ("错误码 " + cb.code)) };
    }
  } else {
    if (text.indexOf("已失效") >= 0) {
      storage.set("login.qq", null);
      return { state: "expired" };
    }
    if (text.indexOf("登录成功") >= 0) status = "success";
    else if (text.indexOf("已扫描") >= 0 || text.indexOf("正在确认") >= 0) status = "scanned";
    else status = "waiting";
  }
  if (status !== "success") {
    pending.glitches = 0;
    storage.set("login.qq", pending);
    return { state: status, message: status === "scanned" ? "已扫码，请在手机上确认" : "" };
  }
  const checkUrl = cb && cb.url ? cb.url : ((text.match(/'((?:https?|ftp):\/\/[^']+)'/) || [])[1] || "");
  if (!checkUrl || checkUrl.indexOf("https://") !== 0) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录检查缺少跳转地址" };
  }
  const checkRes = await req("GET", checkUrl, {
    headers: { Cookie: cookieString(jar), Referer: "https://xui.ptlogin2.qq.com/" },
    followRedirects: false,
  });
  mergeResponseCookies(checkRes, jar);
  const pSkey = jar.p_skey || "";
  if (!pSkey) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录缺少 p_skey" };
  }
  const gtk = gtkFromKey(pSkey);
  const fields = {
    response_type: "code",
    client_id: "100497308",
    redirect_uri: "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/",
    scope: "get_user_info,get_app_friends",
    state: "state",
    switch: "",
    from_ptlogin: "1",
    src: "1",
    update_auth: "1",
    openapi: "1010_1030",
    g_tk: String(gtk),
    auth_time: new Date().toString(),
    ui: guid(),
  };
  const body = Object.keys(fields).map((k) => encodeURIComponent(k) + "=" + encodeURIComponent(fields[k])).join("&");
  const authRes = await req("POST", "https://graph.qq.com/oauth2.0/authorize", {
    headers: {
      Cookie: cookieString(jar),
      Referer: "https://graph.qq.com/",
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body,
    followRedirects: false,
  });
  mergeResponseCookies(authRes, jar);
  const location = headerValue(authRes, "location");
  if (!location) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 授权没有返回跳转" };
  }
  const codeMatch = location.match(/[?&]code=([^&]+)/);
  if (!codeMatch) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 授权码解析失败" };
  }
  const code = decodeURIComponent(codeMatch[1]);
  const fcgBody = JSON.stringify({
    comm: { g_tk: gtk, platform: "yqq", ct: 24, cv: 0 },
    req: { module: "QQConnectLogin.LoginServer", method: "QQLogin", param: { code } },
  });
  const loginRes = await req("POST", "https://u.y.qq.com/cgi-bin/musicu.fcg", {
    headers: {
      Cookie: cookieString(jar),
      Referer: "https://y.qq.com/",
      "Content-Type": "application/x-www-form-urlencoded",
    },
    body: fcgBody,
  });
  mergeResponseCookies(loginRes, jar);
  let parsed = null;
  try { parsed = JSON.parse(String(loginRes.body || "")); } catch (_) {}
  if (parsed) {
    const globalCode = parsed.code === undefined ? 0 : Number(parsed.code);
    const reqCode = parsed.req && parsed.req.code !== undefined ? Number(parsed.req.code) : 0;
    if (globalCode !== 0 || reqCode !== 0) {
      storage.set("login.qq", null);
      return { state: "error", message: "QQ 音乐登录被拒绝（" + (reqCode || globalCode || "未知") + "）" };
    }
  }
  const loginData = parsed && parsed.req && parsed.req.data ? parsed.req.data : (parsed || {});
  const euin = String(findValueDeep(parsed || {}, ["euin", "encryptUin", "encrypt_uin"]) || "");
  const uin = qqUinFromCookie(jar) || String(findValueDeep(loginData, ["musicid", "str_musicid"]) || "");
  if (!uin) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录没有返回 uin" };
  }
  const credential = {
    musicid: String(findValueDeep(loginData, ["musicid", "str_musicid"]) || uin),
    str_musicid: String(findValueDeep(loginData, ["str_musicid", "musicid"]) || uin),
    musickey: String(findValueDeep(loginData, ["musickey", "musicKey"]) || ""),
    refresh_key: String(findValueDeep(loginData, ["refresh_key", "refreshKey"]) || ""),
    refresh_token: String(findValueDeep(loginData, ["refresh_token", "refreshToken"]) || ""),
    encryptUin: String(findValueDeep(loginData, ["encryptUin", "encrypt_uin", "euin"]) || euin),
    loginType: Number(findValueDeep(loginData, ["loginType"]) || 2),
    musickeyCreateTime: Number(findValueDeep(loginData, ["musickeyCreateTime"]) || 0),
    keyExpiresIn: Number(findValueDeep(loginData, ["keyExpiresIn"]) || 0),
    openid: String(findValueDeep(loginData, ["openid"]) || ""),
    unionid: String(findValueDeep(loginData, ["unionid"]) || ""),
  };
  const key = jar.qqmusic_key || jar.qm_keyst || credential.musickey || jar.p_skey || "";
  if (!key) {
    storage.set("login.qq", null);
    return { state: "error", message: "QQ 登录没有返回音乐登录凭证" };
  }
  jar.uin = jar.uin || uin;
  jar.qqmusic_uin = jar.qqmusic_uin || uin;
  jar.qm_keyst = jar.qm_keyst || key;
  jar.qqmusic_key = jar.qqmusic_key || key;
  if (credential.encryptUin) jar.euin = credential.encryptUin;
  if (!credential.musickey) credential.musickey = key;
  const clean = cleanJar(jar);
  const cookie = cookieString(clean);
  const account = {
    provider: "qq",
    loggedIn: true,
    uid: uin,
    nickname: cb && cb.nickname ? cb.nickname : ("QQ " + uin),
    avatarUrl: "https://q1.qlogo.cn/g?b=qq&nk=" + encodeURIComponent(uin) + "&s=100",
  };
  setAuth("qq", {
    cookie,
    jar: clean,
    uid: uin,
    gtk: gtkFromKey(key),
    nickname: account.nickname,
    avatarUrl: account.avatarUrl,
    credential,
    expiresAt: qqExpiryFromCredential(credential),
  });
  storage.set("login.qq", null);
  return { state: "success", account };
}

function neteasePlaylistKind(p, auth) {
  const uid = String((auth && auth.uid) || "");
  const creatorId = p && p.creator && p.creator.userId !== undefined ? String(p.creator.userId) : "";
  if (Number(p && p.specialType) === 5) return "favorite";
  if (p && p.subscribed) return "subscribed";
  if (creatorId && uid && creatorId !== uid) return "subscribed";
  return "created";
}

function neteasePlaylistItem(p, auth) {
  return {
    id: String(p.id),
    provider: "netease",
    name: p.name || "未命名歌单",
    coverUrl: coverHttps(p.coverImgUrl),
    trackCount: Number(p.trackCount) || 0,
    creator: (p.creator && p.creator.nickname) || "",
    kind: neteasePlaylistKind(p, auth),
  };
}

async function neteasePlaylists(auth) {
  const limit = 100;
  const out = [];
  const seen = {};
  for (let page = 0; page < 50; page++) {
    const offset = page * limit;
    const res = await req("GET", "https://music.163.com/api/user/playlist?uid=" + encodeURIComponent(auth.uid) +
      "&limit=" + limit + "&offset=" + offset + "&includeVideo=true&_=" + Date.now(), {
      headers: { Referer: "https://music.163.com/", Cookie: auth.cookie },
    });
    if (res.status < 200 || res.status >= 300) {
      if (page === 0) throw new Error("网易云歌单接口返回 " + res.status);
      break;
    }
    let data;
    try { data = jsonBody(res); } catch (_) { if (page === 0) throw new Error("网易云歌单返回格式异常"); break; }
    const list = Array.isArray(data.playlist) ? data.playlist : [];
    if (!list.length) break;
    for (let i = 0; i < list.length; i++) {
      const item = neteasePlaylistItem(list[i], auth);
      if (!item.id || seen[item.id]) continue;
      seen[item.id] = true;
      out.push(item);
    }
    if (list.length < limit) break;
  }
  return out;
}

function qqCookieHeader(auth) {
  if (!auth) return "";
  if (auth.cookie) return auth.cookie;
  return cookieString(cleanJar(auth.jar || parseCookies("", {})));
}

function qqAuthJar(auth) {
  const jar = auth && auth.jar ? cleanJar(auth.jar) : jarFromCookieHeader((auth && auth.cookie) || "");
  return jar;
}

function qqPlaylistItem(p, auth, fallbackKind) {
  const dissid = Number(p.dissid || p.dissId || p.disstid || 0);
  const tid = Number(p.tid || 0);
  const dirid = Number(p.dirid || p.dirId || 0);
  let id = "";
  if (dissid > 0) id = String(dissid);
  else if (tid > 0) id = String(tid);
  else if (dirid > 0) id = "profile:dir:" + dirid;
  let cover = p.logo || p.diss_cover || p.dissCover || p.picUrl || "";
  cover = coverHttps(cover);
  return {
    id,
    provider: "qq",
    name: p.dissname || p.diss_name || p.dissName || p.dirName || p.name || "未命名歌单",
    coverUrl: cover,
    trackCount: Number(p.songnum || p.song_cnt || p.song_count || p.songNum || p.total_song_num || p.songNum) || 0,
    creator: (p.nick || p.nickname) || (auth && auth.nickname) || "",
    kind: fallbackKind || (p.dissid ? "subscribed" : "created"),
  };
}

async function qqProfileOrderPlaylists(auth, offset, limit) {
  const uin = String(auth.uid || "");
  const url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json&needNewCode=0" +
    "&loginUin=" + encodeURIComponent(uin) + "&hostUin=0&notice=0&g_tk=5381&ct=20&cid=205360956&userid=" + encodeURIComponent(uin) +
    "&reqtype=3&sin=" + offset + "&ein=" + (offset + limit - 1) + "&source=myMusic&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(auth) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐收藏歌单返回 " + res.status);
  let body;
  try { body = jsonBody(res); } catch (_) { return []; }
  const root = (body && body.data) || body || {};
  const raw = root.cdlist || root.disslist || root.dissList || root.v_playlist || [];
  return (Array.isArray(raw) ? raw : []).map((p) => qqPlaylistItem(p, auth, "subscribed")).filter((p) => p.id);
}

async function qqProfileOrderSongs(auth, offset, limit) {
  const uin = String(auth.uid || "");
  const url = "https://c.y.qq.com/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json&needNewCode=0" +
    "&loginUin=" + encodeURIComponent(uin) + "&hostUin=0&notice=0&g_tk=5381&ct=20&cid=205360956&userid=" + encodeURIComponent(uin) +
    "&reqtype=1&sin=" + offset + "&ein=" + (offset + limit - 1) + "&source=myMusic&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(auth) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐喜欢歌曲返回 " + res.status);
  let body;
  try { body = jsonBody(res); } catch (_) { return { total: 0, items: [] }; }
  const root = (body && body.data) || body || {};
  const raw = root.songlist || root.songList || [];
  const items = (Array.isArray(raw) ? raw : []).map((item) => qqTrack(item && item.data ? item.data : item)).filter(Boolean);
  return { total: Number(root.totalsong || root.total_song_num || root.totalSong || 0) || items.length, items };
}

async function qqPlaylists(auth) {
  let current = auth;
  try { current = await qqAuthWithRefresh(auth); } catch (_) { current = auth; }
  const out = [];
  const seen = {};
  const add = (p) => {
    if (!p || !p.id || seen[p.id]) return false;
    seen[p.id] = true;
    out.push(p);
    return true;
  };
  try {
    const fav = await qqProfileOrderSongs(current, 0, 1);
    if (fav.total > 0) {
      add({
        id: "profile:favorites",
        provider: "qq",
        name: "我喜欢的歌曲",
        coverUrl: fav.items[0] ? fav.items[0].coverUrl : "",
        trackCount: fav.total,
        creator: current.nickname || current.uid || "",
        kind: "favorite",
      });
    }
  } catch (_) {}
  const uin = encodeURIComponent(current.uid);
  let offset = 0;
  const pageSize = 100;
  for (let page = 0; page < 10; page++) {
    const url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=" + uin +
      "&sin=" + offset + "&size=" + pageSize + "&g_tk=" + encodeURIComponent(String(current.gtk || 5381)) +
      "&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&_=" + Date.now();
    const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(current) } });
    if (res.status < 200 || res.status >= 300) {
      if (page === 0) throw new Error("QQ 音乐歌单接口返回 " + res.status);
      break;
    }
    let data;
    try { data = jsonBody(res); } catch (_) { if (page === 0) throw new Error("QQ 音乐歌单返回格式异常"); break; }
    const raw = (data.data && (data.data.disslist || data.data.dissList || data.data.v_playlist)) || data.disslist || [];
    if (!Array.isArray(raw) || !raw.length) break;
    let added = 0;
    for (let i = 0; i < raw.length; i++) {
      if (add(qqPlaylistItem(raw[i], current, "created"))) added++;
    }
    offset += raw.length;
    if (raw.length < pageSize || added === 0) break;
  }
  let favOffset = 0;
  for (let page = 0; page < 5; page++) {
    let collected;
    try { collected = await qqProfileOrderPlaylists(current, favOffset, pageSize); } catch (_) { break; }
    if (!collected.length) break;
    let added = 0;
    for (let i = 0; i < collected.length; i++) { if (add(collected[i])) added++; }
    favOffset += collected.length;
    if (collected.length < pageSize || added === 0) break;
  }
  return out;
}

function coverHttps(value) {
  const text = String(value || "");
  return text.startsWith("http://") ? "https://" + text.slice(7) : text;
}

async function qqMusicuPost(auth, module, method, param) {
  const uin = String((auth && auth.uid) || "");
  const gtk = Number((auth && auth.gtk) || 5381);
  const payload = {
    comm: {
      g_tk: gtk,
      uin: uin,
      format: "json",
      inCharset: "utf-8",
      outCharset: "utf-8",
      notice: 0,
      platform: "yqq",
      ct: 24,
      cv: 0,
      needNewCode: 1,
    },
    req: { module, method, param },
  };
  const res = await req("POST", "https://u.y.qq.com/cgi-bin/musicu.fcg", {
    headers: {
      Cookie: qqCookieHeader(auth),
      Referer: "https://y.qq.com/",
      "Content-Type": "application/json",
    },
    body: JSON.stringify(payload),
  });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐登录刷新返回 " + res.status);
  return { res, data: jsonBody(res) };
}

function applyQqCredential(data, previous) {
  const next = Object.assign({}, previous || {});
  if (!data || typeof data !== "object") return next;
  const stringFields = {
    musicid: ["musicid", "str_musicid"],
    str_musicid: ["str_musicid", "musicid"],
    musickey: ["musickey", "musicKey"],
    refresh_key: ["refresh_key", "refreshKey"],
    refresh_token: ["refresh_token", "refreshToken"],
    encryptUin: ["encryptUin", "encrypt_uin", "euin"],
    openid: ["openid"],
    unionid: ["unionid"],
  };
  Object.keys(stringFields).forEach((key) => {
    const value = findValueDeep(data, stringFields[key]);
    if (value !== "") next[key] = String(value);
  });
  const numericFields = {
    loginType: ["loginType"],
    musickeyCreateTime: ["musickeyCreateTime"],
    keyExpiresIn: ["keyExpiresIn"],
  };
  Object.keys(numericFields).forEach((key) => {
    const value = findValueDeep(data, numericFields[key]);
    if (value !== "") next[key] = Number(value);
  });
  return next;
}

async function qqRefreshAuth(auth) {
  const credential = auth.credential || {};
  const param = {
    openid: String(credential.openid || ""),
    refresh_token: String(credential.refresh_token || ""),
    str_musicid: String(credential.str_musicid || credential.musicid || auth.uid || ""),
    musickey: String(credential.musickey || ""),
    unionid: String(credential.unionid || ""),
    refresh_key: String(credential.refresh_key || ""),
    loginMode: 2,
  };
  const result = await qqMusicuPost(auth, "music.login.LoginServer", "Login", param);
  const parsed = result.data || {};
  const node = parsed.req || parsed.req_0 || parsed;
  if (Number(parsed.code || 0) !== 0 || Number(node.code || 0) !== 0) {
    throw new Error("QQ 音乐登录刷新失败（" + (node.code || parsed.code || "未知") + "）");
  }
  const data = node.data || {};
  const nextCredential = applyQqCredential(data, credential);
  if (!nextCredential.musickey) throw new Error("QQ 音乐登录刷新没有返回新的凭证");
  const jar = qqAuthJar(auth);
  mergeResponseCookies(result.res, jar);
  const uin = String(auth.uid || nextCredential.musicid || "");
  const key = String(nextCredential.musickey);
  jar.uin = jar.uin || uin;
  jar.qqmusic_uin = jar.qqmusic_uin || uin;
  jar.qm_keyst = key;
  jar.qqmusic_key = key;
  if (nextCredential.encryptUin) jar.euin = nextCredential.encryptUin;
  const clean = cleanJar(jar);
  const updated = Object.assign({}, auth, {
    cookie: cookieString(clean),
    jar: clean,
    uid: uin,
    gtk: gtkFromKey(key),
    credential: nextCredential,
    expiresAt: qqExpiryFromCredential(nextCredential),
  });
  delete updated.refreshRetryAt;
  setAuth("qq", updated);
  return updated;
}

async function qqAuthWithRefresh(auth) {
  if (!auth) return auth;
  const credential = auth.credential || {};
  const expiresAt = Number(auth.expiresAt || 0);
  const now = Date.now();
  const needsRefresh = Boolean(credential.refresh_key && expiresAt > 0 && now >= expiresAt - 6 * 60 * 60 * 1000);
  if (!needsRefresh) return auth;
  if (auth.refreshRetryAt && now < Number(auth.refreshRetryAt)) return auth;
  try {
    return await qqRefreshAuth(auth);
  } catch (_) {
    const failed = Object.assign({}, auth, { refreshRetryAt: now + 5 * 60 * 1000 });
    try { setAuth("qq", failed); } catch (_) {}
    return failed;
  }
}

async function neteaseRecommended(auth) {
  // 已登录优先取账号的每日推荐歌单；接口不可用时退回公开的个性化推荐歌单。
  if (auth && auth.cookie) {
    try {
      const res = await req("GET", "https://music.163.com/api/v1/discovery/recommend/resource?timestamp=" + Date.now(), {
        headers: { Referer: "https://music.163.com/", Cookie: auth.cookie },
      });
      if (res.status >= 200 && res.status < 300) {
        const data = jsonBody(res);
        const raw = Array.isArray(data.recommend) ? data.recommend : [];
        if (raw.length) {
          return raw.map((p) => ({
            id: String(p.id || ""),
            provider: "netease",
            name: p.name || "推荐歌单",
            coverUrl: coverHttps(p.picUrl),
            trackCount: Number(p.trackCount) || 0,
            creator: (p.creator && p.creator.nickname) || "每日推荐",
          })).filter((p) => p.id);
        }
      }
    } catch (_) {}
  }
  const res = await req("GET", "https://music.163.com/api/personalized/playlist?limit=12&offset=0", {
    headers: { Referer: "https://music.163.com/" },
  });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const raw = Array.isArray(data.result) ? data.result : [];
  return raw.map((p) => ({
    id: String(p.id || ""),
    provider: "netease",
    name: p.name || "推荐歌单",
    coverUrl: coverHttps(p.picUrl),
    trackCount: Number(p.trackCount) || 0,
    creator: (p.creator && p.creator.nickname) || "网易云推荐",
  })).filter((p) => p.id);
}

async function qqRecommended(auth) {
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const payload = {
    comm: { ct: 24 },
    recomPlaylist: {
      method: "get_hot_recommend",
      param: { async: 1, cmd: 2 },
      module: "playlist.HotRecommendServer",
    },
  };
  const url = "https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&data=" +
    encodeURIComponent(JSON.stringify(payload));
  const headers = { Referer: "https://y.qq.com/" };
  if (current && current.cookie) headers.Cookie = qqCookieHeader(current);
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐推荐歌单接口返回 " + res.status);
  const data = jsonBody(res);
  const node = data && data.recomPlaylist && data.recomPlaylist.data;
  const raw = (node && (node.v_hot || node.v_hot_list || node.list)) || [];
  return (Array.isArray(raw) ? raw : []).map((p) => ({
    id: String(p.content_id || p.dissid || p.id || p.rid || ""),
    provider: "qq",
    name: p.title || p.dissname || p.name || "推荐歌单",
    coverUrl: coverHttps(p.cover || p.picurl || p.picUrl || p.imgurl || ""),
    trackCount: Number(p.song_num || p.songnum || p.song_count || p.total) || 0,
    creator: p.username || p.nickname || p.user_nick || (p.creator && (p.creator.nick || p.creator.name)) || "QQ 音乐推荐",
  })).filter((p) => p.id);
}

async function neteasePlaylistTracks(auth, id) {
  const headers = { Referer: "https://music.163.com/" };
  if (auth && auth.cookie) headers.Cookie = auth.cookie;
  // 歌单详情只随带前 10 首歌曲，完整顺序在 trackIds 里；按 trackIds 分批取 song/detail。
  const detailRes = await req("GET", "https://music.163.com/api/v6/playlist/detail?id=" + encodeURIComponent(String(id)) + "&n=1&s=0&_=" + Date.now(), { headers });
  if (detailRes.status < 200 || detailRes.status >= 300) throw new Error("网易云歌单详情返回 " + detailRes.status);
  const detail = jsonBody(detailRes);
  const playlist = (detail && detail.playlist) || {};
  const fallbackSongs = Array.isArray(playlist.tracks) ? playlist.tracks.map(neteaseTrack).filter(Boolean) : [];
  const trackIds = Array.isArray(playlist.trackIds) ? playlist.trackIds.map((t) => t && t.id).filter(Boolean) : [];
  if (!trackIds.length) return fallbackSongs;
  const out = [];
  const seen = {};
  const batchSize = 200;
  for (let i = 0; i < trackIds.length; i += batchSize) {
    const chunk = trackIds.slice(i, i + batchSize);
    let songs = null;
    for (let attempt = 0; attempt < 2 && !songs; attempt++) {
      try {
        const res = await req("GET", "https://music.163.com/api/song/detail?ids=" + encodeURIComponent(JSON.stringify(chunk)) + "&_=" + Date.now(), { headers });
        if (res.status < 200 || res.status >= 300) throw new Error("网易云歌曲详情返回 " + res.status);
        const data = jsonBody(res);
        songs = Array.isArray(data.songs) ? data.songs : [];
      } catch (_) {
        songs = null;
      }
    }
    if (!songs) continue;
    for (let j = 0; j < songs.length; j++) {
      const track = neteaseTrack(songs[j]);
      if (!track || seen[track.id]) continue;
      seen[track.id] = true;
      out.push(track);
    }
  }
  if (!out.length && fallbackSongs.length) return fallbackSongs;
  return out;
}

function qqPipeTrack(item) {
  if (!item) return null;
  if (typeof item.data === "string" && item.data.indexOf("|") >= 0) {
    const parts = item.data.split("|");
    return qqTrack({
      songmid: parts[0] || "",
      name: parts[1] || "",
      singername: parts[3] || "",
      albummid: parts[4] || "",
      albumname: parts[5] || "",
      interval: parts[7] || 0,
    });
  }
  if (item.data && typeof item.data === "object") {
    return qqTrack(Object.assign({}, item, item.data));
  }
  return qqTrack(item);
}

async function qqDirPlaylistTracks(auth, dirid) {
  if (!auth) throw new Error("请先登录QQ音乐");
  const current = await qqAuthWithRefresh(auth);
  const jar = qqAuthJar(current);
  const uin = String(current.uid || "");
  const euin = String(jar.euin || "");
  const url = "https://s.plcloud.music.qq.com/fcgi-bin/fcg_musiclist_getinfo.fcg?uin=" + encodeURIComponent(euin || uin) +
    "&dirid=" + encodeURIComponent(String(dirid)) +
    "&new=0&dirinfo=1&miniportal=1&fromDir2Diss=1&mobile=1&from=0&to=500&format=json&g_tk=5381&_=" + Date.now();
  const res = await req("GET", url, { headers: { Referer: "https://y.qq.com/", Cookie: qqCookieHeader(current) } });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐目录歌单返回 " + res.status);
  const text = String(res.body || "");
  let data = null;
  try {
    data = JSON.parse(text);
  } catch (_) {
    const start = text.indexOf("{");
    const end = text.lastIndexOf("}");
    if (start >= 0 && end > start) {
      try { data = JSON.parse(text.slice(start, end + 1)); } catch (_) {}
    }
  }
  if (!data) return [];
  const root = data.data || data;
  let raw = root.SongList || root.songlist || root.songList || root.songs || [];
  if (!Array.isArray(raw)) raw = [];
  if (raw.length === 1 && Array.isArray(raw[0])) raw = raw[0];
  return raw.map(qqPipeTrack).filter(Boolean);
}

async function qqPlaylistTracks(auth, id) {
  const playlistId = String(id || "");
  if (playlistId === "profile:favorites" || playlistId === "profile:favorite") {
    if (!auth) throw new Error("请先登录QQ音乐");
    const current = await qqAuthWithRefresh(auth);
    const out = [];
    const seen = {};
    const pageSize = 100;
    let offset = 0;
    for (let page = 0; page < 50; page++) {
      let pageData;
      try {
        pageData = await qqProfileOrderSongs(current, offset, pageSize);
      } catch (err) {
        if (page === 0) throw err;
        break;
      }
      if (!pageData.items.length) break;
      let added = 0;
      for (let i = 0; i < pageData.items.length; i++) {
        const track = pageData.items[i];
        if (!track || seen[track.id]) continue;
        seen[track.id] = true;
        out.push(track);
        added++;
      }
      offset += pageData.items.length;
      if (pageData.items.length < pageSize || added === 0) break;
      if (pageData.total > 0 && offset >= pageData.total) break;
    }
    return out;
  }
  if (playlistId.indexOf("profile:dir:") === 0) {
    return qqDirPlaylistTracks(auth, playlistId.slice("profile:dir:".length));
  }
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const gtk = (current && current.gtk) || 5381;
  const headers = { Referer: "https://y.qq.com/" };
  if (current && current.cookie) headers.Cookie = qqCookieHeader(current);
  const out = [];
  const seen = {};
  const pageSize = 100;
  let offset = 0;
  for (let page = 0; page < 50; page++) {
    const url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid=" +
      encodeURIComponent(playlistId) + "&format=json&g_tk=" + encodeURIComponent(String(gtk)) +
      "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&song_begin=" + offset +
      "&song_num=" + pageSize + "&_=" + Date.now();
    const res = await req("GET", url, { headers });
    if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌单详情返回 " + res.status);
    const data = jsonBody(res);
    const cdlist = Array.isArray(data.cdlist) ? data.cdlist : [];
    const info = cdlist[0] || {};
    const songs = Array.isArray(info.songlist) ? info.songlist : [];
    if (!songs.length) break;
    let added = 0;
    for (let i = 0; i < songs.length; i++) {
      const track = qqTrack(songs[i]);
      if (!track || seen[track.id]) continue;
      seen[track.id] = true;
      out.push(track);
      added++;
    }
    offset += songs.length;
    const total = Number(info.songnum || info.song_num || info.total_song_num || info.song_count || 0) || 0;
    if (songs.length < pageSize || added === 0) break;
    if (total > 0 && offset >= total) break;
  }
  return out;
}

async function searchNetease(query, auth) {
  const url = "https://music.163.com/api/search/get/web?type=1&limit=30&offset=0&s=" + encodeURIComponent(query);
  const headers = { Referer: "https://music.163.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云搜索返回 " + res.status);
  const data = jsonBody(res);
  const songs = (data.result && Array.isArray(data.result.songs)) ? data.result.songs : [];
  return songs.map(neteaseTrack).filter(Boolean);
}

async function searchQq(query, auth) {
  const url = "https://c.y.qq.com/soso/fcgi-bin/search_cp?ct=24&qqmusic_ver=1298&remoteplace=txt.yqq.song&t=0&aggr=1&cr=1&lossless=0&flag_qc=0&p=1&n=30&w=" +
    encodeURIComponent(query) + "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐搜索返回 " + res.status);
  const data = jsonBody(res);
  const list = (data.data && data.data.song && Array.isArray(data.data.song.list)) ? data.data.song.list : [];
  return list.map(qqTrack).filter(Boolean);
}


async function neteaseLyrics(auth, id) {
  const url = "https://music.163.com/api/song/lyric?id=" + encodeURIComponent(String(id)) + "&lv=1&kv=1&tv=-1";
  const headers = { Referer: "https://music.163.com/" };
  if (auth) headers.Cookie = auth.cookie;
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("网易云歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: (data.lrc && data.lrc.lyric) || "", translation: (data.tlyric && data.tlyric.lyric) || "", provider: "netease" };
}

function decodeMaybeBase64(text) {
  const raw = String(text || "");
  if (!raw) return "";
  if (/^[A-Za-z0-9+/=\s]+$/.test(raw) && raw.replace(/\s/g, "").length % 4 === 0) {
    try {
      const binary = atob(raw.replace(/\s/g, ""));
      let allBytes = true;
      for (let i = 0; i < binary.length; i++) {
        if (binary.charCodeAt(i) > 255) { allBytes = false; break; }
      }
      if (!allBytes) return binary;
      if (typeof TextDecoder !== "undefined") {
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i) & 0xff;
        return new TextDecoder().decode(bytes);
      }
      return binary;
    } catch (_) {}
  }
  return raw;
}

async function qqLyrics(auth, info) {
  const mid = String((info && (info.songmid || info.mid)) || "");
  if (!mid) return { lyrics: "", translation: "", provider: "qq" };
  let current = auth;
  if (current) {
    try { current = await qqAuthWithRefresh(current); } catch (_) { current = auth; }
  }
  const url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + encodeURIComponent(mid) +
    "&format=json&nobase64=0&g_tk=5381&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
  const headers = { Referer: "https://y.qq.com/" };
  if (current) headers.Cookie = qqCookieHeader(current);
  const res = await req("GET", url, { headers });
  if (res.status < 200 || res.status >= 300) throw new Error("QQ 音乐歌词接口返回 " + res.status);
  const data = jsonBody(res);
  return { lyrics: decodeMaybeBase64(data.lyric || ""), translation: decodeMaybeBase64(data.trans || ""), provider: "qq" };
}

music.register({
  async accounts() {
    const out = [];
    for (const provider of PROVIDERS) {
      const auth = getAuth(provider);
      out.push({
        provider,
        label: provider === "netease" ? "网易云音乐" : "QQ 音乐",
        loggedIn: Boolean(auth),
        uid: auth ? auth.uid || "" : "",
        nickname: auth ? auth.nickname || "" : "",
        avatarUrl: auth ? auth.avatarUrl || "" : "",
      });
    }
    return { accounts: out };
  },

  async loginQr(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return neteaseLoginQr();
    if (provider === "qq") return qqLoginQr();
    throw new Error("不支持的登录平台：" + provider);
  },

  async loginPoll(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (provider === "netease") return pollNetease(payload);
    if (provider === "qq") return pollQq(payload);
    throw new Error("不支持的登录平台：" + provider);
  },

  async logout(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    if (PROVIDERS.indexOf(provider) < 0) throw new Error("不支持的登录平台：" + provider);
    clearAuth(provider);
    storage.set("login." + provider, null);
    return { ok: true };
  },

  async playlists(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const auth = getAuth(provider);
    if (!auth) throw new Error("请先登录" + (provider === "netease" ? "网易云音乐" : "QQ 音乐"));
    if (provider === "netease") return { provider, items: await neteasePlaylists(auth) };
    if (provider === "qq") return { provider, items: await qqPlaylists(auth) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async recommended(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await neteaseRecommended(auth) };
    if (provider === "qq") return { provider, items: await qqRecommended(auth) };
    throw new Error("不支持的推荐平台：" + provider);
  },

  async playlistTracks(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const id = String((payload && payload.id) || "");
    const auth = getAuth(provider);
    if (!id) throw new Error("缺少歌单 ID");
    if (provider === "netease") return { provider, items: await neteasePlaylistTracks(auth, id) };
    if (provider === "qq") return { provider, items: await qqPlaylistTracks(auth, id) };
    throw new Error("不支持的登录平台：" + provider);
  },

  async lyrics(payload) {
    const provider = String((payload && payload.provider) || "").toLowerCase();
    const track = payload && payload.track && typeof payload.track === "object" ? payload.track : {};
    const info = track.info && typeof track.info === "object" ? track.info : {};
    const auth = getAuth(provider);
    if (provider === "netease") {
      const id = String(info.id || track.id || "").replace(/^wy:/, "");
      return await neteaseLyrics(auth, id);
    }
    if (provider === "qq") return await qqLyrics(auth, info);
    throw new Error("不支持的歌词平台：" + provider);
  },

  async search(payload) {
    const query = String((payload && payload.query) || "").trim();
    const provider = String((payload && payload.provider) || "netease").toLowerCase();
    if (!query) return { provider, items: [] };
    const auth = getAuth(provider);
    if (provider === "netease") return { provider, items: await searchNetease(query, auth) };
    if (provider === "qq") return { provider, items: await searchQq(query, auth) };
    throw new Error("不支持的搜索平台：" + provider);
  },
});

export const __test = {
  weapiEncrypt,
  weapiRsaEncrypt,
  aesCbcPkcs7,
  aesEcbPkcs7,
  base64FromBytes,
  bytesToHexUpper,
  md5Hex,
  eapiEncrypt,
  utf8Bytes,
  neteaseEapiPost,
  neteaseQrApp,
  neteaseQrWeapi,
  neteaseQrApi,
  neteaseLoginQr,
  pollNetease,
  stripNeteaseDeviceCookies,
  qqLoginQr,
  pollQq,
  parsePtuiCb,
  neteasePlaylists,
  qqPlaylists,
  neteasePlaylistTracks,
  qqPlaylistTracks,
  neteaseRecommended,
  qqRecommended,
  qqProfileOrderPlaylists,
  qqProfileOrderSongs,
  qqAuthWithRefresh,
  qqRefreshAuth,
  applyQqCredential,
  getAuth,
  setAuth,
  clearAuth,
  parseCookies,
  cookieString,
  hash33,
  gtkFromKey,
};

export default {};
