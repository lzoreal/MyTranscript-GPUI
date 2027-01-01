//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, short};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub fn radio_load(&mut self, key: String, url: String, cx: &mut gpui::Context<Self>) {
        // 拉目录放后台线程，页面先显示加载态，不再卡住整个窗口。
        *self.library.radio_key_mut() = key.clone();
        self.rt.feed().force_radio_key(&key, &url);
        cx.notify();
    }

    pub(in crate::pages) fn radio_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let tab_raw = self.ui.radio_tab();
        let tab = tab_raw as usize;
        const MINE_TAB: usize = crate::feed::RADIO_TAB_MINE as usize;
        let search_tab = tab_raw == crate::feed::RADIO_TAB_SEARCH;
        // 当前分类对应的目录 key / URL（收藏、我的电台、搜索未提交时是本地快照，不用拉网）
        let desired: Option<(String, String)> = if search_tab {
            let q = self.library.radio_q().trim().to_string();
            if q.is_empty() {
                None
            } else {
                Some((format!("q:{q}"), crate::feed::radio_search_url(&q)))
            }
        } else {
            match tab {
                0 => Some(("all".to_string(), crate::feed::radio_top_url())),
                1 | 11 => None,
                n if n < crate::feed::RADIO_TABS.len() => {
                    let cat = crate::feed::RADIO_TABS[n].0;
                    Some((format!("cat:{cat}"), crate::feed::radio_category_url(cat)))
                }
                _ => Some(("all".to_string(), crate::feed::radio_top_url())),
            }
        };
        if let Some((key, url)) = &desired {
            // 搜索 tab 只认已经提交过的关键词（回车 / 弹层点搜索），避免边打字边发请求
            if !search_tab || self.library.radio_key() == key {
                if self.library.radio_key() != key {
                    *self.library.radio_key_mut() = key.clone();
                }
                self.rt.feed().ensure_radio_key(key, url);
            }
        }
        // 与 FeedService 缓存保持同源；只在缓存内容版本变化时同步一次（拉取完成 / 换分类清空），
        // 不再每帧 clear + clone 几百条台站（稳态构树 13ms/帧 → 0.6ms/帧）。
        // 加载中缓存已被清空，不会把上一 tab 的行串进来。
        let feed_ver = self.rt.feed().radio_ver();
        let rows_changed = self.ui.radio_rows_ver() != feed_ver;
        if rows_changed {
            *self.ui.radio_rows_ver_mut() = feed_ver;
            self.library.radio_rows_mut().clear();
            if let Some(rows) = self.rt.feed().radio_cached()
                && !rows.is_empty()
            {
                *self.library.radio_rows_mut() = rows;
            }
        }
        let radio_busy = self.rt.feed().radio_loading();
        let radio_err = self.rt.feed().radio_err();
        let loaded_key = self.rt.feed().radio_key();
        // 搜索 tab 尚未提交关键词时不要显示旧的精选行
        let search_unsubmitted = search_tab
            && desired
                .as_ref()
                .map(|(k, _)| self.library.radio_key() != k)
                .unwrap_or(true);
        let retry_target = desired.clone();
        // 台标远端拉取只在目录行真的换了一批时排队（幂等入队，网络池限流）。
        // 只排「当前已展开」的那几十张卡：以前一进电台页就把 370 个台标全排进网络队列，
        // 4 条网络线程连着做几百次 TLS 握手，CPU 一直烧、峰值内存也被拉高一截。
        if rows_changed {
            let rows_lim = self.ui.radio_show();
            let urls: Vec<String> = self
                .library
                .radio_rows()
                .iter()
                .take(rows_lim)
                .chain(self.library.radio_favs().iter())
                .chain(self.library.my_stations().iter())
                .map(|s| s.favicon.clone())
                .filter(|u| u.starts_with("http://") || u.starts_with("https://"))
                .collect();
            let art = self.rt.art();
            for u in urls {
                art.ensure_remote(&u, &u);
            }
        }

        let search = div()
            .id("rd-search")
            .flex()
            .items_center()
            .w(px(320.))
            .h(px(44.))
            .px(px(14.))
            .rounded(if p.pack == crate::theme::Pack::Surveillance {
                px(0.)
            } else {
                px(999.)
            })
            .border_1()
            .border_color(
                if self.ui.field_focus() == Some(crate::form::Field::RadioQ) {
                    p.accent
                } else {
                    p.line
                },
            )
            .bg(p.panel2)
            .flex_none()
            .cursor_text()
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .flex()
                    .items_center()
                    .overflow_hidden()
                    .text_size(crate::ui::fs(12.5))
                    .text_color(if self.library.radio_q().is_empty() {
                        p.dim
                    } else {
                        p.ink
                    })
                    .child(if self.library.radio_q().is_empty() {
                        "搜电台名，比如 BBC、爵士…".to_string()
                    } else {
                        self.library.radio_q().clone()
                    })
                    .child(div().w(px(1.5)).h(px(15.)).ml(px(1.)).bg(
                        if self.ui.field_focus() == Some(crate::form::Field::RadioQ) {
                            p.accent
                        } else {
                            crate::theme::tokens::clear()
                        },
                    )),
            )
            .on_click(cx.listener(|this, _, window, cx| {
                *this.ui.field_focus_mut() = Some(crate::form::Field::RadioQ);
                *this.ui.field_scroll_mut() = 0.;
                window.focus(this.ui.keys(), cx);
                cx.notify();
            }));

        let head = ui::page_head(p, "LIVE RADIO", "电台", "", search);

        let mut chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(if p.pack.poster() { 6. } else { 8. }));
        for (i, (cat, name)) in crate::feed::RADIO_TABS.iter().enumerate() {
            let on = !search_tab && i == tab;
            let poster = p.pack.poster();
            let cat_owned = cat.to_string();
            chips = chips.child(
                div()
                    .id(("rd-chip", i))
                    .relative()
                    .flex()
                    .items_center()
                    .h(px(if poster { 30. } else { 34. }))
                    .px(px(if poster { 12. } else { 14. }))
                    .rounded(if poster { px(999.) } else { p.r(4.) })
                    .when(!poster, |d| {
                        d.border_1().border_color(self.rt.motion().hover_color(
                            format!("rdchip-{i}"),
                            if on { p.accent_ink } else { p.line },
                            p.accent,
                        ))
                    })
                    .when(poster, |d| {
                        d.border_1()
                            .border_color(if on {
                                p.accent.opacity(0.65)
                            } else {
                                crate::theme::tokens::white_08()
                            })
                            .bg(if on {
                                p.accent.opacity(0.16)
                            } else {
                                crate::theme::tokens::white_04()
                            })
                    })
                    .when(!poster && on, |d| d.bg(p.accent.opacity(0.1)))
                    .text_size(crate::ui::fs(if poster { 12. } else { 11.5 }))
                    .text_color(self.rt.motion().hover_color(
                        format!("rdchip-{i}"),
                        if on { p.accent_ink } else { p.muted },
                        p.ink,
                    ))
                    .cursor_pointer()
                    .child(*name)
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("rdchip-{i}"), format!("rdchip-{i}")),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.radio_tab_mut() = i as u8;
                        *this.ui.radio_show_mut() = 48;
                        if cat_owned == "all" {
                            let key = "all".to_string();
                            if this.library.radio_key() != &key {
                                this.radio_load(key, crate::feed::radio_top_url(), cx);
                            }
                        } else if cat_owned != "fav" && cat_owned != "mine" {
                            let key = format!("cat:{cat_owned}");
                            if this.library.radio_key() != &key {
                                this.radio_load(
                                    key,
                                    crate::feed::radio_category_url(&cat_owned),
                                    cx,
                                );
                            }
                        }
                        cx.notify();
                    })),
            );
        }
        if tab == crate::feed::RADIO_TAB_MINE as usize {
            chips = chips.child(
                ui::pill_button(self.rt.motion(), p, "添加电台", true)
                    .id("rd-open-add")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(crate::app::Sheet::AddStation);
                        cx.notify();
                    })),
            );
        }

        // 只 clone 当前可见的前 show_n 行；37k 级目录不再每帧整表 clone（未显示的行留在
        // library.radio_rows，点击「显示更多」时再按需 clone 下一批）。
        let row_total = match tab {
            1 => self.library.radio_favs().len(),
            MINE_TAB => self.library.my_stations().len(),
            _ if search_unsubmitted => 0,
            _ if loaded_key.is_empty() || loaded_key != *self.library.radio_key() => 0,
            _ => self.library.radio_rows().len(),
        };
        let show_n = if tab == 1 || tab == MINE_TAB {
            row_total
        } else {
            self.ui
                .radio_show()
                .clamp(48, row_total.max(48))
                .min(row_total)
        };
        let rows: Vec<crate::feed::Station> = match tab {
            1 => self.library.radio_favs().clone(),
            MINE_TAB => self.library.my_stations().clone(),
            _ if search_unsubmitted => Vec::new(),
            _ if loaded_key.is_empty() || loaded_key != *self.library.radio_key() => Vec::new(),
            _ => self
                .library
                .radio_rows()
                .iter()
                .take(show_n)
                .cloned()
                .collect(),
        };
        // 海报墙真壳电台网格随视口等分 3 列铺满；其余主题沿用 4 列定宽
        let poster = p.pack.poster();
        let avail = if poster {
            let vw = self.ui.page_w();
            (vw - vw * 0.064 - 52.).max(300.)
        } else {
            1042.
        };
        let cols_n = if poster { 3. } else { 4. };
        let card_w = if poster {
            ((avail - (cols_n - 1.) * 10.) / cols_n - 0.5).floor()
        } else {
            (1042. - 30.) / 4.
        };
        let mut grid = div()
            .flex()
            .flex_wrap()
            .gap(px(10.))
            .mt(px(14.))
            .when(poster, |d| d.w(px(avail)));
        if rows.is_empty() {
            let directory_tab = tab != 1 && tab != MINE_TAB;
            let net_state = directory_tab && !search_unsubmitted;
            let mut show_skeleton = false;
            if net_state && radio_busy {
                show_skeleton = true;
            } else if net_state && !radio_err.is_empty() {
                let mut err_box = div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .gap(px(10.))
                    .p(px(16.))
                    .w_full()
                    .rounded(px(8.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_fd5c472e())
                    .bg(crate::theme::tokens::fixed_rgba_fd5c470f())
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.ink)
                    .child(radio_err.clone());
                if let Some((key, url)) = retry_target.clone() {
                    err_box = err_box.child(
                        ui::pill_button(self.rt.motion(), p, "重试", false)
                            .id("rd-retry")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.radio_load(key.clone(), url.clone(), cx);
                            })),
                    );
                }
                grid = grid.child(err_box);
            } else {
                let hint = match tab {
                    1 => "还没有收藏电台。",
                    MINE_TAB => "还没有自建电台。",
                    _ if search_tab && self.library.radio_q().trim().is_empty() => "",
                    _ if search_tab => "没有搜到电台。",
                    _ => "暂时没有可播的电台。",
                };
                let mut box_row = div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .gap(px(12.))
                    .p(px(24.))
                    .w_full()
                    .when(!hint.is_empty(), |d| {
                        d.border_1()
                            .border_color(p.line2)
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.muted)
                            .child(hint)
                    });
                if tab == MINE_TAB {
                    box_row = box_row.child(
                        ui::pill_button(self.rt.motion(), p, "添加电台", true)
                            .id("rd-add-empty")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(crate::app::Sheet::AddStation);
                                cx.notify();
                            })),
                    );
                }
                if directory_tab
                    && !search_tab
                    && let Some((key, url)) = retry_target.clone()
                {
                    box_row = box_row.child(
                        ui::pill_button(self.rt.motion(), p, "重试", false)
                            .id("rd-retry")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.radio_load(key.clone(), url.clone(), cx);
                            })),
                    );
                }
                grid = grid.child(box_row);
            }
            if show_skeleton {
                grid = grid.child(
                    div()
                        .w_full()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child(icons::icon("radio", 14., p.dim))
                        .child("正在加载电台目录…"),
                );
                for i in 0..8 {
                    grid = grid.child(
                        div()
                            .id(("rd-skel", i as usize))
                            .w(px(card_w))
                            .h(px(74.))
                            .p(px(11.))
                            .rounded(p.r(14.))
                            .border_1()
                            .border_color(p.surface_line())
                            .bg(p.surface())
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .child(
                                div()
                                    .size(px(40.))
                                    .rounded(px(8.))
                                    .bg(crate::theme::tokens::white_08()),
                            )
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .gap(px(7.))
                                    .flex_1()
                                    .child(
                                        div()
                                            .h(px(11.))
                                            .w(px(0.62 * card_w))
                                            .rounded(px(4.))
                                            .bg(crate::theme::tokens::white_08()),
                                    )
                                    .child(
                                        div()
                                            .h(px(9.))
                                            .w(px(0.4 * card_w))
                                            .rounded(px(4.))
                                            .bg(crate::theme::tokens::fixed_rgba_ffffff0d()),
                                    ),
                            ),
                    );
                }
            }
        } else {
            for (i, s) in rows.iter().take(show_n).enumerate() {
                let label = s.name.clone();
                let detail_station = s.clone();
                let remove_station = s.clone();
                let fav_on = self.library.radio_favs().iter().any(|f| f.url == s.url);
                let fav_station = s.clone();
                let meta = {
                    let mut parts = Vec::new();
                    if !s.country.is_empty() {
                        parts.push(s.country.clone());
                    }
                    if !s.tags.is_empty() {
                        parts.push(s.tags.clone());
                    }
                    if s.bitrate > 0 {
                        parts.push(format!("{}k", s.bitrate));
                    }
                    parts.join(" · ")
                };
                let is_on = self.library.live()
                    && (self.library.live_url() == &s.url
                        || (!s.id.is_empty() && self.library.radio_live().station_id == s.id));
                let meta = if is_on {
                    if meta.is_empty() {
                        "直播中".to_string()
                    } else {
                        format!("直播中 · {meta}")
                    }
                } else {
                    meta
                };
                let logo = {
                    let base = div()
                        .size(px(44.))
                        .flex_shrink_0()
                        .rounded(px(12.))
                        .overflow_hidden()
                        .flex()
                        .items_center()
                        .justify_center()
                        .bg(p.accent.opacity(0.16));
                    let pic = if s.favicon.is_empty() {
                        None
                    } else {
                        self.rt
                            .art()
                            .bitmap_at(&s.favicon, crate::art::STATION_LOGO_SIDE)
                    };
                    if let Some(pic) = pic {
                        base.child(
                            gpui::img(pic)
                                .object_fit(gpui::ObjectFit::Cover)
                                .size_full(),
                        )
                    } else {
                        base.font_weight(FontWeight::BOLD)
                            .text_size(crate::ui::fs(17.))
                            .text_color(p.accent)
                            .child(ui::initial_of(&s.name).to_string())
                    }
                };
                grid = grid.child(
                    div()
                        .id(("rd-card", i))
                        .relative()
                        .w(px(card_w))
                        .h(px(66.))
                        .overflow_hidden()
                        .rounded(p.r(14.))
                        .border_1()
                        .border_color(if is_on {
                            gpui::Hsla::from(p.accent)
                        } else {
                            self.rt.motion().hover_color(
                                format!("rdcard-{i}"),
                                p.surface_line(),
                                p.accent,
                            )
                        })
                        .bg(p.surface())
                        .pl(px(11.))
                        .pr(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .cursor_pointer()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("rdcard-{i}"), format!("rdcard-{i}")),
                        )
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.open_station_detail(&detail_station, cx);
                        }))
                        .child(logo)
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(14.))
                                        .text_color(p.ink)
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .text_ellipsis()
                                        .child(label),
                                )
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(11.5))
                                        .text_color(p.muted)
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .text_ellipsis()
                                        .child(meta),
                                ),
                        )
                        .child(
                            div()
                                .id(("rd-fav", i))
                                .relative()
                                .flex()
                                .items_center()
                                .justify_center()
                                .size(px(32.))
                                .rounded(p.r(10.))
                                .cursor_pointer()
                                .child(self.rt.motion().hover_wash(
                                    format!("rdfav-{i}"),
                                    gpui::Hsla::from(p.wash()),
                                    px(999.),
                                ))
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(13.))
                                        .text_color(if fav_on { p.accent } else { p.dim })
                                        .child(if fav_on { "★" } else { "☆" }),
                                )
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    let st = fav_station.clone();
                                    if let Some(pos) = this
                                        .library
                                        .radio_favs()
                                        .iter()
                                        .position(|f| f.url == st.url)
                                    {
                                        this.library.radio_favs_mut().remove(pos);
                                        this.toast(
                                            format!("已取消收藏 {}", short(&st.name, 20)),
                                            cx,
                                        );
                                    } else {
                                        this.library.radio_favs_mut().push(st.clone());
                                        this.toast(format!("已收藏 {}", short(&st.name, 20)), cx);
                                    }
                                    this.save();
                                    cx.notify();
                                })),
                        )
                        .when(tab == MINE_TAB, |d| {
                            d.child(
                                div()
                                    .id(("rd-rm", i))
                                    .relative()
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .size(px(30.))
                                    .rounded(p.r(10.))
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        format!("rdrm-{i}"),
                                        gpui::Hsla::from(p.wash()),
                                        px(999.),
                                    ))
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(12.))
                                            .text_color(p.dim)
                                            .child("✕"),
                                    )
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        let st = remove_station.clone();
                                        let before = this.library.my_stations().len();
                                        this.library.my_stations_mut().retain(|x| x.url != st.url);
                                        if this.library.my_stations().len() != before {
                                            this.library
                                                .radio_favs_mut()
                                                .retain(|x| x.url != st.url);
                                            this.save();
                                            this.toast(
                                                format!("已移除 {}", short(&st.name, 18)),
                                                cx,
                                            );
                                        }
                                        cx.notify();
                                    })),
                            )
                        }),
                );
            }
        }

        let mut more = div().flex().justify_center().mt(px(16.));
        if row_total > show_n {
            more = more.child(
                ui::pill_button(
                    self.rt.motion(),
                    p,
                    &format!("显示更多（{show_n} / {row_total}）"),
                    false,
                )
                .id("rd-more")
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.radio_show_mut() = this.ui.radio_show().saturating_add(48);
                    cx.notify();
                })),
            );
        }

        div()
            .flex()
            .flex_col()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(chips)
            .child(grid)
            .child(more)
    }
}
