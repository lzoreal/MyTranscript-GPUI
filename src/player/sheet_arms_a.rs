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
                    .child("还没有列表：下面填个名字就是第一个。"),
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
        for s in [0.8f32, 1.0, 1.25, 1.5, 2.0] {
            let on = (self.prefs.speed() - s).abs() < 0.01;
            row = row.child(
                ui::chip(
                    self.rt.motion(),
                    p,
                    &format!("{:.2}×", s).replace("1.00×", "1.0×"),
                    on,
                )
                .id(("ss", (s * 100.) as usize))
                .on_click(cx.listener(move |this, _, _, cx| {
                    *this.prefs.speed_mut() = s;
                    *this.ui.sheet_mut() = None;
                    this.save();
                    this.toast(format!("倍速 {:.2}×", s), cx);
                })),
            );
        }
        body = body.child(row).child(
            div()
                .mt(px(8.))
                .text_size(px(10.))
                .text_color(p.muted)
                .child("倍速同时作用在进度推进与剩余时间上。"),
        );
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
        let input = self.input_row(
            p,
            crate::form::Field::FeedUrl,
            "RSS 地址",
            "粘贴 feed 的 xml 地址，订阅会真的去拉一次",
            500.,
            cx,
        );
        let action = div()
            .flex()
            .items_center()
            .justify_between()
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(if waiting.is_some() {
                        p.status()
                    } else {
                        p.muted
                    })
                    .child(match waiting {
                        Some(u) => format!("正在读取 {}", short(&u, 46)),
                        None => "支持 RSS 2.0 / Atom；opml 请在播客库整包导入。".to_string(),
                    }),
            )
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
        let input = self.input_row(
            p,
            crate::form::Field::RadioQ,
            "关键词",
            "台名、城市或风格，例如 BBC、jazz",
            500.,
            cx,
        );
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
                *this.ui.radio_tab_mut() = 5;
                *this.ui.sheet_mut() = None;
                cx.notify();
            }));
        body = body.child(input).child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .mt(px(6.))
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child("检索的是 radio-browser 的公开目录，不需要 key。"),
                )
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
        let input = self.input_row(
            p,
            crate::form::Field::StUrl,
            "流地址",
            "https 直播流（mp3 / aac / ogg），保存后出现在「我的电台」",
            500.,
            cx,
        );
        let save = ui::pill_button(self.rt.motion(), p, "保存", true)
            .id("st-save")
            .on_click(cx.listener(|this, _, _, cx| {
                let url = this.ui.st_url().trim().to_string();
                if !url.starts_with("http") {
                    this.toast("流地址要以 http(s):// 开头", cx);
                    return;
                }
                let name = url
                    .split("://")
                    .nth(1)
                    .unwrap_or(&url)
                    .split('/')
                    .next()
                    .unwrap_or("自建电台")
                    .to_string();
                this.library.my_stations_mut().push(crate::feed::Station {
                    name: name.clone(),
                    url: url.clone(),
                    ..Default::default()
                });
                this.ui.st_url_mut().clear();
                this.save();
                *this.ui.sheet_mut() = None;
                *this.ui.radio_tab_mut() = 4;
                this.toast(format!("已添加 {name}"), cx);
                cx.notify();
            }));
        body = body
            .child(input)
            .child(div().mt(px(6.)).flex().justify_end().child(save));
        body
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
