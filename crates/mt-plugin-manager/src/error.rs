//! 主程序插件管理错误。

use std::fmt;

use mt_plugin_protocol::RpcError;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ManagerError {
    /// 文件系统或数据读写失败。
    Io(String),
    /// 清单或插件包校验失败。
    Manifest(String),
    /// 插件已安装。
    AlreadyExists(String),
    /// 插件不存在或未安装。
    NotFound(String),
    /// 权限不足或启用时未授予所需权限。
    PermissionDenied(String),
    /// 请求参数或调用时机不合法。
    InvalidRequest(String),
    /// 插件宿主进程无法启动或已经退出。
    HostUnavailable(String),
    /// 插件宿主返回了 RPC 错误。
    Rpc(RpcError),
    /// 插件 UI 组件树校验失败。
    InvalidUi(String),
}

impl ManagerError {
    pub fn code(&self) -> &'static str {
        match self {
            Self::Io(_) => "io_error",
            Self::Manifest(_) => "invalid_manifest",
            Self::AlreadyExists(_) => "already_exists",
            Self::NotFound(_) => "not_found",
            Self::PermissionDenied(_) => "permission_denied",
            Self::InvalidRequest(_) => "invalid_request",
            Self::HostUnavailable(_) => "host_unavailable",
            Self::Rpc(error) => match error.code.as_str() {
                "permission_denied" => "permission_denied",
                "not_found" => "not_found",
                "invalid_request" => "invalid_request",
                "plugin_timeout" => "plugin_timeout",
                "plugin_error" => "plugin_error",
                "invalid_response" => "invalid_response",
                _ => "host_error",
            },
            Self::InvalidUi(_) => "invalid_ui",
        }
    }
}

impl fmt::Display for ManagerError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Io(message)
            | Self::Manifest(message)
            | Self::AlreadyExists(message)
            | Self::NotFound(message)
            | Self::PermissionDenied(message)
            | Self::InvalidRequest(message)
            | Self::HostUnavailable(message)
            | Self::InvalidUi(message) => f.write_str(message),
            Self::Rpc(error) => write!(f, "[{}] {}", error.code, error.message),
        }
    }
}

impl std::error::Error for ManagerError {}

impl From<RpcError> for ManagerError {
    fn from(error: RpcError) -> Self {
        Self::Rpc(error)
    }
}
