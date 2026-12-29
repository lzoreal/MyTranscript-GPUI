//! 主程序侧插件管理器：安装 / 启用分离、逐项权限、受控宿主能力与宿主进程看门狗。

use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::Mutex;

use mt_plugin_protocol::rpc::{error_codes, host_methods, plugin_methods};
use mt_plugin_protocol::{
    Permission, PluginManifest, RpcError, RuntimeKind, UiNode, validate_ui_tree,
};
use serde_json::{Value, json};

use crate::error::ManagerError;
use crate::host_client::{HostCallHandler, PluginHostClient};
use crate::http::{HttpPolicy, execute_http};
use crate::registry::{
    PluginRecord, RegistryFile, install_package, package_dir, read_entry_source,
    REGISTRY_SCHEMA_VERSION,
};
use crate::store::{
    credentials_path, read_map, remove_plugin_data, storage_path, validate_key, validate_value,
    write_map,
};

const MAX_CONSECUTIVE_FAILURES: u32 = 3;

/// 传给插件宿主进程的运行时限制。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostLimits {
    pub memory_limit_bytes: usize,
    pub stack_size_bytes: usize,
    pub invocation_timeout_ms: u64,
}

impl Default for HostLimits {
    fn default() -> Self {
        Self {
            memory_limit_bytes: 64 * 1024 * 1024,
            stack_size_bytes: 1024 * 1024,
            invocation_timeout_ms: 10_000,
        }
    }
}

/// 插件管理器配置。
#[derive(Debug, Clone)]
pub struct ManagerConfig {
    /// 插件包目录（每个插件一个子目录）。
    pub plugins_dir: PathBuf,
    /// 主程序插件数据目录（registry.json、plugin-data 等）。
    pub data_dir: PathBuf,
    /// 插件宿主可执行文件路径。
    pub host_binary: PathBuf,
    pub limits: HostLimits,
    pub http: HttpPolicy,
}

impl ManagerConfig {
    pub fn new(plugins_dir: PathBuf, data_dir: PathBuf, host_binary: PathBuf) -> Self {
        Self {
            plugins_dir,
            data_dir,
            host_binary,
            limits: HostLimits::default(),
            http: HttpPolicy::default(),
        }
    }
}

/// 设置页 / 命令面板展示的插件状态快照。
#[derive(Debug, Clone)]
pub struct PluginSummary {
    pub id: String,
    pub name: String,
    pub version: String,
    pub author: String,
    pub description: String,
    pub runtime: RuntimeKind,
    pub enabled: bool,
    pub loaded: bool,
    pub healthy: bool,
    pub last_error: Option<String>,
    pub consecutive_failures: u32,
    pub api_compatibility: String,
    pub permissions: Vec<Permission>,
    pub granted_permissions: Vec<Permission>,
}

#[derive(Debug, Clone, Default)]
struct RuntimeStatus {
    loaded: bool,
    last_error: Option<String>,
    consecutive_failures: u32,
}

struct ManagerInner {
    config: ManagerConfig,
    registry_path: PathBuf,
    registry: Mutex<RegistryFile>,
    statuses: Mutex<HashMap<String, RuntimeStatus>>,
    data_lock: Mutex<()>,
}

impl ManagerInner {
    fn require_permission(record: &PluginRecord, permission: Permission) -> Result<(), RpcError> {
        if record.enabled && record.granted_permissions.contains(&permission) {
            Ok(())
        } else {
            Err(RpcError::permission_denied(format!(
                "权限未授予：{}",
                permission.as_str()
            )))
        }
    }

    fn record(&self, plugin_id: &str) -> Result<PluginRecord, RpcError> {
        self.registry
            .lock()
            .map_err(|_| RpcError::new(error_codes::HOST_ERROR, "plugin registry poisoned"))?
            .plugins
            .get(plugin_id)
            .cloned()
            .ok_or_else(|| RpcError::new(error_codes::NOT_FOUND, format!("插件不存在：{plugin_id}")))
    }

