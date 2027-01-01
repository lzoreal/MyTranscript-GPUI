//! 应用外壳：路由、侧栏、顶栏、播放状态机、提示条。
use crate::data::{self};
use crate::state::prefs::Prefs;
use crate::state::runtime::Runtime;
use crate::state::ui::Ui;
use gpui::prelude::*;
use gpui::{App, Bounds, Context, WindowBounds, WindowOptions, px, size};
use std::time::Duration;

/// 设置页文件任务统一失败前缀（异步失败与后台线程启动失败共用）。
pub(crate) const IO_FAIL_READ: &str = "读不了文件";
pub(crate) const IO_FAIL_WRITE: &str = "写不进去";
pub(crate) const IO_FAIL_EXPORT: &str = "导出失败";

#[derive(Clone, Copy, PartialEq, Debug)]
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
    /// 摘录本（真壳 `#/plugin/distill`，distill 插件页）
    Excerpts,
    /// 片段库（真壳 `#/plugin/soundbite`，soundbite 插件页）
    Bites,
    Settings,
    Episode,
    Reader,
    /// 音源页（声明式音源插件：音乐 / 有声书）
    Audio,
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
    /// 电台详情：台标、收听、收藏、正在播放与今天节目单
    StationDetail,
    /// 播客详情：榜单 / 发现页点进来，展示节目资料与最新单集（未订阅只读预览）
    PodcastDetail,
    /// dock 右下「⋯ 播放工具」：官方的 dockSheet（剧集信息 / 全部单集 / 播放速度 / 睡眠）
    Tools,
    /// 阅读页「阅读排版」：真壳 `#typeSheet`（320×462，贴右下）
    Type,
    /// 单集页「＋ 列表」：真壳 addToPlaylistDialog（选已有列表或新建）
    AddPlaylist,
    /// 导出字幕格式选择：真壳 `#exportSubBtn` 弹的 modal（SRT / VTT / 纯文本）
    ExportSub,
    /// 睡眠定时时长选择（从播放工具进入；打开时显示当前档位与剩余时间）
    Sleep,
}

/// 真壳浮层退场时长：`#drawer` 走 `anim-drawer`（`--motion-slow` 240ms），
/// 其余 `.anim-sheet` 走 `--motion-normal` 180ms。
pub(crate) fn sheet_close_ms(kind: Sheet) -> u64 {
    if kind == Sheet::Queue { 240 } else { 180 }
}

pub use crate::state::library::{Library, NoteItem};

pub struct AppState {
    /// 用户偏好（可落盘，见 `state::prefs`）。
    pub prefs: Prefs,
    /// 内容库（目录/队列/订阅/收藏/笔记，见 `state::library`）。
    pub library: Library,
    /// 会话 UI（页面/浮层/焦点/草稿，见 `state::ui`）。
    pub ui: Ui,
    /// 运行时（音频/线程/通道，见 `state::runtime`）。
    pub rt: Runtime,
}

mod adscan;
mod ai;
pub(crate) mod ask;
mod auto_subs;
mod boot;
mod carousel;
mod chapters;
mod chrome_bar;
mod chrome_idle;
mod chrome_mini;
mod chrome_nav;
pub(crate) mod chrome_poster;
mod chrome_top;
mod confirm;
mod desktop_sync;
mod dispatch;
pub(crate) mod download;
mod excerpts;
mod experiment;
mod export;
mod feed_ops;
pub(crate) mod find;
mod float;
mod global_keys;
mod live;
mod localfiles;
mod marks;
mod mcp;
mod mindmap;
mod models;
mod overview;
mod persist;
mod playback;
mod playlists;
mod plugin_overlay;
mod plugin_slots;
mod radio_edit;
mod radio_live;
mod render;
mod rules;
mod search_docs;
mod settings_io;
mod share;
mod showprefs;
pub(crate) use feed_ops::feed_key;
pub(crate) use showprefs::{episode_date, show_absolute_feed, show_host, show_time};
pub(crate) mod soundbite;
mod study_ai;
mod subtools;
mod theme;
mod theme_hot;
mod tick;
mod tick_poll;
mod tick_study;
mod tick_video;
mod video;
mod word;
pub(crate) mod writer;

