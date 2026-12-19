//! 每日 / 每周「个人电台」：从摘录本挑近期片段拼成一期电台（显示在队列页卡片里），
//! 点任意一段就直接跳到那一集的那个时间点开播。选段纯逻辑在 `mt_core::radio_edit`。

use crate::app::*;
use mt_core::radio_edit;

impl AppState {
    /// 生成今日（`days = 1`）/ 本周（`days = 7`）个人电台。
    pub fn radio_build(&mut self, days: u32, cx: &mut Context<Self>) {
        let now = crate::word::now_ms();
        let n = if days >= 7 {
            radio_edit::RADIO_WEEK_N
        } else {
            radio_edit::RADIO_DAY_N
        };
        let segs = radio_edit::pick(self.library.excerpts(), now, days, n);
        if segs.is_empty() {
            self.toast("摘录本还是空的：先摘几句金句，再生成个人电台。", cx);
            return;
        }
        let mins = (radio_edit::total_secs(&segs) / 60.0).round().max(1.0) as u32;
        let label = format!(
            "{}个人电台 · {} 段 · 约 {} 分钟",
            if days >= 7 { "本周" } else { "今日" },
            segs.len(),
            mins
        );
        let count = segs.len();
        self.ui.set_radio(label.clone(), segs);
        self.save();
        self.toast(format!("{label} 已生成（{count} 段可点播）"), cx);
        cx.notify();
    }

    /// 清空当前个人电台（队列页「清空」）。
    pub fn radio_clear(&mut self, cx: &mut Context<Self>) {
        if self.ui.radio_segs().is_empty() {
            return;
        }
        self.ui.set_radio(String::new(), Vec::new());
        self.save();
        self.toast("已清空个人电台", cx);
        cx.notify();
    }

    /// 播放个人电台第 `i` 段：切到对应单集并跳到摘录起点。
    pub fn radio_seg_play(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(seg) = self.ui.radio_segs().get(i).cloned() else {
            return;
        };
        let Some(ep) = self.find_ep_any(&seg.ep) else {
            self.toast("这一段对应的单集不在本地目录里。", cx);
            return;
        };
        self.start_episode_at(&ep, seg.t.max(0.0) as f32);
    }
}
