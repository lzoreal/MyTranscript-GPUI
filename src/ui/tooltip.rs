//! 轻量 tooltip：纯图标按钮在 hover 时给出动作名，避免只能靠猜。
//!
//! GPUI 0.3 的 `.tooltip(..)` 需要一个返回 `AnyView` 的闭包；这里把文字包成
//! 一个最小 `Render` 视图，不依赖全局主题，固定用深色实底 + 浅色字。

use gpui::{AnyView, App, Context, Render, Window, div, px};

use gpui::prelude::*;

struct TipText {
    label: String,
}

impl Render for TipText {
    fn render(&mut self, _window: &mut Window, _cx: &mut Context<Self>) -> impl IntoElement {
        div()
            .px(px(9.))
            .py(px(5.))
            .rounded(px(6.))
            .bg(crate::theme::tokens::fixed_rgba_171411f5())
            .border_1()
            .border_color(crate::theme::tokens::fixed_rgba_ffffff1f())
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(16.))
            .text_color(crate::theme::tokens::fixed_rgb_f7f4ee())
            .child(self.label.clone())
    }
}

/// 给带 `id` 的交互元素挂 tooltip：`el.tooltip(ui::tip("切换主题"))`。
pub fn tip(label: &str) -> impl Fn(&mut Window, &mut App) -> AnyView + 'static {
    let label = label.to_string();
    move |_window, cx| {
        let label = label.clone();
        cx.new(|_| TipText { label }).into()
    }
}
