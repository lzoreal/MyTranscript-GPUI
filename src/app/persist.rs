use crate::app::*;
use crate::data::Episode;
use crate::state::prefs::Prefs;
use crate::store;
impl AppState {
    /// 把存档里的状态搬回来（进场时只做一次）。
    pub fn restore(&mut self) {
        let Some(saved) = store::load() else { return };
        self.library.favorites = saved.favorites.iter().cloned().collect();
        self.library.playlists = saved.playlists.clone();
        self.library.bookmarks = saved.bookmarks.clone();
        self.library.videos = saved.videos.clone();
        self.library.downloaded = saved.downloaded.iter().cloned().collect();
        if !saved.subscribed.is_empty() {
            self.library.subscribed = saved.subscribed.iter().cloned().collect();
        }
        self.prefs = Prefs::from_saved(&saved);
        self.rt.audio.set_speed(self.prefs.speed);
        self.library.radio_favs = saved.radio_favs.clone();
        self.library.my_stations = saved.my_stations.clone();
        self.library.intensive = saved.intensive.clone();
        self.library.custom = saved.custom.clone();
        self.library.listen_log = saved.listen_log.clone();
        self.sync_custom_episodes();
        crate::audio::set_proxy(&self.prefs.proxy);
        if !saved.queue.is_empty() {
            let q: Vec<Episode> = saved
                .queue
                .iter()
                .filter_map(|id| self.library.episodes.iter().find(|e| &e.id == id).cloned())
                .collect();
            if !q.is_empty() {
                self.library.current = q
                    .iter()
                    .position(|e| e.id == saved.last_id)
                    .unwrap_or(0)
                    .min(q.len() - 1);
                self.library.queue = q;
                self.library.elapsed = if saved.remember { saved.last_pos } else { 0. };
            }
        }
        for n in saved.notes.iter().rev() {
            if self
                .library
                .notes
                .iter()
                .any(|x| x.title == n.title && x.body == n.body)
            {
                continue;
            }
            self.library.notes.push(NoteItem {
                title: n.title.clone(),
                body: n.body.clone(),
                show: n.show.clone(),
                at: n.at.clone(),
            });
        }
        self.rt.saved = saved;
        if let Some(ep) = self.current_episode().cloned() {
            self.load_doc_for(&ep);
        }
    }

    /// 落盘：只存 id，不存整集。
    pub fn save(&mut self) {
        // 任何 MYT_* 注入（截图/验收）都只影响本次渲染，绝不写回存档，免得污染真实状态
        if std::env::vars_os().any(|(k, _)| k.to_string_lossy().starts_with("MYT_")) {
            return;
        }
        // 收听流水：这一段（同一集、同一播放位置）只记一次，增量 >= 15 秒才落
        if let Some(ep) = self.current_episode().cloned() {
            let pos = self.library.elapsed as u32;
            if pos >= 15 {
                let fresh = match &self.rt.log_seen {
                    Some((id, last)) => id != &ep.id || pos.saturating_sub(*last) >= 15,
                    None => true,
                };
                if fresh {
                    let delta = match &self.rt.log_seen {
                        Some((id, last)) if id == &ep.id => pos.saturating_sub(*last),
                        _ => pos,
                    };
                    if delta >= 5 {
                        let ms = std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_millis() as u64)
                            .unwrap_or(0);
                        self.library
                            .listen_log
                            .push((ms, delta, ep.slug.clone(), ep.id.clone()));
                        if self.library.listen_log.len() > 600 {
                            let cut = self.library.listen_log.len() - 600;
                            self.library.listen_log.drain(0..cut);
                        }
                    }
                    self.rt.log_seen = Some((ep.id.clone(), pos));
                }
            }
        }
        let mut saved = store::Saved {
            v: store::SCHEMA,
            favorites: self.library.favorites.iter().cloned().collect(),
            bookmarks: self.library.bookmarks.clone(),
            videos: self.library.videos.clone(),
            video_pos: {
                let mut v = self.rt.saved.video_pos.clone();
                if let Some((path, _)) = self.library.videos.get(self.library.video_i) {
                    if self.rt.vid_dur > 1. && !self.rt.vid_playing && !path.is_empty() {
                        let secs = self.rt.audio.shared.pos() as f32;
                        if let Some(slot) = v.iter_mut().find(|(p, _)| p == path) {
                            slot.1 = secs;
                        } else if secs > 1. {
                            v.push((path.clone(), secs));
                        }
                    }
                }
                self.rt.saved.video_pos = v.clone();
                v
            },
            subscribed: self.library.subscribed.iter().cloned().collect(),
            downloaded: self.library.downloaded.iter().cloned().collect(),
            queue: self.library.queue.iter().map(|e| e.id.clone()).collect(),
            progress: self
                .library
                .queue
                .iter()
                .enumerate()
                .map(|(i, e)| {
                    (
                        e.id.clone(),
                        if i == self.library.current {
                            self.library.elapsed
                        } else {
                            0.
                        },
                    )
                })
                .filter(|(_, v)| *v > 1.)
                .collect(),
            playlists: self.library.playlists.clone(),
            cue_favs: self.library.cue_favs.clone(),
            notes: self
                .library
                .notes
                .iter()
                .map(|n| store::NoteSaved {
                    title: n.title.clone(),
                    body: n.body.clone(),
                    show: n.show.clone(),
                    at: n.at.clone(),
                })
                .collect(),
            page: "home".into(),
            radio_favs: self.library.radio_favs.clone(),
            my_stations: self.library.my_stations.clone(),
            intensive: self.library.intensive.clone(),
            custom: self.library.custom.clone(),
            listen_log: self.library.listen_log.clone(),
            last_id: self
                .current_episode()
                .map(|e| e.id.clone())
                .unwrap_or_default(),
            last_pos: self.library.elapsed,
            ..store::Saved::default()
        };
        self.prefs.fill_saved(&mut saved);
        if self.rt.graph_env_forced {
            saved.skip_silence = false;
            saved.loudness = false;
        }
        if let Err(e) = store::save(&saved) {
            crate::log_error!("store", "写档失败：{e}");
            return;
        }
        crate::log_debug!("store", "写档完成");
        self.rt.saved = saved;
        self.rt.last_save = std::time::Instant::now();
    }
}
