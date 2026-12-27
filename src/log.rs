//! 日志门面：统一出口、统一格式，按 `MYT_LOG` 过滤级别。
//!
//! 为什么不直接上 `tracing`：桌面端只跑单进程、无 span 需求，先给稳定门面，
//! 以后想换 `tracing` 只改这一个文件。调用方一律走宏：
//!
//! ```ignore
//! log::info!("feed", "拉取榜单 {} 条", n);
//! log::warn!("save", "写档失败：{}", err);
//! ```

use std::fmt::Display;
use std::sync::atomic::{AtomicU8, Ordering};

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug)]
pub enum Level {
    Error = 1,
    Warn = 2,
    Info = 3,
    Debug = 4,
}

impl Level {
    fn tag(self) -> &'static str {
        match self {
            Self::Error => "ERROR",
            Self::Warn => "WARN ",
            Self::Info => "INFO ",
            Self::Debug => "DEBUG",
        }
    }
}

static LEVEL: AtomicU8 = AtomicU8::new(Level::Info as u8);

/// 读 `MYT_LOG=error|warn|info|debug`，启动时调一次；测试里也可直接调。
pub fn init_from_env() {
    let level = match crate::probe::var("MYT_LOG").as_deref() {
        Some("error") => Level::Error,
        Some("warn") => Level::Warn,
        Some("debug") => Level::Debug,
        _ => Level::Info,
    };
    LEVEL.store(level as u8, Ordering::Relaxed);
}

pub fn set_level(level: Level) {
    LEVEL.store(level as u8, Ordering::Relaxed);
}

pub fn level() -> Level {
    match LEVEL.load(Ordering::Relaxed) {
        1 => Level::Error,
        2 => Level::Warn,
        4 => Level::Debug,
        _ => Level::Info,
    }
}

pub fn enabled(level: Level) -> bool {
    level <= self::level()
}

/// 启动分段计时（`MYT_BOOTLOG=1`）：进程入口记一次起点，之后各里程碑打一行
/// `[BOOT] <mark> <自进程入口起的毫秒>` 到 stderr，供性能实测脚本同口径对比。
/// 未开开关时只做一次原子读，不进任何渲染/热路径。
static BOOT_T0: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();
static BOOT_ON: std::sync::OnceLock<bool> = std::sync::OnceLock::new();

pub fn boot_start() {
    let _ = BOOT_T0.set(std::time::Instant::now());
}

pub fn boot_on() -> bool {
    *BOOT_ON.get_or_init(|| crate::probe::on("MYT_BOOTLOG"))
}

pub fn boot(mark: &str) {
    if boot_on()
        && let Some(t) = BOOT_T0.get()
    {
        eprintln!(
            "[BOOT] {mark} {:.2} ws={}MB",
            t.elapsed().as_secs_f64() * 1000.0,
            boot_ws_mb()
        );
    }
}

/// 当前进程工作集（MB），仅启动分段计时用（`MYT_BOOTLOG`）。
fn boot_ws_mb() -> u64 {
    #[cfg(windows)]
    {
        #[repr(C)]
        struct Pmc {
            cb: u32,
            page_faults: u32,
            peak_ws: usize,
            ws: usize,
            quota_peak_paged: usize,
            quota_paged: usize,
            quota_peak_np: usize,
            quota_np: usize,
            pagefile: usize,
            peak_pagefile: usize,
            private: usize,
        }
        unsafe extern "system" {
            fn GetCurrentProcess() -> *mut core::ffi::c_void;
            fn K32GetProcessMemoryInfo(h: *mut core::ffi::c_void, c: *mut Pmc, cb: u32) -> i32;
        }
        let mut c = Pmc {
            cb: std::mem::size_of::<Pmc>() as u32,
            page_faults: 0,
            peak_ws: 0,
            ws: 0,
            quota_peak_paged: 0,
            quota_paged: 0,
            quota_peak_np: 0,
            quota_np: 0,
            pagefile: 0,
            peak_pagefile: 0,
            private: 0,
        };
        unsafe {
            // SAFETY: 句柄来自 GetCurrentProcess，结构体已按 Windows PMC 布局初始化。
            if K32GetProcessMemoryInfo(GetCurrentProcess(), &mut c, c.cb) != 0 {
                return (c.ws / (1024 * 1024)) as u64;
            }
        }
        0
    }
    #[cfg(not(windows))]
    {
        0
    }
}

/// 门面唯一出口：`[级别] 目标: 消息`（时间戳交给进程外采集，免得每行都带）。
pub fn emit(level: Level, target: &str, msg: impl Display) {
    if enabled(level) {
        eprintln!("[{}] {target}: {msg}", level.tag());
    }
}

#[macro_export]
macro_rules! log_error {
    ($target:expr, $($arg:tt)*) => {
        $crate::log::emit($crate::log::Level::Error, $target, format_args!($($arg)*))
    };
}

#[macro_export]
macro_rules! log_warn {
    ($target:expr, $($arg:tt)*) => {
        $crate::log::emit($crate::log::Level::Warn, $target, format_args!($($arg)*))
    };
}

#[macro_export]
macro_rules! log_info {
    ($target:expr, $($arg:tt)*) => {
        $crate::log::emit($crate::log::Level::Info, $target, format_args!($($arg)*))
    };
}

#[macro_export]
macro_rules! log_debug {
    ($target:expr, $($arg:tt)*) => {
        $crate::log::emit($crate::log::Level::Debug, $target, format_args!($($arg)*))
    };
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn level_filter_respects_env_semantics() {
        set_level(Level::Warn);
        assert!(enabled(Level::Error));
        assert!(enabled(Level::Warn));
        assert!(!enabled(Level::Info));
        set_level(Level::Debug);
        assert!(enabled(Level::Debug));
        set_level(Level::Info);
    }
}
