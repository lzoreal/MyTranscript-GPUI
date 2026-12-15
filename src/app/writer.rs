//! 单通道写档：`state.json` 与 `study-cache.json` 排**同一个**后台队列。
//!
//! 为什么不是各写各的：
//!
//! - 两套路径各有各的坏法。`state.json` 曾经「上一个还没写完就跳过这一轮」，
//!   5s 一次的写档一旦和长写撞上就静默丢一轮；`study-cache.json` 曾经同步写在主线程，
//!   因为断点每一块都要落一次，异步 + 门闩会把磁盘永远卡在第 1 块（真实踩过）。
//! - 现在换成「一个写线程 + 每类只留最新一份」：入队不阻塞、不丢内容（后来的覆盖先前的，
//!   而先前的本来就已被内存里的新值取代），写永远串行、不会两个文件互相抢 rename。
//! - 需要「写完再走」的场合（关窗）调 [`flush`]：等队列排空再返回，最多等 `timeout`。
//!
//! 队列深度用 `MYT_LOG=debug` 能看到：`store 入队 state（队列 1）` / `store 写档完成 9ms`。

use std::sync::{Condvar, Mutex, OnceLock};
use std::time::{Duration, Instant};

use mt_core::study_store::StudyStore;

use crate::store::Saved;

/// 待写内容：每类只留最新一份（后来的直接覆盖）。
#[derive(Default)]
struct Slots {
    state: Option<Saved>,
    study: Option<StudyStore>,
    /// 写线程正拿着快照在写（此时队列已空，但还没落完）。
    writing: bool,
    /// 连续跳过次数（`MYT_WRITE` 关掉时入队直接 return，用不到；留着给日志定位）。
    dropped: u64,
}

struct Channel {
    slots: Mutex<Slots>,
    cv: Condvar,
}

fn channel() -> &'static Channel {
    static C: OnceLock<Channel> = OnceLock::new();
    C.get_or_init(|| Channel {
        slots: Mutex::new(Slots::default()),
        cv: Condvar::new(),
    })
}

/// 写线程只起一次。起不来（极端受限环境）就降级成「入队处同步写」，
/// 不让用户的改动静默消失。
fn ensure_worker() -> bool {
    static OK: OnceLock<bool> = OnceLock::new();
    *OK.get_or_init(|| {
        std::thread::Builder::new()
            .name("store-writer".into())
            .spawn(run)
            .map(|_| true)
            .unwrap_or_else(|e| {
                crate::log_error!("store", "写档线程起不来（{e}），降级为同步写");
                false
            })
    })
}

fn run() {
    let ch = channel();
    loop {
        let mut g = match ch.slots.lock() {
            Ok(g) => g,
            Err(_) => return, // 锁中毒：内存态已不可信，宁可停手也不写坏档
        };
        while g.state.is_none() && g.study.is_none() {
            g = match ch.cv.wait(g) {
                Ok(g) => g,
                Err(_) => return,
            };
        }
        let state = g.state.take();
        let study = g.study.take();
        g.writing = true;
        drop(g);

        if let Some(v) = state {
            let t0 = Instant::now();
            match crate::store::save(&v) {
                Ok(()) => crate::log_debug!("store", "写档完成 {}ms", t0.elapsed().as_millis()),
                Err(e) => crate::log_error!("store", "写档失败：{e}"),
            }
        }
        if let Some(v) = study {
            let t0 = Instant::now();
            match crate::store::study_save(&v) {
                Ok(()) => crate::log_debug!("store", "缓存落盘 {}ms", t0.elapsed().as_millis()),
                Err(e) => crate::log_error!("store", "缓存写档失败：{e}"),
            }
        }

        if let Ok(mut g) = ch.slots.lock() {
            g.writing = false;
        }
        ch.cv.notify_all();
    }
}

/// 队列里还有多少份没写（`wire` 还没拿走的）。只给单测与调试探针用。
#[cfg(test)]
pub fn pending() -> usize {
    let ch = channel();
    match ch.slots.lock() {
        Ok(g) => usize::from(g.state.is_some()) + usize::from(g.study.is_some()),
        Err(_) => 0,
    }
}