    fn handle_host_call(
        &self,
        plugin_id: &str,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError> {
        let record = self.record(plugin_id)?;
        if !record.enabled {
            return Err(RpcError::permission_denied("插件未启用"));
        }
        match method {
            host_methods::HTTP_REQUEST => {
                Self::require_permission(&record, Permission::NetworkHttp)?;
                execute_http(&self.config.http, &params)
            }
            host_methods::STORAGE_GET => {
                Self::require_permission(&record, Permission::Storage)?;
                let key = storage_key(&params)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let map = read_map(&storage_path(&self.config.data_dir, plugin_id))?;
                Ok(map.get(key).cloned().unwrap_or(Value::Null))
            }
            host_methods::STORAGE_SET => {
                Self::require_permission(&record, Permission::Storage)?;
                let key = storage_key(&params)?;
                let value = params.get("value").cloned().unwrap_or(Value::Null);
                validate_value(&value)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let path = storage_path(&self.config.data_dir, plugin_id);
                let mut map = read_map(&path)?;
                map.insert(key.to_string(), value);
                write_map(&path, &map)?;
                Ok(json!(true))
            }
            host_methods::STORAGE_REMOVE => {
                Self::require_permission(&record, Permission::Storage)?;
                let key = storage_key(&params)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let path = storage_path(&self.config.data_dir, plugin_id);
                let mut map = read_map(&path)?;
                map.remove(key);
                write_map(&path, &map)?;
                Ok(json!(true))
            }
            host_methods::CREDENTIALS_GET => {
                Self::require_permission(&record, Permission::Credentials)?;
                let key = storage_key(&params)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let map = read_map(&credentials_path(&self.config.data_dir, plugin_id))?;
                Ok(map.get(key).cloned().unwrap_or(Value::Null))
            }
            host_methods::CREDENTIALS_SET => {
                Self::require_permission(&record, Permission::Credentials)?;
                let key = storage_key(&params)?;
                let value = params.get("value").cloned().unwrap_or(Value::Null);
                validate_value(&value)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let path = credentials_path(&self.config.data_dir, plugin_id);
                let mut map = read_map(&path)?;
                map.insert(key.to_string(), value);
                write_map(&path, &map)?;
                Ok(json!(true))
            }
            host_methods::CREDENTIALS_DELETE => {
                Self::require_permission(&record, Permission::Credentials)?;
                let key = storage_key(&params)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let path = credentials_path(&self.config.data_dir, plugin_id);
                let mut map = read_map(&path)?;
                map.remove(key);
                write_map(&path, &map)?;
                Ok(json!(true))
            }
            host_methods::EVENTS_SUBSCRIBE => {
                Self::require_permission(&record, Permission::EventsSubscribe)?;
                let topic = params
                    .get("topic")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("events.subscribe 缺少 topic"))?;
                if topic.trim().is_empty() || topic.len() > 120 {
                    return Err(RpcError::invalid_request("事件 topic 长度需为 1–120 字节"));
                }
                Ok(json!({
                    "subscriptionId": format!("{plugin_id}:{topic}"),
                    "topic": topic,
                    "active": true,
                }))
            }
            other => Err(RpcError::invalid_request(format!(
                "未知宿主方法：{other}"
            ))),
        }
    }
}

struct ManagerHostHandler {
    inner: Arc<ManagerInner>,
}

impl HostCallHandler for ManagerHostHandler {
    fn handle_host_call(
        &self,
        plugin_id: &str,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError> {
        self.inner.handle_host_call(plugin_id, method, params)
    }
}

fn storage_key(params: &Value) -> Result<&str, RpcError> {
    let key = params
        .get("key")
        .and_then(Value::as_str)
        .ok_or_else(|| RpcError::invalid_request("缺少 key"))?;
    validate_key(key)?;
    Ok(key)
}

/// 主程序侧插件管理器。
///
/// 所有跨进程调用都通过串行化的请求通道进入插件宿主，插件能力调用则回调到
/// [`ManagerHostHandler`] 在主线侧执行权限校验与真实实现。
pub struct PluginManager {
    inner: Arc<ManagerInner>,
    connect_lock: Mutex<()>,
    client: Mutex<Option<Arc<PluginHostClient>>>,
}

impl PluginManager {
    /// 创建管理器并加载已保存的插件注册表；不会立即启动宿主进程。
    pub fn new(config: ManagerConfig) -> Result<Self, ManagerError> {
        fs::create_dir_all(&config.plugins_dir)
            .map_err(|err| ManagerError::Io(format!("创建插件目录失败：{err}")))?;
        fs::create_dir_all(&config.data_dir)
            .map_err(|err| ManagerError::Io(format!("创建插件数据目录失败：{err}")))?;
        let registry_path = config.data_dir.join("registry.json");
        let mut registry = RegistryFile::load(&registry_path)?;
        if registry.schema_version < REGISTRY_SCHEMA_VERSION {
            registry.schema_version = REGISTRY_SCHEMA_VERSION;
            registry.save(&registry_path)?;
        }
        Ok(Self {
            inner: Arc::new(ManagerInner {
                config,
                registry_path,
                registry: Mutex::new(registry),
                statuses: Mutex::new(HashMap::new()),
                data_lock: Mutex::new(()),
            }),
            connect_lock: Mutex::new(()),
            client: Mutex::new(None),
        })
    }

