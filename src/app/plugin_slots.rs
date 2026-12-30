use crate::app::{AppState, Page};
use crate::theme::Palette;
use gpui::{Context, Div, ParentElement, Styled, div, px};

impl AppState {
    /// 渲染指定宿主插槽的已挂载插件 UI；没有订阅者时返回 None。
    pub(crate) fn plugin_slot(
        &self,
        slot: &str,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Option<Div> {
        let mounts = crate::services::plugins::slot_mounts(slot);
        if mounts.is_empty() {
            return None;
        }
        let mut col = div().flex().flex_col().gap(px(6.));
        for mount in &mounts {
            col = col.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.muted)
                            .child(format!("插件 · {} · {}", mount.plugin_name, slot)),
                    )
                    .child(crate::settings::pane_model::plugin_ui_node(
                        p,
                        &mount.tree,
                        &mount.plugin_id,
                        cx,
                    )),
            );
        }
        Some(col)
    }

    pub(crate) fn page_slot_el(
        &self,
        page: Page,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Option<Div> {
        let slot = match page {
            Page::Discover => "discover.banner",
            Page::Library => "library.header",
            _ => return None,
        };
        self.plugin_slot(slot, p, cx).map(|slot_el| {
            div()
                .w_full()
                .min_w_0()
                .px(px(22.))
                .pt(px(10.))
                .child(slot_el)
        })
    }
}
