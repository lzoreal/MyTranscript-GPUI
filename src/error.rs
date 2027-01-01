//! 统一错误类型：跨模块的 `Result` 都走这里，别再各自 `Result<_, String>`。
//!
//! 只做「分类 + 携带上下文」，不吞细节：`Display` 里带上来源与一句话说明，
//! 需要向上层展示时直接 `to_string()`，需要记日志时用 `log::error!`。

use std::fmt;

#[derive(Debug)]
pub enum AppError {
    /// 本地文件/存档读写。
    Io(std::io::Error),
    /// 网络请求（RSS、目录检索、榜单）。
    Net(String),
    /// 解析（RSS/Atom/JSON/文字稿）。
    Parse(String),
    /// 音频与音频图。
    Audio(String),
    /// 模型/翻译/ASR。
    Ai(String),
    /// 找不到（节目、单集、文件）。
    NotFound(String),
    /// 其它需要带上下文的情况。
    Other(String),
}

pub type AppResult<T> = Result<T, AppError>;

impl AppError {
    pub fn net(msg: impl Into<String>) -> Self {
        Self::Net(msg.into())
    }
    pub fn parse(msg: impl Into<String>) -> Self {
        Self::Parse(msg.into())
    }
    pub fn audio(msg: impl Into<String>) -> Self {
        Self::Audio(msg.into())
    }
    pub fn ai(msg: impl Into<String>) -> Self {
        Self::Ai(msg.into())
    }
    pub fn other(msg: impl Into<String>) -> Self {
        Self::Other(msg.into())
    }

    /// 给人看的正文：不带 `ai:` / `net:` 这类分类前缀，界面提示优先用它。
    pub fn message(&self) -> &str {
        match self {
            Self::Io(_) => "读写本地文件失败",
            Self::Net(m)
            | Self::Parse(m)
            | Self::Audio(m)
            | Self::Ai(m)
            | Self::NotFound(m)
            | Self::Other(m) => m,
        }
    }

    /// 稳定分类名：日志与门禁里用它做聚合，别依赖 `Display` 文案。
    pub fn kind(&self) -> &'static str {
        match self {
            Self::Io(_) => "io",
            Self::Net(_) => "net",
            Self::Parse(_) => "parse",
            Self::Audio(_) => "audio",
            Self::Ai(_) => "ai",
            Self::NotFound(_) => "not-found",
            Self::Other(_) => "other",
        }
    }
}

impl fmt::Display for AppError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Io(e) => write!(f, "io: {e}"),
            Self::Net(m) => write!(f, "net: {m}"),
            Self::Parse(m) => write!(f, "parse: {m}"),
            Self::Audio(m) => write!(f, "audio: {m}"),
            Self::Ai(m) => write!(f, "ai: {m}"),
            Self::NotFound(m) => write!(f, "not-found: {m}"),
            Self::Other(m) => write!(f, "other: {m}"),
        }
    }
}

impl std::error::Error for AppError {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Self::Io(e) => Some(e),
            _ => None,
        }
    }
}

impl From<std::io::Error> for AppError {
    fn from(e: std::io::Error) -> Self {
        Self::Io(e)
    }
}

impl From<String> for AppError {
    fn from(msg: String) -> Self {
        Self::Other(msg)
    }
}

impl From<&str> for AppError {
    fn from(msg: &str) -> Self {
        Self::Other(msg.to_string())
    }
}

impl From<serde_json::Error> for AppError {
    fn from(e: serde_json::Error) -> Self {
        Self::Parse(e.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn kind_is_stable_and_display_keeps_context() {
        let e = AppError::net("feed 404");
        assert_eq!(e.kind(), "net");
        assert_eq!(e.to_string(), "net: feed 404");
    }

    #[test]
    fn io_error_keeps_source() {
        let e: AppError = std::io::Error::new(std::io::ErrorKind::NotFound, "state.json").into();
        assert_eq!(e.kind(), "io");
        assert!(std::error::Error::source(&e).is_some());
    }
}
