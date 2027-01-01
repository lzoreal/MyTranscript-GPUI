use crate::app::*;
use crate::state::ui::ConfirmAction;
use crate::theme::Kind;
impl AppState {
    /// 截图/验收用：用环境变量直接落到某个页面、主题或播放器状态。
    pub(crate) fn apply_env_defaults(&mut self) {
        // 截图/自动化验收用的文本框与阅读参数注入
        let nl = |v: String| v.replace("\\n", "\n");
        if let Some(v) = crate::probe::var("MYT_AI_PROVIDER") {
            *self.prefs.ai_provider_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_AI_BASE") {
            *self.prefs.ai_base_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_AI_KEY") {
            *self.prefs.ai_key_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_AI_MODEL") {
            *self.prefs.ai_model_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_PROXY") {
            let v = nl(v);
            *self.prefs.proxy_mut() = v.clone();
            self.rt.audio().set_proxy(&v);
        }
        if let Some(v) = crate::probe::var("MYT_CSS") {
            *self.prefs.css_override_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_HTML") {
            *self.prefs.html_override_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_REGION") {
            *self.prefs.region_json_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_TNAME") {
            *self.prefs.theme_name_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_TMOBILE") {
            *self.prefs.theme_mobile_mut() = nl(v);
        }
        if let Some(v) = crate::probe::var("MYT_FIELD")
            && let Some(f) = crate::form::Field::from_key(&v)
        {
            *self.ui.field_focus_mut() = Some(f);
            let n = crate::form::utf16_len(self.field_value(f));
            *self.ui.field_sel_mut() = (n, n);
            if let Some(sel) = crate::probe::var("MYT_SEL") {
                let p: Vec<usize> = sel
                    .split(',')
                    .filter_map(|x| x.trim().parse().ok())
                    .collect();
                if p.len() == 2 {
                    let a = p[0].min(n);
                    let b = p[1].min(n).max(a);
                    *self.ui.field_sel_mut() = (a, b);
                }
            }
        }

        if crate::probe::var("MYT_MODE")
            .map(|v| v == "sentence")
            .unwrap_or(false)
        {
            *self.prefs.word_mode_mut() = false;
        }
        if let Some(v) = crate::probe::var("MYT_READER") {
            let parts: Vec<f32> = v.split(',').filter_map(|p| p.trim().parse().ok()).collect();
            if parts.len() == 5 {
                *self.prefs.reader_scale_mut() = parts[0];
                *self.prefs.reader_lh_mut() = parts[1];
                *self.prefs.reader_w_mut() = parts[2];
                *self.prefs.reader_gap_mut() = parts[3];
                *self.prefs.reader_pending_mut() = parts[4];
            }
        }

        if let Some(page) = crate::probe::var("MYT_PAGE") {
            *self.ui.page_mut() = match page.as_str() {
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
                "audio" => Page::Audio,
                _ => Page::Home,
            };
        }
        if let Some(slug) = crate::probe::var("MYT_SHOW") {
            *self.library.show_slug_mut() = slug;
        }
        // 单集页验收：MYT_EP=<id> 固定详情页展示哪一集；查不到即走「找不到这一集。」空态
        if let Some(id) = crate::probe::var("MYT_EP") {
            *self.ui.episode_preview_mut() = Some(id);
        }
        // 视频页：验收/自动化时可以直接点名本地文件（真壳是本地文件页导入）
        if let Some(v) = crate::probe::var("MYT_VIDEO")
            && !v.trim().is_empty()
        {
            let name = std::path::Path::new(&v)
                .file_name()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| v.clone());
            if !self.library.videos().iter().any(|x| x.path == v) {
                self.library
                    .videos_mut()
                    .push(crate::store::VideoItem { path: v, name });
            }
            *self.library.video_i_mut() = self.library.videos().len() - 1;
            if self.ui.page() == Page::Video {
                *self.rt.autoplay_video_mut() = true;
            }
        }
        if let Some(id) = crate::probe::var("MYT_THEME") {
            // MYT_THEME 既收基础主题 id，也收包 id（含 ct-pack- 前缀）
            let pack = crate::theme::Pack::from_id(&id);
            if pack == crate::theme::Pack::None {
                // 环境里点名基础主题时，要把存档里的包清掉，否则会残留上次的包
                *self.prefs.kind_mut() = Kind::from_id(&id);
                *self.prefs.pack_mut() = crate::theme::Pack::None;
            } else {
                *self.prefs.pack_mut() = pack;
            }
        }
        if let Some(id) = crate::probe::var("MYT_PACK") {
            *self.prefs.pack_mut() = crate::theme::Pack::from_id(&id);
        }
        if crate::probe::on("MYT_PLAYER") {
            *self.ui.player_open_mut() = true;
            *self.library.playing_mut() = true;
        }
        // 截图/自动化用：只把「正在播放」状态置真（不打开播放器覆盖层/阅读页），
        // 用来实拍首页在播卡歌词、定位按钮等外壳元素。
        if crate::probe::on("MYT_PLAYING") {
            *self.library.playing_mut() = true;
        }
        // 截图/自动化用：强制底部 dock 处于展开态。展开本来只由悬停触发，
        // 而 snap 工具发不出应用能收到的指针移动事件（AES-10 的展开态只能这样实拍）。
        if crate::probe::on("MYT_DOCK_OPEN") {
            *self.ui.poster_dock_open_mut() = true;
            *self.ui.poster_dock_shown_mut() = true;
            *self.ui.poster_dock_gen_mut() = 1;
        }
        if crate::probe::on("MYT_BILINGUAL") {
            *self.prefs.bilingual_mut() = true;
        }
        if crate::probe::on("MYT_SKIPSILENCE") {
            *self.prefs.skip_silence_mut() = true;
            *self.rt.graph_env_forced_mut() = true;
        }
        if crate::probe::on("MYT_LOUD") {
            *self.prefs.loudness_mut() = true;
            *self.rt.graph_env_forced_mut() = true;
        }
        if let Some(off) = crate::probe::var("MYT_OFF") {
            *self.prefs.off_modules_mut() = off
                .split(',')
                .map(|x| x.trim().to_string())
                .filter(|x| !x.is_empty())
                .collect();
        }
        if let Some(sec) = crate::probe::var("MYT_SEC") {
            *self.ui.set_sec_mut() = sec.parse().unwrap_or(0);
        }
        if crate::probe::on("MYT_NOCHAP") {
            *self.rt.no_chapters_mut() = true;
        }
        if crate::probe::on("MYT_NOTEOPEN") {
            *self.ui.note_show_open_mut() = true;
        }
        if let Some(sheet) = crate::probe::var("MYT_SHEET") {
            match sheet.as_str() {
                // 真壳「睡眠」「分享当前句」都不开面板，只弹一条 toast。
                // 截图验收要稳态帧，所以这里直接留一条不自动消失的提示。
                "sleep" => {
                    *self.prefs.sleep_min_mut() = 30;
                    *self.rt.sleep_until_mut() =
                        Some(std::time::Instant::now() + std::time::Duration::from_secs(30 * 60));
                    *self.ui.toast_mut() = Some("已设置 30 分钟睡眠定时。".into());
                }
                "share" => {
                    *self.ui.toast_mut() = Some("先播放到一句再分享。".into());
                }
                "chapters" => *self.ui.sheet_mut() = Some(Sheet::Chapters),
                "queue" => *self.ui.sheet_mut() = Some(Sheet::Queue),
                "speed" => *self.ui.sheet_mut() = Some(Sheet::Speed),
                "downloads" => *self.ui.sheet_mut() = Some(Sheet::Downloads),
                "builtin" => *self.ui.sheet_mut() = Some(Sheet::Builtin),
                "radioq" => *self.ui.sheet_mut() = Some(Sheet::RadioQ),
                "noteshows" => *self.ui.sheet_mut() = Some(Sheet::NoteShow),
                "addstation" => *self.ui.sheet_mut() = Some(Sheet::AddStation),
                "tools" => *self.ui.sheet_mut() = Some(Sheet::Tools),
                "sleepsheet" => *self.ui.sheet_mut() = Some(Sheet::Sleep),
                // 截图时阅读页刚打开（0:00），真壳点精听只会提示先播几秒
                "intensive" => {
                    *self.ui.toast_mut() = Some("先播放几秒，再来精听刚才这一句。".into());
                }
                "type" => *self.ui.sheet_mut() = Some(Sheet::Type),
                "playlist" => *self.ui.sheet_mut() = Some(Sheet::AddPlaylist),
                "exportsub" => *self.ui.sheet_mut() = Some(Sheet::ExportSub),
                "addrss" => *self.ui.sheet_mut() = Some(Sheet::AddRss),
                // 拼错的场景不再悄悄落到「添加 RSS」弹窗，免得截图验收失真
                _ => {}
            }
        }
        if let Some(q) = crate::probe::var("MYT_FIND") {
            *self.ui.find_open_mut() = true;
            *self.ui.find_q_mut() = q.clone();
            *self.ui.field_focus_mut() = Some(crate::form::Field::FindQ);
        }
        if crate::probe::var("MYT_SIDEBAR")
            .map(|v| v == "0")
            .unwrap_or(false)
        {
            *self.prefs.sidebar_mut() = false;
        }
        // 自动翻译的验收注入：开开关、指定引擎，或在启动时真发一次「测试翻译」
        if crate::probe::on("MYT_TR_ON") {
            *self.prefs.translate_auto_mut() = true;
        }
        if let Some(e) = crate::probe::var("MYT_TR_ENGINE")
            && !e.is_empty()
        {
            *self.prefs.tr_engine_mut() = e;
        }
        if crate::probe::on("MYT_TR_TEST") {
            *self.rt.tr_autotest_mut() = true;
        }
        if crate::probe::on("MYT_ASR_TEST") {
            *self.rt.asr_autotest_mut() = true;
        }
        // 截图/页面验收：注入一组实时识别字幕行（MYT_LIVE="第一句|第二句"）
        if let Some(v) = crate::probe::var("MYT_LIVE")
            && !v.is_empty()
        {
            let lines: Vec<crate::state::runtime::LiveLine> = v
                .split('|')
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .enumerate()
                .map(|(i, s)| crate::state::runtime::LiveLine {
                    at: i as f32 * 5.,
                    text: s.to_string(),
                })
                .collect();
            if let Some(last) = lines.last() {
                *self.rt.live_on_mut() = true;
                *self.rt.live_text_mut() = last.text.clone();
                *self.rt.live_progress_mut() = 0.8;
                *self.rt.live_lines_mut() = lines;
            }
        }
        if let Some(q) = crate::probe::var("MYT_RADIOQ") {
            *self.library.radio_q_mut() = q.clone();
            *self.ui.radio_tab_mut() = crate::feed::RADIO_TAB_SEARCH;
            let key = format!("q:{q}");
            *self.library.radio_key_mut() = key.clone();
            let rows = crate::feed::fetch_radio_url(&crate::feed::radio_search_url(&q));
            self.rt.feed().seed_radio(&key, rows);
        }
        if let Some(t) = crate::probe::var("MYT_RADIOTAB")
            && let Ok(n) = t.parse::<u8>()
        {
            *self.ui.radio_tab_mut() = if n == crate::feed::RADIO_TAB_SEARCH {
                n
            } else {
                n.min((crate::feed::RADIO_TABS.len() - 1) as u8)
            };
            // 截图/自动化：直接预拉对应目录（真实点击走 radio_load）
            match self.ui.radio_tab() {
                0 => {
                    *self.library.radio_key_mut() = "all".into();
                    let rows = crate::feed::fetch_radio_url(&crate::feed::radio_top_url());
                    self.rt.feed().seed_radio("all", rows);
                }
                2..=10 => {
                    let cat = crate::feed::RADIO_TABS[self.ui.radio_tab() as usize].0;
                    let key = format!("cat:{cat}");
                    *self.library.radio_key_mut() = key.clone();
                    let rows = crate::feed::fetch_radio_url(&crate::feed::radio_category_url(cat));
                    self.rt.feed().seed_radio(&key, rows);
                }
                _ => {}
            }
        }
        if let Some(q) = crate::probe::var("MYT_QUERY") {
            *self.ui.query_mut() = q;
        }
        if let Some(v) = crate::probe::var("MYT_DISCTAB")
            && let Ok(n) = v.parse::<u8>()
        {
            // 截图/门禁用：0 排行榜 / 1 在线搜索 / 2 本站目录 / 3 年度榜单
            *self.ui.disc_tab_mut() = n.min(3);
        }
        if let Some(y) = crate::probe::var("MYT_YE_YEAR") {
            let y = y.trim();
            if y.eq_ignore_ascii_case("all") || y == "0" {
                *self.ui.disc_ye_year_mut() = 0;
                *self.ui.disc_ye_all_mut() = true;
            } else if let Ok(n) = y.parse::<i32>() {
                *self.ui.disc_ye_year_mut() = n;
                *self.ui.disc_ye_all_mut() = false;
            }
        }
        if let Some(o) = crate::probe::var("MYT_YE_OUTLET") {
            *self.ui.disc_ye_outlet_mut() = o.trim().to_string();
        }
        if let Some(l) = crate::probe::var("MYT_YE_LANG") {
            *self.ui.disc_ye_lang_mut() = l.trim().to_string();
        }
        if let Some(s) = crate::probe::var("MYT_YE_SOURCE") {
            *self.ui.disc_ye_source_mut() = s.trim().to_string();
        }
        if let Some(s) = crate::probe::var("MYT_YE_SUBJECT") {
            *self.ui.disc_ye_subject_mut() = s.trim().to_string();
        }
        if let Some(l) = crate::probe::var("MYT_YE_LIST") {
            *self.ui.disc_ye_list_mut() = l.trim().to_string();
        }
        if let Some(s) = crate::probe::var("MYT_YE_SEC")
            && let Ok(n) = s.trim().parse::<usize>()
        {
            *self.ui.disc_ye_section_mut() = n;
        }
        if let Some(pg) = crate::probe::var("MYT_YE_PAGE")
            && let Ok(n) = pg.trim().parse::<usize>()
        {
            *self.ui.disc_ye_page_mut() = n;
        }
        if let Some(q) = crate::probe::var("MYT_DISCQ") {
            // 截图/门禁用：预填发现页关键词并立刻真检索
            if !q.trim().is_empty() {
                *self.ui.disc_q_mut() = q.trim().to_string();
                self.rt.feed().run_search(q.trim());
            }
        }
        if let Some(at) = crate::probe::var("MYT_AT")
            && let Ok(secs) = at.parse::<f32>()
        {
            *self.library.elapsed_mut() = secs;
        }
        // 截图/自动化用：`MYT_PAUSE=1` 起来就停在当前句，不自动播。
        // 练习/复习这类「作答期间当前句不能变」的验收靠它——句子一走远，
        // 练习的 key 就换了（真壳同款口径），题会被当成换句重建。
        if crate::probe::on("MYT_PAUSE") {
            *self.library.playing_mut() = false;
            self.rt.audio().pause();
        }
        // 开场就把当前这集的文字稿挂上（有缓存则同步，没有则后台拉）
        if let Some(ep) = self.current_episode().cloned() {
            self.load_doc_for(&ep);
        }
        // `media/` 是离线事实来源：「下载管理」按实际文件列，重启也不丢
        self.refresh_media();
        if crate::probe::on("MYT_PLAYER") {
            self.play_current();
        }
        // 截图/自动化：`MYT_WPSTYLE="m,7,left,cover,on"` 注入壁纸样式（不写盘）；
        // `MYT_WP=1` 进全屏壁纸模式，`MYT_WP_PANEL=1` 同时展开样式面板。
        if let Some(v) = crate::probe::var("MYT_WPSTYLE") {
            let parts: Vec<&str> = v.split(',').map(str::trim).collect();
            let st = self.ui.wp_style_mut();
            if parts.len() >= 5 {
                st.set("size", parts[0]);
                st.set("lines", parts[1]);
                st.set("align", parts[2]);
                st.set("shade", parts[3]);
                st.set("title", parts[4]);
            }
        }
        if crate::probe::on("MYT_WP") {
            *self.ui.wallpaper_open_mut() = true;
            if crate::probe::on("MYT_WP_PANEL") {
                *self.ui.wp_style_open_mut() = true;
            }
        }
        // 截图/自动化：`MYT_IMMERSIVE=1` 直接进沉浸阅读（藏 dock/顶栏动作，左下浮封面）
        if crate::probe::on("MYT_IMMERSIVE") {
            *self.ui.immersive_mut() = true;
        }
        // 自动化钩子 `MYT_SCRUB=<0..1>`：模拟「拖进度条松手」，验拖动是不是真跳了位置
        if let Some(f) = crate::probe::var("MYT_SCRUB")
            && let Ok(frac) = f.parse::<f32>()
        {
            let d = self
                .current_episode()
                .map(|e| e.seconds.max(1) as f32)
                .unwrap_or(0.);
            self.scrub_to(frac * d);
            self.scrub_end();
        }
        // 截图/自动化用：起来就把当前这一集整集下载一遍（验收下载链路，不用手点）。
        if crate::probe::on("MYT_DL_TEST")
            && let Some(ep) = self.current_episode().map(|e| e.id.clone())
        {
            *self.rt.dl_want_mut() = Some(ep);
        }
        // 截图/自动化：直接弹出「下载后询问是否整集转写」确认层（验收弹窗版式与文案）。
        if let Some(v) = crate::probe::var("MYT_DL_ASK") {
            let id = if v.is_empty() || v == "1" {
                self.current_episode()
                    .map(|e| e.id.clone())
                    .unwrap_or_default()
            } else {
                v
            };
            if !id.is_empty() {
                *self.ui.confirm_mut() = Some(ConfirmAction::TranscribeAfterDownload {
                    id,
                    fetch_failed: crate::probe::on("MYT_DL_ASK_FAIL"),
                });
            }
        }
        if crate::probe::on("MYT_BITE_TEST") {
            *self.rt.bite_want_mut() = true;
        }
        // 截图/自动化用：文字稿到位后生成第 N 句的金句卡并开预览（验收 1080×1350 卡面）。
        if let Some(v) = crate::probe::var("MYT_QUOTE") {
            *self.rt.quote_demo_mut() = Some(v.parse().unwrap_or(0));
        }
        if let Some(tab) = crate::probe::var("MYT_TAB")
            && let Ok(t) = tab.parse::<usize>()
        {
            *self.ui.tab_mut() = t;
        }
        // 截图/自动化：无封面空态注入（清空内存队列，不触发落盘），验收海报墙 300/340px 收纳底栏。
        if crate::probe::on("MYT_NO_EP") {
            self.library.queue_mut().clear();
            *self.library.playing_mut() = false;
        }
        // 截图/自动化：零订阅空态注入（清空内存订阅，不触发落盘），验收海报墙播客库空态。
        if crate::probe::on("MYT_NO_SUBS") {
            self.library.subscribed_mut().clear();
            self.library.custom_mut().clear();
        }
        // 截图/自动化：目录为空注入（清空内存目录，不触发落盘），验收 Folia 海报墙空态。
        if crate::probe::on("MYT_NO_CATALOG") {
            self.library.catalog_mut().shows = std::sync::Arc::from(Vec::new());
            self.library.custom_mut().clear();
        }
    }
}
