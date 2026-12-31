//! 原生音乐首页动作：账号扫码登录、歌单加载、原生搜索，以及接入 LX 音源播放与歌词。

use std::sync::mpsc;
use std::time::Duration;

use gpui::Context;
use serde_json::json;

use crate::app::AppState;
use crate::services::music_home as mh;

impl AppState {
    pub fn music_ensure_loaded(&mut self, cx: &mut Context<Self>) {
        let plugin = mh::music_plugins().into_iter().next();
        let Some(plugin) = plugin else {
            let m = &mut self.ui.audio_mut().music;
            m.loaded = true;
            m.plugin_id.clear();
            return;
        };
        {
            let m = &mut self.ui.audio_mut().music;
            if m.loaded && m.plugin_id == plugin.id {
                return;
            }
            *m = Default::default();
            m.loaded = true;
            m.plugin_id = plugin.id.clone();
            m.provider = "netease".into();
        }
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(Duration::from_millis(1))
                .await;
            let _ = this.update(cx, |this, cx| this.music_refresh_home(cx));
        })
        .detach();
    }

    pub fn music_refresh_home(&mut self, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        if plugin_id.is_empty() {
            return;
        }
        let provider = {
            let m = &mut self.ui.audio_mut().music;
            if m.provider.is_empty() {
                m.provider = "netease".into();
            }
            m.provider.clone()
        };
        let seq = {
            let m = &mut self.ui.audio_mut().music;
            m.home_seq = m.home_seq.wrapping_add(1);
            m.home_seq
        };
        {
            let m = &mut self.ui.audio_mut().music;
            m.loading_home = true;
            m.account_error = None;
        }
        cx.notify();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<
            Result<(Vec<mh::MusicAccount>, Option<Vec<mh::MusicPlaylist>>), String>,
        >();
        let pid = plugin_id.clone();
        let prov = provider.clone();
        std::thread::spawn(move || {
            let res =
                (|| -> Result<(Vec<mh::MusicAccount>, Option<Vec<mh::MusicPlaylist>>), String> {
                    let acc_val = mh::invoke_music(&pid, "media.home.accounts", json!({}))?;
                    let accounts = mh::parse_accounts(&acc_val);
                    let logged = accounts.iter().any(|a| a.provider == prov && a.logged_in);
                    let playlists = if logged {
                        match mh::invoke_music(
                            &pid,
                            "media.home.playlists",
                            json!({ "provider": prov }),
                        ) {
                            Ok(v) => Some(mh::parse_playlists(&v)),
                            Err(e) => return Err(e),
                        }
                    } else {
                        None
                    };
                    Ok((accounts, playlists))
                })();
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..300 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.home_seq != seq {
                                return;
                            }
                            let m = &mut this.ui.audio_mut().music;
                            m.loading_home = false;
                            match res {
                                Ok((accounts, playlists)) => {
                                    m.accounts = accounts;
                                    m.account_error = None;
                                    match playlists {
                                        Some(list) => {
                                            m.playlists = list;
                                            m.playlists_error = None;
                                        }
                                        None => {
                                            m.playlists.clear();
                                            m.playlists_error = None;
                                        }
                                    }
                                }
                                Err(e) => {
                                    m.account_error = Some(e);
                                }
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.home_seq == seq {
                                let m = &mut this.ui.audio_mut().music;
                                m.loading_home = false;
                                if m.account_error.is_none() {
                                    m.account_error = Some("音乐首页加载中断".into());
                                }
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    pub fn music_select_provider(&mut self, provider: &str, cx: &mut Context<Self>) {
        {
            let m = &mut self.ui.audio_mut().music;
            if m.provider == provider {
                return;
            }
            m.provider = provider.to_string();
            m.qr = None;
            m.qr_loading = false;
            m.qr_auto_refresh = 0;
            m.qr_seq = m.qr_seq.wrapping_add(1);
            m.qr_status.clear();
            m.qr_error = None;
            m.playlists.clear();
            m.playlists_error = None;
            m.active_playlist = None;
            m.tracks.clear();
            m.tracks_error = None;
            m.search_results.clear();
            m.search_error = None;
            m.search_loading = false;
            m.search_searched = false;
        }
        self.music_refresh_home(cx);
    }

    pub fn music_start_login(&mut self, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        if plugin_id.is_empty() {
            self.toast("请先安装并启用音乐首页插件", cx);
            return;
        }
        let seq = {
            let m = &mut self.ui.audio_mut().music;
            if m.qr_loading || m.qr.is_some() {
                return;
            }
            m.qr_auto_refresh = 0;
            m.qr_seq = m.qr_seq.wrapping_add(1);
            m.qr_seq
        };
        self.music_request_qr(seq, "正在获取二维码…", cx);
    }

    fn music_request_qr(&mut self, seq: u64, status: &str, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        if plugin_id.is_empty() {
            return;
        }
        let provider = self.ui.audio().music.provider.clone();
        {
            let m = &mut self.ui.audio_mut().music;
            m.qr = None;
            m.qr_loading = true;
            m.qr_status = status.to_string();
            m.qr_error = None;
        }
        cx.notify();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<mh::LoginQr, String>>();
        let pid = plugin_id.clone();
        let prov = provider.clone();
        std::thread::spawn(move || {
            let res = (|| {
                let value =
                    mh::invoke_music(&pid, "media.home.loginQr", json!({ "provider": prov }))?;
                let mut qr = mh::parse_qr(&value);
                qr.image = mh::load_qr_image(&qr);
                if qr.image.is_none() {
                    return Err("二维码图片加载失败".into());
                }
                Ok(qr)
            })();
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..300 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let start_poll = this
                            .update(cx, |this, _cx| {
                                if this.ui.audio().music.qr_seq != seq {
                                    return false;
                                }
                                let m = &mut this.ui.audio_mut().music;
                                m.qr_loading = false;
                                match res {
                                    Ok(qr) => {
                                        m.qr_status = qr.tip.clone();
                                        m.qr = Some(qr);
                                        true
                                    }
                                    Err(e) => {
                                        m.qr_error = Some(e);
                                        m.qr_status.clear();
                                        false
                                    }
                                }
                            })
                            .unwrap_or(false);
                        if start_poll {
                            let _ = this.update(cx, |this, cx| {
                                this.music_poll_login(seq, cx);
                            });
                        }
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.qr_seq == seq {
                                let m = &mut this.ui.audio_mut().music;
                                m.qr_loading = false;
                                m.qr_error = Some("二维码加载中断".into());
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    fn music_poll_login(&mut self, seq: u64, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        let provider = self.ui.audio().music.provider.clone();
        let key = self
            .ui
            .audio()
            .music
            .qr
            .as_ref()
            .map(|q| q.key.clone())
            .unwrap_or_default();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<mh::LoginPoll, String>>();
        std::thread::spawn(move || {
            let mut failures = 0u8;
            for _ in 0..80 {
                std::thread::sleep(Duration::from_millis(2200));
                let mut params = json!({ "provider": provider });
                if !key.is_empty() {
                    params["key"] = json!(key);
                }
                let res = mh::invoke_music(&plugin_id, "media.home.loginPoll", params)
                    .map(|v| mh::parse_poll(&v));
                match res {
                    Ok(poll) => {
                        failures = 0;
                        let terminal = matches!(
                            poll.state.as_str(),
                            "success" | "expired" | "error" | "stale"
                        );
                        let _ = tx.send(Ok(poll));
                        if terminal {
                            break;
                        }
                    }
                    Err(e) => {
                        failures += 1;
                        if failures >= 3 {
                            let _ = tx.send(Err(e));
                            break;
                        }
                        let _ = tx.send(Ok(mh::LoginPoll {
                            state: "retry".into(),
                            message: "网络波动，正在重试…".into(),
                            account: None,
                        }));
                    }
                }
            }
        });
        cx.spawn(async move |this, cx| {
            loop {
                cx.background_executor()
                    .timer(Duration::from_millis(100))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let mut reload = false;
                        let mut auto_refresh = false;
                        let done = this
                            .update(cx, |this, _cx| {
                                let m = &mut this.ui.audio_mut().music;
                                if m.qr_seq != seq || m.qr.is_none() {
                                    return true;
                                }
                                match res {
                                    Ok(poll) => match poll.state.as_str() {
                                        "waiting" => m.qr_status = "等待扫码…".into(),
                                        "scanned" => {
                                            m.qr_status = if poll.message.is_empty() {
                                                "已扫码，请在手机上确认".into()
                                            } else {
                                                poll.message
                                            };
                                        }
                                        "retry" => {
                                            m.qr_status = if poll.message.is_empty() {
                                                "网络波动，正在重试…".into()
                                            } else {
                                                poll.message
                                            };
                                        }
                                        "stale" => return true,
                                        "expired" => {
                                            if m.qr_auto_refresh < 3 {
                                                m.qr_auto_refresh += 1;
                                                m.qr = None;
                                                m.qr_status = "二维码已过期，正在刷新…".into();
                                                m.qr_error = None;
                                                auto_refresh = true;
                                            } else {
                                                m.qr_status = "二维码已失效，请重新获取".into();
                                            }
                                            return true;
                                        }
                                        "error" => {
                                            m.qr_error = Some(if poll.message.is_empty() {
                                                "登录失败".into()
                                            } else {
                                                poll.message
                                            });
                                            return true;
                                        }
                                        "success" => {
                                            m.qr_auto_refresh = 0;
                                            m.qr = None;
                                            m.qr_status.clear();
                                            m.qr_error = None;
                                            reload = true;
                                            return true;
                                        }
                                        _ => {}
                                    },
                                    Err(e) => {
                                        m.qr_error = Some(e);
                                        return true;
                                    }
                                }
                                false
                            })
                            .unwrap_or(true);
                        if auto_refresh {
                            let _ = this.update(cx, |this, cx| {
                                this.music_request_qr(seq, "二维码已过期，正在刷新…", cx);
                            });
                        }
                        if reload {
                            let _ = this.update(cx, |this, cx| this.music_refresh_home(cx));
                        }
                        let _ = this.update(cx, |_, cx| cx.notify());
                        if done {
                            break;
                        }
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => break,
                }
            }
        })
        .detach();
    }

    pub fn music_cancel_login(&mut self, cx: &mut Context<Self>) {
        let m = &mut self.ui.audio_mut().music;
        m.qr_seq = m.qr_seq.wrapping_add(1);
        m.qr_auto_refresh = 0;
        m.qr = None;
        m.qr_loading = false;
        m.qr_status.clear();
        m.qr_error = None;
        cx.notify();
    }

    pub fn music_logout(&mut self, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        let provider = self.ui.audio().music.provider.clone();
        if plugin_id.is_empty() {
            return;
        }
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<(), String>>();
        std::thread::spawn(move || {
            let res = mh::invoke_music(
                &plugin_id,
                "media.home.logout",
                json!({ "provider": provider }),
            )
            .map(|_| ());
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..200 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            if let Err(e) = res {
                                this.toast(e, cx);
                            } else {
                                {
                                    let m = &mut this.ui.audio_mut().music;
                                    m.playlists.clear();
                                    m.active_playlist = None;
                                    m.tracks.clear();
                                    m.search_results.clear();
                                    m.search_searched = false;
                                }
                                this.music_refresh_home(cx);
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => break,
                }
            }
        })
        .detach();
    }

    pub fn music_open_playlist(&mut self, playlist: mh::MusicPlaylist, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        let seq = {
            let m = &mut self.ui.audio_mut().music;
            m.tracks_seq = m.tracks_seq.wrapping_add(1);
            m.active_playlist = Some(playlist.clone());
            m.tracks.clear();
            m.tracks_loading = true;
            m.tracks_error = None;
            m.tracks_seq
        };
        cx.notify();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<Vec<mh::MusicTrack>, String>>();
        let provider = playlist.provider.clone();
        let id = playlist.id.clone();
        std::thread::spawn(move || {
            let res = mh::invoke_music(
                &plugin_id,
                "media.home.playlistTracks",
                json!({ "provider": provider, "id": id }),
            )
            .map(|v| mh::parse_tracks(&v));
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..350 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.tracks_seq != seq {
                                return;
                            }
                            let m = &mut this.ui.audio_mut().music;
                            m.tracks_loading = false;
                            match res {
                                Ok(tracks) => {
                                    if tracks.is_empty() {
                                        m.tracks_error = Some("歌单里没有可播放的歌曲".into());
                                    }
                                    m.tracks = tracks;
                                }
                                Err(e) => m.tracks_error = Some(e),
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.tracks_seq == seq {
                                let m = &mut this.ui.audio_mut().music;
                                m.tracks_loading = false;
                                if m.tracks_error.is_none() {
                                    m.tracks_error = Some("歌单加载中断".into());
                                }
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    pub fn music_search(&mut self, cx: &mut Context<Self>) {
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        if plugin_id.is_empty() {
            return;
        }
        let provider = self.ui.audio().music.provider.clone();
        let query = self.ui.audio().music.query.trim().to_string();
        let seq = {
            let m = &mut self.ui.audio_mut().music;
            m.search_seq = m.search_seq.wrapping_add(1);
            m.search_error = None;
            m.search_seq
        };
        if query.is_empty() {
            let m = &mut self.ui.audio_mut().music;
            m.search_results.clear();
            m.search_loading = false;
            m.search_searched = false;
            cx.notify();
            return;
        }
        {
            let m = &mut self.ui.audio_mut().music;
            m.search_loading = true;
            m.search_searched = false;
            m.search_results.clear();
        }
        cx.notify();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<Vec<mh::MusicTrack>, String>>();
        std::thread::spawn(move || {
            let res = mh::invoke_music(
                &plugin_id,
                "media.home.search",
                json!({ "provider": provider, "query": query }),
            )
            .map(|v| mh::parse_tracks(&v));
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..350 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.search_seq != seq {
                                return;
                            }
                            let m = &mut this.ui.audio_mut().music;
                            m.search_loading = false;
                            m.search_searched = true;
                            match res {
                                Ok(tracks) => m.search_results = tracks,
                                Err(e) => m.search_error = Some(e),
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().music.search_seq == seq {
                                let m = &mut this.ui.audio_mut().music;
                                m.search_loading = false;
                                if m.search_error.is_none() {
                                    m.search_error = Some("搜索中断".into());
                                }
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    pub fn music_play_track(&mut self, track: mh::MusicTrack, cx: &mut Context<Self>) {
        if self.ui.audio().music.playing_id.as_deref() == Some(track.id.as_str()) {
            return;
        }
        let plugin_id = self.ui.audio().music.plugin_id.clone();
        {
            let m = &mut self.ui.audio_mut().music;
            m.playing_id = Some(track.id.clone());
            m.play_error = None;
        }
        cx.notify();
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<(mh::MusicTrack, String), String>>();
        let t = track.clone();
        std::thread::spawn(move || {
            let res = mh::resolve_stream(&t).map(|(_lx, url)| (t.clone(), url));
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..400 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            match res {
                                Ok((track, url)) => {
                                    let ep = mh::episode_for_track(&track, &url);
                                    let ep_id = ep.id.clone();
                                    let seq = {
                                        let m = &mut this.ui.audio_mut().music;
                                        m.playing_id = None;
                                        m.lyrics_seq = m.lyrics_seq.wrapping_add(1);
                                        m.lyrics.clear();
                                        m.lyrics_episode_id = Some(ep_id);
                                        m.lyrics_loading = true;
                                        m.lyrics_error = None;
                                        m.lyrics_seq
                                    };
                                    this.start_episode(&ep);
                                    this.open_player(cx);
                                    this.music_fetch_lyrics(plugin_id, track, seq, cx);
                                }
                                Err(e) => {
                                    {
                                        let m = &mut this.ui.audio_mut().music;
                                        m.playing_id = None;
                                        m.play_error = Some(e.clone());
                                    }
                                    this.toast(e, cx);
                                }
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            let m = &mut this.ui.audio_mut().music;
                            m.playing_id = None;
                            if m.play_error.is_none() {
                                m.play_error = Some("播放地址解析中断".into());
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    fn music_fetch_lyrics(
        &mut self,
        plugin_id: String,
        track: mh::MusicTrack,
        seq: u64,
        cx: &mut Context<Self>,
    ) {
        // state-ok: 单次后台请求结果经局部通道由当前页面轮询消费。
        let (tx, rx) = mpsc::channel::<Result<Vec<mt_core::lyrics::LyricLine>, String>>();
        std::thread::spawn(move || {
            let res =
                mh::fetch_lyrics(&plugin_id, &track).map(|raw| mt_core::lyrics::parse_lrc(&raw));
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..300 {
                cx.background_executor()
                    .timer(Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            let m = &mut this.ui.audio_mut().music;
                            if m.lyrics_seq != seq {
                                return;
                            }
                            m.lyrics_loading = false;
                            match res {
                                Ok(lines) => m.lyrics = lines,
                                Err(e) => m.lyrics_error = Some(e),
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            let m = &mut this.ui.audio_mut().music;
                            if m.lyrics_seq == seq {
                                m.lyrics_loading = false;
                                if m.lyrics_error.is_none() {
                                    m.lyrics_error = Some("歌词加载中断".into());
                                }
                                cx.notify();
                            }
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }
}
