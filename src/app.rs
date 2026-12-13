//! 应用外壳：路由、侧栏、顶栏、播放状态机、提示条。

use std::time::Duration;

use gpui::prelude::*;
use gpui::{
    AnyElement, App, Bounds, Context, Div, FocusHandle, FontWeight, IntoElement, KeyDownEvent,
    Window, WindowBounds, WindowOptions, div, px, rgb, rgba, size,
};

use crate::audio;
use crate::data::{self, Episode, clock};
use crate::icons;
use crate::state::prefs::Prefs;
use crate::store;
use crate::theme::{Kind, Palette, Shell};
use crate::transcript;
use crate::ui::{self};

#[derive(Clone, PartialEq, Debug)]
pub enum Page {
    Home,
    Library,
    /// 节目页（真壳 `#/podcast/<slug>`）：头图 + 全部单集；库卡与「管理中」都落这里
    Show,
    LocalFiles,
    Downloads,
    Discover,
    Radio,
    Search,
    Queue,
    History,
    Inbox,
    Stats,
    Favorites,
    /// 书签页（真壳 `#page-bookmarks`，路由 `bookmarks`；不在条带里，只有路由可达）
    Bookmarks,
    /// 视频播放页（真壳 `#page-video`，路由 `video`）：本地视频单集
    Video,
    Notes,
    Modes,
    /// 字幕中心（真壳 `#/plugin/subtitles/center`，是插件页不是核心页）
    Subs,
    Settings,
    Episode,
    Reader,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Sheet {
    Chapters,
    Queue,
    Speed,
    Downloads,
    AddRss,
    /// 库页 / 发现页「选择导入内置源」：官方弹出内置节目清单，勾选即并入订阅
    Builtin,
    /// 电台搜索（radio-browser）
    RadioQ,
    /// 笔记「关联节目」下拉
    NoteShow,
    /// 添加直播流（自建电台）
    AddStation,
    /// 精听四步（听大意 / 看文字 / 跟读 ×3 / 复述写笔记）
    Intensive,
    /// dock 右下「⋯ 播放工具」：官方的 dockSheet（剧集信息 / 全部单集 / 播放速度 / 睡眠）
    Tools,
    /// 阅读页「阅读排版」：真壳 `#typeSheet`（320×462，贴右下）
    Type,
    /// 单集页「＋ 列表」：真壳 addToPlaylistDialog（选已有列表或新建）
    AddPlaylist,
}

pub use crate::state::library::{Library, NoteItem};

pub struct AppState {
    /// 用户偏好（可落盘，见 `state::prefs`）。
    pub prefs: Prefs,
    /// 内容库（目录/队列/订阅/收藏/笔记，见 `state::library`）。
    pub library: Library,
    pub scroll: gpui::ScrollHandle,
    pub set_sec: usize,
    /// 截图环境强制的实验开关（不落盘，避免污染用户偏好）
    pub graph_env_forced: bool,
    /// 当前集的音频图与分析线程
    pub graph: Option<crate::audiograph::Graph>,
    pub graph_key: String,
    pub graph_busy: bool,
    /// 分析失败的集（避免每 tick 重试下载）
    pub graph_fail: String,
    pub graph_rx:
        Option<std::sync::mpsc::Receiver<(String, Result<crate::audiograph::Graph, String>)>>,
    /// 响度均衡当前增益（避免每 tick 重复发命令）
    pub loud_gain: f32,
    /// 设置页 `<select>` 的下拉：打开的项 + 点击位置（窗口坐标）。
    pub sel_menu: Option<(u8, f32, f32)>,
    /// 下拉菜单最终矩形（窗口坐标 x,y,w,h）：给「点外面关掉」和夹边后的绘制共用。
    pub sel_rect: Option<(f32, f32, f32, f32)>,
    /// 当前聚焦的文本框（同时只有一个），以及它的 UTF-16 选区。
    pub field_focus: Option<crate::form::Field>,
    pub field_sel: (usize, usize),
    /// 历史页点过「清除历史」后清空列表（真站清的是本机播放位置）
    pub history_clear: bool,
    pub field_box: Option<(f32, f32)>,
    /// 最近一次绘制时文本框在窗口里的矩形 (x, y, w, h) —— 系统输入法按它定位候选窗
    pub field_rect: Option<(f32, f32, f32, f32)>,
    /// 该字段绘制用的字族（bounds_for_range 重排要和画的一致）
    pub field_family: &'static str,
    /// 输入法正在合成的范围（UTF-16），候选窗会显示它
    pub field_marked: Option<(usize, usize)>,
    pub field_scroll: f32,
    /// 拖选：按下时的锚点（UTF-16），以及是否正在拖。
    pub field_anchor: usize,
    pub field_drag: Option<crate::form::Field>,
    pub field_handle: FocusHandle,
    /// AI「测试连接」的后台结果。
    pub ai_probe: Option<std::sync::mpsc::Receiver<String>>,
    /// 翻译状态文案（设置页「未开启 / 还缺 API Key / 上次结果」）
    pub tr_status: Option<(String, bool)>,
    /// 「测试翻译」的后台结果
    pub tr_probe: Option<std::sync::mpsc::Receiver<Result<String, String>>>,
    /// 正在翻的句子，避免同一条重复排队
    pub tr_inflight: std::collections::HashSet<String>,
    /// 后台回来的译文 `(原文, 译文)` 列表
    pub tr_rx: Option<std::sync::mpsc::Receiver<Vec<(String, String)>>>,
    /// 上一次排队翻译的时间（1.5s 一次，别把接口打爆）
    pub tr_last_prime: std::time::Instant,
    /// 验收注入：下一帧自动跑一次「测试翻译」
    pub tr_autotest: bool,
    /// 验收注入：下一帧自动点一次「转写当前集」
    pub asr_autotest: bool,
    /// 离线 ASR：是否在跑、状态文案、后台结果 `(episode_id, segs)`
    pub asr_busy: bool,
    pub asr_status: Option<(String, bool)>,
    pub asr_rx: Option<std::sync::mpsc::Receiver<(String, Result<Vec<crate::asr::Seg>, String>)>>,
    pub toast_hide_at: Option<std::time::Instant>,
    /// 迷你窗（真壳 mini）是否开着；窗口本身在 floatwin.rs
    pub float_open: bool,
    /// 主窗在屏幕上的矩形（迷你窗按右下角贴过去）
    pub win_box: (f32, f32, f32, f32),
    pub page: Page,
    pub player_open: bool,
    pub sheet: Option<Sheet>,
    pub tab: usize,
    /// 发现页「目录顺序」与「订阅状态」两个下拉的当前档（官方三个 select 里后两个）
    pub disc_sort: u8,
    pub disc_sub: u8,
    /// 发现页顶部 tab：0 排行榜 / 1 在线搜索 / 2 本站目录
    pub disc_tab: u8,
    /// 电台页 chip（精选 / 本地 / 分类 / 收藏 / 我的电台）
    pub radio_tab: u8,
    /// 笔记页快速记录：标题 / 正文 / 当前聚焦的字段（0 无，1 标题，2 正文）
    pub note_title: String,
    pub note_body: String,
    pub note_field: u8,
    /// 搜索页 tab：0 全部 / 1 我的播客 / 2 单集 / 3 当前文字稿 / 4 文字稿库
    pub search_tab: u8,
    /// 文本框里的 UTF-16 光标位置（只用在末尾追加）
    pub caret: usize,
    pub t_first: bool,
    /// 排行榜分类（0 = 总榜）
    pub disc_cat: u8,
    /// 发现页「在线搜索」关键词（Apple 目录）
    pub disc_q: String,
    pub query: String,
    pub focus: FocusHandle,
    /// 全局快捷键的焦点句柄：窗口打开后先落到它身上，搜索框会临时抢走
    pub keys: FocusHandle,
    keys_ready: bool,
    /// 正在跑的抽帧流（ffmpeg → BGRA 裸帧）
    pub vid: Option<crate::video::Frames>,
    /// 最新一帧（BGRA 换过字节序的 RenderImage）
    pub vid_img: Option<std::sync::Arc<gpui::RenderImage>>,
    pub vid_playing: bool,
    /// 视频页的字幕（本机模型转写；真壳是流式 `video_asr_*`）
    pub vid_cues: Vec<crate::asr::Seg>,
    pub vid_asr: Option<(String, bool)>,
    pub vid_asr_rx: Option<std::sync::mpsc::Receiver<Result<Vec<crate::asr::Seg>, String>>>,
    /// 视频总时长（秒），来自 audio 解码出的音轨
    pub vid_dur: f64,
    /// 视频错误提示（文件没了 / 解不了）
    pub vid_err: Option<String>,
    /// 启动时由 MYT_VIDEO 点名、等第一帧 tick 再开播（`apply_env_defaults` 拿不到 cx）
    pub autoplay_video: bool,
    /// 「添加直播流」输入
    pub st_name: String,
    pub st_url: String,
    /// 笔记草稿关联的节目名（空 = 不关联）
    pub note_show: String,
    /// 笔记「关联节目」下拉是否展开（真壳是内联 select）
    pub note_show_open: bool,
    /// 截图对齐用：强制「本集无章节」，与真壳当前在播集（#722 无章节）同态
    pub no_chapters: bool,
    /// 内容可用宽不足（窄窗）时首页两列要折成单列，和真壳 600 宽一致。
    pub narrow: bool,
    /// 页面实际可用内容宽（视口减去侧栏与页边距），网格列宽按它算，避免定宽写死被窗口右缘裁掉。
    pub content_w: f32,
    /// 版心最终宽度（`max_w(width)` 之后的值），视频帧按它算 16:9 高度
    pub page_w: f32,
    pub toast: Option<String>,
    pub audio: audio::Audio,
    pub volume: f32,
    pub doc: Option<transcript::Doc>,
    pub doc_rx: Option<std::sync::mpsc::Receiver<Option<transcript::Doc>>>,
    pub doc_for: String,
    pub saved: store::Saved,
    /// 上次落盘时记下的 (集 id, 已听秒数)，避免同一段重复计数
    log_seen: Option<(String, u32)>,
    /// 手填 RSS 那一行（AddRss 浮层里的真实输入框）
    pub feed_url: String,
    pub pl_name: String,
    /// 后台拉 feed / 在线搜索的结果通道
    pub feed_rx: Option<std::sync::mpsc::Receiver<Result<data::CustomShow, String>>>,
    pub feed_waiting: Option<String>,
    /// 等着一档档去拉的 feed（OPML 一次导入十几条时排队，别同时开十几个线程）
    pub pending_feeds: Vec<String>,
    pub search_rx: Option<std::sync::mpsc::Receiver<Result<Vec<crate::feed::Hit>, String>>>,
    pub search_hits: Vec<crate::feed::Hit>,
    pub searching: bool,
    pub search_err: Option<String>,
    /// 封面图注册表的版本号（后台下载完一版就 +1，tick 里据此重绘）
    art_seen: usize,
    /// 窗口外框是否已按当前主题染过（换主题要重染）
    chrome_for: Option<(u8, u8, u8)>,
    pub sleep_until: Option<std::time::Instant>,
    last_save: std::time::Instant,
}

impl AppState {
    pub fn new(cx: &mut Context<Self>) -> Self {
        let __t = std::time::Instant::now();
        T0.set(__t).ok();
        let catalog = data::load();
        eprintln!("[T] catalog {:?}", __t.elapsed());
        let library = Library::bootstrap(catalog);
        let focus = cx.focus_handle();
        let keys = cx.focus_handle();

        let mut this = Self {
            prefs: Prefs::default(),
            library,
            scroll: gpui::ScrollHandle::new(),
            set_sec: 0,
            graph_env_forced: false,
            graph: None,
            graph_key: String::new(),
            graph_busy: false,
            graph_fail: String::new(),
            graph_rx: None,
            loud_gain: 1.,
            sel_menu: None,
            sel_rect: None,
            history_clear: false,
            field_focus: None,
            field_sel: (0, 0),
            field_box: None,
            field_rect: None,
            field_family: "Inter",
            field_marked: None,
            field_scroll: 0.,
            field_anchor: 0,
            field_drag: None,
            field_handle: cx.focus_handle(),
            ai_probe: None,
            tr_status: None,
            tr_probe: None,
            tr_inflight: std::collections::HashSet::new(),
            tr_rx: None,
            tr_last_prime: std::time::Instant::now(),
            tr_autotest: false,
            asr_autotest: false,
            asr_busy: false,
            asr_status: None,
            asr_rx: None,
            toast_hide_at: None,
            float_open: false,
            win_box: (0., 0., crate::layout::WIN_W, crate::layout::WIN_H),
            page: Page::Home,
            player_open: false,
            sheet: None,
            tab: 0,
            disc_sort: 0,
            disc_sub: 0,
            disc_tab: 0,
            radio_tab: 0,
            note_title: String::new(),
            note_body: String::new(),
            note_field: 0,
            search_tab: 0,
            caret: 0,
            t_first: false,
            disc_cat: 0,
            disc_q: String::new(),
            query: String::new(),
            focus,
            keys,
            keys_ready: false,
            vid: None,
            vid_img: None,
            vid_playing: false,
            vid_cues: Vec::new(),
            vid_asr: None,
            vid_asr_rx: None,
            vid_dur: 0.,
            vid_err: None,
            autoplay_video: false,
            note_show: String::new(),
            note_show_open: false,
            no_chapters: false,
            st_name: String::new(),
            st_url: String::new(),
            // 真壳首次进入播放页是单语（dock 上写着 EN），中文靠芯片切
            narrow: false,
            content_w: crate::layout::CONTENT_W,
            page_w: crate::layout::CONTENT_W,
            toast: None,
            audio: audio::Audio::new(),
            volume: 0.8,
            doc: None,
            doc_rx: None,
            doc_for: String::new(),
            saved: store::Saved::default(),
            log_seen: None,
            feed_url: String::new(),
            pl_name: String::new(),
            feed_rx: None,
            feed_waiting: None,
            pending_feeds: Vec::new(),
            search_rx: None,
            search_hits: Vec::new(),
            searching: false,
            search_err: None,
            art_seen: 0,
            chrome_for: None,
            sleep_until: None,
            last_save: std::time::Instant::now(),
        };
        this.restore();
        // 封面：先用已落盘的（同步），缺的后台补拉，下载完 tick 里重绘
        let mut art_items: Vec<(String, String, String)> = this
            .library
            .catalog
            .shows
            .iter()
            .map(|s| (s.slug.clone(), s.art.clone(), s.name.clone()))
            .collect();
        for c in this.library.custom.iter() {
            art_items.push((c.slug(), c.art.clone(), c.name.clone()));
        }
        let cached: Vec<(String, String)> = art_items
            .iter()
            .map(|(k, u, _)| (k.clone(), u.clone()))
            .collect();
        crate::art::hydrate(&cached);
        this.art_seen = crate::art::version();
        crate::art::fetch_missing(art_items);
        // 存档里那一集如果既没音频也没文字稿（比如目录里只有链接的旧集），
        // 启动时落到队列里第一个能真播的集，别让首屏是一片演示句表。
        if let Some(ep) = this.current_episode() {
            if ep.audio_url.is_empty() && ep.transcript_url.is_empty() {
                if let Some(i) = this
                    .library
                    .queue
                    .iter()
                    .position(|e| !e.audio_url.is_empty())
                {
                    this.library.current = i;
                    this.library.elapsed = 0.;
                    if let Some(e) = this.current_episode().cloned() {
                        this.load_doc_for(&e);
                    }
                }
            }
        }
        // 存档里没有笔记时才放一条示例，避免每次启动都叠一遍
        if this.library.notes.is_empty() {
            if let Some(e) = this.library.episodes.first() {
                this.library.notes.push(NoteItem {
                    title: "开场那句为什么好听".into(),
                    body: "他把「design」念得很轻，重音落在后半句 —— 先给结论再给故事。".into(),
                    show: e.show.clone(),
                    at: "今天 09:41".into(),
                });
            }
        }
        // 真壳首次启动就是「全部内置节目都已订阅」（15 张卡），这里同样把目录全订阅，
        // 否则播客库只有 3 张卡，叠图和真实使用都对不上。
        let seeds: Vec<String> = this
            .library
            .catalog
            .shows
            .iter()
            .map(|s| s.slug.clone())
            .collect();
        for s in seeds {
            this.library.subscribed.insert(s);
        }
        this.start_clock(cx);
        this.apply_env_defaults();
        if std::env::var("MYT_TOAST").is_ok() {
            this.toast("已把第 1 集移到第 4 位", cx);
        }
        if let Ok(st) = std::env::var("MYT_STATION") {
            if let Ok(i) = st.parse::<usize>() {
                this.tune_station(i, cx);
            }
        }
        // 验收注入：真跑一次在线目录搜索 / 拉一次 feed / 导出一份 opml
        if std::env::var("MYT_GO")
            .map(|v| v == "online")
            .unwrap_or(false)
        {
            let q = this.query.clone();
            this.online_search(q, cx);
        }
        if let Ok(url) = std::env::var("MYT_FEED") {
            this.subscribe_feed(url, cx);
        }
        // 验收注入：启动即开迷你窗
        if std::env::var("MYT_MINI").is_ok() {
            this.toggle_float(cx);
        }
        if std::env::var("MYT_OPML_EXPORT").is_ok() {
            match std::env::var("MYT_OPML_OUT") {
                Ok(p) => this.opml_write(std::path::Path::new(&p), cx),
                Err(_) => this.opml_export(cx),
            }
        }
        this
    }

