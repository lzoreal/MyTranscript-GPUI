//! 真壳 `#intensiveBar`：阅读页内联的「精听四步」栏（盲听 / 看稿 / 跟读 / 复述）。
//!
//! 对应真壳 `09-player-integration.js` 的 `renderIntensive` / `runIntensiveStep` /
//! `saveIntensiveNote` / `resetIntensive`：进度按集落盘，栏可收起（也落盘），
//! 第 1 步压暗文字稿，第 2 步滚到当前句，第 3 步连播当前句 3 遍，第 4 步出复述输入框。
//!
//! 海报墙（Folia）主题下这栏改为浮在正文上方的固定浮层（`.intensive-float`），
//! 不再插在滚动流最顶上跟着正文一起滚走。

/// 海报墙阅读页精听浮层距窗口顶的距离：顶栏（top 15 + h 56）下沿留 7px。
pub(crate) const INTENSIVE_FLOAT_TOP: f32 = 78.;
/// 四步面板基础高度（pt10 + pb9 + 头 24 + 步骤 32 + 提示 16.5 + 间距与描边）。
const INTENSIVE_BASE_H: f32 = 112.;
/// 第 4 步复述输入行出现后多出来的高度。
const INTENSIVE_NOTE_H: f32 = 52.;
/// 浮层与版心首行之间留的呼吸距离。
pub(crate) const INTENSIVE_FLOAT_GAP: f32 = 12.;

use crate::app::AppState;
use crate::form::Field;
use crate::theme::Palette;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};

const NAMES: [&str; 4] = ["盲听", "看稿", "跟读", "复述"];
const HINTS: [&str; 4] = [
    "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
    "恢复文字：对着当前句看一遍生词和连读。",
    "当前句连播 3 遍，跟着音频开口。",
    "合上文字，用一句话复述；写下来就存进本集笔记。",
];

impl AppState {
    /// 顶栏「精听」按钮：展开/收起内联精听栏（真壳 `toggleIntensiveCollapsed`）。
    pub(crate) fn toggle_intensive(&mut self, cx: &mut Context<Self>) {
        if self.cues_ref().is_empty() {
            self.toast("先播放一集，载入文字稿后再用精听四步。", cx);
            return;
        }
        let next = !self.library.intensive_collapsed();
        *self.library.intensive_collapsed_mut() = next;
        self.save();
        cx.notify();
    }

    fn intensive_key(&self) -> String {
        self.current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_default()
    }

    fn intensive_steps(&self) -> [bool; 4] {
        let key = self.intensive_key();
        let mut out = [false; 4];
        if let Some(v) = self.library.intensive().get(&key) {
            for (i, b) in v.iter().take(4).enumerate() {
                out[i] = *b;
            }
        }
        out
    }

    fn save_intensive_steps(&mut self, key: &str, steps: [bool; 4]) {
        self.library
            .intensive_mut()
            .insert(key.to_string(), steps.to_vec());
        self.save();
    }

    /// 当前句下标：与阅读页高亮同一口径（读完最后一句后不再强留最后一句）。
    fn intensive_active(&self) -> Option<usize> {
        let cues = self.cues_ref();
        let t = self.library.elapsed();
        let dur = self
            .current_episode()
            .map(|e| e.seconds as f32)
            .unwrap_or(1.);
        cues.iter().rposition(|c| c.t as f32 <= t).filter(|&i| {
            let c = &cues[i];
            let next = cues.get(i + 1).map(|c| c.t as f32);
            t <= super::words::speech_end(&c.words, c.t as f32, next, dur) + 0.35
        })
    }

    /// 第 2 步「看稿」：把当前句滚到视口中间（普通阅读页由外层 `#scroller` 滚，
    /// 播放器覆盖层走 `reader_anchor` 自动摆位）。
    fn intensive_scroll_current(&mut self) {
        let Some(i) = self.intensive_active() else {
            return;
        };
        if self.ui.player_open() {
            *self.ui.reader_anchor_mut() = Some(i);
            return;
        }
        let rows = self.ui.reader_page_rows();
        let Some(row_h) = rows.get(i).copied() else {
            return;
        };
        let col = self.ui.reader_col().bounds();
        let vb = self.ui.scroll().bounds();
        if f32::from(col.size.width) <= 1. || f32::from(vb.size.height) <= 1. {
            return;
        }
        let mut y = 18.;
        for h in rows.iter().take(i) {
            y += *h;
        }
        let row_top = f32::from(col.top()) + y;
        let target = f32::from(vb.top()) + f32::from(vb.size.height) / 2. - row_h / 2.;
        let off = self.ui.scroll().offset();
        let next_y = f32::from(off.y) + (target - row_top);
        self.ui.scroll().set_offset(gpui::point(off.x, px(next_y)));
    }

