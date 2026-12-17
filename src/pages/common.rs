//! 页面通用组件：卡片外壳、小节标题、空态、拖动幽灵。
//!
//! 只放「与具体页面无关」的小部件；任何依赖某个页面状态的逻辑都不要放进来。

use gpui::prelude::*;
use gpui::{Div, FontWeight, IntoElement, Render, Window, div, px};

use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui;

/// 官方 `.card.card-pad`：面板底 + 1px 边 + 18 内边距，标题是 `.section-title`
pub(super) fn card_shell(p: &Palette, title: &str, small: &str) -> Div {
    let mut card = div().flex().flex_col().p(px(18.));
    if p.pack.poster() {
        card = card
            .rounded(p.r(14.))
            .bg(gpui::rgba(0xffffff0e))
            .border_1()
            .border_color(gpui::rgba(0xffffff16));
    } else {
        // 真壳 `.card`（console 主题）radius 0，只有原型/其它主题才是圆角
        card = card
            .rounded(if p.kind == Kind::Console {
                px(0.)
            } else {
                p.r(8.)
            })
            .bg(p.panel)
            .border_1()
            .border_color(p.line);
    }
    if !title.is_empty() {
        card = card.child(sub_title(p, title, small));
    }
    card
}

pub(super) fn sub_title(p: &Palette, title: &str, small: &str) -> Div {
    if p.pack.poster() {
        let mut row = div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .mb(px(13.))
            .child(
                div()
                    .text_size(px(15.))
                    .line_height(px(19.5))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(title.to_string()),
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(small.to_string()),
            );
        }
        return row;
    }
    // 官方 `.section-title`：console 为 11 mono muted 带字距、顶部 1px 分隔线 + padding-top 9 / mb 13；
    // 其它主题保持 11 小字无分隔线。
    if p.kind == Kind::Console {
        let mut row = div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .pt(px(9.))
            .mb(px(13.))
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::NORMAL)
                    .text_color(p.muted)
                    .child(ui::tracked(title)),
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .font_family(p.font())
                    .text_size(px(11.))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(p.muted)
                    .child(ui::tracked(small)),
            );
        }
        return row;
    }
    let mut row = div()
        .flex()
        .items_baseline()
        .justify_between()
        .gap(px(12.))
        .pt(px(9.))
        .mb(px(12.))
        .child(
            div()
                .font_family(p.font())
                .text_size(px(11.))
                .text_color(p.ink)
                .child(ui::tracked(title)),
        );
    if !small.is_empty() {
        row = row.child(
            div()
                .text_size(px(11.))
                .font_weight(FontWeight::MEDIUM)
                .text_color(p.muted)
                .child(ui::tracked(small)),
        );
    }
    row
}

pub(super) fn empty_card(p: &Palette, caption: &str) -> Div {
    if p.pack.poster() {
        // 真壳 `.empty-line`：虚线框 + 34px 圆底 accent 点 + 文案；填充 40% panel。
        return div()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(8.))
            .h(px(210.))
            .mt(px(16.))
            .rounded(p.r(10.))
            .bg(gpui::rgba(0xffffff05))
            .border_1()
            .border_dashed()
            .border_color(gpui::rgba(0xffffff22))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .size(px(34.))
                    .mb(px(2.))
                    .rounded_full()
                    .border_1()
                    .border_color(p.line)
                    .child(
                        div()
                            .size(px(10.))
                            .rounded_full()
                            .bg(p.accent.opacity(0.26)),
                    ),
            )
            .child(
                div()
                    .text_size(px(12.5))
                    .text_color(gpui::rgba(0xf7f4ee9e))
                    .child(caption.to_string()),
            );
    }
    div()
        .flex()
        .flex_col()
        .items_center()
        .justify_center()
        .gap(px(14.))
        .h(px(250.))
        .mt(px(16.))
        .rounded(p.r(8.))
        .border_1()
        .border_dashed()
        .border_color(p.hair())
        .child(
            div()
                .size(px(18.))
                .rounded_full()
                .bg(p.wash_strong())
                .border_1()
                .border_color(p.hair()),
        )
        .child(
            div()
                .text_size(px(12.5))
                .text_color(p.muted)
                .child(caption.to_string()),
        )
}

pub(super) fn empty_note(p: &Palette, text: &str) -> Div {
    div()
        .flex()
        .items_center()
        .gap(px(8.))
        .p(px(10.))
        .rounded(p.r(6.))
        .bg(p.wash())
        .child(icons::icon("text", 12., p.muted))
        .child(
            div()
                .text_size(px(10.))
                .text_color(p.muted)
                .child(text.to_string()),
        )
}

/// 拖动队列行时跟着指针的小卡片。
pub(super) struct DragGhost {
    label: String,
}

impl DragGhost {
    pub fn new(label: String) -> Self {
        Self { label }
    }
}

impl Render for DragGhost {
    fn render(&mut self, _window: &mut Window, _cx: &mut gpui::Context<Self>) -> impl IntoElement {
        div()
            .px(px(12.))
            .py(px(7.))
            .rounded(px(5.))
            .bg(crate::theme::tokens::news_ink())
            .text_color(crate::theme::tokens::news_paper())
            .text_size(px(11.5))
            .shadow(vec![
                gpui::BoxShadow::new(px(0.), px(8.), gpui::hsla(0., 0., 0., 0.2))
                    .blur_radius(px(20.)),
            ])
            .child(self.label.clone())
    }
}
