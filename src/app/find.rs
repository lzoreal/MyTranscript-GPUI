//! 本集文字稿查找栏（真壳 `#findBar` / `openFind` / `runFind` / `showFindAt`）
//! 与快捷键对应的逐句跳转(`jumpCue`)、上/下一集(`stepEpisode`)、静音(`M`)、学英语(`S`)。

use crate::app::*;
use crate::data::Episode;
use crate::form::Field;
use crate::theme::Palette;
use gpui::{Context, Div, MouseButton, div, px};

fn norm(s: &str) -> String {
    s.to_lowercase()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

impl AppState {
    /// 当前集里匹配关键词的句序号（真壳 `runFind`：text + 空格 + zh，归一后包含）。
    pub fn find_hits(&self) -> Vec<usize> {
        let q = norm(self.ui.find_q());
        if q.is_empty() {
            return Vec::new();
        }
        self.cues_ref()
            .iter()
            .enumerate()
            .filter(|(_, c)| {
                let hay = format!("{} {}", norm(&c.en), norm(c.zh.as_deref().unwrap_or("")));
                hay.contains(&q)
            })
            .map(|(i, _)| i)
            .collect()
    }

    /// 当前播放句序号（无稿/越界为 None）。
    pub fn active_cue_index(&self) -> Option<usize> {
        let cues = self.cues_ref();
        if cues.is_empty() {
            return None;
        }
        let t = self.library.elapsed() as f64;
        cues.iter().rposition(|c| c.t <= t + 0.001)
    }

    pub fn find_open(&mut self, cx: &mut Context<Self>) {
        if self.cues_ref().is_empty() {
            self.toast("这集还没有文字稿。", cx);
            return;
        }
        *self.ui.find_open_mut() = true;
        self.ui.find_q_mut().clear();
        *self.ui.find_at_mut() = 0;
        *self.ui.field_focus_mut() = Some(Field::FindQ);
        cx.notify();
    }

    pub fn find_close(&mut self, cx: &mut Context<Self>) {
        *self.ui.find_open_mut() = false;
        self.ui.find_q_mut().clear();
        *self.ui.find_at_mut() = 0;
        if self.ui.field_focus() == Some(Field::FindQ) {
            *self.ui.field_focus_mut() = None;
        }
        cx.notify();
    }

    /// 命中间跳转：`dir` ±1 夹在 [0, len-1]；`seek` 与真壳 `showFindAt(..., true)` 一致（回车/上下按钮）。
    pub fn find_step(&mut self, dir: i32, seek: bool, cx: &mut Context<Self>) {
        let hits = self.find_hits();
        if hits.is_empty() {
            *self.ui.find_at_mut() = 0;
            cx.notify();
            return;
        }
        let cur = (self.ui.find_at() as i32) + dir;
        let at = cur.clamp(0, hits.len() as i32 - 1) as usize;
        *self.ui.find_at_mut() = at;
        if seek && let Some(c) = self.cues_ref().get(hits[at]).cloned() {
            self.scrub_to(c.t as f32);
        }
        cx.notify();
    }

    /// 键盘/按钮触发的逐句跳转：`delta` ±1，从当前句起夹紧；跳后从该句起点播放位置。
    pub fn jump_cue(&mut self, delta: i32, cx: &mut Context<Self>) {
        let cues = self.cues_ref().to_vec();
        if cues.is_empty() {
            return;
        }
        let base = self.active_cue_index().unwrap_or(0) as i32;
        let idx = (base + delta).clamp(0, cues.len() as i32 - 1) as usize;
        self.scrub_to(cues[idx].t as f32);
        cx.notify();
    }

    /// 上/下一集：真壳 `stepEpisode`。队列相邻优先；否则同节目相邻；无则 toast；保持原播放态。
    pub fn step_episode(&mut self, delta: i32, cx: &mut Context<Self>) {
        let Some(cur) = self.current_episode().cloned() else {
            return;
        };
        let was_playing = self.library.playing();
        // 1) 队列里找相邻
        let qlen = self.library.queue().len();
        if let Some(i) = self.library.queue().iter().position(|e| e.id == cur.id) {
            let target: Option<usize> = if delta > 0 {
                (i + 1 < qlen).then_some(i + 1)
            } else {
                i.checked_sub(1)
            };
            if let Some(t) = target {
                self.play_index(t, cx);
                if !was_playing {
                    self.set_playing(false);
                }
                return;
            }
        }
        // 2) 同节目（按 slug）内找相邻
        let eps: Vec<Episode> = self
            .library
            .episodes()
            .iter()
            .filter(|e| e.show == cur.show)
            .cloned()
            .collect();
        let pos = eps.iter().position(|e| e.id == cur.id);
        let target = pos.and_then(|i| {
            if delta > 0 {
                eps.get(i + 1)
            } else {
                i.checked_sub(1).and_then(|j| eps.get(j))
            }
        });
        match target {
            Some(ep) => {
                let ep = ep.clone();
                *self.library.current_mut() = self.library.current();
                self.play_episode(ep, cx);
                if !was_playing {
                    self.set_playing(false);
                }
            }
            None => {
                let msg = if delta > 0 {
                    "这档节目没有下一集了。"
                } else {
                    "这档节目没有上一集了。"
                };
                self.toast(msg, cx);
            }
        }
    }

    /// 工具抽屉 `M`：静音切换 + 与真壳一致的 toast。
    pub fn toggle_mute_toast(&mut self, cx: &mut Context<Self>) {
        self.toggle_mute(cx);
        if self.rt.muted() {
            self.toast("已静音（M 取消）", cx);
        } else {
            self.toast("已取消静音", cx);
        }
    }

    /// 查找栏浮层（真壳 `#findBar`：fixed top:62px 居中）。
    pub fn find_bar_layer(&mut self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> Option<Div> {
        if !self.ui.find_open() {
            return None;
        }
        let hits = self.find_hits();
        // 输入变化时按真壳 runFind 重算当前命中：从播放句起第一个 >= active 的命中
        if self.ui.find_q() != self.ui.find_last_q() {
            let q = self.ui.find_q().clone();
            *self.ui.find_last_q_mut() = q;
            let from = self.active_cue_index().unwrap_or(0);
            let start = hits.iter().position(|&ci| ci >= from).unwrap_or(0);
            *self.ui.find_at_mut() = if hits.is_empty() { 0 } else { start };
        }
        let at = if hits.is_empty() {
            0
        } else {
            self.ui.find_at().min(hits.len() - 1)
        };
        let cnt = if hits.is_empty() {
            "0/0".to_string()
        } else {
            format!("{} / {}", at + 1, hits.len())
        };
        let input = self.input_row_as(p, Field::FindQ, "在本集文字稿里搜…", 340., 30., cx);
        let make_btn = |ch: &'static str, id: &'static str| {
            let base = div()
                .id(id)
                .relative()
                .w(px(26.))
                .h(px(26.))
                .rounded(px(6.))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .text_size(crate::ui::fs(12.))
                .text_color(p.muted)
                .child(
                    self.rt
                        .motion()
                        .hover_wash(id, gpui::Hsla::from(p.wash()), px(6.)),
                )
                .child(ch);
            self.rt.motion().hover_fade(
                id,
                crate::theme::tokens::clear(),
                crate::theme::tokens::clear(),
                p.muted,
                p.bright,
            )(base)
        };
        let prev = make_btn("↑", "find-prev")
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.find_step(-1, true, cx)));
        let next = make_btn("↓", "find-next")
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.find_step(1, true, cx)));
        let close = make_btn("✕", "find-close")
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.find_close(cx)));
        let panel = div()
            .flex()
            .items_center()
            .gap(px(4.))
            .px(px(9.))
            .py(px(7.))
            .rounded(px(8.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .child(
                div()
                    .px(px(2.))
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.status())
                    .child("⌕"),
            )
            .child(div().w(px(340.)).h(px(30.)).child(input))
            .child(
                div()
                    .min_w(px(44.))
                    .text_center()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(cnt),
            )
            .child(prev)
            .child(next)
            .child(close);
        let _ = vw;
        Some(
            div()
                .absolute()
                .top(px(62.))
                .left(px(0.))
                .w_full()
                .flex()
                .justify_center()
                .child(panel),
        )
    }
}

/// 真壳 `.cue.find-hit`：accent2 9% 叠底。
pub fn find_hit_bg(p: &Palette) -> gpui::Rgba {
    let c = p.status();
    gpui::Rgba {
        r: c.r,
        g: c.g,
        b: c.b,
        a: 0.09,
    }
}

/// 真壳 `.cue.find-cur`：accent2 17% 叠底。
pub fn find_cur_bg(p: &Palette) -> gpui::Rgba {
    let c = p.status();
    gpui::Rgba {
        r: c.r,
        g: c.g,
        b: c.b,
        a: 0.17,
    }
}
