//! 插件运行时错误。

use std::fmt;
use std::time::Duration;

use mt_plugin_protocol::RpcError;

/// 插件运行时对外暴露的错误类型。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RuntimeError {
    /// 限制配置不合法。
    InvalidLimits(String),
    /// QuickJS 引擎初始化失败。
    EngineInit(String),
    /// 插件已经加载，当前运行时实例不支持重复加载。
    AlreadyLoaded,
    /// 插件尚未加载。
    NotLoaded,
    /// 插件加载失败（语法错误、缺少默认导出、激活失败等）。
    Load(String),
    /// 插件调用返回错误。
    Plugin { method: String, message: String },
    /// 单次调用超过了配置的墙钟超时。
    Timeout { method: String, timeout: Duration },
    /// 宿主能力调用返回了错误。
    Host(RpcError),
    /// JS 返回值无法解析为 JSON。
    InvalidResult(String),
}

impl fmt::Display for RuntimeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidLimits(message) => write!(f, "invalid runtime limits: {message}"),
            Self::EngineInit(message) => {
                write!(f, "failed to initialize QuickJS runtime: {message}")
            }
            Self::AlreadyLoaded => write!(f, "plugin is already loaded"),
            Self::NotLoaded => write!(f, "plugin is not loaded"),
            Self::Load(message) => write!(f, "plugin load failed: {message}"),
            Self::Plugin { method, message } => {
                write!(f, "plugin call `{method}` failed: {message}")
            }
            Self::Timeout { method, timeout } => write!(
                f,
                "plugin call `{method}` timed out after {} ms",
                timeout.as_millis()
            ),
            Self::Host(error) => write!(f, "host call failed [{}]: {}", error.code, error.message),
            Self::InvalidResult(message) => write!(f, "invalid plugin result: {message}"),
        }
    }
}

impl std::error::Error for RuntimeError {}
