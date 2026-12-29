//! Windows 系统媒体控制（SMTC）：让通知中心 / 锁屏 / 蓝牙耳机与键盘媒体键认识本应用。
//!
//! 独立线程 `smtc-run`：
//! 1. `RoInitialize(MTA)` → 通过 `ISystemMediaTransportControlsInterop::GetForWindow` 拿到
//!    挂在主窗口上的 `SystemMediaTransportControls`；
//! 2. 订阅 `ButtonPressed`，把 播放/暂停/停止/上一集/下一集 转成 [`AppEvent::MediaButton`]；
//! 3. 阻塞在命令通道上，收到 [`SmtcCmd::Update`] 就更新媒体卡片（标题/节目/状态/进度条）。
//!
//! UI 侧只在状态变化时发命令（见 `app/global_keys.rs::smtc_sync`）；线程起不来
//! （系统不支持 / 句柄还没就绪）时 `spawn` 返回 `None`，调用方静默降级。

use std::sync::OnceLock;
use std::sync::mpsc::{Receiver, Sender, channel};

use crate::events::AppEvent;

/// 主窗口句柄闩：窗口创建回调里写一次，`AppState::new` 里读。
static HWND_LATCH: OnceLock<isize> = OnceLock::new();

/// 记录主窗口句柄（只在窗口创建时调用一次）。
pub fn set_hwnd(h: isize) {
    let _ = HWND_LATCH.set(h);
}

/// 取主窗口句柄；还没创建窗口时为 `None`。
pub fn hwnd() -> Option<isize> {
    HWND_LATCH.get().copied()
}

/// 推给系统媒体卡片的播放态快照。
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SmtcState {
    pub title: String,
    pub artist: String,
    pub playing: bool,
    pub paused: bool,
    /// 当前进度（毫秒）
    pub pos_ms: u64,
    /// 总时长（毫秒；0 = 未知，不画进度条）
    pub dur_ms: u64,
}

impl SmtcState {
    /// 同一集、同一播放态、进度差不到 1 秒视为「没变」，不重复发命令。
    pub fn settled(&self, prev: &SmtcState) -> bool {
        self.title == prev.title
            && self.artist == prev.artist
            && self.playing == prev.playing
            && self.paused == prev.paused
            && self.dur_ms == prev.dur_ms
            && self.pos_ms.abs_diff(prev.pos_ms) < 1000
    }
}

/// UI → SMTC 线程的命令。
pub enum SmtcCmd {
    Update(SmtcState),
    /// 停止/清空媒体卡片（关掉开关或没有在播的单集）
    Stop,
}

/// 系统媒体按钮 → 应用动作。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum MediaButton {
    Play,
    Pause,
    Stop,
    Next,
    Previous,
}

/// 启动 SMTC 线程；成功返回命令发送端（失败返回 `None`，不抛错）。
pub fn spawn(hwnd: isize, tx: Sender<AppEvent>) -> Option<Sender<SmtcCmd>> {
    #[cfg(windows)]
    {
        let (cmd_tx, cmd_rx) = channel::<SmtcCmd>();
        let (ready_tx, ready_rx) = channel::<bool>();
        crate::task::spawn("smtc-run", move || {
            win::thread_main(hwnd, tx, cmd_rx, ready_tx)
        });
        match ready_rx.recv_timeout(std::time::Duration::from_secs(3)) {
            Ok(true) => Some(cmd_tx),
            _ => None,
        }
    }
    #[cfg(not(windows))]
    {
        let _ = (hwnd, tx);
        None
    }
}

#[cfg(windows)]
mod win {
    use super::*;
    use windows::Foundation::{TimeSpan, TypedEventHandler};
    use windows::Media::{
        MediaPlaybackStatus, MediaPlaybackType, SystemMediaTransportControls,
        SystemMediaTransportControlsButton as Btn,
        SystemMediaTransportControlsButtonPressedEventArgs as BtnArgs,
        SystemMediaTransportControlsTimelineProperties,
    };
    use windows::Win32::Foundation::HWND;
    use windows::Win32::System::WinRT::{
        ISystemMediaTransportControlsInterop, RO_INIT_MULTITHREADED, RoInitialize,
    };
    use windows::core::{HSTRING, factory};

    /// 毫秒 → WinRT `TimeSpan`（100ns 一个 tick）。
    fn ts(ms: u64) -> TimeSpan {
        TimeSpan {
            Duration: (ms as i64).saturating_mul(10_000),
        }
    }