    pub fn config(&self) -> &ManagerConfig {
        &self.inner.config
    }

    /// 从本地目录安装插件包；安装后默认停用，等待用户逐项确认权限后再启用。
    pub fn install_from_dir(&self, source_dir: &Path) -> Result<PluginSummary, ManagerError> {
        let (manifest, _compat) = crate::registry::read_manifest_from_dir(source_dir)?;
        {
            let registry = self
                .inner
                .registry
                .lock()
                .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
            if registry.plugins.contains_key(&manifest.id) {
                return Err(ManagerError::AlreadyExists(format!(
                    "插件 {} 已安装；请先卸载再安装",
                    manifest.id
                )));
            }
        }
        let record = install_package(source_dir, &self.inner.config.plugins_dir)?;
        let id = record.manifest.id.clone();
        {
            let mut registry = self
                .inner
                .registry
                .lock()
                .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
            registry.plugins.insert(id.clone(), record);
            if let Err(err) = registry.save(&self.inner.registry_path) {
                registry.plugins.remove(&id);
                let _ = fs::remove_dir_all(package_dir(&self.inner.config.plugins_dir, &id));
                return Err(err);
            }
        }
        self.summary(&id)
    }

    /// 列出全部已安装插件及运行状态。
    pub fn list_plugins(&self) -> Vec<PluginSummary> {
        let records: Vec<(String, PluginRecord)> = match self.inner.registry.lock() {
            Ok(registry) => registry
                .plugins
                .iter()
                .map(|(id, record)| (id.clone(), record.clone()))
                .collect(),
            Err(_) => Vec::new(),
        };
        let mut out: Vec<PluginSummary> = records
            .into_iter()
            .map(|(id, record)| self.summary_from_record(&id, &record))
            .collect();
        out.sort_by(|a, b| a.name.cmp(&b.name).then(a.id.cmp(&b.id)));
        out
    }

    /// 读取单个插件状态。
    pub fn summary(&self, plugin_id: &str) -> Result<PluginSummary, ManagerError> {
        let record = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .get(plugin_id)
            .cloned()
            .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
        Ok(self.summary_from_record(plugin_id, &record))
    }

    fn summary_from_record(&self, plugin_id: &str, record: &PluginRecord) -> PluginSummary {
        let status = self
            .inner
            .statuses
            .lock()
            .ok()
            .and_then(|map| map.get(plugin_id).cloned())
            .unwrap_or_default();
        let is_quickjs = record.manifest.runtime == RuntimeKind::QuickJs;
        let loaded = is_quickjs && record.enabled && status.loaded;
        let healthy = if record.enabled && is_quickjs {
            status.loaded && status.last_error.is_none()
        } else {
            true
        };
        PluginSummary {
            id: plugin_id.to_string(),
            name: record.manifest.name.clone(),
            version: record.manifest.version.clone(),
            author: record.manifest.author.clone(),
            description: record.manifest.description.clone(),
            runtime: record.manifest.runtime,
            enabled: record.enabled,
            loaded,
            healthy,
            last_error: status.last_error,
            consecutive_failures: status.consecutive_failures,
            api_compatibility: record.api_compatibility.clone(),
            permissions: record.manifest.permissions.clone(),
            granted_permissions: record.granted_permissions.clone(),
        }
    }

