//! 发现页 · 排行榜：地区/刷新工具条 + 分类 chips + Apple 榜单列表。

use super::*;
use crate::icons;
use gpui::rgba;

const CATS: [(&str, u8); 10] = [
    ("科技", 1),
    ("商业", 2),
    ("喜剧", 3),
    ("新闻", 4),
    ("社会与文化", 5),
    ("科学", 6),
    ("健康", 7),
    ("历史", 8),
    ("真实犯罪", 9),
    ("艺术", 10),
];

impl AppState {
    pub(in crate::pages) fn disc_rank(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let chips = self.disc_cat_chips(p, cx);
        let list = self.disc_rank_list(p, cx);

        div()
            .flex()
            .flex_col()
            .child(self.disc_rank_bar(p, cx))
            .child(chips)
            .child(list)
    }

    /// 工具条：地区下拉 + 刷新。
    fn disc_rank_bar(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        div()
            .flex()
            .items_center()
            .gap(px(10.))
            .px(px(16.))
            .pt(px(10.))
            .child(div().text_size(px(11.5)).text_color(p.muted).child("地区"))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(10.))
                    .h(px(30.))
                    .px(px(10.))
                    .border_1()
                    .border_color(p.line)
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.soft)
                            .child("中国大陆"),
                    )
                    .child(icons::icon("chevron_down", 10., p.muted)),
            )
            .child(div().flex_1())
            .child(
                div()
                    .id("dc-refresh")
                    .relative()
                    .flex()
                    .items_center()
                    .h(px(30.))
                    .px(px(12.))
                    .border_1()
                    .border_color(crate::motion::hover_color("dc-refresh", p.line, p.accent))
                    .rounded(px(6.))
                    .text_size(px(11.))
                    .text_color(crate::motion::hover_color("dc-refresh", p.soft, p.soft))
                    .cursor_pointer()
                    .child("刷新")
                    .child(crate::motion::hover_probe("dc-refresh", "dc-refresh"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.disc_cat = 0;
                        this.rt.feed.force_top(0);
                        cx.notify();
                    })),
            )
    }

    /// 分类 chips：选中态强调描边 + 12% 强调底。
    fn disc_cat_chips(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cat_now = self.ui.disc_cat;
        let mut chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .px(px(16.))
            .pt(px(12.));
        for (label, idx) in CATS.iter().copied() {
            let on = idx == cat_now;
            let key = format!("dccat-{idx}");
            chips = chips.child(
                div()
                    .id(("dc-cat", idx as usize))
                    .relative()
                    .flex()
                    .items_center()
                    .h(px(28.))
                    .px(px(12.))
                    .rounded_full()
                    .border_1()
                    .border_color(crate::motion::hover_color(
                        &key,
                        if on { p.accent } else { p.line },
                        p.accent,
                    ))
                    .bg(if on { rgba(0xd8a33c1f) } else { p.panel })
                    .text_size(px(11.))
                    .text_color(crate::motion::hover_color(
                        &key,
                        if on { p.accent_ink } else { p.muted },
                        p.ink,
                    ))
                    .cursor_pointer()
                    .child(label.to_string())
                    .child(crate::motion::hover_probe(&key, &key))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.disc_cat = idx;
                        cx.notify();
                    })),
            );
        }
        chips
    }

    /// 榜单列表：状态行 + 加载 / 空 / 正常三态。
    fn disc_rank_list(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cat_now = self.ui.disc_cat;
        let cat_name = CATS
            .iter()
            .find(|(_, i)| *i == cat_now)
            .map(|(n, _)| *n)
            .unwrap_or("");
        let status = if cat_now == 0 {
            "Apple Podcasts 总榜 · 中国大陆 · 前 50".to_string()
        } else {
            format!("Apple Podcasts 分类榜 · 中国大陆 · {} · 前 50", cat_name)
        };

        let mut col = div().flex().flex_col().pt(px(10.)).child(
            div()
                .px(px(16.))
                .pb(px(4.))
                .text_size(px(11.))
                .text_color(p.dim)
                .child(status),
        );

        let loading = self.rt.feed.top_loading();
        let rows = self.rt.feed.top_cached().unwrap_or_default();
        if loading {
            col = col.child(Self::disc_rank_loading(p));
        } else if rows.is_empty() {
            col = col.child(Self::disc_rank_empty(p));
        } else {
            for (i, r) in rows.iter().enumerate() {
                let key = r.name.clone();
                let sub = {
                    let mut parts = Vec::new();
                    if !r.artist.is_empty() {
                        parts.push(r.artist.clone());
                    }
                    if !r.genre.is_empty() {
                        parts.push(r.genre.clone());
                    }
                    parts.join(" · ")
                };
                let on = self.library.subscribed.contains(&key);
                col = col.child(
                    div()
                        .id(("dc-row", i))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(76.))
                        .px(px(16.))
                        .border_b_1()
                        .border_color(rgba(0xffffff0a))
                        .child(
                            div()
                                .w(px(22.))
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child(format!("{}", i + 1)),
                        )
                        .child(ui::cover(ui::initial_of(&r.name), 64., &r.name, 6.))
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .gap(px(4.))
                                .child(
                                    div()
                                        .text_size(px(15.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .overflow_hidden()
                                        .child(r.name.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .text_color(p.muted)
                                        .overflow_hidden()
                                        .child(sub),
                                ),
                        )
                        .child(
                            div()
                                .id(("dc-sub", i))
                                .flex()
                                .items_center()
                                .justify_center()
                                .h(px(30.))
                                .px(px(14.))
                                .rounded(px(6.))
                                .border_1()
                                .border_color(p.accent)
                                .text_size(px(11.5))
                                .text_color(p.accent_ink)
                                .cursor_pointer()
                                .child(if on { "已订阅" } else { "订阅" })
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if !this.library.subscribed.remove(&key) {
                                        this.library.subscribed.insert(key.clone());
                                        this.toast("已加入订阅列表", cx);
                                    }
                                    cx.notify();
                                })),
                        ),
                );
            }
        }
        col
    }

    fn disc_rank_loading(p: &Palette) -> Div {
        div()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(14.))
            .py(px(48.))
            .child(
                div().flex().items_end().gap(px(4.)).children(
                    (0..3).map(|i| div().w(px(3.)).h(px(12. + i as f32 * 4.)).bg(p.accent)),
                ),
            )
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("正在读取 Apple 榜单…"),
            )
    }

    fn disc_rank_empty(p: &Palette) -> Div {
        div()
            .flex()
            .flex_col()
            .items_center()
            .gap(px(10.))
            .py(px(56.))
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("榜单暂时取不回来（网络或地区限制）"),
            )
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child("点右上「刷新」重试；也可以切到「本站目录」用内置源。"),
            )
    }
}
