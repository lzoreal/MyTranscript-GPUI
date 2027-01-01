//! 真实 QuickJS 引擎实现：每个插件一个独立 `Runtime` / `Context`。
//!
//! - 入口 `files[entry]` 作为 ES Module 声明并执行，支持相对路径静态导入包内文本模块与
//!   `mytranscript` 虚拟模块；
//! - 注入与 `createPluginHostApi(pluginId)` 同形的宿主 API：`providers.register(role, impl)`、
//!   `sources.register(impl)`、`authorize(permission)`（按最新授权集合判定）；
//! - 激活后可经 `invoke` 调用 `<role>.<method>` / `sources.<method>`，支持同步与仅依赖微任务的
//!   Promise 结果；每次激活/调用都受堆上限、栈上限与超时中断保护，脚本错误以可读消息返回，
//!   不 panic、不终止宿主进程。

use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet};
use std::rc::Rc;
use std::time::{Duration, Instant};

use rquickjs::loader::{ImportAttributes, Loader, Resolver};
use rquickjs::{Context, Ctx, Exception, Function, Module, Object, Runtime, Value};
use serde_json::{Value as JsonValue, json};

const DEFAULT_TIMEOUT_MS: u64 = 10_000;
const MIN_TIMEOUT_MS: u64 = 50;
const MAX_TIMEOUT_MS: u64 = 60_000;
const DEFAULT_MEMORY_LIMIT_BYTES: usize = 64 * 1024 * 1024;
const MIN_MEMORY_LIMIT_BYTES: usize = 4 * 1024 * 1024;
const MAX_MEMORY_LIMIT_BYTES: usize = 512 * 1024 * 1024;
const DEFAULT_STACK_SIZE_BYTES: usize = 1024 * 1024;
const MIN_STACK_SIZE_BYTES: usize = 128 * 1024;
const MAX_STACK_SIZE_BYTES: usize = 8 * 1024 * 1024;
const MAX_ENTRY_SOURCE_BYTES: usize = 4 * 1024 * 1024;
const MAX_FILES: usize = 256;
const HOST_MODULE_NAME: &str = "mytranscript";
const MAX_HTTP_BODY_BYTES: usize = 4 * 1024 * 1024;
const MAX_HTTP_RESPONSE_BYTES: usize = 8 * 1024 * 1024;
const MIN_HTTP_TIMEOUT_MS: u64 = 100;
const MAX_HTTP_TIMEOUT_MS: u64 = 30_000;
const DEFAULT_HTTP_TIMEOUT_MS: u64 = 10_000;
const MAX_HTTP_HEADERS: usize = 64;

/// 宿主 API 的策略与共享状态（原生闭包与实例方法共用）。
struct BridgeState {
    provides: Vec<String>,
    grants: HashSet<String>,
}

// 每个桌面线程维护一份活跃插件实例表（nsh 的 JS 宿主只在主线程调用）。
thread_local! {
    static INSTANCES: RefCell<HashMap<String, Instance>> = RefCell::new(HashMap::new());
}

pub fn available() -> bool {
    true
}

pub fn is_active(plugin_id: &str) -> bool {
    INSTANCES.with(|instances| instances.borrow().contains_key(plugin_id))
}

pub fn deactivate(plugin_id: &str) -> bool {
    let removed = INSTANCES.with(|instances| instances.borrow_mut().remove(plugin_id));
    match removed {
        Some(instance) => {
            // 尽力调用入口默认导出的 deactivate(ctx) 钩子，失败/超时不影响实例销毁。
            instance.run_deactivate_hook();
            drop(instance);
            true
        }
        None => false,
    }
}

pub fn update_grants(plugin_id: &str, grants_json: &str) -> bool {
    let grants: Vec<String> = match serde_json::from_str(grants_json) {
        Ok(value) => value,
        Err(_) => return false,
    };
    INSTANCES.with(|instances| {
        let instances = instances.borrow();
        match instances.get(plugin_id) {
            Some(instance) => {
                instance.bridge.borrow_mut().grants = grants.into_iter().collect();
                true
            }
            None => false,
        }
    })
}

struct ActivateConfig {
    plugin_id: String,
    entry: String,
    source: String,
    files: HashMap<String, String>,
    provides: Vec<String>,
    granted: Vec<String>,
    timeout_ms: u64,
    memory_limit_bytes: usize,
    stack_size_bytes: usize,
}

fn json_string_array(value: Option<&JsonValue>, field: &str) -> Result<Vec<String>, String> {
    match value {
        None | Some(JsonValue::Null) => Ok(Vec::new()),
        Some(JsonValue::Array(items)) => {
            let mut out = Vec::with_capacity(items.len());
            for item in items {
                match item.as_str() {
                    Some(text) => out.push(text.to_string()),
                    None => return Err(format!("配置字段 {field} 必须是字符串数组")),
                }
            }
            Ok(out)
        }
        Some(_) => Err(format!("配置字段 {field} 必须是字符串数组")),
    }
}

fn json_usize_clamped(value: Option<&JsonValue>, default: usize, min: usize, max: usize) -> usize {
    value
        .and_then(|v| v.as_u64())
        .map(|n| n as usize)
        .unwrap_or(default)
        .clamp(min, max)
}