impl AppState {
    pub fn new(cx: &mut Context<Self>) -> Self {
        let __t = std::time::Instant::now();
        T0.set(__t).ok();
        crate::services::media::install_provider(
            crate::services::plugin_media::PluginMediaProvider,
        );
        crate::log::boot("new_enter");
        let catalog = data::load();
        crate::log_debug!("boot", "catalog {:?}", __t.elapsed());
        crate::log::boot("catalog_loaded");
        let library = Library::bootstrap(catalog);
        let ui = Ui::new(cx);
        let rt = Runtime::new();
        crate::log::boot("runtime_new");

        let mut this = Self {
            prefs: Prefs::default(),
            library,
            ui,
            rt,
        };
        this.restore();
        crate::log::boot("restore_done");
        // 把落盘/环境变量决定的减弱动效同步给 GPUI：with_animation / with_spring
        // 与 SVG 定时变换都读 App::reduce_motion，不接的话设置页开关只影响手写补间。
        cx.set_reduce_motion(crate::motion::reduced_motion());
        // 封面：先用已落盘的（同步），缺的后台补拉，下载完 tick 里重绘
        let mut art_items: Vec<(String, String, String)> = this
            .library
            .catalog()
            .shows
            .iter()
            .map(|s| (s.slug.clone(), s.art.clone(), s.name.clone()))
            .collect();
        for c in this.library.custom().iter() {
            art_items.push((c.slug(), c.art.clone(), c.name.clone()));
        }
        let cached: Vec<(String, String)> = art_items
            .iter()
            .map(|(k, u, _)| (k.clone(), u.clone()))
            .collect();
        this.rt.art().hydrate(&cached);
        *this.rt.art_seen_mut() = this.rt.art().version();
        this.rt.art().fetch_missing(art_items);
        crate::log::boot("art_hydrated");
        // 存档里那一集如果既没音频也没文字稿（比如目录里只有链接的旧集），
        // 启动时落到队列里第一个能真播的集，别让首屏是一片演示句表。
        if let Some(ep) = this.current_episode()
            && ep.audio_url.is_empty()
            && ep.transcript_url.is_empty()
            && let Some(i) = this
                .library
                .queue()
                .iter()
                .position(|e| !e.audio_url.is_empty())
        {
            *this.library.current_mut() = i;
            *this.library.elapsed_mut() = 0.;
            if let Some(e) = this.current_episode().cloned() {
                this.load_doc_for(&e);
            }
        }
        // 首启是空内容库（`Library::bootstrap` 不再补种订阅）；这里不能再无条件补种，
        // 否则用户退订过的节目每次重启都会被重新订阅回来。
        this.start_clock(cx);
        this.apply_env_defaults();
        // 年度榜单：内置快照按需解析（年度榜单页 / 后台同步线程里第一次用到才 parse，1.2MB JSON
        // 约 30ms，不占启动）；后台向 GitHub Pages 取更新，下次启动生效。
        crate::services::year_end::spawn_sync(this.rt.writer().clone());
        // 电台目录不随启动更新：只在进入电台页时检查版本/增量。
        if this.ui.page() == Page::Radio {
            crate::services::radio_catalog::spawn_sync();
        }
        if crate::probe::on("MYT_TOAST") {
            this.toast("已把第 1 集移到第 4 位", cx);
        }
        if let Some(st) = crate::probe::var("MYT_STATION")
            && let Ok(i) = st.parse::<usize>()
        {
            this.tune_station(i, cx);
        }
        // 验收注入：真跑一次在线目录搜索 / 拉一次 feed / 导出一份 opml
        if crate::probe::var("MYT_GO")
            .map(|v| v == "online")
            .unwrap_or(false)
        {
            let q = this.ui.query().clone();
            // 走发现页同一套在线目录检索（结果落在服务端缓存里，发现页直接读）
            this.rt.feed().run_search(&q);
        }
        if let Some(url) = crate::probe::var("MYT_FEED") {
            this.subscribe_feed(url, cx);
        }
        // 验收注入：启动即开迷你窗
        if crate::probe::on("MYT_MINI") {
            this.toggle_float(cx);
        }
        // 验收注入：启动即查一个词（面板要跑真实网络请求，截图门禁抓不到）
        if let Some(w) = crate::probe::var("MYT_WORD") {
            let at = crate::probe::num("MYT_WORD_AT");
            if !w.is_empty() {
                this.word_open(&w, at, cx);
            }
        }
        // 验收注入：启动即打开学英语浮层，`MYT_STUDY=vocab|review|card|...` 选视图
        if let Some(v) = crate::probe::var("MYT_STUDY") {
            let view = crate::state::ui::StudyView::from_key(&v);
            this.study_open(view, cx);
        }
        // 验收注入：本集问答直接带问题跑，`MYT_ASK_MODE=ai` 走模型，默认只检索
        if let Some(q) = crate::probe::var("MYT_ASK") {
            *this.ui.ask_input_mut() = q;
            if crate::probe::var("MYT_ASK_MODE")
                .map(|v| v == "ai")
                .unwrap_or(false)
            {
                this.ask_ai(cx);
            } else {
                this.ask_search(cx);
            }
        }
        if crate::probe::on("MYT_OPML_EXPORT") {
            match crate::probe::var("MYT_OPML_OUT") {
                Some(p) => this.opml_write(std::path::Path::new(&p), cx),
                None => this.opml_export(cx),
            }
        }
        this.global_keys_init(cx);
        crate::log::boot("new_done");
        this
    }

