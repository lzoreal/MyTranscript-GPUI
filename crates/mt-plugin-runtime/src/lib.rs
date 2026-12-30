//! MyTranscript 插件运行时：用共享 Rust crate 封装 QuickJS。
//!
//! 运行时只负责脚本执行和宿主调用桥，不直接读写数据库、文件系统或系统凭据；
//! 所有宿主能力都通过 [`HostBridge`] 交给主程序能力代理。

pub mod error;
pub mod host;
pub mod limits;
pub mod runtime;

pub use error::RuntimeError;
pub use host::{HostBridge, HostCallContext};
pub use limits::RuntimeLimits;
pub use runtime::{PluginRuntime, wrap_lx_entry_source, wrap_musicfree_entry_source};