    /// 截图/验收用：用环境变量直接落到某个页面、主题或播放器状态。
    fn apply_env_defaults(&mut self) {
        // 截图/自动化验收用的文本框与阅读参数注入
        for (k, slot) in [
            ("MYT_AI_BASE", 0usize),
            ("MYT_AI_KEY", 1),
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
                    _ => self.prefs.theme_mobile = v,
                }
            }
        }
        if let Ok(v) = std::env::var("MYT_FIELD") {
            if let Some(f) = crate::form::Field::from_key(&v) {
                self.field_focus = Some(f);
                let n = crate::form::utf16_len(self.field_value(f));
                self.field_sel = (n, n);
                if let Ok(sel) = std::env::var("MYT_SEL") {
                    let p: Vec<usize> = sel
                        .split(',')
                        .filter_map(|x| x.trim().parse().ok())
                        .collect();
                    if p.len() == 2 {
                        let a = p[0].min(n);
                        let b = p[1].min(n).max(a);
                        self.field_sel = (a, b);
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
            self.page = match page.as_str() {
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
                if self.page == Page::Video {
                    self.autoplay_video = true;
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
            self.player_open = true;
            self.library.playing = true;
        }
        if std::env::var("MYT_BILINGUAL").is_ok() {
            self.prefs.bilingual = true;
        }
        if std::env::var("MYT_SKIPSILENCE").is_ok() {
            self.prefs.skip_silence = true;
            self.graph_env_forced = true;
        }
        if std::env::var("MYT_LOUD").is_ok() {
            self.prefs.loudness = true;
            self.graph_env_forced = true;
        }
        if let Ok(off) = std::env::var("MYT_OFF") {
            self.prefs.off_modules = off
                .split(',')
                .map(|x| x.trim().to_string())
                .filter(|x| !x.is_empty())
                .collect();
        }
        if let Ok(sec) = std::env::var("MYT_SEC") {
            self.set_sec = sec.parse().unwrap_or(0);
        }
        if std::env::var("MYT_NOCHAP").is_ok() {
            self.no_chapters = true;
        }
        if std::env::var("MYT_NOTEOPEN").is_ok() {
            self.note_show_open = true;
        }
        if let Ok(sheet) = std::env::var("MYT_SHEET") {
            self.sheet = Some(match sheet.as_str() {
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
            self.tr_autotest = true;
        }
        if std::env::var("MYT_ASR_TEST").is_ok() {
            self.asr_autotest = true;
        }
        if let Ok(q) = std::env::var("MYT_RADIOQ") {
            self.library.radio_q = q.clone();
            self.radio_tab = 5;
            self.library.radio_key = format!("q:{q}");
            self.library.radio_rows =
                crate::feed::fetch_radio_url(&crate::feed::radio_search_url(&q));
        }
        if let Ok(t) = std::env::var("MYT_RADIOTAB") {
            if let Ok(n) = t.parse::<u8>() {
                self.radio_tab = n.min(5);
                // 截图/自动化：直接预拉对应目录（真实点击走 radio_load）
                match self.radio_tab {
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
            self.query = q;
        }
        if let Ok(v) = std::env::var("MYT_DISCTAB") {
            // 截图/门禁用：0 本站 / 1 在线搜索 / 2 分类榜
            if let Ok(n) = v.parse::<u8>() {
                self.disc_tab = n.min(2);
            }
        }
        if let Ok(q) = std::env::var("MYT_DISCQ") {
            // 截图/门禁用：预填发现页关键词并立刻真检索
            if !q.trim().is_empty() {
                self.disc_q = q.trim().to_string();
                crate::feed::run_search(q.trim());
            }
        }
        if let Ok(at) = std::env::var("MYT_AT") {
            if let Ok(secs) = at.parse::<f32>() {
                self.library.elapsed = secs;
            }
        }
        // 开场就把当前这集的文字稿挂上（有缓存则同步，没有则后台拉）
        if let Some(ep) = self.current_episode().cloned() {
            self.load_doc_for(&ep);
        }
        if std::env::var("MYT_PLAYER").is_ok() {
            self.play_current();
        }
        if let Ok(tab) = std::env::var("MYT_TAB") {
            if let Ok(t) = tab.parse::<usize>() {
                self.tab = t;
            }
        }
    }

    /// 主题轮换：先走完 6 套基础主题，再走 6 个主题包。
    fn cycle_theme(&mut self) {
        if self.prefs.pack != crate::theme::Pack::None {
            let i = crate::theme::Pack::PACKS
                .iter()
                .position(|p| *p == self.prefs.pack)
                .unwrap_or(0);
            if i + 1 >= crate::theme::Pack::PACKS.len() {
                self.prefs.pack = crate::theme::Pack::None;
                self.prefs.kind = crate::theme::Kind::Prototype;
            } else {
                self.prefs.pack = crate::theme::Pack::PACKS[i + 1];
            }
            return;
        }
        self.prefs.kind = self.prefs.kind.toggle();
        if self.prefs.kind == crate::theme::Kind::Prototype {
            // 基础走完一圈，接着进主题包
            self.prefs.pack = crate::theme::Pack::PACKS[0];
        }
    }

    /// 玻璃包的底：一层斜向冷光 + 两团很淡的辉光，让面板的半透明有东西可透。
    fn glass_backdrop(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        let (a, b) = match p.pack {
            crate::theme::Pack::LiquidGlass => (0x8fe3ff24, 0xc9b4ff1f),
            _ => (0xff9ec72e, 0x9fd8ff33),
        };
        let glow = |color: u32, size: f32, x: f32, y: f32| {
            div()
                .absolute()
                .left(px(x))
                .top(px(y))
                .size(px(size))
                .rounded_full()
                .bg(linear_gradient(
                    150.,
                    linear_color_stop(rgba(color), 0.),
                    linear_color_stop(rgba(0x00000000), 0.92),
                ))
        };
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .bg(linear_gradient(
                155.,
                linear_color_stop(rgba(a), 0.),
                linear_color_stop(rgba(0x00000000), 1.),
            ))
            .child(glow(a, 1400., -420., -700.))
            .child(glow(b, 1200., 1150., 380.))
    }

    /// 监控美学的显像管叠层：扫描线 + 荫罩绿调 + 刷新亮带 + 四角机位框 + OSD。
    /// 真站靠 ::before/::after + repeating-linear-gradient + filter；gpui 只能落成实图层，
    /// 扫描线是一列 1px 高的横条（每 4px 一条）。
    fn crt_layer(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        // 刷新带：一条 120px 高的亮带，位置随播放秒数推进
        let phase = (self.library.elapsed * 0.16) % 1.25;
        let band_top = (phase - 0.1) * 1000.;

        let mut scan = div()
            .absolute()
            .top_0()
            .left_0()
            .right_0()
            .flex()
            .flex_col();
        for _ in 0..300 {
            scan = scan.child(div().h(px(1.)).w_full().flex_none().bg(rgba(0x00000066)));
            scan = scan.child(div().h(px(3.)).w_full().flex_none());
        }

        let bracket = |top: bool, left: bool| {
            let b = div()
                .absolute()
                .w(px(26.))
                .h(px(26.))
                .border_color(rgba(0x9fb3a85c));
            let b = if top {
                b.top(px(10.)).border_t_1()
            } else {
                b.bottom(px(10.)).border_b_1()
            };
            if left {
                b.left(px(10.)).border_l_1()
            } else {
                b.right(px(10.)).border_r_1()
            }
        };

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .child(scan)
            // 荫罩：老显像管的绿磷光底
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(rgba(0x3f7f5f0a)),
            )
            // 刷新亮带
            .child(
                div()
                    .absolute()
                    .top(px(band_top))
                    .left_0()
                    .right_0()
                    .h(px(120.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0xd5ddd800), 0.),
                        linear_color_stop(rgba(0xd5ddd814), 1.),
                    )),
            )
            // 上下暗角
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .h(px(150.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x00000099), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .bottom_0()
                    .left_0()
                    .right_0()
                    .h(px(170.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(rgba(0x000000b3), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            // 曲面：内圈一道亮边 + 一道暗边，模拟玻壳的厚度与反光
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .size_full()
                    .rounded(px(22.))
                    .border_1()
                    .border_color(rgba(0xc8d6cd0f)),
            )
            .child(
                div()
                    .absolute()
                    .top(px(3.))
                    .left(px(3.))
                    .size_full()
                    .rounded(px(20.))
                    .border_1()
                    .border_color(rgba(0x0000002e)),
            )
            // 边缘色散：左右各一条红/青边
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .bottom_0()
                    .w(px(60.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(rgba(0xff3b3014), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(60.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x6fe0ff12), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(bracket(true, true))
            .child(bracket(true, false))
            .child(bracket(false, true))
            .child(bracket(false, false))
            // OSD：机位与时钟
            .child(
                div()
                    .absolute()
                    .bottom(px(14.))
                    .left(px(236.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .text_size(px(10.))
                    .font_family("Consolas")
                    .text_color(p.muted)
                    .child(
                        div()
                            .size(px(6.))
                            .rounded_full()
                            .bg(if self.library.playing {
                                p.accent
                            } else {
                                p.dim
                            }),
                    )
                    .child(ui::tracked(if self.library.playing {
                        "REC"
                    } else {
                        "PAUSE"
                    }))
                    .child(ui::tracked("CAM 01 · 前台"))
                    .child(div().text_color(p.dim).child(format!(
                        "{} · {}",
                        clock_short(self.library.elapsed),
                        p.pack.label()
                    ))),
            )
    }

    pub fn palette(&self) -> Palette {
        let mut p = self.prefs.kind.palette().with_pack(self.prefs.pack);
        // 自定义主题 CSS 里的 `--变量: #hex` 覆盖到色板上（官方也靠 CSS 变量换肤）
        p.apply_css(&self.prefs.css_override);
        p
    }

    /// 文本框改完之后的副作用：代理立刻生效、CSS 立刻重绘、全部落盘。
    pub fn after_field_edit(&mut self, f: crate::form::Field) {
        use crate::form::Field;
        match f {
            Field::Proxy => audio::set_proxy(&self.prefs.proxy),
            _ => {}
        }
        self.save();
    }

    /// 真连一次 AI 接口：GET {base}/models，带 Bearer key，结果回主线程弹 toast。
    pub fn probe_ai(&mut self, cx: &mut Context<Self>) {
        let base = self.prefs.ai_base.trim().trim_end_matches('/').to_string();
        if base.is_empty() {
            self.toast("先填接口地址", cx);
            return;
        }
        let key = self.prefs.ai_key.trim().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.ai_probe = Some(rx);
        self.toast("正在连接…", cx);
        std::thread::spawn(move || {
            let url = format!("{}/models", base);
            let req = ureq::get(&url).timeout(std::time::Duration::from_secs(12));
            let req = if key.is_empty() {
                req
            } else {
                req.set("Authorization", &format!("Bearer {}", key))
            };
            let msg = match req.call() {
                Ok(resp) => {
                    let body = resp.into_string().unwrap_or_default();
                    let n = serde_json::from_str::<serde_json::Value>(&body)
                        .ok()
                        .and_then(|v| v.get("data").and_then(|d| d.as_array()).map(|a| a.len()))
                        .unwrap_or(0);
                    if n > 0 {
                        format!("连接成功 · {} 个模型", n)
                    } else {
                        "连接成功（返回里没有模型清单）".to_string()
                    }
                }
                Err(ureq::Error::Status(code, resp)) => {
                    let body = resp.into_string().unwrap_or_default();
                    let tail: String = body.chars().take(80).collect();
                    format!("HTTP {} · {}", code, tail)
                }
                Err(e) => format!("连不上：{}", e),
            };
            let _ = tx.send(msg);
        });
    }

    /// 当前翻译配置（真壳 `trConfig()`）。
    pub fn tr_config(&self) -> crate::translate::Config {
        crate::translate::Config {
            engine: self.prefs.tr_engine.clone(),
            target: self.prefs.tr_target.clone(),
            endpoint: self.prefs.tr_endpoint.clone(),
            key: self.prefs.tr_key.clone(),
            region: self.prefs.tr_region.clone(),
            model: self.prefs.tr_model.clone(),
        }
    }

    /// 真壳 `trReady()`：开关开着、且引擎需要的凭据齐了。
    pub fn tr_ready(&self) -> bool {
        if !self.prefs.translate_auto {
            return false;
        }
        match self.prefs.tr_engine.as_str() {
            "mymemory" | "google" => true,
            _ => !self.prefs.tr_key.trim().is_empty(),
        }
    }

    /// 设置页「测试翻译」：真翻一句，结果显示在状态行。
    pub fn probe_translate(&mut self, cx: &mut Context<Self>) {
        let cfg = self.tr_config();
        let (tx, rx) = std::sync::mpsc::channel();
        self.tr_probe = Some(rx);
        self.tr_status = Some(("正在翻译…".into(), false));
        std::thread::spawn(move || {
            let _ = tx.send(crate::translate::probe(&cfg));
        });
        cx.notify();
    }

    /// 离线整集转写（真壳的「打包 ASR」在 GPUI 壳里的落地）：
    /// 有缓存直接读，没有就下载 / 读本地文件，再交给 faster-whisper。
    /// 打开「跳过静音 / 响度均衡」时，给当前集算一次音频图（有缓存直读）。
    /// 真壳在 WebAudio 里实时采样；这里解码整条音轨算 50ms RMS，两种实验开关共用。
    pub fn ensure_graph(&mut self, cx: &mut Context<Self>) {
        if !(self.prefs.skip_silence || self.prefs.loudness) {
            self.graph = None;
            self.graph_key.clear();
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        if self.graph_key == ep.id && (self.graph.is_some() || self.graph_busy) {
            return;
        }
        if self.graph_fail == ep.id {
            return;
        }
        if let Some(g) = crate::audiograph::load_cached(&ep.id) {
            self.graph = Some(g);
            self.graph_key = ep.id;
            return;
        }
        if self.graph_busy {
            return;
        }
        let src = ep_audio(&ep.audio_url);
        if src.is_empty() {
            self.graph_key = ep.id;
            self.graph = None;
            return;
        }
        let (tx, rx) = std::sync::mpsc::channel();
        self.graph_rx = Some(rx);
        self.graph_busy = true;
        self.graph_key = ep.id.clone();
        let id = ep.id.clone();
        let url = src;
        std::thread::spawn(move || {
            let r = (|| -> Result<crate::audiograph::Graph, String> {
                let g = if url.starts_with("http") {
                    crate::audiograph::analyze_url(&url, &id)?
                } else {
                    crate::audiograph::analyze_file(std::path::Path::new(&url))?
                };
                crate::audiograph::store_cached(&id, &g);
                Ok(g)
            })();
            let _ = tx.send((id, r));
        });
        cx.notify();
    }

    /// 响度均衡：按当前秒的音频图 RMS 算增益，叠加用户音量与音量上限。
    fn apply_loudness(&mut self) {
        let base = self.volume;
        let want = if self.prefs.loudness {
            if let Some(g) = self.graph.as_ref() {
                (base * g.gain_at(self.library.elapsed)).clamp(0., 1.)
            } else {
                base
            }
        } else {
            base
        };
        if (want - self.loud_gain).abs() > 0.02 {
            self.loud_gain = want;
            self.audio.set_volume(want);
            if std::env::var("MYT_GRAPH_DEBUG").is_ok() {
                use std::io::Write;
                if let Ok(mut f) = std::fs::OpenOptions::new()
                    .create(true)
                    .append(true)
                    .open(crate::store::dir().join("graph-debug.log"))
                {
                    let _ = f.write_all(
                        format!("gain {:.2} @ {:.1}s\n", want, self.library.elapsed).as_bytes(),
                    );
                }
            }
        }
    }

    pub fn transcribe_current(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在播的单集", cx);
            return;
        };
        if self.asr_busy {
            return;
        }
        if let Some(segs) = crate::asr::load_cached(&ep.id) {
            let n = segs.len();
            self.apply_asr(&ep.id, segs);
            self.asr_status = Some((format!("已转写 {n} 段（缓存）"), false));
            self.toast(&format!("已载入缓存转写 · {n} 段"), cx);
            cx.notify();
            return;
        }
        let eng = crate::asr::engine();
        if !eng.ok {
            let why = eng.why.clone();
            self.asr_status = Some((why.clone(), true));
            self.toast(&why, cx);
            cx.notify();
            return;
        }
        let model = match self.prefs.asr_model.as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            _ => "small.en",
        }
        .to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.asr_rx = Some(rx);
        self.asr_busy = true;
        self.asr_status = Some(("转写中…（整集，CPU 跑，可能要几分钟）".into(), false));
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        std::thread::spawn(move || {
            let r = (|| -> Result<Vec<crate::asr::Seg>, String> {
                let path = if url.starts_with("http") {
                    crate::asr::fetch_audio(&url, &id)?
                } else {
                    std::path::PathBuf::from(&url)
                };
                crate::asr::transcribe(&path, &model, "en", 0.)
            })();
            let _ = tx.send((id, r));
        });
        cx.notify();
    }

    /// 把转写结果装成 `transcript::Doc`（只有整句，没有词级时间；真壳词级 JSON 才带 words）。
    fn apply_asr(&mut self, id: &str, segs: Vec<crate::asr::Seg>) {
        let audio_secs = self
            .library
            .episodes
            .iter()
            .find(|e| e.id == id)
            .map(|e| e.seconds as f64)
            .unwrap_or(0.);
        let cues: Vec<transcript::Cue> = segs
            .iter()
            .map(|s| transcript::Cue {
                t: s.t,
                en: s.text.clone(),
                zh: None,
                words: Vec::new(),
            })
            .collect();
        crate::asr::store_cached(id, &segs);
        let is_current = self.current_episode().map(|e| e.id == id).unwrap_or(false);
        if is_current {
            self.doc = Some(transcript::Doc { cues, audio_secs });
            self.doc_for = id.to_string();
        }
    }

    /// 播放时把「当前句 + 后三句」里缺中文的排进后台翻译（真壳 `trPrimeCues`）。
    pub fn tr_prime(&mut self, cx: &mut Context<Self>) {
        if !self.tr_ready() {
            return;
        }
        let Some(doc) = self.doc.as_ref() else { return };
        let t = self.library.elapsed as f64;
        let Some(mut i) = doc.cues.iter().rposition(|c| c.t <= t) else {
            return;
        };
        // 缓存命中要立刻回填（真壳 TR_CACHE 命中直接 cue.zh = v，不发请求）
        let mut filled = 0;
        if let Some(doc) = self.doc.as_mut() {
            let mut j = i;
            while j < doc.cues.len() && j < i + 4 {
                let c = &mut doc.cues[j];
                if c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true) {
                    if let Some(zh) = crate::translate::cached(c.en.trim()) {
                        c.zh = Some(zh);
                        filled += 1;
                    }
                }
                j += 1;
            }
        }
        let Some(doc) = self.doc.as_ref() else { return };
        if filled > 0 {
            cx.notify();
        }
        let mut want: Vec<String> = Vec::new();
        while i < doc.cues.len() && want.len() < 4 {
            let c = &doc.cues[i];
            let text = c.en.trim();
            let missing = c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true);
            if !text.is_empty()
                && missing
                && !self.tr_inflight.contains(text)
                && crate::translate::cached(text).is_none()
            {
                want.push(text.to_string());
                self.tr_inflight.insert(text.to_string());
            }
            i += 1;
        }
        if want.is_empty() {
            return;
        }
        let cfg = self.tr_config();
        let (tx, rx) = std::sync::mpsc::channel();
        self.tr_rx = Some(rx);
        std::thread::spawn(move || {
            let mut pairs = Vec::new();
            for text in want {
                if let Ok(out) = crate::translate::translate_batch(&cfg, &[text.clone()]) {
                    if let Some(zh) = out.into_iter().next() {
                        if !zh.trim().is_empty() {
                            crate::translate::put(&text, &zh);
                            pairs.push((text, zh));
                        }
                    }
                }
            }
            let _ = tx.send(pairs);
        });
        cx.notify();
    }

    /// 目录节目 + 自定义订阅合成一张单集表（搜索 / 库 / 队列都读它）。
    pub fn sync_custom_episodes(&mut self) {
        let mut eps = self.library.catalog.episodes.clone();
        for c in self.library.custom.iter() {
            eps.extend(c.episodes());
        }
        self.library.episodes = eps;
        for q in self.library.queue.iter_mut() {
            if let Some(e) = self.library.episodes.iter().find(|e| e.id == q.id) {
                *q = e.clone();
            }
        }
    }

    /// 订一档外部 feed：已订过就直接选中；没订过排进后台队列去拉。
    pub fn subscribe_feed(&mut self, url: String, cx: &mut Context<Self>) {
        let url = url.trim().to_string();
        if !url.starts_with("http") {
            self.toast("地址要以 http(s) 开头", cx);
            return;
        }
        let slug = format!("u:{}", crate::art::key_of(&url));
        if let Some(c) = self.library.custom.iter().find(|c| c.slug() == slug) {
            let name = c.name.clone();
            self.library.subscribed.insert(slug);
            self.save();
            self.toast(&format!("已在订阅里：{}", name), cx);
            return;
        }
        if self.feed_waiting.as_deref() == Some(url.as_str())
            || self.pending_feeds.iter().any(|u| u == &url)
        {
            self.toast("这一档正在拉取…", cx);
            return;
        }
        self.pending_feeds.push(url);
        self.pump_feed_queue(cx);
        self.toast("正在读取 feed…", cx);
    }

    /// 队列里一次只拉一条，拉完在 tick 里接着下一条。
    pub fn pump_feed_queue(&mut self, cx: &mut Context<Self>) {
        if self.feed_rx.is_some() {
            return;
        }
        let Some(url) = self.pending_feeds.first().cloned() else {
            return;
        };
        self.pending_feeds.remove(0);
        let (tx, rx) = std::sync::mpsc::channel();
        self.feed_rx = Some(rx);
        self.feed_waiting = Some(url.clone());
        std::thread::spawn(move || {
            let out = crate::feed::fetch_feed(&url);
            if let Ok(show) = &out {
                if !show.art.is_empty() {
                    let _ = crate::art::fetch_one(&show.slug(), &show.art);
                }
            }
            let _ = tx.send(out);
        });
        cx.notify();
    }

    /// 在线搜索：Apple Podcasts 的公开目录（真网络请求，结果里带 feed 与封面）。
    pub fn online_search(&mut self, term: String, cx: &mut Context<Self>) {
        if self.searching {
            return;
        }
        let term = term.trim().to_string();
        if term.is_empty() {
            self.toast("先输入关键词", cx);
            return;
        }
        self.searching = true;
        self.search_err = None;
        let (tx, rx) = std::sync::mpsc::channel();
        self.search_rx = Some(rx);
        std::thread::spawn(move || {
            let out = crate::feed::itunes_search(&term);
            if let Ok(hits) = &out {
                for h in hits.iter().filter(|h| !h.art.is_empty()) {
                    let key = format!("u:{}", crate::art::key_of(&h.feed));
                    let _ = crate::art::fetch_one(&key, &h.art);
                }
            }
            let _ = tx.send(out);
        });
        cx.notify();
    }

    /// 在线结果点「订阅」：先用搜索里的元信息立即建一档，再后台补齐最近单集。
    pub fn subscribe_hit(
        &mut self,
        feed: String,
        name: String,
        art: String,
        author: String,
        cx: &mut Context<Self>,
    ) {
        let slug = format!("u:{}", crate::art::key_of(&feed));
        if !self.library.custom.iter().any(|c| c.slug() == slug) {
            self.library.custom.insert(
                0,
                data::CustomShow {
                    name: name.clone(),
                    feed: feed.clone(),
                    art,
                    author,
                    items: Vec::new(),
                },
            );
        }
        self.library.subscribed.insert(slug);
        self.sync_custom_episodes();
        // 启动时按磁盘缓存重建「文字稿库」索引（与真壳 IndexedDB 的恢复语义一致）
        self.library.indexed = self
            .library
            .episodes
            .iter()
            .filter(|e| crate::transcript::cached(e).is_some())
            .map(|e| e.id.clone())
            .collect();
        self.save();
        self.toast(&format!("已订阅「{}」，正在补齐单集…", name), cx);
        if !self.pending_feeds.iter().any(|u| u == &feed) {
            self.pending_feeds.push(feed);
        }
        self.pump_feed_queue(cx);
    }

    fn start_clock(&mut self, cx: &mut Context<Self>) {
        cx.spawn(async move |this, cx| {
            loop {
                cx.background_executor()
                    .timer(Duration::from_millis(100))
                    .await;
                let alive = this.update(cx, |this, cx| {
                    this.tick(cx);
                    cx.notify();
                });
                if alive.is_err() {
                    break;
                }
            }
        })
        .detach();
    }

    // ---------------- 视频播放页（真壳 #page-video / renderVideo） ----------------

    /// 当前视频：(路径, 名字)。
    pub fn video_current(&self) -> Option<(String, String)> {
        self.library.videos.get(self.library.video_i).cloned()
    }

    /// 真壳的 `myt-video-progress:<id>`，这里用 (路径, 秒) 存。
    fn video_saved_pos(&self, path: &str) -> f64 {
        self.saved
            .video_pos
            .iter()
            .find(|(p, _)| p == path)
            .map(|(_, s)| *s as f64)
            .unwrap_or(0.)
    }

    /// 导入一个视频（真壳是本地文件页拖入；这边用系统文件对话框）。
    pub fn video_import(&mut self, cx: &mut Context<Self>) {
        let mut dlg = rfd::FileDialog::new().set_title("导入视频");
        for e in ["mp4", "m4v", "mov", "webm", "mkv", "avi"] {
            dlg = dlg.add_filter(e.to_uppercase(), &[e]);
        }
        let picked = dlg.pick_file();
        let Some(path) = picked else {
            if let Ok(v) = std::env::var("MYT_VIDEO") {
                if !v.is_empty() {
                    let name = std::path::Path::new(&v)
                        .file_name()
                        .map(|s| s.to_string_lossy().to_string())
                        .unwrap_or_else(|| v.clone());
                    if !self.library.videos.iter().any(|(p, _)| p == &v) {
                        self.library.videos.push((v, name));
                        self.library.video_i = self.library.videos.len() - 1;
                        self.video_open(cx);
                    }
                }
            }
            return;
        };
        let p = path.to_string_lossy().to_string();
        let name = path
            .file_name()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| p.clone());
        if !self.library.videos.iter().any(|(q, _)| q == &p) {
            self.library.videos.push((p, name));
        }
        self.library.video_i = self.library.videos.len() - 1;
        self.video_open(cx);
    }

    /// 选中某条视频并开播（真壳 renderVideo + bindVideoExtras 的合并动作）。
    pub fn video_open(&mut self, cx: &mut Context<Self>) {
        self.vid = None;
        self.vid_img = None;
        self.vid_cues.clear();
        self.vid_err = None;
        self.vid_dur = 0.;
        let Some((path, _)) = self.video_current() else {
            return;
        };
        if !std::path::Path::new(&path).exists() {
            self.vid_err = Some("这个本地视频文件不见了，请重新导入。".into());
            cx.notify();
            return;
        }
        let base = self.video_saved_pos(&path);
        let wav = crate::video::prepare_audio(&path)
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_else(|| path.clone());
        self.audio.stop();
        self.audio.play(&wav, "video", 0);
        self.vid = crate::video::Frames::open(&path, base, 640, 360);
        self.vid_playing = true;
        if base >= 8. && self.video_saved_pos(&path) > 0. {
            self.toast(&format!("从 {} 继续", crate::data::clock(base as f32)), cx);
        }
        self.start_video_asr();
        cx.notify();
    }

    /// 视频页暂停 / 继续：画面流跟着停 / 从当前时钟重开。
    pub fn video_toggle(&mut self, cx: &mut Context<Self>) {
        let Some((path, _)) = self.video_current() else {
            return;
        };
        if self.vid_playing {
            self.audio.pause();
            self.vid_playing = false;
            self.vid = None;
        } else {
            let at = if self.vid_dur > 1. {
                self.audio.shared.pos()
            } else {
                self.video_saved_pos(&path)
            };
            if self.vid_dur <= 1. {
                let wav = crate::video::prepare_audio(&path)
                    .map(|p| p.to_string_lossy().to_string())
                    .unwrap_or_else(|| path.clone());
                self.audio.play(&wav, "video", 0);
                self.audio.seek((at * 1000.) as u64);
            } else {
                self.audio.resume();
            }
            self.vid = crate::video::Frames::open(&path, at, 640, 360);
            self.vid_img = None;
            self.vid_playing = true;
            self.start_video_asr();
        }
        cx.notify();
    }

    pub fn video_seek(&mut self, secs: f64, cx: &mut Context<Self>) {
        let Some((path, _)) = self.video_current() else {
            return;
        };
        self.audio.seek((secs.max(0.) * 1000.) as u64);
        if self.vid_playing {
            self.vid = crate::video::Frames::open(&path, secs, 640, 360);
            self.vid_img = None;
        }
        cx.notify();
    }

    /// 本机模型整条转写（真壳是 `video_asr_start` 流式；这里一次出结果，
    /// 状态行写清楚，符合「字幕晚一两句出现」的口径）。
    fn start_video_asr(&mut self) {
        if self.vid_asr.is_some() || !self.vid_cues.is_empty() || self.vid_asr_rx.is_some() {
            return;
        }
        let Some((path, _)) = self.video_current() else {
            return;
        };
        if !crate::asr::engine().ok {
            self.vid_asr = Some(("本机识别模型未就绪（设置 › 模型管理）".into(), true));
            return;
        }
        let (tx, rx) = std::sync::mpsc::channel();
        // 存档里的模型名是界面口径（en-mini / en-standard），faster-whisper 只认尺寸名
        let model = match self.prefs.asr_model.as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            "zh-standard" => "medium",
            _ => "small.en",
        }
        .to_string();
        // 视频是现场音，语言交给模型自己判（真壳也是浏览器侧模型自适应）
        let lang = "auto".to_string();
        std::thread::spawn(move || {
            // 转写用抽出来的音轨（WAV），避免再依赖视频容器解码器
            let wav = crate::video::prepare_audio(&path);
            let target = wav.unwrap_or_else(|| std::path::PathBuf::from(path));
            let r = crate::asr::transcribe(&target, &model, &lang, 0.);
            let _ = tx.send(r);
        });
        self.vid_asr_rx = Some(rx);
        self.vid_asr = Some(("正在用本机模型转写…（晚一两句出现）".into(), false));
    }

    pub fn video_clock(&self) -> f64 {
        if self.vid_dur > 0.5 && self.audio.shared.len() > 0.5 {
            self.audio.shared.pos()
        } else {
            self.vid.as_ref().map(|v| v.pos()).unwrap_or(0.)
        }
    }

    pub fn video_total(&self) -> f64 {
        let a = self.audio.shared.len();
        if a > 0.5 { a } else { self.vid_dur }
    }

    /// 当前句字幕（按时间轴取，和阅读页同一套 cue 语义）。
    pub fn video_cue(&self, t: f64) -> Option<String> {
        let i = self.vid_cues.iter().rposition(|c| c.t <= t + 0.05)?;
        self.vid_cues.get(i).map(|c| c.text.clone())
    }

    pub fn tick(&mut self, cx: &mut Context<Self>) {
        self.float_sync(cx);
        // 文字稿后台拉取完成？
        if let Some(rx) = self.doc_rx.as_ref() {
            if let Ok(doc) = rx.try_recv() {
                if doc.is_some() {
                    self.doc = doc;
                }
                // 真壳语义：打开过的单集自动进「文字稿库」索引
                if self
                    .doc
                    .as_ref()
                    .map(|d| !d.cues.is_empty())
                    .unwrap_or(false)
                {
                    let id = self.doc_for.clone();
                    self.library.indexed.insert(id);
                }
                self.doc_rx = None;
            }
        }
        // 视频页：抽帧、时钟对齐、进度落盘、转写结果
        if self.autoplay_video && self.page == Page::Video {
            self.autoplay_video = false;
            self.video_open(cx);
        }
        if self.page == Page::Video {
            let mut latest: Option<Vec<u8>> = None;
            let mut fw = 0u32;
            let mut fh = 0u32;
            if let Some(v) = self.vid.as_mut() {
                while let Some(f) = v.poll() {
                    latest = Some(f);
                }
                fw = v.w;
                fh = v.h;
            }
            if let Some(buf) = latest {
                self.vid_img = crate::video::render(&buf, fw, fh);
            }
            let apos = self.audio.shared.pos();
            let alen = self.audio.shared.len();
            if alen > 0.5 {
                self.vid_dur = alen;
            }
            let mut reopen: Option<f64> = None;
            if self.vid_playing && self.vid_dur > 0.5 && apos > 0.5 {
                if let Some(v) = self.vid.as_ref() {
                    if (apos - v.pos()).abs() > 0.8 {
                        reopen = Some(apos);
                    }
                }
            }
            if let Some(at) = reopen {
                if let Some((path, _)) = self.video_current() {
                    self.vid = crate::video::Frames::open(&path, at, 640, 360);
                }
            }
            if self.vid_playing
                && self.vid_dur > 1.
                && !self.audio.shared.is_playing()
                && apos >= self.vid_dur - 1.
            {
                self.vid_playing = false;
                self.vid = None;
            }
            // 进度落盘（真壳 timeupdate 里每 2s 写一次 `myt-video-progress:<id>`）
            if self.vid_playing {
                let t = self.video_clock() as f32;
                if let Some((path, _)) = self.video_current() {
                    let should = self
                        .saved
                        .video_pos
                        .iter()
                        .find(|(p, _)| p == &path)
                        .map(|(_, v)| (t - *v).abs() > 2.)
                        .unwrap_or(t > 2.);
                    if should {
                        if let Some(slot) =
                            self.saved.video_pos.iter_mut().find(|(p, _)| p == &path)
                        {
                            slot.1 = t;
                        } else {
                            self.saved.video_pos.push((path, t));
                        }
                    }
                }
            }
            if let Some(rx) = self.vid_asr_rx.as_ref() {
                if let Ok(res) = rx.try_recv() {
                    self.vid_asr_rx = None;
                    match res {
                        Ok(segs) => {
                            let n = segs.len();
                            self.vid_cues = segs;
                            self.vid_asr =
                                Some((format!("转写完成 · {n} 句（拖动后从新位置重来）"), false));
                        }
                        Err(e) => self.vid_asr = Some((format!("转写失败：{e}"), true)),
                    }
                }
            }
        }
        let duration = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        if self.library.playing {
            if self.audio.shared.is_playing() {
                // 真实解码线程给的位置（可被拖动/暂停）
                self.library.elapsed = self.audio.shared.pos() as f32;
            } else if self
                .current_episode()
                .map(|e| e.audio_url.is_empty())
                .unwrap_or(true)
            {
                // 这集没有音频地址：按倍速走模拟进度
                self.library.elapsed += 0.25 * self.prefs.speed;
                if self.library.elapsed >= duration {
                    self.next_episode();
                }
            } else if !self
                .audio
                .shared
                .loading
                .load(std::sync::atomic::Ordering::Relaxed)
                && self.library.elapsed >= duration - 1.
            {
                self.next_episode();
            }
        }
        if let Some(at) = self.toast_hide_at {
            if std::time::Instant::now() >= at {
                self.toast = None;
                self.toast_hide_at = None;
            }
        }
        if let Some(rx) = self.ai_probe.as_ref() {
            if let Ok(msg) = rx.try_recv() {
                self.ai_probe = None;
                self.toast = Some(msg);
                self.toast_hide_at =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
            }
        }
        if self.tr_autotest {
            self.tr_autotest = false;
            self.probe_translate(cx);
        }
        if self.asr_autotest {
            self.asr_autotest = false;
            self.transcribe_current(cx);
        }
        // 离线 ASR 结果
        if let Some(rx) = self.asr_rx.as_ref() {
            if let Ok((id, res)) = rx.try_recv() {
                self.asr_rx = None;
                self.asr_busy = false;
                match res {
                    Ok(segs) => {
                        let n = segs.len();
                        self.apply_asr(&id, segs);
                        self.asr_status = Some((format!("转写完成 · {n} 段"), false));
                        self.toast = Some(format!("离线转写完成 · {n} 段，可继续自动翻译"));
                        self.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(3200),
                        );
                    }
                    Err(e) => {
                        self.asr_status = Some((format!("失败：{e}"), true));
                        self.toast = Some(format!("离线转写失败：{e}"));
                        self.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(4000),
                        );
                    }
                }
            }
        }
        // 自动翻译：设置页「测试」结果
        if let Some(rx) = self.tr_probe.as_ref() {
            if let Ok(res) = rx.try_recv() {
                self.tr_probe = None;
                self.tr_status = Some(match res {
                    Ok(msg) => (format!("可用：{msg}"), false),
                    Err(e) => (format!("失败：{e}"), true),
                });
            }
        }
        // 自动翻译：后台译文回填（真壳 `cue.zh = out[i]` 后重绘对应节点）
        if let Some(rx) = self.tr_rx.as_ref() {
            if let Ok(pairs) = rx.try_recv() {
                self.tr_rx = None;
                for (text, zh) in pairs {
                    self.tr_inflight.remove(&text);
                    let mut n = 0;
                    if let Some(doc) = self.doc.as_mut() {
                        for c in doc.cues.iter_mut() {
                            if c.en.trim() == text
                                && c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true)
                            {
                                c.zh = Some(zh.clone());
                                n += 1;
                            }
                        }
                    }
                    if n > 0 {
                        self.toast = Some(format!("已自动翻译 {n} 句"));
                        self.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(2200),
                        );
                        // 译文写进了 doc：必须主动重绘，否则阅读页停在旧帧
                        cx.notify();
                    }
                }
            }
        }
        // 真壳 `trPrimeCues` 是按「当前句变化」触发，暂停在阅读页也照翻，不只播放时
        if self.tr_ready() && self.tr_rx.is_none() {
            let now = std::time::Instant::now();
            if now.duration_since(self.tr_last_prime) > std::time::Duration::from_millis(1500) {
                self.tr_last_prime = now;
                self.tr_prime(cx);
            }
        }
        self.library.elapsed = self.library.elapsed.min(duration);
        // 音频图：结果回填 / 开关或单集变化时算一次
        if let Some(rx) = self.graph_rx.as_ref() {
            if let Ok((id, res)) = rx.try_recv() {
                self.graph_rx = None;
                self.graph_busy = false;
                match res {
                    Ok(g) => {
                        if self.current_episode().map(|e| e.id == id).unwrap_or(false) {
                            self.graph = Some(g);
                            self.graph_key = id;
                        }
                    }
                    Err(e) => {
                        self.graph_fail = id.clone();
                        self.toast = Some(format!("音频图分析失败：{e}"));
                        self.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(3200),
                        );
                    }
                }
                cx.notify();
            }
        }
        self.ensure_graph(cx);
        // 跳过静音：超过 1.2s 的静音直接跳到区间末尾（真壳 `skipSilence`）
        if self.library.playing && self.prefs.skip_silence {
            if let Some(end) = self
                .graph
                .as_ref()
                .and_then(|g| g.silence_end(self.library.elapsed))
            {
                if end > self.library.elapsed + 0.05 {
                    if std::env::var("MYT_GRAPH_DEBUG").is_ok() {
                        use std::io::Write;
                        if let Ok(mut f) = std::fs::OpenOptions::new()
                            .create(true)
                            .append(true)
                            .open(crate::store::dir().join("graph-debug.log"))
                        {
                            let _ = f.write_all(
                                format!("skip {:.2} -> {:.2}\n", self.library.elapsed, end)
                                    .as_bytes(),
                            );
                        }
                    }
                    self.set_elapsed(end);
                    self.toast = Some("跳过静音".into());
                }
            }
        }
        self.apply_loudness();
        // 跳过广告章节：章节标题含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章
        if self.library.playing && self.prefs.skip_chapter_ads {
            let chs = self.chapters();
            if chs.len() >= 2 {
                if let Some(i) = chs.iter().rposition(|(t, _)| *t <= self.library.elapsed) {
                    let title = chs[i].1.to_lowercase();
                    let hit = ["ad", "sponsor", "广告", "赞助", "intro", "outro", "promo"]
                        .iter()
                        .any(|k| title.contains(k));
                    if hit && i + 1 < chs.len() && chs[i + 1].0 > self.library.elapsed + 1. {
                        let next = chs[i + 1].0;
                        self.set_elapsed(next);
                        self.toast = Some("跳过广告章节".into());
                    }
                }
            }
        }
        if let Some(at) = self.sleep_until {
            if std::time::Instant::now() >= at {
                self.sleep_until = None;
                self.prefs.sleep_min = 0;
                self.set_playing(false);
                self.toast = Some("睡眠定时到，已暂停".to_string());
            }
        }
        if let Some(err) = self.audio.shared.take_error() {
            self.toast = Some(err);
        }
        // 手填 RSS / OPML 导入的 feed 解析结果
        if let Some(rx) = self.feed_rx.as_ref() {
            match rx.try_recv() {
                Ok(Ok(show)) => {
                    self.feed_rx = None;
                    self.feed_waiting = None;
                    let n = show.items.len();
                    let name = show.name.clone();
                    let slug = show.slug();
                    self.library.custom.retain(|c| c.slug() != slug);
                    self.library.custom.insert(0, show);
                    self.library.subscribed.insert(slug);
                    self.sync_custom_episodes();
                    self.save();
                    self.toast = Some(format!("已订阅「{}」· {} 集", name, n));
                    self.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
                }
                Ok(Err(e)) => {
                    self.feed_rx = None;
                    self.feed_waiting = None;
                    self.toast = Some(e);
                    self.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(3200));
                }
                Err(std::sync::mpsc::TryRecvError::Empty) => {}
                Err(_) => {
                    self.feed_rx = None;
                    self.feed_waiting = None;
                }
            }
        }
        // 在线搜索（Apple Podcasts）
        if let Some(rx) = self.search_rx.as_ref() {
            match rx.try_recv() {
                Ok(Ok(hits)) => {
                    self.search_rx = None;
                    self.searching = false;
                    self.search_err = None;
                    self.search_hits = hits;
                }
                Ok(Err(e)) => {
                    self.search_rx = None;
                    self.searching = false;
                    self.search_hits.clear();
                    self.search_err = Some(e);
                }
                Err(std::sync::mpsc::TryRecvError::Empty) => {}
                Err(_) => {
                    self.search_rx = None;
                    self.searching = false;
                }
            }
        }
        // 封面后台下载完，重绘一帧把真图换上去
        let v = crate::art::version();
        if v != self.art_seen {
            self.art_seen = v;
        }
        if self.last_save.elapsed().as_secs() >= 5 {
            self.save();
        }
    }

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
        self.audio.set_speed(self.prefs.speed);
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
        self.saved = saved;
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
                let fresh = match &self.log_seen {
                    Some((id, last)) => id != &ep.id || pos.saturating_sub(*last) >= 15,
                    None => true,
                };
                if fresh {
                    let delta = match &self.log_seen {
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
                    self.log_seen = Some((ep.id.clone(), pos));
                }
            }
        }
        let mut saved = store::Saved {
            v: store::SCHEMA,
            favorites: self.library.favorites.iter().cloned().collect(),
            bookmarks: self.library.bookmarks.clone(),
            videos: self.library.videos.clone(),
            video_pos: {
                let mut v = self.saved.video_pos.clone();
                if let Some((path, _)) = self.library.videos.get(self.library.video_i) {
                    if self.vid_dur > 1. && !self.vid_playing && !path.is_empty() {
                        let secs = self.audio.shared.pos() as f32;
                        if let Some(slot) = v.iter_mut().find(|(p, _)| p == path) {
                            slot.1 = secs;
                        } else if secs > 1. {
                            v.push((path.clone(), secs));
                        }
                    }
                }
                self.saved.video_pos = v.clone();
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
        if self.graph_env_forced {
            saved.skip_silence = false;
            saved.loudness = false;
        }
        store::save(&saved);
        self.saved = saved;
        self.last_save = std::time::Instant::now();
    }

    /// 分享浮层三项：复制单集链接 / 导出双语文字稿（SRT）/ 分享当前句。
    /// 都是真动作：剪贴板走 `cmd /C clip`，导出真写文件，当前句取 `doc.cues` 里正在播的那条。
    pub fn share_action(&mut self, which: usize, cx: &mut gpui::Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在播的单集", cx);
            return;
        };
        match which {
            0 => {
                let url = format!("myt://episode/{}/{}", ep.slug, ep.id);
                copy_to_clipboard(&url);
                self.toast("单集链接已复制", cx);
            }
            1 => {
                let Some(doc) = self.doc.as_ref() else {
                    self.toast("这一集还没有文字稿，导出不了", cx);
                    return;
                };
                let mut out = String::new();
                for (i, c) in doc.cues.iter().enumerate() {
                    let end = c.words.last().map(|w| w.e).unwrap_or(c.t + 4.);
                    out.push_str(&format!(
                        "{}\n{} --> {}\n{}\n{}\n\n",
                        i + 1,
                        srt_time(c.t),
                        srt_time(end),
                        c.en.trim(),
                        c.zh.clone().unwrap_or_default().trim()
                    ));
                }
                let dir = dirs_export();
                let _ = std::fs::create_dir_all(&dir);
                let name =
                    format!("{}-{}.srt", ep.slug, ep.id).replace(['/', '\\', ':', '*', '?'], "_");
                let path = dir.join(name);
                match std::fs::write(&path, out) {
                    Ok(_) => self.toast(format!("已导出 {}", path.display()), cx),
                    Err(e) => self.toast(format!("导出失败：{e}"), cx),
                }
            }
            _ => {
                let t = self.library.elapsed as f64;
                let cue = self
                    .doc
                    .as_ref()
                    .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t).cloned());
                let text = match cue {
                    Some(c) => format!(
                        "{} @ {}\n{}\n{}",
                        short(&ep.title, 40),
                        clock(c.t as f32),
                        c.en.trim(),
                        c.zh.clone().unwrap_or_default().trim()
                    ),
                    None => format!("{} @ {}", short(&ep.title, 40), clock(self.library.elapsed)),
                };
                copy_to_clipboard(&text);
                self.toast("当前句已复制（带时间戳）", cx);
            }
        }
    }

    /// 精听第 3 步：当前句连播 `times` 遍（真 seek 回句首，不靠 UI 假装）。
    pub fn repeat_cue(&mut self, times: u8) {
        let t = self.library.elapsed as f64;
        let range = self.doc.as_ref().and_then(|doc| {
            let cue = doc.cues.iter().rev().find(|c| c.t <= t)?;
            let start = (cue.t * 1000.).max(0.) as u64;
            let end = cue
                .words
                .last()
                .map(|w| w.e * 1000.)
                .unwrap_or((cue.t + 6.) * 1000.)
                .max(start as f64 + 800.) as u64;
            Some((start, end))
        });
        let Some((start, end)) = range else {
            return;
        };
        let audio = self.audio.clone();
        std::thread::spawn(move || {
            for _ in 0..times {
                audio.seek(start);
                audio.resume();
                let t0 = std::time::Instant::now();
                while (audio.shared.pos() * 1000.) < end as f64 && t0.elapsed().as_secs_f64() < 40.
                {
                    std::thread::sleep(std::time::Duration::from_millis(80));
                }
            }
            audio.pause();
        });
    }

    /// 取这一集的文字稿：优先磁盘缓存，其次后台拉，最后退回演示句表。
    pub fn load_doc_for(&mut self, ep: &Episode) {
        // 设置里关掉「文字稿」模块：不下载、不显示逐词字幕，只留音频
        if !self.module_on("transcript") {
            self.doc_for = ep.id.clone();
            self.doc = None;
            self.doc_rx = None;
            return;
        }
        if self.doc_for == ep.id && self.doc.is_some() {
            return;
        }
        self.doc_for = ep.id.clone();
        self.doc = transcript::cached(ep);
        if self
            .doc
            .as_ref()
            .map(|d| !d.cues.is_empty())
            .unwrap_or(false)
        {
            self.library.indexed.insert(ep.id.clone());
        }
        self.doc_rx = None;
        if self.doc.is_none() {
            self.doc = Some(transcript::demo_cues());
            self.doc_rx = transcript::fetch(ep);
        }
    }

    pub fn cues(&self) -> Vec<transcript::Cue> {
        match self.doc.as_ref() {
            Some(d) if !d.cues.is_empty() => d.cues.clone(),
            _ => transcript::demo_cues().cues,
        }
    }

    /// 真正开始播当前这集：有音频地址就交给解码线程。
    pub fn play_current(&mut self) {
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        self.library.live = false;
        self.load_doc_for(&ep);
        let src = ep_audio(&ep.audio_url);
        if src.is_empty() {
            self.audio.stop();
            self.library.playing = false;
        } else {
            self.audio.play(&src, &ep.title, ep.seconds as u64 * 1000);
        }
    }

    /// 迷你窗快照：真壳 `mini` 页面收到的就是这几个字段（标题 / meta / 当前句 / 进度）。
    fn mini_snap(&self) -> crate::floatwin::Snap {
        let ep = self.current_episode();
        let title = if self.library.live {
            self.library.live_name.clone()
        } else {
            ep.map(|e| e.title.clone())
                .unwrap_or_else(|| "未在播放".into())
        };
        let meta = if self.library.live {
            "直播".to_string()
        } else {
            match ep {
                Some(e) => format!("{} · {}", e.show, e.date),
                None => String::new(),
            }
        };
        let (en, zh) = if self.prefs.subtitles_on {
            self.doc
                .as_ref()
                .and_then(|d| {
                    d.cues
                        .iter()
                        .rev()
                        .find(|c| c.t <= self.library.elapsed as f64)
                })
                .map(|c| (c.en.clone(), c.zh.clone().unwrap_or_default()))
                .unwrap_or_default()
        } else {
            (String::new(), String::new())
        };
        crate::floatwin::Snap {
            title,
            meta,
            en,
            zh,
            pos: self.library.elapsed,
            dur: ep.map(|e| e.seconds as f32).unwrap_or(0.),
            playing: self.library.playing,
            live: self.library.live,
            seed: ep.map(|e| e.slug.clone()).unwrap_or_default(),
            kind: self.prefs.kind,
            pack: self.prefs.pack,
        }
    }

    /// 主窗每 tick：推快照 + 执行迷你窗点下的按钮（真壳的 `mini-cmd` 回程）。
    fn float_sync(&mut self, cx: &mut Context<Self>) {
        self.float_open = crate::floatwin::is_open();
        crate::floatwin::publish(self.mini_snap());
        let cmds = crate::floatwin::take_cmds();
        if cmds.is_empty() {
            return;
        }
        for c in cmds {
            match c {
                crate::floatwin::Cmd::Toggle => self.toggle_play(),
                crate::floatwin::Cmd::Prev => self.prev_episode(),
                crate::floatwin::Cmd::Next => self.next_episode(),
                crate::floatwin::Cmd::Back => self.skip_by(-15.),
                crate::floatwin::Cmd::Fwd => self.skip_by(30.),
                crate::floatwin::Cmd::Seek(s) => self.set_elapsed(s),
                crate::floatwin::Cmd::Close => {}
            }
        }
        cx.notify();
    }

    /// 打开桌面迷你窗（真壳 `open_mini`）：贴主窗右下角，已开则只激活。
    pub fn toggle_float(&mut self, cx: &mut Context<Self>) {
        if crate::floatwin::is_open() {
            self.toast("迷你窗已经开着（右上角 ✕ 关掉）", cx);
            return;
        }
        let (x, y, w, h) = self.win_box;
        let px_x = (x + w - 360.).max(x + 8.);
        let px_y = (y + h - 176.).max(y + 8.);
        self.float_open = true;
        cx.spawn(async move |_, cx| {
            crate::floatwin::open(cx, px_x, px_y);
        })
        .detach();
        self.toast("已打开迷你窗（置顶、不占任务栏）", cx);
    }

    pub fn toggle_play(&mut self) {
        let next = !self.library.playing;
        self.set_playing(next);
    }

    pub fn set_playing(&mut self, on: bool) {
        self.library.playing = on;
        if on {
            if self
                .audio
                .shared
                .len_ms
                .load(std::sync::atomic::Ordering::Relaxed)
                == 0
            {
                self.play_current();
            } else {
                self.audio.resume();
            }
        } else {
            self.audio.pause();
        }
    }

    pub fn set_elapsed(&mut self, secs: f32) {
        let target = secs.max(0.);
        self.library.elapsed = target;
        let cur = self.audio.shared.pos() as f32;
        if (target - cur).abs() > 0.75
            && !self
                .audio
                .shared
                .loading
                .load(std::sync::atomic::Ordering::Relaxed)
        {
            self.audio.seek((target * 1000.) as u64);
        }
    }

    pub fn skip_by(&mut self, delta: f32) {
        let d = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        let target = (self.library.elapsed + delta).clamp(0., d);
        self.set_elapsed(target);
    }

    /// 任意直播流：radio-browser / 自建电台都走这里。
    pub fn tune_any(&mut self, name: &str, url: &str, cx: &mut Context<Self>) {
        if url.is_empty() {
            return;
        }
        if self.library.live && self.library.live_url == url {
            self.toggle_play();
            cx.notify();
            return;
        }
        self.prefs.station = None;
        self.library.live = true;
        self.library.playing = true;
        self.library.live_name = name.to_string();
        self.library.live_url = url.to_string();
        self.audio.play(url, name, 0);
        self.toast(format!("正在收听 {name}"), cx);
        cx.notify();
    }

    /// 选台：同一个台再点是暂停/继续，换台直接切流。
    pub fn tune_station(&mut self, i: usize, cx: &mut Context<Self>) {
        const URLS: [&str; 3] = [
            "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service",
            "https://npr-ice.streamguys1.com/live.mp3",
            "https://stream.srg-ssr.ch/m/rsc_de/mp3_128",
        ];
        const NAMES: [&str; 3] = ["BBC World Service", "NPR News Now", "Radio Swiss Classic"];
        if i >= URLS.len() {
            return;
        }
        if self.prefs.station == Some(i) && self.library.live {
            self.toggle_play();
        } else {
            self.prefs.station = Some(i);
            self.library.live = true;
            self.library.playing = true;
            self.audio.play(URLS[i], NAMES[i], 0);
            self.toast(format!("正在收听 {}", NAMES[i]), cx);
        }
        self.save();
        cx.notify();
    }

    /// 真壳 `#dockSleepBtn`：点一下就是**循环切换**睡眠档位，弹 toast，不开任何面板。
    /// 顺序：关 → 30 分 → 60 分 → 本集结束 → 关。
    pub fn sleep_cycle(&mut self, cx: &mut Context<Self>) {
        if self.prefs.sleep_episode {
            self.prefs.sleep_episode = false;
            self.set_sleep(0, cx);
            self.toast("已关闭睡眠定时。", cx);
        } else if self.prefs.sleep_min == 0 {
            self.set_sleep(30, cx);
            self.toast("已设置 30 分钟睡眠定时。", cx);
        } else if self.prefs.sleep_min <= 30 {
            self.set_sleep(60, cx);
            self.toast("已设置 60 分钟睡眠定时。", cx);
        } else {
            self.set_sleep(0, cx);
            self.prefs.sleep_episode = true;
            self.toast("本集结束后自动暂停。", cx);
        }
        self.save();
        cx.notify();
    }

    /// 真壳 `shareCurrentCue()`：把当前句画成 1080×1080 分享图并落盘（Downloads），弹 toast。
    /// 当前句为空时只弹警告，不弹任何面板。
    pub fn share_cue_card(&mut self, cx: &mut Context<Self>) {
        let t = self.library.elapsed as f64;
        let hit = self
            .doc
            .as_ref()
            .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t).cloned());
        let Some(cue) = hit else {
            self.toast("先播放到一句再分享。", cx);
            return;
        };
        if cue.en.trim().is_empty() && cue.zh.as_deref().unwrap_or("").trim().is_empty() {
            self.toast("先播放到一句再分享。", cx);
            return;
        }
        let show = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "MyTranscript".into());
        let sec = cue.t.max(0.).round() as i64;
        let card = crate::sharecard::Card {
            show: &show,
            en: cue.en.trim(),
            zh: cue.zh.as_deref().unwrap_or("").trim(),
            time: &clock(cue.t as f32),
            stem: format!("cue-{sec}"),
        };
        match crate::sharecard::render(&card) {
            Ok(path) => self.toast(format!("分享图已保存：{}", path.display()), cx),
            Err(e) => {
                // 平台没有 System.Drawing 时如实降级，并仍然给出可用的文本。
                let text = format!(
                    "{} @ {}\n{}\n{}",
                    show,
                    clock(cue.t as f32),
                    cue.en.trim(),
                    cue.zh.as_deref().unwrap_or("").trim()
                );
                copy_to_clipboard(&text);
                self.toast(format!("分享图不可用（{e}），已复制文本"), cx);
            }
        }
    }

    /// 睡眠定时：0 表示关；到点自动暂停。
    pub fn set_sleep(&mut self, minutes: u32, cx: &mut Context<Self>) {
        self.prefs.sleep_min = minutes;
        self.sleep_until = if minutes == 0 {
            None
        } else {
            Some(std::time::Instant::now() + std::time::Duration::from_secs(minutes as u64 * 60))
        };
        let msg = if minutes == 0 {
            "睡眠定时已关闭".to_string()
        } else {
            format!("{} 分钟后暂停播放", minutes)
        };
        self.toast(msg, cx);
    }

    pub fn set_volume(&mut self, v: f32) {
        self.volume = v.clamp(0., 1.);
        self.audio.set_volume(self.volume);
        self.audio.set_speed(self.prefs.speed);
    }

    pub fn current_episode(&self) -> Option<&Episode> {
        self.library.queue.get(self.library.current)
    }

    pub fn next_episode(&mut self) {
        let n = self.library.queue.len();
        if n == 0 {
            return;
        }
        // 自动连续播放关掉就是「播完即停」
        if !self.prefs.auto_next {
            self.library.playing = false;
            self.library.elapsed = 0.;
            return;
        }
        // 队列顺序：顺序 / 优先未听 / 随机
        let next = match self.prefs.queue_order.as_str() {
            "shuffle" => {
                let seed =
                    ((self.library.elapsed as u64) << 7) ^ (n as u64).wrapping_mul(2654435761);
                let mut i = (seed as usize) % n;
                if i == self.library.current && n > 1 {
                    i = (i + 1) % n;
                }
                i
            }
            "unplayed" => {
                let heard: Vec<String> = self
                    .library
                    .continued
                    .iter()
                    .map(|(id, _)| id.clone())
                    .collect();
                (1..=n)
                    .map(|k| (self.library.current + k) % n)
                    .find(|&i| !heard.iter().any(|h| h == &self.library.queue[i].id))
                    .unwrap_or((self.library.current + 1) % n)
            }
            _ => self.library.current + 1,
        };
        if next < n && (self.prefs.queue_order != "sequential" || self.library.current + 1 < n) {
            self.library.current = next;
            self.set_elapsed(0.);
            self.play_current();
        } else {
            self.library.playing = false;
            self.library.elapsed = 0.;
        }
    }

    pub fn prev_episode(&mut self) {
        if self.library.current > 0 {
            self.library.current -= 1;
            self.set_elapsed(0.);
            self.play_current();
        } else {
            self.library.elapsed = 0.;
        }
    }

    pub fn play_index(&mut self, index: usize, cx: &mut Context<Self>) {
        if index < self.library.queue.len() {
            self.library.current = index;
            self.set_elapsed(0.);
            self.library.playing = true;
            // 真桌面壳点单集是进「阅读页」（body.player-open 的逐句稿 + 底部 dock），
            // 不是手机原型的 #pv-cover 覆盖层；这里跟桌面走。覆盖层只在 MYT_PLAYER 下用于设计比对。
            if std::env::var("MYT_KEEP_OVERLAY").is_ok() {
                self.player_open = true;
            } else {
                self.player_open = false;
                self.page = Page::Reader;
            }
            self.sheet = None;
            self.play_current();
            cx.notify();
        }
    }

    /// 统一入口：单集若不在队列里就追加到队尾再播，避免「点了没进队列」。
    /// 文件拖进窗口：音频进「本地文件」，视频进「视频/本地」，和真壳一样落地即用。
    pub fn import_paths(&mut self, paths: &[std::path::PathBuf], cx: &mut Context<Self>) {
        let mut audio = 0usize;
        let mut video = 0usize;
        for path in paths {
            let ext = path
                .extension()
                .and_then(|e| e.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            let size = std::fs::metadata(path).map(|m| m.len()).unwrap_or(0);
            match ext.as_str() {
                "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus" => {
                    let p = path.to_string_lossy().to_string();
                    if !self.library.local_files.iter().any(|(x, _)| *x == p) {
                        self.library.local_files.push((p, size));
                        audio += 1;
                    }
                }
                "mp4" | "mov" | "mkv" | "webm" | "m4v" => {
                    let p = path.to_string_lossy().to_string();
                    let name = path
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_else(|| p.clone());
                    if !self.library.videos.iter().any(|(x, _)| *x == p) {
                        self.library.videos.push((p, name));
                        video += 1;
                    }
                }
                _ => {}
            }
        }
        if audio + video == 0 {
            self.toast("拖进来的文件不是音频或视频。", cx);
            return;
        }
        self.save();
        self.toast(format!("已导入 {} 个音频、{} 个视频", audio, video), cx);
        cx.notify();
    }

    // ---------------- 播放列表（真壳 myt-playlists） ----------------

    /// 新建一个空列表（真壳 `defaultPlaylist()` / 对话框「或新建」）
    pub fn pl_new(&mut self, name: &str) -> usize {
        let at = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        self.library.playlists.insert(
            0,
            crate::store::PlaylistSaved {
                id: format!("pl-{}", at),
                name: name.to_string(),
                items: Vec::new(),
                at,
            },
        );
        0
    }

    /// 真壳 `addToPlaylist(show, ep, listId)`：已在列表里就不重复加。
    pub fn pl_add(&mut self, list: Option<usize>, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先打开一集再收藏。", cx);
            return;
        };
        let idx = match list {
            Some(i) if i < self.library.playlists.len() => i,
            _ => {
                if self.library.playlists.is_empty() {
                    self.pl_new("稍后听");
                }
                0
            }
        };
        let p = &mut self.library.playlists[idx];
        if p.items.iter().any(|it| it.key == ep.slug && it.ep == ep.id) {
            let n = p.name.clone();
            self.toast(format!("已在「{}」里。", n), cx);
            return;
        }
        p.items.push(crate::store::PlItemSaved {
            key: ep.slug.clone(),
            ep: ep.id.clone(),
            title: ep.title.clone(),
            show: ep.show.clone(),
            date: ep.date.clone(),
            duration: format!("{}:{:02}", ep.seconds / 60, ep.seconds % 60),
        });
        let name = p.name.clone();
        self.sheet = None;
        self.pl_name.clear();
        self.save();
        self.toast(format!("已加入播放列表「{}」。", name), cx);
    }

    /// 对话框「加入」：填了名字就新建再纳入，否则进选中的列表。
    pub fn pl_confirm(&mut self, pick: usize, cx: &mut Context<Self>) {
        let name = self.pl_name.trim().to_string();
        if name.is_empty() {
            self.pl_add(Some(pick), cx);
        } else {
            self.pl_new(&name);
            self.pl_add(Some(0), cx);
        }
    }

    /// 真壳 `playPlaylist(id)`：替换队列并播第一集。
    pub fn pl_play(&mut self, idx: usize, cx: &mut Context<Self>) {
        let Some(p) = self.library.playlists.get(idx).cloned() else {
            return;
        };
        if p.items.is_empty() {
            self.toast("这个播放列表是空的。", cx);
            return;
        }
        let playable: Vec<Episode> = p
            .items
            .iter()
            .filter_map(|it| {
                self.library
                    .episodes
                    .iter()
                    .find(|e| e.slug == it.key && e.id == it.ep)
                    .cloned()
            })
            .collect();
        if playable.is_empty() {
            self.toast("播放列表里的单集都已经失效了。", cx);
            return;
        }
        let n = playable.len();
        let replaced = self.library.queue.len();
        self.library.queue = playable;
        self.library.current = 0;
        self.set_elapsed(0.);
        self.set_playing(true);
        if let Some(ep) = self.library.queue.first().cloned() {
            self.audio.play(&ep.audio_url, &ep.title, 0);
        }
        self.save();
        self.toast(
            format!(
                "播放列表「{}」开始播放，共 {} 集。{}",
                p.name,
                n,
                if replaced > 0 {
                    format!("已替换原来的 {} 集队列。", replaced)
                } else {
                    String::new()
                }
            ),
            cx,
        );
    }

    pub fn pl_del(&mut self, idx: usize, cx: &mut Context<Self>) {
        if idx >= self.library.playlists.len() {
            return;
        }
        let p = self.library.playlists.remove(idx);
        self.save();
        self.toast(format!("已删除播放列表「{}」。", p.name), cx);
    }

    pub fn play_episode(&mut self, ep: Episode, cx: &mut Context<Self>) {
        let index = match self.library.queue.iter().position(|e| e.id == ep.id) {
            Some(i) => i,
            None => {
                self.library.queue.push(ep);
                self.library.queue.len() - 1
            }
        };
        self.play_index(index, cx);
    }

    pub fn enqueue(&mut self, ep: &Episode, cx: &mut Context<Self>) {
        if self.library.queue.iter().any(|e| e.id == ep.id) {
            self.toast(format!("「{}」已在队列里", short(&ep.title, 18)), cx);
            return;
        }
        self.library.queue.push(ep.clone());
        self.toast(format!("已加入队列：{}", short(&ep.title, 20)), cx);
    }

    pub fn toggle_fav(&mut self, id: &str) {
        if !self.library.favorites.remove(id) {
            self.library.favorites.insert(id.to_string());
        }
    }

    /// 当前句的书签秒数（真壳 `round(cue.start + offset)`），没有文字稿就退到播放位置。
    fn bookmark_secs(&self) -> u32 {
        let t = self
            .doc
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed as f64)
            })
            .map(|c| c.t as f32)
            .unwrap_or(self.library.elapsed);
        t.round().max(0.) as u32
    }

    fn bookmark_id(&self) -> Option<String> {
        let ep = self.current_episode()?;
        Some(format!("{}|{}|{}", ep.slug, ep.id, self.bookmark_secs()))
    }

    /// 真壳 `syncBookmarkBtn`：同一集里 ±2 秒内已有书签就算「已收藏」。
    pub fn bookmark_on(&self) -> bool {
        let (Some(ep), Some(_)) = (self.current_episode(), self.doc.as_ref()) else {
            return false;
        };
        let t = self.bookmark_secs() as i64;
        self.library
            .bookmarks
            .iter()
            .any(|b| b.key == ep.slug && b.ep == ep.id && (b.t as i64 - t).abs() <= 2)
    }

    /// 真壳 `toggleBookmarkCue`：有就删、没有就把当前句 `unshift` 到最前。
    pub fn toggle_bookmark_cue(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先播放一集。", cx);
            return;
        };
        let Some(cue) = self
            .doc
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed as f64)
            })
            .or_else(|| self.doc.as_ref().and_then(|d| d.cues.first()))
        else {
            self.toast("当前没有可收藏的句子。", cx);
            return;
        };
        let t = self.bookmark_secs();
        let id = format!("{}|{}|{}", ep.slug, ep.id, t);
        if self.library.bookmarks.iter().any(|b| b.id == id) {
            self.library.bookmarks.retain(|b| b.id != id);
            self.toast("已移除书签。", cx);
        } else {
            self.library.bookmarks.insert(
                0,
                crate::store::Bookmark {
                    id,
                    key: ep.slug.clone(),
                    ep: ep.id.clone(),
                    show: ep.show.clone(),
                    title: ep.title.clone(),
                    t,
                    en: cue.en.clone(),
                    zh: cue.zh.clone().unwrap_or_default(),
                    at: std::time::SystemTime::now()
                        .duration_since(std::time::UNIX_EPOCH)
                        .map(|d| d.as_millis() as u64)
                        .unwrap_or(0),
                },
            );
            self.toast("已收藏当前句。", cx);
        }
    }

    /// 书签行点回：选中那集、从书签秒数接着放，并落到阅读页（真壳 `data-resume` +
    /// `resumeEp/resumeAt` → `loadedmetadata` 里 `audio.currentTime = t`）。
    pub fn jump_to_bookmark(&mut self, slug: &str, ep_id: &str, secs: f32) -> bool {
        let at = self
            .library
            .episodes
            .iter()
            .position(|e| e.id == ep_id)
            .or_else(|| {
                self.library
                    .queue
                    .iter()
                    .position(|e| e.id == ep_id)
                    .map(|i| {
                        if let Some(e) = self.library.queue.get(i).cloned() {
                            if !self.library.episodes.iter().any(|x| x.id == e.id) {
                                self.library.episodes.push(e);
                            }
                            self.library.episodes.len() - 1
                        } else {
                            0
                        }
                    })
            });
        let Some(index) = at else { return false };
        self.library.current = index;
        if !slug.is_empty() {
            self.library.show_slug = slug.to_string();
        }
        self.play_current();
        self.set_elapsed(secs);
        self.audio.seek((secs as u64) * 1000);
        self.library.playing = true;
        self.page = Page::Reader;
        true
    }

    pub fn toast(&mut self, msg: impl Into<String>, cx: &mut Context<Self>) {
        self.toast = Some(msg.into());
        cx.notify();
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(Duration::from_millis(2400))
                .await;
            let _ = this.update(cx, |this, cx| {
                this.toast = None;
                cx.notify();
            });
        })
        .detach();
    }

    /// 章节：有文字稿就从句子时间轴上均分六段，标签取该段第一句的前半句；
    /// 没有文字稿就按总时长均分，标签写「第 N 段」。不再用写死的假章节。
    pub fn chapters(&self) -> Vec<(f32, String)> {
        if self.no_chapters {
            return Vec::new();
        }
        let cues = self.cues();
        let duration = self.current_episode().map(|e| e.seconds).unwrap_or(2400) as f32;
        if cues.len() >= 6 {
            let step = cues.len() / 6;
            let mut out = Vec::new();
            let mut i = 0;
            while i < cues.len() && out.len() < 6 {
                // 段首那句可能只是「Yeah.」，往后挑一句像话的当标签
                let pick = cues[i..(i + step).min(cues.len())]
                    .iter()
                    .find(|c| c.en.chars().count() >= 18)
                    .unwrap_or(&cues[i]);
                let en = pick.en.lines().next().unwrap_or("").trim();
                let mut label = String::new();
                for word in en.split_whitespace() {
                    if label.chars().count() + word.chars().count() > 32 {
                        break;
                    }
                    if !label.is_empty() {
                        label.push(' ');
                    }
                    label.push_str(word);
                }
                if label.is_empty() {
                    label = en.chars().take(12).collect();
                }
                label.push('…');
                if label.is_empty() {
                    label = format!("第 {} 段", out.len() + 1);
                }
                out.push((pick.t as f32, label));
                i += step;
            }
            return out;
        }
        (0..6)
            .map(|i| (duration * i as f32 / 6., format!("第 {} 段", i + 1)))
            .collect()
    }

    pub fn ratio(&self, ep: &Episode) -> f32 {
        if let Some((_, v)) = self.library.continued.iter().find(|(id, _)| *id == ep.id) {
            if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
                let d = ep.seconds.max(1) as f32;
                return (self.library.elapsed / d).max(*v);
            }
            return *v;
        }
        if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
            let d = ep.seconds.max(1) as f32;
            return (self.library.elapsed / d).clamp(0., 1.);
        }
        0.
    }

    /// 页面归属的模块 id（核心模块返回 None，不可关）。
    pub fn page_module(page: &Page) -> Option<&'static str> {
        match page {
            Page::LocalFiles => Some("folder"),
            Page::Discover => Some("compass"),
            Page::Radio => Some("radio"),
            Page::Search => Some("search"),
            Page::Inbox => Some("inbox"),
            Page::Queue => Some("list"),
            Page::History => Some("history"),
            Page::Stats => Some("chart"),
            Page::Favorites => Some("star"),
            Page::Bookmarks => Some("bookmark"),
            Page::Video => Some("play"),
            Page::Notes => Some("note"),
            Page::Modes => Some("modes"),
            Page::Subs => Some("subs"),
            _ => None,
        }
    }

    pub fn go(&mut self, page: Page, cx: &mut Context<Self>) {
        if let Some(m) = Self::page_module(&page) {
            if !self.module_on(m) {
                let name = crate::settings::PAGE_MODULES
                    .iter()
                    .find(|(id, _, _)| *id == m)
                    .map(|(_, n, _)| *n)
                    .unwrap_or("该模块");
                self.toast(&format!("{name}已在设置里关闭"), cx);
                return;
            }
        }
        self.page = page;
        self.sheet = None;
        cx.notify();
    }

    pub fn nav_items() -> [(&'static str, &'static str, Page); 14] {
        // 顺序照真壳 console 条带（1120 宽实测）：
        // 首页 播客库 本地文件 发现 搜索 下载管理 电台 收件箱 播放队列 收听历史 统计与回顾 笔记 收听模式
        // （收藏 / 书签 / 片段库 / 摘录本在真壳里是 `display:none` 的隐藏项，不进条带）
        [
            ("home", "首页", Page::Home),
            ("library", "播客库", Page::Library),
            ("folder", "本地文件", Page::LocalFiles),
            ("compass", "发现", Page::Discover),
            ("search", "搜索", Page::Search),
            ("download", "下载管理", Page::Downloads),
            ("radio", "电台", Page::Radio),
            ("inbox", "收件箱", Page::Inbox),
            ("list", "播放队列", Page::Queue),
            ("history", "收听历史", Page::History),
            ("chart", "统计与回顾", Page::Stats),
            ("note", "笔记", Page::Notes),
            ("headphones", "收听模式", Page::Modes),
            ("text", "字幕中心", Page::Subs),
        ]
    }

    fn nav_active(&self, page: &Page) -> bool {
        *page == self.page || (*page == Page::Library && self.page == Page::Show)
    }

    fn nav_row(
        &self,
        p: &Palette,
        icon: &'static str,
        label: &'static str,
        page: Page,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let active = self.nav_active(&page);
        // `.nav button.active`：默认 accent 24% 洗底 + 左 2px accent 竖条；apple / spotify 各自覆盖
        let (act_bg, act_fg, act_ico) = match p.kind {
            crate::theme::Kind::Apple => (rgba(0xefe4f8ff), rgb(0x7d2bbd), rgb(0x7d2bbd)),
            crate::theme::Kind::Spotify => (rgb(0x1f1f1f), rgb(0xffffffff), p.accent),
            crate::theme::Kind::News => (p.ink.opacity(0.06), p.ink, p.accent_ink),
            _ => (p.accent.opacity(0.24), p.nav_in, p.accent_ink),
        };
        div()
            .id(label)
            .flex()
            .items_center()
            .gap(px(12.))
            .h(px(30.))
            .mb(px(4.))
            .px(px(12.))
            .rounded(if p.sharp { px(0.) } else { px(6.) })
            .when(active, |el| {
                el.border_l_1()
                    .border_color(if p.kind == crate::theme::Kind::News {
                        p.accent2
                    } else {
                        p.accent
                    })
                    .pl(px(11.))
                    .bg(act_bg)
                    .text_color(act_fg)
            })
            .cursor_pointer()
            .text_size(px(12.5))
            .when(active, |el| {
                el.child(icons::icon(icon, 16., act_ico))
                    .child(label.to_string())
            })
            .when(!active, |el| {
                el.text_color(p.muted)
                    .hover(|s| s.bg(p.wash()).text_color(p.ink))
                    .child(icons::icon(icon, 16., p.muted))
                    .child(label.to_string())
            })
            .on_click(cx.listener(move |this, _, _, cx| {
                let target = page.clone();
                this.go(target, cx);
            }))
            .into_any_element()
    }

    fn sidebar(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let section = |title: &'static str| {
            div()
                .pt(px(10.))
                .pb(px(10.))
                .px(px(12.))
                .text_size(px(10.5))
                .text_color(p.muted)
                .child(title)
        };

        let brand = div()
            .flex()
            .items_center()
            .gap(px(12.))
            .px(px(10.))
            .pb(px(24.))
            .child(
                div()
                    .size(px(38.))
                    .rounded(p.r(8.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.ink)
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("panel", 19., p.ink)),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .text_size(px(19.))
                            .font_weight(FontWeight::BOLD)
                            .child("MyTranscript"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked("Listen · Read")),
                    ),
            );

        // 侧栏顺序与显隐：设置页「侧边栏」面板改 `sidebar_order` / `nav_hidden`，
        // 模块开关关掉的入口这里直接不画。
        let base = Self::nav_items();
        let mut ordered: Vec<(&'static str, &'static str, Page)> = Vec::new();
        for id in self.prefs.sidebar_order.iter() {
            if let Some(t) = base.iter().find(|(i, _, _)| i == id) {
                if !ordered.iter().any(|(x, _, _)| *x == t.0) {
                    ordered.push((t.0, t.1, t.2.clone()));
                }
            }
        }
        for t in base.iter() {
            if !ordered.iter().any(|(x, _, _)| *x == t.0) {
                ordered.push((t.0, t.1, t.2.clone()));
            }
        }
        // 官方侧栏分两组：工作台 = 首页…搜索（前 7 个），你的收听 = 收件箱…收听模式 + 设置。
        // （此前全塞在「工作台」里，收听模式在两组各出现一次，重复了。）
        const DESK: [&str; 7] = [
            "home", "library", "folder", "compass", "search", "download", "radio",
        ];
        let mut items = div().flex().flex_col();
        let mut items2 = div().flex().flex_col();
        for (icon, label, page) in ordered {
            if !self.module_on(icon) || self.prefs.nav_hidden.iter().any(|h| h == icon) {
                continue;
            }
            if DESK.contains(&icon) {
                items = items.child(self.nav_row(p, icon, label, page, cx));
            } else {
                items2 = items2.child(self.nav_row(p, icon, label, page, cx));
            }
        }

        let island = p.pack.island();
        use gpui::{linear_color_stop, linear_gradient};
        div()
            .flex()
            .flex_col()
            .w(px(if island { 196. } else { 220. }))
            .h_full()
            .flex_shrink_0()
            .when(island, |d| {
                d.relative()
                    .rounded(px(20.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    // 镜面高光：顶边一道 1px 亮线 + 左上斜向反光
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(18.))
                            .right(px(18.))
                            .h(px(1.))
                            .bg(rgba(0xffffff2e)),
                    )
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(0.))
                            .right(px(0.))
                            .h(px(120.))
                            .rounded(px(20.))
                            .bg(linear_gradient(
                                160.,
                                linear_color_stop(rgba(0xffffff14), 0.),
                                linear_color_stop(rgba(0xffffff00), 1.),
                            )),
                    )
            })
            .when(!island, |d| {
                d.bg(p.panel).border_r_1().border_color(p.hair())
            })
            .px(px(if island { 10. } else { 14. }))
            .pt(px(22.))
            .pb(px(18.))
            .child(brand)
            .child(section("工作台"))
            .child(items)
            .child(
                div()
                    .mt(px(4.))
                    .pt(px(8.))
                    .border_t_1()
                    .border_color(p.hair())
                    .flex()
                    .flex_col()
                    .child(section("你的收听"))
                    .child(items2)
                    .child(self.nav_row(p, "settings", "设置", Page::Settings, cx)),
            )
            .child(div().flex_1())
            .child(
                div().mt(px(12.)).px(px(8.)).child(
                    div()
                        .id("add-rss")
                        .w_full()
                        .py(px(9.))
                        .border_1()
                        .border_color(p.ink)
                        .flex()
                        .items_center()
                        .justify_center()
                        .gap(px(6.))
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .cursor_pointer()
                        .hover(|s| s.bg(p.ink).text_color(p.bg))
                        .child(icons::icon("plus", 13., p.ink))
                        .child("添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.sheet = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
            )
    }

    /// 播控台（console）把侧栏搬成 62px 横向顶栏：品牌 + CH 编号的页签 + 右侧操作。
    fn console_strip(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> Div {
        // 真站 `@media (max-width:1100px)`：通道条只留单行标签，CH 号整块收掉
        let compact = vw <= 1260.;
        // 无系统标题栏后总得有一处能抓窗：品牌块（MYTRANSCRIPT）当拖拽把手，
        // 点击不触发任何路由，按住拖就投原生 WM_NCLBUTTONDOWN/HTCAPTION。
        let brand = div()
            .id("strip-brand")
            .flex()
            .items_center()
            .gap(px(8.))
            .pr(px(4.))
            .cursor_pointer()
            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                crate::winchrome::begin_drag();
            })
            .mr(px(if compact { 10. } else { 18. }))
            .child(
                div()
                    .size(px(26.))
                    .rounded(px(0.))
                    .border_1()
                    .border_color(p.line)
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("panel", 14., p.accent_ink)),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(p.ink)
                    .child(ui::tracked("MYTRANSCRIPT")),
            );

        let mut nav = div().flex().items_stretch().h_full();
        let mut shown: Vec<(&'static str, &'static str, Page)> = Vec::new();
        for t in Self::nav_items().into_iter() {
            // 真壳 console 条带里没有「收藏」（它只在侧栏那套外壳里）
            if t.1 == "收藏" || t.1 == "字幕中心" {
                continue;
            }
            if self.module_on(t.0) && !self.prefs.nav_hidden.iter().any(|h| h == t.0) {
                shown.push(t);
            }
        }
        // 官方 console 条带末尾只有 CH14 设置（真壳没有「字幕中心」这条路由）
        shown.push(("gear", "设置", Page::Settings));
        // 真壳顶栏「设置」后面还有一条插件页「字幕中心」
        shown.push(("text", "字幕中心", Page::Subs));
        for (i, (icon, label, page)) in shown.into_iter().enumerate() {
            // 真壳 body.player-open 时通道条在、但没有高亮格（播放页不是导航项）
            let active = self.nav_active(&page) && self.page != Page::Reader;
            let is_current = self.page == page;
            // 窄屏：40 宽、单行、无 CH 号；宽屏：74 宽、两行（CH 号 + 标签）
            let cell = div()
                .id(("cnav", i))
                .h_full()
                .when(compact, |el| {
                    el.flex().items_center().justify_center().px(px(8.))
                })
                .when(!compact, |el| {
                    el.flex()
                        .flex_col()
                        .justify_center()
                        .gap(px(5.))
                        .px(px(12.))
                        .w(px(74.))
                })
                .border_l_1()
                .border_color(p.line2)
                .cursor_pointer()
                .when(active, |el| el.bg(p.accent).text_color(p.on_accent))
                .when(!active, |el| {
                    el.text_color(p.muted)
                        .hover(|s| s.bg(p.wash()).text_color(p.ink))
                })
                .when(!compact, |el| {
                    el.child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(if is_current {
                                p.on_accent.opacity(0.6)
                            } else {
                                p.dim
                            })
                            .child(format!("CH {:02}", i + 1)),
                    )
                })
                .child(div().text_size(px(11.)).child(label))
                .on_click(cx.listener(move |this, _, _, cx| {
                    let target = page.clone();
                    this.go(target, cx);
                }));
            nav = nav.child(cell);
            let _ = icon;
        }

        div()
            .flex()
            .items_stretch()
            .h(px(62.))
            .flex_shrink_0()
            .px(px(18.))
            .bg(p.nav)
            .border_b_1()
            .border_color(p.line)
            .child(brand)
            .child(nav)
            .child(div().flex_1())
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        div()
                            .id("cnav-rss")
                            .h(px(24.))
                            .px(px(10.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .hover(|s| s.bg(p.accent).text_color(p.on_accent))
                            .child("＋ 添加 RSS")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.sheet = Some(Sheet::AddRss);
                                cx.notify();
                            })),
                    )
                    .when(!compact, |el| {
                        el.child(
                            div()
                                .id("cnav-theme")
                                .size(px(26.))
                                .border_1()
                                .border_color(p.line2)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.border_color(p.accent_ink).text_color(p.accent_ink))
                                .child(icons::icon(
                                    if p.dark { "sun" } else { "moon" },
                                    13.,
                                    p.muted,
                                ))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.cycle_theme();
                                    cx.notify();
                                })),
                        )
                    })
                    .when(!compact, |el| {
                        el.child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child(ui::tracked(if p.pack == crate::theme::Pack::None {
                                    p.kind.label()
                                } else {
                                    p.pack.label()
                                })),
                        )
                    }),
            )
    }

    fn topbar(&self, p: &Palette, _window: &mut Window, cx: &mut Context<Self>) -> Div {
        let title = match self.page {
            Page::Home => "首页",
            Page::Library => "播客库",
            Page::Show => "节目",
            Page::LocalFiles => "本地文件",
            Page::Downloads => "下载管理",
            Page::Discover => "发现",
            Page::Radio => "电台",
            Page::Search => "搜索",
            Page::Queue => "播放队列",
            Page::History => "收听历史",
            Page::Inbox => "收件箱",
            Page::Stats => "统计与回顾",
            Page::Favorites => "收藏",
            Page::Bookmarks => "书签",
            Page::Video => "视频播放",
            Page::Notes => "笔记",
            Page::Modes => "收听模式",
            Page::Subs => "字幕中心",
            Page::Settings => "设置",
            Page::Episode => "单集",
            Page::Reader => "阅读",
        };

        let icon_button = |id: &'static str, icon: &'static str| {
            div()
                .id(id)
                .size(px(28.))
                .rounded_full()
                .border_1()
                .border_color(p.line)
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.border_color(p.ink).bg(p.wash()))
                .child(icons::icon(icon, 14., p.muted))
        };

        let console = p.shell == Shell::Top;
        // 官方 `html[data-theme="console"] .topbar{height:44px;border-bottom:1px solid var(--line2);
        // background:var(--bg);padding:0 22px}`：左边只一个面包屑词，右边是「搜索我的播客、单集…」
        // 的输入条 + ⓘ / 滑杆两颗方按钮（没有头像）。
        if console {
            let th_label: &'static str = if p.pack == crate::theme::Pack::None {
                p.kind.label()
            } else {
                p.pack.label()
            };
            let th_initial: String = th_label.chars().next().unwrap_or('·').to_string();
            return div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(44.))
                .px(px(22.))
                .border_b_1()
                .border_color(p.line2)
                .bg(p.bg)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                            crate::winchrome::begin_drag();
                        })
                        .child(
                            div()
                                .font_family(p.font())
                                .text_size(px(11.))
                                .text_color(p.ink)
                                .child(title),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        // 真壳除首页外，顶栏右侧都有一条 392×32 的搜索条（首页没有）
                        .when(self.page != Page::Home, |d| {
                            d.child(
                                div()
                                    .id("tb-console-search")
                                    .w(px(392.))
                                    .h(px(32.))
                                    .mr(px(6.))
                                    .rounded(p.r(8.))
                                    .border_1()
                                    .border_color(p.line)
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .px(px(10.))
                                    .cursor_pointer()
                                    .hover(|s| s.border_color(p.dim))
                                    .child(icons::icon("search", 12., p.muted))
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .text_color(p.dim)
                                            .child("搜索我的播客、单集…"),
                                    )
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.page = Page::Search;
                                        cx.notify();
                                    })),
                            )
                        })
                        .child(
                            div()
                                .id("tb-console-info")
                                .size(px(26.))
                                .rounded_full()
                                .border_1()
                                .border_color(p.line)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(p.wash()))
                                .child(icons::icon("info", 13., p.muted))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.toast("本地目录 · 无账号 · 数据留在本机", cx)
                                })),
                        )
                        .child(
                            div()
                                .id("tb-console-pill")
                                .flex()
                                .items_center()
                                .gap(px(6.))
                                .h(px(26.))
                                .px(px(8.))
                                .border_1()
                                .border_color(p.line)
                                .cursor_pointer()
                                .hover(|s| s.border_color(p.accent_ink))
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .text_color(p.accent_ink)
                                        .child(th_initial.clone()),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.dim)
                                        .child(short(th_label, 6)),
                                )
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.cycle_theme();
                                    cx.notify();
                                })),
                        )
                        .child(div().w(px(1.)).h(px(18.)).bg(p.line2))
                        .child(
                            div()
                                .id("tb-win-min")
                                .w(px(34.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(p.wash()))
                                .child(icons::icon("win_min", 12., p.dim))
                                .on_click(cx.listener(|_, _, window, _| window.minimize_window())),
                        )
                        .child(
                            div()
                                .id("tb-win-max")
                                .w(px(34.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(p.wash()))
                                .child(icons::icon("win_max", 11., p.dim))
                                .on_click(cx.listener(|_, _, window, _| {
                                    window.toggle_fullscreen();
                                })),
                        )
                        .child(
                            div()
                                .id("tb-win-close")
                                .w(px(40.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(rgb(0xc4503c)))
                                .child(icons::icon("x", 12., p.dim))
                                .on_click(cx.listener(|_, _, _, cx| cx.quit())),
                        ),
                );
        }
        div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(if console {
                44.
            } else if p.pack.island() {
                54.
            } else {
                70.
            }))
            .px(px(if console { 22. } else { 28. }))
            .when(p.pack.island(), |d| {
                d.relative()
                    .mx(px(12.))
                    .mt(px(12.))
                    .rounded(px(18.))
                    .border_1()
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(20.))
                            .right(px(20.))
                            .h(px(1.))
                            .bg(rgba(0xffffff2b)),
                    )
            })
            .when(!p.pack.island(), |d| d.border_b_1())
            .border_color(match p.kind {
                // news `.topbar` 是 1px ink；plate/console 用 line2；其余 line
                crate::theme::Kind::News => p.ink,
                crate::theme::Kind::Plate | crate::theme::Kind::Console => p.line2,
                _ => p.line,
            })
            .bg(p.bg)
            .child(
                div()
                    .id("tb-panel")
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .cursor_pointer()
                    .on_mouse_down(gpui::MouseButton::Left, |_, _window, _| {
                        crate::winchrome::begin_drag();
                    })
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sidebar = !this.prefs.sidebar;
                        cx.notify();
                    }))
                    .child(icons::icon("panel", 17., p.muted))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(7.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .font_weight(FontWeight::MEDIUM)
                                    .child(title),
                            )
                            .child(div().text_size(px(10.5)).text_color(p.muted).child(format!(
                                "· {}",
                                if self.prefs.pack == crate::theme::Pack::None {
                                    self.prefs.kind.label()
                                } else {
                                    self.prefs.pack.label()
                                }
                            ))),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        div()
                            .id("tb-search")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.go(Page::Search, cx);
                            }))
                            .child(icon_button("tb-search-i", "search")),
                    )
                    .child(
                        div()
                            .id("tb-theme")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.cycle_theme();
                                cx.notify();
                            }))
                            .child(icon_button(
                                "tb-theme-i",
                                if p.dark { "sun" } else { "moon" },
                            )),
                    )
                    .child(
                        div()
                            .size(px(28.))
                            .rounded_full()
                            .bg(p.ink)
                            .text_color(p.bg)
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .child("M"),
                    ),
            )
    }

    fn mini_player(&self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(ep) = self.current_episode().cloned() else {
            return div().into_any_element();
        };
        let ratio = if self.library.live {
            0.
        } else {
            (self.library.elapsed / ep.seconds.max(1) as f32).clamp(0., 1.)
        };
        let title_line = if self.library.live {
            format!(
                "正在收听 · {}",
                if self.library.live_name.is_empty() {
                    "电台".to_string()
                } else {
                    self.library.live_name.clone()
                }
            )
        } else {
            short(&ep.title, 30)
        };
        // 播控台：官方 html[data-theme="console"] .dock 拉成贴底全宽直角条
        // （left/right:0、radius:0、border-top:1px、bg=panel、padding 8/22/10、无阴影），
        // 行内 grid 为 minmax(0,1fr) auto auto auto / gap 16。
        if p.kind == Kind::Console {
            // 真壳 .mini-bar = 96：上 36 是当前句字幕，下 60 是 mini-main
            // （padding 8 22 / gap 16：封面 46 → 标题 12.5/600 + 副标 11 → 控制 30/36/30 → 轨 357 → 收起 28）。
            let cur = if self.library.live {
                0.
            } else {
                self.library.elapsed
            };
            let total = if self.library.live { 0 } else { ep.seconds };
            let mono = "Consolas";
            let line = self
                .cues()
                .iter()
                .take_while(|c| c.t <= cur as f64)
                .last()
                .map(|c| c.en.clone())
                .unwrap_or_default();

            let step = |id: &'static str, icon: &'static str| {
                div()
                    .id(id)
                    .size(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .hover(|s| s.bg(p.line2))
                    .child(icons::icon(icon, 13., p.muted))
            };

            return div()
                .id("mini-player")
                .flex_none()
                .w_full()
                .h(px(96.))
                .bg(p.bg)
                .border_t_1()
                .border_color(p.line2)
                .flex()
                .flex_col()
                .child(
                    div()
                        .h(px(36.))
                        .flex_none()
                        .px(px(22.))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .child(
                            div()
                                .text_size(px(11.))
                                .text_color(p.muted)
                                .overflow_hidden()
                                .child(if line.is_empty() {
                                    short(&ep.show, 40)
                                } else {
                                    short(&line, 96)
                                }),
                        ),
                )
                .child(
                    div()
                        .h(px(60.))
                        .flex_none()
                        .px(px(22.))
                        .py(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(16.))
                        .child(
                            div()
                                .id("mini-cover")
                                .size(px(46.))
                                .flex_none()
                                .border_1()
                                .border_color(p.line2)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.player_open = true;
                                    cx.notify();
                                }))
                                .child(ui::cover(ui::initial_of(&ep.show), 44., &ep.slug, 0.)),
                        )
                        .child(
                            div()
                                .id("mini-info")
                                .flex()
                                .flex_col()
                                .gap(px(4.))
                                .flex_1()
                                .min_w_0()
                                .cursor_pointer()
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.player_open = true;
                                    cx.notify();
                                }))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .font_weight(gpui::FontWeight::SEMIBOLD)
                                        .text_color(p.bright)
                                        .overflow_hidden()
                                        .child(title_line.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .font_family(mono)
                                        .text_color(p.muted)
                                        .overflow_hidden()
                                        .child(format!("{} · {}", ep.show.to_uppercase(), ep.date)),
                                ),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(4.))
                                .flex_none()
                                .child(step("mini-prev", "skip_prev").on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.prev_episode();
                                        cx.notify();
                                    },
                                )))
                                .child(
                                    // 真壳 `.mini-player` 顺序是 prev / back15 / play / next，
                                    // back15 是「回退 15 秒」，此前漏移植（现在补上）。
                                    step("mini-back15", "back15").on_click(cx.listener(
                                        |this, _, _, cx| {
                                            this.skip_by(-15.);
                                            cx.notify();
                                        },
                                    )),
                                )
                                .child(
                                    div()
                                        .id("mini-toggle")
                                        .size(px(36.))
                                        .rounded_full()
                                        .bg(p.accent)
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .hover(|s| s.opacity(0.88))
                                        .child(icons::icon(
                                            if self.library.playing {
                                                "pause"
                                            } else {
                                                "play"
                                            },
                                            14.,
                                            p.on_accent,
                                        ))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.toggle_play();
                                            cx.notify();
                                        })),
                                )
                                .child(step("mini-next", "skip_next").on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.next_episode();
                                        cx.notify();
                                    },
                                ))),
                        )
                        .child(
                            div()
                                .w(px(357.))
                                .flex_none()
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(ui::meter(p, ratio, 3.))
                                .child(
                                    div().flex().justify_end().child(
                                        div()
                                            .text_size(px(11.))
                                            .font_family(mono)
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} / {}",
                                                clock(cur),
                                                clock(total as f32)
                                            )),
                                    ),
                                ),
                        )
                        .child(
                            div()
                                .id("mini-open")
                                .size(px(28.))
                                .flex_none()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(p.line2))
                                .child(icons::icon("chevron_down", 14., p.dim))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.player_open = false;
                                    cx.notify();
                                })),
                        ),
                )
                .into_any_element();
        }
        div()
            .id("mini-player")
            .absolute()
            .right(px(28.))
            .bottom(px(22.))
            .w(px(360.))
            .rounded(p.r(10.))
            .bg(p.panel)
            .border_1()
            .border_color(p.hair())
            .shadow(if !p.sharp {
                vec![gpui::BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(28.))]
            } else {
                Vec::new()
            })
            .cursor_pointer()
            .hover(|s| s.border_color(p.line))
            .on_click(cx.listener(|this, _, _, cx| {
                this.player_open = true;
                cx.notify();
            }))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(12.))
                    .py(px(10.))
                    .child(ui::cover(ui::initial_of(&ep.show), 40., &ep.slug, 5.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .font_family(p.font())
                                    .overflow_hidden()
                                    .child(title_line.clone()),
                            ),
                    )
                    .child(
                        div()
                            .id("mini-toggle")
                            .size(px(30.))
                            .rounded_full()
                            .bg(p.ink)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon(
                                if self.library.playing {
                                    "pause"
                                } else {
                                    "play"
                                },
                                13.,
                                p.bg,
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            })),
                    ),
            )
            .child(div().px(px(12.)).pb(px(8.)).child(ui::meter(p, ratio, 2.)))
            .into_any_element()
    }

    fn toast_layer(&self, p: &Palette) -> Option<Div> {
        self.toast.as_ref().map(|msg| {
            div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .flex()
                .justify_center()
                .items_end()
                .pb(px(96.))
                .child(
                    div()
                        .px(px(16.))
                        .py(px(9.))
                        .rounded_full()
                        .bg(p.ink)
                        .text_color(p.bg)
                        .text_size(px(12.))
                        .shadow(vec![
                            gpui::BoxShadow::new(px(0.), px(6.), p.shadow().into())
                                .blur_radius(px(18.)),
                        ])
                        .child(msg.clone()),
                )
        })
    }

    pub fn run() {
        gpui_platform::application().run(|cx: &mut App| {
            // MYT_SIZE=宽x高（逻辑像素）用于按 1440×900 或其它版心出图
            let (w, h) = match std::env::var("MYT_SIZE") {
                Ok(s) => {
                    let mut it = s.split('x');
                    let w = it
                        .next()
                        .and_then(|v| v.parse::<f32>().ok())
                        .unwrap_or(crate::layout::WIN_W);
                    let h = it
                        .next()
                        .and_then(|v| v.parse::<f32>().ok())
                        .unwrap_or(crate::layout::WIN_H);
                    (w, h)
                }
                Err(_) => (crate::layout::WIN_W, crate::layout::WIN_H),
            };
            let bounds = Bounds::centered(None, size(px(w), px(h)), cx);
            cx.open_window(
                WindowOptions {
                    window_bounds: Some(WindowBounds::Windowed(bounds)),
                    // 无边框：连 gpui 自己的「透明标题栏」也不要——它会在窗口顶部留一条
                    // 命中区（NC 标题区），整条顶栏（CH 芯片 / 添加 RSS）既不 hover 也点不动，
                    // 实测整条 62px 通道条全是死区。系统边框由 winchrome::strip_frame 摘掉，
                    // 顶栏就是普通内容，拖窗走 winchrome::begin_drag（原生 WM_NCLBUTTONDOWN）。
                    titlebar: None,
                    // 真正无边框：去掉 WS_THICKFRAME/WS_CAPTION，窗口矩形 = 内容矩形（不再有 7px 透明框）
                    is_resizable: false,
                    ..Default::default()
                },
                |_window, cx| cx.new(|cx| AppState::new(cx)),
            )
            .detach_and_log_err(cx);
            cx.activate(true);
        });
    }
}