    fn intensive_step(&mut self, i: usize, cx: &mut Context<Self>) {
        if i >= 4 || self.cues_ref().is_empty() {
            return;
        }
        let key = self.intensive_key();
        let mut steps = self.intensive_steps();
        steps[i] = true;
        match i {
            0 => *self.ui.intensive_blind_mut() = true,
            1 => {
                *self.ui.intensive_blind_mut() = false;
                self.intensive_scroll_current();
            }
            2 => {
                self.repeat_cue(3);
                self.toast("连播 3 遍当前句，跟着读。", cx);
            }
            3 => *self.ui.intensive_blind_mut() = false,
            _ => {}
        }
        self.save_intensive_steps(&key, steps);
        cx.notify();
    }

    fn intensive_reset(&mut self, cx: &mut Context<Self>) {
        let key = self.intensive_key();
        *self.ui.intensive_blind_mut() = false;
        *self.library.intensive_note_mut() = String::new();
        self.save_intensive_steps(&key, [false; 4]);
        self.toast("这集的精听进度已清空。", cx);
        cx.notify();
    }

    fn intensive_save_note(&mut self, cx: &mut Context<Self>) {
        let body_text = self.library.intensive_note().trim().to_string();
        if body_text.is_empty() {
            self.toast("先写一句复述再保存。", cx);
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let slug = self.library.show_slug().to_string();
        self.library
            .notes_mut()
            .push(crate::state::library::NoteItem {
                title: "精听复述".into(),
                body: body_text,
                show: if slug.is_empty() { ep.show } else { slug },
                at: "刚刚".into(),
            });
        *self.library.intensive_note_mut() = String::new();
        self.save();
        self.toast("复述已存进本集笔记。", cx);
        cx.notify();
    }

    /// 精听四步面板此刻是否应当显示（字幕模块开、未收起、有文字稿）。
    pub(crate) fn intensive_float_visible(&self) -> bool {
        self.prefs.subtitles_on()
            && !self.library.intensive_collapsed()
            && !self.cues_ref().is_empty()
    }

    /// 浮层占用的高度：用于给正文让出顶部留白，首行不会被面板压住。
    pub(crate) fn intensive_panel_h(&self) -> f32 {
        let steps = self.intensive_steps();
        INTENSIVE_BASE_H + if steps[3] { INTENSIVE_NOTE_H } else { 0. }
    }

    /// 海报墙阅读页的悬浮精听面板：绝对定位在顶栏下方、正文之上，随页面滚动保持不动。
    /// 返回空 div 表示当前不该显示（模块关 / 已收起 / 无稿）。
    pub(crate) fn intensive_float_layer(
        &mut self,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> gpui::AnyElement {
        let Some(bar) = self.intensive_bar(p, 760., cx) else {
            return div().into_any_element();
        };
        div()
            .id("intensive-float")
            .absolute()
            .top(px(INTENSIVE_FLOAT_TOP))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .px(px(22.))
            .child(
                div()
                    .w(px(760_f32.min(vw - 44.)))
                    .max_w_full()
                    .occlude()
                    .child(bar),
            )
            .into_any_element()
    }

    /// 内联精听栏本体；未展开 / 无文字稿 / 字幕模块关闭时返回 `None`。
    pub(crate) fn intensive_bar(
        &mut self,
        p: &Palette,
        width: f32,
        cx: &mut Context<Self>,
    ) -> Option<Div> {
        if !self.prefs.subtitles_on()
            || self.library.intensive_collapsed()
            || self.cues_ref().is_empty()
        {
            return None;
        }
        let steps = self.intensive_steps();
        let done_n = steps.iter().filter(|b| **b).count();
        let next = steps.iter().position(|b| !*b);
        let console = p.kind == crate::theme::Kind::Console;
        // 海报墙下这栏是悬浮层：圆角更大、用深色实底 + 厚阴影把它从正文上「托」起来。
        let floating = p.pack.poster();
        let bar_w = width.max(320.);
        let note_w = (bar_w - 116.).max(160.);

        let small_btn = |id: &'static str, label: &'static str, p: &Palette| {
            div()
                .id(id)
                .h(px(24.))
                .px(px(8.))
                .rounded(px(if console { 0. } else { 7. }))
                .border_1()
                .border_color(p.line)
                .bg(p.panel2)
                .flex()
                .items_center()
                .justify_center()
                .text_size(crate::ui::fs(10.5))
                .text_color(p.muted)
                .cursor_pointer()
                .child(label)
        };

        let mut bar = div()
            .relative()
            .flex()
            .flex_col()
            .w(px(bar_w))
            .max_w_full()
            .when(floating, |d| {
                d.mb(px(0.))
                    .rounded(px(14.))
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1f())
                    .bg(crate::theme::tokens::fixed_rgba_131318f7())
                    .shadow(vec![
                        gpui::BoxShadow {
                            color: crate::theme::tokens::black_72().into(),
                            blur_radius: px(46.),
                            spread_radius: px(-10.),
                            inset: false,
                            offset: gpui::point(px(0.), px(18.)),
                        },
                        gpui::BoxShadow {
                            color: crate::theme::tokens::fixed_rgba_00000073().into(),
                            blur_radius: px(14.),
                            spread_radius: px(0.),
                            inset: false,
                            offset: gpui::point(px(0.), px(2.)),
                        },
                        gpui::BoxShadow {
                            color: crate::theme::tokens::fixed_rgba_ffffff12().into(),
                            blur_radius: px(0.),
                            spread_radius: px(0.),
                            inset: true,
                            offset: gpui::point(px(0.), px(1.)),
                        },
                    ])
            })
            .when(!floating, |d| {
                d.mb(px(12.))
                    .rounded(px(if console { 0. } else { 8. }))
                    .border_color(if console { p.line2 } else { p.line })
                    .bg(if console { p.panel } else { p.wash() })
            })
            .px(px(if floating { 14. } else { 12. }))
            .pt(px(if floating { 11. } else { 10. }))
            .pb(px(if floating { 10. } else { 9. }))
            .border_1();
        if console {
            bar = bar.child(
                div()
                    .absolute()
                    .left_0()
                    .top_0()
                    .bottom_0()
                    .w(px(3.))
                    .bg(p.accent),
            );
        }

        let mut head = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .mb(px(8.))
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .when(console, |d| d.font_family("Consolas"))
                    .child("精听四步"),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.dim)
                    .when(console, |d| d.font_family("Consolas"))
                    .child(format!("{done_n}/4")),
            )
            .child(div().flex_1())
            .child(
                div()
                    .id("intensive-reset")
                    .px(px(4.))
                    .py(px(2.))
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.dim)
                    .cursor_pointer()
                    .child("重来")
                    .on_click(cx.listener(|this, _, _, cx| this.intensive_reset(cx))),
            )
            .child(
                small_btn("intensive-collapse", "收起", p).on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.library.intensive_collapsed_mut() = true;
                        this.save();
                        cx.notify();
                    },
                )),
            );
        if console {
            head = head.font_family("Consolas");
        }
        bar = bar.child(head);

        let mut step_row = div().flex().items_center().gap(px(8.));
        for i in 0..4 {
            let done = steps[i];
            let active = next == Some(i);
            let num_bg = if done { p.accent } else { p.line2 };
            let num_fg = if done { p.on_accent } else { p.ink };
            let edge = if active {
                p.accent.opacity(0.55)
            } else if done {
                p.accent.opacity(0.4)
            } else {
                p.line2
            };
            step_row = step_row.child(
                div()
                    .id(("intensive-step", i))
                    .flex_1()
                    .min_w_0()
                    .h(px(32.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .gap(px(8.))
                    .rounded(px(if console { 0. } else { 8. }))
                    .border_1()
                    .border_color(edge)
                    .when(console, |d| d.bg(p.panel2))
                    .text_size(crate::ui::fs(11.5))
                    .text_color(if active || done { p.ink } else { p.muted })
                    .cursor_pointer()
                    .child(
                        div()
                            .size(px(18.))
                            .flex_none()
                            .rounded(px(if console { 0. } else { 9. }))
                            .bg(num_bg)
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(crate::ui::fs(9.5))
                            .text_color(num_fg)
                            .child((i + 1).to_string()),
                    )
                    .child(NAMES[i])
                    .on_click(cx.listener(move |this, _, _, cx| this.intensive_step(i, cx))),
            );
        }
        bar = bar.child(step_row);

        let hint = next
            .map(|i| HINTS[i])
            .unwrap_or("这集四步都走完了。可以重来，或去下一集。");
        bar = bar.child(
            div()
                .mt(px(8.))
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(16.5))
                .text_color(p.dim)
                .when(console, |d| d.font_family("Consolas"))
                .child(hint),
        );

        if steps[3] {
            let field = self.input_row_as(
                p,
                Field::IntNote,
                "用一句话复述这一句的意思…",
                note_w,
                44.,
                cx,
            );
            bar = bar.child(
                div()
                    .mt(px(8.))
                    .flex()
                    .items_end()
                    .gap(px(8.))
                    .child(div().flex_1().min_w_0().child(field))
                    .child(
                        div()
                            .id("intensive-note-save")
                            .h(px(30.))
                            .px(px(12.))
                            .flex_none()
                            .rounded(px(if console { 0. } else { 6. }))
                            .border_1()
                            .border_color(p.line)
                            .bg(p.panel2)
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(crate::ui::fs(11.5))
                            .text_color(p.ink)
                            .cursor_pointer()
                            .child("存为笔记")
                            .on_click(cx.listener(|this, _, _, cx| this.intensive_save_note(cx))),
                    ),
            );
        }

        Some(bar)
    }
}