    /// 启用插件。首次启用必须传入用户确认的权限列表，且必须覆盖清单声明的全部权限。
    pub fn enable_plugin(
        &self,
        plugin_id: &str,
        granted_permissions: &[Permission],
    ) -> Result<(), ManagerError> {
        let record = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .get(plugin_id)
            .cloned()
            .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;

        let missing: Vec<&str> = record
            .manifest
            .permissions
            .iter()
            .filter(|permission| !granted_permissions.contains(permission))
            .map(|permission| permission.as_str())
            .collect();
        if !missing.is_empty() {
            return Err(ManagerError::PermissionDenied(format!(
                "启用前必须确认全部权限：{}",
                missing.join(", ")
            )));
        }
        let granted_clean: Vec<Permission> = record
            .manifest
            .permissions
            .iter()
            .copied()
            .filter(|permission| granted_permissions.contains(permission))
            .collect();

        if record.manifest.runtime == RuntimeKind::QuickJs {
            let client = self.ensure_host()?;
            if !self.is_loaded(plugin_id) {
                if let Err(error) = self.load_plugin_into(&client, plugin_id, &record.manifest) {
                    let error_text = format!("[{}] {}", error.code, error.message);
                    if let Ok(mut statuses) = self.inner.statuses.lock() {
                        let status = statuses.entry(plugin_id.to_string()).or_default();
                        status.last_error = Some(error_text);
                    }
                    return Err(ManagerError::Rpc(error));
                }
            }
        }

        {
            let mut registry = self
                .inner
                .registry
                .lock()
                .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
            let target = registry
                .plugins
                .get_mut(plugin_id)
                .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
            target.enabled = true;
            target.granted_permissions = granted_clean;
            if let Err(err) = registry.save(&self.inner.registry_path) {
                // 回滚：宿主里已加载的插件保持可卸载状态。
                if record.manifest.runtime == RuntimeKind::QuickJs {
                    let _ = self.unload_from_host(plugin_id);
                }
                return Err(err);
            }
        }
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            let status = statuses.entry(plugin_id.to_string()).or_default();
            status.last_error = None;
            if record.manifest.runtime == RuntimeKind::Declarative {
                status.loaded = false;
            }
        }
        Ok(())
    }

