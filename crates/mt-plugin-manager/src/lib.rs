//! MyTranscript 主程序侧插件管理能力代理。
//!
//! - [`PluginManager`]：安装 / 启用 / 停用、权限授予与撤销、调用与 UI 校验；
//! - [`PluginHostClient`]：插件宿主子进程与帧协议客户端；
//! - [`HttpPolicy`]：受控 HTTP 的共享策略与目标校验。

pub mod capabilities;
pub mod credentials;
pub mod error;
pub mod host_client;
pub mod http;
pub mod manager;
pub mod registry;
pub mod signature;
pub mod store;
pub mod zip;

pub use capabilities::{CapabilityCommand, SnapshotCapabilityProvider};
pub use credentials::{CredentialProtector, default_protector};
pub use error::ManagerError;
pub use host_client::{EmbeddedHostFactory, HostCallHandler, HostTransport, PluginHostClient};
pub use http::{HttpPolicy, execute_http, is_public_ip, validate_public_https_url};
pub use manager::{
    HostCapabilityProvider, HostLimits, ManagerConfig, OverlayMount, PluginLogEntry, PluginManager,
    PluginSummary, SlotMount, TriggerRun,
};
pub use mt_plugin_protocol::{
    Permission, PluginManifest, RuntimeKind, UiComponent, UiNode, all_permissions,
};
pub use signature::SignatureStatus;
