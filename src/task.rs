//! 后台任务入口：**必须带名字**。
//!
//! 为什么值得单独一层：匿名线程 panic 时 stderr 只有 `thread '<unnamed>' panicked`，
//! 日志里分不清是抽帧线程还是转写线程炸的；`Builder::new().name(..)` 让 panic 消息、
//! 以及 `std::thread` 的调试输出都直接带名字。`spawn` 失败（系统线程耗尽，极少见）
//! 也不再静默丢一个 `JoinHandle`，而是打一条 warn。
//!
//! 两种用法，按任务寿命选：
//! - **一次性短任务**（拉一张图、解析一份 JSON、读一次缓存）→ [`pool`] / [`net_pool`]
//!   的固定工作线程池。以前「一次任务一个线程」让电台页一帧起 370 条线程（每条默认
//!   1MB 栈 + 内核对象），页面内存和调度开销都被顶爆。
//! - **常驻循环/会话线程**（音频解码、热键、SMTC、壁纸同步）→ [`spawn`]，一条线程
//!   管到业务结束。
//!
//! 两个池按阻塞特征分开，避免互相饿死：
//! - `pool()`：本地快任务（解码封面、读缓存、解析），毫秒级，2–6 条线程。
//! - `net_pool()`：会等网络的阻塞任务（超时可达 25s），4 条线程。慢图床卡住时
//!   只占网络池，不会把本地解码拖慢。
//!
//! 用法：`crate::task::pool().submit(move || { ... });`
//!
//! 约定：线程名字用 `域-动作` 的 kebab 形式（`audio-run`、`feed-search`），同一域多个
//! 线程就再加限定词。别用 `worker1` 这种——它在日志里等于没名字。

use std::collections::VecDeque;
use std::sync::{Arc, Condvar, Mutex, OnceLock};
use std::thread;

/// 起一个具名常驻线程；`f` 立即在后台执行。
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

type Job = Box<dyn FnOnce() + Send + 'static>;

struct PoolShared {
    queue: Mutex<VecDeque<Job>>,
    cv: Condvar,
}

/// 固定大小的后台工作线程池：线程只起一次，任务排队执行。
pub struct Pool {
    shared: Arc<PoolShared>,
    #[cfg_attr(not(test), allow(dead_code))]
    workers: usize,
}

impl Pool {
    fn start(name: &str, workers: usize) -> Self {
        let workers = workers.max(1);
        let shared = Arc::new(PoolShared {
            queue: Mutex::new(VecDeque::new()),
            cv: Condvar::new(),
        });
        for i in 0..workers {
            let shared = shared.clone();
            let _ = thread::Builder::new()
                .name(format!("{name}-{i}"))
                .spawn(move || worker_loop(shared));
        }
        Self { shared, workers }
    }

    /// 把任务丢进队列；线程池已初始化完成，恒返回 `true`（保留返回值是为了和 `spawn` 同形）。
    pub fn submit<F>(&self, f: F) -> bool
    where
        F: FnOnce() + Send + 'static,
    {
        match self.shared.queue.lock() {
            Ok(mut q) => {
                q.push_back(Box::new(f));
                self.shared.cv.notify_one();
                true
            }
            Err(_) => false,
        }
    }

    #[cfg(test)]
    fn workers(&self) -> usize {
        self.workers
    }
}

fn worker_loop(shared: Arc<PoolShared>) {
    loop {
        let job = {
            let mut q = match shared.queue.lock() {
                Ok(g) => g,
                Err(p) => p.into_inner(),
            };
            loop {
                if let Some(j) = q.pop_front() {
                    break j;
                }
                q = match shared.cv.wait(q) {
                    Ok(g) => g,
                    Err(p) => p.into_inner(),
                };
            }
        };
        // 一条任务 panic 不能带走工作线程（否则池会越用越少，最后整个卡死）。
        if std::panic::catch_unwind(std::panic::AssertUnwindSafe(job)).is_err() {
            crate::log_warn!("task", "后台池任务 panic，已隔离，工作线程继续");
        }
    }
}

/// 本地快任务池（毫秒级：解码、读盘、解析）。首用时才起线程。
pub fn pool() -> &'static Pool {
    static POOL: OnceLock<Pool> = OnceLock::new();
    POOL.get_or_init(|| {
        let n = thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(4)
            .clamp(2, 6);
        Pool::start("myt-pool", n)
    })
}

/// 网络阻塞任务池（可能有 25s 级超时）。与本地池隔离，慢请求不占本地线程。
pub fn net_pool() -> &'static Pool {
    static POOL: OnceLock<Pool> = OnceLock::new();
    POOL.get_or_init(|| Pool::start("myt-net", 4))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::time::Duration;

    /// 这条测试守的就是本模块的唯一承诺：线程**带着名字**跑起来。
    /// 名字丢了以后排查 panic 就又要靠猜，所以用 `thread::current().name()` 直接验。
    #[test]
    fn spawned_thread_carries_its_name() {
        let (tx, rx) = std::sync::mpsc::channel();
        assert!(crate::task::spawn("unit-test-thread", move || {
            let _ = tx.send(std::thread::current().name().map(str::to_string));
        }));
        let got = rx
            .recv_timeout(Duration::from_secs(5))
            .expect("线程没在 5s 内跑到");
        assert_eq!(got.as_deref(), Some("unit-test-thread"));
    }

    /// 池里同时跑的任务数不超过线程数（有界），且线程名带池前缀。
    #[test]
    fn pool_runs_all_jobs_with_bounded_concurrency_and_named_threads() {
        let pool = Pool::start("unit-pool", 2);
        assert_eq!(pool.workers(), 2);
        let running = Arc::new(AtomicUsize::new(0));
        let peak = Arc::new(AtomicUsize::new(0));
        let done = Arc::new(AtomicUsize::new(0));
        let names_ok = Arc::new(std::sync::atomic::AtomicBool::new(true));
        let total = 12usize;
        for _ in 0..total {
            let running = running.clone();
            let peak = peak.clone();
            let done = done.clone();
            let names_ok = names_ok.clone();
            assert!(pool.submit(move || {
                if !std::thread::current()
                    .name()
                    .is_some_and(|n| n.starts_with("unit-pool-"))
                {
                    names_ok.store(false, Ordering::SeqCst);
                }
                let cur = running.fetch_add(1, Ordering::SeqCst) + 1;
                peak.fetch_max(cur, Ordering::SeqCst);
                thread::sleep(Duration::from_millis(15));
                running.fetch_sub(1, Ordering::SeqCst);
                done.fetch_add(1, Ordering::SeqCst);
            }));
        }
        for _ in 0..200 {
            if done.load(Ordering::SeqCst) == total {
                break;
            }
            thread::sleep(Duration::from_millis(10));
        }
        assert_eq!(done.load(Ordering::SeqCst), total, "所有任务都要被执行");
        assert!(
            peak.load(Ordering::SeqCst) <= 2,
            "并发不能超过线程数，实测峰值 {}",
            peak.load(Ordering::SeqCst)
        );
        assert!(names_ok.load(Ordering::SeqCst));
    }

    /// 一条任务 panic 之后，工作线程还活着且后续任务照常执行。
    #[test]
    fn pool_survives_panicking_job() {
        let pool = Pool::start("unit-pool-panic", 1);
        assert!(pool.submit(|| panic!("boom")));
        let (tx, rx) = std::sync::mpsc::channel();
        assert!(pool.submit(move || {
            let _ = tx.send(42u32);
        }));
        assert_eq!(
            rx.recv_timeout(Duration::from_secs(5))
                .expect("panic 后线程必须还活着"),
            42
        );
    }
}
