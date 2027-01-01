//! 直播电台会话：多线路起播、在播曲目/节目单轮询、歌词与手动切线。
//!
//! 规则与 Android `RadioLyrics`/`AppViewModel` 共用同一套上游协议
//! （实现见 `crate::feed::radio_live`）；这里只负责把结果接到桌面播放引擎与 `Library.radio_live`。

use crate::app::*;
use crate::events::AppEvent;
use crate::feed::{self, RadioLiveState, RadioNowPlaying, Station, now_ms};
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

    /// 电台卡片点击：打开详情浮层并按 `epg_config` 拉取今天节目单（与 Android StationSheet 一致）。
    pub fn open_station_detail(&mut self, station: &Station, cx: &mut Context<Self>) {
        let supported = !station.epg_config.trim().is_empty();
        {
            let d = self.ui.radio_detail_mut();
            d.url = station.url.clone();
            d.supported = supported;
            d.loading = supported;
            d.error.clear();
            d.schedule = None;
            d.requested_for.clear();
        }
        *self.ui.sheet_mut() = Some(Sheet::StationDetail);
        if supported {
            self.request_station_detail_schedule(station, cx);
        }
        cx.notify();
    }

    /// 详情浮层节目单重试。
    pub fn retry_station_detail_schedule(&mut self, cx: &mut Context<Self>) {
        let url = self.ui.radio_detail().url.clone();
        let Some(station) = self.find_station("", &url) else {
            let d = self.ui.radio_detail_mut();
            d.loading = false;
            d.error = "找不到这个电台".to_string();
            cx.notify();
            return;
        };
        if !self.ui.radio_detail().supported {
            return;
        }
        {
            let d = self.ui.radio_detail_mut();
            d.loading = true;
            d.error.clear();
            d.schedule = None;
            d.requested_for.clear();
        }
        self.request_station_detail_schedule(&station, cx);
        cx.notify();
    }

    fn request_station_detail_schedule(&mut self, station: &Station, cx: &mut Context<Self>) {
        let url = station.url.clone();
        {
            let d = self.ui.radio_detail_mut();
            if d.requested_for == url {
                return;
            }
            d.requested_for = url.clone();
            d.loading = true;
        }
        let tx = self.rt.bus().sender();
        let st = station.clone();
        let now = now_ms();
        crate::task::net_pool().submit(move || {
            let schedule = feed::fetch_epg(&st, now);
            let _ = tx.send(AppEvent::RadioDetailSchedule { url, schedule });
        });
        let _ = cx;
    }

    /// 电台全屏：真正收起播放器。全屏电台页挂在 `Page::Reader` 的整屏阅读器上，
    /// 只清 `player_open` 不会让它消失——还要退回电台列表（迷你播放器留在底部继续播）。
    pub fn collapse_live(&mut self, cx: &mut Context<Self>) {
        *self.ui.player_open_mut() = false;
        if self.ui.page() == Page::Reader {
            self.go(Page::Radio, cx);
        }
        cx.notify();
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
            live.lyrics.clear();
            live.lyrics_synced = false;
            live.lyrics_for.clear();
            live.lyrics_loading = false;
            live.lyrics_versions.clear();
            live.lyrics_version = 0;
            live.lyrics_search_open = false;
            live.lyrics_searching = false;
            live.lyrics_search_miss = false;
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
                crate::task::net_pool().submit(move || {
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
                crate::task::net_pool().submit(move || {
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

    /// 直播播放页节目单加载失败后的重试：清掉失败态并立即重新拉取。
    pub fn retry_radio_schedule(&mut self, cx: &mut Context<Self>) {
        {
            let live = self.library.radio_live_mut();
            live.schedule = None;
            live.schedule_error.clear();
            live.schedule_loading = false;
            live.schedule_for.clear();
        }
        self.tick_radio(cx);
        cx.notify();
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

    /// 把某一版歌词应用到当前直播态（自动匹配、换一版、手动搜索共用）。
    pub fn apply_radio_lyrics_version(
        &mut self,
        versions: Vec<feed::RadioLyricsVersion>,
        idx: usize,
    ) {
        let live = self.library.radio_live_mut();
        live.lyrics_versions = versions;
        let picked = idx.min(live.lyrics_versions.len().saturating_sub(1));
        live.lyrics_version = picked;
        if let Some(v) = live.lyrics_versions.get(picked) {
            live.lyrics_synced = v.lyrics.synced;
            live.lyrics = v.lyrics.lines.clone();
        } else {
            live.lyrics_synced = false;
            live.lyrics.clear();
        }
    }

    /// 歌词面板「换一版」：在当前曲目的全部匹配版本间循环。
    pub fn next_radio_lyrics_version(&mut self, cx: &mut Context<Self>) {
        let total = self.library.radio_live().lyrics_versions.len();
        if total <= 1 {
            self.toast("目前只有这一版歌词".to_string(), cx);
            return;
        }
        let next = (self.library.radio_live().lyrics_version + 1) % total;
        let versions = self.library.radio_live().lyrics_versions.clone();
        self.apply_radio_lyrics_version(versions, next);
        cx.notify();
    }

    /// 歌词面板「搜歌词」：展开/收起手动搜索输入框。
    pub fn toggle_radio_lyrics_search(&mut self, cx: &mut Context<Self>) {
        let open = !self.library.radio_live().lyrics_search_open;
        {
            let live = self.library.radio_live_mut();
            live.lyrics_search_open = open;
            live.lyrics_search_miss = false;
        }
        if open {
            *self.ui.field_focus_mut() = Some(crate::form::Field::LyricQ);
        }
        cx.notify();
    }

    /// 歌词面板手动搜索：按关键词向 LRCLIB 请求全部版本，结果回包后替换当前版本列表。
    pub fn search_radio_lyrics(&mut self, cx: &mut Context<Self>) {
        let query = self.ui.lyrics_q().trim().to_string();
        if query.is_empty() {
            self.toast("先输入歌名、艺人或关键词".to_string(), cx);
            return;
        }
        {
            let live = self.library.radio_live_mut();
            live.lyrics_searching = true;
            live.lyrics_search_miss = false;
        }
        let tx = self.rt.bus().sender();
        let q = query.clone();
        crate::task::net_pool().submit(move || {
            let versions = feed::search_lyrics(&q);
            let _ = tx.send(AppEvent::RadioLyricsSearch { query: q, versions });
        });
        cx.notify();
    }

    /// 电台会话被别的播放替换时清掉直播态（保留函数名给播放路径调用）。
    pub fn reset_radio_live(&mut self) {
        let live = self.library.radio_live_mut();
        *live = RadioLiveState::default();
    }

    /// 当前在播曲目。
    pub fn radio_now(&self) -> Option<RadioNowPlaying> {
        self.library.radio_live().now.clone()
    }
}
