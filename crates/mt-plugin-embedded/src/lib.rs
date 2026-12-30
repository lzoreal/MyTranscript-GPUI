//! 进程内插件宿主传输。
//!
//! 桌面端使用独立 `mt-plugin-host` 子进程；Android 端由 `:plugin_host` 独立进程
//! Service 承载本模块：Service 进程内加载共享 Rust `HostSession`，主进程通过
//! Binder 调用进入该 Service。本模块只负责把 `HostSession` 适配成管理器需要的
//! [`HostTransport`]，不改变插件能力代理与权限模型。

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use mt_plugin_host::{HostCaller, HostSession};
use mt_plugin_manager::{EmbeddedHostFactory, HostCallHandler, HostTransport, ManagerError};
use mt_plugin_protocol::rpc::{error_codes, plugin_methods};
use mt_plugin_protocol::{RpcError, RuntimeKind};
use mt_plugin_runtime::RuntimeLimits;
use serde_json::{Value, json};

struct EmbeddedCaller {
    handler: Arc<dyn HostCallHandler>,
}

impl HostCaller for EmbeddedCaller {
    fn call(
        &self,
        _call_id: String,
        plugin_id: String,
        method: String,
        params: Value,
    ) -> Result<Value, RpcError> {
        self.handler.handle_host_call(&plugin_id, &method, params)
    }
}

struct EmbeddedTransport {
    session: Arc<HostSession>,
    alive: AtomicBool,
}

impl HostTransport for EmbeddedTransport {
    fn request(&self, method: &str, params: Value) -> Result<Value, RpcError> {
        self.request_with_timeout(method, params, Duration::from_secs(30))
    }

    fn request_with_timeout(
        &self,
        method: &str,
        params: Value,
        _timeout: Duration,
    ) -> Result<Value, RpcError> {
        if !self.is_alive() {
            return Err(RpcError::new(
                error_codes::HOST_ERROR,
                "plugin host is not running",
            ));
        }
        match method {
            plugin_methods::PLUGIN_LOAD => {
                let plugin_id = params
                    .get("pluginId")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("plugin.load 缺少 pluginId"))?;
                let entry_source = params
                    .get("entrySource")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("plugin.load 缺少 entrySource"))?;
                let limits = params.get("limits").map(parse_limits).unwrap_or_default();
                self.session
                    .load(plugin_id, entry_source, limits)
                    .map(|()| json!(true))
            }
            plugin_methods::PLUGIN_UNLOAD => {
                let plugin_id = params
                    .get("pluginId")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("plugin.unload 缺少 pluginId"))?;
                self.session.unload(plugin_id).map(|()| json!(true))
            }
            plugin_methods::PLUGIN_INVOKE => {
                let plugin_id = params
                    .get("pluginId")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("plugin.invoke 缺少 pluginId"))?;
                let plugin_method = params
                    .get("method")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("plugin.invoke 缺少 method"))?;
                let invoke_params = params.get("params").cloned().unwrap_or(Value::Null);
                self.session.invoke(plugin_id, plugin_method, invoke_params)
            }
            "host.ping" => Ok(json!({ "pong": true })),
            other => Err(RpcError::invalid_request(format!("未知宿主方法：{other}"))),
        }
    }

    fn is_alive(&self) -> bool {
        self.alive.load(Ordering::SeqCst)
    }

    fn shutdown(&self) {
        self.alive.store(false, Ordering::SeqCst);
        self.session.shutdown();
    }
}

fn parse_limits(value: &Value) -> RuntimeLimits {
    let mut limits = RuntimeLimits::default();
    if let Some(v) = value
        .get("memoryLimitBytes")
        .and_then(Value::as_u64)
        .and_then(|v| usize::try_from(v).ok())
    {
        limits.memory_limit_bytes = v;
    }
    if let Some(v) = value
        .get("stackSizeBytes")
        .and_then(Value::as_u64)
        .and_then(|v| usize::try_from(v).ok())
    {
        limits.stack_size_bytes = v;
    }
    if let Some(v) = value.get("invocationTimeoutMs").and_then(Value::as_u64) {
        limits.invocation_timeout = Duration::from_millis(v);
    }
    limits
}

