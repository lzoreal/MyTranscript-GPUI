use crate::app::*;
use crate::data::Episode;
use crate::state::prefs::Prefs;
use crate::store;
impl AppState {
    /// 把存档里的状态搬回来（进场时只做一次）。
    pub fn restore(&mut self) {
        let Some(saved) = store::load() else { return };
        self.restore_from(saved);
    }

    /// 用一份内存里的存档重建运行时与界面状态（启动恢复、文件同步共用）。
    pub(crate) fn restore_from(&mut self, saved: store::Saved) {
        *self.library.favorites_mut() = saved.favorites.iter().cloned().collect();
        *self.library.playlists_mut() = saved.playlists.clone();
        *self.library.rules_mut() = saved.rules.clone();
        *self.library.show_groups_mut() = saved.show_groups.clone();
        *self.library.bookmarks_mut() = saved.bookmarks.clone();
        *self.library.excerpts_mut() = saved.excerpts.clone();
        *self.library.bites_mut() = saved.bites.clone();
        *self.library.videos_mut() = saved.videos.clone();
        // 收藏的句子：以前只写不读，重启后「收藏的句子」列表是空的（存了但看不见）。
        *self.library.cue_favs_mut() = saved.cue_favs.clone();
        // 收听进度：把存档里的每集进度回灌「继续收听」用的进度表（只收听过、未播完的）。
        // 以前不回灌是因为首启种子要维持固定演示进度；现在首启是空库，真实进度就该显示出来。
        let mut progress_seed: Vec<(String, f32)> = Vec::new();
        for p in saved.progress.iter() {
            let Some(ep) = self.library.episodes().iter().find(|e| e.id == p.id) else {
                continue;
            };
            if ep.seconds == 0 {
                continue;
            }
            let frac = (p.pos / ep.seconds as f32).clamp(0., 1.);
            if frac > 0.001 && frac < 0.995 {
                progress_seed.push((ep.id.clone(), frac));
            }
        }
        *self.library.progress_seed_mut() = progress_seed.clone();
        *self.library.continued_mut() = progress_seed;
        *self.library.downloaded_mut() = saved.downloaded.iter().cloned().collect();
        // 订阅集合按存档恢复：空集合也是用户明确状态（退订光了），
        // 不能再拿任何首启种子去覆盖。
        if saved.subscribed_explicit || !saved.subscribed.is_empty() {
            *self.library.subscribed_mut() = saved.subscribed.iter().cloned().collect();
        }
        *self.library.show_prefs_mut() = saved
            .show_prefs
            .iter()
            .map(|(k, v)| (k.clone(), v.clone().normalized()))
            .collect();
        *self.library.ad_edits_mut() = saved.ad_edits.clone();
        *self.library.speaker_names_mut() = saved.speaker_names.clone();
        self.ui
            .set_radio(saved.radio_label.clone(), saved.radio_segs.clone());
        self.prefs = Prefs::from_saved(&saved);
        // 旧版单槽 css_override 自动迁进主题库（迁完清空旧字段）。
        self.migrate_legacy_css();
        self.migrate_theme_pair();
        // 设置页「减弱动效」随存档回灌（与环境变量取或），必须在首帧渲染前落进 motion 的进程级状态。
        crate::motion::set_reduced_motion(self.prefs.reduced_motion());
        crate::ui::set_font_scale(self.prefs.font_scale());
        self.rt.audio().set_speed(self.prefs.speed());
        self.rt
            .audio()
            .set_preserve_pitch(self.prefs.preserve_pitch());
        *self.library.radio_favs_mut() = saved.radio_favs.clone();
        *self.library.my_stations_mut() = saved.my_stations.clone();
        *self.library.intensive_mut() = saved.intensive.clone();
        *self.library.intensive_collapsed_mut() = saved.intensive_collapsed;
        *self.library.study_mut() = saved.study.clone();
        self.library.study_mut().normalize();
        // 学习缓存与问答线程在独立文件里（`study-cache.json`，见 `mt-core::study_store`）
        *self.library.study_store_mut() = store::study_load();
        self.import_legacy_vocab();
        *self.library.custom_mut() = saved.custom.clone();
        *self.library.local_files_mut() = saved.local_files.clone();
        *self.library.listen_log_mut() = saved.listen_log.clone();
        // 6h 内加载过的完整 feed 直接回灌会话单集表：重启后节目页不再重复拉一遍。
        *self.rt.show_feeds_mut() = store::show_feeds_load_fresh();
        self.sync_custom_episodes();
        self.rt.audio().set_proxy(self.prefs.proxy());
        // 存档存在就按存档恢复队列；空队列也是用户的明确状态（清空队列后重启
        // 不该被首启种子重新塞回 6 集），否则底栏的空闲态永远回不去。
        let q: Vec<Episode> = saved
            .queue
            .iter()
            .filter_map(|id| {
                self.library
                    .episodes()
                    .iter()
                    .find(|e| &e.id == id)
                    .cloned()
            })
            .collect();
        if !q.is_empty() {
            *self.library.current_mut() = q
                .iter()
                .position(|e| e.id == saved.last_id)
                .unwrap_or(0)
                .min(q.len() - 1);
            *self.library.queue_mut() = q;
            *self.library.elapsed_mut() = if saved.remember { saved.last_pos } else { 0. };
        } else {
            *self.library.current_mut() = 0;
            *self.library.queue_mut() = Vec::new();
            *self.library.elapsed_mut() = 0.;
        }
        for n in saved.notes.iter().rev() {
            if self
                .library
                .notes()
                .iter()
                .any(|x| x.title == n.title && x.body == n.body)
            {
                continue;
            }
            self.library.notes_mut().push(NoteItem {
                title: n.title.clone(),
                body: n.body.clone(),
                show: n.show.clone(),
                at: n.at.clone(),
            });
        }
        *self.rt.saved_mut() = saved;
        if let Some(ep) = self.current_episode().cloned() {
            self.load_doc_for(&ep);
        }
    }