fn parse_config(raw: &str) -> Result<ActivateConfig, String> {
    let value: JsonValue =
        serde_json::from_str(raw).map_err(|err| format!("插件激活配置不是合法 JSON：{err}"))?;
    let obj = value
        .as_object()
        .ok_or_else(|| "插件激活配置必须是 JSON 对象".to_string())?;
    let plugin_id = obj
        .get("pluginId")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "插件激活配置缺少 pluginId".to_string())?
        .to_string();
    let entry = obj
        .get("entry")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("main.mjs")
        .to_string();
    let mut source = obj
        .get("source")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let mut files: HashMap<String, String> = HashMap::new();
    if let Some(map) = obj.get("files").and_then(|v| v.as_object()) {
        if map.len() > MAX_FILES {
            return Err(format!("插件包文本文件数量超过上限（{MAX_FILES}）"));
        }
        for (name, content) in map {
            if let Some(text) = content.as_str() {
                files.insert(name.clone(), text.to_string());
            }
        }
    }
    if source.trim().is_empty() {
        if let Some(text) = files.get(&entry) {
            source = text.clone();
        }
    }
    if source.trim().is_empty() {
        return Err(format!("插件缺少入口脚本：{entry}"));
    }
    if source.len() > MAX_ENTRY_SOURCE_BYTES {
        return Err(format!("插件入口脚本超过 {MAX_ENTRY_SOURCE_BYTES} 字节上限"));
    }
    let provides = json_string_array(obj.get("provides"), "provides")?;
    let permissions = json_string_array(obj.get("permissions"), "permissions")?;
    let granted = json_string_array(obj.get("granted"), "granted")?;
    // 授权集合始终裁剪为清单声明权限的子集，避免宿主误传越权项。
    let declared: HashSet<&str> = permissions.iter().map(String::as_str).collect();
    let granted = granted
        .into_iter()
        .filter(|permission| declared.contains(permission.as_str()))
        .collect();
    let timeout_ms = obj
        .get("timeoutMs")
        .and_then(|v| v.as_u64())
        .unwrap_or(DEFAULT_TIMEOUT_MS)
        .clamp(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS);
    let memory_limit_bytes = json_usize_clamped(
        obj.get("memoryLimitBytes"),
        DEFAULT_MEMORY_LIMIT_BYTES,
        MIN_MEMORY_LIMIT_BYTES,
        MAX_MEMORY_LIMIT_BYTES,
    );
    let stack_size_bytes = json_usize_clamped(
        obj.get("stackSizeBytes"),
        DEFAULT_STACK_SIZE_BYTES,
        MIN_STACK_SIZE_BYTES,
        MAX_STACK_SIZE_BYTES,
    );
    Ok(ActivateConfig {
        plugin_id,
        entry,
        source,
        files,
        provides,
        granted,
        timeout_ms,
        memory_limit_bytes,
        stack_size_bytes,
    })
}

#[derive(Debug)]
struct HttpRequestSpec {
    url: String,
    method: String,
    headers: Vec<(String, String)>,
    body: Option<String>,
    timeout_ms: u64,
}

fn parse_http_request(request_json: &str, granted: &HashSet<String>) -> Result<HttpRequestSpec, String> {
    if !granted.contains("network.http") {
        return Err("插件未授予权限：network.http".to_string());
    }
    let value: JsonValue =
        serde_json::from_str(request_json).map_err(|err| format!("网络请求参数不是合法 JSON：{err}"))?;
    let obj = value
        .as_object()
        .ok_or_else(|| "网络请求参数必须是 JSON 对象".to_string())?;
    let url = obj
        .get("url")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .ok_or_else(|| "网络请求缺少 url".to_string())?
        .to_string();
    if url.len() > 4096 {
        return Err("网络请求 URL 过长".to_string());
    }
    if url.chars().any(|ch| ch.is_control() || ch.is_whitespace()) {
        return Err("网络请求 URL 包含非法字符".to_string());
    }
    let lower = url.to_ascii_lowercase();
    if !lower.starts_with("https://") {
        return Err("插件网络请求仅允许 HTTPS".to_string());
    }
    let host = url["https://".len()..]
        .split(['/', '?', '#'])
        .next()
        .unwrap_or("");
    if host.is_empty() {
        return Err("网络请求 URL 缺少主机名".to_string());
    }
    let method = obj
        .get("method")
        .and_then(|v| v.as_str())
        .unwrap_or("GET")
        .trim()
        .to_ascii_uppercase();
    if !matches!(method.as_str(), "GET" | "POST" | "PUT" | "PATCH" | "DELETE" | "HEAD" | "OPTIONS") {
        return Err(format!("不支持的 HTTP 方法：{method}"));
    }
    let mut headers = Vec::new();
    if let Some(map) = obj.get("headers") {
        if !map.is_null() {
            let map = map
                .as_object()
                .ok_or_else(|| "网络请求 headers 必须是对象".to_string())?;
            if map.len() > MAX_HTTP_HEADERS {
                return Err(format!("网络请求头数量超过上限（{MAX_HTTP_HEADERS}）"));
            }
            for (name, raw_value) in map {
                let header_name = name.trim();
                if header_name.is_empty()
                    || !header_name
                        .bytes()
                        .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
                {
                    return Err(format!("非法请求头名称：{name}"));
                }
                let lower_name = header_name.to_ascii_lowercase();
                if matches!(
                    lower_name.as_str(),
                    "host" | "content-length" | "connection" | "transfer-encoding" | "upgrade"
                ) {
                    return Err(format!("不允许设置请求头：{header_name}"));
                }
                let header_value = raw_value
                    .as_str()
                    .ok_or_else(|| format!("请求头 {header_name} 的值必须是字符串"))?;
                if header_value.chars().any(|ch| ch == '\r' || ch == '\n' || ch == '\0') {
                    return Err(format!("请求头 {header_name} 的值包含非法字符"));
                }
                headers.push((header_name.to_string(), header_value.to_string()));
            }
        }
    }
    let body = match obj.get("body") {
        None | Some(JsonValue::Null) => None,
        Some(JsonValue::String(text)) => {
            if text.len() > MAX_HTTP_BODY_BYTES {
                return Err(format!("网络请求体超过 {MAX_HTTP_BODY_BYTES} 字节上限"));
            }
            Some(text.clone())
        }
        Some(_) => return Err("网络请求体必须是字符串".to_string()),
    };
    let timeout_ms = obj
        .get("timeoutMs")
        .and_then(|v| v.as_u64())
        .unwrap_or(DEFAULT_HTTP_TIMEOUT_MS)
        .clamp(MIN_HTTP_TIMEOUT_MS, MAX_HTTP_TIMEOUT_MS);
    Ok(HttpRequestSpec {
        url,
        method,
        headers,
        body,
        timeout_ms,
    })
}

