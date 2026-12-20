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
                gpui::rgb(0xc6ff3d),
                gpui::rgb(0x0a0b0c),
                gpui::rgb(0x0a0b0c),
            )
        } else if maxi {
            (
                gpui::rgba(0x00000000),
                gpui::rgb(0x0b0b0c),
                gpui::rgb(0xe10d00),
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
                gpui::rgba(0xffffffd1),
                gpui::rgb(0x16223a),
                gpui::rgb(0x3356ff),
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
            .text_size(px(if maxi || mono { 11. } else { 12.5 }))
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
                        .border_color(gpui::rgba(0x8fe3ff6b))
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
                        .bg(gpui::rgb(0xff3b2f)),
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
                            gpui::rgb(0xfbe4e1)
                        } else {
                            gpui::rgb(0xf0efe9)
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
            .on_click(cx.listener(move |this, _, _, cx| {
                let target = page;
                this.go(target, cx);
            }))
            .into_any_element()
    }
    pub(crate) fn sidebar(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let section = |title: &'static str| {
            div()
                .pt(px(10.))
                .pb(px(10.))
                .px(px(12.))
                .text_size(px(10.5))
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
                .border_color(gpui::rgb(0x2a2c2e))
                .child(
                    div()
                        .size(px(36.))
                        .rounded(px(4.))
                        .bg(linear_gradient(
                            145.,
                            linear_color_stop(gpui::rgb(0xb7f22f), 0.),
                            linear_color_stop(gpui::rgb(0xd6ff6a), 1.),
                        ))
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("chart", 19., gpui::rgb(0x0a0b0c))),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(12.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(p.ink)
                                .child(ui::tracked("MYTRANSCRIPT")),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(px(9.))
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
                .border_color(gpui::rgb(0xe3e2db))
                .child(
                    div()
                        .size(px(34.))
                        .rounded(px(6.))
                        .bg(linear_gradient(
                            135.,
                            linear_color_stop(gpui::rgb(0x3a0808), 0.),
                            linear_color_stop(gpui::rgb(0xd40c00), 1.),
                        ))
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("panel", 18., gpui::rgb(0xffffffff))),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .text_size(px(14.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(p.ink)
                                .child(ui::tracked("MYTRANSCRIPT")),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(px(9.))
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
                        .size(px(44.))
                        .rounded(px(10.))
                        .bg(p.accent)
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon("waves", 23., p.on_accent)),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.ink)
                                .child("MYTRANSCRIPT"),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family("Consolas")
                                .text_size(px(9.))
                                .text_color(p.muted)
                                .child("LISTEN · READ"),
                        ),
                )
        } else {
            let mark_bg: gpui::Background = if light {
                // 真壳 glass2 品牌标：紫→蓝渐变圆角方，白色面板图标。
                linear_gradient(
                    135.,
                    linear_color_stop(gpui::rgb(0x8b6cff), 0.),
                    linear_color_stop(gpui::rgb(0x3d7bff), 1.),
                )
            } else if island {
                linear_gradient(
                    145.,
                    linear_color_stop(gpui::rgba(0xffffffeb), 0.),
                    linear_color_stop(gpui::rgba(0x9bd0ffd9), 1.),
                )
            } else {
                gpui::Background::from(p.panel)
            };
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .px(px(if island { 6. } else { 10. }))
                .pb(px(if island { 18. } else { 24. }))
                .child(
                    div()
                        .size(px(if island { 40. } else { 38. }))
                        .rounded(if island { px(14.) } else { p.r(8.) })
                        .bg(mark_bg)
                        .border_1()
                        .border_color(if light {
                            gpui::rgba(0xffffff8c)
                        } else if island {
                            gpui::rgba(0xffffff66)
                        } else {
                            p.ink
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(icons::icon(
                            "panel",
                            if island { 20. } else { 19. },
                            if light {
                                gpui::rgb(0xffffffff)
                            } else if island {
                                gpui::rgba(0x06101cff)
                            } else {
                                p.ink
                            },
                        )),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .text_size(px(if island { 20. } else { 19. }))
                                .font_weight(FontWeight::BOLD)
                                .child("MyTranscript"),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .text_size(px(if island { 8.5 } else { 9.5 }))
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
                            linear_color_stop(gpui::rgba(0xffffff2b), 0.),
                            linear_color_stop(gpui::rgba(0x080e1a6b), 1.),
                        )
                    } else if light {
                        // 真壳 glass2 `.sidebar`：170° 白 50% → 白 22%。
                        linear_gradient(
                            170.,
                            linear_color_stop(gpui::rgba(0xffffff80), 0.),
                            linear_color_stop(gpui::rgba(0xffffff38), 1.),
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
                            linear_color_stop(gpui::rgba(0x0d1210ff), 0.),
                            linear_color_stop(gpui::rgba(0x080c0aff), 1.),
                        ))
                } else if maxi {
                    d.bg(p.bg).border_r_1().border_color(gpui::rgb(0xe3e2db))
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
                            gpui::rgba(0x00000000)
                        } else if light {
                            gpui::rgba(0x16223a24)
                        } else {
                            p.ink
                        })
                        .when(surv, |d| d.bg(p.accent))
                        .when(lg, |d| {
                            d.rounded(px(14.)).py(px(11.)).bg(gpui::linear_gradient(
                                120.,
                                gpui::linear_color_stop(gpui::rgba(0x9fe8ffff), 0.),
                                gpui::linear_color_stop(gpui::rgba(0xc9b4ffff), 1.),
                            ))
                        })
                        .when(light, |d| {
                            // 玻璃 2.0：白玻璃胶囊（与设置/发现页按钮一致），不再是方角黑描边。
                            d.rounded(px(999.)).py(px(11.)).bg(gpui::rgba(0xffffffb8))
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .gap(px(6.))
                        .text_size(px(if surv { 11. } else { 12. }))
                        .font_weight(FontWeight::BOLD)
                        .when(surv, |d| d.font_family("Consolas"))
                        .text_color(if surv {
                            gpui::Hsla::from(p.on_accent)
                        } else if lg {
                            gpui::Hsla::from(gpui::rgb(0x06101c))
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
                                gpui::Hsla::from(gpui::rgba(0x16223a14))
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
                                gpui::rgb(0x06101c)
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
