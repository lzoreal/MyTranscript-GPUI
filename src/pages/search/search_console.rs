//! 检索台：输入框、命中分组、键盘上下选择。

use super::*;
use crate::data::Episode;
use crate::icons;
use crate::state::ui::SearchTab;

impl AppState {
    pub(in crate::pages) fn search_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let query = self.ui.query().clone();
        let q = query.to_lowercase();
        let tab = self.ui.search_tab();
        let poster = p.pack.poster();
        let head = ui::page_head(
            p,
            "MY LIBRARY",
            "搜索我的播客",
            if poster {
                "只查已订阅的节目、单集；添加新播客请去发现页。"
            } else {
                "只查已订阅的节目、单集和当前文字稿；添加新播客请去发现页。"
            },
            div(),
        );

        let field = div()
            .id("sq-input")
            .track_focus(self.ui.focus())
            .on_key_down(cx.listener(|this, ev: &gpui::KeyDownEvent, _, cx| {
                if ev.keystroke.key == "backspace" {
                    this.ui.query_mut().pop();
                    cx.notify();
                    return;
                }
                if let Some(ch) = &ev.keystroke.key_char
                    && ch.chars().all(|c| !c.is_control())
                {
                    this.ui.query_mut().push_str(ch);
                    cx.notify();
                }
            }))
            .flex()
            .items_center()
            .gap(px(10.))
            .flex_1()
            .min_w(px(0.))
            .cursor_text()
            .child(
                div()
                    .text_size(px(12.5))
                    .text_color(if query.is_empty() { p.dim } else { p.ink })
                    .child(if query.is_empty() {
                        "在我的播客、单集中搜索…".to_string()
                    } else {
                        query.clone()
                    }),
            )
            .on_click(cx.listener(|this, _, window, cx| {
                this.ui.focus().focus(window, cx);
                cx.notify();
            }));