fn enqueue(fill: impl FnOnce(&mut Slots)) {
    if !ensure_worker() {
        // 降级路径：线程起不来，就地写（调用方已经把 `write_allowed` 判过了）
        let mut slots = Slots::default();
        fill(&mut slots);
        if let Some(v) = slots.state
            && let Err(e) = crate::store::save(&v)
        {
            crate::log_error!("store", "写档失败：{e}");
        }
        if let Some(v) = slots.study
            && let Err(e) = crate::store::study_save(&v)
        {
            crate::log_error!("store", "缓存写档失败：{e}");
        }
        return;
    }
    let ch = channel();
    if let Ok(mut g) = ch.slots.lock() {
        fill(&mut g);
        let depth = usize::from(g.state.is_some()) + usize::from(g.study.is_some());
        drop(g);
        crate::log_debug!("store", "入队（队列 {depth}）");
    }
    ch.cv.notify_all();
}

/// 状态存档入队（`state.json`）。
pub fn push_state(v: Saved) {
    enqueue(|s| s.state = Some(v));
}

/// 学习缓存 / 问答线程入队（`study-cache.json`）。
pub fn push_study(v: &StudyStore) {
    let v = v.clone();
    enqueue(|s| s.study = Some(v));
}

/// 等队列排空（关窗前调用）。返回是否在 `timeout` 内写完。
pub fn flush(timeout: Duration) -> bool {
    let ch = channel();
    let deadline = Instant::now() + timeout;
    let mut g = match ch.slots.lock() {
        Ok(g) => g,
        Err(_) => return false,
    };
    loop {
        if g.state.is_none() && g.study.is_none() && !g.writing {
            return true;
        }
        let now = Instant::now();
        if now >= deadline {
            g.dropped += 1;
            crate::log_warn!(
                "store",
                "关窗时仍有 {}/{} 未写完",
                if g.state.is_some() { "state" } else { "-" },
                if g.study.is_some() { "study" } else { "-" }
            );
            return false;
        }
        g = match ch.cv.wait_timeout(g, deadline - now) {
            Ok((g, _)) => g,
            Err(_) => return false,
        };
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 空队列的 flush 必须立刻返回 true（关窗路径不能被无谓地卡住）。
    #[test]
    fn flush_on_idle_queue_is_instant() {
        let t0 = Instant::now();
        assert!(flush(Duration::from_millis(200)));
        assert!(t0.elapsed() < Duration::from_millis(100));
        assert_eq!(pending(), 0);
    }

    /// 两类快照排同一条队列、由同一个写线程落成两个文件。
    ///
    /// 这条用例覆盖的正是重构前的两个毛病：
    /// - `state.json` 侧的「上一轮没写完就跳过」；
    /// - `study-cache.json` 侧必须在主线程同步写才不丢断点。
    #[test]
    fn state_and_study_share_one_queue() {
        let dir = std::env::temp_dir().join(format!("myt-writer-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let old = std::env::var_os("MYT_STATE_DIR");
        // SAFETY: 单测进程里只有这一处读写该变量；测试结束时复原（见下面的 match）。
        unsafe { std::env::set_var("MYT_STATE_DIR", &dir) };

        push_state(Saved::default());
        push_study(&StudyStore::default());
        // 连推三份状态：队列只留最新一份，不会排队写三次
        push_state(Saved::default());
        push_state(Saved::default());

        let ok = flush(Duration::from_secs(5));
        let state_file = dir.join("state.json").exists();
        let study_file = dir.join("study-cache.json").exists();

        // SAFETY: 与上面那次设置成对——同一个测试体里改、同一个测试体里复原。
        // 已知局限：进程环境变量是全局的，和别的并行测试里的读取存在理论竞态，
        // 根治要把路径注入成 `StorePaths`（见 docs/ARCHITECTURE.md §10）。
        unsafe {
            match old {
                Some(v) => std::env::set_var("MYT_STATE_DIR", v),
                None => std::env::remove_var("MYT_STATE_DIR"),
            }
        }
        let _ = std::fs::remove_dir_all(&dir);

        assert!(ok, "队列必须在 5s 内排空");
        assert!(state_file, "state.json 必须由写线程落盘");
        assert!(study_file, "study-cache.json 必须走同一条通道落盘");
    }
}
