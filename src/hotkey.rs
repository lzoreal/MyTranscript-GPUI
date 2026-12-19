//! Windows 全局热键（`RegisterHotKey`）：本应用不在前台时也能控播 / 标记此刻。
//!
//! 独立线程 `hotkey-run` 注册 6 个系统级热键，阻塞在 `GetMessageW` 上收 `WM_HOTKEY`，
//! 转成 [`AppEvent::Hotkey`] 推给 UI 通道；分发与开关判断在 `app/global_keys.rs`。
//! 热键被别的程序占用时 `RegisterHotKey` 返回 0 —— 记一条日志并跳过，不影响其余热键。
//!
//! 不用找窗口：`hWnd = null` 时消息投到本线程队列，线程自己的 `GetMessageW` 就能收到。

use std::sync::mpsc::Sender;

use crate::events::AppEvent;

/// 全局热键能触发的动作。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum HotkeyAction {
    TogglePlay,
    SeekBack,
    SeekFwd,
    MarkNow,
    Excerpt,
    ToggleFloat,
}

impl HotkeyAction {
    pub const ALL: [HotkeyAction; 6] = [
        HotkeyAction::TogglePlay,
        HotkeyAction::SeekBack,
        HotkeyAction::SeekFwd,
        HotkeyAction::MarkNow,
        HotkeyAction::Excerpt,
        HotkeyAction::ToggleFloat,
    ];

    /// 热键 id（`RegisterHotKey` 的 `id` 参数 / `WM_HOTKEY.wParam`）→ 动作。
    pub fn from_id(id: i32) -> Option<Self> {
        match id {
            1 => Some(HotkeyAction::TogglePlay),
            2 => Some(HotkeyAction::SeekBack),
            3 => Some(HotkeyAction::SeekFwd),
            4 => Some(HotkeyAction::MarkNow),
            5 => Some(HotkeyAction::Excerpt),
            6 => Some(HotkeyAction::ToggleFloat),
            _ => None,
        }
    }

    /// 验收注入：`MYT_HOTKEY=<名字>` 直接走一次同一分发路径。
    pub fn parse(s: &str) -> Option<Self> {
        match s.trim().to_ascii_lowercase().as_str() {
            "play" | "toggleplay" | "toggle-play" => Some(HotkeyAction::TogglePlay),
            "back" | "seekback" | "seek-back" => Some(HotkeyAction::SeekBack),
            "fwd" | "seekfwd" | "seek-fwd" => Some(HotkeyAction::SeekFwd),
            "mark" | "marknow" | "mark-now" => Some(HotkeyAction::MarkNow),
            "excerpt" => Some(HotkeyAction::Excerpt),
            "float" | "togglefloat" | "toggle-float" => Some(HotkeyAction::ToggleFloat),
            _ => None,
        }
    }
}

/// 全局热键一览（设置页「快捷键」区块用）：`(按键, 说明)`，顺序与 [`HotkeyAction::ALL`] 一致。
pub const GLOBAL_HOTKEYS: [(&str, &str); 6] = [
    ("Ctrl+Alt+Space", "全局：播放 / 暂停"),
    ("Ctrl+Alt+Shift+←", "全局：后退 15 秒"),
    ("Ctrl+Alt+Shift+→", "全局：前进 30 秒"),
    ("Ctrl+Alt+M", "全局：标记此刻（摘录当前句并收进摘录本）"),
    ("Ctrl+Alt+E", "全局：摘录当前句"),
    ("Ctrl+Alt+H", "全局：打开 / 关闭悬浮字幕窗"),
];

#[cfg(windows)]
mod win {
    use super::*;
    use windows_sys::Win32::UI::Input::KeyboardAndMouse::{
        MOD_ALT, MOD_CONTROL, MOD_NOREPEAT, MOD_SHIFT, RegisterHotKey, VK_LEFT, VK_RIGHT, VK_SPACE,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        GetMessageW, KillTimer, MSG, SetTimer, WM_HOTKEY, WM_TIMER,
    };

    /// 线程定时器 id 仅作命名；`SetTimer(hWnd=NULL)` 实际返回系统分配的 id，要用返回值比对。
    const RETRY_TIMER_ID: usize = 0x4D54;
    const RETRY_MS: u32 = 3_000;

    /// `(id, 修饰键, 虚拟键)`。字母键直接用大写 ASCII 码当虚拟键码。
    const BINDS: [(i32, u32, u32); 6] = [
        (1, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, VK_SPACE as u32),
        (
            2,
            MOD_CONTROL | MOD_ALT | MOD_SHIFT | MOD_NOREPEAT,
            VK_LEFT as u32,
        ),
        (
            3,
            MOD_CONTROL | MOD_ALT | MOD_SHIFT | MOD_NOREPEAT,
            VK_RIGHT as u32,
        ),
        (4, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, b'M' as u32),
        (5, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, b'E' as u32),
        (6, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, b'H' as u32),
    ];

