//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use crate::feed;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, Window, div, px};
impl AppState {
    /// 电台直播时的播放器：台标 / 在播歌曲封面、在播元数据、节目单、歌词与线路切换。
    pub(crate) fn live_overlay(
        &mut self,
        p: &Palette,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let name = if self.library.live_name().is_empty() {
            "电台".to_string()
        } else {
            self.library.live_name().clone()
        };
        let station = self.active_station();
        let live = self.library.radio_live().clone();
        let now = self.radio_now();
        let route_total = self.rt.audio().route_total() as usize;
        let route_index = self.rt.audio().route_index() as usize;
        let playing = self.library.playing();
        let initial = name
            .chars()
            .next()
            .map(|c| c.to_string())
            .unwrap_or_default();

        // 封面优先级：在播歌曲封面 → 台标 favicon → 渐变首字母
        let mut cover_url = now
            .as_ref()
            .map(|n| n.cover_url.clone())
            .unwrap_or_default();
        if cover_url.is_empty()
            && let Some(st) = &station
        {
            cover_url = st.favicon.clone();
        }
        let pic = if cover_url.is_empty() {
            None
        } else {
            self.rt.art().ensure_remote(&cover_url, &cover_url);
            self.rt.art().bitmap(&cover_url)
        };
        let cover = if let Some(img) = pic {
            div()
                .size(px(200.))
                .flex_shrink_0()
                .rounded(px(78.))
                .overflow_hidden()
                .child(
                    gpui::img(img)
                        .object_fit(gpui::ObjectFit::Cover)
                        .size_full(),
                )
        } else {
            ui::cover(self.rt.art(), &initial, 200., &name, 78.)
        };

        // 文案：直播有在播歌曲时主标题给歌名、副标题给台·艺人
        let song_title = now.as_ref().map(|n| n.title.clone()).unwrap_or_default();
        let song_artist = now.as_ref().map(|n| n.artist.clone()).unwrap_or_default();
        let (heading, subtitle) = if !song_title.trim().is_empty() {
            (
                song_title.clone(),
                if song_artist.trim().is_empty() {
                    name.clone()
                } else {
                    format!("{name} · {song_artist}")
                },
            )
        } else {
            let meta = station
                .as_ref()
                .map(|s| {
                    let mut parts = Vec::new();
                    if !s.country.is_empty() {
                        parts.push(s.country.clone());
                    }
                    if !s.city.is_empty() {
                        parts.push(s.city.clone());
                    }
                    if parts.is_empty() {
                        s.tags
                            .split(',')
                            .filter(|t| !t.trim().is_empty())
                            .take(2)
                            .map(|t| t.trim().to_string())
                            .collect::<Vec<_>>()
                            .join(" · ")
                    } else {
                        parts.join(" · ")
                    }
                })
                .unwrap_or_default();
            (name.clone(), meta)
        };

        let chip = |text: &str, color: gpui::Rgba, bg: gpui::Rgba| {
            div()
                .flex()
                .items_center()
                .gap(px(6.))
                .px(px(10.))
                .py(px(5.))
                .rounded_full()
                .bg(bg)
                .child(div().size(px(6.)).rounded_full().bg(color))
                .child(
                    div()
                        .text_size(crate::ui::fs(9.5))
                        .text_color(color)
                        .child(ui::tracked(text)),
                )
        };
        let top = div()
            .flex()
            .w_full()
            .items_center()
            .justify_between()
            .h(px(64.))
            .px(px(28.))
            .border_b_1()
            .border_color(p.hair())
            .child(
                div()
                    .id("live-back")
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .text_size(crate::ui::fs(11.5))
                    .text_color(self.rt.motion().hover_color("live-back", p.muted, p.ink))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_probe("live-back", "live-back"))
                    .child(icons::icon(
                        "chevron_left",
                        13.,
                        gpui::Rgba::from(self.rt.motion().hover_color("live-back", p.muted, p.ink)),
                    ))
                    .child("电台")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.collapse_live(cx);
                    })),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(7.))
                    .child(icons::icon("waves", 12., p.status()))
                    .child(
                        div()
                            .text_size(crate::ui::fs(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked("NOW PLAYING")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .child(chip("LIVE", p.status(), p.status().opacity(0.14)))
                    .child(self.win_ctl_app(
                        p,
                        ("lv-win-mini", "lv-win-min", "lv-win-max", "lv-win-close"),
                        false,
                        window,
                        cx,
                    )),
            );

        // 电平条跟着播放状态动：每 250ms 重绘一次，相位来自已播秒数
        let phase = (self.library.elapsed() * 4.) as usize;
        let mut eq = div().flex().items_end().gap(px(3.)).h(px(34.));
        for b in 0..28 {
            let h = 6. + ((b * 37 + phase * 11) % 26) as f32;
            eq = eq.child(
                div()
                    .w(px(3.))
                    .h(px(h))
                    .rounded_full()
                    .bg(if b % 4 == 0 { p.accent } else { p.line })
                    .opacity(if playing { 1. } else { 0.4 }),
            );
        }

        let mut controls = div()
            .flex()
            .items_center()
            .gap(px(14.))
            .child(
                div()
                    .id("live-play")
                    .relative()
                    .size(px(62.))
                    .rounded_full()
                    .bg(p.ink)
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        "live-play",
                        gpui::Hsla::from(p.accent),
                        px(999.),
                    ))
                    .child(icons::icon(
                        if playing { "pause" } else { "play" },
                        24.,
                        p.bg,
                    ))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.toggle_play();
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "收起播放器", false)
                    .id("live-close")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.collapse_live(cx);
                    })),
            );
        if route_total > 1 {
            controls = controls.child(
                ui::pill_button(
                    self.rt.motion(),
                    p,
                    &format!(
                        "切换线路 {}/{}",
                        route_index.min(route_total - 1) + 1,
                        route_total
                    ),
                    false,
                )
                .id("live-route")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.switch_radio_route(cx);
                })),
            );
        }
        controls = controls.child(self.volume_inline(p, cx, "live-vol", 96., true));

        // 歌词窗：同步歌词按播放位置高亮当前行；支持换一版与手动搜索歌词
        let has_song = now.as_ref().is_some_and(|n| !n.title.trim().is_empty());
        let mut lyrics_panel: Option<Div> = None;
        if has_song || !live.lyrics.is_empty() {
            let mut col = div()
                .flex()
                .flex_col()
                .gap(px(7.))
                .w(px(420.))
                .p(px(16.))
                .rounded(p.r(3.))
                .bg(p.surface())
                .border_1()
                .border_color(p.hair());
            let picked_title = live
                .lyrics_versions
                .get(live.lyrics_version)
                .map(|v| v.title())
                .unwrap_or_else(|| "未匹配到歌词".to_string());
            let mut head = div().flex().items_center().gap(px(8.)).child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .gap(px(2.))
                    .child(
                        div()
                            .truncate()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(picked_title),
                    )
                    .when(live.lyrics_versions.len() > 1, |d| {
                        d.child(
                            div()
                                .text_size(crate::ui::fs(10.))
                                .text_color(p.muted)
                                .child(format!(
                                    "版本 {} / {}",
                                    live.lyrics_version.min(live.lyrics_versions.len() - 1) + 1,
                                    live.lyrics_versions.len()
                                )),
                        )
                    }),
            );
            if live.lyrics_versions.len() > 1 {
                head = head.child(
                    ui::pill_button(self.rt.motion(), p, "换一版", false)
                        .id("live-lyrics-next")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.next_radio_lyrics_version(cx);
                        })),
                );
            }
            head = head.child(
                ui::pill_button(self.rt.motion(), p, "搜歌词", false)
                    .id("live-lyrics-search")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.toggle_radio_lyrics_search(cx);
                    })),
            );
            col = col.child(head);
            if live.lyrics_search_open {
                let input = self.input_box_only(
                    p,
                    crate::form::Field::LyricQ,
                    "搜歌名、艺人或歌词…",
                    286.,
                    cx,
                );
                let go = ui::pill_button(self.rt.motion(), p, "搜索", true)
                    .id("live-lyrics-go")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.search_radio_lyrics(cx);
                    }));
                col = col.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(input)
                        .child(go),
                );
            }
            if live.lyrics_searching {
                col = col.child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child("正在搜索歌词…"),
                );
            } else if live.lyrics_search_miss {
                col = col.child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child("没有找到匹配的歌词，换个关键词试试"),
                );
            }
            if live.lyrics.is_empty() && !live.lyrics_loading && !live.lyrics_searching {
                col = col.child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child(if live.lyrics_search_miss {
                            "可换个关键词再搜"
                        } else {
                            "暂无歌词"
                        }),
                );
            }
            if !live.lyrics.is_empty() {
                let pos_ms = (self.library.elapsed() * 1000.0) as i64 + live.lyrics_offset_ms;
                let active = if live.lyrics_synced {
                    feed::active_lyric_index(&live.lyrics, pos_ms)
                } else {
                    None
                };
                let start = active.unwrap_or(0).saturating_sub(2);
                for (i, line) in live.lyrics.iter().enumerate().skip(start).take(5) {
                    let is_cur = active == Some(i);
                    col = col.child(
                        div()
                            .text_size(crate::ui::fs(if is_cur { 15. } else { 12.5 }))
                            .text_color(if is_cur { p.ink } else { p.muted })
                            .child(line.text.clone()),
                    );
                }
            }
            lyrics_panel = Some(col);
        }

        // 节目单：当前节目卡（含剩余分钟）+ 今天流水（当前高亮、已结束弱化）
        let mut sched_panel: Option<Div> = None;
        let mut show_sched_error = false;
        if let Some(sched) = &live.schedule {
            let now_min = feed::minutes_now_in(&sched.zone_id, feed::now_ms());
            let zone = if sched.zone_id.trim().is_empty() {
                "本地时间".to_string()
            } else {
                sched.zone_id.clone()
            };
            let current = sched
                .programs
                .iter()
                .find(|pg| now_min >= pg.start_min && now_min < pg.end_min);
            let mut col = div()
                .flex()
                .flex_col()
                .gap(px(4.))
                .w(px(420.))
                .p(px(12.))
                .rounded(p.r(3.))
                .bg(p.surface())
                .border_1()
                .border_color(p.hair());
            col = col.child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .mb(px(2.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("今天节目单")),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.dim)
                            .child(zone),
                    ),
            );
            if let Some(pg) = current {
                let time = format!(
                    "{:02}:{:02}–{:02}:{:02}",
                    pg.start_min / 60,
                    pg.start_min % 60,
                    pg.end_min / 60,
                    pg.end_min % 60
                );
                let remain = (pg.end_min - now_min).max(0);
                let mut card = div()
                    .flex()
                    .flex_col()
                    .gap(px(3.))
                    .p(px(9.))
                    .rounded(p.r(2.))
                    .border_1()
                    .border_color(p.accent.opacity(0.45))
                    .bg(p.accent.opacity(0.1))
                    .child(
                        div()
                            .text_size(crate::ui::fs(13.))
                            .text_color(p.ink)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(if pg.title.trim().is_empty() {
                                "—".to_string()
                            } else {
                                pg.title.clone()
                            }),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(time),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.accent)
                                    .child(format!("剩余 {remain} 分钟")),
                            ),
                    );
                if !pg.presenter.trim().is_empty() {
                    card = card.child(
                        div()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(pg.presenter.clone()),
                    );
                }
                col = col.child(card);
            }
            if sched.programs.is_empty() {
                col = col.child(
                    div()
                        .py(px(8.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child("今天暂无节目单"),
                );
            } else {
                let mut list = div()
                    .id("live-sched-list")
                    .flex()
                    .flex_col()
                    .gap(px(1.))
                    .max_h(px(126.))
                    .overflow_y_scroll();
                for (i, prog) in sched.programs.iter().enumerate() {
                    let is_now = now_min >= prog.start_min && now_min < prog.end_min;
                    let ended = now_min >= prog.end_min;
                    let time = format!("{:02}:{:02}", prog.start_min / 60, prog.start_min % 60);
                    let title = prog.title.clone();
                    let presenter = prog.presenter.clone();
                    let mut row = div()
                        .id(("live-sched-row", i))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .px(px(8.))
                        .py(px(5.))
                        .rounded(p.r(2.))
                        .when(is_now, |d| d.bg(p.accent.opacity(0.12)));
                    row = row
                        .child(
                            div()
                                .w(px(42.))
                                .flex_shrink_0()
                                .text_size(crate::ui::fs(11.))
                                .text_color(if is_now { p.accent } else { p.muted })
                                .child(time),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w_0()
                                .truncate()
                                .text_size(crate::ui::fs(12.5))
                                .text_color(if ended { p.dim } else { p.ink })
                                .child(title.clone()),
                        );
                    if !presenter.is_empty() {
                        row = row.child(
                            div()
                                .max_w(px(110.))
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.muted)
                                .truncate()
                                .child(presenter),
                        );
                    }
                    if is_now {
                        row = row.child(
                            div()
                                .flex_shrink_0()
                                .text_size(crate::ui::fs(10.5))
                                .text_color(p.accent)
                                .child(ui::tracked("直播中")),
                        );
                    }
                    list = list.child(row);
                }
                col = col.child(list);
            }
            sched_panel = Some(col);
        } else if !live.schedule_error.is_empty() {
            show_sched_error = true;
        }

        let mut extra = div()
            .flex()
            .w_full()
            .justify_center()
            .items_start()
            .gap(px(22.));
        let mut has_extra = false;
        if let Some(lp) = lyrics_panel {
            extra = extra.child(lp);
            has_extra = true;
        }
        if let Some(sp) = sched_panel {
            extra = extra.child(sp);
            has_extra = true;
        }
        if !has_extra {
            if live.schedule_loading {
                extra = extra.child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child("节目单加载中…"),
                );
            } else if show_sched_error {
                extra = extra.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .child(live.schedule_error.clone())
                        .child(
                            ui::pill_button(self.rt.motion(), p, "重试", false)
                                .id("live-sched-retry")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.retry_radio_schedule(cx);
                                })),
                        ),
                );
            }
        }

        let mut body = div()
            .flex_1()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(18.))
            .child(cover)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .gap(px(9.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(9.5))
                            .text_color(p.status())
                            .child(ui::tracked("ON AIR · 直播")),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .max_w(px(760.))
                            .truncate()
                            .text_size(crate::ui::fs(if heading.chars().count() > 22 {
                                26.
                            } else {
                                34.
                            }))
                            .child(heading),
                    )
                    .child(
                        div()
                            .max_w(px(760.))
                            .truncate()
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.muted)
                            .child(subtitle),
                    )
                    .when(live.lyrics_loading, |d| {
                        d.child(
                            div()
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.muted)
                                .child("正在查找歌词…"),
                        )
                    }),
            )
            .child(eq)
            .child(controls);
        if has_extra || live.schedule_loading || !live.schedule_error.is_empty() {
            body = body.child(extra);
        }

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .occlude()
            .flex()
            .flex_col()
            .bg(p.bg)
            .child(top)
            .child(body)
    }
}
