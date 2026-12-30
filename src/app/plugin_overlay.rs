//! 插件全局浮层的宿主保护层。
//!
//! 浮层只从缓存读取；每个浮层顶部固定带插件归属标题条与关闭入口，
//! 并摆放在标题栏下方、权限确认层之下，插件内容无法遮挡宿主保护元素。

use crate::app::AppState;
use crate::theme::Palette;
use gpui::{
    Context, Div, InteractiveElement, ParentElement, StatefulInteractiveElement, Styled, div,
    px,
};

impl AppState {
    pub(crate) fn plugin_overlay_layer(&self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        let overlays = crate::services::plugins::visible_overlays();
        if overlays.is_empty() {
            return None;
        }
        let mut layer = div()
            .absolute()
            .right(px(16.))
            .top(px(56.))
            .w(px(300.))
            .flex()
            .flex_col()
            .gap(px(8.));
        for mount in overlays {
            let plugin_id = mount.plugin_id.clone();
            let overlay = mount.overlay.clone();
            let close_key = format!("plugin-overlay-close-{}-{}", mount.plugin_id, mount.overlay);
            let close = div()
                .id(close_key)
                .cursor_pointer()
                .px(px(6.))
                .text_size(crate::ui::fs(13.))
                .text_color(p.muted)
                .child("×")
                .on_click(cx.listener(move |_this, _, _, cx| {
                    crate::services::plugins::hide_overlay(&plugin_id, &overlay);
                    cx.notify();
                }));
            let header = div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(8.))
                .child(
                    div()
                        .text_size(crate::ui::fs(10.))
                        .text_color(p.muted)
                        .child(format!("插件 · {}", mount.plugin_name)),
                )
                .child(close);
            let card = div()
                .flex()
                .flex_col()
                .gap(px(6.))
                .p(px(10.))
                .rounded(p.r(12.))
                .bg(p.panel)
                .child(header)
                .child(crate::settings::pane_model::plugin_ui_node(
                    p,
                    &mount.tree,
                    &mount.plugin_id,
                    cx,
                ));
            layer = layer.child(card);
        }
        Some(layer)
    }
}