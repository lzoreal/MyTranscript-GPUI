//! MyTranscript 原生插件协议（纯逻辑、无 IO）。
//!
//! 该 crate 只定义清单、权限、RPC 消息和 UI 组件树，不读取文件、不访问网络。
//! Windows 桌面、Android JNI 与主程序能力代理共享这里的类型和校验规则。

pub mod frame;
pub mod manifest;
pub mod permission;
pub mod rpc;
pub mod ui;

pub use frame::{MAX_FRAME_BYTES, read_frame, write_frame};
pub use manifest::{
    ApiCompatibility, CURRENT_HOST_API_MAJOR, Compatibility, MAX_MANIFEST_BYTES, PluginManifest,
    PluginTrigger, RuntimeKind, TriggerKind, api_compatibility, migrate_legacy_manifest,
    parse_manifest,
};
pub use permission::{Permission, all_permissions, high_risk_permissions};
pub use rpc::{
    HOST_CALL_CREDENTIALS_DELETE, HOST_CALL_CREDENTIALS_GET, HOST_CALL_CREDENTIALS_SET,
    HOST_CALL_EVENTS_SUBSCRIBE, HOST_CALL_HTTP_REQUEST, HOST_CALL_STORAGE_GET,
    HOST_CALL_STORAGE_REMOVE, HOST_CALL_STORAGE_SET, RpcError, RpcMessage, error_codes,
    host_methods, plugin_methods,
};
pub use ui::{
    HOST_SLOTS, MAX_UI_DEPTH, MAX_UI_NODES, MAX_UI_STRING_CHARS, PluginUiSpec, UiComponent, UiNode,
    UiTreeStats, is_known_slot, valid_overlay_name, validate_ui_tree,
};
