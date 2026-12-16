use crate::app::*;
use crate::data::clock;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnimationExt, AnyElement, Context, Div, div, px};
impl AppState {
    pub(crate) fn mini_player(&self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(ep) = self.current_episode().cloned() else {
            return div().into_any_element();
        };
        let ratio = if self.library.live() {
            0.
        } else {
            (self.library.elapsed() / ep.seconds.max(1) as f32).clamp(0., 1.)
        };
        let title_line = if self.library.live() {
            format!(
                "正在收听 · {}",
                if self.library.live_name().is_empty() {
                    "电台".to_string()
                } else {
                    self.library.live_name().clone()
                }
            )
        } else {
            short(&ep.title, 30)
        };
        // 播控台：官方 html[data-theme="console"] .dock 拉成贴底全宽直角条
        // （left/right:0、radius:0、border-top:1px、bg=panel、padding 8/22/10、无阴影），
        // 行内 grid 为 minmax(0,1fr) auto auto auto / gap 16。
        if p.kind == Kind::Console {
            // 真壳 .mini-bar = 96：上 36 是当前句字幕，下 60 是 mini-main
            // （padding 8 22 / gap 16：封面 46 → 标题 12.5/600 + 副标 11 → 控制 30/36/30 → 轨 357 → 收起 28）。
            let cur = if self.library.live() {
                0.
            } else {
                self.library.elapsed()
            };
            let total = if self.library.live() { 0 } else { ep.seconds };
            let mono = "Consolas";
            // 借用稿子：这里每帧都跑，`.cues()` 会把整份上万词的稿子 clone 一遍。
            let line = self
                .cues_ref()
                .iter()
                .take_while(|c| c.t <= cur as f64)
                .last()
                .map(|c| c.en.clone())
                .unwrap_or_default();

            let step = |id: &'static str, icon: &'static str| {
                div()
                    .id(id)
                    .relative()
                    .size(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_wash(id, gpui::Hsla::from(p.line2), px(0.)),
                    )
                    .child(icons::icon(icon, 13., p.muted))
            };

            return div()
                .id("mini-player")
                .flex_none()
                .w_full()
                .h(px(96.))
                .bg(p.bg)
                .border_t_1()
                .border_color(p.line2)
                .flex()
                .flex_col()
                .child(
                    div()
                        .h(px(36.))
                        .flex_none()
                        .px(px(15.))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .child(
                            div()
                                .font_family(mono)
                                .text_size(px(11.))
                                .text_color(p.soft)
                                .overflow_hidden()
                                .child(if line.is_empty() {
                                    short(&ep.show, 40)
                                } else {
                                    short(&line, 96)
                                }),
                        ),
                )
                .child(
                    div()
                        .h(px(60.))
                        .flex_none()
                        .px(px(22.))
                        .py(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(16.))
                        .child(
                            div()
                                .id("mini-cover")
                                .size(px(46.))
                                .flex_none()
                                .border_1()
                                .border_color(p.line2)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.open_player(cx);
                                }))
                                .child(ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&ep.show),
                                    44.,
                                    &ep.slug,
                                    0.,
                                )),
                        )
                        .child(
                            div()
                                .id("mini-info")
                                .flex()
                                .flex_col()
                                .gap(px(4.))
                                .flex_1()
                                .min_w_0()
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.open_player(cx);
                                }))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .font_weight(gpui::FontWeight::SEMIBOLD)
                                        .text_color(p.bright)
                                        .overflow_hidden()
                                        .child(title_line.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .font_family(mono)
                                        .text_color(p.muted)
                                        .overflow_hidden()
                                        .child(format!("{} · {}", ep.show.to_uppercase(), ep.date)),
                                ),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(4.))
                                .flex_none()
                                .child(step("mini-prev", "skip_prev").on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.prev_episode();
                                        cx.notify();
                                    },
                                )))
                                .child(
                                    // 真壳 `.mini-player` 顺序是 prev / back15 / play / next，
                                    // back15 是「回退 15 秒」，此前漏移植（现在补上）。
                                    step("mini-back15", "back15").on_click(cx.listener(
                                        |this, _, _, cx| {
                                            this.skip_by(-15.);
                                            cx.notify();
                                        },
                                    )),
                                )
                                .child(
                                    div()
                                        .id("mini-toggle")
                                        .relative()
                                        .size(px(36.))
                                        .rounded_full()
                                        .bg(p.accent)
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(self.rt.motion().hover_wash(
                                            "mini-toggle",
                                            gpui::Hsla::from(p.bg).opacity(0.12),
                                            px(999.),
                                        ))
                                        .child(icons::icon(
                                            if self.library.playing() {
                                                "pause"
                                            } else {
                                                "play"
                                            },
                                            14.,
                                            p.on_accent,
                                        ))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.toggle_play();
                                            cx.notify();
                                        })),
                                )
                                .child(step("mini-next", "skip_next").on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.next_episode();
                                        cx.notify();
                                    },
                                ))),
                        )
                        .child(
                            div()
                                .w(px(357.))
                                .flex_none()
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(ui::meter_anim(
                                    self.rt.motion(),
                                    p,
                                    ratio,
                                    3.,
                                    "mini-meter-a",
                                ))
                                .child(
                                    div().flex().justify_end().child(
                                        div()
                                            .text_size(px(11.))
                                            .font_family(mono)
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} / {}",
                                                clock(cur),
                                                clock(total as f32)
                                            )),
                                    ),
                                ),
                        )
                        .child(
                            div()
                                .id("mini-open")
                                .relative()
                                .size(px(28.))
                                .flex_none()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(self.rt.motion().hover_wash(
                                    "mini-open",
                                    gpui::Hsla::from(p.line2),
                                    px(0.),
                                ))
                                .child(icons::icon("chevron_down", 14., p.dim))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.player_open_mut() = false;
                                    cx.notify();
                                })),
                        ),
                )
                .into_any_element();
        }
        div()
            .id("mini-player")
            .absolute()
            .right(px(28.))
            .bottom(px(22.))
            .w(px(360.))
            .rounded(p.r(10.))
            .bg(p.panel)
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("mini-player", p.hair(), p.line),
            )
            .shadow(if !p.sharp {
                vec![gpui::BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(28.))]
            } else {
                Vec::new()
            })
            .cursor_pointer()
            .on_click(cx.listener(|this, _, _, cx| {
                this.open_player(cx);
            }))
            .child(self.rt.motion().hover_probe("mini-player", "mini-player"))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(12.))
                    .py(px(10.))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        40.,
                        &ep.slug,
                        5.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .font_family(p.font())
                                    .overflow_hidden()
                                    .child(title_line.clone()),
                            ),
                    )
                    .child(
                        div()
                            .id("mini-toggle")
                            .size(px(30.))
                            .rounded_full()
                            .bg(p.ink)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon(
                                if self.library.playing() {
                                    "pause"
                                } else {
                                    "play"
                                },
                                13.,
                                p.bg,
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            })),
                    ),
            )
            .child(div().px(px(12.)).pb(px(8.)).child(ui::meter_anim(
                self.rt.motion(),
                p,
                ratio,
                2.,
                "mini-meter-b",
            )))
            .into_any_element()
    }
    pub(crate) fn toast_layer(&self, p: &Palette) -> Option<Div> {
        self.ui.toast().as_ref().map(|msg| {
            div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .flex()
                .justify_center()
                .items_end()
                .pb(px(96.))
                .child(
                    div()
                        .px(px(16.))
                        .py(px(9.))
                        .rounded_full()
                        .bg(p.ink)
                        .text_color(p.bg)
                        .text_size(px(12.))
                        .shadow(vec![
                            gpui::BoxShadow::new(px(0.), px(6.), p.shadow().into())
                                .blur_radius(px(18.)),
                        ])
                        .child(msg.clone())
                        .with_animation(
                            ("toast-in", self.ui.toast_gen()),
                            gpui::Animation::new(std::time::Duration::from_millis(220))
                                .with_easing(gpui::ease_out_quint()),
                            |el, t| el.opacity(t).relative().bottom(px(10.0 * (1.0 - t))),
                        ),
                )
        })
    }
}
