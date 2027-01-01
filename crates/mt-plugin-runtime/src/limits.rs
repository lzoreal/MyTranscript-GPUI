//! 单插件运行时的资源限制。
//!
//! 这些值在创建 [`crate::PluginRuntime`] 时应用到 QuickJS 引擎；调用方的
//! 宿主能力（HTTP 超时、响应体上限等）由主程序能力代理另行约束。

use std::time::Duration;

/// 单个插件 QuickJS Runtime 的资源限制。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RuntimeLimits {
    /// JS 堆内存上限（字节）。默认 64 MiB。
    pub memory_limit_bytes: usize,
    /// JS 调用栈上限（字节）。默认 1 MiB。
    pub stack_size_bytes: usize,
    /// 单次 JS 执行（加载 / 激活 / 调用）的墙钟超时。默认 10 秒。
    pub invocation_timeout: Duration,
}

impl Default for RuntimeLimits {
    fn default() -> Self {
        Self {
            memory_limit_bytes: 64 * 1024 * 1024,
            stack_size_bytes: 1024 * 1024,
            invocation_timeout: Duration::from_secs(10),
        }
    }
}

impl RuntimeLimits {
    /// 校验限制值是否处于可用范围。
    pub fn validate(&self) -> Result<(), String> {
        if self.memory_limit_bytes < 1024 * 1024 {
            return Err("memory_limit_bytes must be at least 1 MiB".to_string());
        }
        if self.stack_size_bytes < 64 * 1024 {
            return Err("stack_size_bytes must be at least 64 KiB".to_string());
        }
        if self.invocation_timeout.is_zero() {
            return Err("invocation_timeout must be greater than zero".to_string());
        }
        Ok(())
    }
}
