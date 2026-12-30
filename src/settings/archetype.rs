//! 自定义主题设置页骨架：`tabs`（顶部标签条 + 通栏面板）与
//! `cards`（顶部平铺卡片网格 + 下方面板）；`sidebar` 沿用原设置页。

use crate::app::AppState;
use crate::settings::PANES;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, FontWeight, div, px};

impl AppState {
    fn settings_active_name(&self) -> &'static str {
        PANES
            .iter()
            .find(|(k, _)| *k == self.pane_of())
            .map(|(_, n)| *n)
            .unwrap_or("")
    }

    fn settings_pane_body(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let pane = self.settings_pane(p, cx);
        let name = self.settings_active_name();
        let show_title = !matches!(self.pane_of(), "nav" | "sidebar");
        let mut body = div()
            .w_full()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .p(px(20.))
            .rounded(p.card_r())
            .bg(p.surface())
            .border_1()
            .border_color(p.surface_line());
        if show_title {
            body = body.child(
                div()
                    .font_family(p.font_title())
                    .text_size(crate::ui::fs(16.))
                    .font_weight(FontWeight::BOLD)
                    .line_height(crate::ui::fs(22.))
                    .mb(px(10.))
                    .text_color(p.ink)
                    .child(name.to_string()),
            );
        }
        body.child(crate::motion::swap_in(
            pane,
            "set-sec",
            self.ui.set_sec_gen(),
        ))
    }

    /// 顶部标签条 + 通栏面板。
    pub(super) fn page_settings_tabs(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut tabs = div()
            .flex()
            .items_center()
            .gap(px(2.))
            .flex_wrap()
            .w_full()
            .border_b_1()
            .border_color(p.line);
        for (i, (_, name)) in PANES.iter().enumerate() {
            let on = self.ui.set_sec() == i;
            tabs = tabs.child(
                div()
                    .id(("arch-set-tab", i))
                    .relative()
                    .h(px(38.))
                    .px(px(12.))
                    .flex()
                    .items_center()
                    .rounded_t(if p.sharp { px(0.) } else { px(6.) })
                    .when(on, |d| {
                        d.bg(p.accent.opacity(0.1))
                            .text_color(p.accent_ink)
                            .font_weight(FontWeight::BOLD)
                            .child(
                                div()
                                    .absolute()
                                    .left(px(8.))
                                    .right(px(8.))
                                    .bottom(px(0.))
                                    .h(px(2.))
                                    .bg(p.accent),
                            )
                    })
                    .when(!on, |d| {
                        let key = format!("arch-set-tab-{i}");
                        d.text_color(self.rt.motion().hover_color(&key, p.muted, p.ink))
                            .child(self.rt.motion().hover_wash(
                                key,
                                gpui::Hsla::from(p.wash()),
                                p.r(6.),
                            ))
                    })
                    .font_family(p.font())
                    .text_size(crate::ui::fs(12.5))
                    .cursor_pointer()
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.set_sec_mut() = i;
                        cx.notify();
                    })),
            );
        }
        let body = self.settings_pane_body(p, cx);
        div()
            .flex()
            .flex_col()
            .gap(px(16.))
            .w_full()
            .min_w(px(0.))
            .pb(px(40.))
            .child(ui::page_head(p, "SETTINGS", "设置", "", div()))
            .child(tabs)
            .child(body)
    }

    /// 顶部平铺卡片网格 + 下方面板。
    pub(super) fn page_settings_cards(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let current = self.ui.set_sec();
        let mut grid = div().flex().flex_wrap().gap(px(12.)).w_full();
        for (i, (_, name)) in PANES.iter().enumerate() {
            let on = current == i;
            grid = grid.child(
                div()
                    .id(("arch-set-card", i))
                    .flex()
                    .flex_col()
                    .justify_between()
                    .w(px(178.))
                    .h(px(84.))
                    .p(px(14.))
                    .rounded(p.card_r())
                    .bg(if on {
                        p.accent.opacity(0.1)
                    } else {
                        p.surface()
                    })
                    .border_1()
                    .border_color(if on { p.accent } else { p.surface_line() })
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.set_sec_mut() = i;
                        cx.notify();
                    }))
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.))
                            .text_color(if on { p.accent_ink } else { p.dim })
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(14.))
                            .font_weight(if on {
                                FontWeight::BOLD
                            } else {
                                FontWeight::NORMAL
                            })
                            .text_color(if on { p.accent_ink } else { p.soft })
                            .child(name.to_string()),
                    ),
            );
        }
        let body = self.settings_pane_body(p, cx);
        div()
            .flex()
            .flex_col()
            .gap(px(16.))
            .w_full()
            .min_w(px(0.))
            .pb(px(40.))
            .child(ui::page_head(p, "SETTINGS", "设置", "", div()))
            .child(grid)
            .child(body)
    }
}
