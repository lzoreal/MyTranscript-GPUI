//! 起后台线程的唯一入口：**必须带名字**。
//!
//! 为什么值得单独一层：匿名线程 panic 时 stderr 只有 `thread '<unnamed>' panicked`，
//! 日志里分不清是抽帧线程还是转写线程炸的；`Builder::new().name(..)` 让 panic 消息、
//! 以及 `std::thread` 的调试输出都直接带名字。`spawn` 失败（系统线程耗尽，极少见）
//! 也不再静默丢一个 `JoinHandle`，而是打一条 warn。
//!
//! 用法：`crate::task::spawn("art-decode", move || { ... });`
//!
//! 约定：名字用 `域-动作` 的 kebab 形式（`audio-run`、`feed-search`），同一域多个
//! 线程就再加限定词。别用 `worker1` 这种——它在日志里等于没名字。

use std::thread;

/// 起一个具名线程；`f` 立即在后台执行。
///
/// 返回是否创建成功：线程资源耗尽等极少数情况会返回 `false`。凡是先把 UI 标成
/// `busy` / `loading` 再起线程的调用方，必须检查返回值并回滚在飞标记，否则按钮会
/// 永久卡在转圈状态。
pub fn spawn<F>(name: &str, f: F) -> bool
where
    F: FnOnce() + Send + 'static,
{
    match thread::Builder::new().name(name.to_string()).spawn(f) {
        Ok(_) => true,
        Err(e) => {
            crate::log_warn!("task", "起线程 {name} 失败（{e}），该任务本帧不会跑");
            false
        }
    }
}

#[cfg(test)]
mod tests {
    /// 这条测试守的就是本模块的唯一承诺：线程**带着名字**跑起来。
    /// 名字丢了以后排查 panic 就又要靠猜，所以用 `thread::current().name()` 直接验。
    #[test]
    fn spawned_thread_carries_its_name() {
        let (tx, rx) = std::sync::mpsc::channel();
        assert!(crate::task::spawn("unit-test-thread", move || {
            let _ = tx.send(std::thread::current().name().map(str::to_string));
        }));
        let got = rx
            .recv_timeout(std::time::Duration::from_secs(5))
            .expect("线程没在 5s 内跑到");
        assert_eq!(got.as_deref(), Some("unit-test-thread"));
    }
}
