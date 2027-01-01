//! 全局热键、Windows 系统媒体控制（SMTC）与「标记此刻」的外壳接线。
//!
//! - [`AppState::global_keys_init`]：`AppState::new` 末尾起热键线程与 SMTC 线程（窗口句柄未就绪/系统不支持时静默降级）；
//! - [`AppState::on_hotkey`] / [`AppState::on_media_button`]：`dispatch.rs` 收到 `AppEvent::Hotkey` / `AppEvent::MediaButton` 后落到这里；
//! - [`AppState::smtc_sync`]：每 tick 调一次，把「当前单集 + 播放态 + 进度」推给系统媒体卡片，只在变化时发命令。

use std::sync::atomic::Ordering;

use crate::app::*;
use crate::hotkey::HotkeyAction;
use crate::smtc::{MediaButton, SmtcCmd, SmtcState};

impl AppState {
    /// 起全局热键与 SMTC（在 `AppState::new` 末尾调用一次）。
    /// `MYT_NO_GLOBAL_KEYS=1`：自动化并行跑多个实例时不抢系统热键与媒体卡片。
    pub(crate) fn global_keys_init(&mut self, cx: &mut Context<Self>) {
        if crate::probe::on("MYT_NO_GLOBAL_KEYS") {
            return;
        }
        let tx = self.rt.bus().sender();
        self.rt
            .hotkey_on()
            .store(self.prefs.global_hotkeys(), Ordering::Relaxed);
        crate::hotkey::spawn(tx.clone(), self.rt.hotkey_on().clone());
        if let Some(hwnd) = crate::smtc::hwnd()
            && let Some(tx) = crate::smtc::spawn(hwnd, tx)
        {
            *self.rt.smtc_tx_mut() = Some(tx);
        }
        // 验收注入：`MYT_HOTKEY=play|back|fwd|mark|excerpt|float` 按一次全局热键（走同一分发）
        if let Some(v) = crate::probe::var("MYT_HOTKEY")
            && let Some(a) = HotkeyAction::parse(&v)
        {
            self.on_hotkey(a, cx);
        }
    }

    /// 全局热键动作：总开关关掉时忽略。
    pub(crate) fn on_hotkey(&mut self, action: HotkeyAction, cx: &mut Context<Self>) {
        if !self.prefs.global_hotkeys() {
            return;
        }
        match action {
            HotkeyAction::TogglePlay => {
                self.toggle_play();
                self.after_key_action(cx);
            }
            HotkeyAction::SeekBack => {
                self.skip_by(-15.);
                self.after_key_action(cx);
            }
            HotkeyAction::SeekFwd => {
                self.skip_by(30.);
                self.after_key_action(cx);
            }
            HotkeyAction::MarkNow => self.mark_now(cx),
            HotkeyAction::Excerpt => self.excerpt_capture(cx),
            HotkeyAction::ToggleFloat => self.toggle_float(cx),
        }
    }

    fn after_key_action(&mut self, cx: &mut Context<Self>) {
        self.save();
        cx.notify();
    }

    /// 系统媒体按钮（通知中心 / 锁屏 / 蓝牙耳机）：返回是否有可见变化。
    pub(crate) fn on_media_button(&mut self, b: MediaButton, cx: &mut Context<Self>) -> bool {
        if !self.prefs.global_hotkeys() {
            return false;
        }
        crate::log_debug!("smtc", "媒体按钮 {b:?}");
        match b {
            MediaButton::Play => self.set_playing(true),
            MediaButton::Pause => self.set_playing(false),
            MediaButton::Stop => {
                self.set_playing(false);
                self.set_elapsed(0.);
            }
            MediaButton::Next => self.next_episode(),
            MediaButton::Previous => self.prev_episode(),
        }
        self.after_key_action(cx);
        true
    }

    /// 当前应展示在系统媒体卡片上的状态；没有打开的单集或开关关闭时为 `None`。
    pub(crate) fn smtc_want(&self) -> Option<SmtcState> {
        if !self.prefs.global_hotkeys() {
            return None;
        }
        let ep = self.current_episode()?;
        let sh = &self.rt.audio().shared;
        let playing = self.library.playing();
        let pos = sh.pos_ms.load(Ordering::Relaxed);
        let pos_ms = if pos > 0 {
            pos
        } else {
            (self.library.elapsed().max(0.) * 1000.) as u64
        };
        let dur_ms = sh
            .len_ms
            .load(Ordering::Relaxed)
            .max((ep.seconds as u64) * 1000);
        Some(SmtcState {
            title: ep.title.clone(),
            artist: ep.show.clone(),
            playing,
            paused: !playing,
            pos_ms,
            dur_ms,
        })
    }

    /// 每 tick 一次：把播放态同步给 SMTC（只在变化时发命令）。
    pub(crate) fn smtc_sync(&mut self) {
        let Some(tx) = self.rt.smtc_tx().clone() else {
            return;
        };
        let want = self.smtc_want();
        match (want, self.rt.smtc_last().clone()) {
            (Some(st), Some(last)) if st.settled(&last) => {}
            (Some(st), _) => {
                let _ = tx.send(SmtcCmd::Update(st.clone()));
                *self.rt.smtc_last_mut() = Some(st);
            }
            (None, Some(_)) => {
                let _ = tx.send(SmtcCmd::Stop);
                *self.rt.smtc_last_mut() = None;
            }
            (None, None) => {}
        }
    }
}
