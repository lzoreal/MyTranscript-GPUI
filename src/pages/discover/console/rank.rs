//! 发现页 · 排行榜：地区/刷新工具条 + 分类 chips + Apple 榜单列表。

use super::*;
use crate::icons;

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
        use super::super::chart::{STORES, store_name};
        let region_now = self.ui.disc_region().to_string();
        div()
            .flex()
            .items_center()
            .gap(px(10.))
            .px(px(16.))
            .pt(px(10.))
            .child(div().text_size(px(11.5)).text_color(p.muted).child("地区"))
            .child(
                div()
                    .id("dc-region")
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(10.))
                    .h(px(30.))
                    .px(px(10.))
                    .border_1()
                    .border_color(p.line)
                    .cursor_pointer()
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.soft)
                            .child(store_name(&region_now).to_string()),
                    )
                    .child(icons::icon("chevron_down", 10., p.muted))
                    .on_click(cx.listener(|this, _, _, cx| {
                        let now = this.ui.disc_region().to_string();
                        let idx = STORES
                            .iter()
                            .position(|(code, _)| *code == now)
                            .unwrap_or(0);
                        let (code, _) = STORES[(idx + 1) % STORES.len()];
                        *this.ui.disc_region_mut() = code.to_string();
                        *this.ui.disc_cat_mut() = 0;
                        this.rt.feed().force_top_in(code, 0);
                        cx.notify();
                    })),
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
                    .border_color(self.rt.motion().hover_color("dc-refresh", p.line, p.accent))
                    .rounded(px(6.))
                    .text_size(px(11.))
                    .text_color(self.rt.motion().hover_color("dc-refresh", p.soft, p.soft))
                    .cursor_pointer()
                    .child("刷新")
                    .child(self.rt.motion().hover_probe("dc-refresh", "dc-refresh"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        let region = this.ui.disc_region().to_string();
                        let genre = Self::disc_genre(this.ui.disc_cat());
                        this.rt.feed().force_top_in(&region, genre);
                        cx.notify();
                    })),
            )
    }

    /// 分类 chips：选中态强调描边 + 12% 强调底。
    fn disc_cat_chips(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cat_now = self.ui.disc_cat();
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
                    .border_color(self.rt.motion().hover_color(
                        &key,
                        if on { p.accent } else { p.line },
                        p.accent,
                    ))
                    .bg(if on {
                        crate::theme::tokens::console_accent_10()
                    } else {
                        p.panel
                    })
                    .text_size(px(11.))
                    .text_color(self.rt.motion().hover_color(
                        &key,
                        if on { p.accent_ink } else { p.muted },
                        p.ink,
                    ))
                    .cursor_pointer()
                    .child(label.to_string())
                    .child(self.rt.motion().hover_probe(&key, &key))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let next = if this.ui.disc_cat() == idx { 0 } else { idx };
                        *this.ui.disc_cat_mut() = next;
                        let region = this.ui.disc_region().to_string();
                        this.rt
                            .feed()
                            .ensure_top_in(&region, Self::disc_genre(next));
                        cx.notify();
                    })),
            );
        }
        chips
    }

    /// 榜单列表：状态行 + 加载 / 空 / 正常三态。
    fn disc_rank_list(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cat_now = self.ui.disc_cat();
        let cat_name = CATS
            .iter()
            .find(|(_, i)| *i == cat_now)
            .map(|(n, _)| *n)
            .unwrap_or("");
        let store = super::super::chart::store_name(self.ui.disc_region()).to_string();
        let mut status = if cat_now == 0 {
            format!("Apple Podcasts 总榜 · {store} · 前 50")
        } else {
            format!("Apple Podcasts 分类榜 · {store} · {cat_name} · 前 50")
        };
        let updated = self.rt.feed().top_updated();
        if !updated.is_empty() {
            status.push_str(&format!(" · 更新于 {updated}"));
        }
        let unresolved = self.rt.feed().top_unresolved();
        if unresolved > 0 {
            status.push_str(&format!(
                " · {unresolved} 条订阅地址未解析，暂时只能查看榜单"
            ));
        }

        let mut col = div().flex().flex_col().pt(px(10.)).child(
            div()
                .px(px(16.))
                .pb(px(4.))
                .text_size(px(11.))
                .text_color(p.dim)
                .child(status),
        );

        let loading = self.rt.feed().top_loading();
        let rows = self.rt.feed().top_cached().unwrap_or_default();
        if loading {
            col = col.child(Self::disc_rank_loading(p));
        } else if rows.is_empty() {
            col = col.child(Self::disc_rank_empty(p));
        } else {
            for (i, r) in rows.iter().enumerate() {
                let key = r.name.clone();
                let feed = r.feed.clone();
                let sub = {
                    let mut parts = Vec::new();
                    if !r.artist.is_empty() {
                        parts.push(r.artist.clone());
                    }
                    if !r.genre.is_empty() {
                        parts.push(r.genre.clone());
                    }
                    if r.count > 0 {
                        parts.push(format!("{} 集", r.count));
                    }
                    let host = crate::app::show_host(&r.feed);
                    if !host.is_empty() {
                        parts.push(host);
                    }
                    parts.join(" · ")
                };
                let on = self.library.subscribed().contains(&key)
                    || (!feed.is_empty() && self.library.custom().iter().any(|c| c.feed == feed));
                col = col.child(
                    div()
                        .id(("dc-row", i))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(76.))
                        .px(px(16.))
                        .border_b_1()
                        .border_color(crate::theme::tokens::white_04())
                        .child(
                            div()
                                .w(px(22.))
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child(format!("{}", i + 1)),
                        )
                        .child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(&r.name),
                            64.,
                            &r.name,
                            6.,
                        ))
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
                                .border_color(if on { p.line } else { p.accent })
                                .bg(if on {
                                    crate::theme::tokens::clear()
                                } else {
                                    p.accent
                                })
                                .text_size(px(11.5))
                                .text_color(if on { p.muted } else { p.on_accent })
                                .cursor_pointer()
                                .child(if on { "已订阅" } else { "订阅" })
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if on {
                                        return;
                                    }
                                    if feed.starts_with("http") {
                                        this.subscribe_feed(feed.clone(), cx);
                                    } else {
                                        this.toast(
                                            "这条榜单的订阅地址未解析，暂时只能查看榜单",
                                            cx,
                                        );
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
