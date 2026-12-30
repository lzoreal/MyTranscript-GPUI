//! 应用顶栏（`topbar`）：品牌 / 页签 / 搜索 / 窗口按钮。
//!
//! 与 [`super::chrome_bar`] 的分工：那边是 console 主题那条 62px 横向播控台，
//! 这边是常规主题的 44 顶栏；两者都通过 `impl AppState` 挂在同一个外壳上。

use crate::app::*;
use crate::icons;
use crate::theme::{Palette, Shell};
use gpui::{
    Animation, AnimationExt, BoxShadow, Context, Div, FontWeight, Window, div, point, px, relative,
};

impl AppState {
    /// 真壳 `makeCtl()` 追加的 `.win-ctl`：迷你窗 / 最小化 / 最大化·还原 / 关闭。
    /// `bordered` 对应 `.win-ctl-app`（app 顶栏右侧隔一条竖线），阅读器顶栏则无边框。
    pub(crate) fn win_ctl_app(
        &self,
        p: &Palette,
        ids: (&'static str, &'static str, &'static str, &'static str),
        bordered: bool,
        window: &gpui::Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let motion = self.rt.motion();
        let btn = |id: &'static str, icon: &'static str, size: f32, close: bool| {
            let wash = if close {
                gpui::Hsla::from(crate::theme::tokens::alert_red())
            } else {
                gpui::Hsla::from(p.wash())
            };
            div()
                .id(id)
                .relative()
                .w(px(26.))
                .h(px(30.))
                .rounded(px(if p.sharp { 0. } else { 6. }))
                .overflow_hidden()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(motion.hover_wash(id, wash, px(0.)))
                .child(icons::icon(icon, size, p.dim))
        };
        let (id_mini, id_min, id_max, id_close) = ids;
        let mut box_ = div().flex().items_center().gap(px(2.));
        if bordered {
            box_ = box_
                .ml(px(4.))
                .pl(px(10.))
                .h_full()
                .border_l_1()
                .border_color(p.line);
        }
        box_.child(
            btn(id_mini, "win_mini", 13., false)
                .on_click(cx.listener(|this, _, _, cx| this.toggle_float(cx))),
        )
        .child(
            btn(id_min, "win_min", 12., false)
                .on_click(cx.listener(|_, _, window, _| window.minimize_window())),
        )
        .child(
            btn(
                id_max,
                if window.is_maximized() {
                    "win_restore"
                } else {
                    "win_max"
                },
                11.,
                false,
            )
            .on_click(cx.listener(|_, _, window, _| window.zoom_window())),
        )
        .child(
            btn(id_close, "x", 12., true)
                .on_click(cx.listener(|this, _, _, cx| this.save_and_quit(cx))),
        )
    }

