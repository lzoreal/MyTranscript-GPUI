//! 运行时到主程序能力代理的宿主桥。
//!
//! 运行时本身不访问网络、磁盘、数据库或系统凭据；插件脚本发起的每个宿主能力
//! 请求都会带着 [`HostCallContext`] 交给 [`HostBridge`]，由主程序侧完成权限检查、
//! 路径限制、隔离和审计。

use serde_json::Value;

use mt_plugin_protocol::RpcError;

/// 一次宿主调用所属的插件上下文。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostCallContext {
    /// 已通过清单校验的插件 ID。
    pub plugin_id: String,
}

impl HostCallContext {
    pub fn new(plugin_id: impl Into<String>) -> Self {
        Self {
            plugin_id: plugin_id.into(),
        }
    }
}

/// 主程序能力代理实现的最小接口。
///
/// `method` 使用 `mt_plugin_protocol::host_methods` 中的点分方法名；
/// 参数和返回值均为 JSON，便于 Windows 子进程与 Android JNI 共用同一套语义。
pub trait HostBridge {
    /// 处理一次宿主能力调用。
    ///
    /// 权限不足、请求非法或上游失败都应返回 [`RpcError`]，运行时会把它转换成
    /// JS 异常，让插件可以捕获或让调用失败。
    fn call_host(
        &self,
        context: &HostCallContext,
        method: &str,
        params: Value,
    ) -> Result<Value, RpcError>;
}