#[cfg(any(target_os = "windows", target_os = "macos", target_os = "linux", target_os = "android", target_os = "ios"))]
fn http_transport(spec: &HttpRequestSpec) -> Result<JsonValue, String> {
    use std::io::Read;

    let timeout = Duration::from_millis(spec.timeout_ms);
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(timeout.min(Duration::from_secs(10)))
        .timeout(timeout)
        .redirects(5)
        .build();
    let mut request = agent.request(&spec.method, &spec.url);
    for (name, value) in &spec.headers {
        request = request.set(name, value);
    }
    let sent = match &spec.body {
        Some(body) => request.send_bytes(body.as_bytes()),
        None => request.call(),
    };
    let response = match sent {
        Ok(response) => response,
        Err(ureq::Error::Status(_, response)) => response,
        Err(ureq::Error::Transport(err)) => return Err(format!("网络请求失败：{err}")),
    };
    let status = response.status();
    let status_text = response.status_text().to_string();
    let headers = response.headers_names();
    let mut header_map = serde_json::Map::new();
    for name in headers {
        if let Some(value) = response.header(&name) {
            header_map.insert(name.to_ascii_lowercase(), JsonValue::String(value.to_string()));
        }
    }
    let mut reader = response
        .into_reader()
        .take((MAX_HTTP_RESPONSE_BYTES as u64) + 1);
    let mut buffer = Vec::new();
    reader
        .read_to_end(&mut buffer)
        .map_err(|err| format!("读取网络响应失败：{err}"))?;
    if buffer.len() > MAX_HTTP_RESPONSE_BYTES {
        return Err(format!("网络响应超过 {MAX_HTTP_RESPONSE_BYTES} 字节上限"));
    }
    Ok(json!({
        "status": status,
        "statusText": status_text,
        "headers": JsonValue::Object(header_map),
        "body": String::from_utf8_lossy(&buffer).into_owned(),
        "url": spec.url,
    }))
}

#[cfg(not(any(target_os = "windows", target_os = "macos", target_os = "linux", target_os = "android", target_os = "ios")))]
fn http_transport(_spec: &HttpRequestSpec) -> Result<JsonValue, String> {
    Err("当前平台不支持插件同步网络请求（Web 端需由宿主桥提供 HTTP）".to_string())
}

fn host_fetch(request_json: &str, granted: &HashSet<String>) -> Result<String, String> {
    let spec = parse_http_request(request_json, granted)?;
    let response = http_transport(&spec)?;
    serde_json::to_string(&response).map_err(|err| format!("序列化网络响应失败：{err}"))
}

/// 宿主 API 注入脚本：`globalThis.mytranscript` 与 `import ... from "mytranscript"` 同源。
const BOOTSTRAP_JS: &str = r#"
(function () {
  "use strict";
  var pluginId = globalThis.__myt_plugin_id;
  var providers = Object.create(null);
  globalThis.__myt_providers = providers;
  globalThis.__myt_source = null;
  var logs = [];
  globalThis.__myt_logs = logs;
  function record(level, args) {
    if (logs.length >= 200) return;
    try {
      var line = Array.prototype.map.call(args, function (value) {
        if (typeof value === "string") return value;
        if (value instanceof Error) return value.name + ": " + value.message;
        try { return JSON.stringify(value); } catch (_) { return String(value); }
      }).join(" ");
      logs.push(level + ": " + line);
    } catch (_) {
      /* 日志收集失败不影响插件执行 */
    }
  }
  globalThis.console = {
    log: function () { record("log", arguments); },
    info: function () { record("info", arguments); },
    warn: function () { record("warn", arguments); },
    error: function () { record("error", arguments); },
    debug: function () { record("debug", arguments); },
  };
  function mytFetch(url, options) {
    return Promise.resolve().then(function () {
      var opts = options || {};
      var request = {
        url: String(url),
        method: opts.method ? String(opts.method) : "GET",
        headers: opts.headers || {},
      };
      if (opts.body !== undefined && opts.body !== null) {
        request.body = typeof opts.body === "string" ? opts.body : JSON.stringify(opts.body);
      }
      if (opts.timeoutMs !== undefined) request.timeoutMs = opts.timeoutMs;
      else if (opts.timeout !== undefined) request.timeoutMs = opts.timeout;
      var raw = globalThis.__myt_fetch(JSON.stringify(request));
      var data = JSON.parse(raw);
      var text = String(data.body === undefined || data.body === null ? "" : data.body);
      var response = {
        ok: data.status >= 200 && data.status < 300,
        status: data.status,
        statusText: data.statusText || "",
        url: data.url || String(url),
        headers: data.headers || {},
        text: function () { return Promise.resolve(text); },
        json: function () { return Promise.resolve().then(function () { return JSON.parse(text); }); },
        arrayBuffer: function () {
          return Promise.resolve().then(function () {
            var bytes = new Uint8Array(text.length);
            for (var i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i) & 0xff;
            return bytes.buffer;
          });
        },
      };
      return response;
    });
  }
  var lxHandlers = Object.create(null);
  var lxSent = Object.create(null);
  var lxShim = {
    EVENT_NAMES: {
      request: "request",
      inited: "inited",
      updateAlert: "updateAlert",
      status: "status",
    },
    env: "mobile",
    version: "2.0.0",
    request: function (url, options, callback) {
      var opts = options || {};
      var fetchOpts = {
        method: opts.method,
        headers: opts.headers,
        body: opts.body,
        timeoutMs: opts.timeout !== undefined ? opts.timeout : opts.timeoutMs,
      };
      if (opts.form && (opts.body === undefined || opts.body === null)) {
        var parts = [];
        var keys = Object.keys(opts.form);
        for (var i = 0; i < keys.length; i++) {
          parts.push(encodeURIComponent(keys[i]) + "=" + encodeURIComponent(String(opts.form[keys[i]])));
        }
        fetchOpts.body = parts.join("&");
        var headers = {};
        var srcHeaders = opts.headers || {};
        var headerKeys = Object.keys(srcHeaders);
        for (var j = 0; j < headerKeys.length; j++) headers[headerKeys[j]] = srcHeaders[headerKeys[j]];
        var hasContentType = headerKeys.some(function (name) { return String(name).toLowerCase() === "content-type"; });
        if (!hasContentType) headers["content-type"] = "application/x-www-form-urlencoded";
        fetchOpts.headers = headers;
      }
      var pending = mytFetch(url, fetchOpts).then(function (res) {
        return res.text().then(function (text) {
          var response = {
            statusCode: res.status,
            statusMessage: res.statusText,
            headers: res.headers,
            body: text,
          };
          if (typeof callback === "function") {
            callback(null, response, text);
            return undefined;
          }
          return response;
        });
      }, function (err) {
        if (typeof callback === "function") {
          callback(err, null, null);
          return undefined;
        }
        throw err;
      });
      return pending;
    },
    on: function (name, handler) {
      if (typeof handler === "function") lxHandlers[String(name)] = handler;
    },
    send: function (name, data) {
      var key = String(name);
      lxSent[key] = data;
      var handler = lxHandlers[key];
      if (typeof handler === "function") return handler(data);
      return undefined;
    },
    __sent: lxSent,
  };
  globalThis.lx = lxShim;
  var api = {
    pluginId: pluginId,
    fetch: mytFetch,
    providers: {
      register: function (role, implementation) {
        globalThis.__myt_providers_register(String(role), implementation);
      },
    },
    sources: {
      register: function (implementation) {
        globalThis.__myt_sources_register(implementation);
      },
    },
    authorize: function (permission) {
      globalThis.__myt_authorize(String(permission));
    },
  };
  Object.freeze(api.providers);
  Object.freeze(api.sources);
  globalThis.mytranscript = Object.freeze(api);

  globalThis.__myt_registration_report = function () {
    var report = { providers: [], sources: [] };
    var table = globalThis.__myt_providers || {};
    var roles = Object.keys(table);
    for (var i = 0; i < roles.length; i++) {
      var role = roles[i];
      var impl = table[role];
      if (!impl || (typeof impl !== "object" && typeof impl !== "function")) continue;
      var methods = Object.keys(impl).filter(function (name) {
        return typeof impl[name] === "function";
      });
      report.providers.push({ role: role, methods: methods });
    }
    var source = globalThis.__myt_source;
    if (source && (typeof source === "object" || typeof source === "function")) {
      report.sources = Object.keys(source).filter(function (name) {
        return typeof source[name] === "function";
      });
    }
    return JSON.stringify(report);
  };

  globalThis.__myt_lifecycle = async function (name) {
    var exported = globalThis.__myt_default_export;
    if (!exported || typeof exported !== "object") return false;
    var fn = exported[name];
    if (typeof fn !== "function") return false;
    await fn(globalThis.mytranscript);
    return true;
  };

  globalThis.__myt_invoke = async function (method, paramsJson) {
    var payload = paramsJson ? JSON.parse(paramsJson) : {};
    if (typeof method !== "string" || !method) throw new Error("未知插件方法");
    if (method.indexOf("sources.") === 0) {
      var source = globalThis.__myt_source;
      if (!source) throw new Error("插件未注册脚本音源");
      var sourceName = method.slice("sources.".length);
      var sourceFn = source[sourceName];
      if (typeof sourceFn !== "function") throw new Error("脚本音源未实现方法：" + sourceName);
      var sourceResult;
      switch (sourceName) {
        case "search":
          sourceResult = await sourceFn(payload.query, payload.options === undefined ? payload : payload.options);
          break;
        case "getDetail":
          sourceResult = await sourceFn(payload.id, payload);
          break;
        case "getTracks":
          sourceResult = await sourceFn(payload.workId, payload.page === undefined ? payload : payload.page);
          break;
        case "getStream":
          sourceResult = await sourceFn(payload.track, payload.quality, payload);
          break;
        case "getLyrics":
        case "getCover":
          sourceResult = await sourceFn(payload.track, payload);
          break;
        case "getPlaylists":
          sourceResult = await sourceFn(payload.query, payload);
          break;
        default:
          sourceResult = await sourceFn(payload);
          break;
      }
      return JSON.stringify(sourceResult === undefined ? null : sourceResult);
    }
    var dot = method.lastIndexOf(".");
    if (dot <= 0 || dot >= method.length - 1) throw new Error("未知插件方法：" + method);
    var role = method.slice(0, dot);
    var name = method.slice(dot + 1);
    var impl = globalThis.__myt_providers[role];
    if (!impl || typeof impl !== "object") throw new Error("提供者未注册：" + role);
    var fn = impl[name];
    if (typeof fn !== "function") throw new Error("提供者 " + role + " 未实现 " + name);
    var result = await fn(payload);
    return JSON.stringify(result === undefined ? null : result);
  };
})();
"#;

