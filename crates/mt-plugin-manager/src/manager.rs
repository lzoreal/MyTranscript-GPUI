//! 主程序侧插件管理器：安装 / 启用分离、逐项权限、受控宿主能力与宿主进程看门狗。

use std::collections::{HashMap, VecDeque};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::Mutex;

use mt_plugin_protocol::rpc::{error_codes, host_methods, plugin_methods};
use mt_plugin_protocol::{
    Permission, PluginManifest, PluginTrigger, RpcError, RuntimeKind, TriggerKind, UiNode,
    validate_ui_tree,
};
use serde_json::{Value, json};

use crate::error::ManagerError;
use crate::host_client::{EmbeddedHostFactory, HostCallHandler, HostTransport, PluginHostClient};
use crate::http::{HttpPolicy, execute_http};
use crate::registry::{
    PluginRecord, REGISTRY_SCHEMA_VERSION, RegistryFile, install_package, package_dir,
    read_entry_source,
};
use crate::store::{
    credentials_path, read_map, read_schema_version, remove_plugin_data, storage_meta_path,
    storage_path, validate_key, validate_value, write_map, write_schema_version,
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
/// 主程序业务能力域提供者：书库、转写、播放器、设置、笔记。
/// 宿主侧完成权限校验后再调用，提供者只返回该域数据或可读错误。
pub trait HostCapabilityProvider: Send + Sync {
    fn call(&self, plugin_id: &str, method: &str, params: &Value) -> Result<Value, String>;
}

pub struct ManagerConfig {
    /// 插件包目录（每个插件一个子目录）。
    pub plugins_dir: PathBuf,
    /// 主程序插件数据目录（registry.json、plugin-data 等）。
    pub data_dir: PathBuf,
    /// 插件宿主可执行文件路径。
    pub host_binary: PathBuf,
    pub limits: HostLimits,
    pub http: HttpPolicy,
    /// 旧版声明式音源目录；存在时在管理器创建阶段自动迁移进统一注册表。
    pub legacy_audio_dir: Option<PathBuf>,
    /// 凭据保护器；默认按平台选择 DPAPI / 本地密钥 AES-GCM，可注入 Keystore。
    pub credential_protector: Arc<dyn crate::credentials::CredentialProtector>,
    /// 进程内宿主工厂；为空时启动独立 `host_binary` 子进程。
    pub embedded_host: Option<Arc<dyn EmbeddedHostFactory>>,
    /// 业务能力域提供者；为空时相关宿主调用返回 host_error。
    pub capability_provider: Option<Arc<dyn HostCapabilityProvider>>,
    /// 是否强制要求插件包带可验证签名。
    pub require_signature: bool,
    /// 受信的 Ed25519 公钥（64 位十六进制，可带 0x 前缀）。
    pub trusted_public_keys: Vec<String>,
}

impl std::fmt::Debug for ManagerConfig {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("ManagerConfig")
            .field("plugins_dir", &self.plugins_dir)
            .field("data_dir", &self.data_dir)
            .field("host_binary", &self.host_binary)
            .field("limits", &self.limits)
            .field("http", &self.http)
            .field("legacy_audio_dir", &self.legacy_audio_dir)
            .field("credential_protector", &"<protector>")
            .field("embedded_host", &self.embedded_host.is_some())
            .field("capability_provider", &self.capability_provider.is_some())
            .field("require_signature", &self.require_signature)
            .field("trusted_public_keys", &self.trusted_public_keys.len())
            .finish()
    }
}

impl Clone for ManagerConfig {
    fn clone(&self) -> Self {
        Self {
            plugins_dir: self.plugins_dir.clone(),
            data_dir: self.data_dir.clone(),
            host_binary: self.host_binary.clone(),
            limits: self.limits.clone(),
            http: self.http.clone(),
            legacy_audio_dir: self.legacy_audio_dir.clone(),
            credential_protector: Arc::clone(&self.credential_protector),
            embedded_host: self.embedded_host.clone(),
            capability_provider: self.capability_provider.clone(),
            require_signature: self.require_signature,
            trusted_public_keys: self.trusted_public_keys.clone(),
        }
    }
}

impl ManagerConfig {
    pub fn new(plugins_dir: PathBuf, data_dir: PathBuf, host_binary: PathBuf) -> Self {
        let credential_protector = crate::credentials::default_protector(&data_dir);
        let require_signature = std::env::var("MYT_REQUIRE_PLUGIN_SIGNATURE")
            .map(|value| {
                matches!(
                    value.trim().to_ascii_lowercase().as_str(),
                    "1" | "true" | "yes"
                )
            })
            .unwrap_or(false);
        let trusted_public_keys = std::env::var("MYT_PLUGIN_TRUSTED_KEYS")
            .map(|raw| {
                raw.split(',')
                    .map(|key| key.trim().to_string())
                    .filter(|key| !key.is_empty())
                    .collect()
            })
            .unwrap_or_default();
        Self {
            plugins_dir,
            data_dir,
            host_binary,
            limits: HostLimits::default(),
            http: HttpPolicy::default(),
            legacy_audio_dir: None,
            credential_protector,
            embedded_host: None,
            capability_provider: None,
            require_signature,
            trusted_public_keys,
        }
    }
}

/// 一次后台 / 事件触发执行的结果（用于日志与测试）。
#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TriggerRun {
    pub plugin_id: String,
    pub trigger_id: String,
    pub kind: TriggerKind,
    pub ok: bool,
    pub error: Option<String>,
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
    /// 插件向宿主提供的通用能力角色（`manifest.provides`）。
    pub provides: Vec<String>,
    /// 是否声明兼容 LX Music 自定义源脚本。
    pub lx_compat: bool,
    /// 签名状态：`trusted`（受信签名）、`unsigned`（未签名）、`untrusted`（公钥已不在受信列表）。
    pub signature_status: String,
    pub signature_key_id: String,
    pub signature_public_key: String,
}

#[derive(Debug, Clone, Default)]
struct RuntimeStatus {
    loaded: bool,
    last_error: Option<String>,
    consecutive_failures: u32,
}

/// 插件日志环形缓冲中的单条记录（`logs()` 返回给设置页与诊断使用）。
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PluginLogEntry {
    pub timestamp_unix_ms: u64,
    pub level: String,
    pub message: String,
}

const MAX_LOG_ENTRIES_PER_PLUGIN: usize = 200;
const MAX_LOG_MESSAGE_BYTES: usize = 8 * 1024;

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct TrustPolicy {
    #[serde(default)]
    require_signature: bool,
    #[serde(default)]
    trusted_public_keys: Vec<String>,
}

