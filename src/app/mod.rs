//! 应用外壳：路由、侧栏、顶栏、播放状态机、提示条。
use crate::data::{self};
use crate::state::prefs::Prefs;
use crate::state::runtime::Runtime;
use crate::state::ui::Ui;
use gpui::prelude::*;
use gpui::{App, Bounds, Context, WindowBounds, WindowOptions, px, size};
use std::time::Duration;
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
    /// 会话 UI（页面/浮层/焦点/草稿，见 `state::ui`）。
    pub ui: Ui,
    /// 运行时（音频/线程/通道，见 `state::runtime`）。
    pub rt: Runtime,
}

mod adscan;
mod ai;
pub(crate) mod ask;
mod boot;
mod chrome_bar;
mod chrome_mini;
mod chrome_nav;
mod chrome_top;
mod dispatch;
pub(crate) mod download;
mod excerpts;
mod feed_ops;
mod float;
mod marks;
mod persist;
mod playback;
mod playlists;
mod render;
mod share;
pub(crate) mod soundbite;
mod study_ai;
mod theme;
mod tick;
mod tick_poll;
mod tick_study;
mod tick_video;
mod video;
pub(crate) mod writer;

impl AppState {
    pub fn new(cx: &mut Context<Self>) -> Self {
        let __t = std::time::Instant::now();
        T0.set(__t).ok();
        let catalog = data::load();
        crate::log_debug!("boot", "catalog {:?}", __t.elapsed());
        let library = Library::bootstrap(catalog);
        let ui = Ui::new(cx);
        let rt = Runtime::new();

        let mut this = Self {
            prefs: Prefs::default(),
            library,
            ui,
            rt,
        };
        this.restore();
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
        // 笔记页空态由页面自己给「还没有笔记」占位，不再塞一条示例文案冒充用户笔记
        // 真壳首次启动就是「全部内置节目都已订阅」（15 张卡），这里同样把目录全订阅，
        // 否则播客库只有 3 张卡，叠图和真实使用都对不上。
        let seeds: Vec<String> = this
            .library
            .catalog()
            .shows
            .iter()
            .map(|s| s.slug.clone())
            .collect();
        for s in seeds {
            this.library.subscribed_mut().insert(s);
        }
        this.start_clock(cx);
        this.apply_env_defaults();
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
            this.online_search(q, cx);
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
        this
    }

    pub fn toast(&mut self, msg: impl Into<String>, cx: &mut Context<Self>) {
        *self.ui.toast_mut() = Some(msg.into());
        cx.notify();
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(Duration::from_millis(2400))
                .await;
            let _ = this.update(cx, |this, cx| {
                *this.ui.toast_mut() = None;
                cx.notify();
            });
        })
        .detach();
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
            Page::Excerpts => Some("text"),
            _ => None,
        }
    }
    pub fn go(&mut self, page: Page, cx: &mut Context<Self>) {
        if let Some(m) = Self::page_module(&page)
            && !self.module_on(m)
        {
            let name = crate::settings::PAGE_MODULES
                .iter()
                .find(|(id, _, _)| *id == m)
                .map(|(_, n, _)| *n)
                .unwrap_or("该模块");
            self.toast(format!("{name}已在设置里关闭"), cx);
            return;
        }
        *self.ui.page_mut() = page;
        *self.ui.sheet_mut() = None;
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
        *page == self.ui.page() || (*page == Page::Library && self.ui.page() == Page::Show)
    }
    pub fn run() {
        crate::log::init_from_env();
        install_panic_hook();
        gpui_platform::application().run(|cx: &mut App| {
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
                |_window, cx| cx.new(AppState::new),
            )
            .detach_and_log_err(cx);
            cx.activate(true);
        });
    }
}
pub static T0: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();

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

pub(crate) fn srt_time(secs: f64) -> String {
    let s = secs.max(0.);
    let h = (s / 3600.).floor() as u64;
    let m = ((s % 3600.) / 60.).floor() as u64;
    let sec = (s % 60.).floor() as u64;
    let ms = ((s.fract()) * 1000.).round() as u64;
    format!("{h:02}:{m:02}:{sec:02},{ms:03}")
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
