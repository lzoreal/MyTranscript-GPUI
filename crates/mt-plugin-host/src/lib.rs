//! 插件宿主进程库。
//!
//! - [`session::HostSession`]：与传输无关的会话层，管理多个插件 worker。
//! - [`process::ProcessHostCaller`]：stdio 宿主进程使用的宿主调用回传实现。
//! - [`HostCaller`]：worker 向主程序发起 `host_call` 的抽象，测试可注入假实现。

pub mod process;
pub mod session;

pub use process::{PendingHostCalls, ProcessHostCaller};
pub use session::{HostCaller, HostSession};