pub static T0: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();
fn __t0() -> std::time::Duration {
    T0.get().map(|t| t.elapsed()).unwrap_or_default()
}

pub fn short(text: &str, max: usize) -> String {
    let count = text.chars().count();
    if count <= max {
        text.to_string()
    } else {
        let s: String = text.chars().take(max.saturating_sub(1)).collect();
        format!("{}…", s)
    }
}

fn clock_short(secs: f32) -> String {
    let s = secs.max(0.) as u32;
    format!("{:02}:{:02}:{:02}", s / 3600, (s % 3600) / 60, s % 60)
}

/// 官方 dock 的倍速显示：整数不带小数（`1×`），其余两位有效（`1.25×` / `0.75×`）。
fn speed_label(v: f32) -> String {
    if (v - v.round()).abs() < 0.001 {
        format!("{}×", v.round() as i32)
    } else {
        let t = format!("{:.2}", v);
        format!("{}×", t.trim_end_matches('0').trim_end_matches('.'))
    }
}

impl Render for AppState {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        let wb = window.bounds();
        self.win_box = (
            wb.origin.x.as_f32(),
            wb.origin.y.as_f32(),
            wb.size.width.as_f32(),
            wb.size.height.as_f32(),
        );
        if !self.keys_ready {
            self.keys_ready = true;
            self.keys.focus(window, cx);
        }
        let p = self.palette();
        // 标题栏 / 窗口描边按当前主题染色（默认跟随系统，浅色系统会在顶上留一条白带）
        let bg8 = (
            (p.bg.r * 255.).round() as u8,
            (p.bg.g * 255.).round() as u8,
            (p.bg.b * 255.).round() as u8,
        );
        if self.chrome_for != Some(bg8) {
            self.chrome_for = Some(bg8);
            let ink8 = (
                (p.ink.r * 255.).round() as u8,
                (p.ink.g * 255.).round() as u8,
                (p.ink.b * 255.).round() as u8,
            );
            crate::winchrome::apply(bg8, ink8);
        }
        let top_shell = p.shell == Shell::Top;
        // 真站窄屏会把通道条压成「单行标签、无 CH 号」（实测 970 宽：按钮 40×62、padding 0 8、::before none；
        // 1440 宽：按钮 74×62、padding 0 12、::before "CH " counter）。断点取 1100。
        let vw: f32 = f32::from(window.viewport_size().width);
        let mut root = div()
            .relative()
            .flex()
            .when(top_shell, |d| d.flex_col())
            .size_full()
            // 系统拖进来的文件在 gpui 里会变成一次「内部拖拽」，载荷是 ExternalPaths
            .on_drop::<gpui::ExternalPaths>(cx.listener(
                |this, paths: &gpui::ExternalPaths, _, cx| {
                    let v: Vec<std::path::PathBuf> = paths.paths().to_vec();
                    this.import_paths(&v, cx);
                },
            ))
            .bg(p.bg)
            .text_color(p.ink)
            .font_family(p.font())
            .track_focus(&self.keys)
            // 点页面空白处让文本框失焦（字段自己会 stop_propagation，所以只清别人的）
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                    // 点空白收起设置页的下拉（select 自绘菜单）。注意必须判别落点：
                    // 按下时先收到 mousedown、再收到菜单项的 click；无脑清空会让选项永远点不中。
                    let inside = this.sel_rect.map_or(false, |r| {
                        let (x, y) = (f32::from(ev.position.x), f32::from(ev.position.y));
                        x >= r.0 && x <= r.0 + r.2 && y >= r.1 && y <= r.1 + r.3
                    });
                    let menu = if this.sel_menu.is_some() && !inside {
                        this.sel_menu = None;
                        this.sel_rect = None;
                        true
                    } else {
                        false
                    };
                    if this.field_focus.take().is_some() {
                        this.field_drag = None;
                        cx.notify();
                    } else if menu {
                        cx.notify();
                    }
                }),
            )
            // 全局快捷键：空格 播放/暂停，←/→ 后退/前进，Esc 关浮层或收起播放器。
            // 搜索框拿到焦点时让位（那边要接收空格与字符）。
            .on_key_down(cx.listener(|this, ev: &KeyDownEvent, window, cx| {
                if this.page == Page::Search && this.focus.is_focused(window) {
                    return;
                }
                match ev.keystroke.key.as_str() {
                    "space" => {
                        this.toggle_play();
                        cx.notify();
                    }
                    "left" => {
                        this.skip_by(-15.);
                        cx.notify();
                    }
                    "right" => {
                        this.skip_by(30.);
                        cx.notify();
                    }
                    "escape" => {
                        if this.sel_menu.take().is_some() {
                            cx.notify();
                        } else if this.sheet.take().is_some() {
                            cx.notify();
                        } else if this.player_open {
                            this.player_open = false;
                            cx.notify();
                        }
                    }
                    _ => {}
                }
            }));

        // 播控台的播放页是独立一屏：真壳 body.player-open 会把通道条 / 顶栏 / 侧栏一起让位，
        // 只留 44 顶部条 + 逐句稿 + 95 dock（几何实测见 reader_full 的注释）。
        if self.prefs.kind == Kind::Console && self.page == Page::Reader {
            // 真壳 player-open 时通道条仍然在（它在 .app 之外），下面再压一条 44 的阅读器条
            root = root.child(self.console_strip(&p, vw, cx));
            root = root.child(self.reader_full(&p, window, cx));
            if self.sheet.is_some() {
                root = root.child(self.sheet_overlay(&p, cx));
            }
            if let Some(toast) = self.toast_layer(&p) {
                root = root.child(toast);
            }
            return root;
        }

        if top_shell {
            root = root.child(self.console_strip(&p, vw, cx));
        } else if self.prefs.sidebar {
            let bar = self.sidebar(&p, cx);
            if p.pack.island() {
                // 浮岛侧栏：外层留 12px 边，岛自己圆角
                root = root.child(
                    div()
                        .flex()
                        .flex_col()
                        .h_full()
                        .py(px(12.))
                        .pl(px(12.))
                        .child(bar),
                );
            } else {
                root = root.child(bar);
            }
        }
        // 玻璃包的背景光晕，垫在最底下
        if p.pack.island() {
            root = root.child(self.glass_backdrop(&p));
        }
        // 主题包纹理（CRT 扫描线 / 荫罩 / 刷新带 / 机位框）盖在整棵树上，不吃事件
        if p.pack.crt() {
            root = root.child(self.crt_layer(&p));
        }

        let body = self.page_body(&p, window, cx);
        let mut main = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            .overflow_hidden()
            .child(self.topbar(&p, window, cx))
            .child(
                div()
                    .id("scroller")
                    .flex_1()
                    .min_h_0()
                    .overflow_y_scroll()
                    .track_scroll(&self.scroll)
                    .flex()
                    .flex_col()
                    .items_stretch()
                    .child(
                        div()
                            .h(px(if self.prefs.kind == Kind::Console {
                                0.
                            } else {
                                30.
                            }))
                            .flex_none(),
                    )
                    .child(div().flex().w_full().min_w_0().flex_none().child(body))
                    // 播控台的贴底全宽 dock 会盖住最后一段内容，官方靠 --bottom 留白
                    .when(self.prefs.kind == Kind::Console, |d| d.pb(px(0.))),
            );
        if !self.player_open && self.page != Page::Reader {
            main = main.child(self.mini_player(&p, cx));
        }
        if self.page == Page::Reader && !self.player_open {
            let left = if self.prefs.sidebar { 220. } else { 0. };
            let w = window.viewport_size().width.as_f32();
            root = root.child(self.reader_bar(&p, left, w, cx));
        }
        root = root.child(main);

        if self.player_open {
            root = root.child(self.player_overlay(&p, window, cx));
        }
        if self.sheet.is_some() {
            root = root.child(self.sheet_overlay(&p, cx));
        }
        if let Some(toast) = self.toast_layer(&p) {
            root = root.child(toast);
        }
        root
    }
}