/// 进程内宿主工厂：每次需要宿主时创建一个独立的 `HostSession`。
pub struct InProcessHostFactory;

impl EmbeddedHostFactory for InProcessHostFactory {
    fn spawn(
        &self,
        handler: Arc<dyn HostCallHandler>,
    ) -> Result<Arc<dyn HostTransport>, ManagerError> {
        let session = Arc::new(HostSession::new(Arc::new(EmbeddedCaller { handler })));
        Ok(Arc::new(EmbeddedTransport {
            session,
            alive: AtomicBool::new(true),
        }))
    }
}

/// 便捷构造函数。
pub fn in_process_host_factory() -> Arc<dyn EmbeddedHostFactory> {
    Arc::new(InProcessHostFactory)
}

#[allow(dead_code)]
fn _assert_runtime_kind(_: RuntimeKind) {}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_plugin_manager::{HostLimits, ManagerConfig, Permission, PluginManager};
    use std::fs;
    use std::path::PathBuf;

    fn temp_root(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-embedded-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn manager_runs_plugin_with_in_process_host_and_logs() {
        let root = temp_root("run");
        let pkg = root.join("src");
        fs::create_dir_all(&pkg).unwrap();
        fs::write(
            pkg.join("manifest.json"),
            r#"{
              "manifestVersion":1,
              "id":"com.example.embedded",
              "name":"Embedded Source",
              "version":"1.0.0",
              "apiVersion":"1",
              "runtime":"quickjs",
              "entry":"main.mjs",
              "permissions":["audio.music","storage"]
            }"#,
        )
        .unwrap();
        fs::write(
            pkg.join("main.mjs"),
            r#"export default {
              async activate(ctx) {
                ctx.log.info("activated");
              },
              storage: {
                schemaVersion: 2,
                migrations: {
                  1: (s) => s.set("seed", 1),
                  2: (s) => s.set("seed", 2),
                },
              },
              sources: {
                async search(q) { return { items: [{ id: "1", title: q }] }; },
              },
            };"#,
        )
        .unwrap();
        let mut config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("unused-host.exe"),
        );
        config.embedded_host = Some(in_process_host_factory());
        config.limits = HostLimits::default();
        let manager = PluginManager::new(config).unwrap();
        manager.install_from_dir(&pkg).unwrap();
        manager
            .enable_plugin(
                "com.example.embedded",
                &[Permission::AudioMusic, Permission::Storage],
            )
            .unwrap();
        assert!(manager.host_running());
        let result = manager
            .invoke(
                "com.example.embedded",
                "sources.search",
                json!({ "query": "jazz" }),
            )
            .unwrap();
        assert_eq!(result["items"][0]["title"], "jazz");
        let logs = manager.logs("com.example.embedded");
        assert!(logs.iter().any(|l| l.message == "activated"));
        manager.shutdown();
        assert!(!manager.host_running());
        let _ = fs::remove_dir_all(root);
    }

    struct RecordingCapabilities {
        calls: std::sync::Mutex<Vec<(String, String, serde_json::Value)>>,
    }

    impl mt_plugin_manager::HostCapabilityProvider for RecordingCapabilities {
        fn call(
            &self,
            plugin_id: &str,
            method: &str,
            params: &serde_json::Value,
        ) -> Result<serde_json::Value, String> {
            self.calls.lock().unwrap().push((
                plugin_id.to_string(),
                method.to_string(),
                params.clone(),
            ));
            match method {
                "library.list" => Ok(json!({ "items": [{ "id": "show-1" }] })),
                "settings.get" => Ok(json!({ "key": params["key"], "value": "dark" })),
                "player.control" => Ok(json!({ "ok": true })),
                other => Err(format!("unsupported: {other}")),
            }
        }
    }

    #[test]
    fn business_capabilities_are_permission_checked_and_forwarded() {
        let root = temp_root("capabilities");
        let pkg = root.join("src");
        fs::create_dir_all(&pkg).unwrap();
        fs::write(
            pkg.join("manifest.json"),
            r#"{
              "manifestVersion":1,
              "id":"com.example.caps",
              "name":"Capabilities",
              "version":"1.0.0",
              "apiVersion":"1",
              "runtime":"quickjs",
              "entry":"main.mjs",
              "permissions":["audio.music","library.read","settings.read","player.control"]
            }"#,
        )
        .unwrap();
        fs::write(
            pkg.join("main.mjs"),
            r#"import { library, settings, player } from "mytranscript";
            export default {
              async activate() {
                const lib = await library.list({ page: 1 });
                globalThis.__firstShow = lib.items[0].id;
              },
              sources: {
                async search(q) {
                  if (q === "control") {
                    await player.control("play");
                    return { items: [] };
                  }
                  const theme = await settings.get("theme");
                  return { items: [{ id: globalThis.__firstShow, title: theme.value }] };
                },
              },
            };"#,
        )
        .unwrap();
        let provider = Arc::new(RecordingCapabilities {
            calls: std::sync::Mutex::new(Vec::new()),
        });
        let mut config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("unused-host.exe"),
        );
        config.embedded_host = Some(in_process_host_factory());
        config.capability_provider = Some(provider.clone());
        let manager = PluginManager::new(config).unwrap();
        manager.install_from_dir(&pkg).unwrap();
        manager
            .enable_plugin(
                "com.example.caps",
                &[
                    Permission::AudioMusic,
                    Permission::LibraryRead,
                    Permission::SettingsRead,
                    Permission::PlayerControl,
                ],
            )
            .unwrap();
        // 运行期撤销 player.control：后续 player.control 必须被宿主拒绝。
        manager
            .update_granted_permissions(
                "com.example.caps",
                &[
                    Permission::AudioMusic,
                    Permission::LibraryRead,
                    Permission::SettingsRead,
                ],
            )
            .unwrap();
        let result = manager
            .invoke(
                "com.example.caps",
                "sources.search",
                json!({ "query": "theme" }),
            )
            .unwrap();
        assert_eq!(result["items"][0]["id"], "show-1");
        assert_eq!(result["items"][0]["title"], "dark");
        let denied = manager
            .invoke(
                "com.example.caps",
                "sources.search",
                json!({ "query": "control" }),
            )
            .expect_err("missing player.control must be rejected");
        assert!(
            denied.to_string().contains("player.control")
                || denied.to_string().contains("permission"),
            "unexpected error: {denied}"
        );
        let calls = provider.calls.lock().unwrap().clone();
        assert!(
            calls
                .iter()
                .any(|(id, method, _)| id == "com.example.caps" && method == "library.list")
        );
        assert!(calls.iter().any(|(_, method, _)| method == "settings.get"));
        assert!(
            !calls
                .iter()
                .any(|(_, method, _)| method == "player.control")
        );
        manager.shutdown();
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn triggers_fire_once_and_interval_respects_schedule() {
        let root = temp_root("triggers");
        let pkg = root.join("src");
        fs::create_dir_all(&pkg).unwrap();
        fs::write(
            pkg.join("manifest.json"),
            r#"{
              "manifestVersion":1,
              "id":"com.example.triggers",
              "name":"Triggered",
              "version":"1.0.0",
              "apiVersion":"1",
              "runtime":"quickjs",
              "entry":"main.mjs",
              "permissions":["background","storage","commands"],
              "triggers":[
                {"id":"boot","type":"startup"},
                {"id":"tick","type":"interval","intervalSeconds":60},
                {"id":"sync","type":"event","event":"episode.started"}
              ]
            }"#,
        )
        .unwrap();
        fs::write(
            pkg.join("main.mjs"),
            r#"import { storage } from "mytranscript";
export default {
              commands: [
                {
                  id: "state",
                  handler: async () => ({
                    boot: await storage.get("boot"),
                    ticks: await storage.get("ticks"),
                    event: await storage.get("event"),
                  }),
                },
              ],
              triggers: [
                {
                  id: "boot",
                  handler: async (payload) => {
                    await storage.set("boot", payload.type);
                  },
                },
                {
                  id: "tick",
                  handler: async (payload) => {
                    const count = (await storage.get("ticks")) || 0;
                    await storage.set("ticks", count + 1);
                  },
                },
                {
                  id: "sync",
                  handler: async (payload) => {
                    await storage.set("event", payload.event + ":" + payload.data.id);
                  },
                },
              ],
            };"#,
        )
        .unwrap();
        let mut config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("unused-host.exe"),
        );
        config.embedded_host = Some(in_process_host_factory());
        let manager = PluginManager::new(config).unwrap();
        manager.install_from_dir(&pkg).unwrap();
        manager
            .enable_plugin(
                "com.example.triggers",
                &[
                    Permission::Background,
                    Permission::Storage,
                    Permission::Commands,
                ],
            )
            .unwrap();
        let first = manager.pump_triggers(1_000_000);
        assert_eq!(first.len(), 1, "startup due at t0: {first:?}");
        assert!(first.iter().all(|run| run.ok));
        assert_eq!(first[0].trigger_id, "boot");
        let second = manager.pump_triggers(1_001_000);
        assert!(
            second.is_empty(),
            "startup fires once and interval not due yet: {second:?}"
        );
        let third = manager.pump_triggers(1_060_000);
        assert_eq!(third.len(), 1);
        assert_eq!(third[0].trigger_id, "tick");
        let events = manager.emit_event("episode.started", json!({"id": "ep-9"}));
        assert_eq!(events.len(), 1);
        assert_eq!(events[0].trigger_id, "sync");
        let state = manager
            .invoke(
                "com.example.triggers",
                "commands.invoke",
                json!({"id": "state"}),
            )
            .unwrap();
        assert_eq!(state["boot"], json!("startup"));
        assert_eq!(state["ticks"], json!(1));
        assert_eq!(state["event"], json!("episode.started:ep-9"));
        manager.shutdown();
        let _ = fs::remove_dir_all(root);
    }
    #[test]
    fn lx_compat_manifest_loads_and_answers_search() {
        let root = temp_root("lx");
        let pkg = root.join("src");
        fs::create_dir_all(&pkg).unwrap();
        fs::write(
            pkg.join("manifest.json"),
            r#"{
              "manifestVersion":1,
              "id":"com.example.lx",
              "name":"LX Source",
              "version":"1.0.0",
              "apiVersion":"1",
              "runtime":"quickjs",
              "entry":"source.js",
              "permissions":["network.http","audio.music"],
              "compatibility":{"lx":true}
            }"#,
        )
        .unwrap();
        fs::write(
            pkg.join("source.js"),
            r#"const { EVENT_NAMES, on, send } = globalThis.lx;
            on(EVENT_NAMES.request, ({ action, source, info }) => {
              if (action === "search") {
                return { items: [{ id: "w1", title: info.keyword + "@" + source }] };
              }
              return null;
            });
            send(EVENT_NAMES.inited, { status: true, sources: { mg: { name: "咪咕" } } });"#,
        )
        .unwrap();
        let mut config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("unused-host.exe"),
        );
        config.embedded_host = Some(in_process_host_factory());
        let manager = PluginManager::new(config).unwrap();
        manager.install_from_dir(&pkg).unwrap();
        manager
            .enable_plugin(
                "com.example.lx",
                &[Permission::NetworkHttp, Permission::AudioMusic],
            )
            .unwrap();
        let result = manager
            .invoke(
                "com.example.lx",
                "sources.search",
                json!({"query": "稻香", "options": {"source": "mg"}}),
            )
            .unwrap();
        assert_eq!(result["items"][0]["title"], "稻香@mg");
        manager.shutdown();
        let _ = fs::remove_dir_all(root);
    }
}