    pub fn spawn(tx: Sender<AppEvent>) {
        crate::task::spawn("hotkey-run", move || {
            // 首次注册失败的热键（被别的程序占用）：留下来由线程定时器重试。
            let mut pending: Vec<(i32, u32, u32)> = Vec::new();
            for (id, modifiers, vk) in BINDS {
                // SAFETY: hWnd 传空表示「线程级热键」，消息进本线程队列；BINDS 全是常量。
                let ok = unsafe { RegisterHotKey(std::ptr::null_mut(), id, modifiers, vk) };
                if ok == 0 {
                    let err = std::io::Error::last_os_error().to_string();
                    crate::log_warn!(
                        "hotkey",
                        "注册全局热键失败（id={id}，可能被其他程序占用）：{err}"
                    );
                    pending.push((id, modifiers, vk));
                    let _ = tx.send(AppEvent::HotkeyFail { id, err });
                }
            }
            // hWnd=NULL 时 SetTimer 返回系统分配的定时器 id（可能不等于传入值），
            // 之后 WM_TIMER.wParam / KillTimer 都用这个返回值。
            let retry_tid = if pending.is_empty() {
                0
            } else {
                // SAFETY: hWnd 为空创建线程定时器，WM_TIMER 会投到本线程队列（GetMessageW 收）。
                unsafe { SetTimer(std::ptr::null_mut(), RETRY_TIMER_ID, RETRY_MS, None) }
            };
            if retry_tid == 0 && !pending.is_empty() {
                crate::log_warn!(
                    "hotkey",
                    "热键重试定时器创建失败，被占用的热键需重启应用再试"
                );
            }
            loop {
                let mut msg = MSG {
                    hwnd: std::ptr::null_mut(),
                    message: 0,
                    wParam: 0,
                    lParam: 0,
                    time: 0,
                    pt: windows_sys::Win32::Foundation::POINT { x: 0, y: 0 },
                };
                // SAFETY: msg 是本作用域里的完整 MSG，hWnd 为空表示取本线程队列里任意消息；
                // 返回 0 = WM_QUIT、-1 = 出错，两者都结束循环。
                let rc = unsafe { GetMessageW(&mut msg, std::ptr::null_mut(), 0, 0) };
                if rc <= 0 {
                    break;
                }
                if msg.message == WM_TIMER && retry_tid != 0 && msg.wParam == retry_tid {
                    let mut i = 0;
                    while i < pending.len() {
                        let (id, modifiers, vk) = pending[i];
                        // SAFETY: 与首次注册同一线程/同一组常量，仅重试此前失败的那一项。
                        let ok = unsafe { RegisterHotKey(std::ptr::null_mut(), id, modifiers, vk) };
                        if ok != 0 {
                            pending.remove(i);
                            crate::log_info!("hotkey", "全局热键已重新注册成功（id={id}）");
                            if tx.send(AppEvent::HotkeyOk { id }).is_err() {
                                return;
                            }
                        } else {
                            i += 1;
                        }
                    }
                    if pending.is_empty() {
                        // SAFETY: 本线程创建的定时器，全部恢复后停掉省唤醒。
                        unsafe { KillTimer(std::ptr::null_mut(), retry_tid) };
                    }
                    continue;
                }
                if msg.message == WM_HOTKEY
                    && let Some(action) = HotkeyAction::from_id(msg.wParam as i32)
                {
                    crate::log_debug!("hotkey", "触发 {}", GLOBAL_HOTKEYS[action as usize].0);
                    if tx.send(AppEvent::Hotkey(action)).is_err() {
                        break;
                    }
                }
            }
        });
    }
}

/// 启动全局热键监听线程（非 Windows 平台为空操作）。
pub fn spawn(tx: Sender<AppEvent>) {
    #[cfg(windows)]
    win::spawn(tx);
    #[cfg(not(windows))]
    let _ = tx;
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ids_map_to_actions_one_to_one() {
        let mut seen = Vec::new();
        for id in 1..=6 {
            let a = HotkeyAction::from_id(id).expect("1..=6 都应有对应动作");
            assert_eq!(
                GLOBAL_HOTKEYS[a as usize],
                GLOBAL_HOTKEYS[(id - 1) as usize]
            );
            seen.push(a);
        }
        assert!(HotkeyAction::from_id(0).is_none());
        assert!(HotkeyAction::from_id(7).is_none());
        // ALL 顺序 = id 顺序，`GLOBAL_HOTKEYS[action as usize]` 的下标才成立
        assert_eq!(seen, HotkeyAction::ALL);
        assert_eq!(GLOBAL_HOTKEYS.len(), HotkeyAction::ALL.len());
    }

    #[test]
    fn probe_names_parse() {
        assert_eq!(HotkeyAction::parse("Mark"), Some(HotkeyAction::MarkNow));
        assert_eq!(
            HotkeyAction::parse("seek-back"),
            Some(HotkeyAction::SeekBack)
        );
        assert_eq!(HotkeyAction::parse("nope"), None);
    }
}
