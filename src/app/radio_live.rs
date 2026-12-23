//! 直播电台会话：多线路起播、在播曲目/节目单轮询、回听、歌词与手动切线。
//!
//! 规则与 Android `RadioReplay`/`RadioLyrics`/`AppViewModel` 共用同一套上游协议
//! （实现见 `crate::feed::radio_live`）；这里只负责把结果接到桌面播放引擎与 `Library.radio_live`。

use crate::app::*;
use crate::events::AppEvent;
use crate::feed::{
    self, RadioLiveState, RadioNowPlaying, RadioReplayProgram, RadioReplayTrack, Station, now_ms,
};
use gpui::Context;

impl AppState {
    /// 在当前可见的电台列表里按 id / 主线路找台。
    pub fn find_station(&self, id: &str, url: &str) -> Option<Station> {
        let favs = self.library.radio_favs();
        let rows = self.library.radio_rows();
        let mine = self.library.my_stations();
        favs.iter()
            .chain(rows.iter())
            .chain(mine.iter())
            .find(|s| (!id.is_empty() && s.id == id) || (!url.is_empty() && s.url == url))
            .cloned()
    }

    /// 电台列表点卡片：按台对象起播（带备选线路、在播元数据、节目单）。
    pub fn tune_station_obj(&mut self, station: &Station, cx: &mut Context<Self>) {
        let urls = station.playable_urls();
        if urls.is_empty() {
            return;
        }
        let primary = urls[0].clone();
        if self.library.live() && self.library.live_url() == &primary {
            self.toggle_play();
            cx.notify();
            return;
        }
        *self.prefs.station_mut() = None;
        *self.library.live_mut() = true;
        *self.library.playing_mut() = true;
        *self.library.live_name_mut() = station.name.clone();
        *self.library.live_url_mut() = primary.clone();
        self.rt.audio().set_eq(0);
        self.rt.audio().play_routes(&urls, &station.name, 0);
        let sid = if station.id.is_empty() {
            primary
        } else {
            station.id.clone()
        };
        {
            let live = self.library.radio_live_mut();
            live.station_id = sid;
            live.now = None;
            live.now_for.clear();
            live.schedule = None;
            live.schedule_loading = false;
            live.schedule_error.clear();
            live.schedule_for.clear();
            live.replay_title.clear();
            live.replay = None;
            live.replay_seq += 1;
            live.replay_loading = false;
            live.lyrics.clear();
            live.lyrics_synced = false;
            live.lyrics_for.clear();
            live.lyrics_loading = false;
            live.loading = false;
            live.poll_for.clear();
            live.next_poll_ms = 0;
            live.route_cursor = 0;
            live.lyrics_offset_ms = station.lyrics_offset_ms;
        }
        self.toast(format!("正在收听 {}", station.name), cx);
        self.tick_radio(cx);
        self.save();
        cx.notify();
    }

    /// 正在播的台（按 `live_url` 对齐当前会话里的台对象）。
    pub fn active_station(&self) -> Option<Station> {
        if !self.library.live() {
            return None;
        }
        let live = self.library.radio_live();
        let url = self.library.live_url().clone();
        self.find_station(&live.station_id, &url).or_else(|| {
            self.library
                .radio_favs()
                .iter()
                .find(|s| s.url == url)
                .cloned()
        })
    }

    /// tick 里驱动：在播元数据轮询 + 节目单拉取。
    pub fn tick_radio(&mut self, cx: &mut Context<Self>) -> bool {
        if !self.library.live() {
            return false;
        }
        let Some(station) = self.active_station() else {
            return false;
        };
        let now = now_ms();
        let sid = self.library.radio_live().station_id.clone();
        let mut dirty = false;
        let has_np = !station.now_playing_config.trim().is_empty();
        let has_epg = !station.epg_config.trim().is_empty();
        {
            let live = self.library.radio_live_mut();
            if live.station_id != sid {
                live.station_id = sid.clone();
            }
            if has_np && live.poll_for.is_empty() && now >= live.next_poll_ms {
                live.poll_for = sid.clone();
                live.loading = true;
                live.next_poll_ms = now + 20_000;
                dirty = true;
                let tx = self.rt.bus().sender();
                let st = station.clone();
                let id = sid.clone();
                crate::task::spawn("radio-now", move || {
                    let np = feed::fetch_now_playing(&st);
                    let _ = tx.send(AppEvent::RadioNowPlaying {
                        station_id: id,
                        now: np,
                    });
                });
            }
            if has_epg
                && live.schedule.is_none()
                && live.schedule_error.is_empty()
                && live.schedule_for.is_empty()
                && !live.schedule_loading
            {
                live.schedule_loading = true;
                live.schedule_for = sid.clone();
                dirty = true;
                let tx = self.rt.bus().sender();
                let st = station.clone();
                let id = sid.clone();
                crate::task::spawn("radio-epg", move || {
                    let schedule = feed::fetch_epg(&st, now);
                    let _ = tx.send(AppEvent::RadioSchedule {
                        station_id: id,
                        schedule,
                    });
                });
            }
        }
        let _ = cx;
        dirty
    }

