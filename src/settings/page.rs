//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::{Kind, Pack, Palette};
use crate::ui;

use crate::settings::*;

impl AppState {
    /// 当前选中的设置分组内容（原设置页与自定义骨架共用）。
    pub(crate) fn settings_pane(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        match self.pane_of() {
            "play" => self.pane_play(p, cx),
            "modules" => self.pane_modules(p, cx),
            "nav" => self.pane_nav(p, cx),
            "sidebar" => self.pane_sidebar(p, cx),
            "study" => self.pane_study(p, cx),
            "models" => self.pane_models(p, cx),
            "plugins" => self.pane_plugins(p, cx),
            "reader" => self.pane_reader(p, cx),
            "theme" => self.pane_theme(p, cx),
            "auto" => self.pane_auto(p, cx),
            "rss" => self.pane_rss(p, cx),
            "data" => self.pane_data(p, cx),
            _ => Self::pane_about(p),
        }
    }

    pub fn page_settings(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        if let Some(sk) = p.skeleton {
            match sk.settings {
                mt_core::theme::SettingsArchetype::Sidebar => {}
                mt_core::theme::SettingsArchetype::Tabs => return self.page_settings_tabs(p, cx),
                mt_core::theme::SettingsArchetype::Cards => return self.page_settings_cards(p, cx),
            }
        }
        let head = ui::page_head(p, "SETTINGS", "设置", "", div());

        // ---- 左菜单：官方 `.card.settings-menu`，200px 一列 ----
        let island = p.pack.island();
        let light = p.pack == crate::theme::Pack::Glass2;
        let mx = p.pack == Pack::MinimalMaxi;
        let mt = p.pack == Pack::MonoTech;
        let menu_card = p.pack == Pack::FoliaPoster || p.sharp;
        let poster = p.pack.poster();
        // AES-01：海报墙设置页不再套描边圆角卡——左菜单与右面板都靠留白分区（标准①④）。
        let mut rail = div()
            .w(px(200.))
            .flex_shrink_0()
            .flex()
            .flex_col()
            .gap(px(2.))
            .when(!poster, |d| {
                if mx {
                    // 真壳 minimal-maxi `.settings-menu`：白底细边、2px 小圆角。
                    d.bg(p.panel)
                        .border_1()
                        .border_color(p.line2)
                        .rounded(px(2.))
                } else if light {
                    // 真壳 glass2 `.settings-menu`：白玻璃卡（白 45% 底 + 白 72% 边 + 22 圆角）。
                    d.bg(crate::theme::tokens::fixed_rgba_ffffff73())
                        .border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                        .rounded(px(22.))
                } else if island {
                    // 真壳液态玻璃 `.settings-menu`：暗玻璃卡（白 5% 底 + 白 12% 边 + 18 圆角）。
                    d.bg(crate::theme::tokens::fixed_rgba_ffffff0d())
                        .border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_ffffff1f())
                        .rounded(px(18.))
                } else {
                    d.bg(p.surface())
                        .border_1()
                        .border_color(p.surface_line())
                        .rounded(if p.sharp { px(0.) } else { p.r(14.) })
                }
            })
            .p(px(if menu_card { 8. } else { 10. }))
            .self_start();
        for (i, (_, name)) in PANES.iter().enumerate() {
            let on = self.ui.set_sec() == i;
            let hard = matches!(p.kind, Kind::News | Kind::Plate | Kind::Console);
            let bar = if p.kind == Kind::News {
                p.ink
            } else {
                p.accent_ink
            };
            rail = rail.child(
                div()
                    .id(("sec", i))
                    .h(px(if menu_card { 38. } else { 44. }))
                    .px(px(if menu_card { 12. } else { 11. }))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .rounded(p.r(if hard { 0. } else { 8. }))
                    .cursor_pointer()
                    .relative()
                    .text_size(crate::ui::fs(if menu_card {
                        13.5
                    } else if p.kind == Kind::Console {
                        11.
                    } else {
                        12.5
                    }))
                    .when(p.kind == Kind::Console, |d| d.font_family("Consolas"))
                    .when(hard, |d| {
                        d.border_l_2().border_color(if on {
                            bar
                        } else {
                            crate::theme::tokens::clear()
                        })
                    })
                    .when(on, |d| {
                        d.text_color(p.accent_ink).font_weight(FontWeight::BOLD).bg(
                            if p.kind == Kind::News {
                                p.panel2
                            } else if p.kind == Kind::Plate {
                                crate::theme::tokens::plate_accent_10()
                            } else if p.kind == Kind::Console {
                                crate::theme::tokens::console_accent_08()
                            } else {
                                p.wash_strong()
                            },
                        )
                    })
                    .when(p.pack.poster() && on, |d| {
                        d.text_color(p.ink)
                            .bg(p.surface_hover())
                            .border_l_2()
                            .border_color(p.accent)
                    })
                    // 监控美学：选中项是 16% 红底 + 红字，与侧栏导航同一套语言。
                    .when(p.pack == Pack::Surveillance && on, |d| {
                        d.text_color(p.accent)
                            .bg(p.accent.opacity(0.16))
                            .font_weight(FontWeight::BOLD)
                    })
                    .when(mx && on, |d| {
                        // 真壳 minimal-maxi 选中项：浅红底 + 红字，4px 小圆角。
                        d.text_color(p.accent)
                            .bg(crate::theme::tokens::fixed_rgba_e10d0014())
                            .rounded(px(4.))
                            .font_weight(FontWeight::BOLD)
                    })
                    .when(mt && on, |d| {
                        // 真壳 mono-tech 选中项：橄榄绿底 + 荧光 lime 字，4px 小圆角。
                        d.text_color(crate::theme::tokens::fixed_rgb_b7f22f())
                            .bg(crate::theme::tokens::fixed_rgb_2f3d1a())
                            .rounded(px(4.))
                            .font_weight(FontWeight::BOLD)
                    })
                    .when(light && on, |d| {
                        d.text_color(p.accent)
                            .bg(crate::theme::tokens::fixed_rgba_dfe4ffe6())
                            .rounded(px(12.))
                            .font_weight(FontWeight::BOLD)
                    })
                    .when(island && !light && on, |d| {
                        d.text_color(crate::theme::tokens::fixed_rgba_e6f6ffff())
                            .bg(crate::theme::tokens::fixed_rgba_8fc8ff30())
                            .rounded(px(12.))
                            .font_weight(FontWeight::BOLD)
                    })
                    .when(!on, |d| {
                        // 字色走表驱动插值（tick 每帧 advance → 每帧重绘时重新取值）；
                        // 洗底用绝对层叠在透明底上，与原来的 `.bg(p.wash())` 等价。
                        let key = format!("set-sec-{i}");
                        let base = if matches!(p.kind, Kind::Plate | Kind::Console) {
                            p.dim
                        } else {
                            p.muted
                        };
                        d.text_color(self.rt.motion().hover_color(&key, base, p.ink))
                            .child(self.rt.motion().hover_wash(
                                key,
                                gpui::Hsla::from(p.wash()),
                                p.r(if hard { 0. } else { 8. }),
                            ))
                    })
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.set_sec_mut() = i;
                        cx.notify();
                    })),
            );
        }

        // ---- 右面板 ----
        let pane = self.settings_pane(p, cx);

        let name = PANES
            .iter()
            .find(|(k, _)| *k == self.pane_of())
            .map(|(_, n)| *n)
            .unwrap_or("");
        let show_title = !matches!(self.pane_of(), "nav" | "sidebar");
        let mut main_card = if poster {
            div()
                .w_full()
                .p(px(18.))
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
        } else if mx || mt {
            // 真壳 minimal-maxi / mono-tech 右栏不套卡片：内容直接落在页面底上，靠行间细线分隔。
            div()
                .w_full()
                .pt(px(2.))
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
        } else if island {
            // 真壳液态玻璃右栏不套卡片：直接铺在渐变底上，行间靠 1px 线分隔。
            div()
                .w_full()
                .px(px(8.))
                .pt(px(6.))
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
        } else {
            card(p).flex_1().min_w(px(0.))
        };
        main_card = main_card
            .when(show_title, |c| {
                c.child(
                    div()
                        .text_size(crate::ui::fs(15.))
                        .font_weight(FontWeight::BOLD)
                        .line_height(crate::ui::fs(20.))
                        .mb(px(8.))
                        .child(name.to_string()),
                )
            })
            .child(crate::motion::swap_in(
                pane,
                "set-sec",
                self.ui.set_sec_gen(),
            ));
        div()
            .flex()
            .flex_col()
            // 官方 console：`.page{padding:26px 26px 46px}`；海报墙外层已给 26/3.2vw/78
            // console 的 `.main` 无内距，保留页面自带 26px（真壳 `.page{padding:26px 26px 46px}`）；
            // 其余主题的左右内距已由 page_body 按 `.main` gutter 统一提供，海报墙满幅。
            .px(px(if poster {
                0.
            } else if p.kind == crate::theme::Kind::Console {
                26.
            } else {
                0.
            }))
            .pt(px(if p.kind == crate::theme::Kind::Console && !poster {
                26.
            } else {
                0.
            }))
            .pb(px(if poster { 0. } else { 46. }))
            .child(head)
            .child(
                div()
                    .mt(px(0.))
                    .flex()
                    .w_full()
                    .min_w(px(0.))
                    .gap(px(if mx { 12. } else { 16. }))
                    .child(rail)
                    .child(main_card),
            )
    }
}
