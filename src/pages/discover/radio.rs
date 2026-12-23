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
        let tab = self.ui.radio_tab() as usize;
        let names = ["精选", "本地", "分类", "收藏", "我的电台"];
        // 当前 tab 对应的目录 key / URL（收藏、我的电台是本地快照，不用拉网）
        let desired: Option<(String, String)> = match tab {
            0 => Some(("top".to_string(), crate::feed::radio_top_url())),
            1 => Some(("cn".to_string(), crate::feed::radio_country_url("CN"))),
            2 => Some((
                format!("tag:{}", self.library.radio_tag()),
                crate::feed::radio_tag_url(self.library.radio_tag()),
            )),
            5 => {
                let q = self.library.radio_q().trim().to_string();
                if q.is_empty() {
                    None
                } else {
                    Some((format!("q:{q}"), crate::feed::radio_search_url(&q)))
                }
            }
            _ => None,
        };
        if let Some((key, url)) = &desired {
            // 搜索 tab 只认已经提交过的关键词（回车 / 弹层点搜索），避免边打字边发请求
            if tab != 5 || self.library.radio_key() == key {
                if self.library.radio_key() != key {
                    *self.library.radio_key_mut() = key.clone();
                }
                self.rt.feed().ensure_radio_key(key, url);
            }
        }
        // 与 FeedService 缓存保持同源；加载中缓存已被清空，不会把上一 tab 的行串进来。
        self.library.radio_rows_mut().clear();
        if let Some(rows) = self.rt.feed().radio_cached()
            && !rows.is_empty()
        {
            *self.library.radio_rows_mut() = rows;
        }
        let radio_busy = self.rt.feed().radio_loading();
        let radio_err = self.rt.feed().radio_err();
        let loaded_key = self.rt.feed().radio_key();
        // 搜索 tab 尚未提交关键词时不要显示旧的精选行
        let search_unsubmitted = tab == 5
            && desired
                .as_ref()
                .map(|(k, _)| self.library.radio_key() != k)
                .unwrap_or(true);
        let retry_target = desired.clone();
        {
            let urls: Vec<String> = self
                .library
                .radio_rows()
                .iter()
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
                    .text_size(px(12.5))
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
            .gap(px(if p.pack.poster() { 6. } else { 8. }));
        for (i, name) in names.iter().enumerate() {
            let on = i == tab;
            let poster = p.pack.poster();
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
                    .text_size(px(if poster { 12. } else { 11.5 }))
                    .text_color(self.rt.motion().hover_color(
                        format!("rdchip-{i}"),
                        if on { p.accent_ink } else { p.muted },
                        p.ink,
                    ))
                    .cursor_pointer()
                    .child(name.to_string())
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("rdchip-{i}"), format!("rdchip-{i}")),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.radio_tab_mut() = i as u8;
                        // 精选 / 本地 / 分类 都要真去 radio-browser 拉一次（按 key 缓存，切回不重拉）
                        let (key, url) = match i {
                            0 => ("top".to_string(), crate::feed::radio_top_url()),
                            1 => ("cn".to_string(), crate::feed::radio_country_url("CN")),
                            2 => (
                                format!("tag:{}", this.library.radio_tag()),
                                crate::feed::radio_tag_url(this.library.radio_tag()),
                            ),
                            _ => (String::new(), String::new()),
                        };
                        if !key.is_empty() && this.library.radio_key() != &key {
                            this.radio_load(key, url, cx);
                        }
                        cx.notify();
                    })),
            );
        }

        // 分类 tab：radio-browser 的 tag 行（点一下按该分类重拉）
        if tab == 2 {
            let tags = [
                ("pop", "流行"),
                ("news", "新闻"),
                ("music", "音乐"),
                ("talk", "谈话"),
                ("jazz", "爵士"),
                ("classical", "古典"),
                ("rock", "摇滚"),
                ("electronic", "电子"),
                ("sports", "体育"),
                ("culture", "文化"),
                ("lifestyle", "生活"),
                ("religion", "宗教"),
                ("entertainment", "娱乐"),
                ("kids", "少儿"),
                ("chinese", "华语"),
                ("hits", "热歌"),
                ("oldies", "怀旧"),
                ("dance", "舞曲"),
                ("folk", "民谣"),
                ("world", "世界音乐"),
            ];
            let mut tagrow = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .mt(px(12.))
                .flex_wrap();
            for (tag, label) in tags {
                let on = self.library.radio_tag() == tag;
                tagrow = tagrow.child(
                    div()
                        .id(format!("rd-tag-{}", tag))
                        .h(px(28.))
                        .px(px(11.))
                        .rounded(px(999.))
                        .border_1()
                        .border_color(if on { p.accent } else { p.line2 })
                        .text_size(px(11.))
                        .text_color(if on { p.accent } else { p.muted })
                        .flex()
                        .items_center()
                        .cursor_pointer()
                        .child(label)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.library.radio_tag_mut() = tag.to_string();
                            this.radio_load(
                                format!("tag:{tag}"),
                                crate::feed::radio_tag_url(tag),
                                cx,
                            );
                        })),
                );
            }
            chips = chips.child(div()).child(tagrow);
        }

        let rows: Vec<crate::feed::Station> = match tab {
            3 => self.library.radio_favs().clone(),
            4 => self.library.my_stations().clone(),
            5 if search_unsubmitted => Vec::new(),
            _ if loaded_key.is_empty() || loaded_key != *self.library.radio_key() => Vec::new(),
            _ => self.library.radio_rows().clone(),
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
            let directory_tab = tab != 3 && tab != 4;
            let net_state = directory_tab && (tab != 5 || !search_unsubmitted);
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
                    .text_size(px(12.5))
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
                    3 => "还没有收藏电台。",
                    4 => "还没有自建电台。",
                    5 if self.library.radio_q().trim().is_empty() => "",
                    5 => "没有搜到电台。",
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
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(hint)
                    });
                if directory_tab
                    && tab != 5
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
                        .text_size(px(11.5))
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
            for (i, s) in rows.iter().enumerate() {
                let label = s.name.clone();
                let tune_station = s.clone();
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
                        self.rt.art().bitmap(&s.favicon)
                    };
                    if let Some(pic) = pic {
                        base.child(
                            gpui::img(pic)
                                .object_fit(gpui::ObjectFit::Cover)
                                .size_full(),
                        )
                    } else {
                        base.font_weight(FontWeight::BOLD)
                            .text_size(px(17.))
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
                            this.tune_station_obj(&tune_station, cx);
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
                                        .text_size(px(14.))
                                        .text_color(p.ink)
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .text_ellipsis()
                                        .child(label),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.5))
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
                                        .text_size(px(13.))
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
                        ),
                );
            }
        }

        // 真壳「我的电台」是内联表单（#radioMineName / #radioMineUrl + 加进我的电台），不是浮层
        let mut add_form = div().flex().items_center().gap(px(8.)).mt(px(16.));
        if tab == 4 {
            add_form = add_form
                .child(self.input_row(p, crate::form::Field::StName, "", "", 220., cx))
                .child(self.input_row(p, crate::form::Field::StUrl, "", "", 380., cx))
                .child(
                    ui::pill_button(self.rt.motion(), p, "加进我的电台", true)
                        .id("rd-add-inline")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let name = this.ui.st_name().trim().to_string();
                            let url = this.ui.st_url().trim().to_string();
                            if name.is_empty() || url.is_empty() {
                                this.toast("台名和直播地址都要填", cx);
                                return;
                            }
                            this.library.my_stations_mut().push(crate::feed::Station {
                                name: name.clone(),
                                url,
                                ..Default::default()
                            });
                            this.ui.st_name_mut().clear();
                            this.ui.st_url_mut().clear();
                            *this.ui.field_focus_mut() = None;
                            this.save();
                            this.toast(format!("已加入 {}", short(&name, 18)), cx);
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
            .child(add_form)
            .child(grid)
    }
}