const VIRTUAL_MODULE_JS: &str = r#"
const api = globalThis.mytranscript;
export const pluginId = api.pluginId;
export const fetch = api.fetch;
export const providers = api.providers;
export const sources = api.sources;
export const authorize = api.authorize;
export default api;
"#;

/// 模块解析：支持 `mytranscript` 虚拟模块与包内相对路径（`.js` / `.mjs` / `index` 自动补全）。
struct VirtualResolver {
    files: HashMap<String, String>,
}

fn normalize_module_path(base: &str, name: &str) -> Option<String> {
    let mut parts: Vec<&str> = Vec::new();
    if !name.starts_with('/') {
        if let Some((dir, _)) = base.rsplit_once('/') {
            for segment in dir.split('/') {
                if !segment.is_empty() && segment != "." {
                    parts.push(segment);
                }
            }
        }
    }
    for segment in name.split('/') {
        match segment {
            "" | "." => {}
            ".." => {
                parts.pop()?;
            }
            other => parts.push(other),
        }
    }
    if parts.is_empty() {
        None
    } else {
        Some(parts.join("/"))
    }
}

impl Resolver for VirtualResolver {
    fn resolve<'js>(
        &mut self,
        _ctx: &Ctx<'js>,
        base: &str,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<String> {
        if name == HOST_MODULE_NAME {
            return Ok(HOST_MODULE_NAME.to_string());
        }
        if !(name.starts_with("./") || name.starts_with("../") || name.starts_with('/')) {
            return Err(rquickjs::Error::Resolving {
                base: base.to_string(),
                name: name.to_string(),
                message: Some(format!("仅支持相对路径模块与 `{HOST_MODULE_NAME}` 虚拟模块")),
            });
        }
        let normalized = normalize_module_path(base, name).ok_or_else(|| rquickjs::Error::Resolving {
            base: base.to_string(),
            name: name.to_string(),
            message: Some("模块路径越界".to_string()),
        })?;
        let candidates = [
            normalized.clone(),
            format!("{normalized}.js"),
            format!("{normalized}.mjs"),
            format!("{normalized}/index.js"),
            format!("{normalized}/index.mjs"),
        ];
        for candidate in candidates {
            if self.files.contains_key(&candidate) {
                return Ok(candidate);
            }
        }
        Err(rquickjs::Error::Resolving {
            base: base.to_string(),
            name: name.to_string(),
            message: Some(format!("插件包内找不到模块：{name}")),
        })
    }
}

