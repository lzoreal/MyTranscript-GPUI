//! 原生 QuickJS 插件运行时（nshm 入口）。
//!
//! 桌面端（Windows / macOS / Linux）、Android、iOS 与 Web（wasm32）编入真实的 QuickJS 引擎（`rquickjs`），
//! 每个已激活插件持有独立的 `Runtime` / `Context`；其余未编入引擎的平台走明确降级实现，
//! 所有调用返回「原生 QuickJS 运行时不可用」，TS 侧据此回退到「需 QuickJS 运行时」状态。

use nsh_core::prelude::*;

#[cfg(any(
    target_os = "windows",
    target_os = "macos",
    target_os = "linux",
    target_os = "android",
    target_os = "ios",
    all(target_arch = "wasm32", target_os = "unknown")
))]
#[path = "quickjs_engine.rs"]
mod engine;

#[cfg(not(any(
    target_os = "windows",
    target_os = "macos",
    target_os = "linux",
    target_os = "android",
    target_os = "ios",
    all(target_arch = "wasm32", target_os = "unknown")
)))]
#[path = "quickjs_stub.rs"]
mod engine;

/// 原生 QuickJS 插件运行时。
#[module]
pub struct QuickJs;

#[module]
impl QuickJs {
    /// 当前平台是否编入原生 QuickJS 引擎（未编入引擎的目标返回 false）。
    pub fn available() -> bool {
        engine::available()
    }

    /// 启动一个插件的 QuickJS 实例并执行入口脚本。
    ///
    /// `config_json` 字段：`pluginId`、`entry`、`source`、可选 `files`（相对路径 -> 文本源码）、
    /// `provides`（清单声明的提供者角色）、`permissions`（清单声明权限）、`granted`（已授予权限）、
    /// `timeoutMs`、`memoryLimitBytes`、`stackSizeBytes`。
    /// 返回注册报告 JSON：`{ "ok": true, "registrations": { "providers": [...], "sources": [...] } }`。
    pub fn activate(config_json: String) -> Result<String, String> {
        engine::activate(&config_json)
    }

    /// 销毁插件的 QuickJS 实例；未激活时返回 false。
    pub fn deactivate(plugin_id: String) -> bool {
        engine::deactivate(&plugin_id)
    }

    /// 调用已注册的方法（`<role>.<method>` 或 `sources.<method>`），`params_json` 为入参对象 JSON，
    /// 返回结果 JSON 文本。
    pub fn invoke(plugin_id: String, method: String, params_json: String) -> Result<String, String> {
        engine::invoke(&plugin_id, &method, &params_json)
    }

    /// 同步插件当前已授予的权限集合（脚本内 `mytranscript.authorize(...)` 据此判定）。
    pub fn update_grants(plugin_id: String, grants_json: String) -> bool {
        engine::update_grants(&plugin_id, &grants_json)
    }

    /// 插件是否持有活跃的 QuickJS 实例。
    pub fn is_active(plugin_id: String) -> bool {
        engine::is_active(&plugin_id)
    }
}
