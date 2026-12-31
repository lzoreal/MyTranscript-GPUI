//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page};
use crate::data::clock;
use crate::icons;
use crate::pages::MONO;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Animation, AnimationExt, AnyElement, Context, Div, IntoElement, Window, div, px};
impl AppState {
    /// 播放器覆盖层的进出场包装：进场 220ms 上浮淡入；关掉后保留 160ms 加速退回淡出。
    /// `animate_out` 由调用方传入：Surveillance 阅读页常驻播放器时不走退场。
    ///
    /// 覆盖层自身是 `.absolute().top_0().left_0().size_full()`，动画闭包只能直接改 `.top()`，
    /// 不能再加 `.relative()`，否则会退回流内布局把整页挤成 0 宽。
    pub fn player_layer(
        &mut self,
        p: &Palette,
        window: &mut Window,
        cx: &mut Context<Self>,
        animate_out: bool,
    ) -> AnyElement {
        let closing = animate_out && self.ui.player_closing().is_some() && !self.ui.player_open();
        let player_generation = self.ui.player_gen();
        let page_gen = self.ui.page_gen();
        let overlay = self.player_overlay(p, window, cx);
        if closing {
            overlay
                .with_animation(
                    ("player-out", player_generation),
                    Animation::new(crate::motion::anim_dur(crate::motion::PLAYER_EXIT_MS))
                        .with_easing(|d| d * d),
                    |el, t| el.opacity(1. - t).top(px(8. * t)),
                )
                .into_any_element()
        } else {
            overlay
                .with_animation(
                    gpui::ElementId::Name(
                        format!("player-in-{player_generation}-{page_gen}").into(),
                    ),
                    Animation::new(crate::motion::anim_dur(crate::motion::PLAYER_ENTER_MS))
                        .with_easing(gpui::ease_out_quint()),
                    |el, t| el.opacity(t).top(px(12. * (1. - t))),
                )
                .into_any_element()
        }
    }

    /// 全屏播放器：封面 + 八枚芯片 + 可点的进度线 + 运输键 + 文字稿条。
    pub fn player_overlay(
        &mut self,
        p: &Palette,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().absolute().top_0().left_0().size_full().bg(p.bg);
        };
        if ep.id.starts_with("audiomusic:") {
            return self.player_overlay_music(p, &ep, cx);
        }
        if self.library.live() {
            return self.live_overlay(p, window, cx);
        }
        if let Some(sk) = p.skeleton {
            match sk.player {
                mt_core::theme::PlayerArchetype::Stage => {
                    return self.player_arch_stage(p, &ep, cx);
                }
                mt_core::theme::PlayerArchetype::Split => {
                    return self.player_arch_split(p, &ep, cx);
                }
                mt_core::theme::PlayerArchetype::Minimal => {
                    return self.player_arch_minimal(p, &ep, cx);
                }
                mt_core::theme::PlayerArchetype::Dock => {}
            }
        }
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let duration = ep.seconds.max(1) as f32;
        let ratio = (self.library.elapsed() / duration).clamp(0., 1.);
        let _fav = self.library.favorites().contains(&ep.id);
        let _got = self.library.downloaded().contains(&ep.id);
        let _sleeping = self.prefs.sleep_min() > 0;
        let buffering = self
            .rt
            .audio()
            .shared
            .loading
            .load(std::sync::atomic::Ordering::Relaxed);

