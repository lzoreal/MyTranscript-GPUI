use crate::app::*;
use crate::data::clock;
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnimationExt, AnyElement, Context, Div, div, px};
impl AppState {
    /// 迷你播放器整条淡入：id 用「可见世代」而不是单集 id，切集时不会整条闪出重播。
    fn mini_enter<E>(&self, el: E) -> AnyElement
    where
        E: gpui::IntoElement + gpui::Styled + 'static,
    {
        let generation = self.ui.mini_gen();
        el.with_animation(
            ("mini-in", generation),
            gpui::Animation::new(crate::motion::anim_dur(crate::motion::MINI_ENTER_MS))
                .with_easing(gpui::ease_out_quint()),
            |el, t| el.opacity(t),
        )
        .into_any_element()
    }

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
            let base = if self.library.live_name().is_empty() {
                "电台".to_string()
            } else {
                self.library.live_name().clone()
            };
            match self.radio_now() {
                Some(n) if !n.title.trim().is_empty() => {
                    format!("{base} · {}", short(&n.title, 24))
                }
                _ => format!("正在收听 · {base}"),
            }
        } else {
            short(&ep.title, 30)
        };
        // 播控台：官方 `html[data-theme="console"] .dock` 拉成贴底全宽直角条
        // （left/right:0、radius:0、border-top:1px、bg=dock2、padding 10/22、无阴影），
        // 行内 grid 为 minmax(0,1fr) auto auto auto / gap 16。
        // 早先误把 `body.player-open .pbar` 当成「当前句字幕条」，普通页面因此多出
        // 36px 高亮句区、底栏被顶到 96px 把页面下沿挤出视口——真壳没有这条。
        if p.kind == Kind::Console {
            let cur = if self.library.live() {
                0.
            } else {
                self.library.elapsed()
            };
            let total = if self.library.live() { 0 } else { ep.seconds };
            let mono = "Consolas";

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

            return self.mini_enter(
                div()
                    .id("mini-player")
                    .flex_none()
                    .w_full()
                    .px(px(22.))
                    .pt(px(8.))
                    .pb(px(10.))
                    .bg(p.panel)
                    .border_t_1()
                    .border_color(p.line)
                    .flex()
                    .items_center()
                    .gap(px(16.))
                    .child(
                        div()
                            .id("mini-cover")
                            .size(px(48.))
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
                                46.,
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
                                    .text_size(crate::ui::fs(13.5))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .whitespace_nowrap()
                                    .child(title_line.clone()),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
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
                                div()
                                    .id("mini-toggle")
                                    .relative()
                                    .size(px(44.))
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
                                        16.,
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
                    .child(self.mini_mute(p, cx, "mini-console"))
                    .child(
                        div()
                            .w(px(357.))
                            .h(px(48.))
                            .flex_none()
                            .flex()
                            .flex_col()
                            .justify_center()
                            .gap(px(10.))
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
                                        .text_size(crate::ui::fs(11.))
                                        .font_family(mono)
                                        .text_color(p.dim)
                                        .child(format!("{} / {}", clock(cur), clock(total as f32))),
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
            );
        }
        // 监控美学真壳 `.dock` / `.mini-player`：贴底居中的宽条（≤1160），
        // 方角 + #334039 框 + 红色方形播放键与光晕、红色细进度条，位于底栏上方。
        if p.pack == crate::theme::Pack::Surveillance {
            let cur = if self.library.live() {
                0.
            } else {
                self.library.elapsed()
            };
            let total = if self.library.live() { 0 } else { ep.seconds };
            let mono = "Consolas";
            let edge = crate::theme::tokens::fixed_rgba_334039ff();
            let step = |id: &'static str, icon: &'static str| {
                div()
                    .id(id)
                    .relative()
                    .size(px(28.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_wash(id, gpui::Hsla::from(p.wash()), px(0.)),
                    )
                    .child(icons::icon(icon, 13., p.muted))
            };
            return self.mini_enter(
                div()
                    .flex_none()
                    .w_full()
                    .flex()
                    .justify_center()
                    .px(px(20.))
                    .pb(px(12.))
                    .child(
                        div()
                            .id("mini-player")
                            .flex()
                            .items_center()
                            .gap(px(16.))
                            .w_full()
                            .max_w(px(if self.ui.page() == crate::app::Page::Reader {
                                880.
                            } else {
                                1160.
                            }))
                            .px(px(18.))
                            .py(px(10.))
                            .border_1()
                            .border_color(edge)
                            .bg(crate::theme::tokens::fixed_rgba_0a0e0cff())
                            .shadow(vec![
                                gpui::BoxShadow::new(
                                    px(0.),
                                    px(0.),
                                    gpui::Hsla::from(p.accent.opacity(0.24)),
                                )
                                .blur_radius(px(34.))
                                .spread_radius(px(-16.)),
                            ])
                            .child(
                                div()
                                    .id("mini-cover")
                                    .size(px(48.))
                                    .flex_none()
                                    .border_1()
                                    .border_color(p.line)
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
                                        46.,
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
                                            .text_size(crate::ui::fs(13.))
                                            .font_weight(gpui::FontWeight::MEDIUM)
                                            .text_color(p.bright)
                                            .overflow_hidden()
                                            .whitespace_nowrap()
                                            .child(title_line.clone()),
                                    )
                                    .child(
                                        div()
                                            .font_family(mono)
                                            .text_size(crate::ui::fs(10.5))
                                            .text_color(p.muted)
                                            .overflow_hidden()
                                            .whitespace_nowrap()
                                            .child(format!(
                                                "{} · {}",
                                                ep.show.to_uppercase(),
                                                ep.date
                                            )),
                                    ),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(2.))
                                    .flex_none()
                                    .child(step("mini-prev", "skip_prev").on_click(cx.listener(
                                        |this, _, _, cx| {
                                            this.prev_episode();
                                            cx.notify();
                                        },
                                    )))
                                    .child(
                                        div()
                                            .id("mini-toggle")
                                            .relative()
                                            .size(px(42.))
                                            .bg(p.accent)
                                            .flex()
                                            .items_center()
                                            .justify_center()
                                            .cursor_pointer()
                                            .shadow(vec![
                                                gpui::BoxShadow::new(
                                                    px(0.),
                                                    px(0.),
                                                    gpui::Hsla::from(p.accent.opacity(0.5)),
                                                )
                                                .blur_radius(px(16.)),
                                            ])
                                            .child(self.rt.motion().hover_wash(
                                                "mini-toggle",
                                                gpui::Hsla::from(p.bg).opacity(0.14),
                                                px(0.),
                                            ))
                                            .child(icons::icon(
                                                if self.library.playing() {
                                                    "pause"
                                                } else {
                                                    "play"
                                                },
                                                16.,
                                                crate::theme::tokens::white_solid(),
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
                            .child(self.mini_mute(p, cx, "mini-surv"))
                            .child(
                                div()
                                    .flex_none()
                                    .w(px(if self.ui.page() == crate::app::Page::Reader {
                                        360.
                                    } else {
                                        520.
                                    }))
                                    .min_w(px(180.))
                                    .flex()
                                    .flex_col()
                                    .justify_center()
                                    .gap(px(9.))
                                    .child(ui::meter_anim(
                                        self.rt.motion(),
                                        p,
                                        ratio,
                                        3.,
                                        "mini-meter-s",
                                    ))
                                    .child(
                                        div().flex().justify_end().child(
                                            div()
                                                .font_family(mono)
                                                .text_size(crate::ui::fs(10.5))
                                                .text_color(p.muted)
                                                .child(format!(
                                                    "{} / {}",
                                                    clock(cur),
                                                    clock(total as f32)
                                                )),
                                        ),
                                    ),
                            ),
                    ),
            );
        }
        // 右下角悬浮药丸：位置保持不动，皮肤按各主题真壳 `.mini-player` / `.mini-play`
        // 规则取值（Glass2 白玻璃大圆角、LG 深海军蓝渐变+青紫渐变播放键、极简白胶囊、
        // 单色直角深底、新闻/影集直角无影、Spotify 黑底、Apple 白玻璃）。
        let base_shadow = || {
            gpui::BoxShadow::new(px(0.), px(24.), crate::theme::tokens::black_70().into())
                .blur_radius(px(55.))
                .spread_radius(px(-30.))
        };
        let (mini_r, mini_bg, mini_border, mini_shadow) = match p.pack {
            crate::theme::Pack::Glass2 => (
                20.,
                crate::theme::tokens::fixed_rgba_ffffff99(),
                crate::theme::tokens::white_80(),
                Some(
                    gpui::BoxShadow::new(
                        px(0.),
                        px(20.),
                        crate::theme::tokens::fixed_rgba_1e2e5873().into(),
                    )
                    .blur_radius(px(40.))
                    .spread_radius(px(-30.)),
                ),
            ),
            crate::theme::Pack::LiquidGlass => (
                26.,
                crate::theme::tokens::fixed_rgba_090e1abd(),
                crate::theme::tokens::white_18(),
                Some(
                    gpui::BoxShadow::new(
                        px(0.),
                        px(30.),
                        crate::theme::tokens::fixed_rgba_00040ef2().into(),
                    )
                    .blur_radius(px(74.))
                    .spread_radius(px(-30.)),
                ),
            ),
            crate::theme::Pack::MinimalMaxi => (
                999.,
                crate::theme::tokens::fixed_rgb_ffffff(),
                crate::theme::tokens::fixed_rgb_deddd6(),
                None,
            ),
            crate::theme::Pack::MonoTech => (
                0.,
                crate::theme::tokens::fixed_rgb_0b0d0f(),
                crate::theme::tokens::fixed_rgb_2a2c2e(),
                None,
            ),
            _ => match p.kind {
                Kind::Apple => (
                    8.,
                    crate::theme::tokens::fixed_rgba_ffffffe6(),
                    p.line,
                    Some(base_shadow()),
                ),
                Kind::Spotify => (
                    8.,
                    crate::theme::tokens::fixed_rgb_121212(),
                    crate::theme::tokens::fixed_rgb_2c2c2c(),
                    Some(base_shadow()),
                ),
                Kind::News => (0., p.panel, p.ink, None),
                Kind::Plate => (0., p.panel, p.line, None),
                _ => (0., p.panel, p.line, Some(base_shadow())),
            },
        };
        let mut pill = div()
            .id("mini-player")
            .absolute()
            .right(px(28.))
            .bottom(px(22.))
            .w(px(360.))
            .rounded(px(mini_r))
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("mini-player", p.hair(), mini_border),
            )
            .cursor_pointer()
            .active(|d| d.opacity(0.97))
            .on_click(cx.listener(|this, _, _, cx| {
                this.open_player(cx);
            }))
            .child(self.rt.motion().hover_probe("mini-player", "mini-player"));
        pill = if p.pack == crate::theme::Pack::LiquidGlass {
            pill.bg(gpui::linear_gradient(
                160.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_192234ff(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_090e1aff(), 1.),
            ))
        } else {
            pill.bg(mini_bg)
        };
        if let Some(sh) = mini_shadow {
            pill = pill.shadow(vec![sh]);
        }
        let play_icon_color = if p.pack == crate::theme::Pack::LiquidGlass {
            crate::theme::tokens::fixed_rgba_05101bff()
        } else {
            p.on_accent
        };
        let mut play_btn = div()
            .id("mini-toggle")
            .relative()
            .size(px(32.))
            .rounded_full()
            .flex()
            .items_center()
            .justify_center()
            .cursor_pointer()
            .active(|d| d.opacity(0.84))
            .child(self.rt.motion().hover_wash(
                "mini-toggle",
                gpui::Hsla::from(p.bg).opacity(0.14),
                px(999.),
            ));
        play_btn = if p.pack == crate::theme::Pack::LiquidGlass {
            play_btn.bg(gpui::linear_gradient(
                140.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_9fe8ffff(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_c9b4ffff(), 1.),
            ))
        } else {
            play_btn.bg(p.accent)
        };
        pill = pill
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
                        if p.pack == crate::theme::Pack::LiquidGlass {
                            16.
                        } else {
                            8.
                        },
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .truncate()
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .truncate()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(title_line.clone()),
                            ),
                    )
                    .child(self.mini_mute(p, cx, "mini-pill"))
                    .child(
                        play_btn
                            .child(icons::icon(
                                if self.library.playing() {
                                    "pause"
                                } else {
                                    "play"
                                },
                                14.,
                                play_icon_color,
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
            )));
        self.mini_enter(pill)
    }
    pub(crate) fn toast_layer(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Option<Div> {
        let msg = self.ui.toast().clone()?;
        let has_undo = self.ui.undo().is_some();
        // 真壳 `.toast`：贴在底栏上方 14px，深底 panel2 + line 描边 + 4px 圆角，
        // 12px 正文、最大宽 560。Folia 的浮动 dock 展开约 103 高且距底 20，
        // toast 必须落在 dock 上方；主题包的半透明 panel2 也不能直接当实底。
        let gap = if self.ui.player_open() {
            109.
        } else if p.pack.poster() {
            crate::layout::FOLIA_DOCK_SAFE + 8.
        } else {
            71.
        };
        let toast_gen = self.ui.toast_gen();
        let fading = self.ui.toast_fading();
        Some(
            div()
                .absolute()
                .top_0()
                .left_0()
                .right_0()
                .bottom_0()
                .flex()
                .justify_center()
                .items_end()
                .pb(px(gap))
                .child(
                    div()
                        .max_w(px(560.))
                        .px(px(15.))
                        .py(px(10.))
                        .rounded(px(4.))
                        .border_1()
                        .border_color(p.line)
                        .bg(p.overlay_bg())
                        .text_color(p.ink)
                        .text_size(crate::ui::fs(12.))
                        .line_height(crate::ui::fs(17.4))
                        .text_align(gpui::TextAlign::Center)
                        .shadow(vec![
                            gpui::BoxShadow::new(px(0.), px(16.), p.shadow().into())
                                .blur_radius(px(36.)),
                        ])
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .justify_center()
                                .gap(px(12.))
                                .child(div().child(msg))
                                .when(has_undo, |d| {
                                    d.child(
                                        div()
                                            .id("toast-undo")
                                            .relative()
                                            .flex_none()
                                            .px(px(8.))
                                            .h(px(22.))
                                            .flex()
                                            .items_center()
                                            .rounded(px(4.))
                                            .border_1()
                                            .border_color(p.line)
                                            .text_size(crate::ui::fs(11.))
                                            .text_color(p.accent)
                                            .cursor_pointer()
                                            .child(self.rt.motion().hover_wash(
                                                "toast-undo",
                                                gpui::Hsla::from(p.wash()),
                                                px(4.),
                                            ))
                                            .child("撤销")
                                            .on_click(cx.listener(|this, _, _, cx| {
                                                this.apply_undo(cx);
                                            })),
                                    )
                                }),
                        )
                        .with_animation(
                            gpui::ElementId::Name(
                                format!("toast-{}-{toast_gen}", if fading { "out" } else { "in" })
                                    .into(),
                            ),
                            gpui::Animation::new(crate::motion::anim_dur(if fading {
                                crate::motion::TOAST_EXIT_MS
                            } else {
                                crate::motion::TOAST_ENTER_MS
                            }))
                            .with_easing(move |t| {
                                if fading { t * t } else { 1. - (1. - t).powi(5) }
                            }),
                            move |el, t| {
                                if fading {
                                    el.opacity(1. - t).relative().bottom(px(-4.0 * t))
                                } else {
                                    el.opacity(t).relative().bottom(px(8.0 * (1.0 - t)))
                                }
                            },
                        ),
                ),
        )
    }
}
