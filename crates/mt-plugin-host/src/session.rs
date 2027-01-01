//! 宿主会话：管理多个插件的 QuickJS worker，并处理 `plugin.*` RPC 请求。
//!
//! 每个插件独占一个 worker 线程和一个 QuickJS Runtime；worker 之间不共享
//! 全局对象或 JS 堆。宿主会话本身不直接实现宿主能力，只通过 [`HostCaller`]
//! 把插件请求转回主程序能力代理。

use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, mpsc};
use std::thread;
use std::time::Duration;

use mt_plugin_protocol::rpc::{error_codes, plugin_methods};
use mt_plugin_protocol::{RpcError, RpcMessage};
use mt_plugin_runtime::{HostBridge, HostCallContext, PluginRuntime, RuntimeError, RuntimeLimits};
use serde::Deserialize;
use serde_json::{Value, json};

/// 单个插件调用的宿主会话等待上限。
///
/// JS 自身受 `RuntimeLimits::invocation_timeout`（默认 10 秒）约束；这里留出余量
/// 覆盖插件执行期间串行发生的宿主调用（例如多次 HTTP）。
const WORKER_REPLY_TIMEOUT: Duration = Duration::from_secs(60);

/// worker 向主程序发起宿主能力调用的入口。
pub trait HostCaller: Send + Sync {
    /// 发起一次 `host_call` 并阻塞等待主程序返回 `host_result`。
    fn call(
        &self,
        call_id: String,
        plugin_id: String,
        method: String,
        params: Value,
    ) -> Result<Value, RpcError>;
}

struct RuntimeHostBridge {
    caller: Arc<dyn HostCaller>,
    plugin_id: String,
    next_call_id: AtomicU64,
}