    /// 停用插件：先通知宿主卸载，再持久化停用状态。
    pub fn disable_plugin(&self, plugin_id: &str) -> Result<(), ManagerError> {
        let record = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .get(plugin_id)
            .cloned()
            .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
        if record.manifest.runtime == RuntimeKind::QuickJs {
            let _ = self.unload_from_host(plugin_id);
        }
        {
            let mut registry = self
                .inner
                .registry
                .lock()
                .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
            let target = registry
                .plugins
                .get_mut(plugin_id)
                .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
            target.enabled = false;
            registry.save(&self.inner.registry_path)?;
        }
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            statuses.remove(plugin_id);
        }
        Ok(())
    }

    /// 更新已授予权限（用于逐项撤销 / 重新授权）；下一次宿主能力调用立即生效。
    pub fn update_granted_permissions(
        &self,
        plugin_id: &str,
        granted_permissions: &[Permission],
    ) -> Result<(), ManagerError> {
        let mut registry = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
        let record = registry
            .plugins
            .get_mut(plugin_id)
            .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
        let allowed = record.manifest.permissions.clone();
        record.granted_permissions = allowed
            .into_iter()
            .filter(|permission| granted_permissions.contains(permission))
            .collect();
        registry.save(&self.inner.registry_path)
    }

    /// 卸载插件并删除包目录；`delete_data` 为真时同时删除该插件的存储与凭据。
    pub fn uninstall_plugin(&self, plugin_id: &str, delete_data: bool) -> Result<(), ManagerError> {
        let exists = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .contains_key(plugin_id);
        if !exists {
            return Err(ManagerError::NotFound(format!("插件不存在：{plugin_id}")));
        }
        let _ = self.disable_plugin(plugin_id);
        let dir = package_dir(&self.inner.config.plugins_dir, plugin_id);
        if dir.exists() {
            fs::remove_dir_all(&dir)
                .map_err(|err| ManagerError::Io(format!("删除插件包失败：{err}")))?;
        }
        {
            let mut registry = self
                .inner
                .registry
                .lock()
                .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?;
            registry.plugins.remove(plugin_id);
            registry.save(&self.inner.registry_path)?;
        }
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            statuses.remove(plugin_id);
        }
        if delete_data {
            remove_plugin_data(&self.inner.config.data_dir, plugin_id)
                .map_err(ManagerError::Io)?;
        }
        Ok(())
    }

    /// 启动宿主进程并加载所有已启用的 QuickJS 插件。
    pub fn start(&self) -> Result<(), ManagerError> {
        self.ensure_host().map(|_| ())
    }

    /// 宿主进程是否在运行（看门狗与设置页状态使用）。
    pub fn host_running(&self) -> bool {
        self.client
            .lock()
            .ok()
            .and_then(|slot| slot.as_ref().cloned())
            .is_some_and(|client| client.is_alive())
    }

    /// 看门狗检查：宿主已退出时重启并重载启用插件；失败插件连续失败 3 次自动停用。
    pub fn watchdog_check(&self) -> Result<bool, ManagerError> {
        let was_alive = self.host_running();
        if was_alive {
            return Ok(false);
        }
        self.ensure_host()?;
        Ok(true)
    }

    /// 主动重启插件宿主进程（调试 / 托盘恢复 / 看门狗共用），随后重载启用插件。
    pub fn restart_host(&self) -> Result<(), ManagerError> {
        let old = self.client.lock().ok().and_then(|mut slot| slot.take());
        if let Some(client) = old {
            client.shutdown();
        }
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            for status in statuses.values_mut() {
                status.loaded = false;
            }
        }
        self.ensure_host().map(|_| ())
    }

    /// 关闭宿主进程并清空运行状态。
    pub fn shutdown(&self) {
        let client = self.client.lock().ok().and_then(|mut slot| slot.take());
        if let Some(client) = client {
            client.shutdown();
        }
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            for status in statuses.values_mut() {
                status.loaded = false;
            }
        }
    }

    /// 调用插件方法并返回 JSON 结果。
    ///
    /// 在进入宿主前还会按方法域检查权限：`sources.*` 需要音频权限之一，
    /// `commands.*` 需要 `commands`，`ui.render` 需要 `ui.slots`。
    pub fn invoke(&self, plugin_id: &str, method: &str, params: Value) -> Result<Value, ManagerError> {
        let record = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .get(plugin_id)
            .cloned()
            .ok_or_else(|| ManagerError::NotFound(format!("插件不存在：{plugin_id}")))?;
        if !record.enabled {
            return Err(ManagerError::InvalidRequest(format!(
                "插件 {plugin_id} 尚未启用"
            )));
        }
        if method.starts_with("sources.")
            && !record
                .granted_permissions
                .iter()
                .any(|p| matches!(p, Permission::AudioMusic | Permission::AudioAudiobook))
        {
            return Err(ManagerError::PermissionDenied(
                "缺少音频音源权限（audio.music / audio.audiobook）".to_string(),
            ));
        }
        if method.starts_with("commands.")
            && !record.granted_permissions.contains(&Permission::Commands)
        {
            return Err(ManagerError::PermissionDenied("缺少 commands 权限".to_string()));
        }
        if method == "ui.render" && !record.granted_permissions.contains(&Permission::UiSlots) {
            return Err(ManagerError::PermissionDenied("缺少 ui.slots 权限".to_string()));
        }
        if record.manifest.runtime != RuntimeKind::QuickJs {
            return Err(ManagerError::InvalidRequest(
                "声明式音源不通过 QuickJS 运行时调用".to_string(),
            ));
        }

        let client = self.ensure_host()?;
        let request_params = json!({
            "pluginId": plugin_id,
            "method": method,
            "params": params,
        });
        let first = client.request(plugin_methods::PLUGIN_INVOKE, request_params.clone());
        let outcome = match first {
            Err(_error) if !client.is_alive() => {
                let client = self.ensure_host()?;
                client.request(plugin_methods::PLUGIN_INVOKE, request_params)
            }
            other => other,
        };
        match outcome {
            Ok(value) => {
                if let Ok(mut statuses) = self.inner.statuses.lock() {
                    if let Some(status) = statuses.get_mut(plugin_id) {
                        status.last_error = None;
                    }
                }
                Ok(value)
            }
            Err(error) => {
                let error_text = format!("[{}] {}", error.code, error.message);
                if let Ok(mut statuses) = self.inner.statuses.lock() {
                    let status = statuses.entry(plugin_id.to_string()).or_default();
                    status.last_error = Some(error_text);
                }
                Err(ManagerError::Rpc(error))
            }
        }
    }

    /// 调用 `ui.render` 并用协议层校验器验证返回的组件树。
    pub fn render_ui(&self, plugin_id: &str, params: Value) -> Result<UiNode, ManagerError> {
        let value = self.invoke(plugin_id, "ui.render", params)?;
        let node: UiNode = serde_json::from_value(value)
            .map_err(|err| ManagerError::InvalidUi(format!("插件 UI 组件树无效：{err}")))?;
        validate_ui_tree(&node).map_err(ManagerError::InvalidUi)?;
        Ok(node)
    }

    fn ensure_host(&self) -> Result<Arc<PluginHostClient>, ManagerError> {
        let _connect_guard = self
            .connect_lock
            .lock()
            .map_err(|_| ManagerError::HostUnavailable("宿主连接锁异常".to_string()))?;

        if let Some(client) = self
            .client
            .lock()
            .map_err(|_| ManagerError::HostUnavailable("宿主客户端锁异常".to_string()))?
            .clone()
        {
            if client.is_alive() {
                return Ok(client);
            }
            client.shutdown();
            if let Ok(mut slot) = self.client.lock() {
                *slot = None;
            }
        }

        let handler = Arc::new(ManagerHostHandler {
            inner: self.inner.clone(),
        });
        let client = PluginHostClient::spawn(&self.inner.config.host_binary, handler)?;
        if let Ok(mut slot) = self.client.lock() {
            *slot = Some(client.clone());
        }
        self.load_enabled_into(&client);
        Ok(client)
    }

    fn load_enabled_into(&self, client: &Arc<PluginHostClient>) {
        let records: Vec<(String, PluginRecord)> = match self.inner.registry.lock() {
            Ok(registry) => registry
                .plugins
                .iter()
                .filter(|(_, record)| record.enabled && record.manifest.runtime == RuntimeKind::QuickJs)
                .map(|(id, record)| (id.clone(), record.clone()))
                .collect(),
            Err(_) => return,
        };
        for (id, record) in records {
            if !client.is_alive() {
                break;
            }
            if let Err(error) = self.load_plugin_into(client, &id, &record.manifest) {
                let error_text = format!("[{}] {}", error.code, error.message);
                self.record_load_failure(&id, error_text);
            }
        }
    }

    fn load_plugin_into(
        &self,
        client: &Arc<PluginHostClient>,
        plugin_id: &str,
        manifest: &PluginManifest,
    ) -> Result<(), RpcError> {
        let entry = manifest
            .entry
            .as_deref()
            .ok_or_else(|| RpcError::invalid_request("QuickJS 插件缺少 entry"))?;
        let source = read_entry_source(&self.inner.config.plugins_dir, plugin_id, entry)
            .map_err(|err| RpcError::invalid_request(err.to_string()))?;
        let limits = &self.inner.config.limits;
        let params = json!({
            "pluginId": plugin_id,
            "entrySource": source,
            "limits": {
                "memoryLimitBytes": limits.memory_limit_bytes,
                "stackSizeBytes": limits.stack_size_bytes,
                "invocationTimeoutMs": limits.invocation_timeout_ms,
            }
        });
        match client.request(plugin_methods::PLUGIN_LOAD, params) {
            Ok(_) => {
                if let Ok(mut statuses) = self.inner.statuses.lock() {
                    let status = statuses.entry(plugin_id.to_string()).or_default();
                    status.loaded = true;
                    status.last_error = None;
                    status.consecutive_failures = 0;
                }
                Ok(())
            }
            Err(error) => Err(error),
        }
    }

    fn record_load_failure(&self, plugin_id: &str, error_text: String) {
        let should_disable = {
            let mut statuses = match self.inner.statuses.lock() {
                Ok(statuses) => statuses,
                Err(_) => return,
            };
            let status = statuses.entry(plugin_id.to_string()).or_default();
            status.loaded = false;
            status.consecutive_failures = status.consecutive_failures.saturating_add(1);
            status.last_error = Some(error_text);
            status.consecutive_failures >= MAX_CONSECUTIVE_FAILURES
        };
        if !should_disable {
            return;
        }
        if let Ok(mut registry) = self.inner.registry.lock() {
            if let Some(record) = registry.plugins.get_mut(plugin_id) {
                record.enabled = false;
                let _ = registry.save(&self.inner.registry_path);
            }
        }
    }

    fn is_loaded(&self, plugin_id: &str) -> bool {
        self.inner
            .statuses
            .lock()
            .ok()
            .and_then(|map| map.get(plugin_id).map(|status| status.loaded))
            .unwrap_or(false)
    }

    fn unload_from_host(&self, plugin_id: &str) -> Result<(), RpcError> {
        let client = match self
            .client
            .lock()
            .ok()
            .and_then(|slot| slot.as_ref().cloned())
        {
            Some(client) if client.is_alive() => client,
            _ => return Ok(()),
        };
        let result = client.request(
            plugin_methods::PLUGIN_UNLOAD,
            json!({ "pluginId": plugin_id }),
        );
        if let Ok(mut statuses) = self.inner.statuses.lock() {
            if let Some(status) = statuses.get_mut(plugin_id) {
                status.loaded = false;
            }
        }
        match result {
            Ok(_) => Ok(()),
            Err(error) if error.code == error_codes::NOT_FOUND => Ok(()),
            Err(error) => Err(error),
        }
    }
}

