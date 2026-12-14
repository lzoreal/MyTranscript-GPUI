//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::data::{Episode, duration_label};
use crate::theme::Palette;
use crate::ui::{self, SERIF};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn page_show(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(18.))
                    .h(px(56.))
                    .border_t_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(crate::motion::hover_wash(
                        format!("show-row-{i}"),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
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
                                crate::motion::hover_fade(
                                    "show-all", p.line, p.accent, p.muted, p.muted,
                                )(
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
                                        .child("加载全部单集"),
                                )
                                .on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.library.show_all = true;
                                        cx.notify();
                                    },
                                )),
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
}
