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
        self.library.excerpts = saved.excerpts.clone();
        self.library.bites = saved.bites.clone();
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
        self.library.study = saved.study.clone();
        self.library.study.normalize();
        // 学习缓存与问答线程在独立文件里（`study-cache.json`，见 `mt-core::study_store`）
        self.library.study_store = store::study_load();
        self.import_legacy_vocab();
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

    /// 老生词本（`vocab.json`）并进存档里的 `study`。只在升级时跑一次，导入后文件改名保留。
    fn import_legacy_vocab(&mut self) {
        let n = crate::word::import_legacy_vocab(&mut self.library.study);
        if n > 0 {
            crate::log_info!("study", "旧生词本导入 {n} 条");
        }
    }

    /// 落盘：只存 id，不存整集。
    pub fn save(&mut self) {
        // 只有「注入页/主题/浮层/查询」这类截图开关会污染状态；日志级别、几何打印是只读的，
        // 不能因为它们把写档一起关掉（否则 MYT_LOG=debug 下根本看不到写档耗时）。
        // `MYT_WRITE=1` 是验收专用：要验「点了按钮真的落盘」时，允许在注入模式下也写档，
        // 配合 `MYT_STATE_DIR` 指到临时目录，不会碰用户自己的存档。
        if !write_allowed() {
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
            excerpts: self.library.excerpts.clone(),
            bites: self.library.bites.clone(),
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
            study: self.library.study.clone(),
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
        let t0 = std::time::Instant::now();
        // 写盘放到后台：一次 state.json 序列化 + 原子 rename 在 i5 上要 8–12ms，
        // 每 5s 在主线程做一次就是一个稳定的卡顿点（点按钮的帧会正好撞上）。
        // 上一次还没写完就跳过这一轮，下一轮 5s 后照写；进度最多丢 5s。
        static SAVING: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
        if SAVING
            .compare_exchange(
                false,
                true,
                std::sync::atomic::Ordering::SeqCst,
                std::sync::atomic::Ordering::SeqCst,
            )
            .is_err()
        {
            crate::log_debug!("store", "上一轮写档未完成，跳过本轮");
            return;
        }
        let snapshot = saved.clone();
        std::thread::spawn(move || {
            let r = store::save(&snapshot);
            SAVING.store(false, std::sync::atomic::Ordering::SeqCst);
            match r {
                Ok(()) => crate::log_debug!("store", "写档完成 {}ms", t0.elapsed().as_millis()),
                Err(e) => crate::log_error!("store", "写档失败：{e}"),
            }
        });
        self.rt.saved = saved;
        self.rt.last_save = std::time::Instant::now();
    }

    /// 学习缓存 / 问答线程落盘：独立文件，**同步**写。
    ///
    /// 为什么不像 `state.json` 那样丢给后台线程：这份文件是「断点」，
    /// 每完成一块就要落一次；后台写 + 门闩会在「上一轮还没写完」时跳过本轮，
    /// 结果磁盘上永远停在第 1 块（真实踩过）。它只有几十 KB，同步写 1–2ms，
    /// 与真壳同步写 localStorage 同口径，不会成为帧成本。
    pub fn study_save(&mut self) {
        if !write_allowed() {
            return;
        }
        if let Err(e) = store::study_save(&self.library.study_store) {
            crate::log_error!("study", "缓存写档失败：{e}");
        }
    }
}

/// 写档许可：注入模式（任何 `MYT_*` 截图开关）默认不写档，避免污染用户存档；
/// `MYT_WRITE=1` 是验收专用开关，配合 `MYT_STATE_DIR` 把靶子挪到临时目录。
pub fn write_allowed() -> bool {
    let force_write = std::env::var("MYT_WRITE")
        .map(|v| v == "1")
        .unwrap_or(false);
    force_write
        || !std::env::vars_os().any(|(k, _)| {
            let k = k.to_string_lossy();
            k.starts_with("MYT_")
                && !matches!(
                    k.as_ref(),
                    "MYT_LOG" | "MYT_GEO" | "MYT_STATE" | "MYT_STATE_DIR" | "MYT_WRITE"
                )
        })
}