        let go = ui::pill_button(self.rt.motion(), p, "搜索", true)
            .id("sq-go")
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.search_tab_mut() = SearchTab::All;
                cx.notify();
            }));

        let row = if poster {
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .h(px(45.4))
                .pl(px(13.))
                .pr(px(6.))
                .py(px(5.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                .rounded(px(11.))
                .bg(crate::theme::tokens::fixed_rgba_ffffff0b())
                .child(icons::icon("search", 14., p.muted))
                .child(field)
                .child(go)
        } else {
            let input = div()
                .flex()
                .items_center()
                .gap(px(10.))
                .flex_1()
                .min_w(px(0.))
                .h(px(41.))
                .px(px(13.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(11.))
                .bg(p.panel)
                .child(icons::icon("search", 14., p.muted))
                .child(field);
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(input)
                .child(go)
        };

        let names: &[(&str, SearchTab)] = if poster {
            &[
                ("全部", SearchTab::All),
                ("我的播客", SearchTab::Shows),
                ("单集", SearchTab::Episodes),
            ]
        } else {
            &[
                ("全部", SearchTab::All),
                ("我的播客", SearchTab::Shows),
                ("单集", SearchTab::Episodes),
                ("当前文字稿", SearchTab::CurrentDoc),
                ("文字稿库", SearchTab::Library),
            ]
        };
        let mut tabs = div().flex().items_center().gap(px(22.)).mt(px(16.));
        if poster {
            tabs = tabs.h(px(32.4));
        }
        for (i, &(n, target)) in names.iter().enumerate() {
            let on = target == tab;
            let tab_el = div()
                .id(("sq-tab", i))
                .h(px(if poster { 32.4 } else { 30. }))
                .flex()
                .items_center()
                .pb(px(2.))
                .cursor_pointer()
                .text_size(px(11.5))
                .text_color(if on { p.accent_ink } else { p.muted })
                .border_b_2()
                .border_color(if on {
                    p.accent
                } else {
                    crate::theme::tokens::clear()
                })
                .child(n.to_string())
                .on_click(cx.listener(move |this, _, _, cx| {
                    *this.ui.search_tab_mut() = target;
                    cx.notify();
                }));
            tabs = tabs.child(tab_el);
        }

        let total_eps: u32 = self
            .library
            .catalog()
            .shows
            .iter()
            .map(|s| s.episodes)
            .sum();
        let covered = self.library.indexed().len() as u32;
        let pct = (covered * 100).checked_div(total_eps).unwrap_or(0).min(100);
        let index_row = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(16.))
            .mt(px(16.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(div().child("已索引 "))
                    .child(
                        div()
                            .text_color(p.accent_ink)
                            .child(format!("{} 集", covered)),
                    )
                    .child(div().child(format!("覆盖 {} / {} 集 · {}%", covered, total_eps, pct))),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(self.rt.motion(), p, "索引当前节目", false)
                            .id("sq-idx-cur")
                            .on_click(cx.listener(|this, _, _, cx| {
                                let slug = this.current_episode().map(|e| e.slug.clone());
                                this.index_episodes(slug, cx);
                            })),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "索引全部订阅", false)
                            .id("sq-idx-all")
                            .on_click(cx.listener(|this, _, _, cx| this.index_episodes(None, cx))),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "清空索引", false)
                            .id("sq-idx-clear")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.library.indexed_mut().clear();
                                this.toast("索引已清空（磁盘上的文字稿缓存保留）", cx);
                            })),
                    ),
            );

        let hint = div()
            .mt(px(12.))
            .text_size(px(11.))
            .text_color(p.dim)
            .child("索引保存在本机 IndexedDB，不上传；打开过的单集也会自动索引。");

        // 结果：全部/单集/文字稿库查单集，全部/我的播客/当前文字稿查节目
        let mut body = div().flex().flex_col();
        let want_ep = matches!(
            tab,
            SearchTab::All | SearchTab::Episodes | SearchTab::Library
        );
        let want_show = matches!(
            tab,
            SearchTab::All | SearchTab::Shows | SearchTab::CurrentDoc
        );
        let mut rows: Vec<Episode> = Vec::new();
        if want_ep {
            rows = self
                .library
                .episodes()
                .iter()
                .filter(|e| {
                    match tab {
                        SearchTab::CurrentDoc => {
                            return &e.id == self.rt.doc_for()
                                && (q.is_empty() || doc_has(self.rt.doc().as_ref(), &q));
                        }
                        SearchTab::Library => {
                            let cached = self.rt.search_docs().get(&e.id);
                            return self.library.indexed().contains(&e.id)
                                && (q.is_empty()
                                    || e.title.to_lowercase().contains(&q)
                                    || e.show.to_lowercase().contains(&q)
                                    || cached
                                        .map(|d| doc_has(Some(d.as_ref()), &q))
                                        .unwrap_or(false));
                        }
                        _ => {}
                    }
                    q.is_empty()
                        || e.title.to_lowercase().contains(&q)
                        || e.show.to_lowercase().contains(&q)
                })
                .take(40)
                .cloned()
                .collect();
        }
        let mut shows: Vec<String> = Vec::new();
        if want_show {
            shows = self
                .library
                .catalog_mut()
                .shows
                .iter()
                .filter(|s| q.is_empty() || s.name.to_lowercase().contains(&q))
                .map(|s| s.name.clone())
                .take(20)
                .collect();
        }

        if q.is_empty() {
            body = body.child(
                div()
                    .mt(px(14.))
                    .when(poster, |d| d.mb(px(14.)))
                    .child(Self::con_empty(
                        p,
                        "输入关键词，在我的播客中搜索。",
                        Some(
                            ui::pill_button(self.rt.motion(), p, "去发现页添加新播客", false)
                                .id("sq-discover")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Discover, cx);
                                }))
                                .into_any_element(),
                        ),
                        220.,
                        16.,
                    )),
            );
        } else if rows.is_empty() && shows.is_empty() {
            body = body.child(
                div().mt(px(14.)).child(Self::con_empty(
                    p,
                    "没有匹配结果，换个关键词试试；也可以去发现页找新播客。",
                    Some(
                        ui::pill_button(self.rt.motion(), p, "去发现页", false)
                            .id("sq-noresult-discover")
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Discover, cx)))
                            .into_any_element(),
                    ),
                    200.,
                    16.,
                )),
            );
        } else {
            let mut list = div().flex().flex_col().mt(px(16.));
            // AES-01：海报墙「去容器」——搜索结果行直接落在暗房底上。
            if !poster {
                list = list
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.r(10.))
                    .bg(p.surface());
            }
            for name in &shows {
                let slug = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .find(|s| &s.name == name)
                    .map(|s| s.slug.clone())
                    .unwrap_or_default();
                list = list.child(
                    div()
                        .id(format!("sshow-{}", name))
                        .relative()
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            format!("search-row-{}", slug),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if !slug.is_empty() {
                                this.open_show(&slug, cx);
                            }
                        }))
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .h(px(56.))
                        .px(px(14.))
                        .border_b_1()
                        .border_color(crate::theme::tokens::white_04())
                        .child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(name),
                            36.,
                            name,
                            6.,
                        ))
                        .child(
                            div()
                                .flex_1()
                                .text_size(px(13.))
                                .text_color(p.ink)
                                .child(name.clone()),
                        )
                        .child(div().text_size(px(10.5)).text_color(p.dim).child("节目")),
                );
            }
            for ep in rows.iter() {
                list = list.child(self.episode_row(p, ep, cx));
            }
            body = body.child(list);
        }

        let root = div()
            .flex()
            .flex_col()
            .px(px(if p.kind == crate::theme::Kind::Console && !poster {
                26.
            } else {
                0.
            }))
            .pt(px(if p.kind == crate::theme::Kind::Console && !poster {
                26.
            } else {
                0.
            }))
            .pb(px(46.))
            .child(head);
        if poster {
            // AES-01「去容器」：海报墙下检索台不留外层卡，输入框与命中行直接落在暗房底上。
            root.child(row).child(tabs).child(body)
        } else {
            root.child(row)
                .child(tabs)
                .child(index_row)
                .child(hint)
                .child(body)
        }
    }
}
