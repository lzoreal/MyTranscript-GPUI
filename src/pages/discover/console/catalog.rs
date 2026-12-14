//! 发现页 · 本站目录：内置源列表（封面 + 名称 + 集数/篇数 + 订阅）。

use super::*;
use gpui::rgba;

impl AppState {
    pub(in crate::pages) fn disc_catalog(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let mut col = div().flex().flex_col();
        let shows = self.library.catalog.shows.clone();
        for (i, s) in shows.iter().enumerate() {
            let key = s.slug.clone();
            let on = self.library.subscribed.contains(&key);
            col = col.child(
                div()
                    .id(("dc-dir", i))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(64.))
                    .px(px(16.))
                    .border_b_1()
                    .border_color(rgba(0xffffff0a))
                    .child(ui::cover(ui::initial_of(&s.name), 44., &s.slug, 6.))
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(13.))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(s.name.clone()),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(format!("{} 集 · {} 篇", s.episodes, s.transcripts)),
                            ),
                    )
                    .child(
                        div()
                            .id(("dc-dir-sub", i))
                            .text_size(px(11.5))
                            .text_color(if on { p.muted } else { p.accent_ink })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed.remove(&key) {
                                    this.library.subscribed.insert(key.clone());
                                }
                                cx.notify();
                            })),
                    ),
            );
        }
        col
    }
}
