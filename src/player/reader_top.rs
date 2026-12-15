//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{Context, Div, div, px, rgba};
impl AppState {
    pub(crate) fn reader_full_top(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        // ---- 顶部 44 条 ----
        // TODO(1:1)：真壳未选中页签更淡，这里两侧同色，参数先不用（见技术债）
        let tab = |label: &'static str, _on: bool| {
            div()
                .px(px(14.))
                .h(px(44.))
                .flex()
                .items_center()
                .text_size(px(12.5))
                // TODO(1:1)：真壳未选中页签更淡，这里两侧同色，待对照真壳取值
                .cursor_pointer()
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
                .child(crate::motion::hover_wash(
                    id,
                    gpui::Hsla::from(p.wash()),
                    px(0.),
                ))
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
                            .text_color(crate::motion::hover_color("rdx-back", p.soft, p.ink))
                            .cursor_pointer()
                            .child(crate::motion::hover_probe("rdx-back", "rdx-back"))
                            .child(icons::icon(
                                "chevron_left",
                                13.,
                                gpui::Rgba::from(crate::motion::hover_color(
                                    "rdx-back", p.soft, p.ink,
                                )),
                            ))
                            .child("主页")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.page = Page::Home;
                                cx.notify();
                            })),
                    )
                    .child(
                        tab("剧集", false)
                            .id("rdx-tab-series")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::Chapters);
                                cx.notify();
                            })),
                    )
                    .child(tab("笔记", false).id("rdx-tab-notes").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.page = Page::Notes;
                            cx.notify();
                        },
                    )))
                    .child(tab("精听", false).id("rdx-tab-sharp").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::Intensive);
                            cx.notify();
                        },
                    ))),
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
                            .child(crate::motion::hover_wash(
                                "rdx-close",
                                gpui::Hsla::from(rgba(0xc4503cff)),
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