impl HostBridge for RuntimeHostBridge {
    fn call_host(
        &self,
        _context: &HostCallContext,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError> {
        let seq = self.next_call_id.fetch_add(1, Ordering::Relaxed);
        let call_id = format!("{}:{seq}", self.plugin_id);
        self.caller
            .call(call_id, self.plugin_id.clone(), method.to_string(), params)
    }
}

enum WorkerCommand {
    Invoke {
        method: String,
        params: Value,
        reply: mpsc::SyncSender<Result<Value, RuntimeError>>,
    },
    Shutdown,
}

struct PluginHandle {
    tx: mpsc::Sender<WorkerCommand>,
}

#[derive(Debug, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
struct HostRuntimeLimits {
    memory_limit_bytes: Option<usize>,
    stack_size_bytes: Option<usize>,
    invocation_timeout_ms: Option<u64>,
}

impl HostRuntimeLimits {
    fn into_limits(self) -> RuntimeLimits {
        let mut limits = RuntimeLimits::default();
        if let Some(value) = self.memory_limit_bytes {
            limits.memory_limit_bytes = value;
        }
        if let Some(value) = self.stack_size_bytes {
            limits.stack_size_bytes = value;
        }
        if let Some(value) = self.invocation_timeout_ms {
            limits.invocation_timeout = Duration::from_millis(value);
        }
        limits
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct LoadParams {
    plugin_id: String,
    entry_source: String,
    #[serde(default)]
    limits: Option<HostRuntimeLimits>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct PluginIdParams {
    plugin_id: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct InvokeParams {
    plugin_id: String,
    method: String,
    #[serde(default)]
    params: Value,
}

/// 与传输无关的插件宿主会话。
pub struct HostSession {
    caller: Arc<dyn HostCaller>,
    plugins: Mutex<HashMap<String, PluginHandle>>,
}

impl HostSession {
    pub fn new(caller: Arc<dyn HostCaller>) -> Self {
        Self {
            caller,
            plugins: Mutex::new(HashMap::new()),
        }
    }

    /// 当前存活的插件 ID。
    pub fn plugin_ids(&self) -> Vec<String> {
        let mut ids: Vec<String> = self
            .plugins
            .lock()
            .map(|map| map.keys().cloned().collect())
            .unwrap_or_default();
        ids.sort();
        ids
    }

    /// 加载一个插件并等待其完成 `activate`。
    pub fn load(
        &self,
        plugin_id: &str,
        entry_source: &str,
        limits: RuntimeLimits,
    ) -> Result<(), RpcError> {
        let mut map = self
            .plugins
            .lock()
            .map_err(|_| RpcError::new(error_codes::HOST_ERROR, "plugin map poisoned"))?;
        if map.contains_key(plugin_id) {
            return Err(RpcError::new(
                error_codes::INVALID_REQUEST,
                format!("plugin `{plugin_id}` is already loaded"),
            ));
        }

        // state-ok: 插件宿主 worker 线程启动握手与命令队列通道。
        let (ready_tx, ready_rx) = mpsc::sync_channel::<Result<(), RuntimeError>>(1);
        // state-ok: 插件宿主 worker 线程命令队列通道。
        let (cmd_tx, cmd_rx) = mpsc::channel::<WorkerCommand>();
        let caller = self.caller.clone();
        let plugin_id_owned = plugin_id.to_string();
        let entry = entry_source.to_string();

        thread::Builder::new()
            .name(format!("mt-plugin:{plugin_id}"))
            .spawn(move || {
                run_worker(plugin_id_owned, entry, limits, caller, ready_tx, cmd_rx);
            })
            .map_err(|err| {
                RpcError::new(
                    error_codes::HOST_ERROR,
                    format!("failed to start plugin worker: {err}"),
                )
            })?;

        match ready_rx.recv_timeout(WORKER_REPLY_TIMEOUT) {
            Ok(Ok(())) => {
                map.insert(plugin_id.to_string(), PluginHandle { tx: cmd_tx });
                Ok(())
            }
            Ok(Err(err)) => Err(runtime_error_to_rpc(err)),
            Err(_) => Err(RpcError::new(
                error_codes::PLUGIN_TIMEOUT,
                format!("plugin `{plugin_id}` load timed out"),
            )),
        }
    }

    /// 卸载插件并通知其 worker 退出。
    pub fn unload(&self, plugin_id: &str) -> Result<(), RpcError> {
        let handle = self
            .plugins
            .lock()
            .map_err(|_| RpcError::new(error_codes::HOST_ERROR, "plugin map poisoned"))?
            .remove(plugin_id);
        match handle {
            Some(handle) => {
                let _ = handle.tx.send(WorkerCommand::Shutdown);
                Ok(())
            }
            None => Err(RpcError::new(
                error_codes::NOT_FOUND,
                format!("plugin `{plugin_id}` is not loaded"),
            )),
        }
    }

    /// 调用插件方法。
    pub fn invoke(&self, plugin_id: &str, method: &str, params: Value) -> Result<Value, RpcError> {
        let tx = self
            .plugins
            .lock()
            .map_err(|_| RpcError::new(error_codes::HOST_ERROR, "plugin map poisoned"))?
            .get(plugin_id)
            .map(|handle| handle.tx.clone())
            .ok_or_else(|| {
                RpcError::new(
                    error_codes::NOT_FOUND,
                    format!("plugin `{plugin_id}` is not loaded"),
                )
            })?;

        // state-ok: 插件宿主 worker 单次调用应答通道，随调用结束释放。
        let (reply_tx, reply_rx) = mpsc::sync_channel(1);
        tx.send(WorkerCommand::Invoke {
            method: method.to_string(),
            params,
            reply: reply_tx,
        })
        .map_err(|_| {
            RpcError::new(
                error_codes::PLUGIN_ERROR,
                format!("plugin `{plugin_id}` worker is not running"),
            )
        })?;

        match reply_rx.recv_timeout(WORKER_REPLY_TIMEOUT) {
            Ok(Ok(value)) => Ok(value),
            Ok(Err(err)) => Err(runtime_error_to_rpc(err)),
            Err(_) => Err(RpcError::new(
                error_codes::PLUGIN_TIMEOUT,
                format!("plugin `{plugin_id}` call `{method}` timed out"),
            )),
        }
    }

    /// 停止并清理所有插件 worker（宿主退出时调用）。
    pub fn shutdown(&self) {
        let handles: Vec<PluginHandle> = match self.plugins.lock() {
            Ok(mut map) => map.drain().map(|(_, handle)| handle).collect(),
            Err(_) => Vec::new(),
        };
        for handle in handles {
            let _ = handle.tx.send(WorkerCommand::Shutdown);
        }
    }

    /// 处理一条 `RpcRequest` 并生成对应的 `RpcResult`。
    pub fn handle_request(&self, id: u64, method: &str, params: Value) -> RpcMessage {
        let result = match method {
            plugin_methods::PLUGIN_LOAD => {
                let parsed: LoadParams = match serde_json::from_value(params) {
                    Ok(parsed) => parsed,
                    Err(err) => {
                        return RpcMessage::error(
                            id,
                            RpcError::invalid_request(format!("invalid plugin.load params: {err}")),
                        );
                    }
                };
                let limits = parsed
                    .limits
                    .map(HostRuntimeLimits::into_limits)
                    .unwrap_or_default();
                self.load(&parsed.plugin_id, &parsed.entry_source, limits)
                    .map(|()| Value::Null)
            }
            plugin_methods::PLUGIN_UNLOAD => {
                let parsed: PluginIdParams = match serde_json::from_value(params) {
                    Ok(parsed) => parsed,
                    Err(err) => {
                        return RpcMessage::error(
                            id,
                            RpcError::invalid_request(format!(
                                "invalid plugin.unload params: {err}"
                            )),
                        );
                    }
                };
                self.unload(&parsed.plugin_id).map(|()| Value::Null)
            }
            plugin_methods::PLUGIN_INVOKE => {
                let parsed: InvokeParams = match serde_json::from_value(params) {
                    Ok(parsed) => parsed,
                    Err(err) => {
                        return RpcMessage::error(
                            id,
                            RpcError::invalid_request(format!(
                                "invalid plugin.invoke params: {err}"
                            )),
                        );
                    }
                };
                self.invoke(&parsed.plugin_id, &parsed.method, parsed.params)
            }
            plugin_methods::HOST_PING => Ok(json!({
                "pong": true,
                "plugins": self.plugin_ids(),
            })),
            other => Err(RpcError::new(
                error_codes::INVALID_REQUEST,
                format!("unknown request method `{other}`"),
            )),
        };

        match result {
            Ok(value) => RpcMessage::result(id, value),
            Err(error) => RpcMessage::error(id, error),
        }
    }
}

fn run_worker(
    plugin_id: String,
    entry_source: String,
    limits: RuntimeLimits,
    caller: Arc<dyn HostCaller>,
    ready_tx: mpsc::SyncSender<Result<(), RuntimeError>>,
    cmd_rx: mpsc::Receiver<WorkerCommand>,
) {
    let mut runtime = match PluginRuntime::new(limits) {
        Ok(runtime) => runtime,
        Err(err) => {
            let _ = ready_tx.send(Err(err));
            return;
        }
    };
    let bridge = Arc::new(RuntimeHostBridge {
        caller,
        plugin_id: plugin_id.clone(),
        next_call_id: AtomicU64::new(1),
    });
    if let Err(err) = runtime.load_plugin(plugin_id, &entry_source, bridge) {
        let _ = ready_tx.send(Err(err));
        return;
    }
    if ready_tx.send(Ok(())).is_err() {
        return;
    }

    while let Ok(command) = cmd_rx.recv() {
        match command {
            WorkerCommand::Invoke {
                method,
                params,
                reply,
            } => {
                let result = runtime.invoke(&method, params);
                let _ = reply.send(result);
            }
            WorkerCommand::Shutdown => break,
        }
    }
    runtime.unload();
}

fn runtime_error_to_rpc(error: RuntimeError) -> RpcError {
    match error {
        RuntimeError::Timeout { .. } => {
            RpcError::new(error_codes::PLUGIN_TIMEOUT, error.to_string())
        }
        RuntimeError::Host(error) => error,
        RuntimeError::NotLoaded | RuntimeError::AlreadyLoaded | RuntimeError::InvalidLimits(_) => {
            RpcError::new(error_codes::INVALID_REQUEST, error.to_string())
        }
        RuntimeError::InvalidResult(_) => {
            RpcError::new(error_codes::INVALID_RESPONSE, error.to_string())
        }
        RuntimeError::Load(_) | RuntimeError::Plugin { .. } | RuntimeError::EngineInit(_) => {
            RpcError::new(error_codes::PLUGIN_ERROR, error.to_string())
        }
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Mutex;

    use super::*;

    #[derive(Default)]
    struct RecordingCaller {
        calls: Mutex<Vec<(String, String, String, Value)>>,
    }

    impl HostCaller for RecordingCaller {
        fn call(
            &self,
            call_id: String,
            plugin_id: String,
            method: String,
            params: Value,
        ) -> Result<Value, RpcError> {
            self.calls
                .lock()
                .unwrap()
                .push((call_id, plugin_id, method.clone(), params.clone()));
            match method.as_str() {
                "http.request" => Ok(json!({ "status": 200, "body": "{\"ok\":true}" })),
                "storage.get" => Ok(json!("stored")),
                _ => Err(RpcError::permission_denied("not granted")),
            }
        }
    }

    const PLUGIN: &str = r#"
        import { http, storage } from "mytranscript";
        export default {
            async activate(ctx) {
                if (storage.get("k") !== "stored") throw new Error("storage failed");
                ctx.sources.register({
                    async search(query) {
                        const res = await http.get("https://example.test/?q=" + query);
                        return { query, ok: JSON.parse(res.body).ok };
                    },
                });
            },
        };
    "#;

    fn result_of(message: RpcMessage) -> Result<Value, RpcError> {
        match message {
            RpcMessage::RpcResult { result, error, .. } => match error {
                Some(error) => Err(error),
                None => Ok(result),
            },
            other => panic!("unexpected message: {other:?}"),
        }
    }

    #[test]
    fn loads_invokes_and_unloads_plugin_through_session() {
        let caller = Arc::new(RecordingCaller::default());
        let session = HostSession::new(caller.clone());

        let load = session.handle_request(
            1,
            plugin_methods::PLUGIN_LOAD,
            json!({ "pluginId": "demo", "entrySource": PLUGIN }),
        );
        assert_eq!(result_of(load).unwrap(), Value::Null);

        let invoke = session.handle_request(
            2,
            plugin_methods::PLUGIN_INVOKE,
            json!({ "pluginId": "demo", "method": "sources.search", "params": { "query": "jazz" } }),
        );
        let value = result_of(invoke).unwrap();
        assert_eq!(value, json!({ "query": "jazz", "ok": true }));

        let unload = session.handle_request(
            3,
            plugin_methods::PLUGIN_UNLOAD,
            json!({ "pluginId": "demo" }),
        );
        assert_eq!(result_of(unload).unwrap(), Value::Null);

        let missing = session.handle_request(
            4,
            plugin_methods::PLUGIN_INVOKE,
            json!({ "pluginId": "demo", "method": "sources.search", "params": {} }),
        );
        assert_eq!(result_of(missing).unwrap_err().code, error_codes::NOT_FOUND);

        let calls = caller.calls.lock().unwrap();
        assert_eq!(calls.len(), 2);
        assert_eq!(calls[0].1, "demo");
        assert_eq!(calls[0].2, "storage.get");
        assert_eq!(calls[1].2, "http.request");
    }

    #[test]
    fn ping_reports_loaded_plugins_and_unknown_method_is_rejected() {
        let session = HostSession::new(Arc::new(RecordingCaller::default()));
        let pong =
            result_of(session.handle_request(1, plugin_methods::HOST_PING, json!({}))).unwrap();
        assert_eq!(pong["pong"], true);

        let err = result_of(session.handle_request(2, "plugin.nope", json!({}))).unwrap_err();
        assert_eq!(err.code, error_codes::INVALID_REQUEST);
    }

    #[test]
    fn duplicate_load_and_missing_params_are_rejected() {
        let session = HostSession::new(Arc::new(RecordingCaller::default()));
        assert!(
            result_of(session.handle_request(
                1,
                plugin_methods::PLUGIN_LOAD,
                json!({ "entrySource": PLUGIN }),
            ))
            .is_err()
        );

        let load = session.handle_request(
            2,
            plugin_methods::PLUGIN_LOAD,
            json!({ "pluginId": "demo", "entrySource": PLUGIN }),
        );
        assert!(result_of(load).is_ok());

        let duplicate = session.handle_request(
            3,
            plugin_methods::PLUGIN_LOAD,
            json!({ "pluginId": "demo", "entrySource": PLUGIN }),
        );
        assert_eq!(
            result_of(duplicate).unwrap_err().code,
            error_codes::INVALID_REQUEST
        );

        let bad_limits = session.handle_request(
            4,
            plugin_methods::PLUGIN_LOAD,
            json!({
                "pluginId": "bad",
                "entrySource": "export default {};",
                "limits": { "memoryLimitBytes": 1024 }
            }),
        );
        assert_eq!(
            result_of(bad_limits).unwrap_err().code,
            error_codes::INVALID_REQUEST
        );
    }

    #[test]
    fn shutdown_clears_all_plugins() {
        let session = HostSession::new(Arc::new(RecordingCaller::default()));
        let _ = session.handle_request(
            1,
            plugin_methods::PLUGIN_LOAD,
            json!({ "pluginId": "demo", "entrySource": PLUGIN }),
        );
        assert_eq!(session.plugin_ids(), vec!["demo".to_string()]);
        session.shutdown();
        assert!(session.plugin_ids().is_empty());
    }
}