struct VirtualLoader {
    files: HashMap<String, String>,
}

impl Loader for VirtualLoader {
    fn load<'js>(
        &mut self,
        ctx: &Ctx<'js>,
        name: &str,
        _attributes: Option<ImportAttributes<'js>>,
    ) -> rquickjs::Result<Module<'js, rquickjs::module::Declared>> {
        if name == HOST_MODULE_NAME {
            return Module::declare(ctx.clone(), name, VIRTUAL_MODULE_JS);
        }
        match self.files.get(name) {
            Some(source) => Module::declare(ctx.clone(), name, source.clone()),
            None => Err(rquickjs::Error::Loading {
                name: name.to_string(),
                message: Some("插件包内找不到该模块".to_string()),
            }),
        }
    }
}

fn take_js_error(ctx: &Ctx<'_>) -> String {
    let value = ctx.catch();
    if let Some(obj) = value.as_object() {
        let name: Option<String> = obj.get("name").ok();
        let message: Option<String> = obj.get("message").ok();
        let name = name.unwrap_or_else(|| "Error".to_string());
        return match message {
            Some(message) if !message.is_empty() => format!("{name}: {message}"),
            _ => name,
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
        rquickjs::Error::WouldBlock => {
            "脚本等待未完成的异步任务（QuickJS 宿主不驱动外部事件循环）".to_string()
        }
        other => format!("{stage}：{other}"),
    }
}

fn register_provider<'js>(
    ctx: &Ctx<'js>,
    bridge: &Rc<RefCell<BridgeState>>,
    role: &str,
    implementation: Value<'js>,
) -> rquickjs::Result<()> {
    let allowed = bridge.borrow().provides.iter().any(|item| item == role);
    if !allowed {
        return Err(Exception::throw_message(ctx, &format!("插件未声明提供者角色 {role}")));
    }
    if !implementation.is_object() {
        return Err(Exception::throw_message(ctx, "提供者实现必须是对象"));
    }
    let table: Object<'js> = ctx.globals().get("__myt_providers")?;
    table.set(role.to_string(), implementation)?;
    Ok(())
}

fn register_sources<'js>(
    ctx: &Ctx<'js>,
    implementation: Value<'js>,
) -> rquickjs::Result<()> {
    if !implementation.is_object() {
        return Err(Exception::throw_message(ctx, "音源实现必须是对象"));
    }
    ctx.globals().set("__myt_source", implementation)?;
    Ok(())
}

struct Instance {
    // Context 借用 Runtime 的内部状态，必须先于 runtime 字段释放。
    context: Context,
    _runtime: Runtime,
    bridge: Rc<RefCell<BridgeState>>,
    deadline: Rc<Cell<Option<Instant>>>,
    timed_out: Rc<Cell<bool>>,
    timeout_ms: u64,
}

impl Instance {
    fn create(config: &ActivateConfig) -> Result<Self, String> {
        let runtime = Runtime::new().map_err(|err| format!("QuickJS 初始化失败：{err}"))?;
        runtime.set_memory_limit(config.memory_limit_bytes);
        runtime.set_max_stack_size(config.stack_size_bytes);

        let deadline: Rc<Cell<Option<Instant>>> = Rc::new(Cell::new(None));
        let timed_out: Rc<Cell<bool>> = Rc::new(Cell::new(false));
        {
            let deadline = deadline.clone();
            let timed_out = timed_out.clone();
            runtime.set_interrupt_handler(Some(Box::new(move || {
                if let Some(limit) = deadline.get() {
                    if Instant::now() >= limit {
                        timed_out.set(true);
                        return true;
                    }
                }
                false
            })));
        }
        runtime.set_loader(
            VirtualResolver {
                files: config.files.clone(),
            },
            VirtualLoader {
                files: config.files.clone(),
            },
        );
        let context = Context::full(&runtime).map_err(|err| format!("QuickJS 上下文初始化失败：{err}"))?;

        let bridge = Rc::new(RefCell::new(BridgeState {
            provides: config.provides.clone(),
            grants: config.granted.iter().cloned().collect(),
        }));

        let install = context.with(|ctx| -> rquickjs::Result<()> {
            let provider_cb = bridge.clone();
            let provider_register = Function::new(
                ctx.clone(),
                move |ctx, role: String, implementation| -> rquickjs::Result<()> {
                    register_provider(&ctx, &provider_cb, &role, implementation)
                },
            )?;
            ctx.globals().set("__myt_providers_register", provider_register)?;

            let sources_register = Function::new(
                ctx.clone(),
                move |ctx, implementation| -> rquickjs::Result<()> {
                    register_sources(&ctx, implementation)
                },
            )?;
            ctx.globals().set("__myt_sources_register", sources_register)?;

            let authorize_cb = bridge.clone();
            let authorize = Function::new(
                ctx.clone(),
                move |ctx, permission: String| -> rquickjs::Result<()> {
                    if authorize_cb.borrow().grants.contains(&permission) {
                        Ok(())
                    } else {
                        Err(Exception::throw_message(
                            &ctx,
                            &format!("插件未授予权限：{permission}"),
                        ))
                    }
                },
            )?;
            ctx.globals().set("__myt_authorize", authorize)?;

            let fetch_cb = bridge.clone();
            let host_fetch = Function::new(
                ctx.clone(),
                move |ctx, request_json: String| -> rquickjs::Result<String> {
                    let granted = fetch_cb.borrow().grants.clone();
                    host_fetch(&request_json, &granted).map_err(|message| Exception::throw_message(&ctx, &message))
                },
            )?;
            ctx.globals().set("__myt_fetch", host_fetch)?;
            ctx.globals().set("__myt_plugin_id", config.plugin_id.clone())?;
            Ok(())
        });
        if let Err(err) = install {
            let message = context.with(|ctx| map_engine_error(&ctx, err, "安装宿主 API 失败"));
            return Err(message);
        }

        let bootstrap = context.with(|ctx| {
            ctx.eval::<(), _>(BOOTSTRAP_JS)
                .map_err(|err| map_engine_error(&ctx, err, "初始化宿主 API 失败"))
        });
        if let Err(message) = bootstrap {
            return Err(message);
        }

        Ok(Self {
            context,
            _runtime: runtime,
            bridge,
            deadline,
            timed_out,
            timeout_ms: config.timeout_ms,
        })
    }

