//! 自定义主题文字稿骨架：`split` / `focus` / `paper`（`flow` 走原 `reader_full`）。
//!
//! 与内置逐句稿的虚拟化长列不同，这里直接按主题声明的骨架给出三种明显不同的
//! 页面结构：左右分栏、窄栏大字专注、纸页文档；只消费语义令牌与自定义字体。

use crate::app::{AppState, Page};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{AnyElement, BoxShadow, Context, Div, FontWeight, Window, div, px};
use mt_core::theme::TranscriptArchetype;

impl AppState {
    /// 自定义文字稿入口：按 `layout.transcript` 选择结构。
    pub(crate) fn reader_arch_transcript(
        &mut self,
        p: &Palette,
        window: &Window,
        ep: &Episode,
        kind: TranscriptArchetype,
        cx: &mut Context<Self>,
    ) -> Div {
        match kind {
            TranscriptArchetype::Split => self.reader_arch_split(p, window, ep, cx),
            TranscriptArchetype::Focus => self.reader_arch_focus(p, window, ep, cx),
            TranscriptArchetype::Paper => self.reader_arch_paper(p, window, ep, cx),
            TranscriptArchetype::Flow => self.reader_arch_focus(p, window, ep, cx),
        }
    }

    fn arch_back(&self, p: &Palette, cx: &mut Context<Self>) -> gpui::Stateful<Div> {
        self.rt.motion().hover_fade(
            "arch-ts-back",
            crate::theme::tokens::clear(),
            crate::theme::tokens::clear(),
            p.muted,
            p.ink,
        )(
            div()
                .id("arch-ts-back")
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(30.))
                .px(px(8.))
                .rounded(p.r(8.))
                .text_size(crate::ui::fs(11.5))
                .text_color(p.muted)
                .cursor_pointer()
                .child("←")
                .child("主页"),
        )
        .on_click(cx.listener(|this, _, _, cx| {
            *this.ui.page_mut() = Page::Home;
            cx.notify();
        }))
    }

    fn arch_header_actions(&self, p: &Palette, window: &Window, cx: &mut Context<Self>) -> Div {
        let mut row = div().flex().items_center().gap(px(8.));
        if p.skeleton
            .is_some_and(|s| s.player != mt_core::theme::PlayerArchetype::Dock)
        {
            row = row.child(
                div()
                    .id("arch-ts-open-player")
                    .flex()
                    .items_center()
                    .gap(px(5.))
                    .h(px(28.))
                    .px(px(10.))
                    .rounded(p.r(14.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.soft)
                    .cursor_pointer()
                    .child(icons::icon("play", 11., p.soft))
                    .child("播放器")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = true;
                        cx.notify();
                    })),
            );
        }
        row = row.child(
            div()
                .id("arch-ts-bilingual")
                .h(px(28.))
                .px(px(10.))
                .flex()
                .items_center()
                .rounded(p.r(14.))
                .border_1()
                .border_color(if self.prefs.bilingual() {
                    p.accent
                } else {
                    p.line
                })
                .text_size(crate::ui::fs(11.))
                .text_color(if self.prefs.bilingual() {
                    p.accent_ink
                } else {
                    p.muted
                })
                .cursor_pointer()
                .child(if self.prefs.bilingual() {
                    "双语"
                } else {
                    "原文"
                })
                .on_click(cx.listener(|this, _, _, cx| {
                    let on = this.prefs.bilingual();
                    *this.prefs.bilingual_mut() = !on;
                    cx.notify();
                })),
        );
        row.child(self.win_ctl_app(
            p,
            (
                "arch-ts-win-mini",
                "arch-ts-win-min",
                "arch-ts-win-max",
                "arch-ts-win-close",
            ),
            false,
            window,
            cx,
        ))
    }

    fn arch_header(
        &self,
        p: &Palette,
        window: &Window,
        cx: &mut Context<Self>,
        label: String,
    ) -> Div {
        div()
            .h(px(50.))
            .flex_none()
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .px(px(16.))
            .bg(p.bg)
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(self.arch_back(p, cx))
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked(&label)),
                    ),
            )
            .child(self.arch_header_actions(p, window, cx))
    }

    fn arch_cue_data(&self) -> Vec<(f64, String, Option<String>)> {
        self.cues_ref()
            .iter()
            .map(|c| (c.t, c.en.clone(), c.zh.clone()))
            .collect()
    }

    fn arch_active_index(&self, cues: &[(f64, String, Option<String>)]) -> Option<usize> {
        let t = self.library.elapsed() as f64;
        cues.iter().rposition(|c| c.0 <= t)
    }

    fn arch_cover(&self, p: &Palette, ep: &Episode, size: f32, radius: f32) -> Div {
        div()
            .flex_none()
            .when(p.shadow_strength > 0., |d| {
                d.shadow(vec![
                    BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(26.)),
                ])
            })
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                size,
                &ep.slug,
                radius,
            ))
    }

    fn arch_play_round(
        &self,
        p: &Palette,
        size: f32,
        id: &'static str,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let playing = self.library.playing();
        div()
            .id(id)
            .size(px(size))
            .rounded_full()
            .flex()
            .items_center()
            .justify_center()
            .bg(p.accent)
            .cursor_pointer()
            .child(icons::icon(
                if playing { "pause" } else { "play" },
                size * 0.4,
                p.on_accent,
            ))
            .on_click(cx.listener(|this, _, _, cx| {
                this.toggle_play();
                cx.notify();
            }))
    }

    fn arch_skip(
        &self,
        p: &Palette,
        id: &'static str,
        label: &'static str,
        delta: f32,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        div()
            .id(id)
            .h(px(32.))
            .px(px(12.))
            .flex()
            .items_center()
            .justify_center()
            .rounded(p.r(16.))
            .border_1()
            .border_color(p.line)
            .font_family(p.font_mono())
            .text_size(crate::ui::fs(10.5))
            .text_color(p.soft)
            .cursor_pointer()
            .child(label)
            .on_click(cx.listener(move |this, _, _, cx| {
                this.skip_by(delta);
                cx.notify();
            }))
    }

    fn arch_ts_progress(&self, p: &Palette, ep: &Episode) -> Div {
        let duration = ep.seconds.max(1) as f32;
        let elapsed = self.library.elapsed();
        let ratio = (elapsed / duration).clamp(0., 1.);
        div()
            .flex()
            .flex_col()
            .gap(px(5.))
            .w_full()
            .child(ui::meter(p, ratio, 4.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.muted)
                    .child(clock(elapsed))
                    .child(clock((duration - elapsed).max(0.))),
            )
    }

    fn arch_transport(
        &self,
        p: &Palette,
        cx: &mut Context<Self>,
        id: &'static str,
        play_size: f32,
    ) -> Div {
        div()
            .flex()
            .items_center()
            .gap(px(12.))
            .child(self.arch_skip(p, "arch-ts-b15", "−15″", -15., cx))
            .child(self.arch_play_round(p, play_size, id, cx))
            .child(self.arch_skip(p, "arch-ts-f30", "+30″", 30., cx))
    }

    /// 左右分栏：左固定封面与控制台，右逐句稿。
    fn reader_arch_split(
        &mut self,
        p: &Palette,
        window: &Window,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let cues = self.arch_cue_data();
        let active = self.arch_active_index(&cues);
        let bilingual = self.prefs.bilingual();
        let cover_r = if p.sharp { 0. } else { p.radius.unwrap_or(14.) };

        let left = div()
            .w(px(350.))
            .flex_none()
            .flex()
            .flex_col()
            .gap(px(14.))
            .p(px(26.))
            .bg(p.panel)
            .border_r_1()
            .border_color(p.line)
            .child(self.arch_cover(p, ep, 156., cover_r))
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.accent_ink)
                    .child(ui::tracked(&ep.show.to_uppercase())),
            )
            .child(
                div()
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(23.))
                    .line_height(crate::ui::fs(30.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child(ep.title.clone()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(format!("{} · {}", ep.date, duration_label(ep.seconds))),
            )
            .child(div().h(px(4.)).flex_none())
            .child(self.arch_ts_progress(p, ep))
            .child(self.arch_transport(p, cx, "arch-ts-play", 46.));

        let mut list = div().flex().flex_col().w_full();
        for (i, (t, en, zh)) in cues.iter().enumerate() {
            let is_active = active == Some(i);
            let at = *t as f32;
            let mut row = div()
                .id(("arch-ts-split", i))
                .relative()
                .flex()
                .items_start()
                .gap(px(14.))
                .px(px(14.))
                .py(px(11.))
                .rounded(if p.sharp { px(0.) } else { px(8.) })
                .border_b_1()
                .border_color(p.line2)
                .when(is_active, |d| {
                    d.bg(p.accent.opacity(0.08)).child(
                        div()
                            .absolute()
                            .left_0()
                            .top(px(8.))
                            .bottom(px(8.))
                            .w(px(2.))
                            .bg(p.accent),
                    )
                })
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.set_elapsed(at);
                    cx.notify();
                }))
                .child(
                    div()
                        .w(px(48.))
                        .flex_none()
                        .font_family(p.font_mono())
                        .text_size(crate::ui::fs(10.))
                        .text_color(if is_active { p.accent_ink } else { p.dim })
                        .child(clock(*t as f32)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w(px(0.))
                        .gap(px(4.))
                        .child(
                            div()
                                .font_family(p.font_body())
                                .text_size(crate::ui::fs(14.5))
                                .line_height(crate::ui::fs(24.))
                                .text_color(if is_active { p.ink } else { p.soft })
                                .child(en.clone()),
                        )
                        .when(
                            bilingual && zh.as_deref().is_some_and(|z| !z.is_empty()),
                            |d| {
                                d.child(
                                    div()
                                        .text_size(crate::ui::fs(12.))
                                        .line_height(crate::ui::fs(19.))
                                        .text_color(p.muted)
                                        .child(zh.clone().unwrap_or_default()),
                                )
                            },
                        ),
                );
            if is_active {
                row = row.child(
                    div()
                        .w(px(16.))
                        .flex_none()
                        .flex()
                        .justify_center()
                        .child(icons::icon("speaker", 12., p.accent_ink)),
                );
            }
            list = list.child(row);
        }
        if cues.is_empty() {
            list = list.child(
                div()
                    .py(px(40.))
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.dim)
                    .child("暂无文字稿"),
            );
        }

        let right = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .min_h(px(0.))
            .child(
                div()
                    .h(px(46.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_between()
                    .px(px(24.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked(&format!("TRANSCRIPT · {} 句", cues.len()))),
                    )
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.dim)
                            .child(clock(self.library.elapsed())),
                    ),
            )
            .child(
                div()
                    .id("arch-ts-split-scroll")
                    .flex_1()
                    .min_h(px(0.))
                    .overflow_y_scroll()
                    .child(
                        div()
                            .flex()
                            .justify_center()
                            .px(px(22.))
                            .py(px(10.))
                            .child(div().w_full().max_w(px(760.)).child(list)),
                    ),
            );

        div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .min_h(px(0.))
            .bg(p.bg)
            .child(self.arch_header(p, window, cx, "TRANSCRIPT".to_string()))
            .child(div().flex().flex_1().min_h(px(0.)).child(left).child(right))
    }

    /// 窄栏大字专注：隐藏时间列，只留居中大字正文与极简顶栏。
    fn reader_arch_focus(
        &mut self,
        p: &Palette,
        window: &Window,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let cues = self.arch_cue_data();
        let active = self.arch_active_index(&cues);
        let bilingual = self.prefs.bilingual();
        let duration = ep.seconds.max(1) as f32;
        let ratio = (self.library.elapsed() / duration).clamp(0., 1.);

        let mut list = div().flex().flex_col().gap(px(26.)).w_full();
        for (i, (t, en, zh)) in cues.iter().enumerate() {
            let is_active = active == Some(i);
            let at = *t as f32;
            list = list.child(
                div()
                    .id(("arch-ts-focus", i))
                    .flex()
                    .flex_col()
                    .gap(px(7.))
                    .when(is_active, |d| {
                        d.child(div().w(px(28.)).h(px(2.)).bg(p.accent))
                    })
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(9.5))
                            .text_color(if is_active { p.accent_ink } else { p.dim })
                            .child(clock(*t as f32)),
                    )
                    .child(
                        div()
                            .font_family(p.font_body())
                            .text_size(crate::ui::fs(21.))
                            .line_height(crate::ui::fs(35.))
                            .text_color(if is_active { p.ink } else { p.muted })
                            .child(en.clone()),
                    )
                    .when(
                        bilingual && zh.as_deref().is_some_and(|z| !z.is_empty()),
                        |d| {
                            d.child(
                                div()
                                    .text_size(crate::ui::fs(14.))
                                    .line_height(crate::ui::fs(24.))
                                    .text_color(p.muted)
                                    .child(zh.clone().unwrap_or_default()),
                            )
                        },
                    ),
            );
        }
        if cues.is_empty() {
            list = list.child(
                div()
                    .py(px(40.))
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.dim)
                    .child("暂无文字稿"),
            );
        }

        let top_line = div()
            .h(px(3.))
            .w_full()
            .flex_none()
            .bg(p.line2)
            .child(div().h_full().w(gpui::relative(ratio)).bg(p.accent));

        let header = div()
            .h(px(50.))
            .flex_none()
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .px(px(20.))
            .child(self.arch_back(p, cx))
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .text_align(gpui::TextAlign::Center)
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.dim)
                    .overflow_hidden()
                    .child(format!("{} — {}", ep.show, ep.title)),
            )
            .child(self.arch_header_actions(p, window, cx));

        let intro = div()
            .flex()
            .flex_col()
            .gap(px(8.))
            .pb(px(12.))
            .mb(px(6.))
            .border_b_1()
            .border_color(p.line2)
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.accent_ink)
                    .child(ui::tracked(&ep.show.to_uppercase())),
            )
            .child(
                div()
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(30.))
                    .line_height(crate::ui::fs(38.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child(ep.title.clone()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(format!("{} · {}", ep.date, duration_label(ep.seconds))),
            );

        div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .min_h(px(0.))
            .bg(p.bg)
            .child(top_line)
            .child(header)
            .child(
                div()
                    .id("arch-ts-focus-scroll")
                    .flex_1()
                    .min_h(px(0.))
                    .overflow_y_scroll()
                    .child(
                        div()
                            .flex()
                            .justify_center()
                            .px(px(24.))
                            .py(px(42.))
                            .child(div().w_full().max_w(px(560.)).child(intro).child(list)),
                    ),
            )
    }

    /// 纸页文档：整张带边框/阴影的文稿纸，衬线正文 + 刊头。
    fn reader_arch_paper(
        &mut self,
        p: &Palette,
        window: &Window,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let cues = self.arch_cue_data();
        let active = self.arch_active_index(&cues);
        let bilingual = self.prefs.bilingual();
        let paper_r = if p.sharp { 0. } else { p.radius.unwrap_or(4.) };

        let mut list = div().flex().flex_col().w_full();
        for (i, (t, en, zh)) in cues.iter().enumerate() {
            let is_active = active == Some(i);
            let at = *t as f32;
            list = list.child(
                div()
                    .id(("arch-ts-paper", i))
                    .relative()
                    .flex()
                    .items_start()
                    .gap(px(16.))
                    .py(px(10.))
                    .pl(px(8.))
                    .cursor_pointer()
                    .when(is_active, |d| {
                        d.bg(p.accent.opacity(0.06)).child(
                            div()
                                .absolute()
                                .left_0()
                                .top(px(8.))
                                .bottom(px(8.))
                                .w(px(2.))
                                .bg(p.accent),
                        )
                    })
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .w(px(42.))
                            .flex_none()
                            .pt(px(3.))
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(9.5))
                            .text_color(if is_active { p.accent_ink } else { p.dim })
                            .child(clock(*t as f32)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family(p.font_body())
                                    .text_size(crate::ui::fs(16.))
                                    .line_height(crate::ui::fs(29.))
                                    .text_color(if is_active { p.ink } else { p.soft })
                                    .child(en.clone()),
                            )
                            .when(
                                bilingual && zh.as_deref().is_some_and(|z| !z.is_empty()),
                                |d| {
                                    d.child(
                                        div()
                                            .font_family(p.font_body())
                                            .text_size(crate::ui::fs(12.5))
                                            .line_height(crate::ui::fs(21.))
                                            .text_color(p.muted)
                                            .child(zh.clone().unwrap_or_default()),
                                    )
                                },
                            ),
                    ),
            );
        }
        if cues.is_empty() {
            list = list.child(
                div()
                    .py(px(40.))
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.dim)
                    .child("暂无文字稿"),
            );
        }

        let masthead = div()
            .flex()
            .flex_col()
            .items_center()
            .gap(px(8.))
            .pb(px(18.))
            .mb(px(14.))
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.muted)
                    .child(ui::tracked("TRANSCRIPT")),
            )
            .child(
                div()
                    .text_align(gpui::TextAlign::Center)
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(32.))
                    .line_height(crate::ui::fs(40.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child(ep.title.clone()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.5))
                    .text_color(p.muted)
                    .child(format!("{} · {} · {} 句", ep.show, ep.date, cues.len())),
            );

        let paper = div()
            .relative()
            .overflow_hidden()
            .w_full()
            .max_w(px(760.))
            .flex()
            .flex_col()
            .px(px(56.))
            .py(px(44.))
            .rounded(px(paper_r))
            .bg(p.card_fill())
            .border_1()
            .border_color(p.card_line())
            .child(p.card_material())
            .when(p.shadow_strength > 0., |d| {
                d.shadow(vec![
                    BoxShadow::new(px(0.), px(14.), p.shadow().into()).blur_radius(px(40.)),
                ])
            })
            .child(masthead)
            .child(list)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .mt(px(18.))
                    .pt(px(16.))
                    .border_t_1()
                    .border_color(p.line2)
                    .child(self.arch_ts_progress(p, ep))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(self.arch_transport(p, cx, "arch-ts-paper-play", 40.)),
                    ),
            );

        div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .min_h(px(0.))
            .bg(p.bg)
            .child(self.arch_header(p, window, cx, "PAPER".to_string()))
            .child(
                div()
                    .id("arch-ts-paper-scroll")
                    .flex_1()
                    .min_h(px(0.))
                    .overflow_y_scroll()
                    .child(
                        div()
                            .flex()
                            .justify_center()
                            .px(px(28.))
                            .py(px(32.))
                            .child(paper),
                    ),
            )
    }

    #[allow(dead_code)]
    fn arch_any(el: Div) -> AnyElement {
        el.into_any_element()
    }
}