/// 重排队列并让「当前播放」跟着同一集走。
/// 返回 false 表示下标越界或原地不动，界面不该弹提示。
pub fn reorder<T>(items: &mut Vec<T>, current: &mut usize, from: usize, to: usize) -> bool {
    if from >= items.len() || to >= items.len() || from == to {
        return false;
    }
    let item = items.remove(from);
    items.insert(to, item);
    if *current == from {
        *current = to;
    } else if from < *current && to >= *current {
        *current -= 1;
    } else if from > *current && to <= *current {
        *current += 1;
    }
    true
}

#[cfg(test)]
mod tests {
    use super::reorder;

    #[test]
    fn drag_keeps_the_playing_track() {
        let mut items = vec!["a", "b", "c", "d"];
        let mut current = 1; // 正在播 b
        assert!(reorder(&mut items, &mut current, 1, 3));
        assert_eq!(items, vec!["a", "c", "d", "b"]);
        assert_eq!(items[current], "b");
    }

    #[test]
    fn drag_across_current_shifts_index() {
        let mut items = vec!["a", "b", "c", "d"];
        let mut current = 2; // 正在播 c
        assert!(reorder(&mut items, &mut current, 0, 3));
        assert_eq!(items, vec!["b", "c", "d", "a"]);
        assert_eq!(items[current], "c");
    }

