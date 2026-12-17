//! 海报墙（`ct-pack-folia-poster`）专属外壳：
//! 浮在内容上的玻璃图标侧栏、顶部居中搜索药丸、底部 300px 药丸 / 悬停展开的 700px dock。
//! 逐条对应真壳 `themes/folia-poster.css` 的 281–345 / 541–554 段。

use crate::app::*;
use crate::data::clock;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::{Animation, AnimationExt, AnyElement, Context, Div, FontWeight, div, px, rgb, rgba};

fn glass_bg() -> gpui::Rgba {
    // 真壳 --folia-glass: rgba(18, 18, 20, .62)
    rgba(0x1212149e)
}

fn glass_line() -> gpui::Rgba {
    rgba(0xffffff1a)
}

impl AppState {
    /// 左侧 44px 玻璃图标栏：两组 `.nav`，无 brand、无文字、无添加 RSS。
    pub(crate) fn poster_sidebar(&self, _p: &Palette, cx: &mut Context<Self>) -> Div {
        let base = Self::sidebar_items();
        let order = self.sidebar_order_clean();
        let mut top = div().flex().flex_col().gap(px(2.));
        let mut bottom = div().flex().flex_col().gap(px(2.));
        let mut bottom_any = false;
        for id in order.iter() {
            let Some((_, icon, label, page)) = base.iter().find(|(i, _, _, _)| i == id) else {
                continue;
            };
            if !self.sidebar_module_on(id) || self.sidebar_hidden(id) {
                continue;
            }
            // 真壳节目页属于播客库子页，但左侧玻璃栏不点亮任何项（参考 ref-folia-show）
            let active = self.nav_active(page) && self.ui.page() != Page::Show;
            let key = format!("poster-nav-{id}");
            let motion = self.rt.motion().clone();
            // 0→1 的 hover 渐变进度：同时驱动底色洗底、图标变色与右侧提示气泡
            let hv = motion.fade(&key);
            let base_fg = if active {
                rgb(0x111113)
            } else {
                rgba(0xf7f4ee99)
            };
            let target_fg = if active { rgb(0xfffaf1) } else { rgb(0xf4efe6) };
            let fg: gpui::Rgba = if active {
                base_fg
            } else {
                motion.hover_color(&key, base_fg, target_fg).into()
            };
            let mut row = div()
                .id(format!("poster-nav-{id}"))
                .relative()
                .size(px(32.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .when(active, |d| d.bg(rgb(0xf4efe6)))
                .when(!active, |d| {
                    d.child(motion.hover_wash(
                        key.clone(),
                        gpui::Hsla::from(rgba(0xffffff14)),
                        px(999.),
                    ))
                })
                .child(icons::icon(icon, 15., fg))
                .on_click({
                    let page = *page;
                    cx.listener(move |this, _, _, cx| {
                        this.go(page, cx);
                    })
                });
            if hv > 0.01 && !active {
                // 真壳 `button::after` 提示条：右侧 12px，translate -4px→0，140ms
                row = row.child(
                    div()
                        .absolute()
                        .top(px(3.5))
                        .left(px(48. + 4. * (1. - hv)))
                        .px(px(11.))
                        .py(px(7.))
                        .rounded(px(10.))
                        .border_1()
                        .border_color(rgba(0xffffff24))
                        .bg(rgba(0x0a0a0ceb))
                        .opacity(hv)
                        .text_size(px(11.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(rgb(0xf7f4ee))
                        .whitespace_nowrap()
                        .child(ui::tracked(label)),
                );
            }
            if Self::sidebar_is_top(id) {
                top = top.child(row);
            } else {
                // 真壳下半组里「收藏」前有一条 20×1 的分隔线（统计与回顾 / 收藏之间）
                if *id == "favorites" && bottom_any {
                    bottom = bottom.child(
                        div()
                            .w(px(20.))
                            .h(px(1.))
                            .mx(px(6.))
                            .my(px(2.))
                            .bg(rgba(0xffffff1a)),
                    );
                }
                bottom_any = true;
                bottom = bottom.child(row);
            }
        }
        let nav_style = |d: Div| {
            d.p(px(2.))
                .rounded(px(13.))
                .border_1()
                .border_color(glass_line())
                .bg(glass_bg())
        };
        div()
            .flex()
            .flex_col()
            .items_center()
            .gap(px(8.))
            .child(nav_style(top))
            .child(nav_style(bottom))
    }

    /// 顶部居中搜索药丸（520×42），固定在窗口顶 14px。
    pub(crate) fn poster_search_pill(
        &self,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let w = 520.0_f32.min(vw * 0.52);
        div()
            .absolute()
            .top(px(14.))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child(
                div()
                    .id("poster-search")
                    .w(px(w))
                    .h(px(42.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .pl(px(16.))
                    .pr(px(6.))
                    .rounded_full()
                    .border_1()
                    .border_color(glass_line())
                    .bg(glass_bg())
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.go(Page::Search, cx);
                    }))
                    .child(icons::icon("search", 15., rgba(0xf7f4ee80)))
                    .child(
                        div()
                            .flex_1()
                            .text_size(px(13.5))
                            .font_weight(FontWeight::MEDIUM)
                            .text_color(p.muted)
                            .child("在播客和单集里搜索…"),
                    )
                    .child(
                        div()
                            .size(px(32.))
                            .rounded_full()
                            .bg(rgba(0xffffff1a))
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("chevron_right", 14., p.ink)),
                    ),
            )
            .into_any_element()
    }

    /// 海报墙顶栏：真壳 `themes/folia-poster.css` 的 `.topbar` —— 顶部 18px 感应条，
    /// 鼠标移入展开到 62px，右上角 40px 玻璃圆钮（主题选择 / 设置）从 -6px 淡入。
    /// 平时按钮不渲染（opacity 0 且不吃点击），和真壳一致。
    pub(crate) fn poster_topbar(&self, _p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let opened = self.ui.poster_top_open() || self.ui.theme_pop_open();
        let motion = self.rt.motion().clone();
        let btn = |id: &'static str, icon: &'static str| {
            let motion = motion.clone();
            div()
                .id(id)
                .relative()
                .size(px(40.))
                .rounded_full()
                .border_1()
                .border_color(rgba(0xffffff14))
                .bg(rgba(0xffffff12))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(motion.hover_wash(id, gpui::Hsla::from(rgba(0xffffff10)), px(999.)))
                .child(icons::icon(icon, 16., rgb(0xf7f4ee)))
        };
        let mut strip = div()
            .id("poster-topbar")
            .absolute()
            .top(px(0.))
            .left(px(0.))
            .right(px(0.))
            .h(px(if opened { 62. } else { 18. }))
            .flex()
            .justify_end()
            // 透明感应条也要挡住下面瓦片的点击，否则点右上角会误开节目页
            .occlude()
            .on_hover(cx.listener(|this, on: &bool, _, cx| {
                let v = *on;
                if *this.ui.poster_top_open_mut() != v {
                    *this.ui.poster_top_open_mut() = v;
                    cx.notify();
                }
            }));
        if opened {
            let actions = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    btn("poster-top-theme", "theme").on_click(cx.listener(|this, _, _, cx| {
                        let next = !this.ui.theme_pop_open();
                        *this.ui.theme_pop_open_mut() = next;
                        if next {
                            *this.ui.poster_top_open_mut() = true;
                        }
                        cx.notify();
                    })),
                )
                .child(btn("poster-top-settings", "settings").on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.ui.theme_pop_open_mut() = false;
                        this.go(Page::Settings, cx);
                    },
                )))
                .with_animation(
                    "poster-top-actions",
                    Animation::new(std::time::Duration::from_millis(200))
                        .with_easing(gpui::ease_out_quint()),
                    |el, t| el.opacity(t).pt(px(12. - 6. * (1. - t))).pr(px(14.)),
                );
            strip = strip.child(actions);
        }
        strip.into_any_element()
    }

    /// 底部播放器：收起态 300px 药丸，鼠标移入展开 700px 玻璃 dock。
    pub(crate) fn poster_dock(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> AnyElement {
        let on_reader = self.ui.page() == Page::Reader;
        let open = self.ui.poster_dock_open() || on_reader;
        let ep = self.current_episode().cloned();
        let playing = self.library.playing();
        let ratio = match ep.as_ref() {
            Some(ep) if !self.library.live() => {
                (self.library.elapsed() / ep.seconds.max(1) as f32).clamp(0., 1.)
            }
            _ => 0.,
        };
        let timeout =
            div()
                .id("poster-dock-hit")
                .on_hover(cx.listener(|this, on: &bool, _, cx| {
                    let v = *on;
                    if *this.ui.poster_dock_open_mut() != v {
                        *this.ui.poster_dock_open_mut() = v;
                        cx.notify();
                    }
                }));

        if !open {
            let title = ep
                .as_ref()
                .map(|e| short(&e.title, 26))
                .unwrap_or_else(|| "还没有在播的单集".to_string());
            let meta = match ep.as_ref() {
                Some(e) => format!("{} · {}", short(&e.show, 14), clock(self.library.elapsed())),
                None => "去播客库挑一集".to_string(),
            };
            let cover: AnyElement = match ep.as_ref() {
                Some(e) => ui::cover(self.rt.art(), ui::initial_of(&e.show), 36., &e.slug, 999.)
                    .into_any_element(),
                None => div()
                    .size(px(36.))
                    .flex_none()
                    .rounded_full()
                    .bg(rgb(0x19191d))
                    .border_1()
                    .border_color(rgba(0xffffff14))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("waves", 15., rgba(0xf7f4ee55)))
                    .into_any_element(),
            };
            let bar = div()
                .h(px(2.))
                .w_full()
                .rounded_full()
                .bg(rgba(0xffffff1a))
                .overflow_hidden()
                .child(div().h_full().w(px(272. * ratio)).bg(p.accent));
            return div()
                .absolute()
                .bottom(px(16.))
                .left(px(0.))
                .right(px(0.))
                .flex()
                .justify_center()
                .child(
                    timeout
                        .w(px(300.))
                        .px(px(14.))
                        .py(px(6.))
                        .flex()
                        .flex_col()
                        .gap(px(4.))
                        .rounded(px(25.))
                        .border_1()
                        .border_color(glass_line())
                        .bg(rgb(0x141417))
                        .child(
                            div()
                                .h(px(36.))
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(cover)
                                .child(
                                    div()
                                        .flex_1()
                                        .min_w(px(0.))
                                        .flex()
                                        .flex_col()
                                        .child(
                                            div()
                                                .text_size(px(12.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .whitespace_nowrap()
                                                .child(title),
                                        )
                                        .child(
                                            div()
                                                .mt(px(1.))
                                                .font_family("Consolas")
                                                .text_size(px(10.))
                                                .text_color(p.dim)
                                                .overflow_hidden()
                                                .whitespace_nowrap()
                                                .child(meta),
                                        ),
                                )
                                .child(
                                    div()
                                        .id("poster-pill-play")
                                        .size(px(36.))
                                        .flex_none()
                                        .rounded_full()
                                        .bg(rgb(0xf4efe6))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(icons::icon(
                                            if playing { "pause" } else { "play" },
                                            15.,
                                            rgb(0x101013),
                                        ))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.toggle_play();
                                            cx.notify();
                                        })),
                                ),
                        )
                        .child(bar),
                )
                .into_any_element();
        }

        // 展开态：700px 玻璃 dock（阅读页 580），进度条 + 封面/标题/控制
        let w = if on_reader {
            580.0_f32.min(vw - 32.)
        } else {
            700.0_f32.min(vw - 140.)
        };
        let ep_title = ep
            .as_ref()
            .map(|e| short(&e.title, 46))
            .unwrap_or_else(|| "还没有在播的单集".to_string());
        let ep_meta = ep
            .as_ref()
            .map(|e| format!("{} · {}", e.show, e.date))
            .unwrap_or_else(|| "去播客库挑一集".to_string());
        let cover: AnyElement = match ep.as_ref() {
            Some(e) => ui::cover(self.rt.art(), ui::initial_of(&e.show), 46., &e.slug, 13.)
                .into_any_element(),
            None => div()
                .size(px(46.))
                .flex_none()
                .rounded(px(13.))
                .bg(rgb(0x19191d))
                .border_1()
                .border_color(rgba(0xffffff14))
                .flex()
                .items_center()
                .justify_center()
                .child(icons::icon("waves", 18., rgba(0xf7f4ee55)))
                .into_any_element(),
        };
        let cur = self.library.elapsed();
        let total = ep.as_ref().map(|e| e.seconds).unwrap_or(0);
        // 真壳 `body.player-open .dock`：按钮行在上，进度条在底部；未开字幕模块时
        // `#dockModeBtn/#dockLangBtn` 被 `body.subs-off` 隐藏，只留速度与更多。
        let epstep = |id: &'static str, icon: &'static str| {
            div()
                .id(id)
                .size(px(28.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(rgba(0xffffff0d)).text_color(rgba(0xf7f4eeff)))
                .text_color(rgba(0xf7f4ee6b))
                .child(icons::icon(icon, 14., rgba(0xf7f4ee6b)))
        };
        let skip_btn = |id: &'static str, label: &'static str| {
            div()
                .id(id)
                .size(px(34.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .font_family("Consolas")
                .text_size(px(11.))
                .font_weight(FontWeight::MEDIUM)
                .text_color(rgba(0xf7f4ee80))
                .hover(|s| s.bg(rgba(0xffffff0f)).text_color(rgba(0xf7f4eeff)))
                .child(label)
        };
        let quick_btn = |id: &'static str, label: &str, on: bool| {
            let text_color = if on { p.accent } else { rgba(0xf7f4ee8f) };
            div()
                .id(id)
                .h(px(28.))
                .px(px(9.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .text_size(px(11.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(text_color)
                .hover(|s| s.bg(rgba(0xffffff13)).text_color(rgba(0xf7f4eeff)))
                .child(label.to_string())
        };
        let mut quick = div()
            .flex()
            .items_center()
            .gap(px(0.))
            .p(px(2.))
            .rounded_full()
            .border_1()
            .border_color(rgba(0xffffff0b))
            .bg(rgba(0xffffff0b));
        if self.module_on("transcript") {
            let word_label = if self.prefs.word_mode() {
                "逐词"
            } else {
                "逐句"
            };
            quick = quick.child(
                quick_btn("poster-mode", word_label, !self.prefs.word_mode()).on_click(
                    cx.listener(|this, _, _, cx| {
                        *this.prefs.word_mode_mut() = !this.prefs.word_mode();
                        this.save();
                        cx.notify();
                    }),
                ),
            );
        }
        quick = quick.child(
            quick_btn(
                "poster-rate",
                &crate::app::speed_label(self.prefs.speed()),
                false,
            )
            .on_click(cx.listener(|this, _, _, cx| {
                const RATES: [f32; 6] = [1., 1.25, 1.5, 1.75, 2., 0.75];
                let at = RATES
                    .iter()
                    .position(|r| (this.prefs.speed() - r).abs() < 0.01);
                *this.prefs.speed_mut() = RATES[(at.map(|i| i + 1).unwrap_or(0)) % RATES.len()];
                this.save();
                cx.notify();
            })),
        );
        if self.module_on("transcript") {
            let lang_label = if self.prefs.bilingual() {
                "双语"
            } else if self.prefs.lang() == crate::store::LangMode::Zh {
                "中文"
            } else {
                "EN"
            };
            quick = quick.child(
                quick_btn("poster-lang", lang_label, self.prefs.bilingual()).on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                        this.save();
                        cx.notify();
                    },
                )),
            );
        }
        let track_w = (w - 132.).max(1.);
        let fill_w = (track_w * ratio).max(2.);
        let pbar = div()
            .mx(px(2.))
            .mt(px(12.))
            .flex()
            .items_center()
            .gap(px(10.))
            .child(
                div()
                    .w(px(38.))
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(rgba(0xf7f4ee75))
                    .child(clock(cur)),
            )
            .child(
                div().flex_1().h(px(18.)).flex().items_center().child(
                    div()
                        .relative()
                        .w_full()
                        .h(px(4.))
                        .rounded_full()
                        .bg(rgba(0xffffff1a))
                        .child(
                            div()
                                .relative()
                                .h_full()
                                .w(px(fill_w))
                                .rounded_full()
                                .bg(gpui::linear_gradient(
                                    90.,
                                    gpui::linear_color_stop(rgba(0xfea094ff), 0.),
                                    gpui::linear_color_stop(rgba(0xfd5c47ff), 1.),
                                ))
                                .child(
                                    div()
                                        .absolute()
                                        .top(px(-1.5))
                                        .right(px(-3.5))
                                        .size(px(7.))
                                        .rounded_full()
                                        .bg(rgb(0xffffffff)),
                                ),
                        ),
                ),
            )
            .child(
                div()
                    .w(px(38.))
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(rgba(0xf7f4ee75))
                    .flex()
                    .justify_end()
                    .child(clock(total as f32)),
            );
        let dock = div()
            .flex()
            .items_center()
            .gap(px(12.))
            .child(cover)
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .text_size(px(15.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .overflow_hidden()
                            .whitespace_nowrap()
                            .text_ellipsis()
                            .child(ep_title),
                    )
                    .child(
                        div()
                            .mt(px(3.))
                            .text_size(px(11.))
                            .text_color(rgba(0xf7f4ee80))
                            .overflow_hidden()
                            .whitespace_nowrap()
                            .text_ellipsis()
                            .child(ep_meta),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .child(epstep("poster-prev", "skip_prev").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.prev_episode();
                            cx.notify();
                        },
                    )))
                    .child(skip_btn("poster-back15", "−15″").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.skip_by(-15.);
                            cx.notify();
                        },
                    )))
                    .child(
                        div()
                            .id("poster-play")
                            .size(px(44.))
                            .rounded_full()
                            .bg(rgb(0xf4efe6))
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .hover(|s| s.bg(rgb(0xfffffff2)))
                            .child(icons::icon(
                                if playing { "pause" } else { "play" },
                                16.,
                                rgb(0x101013),
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            })),
                    )
                    .child(skip_btn("poster-fwd30", "+30″").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.skip_by(30.);
                            cx.notify();
                        },
                    )))
                    .child(epstep("poster-next", "skip_next").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.next_episode();
                            cx.notify();
                        },
                    ))),
            )
            .child(quick)
            .child(
                div()
                    .id("poster-tools")
                    .size(px(34.))
                    .rounded_full()
                    .bg(rgba(0xffffff0b))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .text_color(rgba(0xf7f4ee85))
                    .hover(|s| s.bg(rgba(0xffffff17)).text_color(rgba(0xf7f4eeff)))
                    .child(icons::icon("more", 14., rgba(0xf7f4ee85)))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(Sheet::Tools);
                        cx.notify();
                    })),
            );
        div()
            .absolute()
            .bottom(px(20.))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child({
                let mut card = timeout
                    .w(px(w))
                    .px(px(16.))
                    .pt(px(14.))
                    .pb(px(12.))
                    .flex()
                    .flex_col()
                    .rounded(px(26.))
                    .border_1()
                    .border_color(glass_line())
                    .bg(glass_bg())
                    .child(dock);
                if ep.is_some() {
                    card = card.child(pbar);
                }
                // 真壳 dock 展开：width 300→700 约 320ms ease-out（GPUI 直接插宽度）
                card.with_animation(
                    ("poster-dock-open", on_reader as u32),
                    Animation::new(std::time::Duration::from_millis(320))
                        .with_easing(gpui::ease_out_quint()),
                    move |el, t| el.w(px(300. + (w - 300.) * t)),
                )
            })
            .into_any_element()
    }

    /// 海报墙阅读页顶栏（真壳 `#readerTop.reader-top-actions`）：
    /// fixed 左/右 clamp(18px,3vw,48px)、top 15、h56、下边框 line2、玻璃黑底；
    /// 左组「← 主页 / 剧集 / 笔记 / 精听」，右组「◉ 精听刚才 + 当前节目名」。
    /// 真壳 `.reader-top-actions` 是 position:fixed，不能跟着正文滚走。
    pub(crate) fn poster_reader_top(
        &self,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let side = (vw * 0.03).clamp(18., 48.);
        let edge = rgba(0xffffff24);
        let open_series = self.ui.reader_series_open();
        let open_notes = self.ui.reader_notes_open();
        let series_rev = self.ui.reader_series_anim();
        let notes_rev = self.ui.reader_notes_anim();
        let pill = |id: &'static str, label: &'static str, on: bool| {
            div()
                .id(id)
                .relative()
                .h(px(30.))
                .px(px(12.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(999.))
                .border_1()
                .border_color(edge)
                .bg(rgba(0x00000000))
                .occlude()
                .text_size(px(11.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .cursor_pointer()
                .hover(|s| s.border_color(rgba(0xffffff42)).bg(rgba(0xffffff0f)))
                .when(on, |s| {
                    s.text_color(rgb(0xfd5c47))
                        .border_color(rgba(0xfd5c478c))
                        .bg(rgba(0xfd5c4714))
                })
                .child(label)
        };
        let mut left = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                pill("poster-rd-back", "← 主页", false).on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Home;
                    cx.notify();
                })),
            )
            .child(
                pill("poster-rd-series", "剧集", open_series).on_click(cx.listener(
                    |this, _, _, cx| {
                        let v = !this.ui.reader_series_open();
                        *this.ui.reader_series_open_mut() = v;
                        *this.ui.reader_series_anim_mut() += 1;
                        cx.notify();
                    },
                )),
            )
            .child(
                pill("poster-rd-notes", "笔记", open_notes).on_click(cx.listener(
                    |this, _, _, cx| {
                        let v = !this.ui.reader_notes_open();
                        *this.ui.reader_notes_open_mut() = v;
                        *this.ui.reader_notes_anim_mut() += 1;
                        cx.notify();
                    },
                )),
            );
        if self.library.intensive_collapsed() {
            left = left.child(pill("poster-rd-sharp", "精听", false).on_click(cx.listener(
                |this, _, _, cx| {
                    this.toggle_intensive(cx);
                },
            )));
        }
        let show_name = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_default();
        let mut right = div().flex().items_center().gap(px(8.)).child(
            pill("poster-rd-clipnow", "◉ 精听刚才", false).on_click(cx.listener(
                |this, _, _, cx| {
                    this.clip_now_click(15, cx);
                },
            )),
        );
        // 真壳 @media(max-width:1320px)：阅读页隐藏右上节目名药丸，给侧栏让位。
        if vw > 1320. {
            right = right.child(
                div()
                    .max_w(px(vw * 0.42))
                    .overflow_hidden()
                    .whitespace_nowrap()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(rgba(0xf7f4ee8c))
                    .child(ui::tracked(&show_name)),
            );
        }
        let bar = div()
            .relative()
            .flex_1()
            .min_w(px(0.))
            .h_full()
            .px(px(14.))
            .flex()
            .items_center()
            .justify_between()
            .occlude()
            // 真壳 `body.player-open .reader-top-actions`：
            // linear-gradient(player-bg 0%, color-mix(82%) 56%, transparent 100%)、无下边框。
            // 两段线性层精确还原 0/56/100 三档 alpha。
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .right(px(0.))
                    .h(px(31.36))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(rgba(0x0d0b09ff), 0.),
                        gpui::linear_color_stop(rgba(0x0d0b09d2), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top(px(31.36))
                    .left(px(0.))
                    .right(px(0.))
                    .bottom(px(0.))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(rgba(0x0d0b09d2), 0.),
                        gpui::linear_color_stop(rgba(0x0d0b0900), 1.),
                    )),
            )
            .child(left)
            .child(right)
            .into_any_element();
        let mut inner = bar;
        if series_rev > 0 {
            inner = div()
                .flex()
                .w_full()
                .h_full()
                .child(inner)
                .with_animation(
                    ("poster-top-left", series_rev),
                    Animation::new(std::time::Duration::from_millis(240))
                        .with_easing(gpui::ease_out_quint()),
                    move |el, t| {
                        let w = if open_series {
                            220. * t
                        } else {
                            220. * (1. - t)
                        };
                        el.pl(px(w))
                    },
                )
                .into_any_element();
        }
        if notes_rev > 0 {
            inner = div()
                .flex()
                .w_full()
                .h_full()
                .child(inner)
                .with_animation(
                    ("poster-top-right", notes_rev),
                    Animation::new(std::time::Duration::from_millis(240))
                        .with_easing(gpui::ease_out_quint()),
                    move |el, t| {
                        let w = if open_notes {
                            250. * t
                        } else {
                            250. * (1. - t)
                        };
                        el.pr(px(w))
                    },
                )
                .into_any_element();
        }
        div()
            .absolute()
            .top(px(15.))
            .left(px(side))
            .right(px(side))
            .h(px(56.))
            .flex()
            .child(inner)
            .into_any_element()
    }
}