impl Drop for PluginManager {
    fn drop(&mut self) {
        if let Ok(mut slot) = self.client.lock() {
            if let Some(client) = slot.take() {
                client.shutdown();
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_root(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-manager-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn sample_pkg(root: &Path, id: &str) -> PathBuf {
        let pkg = root.join(format!("src-{id}"));
        fs::create_dir_all(&pkg).unwrap();
        fs::write(
            pkg.join("manifest.json"),
            format!(
                r#"{{
                    "manifestVersion": 1,
                    "id": "{id}",
                    "name": "Demo Source",
                    "version": "1.0.0",
                    "apiVersion": "1",
                    "runtime": "quickjs",
                    "entry": "main.mjs",
                    "permissions": ["audio.music", "storage"]
                }}"#
            ),
        )
        .unwrap();
        fs::write(
            pkg.join("main.mjs"),
            r#"export default { sources: { async search(q) { return { items: [], q }; } } };"#,
        )
        .unwrap();
        pkg
    }

    #[test]
    fn install_is_disabled_until_enabled_and_requires_all_permissions() {
        let root = temp_root("install");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let pkg = sample_pkg(&root, "com.example.one");
        let summary = manager.install_from_dir(&pkg).unwrap();
        assert!(!summary.enabled);
        assert_eq!(summary.granted_permissions.len(), 0);

        let err = manager
            .enable_plugin("com.example.one", &[Permission::AudioMusic])
            .unwrap_err();
        assert!(matches!(err, ManagerError::PermissionDenied(_)));

        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn summaries_sort_and_permissions_can_be_revoked() {
        let root = temp_root("summary");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let pkg = sample_pkg(&root, "com.example.abc");
        manager.install_from_dir(&pkg).unwrap();
        let list = manager.list_plugins();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].id, "com.example.abc");

        manager
            .update_granted_permissions("com.example.abc", &[Permission::Storage])
            .unwrap();
        let summary = manager.summary("com.example.abc").unwrap();
        assert_eq!(summary.granted_permissions, vec![Permission::Storage]);

        let err = manager.summary("missing").unwrap_err();
        assert!(matches!(err, ManagerError::NotFound(_)));
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn uninstall_removes_package_and_optional_data() {
        let root = temp_root("uninstall");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let pkg = sample_pkg(&root, "com.example.gone");
        manager.install_from_dir(&pkg).unwrap();
        fs::create_dir_all(root.join("data/plugin-data/com.example.gone")).unwrap();
        fs::write(root.join("data/plugin-data/com.example.gone/storage.json"), "{}").unwrap();

        manager.uninstall_plugin("com.example.gone", false).unwrap();
        assert!(!root.join("plugins/com.example.gone").exists());
        assert!(root.join("data/plugin-data/com.example.gone/storage.json").exists());

        let pkg2 = sample_pkg(&root, "com.example.gone2");
        manager.install_from_dir(&pkg2).unwrap();
        fs::create_dir_all(root.join("data/plugin-data/com.example.gone2")).unwrap();
        manager.uninstall_plugin("com.example.gone2", true).unwrap();
        assert!(!root.join("data/plugin-data/com.example.gone2").exists());
        let _ = fs::remove_dir_all(root);
    }
}