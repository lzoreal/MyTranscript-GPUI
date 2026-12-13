//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::data::{Episode, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self, SERIF};
use gpui::prelude::*;
use gpui::{AnyElement, AppContext, Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(super) fn library_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let mut shows = self.library.catalog.shows.clone();
        for c in self.library.custom.iter() {
            shows.push(c.as_show());
        }
        // 播客库顺序对齐真壳已订阅列表（见 data::LIB_ORDER）
        shows.sort_by_key(|s| {
            crate::data::LIB_ORDER
                .iter()
                .position(|k| *k == s.slug)
                .unwrap_or(usize::MAX)
        });
        let subs = self
            .library
            .catalog
            .shows
            .iter()
            .filter(|s| self.library.subscribed.contains(&s.slug))
            .count()
            + self
                .library
                .custom
                .iter()
                .filter(|c| self.library.subscribed.contains(&c.slug()))
                .count();

        let btn = |p: &Palette, label: String, primary: bool| {
            div()
                .h(px(36.))
                .px(px(14.))
                .flex()
                .items_center()
                .gap(px(8.))
                .border_1()
                .border_color(if primary { p.accent } else { p.line })
                .bg(if primary { p.accent } else { p.panel })
                .text_color(if primary { p.on_accent } else { p.muted })
                .text_size(px(12.))
                .cursor_pointer()
                .hover(|s| s.border_color(p.accent_ink))
                .child(label)
        };

        let head =
            div()
                .flex()
                .items_end()
                .justify_between()
                .gap(px(16.))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .h(px(15.))
                                .flex()
                                .items_center()
                                .font_family(MONO)
                                .text_size(px(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.accent)
                                .child(ui::tracked("YOUR COLLECTION")),
                        )
                        .child(
                            div()
                                .mt(px(7.))
                                .line_height(px(29.))
                                .font_family(p.font())
                                .text_size(px(26.))
                                .text_color(p.ink)
                                .child("播客库"),
                        )
                        .child(
                            div()
                                .mt(px(6.))
                                .h(px(20.))
                                .text_size(px(12.5))
                                .text_color(p.muted)
                                .child(format!("{} 个订阅", subs)),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            btn(p, "⇩ 选择导入内置源".into(), false)
                                .id("lib-builtin")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.ui.sheet = Some(crate::app::Sheet::Builtin);
                                    cx.notify();
                                })),
                        )
                        .child(
                            btn(p, "⇧ OPML 导入".into(), false)
                                .id("lib-opml-in")
                                .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                        )
                        .child(
                            btn(p, "⇩ OPML 导出".into(), false)
                                .id("lib-opml-out")
                                .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                        )
                        .child(btn(p, "＋ 添加播客".into(), true).id("lib-add").on_click(
                            cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::AddRss);
                                cx.notify();
                            }),
                        )),
                );

        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(45.))
            .pl(px(13.))
            .pr(px(6.))
            .border_1()
            .border_color(p.line)
            .bg(p.bg)
            .cursor_text()
            .child(icons::icon("search", 14., p.dim))
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .text_size(px(12.5))
                    .text_color(p.dim)
                    .child("在我的播客中搜索…"),
            )
            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx)));

        let mut grid = div().flex().flex_wrap().gap(px(12.));
        for show in shows.iter() {
            let slug = show.slug.clone();
            let on = self.library.subscribed.contains(&slug);
            let cats = show.categories.join(" · ");
            grid = grid.child(
                div()
                    .id(format!("lib-{}", slug))
                    .flex()
                    .flex_col()
                    .gap(px(8.))
                    .p(px(11.))
                    .w(px(335.))
                    .border_1()
                    .border_color(p.line2)
                    .bg(p.panel)
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.line))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show(&slug, cx);
                    }))
                    .child(ui::cover(ui::initial_of(&show.name), 311., &show.slug, 0.))
                    .child(
                        div()
                            .font_family(p.font())
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .text_size(px(12.5))
                            .text_color(p.ink)
                            .overflow_hidden()
                            .child(short(&show.name, 34)),
                    )
                    .when(!cats.is_empty(), |el| {
                        el.child(
                            div()
                                .font_family(MONO)
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .overflow_hidden()
                                .child(cats.to_uppercase()),
                        )
                    })
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.muted)
                            .h(px(39.))
                            .overflow_hidden()
                            .child(short(&show.desc, 78)),
                    )
                    .child(div().flex().items_center().gap(px(4.)).child(
                        div().flex().items_center().gap(px(4.)).children([
                            ui::chip(p, "双语词级文字稿", false),
                            ui::chip(
                                p,
                                &format!(
                                                "文字稿 {}/{} 集 · {}%",
                                                show.transcripts,
                                                show.episodes,
                                                (show.transcripts as f32
                                                    / show.episodes.max(1) as f32
                                                    * 100.)
                                                    .round()
                                                    as u32
                                            ),
                                false,
                            ),
                        ]),
                    ))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(32.))
                            .child(div().text_size(px(11.)).text_color(p.dim).child(if on {
                                format!("已订阅 · {} 集", show.episodes)
                            } else {
                                format!("{} 集", show.episodes)
                            }))
                            .child(
                                btn(
                                    p,
                                    if on {
                                        "管理中".into()
                                    } else {
                                        "打开".into()
                                    },
                                    false,
                                )
                                .id(format!("libbtn-{}", show.slug))
                                .on_click(cx.listener({
                                    let slug = show.slug.clone();
                                    move |this, _, _, cx| this.open_show(&slug, cx)
                                })),
                            ),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .p(px(26.))
            .pb(px(46.))
            .bg(p.bg)
            .child(head)
            .child(
                div()
                    .mt(px(16.))
                    .p(px(18.))
                    .border_1()
                    .border_color(p.line2)
                    .bg(p.panel)
                    .flex()
                    .flex_col()
                    .gap(px(16.))
                    .child(searchbar)
                    .child(grid),
            )
    }

    pub(super) fn page_library(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.library_console(p, cx);
        }
        let mut shows = self.library.catalog.shows.clone();
        // 自己加的订阅（OPML / 手填 RSS / 在线搜索）也进网格
        for c in self.library.custom.iter() {
            shows.push(c.as_show());
        }
        // 区域覆盖里的 `"catalog.order": ["slug", …]` 决定播客库顺序（没列到的跟在后头）
        if let Ok(order) = serde_json::from_str::<serde_json::Value>(&self.prefs.region_json) {
            if let Some(list) = order.get("catalog.order").and_then(|v| v.as_array()) {
                let keys: Vec<String> = list
                    .iter()
                    .filter_map(|v| v.as_str().map(|s| s.to_string()))
                    .collect();
                shows.sort_by_key(|s| keys.iter().position(|k| k == &s.slug).unwrap_or(usize::MAX));
            }
        }
        let episodes = self.library.episodes.clone();
        let tab = self.ui.tab;
        let _total_eps: u32 = shows.iter().map(|s| s.episodes).sum();
        let _total_tr: u32 = shows.iter().map(|s| s.transcripts).sum();

        let tabs = div().flex().items_center().gap(px(8.)).children(
            ["全部", "节目", "单集", "文字稿库"]
                .into_iter()
                .enumerate()
                .map(|(i, label)| {
                    ui::chip(p, label, tab == i)
                        .id(("libtab", i))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.ui.tab = i;
                            this.ui.page = Page::Library;
                            cx.notify();
                        }))
                }),
        );

        // 官方库页头：YOUR COLLECTION / 播客库 / N 个订阅，右侧四个动作按钮，下方全宽搜索框
        let head = ui::page_head(
            p,
            "YOUR COLLECTION",
            "播客库",
            &format!(
                "{} 个订阅",
                self.library
                    .catalog
                    .shows
                    .iter()
                    .filter(|s| self.library.subscribed.contains(&s.slug))
                    .count()
                    + self
                        .library
                        .custom
                        .iter()
                        .filter(|c| self.library.subscribed.contains(&c.slug()))
                        .count()
            ),
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(p, "选择导入内置源", false)
                        .id("lib-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(p, "OPML 导入", false)
                        .id("lib-opml-in")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    ui::pill_button(p, "OPML 导出", false)
                        .id("lib-opml-out")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                )
                .child(
                    ui::pill_button(p, "＋ 添加播客", true)
                        .id("lib-add")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
        );
        // 全宽搜索条：`.libsearch` / `.input`，点它进搜索页（真站是原生 input）
        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(34.))
            .px(px(11.))
            .mb(px(14.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .cursor_text()
            .child(icons::icon("search", 13., p.muted))
            .child(
                div()
                    .text_size(px(12.5))
                    .text_color(p.dim)
                    .child("在我的播客中搜索…"),
            )
            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx)));
        let body = if tab == 2 {
            let mut list = div().flex().flex_col();
            for ep in episodes.iter().take(16) {
                let ep = ep.clone();
                list = list.child(self.episode_row(p, &ep, cx));
            }
            list
        } else if tab == 3 {
            let mut list = div().flex().flex_col();
            for show in shows.iter() {
                let slug = show.slug.clone();
                list = list.child(
                    div()
                        .id(format!("tr-{}", slug))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(58.))
                        .border_b_1()
                        .border_color(p.line2)
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_reader_latest(&slug, cx);
                        }))
                        .child(ui::cover(ui::initial_of(&show.name), 36., &show.slug, 4.))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(px(13.5))
                                        .child(show.name.clone()),
                                )
                                .child(div().text_size(px(9.5)).text_color(p.muted).child(
                                    format!("{} 篇 · 词级时间轴 · 中英对照", show.transcripts),
                                )),
                        )
                        .child(
                            div()
                                .text_size(px(10.5))
                                .text_color(p.accent2)
                                .child("打开阅读 →"),
                        ),
                );
            }
            list
        } else {
            let mut grid = div().flex().flex_wrap().gap(px(18.));
            for show in shows.iter() {
                let slug = show.slug.clone();
                let on = self.library.subscribed.contains(&slug);
                grid = grid.child(
                    div()
                        .id(format!("show-{}", slug))
                        .flex()
                        .gap(px(14.))
                        .w(px(330.))
                        .h(px(136.))
                        .p(px(14.))
                        .rounded(p.r(8.))
                        .bg(p.panel)
                        .border_1()
                        .border_color(p.line2)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.line))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_show_latest(&slug, cx);
                        }))
                        .child(ui::cover_ring(p, 84., &show.slug))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .child(
                                    div()
                                        .font_family(p.font())
                                        .text_size(px(15.))
                                        .overflow_hidden()
                                        .child(short(&show.name, 22)),
                                )
                                .child(
                                    div()
                                        .mt(px(3.))
                                        .text_size(px(9.5))
                                        .text_color(p.muted)
                                        .child(short(
                                            &show.categories.join(" · ").to_uppercase(),
                                            30,
                                        )),
                                )
                                .child(
                                    div()
                                        .mt(px(6.))
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!(
                                            "{} 集 · {} 篇文字稿",
                                            show.episodes, show.transcripts
                                        )),
                                )
                                .child(div().flex_1())
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .justify_between()
                                        .child(
                                            div()
                                                .flex()
                                                .items_center()
                                                .gap(px(5.))
                                                .text_size(px(10.5))
                                                .text_color(if on { p.muted } else { p.accent2 })
                                                .child(icons::icon(
                                                    if on { "check" } else { "plus" },
                                                    11.,
                                                    if on { p.muted } else { p.accent2 },
                                                ))
                                                .child(if on { "已订阅" } else { "订阅" }),
                                        )
                                        .child(icons::icon("chevron_right", 13., p.muted)),
                                ),
                        ),
                );
            }
            grid
        };

        div()
            .flex()
            .flex_col()
            .child(head)
            .child(searchbar)
            .child(div().mb(px(14.)).child(tabs))
            .child(div().mt(px(16.)).child(body))
    }

    pub(super) fn episode_row(
        &self,
        p: &Palette,
        ep: &Episode,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let id = ep.id.clone();
        let click_id = id.clone();
        let playing = self
            .current_episode()
            .map(|e| e.id == id && self.library.playing)
            .unwrap_or(false);
        div()
            .id(format!("eprow-{}", id))
            .flex()
            .items_center()
            .gap(px(14.))
            .h(px(64.))
            .border_b_1()
            .border_color(p.line2)
            .cursor_pointer()
            .hover(|s| s.bg(p.wash()))
            .on_click(cx.listener(move |this, _, _, cx| {
                if let Some(found) = this
                    .library
                    .episodes
                    .iter()
                    .find(|e| e.id == click_id)
                    .cloned()
                {
                    this.play_episode(found, cx);
                }
            }))
            .child(ui::cover(ui::initial_of(&ep.show), 40., &ep.slug, 4.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(13.))
                            .overflow_hidden()
                            .child(short(&ep.title, 52)),
                    )
                    .child(
                        div()
                            .mt(px(2.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(format!(
                                "{} · {} · {}",
                                ep.show,
                                ep.date,
                                duration_label(ep.seconds)
                            )),
                    ),
            )
            .child(
                div()
                    .size(px(28.))
                    .rounded_full()
                    .border_1()
                    .border_color(p.line)
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon(
                        if playing { "pause" } else { "play" },
                        11.,
                        p.muted,
                    )),
            )
            .into_any_element()
    }

    /// 节目页（真壳 `#/podcast/<slug>`）：头图 + 订阅态 + 全部单集列表。
    /// 库页卡片、「管理中」、发现页订阅后的节目都走这里。

    pub fn open_show(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        self.library.show_slug = slug.to_string();
        self.ui.page = Page::Show;
        self.ui.sheet = None;
        cx.notify();
    }

    pub(super) fn page_show(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let slug = self.library.show_slug.clone();
        let mut shows = self.library.catalog.shows.clone();
        for c in self.library.custom.iter() {
            shows.push(c.as_show());
        }
        let builtin = self.library.catalog.shows.iter().any(|s| s.slug == slug);
        let Some(show) = shows.into_iter().find(|s| s.slug == slug) else {
            self.ui.page = Page::Library;
            return self.page_library(p, cx);
        };
        let on = self.library.subscribed.contains(&slug);
        let eps: Vec<crate::data::Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| e.slug == slug)
            .cloned()
            .collect();
        let n = eps.len();
        let tab = self.library.show_tab.min(4) as usize;

        // 页头：BUILT-IN SHOW / 大标题 / N 集 · 双语词级文字稿 / 右上「‹ 返回首页」
        let head = div()
            .flex()
            .items_start()
            .justify_between()
            .gap(px(24.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .min_w(px(0.))
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.5))
                            .text_color(p.accent_ink)
                            .child(ui::tracked(if builtin {
                                "BUILT-IN SHOW"
                            } else {
                                "RSS SHOW"
                            })),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .font_family(SERIF)
                            .text_size(px(42.))
                            .line_height(px(46.))
                            .text_color(p.ink)
                            .child(show.name.clone()),
                    )
                    .child(
                        div()
                            .mt(px(2.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(format!(
                                "{} 集 · 双语词级文字稿",
                                show.episodes.max(n as u32)
                            )),
                    ),
            )
            .child(
                ui::ghost_chip(p, "chevron-left", "返回首页")
                    .id("show-back")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| this.go(Page::Home, cx))),
            );

        // Hero 卡：左侧强调条 + 170 封面 + 简介 + 播放最新 / 已订阅·退订
        let play_latest = {
            let first = eps.first().cloned();
            ui::pill_button(p, "▶ 播放最新", true)
                .id("show-play")
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(ep) = first.clone() {
                        this.play_episode(ep, cx);
                    } else {
                        this.toast("这一档还没有可播的单集", cx);
                    }
                }))
        };
        let sub_btn = {
            let slug2 = slug.clone();
            ui::pill_button(p, if on { "已订阅 · 退订" } else { "订阅" }, false)
                .id("show-sub")
                .on_click(cx.listener(move |this, _, _, cx| {
                    let sg = slug2.clone();
                    if this.library.subscribed.contains(&sg) {
                        this.library.subscribed.remove(&sg);
                        this.toast("已退订", cx);
                    } else {
                        this.library.subscribed.insert(sg);
                        this.toast("已订阅", cx);
                    }
                    this.save();
                    cx.notify();
                }))
        };
        let cats = show.categories.join(" · ");
        let desc_open = self.library.show_desc;
        let mut desc_col = div()
            .flex()
            .flex_col()
            .min_w(px(0.))
            .child(
                div()
                    .font_family(MONO)
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child(format!(
                        "内容增强 Feed  本站  {} 集{}",
                        show.episodes.max(n as u32),
                        if cats.is_empty() {
                            String::new()
                        } else {
                            format!("  ·  {}", cats.to_uppercase())
                        }
                    )),
            )
            .child(
                div()
                    .mt(px(10.))
                    .text_size(px(13.))
                    .line_height(px(21.))
                    .text_color(p.muted)
                    .when(!desc_open, |d| d.max_h(px(63.)).overflow_hidden())
                    .child(show.desc.clone()),
            );
        if !desc_open {
            desc_col = desc_col.child(
                div()
                    .id("show-desc-more")
                    .mt(px(6.))
                    .text_size(px(12.))
                    .text_color(p.accent_ink)
                    .cursor_pointer()
                    .child("展开简介")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.library.show_desc = true;
                        cx.notify();
                    })),
            );
        }
        let hero = div()
            .relative()
            .flex()
            .gap(px(20.))
            .mt(px(12.))
            .p(px(18.))
            .pl(px(22.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line2)
            .child(
                div()
                    .absolute()
                    .left(px(0.))
                    .top(px(0.))
                    .bottom(px(0.))
                    .w(px(3.))
                    .bg(p.accent),
            )
            .child(ui::cover(ui::initial_of(&show.name), 170., &show.slug, 0.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w(px(0.))
                    .pt(px(4.))
                    .child(desc_col)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .mt(px(16.))
                            .child(play_latest)
                            .child(sub_btn),
                    ),
            );

        // 左：单集卡（筛选 chips + 行）；右：节目资料
        let shown = if self.library.show_all {
            eps.len()
        } else {
            eps.len().min(20)
        };
        let mut rows = div().flex().flex_col();
        let mut count = 0usize;
        for (i, ep) in eps.iter().enumerate() {
            let keep = match tab {
                1 => !self
                    .rt
                    .saved
                    .progress
                    .iter()
                    .any(|(k, v)| k == &ep.id && *v > 1.),
                2 => self
                    .rt
                    .saved
                    .progress
                    .iter()
                    .any(|(k, v)| k == &ep.id && *v > 1.),
                3 => self.library.favorites.contains(&ep.id),
                4 => self.library.downloaded.contains(&ep.id),
                _ => true,
            };
            if !keep || count >= shown {
                continue;
            }
            count += 1;
            let e = ep.clone();
            let e2 = ep.clone();
            let secs = ep.seconds;
            let dur = {
                let m = secs / 60;
                let h = m / 60;
                if h > 0 {
                    format!("{h}:{:02}:{:02}", m % 60, secs % 60)
                } else {
                    format!("{}:{:02}", m, secs % 60)
                }
            };
            rows = rows.child(
                div()
                    .id(("show-row", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(18.))
                    .h(px(56.))
                    .border_t_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| this.play_episode(e2.clone(), cx)))
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .font_family(MONO)
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} · {}",
                                        ep.show.to_uppercase(),
                                        ep.date.replace('-', "/")
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.5))
                            .text_color(p.dim)
                            .child(dur),
                    )
                    .child(ui::chip(p, "▶", false).id(("show-p", i)).on_click(
                        cx.listener(move |this, _, _, cx| this.play_episode(e.clone(), cx)),
                    ))
                    .child({
                        let eq = ep.clone();
                        ui::chip(p, "＋", false)
                            .id(("show-add", i))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.queue.iter().any(|q| q.id == eq.id) {
                                    this.library.queue.push(eq.clone());
                                    this.save();
                                }
                                this.toast("已加入队列", cx);
                            }))
                    }),
            );
        }
        if count == 0 {
            rows = rows.child(
                div()
                    .p(px(22.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(if eps.is_empty() {
                        "这一档还没有单集；在发现页刷新订阅或导入 OPML 后再来。"
                    } else {
                        "这一栏还没有单集"
                    }),
            );
        }
        let mut chips = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .px(px(18.))
            .pb(px(14.));
        for (i, label) in ["全部", "未听", "已听", "收藏", "离线"]
            .into_iter()
            .enumerate()
        {
            chips = chips.child(ui::chip(p, label, i == tab).id(("show-chip", i)).on_click(
                cx.listener(move |this, _, _, cx| {
                    this.library.show_tab = i as u8;
                    cx.notify();
                }),
            ));
        }
        let left_card = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line2)
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(12.))
                    .px(px(18.))
                    .pt(px(14.))
                    .pb(px(10.))
                    .child(
                        div()
                            .text_size(px(13.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child("单集"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .child(
                                div()
                                    .font_family(MONO)
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "最近 {} / {} 集",
                                        shown.min(eps.len()),
                                        show.episodes.max(n as u32)
                                    )),
                            )
                            .child(
                                div()
                                    .id("show-all")
                                    .h(px(28.))
                                    .px(px(10.))
                                    .flex()
                                    .items_center()
                                    .border_1()
                                    .border_color(p.line)
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .cursor_pointer()
                                    .hover(|s| s.border_color(p.accent))
                                    .child("加载全部单集")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.library.show_all = true;
                                        cx.notify();
                                    })),
                            ),
                    ),
            )
            .child(chips)
            .child(rows);

        let mut info = div().flex().flex_col();
        for (k, v) in [
            (
                "类型",
                if builtin { "内置" } else { "自定义 RSS" }.to_string(),
            ),
            ("Feed", "增强 RSS".to_string()),
            ("文字稿", "双语词级".to_string()),
        ] {
            info = info.child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .px(px(18.))
                    .h(px(40.))
                    .border_t_1()
                    .border_color(p.line2)
                    .child(div().text_size(px(12.5)).text_color(p.muted).child(k))
                    .child(div().text_size(px(12.5)).text_color(p.ink).child(v)),
            );
        }
        let right_card = div()
            .w(px(394.))
            .flex_shrink_0()
            .flex()
            .flex_col()
            .bg(p.panel)
            .border_1()
            .border_color(p.line2)
            .child(
                div()
                    .px(px(18.))
                    .py(px(14.))
                    .text_size(px(13.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(p.ink)
                    .child("节目资料"),
            )
            .child(info);

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(22.))
            .pb(px(46.))
            .child(head)
            .child(hero)
            .child(
                div()
                    .flex()
                    .items_start()
                    .gap(px(18.))
                    .mt(px(18.))
                    .child(left_card)
                    .child(right_card),
            )
    }

    pub(super) fn open_show_latest(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        if let Some(ep) = self
            .library
            .episodes
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
        }
    }

    /// 直接进阅读页（左列双语文字稿 + 右侧 rail + 底部控制条）。

    pub(super) fn open_reader_latest(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        if let Some(ep) = self
            .library
            .episodes
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
            self.ui.player_open = false;
            self.ui.page = Page::Reader;
            cx.notify();
        }
    }

    // —— 发现 ——

    /// 发现页（真壳）：页头 + 三个 tab（排行榜 / 在线搜索 / 本站目录）+ 一张大卡。
    /// 排行榜走 Apple Marketing Tools 的公开 top50（`feed::ensure_top`），
    /// 行是「序号 + 64 封面 + 名称 + 作者·分类」+ 右侧订阅。

    pub(super) fn index_episodes(
        &mut self,
        only_slug: Option<String>,
        cx: &mut gpui::Context<Self>,
    ) {
        let mut added = 0usize;
        let mut ids = Vec::new();
        for e in self.library.episodes.iter() {
            if let Some(slug) = only_slug.as_ref() {
                if &e.slug != slug {
                    continue;
                }
            }
            if !self.library.subscribed.contains(&e.slug) && only_slug.is_none() {
                continue;
            }
            if crate::transcript::cached(e).is_some() && self.library.indexed.insert(e.id.clone()) {
                added += 1;
                ids.push(e.id.clone());
            }
        }
        let total = self.library.indexed.len();
        if added == 0 {
            self.toast(
                format!("索引已是最新：{total} 集（没有文字稿缓存的单集不会被索引）"),
                cx,
            );
        } else {
            self.toast(format!("已索引 {added} 集，共 {total} 集"), cx);
        }
    }
}
