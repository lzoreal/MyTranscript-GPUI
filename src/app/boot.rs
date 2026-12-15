use crate::app::*;
use crate::theme::Kind;
impl AppState {
    /// 截图/验收用：用环境变量直接落到某个页面、主题或播放器状态。
    pub(crate) fn apply_env_defaults(&mut self) {
        // 截图/自动化验收用的文本框与阅读参数注入
        for (k, slot) in [
            ("MYT_AI_BASE", 0usize),
            ("MYT_AI_KEY", 1),
            ("MYT_AI_MODEL", 8),
            ("MYT_PROXY", 2),
            ("MYT_CSS", 3),
            ("MYT_HTML", 4),
            ("MYT_REGION", 5),
            ("MYT_TNAME", 6),
            ("MYT_TMOBILE", 7),
        ] {
            if let Ok(v) = std::env::var(k) {
                let v = v.replace("\\n", "\n");
                match slot {
                    0 => self.prefs.ai_base = v,
                    1 => self.prefs.ai_key = v,
                    2 => {
                        self.prefs.proxy = v.clone();
                        crate::audio::set_proxy(&v);
                    }
                    3 => self.prefs.css_override = v,
                    4 => self.prefs.html_override = v,
                    5 => self.prefs.region_json = v,
                    6 => self.prefs.theme_name = v,
                    8 => self.prefs.ai_model = v,
                    _ => self.prefs.theme_mobile = v,
                }
            }
        }
        if let Ok(v) = std::env::var("MYT_FIELD") {
            if let Some(f) = crate::form::Field::from_key(&v) {
                self.ui.field_focus = Some(f);
                let n = crate::form::utf16_len(self.field_value(f));
                self.ui.field_sel = (n, n);
                if let Ok(sel) = std::env::var("MYT_SEL") {
                    let p: Vec<usize> = sel
                        .split(',')
                        .filter_map(|x| x.trim().parse().ok())
                        .collect();
                    if p.len() == 2 {
                        let a = p[0].min(n);
                        let b = p[1].min(n).max(a);
                        self.ui.field_sel = (a, b);
                    }
                }
            }
        }

        if std::env::var("MYT_MODE")
            .map(|v| v == "sentence")
            .unwrap_or(false)
        {
            self.prefs.word_mode = false;
        }
        if let Ok(v) = std::env::var("MYT_READER") {
            let parts: Vec<f32> = v.split(',').filter_map(|p| p.trim().parse().ok()).collect();
            if parts.len() == 5 {
                self.prefs.reader_scale = parts[0];
                self.prefs.reader_lh = parts[1];
                self.prefs.reader_w = parts[2];
                self.prefs.reader_gap = parts[3];
                self.prefs.reader_pending = parts[4];
            }
        }

        if let Ok(page) = std::env::var("MYT_PAGE") {
            self.ui.page = match page.as_str() {
                "library" => Page::Library,
                "show" => Page::Show,
                "files" => Page::LocalFiles,
                "downloads" => Page::Downloads,
                "inbox" => Page::Inbox,
                "discover" => Page::Discover,
                "radio" => Page::Radio,
                "search" => Page::Search,
                "queue" => Page::Queue,
                "history" => Page::History,
                "stats" => Page::Stats,
                "favorites" => Page::Favorites,
                "bookmarks" => Page::Bookmarks,
                "video" => Page::Video,
                "notes" => Page::Notes,
                "modes" | "listening" => Page::Modes,
                "subs" => Page::Subs,
                "excerpts" | "distill" => Page::Excerpts,
                "bites" | "soundbite" => Page::Bites,
                "settings" => Page::Settings,
                "episode" => Page::Episode,
                "reader" => Page::Reader,
                _ => Page::Home,
            };
        }
        if let Ok(slug) = std::env::var("MYT_SHOW") {
            self.library.show_slug = slug;
        }
        // 视频页：验收/自动化时可以直接点名本地文件（真壳是本地文件页导入）
        if let Ok(v) = std::env::var("MYT_VIDEO") {
            if !v.trim().is_empty() {
                let name = std::path::Path::new(&v)
                    .file_name()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_else(|| v.clone());
                if !self.library.videos.iter().any(|(p, _)| p == &v) {
                    self.library.videos.push((v, name));
                }
                self.library.video_i = self.library.videos.len() - 1;
                if self.ui.page == Page::Video {
                    self.rt.autoplay_video = true;
                }
            }
        }
        if let Ok(id) = std::env::var("MYT_THEME") {
            // MYT_THEME 既收基础主题 id，也收包 id（含 ct-pack- 前缀）
            let pack = crate::theme::Pack::from_id(&id);
            if pack == crate::theme::Pack::None {
                // 环境里点名基础主题时，要把存档里的包清掉，否则会残留上次的包
                self.prefs.kind = Kind::from_id(&id);
                self.prefs.pack = crate::theme::Pack::None;
            } else {
                self.prefs.pack = pack;
            }
        }
        if let Ok(id) = std::env::var("MYT_PACK") {
            self.prefs.pack = crate::theme::Pack::from_id(&id);
        }
        if std::env::var("MYT_PLAYER").is_ok() {
            self.ui.player_open = true;
            self.library.playing = true;
        }
        if std::env::var("MYT_BILINGUAL").is_ok() {
            self.prefs.bilingual = true;
        }
        if std::env::var("MYT_SKIPSILENCE").is_ok() {
            self.prefs.skip_silence = true;
            self.rt.graph_env_forced = true;
        }
        if std::env::var("MYT_LOUD").is_ok() {
            self.prefs.loudness = true;
            self.rt.graph_env_forced = true;
        }
        if let Ok(off) = std::env::var("MYT_OFF") {
            self.prefs.off_modules = off
                .split(',')
                .map(|x| x.trim().to_string())
                .filter(|x| !x.is_empty())
                .collect();
        }
        if let Ok(sec) = std::env::var("MYT_SEC") {
            self.ui.set_sec = sec.parse().unwrap_or(0);
        }
        if std::env::var("MYT_NOCHAP").is_ok() {
            self.rt.no_chapters = true;
        }
        if std::env::var("MYT_NOTEOPEN").is_ok() {
            self.ui.note_show_open = true;
        }
        if let Ok(sheet) = std::env::var("MYT_SHEET") {
            self.ui.sheet = Some(match sheet.as_str() {
                "chapters" => Sheet::Chapters,
                "queue" => Sheet::Queue,
                "speed" => Sheet::Speed,
                "downloads" => Sheet::Downloads,
                "builtin" => Sheet::Builtin,
                "radioq" => Sheet::RadioQ,
                "noteshows" => Sheet::NoteShow,
                "addstation" => Sheet::AddStation,
                "tools" => Sheet::Tools,
                "intensive" => Sheet::Intensive,
                "type" => Sheet::Type,
                "playlist" => Sheet::AddPlaylist,
                _ => Sheet::AddRss,
            });
        }
        if std::env::var("MYT_SIDEBAR")
            .map(|v| v == "0")
            .unwrap_or(false)
        {
            self.prefs.sidebar = false;
        }
        // 自动翻译的验收注入：开开关、指定引擎，或在启动时真发一次「测试翻译」
        if std::env::var("MYT_TR_ON").is_ok() {
            self.prefs.translate_auto = true;
        }
        if let Ok(e) = std::env::var("MYT_TR_ENGINE") {
            if !e.is_empty() {
                self.prefs.tr_engine = e;
            }
        }
        if std::env::var("MYT_TR_TEST").is_ok() {
            self.rt.tr_autotest = true;
        }
        if std::env::var("MYT_ASR_TEST").is_ok() {
            self.rt.asr_autotest = true;
        }
        if let Ok(q) = std::env::var("MYT_RADIOQ") {
            self.library.radio_q = q.clone();
            self.ui.radio_tab = 5;
            self.library.radio_key = format!("q:{q}");
            self.library.radio_rows =
                crate::feed::fetch_radio_url(&crate::feed::radio_search_url(&q));
        }
        if let Ok(t) = std::env::var("MYT_RADIOTAB") {
            if let Ok(n) = t.parse::<u8>() {
                self.ui.radio_tab = n.min(5);
                // 截图/自动化：直接预拉对应目录（真实点击走 radio_load）
                match self.ui.radio_tab {
                    1 => {
                        self.library.radio_key = "cn".into();
                        self.library.radio_rows =
                            crate::feed::fetch_radio_url(&crate::feed::radio_country_url("CN"));
                    }
                    2 => {
                        self.library.radio_key = format!("tag:{}", self.library.radio_tag);
                        self.library.radio_rows = crate::feed::fetch_radio_url(
                            &crate::feed::radio_tag_url(&self.library.radio_tag),
                        );
                    }
                    _ => {}
                }
            }
        }
        if let Ok(q) = std::env::var("MYT_QUERY") {
            self.ui.query = q;
        }
        if let Ok(v) = std::env::var("MYT_DISCTAB") {
            // 截图/门禁用：0 本站 / 1 在线搜索 / 2 分类榜
            if let Ok(n) = v.parse::<u8>() {
                self.ui.disc_tab = n.min(2);
            }
        }
        if let Ok(q) = std::env::var("MYT_DISCQ") {
            // 截图/门禁用：预填发现页关键词并立刻真检索
            if !q.trim().is_empty() {
                self.ui.disc_q = q.trim().to_string();
                self.rt.feed.run_search(q.trim());
            }
        }
        if let Ok(at) = std::env::var("MYT_AT") {
            if let Ok(secs) = at.parse::<f32>() {
                self.library.elapsed = secs;
            }
        }
        // 截图/自动化用：`MYT_PAUSE=1` 起来就停在当前句，不自动播。
        // 练习/复习这类「作答期间当前句不能变」的验收靠它——句子一走远，
        // 练习的 key 就换了（真壳同款口径），题会被当成换句重建。
        if std::env::var("MYT_PAUSE").is_ok() {
            self.library.playing = false;
            self.rt.audio.pause();
        }
        // 开场就把当前这集的文字稿挂上（有缓存则同步，没有则后台拉）
        if let Some(ep) = self.current_episode().cloned() {
            self.load_doc_for(&ep);
        }
        // `media/` 是离线事实来源：「下载管理」按实际文件列，重启也不丢
        self.refresh_media();
        if std::env::var("MYT_PLAYER").is_ok() {
            self.play_current();
        }
        // 截图/自动化用：起来就把当前这一集整集下载一遍（验收下载链路，不用手点）。
        if std::env::var("MYT_DL_TEST").is_ok() {
            if let Some(ep) = self.current_episode().map(|e| e.id.clone()) {
                self.rt.dl_want = Some(ep);
            }
        }
        if std::env::var("MYT_BITE_TEST").is_ok() {
            self.rt.bite_want = true;
        }
        // 截图/自动化用：文字稿到位后生成第 N 句的金句卡并开预览（验收 1080×1350 卡面）。
        if let Ok(v) = std::env::var("MYT_QUOTE") {
            self.rt.quote_demo = Some(v.parse().unwrap_or(0));
        }
        if let Ok(tab) = std::env::var("MYT_TAB") {
            if let Ok(t) = tab.parse::<usize>() {
                self.ui.tab = t;
            }
        }
    }
}