    #[test]
    fn drag_noop_is_rejected() {
        let mut items = vec!["a", "b"];
        let mut current = 0;
        assert!(!reorder(&mut items, &mut current, 0, 0));
        assert!(!reorder(&mut items, &mut current, 0, 5));
        assert_eq!(items, vec!["a", "b"]);
    }
}

pub(crate) fn copy_to_clipboard(text: &str) {
    use std::io::Write;
    if let Ok(mut child) = std::process::Command::new("cmd")
        .args(["/C", "clip"])
        .stdin(std::process::Stdio::piped())
        .spawn()
    {
        if let Some(mut stdin) = child.stdin.take() {
            let _ = stdin.write_all(text.as_bytes());
        }
        let _ = child.wait();
    }
}

fn srt_time(secs: f64) -> String {
    let s = secs.max(0.);
    let h = (s / 3600.).floor() as u64;
    let m = ((s % 3600.) / 60.).floor() as u64;
    let sec = (s % 60.).floor() as u64;
    let ms = ((s.fract()) * 1000.).round() as u64;
    format!("{h:02}:{m:02}:{sec:02},{ms:03}")
}

fn dirs_export() -> std::path::PathBuf {
    std::env::var_os("LOCALAPPDATA")
        .map(std::path::PathBuf::from)
        .unwrap_or_else(std::env::temp_dir)
        .join("myt-gpui")
        .join("export")
}

/// 截图/自动化用：`MYT_SKIP_AUDIO` 把当前集音源换成指定位图本地文件。
fn ep_audio(url: &str) -> String {
    std::env::var("MYT_SKIP_AUDIO").unwrap_or_else(|_| url.to_string())
}