    pub fn toast(&mut self, msg: impl Into<String>, cx: &mut Context<Self>) {
        self.ui.set_undo(None);
        self.show_toast(msg.into(), 2400, cx);
    }

    /// 带「撤销」按钮的提示：停留更久（6s），旧动作自动过期。
    pub(crate) fn toast_undo(
        &mut self,
        msg: impl Into<String>,
        action: crate::state::ui::UndoAction,
        cx: &mut Context<Self>,
    ) {
        self.ui.set_undo(Some(action));
        self.show_toast(msg.into(), 6000, cx);
    }

    /// 写一条自动消失的 toast，不触发重绘（供 tick 轮询里已有 dirty 标记的路径用）。
    pub(crate) fn arm_toast(&mut self, msg: impl Into<String>, ms: u64) {
        *self.ui.toast_mut() = Some(msg.into());
        *self.ui.toast_fading_mut() = false;
        *self.ui.toast_gen_mut() += 1;
        *self.ui.toast_hide_at_mut() = Some(std::time::Instant::now() + Duration::from_millis(ms));
    }

    /// 立即写 toast 并安排到期隐藏（统一入口，避免直接赋值后永久滞留）。
    pub(crate) fn toast_ms(&mut self, msg: impl Into<String>, ms: u64, cx: &mut Context<Self>) {
        self.ui.set_undo(None);
        self.show_toast(msg.into(), ms, cx);
    }

    fn show_toast(&mut self, msg: String, ms: u64, cx: &mut Context<Self>) {
        self.arm_toast(msg, ms);
        cx.notify();
    }

    /// 执行提示条上的「撤销」。
    pub(crate) fn apply_undo(&mut self, cx: &mut Context<Self>) {
        let Some(action) = self.ui.take_undo() else {
            return;
        };
        match action {
            crate::state::ui::UndoAction::FavEpisode { id } => {
                if !self.library.favorites().contains(&id) {
                    self.library.favorites_mut().insert(id);
                    self.save();
                }
                self.toast("已恢复收藏", cx);
            }
            crate::state::ui::UndoAction::HistoryProgress { id, pos } => {
                let cur = self.library.current_episode().map(|e| e.id.clone());
                if cur.as_deref() == Some(id.as_str()) {
                    self.set_elapsed(pos);
                } else {
                    let prog = &mut self.rt.saved_mut().progress;
                    prog.retain(|p| p.id != id);
                    prog.push(mt_core::store::PosItem { id, pos });
                    self.save();
                }
                self.toast("已恢复这条收听记录", cx);
            }
            crate::state::ui::UndoAction::AdSkip { start, end } => {
                self.set_elapsed(start.max(0.));
                // 记进「已跳过的区间」：回到起点后处于 [start, end) 内，下一轮轮询不再自动跳过
                *self.rt.ad_skipped_mut() = Some((start, end));
                self.toast("已回到跳过前的位置，本段不再自动跳过", cx);
            }
            crate::state::ui::UndoAction::ExcerptNew { id } => {
                let before = self.library.excerpts().len();
                self.library.excerpts_mut().retain(|c| c.id != id);
                if self.library.excerpts().len() != before {
                    self.save();
                }
                self.toast("已撤销标记", cx);
            }
        }
    }