struct ManagerInner {
    config: ManagerConfig,
    registry_path: PathBuf,
    trust_path: PathBuf,
    trust: Mutex<TrustPolicy>,
    registry: Mutex<RegistryFile>,
    statuses: Mutex<HashMap<String, RuntimeStatus>>,
    logs: Mutex<HashMap<String, VecDeque<PluginLogEntry>>>,
    trigger_schedule: Mutex<HashMap<String, u64>>,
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
            .ok_or_else(|| {
                RpcError::new(error_codes::NOT_FOUND, format!("插件不存在：{plugin_id}"))
            })
    }

    fn push_log(&self, plugin_id: &str, level: &str, message: &str) {
        let level = match level {
            "debug" | "info" | "warn" | "error" => level,
            _ => "info",
        };
        let mut message = message.to_string();
        if message.len() > MAX_LOG_MESSAGE_BYTES {
            let mut cut = MAX_LOG_MESSAGE_BYTES;
            while !message.is_char_boundary(cut) {
                cut -= 1;
            }
            message.truncate(cut);
            message.push('…');
        }
        let timestamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        if let Ok(mut logs) = self.logs.lock() {
            let entry = PluginLogEntry {
                timestamp_unix_ms: timestamp,
                level: level.to_string(),
                message,
            };
            let buf = logs.entry(plugin_id.to_string()).or_default();
            if buf.len() >= MAX_LOG_ENTRIES_PER_PLUGIN {
                buf.pop_front();
            }
            buf.push_back(entry);
        }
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
                let map = crate::credentials::read_credentials(
                    &credentials_path(&self.config.data_dir, plugin_id),
                    plugin_id,
                    self.config.credential_protector.as_ref(),
                )
                .map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))?;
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
                let mut map = crate::credentials::read_credentials(
                    &path,
                    plugin_id,
                    self.config.credential_protector.as_ref(),
                )
                .map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))?;
                map.insert(key.to_string(), value);
                crate::credentials::write_credentials(
                    &path,
                    plugin_id,
                    &map,
                    self.config.credential_protector.as_ref(),
                )
                .map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))?;
                Ok(json!(true))
            }
            host_methods::CREDENTIALS_DELETE => {
                Self::require_permission(&record, Permission::Credentials)?;
                let key = storage_key(&params)?;
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                let path = credentials_path(&self.config.data_dir, plugin_id);
                let mut map = crate::credentials::read_credentials(
                    &path,
                    plugin_id,
                    self.config.credential_protector.as_ref(),
                )
                .map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))?;
                map.remove(key);
                crate::credentials::write_credentials(
                    &path,
                    plugin_id,
                    &map,
                    self.config.credential_protector.as_ref(),
                )
                .map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))?;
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
            host_methods::STORAGE_SCHEMA_GET => {
                Self::require_permission(&record, Permission::Storage)?;
                let path = storage_meta_path(&self.config.data_dir, plugin_id);
                Ok(json!(read_schema_version(&path)))
            }
            host_methods::STORAGE_SCHEMA_SET => {
                Self::require_permission(&record, Permission::Storage)?;
                let version = params
                    .get("version")
                    .and_then(Value::as_u64)
                    .ok_or_else(|| {
                        RpcError::invalid_request("storage.schema.set 缺少整数 version")
                    })?;
                if version > 1_000_000 {
                    return Err(RpcError::invalid_request("storage schemaVersion 过大"));
                }
                let _guard = self.data_lock.lock().map_err(|_| {
                    RpcError::new(error_codes::HOST_ERROR, "plugin data lock poisoned")
                })?;
                write_schema_version(
                    &storage_meta_path(&self.config.data_dir, plugin_id),
                    version as u32,
                )?;
                Ok(json!(true))
            }
            host_methods::LOG_WRITE => {
                let level = params
                    .get("level")
                    .and_then(Value::as_str)
                    .unwrap_or("info");
                let message = params
                    .get("message")
                    .and_then(Value::as_str)
                    .ok_or_else(|| RpcError::invalid_request("log.write 缺少 message"))?;
                self.push_log(plugin_id, level, message);
                Ok(json!(true))
            }
            other => {
                let perm = capability_permission(other)
                    .ok_or_else(|| RpcError::invalid_request(format!("未知宿主方法：{other}")))?;
                Self::require_permission(&record, perm)?;
                let provider = self.config.capability_provider.as_ref().ok_or_else(|| {
                    RpcError::new(error_codes::HOST_ERROR, "宿主未提供业务能力数据源")
                })?;
                provider
                    .call(plugin_id, other, &params)
                    .map_err(|message| RpcError::new(error_codes::HOST_ERROR, message))
            }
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

/// 业务能力域方法到权限的映射；未列出的方法不属于业务能力域。
fn capability_permission(method: &str) -> Option<Permission> {
    match method {
        host_methods::LIBRARY_LIST | host_methods::LIBRARY_GET => Some(Permission::LibraryRead),
        host_methods::LIBRARY_UPDATE => Some(Permission::LibraryWrite),
        host_methods::TRANSCRIPT_GET => Some(Permission::TranscriptRead),
        host_methods::TRANSCRIPT_SET => Some(Permission::TranscriptWrite),
        host_methods::PLAYER_GET_STATE => Some(Permission::PlayerRead),
        host_methods::PLAYER_CONTROL => Some(Permission::PlayerControl),
        host_methods::SETTINGS_GET => Some(Permission::SettingsRead),
        host_methods::SETTINGS_SET => Some(Permission::SettingsWrite),
        host_methods::NOTES_LIST | host_methods::NOTES_GET => Some(Permission::NotesRead),
        _ => None,
    }
}