    fn apply(smtc: &SystemMediaTransportControls, st: &SmtcState) {
        let status = if st.playing {
            MediaPlaybackStatus::Playing
        } else if st.paused {
            MediaPlaybackStatus::Paused
        } else {
            MediaPlaybackStatus::Stopped
        };
        if let Err(e) = smtc.SetPlaybackStatus(status) {
            crate::log_debug!("smtc", "SetPlaybackStatus 失败：{e}");
        }
        if let Ok(upd) = smtc.DisplayUpdater() {
            let _ = upd.SetType(MediaPlaybackType::Music);
            if let Ok(mp) = upd.MusicProperties() {
                let _ = mp.SetTitle(&HSTRING::from(st.title.as_str()));
                let _ = mp.SetArtist(&HSTRING::from(st.artist.as_str()));
            }
            if let Err(e) = upd.Update() {
                crate::log_debug!("smtc", "DisplayUpdater.Update 失败：{e}");
            }
        }
        // 时长未知（dur_ms=0）也要显式把时间线清零：否则系统媒体卡片会残留
        // 上一集的时长/进度，切到直播或新集还没拿到元数据时显示错误进度条。
        if let Ok(tl) = SystemMediaTransportControlsTimelineProperties::new() {
            let _ = tl.SetStartTime(ts(0));
            let _ = tl.SetMinSeekTime(ts(0));
            let _ = tl.SetEndTime(ts(st.dur_ms));
            let _ = tl.SetMaxSeekTime(ts(st.dur_ms));
            let _ = tl.SetPosition(ts(if st.dur_ms > 0 {
                st.pos_ms.min(st.dur_ms)
            } else {
                0
            }));
            if let Err(e) = smtc.UpdateTimelineProperties(&tl) {
                crate::log_debug!("smtc", "UpdateTimelineProperties 失败：{e}");
            }
        }
    }

    pub fn thread_main(
        hwnd: isize,
        tx: Sender<AppEvent>,
        rx: Receiver<SmtcCmd>,
        ready: Sender<bool>,
    ) {
        // SAFETY: RoInitialize 只初始化本线程的 WinRT 套间（MTA）；重复初始化返回
        // RPC_E_CHANGED_MODE 也无妨，结果忽略。
        let _ = unsafe { RoInitialize(RO_INIT_MULTITHREADED) };
        let init = (|| -> windows::core::Result<SystemMediaTransportControls> {
            let interop: ISystemMediaTransportControlsInterop =
                factory::<SystemMediaTransportControls, ISystemMediaTransportControlsInterop>()?;
            // SAFETY: interop 是本作用域拿到的有效 WinRT 接口指针；hwnd 来自主窗口
            // 创建回调里的 window_handle，窗口存活期间句柄有效。
            let smtc: SystemMediaTransportControls =
                unsafe { interop.GetForWindow(HWND(hwnd as *mut std::ffi::c_void))? };
            Ok(smtc)
        })();
        let smtc = match init {
            Ok(s) => s,
            Err(e) => {
                crate::log_warn!("smtc", "初始化失败（系统媒体控制不可用）：{e}");
                let _ = ready.send(false);
                return;
            }
        };
        let tx2 = tx.clone();
        let handler: TypedEventHandler<SystemMediaTransportControls, BtnArgs> =
            TypedEventHandler::new(
                move |_: windows::core::Ref<'_, SystemMediaTransportControls>,
                      args: windows::core::Ref<'_, BtnArgs>| {
                    if let Some(a) = args.as_ref()
                        && let Ok(b) = a.Button()
                    {
                        let ev = match b {
                            Btn::Play => Some(MediaButton::Play),
                            Btn::Pause => Some(MediaButton::Pause),
                            Btn::Stop => Some(MediaButton::Stop),
                            Btn::Next => Some(MediaButton::Next),
                            Btn::Previous => Some(MediaButton::Previous),
                            _ => None,
                        };
                        if let Some(ev) = ev {
                            let _ = tx2.send(AppEvent::MediaButton(ev));
                        }
                    }
                    Ok(())
                },
            );
        let subscribed = (|| -> windows::core::Result<()> {
            smtc.SetIsEnabled(true)?;
            smtc.SetIsPlayEnabled(true)?;
            smtc.SetIsPauseEnabled(true)?;
            smtc.SetIsStopEnabled(true)?;
            smtc.SetIsNextEnabled(true)?;
            smtc.SetIsPreviousEnabled(true)?;
            smtc.ButtonPressed(&handler)?;
            smtc.SetPlaybackStatus(MediaPlaybackStatus::Stopped)?;
            Ok(())
        })();
        if let Err(e) = subscribed {
            crate::log_warn!("smtc", "订阅媒体按钮失败：{e}");
            let _ = ready.send(false);
            return;
        }
        crate::log_info!("smtc", "系统媒体控制已就绪");
        let _ = ready.send(true);
        while let Ok(cmd) = rx.recv() {
            match cmd {
                SmtcCmd::Update(st) => apply(&smtc, &st),
                SmtcCmd::Stop => {
                    let _ = smtc.SetPlaybackStatus(MediaPlaybackStatus::Stopped);
                    if let Ok(upd) = smtc.DisplayUpdater() {
                        let _ = upd.ClearAll();
                        let _ = upd.Update();
                    }
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn st(title: &str, playing: bool, pos: u64) -> SmtcState {
        SmtcState {
            title: title.into(),
            artist: "show".into(),
            playing,
            paused: !playing,
            pos_ms: pos,
            dur_ms: 600_000,
        }
    }

    #[test]
    fn settled_ignores_sub_second_progress_and_flags_state_changes() {
        let a = st("ep1", true, 10_000);
        assert!(a.settled(&st("ep1", true, 10_400)));
        assert!(!a.settled(&st("ep1", true, 12_000)));
        assert!(!a.settled(&st("ep1", false, 10_000)));
        assert!(!a.settled(&st("ep2", true, 10_000)));
        let mut d = a.clone();
        d.dur_ms = 0;
        assert!(!a.settled(&d));
    }
}