    /// 后台落盘完整 feed 缓存（独立文件，不碰 state.json；注入验收模式沿用写档许可）。
    pub(crate) fn cache_show_feed(&self, slug: &str, eps: &[Episode]) {
        if !write_allowed() || crate::probe::on("MYT_DESKTOP_WP") {
            return;
        }
        let slug = slug.to_string();
        let eps = eps.to_vec();
        crate::task::pool().submit(move || {
            if let Err(e) = crate::store::show_feed_save(&slug, &eps) {
                crate::log_debug!("store", "show-feeds 缓存写入失败：{e}");
            }
        });
    }

    /// 老生词本（`vocab.json`）并进存档里的 `study`。只在升级时跑一次，导入后文件改名保留。
    fn import_legacy_vocab(&mut self) {
        let n = crate::word::import_legacy_vocab(self.library.study_mut());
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
        // 桌面壁纸进程只读同步文件，绝不能覆盖主进程写的 state.json。
        if !write_allowed() || crate::probe::on("MYT_DESKTOP_WP") {
            return;
        }
        // 收听流水：这一段（同一集、同一播放位置）只记一次，增量 >= 15 秒才落
        if let Some(ep) = self.current_episode().cloned() {
            let pos = self.library.elapsed() as u32;
            if pos >= 15 {
                let fresh = match &self.rt.log_seen() {
                    Some((id, last)) => id != &ep.id || pos.saturating_sub(*last) >= 15,
                    None => true,
                };
                if fresh {
                    let delta = match &self.rt.log_seen() {
                        Some((id, last)) if id == &ep.id => pos.saturating_sub(*last),
                        _ => pos,
                    };
                    if delta >= 5 {
                        let ms = std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_millis() as u64)
                            .unwrap_or(0);
                        self.library.listen_log_mut().push(store::ListenEntry {
                            at: ms,
                            secs: delta,
                            show: ep.slug.clone(),
                            ep: ep.id.clone(),
                        });
                        if self.library.listen_log().len() > 600 {
                            let cut = self.library.listen_log().len() - 600;
                            self.library.listen_log_mut().drain(0..cut);
                        }
                    }
                    *self.rt.log_seen_mut() = Some((ep.id.clone(), pos));
                }
            }
        }
        let base = store::Saved::default();
        let mut saved = store::Saved {
            v: store::SCHEMA,
            favorites: self.library.favorites().iter().cloned().collect(),
            inbox: self.rt.saved().inbox.clone(),
            bookmarks: self.library.bookmarks().clone(),
            excerpts: self.library.excerpts().clone(),
            bites: self.library.bites().clone(),
            videos: self.library.videos().clone(),
            video_pos: {
                let mut v = self.rt.saved().video_pos.clone();
                if let Some(item) = self.library.videos().get(self.library.video_i())
                    && self.rt.vid_dur() > 1.
                    && !self.rt.vid_playing()
                    && !item.path.is_empty()
                {
                    let secs = self.rt.audio().shared.pos() as f32;
                    if let Some(slot) = v.iter_mut().find(|x| x.id == item.path) {
                        slot.pos = secs;
                    } else if secs > 1. {
                        v.push(store::PosItem {
                            id: item.path.clone(),
                            pos: secs,
                        });
                    }
                }
                self.rt.saved_mut().video_pos = v.clone();
                v
            },
            subscribed: self.library.subscribed().iter().cloned().collect(),
            subscribed_explicit: true,
            show_prefs: self.library.show_prefs().clone(),
            ad_edits: self.library.ad_edits().clone(),
            speaker_names: self.library.speaker_names().clone(),
            radio_label: self.ui.radio_label().clone(),
            radio_segs: self.ui.radio_segs().clone(),
            downloaded: self.library.downloaded().iter().cloned().collect(),
            queue: self.library.queue().iter().map(|e| e.id.clone()).collect(),
            // 和 `video_pos` 同一套规矩：在**上一份档**的基础上只改这一集，
            // 不把没在队列里的历史进度抹掉（以前是就地重建，老档的进度第一次存盘就没了）。
            progress: {
                let mut v = self.rt.saved().progress.clone();
                if let Some(ep) = self.library.current_episode() {
                    let pos = self.library.elapsed();
                    if pos > 1. {
                        if let Some(slot) = v.iter_mut().find(|p| p.id == ep.id) {
                            slot.pos = pos;
                        } else {
                            v.push(store::PosItem {
                                id: ep.id.clone(),
                                pos,
                            });
                        }
                    }
                }
                self.rt.saved_mut().progress = v.clone();
                v
            },
            playlists: self.library.playlists().clone(),
            rules: self.library.rules().clone(),
            show_groups: self.library.show_groups().clone(),
            cue_favs: self.library.cue_favs().clone(),
            notes: self
                .library
                .notes()
                .iter()
                .map(|n| store::NoteSaved {
                    title: n.title.clone(),
                    body: n.body.clone(),
                    show: n.show.clone(),
                    at: n.at.clone(),
                })
                .collect(),
            page: "home".into(),
            radio_favs: self.library.radio_favs().clone(),
            my_stations: self.library.my_stations().clone(),
            intensive: self.library.intensive().clone(),
            intensive_collapsed: self.library.intensive_collapsed(),
            study: self.library.study().clone(),
            custom: self.library.custom().clone(),
            listen_log: self.library.listen_log().clone(),
            local_files: self.library.local_files().clone(),
            last_id: self
                .current_episode()
                .map(|e| e.id.clone())
                .unwrap_or_default(),
            last_pos: self.library.elapsed(),
            // 以下字段由 prefs.fill_saved 覆盖；显式列出，新增 Saved 字段时这里会编译报错，
            // 避免新增字段静默落到 Default 而没人接管映射。
            kind: base.kind,
            pack: base.pack,
            speed: base.speed,
            sleep_min: base.sleep_min,
            font_size: base.font_size,
            bilingual: base.bilingual,
            word_mode: base.word_mode,
            study_lang: base.study_lang,
            translate_auto: base.translate_auto,
            tr_engine: base.tr_engine,
            tr_target: base.tr_target,
            tr_endpoint: base.tr_endpoint,
            tr_key: base.tr_key,
            tr_region: base.tr_region,
            tr_model: base.tr_model,
            asr_model: base.asr_model,
            subtitles_on: base.subtitles_on,
            sidebar: base.sidebar,
            reduced_motion: base.reduced_motion,
            high_contrast: base.high_contrast,
            eink: base.eink,
            font_scale: base.font_scale,
            global_hotkeys: base.global_hotkeys,
            preserve_pitch: base.preserve_pitch,
            mode: base.mode,
            station: base.station,
            auto_next: base.auto_next,
            remember: base.remember,
            lang: base.lang,
            queue_order: base.queue_order,
            vol_cap: base.vol_cap,
            skip_ads: base.skip_ads,
            advance_secs: base.advance_secs,
            cont_mode: base.cont_mode,
            sleep_episode: base.sleep_episode,
            sleep_chapter: base.sleep_chapter,
            single_stream: base.single_stream,
            skip_level: base.skip_level,
            skip_chapter_ads: base.skip_chapter_ads,
            skip_silence: base.skip_silence,
            loudness: base.loudness,
            off_modules: base.off_modules,
            nav_hidden: base.nav_hidden,
            sidebar_order: base.sidebar_order,
            auto_refresh_h: base.auto_refresh_h,
            auto_download: base.auto_download,
            auto_download_count: base.auto_download_count,
            auto_delete_played: base.auto_delete_played,
            auto_delete_not_in_queue: base.auto_delete_not_in_queue,
            auto_keep_favorites: base.auto_keep_favorites,
            auto_cap_mb: base.auto_cap_mb,
            auto_notify: base.auto_notify,
            last_refresh_at: base.last_refresh_at,
            reader_scale: base.reader_scale,
            reader_lh: base.reader_lh,
            reader_w: base.reader_w,
            reader_gap: base.reader_gap,
            reader_pending: base.reader_pending,
            reader_ls: base.reader_ls,
            rd_segment: base.rd_segment,
            ai_key: base.ai_key,
            ai_base: base.ai_base,
            ai_model: base.ai_model,
            ai_provider: base.ai_provider,
            proxy: base.proxy,
            css_override: base.css_override,
            theme_name: base.theme_name,
            theme_mobile: base.theme_mobile,
            skeleton: base.skeleton,
            html_override: base.html_override,
            region_json: base.region_json,
            theme_library: base.theme_library,
        };
        self.prefs.fill_saved(&mut saved);
        if self.rt.graph_env_forced() {
            saved.skip_silence = false;
            saved.loudness = false;
        }
        // 写盘走单通道后台队列（`app::writer`）：一次 state.json 序列化 + 原子 rename 在 i5
        // 上要 8–12ms，每 5s 在主线程做一次就是一个稳定的卡顿点（点按钮的帧会正好撞上）。
        // 队列每类只留最新一份，所以「上一轮还没写完」不再是「跳过本轮」，而是被这一轮覆盖。
        self.rt.writer().push_state(saved.clone());
        *self.rt.saved_mut() = saved;
        *self.rt.last_save_mut() = std::time::Instant::now();
    }

    /// 学习缓存 / 问答线程落盘：独立文件，走**同一个**写通道（`app::writer`）。
    ///
    /// 与 `state.json` 共用一条队列的好处：不会出现两份文件各自的 tmp→rename 互相踩，
    /// 而且「队列每类只留最新一份」保证了断点不会像旧的异步门闩那样永远停在第 1 块。
    /// 关窗前 [`flush_store`](Self::flush_store) 会把队列排空。
    pub fn study_save(&mut self) {
        if !write_allowed() {
            return;
        }
        self.rt.writer().push_study(self.library.study_store());
    }

    /// 系统关窗（Alt+F4 / 任务栏关闭）：把最后不足一个保存周期的进度与设置写进去再排空。
    pub fn persist_before_exit(&mut self) {
        self.save();
        self.flush_store();
        crate::services::plugins::shutdown();
    }

    /// 自绘关闭按钮：先入队最新状态、再等写通道排空，最后退出。
    pub fn save_and_quit(&mut self, cx: &mut Context<Self>) {
        self.persist_before_exit();
        cx.quit();
    }

    /// 等写通道排空（关窗路径调用；最多 1.5s，超时只留日志不阻塞退出）。
    pub fn flush_store(&self) -> bool {
        self.rt
            .writer()
            .flush(std::time::Duration::from_millis(1500))
    }
}

/// 写档许可：注入模式（任何 `MYT_*` 截图开关）默认不写档，避免污染用户存档；
/// `MYT_WRITE=1` 是验收专用开关，配合 `MYT_STATE_DIR` 把靶子挪到临时目录。
pub fn write_allowed() -> bool {
    let force_write = crate::probe::var("MYT_WRITE")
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
