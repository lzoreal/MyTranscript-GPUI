//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, short};
use crate::data::{clock, duration_label};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn sheet_arm_add_playlist(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let lists = self.library.playlists().clone();
        if lists.is_empty() {
            body = body.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("还没有播放列表。"),
            );
        }
        for (i, l) in lists.iter().enumerate() {
            let name = l.name.clone();
            let n = l.items.len();
            body = body.child(
                div()
                    .id(("pl-pick", i))
                    .relative()
                    .flex()
                    .items_center()
                    .justify_between()
                    .h(px(36.))
                    .px(px(10.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color(
                        format!("pl-pick-{i}"),
                        p.line2,
                        p.accent,
                    ))
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("pl-pick-{i}"), format!("pl-pick-{i}")),
                    )
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.ink)
                            .child(format!("{}（{}）", name, n)),
                    )
                    .child(icons::icon("plus", 12., p.muted))
                    .on_click(cx.listener(move |this, _, _, cx| this.pl_add(Some(i), cx))),
            );
        }
        let input = self.input_row(
            p,
            crate::form::Field::PlaylistName,
            "新列表名",
            "或新建：例如「通勤」「睡前」",
            300.,
            cx,
        );
        body = body.child(input).child(
            div().flex().justify_end().mt(px(6.)).child(
                ui::pill_button(self.rt.motion(), p, "加入", true)
                    .id("pl-go")
                    .on_click(cx.listener(|this, _, _, cx| this.pl_confirm(0, cx))),
            ),
        );
        body
    }
    pub(crate) fn sheet_arm_chapters(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let chapters = self.chapters_with_img();
        for (i, (at, name, img)) in chapters.iter().enumerate() {
            let at = *at;
            let name = name.clone();
            let img_key = img.as_ref().map(|url| {
                let key = format!("chapimg-{}", crate::art::key_of(url));
                self.rt.art().ensure_remote(&key, url);
                key
            });
            let thumb = img_key.map(|key| (key, ui::initial_of(&name).to_string()));
            body = body.child(
                div()
                    .id(("chap", i))
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(40.))
                    .px(px(6.))
                    .rounded(p.r(6.))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("chap-{i}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(6.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        *this.ui.sheet_mut() = None;
                        *this.ui.player_open_mut() = true;
                        cx.notify();
                    }))
                    .child(
                        div()
                            .w(px(42.))
                            .text_size(px(10.))
                            .text_color(p.accent)
                            .child(clock(at)),
                    )
                    .when(thumb.is_some(), |row| {
                        let (key, initial) = thumb.clone().unwrap();
                        // 远端章节图还在路上时 cover 先画渐变首字块；art 到货自动重绘
                        row.child(ui::cover(self.rt.art(), &initial, 30., &key, 4.))
                    })
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .child(name.to_string()),
                    ),
            );
        }
        body
    }
    pub(crate) fn sheet_arm_queue(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let queue = self.library.queue().clone();
        let current = self.library.current();
        for (i, ep) in queue.iter().enumerate() {
            let id = ep.id.clone();
            body = body.child(
                div()
                    .id(format!("sq-{}", id))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .h(px(44.))
                    .px(px(4.))
                    .rounded(p.r(6.))
                    .cursor_pointer()
                    .when(i == current, |el| el.bg(p.wash()))
                    .child(self.rt.motion().hover_wash(
                        format!("sq-row-{id}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(6.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        // 换的是队列里的另一集：必须重新起播（play_current），
                        // 只 set_playing(true) 会 resume 上一集还在内存里的音频
                        *this.library.current_mut() = i;
                        *this.library.elapsed_mut() = 0.;
                        *this.library.playing_mut() = true;
                        this.play_current();
                        *this.ui.sheet_mut() = None;
                        cx.notify();
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        28.,
                        &ep.slug,
                        3.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(11.5))
                                    .font_family(p.font())
                                    .child(short(&ep.title, 38)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.))
                                    .text_color(p.muted)
                                    .child(ep.show.clone()),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(if i == current { p.accent } else { p.muted })
                            .child(if i == current { "正在播" } else { "待播" }),
                    ),
            );
        }
        body
    }
    pub(crate) fn sheet_arm_speed(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let row = div().flex().items_center().gap(px(8.)).flex_wrap();
        let mut row = row;
        for s in crate::app::SPEED_RATES {
            let on = (self.prefs.speed() - s).abs() < 0.01;
            row = row.child(
                ui::chip(self.rt.motion(), p, &crate::app::speed_label(s), on)
                    .id(("ss", (s * 100.) as usize))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.speed_mut() = s;
                        *this.ui.sheet_mut() = None;
                        this.save();
                        this.toast(format!("倍速 {}", crate::app::speed_label(s)), cx);
                    })),
            );
        }
        body = body.child(row);
        body
    }
    pub(crate) fn sheet_arm_downloads(
        &mut self,
        mut body: Div,
        p: &Palette,
        _cx: &mut Context<Self>,
    ) -> Div {
        let eps = self
            .library
            .episodes_mut()
            .iter()
            .take(3)
            .cloned()
            .collect::<Vec<_>>();
        for ep in eps.iter() {
            let done = self.library.downloaded().contains(&ep.id);
            body = body.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .h(px(44.))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        28.,
                        &ep.slug,
                        3.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(11.5))
                                    .font_family(p.font())
                                    .child(short(&ep.title, 34)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.))
                                    .text_color(p.muted)
                                    .child(duration_label(ep.seconds)),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(if done { p.accent } else { p.muted })
                            .child(if done { "已下载" } else { "排队中" }),
                    ),
            );
        }
        body
    }
    pub(crate) fn sheet_arm_add_rss(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        // 真输入框：手输 feed 地址 → 后台拉 XML → 解析成订阅（带封面与最近单集）
        let waiting = self.rt.feed_waiting().clone();
        let input = self.input_row(p, crate::form::Field::FeedUrl, "RSS 地址", "", 500., cx);
        let action = div()
            .flex()
            .items_center()
            .when(waiting.is_some(), |d| d.justify_between())
            .when(waiting.is_none(), |d| d.justify_end())
            .when(waiting.is_some(), |d| {
                d.child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.status())
                        .child(match waiting {
                            Some(u) => format!("正在读取 {}", short(&u, 46)),
                            None => String::new(),
                        }),
                )
            })
            .child(
                ui::pill_button(self.rt.motion(), p, "订阅", true)
                    .id("feed-go")
                    .on_click(cx.listener(|this, _, _, cx| {
                        let url = this.ui.feed_url().trim().to_string();
                        this.subscribe_feed(url, cx);
                    })),
            );
        body = body.child(input).child(div().mt(px(4.)).child(action));
        body
    }
    pub(crate) fn sheet_arm_radio_q(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let input = self.input_row(p, crate::form::Field::RadioQ, "关键词", "", 500., cx);
        let go = ui::pill_button(self.rt.motion(), p, "搜索", true)
            .id("rq-go")
            .on_click(cx.listener(|this, _, _, cx| {
                let q = this.library.radio_q().trim().to_string();
                if q.is_empty() {
                    this.toast("先输入要搜的台名或关键词", cx);
                    return;
                }
                let url = crate::feed::radio_search_url(&q);
                this.radio_load(format!("q:{q}"), url, cx);
                *this.ui.radio_tab_mut() = crate::feed::RADIO_TAB_SEARCH;
                *this.ui.radio_show_mut() = 48;
                *this.ui.sheet_mut() = None;
                cx.notify();
            }));
        body = body.child(input).child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .mt(px(6.))
                .child(go),
        );
        body
    }
    pub(crate) fn sheet_arm_add_station(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let name_input = self.input_row(p, crate::form::Field::StName, "台名", "", 500., cx);
        let url_input = self.input_row(
            p,
            crate::form::Field::StUrl,
            "https://… 直播流地址",
            "",
            500.,
            cx,
        );
        let save = ui::pill_button(self.rt.motion(), p, "添加", true)
            .id("st-save")
            .on_click(cx.listener(|this, _, _, cx| {
                let name = this.ui.st_name().trim().to_string();
                let url = this.ui.st_url().trim().to_string();
                if name.is_empty() {
                    this.toast("先填台名", cx);
                    return;
                }
                if !(url.starts_with("http://") || url.starts_with("https://")) {
                    this.toast("流地址要以 http(s):// 开头", cx);
                    return;
                }
                if this.library.my_stations().iter().any(|s| s.url == url) {
                    this.toast("这个流地址已经在「我的电台」里", cx);
                    return;
                }
                this.library.my_stations_mut().push(crate::feed::Station {
                    name: name.clone(),
                    url: url.clone(),
                    ..Default::default()
                });
                this.ui.st_name_mut().clear();
                this.ui.st_url_mut().clear();
                *this.ui.field_focus_mut() = None;
                this.save();
                *this.ui.sheet_mut() = None;
                *this.ui.radio_tab_mut() = crate::feed::RADIO_TAB_MINE;
                *this.ui.radio_show_mut() = 48;
                this.toast(format!("已添加 {name}"), cx);
                cx.notify();
            }));
        body = body
            .child(name_input)
            .child(url_input)
            .child(div().mt(px(6.)).flex().justify_end().child(save));
        body
    }
    pub(crate) fn sheet_arm_station_detail(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let url = self.ui.radio_detail().url.clone();
        let Some(st) = self.find_station("", &url) else {
            return body.child(
                div()
                    .py(px(18.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("找不到这个电台"),
            );
        };
        let detail = self.ui.radio_detail().clone();
        let is_on = self.library.live()
            && (self.library.live_url() == &st.url
                || (!st.id.is_empty() && self.library.radio_live().station_id == st.id));
        let playing = is_on && self.library.playing();
        let fav_on = self.library.radio_favs().iter().any(|f| f.url == st.url);
        let is_custom = self.library.my_stations().iter().any(|f| f.url == st.url);
        let now = if is_on {
            self.library.radio_live().now.clone()
        } else {
            None
        };
        let logo = {
            let base = div()
                .size(px(72.))
                .flex_shrink_0()
                .rounded(p.r(18.))
                .overflow_hidden()
                .flex()
                .items_center()
                .justify_center()
                .bg(p.accent.opacity(0.16));
            let pic = if st.favicon.is_empty() {
                None
            } else {
                self.rt.art().bitmap(&st.favicon)
            };
            if let Some(pic) = pic {
                base.child(
                    gpui::img(pic)
                        .object_fit(gpui::ObjectFit::Cover)
                        .size_full(),
                )
            } else {
                base.font_weight(gpui::FontWeight::BOLD)
                    .text_size(px(26.))
                    .text_color(p.accent)
                    .child(ui::initial_of(&st.name).to_string())
            }
        };
        let mut meta_parts: Vec<String> = Vec::new();
        let place = [st.country.trim(), st.city.trim()]
            .into_iter()
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" · ");
        if !place.is_empty() {
            meta_parts.push(place);
        }
        if st.bitrate > 0 {
            meta_parts.push(format!("{} kbps", st.bitrate));
        }
        let mut info = div()
            .flex_1()
            .min_w(px(0.))
            .flex()
            .flex_col()
            .gap(px(5.))
            .child(
                div()
                    .text_size(px(19.))
                    .text_color(p.ink)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(st.name.clone()),
            );
        if !meta_parts.is_empty() {
            info = info.child(
                div()
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child(meta_parts.join(" · ")),
            );
        }
        if !st.tags.trim().is_empty() {
            info = info.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(st.tags.clone()),
            );
        }
        body = body.child(
            div()
                .flex()
                .items_center()
                .gap(px(14.))
                .child(logo)
                .child(info),
        );

        let tune_st = st.clone();
        let listen_label = if playing { "暂停" } else { "收听" };
        let listen = ui::pill_button(self.rt.motion(), p, listen_label, true)
            .id("sd-listen")
            .on_click(cx.listener(move |this, _, _, cx| {
                if is_on {
                    this.toggle_play();
                } else {
                    this.tune_station_obj(&tune_st, cx);
                    *this.ui.sheet_mut() = None;
                }
                cx.notify();
            }));
        let fav_st = st.clone();
        let fav_btn = ui::pill_button(
            self.rt.motion(),
            p,
            if fav_on { "已收藏" } else { "收藏" },
            false,
        )
        .id("sd-fav")
        .on_click(cx.listener(move |this, _, _, cx| {
            if let Some(pos) = this
                .library
                .radio_favs()
                .iter()
                .position(|f| f.url == fav_st.url)
            {
                this.library.radio_favs_mut().remove(pos);
                this.toast(format!("已取消收藏 {}", short(&fav_st.name, 20)), cx);
            } else {
                this.library.radio_favs_mut().push(fav_st.clone());
                this.toast(format!("已收藏 {}", short(&fav_st.name, 20)), cx);
            }
            this.save();
            cx.notify();
        }));
        let mut actions = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .mt(px(4.))
            .child(listen);
        actions = actions.child(fav_btn);
        if is_custom {
            let rm_st = st.clone();
            actions = actions.child(
                ui::pill_button(self.rt.motion(), p, "移除", false)
                    .id("sd-rm")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let st = rm_st.clone();
                        this.library.my_stations_mut().retain(|x| x.url != st.url);
                        this.library.radio_favs_mut().retain(|x| x.url != st.url);
                        this.save();
                        *this.ui.sheet_mut() = None;
                        *this.ui.radio_tab_mut() = crate::feed::RADIO_TAB_MINE;
                        this.toast(format!("已移除 {}", short(&st.name, 18)), cx);
                        cx.notify();
                    })),
            );
        }
        body = body.child(actions);

        if let Some(np) = now {
            let cover = {
                let base = div()
                    .size(px(40.))
                    .flex_shrink_0()
                    .rounded(px(10.))
                    .overflow_hidden()
                    .flex()
                    .items_center()
                    .justify_center()
                    .bg(p.accent.opacity(0.14));
                if let Some(pic) = self.rt.art().bitmap(&np.cover_url) {
                    base.child(
                        gpui::img(pic)
                            .object_fit(gpui::ObjectFit::Cover)
                            .size_full(),
                    )
                } else {
                    base.child(icons::icon("radio", 16., p.accent))
                }
            };
            let mut lines = div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .gap(px(2.))
                .child(
                    div()
                        .text_size(px(10.))
                        .text_color(p.accent)
                        .child("正在播放"),
                )
                .child(
                    div()
                        .text_size(px(13.))
                        .text_color(p.ink)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(if np.title.trim().is_empty() {
                            "—".to_string()
                        } else {
                            np.title.clone()
                        }),
                );
            let sec = np.secondary();
            if !sec.is_empty() {
                lines = lines.child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(sec),
                );
            }
            body = body.child(
                div()
                    .mt(px(8.))
                    .p(px(10.))
                    .rounded(p.r(10.))
                    .border_1()
                    .border_color(p.surface_line())
                    .bg(p.surface())
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(cover)
                    .child(lines),
            );
        }

        // 今天节目单：加载 / 未提供 / 失败重试 / 列表（当前节目高亮 + 剩余分钟）。
        let mut sched_box = div().flex().flex_col().gap(px(6.)).mt(px(10.));
        let title_row = div().flex().items_center().justify_between().child(
            div()
                .text_size(px(12.5))
                .text_color(p.ink)
                .child("今天节目单"),
        );
        if detail.supported {
            if detail.loading {
                sched_box = sched_box.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child(icons::icon("radio", 12., p.dim))
                        .child("正在加载节目单…"),
                );
            } else if !detail.error.is_empty() {
                sched_box = sched_box.child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .p(px(10.))
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(p.surface_line())
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(detail.error.clone())
                        .child(
                            ui::pill_button(self.rt.motion(), p, "重试", false)
                                .id("sd-retry")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.retry_station_detail_schedule(cx);
                                })),
                        ),
                );
            } else if let Some(sched) = &detail.schedule {
                let zone = if sched.zone_id.trim().is_empty() {
                    "本地时间".to_string()
                } else {
                    sched.zone_id.clone()
                };
                let now_min = crate::feed::minutes_now_in(&sched.zone_id, crate::feed::now_ms());
                let current_idx = sched
                    .programs
                    .iter()
                    .position(|pg| pg.start_min <= now_min && now_min < pg.end_min);
                let remaining = current_idx
                    .and_then(|i| sched.programs.get(i))
                    .map(|pg| (pg.end_min - now_min).max(0));
                let head = div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.ink)
                            .child("今天节目单"),
                    )
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(format!("{zone} · {}", sched.day)),
                    );
                let mut list = div().flex().flex_col().gap(px(2.));
                if sched.programs.is_empty() {
                    list = list.child(
                        div()
                            .py(px(10.))
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("今天暂无节目单"),
                    );
                }
                for (i, pg) in sched.programs.iter().enumerate() {
                    let is_cur = Some(i) == current_idx;
                    let past = pg.end_min <= now_min;
                    let mut row = div()
                        .id(("sd-pg", i))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .min_h(px(30.))
                        .px(px(8.))
                        .py(px(4.))
                        .rounded(p.r(6.))
                        .when(is_cur, |d| {
                            d.border_1()
                                .border_color(p.accent.opacity(0.65))
                                .bg(p.accent.opacity(0.08))
                        })
                        .child(
                            div()
                                .w(px(42.))
                                .flex_shrink_0()
                                .text_size(px(10.5))
                                .text_color(if is_cur { p.accent } else { p.muted })
                                .child(format!(
                                    "{:02}:{:02}",
                                    (pg.start_min / 60).rem_euclid(24),
                                    pg.start_min.rem_euclid(60)
                                )),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .gap(px(1.))
                                .child(
                                    div()
                                        .text_size(px(12.))
                                        .text_color(if is_cur {
                                            p.ink
                                        } else if past {
                                            p.dim
                                        } else {
                                            p.ink
                                        })
                                        .whitespace_nowrap()
                                        .overflow_hidden()
                                        .text_ellipsis()
                                        .child(if pg.title.trim().is_empty() {
                                            "—".to_string()
                                        } else {
                                            pg.title.clone()
                                        }),
                                ),
                        );
                    if !pg.presenter.trim().is_empty() {
                        row = row.child(
                            div()
                                .max_w(px(120.))
                                .text_size(px(10.5))
                                .text_color(p.muted)
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .text_ellipsis()
                                .child(pg.presenter.clone()),
                        );
                    }
                    if is_cur {
                        row = row.child(
                            div()
                                .flex_shrink_0()
                                .text_size(px(10.5))
                                .text_color(p.accent)
                                .child(match remaining {
                                    Some(m) => format!("剩余 {m} 分钟"),
                                    None => "直播中".to_string(),
                                }),
                        );
                    }
                    list = list.child(row);
                }
                sched_box = sched_box.child(head).child(
                    div()
                        .id("sd-sched-list")
                        .max_h(px(300.))
                        .overflow_y_scroll()
                        .child(list),
                );
            } else {
                sched_box = sched_box.child(title_row);
            }
        } else {
            sched_box = sched_box.child(title_row).child(
                div()
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("该电台未提供节目单"),
            );
        }
        body.child(sched_box)
    }

    /// 发现页「播客详情」：节目资料 + 上榜记录 + 最近单集；未订阅时只读预览。
    pub(crate) fn sheet_arm_podcast_detail(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let Some(pv) = self.ui.podcast_detail().cloned() else {
            return body.child(
                div()
                    .py(px(18.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("找不到这个节目"),
            );
        };
        let has_feed = pv.feed.starts_with("http");
        let subscribed_slug = if has_feed {
            self.library
                .custom()
                .iter()
                .find(|c| !c.feed.is_empty() && c.feed == pv.feed)
                .map(|c| c.slug())
        } else {
            None
        };
        let pending = has_feed
            && (self.rt.pending_feeds().iter().any(|u| u == &pv.feed)
                || self.rt.feed_waiting().as_deref() == Some(pv.feed.as_str()));

        let mut meta_parts: Vec<String> = Vec::new();
        if !pv.author.trim().is_empty() {
            meta_parts.push(pv.author.clone());
        }
        if !pv.genre.trim().is_empty() {
            meta_parts.push(pv.genre.clone());
        }
        if pv.episode_count > 0 {
            meta_parts.push(format!("{} 集", pv.episode_count));
        }

        let mut info = div()
            .flex_1()
            .min_w(px(0.))
            .flex()
            .flex_col()
            .gap(px(5.))
            .child(
                div()
                    .text_size(px(19.))
                    .font_weight(gpui::FontWeight::SEMIBOLD)
                    .text_color(p.ink)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(pv.name.clone()),
            );
        if !meta_parts.is_empty() {
            info = info.child(
                div()
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(meta_parts.join(" · ")),
            );
        }
        if !pv.ranks.is_empty() {
            info = info.child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.dim)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(pv.ranks.join(" · ")),
            );
        }

        let mut actions = div().flex().items_center().gap(px(8.)).mt(px(4.));
        if let Some(slug) = subscribed_slug {
            actions = actions.child(
                ui::pill_button(self.rt.motion(), p, "查看节目", true)
                    .id("pd-open")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.sheet_mut() = None;
                        this.open_show(&slug, cx);
                    })),
            );
        } else if pending {
            actions = actions.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("正在读取 feed…"),
            );
        } else if has_feed {
            let feed = pv.feed.clone();
            actions = actions.child(
                ui::pill_button(self.rt.motion(), p, "订阅", true)
                    .id("pd-sub")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.subscribe_feed(feed.clone(), cx);
                        cx.notify();
                    })),
            );
        } else {
            actions = actions.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("暂无订阅源"),
            );
        }
        info = info.child(actions);
        body = body.child(
            div()
                .flex()
                .items_start()
                .gap(px(14.))
                .child(ui::cover(
                    self.rt.art(),
                    ui::initial_of(&pv.name),
                    84.,
                    &pv.art_key,
                    8.,
                ))
                .child(info),
        );

        let mut eps_box = div()
            .flex()
            .flex_col()
            .mt(px(4.))
            .pt(px(10.))
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .text_size(px(11.5))
                    .font_weight(gpui::FontWeight::SEMIBOLD)
                    .text_color(p.soft)
                    .child("最近单集"),
            );
        match &pv.status {
            crate::state::ui::PodcastPreviewStatus::Loading => {
                eps_box = eps_box.child(
                    div()
                        .py(px(12.))
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child("正在读取单集…"),
                );
            }
            crate::state::ui::PodcastPreviewStatus::Failed(msg) => {
                eps_box = eps_box.child(
                    div()
                        .py(px(12.))
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child(if has_feed {
                            format!("读取 RSS 失败：{}", short(msg, 72))
                        } else {
                            "暂无公开 RSS，无法读取单集。".to_string()
                        }),
                );
            }
            crate::state::ui::PodcastPreviewStatus::Ready(eps) => {
                if eps.is_empty() {
                    eps_box = eps_box.child(
                        div()
                            .py(px(12.))
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("这档节目暂无单集"),
                    );
                } else {
                    let mut list = div().flex().flex_col().mt(px(4.));
                    for (i, ep) in eps.iter().enumerate() {
                        let mut tail = Vec::new();
                        if !ep.date.trim().is_empty() {
                            tail.push(ep.date.clone());
                        }
                        if ep.seconds > 0 {
                            tail.push(duration_label(ep.seconds));
                        }
                        let mut row = div()
                            .flex()
                            .flex_col()
                            .gap(px(2.))
                            .py(px(7.))
                            .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .text_ellipsis()
                                    .child(ep.title.clone()),
                            );
                        if !tail.is_empty() {
                            row = row.child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(tail.join(" · ")),
                            );
                        }
                        list = list.child(row);
                    }
                    eps_box = eps_box.child(
                        div()
                            .id("pd-eps")
                            .max_h(px(300.))
                            .overflow_y_scroll()
                            .child(list),
                    );
                }
            }
        }
        body.child(eps_box)
    }

    pub(crate) fn sheet_arm_note_show(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let mut rows = div().flex().flex_col().gap(px(2.));
        rows = rows.child(
            div()
                .id("ns-none")
                .relative()
                .h(px(32.))
                .px(px(8.))
                .rounded(p.r(6.))
                .flex()
                .items_center()
                .cursor_pointer()
                .child(
                    self.rt
                        .motion()
                        .hover_wash("ns-none", gpui::Hsla::from(p.wash()), p.r(6.)),
                )
                .text_size(px(12.))
                .text_color(p.muted)
                .child("不关联节目")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.ui.note_show_mut().clear();
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                })),
        );
        let subs: Vec<String> = self
            .library
            .catalog()
            .shows
            .iter()
            .filter(|s| self.library.subscribed().contains(&s.slug))
            .map(|s| s.name.clone())
            .collect();
        for name in subs {
            let n = name.clone();
            rows = rows.child(
                div()
                    .id(format!("ns-{name}"))
                    .relative()
                    .h(px(32.))
                    .px(px(8.))
                    .rounded(p.r(6.))
                    .flex()
                    .items_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("ns-row-{name}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(6.),
                    ))
                    .text_size(px(12.))
                    .text_color(p.ink)
                    .child(name)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.note_show_mut() = n.clone();
                        *this.ui.sheet_mut() = None;
                        cx.notify();
                    })),
            );
        }
        body = body.child(
            div()
                .id("ns-list")
                .max_h(px(360.))
                .overflow_y_scroll()
                .child(rows),
        );
        body
    }
}