    /// 页面归属的模块 id（核心模块返回 None，不可关）。
    pub fn page_module(page: &Page) -> Option<&'static str> {
        match page {
            Page::LocalFiles => Some("local"),
            Page::Discover => Some("discover"),
            Page::Radio => Some("radio"),
            Page::Search => Some("search"),
            Page::Inbox => Some("inbox"),
            Page::Queue => Some("queue"),
            Page::History => Some("history"),
            Page::Stats => Some("stats"),
            Page::Favorites => Some("favorites"),
            Page::Bookmarks => Some("bookmarks"),
            Page::Video => Some("video"),
            Page::Notes => Some("notes"),
            Page::Modes => Some("listening"),
            Page::Subs => Some("subs"),
            Page::Excerpts => Some("text"),
            _ => None,
        }
    }
    pub fn go(&mut self, page: Page, cx: &mut Context<Self>) {
        if let Some(m) = Self::page_module(&page)
            && !self.module_on(m)
        {
            let key = crate::settings::canonical_module(m);
            let name = crate::settings::PAGE_MODULES
                .iter()
                .find(|(id, _)| *id == key)
                .map(|(_, n)| *n)
                .unwrap_or("该模块");
            self.toast(format!("{name}已在设置里关闭"), cx);
            return;
        }
        *self.ui.page_mut() = page;
        if page == Page::Radio {
            crate::services::radio_catalog::spawn_sync();
        }
        if page == Page::Discover {
            crate::services::year_end::spawn_sync(self.rt.writer().clone());
        }
        *self.ui.sheet_mut() = None;
        // 离开首页/切页时收起海报墙点选放大与封面舞台，避免回来时残留
        *self.ui.poster_peek_mut() = None;
        *self.ui.poster_peek_from_mut() = None;
        *self.ui.poster_peek_start_mut() = None;
        *self.ui.poster_peek_close_mut() = None;
        *self.ui.poster_center_key_mut() = None;
        *self.ui.poster_layout_w_mut() = 0.;
        *self.ui.poster_layout_h_mut() = 0.;
        *self.ui.poster_click_guard_mut() = false;
        *self.ui.poster_wall_drag_mut() = None;
        *self.ui.poster_wall_drag_y_mut() = None;
        *self.ui.poster_wall_drag_t_mut() = None;
        *self.ui.poster_wall_mom_x_mut() = 0.;
        *self.ui.poster_wall_mom_y_mut() = 0.;
        *self.ui.poster_wall_pending_y_mut() = 0.;
        *self.ui.poster_cam_mut() = None;
        *self.ui.poster_cover_stage_mut() = None;
        *self.ui.poster_cover_stage_close_mut() = None;
        *self.ui.poster_cursor_mut() = None;
        // 切页复位底栏开合态：回首页时药丸静态出现，不残留展开层或淡出中的透明态。
        *self.ui.poster_dock_open_mut() = false;
        *self.ui.poster_dock_shown_mut() = false;
        *self.ui.poster_dock_gen_mut() = 0;
        *self.ui.poster_top_open_mut() = false;
        *self.ui.poster_top_shown_mut() = false;
        *self.ui.poster_top_gen_mut() = 0;
        *self.ui.poster_locate_flash_mut() = None;
        cx.notify();
    }

    /// 从首页/侧栏进入搜索：清空上一轮关键词，回到「全部」标签，并把焦点交给搜索输入框。
    /// 此前只切页不聚焦，用户敲字会被当成全局单键快捷键（M 静音、空格暂停……）。
    pub fn open_search_blank(&mut self, window: &mut gpui::Window, cx: &mut Context<Self>) {
        *self.ui.query_mut() = String::new();
        *self.ui.search_tab_mut() = crate::state::ui::SearchTab::All;
        self.go(Page::Search, cx);
        // 搜索框走统一的 Field 输入通道（IME/选区/删除/粘贴都齐），聚焦即从行首开始。
        *self.ui.field_focus_mut() = Some(crate::form::Field::SearchQ);
        *self.ui.field_sel_mut() = (0, 0);
        *self.ui.field_anchor_mut() = 0;
        *self.ui.field_marked_mut() = None;
        let handle = self.ui.field_handle().clone();
        window.focus(&handle, cx);
        cx.notify();
    }

    /// 搜索页「搜索」按钮 / 输入框回车：提交当前关键词，回到「全部」分组。
    pub fn search_commit(&mut self, cx: &mut Context<Self>) {
        if self.ui.query().trim().is_empty() {
            self.toast("先输入关键词", cx);
            return;
        }
        *self.ui.search_tab_mut() = crate::state::ui::SearchTab::All;
        cx.notify();
    }
    /// 侧边栏条目（真壳 `base.html` 的两组 `.nav`）：`(路由 id, 图标名, 标签, 页面)`。
    /// 路由 id 与真壳 `data-route` 一致，也直接用作模块开关 id（`downloads` 在真壳映射 offline）。
    pub fn sidebar_items() -> [(&'static str, &'static str, &'static str, Page); 16] {
        [
            ("home", "home", "首页", Page::Home),
            ("library", "library", "播客库", Page::Library),
            ("local", "folder", "本地文件", Page::LocalFiles),
            ("downloads", "download", "下载管理", Page::Downloads),
            ("discover", "compass", "发现", Page::Discover),
            ("radio", "radio", "电台", Page::Radio),
            ("search", "search", "搜索", Page::Search),
            ("inbox", "inbox", "收件箱", Page::Inbox),
            ("queue", "queue", "播放队列", Page::Queue),
            ("history", "history", "收听历史", Page::History),
            ("stats", "chart", "统计与回顾", Page::Stats),
            ("favorites", "star", "收藏", Page::Favorites),
            ("bookmarks", "bookmark", "书签", Page::Bookmarks),
            ("notes", "folder", "笔记", Page::Notes),
            ("listening", "headphones", "收听模式", Page::Modes),
            ("settings", "settings", "设置", Page::Settings),
        ]
    }
    /// 真壳侧栏默认顺序：`SIDEBAR_TOP` 7 项 + `SIDEBAR_BOTTOM` 9 项。
    pub fn sidebar_default_order() -> Vec<String> {
        Self::sidebar_items()
            .iter()
            .map(|(id, _, _, _)| id.to_string())
            .collect()
    }
    /// 旧存档里侧栏用的是图标名（folder/compass/...），迁移到真壳路由 id。
    pub fn sidebar_route_of(id: &str) -> &str {
        match id {
            "folder" => "local",
            "compass" => "discover",
            "download" => "downloads",
            "list" => "queue",
            "chart" => "stats",
            "note" => "notes",
            "headphones" | "modes" => "listening",
            "gear" => "settings",
            // 旧版自己加的「字幕中心」不是真壳侧栏项，清理时丢弃
            "text" | "subs" => "",
            other => other,
        }
    }
    pub fn sidebar_is_top(route: &str) -> bool {
        matches!(
            route,
            "home" | "library" | "local" | "downloads" | "discover" | "radio" | "search"
        )
    }
    /// 规范化侧栏顺序（纯函数）：路由合法、去重、保留用户顺序，顶部组始终在前，缺的按默认补齐。
    pub fn normalize_sidebar_order(raw: &[String]) -> Vec<String> {
        // 旧版默认顺序（=旧 nav_items 前 13 项图标 id）：没有用户定制过的存档直接迁到真壳默认两组顺序
        let legacy_default: Vec<String> = Self::nav_items()
            .iter()
            .take(13)
            .map(|(id, _, _)| id.to_string())
            .collect();
        // 上一版默认顺序（发现/搜索排在下载/电台前），对未定制过的存档也迁到真壳 DOM 顺序。
        let prior_default: Vec<String> = [
            "home",
            "library",
            "local",
            "discover",
            "search",
            "downloads",
            "radio",
            "inbox",
            "queue",
            "history",
            "stats",
            "favorites",
            "bookmarks",
            "notes",
            "listening",
            "settings",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect();
        if !raw.is_empty() && (raw == legacy_default.as_slice() || raw == prior_default.as_slice())
        {
            return Self::sidebar_default_order();
        }
        let valid: Vec<&str> = Self::sidebar_items().iter().map(|x| x.0).collect();
        let mut top: Vec<String> = Vec::new();
        let mut bottom: Vec<String> = Vec::new();
        for id in raw.iter() {
            let r = Self::sidebar_route_of(id);
            if r.is_empty() || !valid.contains(&r) {
                continue;
            }
            let bucket = if Self::sidebar_is_top(r) {
                &mut top
            } else {
                &mut bottom
            };
            if !bucket.iter().any(|x| x == r) {
                bucket.push(r.to_string());
            }
        }
        for d in Self::sidebar_default_order() {
            let bucket = if Self::sidebar_is_top(&d) {
                &mut top
            } else {
                &mut bottom
            };
            if !bucket.contains(&d) {
                bucket.push(d);
            }
        }
        top.extend(bottom);
        top
    }
    /// 规范化后的侧栏顺序（当前存档）。
    pub fn sidebar_order_clean(&self) -> Vec<String> {
        Self::normalize_sidebar_order(self.prefs.sidebar_order())
    }
    /// 侧栏入口是否被用户隐藏（同时认旧版图标 id）。
    pub fn sidebar_hidden(&self, route: &str) -> bool {
        self.prefs
            .nav_hidden()
            .iter()
            .any(|h| Self::sidebar_route_of(h) == route)
    }
    /// 同组内移动侧栏项（真壳 `moveSidebarRoute`：只在 top / bottom 各自组内交换）。
    pub fn sidebar_move(&mut self, route: &str, delta: i32) {
        let mut order = self.sidebar_order_clean();
        let top = Self::sidebar_is_top(route);
        let mut group: Vec<usize> = order
            .iter()
            .enumerate()
            .filter(|(_, id)| Self::sidebar_is_top(id) == top)
            .map(|(i, _)| i)
            .collect();
        let Some(pos) = group
            .iter()
            .position(|&i| order.get(i).map(|s| s.as_str()) == Some(route))
        else {
            return;
        };
        let target = pos as i32 + delta;
        if target < 0 || target >= group.len() as i32 {
            return;
        }
        group.swap(pos, target as usize);
        // 把新组顺序按 group 下标写回完整顺序里的同一组槽位
        let slots: Vec<usize> = order
            .iter()
            .enumerate()
            .filter(|(_, id)| Self::sidebar_is_top(id) == top)
            .map(|(i, _)| i)
            .collect();
        let ids: Vec<String> = group.iter().map(|&i| order[i].clone()).collect();
        for (slot, rid) in slots.into_iter().zip(ids) {
            order[slot] = rid;
        }
        *self.prefs.sidebar_order_mut() = order;
    }
    /// 路由对应的模块开关 id（真壳 `MODULE_ROUTES`：downloads→offline）。
    pub fn sidebar_module_on(&self, route: &str) -> bool {
        let key = if route == "downloads" {
            "offline"
        } else {
            route
        };
        self.module_on(key)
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
        *page == self.ui.page() || (*page == Page::Library && self.ui.page() == Page::Show)
    }
    pub fn run() {
        crate::log::init_from_env();
        install_panic_hook();
        gpui_platform::application().run(|cx: &mut App| {
            crate::log::boot("gpui_app");
            // MYT_SIZE=宽x高（逻辑像素）用于按 1440×900 或其它版心出图
            let (w, h) = match crate::probe::var("MYT_SIZE") {
                Some(s) => {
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
                None => (crate::layout::WIN_W, crate::layout::WIN_H),
            };
            let bounds = Bounds::centered(None, size(px(w), px(h)), cx);
            let desktop_wp = crate::probe::on("MYT_DESKTOP_WP")
                || std::env::args().any(|a| a == "--desktop-wallpaper");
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
                    // 截图/非交互验收：SW_SHOWNOACTIVATE 起窗，不抢当前前台焦点。
                    focus: !crate::probe::on("MYT_NO_FOCUS"),
                    ..Default::default()
                },
                move |window, cx| {
                    // 主窗口句柄交给 SMTC 线程（`GetForWindow` 要挂在真实窗口上）
                    #[cfg(windows)]
                    {
                        use raw_window_handle::{HasWindowHandle, RawWindowHandle};
                        if let Ok(h) = window.window_handle()
                            && let RawWindowHandle::Win32(w) = h.as_raw()
                        {
                            crate::smtc::set_hwnd(w.hwnd.get());
                            crate::winchrome::set_main_window(w.hwnd.get());
                        }
                    }
                    if desktop_wp {
                        // Windows 桌面壁纸层：把本进程窗口挂到 WorkerW 下面（Folia helper 同思路）。
                        crate::desktop_wallpaper::ensure_dpi_awareness();
                        #[cfg(windows)]
                        {
                            use raw_window_handle::{HasWindowHandle, RawWindowHandle};
                            if let Ok(h) = window.window_handle()
                                && let RawWindowHandle::Win32(w) = h.as_raw()
                            {
                                crate::desktop_wallpaper::spawn_keepalive(w.hwnd.get());
                            }
                        }
                    }
                    let view = cx.new(AppState::new);
                    // Alt+F4 / 任务栏「关闭窗口」走系统关闭路径，不经过自绘 ✕，必须在这里
                    // 把最后不足一个保存周期的状态入队并等写线程排空。
                    {
                        let weak = view.downgrade();
                        window.on_window_should_close(cx, move |_window, cx| {
                            if let Some(view) = weak.upgrade() {
                                view.update(cx, |this, _| this.persist_before_exit());
                            }
                            true
                        });
                    }
                    view
                },
            )
            .detach_and_log_err(cx);
            crate::log::boot("window_opened");
            if !desktop_wp {
                cx.activate(true);
            }
        });
    }
}
pub static T0: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();

