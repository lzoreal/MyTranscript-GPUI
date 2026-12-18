//! 发现页 · 在线搜索：输入行 + Apple Podcasts 目录检索结果。
//!
//! 真检索：`feed::itunes_search` 走 Apple 目录，结果右侧「订阅」直接 `subscribe_feed`
//! 真拉 feed 解析单集。

use super::*;

impl AppState {
    pub(in crate::pages) fn disc_search(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let field = self.input_row(p, crate::form::Field::DiscQ, "", "", 760., cx);
        let go = ui::pill_button(self.rt.motion(), p, "搜索", true)
            .id("dc-go")
            .on_click(cx.listener(|this, _, _, cx| {
                let q = this.ui.disc_q().trim().to_string();
                if q.is_empty() {
                    this.toast("先输入关键词", cx);
                    return;
                }
                this.rt.feed().run_search(&q);
                this.toast(format!("正在 Apple 目录检索「{}」…", q), cx);
            }));
        let mut body = div().flex().flex_col().p(px(16.)).gap(px(12.)).child(
            div()
                .flex()
                .items_end()
                .gap(px(10.))
                .child(div().flex_1().min_w(px(0.)).child(field))
                .child(go),
        );

        let busy = self.rt.feed().search_busy();
        let hits = self.rt.feed().search_cached().unwrap_or_default();
        let term = self.rt.feed().search_term();
        if busy {
            body = body.child(
                div()
                    .py(px(40.))
                    .flex()
                    .flex_col()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        div()
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(format!("正在检索「{}」…", term)),
                    ),
            );
        } else if hits.is_empty() {
            body = body.child(Self::disc_search_empty(p, &term));
        } else {
            body = body.child(
                div()
                    .px(px(2.))
                    .pb(px(4.))
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child(format!("「{}」· {} 个结果", term, hits.len())),
            );
            for (i, r) in hits.iter().enumerate() {
                let feed = r.feed.clone();
                let on = self
                    .library
                    .custom()
                    .iter()
                    .any(|c| !c.feed.is_empty() && c.feed == feed)
                    || self.rt.pending_feeds().contains(&feed);
                let mut row = div()
                    .id(("dc-hit", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(8.))
                    .when(i > 0, |el| el.border_t_1().border_color(p.line2))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&r.name),
                        44.,
                        &r.name,
                        6.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(13.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(r.name.clone()),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .overflow_hidden()
                                    .child(if r.artist.is_empty() {
                                        String::new()
                                    } else {
                                        ui::tracked(&r.artist.to_uppercase())
                                    }),
                            ),
                    );
                if on {
                    row = row.child(div().text_size(px(11.)).text_color(p.muted).child("已订阅"));
                } else {
                    row = row.child(
                        ui::pill_button(self.rt.motion(), p, "订阅", false)
                            .id(("dc-sub", i))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if feed.starts_with("http") {
                                    this.subscribe_feed(feed.clone(), cx);
                                } else {
                                    this.toast("这个结果没有 feed 地址", cx);
                                }
                            })),
                    );
                }
                body = body.child(row);
            }
        }
        body
    }

    fn disc_search_empty(p: &Palette, term: &str) -> Div {
        div()
            .py(px(36.))
            .flex()
            .flex_col()
            .items_center()
            .gap(px(8.))
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(if term.is_empty() {
                        "输入关键词，在 Apple Podcasts 目录里搜节目。".to_string()
                    } else {
                        format!("「{}」没有搜到节目，换个词试试。", term)
                    }),
            )
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child("搜到后可直接订阅，会真去拉 feed 并解析出最近单集。"),
            )
    }
}
