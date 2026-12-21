//! 发现页 · 排行榜（所有非播控台主题共用）：地区 / 刷新工具条 + 分类 chips + Apple 榜单列表。
//! 真壳骨架在 `#page-discover > #discoverChartCard`，标签页默认就在「排行榜」。

use super::super::*;
use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;
use gpui::{Div, FontWeight, div, px};

pub(super) const STORES: [(&str, &str); 22] = [
    ("cn", "中国大陆"),
    ("us", "美国"),
    ("gb", "英国"),
    ("jp", "日本"),
    ("kr", "韩国"),
    ("hk", "中国香港"),
    ("tw", "中国台湾"),
    ("sg", "新加坡"),
    ("ca", "加拿大"),
    ("au", "澳大利亚"),
    ("de", "德国"),
    ("fr", "法国"),
    ("es", "西班牙"),
    ("it", "意大利"),
    ("nl", "荷兰"),
    ("se", "瑞典"),
    ("br", "巴西"),
    ("mx", "墨西哥"),
    ("in", "印度"),
    ("ae", "阿联酋"),
    ("za", "南非"),
    ("nz", "新西兰"),
];

pub(super) const CATS: [(&str, u8); 10] = [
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

pub(super) fn store_name(id: &str) -> &str {
    STORES
        .iter()
        .find(|(code, _)| *code == id)
        .map(|(_, name)| *name)
        .unwrap_or(id)
}

impl AppState {
    /// 排行榜卡的内容（不带外框 / 卡片头）：供 `page_discover` 在「排行榜」标签下渲染。
    pub(in crate::pages) fn discover_chart_body(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let poster = p.pack.poster();
        let region = self.ui.disc_region().to_string();
        let cat_now = self.ui.disc_cat();
        let genre = Self::disc_genre(cat_now);
        self.rt.feed().ensure_top_in(&region, genre);

        // —— 工具条：地区 + 刷新 ——
        let store = store_name(&region).to_string();
        let region_btn = div()
            .id("disc-region")
            .relative()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(10.))
            .h(px(30.))
            .px(px(10.))
            .rounded(if poster { px(8.) } else { p.r(6.) })
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("disc-region", p.line, p.accent),
            )
            .when(poster, |d| {
                d.bg(crate::theme::tokens::fixed_rgba_ffffff0b())
            })
            .text_size(px(11.5))
            .text_color(if poster { p.ink } else { p.soft })
            .cursor_pointer()
            .child(div().child(store.clone()))
            .child(crate::icons::icon("chevron_down", 10., p.muted))
            .child(self.rt.motion().hover_probe("disc-region", "disc-region"))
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
            }));
        let refresh = div()
            .id("disc-chart-refresh")
            .relative()
            .flex()
            .items_center()
            .h(px(30.))
            .px(px(12.))
            .rounded(if poster { px(8.) } else { p.r(6.) })
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("disc-chart-refresh", p.line, p.accent),
            )
            .when(poster, |d| {
                d.bg(crate::theme::tokens::fixed_rgba_ffffff0b())
            })
            .text_size(px(11.))
            .text_color(if poster { p.ink } else { p.soft })
            .cursor_pointer()
            .child("↻ 刷新")
            .child(
                self.rt
                    .motion()
                    .hover_probe("disc-chart-refresh", "disc-chart-refresh"),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                let region = this.ui.disc_region().to_string();
                let genre = Self::disc_genre(this.ui.disc_cat());
                this.rt.feed().force_top_in(&region, genre);
                cx.notify();
            }));
        let bar = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .child(div().text_size(px(11.5)).text_color(p.muted).child("地区"))
            .child(region_btn)
            .child(div().flex_1())
            .child(refresh);

        // —— 分类 chips：再点一次当前分类回到总榜 ——
        let mut chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .mt(px(12.));
        for (label, idx) in CATS.iter().copied() {
            let on = idx == cat_now;
            let key = format!("dccat-{idx}");
            chips = chips.child(
                div()
                    .id(("disc-chart-cat", idx as usize))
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
                        if poster {
                            p.accent.opacity(0.12)
                        } else {
                            crate::theme::tokens::console_accent_10()
                        }
                    } else if poster {
                        crate::theme::tokens::fixed_rgba_ffffff0b()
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

        // —— 状态行 ——
        let cat_name = CATS
            .iter()
            .find(|(_, i)| *i == cat_now)
            .map(|(n, _)| *n)
            .unwrap_or("");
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
        let meta = div()
            .mt(px(9.))
            .text_size(px(11.))
            .text_color(p.muted)
            .child(status);

        // —— 列表：加载 / 空 / 正常 ——
        let loading = self.rt.feed().top_loading();
        let rows = self.rt.feed().top_cached().unwrap_or_default();
        let mut list = div().flex().flex_col().mt(px(6.));
        if loading {
            // 真壳 `.online-state` 骨架：几行浅色占位，别让用户以为卡死
            for i in 0..6 {
                list = list.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .py(px(9.))
                        .px(px(4.))
                        .child(
                            div()
                                .w(px(16.))
                                .h(px(10.))
                                .rounded(px(3.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffff12()),
                        )
                        .child(
                            div()
                                .size(px(52.))
                                .rounded(px(6.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffff10()),
                        )
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .gap(px(6.))
                                .flex_1()
                                .child(
                                    div()
                                        .h(px(12.))
                                        .w(px(180. + (i % 3) as f32 * 40.))
                                        .rounded(px(4.))
                                        .bg(crate::theme::tokens::fixed_rgba_ffffff12()),
                                )
                                .child(
                                    div()
                                        .h(px(9.))
                                        .w(px(260.))
                                        .rounded(px(4.))
                                        .bg(crate::theme::tokens::fixed_rgba_ffffff0b()),
                                ),
                        ),
                );
            }
        } else if rows.is_empty() {
            let mut empty = div()
                .flex()
                .flex_col()
                .items_start()
                .gap(px(10.))
                .py(px(22.))
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(p.muted)
                        .child("还没有榜单数据，点重试重新拉取 Apple Podcasts 榜单。"),
                );
            empty = empty.child(
                ui::pill_button(self.rt.motion(), p, "重试", false)
                    .id("disc-chart-retry")
                    .on_click(cx.listener(|this, _, _, cx| {
                        let region = this.ui.disc_region().to_string();
                        let genre = Self::disc_genre(this.ui.disc_cat());
                        this.rt.feed().force_top_in(&region, genre);
                        cx.notify();
                    })),
            );
            list = list.child(empty);
        } else {
            for (i, r) in rows.iter().enumerate() {
                let name = r.name.clone();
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
                let on = self.library.subscribed().contains(&name)
                    || (!feed.is_empty() && self.library.custom().iter().any(|c| c.feed == feed));
                let mut row = div()
                    .id(("disc-chart-row", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(9.))
                    .px(px(4.))
                    .border_b_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff12())
                    .cursor_pointer()
                    .child(
                        div()
                            .w(px(26.))
                            .flex_none()
                            .text_size(px(12.))
                            .font_family(if poster { "Consolas" } else { p.font() })
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(crate::theme::tokens::fixed_rgba_f7f4ee61())
                            .child(format!("{}", i + 1)),
                    )
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&r.name),
                        if poster { 52. } else { 46. },
                        &r.name,
                        if poster { 6. } else { 4. },
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(2.))
                            .child(
                                div()
                                    .text_size(px(if poster { 16.5 } else { 13.5 }))
                                    .line_height(px(if poster { 22.3 } else { 19. }))
                                    .font_weight(if poster {
                                        FontWeight::BOLD
                                    } else {
                                        FontWeight::SEMIBOLD
                                    })
                                    .text_color(p.ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child(r.name.clone()),
                            )
                            .child(
                                div()
                                    .text_size(px(if poster { 12.5 } else { 11. }))
                                    .text_color(if poster {
                                        crate::theme::tokens::fixed_rgba_f7f4ee80()
                                    } else {
                                        p.muted
                                    })
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child(sub),
                            ),
                    );
                if on {
                    row = row.child(
                        div()
                            .flex_none()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("已订阅"),
                    );
                } else {
                    row = row.child(
                        ui::pill_button(self.rt.motion(), p, "订阅", false)
                            .id(("disc-chart-sub", i))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if feed.starts_with("http") {
                                    this.subscribe_feed(feed.clone(), cx);
                                } else {
                                    this.toast("这个榜单条目没有解析到 RSS 地址", cx);
                                }
                            })),
                    );
                }
                list = list.child(row);
            }
        }

        div()
            .flex()
            .flex_col()
            // AES-01：海报墙下外层卡已去容器，卡内横内距一并收掉，行对齐版心左缘。
            .px(px(if poster { 0. } else { 16. }))
            .pb(px(if poster { 26. } else { 16. }))
            .child(bar)
            .child(chips)
            .child(meta)
            .child(list)
    }
}