        // 真壳 `#pv-cover`：贴底的一条播放器（不是整页卡片）。
        // 结构：进度线一行（两端时间） → 信息行（60 封面 + 标题/来源 + 控件）。
        let mut segments = div()
            .flex()
            .items_center()
            .flex_grow(1.)
            .flex_basis(px(0.))
            .h(px(14.));
        for k in 0..20 {
            let target = (k as f32 + 0.5) / 20.;
            // 分段样式不变（原型就是 20 格刻度），只让「正在播放的那一格」按比例渐变填满：
            // 进度落在第 k 格内时 a=(ratio*20-k)，颜色从轨道色插值到 ink，跨格时没有硬跳。
            let mut a = (ratio * 20. - k as f32).clamp(0., 1.);
            // 开头几秒总进度极小，按比例插值会几乎看不见已播段；有进度时给第一格一个
            // 最低可见底，保留分段刻度的同时让人一眼看出「已经播了一点」。
            if k == 0 && ratio > 0.0005 {
                a = a.max(0.55);
            }
            let fill = if surv {
                crate::motion::tween(p.line2.into(), p.accent.into(), a)
            } else {
                crate::motion::tween(p.line2.into(), p.ink.into(), a)
            };
            segments = segments.child(
                div()
                    .id(("seg", k as usize))
                    .flex_1()
                    .h(px(3.))
                    .when(k == 0 && !surv, |el| el.rounded_l(px(2.)))
                    .when(k == 19 && !surv, |el| el.rounded_r(px(2.)))
                    .bg(fill)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let d = this
                            .current_episode()
                            .map(|e| e.seconds.max(1) as f32)
                            .unwrap_or(1.);
                        this.set_elapsed(target * d);
                        cx.notify();
                    })),
            );
        }

        // 控件：−15 / 播放 / +30 / 分隔 / 1.0× / 逐词 / EN / 摘录 / ⋯
        let transport = div()
            .flex()
            .items_center()
            .gap(px(18.))
            .child(
                // 真壳 `#pv-cover` 顺序：‹ / −15″ / 播放 / +30″ / › / 分隔 / 逐词 / 1× / EN / 摘录 / ⋯
                div()
                    .id("pv-prev")
                    .relative()
                    .size(px(26.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_probe("pv-prev", "pv-prev"))
                    .tooltip(ui::tip("上一集"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prev_episode();
                        cx.notify();
                    }))
                    .child(icons::icon(
                        "chevron_left",
                        16.,
                        gpui::Rgba::from(self.rt.motion().hover_color("pv-prev", p.muted, p.dim)),
                    )),
            )
            .child(
                ui::skip_btn(self.rt.motion(), p, "pv-back15", "−15″").on_click(cx.listener(
                    |this, _, _, cx| {
                        this.skip_by(-15.);
                        cx.notify();
                    },
                )),
            )
            .child({
                let (btn_bg, btn_fg) = if surv {
                    (p.accent, crate::theme::tokens::white_solid())
                } else if p.kind == crate::theme::Kind::Console {
                    (p.accent, p.bg)
                } else {
                    (p.ink, p.bg)
                };
                div()
                    .id("pv-play")
                    .relative()
                    .size(px(44.))
                    .rounded(if p.sharp { px(0.) } else { px(999.) })
                    .bg(btn_bg)
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        "pv-play",
                        gpui::Hsla::from(p.accent2),
                        if p.sharp { px(0.) } else { px(999.) },
                    ))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.toggle_play();
                        cx.notify();
                    }))
                    .child(icons::icon(
                        if self.library.playing() {
                            "pause"
                        } else {
                            "play"
                        },
                        18.,
                        btn_fg,
                    ))
            })
            .child(
                ui::skip_btn(self.rt.motion(), p, "pv-fwd30", "+30″").on_click(cx.listener(
                    |this, _, _, cx| {
                        // 必须走 skip_by（内部 set_elapsed → seek 音频）；直接改 elapsed 只会动进度条，声音不跳
                        this.skip_by(30.);
                        cx.notify();
                    },
                )),
            )
            .child(
                div()
                    .id("pv-next")
                    .relative()
                    .size(px(26.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_probe("pv-next", "pv-next"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.next_episode();
                        cx.notify();
                    }))
                    .child(icons::icon(
                        "chevron_right",
                        16.,
                        gpui::Rgba::from(self.rt.motion().hover_color("pv-next", p.muted, p.dim)),
                    )),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .pl(px(12.))
                    .border_l_1()
                    .border_color(p.hair())
                    .child(
                        // 真壳 dockModeBtn：不是「双语」，是「逐词/逐句」高亮粒度切换，
                        // 标签跟着模式变，切到逐句时按钮点亮（aria-pressed=true → .on）。
                        ui::mini_chip_on(
                            self.rt.motion(),
                            p,
                            "pv-words",
                            if self.prefs.word_mode() {
                                "逐词"
                            } else {
                                "逐句"
                            },
                            !self.prefs.word_mode(),
                        )
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.word_mode_mut() = !this.prefs.word_mode();
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child({
                        // 真壳 dockRateBtn：点一下在 DOCK_RATES 里循环，没有弹层。
                        let label = crate::app::speed_label(self.prefs.speed());
                        ui::mini_chip(self.rt.motion(), p, "pv-speed", &label).on_click(
                            cx.listener(|this, _, _, cx| {
                                *this.prefs.speed_mut() =
                                    crate::app::next_speed(this.prefs.speed());
                                this.save();
                                cx.notify();
                            }),
                        )
                    })
                    .child({
                        let label = if self.prefs.bilingual() {
                            "双语".to_string()
                        } else if self.prefs.lang() == crate::store::LangMode::Zh {
                            "中文".to_string()
                        } else {
                            "EN".to_string()
                        };
                        ui::mini_chip_on(
                            self.rt.motion(),
                            p,
                            "pv-lang",
                            &label,
                            self.prefs.bilingual(),
                        )
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                            this.save();
                            cx.notify();
                        }))
                    })
                    .child(
                        ui::mini_chip_icon(
                            self.rt.motion(),
                            p,
                            "pv-excerpt",
                            "bookmark",
                            if self.library.excerpts().is_empty() {
                                "摘录".to_string()
                            } else {
                                format!("摘录 {}", self.library.excerpts().len())
                            }
                            .as_str(),
                        )
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.excerpt_capture(cx);
                            cx.notify();
                        })),
                    )
                    .child(
                        div()
                            .id("pv-more")
                            .relative()
                            .size(px(26.))
                            .rounded(px(4.))
                            .border_1()
                            .border_color(self.rt.motion().hover_color("pv-more", p.line, p.ink))
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("pv-more", "pv-more"))
                            .tooltip(ui::tip("打开单集详情"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.page_mut() = Page::Episode;
                                cx.notify();
                            }))
                            .child(icons::icon("more", 13., p.muted)),
                    ),
            );

        // 液态玻璃展开播放器：贴底 dock 用海军蓝玻璃渐变，接住侧栏/顶栏玻璃语言，
        // 避免整条 p.bg 纯黑与页面脱节。
        let themed_pad = if p.kind != crate::theme::Kind::Console {
            Some(match p.pack {
                crate::theme::Pack::LiquidGlass => (26., 15.),
                crate::theme::Pack::Glass2 => (24., 14.),
                crate::theme::Pack::MinimalMaxi => (26., 14.),
                _ => (18., 10.),
            })
        } else {
            None
        };
        let mut dock =
            div()
                .w_full()
                .flex()
                .flex_col()
                .bg(if p.kind == crate::theme::Kind::Console {
                    crate::theme::tokens::tab_dark()
                } else if surv {
                    crate::theme::tokens::fixed_rgba_0a0e0cff()
                } else if p.pack == crate::theme::Pack::Glass2 {
                    // GPUI 没有 backdrop-filter，高透明度会把正文透上来；用 98% 白近似磨砂玻璃。
                    crate::theme::tokens::fixed_rgba_f7f9fffa()
                } else if p.pack == crate::theme::Pack::MinimalMaxi {
                    crate::theme::tokens::white_solid()
                } else {
                    p.bg
                });
        if let Some((pad_x, pad_y)) = themed_pad {
            dock = dock.px(px(pad_x)).py(px(pad_y));
        }
        dock = dock
            .when(
                !surv
                    && p.kind != crate::theme::Kind::Console
                    && p.pack == crate::theme::Pack::LiquidGlass,
                |d| {
                    d.bg(gpui::linear_gradient(
                        165.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_182640ff(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_070c17ff(), 1.),
                    ))
                },
            )
            .when(surv, |d| {
                d.border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_334039ff())
            })
            .when(p.pack == crate::theme::Pack::MonoTech, |d| {
                d.border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_2a2c2eff())
                    .bg(crate::theme::tokens::fixed_rgba_0b0d0fff())
            })
            .when(!surv && p.pack == crate::theme::Pack::LiquidGlass, |d| {
                d.rounded(px(30.))
                    .border_1()
                    .border_color(crate::theme::tokens::white_20())
            })
            .when(p.pack == crate::theme::Pack::Glass2, |d| {
                d.rounded(px(26.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffffe0())
            })
            .when(p.pack == crate::theme::Pack::MinimalMaxi, |d| {
                d.rounded(px(999.))
                    .border_1()
                    .border_color(p.line)
                    .shadow(vec![
                        gpui::BoxShadow::new(
                            px(0.),
                            px(30.),
                            crate::theme::tokens::black_40().into(),
                        )
                        .blur_radius(px(70.)),
                    ])
            })
            .when(
                p.kind != crate::theme::Kind::Console
                    && p.pack != crate::theme::Pack::MinimalMaxi
                    && p.pack != crate::theme::Pack::Glass2
                    && p.pack != crate::theme::Pack::LiquidGlass
                    && !surv
                    && p.pack != crate::theme::Pack::MonoTech,
                |d| d.border_1().border_color(p.hair()),
            )
            .when(p.kind == crate::theme::Kind::Console, |d| {
                d.border_t_1().border_color(p.hair())
            })
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(24.))
                    .px(px(if p.kind == crate::theme::Kind::Console {
                        18.
                    } else {
                        0.
                    }))
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.muted)
                            .child(clock(self.library.elapsed())),
                    )
                    .child(segments)
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.muted)
                            .when(buffering && self.library.playing(), |el| {
                                el.child(ui::tracked(" · 缓冲中"))
                            })
                            .child(clock(duration - self.library.elapsed())),
                    )
                    .child(
                        div()
                            .flex_none()
                            .child(self.volume_inline(p, cx, "pv-vol", 84., false)),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(16.))
                    .px(px(if p.kind == crate::theme::Kind::Console {
                        18.
                    } else {
                        0.
                    }))
                    .pb(px(if p.kind == crate::theme::Kind::Console {
                        8.
                    } else {
                        0.
                    }))
                    .when(!p.pack.poster(), |d| {
                        d.child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(&ep.show),
                            56.,
                            &ep.slug,
                            2.,
                        ))
                    })
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(if surv { p.font() } else { "Segoe UI" })
                                    .text_size(crate::ui::fs(if surv { 13.5 } else { 15. }))
                                    .font_weight(gpui::FontWeight::BOLD)
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .text_size(crate::ui::fs(9.5))
                                    .text_color(p.muted)
                                    .child(
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(8.))
                                            .child(if surv {
                                                div().child(format!("{} · {}", ep.show, ep.date))
                                            } else {
                                                div().child(ui::tracked(&format!(
                                                    "{} · {}",
                                                    ep.show.to_uppercase(),
                                                    ep.date
                                                )))
                                            })
                                            .child(
                                                div()
                                                    .text_size(crate::ui::fs(9.5))
                                                    .text_color(p.accent2)
                                                    .child("逐词"),
                                            ),
                                    ),
                            ),
                    )
                    .child(div().flex_shrink_0().child(transport)),
            );
        let dock = dock;

        // 海报墙（AES-12）：全屏播放器以满幅封面为主角（标准①③），控制条压底，
        // 标题印在封面上；dock 里的小缩略图让位。其它主题保持原结构。
        let hero = if p.pack.poster() {
            let vw = f32::from(window.viewport_size().width);
            let vh = f32::from(window.viewport_size().height);
            let h2 = (vw * 0.032).clamp(26., 52.);
            Some(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .w(px(vw))
                    .h(px(vh))
                    .overflow_hidden()
                    .child(div().absolute().left_0().top_0().child(ui::cover_box(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        vw,
                        vh,
                        &ep.slug,
                        0.,
                    )))
                    .child(
                        div()
                            .absolute()
                            .left_0()
                            .right_0()
                            .top_0()
                            .h(px(vh * 0.42))
                            .bg(gpui::linear_gradient(
                                180.,
                                gpui::linear_color_stop(crate::theme::tokens::black_70(), 0.),
                                gpui::linear_color_stop(crate::theme::tokens::clear(), 1.),
                            )),
                    )
                    .child(
                        div()
                            .absolute()
                            .left_0()
                            .right_0()
                            .bottom_0()
                            .h(px(vh * 0.5))
                            .bg(gpui::linear_gradient(
                                180.,
                                gpui::linear_color_stop(crate::theme::tokens::clear(), 0.),
                                gpui::linear_color_stop(crate::theme::tokens::black_80(), 1.),
                            )),
                    )
                    .child(
                        div()
                            .absolute()
                            .left(px((vw * 0.04).clamp(24., 56.)))
                            .top(px((vh * 0.06).clamp(28., 64.)))
                            .max_w(px(vw * 0.6))
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
                                    .line_height(crate::ui::fs(11.))
                                    .font_weight(gpui::FontWeight::EXTRA_BOLD)
                                    .text_color(p.accent)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .mt(px(10.))
                                    .text_size(crate::ui::fs(h2))
                                    .line_height(crate::ui::fs(h2 * 1.02))
                                    .font_weight(gpui::FontWeight::EXTRA_BOLD)
                                    .text_color(crate::theme::tokens::fixed_rgb_f7f4ee())
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .text_size(crate::ui::fs(11.5))
                                    .line_height(crate::ui::fs(16.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(crate::theme::tokens::fixed_rgba_f7f4ee8f())
                                    .child(format!("{} · {}", ep.date, clock(duration))),
                            ),
                    ),
            )
        } else {
            None
        };

        let mut root = div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col();
        if let Some(hero) = hero {
            root = root.child(hero);
        }
        let dock_wrap = if p.kind != crate::theme::Kind::Console && !p.pack.poster() {
            div()
                .w_full()
                .flex()
                .justify_center()
                .px(px(20.))
                .pb(px(16.))
                .child(div().w_full().max_w(px(880.)).child(dock))
        } else {
            dock
        };
        let mut out = root.child(div().flex_1()).child(dock_wrap);
        // 真壳 base 的阅读器没有右上角「收起播放器」悬浮按钮：非 console/海报主题
        // 收起靠阅读器顶栏/点击「正在播放」；保留 console 与海报墙的既有入口。
        if p.kind == crate::theme::Kind::Console || p.pack.poster() {
            out = out.child(
                div()
                    .id("pv-close")
                    .absolute()
                    .top(px(16.))
                    .right(px(18.))
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .h(px(34.))
                    .px(px(12.))
                    .rounded_full()
                    .border_1()
                    .border_color(p.line)
                    .bg(p.overlay_bg())
                    .when(surv, |d| {
                        d.rounded(px(0.))
                            .bg(crate::theme::tokens::fixed_rgba_0a0e0cff())
                            .border_color(crate::theme::tokens::fixed_rgba_334039ff())
                    })
                    .text_size(crate::ui::fs(12.))
                    .text_color(p.ink)
                    .cursor_pointer()
                    .child(icons::icon("x", 13., p.ink))
                    .child("收起播放器")
                    .tooltip(ui::tip("收起播放器（Esc）"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = false;
                        cx.notify();
                    })),
            );
        }
        out
    }
}