    fn begin_execution(&self) {
        self.timed_out.set(false);
        let timeout = Duration::from_millis(self.timeout_ms);
        let deadline = Instant::now()
            .checked_add(timeout)
            .unwrap_or_else(|| Instant::now() + Duration::from_secs(365 * 24 * 3600));
        self.deadline.set(Some(deadline));
    }

    fn end_execution(&self) {
        self.deadline.set(None);
    }

    fn run_entry(&self, config: &ActivateConfig) -> Result<JsonValue, String> {
        let entry_name = config
            .entry
            .trim_start_matches("./")
            .trim_start_matches('/')
            .to_string();
        let entry_name = if entry_name.is_empty() {
            "entry.mjs".to_string()
        } else {
            entry_name
        };
        let source = config.source.clone();
        self.begin_execution();
        let outcome: Result<JsonValue, String> = self.context.with(|ctx| {
            let declared = Module::declare(ctx.clone(), entry_name.as_str(), source)
                .map_err(|err| map_engine_error(&ctx, err, "编译入口脚本失败"))?;
            let (module, promise) = declared
                .eval()
                .map_err(|err| map_engine_error(&ctx, err, "执行入口脚本失败"))?;
            promise
                .finish::<()>()
                .map_err(|err| map_engine_error(&ctx, err, "执行入口脚本失败"))?;

            // 兼容 `export default { activate(ctx) {...}, deactivate(ctx) {...} }` 写法：
            // 入口脚本可显式提供生命周期钩子，钩子入参即宿主 API。
            let namespace: Object = module
                .namespace()
                .map_err(|err| map_engine_error(&ctx, err, "读取入口导出失败"))?;
            let default_export: Value = namespace
                .get("default")
                .map_err(|err| map_engine_error(&ctx, err, "读取入口导出失败"))?;
            if let Some(export) = default_export.as_object() {
                ctx.globals()
                    .set("__myt_default_export", export.clone())
                    .map_err(|err| map_engine_error(&ctx, err, "保存入口导出失败"))?;
                let lifecycle: Value = ctx
                    .eval("globalThis.__myt_lifecycle(\"activate\")")
                    .map_err(|err| map_engine_error(&ctx, err, "调用插件 activate 失败"))?;
                let promise = lifecycle
                    .as_promise()
                    .cloned()
                    .ok_or_else(|| "调用插件 activate 失败：生命周期调度未返回 Promise".to_string())?;
                promise
                    .finish::<Value>()
                    .map_err(|err| map_engine_error(&ctx, err, "等待插件 activate 失败"))?;
            }

            let report: String = ctx
                .eval("globalThis.__myt_registration_report()")
                .map_err(|err| map_engine_error(&ctx, err, "读取插件注册结果失败"))?;
            let registrations: JsonValue = serde_json::from_str(&report)
                .map_err(|err| format!("读取插件注册结果失败：{err}"))?;
            Ok(json!({ "ok": true, "registrations": registrations }))
        });
        self.end_execution();
        match outcome {
            Ok(value) => Ok(value),
            Err(message) => {
                if self.timed_out.get() {
                    Err(format!("插件激活超时（{} ms）", self.timeout_ms))
                } else {
                    Err(message)
                }
            }
        }
    }

    fn run_deactivate_hook(&self) {
        self.begin_execution();
        let outcome = self.context.with(|ctx| -> Result<(), String> {
            let value: Value = ctx
                .eval("globalThis.__myt_lifecycle(\"deactivate\")")
                .map_err(|err| map_engine_error(&ctx, err, "调用插件 deactivate 失败"))?;
            if let Some(promise) = value.as_promise().cloned() {
                promise
                    .finish::<Value>()
                    .map_err(|err| map_engine_error(&ctx, err, "等待插件 deactivate 失败"))?;
            }
            Ok(())
        });
        self.end_execution();
        let _ = outcome;
    }

    fn invoke(&self, method: &str, params_json: &str) -> Result<String, String> {
        // 先校验入参是合法 JSON，避免把坏数据送进脚本。
        serde_json::from_str::<JsonValue>(params_json)
            .map_err(|err| format!("调用 {method} 的入参不是合法 JSON：{err}"))?;
        self.begin_execution();
        let outcome: Result<String, String> = self.context.with(|ctx| {
            ctx.globals()
                .set("__myt_call_method", method.to_string())
                .map_err(|err| map_engine_error(&ctx, err, "准备调用失败"))?;
            ctx.globals()
                .set("__myt_call_payload", params_json.to_string())
                .map_err(|err| map_engine_error(&ctx, err, "准备调用失败"))?;
            let value: Value = ctx
                .eval("globalThis.__myt_invoke(globalThis.__myt_call_method, globalThis.__myt_call_payload)")
                .map_err(|err| map_engine_error(&ctx, err, &format!("调用 {method} 失败")))?;
            let promise = value
                .as_promise()
                .cloned()
                .ok_or_else(|| format!("调用 {method} 失败：脚本调度函数未返回 Promise"))?;
            let output: String = promise
                .finish::<String>()
                .map_err(|err| map_engine_error(&ctx, err, &format!("调用 {method} 失败")))?;
            serde_json::from_str::<JsonValue>(&output)
                .map_err(|err| format!("调用 {method} 返回了无法解析的 JSON：{err}"))?;
            Ok(output)
        });
        self.end_execution();
        match outcome {
            Ok(output) => Ok(output),
            Err(message) => {
                if self.timed_out.get() {
                    Err(format!("插件执行超时（{} ms）：{method}", self.timeout_ms))
                } else {
                    Err(message)
                }
            }
        }
    }
}

pub fn activate(config_json: &str) -> Result<String, String> {
    let config = parse_config(config_json)?;
    // 同一插件重复激活（例如热更新或上次异常残留）先释放旧实例。
    INSTANCES.with(|instances| instances.borrow_mut().remove(&config.plugin_id));
    let instance = Instance::create(&config)?;
    let report = instance.run_entry(&config)?;
    INSTANCES.with(|instances| {
        instances.borrow_mut().insert(config.plugin_id.clone(), instance);
    });
    Ok(report.to_string())
}