    pub(crate) fn topbar(&self, p: &Palette, window: &mut Window, cx: &mut Context<Self>) -> Div {
        let title: String = match self.ui.page() {
            Page::Home => "首页".into(),
            Page::Library => "播客库".into(),
            Page::Show => self
                .show_by_slug(self.library.show_slug())
                .map(|s| s.name)
                .unwrap_or_else(|| "播客库".into()),
            Page::Episode => self
                .detail_show()
                .map(|s| s.name)
                .unwrap_or_else(|| "单集".into()),
            Page::LocalFiles => "本地文件".into(),
            Page::Downloads => "下载管理".into(),
            Page::Discover => "发现".into(),
            Page::Radio => "电台".into(),
            Page::Search => "搜索".into(),
            Page::Queue => "播放队列".into(),
            Page::History => "收听历史".into(),
            Page::Inbox => "收件箱".into(),
            Page::Stats => "统计与回顾".into(),
            Page::Favorites => "收藏".into(),
            Page::Bookmarks => "书签".into(),
            Page::Video => "视频播放".into(),
            Page::Notes => "笔记".into(),
            Page::Modes => "收听模式".into(),
            Page::Subs => "字幕中心".into(),
            Page::Excerpts => "摘录本".into(),
            Page::Bites => "片段库".into(),
            Page::Settings => "设置".into(),
            Page::Reader => "阅读".into(),
            Page::Audio => "音源".into(),
        };

        let surv = p.pack == crate::theme::Pack::Surveillance;
        let maxi = p.pack == crate::theme::Pack::MinimalMaxi;
        let mt = p.pack == crate::theme::Pack::MonoTech;
        // 真壳 `.icon-btn`：常规 36×36 / 圆角 8 / panel 底 / line 描边；
        // 播控台覆写为 26×26 / 直角 / 透明底 / line2 描边。悬停描边与图标颜色都走
        // Motion 渐变（不再瞬间跳色），且按钮完整落在顶栏边框内。
        let icon_button = |id: &'static str, icon: &'static str, console_style: bool| {
            let motion = self.rt.motion();
            let size = if console_style { 26. } else { 36. };
            let radius = if console_style || p.sharp || maxi || mt {
                0.
            } else if p.pack == crate::theme::Pack::Glass2 {
                999.
            } else {
                8.
            };
            let line = if maxi {
                crate::theme::tokens::clear()
            } else if console_style {
                p.line2
            } else {
                p.line
            };
            let bg = if console_style || surv || maxi {
                p.bg
            } else {
                p.panel
            };
            let to_border = if maxi {
                gpui::Hsla::from(crate::theme::tokens::clear())
            } else if console_style {
                gpui::Hsla::from(p.accent_ink)
            } else {
                gpui::Hsla::from(p.accent).opacity(0.45)
            };
            let to_icon = if mt {
                p.on_accent
            } else if console_style {
                p.accent_ink
            } else {
                p.ink
            };
            let border = motion.hover_color(id, line, to_border);
            let fg = motion.hover_color(id, p.muted, to_icon);
            div()
                .relative()
                .size(px(size))
                .rounded(px(radius))
                .border_1()
                .border_color(border)
                .bg(bg)
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .when(maxi, |d| {
                    d.child(motion.hover_wash(
                        id,
                        gpui::Hsla::from(crate::theme::tokens::fixed_rgb_f1f0ea()),
                        px(0.),
                    ))
                })
                .when(mt, |d| {
                    d.child(motion.hover_wash(id, gpui::Hsla::from(p.accent), px(0.)))
                })
                .child(icons::icon(
                    icon,
                    if console_style { 14. } else { 16. },
                    fg.into(),
                ))
                .child(motion.hover_probe(id, id))
        };

        let console = p.shell == Shell::Top;
        // 官方 `html[data-theme="console"] .topbar{height:44px;border-bottom:1px solid var(--line2);
        // background:var(--bg);padding:0 22px}`：左边只一个面包屑词，右边是「搜索我的播客、单集…」
        // 的输入条 + ⓘ / 滑杆两颗方按钮（没有头像）。
        if console {
            return div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(44.))
                .px(px(22.))
                .border_b_1()
                .border_color(p.line2)
                .bg(p.bg)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                            crate::winchrome::begin_drag();
                        })
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.accent_ink)
                                .child(crate::ui::tracked(&title.to_uppercase())),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        // 真壳 console `.top-actions{gap:4px}`；搜索条自己再留 6px
                        .gap(px(4.))
                        .when(self.ui.page() != Page::Home, |d| {
                            d.child(
                                div()
                                    .id("tb-console-search")
                                    .relative()
                                    .w(px(392.))
                                    .h(px(32.))
                                    .mr(px(6.))
                                    .rounded(p.r(8.))
                                    .border_1()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .px(px(10.))
                                    .cursor_pointer()
                                    .border_color(self.rt.motion().hover_color(
                                        "tb-console-search",
                                        p.line,
                                        p.dim,
                                    ))
                                    .child(icons::icon("search", 12., p.muted))
                                    .child(
                                        self.rt
                                            .motion()
                                            .hover_probe("tb-console-search", "tb-console-search"),
                                    )
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(11.5))
                                            .text_color(p.dim)
                                            .child("搜索我的播客、单集…"),
                                    )
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.page_mut() = Page::Search;
                                        cx.notify();
                                    })),
                            )
                        })
                        // 真壳播控台顶栏右侧：主题选择（i-theme）与设置（i-settings）两颗 26px 方按钮。
                        // 主题按钮打开可选的主题面板，不再循环轮换、也没有账号头像。
                        .child(
                            div()
                                .id("tb-theme")
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    let next = !this.ui.theme_pop_open();
                                    *this.ui.theme_pop_open_mut() = next;
                                    cx.notify();
                                }))
                                .child(icon_button("tb-theme-i", "theme", true)),
                        )
                        .child(
                            div()
                                .id("tb-settings")
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Settings, cx);
                                }))
                                .child(icon_button("tb-settings-i", "settings", true)),
                        )
                        // 真壳 `.win-ctl.win-ctl-app{margin-left:4px;padding-left:10px;border-left:1px solid var(--line)}`，
                        // 按钮 26 宽、gap2；关闭键 hover 红底。全部收在顶栏 44px 边框内。
                        .child(
                            div()
                                .ml(px(4.))
                                .pl(px(10.))
                                .h_full()
                                .border_l_1()
                                .border_color(p.line)
                                .flex()
                                .items_center()
                                .gap(px(2.))
                                .child(
                                    div()
                                        .id("tb-win-mini")
                                        .relative()
                                        .size(px(26.))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(self.rt.motion().hover_wash(
                                            "tb-win-mini",
                                            gpui::Hsla::from(p.wash()),
                                            px(0.),
                                        ))
                                        .child(icons::icon("win_mini", 13., p.dim))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.toggle_float(cx);
                                        })),
                                )
                                .child(
                                    div()
                                        .id("tb-win-min")
                                        .relative()
                                        .size(px(26.))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(self.rt.motion().hover_wash(
                                            "tb-win-min",
                                            gpui::Hsla::from(p.wash()),
                                            px(0.),
                                        ))
                                        .child(icons::icon("win_min", 12., p.dim))
                                        .on_click(
                                            cx.listener(|_, _, window, _| window.minimize_window()),
                                        ),
                                )
                                .child(
                                    div()
                                        .id("tb-win-max")
                                        .relative()
                                        .size(px(26.))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(self.rt.motion().hover_wash(
                                            "tb-win-max",
                                            gpui::Hsla::from(p.wash()),
                                            px(0.),
                                        ))
                                        .child(icons::icon(
                                            if window.is_maximized() {
                                                "win_restore"
                                            } else {
                                                "win_max"
                                            },
                                            11.,
                                            p.dim,
                                        ))
                                        .on_click(cx.listener(|_, _, window, _| {
                                            window.zoom_window();
                                        })),
                                )
                                .child(
                                    div()
                                        .id("tb-win-close")
                                        .relative()
                                        .size(px(26.))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(self.rt.motion().hover_wash(
                                            "tb-win-close",
                                            gpui::Hsla::from(crate::theme::tokens::alert_red()),
                                            px(0.),
                                        ))
                                        .child(icons::icon("x", 12., p.dim))
                                        .on_click(
                                            cx.listener(|this, _, _, cx| this.save_and_quit(cx)),
                                        ),
                                ),
                        ),
                );
        }
        div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(if maxi {
                76.
            } else if mt {
                52.
            } else if console {
                44.
            } else if p.pack.island() {
                64.
            } else if surv {
                50.
            } else {
                70.
            }))
            .px(px(if maxi {
                6.
            } else if mt {
                14.
            } else if console {
                22.
            } else if surv {
                14.
            } else {
                28.
            }))
            .when(p.pack.island(), |d| {
                // 真壳 `.main` 左右内距：液态玻璃 26、Glass2 32；顶栏跟正文同边距。
                d.relative()
                    .mx(px(crate::layout::main_gutter(p.pack)))
                    .mt(px(14.))
                    .rounded(px(if p.pack == crate::theme::Pack::LiquidGlass {
                        22.
                    } else {
                        20.
                    }))
                    .border_1()
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(20.))
                            .right(px(20.))
                            .h(px(1.))
                            .bg(crate::theme::tokens::white_17()),
                    )
            })
            .when(!p.pack.island(), |d| d.border_b_1())
            .border_color(if maxi {
                crate::theme::tokens::fixed_rgb_e3e2db()
            } else if surv {
                p.line
            } else {
                match p.kind {
                    // news `.topbar` 是 1px ink；plate/console 用 line2；其余 line
                    crate::theme::Kind::News => p.ink,
                    crate::theme::Kind::Plate | crate::theme::Kind::Console => p.line2,
                    _ => p.line,
                }
            })
            .bg(if maxi {
                gpui::Background::from(crate::theme::tokens::fixed_rgba_fafaf7eb())
            } else if mt {
                gpui::Background::from(p.nav)
            } else if surv {
                gpui::Background::from(crate::theme::tokens::fixed_rgba_0a0e0cff())
            } else if p.pack == crate::theme::Pack::LiquidGlass {
                // 真壳 liquid-glass `.topbar`：150° 白 15% → 白 4% → 深蓝 22% 的玻璃条
                gpui::linear_gradient(
                    150.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff26(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a101e38(), 1.),
                )
            } else {
                gpui::Background::from(p.bg)
            })
            .child(
                div()
                    .id("tb-panel")
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .cursor_pointer()
                    .on_mouse_down(gpui::MouseButton::Left, |_, _window, _| {
                        crate::winchrome::begin_drag();
                    })
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.prefs.sidebar_mut() = !this.prefs.sidebar();
                        this.save();
                        cx.notify();
                    }))
                    .child(icons::icon("panel", 17., p.muted))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(7.))
                            .child(
                                div()
                                    .font_family(if mt { "Consolas" } else { "Segoe UI" })
                                    .text_size(crate::ui::fs(12.5))
                                    .font_weight(if mt {
                                        FontWeight::BOLD
                                    } else {
                                        FontWeight::MEDIUM
                                    })
                                    .when(mt, |d| d.text_color(p.ink))
                                    .child(title),
                            )
                            .when(!surv && !p.pack.island() && !maxi && !mt, |d| {
                                d.child(
                                    div()
                                        .text_size(crate::ui::fs(10.5))
                                        .text_color(p.muted)
                                        .child(format!(
                                            "· {}",
                                            if self.prefs.pack() == crate::theme::Pack::None {
                                                self.prefs.kind().label()
                                            } else {
                                                self.prefs.pack().label()
                                            }
                                        )),
                                )
                            }),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    // 真壳 `.topbar .search-global{display:none}`：顶栏不放搜索图标；
                    // 只保留主题选择与设置两颗 36px 方按钮（没有账号头像）。
                    // 监控美学顶栏：非首页显示真壳的搜索输入条（275×34 方框 + 提示词）。
                    .when(
                        (surv || p.pack.island() || maxi || mt) && self.ui.page() != Page::Home,
                        |d| {
                            let glass = p.pack == crate::theme::Pack::LiquidGlass;
                            let g2 = p.pack == crate::theme::Pack::Glass2;
                            d.child(
                                div()
                                    .id(if mt {
                                        "tb-mono-search"
                                    } else if maxi {
                                        "tb-maxi-search"
                                    } else if g2 {
                                        "tb-g2-search"
                                    } else if glass {
                                        "tb-lg-search"
                                    } else {
                                        "tb-surv-search"
                                    })
                                    .w(px(if glass || g2 { 275. } else { 300. }))
                                    .h(px(34.))
                                    .mr(px(if maxi { 30. } else { 6. }))
                                    .rounded(px(if glass || g2 { 999. } else { 0. }))
                                    .border_1()
                                    .border_color(if mt {
                                        p.line
                                    } else if maxi {
                                        crate::theme::tokens::fixed_rgb_deddd6()
                                    } else if glass {
                                        crate::theme::tokens::fixed_rgba_ffffff24()
                                    } else if g2 {
                                        crate::theme::tokens::fixed_rgba_ffffffb8()
                                    } else {
                                        p.line
                                    })
                                    .bg(if mt {
                                        p.panel
                                    } else if maxi {
                                        crate::theme::tokens::clear()
                                    } else if glass {
                                        crate::theme::tokens::fixed_rgba_060a1466()
                                    } else if g2 {
                                        crate::theme::tokens::fixed_rgba_ffffff8c()
                                    } else {
                                        p.panel
                                    })
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .px(px(if glass { 12. } else { 10. }))
                                    .when(maxi, |d| d.border_t_0().border_l_0().border_r_0())
                                    .cursor_pointer()
                                    .child(icons::icon("search", 13., p.muted))
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(11.5))
                                            .text_color(p.muted)
                                            .child("搜索我的播客、单集…"),
                                    )
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.page_mut() = Page::Search;
                                        cx.notify();
                                    })),
                            )
                        },
                    )
                    .child(
                        div()
                            .id("tb-theme")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                let next = !this.ui.theme_pop_open();
                                *this.ui.theme_pop_open_mut() = next;
                                if next {
                                    *this.ui.theme_pop_gen_mut() += 1;
                                }
                                cx.notify();
                            }))
                            .child(icon_button("tb-theme-i", "theme", false)),
                    )
                    .child(
                        div()
                            .id("tb-settings")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.go(Page::Settings, cx);
                            }))
                            .child(icon_button("tb-settings-i", "settings", false)),
                    )
                    .child(self.win_ctl_app(
                        p,
                        ("tb-win-mini", "tb-win-min", "tb-win-max", "tb-win-close"),
                        true,
                        window,
                        cx,
                    )),
            )
    }

    /// 顶栏主题选择弹层（真壳 `#themePop`）：3 列 96px 色卡，基础主题 + 主题包一起列，
    /// 点哪张直接切哪套；不循环轮换。挂在窗口根层，带 160ms 淡入 + 上移 4px 入场。
    pub(crate) fn theme_picker_layer(
        &self,
        p: &Palette,
        _vw: f32,
        cx: &mut Context<Self>,
    ) -> gpui::AnyElement {
        let now_kind = self.prefs.kind();
        let now_pack = self.prefs.pack();
        type Item = (
            &'static str,
            Palette,
            bool,
            Option<crate::theme::Kind>,
            Option<crate::theme::Pack>,
        );
        let mut items: Vec<Item> = Vec::new();
        for k in crate::theme::Kind::ALL {
            items.push((
                k.label(),
                k.palette(),
                now_pack == crate::theme::Pack::None && now_kind == k,
                Some(k),
                None,
            ));
        }
        for pk in crate::theme::Pack::PACKS {
            items.push((
                pk.label(),
                now_kind.palette().with_pack(pk),
                now_pack == pk,
                None,
                Some(pk),
            ));
        }

        let motion = self.rt.motion().clone();
        let mut rows: Vec<Div> = Vec::new();
        for (ri, chunk) in items.chunks(3).enumerate() {
            let mut row = div().flex().items_start().gap(px(8.));
            for (ci, (label, kp, on, kk, pp)) in chunk.iter().enumerate() {
                let idx = ri * 3 + ci;
                let label = *label;
                let kp = *kp;
                let on = *on;
                let kk = *kk;
                let pp = *pp;
                let (sw_bg, sw_accent, sw_a2) = match (kk, pp) {
                    (Some(k), _) => {
                        let (b, a) = k.swatch();
                        (b, a, a)
                    }
                    (_, Some(pk)) => pk.swatch(),
                    _ => crate::theme::Pack::None.swatch(),
                };
                let key = format!("theme-swatch-{idx}");
                let swborder = if kp.dark {
                    gpui::Hsla::from(crate::theme::tokens::white_19())
                } else {
                    gpui::Hsla::from(kp.ink).opacity(0.18)
                };
                let base_border = if on {
                    gpui::Hsla::from(p.accent_ink)
                } else {
                    gpui::Hsla::from(p.ink).opacity(0.14)
                };
                let base_name = if on {
                    gpui::Hsla::from(p.ink)
                } else {
                    gpui::Hsla::from(p.muted)
                };
                let hover_border = gpui::Hsla::from(p.accent);
                let border = if on {
                    base_border
                } else {
                    motion.hover_color(&key, base_border, hover_border)
                };
                let name_color = if on {
                    base_name
                } else {
                    motion.hover_color(&key, base_name, gpui::Hsla::from(p.ink))
                };
                let mut card = div()
                    .id(("theme-swatch", idx))
                    .relative()
                    .w(px(96.))
                    .p(px(7.))
                    .flex()
                    .flex_col()
                    .gap(px(8.))
                    .rounded(px(if p.sharp { 0. } else { 8. }))
                    .border_1()
                    .border_color(border)
                    .bg(p.bg)
                    .cursor_pointer()
                    .when(on, |d| {
                        d.shadow(vec![BoxShadow {
                            color: p.accent.opacity(0.9).into(),
                            blur_radius: px(0.),
                            spread_radius: px(1.),
                            inset: true,
                            offset: point(px(0.), px(0.)),
                        }])
                    })
                    .child(
                        div()
                            .w_full()
                            .h(px(32.))
                            .relative()
                            .rounded(px(if p.sharp { 0. } else { 8. }))
                            .bg(gpui::rgb(sw_bg))
                            .border_1()
                            .border_color(swborder)
                            .when(pp.is_some(), |d| {
                                d.child(
                                    div()
                                        .absolute()
                                        .top(px(0.))
                                        .right(px(0.))
                                        .bottom(px(0.))
                                        .w(relative(0.26))
                                        .bg(gpui::rgb(sw_a2).opacity(0.85)),
                                )
                            })
                            .child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .h(px(7.))
                                    .bg(gpui::rgb(sw_accent)),
                            ),
                    )
                    .child(
                        div()
                            .w_full()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(name_color)
                            .overflow_hidden()
                            .whitespace_nowrap()
                            .child(if on {
                                format!("✓ {label}")
                            } else {
                                label.to_string()
                            }),
                    )
                    .child(motion.hover_probe(key.clone(), key))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.apply_theme_choice(kk, pp, cx);
                    }));
                if on {
                    card = card.border_color(p.accent_ink);
                }
                row = row.child(card);
            }
            rows.push(row);
        }

        let weak_rect = cx.entity().downgrade();
        let mut panel = div()
            .id("theme-pop")
            .absolute()
            .top(px(62.))
            .right(px(if p.pack.poster() { 14. } else { 28. }))
            .w(px(310.))
            .p(px(10.))
            .flex()
            .flex_col()
            .gap(px(8.))
            .rounded(px(if p.sharp { 0. } else { 8. }))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .occlude()
            .shadow(vec![BoxShadow {
                color: crate::theme::tokens::fixed_rgba_00000073().into(),
                blur_radius: px(36.),
                spread_radius: px(0.),
                inset: false,
                offset: point(px(0.), px(18.)),
            }]);
        for r in rows {
            panel = panel.child(r);
        }
        // 记录弹层真实布局矩形，供「点外部关闭」判定使用（不写死尺寸/位置）。
        panel = panel.child(div().absolute().top(px(0.)).left(px(0.)).size_full().child(
            gpui::canvas(
                |_, _, _| {},
                move |bounds: gpui::Bounds<gpui::Pixels>, _, _, cx| {
                    let rect = (
                        bounds.left().as_f32(),
                        bounds.top().as_f32(),
                        bounds.size.width.as_f32(),
                        bounds.size.height.as_f32(),
                    );
                    let _ = weak_rect.update(cx, |this, _| {
                        if this.ui.theme_pop_rect() != Some(rect) {
                            *this.ui.theme_pop_rect_mut() = Some(rect);
                        }
                    });
                },
            ),
        ));
        let closing = self.ui.theme_pop_closing().is_some() && !self.ui.theme_pop_open();
        let pop_generation = self.ui.theme_pop_gen();
        panel
            .with_animation(
                gpui::ElementId::Name(
                    format!(
                        "theme-pop-{}-{pop_generation}",
                        if closing { "out" } else { "in" }
                    )
                    .into(),
                ),
                Animation::new(crate::motion::anim_dur(if closing {
                    crate::motion::THEME_POP_OUT_MS
                } else {
                    crate::motion::THEME_POP_IN_MS
                }))
                .with_easing(move |t| {
                    if closing {
                        t * t
                    } else {
                        1. - (1. - t).powi(5)
                    }
                }),
                move |el, t| {
                    if closing {
                        el.opacity(1. - t).top(px(62. - 4. * t))
                    } else {
                        el.opacity(t).top(px(62. - 4. * (1. - t)))
                    }
                },
            )
            .into_any_element()
    }
}
