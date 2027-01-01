//! 自定义主题播放器骨架：`stage` / `split` / `minimal`（`dock` 复用原播放器条）。

use crate::app::{AppState, clock_short};
use crate::data::Episode;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::prelude::*;
use gpui::{BoxShadow, Context, Div, FontWeight, div, px};

impl AppState {
    fn arch_play_btn(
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
            .on_click(cx.listener(|this, _, _, cx| {
                this.toggle_play();
                cx.notify();
            }))
            .child(icons::icon(
                if playing { "pause" } else { "play" },
                size * 0.4,
                p.on_accent,
            ))
    }

    fn arch_skip_btn(
        &self,
        p: &Palette,
        id: &'static str,
        label: &str,
        delta: f32,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        div()
            .id(id)
            .h(px(36.))
            .px(px(14.))
            .flex()
            .items_center()
            .justify_center()
            .rounded(p.r(18.))
            .border_1()
            .border_color(p.line)
            .font_family(p.font_mono())
            .text_size(crate::ui::fs(11.))
            .text_color(p.soft)
            .cursor_pointer()
            .child(label.to_string())
            .on_click(cx.listener(move |this, _, _, cx| {
                this.skip_by(delta);
                cx.notify();
            }))
    }

    fn arch_close_btn(&self, p: &Palette, cx: &mut Context<Self>) -> gpui::Stateful<Div> {
        div()
            .id("arch-player-close")
            .flex()
            .items_center()
            .gap(px(5.))
            .h(px(32.))
            .px(px(12.))
            .rounded(p.r(16.))
            .border_1()
            .border_color(p.line)
            .text_size(crate::ui::fs(11.5))
            .text_color(p.muted)
            .cursor_pointer()
            .child(icons::icon("x", 12., p.muted))
            .child("收起")
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.player_open_mut() = false;
                cx.notify();
            }))
    }

    fn arch_progress(&self, p: &Palette, ep: &Episode) -> Div {
        let duration = ep.seconds.max(1) as f32;
        let elapsed = self.library.elapsed();
        let ratio = (elapsed / duration).clamp(0., 1.);
        div()
            .flex()
            .flex_col()
            .gap(px(6.))
            .w_full()
            .child(ui::meter(p, ratio, 4.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.muted)
                    .child(clock_short(elapsed))
                    .child(clock_short((duration - elapsed).max(0.))),
            )
    }

    /// 居中舞台：大封面 + 大标题 + 大控制。
    pub(super) fn player_arch_stage(
        &mut self,
        p: &Palette,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let cover_r = if p.sharp {
            0.
        } else {
            p.card_radius.unwrap_or(p.radius.unwrap_or(18.))
        };
        let cover = div()
            .rounded(px(cover_r))
            .when(p.shadow_strength > 0., |d| {
                d.shadow(vec![
                    BoxShadow::new(px(0.), px(18.), p.shadow().into()).blur_radius(px(44.)),
                ])
            })
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                280.,
                &ep.slug,
                cover_r,
            ));
        let top = div()
            .h(px(56.))
            .flex_shrink_0()
            .px(px(24.))
            .flex()
            .items_center()
            .justify_between()
            .child(self.arch_close_btn(p, cx))
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.accent_ink)
                    .child(ui::tracked("NOW PLAYING")),
            );
        let transport = div()
            .flex()
            .items_center()
            .gap(px(18.))
            .child(self.arch_skip_btn(p, "arch-stage-b15", "−15″", -15., cx))
            .child(self.arch_play_btn(p, 62., "arch-stage-play", cx))
            .child(self.arch_skip_btn(p, "arch-stage-f30", "+30″", 30., cx));
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .bg(p.bg)
            .flex()
            .flex_col()
            .child(top)
            .child(
                div()
                    .flex_1()
                    .min_h_0()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(16.))
                    .px(px(24.))
                    .pb(px(28.))
                    .child(cover)
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.accent_ink)
                            .child(ep.show.to_uppercase()),
                    )
                    .child(
                        div()
                            .max_w(px(660.))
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
                            .child(format!(
                                "{} · {}",
                                ep.date,
                                crate::data::duration_label(ep.seconds)
                            )),
                    )
                    .child(
                        div()
                            .w_full()
                            .max_w(px(540.))
                            .mt(px(8.))
                            .child(self.arch_progress(p, ep)),
                    )
                    .child(transport),
            )
    }

    /// 左右分栏：左封面信息与控制 + 右文字稿预览。
    pub(super) fn player_arch_split(
        &mut self,
        p: &Palette,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let elapsed = self.library.elapsed();
        let cues: Vec<(f32, String, Option<String>)> = {
            let all = self.cues_ref();
            if all.is_empty() {
                Vec::new()
            } else {
                let at = all.iter().rposition(|c| c.t as f32 <= elapsed).unwrap_or(0);
                all.iter()
                    .skip(at.saturating_sub(2))
                    .take(8)
                    .map(|c| (c.t as f32, c.en.clone(), c.zh.clone()))
                    .collect()
            }
        };
        let cover_r = if p.sharp { 0. } else { p.radius.unwrap_or(14.) };
        let mut cue_list = div().flex().flex_col().w_full();
        if cues.is_empty() {
            cue_list = cue_list.child(
                div()
                    .py(px(32.))
                    .text_size(crate::ui::fs(12.))
                    .text_color(p.dim)
                    .child("暂无文字稿"),
            );
        } else {
            for (i, (t, en, zh)) in cues.iter().enumerate() {
                let active = (*t - elapsed).abs() < 6.;
                let at = *t;
                cue_list = cue_list.child(
                    div()
                        .id(("arch-cue", i))
                        .relative()
                        .flex()
                        .items_start()
                        .gap(px(12.))
                        .py(px(10.))
                        .pl(px(12.))
                        .border_b_1()
                        .border_color(p.line2)
                        .when(active, |d| {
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
                                .w(px(52.))
                                .flex_none()
                                .font_family(p.font_mono())
                                .text_size(crate::ui::fs(10.))
                                .text_color(if active { p.accent_ink } else { p.dim })
                                .child(clock_short(*t)),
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
                                        .text_size(crate::ui::fs(13.))
                                        .line_height(crate::ui::fs(20.))
                                        .text_color(if active { p.ink } else { p.soft })
                                        .child(en.clone()),
                                )
                                .when(zh.as_deref().is_some_and(|z| !z.is_empty()), |d| {
                                    d.child(
                                        div()
                                            .text_size(crate::ui::fs(11.5))
                                            .line_height(crate::ui::fs(18.))
                                            .text_color(p.muted)
                                            .child(zh.clone().unwrap_or_default()),
                                    )
                                }),
                        ),
                );
            }
        }
        let left = div()
            .w(px(420.))
            .flex_shrink_0()
            .flex()
            .flex_col()
            .justify_center()
            .gap(px(14.))
            .p(px(32.))
            .bg(p.panel)
            .border_r_1()
            .border_color(p.line)
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                200.,
                &ep.slug,
                cover_r,
            ))
            .child(
                div()
                    .font_family(p.font_mono())
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.accent_ink)
                    .child(ep.show.to_uppercase()),
            )
            .child(
                div()
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(24.))
                    .line_height(crate::ui::fs(31.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child(ep.title.clone()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(format!(
                        "{} · {}",
                        ep.date,
                        crate::data::duration_label(ep.seconds)
                    )),
            )
            .child(self.arch_progress(p, ep))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .child(self.arch_skip_btn(p, "arch-split-b15", "−15″", -15., cx))
                    .child(self.arch_play_btn(p, 52., "arch-split-play", cx))
                    .child(self.arch_skip_btn(p, "arch-split-f30", "+30″", 30., cx)),
            );
        let right = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .min_h(px(0.))
            .child(
                div()
                    .h(px(54.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_between()
                    .px(px(20.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("TRANSCRIPT")),
                    )
                    .child(self.arch_close_btn(p, cx)),
            )
            .child(
                div()
                    .flex_1()
                    .min_h(px(0.))
                    .overflow_hidden()
                    .px(px(14.))
                    .py(px(10.))
                    .child(cue_list),
            );
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .bg(p.bg)
            .flex()
            .child(left)
            .child(right)
    }

    /// 极简窄卡：居中一张小卡片 + 单行进度 + 运输键。
    pub(super) fn player_arch_minimal(
        &mut self,
        p: &Palette,
        ep: &Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let cover_r = if p.sharp { 0. } else { p.radius.unwrap_or(8.) };
        let card = div()
            .relative()
            .overflow_hidden()
            .w_full()
            .max_w(px(460.))
            .p(p.card_pad())
            .flex()
            .flex_col()
            .gap(px(14.))
            .rounded(p.card_r())
            .bg(p.card_fill())
            .border_1()
            .border_color(p.card_line())
            .child(p.card_material())
            .when(p.shadow_strength > 0., |d| {
                d.shadow(vec![
                    BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(30.)),
                ])
            })
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        56.,
                        &ep.slug,
                        cover_r,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.5))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(format!(
                                        "{} · {}",
                                        ep.show,
                                        crate::data::duration_label(ep.seconds)
                                    )),
                            ),
                    )
                    .child(self.arch_play_btn(p, 44., "arch-min-play", cx)),
            )
            .child(self.arch_progress(p, ep))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(self.arch_skip_btn(p, "arch-min-b15", "−15″", -15., cx))
                            .child(self.arch_skip_btn(p, "arch-min-f30", "+30″", 30., cx)),
                    )
                    .child(self.arch_close_btn(p, cx)),
            );
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .bg(p.bg.opacity(0.94))
            .flex()
            .items_center()
            .justify_center()
            .px(px(20.))
            .child(card)
    }
}