pub fn invoke(plugin_id: &str, method: &str, params_json: &str) -> Result<String, String> {
    let method = method.trim();
    if method.is_empty() {
        return Err("插件调用方法不能为空".to_string());
    }
    INSTANCES.with(|instances| {
        let instances = instances.borrow();
        let instance = instances
            .get(plugin_id)
            .ok_or_else(|| format!("QuickJS 插件未激活或实例不存在：{plugin_id}"))?;
        instance.invoke(method, params_json)
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn config(plugin_id: &str, source: &str, extra: JsonValue) -> String {
        let mut cfg = json!({
            "pluginId": plugin_id,
            "entry": "main.mjs",
            "source": source,
            "provides": ["media.home", "audio.music"],
            "permissions": ["network.http", "audio.music"],
            "granted": [],
            "timeoutMs": 2000,
        });
        if let (Some(target), Some(extra)) = (cfg.as_object_mut(), extra.as_object()) {
            for (key, value) in extra {
                target.insert(key.clone(), value.clone());
            }
        }
        cfg.to_string()
    }

    const SAMPLE_PLUGIN: &str = r#"
import { providers, sources, authorize, pluginId } from "mytranscript";
import { greet } from "./lib/hello.js";

let deactivated = false;

export default {
  activate(api) {
    providers.register("media.home", {
      async search(payload) {
        if (payload.fail) throw new Error("search exploded");
        return { plugin: pluginId, items: [{ id: "t1", title: greet(payload.query || "home") }] };
      },
      async ping(payload) { return { pong: payload.value ?? null, deactivated }; },
    });
    sources.register({
      async search(query, options) { return { query, page: options.page ?? 1 }; },
      async getStream(track, quality) { return { url: "https://example.test/" + track.id + "." + quality, from: authorize("network.http") || "granted" }; },
    });
  },
  deactivate() { deactivated = true; },
};
"#;

    const LIB_MODULE: &str = r#"
export function greet(name) { return "hello " + name; }
"#;

    #[test]
    fn activates_executes_providers_and_sources() {
        let id = "test.android.quickjs.providers";
        let _ = deactivate(id);
        let extra = json!({
            "granted": ["network.http"],
            "files": { "main.mjs": SAMPLE_PLUGIN, "lib/hello.js": LIB_MODULE },
        });
        let report = activate(&config(id, "", extra)).expect("activation should succeed");
        let parsed: JsonValue = serde_json::from_str(&report).unwrap();
        assert_eq!(parsed["ok"], true);
        assert!(is_active(id));
        let roles: Vec<&str> = parsed["registrations"]["providers"]
            .as_array()
            .unwrap()
            .iter()
            .map(|p| p["role"].as_str().unwrap())
            .collect();
        assert!(roles.contains(&"media.home"));
        let source_methods: Vec<&str> = parsed["registrations"]["sources"]
            .as_array()
            .unwrap()
            .iter()
            .map(|m| m.as_str().unwrap())
            .collect();
        assert!(source_methods.contains(&"getStream"));

        // provider method call (async + relative module import)
        let out = invoke(id, "media.home.search", r#"{"query":"radio"}"#).expect("provider invoke");
        let value: JsonValue = serde_json::from_str(&out).unwrap();
        assert_eq!(value["plugin"], id);
        assert_eq!(value["items"][0]["title"], "hello radio");

        // sources.getStream returns an object without any host fetch
        let out = invoke(id, "sources.getStream", r#"{"track":{"id":"abc"},"quality":"320"}"#)
            .expect("source invoke");
        let value: JsonValue = serde_json::from_str(&out).unwrap();
        assert_eq!(value["url"], "https://example.test/abc.320");

        // script errors surface as readable messages instead of panicking
        let err = invoke(id, "media.home.search", r#"{"fail":true}"#).unwrap_err();
        assert!(err.contains("search exploded"), "unexpected error: {err}");

        // unknown methods / roles are rejected
        assert!(invoke(id, "media.home.nope", "{}").unwrap_err().contains("未实现"));
        assert!(invoke(id, "sources.missing", "{}").unwrap_err().contains("未实现方法"));

        assert!(deactivate(id));
        assert!(!is_active(id));
        assert!(!deactivate(id));
        assert!(invoke(id, "media.home.ping", "{}").unwrap_err().contains("未激活"));
    }

    #[test]
    fn authorization_tracks_grants_and_rejects_undeclared_permissions() {
        let id = "test.android.quickjs.grants";
        let _ = deactivate(id);
        let source = r#"
import { providers, authorize } from "mytranscript";
export default {
  activate() {
    providers.register("audio.music", {
      async check() {
        authorize("network.http");
        return { ok: true };
      },
    });
  },
};
"#;
        // granted contains network.http (declared) plus an undeclared item that must be trimmed
        let extra = json!({ "granted": ["network.http", "filesystem.write"] });
        activate(&config(id, source, extra)).expect("activate");
        assert!(invoke(id, "audio.music.check", "{}").is_ok());
        // revoke: the script call must now fail with the permission message
        assert!(update_grants(id, r#"[]"#));
        let err = invoke(id, "audio.music.check", "{}").unwrap_err();
        assert!(err.contains("未授予权限"), "unexpected error: {err}");
        // restore through direct grant update
        assert!(update_grants(id, r#"["network.http"]"#));
        assert!(invoke(id, "audio.music.check", "{}").is_ok());
        // undeclared permission cannot be granted at activation time
        let id2 = "test.android.quickjs.undeclared";
        activate(&config(id2, source, json!({ "granted": ["filesystem.write"] }))).expect("activate");
        let err = invoke(id2, "audio.music.check", "{}").unwrap_err();
        assert!(err.contains("未授予权限"), "unexpected error: {err}");
        assert_eq!(update_grants("missing.plugin", "[]"), false);
        deactivate(id);
        deactivate(id2);
    }

    #[test]
    fn timeout_interrupts_infinite_loops() {
        let id = "test.android.quickjs.timeout";
        let _ = deactivate(id);
        let source = r#"
import { providers } from "mytranscript";
export default {
  activate() {
    providers.register("media.home", {
      async spin() { for (;;) {} },
    });
  },
};
"#;
        activate(&config(id, source, json!({ "timeoutMs": 120 }))).expect("activate");
        let err = invoke(id, "media.home.spin", "{}").unwrap_err();
        assert!(err.contains("超时"), "unexpected error: {err}");
        // the runtime stays usable after an interrupt
        deactivate(id);
        let spin_activate = r#"
import { providers } from "mytranscript";
export default {
  activate() {
    providers.register("media.home", { async ping() { return { ok: true }; } });
    while (true) {}
  },
};
"#;
        let err = activate(&config(id, spin_activate, json!({ "timeoutMs": 120 }))).unwrap_err();
        assert!(err.contains("超时"), "unexpected error: {err}");
        assert!(!is_active(id));
    }

    #[test]
    fn reactivation_replaces_previous_instance_and_restores_after_restart() {
        let id = "test.android.quickjs.restart";
        let _ = deactivate(id);
        let v1 = r#"
import { providers } from "mytranscript";
export default { activate() { providers.register("media.home", { async version() { return { v: 1 }; } }); } };
"#;
        let v2 = r#"
import { providers } from "mytranscript";
export default { activate() { providers.register("media.home", { async version() { return { v: 2 }; } }); } };
"#;
        activate(&config(id, v1, json!({}))).expect("v1");
        let out = invoke(id, "media.home.version", "{}").unwrap();
        assert_eq!(out, r#"{"v":1}"#);
        // simulate restart: process drops all instances, plugin is re-activated from persisted package
        assert!(deactivate(id));
        activate(&config(id, v2, json!({}))).expect("v2");
        let out = invoke(id, "media.home.version", "{}").unwrap();
        assert_eq!(out, r#"{"v":2}"#);
        // activating again while active replaces the old instance
        activate(&config(id, v1, json!({}))).expect("v1 again");
        let out = invoke(id, "media.home.version", "{}").unwrap();
        assert_eq!(out, r#"{"v":1}"#);
        deactivate(id);
    }

    #[test]
    fn network_bridge_enforces_grant_https_and_lx_request_callback() {
        let id = "test.android.quickjs.network";
        let _ = deactivate(id);
        let source = r#"
import { providers, fetch } from "mytranscript";
export default {
  activate() {
    providers.register("audio.music", {
      async viaFetch(payload) {
        try {
          await fetch((payload && payload.url) || "https://example.invalid/never-called");
          return { ok: true };
        } catch (err) {
          return { ok: false, message: String(err && err.message || err) };
        }
      },
      async viaLx() {
        return await new Promise(function (resolve) {
          globalThis.lx.request("http://example.invalid/blocked", { method: "GET" }, function (err, resp, body) {
            resolve({
              hasResponse: resp !== null,
              body: body,
              message: err ? String(err.message || err) : "",
            });
          });
        });
      },
    });
  },
};
"#;
        // Without network.http the host rejects both fetch() and lx.request().
        activate(&config(id, source, json!({}))).expect("activate without grant");
        let out: JsonValue = serde_json::from_str(&invoke(id, "audio.music.viaFetch", "{}").unwrap()).unwrap();
        assert_eq!(out["ok"], false);
        assert!(out["message"].as_str().unwrap().contains("未授予权限"), "unexpected: {out}");
        let out: JsonValue = serde_json::from_str(&invoke(id, "audio.music.viaLx", "{}").unwrap()).unwrap();
        assert_eq!(out["hasResponse"], false);
        assert!(out["message"].as_str().unwrap().contains("未授予权限"), "unexpected: {out}");
        deactivate(id);

        // With the grant, non-HTTPS URLs are rejected before any socket is opened; lx.request
        // forwards the same error to its node-style callback.
        activate(&config(id, source, json!({ "granted": ["network.http"] }))).expect("activate with grant");
        let out: JsonValue = serde_json::from_str(
            &invoke(id, "audio.music.viaFetch", r#"{"url":"http://example.invalid/blocked"}"#).unwrap(),
        )
        .unwrap();
        assert_eq!(out["ok"], false);
        assert!(out["message"].as_str().unwrap().contains("仅允许 HTTPS"), "unexpected: {out}");

        let out: JsonValue = serde_json::from_str(&invoke(id, "audio.music.viaLx", "{}").unwrap()).unwrap();
        assert_eq!(out["hasResponse"], false);
        assert!(out["message"].as_str().unwrap().contains("仅允许 HTTPS"), "unexpected: {out}");
        deactivate(id);

        let grants: HashSet<String> = ["network.http".to_string()].into_iter().collect();
        assert!(parse_http_request(r#"{"url":"http://example.test"}"#, &grants).unwrap_err().contains("HTTPS"));
        assert!(parse_http_request(r#"{"url":"file:///etc/passwd"}"#, &grants).unwrap_err().contains("HTTPS"));
        assert!(parse_http_request(r#"{"url":"https://example.test","headers":{"Host":"evil"}}"#, &grants).unwrap_err().contains("不允许设置"));
        assert!(parse_http_request(r#"{"url":"https://example.test","headers":{"X-Test":"a\r\nb"}}"#, &grants).unwrap_err().contains("非法字符"));
        assert!(parse_http_request(r#"{"url":"https://example.test","method":"TRACE"}"#, &grants).unwrap_err().contains("不支持的 HTTP 方法"));
        let spec = parse_http_request(r#"{"url":"https://example.test/api","method":"post","timeoutMs":999999}"#, &grants).unwrap();
        assert_eq!(spec.method, "POST");
        assert_eq!(spec.timeout_ms, MAX_HTTP_TIMEOUT_MS);
    }

    #[test]
    fn rejects_bad_config_and_invalid_invoke_params() {
        assert!(activate("not json").unwrap_err().contains("合法 JSON"));
        let err = activate(&config("test.android.quickjs.bad", "export default {};", json!({ "entry": "missing.mjs", "source": "" })))
            .unwrap_err();
        assert!(err.contains("缺少入口脚本"), "unexpected error: {err}");
        let id = "test.android.quickjs.params";
        activate(&config(id, "export default {};", json!({}))).expect("activate");
        let err = invoke(id, "media.home.x", "not-json").unwrap_err();
        assert!(err.contains("入参不是合法 JSON"), "unexpected error: {err}");
        assert!(invoke(id, "", "{}").unwrap_err().contains("不能为空"));
        deactivate(id);
    }
}
