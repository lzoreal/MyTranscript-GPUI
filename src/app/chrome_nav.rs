use crate::app::*;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnimationExt, AnyElement, Context, Div, FontWeight, div, px};
impl AppState {
    pub(crate) fn nav_row(
        &self,
        p: &Palette,
        icon: &'static str,
        label: &'static str,
        page: Page,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let active = self.nav_active(&page);
        // `.nav button.active`：默认 accent 24% 洗底 + 左 2px accent 竖条；apple / spotify 各自覆盖
        // 监控美学真壳 `.nav button.active`：16% 红底 + 1px 红框 + 3px 红竖条，
        // 文字和图标都切成纯白（其它主题沿用各自配色）。
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let island = p.pack.island();
        let light = p.pack == crate::theme::Pack::Glass2;
        let maxi = p.pack == crate::theme::Pack::MinimalMaxi;
        let mono = p.pack == crate::theme::Pack::MonoTech;
        let (act_bg, act_fg, act_ico) = if mono {
            (
                crate::theme::tokens::fixed_rgb_c6ff3d(),
                crate::theme::tokens::fixed_rgb_0a0b0c(),
                crate::theme::tokens::fixed_rgb_0a0b0c(),
            )
        } else if maxi {
            (
                crate::theme::tokens::clear(),
                crate::theme::tokens::fixed_rgb_0b0b0c(),
                crate::theme::tokens::fixed_rgb_e10d00(),
            )
        } else if surv {
            (
                p.accent.opacity(0.16),
                crate::theme::tokens::white_solid(),
                crate::theme::tokens::white_solid(),
            )
        } else if light {
            // 真壳 glass2 `.nav button.active`：白 82% 玻璃胶囊 + 深字 + 蓝图标。
            (
                crate::theme::tokens::fixed_rgba_ffffffd1(),
                crate::theme::tokens::fixed_rgb_16223a(),
                crate::theme::tokens::fixed_rgb_3356ff(),
            )
        } else if island {
            // 真壳液态玻璃 `.nav button.active`：120° 青 26%→紫 16% 渐变玻璃 + 青 42% 边。
            (
                p.accent.opacity(0.20),
                crate::theme::tokens::white_solid(),
                crate::theme::tokens::white_solid(),
            )
        } else {
            match p.kind {
                crate::theme::Kind::Apple => (
                    crate::theme::tokens::apple_nav_bg(),
                    crate::theme::tokens::apple_accent(),
                    crate::theme::tokens::apple_accent(),
                ),
                crate::theme::Kind::Spotify => (
                    crate::theme::tokens::spotify_nav_bg(),
                    crate::theme::tokens::white_solid(),
                    p.accent,
                ),
                crate::theme::Kind::News => (p.ink.opacity(0.06), p.ink, p.accent_ink),
                _ => (p.accent.opacity(0.24), p.nav_in, p.accent_ink),
            }
        };
        let radius = if p.sharp || maxi || mono {
            px(0.)
        } else if island {
            px(14.)
        } else {
            px(6.)
        };
        let hover_v = self.rt.motion().hover_target(label);
        let act_v = if active { 1.0 } else { 0.0 };
        // 动效闭包必须 'static：颜色先拷成副本
        let wash = p.wash();
        let act_bg_owned = act_bg;
        div()
            .id(label)
            .relative()
            .flex()
            .items_center()
            .gap(px(12.))
            .h(px(if maxi {
                34.
            } else if mono {
                28.
            } else {
                30.
            }))
            .mb(px(if maxi || mono { 2. } else { 4. }))
            .px(px(if maxi {
                6.
            } else if mono {
                10.
            } else {
                12.
            }))
            .rounded(radius)
            .cursor_pointer()
            .font_family(if mono { "Consolas" } else { ".SystemUIFont" })
            .text_size(crate::ui::fs(if maxi || mono { 11. } else { 12.5 }))
            .when(mono, |el| {
                el.text_color(p.nav_muted)
                    .gap(px(10.))
                    .font_weight(FontWeight::MEDIUM)
            })
            .when(maxi, |el| {
                el.text_color(p.dim)
                    .font_weight(FontWeight::SEMIBOLD)
                    .gap(px(10.))
            })
            .when(active, |el| {
                if surv {
                    el.border_1().border_color(p.accent).text_color(act_fg)
                } else if light {
                    el.text_color(act_fg)
                } else if maxi {
                    el.text_color(act_fg)
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .pl(px(12.))
                } else if island {
                    el.border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_8fe3ff6b())
                        .text_color(act_fg)
                } else {
                    el.border_l_1()
                        .border_color(if p.kind == crate::theme::Kind::News {
                            p.status()
                        } else {
                            p.accent
                        })
                        .pl(px(11.))
                        .text_color(act_fg)
                }
            })
            .when(active && surv, |el| {
                el.child(
                    div()
                        .absolute()
                        .top_0()
                        .left_0()
                        .bottom_0()
                        .w(px(3.))
                        .bg(p.accent),
                )
            })
            .when(active && maxi, |el| {
                el.child(
                    div()
                        .absolute()
                        .top(px(2.))
                        .left_0()
                        .bottom(px(2.))
                        .w(px(2.))
                        .bg(crate::theme::tokens::fixed_rgb_ff3b2f()),
                )
            })
            .when(!active, |el| el.text_color(p.muted))
            // 悬停洗底：弹簧 0→1 渐变（`.hover()` 是瞬时样式，没有过渡）
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .rounded(radius)
                    .bg(wash.opacity(0.))
                    .with_spring(
                        crate::motion::eid("nav-hv", label),
                        crate::motion::spring(hover_v),
                        move |d, v| d.bg(wash.opacity(v)),
                    ),
            )
            // 当前页底色：换页时旧格 1→0、新格 0→1，两格交叉淡入淡出
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .rounded(radius)
                    .bg(act_bg_owned.opacity(0.))
                    .with_spring(
                        crate::motion::eid("nav-act", label),
                        crate::motion::spring(act_v),
                        move |d, v| d.bg(act_bg_owned.opacity(v)),
                    ),
            )
            .on_hover(cx.listener(move |this, on: &bool, _, cx| {
                this.rt.motion().set_hovered(label, *on);
                cx.notify();
            }))
            // 按下反馈：GPUI 的 .active() 是即时样式（按下即深一档），作为点击确认
            .active(|s| s.bg(p.ink.opacity(0.04)))
            .when(maxi, |el| {
                el.child(
                    div()
                        .size(px(24.))
                        .rounded(px(5.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .bg(if active {
                            crate::theme::tokens::fixed_rgb_fbe4e1()
                        } else {
                            crate::theme::tokens::fixed_rgb_f0efe9()
                        })
                        .child(icons::icon(icon, 14., if active { act_ico } else { p.dim })),
                )
                .child(div().child(ui::tracked(label)))
            })
            .when(mono, |el| {
                el.child(icons::icon(
                    icon,
                    14.,
                    if active { act_ico } else { p.nav_muted },
                ))
                .child(div().child(ui::tracked(label)))
            })
            .when(!maxi && !mono, |el| {
                el.child(icons::icon(
                    icon,
                    16.,
                    if active { act_ico } else { p.muted },
                ))
                .child(label.to_string())
            })
            .on_click(cx.listener(move |this, _, window, cx| {
                let target = page;
                if target == Page::Search {
                    this.open_search_blank(window, cx);
                } else {
                    this.go(target, cx);
                }
            }))
            .into_any_element()
    }
    pub(crate) fn sidebar(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let section = |title: &'static str| {
            div()
                .pt(px(10.))
                .pb(px(10.))
                .px(px(12.))
                .text_size(crate::ui::fs(10.5))
                .text_color(p.muted)
                .child(title)
        };

        let surv = p.pack == crate::theme::Pack::Surveillance;
        let island = p.pack.island();
        let light = p.pack == crate::theme::Pack::Glass2;
        let maxi = p.pack == crate::theme::Pack::MinimalMaxi;
        let mono = p.pack == crate::theme::Pack::MonoTech;
        let lg = p.pack == crate::theme::Pack::LiquidGlass;
        let brand = if mono {
            div()
                .flex()
                .items_center()
                .gap(px(11.))
                .mx(px(6.))
                .px(px(0.))
                .pb(px(16.))
                .mb(px(12.))
                .border_b_1()
                .border_color(crate::theme::tokens::fixed_rgb_2a2c2e())
                .child(
                    div()
                        .size(px(38.))
                        .rounded(px(8.))
                        // 真壳 `.brand-mark`：140° accent2→accent，圆角 8，24px 对话气泡图标。
                        .bg(linear_gradient(
                            140.,
                            linear_color_stop(p.accent2, 0.),
                            linear_color_stop(p.accent, 1.),
                        ))
                        .shadow(vec![gpui::BoxShadow {
                            color: p.accent.opacity(0.7).into(),
                            blur_radius: px(22.),
                            spread_radius: px(-12.),
                            inset: false,
                            offset: gpui::point(px(0.), px(10.)),
                        }])
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("brand", 24., p.on_accent)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(12.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(p.ink)
                                .child(ui::tracked("MYTRANSCRIPT")),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(9.))
                                .text_color(p.muted)
                                .child(ui::tracked("LISTEN · READ")),
                        ),
                )
        } else if maxi {
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .px(px(6.))
                .pb(px(28.))
                .mb(px(18.))
                .border_b_1()
                .border_color(crate::theme::tokens::fixed_rgb_e3e2db())
                .child(
                    div()
                        .size(px(38.))
                        .rounded(px(8.))
                        .bg(linear_gradient(
                            140.,
                            linear_color_stop(p.accent2, 0.),
                            linear_color_stop(p.accent, 1.),
                        ))
                        .shadow(vec![gpui::BoxShadow {
                            color: p.accent.opacity(0.7).into(),
                            blur_radius: px(22.),
                            spread_radius: px(-12.),
                            inset: false,
                            offset: gpui::point(px(0.), px(10.)),
                        }])
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("brand", 24., p.on_accent)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .text_size(crate::ui::fs(14.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(p.ink)
                                .child(ui::tracked("MYTRANSCRIPT")),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(9.))
                                .text_color(p.muted)
                                .child(ui::tracked("LISTEN · READ")),
                        ),
                )
        } else if surv {
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .px(px(6.))
                .pb(px(16.))
                .mb(px(12.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .size(px(38.))
                        .rounded(px(8.))
                        .bg(linear_gradient(
                            140.,
                            linear_color_stop(p.accent2, 0.),
                            linear_color_stop(p.accent, 1.),
                        ))
                        .shadow(vec![gpui::BoxShadow {
                            color: p.accent.opacity(0.7).into(),
                            blur_radius: px(22.),
                            spread_radius: px(-12.),
                            inset: false,
                            offset: gpui::point(px(0.), px(10.)),
                        }])
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("brand", 24., p.on_accent)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.ink)
                                .child("MYTRANSCRIPT"),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(9.))
                                .text_color(p.muted)
                                .child("LISTEN · READ"),
                        ),
                )
        } else {
            let drop_shadow = |color: gpui::Rgba, blur: f32, spread: f32, y: f32| {
                vec![gpui::BoxShadow {
                    color: color.into(),
                    blur_radius: px(blur),
                    spread_radius: px(spread),
                    inset: false,
                    offset: gpui::point(px(0.), px(y)),
                }]
            };
            // 真壳 `.brand-mark` 底座：38×38 / radius 8 / 140° accent2→accent / 24px 气泡声纹图标；
            // 只有 apple、spotify、news、plate、console 与液态玻璃各自覆盖尺寸或底色。
            let (mk_size, mk_round, mk_bg, mk_fg, mk_icon, mk_border, mk_shadow) = if p
                .pack
                .poster()
            {
                (
                    34.,
                    999.,
                    gpui::Background::from(crate::theme::tokens::fixed_rgba_ffffff0f()),
                    p.ink,
                    16.,
                    Some(crate::theme::tokens::fixed_rgba_ffffff1a()),
                    Vec::new(),
                )
            } else if light {
                // glass2 只改外壳与页面卡片，品牌标沿用底座 formula：粉 accent2 → 蓝 accent。
                (
                    38.,
                    8.,
                    linear_gradient(
                        140.,
                        linear_color_stop(p.accent2, 0.),
                        linear_color_stop(p.accent, 1.),
                    ),
                    p.on_accent,
                    24.,
                    None,
                    drop_shadow(crate::theme::tokens::fixed_rgba_3356ffb3(), 22., -12., 10.),
                )
            } else if island {
                // 液态玻璃 `.brand-mark`：40 / radius 14 / 白→青蓝淡紫渐变，24px 图标。
                (
                    40.,
                    14.,
                    linear_gradient(
                        145.,
                        linear_color_stop(crate::theme::tokens::fixed_rgba_ffffffeb(), 0.),
                        linear_color_stop(crate::theme::tokens::fixed_rgba_9bd0ffd9(), 1.),
                    ),
                    crate::theme::tokens::fixed_rgba_06101cff(),
                    24.,
                    None,
                    Vec::new(),
                )
            } else {
                match p.kind {
                    crate::theme::Kind::Apple => (
                        38.,
                        8.,
                        linear_gradient(
                            145.,
                            linear_color_stop(crate::theme::tokens::fixed_rgb_9b4bd6(), 0.),
                            linear_color_stop(crate::theme::tokens::fixed_rgb_7d2bbd(), 1.),
                        ),
                        crate::theme::tokens::fixed_rgb_ffffffff(),
                        24.,
                        None,
                        drop_shadow(crate::theme::tokens::fixed_rgba_7d2bbd73(), 24., -12., 10.),
                    ),
                    crate::theme::Kind::Spotify => (
                        38.,
                        19.,
                        gpui::Background::from(crate::theme::tokens::fixed_rgb_1db954()),
                        crate::theme::tokens::fixed_rgb_000000(),
                        24.,
                        None,
                        drop_shadow(crate::theme::tokens::fixed_rgba_1db954a6(), 24., -10., 8.),
                    ),
                    crate::theme::Kind::News => (
                        30.,
                        0.,
                        gpui::Background::from(crate::theme::tokens::clear()),
                        p.ink,
                        15.,
                        Some(p.ink),
                        Vec::new(),
                    ),
                    crate::theme::Kind::Plate => (
                        30.,
                        0.,
                        gpui::Background::from(crate::theme::tokens::clear()),
                        p.accent_ink,
                        15.,
                        Some(p.line),
                        Vec::new(),
                    ),
                    crate::theme::Kind::Console => (
                        26.,
                        0.,
                        gpui::Background::from(crate::theme::tokens::clear()),
                        p.accent_ink,
                        14.,
                        Some(p.line),
                        Vec::new(),
                    ),
                    crate::theme::Kind::Prototype => (
                        38.,
                        8.,
                        linear_gradient(
                            140.,
                            linear_color_stop(p.accent2, 0.),
                            linear_color_stop(p.accent, 1.),
                        ),
                        p.on_accent,
                        24.,
                        None,
                        drop_shadow(p.accent.opacity(0.7), 22., -12., 10.),
                    ),
                }
            };
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .px(px(if light {
                    8.
                } else if island {
                    6.
                } else {
                    10.
                }))
                .pb(px(if light {
                    22.
                } else if island {
                    10.
                } else {
                    26.
                }))
                .child(
                    div()
                        .size(px(mk_size))
                        .rounded(px(mk_round))
                        .bg(mk_bg)
                        .when(mk_border.is_some(), |d| {
                            d.border_1().border_color(mk_border.unwrap_or(p.ink))
                        })
                        .shadow(mk_shadow)
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("brand", mk_icon, mk_fg)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .text_size(crate::ui::fs(if island { 20. } else { 19. }))
                                .font_weight(FontWeight::BOLD)
                                .child("MyTranscript"),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .text_size(crate::ui::fs(if island { 8.5 } else { 9.5 }))
                                .text_color(p.muted)
                                .child(if island {
                                    ui::tracked("LISTEN · READ")
                                } else {
                                    ui::tracked("Listen · Read")
                                }),
                        ),
                )
        };

        // 侧栏顺序与显隐：设置页「侧边栏」面板改 `sidebar_order` / `nav_hidden`，
        // 模块开关关掉的入口这里直接不画。
        let base = Self::sidebar_items();
        let order = self.sidebar_order_clean();
        let mut items = div().flex().flex_col();
        let mut items2 = div().flex().flex_col();
        for id in order.iter() {
            let Some((_, icon, label, page)) = base.iter().find(|(i, _, _, _)| i == id) else {
                continue;
            };
            // 真壳 applySidebarCustomization：`!hidden.has(route) && routeModuleAllows(route)`
            if !self.sidebar_module_on(id) || self.sidebar_hidden(id) {
                continue;
            }
            if Self::sidebar_is_top(id) {
                items = items.child(self.nav_row(p, icon, label, *page, cx));
            } else {
                items2 = items2.child(self.nav_row(p, icon, label, *page, cx));
            }
        }

        use gpui::{linear_color_stop, linear_gradient};
        div()
            .flex()
            .flex_col()
            .w(px(if island {
                // 液态玻璃 262（列 276-14 边）；Glass2 继承基础列 238 → 岛宽 224
                crate::layout::rail_w(p.pack) - 14.
            } else {
                crate::layout::SIDEBAR_W
            }))
            .h_full()
            .flex_shrink_0()
            .when(island, |d| {
                // 真壳玻璃包 `.sidebar`：14 边距 + 262 岛宽，圆角 30（玻璃 2 是 26）。
                // 液态玻璃：152° 白 17% → 白 5% → 深蓝 42%，叠在底光上形成亮蓝玻璃岛。
                let lg = p.pack == crate::theme::Pack::LiquidGlass;
                d.relative()
                    .rounded(px(if lg { 30. } else { 26. }))
                    .border_1()
                    .border_color(p.line)
                    .bg(if lg {
                        linear_gradient(
                            152.,
                            linear_color_stop(crate::theme::tokens::white_17(), 0.),
                            linear_color_stop(crate::theme::tokens::fixed_rgba_080e1a6b(), 1.),
                        )
                    } else if light {
                        // 真壳 glass2 `.sidebar`：170° 白 50% → 白 22%。
                        linear_gradient(
                            170.,
                            linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff80(), 0.),
                            linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff38(), 1.),
                        )
                    } else {
                        gpui::Background::from(p.panel)
                    })
                    // 镜面高光：顶边一道 1px 亮线 + 左上斜向反光
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(18.))
                            .right(px(18.))
                            .h(px(1.))
                            .bg(crate::theme::tokens::white_18()),
                    )
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(0.))
                            .right(px(0.))
                            .h(px(120.))
                            .rounded(px(if lg { 30. } else { 26. }))
                            .bg(linear_gradient(
                                160.,
                                linear_color_stop(crate::theme::tokens::white_08(), 0.),
                                linear_color_stop(crate::theme::tokens::white_0(), 1.),
                            )),
                    )
            })
            .when(!island, |d| {
                if surv {
                    // 真壳 surveillance `.sidebar{padding:18px 12px;border-right:1px solid #29332e}`
                    d.relative()
                        .border_r_1()
                        .border_color(p.line)
                        .bg(linear_gradient(
                            180.,
                            linear_color_stop(crate::theme::tokens::fixed_rgba_0d1210ff(), 0.),
                            linear_color_stop(crate::theme::tokens::fixed_rgba_080c0aff(), 1.),
                        ))
                } else if maxi {
                    d.bg(p.bg)
                        .border_r_1()
                        .border_color(crate::theme::tokens::fixed_rgb_e3e2db())
                } else if mono {
                    d.bg(p.nav).border_r_1().border_color(p.line)
                } else {
                    d.bg(p.panel).border_r_1().border_color(p.hair())
                }
            })
            .px(px(if maxi {
                18.
            } else if mono || surv {
                12.
            } else if light {
                14.
            } else if island {
                12.
            } else {
                14.
            }))
            .pt(px(if maxi {
                28.
            } else if mono {
                18.
            } else if light {
                24.
            } else if island {
                20.
            } else if surv {
                18.
            } else {
                22.
            }))
            .pb(px(18.))
            .child(brand)
            .child(section("工作台"))
            .child(items)
            .child(
                div()
                    .mt(px(4.))
                    .pt(px(8.))
                    .border_t_1()
                    .border_color(p.hair())
                    .flex()
                    .flex_col()
                    .child(section("你的收听"))
                    .child(items2),
            )
            .child(div().flex_1())
            .child(
                div().mt(px(12.)).px(px(if surv { 0. } else { 8. })).child(
                    div()
                        .id("add-rss")
                        .relative()
                        .w_full()
                        .py(px(9.))
                        .border_1()
                        .border_color(if surv {
                            p.accent
                        } else if lg {
                            crate::theme::tokens::clear()
                        } else if light {
                            crate::theme::tokens::fixed_rgba_16223a24()
                        } else {
                            p.ink
                        })
                        .when(surv, |d| d.bg(p.accent))
                        .when(lg, |d| {
                            d.rounded(px(14.)).py(px(11.)).bg(gpui::linear_gradient(
                                120.,
                                gpui::linear_color_stop(
                                    crate::theme::tokens::fixed_rgba_9fe8ffff(),
                                    0.,
                                ),
                                gpui::linear_color_stop(
                                    crate::theme::tokens::fixed_rgba_c9b4ffff(),
                                    1.,
                                ),
                            ))
                        })
                        .when(light, |d| {
                            // 玻璃 2.0：白玻璃胶囊（与设置/发现页按钮一致），不再是方角黑描边。
                            d.rounded(px(999.))
                                .py(px(11.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffffb8())
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .gap(px(6.))
                        .text_size(crate::ui::fs(if surv { 11. } else { 12. }))
                        .font_weight(FontWeight::BOLD)
                        .when(surv, |d| d.font_family("Consolas"))
                        .text_color(if surv {
                            gpui::Hsla::from(p.on_accent)
                        } else if lg {
                            gpui::Hsla::from(crate::theme::tokens::fixed_rgb_06101c())
                        } else if light {
                            gpui::Hsla::from(p.ink)
                        } else {
                            self.rt.motion().hover_color("add-rss", p.ink, p.bg)
                        })
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            "add-rss",
                            if surv {
                                gpui::hsla(0., 0., 1., 0.18)
                            } else if lg {
                                gpui::hsla(0., 0., 1., 0.)
                            } else if light {
                                gpui::Hsla::from(crate::theme::tokens::fixed_rgba_16223a14())
                            } else {
                                gpui::Hsla::from(p.ink)
                            },
                            px(0.),
                        ))
                        .child(icons::icon(
                            "plus",
                            13.,
                            if surv {
                                p.on_accent
                            } else if lg {
                                crate::theme::tokens::fixed_rgb_06101c()
                            } else if light {
                                p.ink
                            } else {
                                gpui::Rgba::from(
                                    self.rt.motion().hover_color("add-rss", p.ink, p.bg),
                                )
                            },
                        ))
                        .child("添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
            )
    }
}
