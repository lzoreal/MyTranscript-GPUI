//! 原生音乐首页：账号扫码登录、歌单、原生搜索；播放与歌词复用宿主播放器。

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::form::Field;
use crate::motion::Motion;
use crate::services::music_home::{MusicPlaylist, MusicTrack};
use crate::theme::Palette;
use crate::ui;

fn track_row(
    p: &Palette,
    tr: &MusicTrack,
    idx: usize,
    row_id: String,
    playing: bool,
    motion: &Motion,
    cx: &mut Context<AppState>,
) -> Stateful<Div> {
    let t = tr.clone();
    let mut meta: Vec<String> = Vec::new();
    if !tr.artist.is_empty() {
        meta.push(tr.artist.clone());
    }
    if !tr.album.is_empty() {
        meta.push(tr.album.clone());
    }
    if tr.duration > 0 {
        meta.push(mt_core::clock(tr.duration as f32));
    }
    div()
        .id(row_id.clone())
        .relative()
        .flex()
        .items_center()
        .gap(px(10.))
        .py(px(9.))
        .px(px(8.))
        .rounded(px(8.))
        .cursor_pointer()
        .child(motion.hover_wash(row_id.clone(), gpui::Hsla::from(p.wash()), px(0.)))
        .on_click(cx.listener(move |this, _, _, cx| {
            this.music_play_track(t.clone(), cx);
        }))
        .child(
            div()
                .w(px(26.))
                .flex_none()
                .font_family("Consolas")
                .text_size(px(10.5))
                .text_color(p.dim)
                .child(format!("{:02}", idx + 1)),
        )
        .child(
            div()
                .flex()
                .flex_col()
                .flex_1()
                .min_w_0()
                .gap(px(2.))
                .child(
                    div()
                        .text_size(px(13.))
                        .text_color(p.ink)
                        .overflow_hidden()
                        .child(tr.title.clone()),
                )
                .when(!meta.is_empty(), |d| {
                    d.child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .overflow_hidden()
                            .child(meta.join(" · ")),
                    )
                }),
        )
        .child(
            div()
                .flex_none()
                .text_size(px(11.5))
                .font_weight(FontWeight::BOLD)
                .text_color(p.accent)
                .child(if playing { "解析中…" } else { "播放" }),
        )
}