fn trigger_kind_name(kind: TriggerKind) -> &'static str {
    match kind {
        TriggerKind::Startup => "startup",
        TriggerKind::Interval => "interval",
        TriggerKind::Event => "event",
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
    client: Mutex<Option<Arc<dyn HostTransport>>>,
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
        migrate_legacy_audio_plugins(&config, &registry_path, &mut registry);
        let trust_path = config.data_dir.join("trust.json");
        let trust = fs::read_to_string(&trust_path)
            .ok()
            .and_then(|raw| serde_json::from_str::<TrustPolicy>(&raw).ok())
            .unwrap_or_else(|| TrustPolicy {
                require_signature: config.require_signature,
                trusted_public_keys: config.trusted_public_keys.clone(),
            });
        Ok(Self {
            inner: Arc::new(ManagerInner {
                config,
                registry_path,
                trust_path,
                trust: Mutex::new(trust),
                registry: Mutex::new(registry),
                statuses: Mutex::new(HashMap::new()),
                logs: Mutex::new(HashMap::new()),
                trigger_schedule: Mutex::new(HashMap::new()),
                data_lock: Mutex::new(()),
            }),
            connect_lock: Mutex::new(()),
            client: Mutex::new(None),
        })
    }

    pub fn trust_policy(&self) -> (Vec<String>, bool) {
        self.inner
            .trust
            .lock()
            .map(|policy| (policy.trusted_public_keys.clone(), policy.require_signature))
            .unwrap_or_else(|_| {
                (
                    self.inner.config.trusted_public_keys.clone(),
                    self.inner.config.require_signature,
                )
            })
    }

    fn save_trust(&self, policy: &TrustPolicy) -> Result<(), ManagerError> {
        let raw = serde_json::to_string_pretty(policy)
            .map_err(|err| ManagerError::Io(format!("序列化签名信任策略失败：{err}")))?;
        fs::write(&self.inner.trust_path, raw)
            .map_err(|err| ManagerError::Io(format!("写入签名信任策略失败：{err}")))
    }

    pub fn set_require_signature(&self, require: bool) -> Result<(), ManagerError> {
        let mut policy = self
            .inner
            .trust
            .lock()
            .map_err(|_| ManagerError::Io("签名信任策略锁异常".into()))?;
        policy.require_signature = require;
        self.save_trust(&policy)
    }

    pub fn add_trusted_public_key(&self, key: &str) -> Result<String, ManagerError> {
        let normalized = crate::signature::normalize_public_key(key)?;
        let mut policy = self
            .inner
            .trust
            .lock()
            .map_err(|_| ManagerError::Io("签名信任策略锁异常".into()))?;
        if !policy
            .trusted_public_keys
            .iter()
            .any(|existing| existing.eq_ignore_ascii_case(&normalized))
        {
            policy.trusted_public_keys.push(normalized.clone());
            self.save_trust(&policy)?;
        }
        Ok(normalized)
    }

    pub fn remove_trusted_public_key(&self, key: &str) -> Result<(), ManagerError> {
        let normalized = crate::signature::normalize_public_key(key)?;
        let mut policy = self
            .inner
            .trust
            .lock()
            .map_err(|_| ManagerError::Io("签名信任策略锁异常".into()))?;
        policy
            .trusted_public_keys
            .retain(|existing| !existing.eq_ignore_ascii_case(&normalized));
        self.save_trust(&policy)
    }

    pub fn config(&self) -> &ManagerConfig {
        &self.inner.config
    }

    /// 从本地目录安装插件包；安装后默认停用，等待用户逐项确认权限后再启用。
    pub fn install_from_dir(&self, source_dir: &Path) -> Result<PluginSummary, ManagerError> {
        let (trusted_keys, require_signature) = self.trust_policy();
        let signature =
            crate::signature::verify_plugin_package(source_dir, &trusted_keys, require_signature)?;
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
        let mut record = install_package(source_dir, &self.inner.config.plugins_dir)?;
        match signature {
            crate::signature::SignatureStatus::Trusted { key_id, public_key } => {
                record.signature_state = "trusted".into();
                record.signature_key_id = key_id;
                record.signature_public_key = public_key;
            }
            crate::signature::SignatureStatus::Unsigned => {
                record.signature_state = "unsigned".into();
            }
        }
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

    /// 从 zip 插件包安装：支持 stored / deflate，拒绝路径穿越、符号链接与超限包。
    /// 解压到数据目录暂存后走与目录安装相同的校验和安装流程，安装后默认停用。
    pub fn install_from_zip(&self, zip_path: &Path) -> Result<PluginSummary, ManagerError> {
        let meta = fs::metadata(zip_path)
            .map_err(|err| ManagerError::Manifest(format!("找不到 zip 插件包：{err}")))?;
        if meta.len() as usize > crate::zip::MAX_ZIP_ARCHIVE_BYTES {
            return Err(ManagerError::Manifest(format!(
                "zip 插件包超过 {} MB",
                crate::zip::MAX_ZIP_ARCHIVE_BYTES / (1024 * 1024)
            )));
        }
        let bytes = fs::read(zip_path)
            .map_err(|err| ManagerError::Io(format!("读取 zip 插件包失败：{err}")))?;
        let unique = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let staging = self
            .inner
            .config
            .data_dir
            .join("zip-staging")
            .join(format!("{}-{unique}", std::process::id()));
        let result = (|| {
            crate::zip::extract_zip(&bytes, &staging)?;
            let root = crate::zip::locate_package_root(&staging)?;
            self.install_from_dir(&root)
        })();
        let _ = fs::remove_dir_all(&staging);
        result
    }

    /// 直接把一份洛雪（LX Music）自定义源 `.js` 脚本包装成插件包并安装。
    ///
    /// LX 自定义源协议只提供 `musicUrl/lyric/pic`，搜索目录由运行时内置提供；
    /// 这里生成 `compatibility.lx=true` 的清单，不执行脚本、不自动启用插件。
    pub fn install_lx_script(&self, script_path: &Path) -> Result<PluginSummary, ManagerError> {
        let bytes = fs::read(script_path)
            .map_err(|err| ManagerError::Io(format!("读取洛雪脚本失败：{err}")))?;
        let fallback_name = script_path
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("LX 音源")
            .chars()
            .take(48)
            .collect::<String>();
        self.install_lx_script_bytes(&bytes, &fallback_name)
    }

    /// 安装随 APK 内置的洛雪脚本：同一份字节内容已经装过时直接返回现有插件，不重复安装。
    pub fn ensure_lx_script_bytes(
        &self,
        bytes: &[u8],
        fallback_name: &str,
    ) -> Result<PluginSummary, ManagerError> {
        if bytes.len() > 4 * 1024 * 1024 {
            return Err(ManagerError::Manifest("洛雪脚本超过 4 MB 上限".to_string()));
        }
        if std::str::from_utf8(bytes).is_err() {
            return Err(ManagerError::Manifest(
                "洛雪脚本必须是 UTF-8 文本".to_string(),
            ));
        }
        let id = Self::lx_script_id(bytes);
        if let Ok(existing) = self.summary(&id) {
            return Ok(existing);
        }
        self.install_lx_script_bytes(bytes, fallback_name)
    }

    /// 幂等安装随宿主打包的内置插件包：清单与入口内容一致时直接返回现有插件；
    /// 内容变化时保留用户数据、启停状态与已授予权限，替换成新版本。
    pub fn ensure_builtin_package(
        &self,
        manifest_source: &str,
        entry_name: &str,
        entry_source: &str,
    ) -> Result<PluginSummary, ManagerError> {
        let (manifest, _) = mt_plugin_protocol::parse_manifest(
            manifest_source,
            mt_plugin_protocol::CURRENT_HOST_API_MAJOR,
        )
        .map_err(ManagerError::Manifest)?;
        let entry = manifest
            .entry
            .clone()
            .ok_or_else(|| ManagerError::Manifest("内置插件清单缺少 entry".to_string()))?;
        if entry != entry_name {
            return Err(ManagerError::Manifest(format!(
                "内置插件入口不一致：清单声明 {entry}，打包入口 {entry_name}"
            )));
        }
        let unique = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let staging_root = self
            .inner
            .config
            .data_dir
            .join("builtin-staging")
            .join(format!("{}-{unique}", std::process::id()));
        let package = staging_root.join(&manifest.id);
        let result = (|| -> Result<PluginSummary, ManagerError> {
            fs::create_dir_all(&package)
                .map_err(|err| ManagerError::Io(format!("创建内置插件暂存目录失败：{err}")))?;
            fs::write(package.join("manifest.json"), manifest_source)
                .map_err(|err| ManagerError::Io(format!("写入内置插件清单失败：{err}")))?;
            fs::write(package.join(&entry), entry_source)
                .map_err(|err| ManagerError::Io(format!("写入内置插件入口失败：{err}")))?;

            if let Ok(existing) = self.summary(&manifest.id) {
                let installed = self.inner.config.plugins_dir.join(&manifest.id);
                let same_manifest = fs::read(installed.join("manifest.json"))
                    .map(|bytes| bytes == manifest_source.as_bytes())
                    .unwrap_or(false);
                let same_entry = fs::read(installed.join(&entry))
                    .map(|bytes| bytes == entry_source.as_bytes())
                    .unwrap_or(false);
                if same_manifest && same_entry {
                    return Ok(existing);
                }
                let was_enabled = existing.enabled;
                let previous_grants = existing.granted_permissions.clone();
                self.uninstall_plugin(&manifest.id, false)?;
                let summary = self.install_from_dir(&package)?;
                let grantable: Vec<Permission> = summary
                    .permissions
                    .iter()
                    .copied()
                    .filter(|permission| previous_grants.contains(permission))
                    .collect();
                if was_enabled && grantable.len() == summary.permissions.len() {
                    self.enable_plugin(&manifest.id, &grantable)?;
                } else if !grantable.is_empty() {
                    let _ = self.update_granted_permissions(&manifest.id, &grantable);
                }
                return Ok(self.summary(&manifest.id).unwrap_or(summary));
            }
            self.install_from_dir(&package)
        })();
        let _ = fs::remove_dir_all(&staging_root);
        result
    }

    fn lx_script_id(bytes: &[u8]) -> String {
        // 稳定 ID：同一脚本重复导入会命中“已安装”，不会生成重复插件。
        let mut hasher = std::collections::hash_map::DefaultHasher::new();
        std::hash::Hash::hash(&bytes, &mut hasher);
        let hash = std::hash::Hasher::finish(&hasher);
        format!("lx.{hash:016x}")
    }

    fn install_lx_script_bytes(
        &self,
        bytes: &[u8],
        fallback_name: &str,
    ) -> Result<PluginSummary, ManagerError> {
        if bytes.len() > 4 * 1024 * 1024 {
            return Err(ManagerError::Manifest("洛雪脚本超过 4 MB 上限".to_string()));
        }
        let source = std::str::from_utf8(bytes)
            .map_err(|_| ManagerError::Manifest("洛雪脚本必须是 UTF-8 文本".to_string()))?;
        let header: String = source.lines().take(40).collect::<Vec<_>>().join("\n");
        let meta = |key: &str| -> Option<String> {
            header.lines().find_map(|line| {
                let line = line.trim().trim_start_matches(['*', '/', ' ', '\t']);
                let rest = line.strip_prefix('@')?.strip_prefix(key)?;
                let value = rest.trim().trim_end_matches("*/").trim();
                if value.is_empty() {
                    None
                } else {
                    Some(value.to_string())
                }
            })
        };
        let fallback_name = fallback_name.chars().take(48).collect::<String>();
        let name = meta("name").unwrap_or(fallback_name);
        let version = meta("version").unwrap_or_else(|| "1.0.0".to_string());
        let author = meta("author").unwrap_or_else(|| "社区".to_string());
        let id = Self::lx_script_id(bytes);
        let manifest = serde_json::json!({
            "manifestVersion": 1,
            "id": id,
            "name": name,
            "version": version,
            "apiVersion": "1",
            "runtime": "quickjs",
            "entry": "main.js",
            "author": author,
            "description": "洛雪音乐自定义源（兼容导入）",
            "permissions": ["audio.music", "audio.audiobook", "network.http"],
            "compatibility": { "lx": true }
        });
        let unique = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(0);
        let staging = self
            .inner
            .config
            .data_dir
            .join("lx-staging")
            .join(format!("{}-{unique}", std::process::id()));
        fs::create_dir_all(&staging)
            .map_err(|err| ManagerError::Io(format!("创建洛雪脚本临时目录失败：{err}")))?;
        let result = (|| {
            fs::write(
                staging.join("manifest.json"),
                serde_json::to_vec_pretty(&manifest)
                    .map_err(|err| ManagerError::Manifest(err.to_string()))?,
            )
            .map_err(|err| ManagerError::Io(format!("写入清单失败：{err}")))?;
            fs::write(staging.join("main.js"), bytes)
                .map_err(|err| ManagerError::Io(format!("写入脚本失败：{err}")))?;
            self.install_from_dir(&staging)
        })();
        let _ = fs::remove_dir_all(&staging);
        result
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

    /// 读取插件日志环形缓冲（最多 200 条，按时间顺序）。
    pub fn logs(&self, plugin_id: &str) -> Vec<PluginLogEntry> {
        self.inner
            .logs
            .lock()
            .ok()
            .and_then(|map| map.get(plugin_id).map(|buf| buf.iter().cloned().collect()))
            .unwrap_or_default()
    }

    /// 清空单个插件的日志缓冲。
    pub fn clear_logs(&self, plugin_id: &str) {
        if let Ok(mut logs) = self.inner.logs.lock() {
            logs.remove(plugin_id);
        }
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
        let (trusted_keys, _) = self.trust_policy();
        let signature_status = if record.signature_state == "trusted" {
            let still_trusted = trusted_keys.iter().any(|key| {
                crate::signature::normalize_public_key(key)
                    .map(|normalized| normalized.eq_ignore_ascii_case(&record.signature_public_key))
                    .unwrap_or(false)
            });
            if still_trusted {
                "trusted"
            } else {
                "untrusted"
            }
        } else {
            "unsigned"
        };
        PluginSummary {
            signature_status: signature_status.to_string(),
            signature_key_id: record.signature_key_id.clone(),
            signature_public_key: record.signature_public_key.clone(),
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
            provides: record.manifest.provides.clone(),
            lx_compat: record.manifest.compatibility.lx,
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

        // 先持久化启用与授权，再启动宿主并执行插件 activate：插件在 activate 中
        // 调用宿主能力（storage/log 等）时需要看到自己的已启用与已授权状态。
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
            registry.save(&self.inner.registry_path)?;
        }

        let rollback = |err: ManagerError| -> ManagerError {
            if let Ok(mut registry) = self.inner.registry.lock() {
                if let Some(target) = registry.plugins.get_mut(plugin_id) {
                    target.enabled = false;
                    target.granted_permissions.clear();
                }
                let _ = registry.save(&self.inner.registry_path);
            }
            if record.manifest.runtime == RuntimeKind::QuickJs {
                let _ = self.unload_from_host(plugin_id);
            }
            err
        };

        if record.manifest.runtime == RuntimeKind::QuickJs {
            let client = match self.ensure_host() {
                Ok(client) => client,
                Err(err) => return Err(rollback(err)),
            };
            if !self.is_loaded(plugin_id)
                && let Err(error) = self.load_plugin_into(&client, plugin_id, &record.manifest)
            {
                let error_text = format!("[{}] {}", error.code, error.message);
                if let Ok(mut statuses) = self.inner.statuses.lock() {
                    let status = statuses.entry(plugin_id.to_string()).or_default();
                    status.last_error = Some(error_text);
                }
                return Err(rollback(ManagerError::Rpc(error)));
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
        if let Ok(mut schedule) = self.inner.trigger_schedule.lock() {
            schedule.retain(|key, _| !key.starts_with(&format!("{plugin_id}\0")));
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

    /// 清理旧版随包自动安装的独立落雪音源插件（`lx.*` 且声明 LX 兼容）。
    ///
    /// 取链内核现已并入媒体首页插件，历史安装的独立音源插件在升级媒体插件时自动卸载，
    /// 避免插件页同时出现两个插件；返回清理数量。
    pub fn purge_legacy_lx_plugins(&self) -> usize {
        let ids: Vec<String> = self
            .list_plugins()
            .into_iter()
            .filter(|summary| summary.lx_compat && summary.id.starts_with("lx."))
            .map(|summary| summary.id)
            .collect();
        let mut removed = 0;
        for id in ids {
            if self.uninstall_plugin(&id, true).is_ok() {
                removed += 1;
            }
        }
        removed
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
            remove_plugin_data(&self.inner.config.data_dir, plugin_id).map_err(ManagerError::Io)?;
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

    /// 推动已启用的后台触发器：首次调用执行 startup 触发，interval 到点执行并顺延下一次。
    ///
    /// 由桌面看门狗线程 / Android 宿主 Service 定时调用；返回本轮实际执行的触发结果。
    /// 返回下一个待触发的周期定时器时间（Unix 毫秒）；无定时器时返回 None。
    pub fn next_trigger_due_ms(&self) -> Option<u64> {
        let schedule = self.inner.trigger_schedule.lock().ok()?;
        schedule.values().copied().filter(|value| *value > 1).min()
    }
    pub fn pump_triggers(&self, now_unix_ms: u64) -> Vec<TriggerRun> {
        if !self.host_running() {
            return Vec::new();
        }
        let records: Vec<(String, PluginRecord)> = match self.inner.registry.lock() {
            Ok(registry) => registry
                .plugins
                .iter()
                .filter(|(_, record)| {
                    record.enabled
                        && record.manifest.runtime == RuntimeKind::QuickJs
                        && record.granted_permissions.contains(&Permission::Background)
                        && !record.manifest.triggers.is_empty()
                })
                .map(|(id, record)| (id.clone(), record.clone()))
                .collect(),
            Err(_) => return Vec::new(),
        };
        let mut runs = Vec::new();
        for (plugin_id, record) in records {
            if !self.is_loaded(&plugin_id) {
                continue;
            }
            for trigger in &record.manifest.triggers {
                let due = match trigger.kind {
                    TriggerKind::Startup => {
                        let key = format!("{plugin_id}\0startup\0{}", trigger.id);
                        let mut schedule = match self.inner.trigger_schedule.lock() {
                            Ok(schedule) => schedule,
                            Err(_) => continue,
                        };
                        schedule.insert(key, 1).is_none()
                    }
                    TriggerKind::Interval => {
                        let Some(seconds) = trigger.interval_seconds else {
                            continue;
                        };
                        let key = format!("{plugin_id}\0interval\0{}", trigger.id);
                        let mut schedule = match self.inner.trigger_schedule.lock() {
                            Ok(schedule) => schedule,
                            Err(_) => continue,
                        };
                        let next = schedule.entry(key).or_insert_with(|| {
                            now_unix_ms.saturating_add(seconds.saturating_mul(1000))
                        });
                        if now_unix_ms >= *next {
                            *next = now_unix_ms.saturating_add(seconds.saturating_mul(1000));
                            true
                        } else {
                            false
                        }
                    }
                    TriggerKind::Event => false,
                };
                if !due {
                    continue;
                }
                runs.push(self.run_trigger(
                    &plugin_id,
                    trigger,
                    json!({
                        "triggerId": trigger.id,
                        "type": trigger_kind_name(trigger.kind),
                        "now": now_unix_ms,
                    }),
                ));
            }
        }
        runs
    }

    /// 向订阅了指定事件的已启用插件派发事件触发。
    pub fn emit_event(&self, topic: &str, payload: Value) -> Vec<TriggerRun> {
        if !self.host_running() {
            return Vec::new();
        }
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        let records: Vec<(String, PluginRecord)> = match self.inner.registry.lock() {
            Ok(registry) => registry
                .plugins
                .iter()
                .filter(|(_, record)| {
                    record.enabled
                        && record.manifest.runtime == RuntimeKind::QuickJs
                        && record.granted_permissions.contains(&Permission::Background)
                })
                .map(|(id, record)| (id.clone(), record.clone()))
                .collect(),
            Err(_) => return Vec::new(),
        };
        let mut runs = Vec::new();
        for (plugin_id, record) in records {
            if !self.is_loaded(&plugin_id) {
                continue;
            }
            for trigger in &record.manifest.triggers {
                if trigger.kind != TriggerKind::Event
                    || trigger.event.as_deref().map(str::trim) != Some(topic.trim())
                {
                    continue;
                }
                runs.push(self.run_trigger(
                    &plugin_id,
                    trigger,
                    json!({
                        "triggerId": trigger.id,
                        "type": "event",
                        "event": topic,
                        "data": payload,
                        "now": now,
                    }),
                ));
            }
        }
        runs
    }

    fn run_trigger(&self, plugin_id: &str, trigger: &PluginTrigger, payload: Value) -> TriggerRun {
        let outcome = self.invoke(plugin_id, "triggers.run", payload);
        let (ok, error) = match outcome {
            Ok(_) => (true, None),
            Err(err) => {
                let text = err.to_string();
                self.inner.push_log(
                    plugin_id,
                    "error",
                    &format!("触发 {} 失败：{}", trigger.id, text),
                );
                (false, Some(text))
            }
        };
        TriggerRun {
            plugin_id: plugin_id.to_string(),
            trigger_id: trigger.id.clone(),
            kind: trigger.kind,
            ok,
            error,
        }
    }

    /// 调用插件方法并返回 JSON 结果。
    ///
    /// 在进入宿主前还会按方法域检查权限：`sources.*` 需要音频权限之一，
    /// `commands.*` 需要 `commands`，`ui.render` 需要 `ui.slots`。
    pub fn invoke(
        &self,
        plugin_id: &str,
        method: &str,
        params: Value,
    ) -> Result<Value, ManagerError> {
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
        let declared_namespace = ["sources.", "commands.", "ui.", "triggers."]
            .iter()
            .any(|prefix| method.starts_with(prefix));
        let declared_role = record
            .manifest
            .provides
            .iter()
            .any(|role| method.starts_with(&format!("{role}.")));
        if !declared_namespace && !declared_role {
            return Err(ManagerError::InvalidRequest(format!(
                "插件 {plugin_id} 未声明方法域：{method}"
            )));
        }
        if method.starts_with("commands.")
            && !record.granted_permissions.contains(&Permission::Commands)
        {
            return Err(ManagerError::PermissionDenied(
                "缺少 commands 权限".to_string(),
            ));
        }
        if matches!(method, "ui.render" | "ui.event")
            && !record.granted_permissions.contains(&Permission::UiSlots)
            && !record.granted_permissions.contains(&Permission::UiOverlay)
        {
            return Err(ManagerError::PermissionDenied(
                "缺少 ui.slots 或 ui.overlay 权限".to_string(),
            ));
        }
        if method.starts_with("triggers.")
            && !record.granted_permissions.contains(&Permission::Background)
        {
            return Err(ManagerError::PermissionDenied(
                "缺少 background 权限".to_string(),
            ));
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
                if let Ok(mut statuses) = self.inner.statuses.lock()
                    && let Some(status) = statuses.get_mut(plugin_id)
                {
                    status.last_error = None;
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

    /// 把宿主组件事件（点击 / 切换等）回传给插件，由插件更新状态后重新渲染。
    pub fn dispatch_ui_event(&self, plugin_id: &str, event: Value) -> Result<Value, ManagerError> {
        self.invoke(plugin_id, "ui.event", event)
    }

    /// 渲染某个宿主插槽：返回所有声明该插槽且已授予 `ui.slots` 的启用插件的组件树。
    pub fn render_slot(&self, slot: &str, params: Value) -> Result<Vec<SlotMount>, ManagerError> {
        if !mt_plugin_protocol::is_known_slot(slot) {
            return Err(ManagerError::InvalidRequest(format!(
                "未知宿主插槽：{slot}"
            )));
        }
        let records: Vec<PluginRecord> = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .values()
            .filter(|record| {
                record.enabled
                    && record.manifest.runtime == RuntimeKind::QuickJs
                    && record.granted_permissions.contains(&Permission::UiSlots)
                    && record.manifest.ui.slots.iter().any(|s| s == slot)
            })
            .cloned()
            .collect();
        let mut out = Vec::new();
        for record in records {
            let mut request = params.as_object().cloned().unwrap_or_default();
            request.insert("slot".to_string(), Value::String(slot.to_string()));
            request.insert(
                "pluginId".to_string(),
                Value::String(record.manifest.id.clone()),
            );
            let result = self
                .invoke(&record.manifest.id, "ui.render", Value::Object(request))
                .and_then(|value| {
                    let node: UiNode = serde_json::from_value(value).map_err(|err| {
                        ManagerError::InvalidUi(format!("插件 UI 组件树无效：{err}"))
                    })?;
                    validate_ui_tree(&node).map_err(ManagerError::InvalidUi)?;
                    Ok(node)
                });
            if let Ok(tree) = result {
                out.push(SlotMount {
                    plugin_id: record.manifest.id.clone(),
                    plugin_name: record.manifest.name.clone(),
                    slot: slot.to_string(),
                    tree,
                });
            }
        }
        out.sort_by(|a, b| a.plugin_id.cmp(&b.plugin_id));
        Ok(out)
    }

    /// 渲染全局浮层：只返回声明并获授 `ui.overlay` 的插件，宿主负责归属标题条、
    /// 关闭入口与置顶保护。任一浮层渲染失败会被跳过，不影响其他插件。
    pub fn render_overlays(&self) -> Result<Vec<OverlayMount>, ManagerError> {
        let records: Vec<PluginRecord> = self
            .inner
            .registry
            .lock()
            .map_err(|_| ManagerError::Io("插件注册表锁异常".to_string()))?
            .plugins
            .values()
            .filter(|record| {
                record.enabled
                    && record.manifest.runtime == RuntimeKind::QuickJs
                    && record.granted_permissions.contains(&Permission::UiOverlay)
                    && !record.manifest.ui.overlays.is_empty()
            })
            .cloned()
            .collect();
        let mut out = Vec::new();
        for record in records {
            for overlay in &record.manifest.ui.overlays {
                let result = self
                    .invoke(
                        &record.manifest.id,
                        "ui.render",
                        json!({ "overlay": overlay, "pluginId": record.manifest.id }),
                    )
                    .and_then(|value| {
                        let node: UiNode = serde_json::from_value(value).map_err(|err| {
                            ManagerError::InvalidUi(format!("插件 UI 组件树无效：{err}"))
                        })?;
                        validate_ui_tree(&node).map_err(ManagerError::InvalidUi)?;
                        Ok(node)
                    });
                if let Ok(tree) = result {
                    out.push(OverlayMount {
                        plugin_id: record.manifest.id.clone(),
                        plugin_name: record.manifest.name.clone(),
                        overlay: overlay.clone(),
                        tree,
                        dismissible: true,
                    });
                }
            }
        }
        out.sort_by(|a, b| {
            a.plugin_id
                .cmp(&b.plugin_id)
                .then(a.overlay.cmp(&b.overlay))
        });
        Ok(out)
    }

    fn ensure_host(&self) -> Result<Arc<dyn HostTransport>, ManagerError> {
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
        let client: Arc<dyn HostTransport> = match &self.inner.config.embedded_host {
            Some(factory) => factory.spawn(handler)?,
            None => PluginHostClient::spawn(&self.inner.config.host_binary, handler)?,
        };
        if let Ok(mut slot) = self.client.lock() {
            *slot = Some(client.clone());
        }
        self.load_enabled_into(&client);
        Ok(client)
    }

    fn load_enabled_into(&self, client: &Arc<dyn HostTransport>) {
        let records: Vec<(String, PluginRecord)> = match self.inner.registry.lock() {
            Ok(registry) => registry
                .plugins
                .iter()
                .filter(|(_, record)| {
                    record.enabled && record.manifest.runtime == RuntimeKind::QuickJs
                })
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
        client: &Arc<dyn HostTransport>,
        plugin_id: &str,
        manifest: &PluginManifest,
    ) -> Result<(), RpcError> {
        let entry = manifest
            .entry
            .as_deref()
            .ok_or_else(|| RpcError::invalid_request("QuickJS 插件缺少 entry"))?;
        let source = read_entry_source(&self.inner.config.plugins_dir, plugin_id, entry)
            .map_err(|err| RpcError::invalid_request(err.to_string()))?;
        let source = if manifest.compatibility.lx {
            mt_plugin_runtime::wrap_lx_entry_source(&source)
        } else if manifest.compatibility.musicfree {
            mt_plugin_runtime::wrap_musicfree_entry_source(&source)
        } else {
            source
        };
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
        if let Ok(mut registry) = self.inner.registry.lock()
            && let Some(record) = registry.plugins.get_mut(plugin_id)
        {
            record.enabled = false;
            let _ = registry.save(&self.inner.registry_path);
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
        if let Ok(mut statuses) = self.inner.statuses.lock()
            && let Some(status) = statuses.get_mut(plugin_id)
        {
            status.loaded = false;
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
        if let Ok(mut slot) = self.client.lock()
            && let Some(client) = slot.take()
        {
            client.shutdown();
        }
    }
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SlotMount {
    pub plugin_id: String,
    pub plugin_name: String,
    pub slot: String,
    pub tree: UiNode,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct OverlayMount {
    pub plugin_id: String,
    pub plugin_name: String,
    pub overlay: String,
    pub tree: UiNode,
    pub dismissible: bool,
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct LegacyMigrationEntry {
    id: String,
    source: String,
    migrated_at_unix: u64,
    api_compatibility: String,
}

/// 首次启动时把旧版 `audio-plugins/*.json` 声明式音源迁移进统一注册表。
///
/// 旧版音源此前处于可用状态，因此迁移记录保持启用并保留清单声明的能力；
/// 原 JSON 文件保持不动，旧音源页可继续读取；迁移结果追加写入
/// `data_dir/legacy-migration.json` 作为可追溯记录。
fn migrate_legacy_audio_plugins(
    config: &ManagerConfig,
    registry_path: &Path,
    registry: &mut RegistryFile,
) {
    let Some(dir) = &config.legacy_audio_dir else {
        return;
    };
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    let mut migrated = false;
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() || path.extension().and_then(|e| e.to_str()) != Some("json") {
            continue;
        }
        let Ok(meta) = fs::metadata(&path) else {
            continue;
        };
        if meta.len() as usize > mt_plugin_protocol::manifest::MAX_MANIFEST_BYTES {
            continue;
        }
        let Ok(raw) = fs::read_to_string(&path) else {
            continue;
        };
        let Ok((manifest, compat)) = mt_plugin_protocol::parse_manifest(
            &raw,
            mt_plugin_protocol::manifest::CURRENT_HOST_API_MAJOR,
        ) else {
            continue;
        };
        if manifest.runtime != RuntimeKind::Declarative {
            continue;
        }
        if registry.plugins.contains_key(&manifest.id) {
            continue;
        }
        let pkg_dir = package_dir(&config.plugins_dir, &manifest.id);
        if pkg_dir.exists() {
            continue;
        }
        let (compat_text, entry_compat) = match compat {
            mt_plugin_protocol::ApiCompatibility::Supported => {
                ("supported".to_string(), "legacy-json".to_string())
            }
            mt_plugin_protocol::ApiCompatibility::Deprecated {
                plugin_major,
                host_major,
            } => (
                format!("deprecated:{plugin_major}->{host_major}"),
                "legacy-json".to_string(),
            ),
            mt_plugin_protocol::ApiCompatibility::Unsupported { .. } => continue,
        };
        if fs::create_dir_all(&pkg_dir).is_err() {
            continue;
        }
        let Ok(manifest_raw) = serde_json::to_string_pretty(&manifest) else {
            let _ = fs::remove_dir_all(&pkg_dir);
            continue;
        };
        if crate::registry::write_atomic(&pkg_dir.join("manifest.json"), manifest_raw.as_bytes())
            .is_err()
        {
            let _ = fs::remove_dir_all(&pkg_dir);
            continue;
        }
        let record = PluginRecord {
            granted_permissions: manifest.permissions.clone(),
            manifest,
            enabled: true,
            api_compatibility: compat_text,
            signature_state: String::new(),
            signature_key_id: String::new(),
            signature_public_key: String::new(),
        };
        let id = record.manifest.id.clone();
        registry.plugins.insert(id.clone(), record);
        migrated = true;
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        let journal_path = config.data_dir.join("legacy-migration.json");
        let mut journal: Vec<LegacyMigrationEntry> = fs::read_to_string(&journal_path)
            .ok()
            .and_then(|raw| serde_json::from_str(&raw).ok())
            .unwrap_or_default();
        journal.push(LegacyMigrationEntry {
            id,
            source: path
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("legacy.json")
                .to_string(),
            migrated_at_unix: now,
            api_compatibility: entry_compat,
        });
        if let Ok(raw) = serde_json::to_string_pretty(&journal) {
            let _ = crate::registry::write_atomic(&journal_path, raw.as_bytes());
        }
    }
    if migrated {
        let _ = registry.save(registry_path);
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
    fn ensure_builtin_package_is_idempotent_and_preserves_grants_on_upgrade() {
        let root = temp_root("builtin-pkg");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let manifest_v1 = r#"{"manifestVersion":1,"id":"builtin.demo","name":"内置示例","version":"1.0.0","apiVersion":"1","runtime":"quickjs","entry":"main.mjs","permissions":["network.http","storage"],"provides":["media.home"]}"#;
        let entry_v1 = "export default { activate() {} };";
        let first = manager
            .ensure_builtin_package(manifest_v1, "main.mjs", entry_v1)
            .unwrap();
        assert_eq!(first.id, "builtin.demo");
        assert_eq!(first.provides, vec!["media.home"]);
        let again = manager
            .ensure_builtin_package(manifest_v1, "main.mjs", entry_v1)
            .unwrap();
        assert_eq!(again.version, "1.0.0");
        assert_eq!(manager.list_plugins().len(), 1);

        manager
            .update_granted_permissions("builtin.demo", &[Permission::NetworkHttp])
            .unwrap();
        let manifest_v2 = manifest_v1.replace("\"1.0.0\"", "\"1.0.1\"");
        let entry_v2 = "export default { activate() { globalThis.ready = true; } };";
        let upgraded = manager
            .ensure_builtin_package(&manifest_v2, "main.mjs", entry_v2)
            .unwrap();
        assert_eq!(upgraded.version, "1.0.1");
        assert_eq!(upgraded.granted_permissions, vec![Permission::NetworkHttp]);
        assert!(
            fs::read_to_string(root.join("plugins/builtin.demo/main.mjs"))
                .unwrap()
                .contains("ready")
        );
        let _ = fs::remove_dir_all(root);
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
        fs::write(
            root.join("data/plugin-data/com.example.gone/storage.json"),
            "{}",
        )
        .unwrap();

        manager.uninstall_plugin("com.example.gone", false).unwrap();
        assert!(!root.join("plugins/com.example.gone").exists());
        assert!(
            root.join("data/plugin-data/com.example.gone/storage.json")
                .exists()
        );

        let pkg2 = sample_pkg(&root, "com.example.gone2");
        manager.install_from_dir(&pkg2).unwrap();
        fs::create_dir_all(root.join("data/plugin-data/com.example.gone2")).unwrap();
        manager.uninstall_plugin("com.example.gone2", true).unwrap();
        assert!(!root.join("data/plugin-data/com.example.gone2").exists());
        let _ = fs::remove_dir_all(root);
    }

    fn stored_zip(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut out = Vec::new();
        let mut central = Vec::new();
        for (name, content) in entries {
            let offset = out.len() as u32;
            let n = name.as_bytes();
            out.extend_from_slice(&0x0403_4b50u32.to_le_bytes());
            out.extend_from_slice(&20u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&(content.len() as u32).to_le_bytes());
            out.extend_from_slice(&(content.len() as u32).to_le_bytes());
            out.extend_from_slice(&(n.len() as u16).to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(n);
            out.extend_from_slice(content);
            central.extend_from_slice(&0x0201_4b50u32.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&(content.len() as u32).to_le_bytes());
            central.extend_from_slice(&(content.len() as u32).to_le_bytes());
            central.extend_from_slice(&(n.len() as u16).to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&offset.to_le_bytes());
            central.extend_from_slice(n);
        }
        let cd_offset = out.len() as u32;
        let cd_size = central.len() as u32;
        out.extend_from_slice(&central);
        out.extend_from_slice(&0x0605_4b50u32.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
        out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
        out.extend_from_slice(&cd_size.to_le_bytes());
        out.extend_from_slice(&cd_offset.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out
    }

    #[test]
    fn install_from_zip_extracts_wrapped_package_and_cleans_staging() {
        let root = temp_root("zip");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let manifest = br#"{"manifestVersion":1,"id":"com.example.zip","name":"Zip Source","version":"1.0.0","apiVersion":"1","runtime":"quickjs","entry":"main.mjs","permissions":["audio.music"]}"#;
        let zip = stored_zip(&[
            ("pkg/manifest.json", manifest),
            ("pkg/main.mjs", b"export default {};"),
        ]);
        let zip_path = root.join("demo.myplugin");
        fs::write(&zip_path, zip).unwrap();
        let summary = manager.install_from_zip(&zip_path).unwrap();
        assert_eq!(summary.id, "com.example.zip");
        assert!(!summary.enabled);
        assert!(root.join("plugins/com.example.zip/main.mjs").is_file());
        let staging = root.join("data/zip-staging");
        assert!(!staging.exists() || fs::read_dir(&staging).unwrap().next().is_none());
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn install_lx_script_wraps_manifest_and_is_idempotent() {
        let root = temp_root("lx-wrap");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let script = root.join("demo-lx.js");
        fs::write(
            &script,
            "/**\n * @name 测试洛雪源\n * @version 1.2.3\n * @author tester\n */\n(function(){})();\n",
        )
        .unwrap();
        let summary = manager.install_lx_script(&script).unwrap();
        assert!(summary.id.starts_with("lx."));
        assert_eq!(summary.name, "测试洛雪源");
        assert_eq!(summary.version, "1.2.3");
        assert!(!summary.enabled);
        let manifest =
            fs::read_to_string(root.join("plugins").join(&summary.id).join("manifest.json"))
                .unwrap();
        assert!(manifest.contains("\"lx\": true"));
        let again = manager.install_lx_script(&script).unwrap_err();
        assert!(matches!(again, ManagerError::AlreadyExists(_)));
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn ensure_lx_script_bytes_is_idempotent_for_builtin_script() {
        let root = temp_root("lx-builtin");
        let manager = PluginManager::new(ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        ))
        .unwrap();
        let script = "/**\n * @name 内置源\n * @version 1.0.0\n */\n(function(){})();\n";
        let bytes = script.as_bytes();
        let first = manager.ensure_lx_script_bytes(bytes, "builtin").unwrap();
        assert!(first.id.starts_with("lx."));
        let second = manager.ensure_lx_script_bytes(bytes, "builtin").unwrap();
        assert_eq!(first.id, second.id);
        assert_eq!(manager.list_plugins().len(), 1);
        assert_eq!(manager.purge_legacy_lx_plugins(), 1);
        assert!(manager.list_plugins().is_empty());
        assert_eq!(manager.purge_legacy_lx_plugins(), 0);
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn legacy_audio_json_is_migrated_once_with_journal() {
        let root = temp_root("legacy");
        let legacy_dir = root.join("audio-plugins");
        fs::create_dir_all(&legacy_dir).unwrap();
        fs::write(
            legacy_dir.join("demo.json"),
            r#"{
              "id":"com.example.legacy",
              "name":"旧音源",
              "version":"1.2.0",
              "capabilities":["network.fetch","audio.music"],
              "audioSource":{"media":"music","search":{"url":"https://example.com/search?q={query}","items":"items","map":{"id":"id","title":"title"}}}
            }"#,
        )
        .unwrap();
        let mut config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        );
        config.legacy_audio_dir = Some(legacy_dir.clone());
        let manager = PluginManager::new(config).unwrap();
        let summary = manager.summary("com.example.legacy").unwrap();
        assert_eq!(summary.runtime, RuntimeKind::Declarative);
        assert!(summary.enabled);
        assert!(summary.permissions.contains(&Permission::NetworkHttp));
        assert!(summary.permissions.contains(&Permission::AudioMusic));
        assert_eq!(summary.granted_permissions, summary.permissions);
        assert!(
            root.join("plugins/com.example.legacy/manifest.json")
                .is_file()
        );
        let journal: Value = serde_json::from_str(
            &fs::read_to_string(root.join("data/legacy-migration.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(journal.as_array().unwrap().len(), 1);
        assert_eq!(journal[0]["id"], "com.example.legacy");
        assert!(legacy_dir.join("demo.json").is_file());

        // 再次创建管理器不得重复迁移或重复追加日志。
        drop(manager);
        let mut config2 = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        );
        config2.legacy_audio_dir = Some(legacy_dir);
        let manager2 = PluginManager::new(config2).unwrap();
        assert_eq!(manager2.list_plugins().len(), 1);
        let journal2: Value = serde_json::from_str(
            &fs::read_to_string(root.join("data/legacy-migration.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(journal2.as_array().unwrap().len(), 1);
        let _ = fs::remove_dir_all(root);
    }
    #[test]
    fn trust_policy_persists_and_rejects_invalid_keys() {
        let root = temp_root("trust");
        let config = ManagerConfig::new(
            root.join("plugins"),
            root.join("data"),
            root.join("no-host.exe"),
        );
        let manager = PluginManager::new(config.clone()).unwrap();
        assert!(manager.add_trusted_public_key("not-a-key").is_err());
        let key = "AB".repeat(32);
        let saved = manager.add_trusted_public_key(&key).unwrap();
        assert_eq!(saved, "ab".repeat(32));
        manager.set_require_signature(true).unwrap();
        let (keys, require) = manager.trust_policy();
        assert!(require);
        assert_eq!(keys, vec![saved.clone()]);
        drop(manager);
        let reopened = PluginManager::new(config).unwrap();
        let (keys, require) = reopened.trust_policy();
        assert!(require);
        assert_eq!(keys, vec![saved.clone()]);
        reopened.remove_trusted_public_key(&saved).unwrap();
        assert!(reopened.trust_policy().0.is_empty());
        let _ = fs::remove_dir_all(root);
    }
}