/// 倍速档位（0.5–3×）：设置页「默认播放速度」、节目页速度菜单、dock 倍速按钮共用。
pub const SPEED_RATES: [f32; 9] = [0.5, 0.75, 1., 1.25, 1.5, 1.75, 2., 2.5, 3.];

/// dock 倍速按钮：点一下顺延到下一档；当前不在档位里时回到 1×。
pub fn next_speed(cur: f32) -> f32 {
    match SPEED_RATES.iter().position(|r| (cur - r).abs() < 0.01) {
        Some(i) => SPEED_RATES[(i + 1) % SPEED_RATES.len()],
        None => 1.,
    }
}

/// 把崩溃现场（位置、消息、backtrace）落到存档目录 `logs/panic-<ts>.log`，
/// 同时保留默认 hook 的 stderr 输出。release 保持 unwind（不设 panic=abort），
/// 这样 `StreamEnd` 等 Drop 守卫在 panic 展开时仍能发结束事件，钩子也能落盘。
fn install_panic_hook() {
    let default = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        let stamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs())
            .unwrap_or(0);
        let dir = crate::store::dir().join("logs");
        let _ = std::fs::create_dir_all(&dir);
        let p = dir.join(format!("panic-{stamp}.log"));
        let payload = info
            .payload()
            .downcast_ref::<&str>()
            .map(|s| (*s).to_string())
            .or_else(|| info.payload().downcast_ref::<String>().cloned())
            .unwrap_or_else(|| "非字符串 panic payload".to_string());
        let loc = info
            .location()
            .map(|l| format!("{}:{}:{}", l.file(), l.line(), l.column()))
            .unwrap_or_else(|| "<unknown>".to_string());
        let bt = std::backtrace::Backtrace::force_capture();
        let _ = std::fs::write(&p, format!("{loc}\n{payload}\n\n{bt}\n"));
        crate::log_error!("panic", "崩溃：{loc} {payload}\n{}", p.display());
        default(info);
    }));
}
pub(crate) fn __t0() -> std::time::Duration {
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

pub(crate) fn clock_short(secs: f32) -> String {
    let s = secs.max(0.) as u32;
    format!("{:02}:{:02}:{:02}", s / 3600, (s % 3600) / 60, s % 60)
}

/// 官方 dock 的倍速显示：整数不带小数（`1×`），其余两位有效（`1.25×` / `0.75×`）。
pub(crate) fn speed_label(v: f32) -> String {
    if (v - v.round()).abs() < 0.001 {
        format!("{}×", v.round() as i32)
    } else {
        let t = format!("{:.2}", v);
        format!("{}×", t.trim_end_matches('0').trim_end_matches('.'))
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

pub(crate) fn copy_to_clipboard(text: &str) {
    // Windows 直写原生剪贴板：不拉 PowerShell、不等子进程，复制中文/分享链接不再卡主线程。
    if !crate::clipboard::set_text(text) {
        crate::log_warn!(
            "clipboard",
            "写入系统剪贴板失败（{} 字符）",
            text.chars().count()
        );
    }
}
pub(crate) fn dirs_export() -> std::path::PathBuf {
    std::env::var_os("LOCALAPPDATA")
        .map(std::path::PathBuf::from)
        .unwrap_or_else(std::env::temp_dir)
        .join("myt-gpui")
        .join("export")
}

/// 截图/自动化用：`MYT_SKIP_AUDIO` 把当前集音源换成指定位图本地文件。
pub(crate) fn ep_audio(url: &str) -> String {
    crate::probe::var("MYT_SKIP_AUDIO").unwrap_or_else(|| url.to_string())
}

#[cfg(test)]
mod tests {
    use super::{AppState, reorder};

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

    #[test]
    fn sidebar_legacy_default_migrates_to_true_groups() {
        let legacy: Vec<String> = AppState::nav_items()
            .iter()
            .take(13)
            .map(|(id, _, _)| id.to_string())
            .collect();
        let got = AppState::normalize_sidebar_order(&legacy);
        assert_eq!(got, AppState::sidebar_default_order());
        assert_eq!(got[0], "home");
        assert_eq!(got[3], "downloads");
        assert_eq!(got[4], "discover");
        assert_eq!(got[5], "radio");
        assert_eq!(got[6], "search");
        assert_eq!(got[7], "inbox");
        assert_eq!(got.last().map(|s| s.as_str()), Some("settings"));
        assert!(!got.iter().any(|x| x == "text"));
        assert_eq!(got.len(), 16);
    }

    #[test]
    fn sidebar_legacy_ids_map_and_dedupe() {
        let raw: Vec<String> = [
            "home", "folder", "local", "compass", "text", "settings", "home",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect();
        let got = AppState::normalize_sidebar_order(&raw);
        // 顶部：用户顺序 home→local→discover，缺的 top 按默认补在顶部组尾部
        let head: Vec<&str> = got[..7].iter().map(String::as_str).collect();
        assert_eq!(
            head,
            [
                "home",
                "local",
                "discover",
                "library",
                "downloads",
                "radio",
                "search"
            ]
        );
        // 底部：settings 被保留在用户位置，其余按默认补齐；旧 text 丢弃
        assert_eq!(got[7], "settings");
        assert!(!got.iter().any(|x| x == "text" || x == "folder"));
        assert_eq!(got.iter().filter(|x| x.as_str() == "home").count(), 1);
    }
}
mod music_home;