impl AppState {
    pub(in crate::pages) fn page_music_home(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let st = self.ui.audio().music.clone();
        let motion = self.rt.motion().clone();
        let mut root = div().flex().flex_col().w_full();

        let acts = div().flex().items_center().gap(px(8.)).child(
            ui::pill_button(&motion, p, "刷新", false)
                .id("music-refresh")
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| this.music_refresh_home(cx))),
        );
        root = root.child(ui::page_head(p, "MUSIC", "音乐", "", acts));

        // 平台切换
        let mut tabs = div().flex().items_center().gap(px(6.)).pb(px(14.));
        for (key, label) in [
            ("netease", "网易云音乐"),
            ("qq", "QQ 音乐"),
            ("archive", "免费音频"),
        ] {
            let k = key.to_string();
            tabs = tabs.child(
                ui::pill_button(&motion, p, label, st.provider == key)
                    .id(format!("music-provider-{key}"))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.music_select_provider(&k, cx);
                    })),
            );
        }
        root = root.child(tabs);

        // 账号
        let account = st
            .accounts
            .iter()
            .find(|a| a.provider == st.provider)
            .cloned();
        let logged_in = account.as_ref().is_some_and(|a| a.logged_in);
        let provider_label = match st.provider.as_str() {
            "qq" => "QQ 音乐",
            "archive" => "免费音频",
            _ => "网易云音乐",
        };

        let mut account_row = div().flex().items_center().gap(px(10.)).pb(px(14.));
        if st.loading_home && st.accounts.is_empty() {
            account_row = account_row.child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("正在同步账号…"),
            );
        } else if logged_in {
            let nick = account
                .as_ref()
                .map(|a| a.nickname.clone())
                .filter(|n| !n.is_empty())
                .unwrap_or_else(|| provider_label.to_string());
            account_row = account_row
                .child(
                    div()
                        .text_size(px(13.))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(p.ink)
                        .child(nick),
                );
            if st.provider != "archive" {
                account_row = account_row.child(
                    div().flex_1().child(
                        ui::pill_button(&motion, p, "退出登录", false)
                            .id("music-logout")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| this.music_logout(cx))),
                    ),
                );
            }
        } else {
            account_row = account_row
                .child(div().text_size(px(12.)).text_color(p.muted).child("未登录"))
                .child(
                    div().flex_1().child(
                        ui::pill_button(&motion, p, "扫码登录", true)
                            .id("music-login")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| this.music_start_login(cx))),
                    ),
                );
        }
        if st.qr.is_some() || st.qr_loading {
            account_row = account_row.child(
                ui::pill_button(&motion, p, "取消", false)
                    .id("music-qr-cancel")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| this.music_cancel_login(cx))),
            );
        }
        root = root.child(account_row);

        if let Some(err) = &st.account_error {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(err.clone()),
            );
        }

        // 二维码
        if st.qr_loading {
            root = root.child(
                div()
                    .pb(px(14.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("正在获取二维码…"),
            );
        } else if let Some(qr) = &st.qr {
            let mut qr_box = div()
                .flex()
                .flex_col()
                .items_start()
                .gap(px(10.))
                .pb(px(16.));
            if let Some(image) = qr.image.clone() {
                qr_box = qr_box.child(img(image).w(px(196.)).h(px(196.)));
            }
            let status = if st.qr_status.is_empty() {
                "请使用对应 App 扫码登录".to_string()
            } else {
                st.qr_status.clone()
            };
            qr_box = qr_box.child(div().text_size(px(12.)).text_color(p.muted).child(status));
            root = root.child(qr_box);
        } else if let Some(err) = &st.qr_error {
            root = root.child(
                div()
                    .pb(px(14.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(err.clone()),
            );
        }

        // 原生搜索
        let search_row = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .pb(px(12.))
            .child(self.input_box_only(
                p,
                Field::AudioQ,
                if st.provider == "archive" {
                    "搜索免费音频、有声书或音乐…"
                } else {
                    "搜索歌曲、歌手或专辑…"
                },
                420.,
                cx,
            ))
            .child(
                ui::pill_button(&motion, p, "搜索", true)
                    .id("music-search")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        let q = this.ui.audio().query.clone();
                        let m = &mut this.ui.audio_mut().music;
                        m.query = q;
                        this.music_search(cx);
                    })),
            );
        root = root.child(search_row);

        if st.search_loading {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child("正在搜索…"),
            );
        } else if let Some(err) = &st.search_error {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(err.clone()),
            );
        }
        if let Some(err) = &st.play_error {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(err.clone()),
            );
        }

        if !st.search_results.is_empty() {
            root = root.child(
                div()
                    .pb(px(6.))
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child(format!("搜索结果 · {}", st.search_results.len())),
            );
            let mut list = div().flex().flex_col().pb(px(16.));
            for (i, tr) in st.search_results.iter().enumerate() {
                let playing = st.playing_id.as_deref() == Some(tr.id.as_str());
                list = list.child(track_row(
                    p,
                    tr,
                    i,
                    format!("music-s-{i}"),
                    playing,
                    &motion,
                    cx,
                ));
            }
            root = root.child(list);
        } else if st.search_searched
            && !st.search_loading
            && st.search_error.is_none()
            && !st.query.is_empty()
        {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child("没有找到相关结果。"),
            );
        }

        // 歌单 / 歌单曲目（登录后）
        if logged_in {
            if let Some(pl) = &st.active_playlist {
                root = root.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .pb(px(10.))
                        .child(
                            ui::pill_button(&motion, p, "← 歌单", false)
                                .id("music-back-playlists")
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    let m = &mut this.ui.audio_mut().music;
                                    m.active_playlist = None;
                                    m.tracks.clear();
                                    m.tracks_error = None;
                                    m.tracks_loading = false;
                                    m.tracks_seq = m.tracks_seq.wrapping_add(1);
                                    cx.notify();
                                })),
                        )
                        .child(
                            div()
                                .text_size(px(14.))
                                .font_weight(FontWeight::MEDIUM)
                                .text_color(p.ink)
                                .child(pl.name.clone()),
                        ),
                );
                if st.tracks_loading {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("正在加载歌曲…"),
                    );
                } else if let Some(err) = &st.tracks_error {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(err.clone()),
                    );
                } else if st.tracks.is_empty() {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("歌单为空"),
                    );
                } else {
                    let mut list = div().flex().flex_col();
                    for (i, tr) in st.tracks.iter().enumerate() {
                        let playing = st.playing_id.as_deref() == Some(tr.id.as_str());
                        list = list.child(track_row(
                            p,
                            tr,
                            i,
                            format!("music-p-{i}"),
                            playing,
                            &motion,
                            cx,
                        ));
                    }
                    root = root.child(list);
                }
            } else {
                root = root.child(
                    div()
                        .pb(px(6.))
                        .text_size(px(11.))
                        .text_color(p.dim)
                        .child("我的歌单"),
                );
                if st.playlists_loading && st.playlists.is_empty() {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("正在加载歌单…"),
                    );
                } else if let Some(err) = &st.playlists_error {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child(err.clone()),
                    );
                } else if st.playlists.is_empty() {
                    root = root.child(
                        div()
                            .py(px(12.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("暂无歌单"),
                    );
                } else {
                    let mut list = div().flex().flex_col();
                    for (i, pl) in st.playlists.iter().enumerate() {
                        list = list.child(self.music_playlist_row(p, pl, i, cx));
                    }
                    root = root.child(list);
                }
            }
        }

        root
    }

    fn music_playlist_row(
        &mut self,
        p: &Palette,
        pl: &MusicPlaylist,
        i: usize,
        cx: &mut Context<Self>,
    ) -> Stateful<Div> {
        let pl2 = pl.clone();
        let id = format!("music-pl-{i}");
        let mut meta = format!("{} 首", pl.track_count);
        if !pl.creator.is_empty() {
            meta = format!("{} · {}", pl.creator, meta);
        }
        div()
            .id(id.clone())
            .relative()
            .flex()
            .items_center()
            .gap(px(10.))
            .py(px(10.))
            .px(px(8.))
            .rounded(px(8.))
            .cursor_pointer()
            .child(self.rt.motion().hover_wash(
                format!("music-pl-{}", pl.id),
                p.wash().into(),
                px(8.),
            ))
            .on_click(cx.listener(move |this, _, _, cx| {
                this.music_open_playlist(pl2.clone(), cx);
            }))
            .child(
                div()
                    .w(px(38.))
                    .h(px(38.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(px(8.))
                    .bg(p.wash())
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(
                        pl.name
                            .chars()
                            .next()
                            .map(|c| c.to_string())
                            .unwrap_or_default(),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .gap(px(2.))
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(p.ink)
                            .overflow_hidden()
                            .child(pl.name.clone()),
                    )
                    .child(div().text_size(px(11.)).text_color(p.muted).child(meta)),
            )
            .child(
                div()
                    .flex_none()
                    .text_size(px(11.5))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.accent)
                    .child("查看"),
            )
    }
}
