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
use serde_json::{json, Value as JsonValue};

use mt_plugin_protocol::host_methods::{
    CREDENTIALS_DELETE, CREDENTIALS_GET, CREDENTIALS_SET, EVENTS_SUBSCRIBE, HTTP_REQUEST,
    STORAGE_GET, STORAGE_REMOVE, STORAGE_SET,
};
use mt_plugin_protocol::RpcError;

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
  };
  globalThis.__myt_api = api;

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
                if let Some(limit) = deadline.get() {
                    if Instant::now() >= limit {
                        timed_out.set(true);
                        return true;
                    }
                }
                false
            })));
        }
        runtime.set_loader(PluginModuleResolver, PluginModuleLoader);

        let context = Context::full(&runtime).map_err(|e| RuntimeError::EngineInit(e.to_string()))?;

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
                                    ))
                                }
                            };
                            let call_context = match call_context_cb.borrow().clone() {
                                Some(context) => context,
                                None => {
                                    return EnvelopeResult::Error(RpcError::new(
                                        "host_error",
                                        "plugin call context is not set",
                                    ))
                                }
                            };
                            let params: JsonValue = match serde_json::from_str(&params_json) {
                                Ok(params) => params,
                                Err(err) => {
                                    return EnvelopeResult::Error(RpcError::invalid_request(format!(
                                        "invalid host call params: {err}"
                                    )))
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
                ctx.eval::<(), _>(BOOTSTRAP_JS).map_err(|_| take_js_error(&ctx))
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
mod tests {
    use std::cell::RefCell;
    use std::sync::Arc;
    use std::time::Duration;

    use mt_plugin_protocol::RpcError;
    use serde_json::{json, Value};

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
            self.calls.borrow_mut().push((method.to_string(), params.clone()));
            match method {
                "http.request" => {
                    if params.get("method").and_then(Value::as_str) == Some("DELETE") {
                        return Err(RpcError::new("permission_denied", "DELETE is not allowed"));
                    }
                    Ok(json!({
                        "status": 200,
                        "headers": { "content-type": "application/json" },
                        "body": "{\"items\":[{\"id\":\"1\",\"title\":\"Hello\"}]}"
                    }))
                }
                "storage.get" => Ok(params.get("key").cloned().map(|k| {
                    if k == "token" { json!("stored-token") } else { Value::Null }
                }).unwrap_or(Value::Null)),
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
            .invoke("commands.invoke", json!({ "id": "sync", "args": { "full": true } }))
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
            .load_plugin("bad.one", "export const x = 1;", Arc::new(MockHost::default()))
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
}