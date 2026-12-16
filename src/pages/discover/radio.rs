//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub fn radio_load(&mut self, key: String, url: String, cx: &mut gpui::Context<Self>) {
        let rows = crate::feed::fetch_radio_url(&url);
        let n = rows.len();
        // 台标：交给 art 的幂等远端抓取（失败保留首字色块）。
        let art = self.rt.art().clone();
        for st in &rows {
            if !st.favicon.is_empty() {
                art.ensure_remote(&st.favicon, &st.favicon);
            }
        }
        *self.library.radio_key_mut() = key;
        *self.library.radio_rows_mut() = rows;
        cx.notify();
        if n == 0 {
            self.toast("目录没有响应，稍后再试（radio-browser 需要网络）", cx);
        }
    }

    pub(in crate::pages) fn radio_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.rt.feed().ensure_radio();
        let tab = self.ui.radio_tab() as usize;
        let names = ["精选", "本地", "分类", "收藏", "我的电台"];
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
        if self.library.radio_rows().is_empty()
            && let Some(rows) = self.rt.feed().radio_cached()
            && !rows.is_empty()
        {
            *self.library.radio_rows_mut() = rows;
            *self.library.radio_key_mut() = "top".into();
        }

        let search = div()
            .id("rd-search")
            .flex()
            .items_center()
            .w(px(320.))
            .h(px(44.))
            .px(px(14.))
            .rounded_full()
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

        let head = ui::page_head(
            p,
            "LIVE RADIO",
            "电台",
            "全球直播电台，点一下就开始；播放走底栏，迷你窗和媒体键一起跟。",
            search,
        );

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
                        d.bg(if on {
                            p.ink.opacity(0.10)
                        } else {
                            p.ink.opacity(0.04)
                        })
                    })
                    .when(!poster && on, |d| d.bg(p.accent.opacity(0.1)))
                    .text_size(px(if poster { 12. } else { 11.5 }))
                    .text_color(self.rt.motion().hover_color(
                        format!("rdchip-{i}"),
                        if on { p.bright } else { p.muted },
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
                ("jazz", "爵士"),
                ("classical", "古典"),
                ("rock", "摇滚"),
                ("electronic", "电子"),
                ("talk", "谈话"),
                ("sports", "体育"),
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
            let hint = match tab {
                3 => "还没有收藏电台：在卡片右侧点 ☆，收藏会跟着账号存在本机。",
                4 => "还没有自建电台：在上面填台名和 mp3/aac 直播地址，点「加进我的电台」。",
                5 => "这个关键词没有搜到电台，换个台名或城市再试。",
                _ => "",
            };
            if !hint.is_empty() {
                grid = grid.child(
                    div()
                        .flex()
                        .flex_col()
                        .items_start()
                        .gap(px(12.))
                        .p(px(24.))
                        .w_full()
                        .border_1()
                        .border_color(p.line2)
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(hint),
                );
            }
            // 骨架：只有目录 tab（精选/本地/分类/搜索）的加载态才画 8 个空卡
            for i in 0..(if tab == 3 || tab == 4 { 0 } else { 8 }) {
                grid = grid.child(
                    div()
                        .id(("rd-skel", i as usize))
                        .w(px(card_w))
                        .h(px(66.))
                        .rounded(p.r(14.))
                        .border_1()
                        .border_color(p.line)
                        .bg(p.panel),
                );
            }
        } else {
            for (i, s) in rows.iter().enumerate() {
                let label = s.name.clone();
                let url = s.url.clone();
                let name = s.name.clone();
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
                        .border_color(self.rt.motion().hover_color(
                            format!("rdcard-{i}"),
                            p.line,
                            p.accent,
                        ))
                        .bg(p.panel)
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
                            this.tune_any(&name, &url, cx);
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
            .px(px(if p.pack.poster() { 0. } else { 26. }))
            .pt(px(if p.pack.poster() { 0. } else { 26. }))
            .pb(px(46.))
            .child(head)
            .child(chips)
            .child(add_form)
            .child(grid)
    }
}
