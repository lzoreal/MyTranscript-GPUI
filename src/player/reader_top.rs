//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn reader_full_top(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        // ---- 顶部 44 条 ----
        // 未选中页签用 p.dim（真壳比「主页」更淡），hover 提亮到 ink
        let tab = |id: &'static str, label: &'static str| {
            div()
                .id(id)
                .relative()
                .px(px(14.))
                .h(px(44.))
                .flex()
                .items_center()
                .text_size(px(12.5))
                .text_color(self.rt.motion().hover_color(id, p.dim, p.ink))
                .cursor_pointer()
                .child(self.rt.motion().hover_probe(id, id))
                .child(label)
        };
        let winbtn = |id: &'static str, icon: &'static str, size: f32, w: f32| {
            div()
                .id(id)
                .relative()
                .w(px(w))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(
                    self.rt
                        .motion()
                        .hover_wash(id, gpui::Hsla::from(p.wash()), px(0.)),
                )
                .child(icons::icon(icon, size, p.dim))
        };

        div()
            .h(px(44.))
            .flex_none()
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex()
                    .items_center()
                    .h_full()
                    .child(
                        div()
                            .id("rdx-back")
                            .relative()
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .px(px(22.))
                            .h_full()
                            .text_size(px(12.5))
                            .text_color(self.rt.motion().hover_color("rdx-back", p.soft, p.ink))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("rdx-back", "rdx-back"))
                            .child(icons::icon(
                                "chevron_left",
                                13.,
                                gpui::Rgba::from(
                                    self.rt.motion().hover_color("rdx-back", p.soft, p.ink),
                                ),
                            ))
                            .child("主页")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.page_mut() = Page::Home;
                                cx.notify();
                            })),
                    )
                    .child(
                        tab("rdx-tab-series", "剧集").on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::Chapters);
                            cx.notify();
                        })),
                    )
                    .child(
                        tab("rdx-tab-notes", "笔记").on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.page_mut() = Page::Notes;
                            cx.notify();
                        })),
                    )
                    .child(
                        tab("rdx-tab-sharp", "精听").on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::Intensive);
                            cx.notify();
                        })),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .h_full()
                    .gap(px(0.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(7.))
                            .px(px(12.))
                            .text_size(px(11.5))
                            .text_color(p.dim)
                            .child(div().size(px(5.)).rounded_full().bg(p.accent))
                            .child("精听刚才"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(26.))
                            .mr(px(10.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.line)
                            .child(icons::icon("info", 12., p.dim)),
                    )
                    .child(winbtn("rdx-min", "win_min", 12., 44.))
                    .child(winbtn("rdx-max", "win_max", 11., 44.))
                    .child(
                        div()
                            .id("rdx-close")
                            .relative()
                            .w(px(46.))
                            .h_full()
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                "rdx-close",
                                gpui::Hsla::from(crate::theme::tokens::alert_red()),
                                px(0.),
                            ))
                            .child(icons::icon("x", 12., p.dim))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.flush_store();
                                cx.quit()
                            })),
                    ),
            )
    }
}