    /// 手动换一条线路：从当前线路的下一条开始轮转，重新起播。
    pub fn switch_radio_route(&mut self, cx: &mut Context<Self>) {
        let Some(station) = self.active_station() else {
            self.toast("当前没有在播的电台".to_string(), cx);
            return;
        };
        let urls = station.playable_urls();
        if urls.len() <= 1 {
            self.toast("这个台只有一条线路".to_string(), cx);
            return;
        }
        let total = self.rt.audio().route_total() as usize;
        let active = self.rt.audio().route_index() as usize;
        let base = if total > 0 && total <= urls.len() {
            active.min(total - 1)
        } else {
            0
        };
        let cursor = {
            let live = self.library.radio_live_mut();
            if live.route_cursor == usize::MAX || live.route_cursor == 0 {
                live.route_cursor = (base + 1) % urls.len();
            } else {
                live.route_cursor %= urls.len();
            }
            live.route_cursor
        };
        let mut rotated = Vec::with_capacity(urls.len());
        rotated.extend(urls[cursor..].iter().cloned());
        rotated.extend(urls[..cursor].iter().cloned());
        *self.library.live_url_mut() = rotated[0].clone();
        *self.library.playing_mut() = true;
        self.rt.audio().play_routes(&rotated, &station.name, 0);
        self.toast(format!("已切换线路 {} / {}", cursor + 1, urls.len()), cx);
        cx.notify();
    }

    /// 回听：拉某期节目的音频列表并在同一播放引擎里起播（非直播流，可拖动）。
    pub fn play_radio_replay(
        &mut self,
        station: &Station,
        program: &RadioReplayProgram,
        cx: &mut Context<Self>,
    ) {
        if station.replay_api.trim().is_empty() {
            self.toast("这个台暂不支持回听".to_string(), cx);
            return;
        }
        if program.end_sec > now_ms() / 1000 {
            self.toast("节目还没结束".to_string(), cx);
            return;
        }
        let seq = {
            let live = self.library.radio_live_mut();
            live.replay_seq += 1;
            live.replay_loading = true;
            live.replay_title = program.title.clone();
            live.replay = None;
            live.replay_seq
        };
        let sid = self.library.radio_live().station_id.clone();
        let tx = self.rt.bus().sender();
        let st = station.clone();
        let prog = program.clone();
        let audio = self.rt.audio().clone();
        let title = format!("{} · {}", program.title, station.name);
        crate::task::spawn("radio-replay", move || {
            let track = feed::fetch_replay(&st, &prog);
            if let Some(t) = &track {
                audio.set_eq(0);
                audio.play_routes(&t.urls, &title, 0);
            }
            let _ = tx.send(AppEvent::RadioReplay {
                station_id: sid,
                seq,
                track,
            });
        });
        self.toast(format!("正在准备回听：{}", program.title), cx);
        cx.notify();
    }

    /// 电台会话被别的播放替换时清掉直播态（保留函数名给播放路径调用）。
    pub fn reset_radio_live(&mut self) {
        let live = self.library.radio_live_mut();
        *live = RadioLiveState::default();
    }

    /// UI 便捷读取：当前是否在回听。
    pub fn radio_is_replay(&self) -> bool {
        self.library.live() && self.library.radio_live().replay.is_some()
    }

    /// 在播曲目（回听时用回听标题/封面冒充在播展示）。
    pub fn radio_now(&self) -> Option<RadioNowPlaying> {
        let live = self.library.radio_live();
        if let Some(r) = &live.replay {
            return Some(RadioNowPlaying {
                station_id: live.station_id.clone(),
                title: r.title.clone(),
                artist: r.subtitle.clone(),
                album: String::new(),
                cover_url: r.cover_url.clone(),
                source: "replay".to_string(),
                fetched_at_ms: now_ms(),
            });
        }
        live.now.clone()
    }

    /// 回听曲目（播放器底部显示回听标记用）。
    pub fn radio_replay_track(&self) -> Option<RadioReplayTrack> {
        self.library.radio_live().replay.clone()
    }
}
