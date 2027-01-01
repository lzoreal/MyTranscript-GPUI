//! 状态分层的第四块：**运行时**（音频/线程/通道/缓存，不落盘）。
//!
//! 这里只放「进程活着才成立」的东西：解码线程、分析结果、转写/翻译队列、
//! 封面注册表、窗口外框染色记忆、上次落盘时间。页面只读状态，写入口在外壳层。
//!
//! 后台结果**只有一条通道**：`bus`（见 `crate::events`）。任务在飞用 `inflight` 表达，
//! 不再为每个任务挂一个 `Option<Receiver<T>>`。

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};
use std::time::Instant;

use crate::asr::Seg;
use crate::audio;
use crate::audiograph::Graph;
use crate::events::{Bus, Task};
use crate::store::Saved;
use crate::transcript::Doc;
use crate::video::Frames;

/// 「精听刚才」浮层状态（真壳 `#clipNowPop`）。
#[derive(Clone, Default)]
pub struct ClipNow {
    pub seq: u64,
    pub span: u32,
    pub loading: bool,
    pub text: String,
    pub error: String,
}

/// 实时识别产出的一句字幕（真壳 `.cue.live` 行）。`at` 是播放时间（秒）。
#[derive(Clone, Default)]
pub struct LiveLine {
    pub at: f32,
    pub text: String,
}

/// 桌面字幕会话状态（字幕中心状态行 + 字幕浮窗）。
#[derive(Clone, Default)]
pub struct CaptionState {
    pub on: bool,
    pub listening: bool,
    pub silent: bool,
    pub text: String,
    pub error: String,
}

/// 一条正在播放音频的桌面应用（「选择应用」列表）。
#[derive(Clone)]
pub struct CaptionApp {
    pub pid: u32,
    pub name: String,
    pub active: bool,
}

pub struct Runtime {
    // —— 音频与音频图 ——
    audio: audio::Audio,
    /// 在线目录缓存（榜单/电台/搜索）。
    feed: crate::services::feed::FeedService,
    /// 译文缓存（内存 + translate-cache.json），后台翻译线程共享句柄。
    tr_cache: crate::translate::TranslateCache,
    /// 封面缓存（路径表 + 解码位图 + 版本号），页面/迷你窗/后台线程共享。
    art: crate::art::Art,
    /// hover / fade / ratio 三张动效表（以前是 motion.rs 里的模块级 OnceLock）。
    motion: crate::motion::Motion,
    /// 单通道写档器（state.json / study-cache.json 共用后台队列）。
    writer: std::sync::Arc<crate::app::writer::Writer>,
    volume: f32,
    /// 工具抽屉里的静音开关（真壳 `#muteBtn`）：只压输出，不动用户音量值
    muted: bool,
    graph_env_forced: bool,
    graph: Option<Graph>,
    graph_key: String,
    graph_fail: String,
    loud_gain: f32,

    // —— 文字稿 ——
    doc: Option<Doc>,
    doc_for: String,
    /// 正在后台拉稿的单集 id（去重：boot 与 play_current 会连着触发两次 load_doc_for）
    doc_fetch: Option<String>,
    /// 实验数据（导入 JSON / VTT）覆盖前的原稿：供「还原」恢复，换集即清空
    doc_base: Option<Doc>,
    /// 搜索页「文字稿库」/ 跨集检索的后台读盘缓存（UI 线程只读内存）
    search_docs: HashMap<String, Arc<Doc>>,
    search_docs_loading: HashSet<String>,
    search_docs_attempted: HashSet<String>,

    // —— AI / 翻译 / ASR ——
    /// 拉到/点选过的模型清单（只活在本次会话）
    ai_models: Vec<(String, String)>,
    /// 模型列表状态行：(文案, 是否失败)
    ai_models_status: Option<(String, bool)>,
    tr_status: Option<(String, bool)>,
    tr_inflight: HashSet<String>,
    /// 自动翻译失败后的退避表：原文 → (连续失败次数, 允许再次尝试的时刻)
    tr_failed: HashMap<String, (u32, Instant)>,
    tr_last_prime: Instant,
    tr_autotest: bool,
    asr_autotest: bool,
    asr_status: Option<(String, bool)>,
    /// 本机 ASR 引擎探测结果（首次调用 `asr_engine()` 时探测一次，之后复用）。
    asr_engine: Mutex<Option<Arc<crate::asr::Engine>>>,
    /// 实时识别会话：是否开启、取消开关、最新一格文本/是否失败，以及会话代号（丢弃旧会话结果）。
    live_on: bool,
    live_err: bool,
    live_text: String,
    /// 本次实时识别会话累计产出的行（不写回原文字稿，停下即清空，与真壳一致）。
    live_lines: Vec<LiveLine>,
    live_progress: f32,
    /// 实时识别当前已跑到播放头前面多少秒（用于「已提前 N 秒」与进度条）
    live_ahead: f32,
    live_seq: u64,
    live_cancel: Option<Arc<std::sync::atomic::AtomicBool>>,
    /// 精听刚才浮层
    clip_now: Option<ClipNow>,
    /// 桌面字幕状态、会话代号与取消开关
    caption: CaptionState,
    caption_gen: u64,
    caption_cancel: Option<Arc<std::sync::atomic::AtomicBool>>,
    caption_pid: Option<u32>,
    caption_apps: Vec<CaptionApp>,

    // —— 视频 ——
    vid: Option<Frames>,
    vid_img: Option<std::sync::Arc<gpui::RenderImage>>,
    vid_playing: bool,
    vid_cues: Vec<Seg>,
    vid_asr: Option<(String, bool)>,
    vid_dur: f64,
    vid_err: Option<String>,
    vid_loading: bool,
    autoplay_video: bool,
    no_chapters: bool,

    // —— 后台任务（单通道 + 在飞表）——
    /// 后台线程 → UI 的唯一回传通道（`crate::events`）
    bus: Bus,
    /// 哪些任务在飞。以前是 16 个 `Option<Receiver<_>>` 兼职当标志，现在只有这一张表。
    inflight: HashSet<Task>,

    // —— 网络队列 ——
    feed_waiting: Option<String>,
    pending_feeds: Vec<String>,
    /// 订阅批量刷新在飞：这轮 Feed 结果算「新集」，可触发自动下载/通知/清理
    refreshing_subs: bool,
    /// 本轮刷新发现的新集数（用于结束 toast / 通知）
    refresh_new: usize,
    /// 本轮刷新里「该节目开启新集通知」的新集数
    refresh_notify_new: usize,
    /// 当前播放里是否已经执行过节目级「跳过开头 / 跳过结尾」
    intro_done: bool,
    outro_done: bool,
    /// 自动下载排队（集 id），当前下载完成后继续下一集
    auto_dl_queue: Vec<String>,

    // —— 缓存与生命周期 ——
    saved: Saved,
    log_seen: Option<(String, u32)>,
    art_seen: usize,
    chrome_for: Option<(u8, u8, u8)>,
    sleep_until: Option<Instant>,
    /// 睡眠定时淡出增益（1 = 满音量；最后 30 秒线性降到 0）
    sleep_gain: f32,
    /// 在飞下载的进度（集 id, 已收字节, 总字节；总字节 0 表示未知）
    dl_progress: Option<(String, u64, u64)>,
    /// 上一次失败的下载（集 id, 错误文案），供下载管理页显示「失败 + ↻ 重试」
    dl_err: Option<(String, String)>,
    /// 下载管理页正在转写的单集 id（逐行状态 + 批量进度）
    dl_asr: Option<String>,
    /// 下载管理页批量转写：(已完成, 总数)
    dl_asr_batch: Option<(u64, u64)>,
    /// 下载管理页逐行转写失败文案（集 id → 错误）
    dl_asr_err: HashMap<String, String>,
    /// 下载编排里的公开文字稿补拉：集 id → 是否下载完成后自动发起
    dl_tr_wait: HashMap<String, bool>,
    /// 媒体扫描世代号：只接受最新一次扫描回包，避免旧扫描覆盖新结果。
    media_scan_gen: u64,
    /// 离线清理请求先挂起，等最新 `MediaScan` 回填 `dl_files` 后再按真实文件执行。
    media_cleanup_pending: bool,
    /// 下载管理页转写进度：(集 id, 百分比)；百分比 None 表示仍在载入模型
    dl_asr_prog: Option<(String, Option<f32>)>,
    /// 下载管理页转写取消开关（单个 / 批量共用）
    dl_asr_cancel: Option<Arc<std::sync::atomic::AtomicBool>>,
    /// 模型管理页缓存：清单 / 剩余空间 / 在飞下载
    models: crate::models::ModelState,
    /// 远程章节缓存：episode id → (chapters_url, 已拉到的章节)
    remote_chapters: HashMap<String, (String, Vec<mt_core::models::Chapter>)>,
    /// 节目页「加载全部单集」按需拉到的完整 feed 单集（按 show slug 缓存；只活本次会话，
    /// 对齐真壳 `memoryFeed` 的 6h 会话缓存语义，避免把几千集塞进 state.json）。
    show_feeds: HashMap<String, Vec<crate::data::Episode>>,
    /// 正在读取完整 feed 的节目 slug（按钮显示「正在读取 feed…」并防重复点击）
    show_feed_loading: HashSet<String>,
    /// 读取完整 feed 失败信息（按 slug；再次点击时清掉重试）
    show_feed_errors: HashMap<String, String>,
    /// 本地文件批量预转写进度（已完成, 总数）；None 表示没有在跑
    local_asr: Option<(u64, u64)>,
    /// 本批本地预转写里失败的个数（完成 toast 用；新批次开始时清零）
    local_asr_fail: usize,
    /// 从单集页「▶ 视频」进来的 feed 视频单集；None 时视频页用本机导入的视频列表
    video_ep: Option<crate::data::Episode>,
    /// 自动化钩子：进 tick 后立刻下载这一集（MYT_DL_TEST）
    dl_want: Option<String>,
    /// 自动化钩子：下载完成后立刻裁一个片段（`MYT_BITE_TEST`）
    bite_want: bool,
    /// 自动化钩子：文字稿到位后立刻生成第 N 句的金句卡并开预览（`MYT_QUOTE=<下标>`）
    quote_demo: Option<usize>,

    /// 广告区间自动跳过的下一次轮询时刻（真壳 `setInterval(..., 1000)`）
    ad_scan_at: Option<Instant>,
    /// 「跳过广告章节」的下一次检查时刻：章节表每算一次都要扫全稿造 6 条标签，
    /// 原来每 tick（30 次/秒）重算一遍；和广告区间一样按 1 秒节流。
    ch_ad_at: Option<Instant>,
    /// 本地 MCP / API 动作队列（`mcp-outbox.jsonl`）下一次轮询时刻
    mcp_at: Option<Instant>,
    /// 刚自动跳过的那一段：同一段只跳一次。没有音频源时 `pos()` 会把 elapsed
    /// 拉回起点，不记这一笔就会在区间里反复跳（真壳有音频，不存在这种回拉）。
    ad_skipped: Option<(f32, f32)>,
    last_save: Instant,
    keys_ready: bool,
    /// 系统媒体控制（SMTC）命令发送端；None = 未接入 / 初始化失败
    smtc_tx: Option<std::sync::mpsc::Sender<crate::smtc::SmtcCmd>>,
    /// 上一次推给 SMTC 的状态（只在变化时发命令）
    smtc_last: Option<crate::smtc::SmtcState>,
    /// 注册失败的全局热键（`HotkeyAction as usize` 下标）：设置页「快捷键」区据此提示冲突
    hotkey_failed: Vec<usize>,
    /// 「全局热键与系统媒体控制」总开关的实时状态（热键线程每 500ms 对齐注册/释放）
    hotkey_on: Arc<std::sync::atomic::AtomicBool>,
}

impl Runtime {
    pub fn new() -> Self {
        let proxy = crate::audio::new_proxy();
        let audio = audio::Audio::with_proxy(proxy.clone());
        let art = crate::art::Art::with_proxy(proxy.clone());
        let feed = crate::services::feed::FeedService::new(art.clone(), proxy);
        Self {
            audio,
            feed,
            art,
            motion: crate::motion::Motion::new(),
            tr_cache: crate::translate::TranslateCache::new(crate::store::dir()),
            writer: crate::app::writer::Writer::new(crate::store::dir()),
            volume: 1.0,
            muted: false,
            graph_env_forced: false,
            graph: None,
            graph_key: String::new(),
            graph_fail: String::new(),
            loud_gain: 1.,

            doc: None,
            doc_for: String::new(),
            doc_fetch: None,
            doc_base: None,
            search_docs: HashMap::new(),
            search_docs_loading: HashSet::new(),
            search_docs_attempted: HashSet::new(),

            ai_models: Vec::new(),
            ai_models_status: None,
            tr_status: None,
            tr_inflight: HashSet::new(),
            tr_failed: HashMap::new(),
            tr_last_prime: Instant::now(),
            tr_autotest: false,
            asr_autotest: false,
            asr_status: None,
            asr_engine: Mutex::new(None),
            live_on: false,
            live_err: false,
            live_text: String::new(),
            live_lines: Vec::new(),
            live_progress: 0.,
            live_ahead: 0.,
            live_seq: 0,
            live_cancel: None,
            clip_now: None,
            caption: CaptionState::default(),
            caption_gen: 0,
            caption_cancel: None,
            caption_pid: None,
            caption_apps: Vec::new(),

            vid: None,
            vid_img: None,
            vid_playing: false,
            vid_cues: Vec::new(),
            vid_asr: None,
            vid_dur: 0.,
            vid_err: None,
            vid_loading: false,
            autoplay_video: false,
            no_chapters: false,

            bus: Bus::new(),
            inflight: HashSet::new(),

            feed_waiting: None,
            pending_feeds: Vec::new(),
            refreshing_subs: false,
            refresh_new: 0,
            refresh_notify_new: 0,
            intro_done: false,
            outro_done: false,
            auto_dl_queue: Vec::new(),

            saved: Saved::default(),
            log_seen: None,
            art_seen: 0,
            chrome_for: None,
            sleep_until: None,
            sleep_gain: 1.0,
            dl_progress: None,
            dl_err: None,
            dl_asr: None,
            dl_asr_batch: None,
            dl_asr_err: HashMap::new(),
            dl_tr_wait: HashMap::new(),
            media_scan_gen: 0,
            media_cleanup_pending: false,
            dl_asr_prog: None,
            dl_asr_cancel: None,
            models: crate::models::ModelState::default(),
            remote_chapters: HashMap::new(),
            show_feeds: HashMap::new(),
            show_feed_loading: HashSet::new(),
            show_feed_errors: HashMap::new(),
            local_asr: None,
            local_asr_fail: 0,
            video_ep: None,
            dl_want: None,
            bite_want: false,
            quote_demo: None,
            ad_scan_at: None,
            ch_ad_at: None,
            mcp_at: None,
            hotkey_failed: Vec::new(),
            hotkey_on: Arc::new(std::sync::atomic::AtomicBool::new(true)),
            ad_skipped: None,
            last_save: Instant::now(),
            keys_ready: false,
            smtc_tx: None,
            smtc_last: None,
        }
    }
}

impl Runtime {
    /// 懒探测本机 ASR 引擎并缓存（按 `Runtime` 实例持有，不再是模块级全局表）。
    pub fn asr_engine(&self) -> Arc<crate::asr::Engine> {
        let mut g = self
            .asr_engine
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner());
        if let Some(engine) = g.as_ref() {
            return engine.clone();
        }
        let engine = Arc::new(crate::asr::detect());
        *g = Some(engine.clone());
        engine
    }
}

impl Default for Runtime {
    fn default() -> Self {
        Self::new()
    }
}

// ---------------------------------------------------------------------------
// 访问器：字段私有，读写一律走方法（getter / `_mut`），外部模块不能绕过方法直接动状态。
// ---------------------------------------------------------------------------
impl Runtime {
    pub fn audio(&self) -> &audio::Audio {
        &self.audio
    }
    pub fn feed(&self) -> &crate::services::feed::FeedService {
        &self.feed
    }
    pub fn tr_cache(&self) -> &crate::translate::TranslateCache {
        &self.tr_cache
    }
    pub fn art(&self) -> &crate::art::Art {
        &self.art
    }
    pub fn motion(&self) -> &crate::motion::Motion {
        &self.motion
    }
    pub(crate) fn writer(&self) -> &std::sync::Arc<crate::app::writer::Writer> {
        &self.writer
    }
    pub fn volume(&self) -> f32 {
        self.volume
    }
    pub fn volume_mut(&mut self) -> &mut f32 {
        &mut self.volume
    }
    pub fn muted(&self) -> bool {
        self.muted
    }
    pub fn muted_mut(&mut self) -> &mut bool {
        &mut self.muted
    }
    pub fn graph_env_forced(&self) -> bool {
        self.graph_env_forced
    }
    pub fn graph_env_forced_mut(&mut self) -> &mut bool {
        &mut self.graph_env_forced
    }
    pub fn graph(&self) -> &Option<Graph> {
        &self.graph
    }
    pub fn graph_mut(&mut self) -> &mut Option<Graph> {
        &mut self.graph
    }
    pub fn graph_key(&self) -> &String {
        &self.graph_key
    }
    pub fn graph_key_mut(&mut self) -> &mut String {
        &mut self.graph_key
    }
    pub fn graph_fail(&self) -> &String {
        &self.graph_fail
    }
    pub fn graph_fail_mut(&mut self) -> &mut String {
        &mut self.graph_fail
    }
    pub fn loud_gain(&self) -> f32 {
        self.loud_gain
    }
    pub fn loud_gain_mut(&mut self) -> &mut f32 {
        &mut self.loud_gain
    }
    pub fn doc(&self) -> &Option<Doc> {
        &self.doc
    }
    pub fn doc_mut(&mut self) -> &mut Option<Doc> {
        &mut self.doc
    }
    pub fn doc_for(&self) -> &String {
        &self.doc_for
    }
    pub fn doc_for_mut(&mut self) -> &mut String {
        &mut self.doc_for
    }
    pub fn doc_fetch(&self) -> &Option<String> {
        &self.doc_fetch
    }
    pub fn doc_fetch_mut(&mut self) -> &mut Option<String> {
        &mut self.doc_fetch
    }
    pub fn search_docs(&self) -> &HashMap<String, Arc<Doc>> {
        &self.search_docs
    }
    pub fn search_docs_mut(&mut self) -> &mut HashMap<String, Arc<Doc>> {
        &mut self.search_docs
    }
    pub fn search_docs_loading(&self) -> &HashSet<String> {
        &self.search_docs_loading
    }
    pub fn search_docs_loading_mut(&mut self) -> &mut HashSet<String> {
        &mut self.search_docs_loading
    }
    pub fn search_docs_attempted(&self) -> &HashSet<String> {
        &self.search_docs_attempted
    }
    pub fn search_docs_attempted_mut(&mut self) -> &mut HashSet<String> {
        &mut self.search_docs_attempted
    }
    pub fn doc_base(&self) -> &Option<Doc> {
        &self.doc_base
    }
    pub fn doc_base_mut(&mut self) -> &mut Option<Doc> {
        &mut self.doc_base
    }
    pub fn ai_models(&self) -> &Vec<(String, String)> {
        &self.ai_models
    }
    pub fn ai_models_mut(&mut self) -> &mut Vec<(String, String)> {
        &mut self.ai_models
    }
    pub fn ai_models_status(&self) -> &Option<(String, bool)> {
        &self.ai_models_status
    }
    pub fn ai_models_status_mut(&mut self) -> &mut Option<(String, bool)> {
        &mut self.ai_models_status
    }
    pub fn tr_status(&self) -> &Option<(String, bool)> {
        &self.tr_status
    }
    pub fn tr_status_mut(&mut self) -> &mut Option<(String, bool)> {
        &mut self.tr_status
    }
    pub fn tr_inflight(&self) -> &HashSet<String> {
        &self.tr_inflight
    }
    pub fn tr_inflight_mut(&mut self) -> &mut HashSet<String> {
        &mut self.tr_inflight
    }
    pub fn tr_failed(&self) -> &HashMap<String, (u32, Instant)> {
        &self.tr_failed
    }
    pub fn tr_failed_mut(&mut self) -> &mut HashMap<String, (u32, Instant)> {
        &mut self.tr_failed
    }
    pub fn tr_last_prime(&self) -> Instant {
        self.tr_last_prime
    }
    pub fn tr_last_prime_mut(&mut self) -> &mut Instant {
        &mut self.tr_last_prime
    }
    pub fn tr_autotest(&self) -> bool {
        self.tr_autotest
    }
    pub fn tr_autotest_mut(&mut self) -> &mut bool {
        &mut self.tr_autotest
    }
    pub fn asr_autotest(&self) -> bool {
        self.asr_autotest
    }
    pub fn asr_autotest_mut(&mut self) -> &mut bool {
        &mut self.asr_autotest
    }
    pub fn asr_status(&self) -> &Option<(String, bool)> {
        &self.asr_status
    }
    pub fn asr_status_mut(&mut self) -> &mut Option<(String, bool)> {
        &mut self.asr_status
    }
    pub fn live_on(&self) -> bool {
        self.live_on
    }
    pub fn live_on_mut(&mut self) -> &mut bool {
        &mut self.live_on
    }
    pub fn live_err(&self) -> bool {
        self.live_err
    }
    pub fn live_err_mut(&mut self) -> &mut bool {
        &mut self.live_err
    }
    pub fn live_text(&self) -> &str {
        &self.live_text
    }
    pub fn live_text_mut(&mut self) -> &mut String {
        &mut self.live_text
    }
    pub fn live_lines(&self) -> &[LiveLine] {
        &self.live_lines
    }
    pub fn live_lines_mut(&mut self) -> &mut Vec<LiveLine> {
        &mut self.live_lines
    }
    pub fn live_progress(&self) -> f32 {
        self.live_progress
    }
    pub fn live_progress_mut(&mut self) -> &mut f32 {
        &mut self.live_progress
    }
    pub fn live_ahead(&self) -> f32 {
        self.live_ahead
    }
    pub fn live_ahead_mut(&mut self) -> &mut f32 {
        &mut self.live_ahead
    }
    pub fn live_seq(&self) -> u64 {
        self.live_seq
    }
    pub fn live_seq_mut(&mut self) -> &mut u64 {
        &mut self.live_seq
    }
    pub fn live_cancel(&self) -> &Option<Arc<std::sync::atomic::AtomicBool>> {
        &self.live_cancel
    }
    pub fn live_cancel_mut(&mut self) -> &mut Option<Arc<std::sync::atomic::AtomicBool>> {
        &mut self.live_cancel
    }
    pub fn clip_now(&self) -> &Option<ClipNow> {
        &self.clip_now
    }
    pub fn clip_now_mut(&mut self) -> &mut Option<ClipNow> {
        &mut self.clip_now
    }
    pub fn caption(&self) -> &CaptionState {
        &self.caption
    }
    pub fn caption_mut(&mut self) -> &mut CaptionState {
        &mut self.caption
    }
    pub fn caption_gen(&self) -> u64 {
        self.caption_gen
    }
    pub fn caption_gen_mut(&mut self) -> &mut u64 {
        &mut self.caption_gen
    }
    pub fn caption_cancel(&self) -> &Option<Arc<std::sync::atomic::AtomicBool>> {
        &self.caption_cancel
    }
    pub fn caption_cancel_mut(&mut self) -> &mut Option<Arc<std::sync::atomic::AtomicBool>> {
        &mut self.caption_cancel
    }
    pub fn caption_pid(&self) -> Option<u32> {
        self.caption_pid
    }
    pub fn caption_pid_mut(&mut self) -> &mut Option<u32> {
        &mut self.caption_pid
    }
    pub fn caption_apps(&self) -> &[CaptionApp] {
        &self.caption_apps
    }
    pub fn set_caption_apps(&mut self, apps: Vec<CaptionApp>) {
        self.caption_apps = apps;
    }
    pub fn vid(&self) -> &Option<Frames> {
        &self.vid
    }
    pub fn vid_mut(&mut self) -> &mut Option<Frames> {
        &mut self.vid
    }
    pub fn vid_img(&self) -> &Option<std::sync::Arc<gpui::RenderImage>> {
        &self.vid_img
    }
    pub fn vid_img_mut(&mut self) -> &mut Option<std::sync::Arc<gpui::RenderImage>> {
        &mut self.vid_img
    }
    pub fn vid_playing(&self) -> bool {
        self.vid_playing
    }
    pub fn vid_playing_mut(&mut self) -> &mut bool {
        &mut self.vid_playing
    }
    pub fn vid_cues(&self) -> &Vec<Seg> {
        &self.vid_cues
    }
    pub fn vid_cues_mut(&mut self) -> &mut Vec<Seg> {
        &mut self.vid_cues
    }
    pub fn vid_asr(&self) -> &Option<(String, bool)> {
        &self.vid_asr
    }
    pub fn vid_asr_mut(&mut self) -> &mut Option<(String, bool)> {
        &mut self.vid_asr
    }
    pub fn vid_dur(&self) -> f64 {
        self.vid_dur
    }
    pub fn vid_dur_mut(&mut self) -> &mut f64 {
        &mut self.vid_dur
    }
    pub fn vid_err(&self) -> &Option<String> {
        &self.vid_err
    }
    pub fn vid_err_mut(&mut self) -> &mut Option<String> {
        &mut self.vid_err
    }
    pub fn vid_loading(&self) -> bool {
        self.vid_loading
    }
    pub fn vid_loading_mut(&mut self) -> &mut bool {
        &mut self.vid_loading
    }
    pub fn autoplay_video(&self) -> bool {
        self.autoplay_video
    }
    pub fn autoplay_video_mut(&mut self) -> &mut bool {
        &mut self.autoplay_video
    }
    pub fn no_chapters(&self) -> bool {
        self.no_chapters
    }
    pub fn no_chapters_mut(&mut self) -> &mut bool {
        &mut self.no_chapters
    }
    pub fn bus(&self) -> &Bus {
        &self.bus
    }
    pub fn inflight(&self) -> &HashSet<Task> {
        &self.inflight
    }
    pub fn inflight_mut(&mut self) -> &mut HashSet<Task> {
        &mut self.inflight
    }
    pub fn feed_waiting(&self) -> &Option<String> {
        &self.feed_waiting
    }
    pub fn feed_waiting_mut(&mut self) -> &mut Option<String> {
        &mut self.feed_waiting
    }
    pub fn show_feeds(&self) -> &HashMap<String, Vec<crate::data::Episode>> {
        &self.show_feeds
    }
    pub fn show_feeds_mut(&mut self) -> &mut HashMap<String, Vec<crate::data::Episode>> {
        &mut self.show_feeds
    }
    pub fn show_feed_loading(&self) -> &HashSet<String> {
        &self.show_feed_loading
    }
    pub fn show_feed_loading_mut(&mut self) -> &mut HashSet<String> {
        &mut self.show_feed_loading
    }
    pub fn show_feed_errors(&self) -> &HashMap<String, String> {
        &self.show_feed_errors
    }
    pub fn show_feed_errors_mut(&mut self) -> &mut HashMap<String, String> {
        &mut self.show_feed_errors
    }
    pub fn pending_feeds(&self) -> &Vec<String> {
        &self.pending_feeds
    }
    pub fn pending_feeds_mut(&mut self) -> &mut Vec<String> {
        &mut self.pending_feeds
    }
    pub fn refreshing_subs(&self) -> bool {
        self.refreshing_subs
    }
    pub fn refreshing_subs_mut(&mut self) -> &mut bool {
        &mut self.refreshing_subs
    }
    pub fn refresh_new(&self) -> usize {
        self.refresh_new
    }
    pub fn refresh_new_mut(&mut self) -> &mut usize {
        &mut self.refresh_new
    }
    pub fn refresh_notify_new(&self) -> usize {
        self.refresh_notify_new
    }
    pub fn refresh_notify_new_mut(&mut self) -> &mut usize {
        &mut self.refresh_notify_new
    }
    pub fn intro_done(&self) -> bool {
        self.intro_done
    }
    pub fn intro_done_mut(&mut self) -> &mut bool {
        &mut self.intro_done
    }
    pub fn outro_done(&self) -> bool {
        self.outro_done
    }
    pub fn outro_done_mut(&mut self) -> &mut bool {
        &mut self.outro_done
    }
    pub fn auto_dl_queue(&self) -> &Vec<String> {
        &self.auto_dl_queue
    }
    pub fn auto_dl_queue_mut(&mut self) -> &mut Vec<String> {
        &mut self.auto_dl_queue
    }
    pub fn saved(&self) -> &Saved {
        &self.saved
    }
    pub fn saved_mut(&mut self) -> &mut Saved {
        &mut self.saved
    }
    pub fn log_seen(&self) -> &Option<(String, u32)> {
        &self.log_seen
    }
    pub fn log_seen_mut(&mut self) -> &mut Option<(String, u32)> {
        &mut self.log_seen
    }
    pub fn art_seen(&self) -> usize {
        self.art_seen
    }
    pub fn art_seen_mut(&mut self) -> &mut usize {
        &mut self.art_seen
    }
    pub fn chrome_for(&self) -> Option<(u8, u8, u8)> {
        self.chrome_for
    }
    pub fn chrome_for_mut(&mut self) -> &mut Option<(u8, u8, u8)> {
        &mut self.chrome_for
    }
    pub fn sleep_until(&self) -> Option<Instant> {
        self.sleep_until
    }
    pub fn sleep_until_mut(&mut self) -> &mut Option<Instant> {
        &mut self.sleep_until
    }
    pub fn sleep_gain(&self) -> f32 {
        self.sleep_gain
    }
    pub fn sleep_gain_mut(&mut self) -> &mut f32 {
        &mut self.sleep_gain
    }
    pub fn remote_chapters(
        &self,
    ) -> &std::collections::HashMap<String, (String, Vec<mt_core::models::Chapter>)> {
        &self.remote_chapters
    }
    pub fn has_remote_chapters(&self, ep: &str, url: &str) -> bool {
        self.remote_chapters.get(ep).is_some_and(|(u, _)| u == url)
    }
    pub fn set_remote_chapters(
        &mut self,
        ep: String,
        url: String,
        list: Vec<mt_core::models::Chapter>,
    ) {
        self.remote_chapters.insert(ep, (url, list));
    }
    /// 拉取失败：撤掉占位，下一次 `load_chapters_for` 还能重试。
    /// 加载中占位继续留在表里，避免同一集重复起线程。
    pub fn fail_remote_chapters(&mut self, ep: &str, url: &str) {
        if self.has_remote_chapters(ep, url) {
            self.remote_chapters.remove(ep);
        }
    }
    pub fn local_asr(&self) -> Option<(u64, u64)> {
        self.local_asr
    }
    pub fn local_asr_mut(&mut self) -> &mut Option<(u64, u64)> {
        &mut self.local_asr
    }
    pub fn local_asr_fail(&self) -> usize {
        self.local_asr_fail
    }
    pub fn local_asr_fail_mut(&mut self) -> &mut usize {
        &mut self.local_asr_fail
    }
    pub fn video_ep(&self) -> Option<&crate::data::Episode> {
        self.video_ep.as_ref()
    }
    pub fn video_ep_mut(&mut self) -> &mut Option<crate::data::Episode> {
        &mut self.video_ep
    }
    pub fn models(&self) -> &crate::models::ModelState {
        &self.models
    }
    pub fn models_mut(&mut self) -> &mut crate::models::ModelState {
        &mut self.models
    }
    pub fn dl_progress(&self) -> &Option<(String, u64, u64)> {
        &self.dl_progress
    }
    pub fn dl_progress_mut(&mut self) -> &mut Option<(String, u64, u64)> {
        &mut self.dl_progress
    }
    pub fn dl_err(&self) -> &Option<(String, String)> {
        &self.dl_err
    }
    pub fn dl_err_mut(&mut self) -> &mut Option<(String, String)> {
        &mut self.dl_err
    }
    pub fn dl_asr(&self) -> &Option<String> {
        &self.dl_asr
    }
    pub fn dl_asr_mut(&mut self) -> &mut Option<String> {
        &mut self.dl_asr
    }
    pub fn dl_asr_batch(&self) -> Option<(u64, u64)> {
        self.dl_asr_batch
    }
    pub fn dl_asr_batch_mut(&mut self) -> &mut Option<(u64, u64)> {
        &mut self.dl_asr_batch
    }
    pub fn dl_asr_err(&self) -> &HashMap<String, String> {
        &self.dl_asr_err
    }
    pub fn dl_asr_err_mut(&mut self) -> &mut HashMap<String, String> {
        &mut self.dl_asr_err
    }
    pub fn dl_tr_wait(&self) -> &HashMap<String, bool> {
        &self.dl_tr_wait
    }
    pub fn dl_tr_wait_mut(&mut self) -> &mut HashMap<String, bool> {
        &mut self.dl_tr_wait
    }
    pub fn media_scan_gen(&self) -> &u64 {
        &self.media_scan_gen
    }
    pub fn media_scan_gen_mut(&mut self) -> &mut u64 {
        &mut self.media_scan_gen
    }
    pub fn media_cleanup_pending(&self) -> &bool {
        &self.media_cleanup_pending
    }
    pub fn media_cleanup_pending_mut(&mut self) -> &mut bool {
        &mut self.media_cleanup_pending
    }
    pub fn dl_asr_prog(&self) -> &Option<(String, Option<f32>)> {
        &self.dl_asr_prog
    }
    pub fn dl_asr_prog_mut(&mut self) -> &mut Option<(String, Option<f32>)> {
        &mut self.dl_asr_prog
    }
    pub fn dl_asr_cancel(&self) -> &Option<Arc<std::sync::atomic::AtomicBool>> {
        &self.dl_asr_cancel
    }
    pub fn dl_asr_cancel_mut(&mut self) -> &mut Option<Arc<std::sync::atomic::AtomicBool>> {
        &mut self.dl_asr_cancel
    }
    /// 当前转写任务是否已点了「停止」、正在等子进程退出。
    pub fn dl_asr_stopping(&self) -> bool {
        self.dl_asr_cancel
            .as_ref()
            .is_some_and(|f| f.load(std::sync::atomic::Ordering::Relaxed))
    }
    pub fn dl_want(&self) -> &Option<String> {
        &self.dl_want
    }
    pub fn dl_want_mut(&mut self) -> &mut Option<String> {
        &mut self.dl_want
    }
    pub fn bite_want(&self) -> bool {
        self.bite_want
    }
    pub fn bite_want_mut(&mut self) -> &mut bool {
        &mut self.bite_want
    }
    pub fn quote_demo(&self) -> Option<usize> {
        self.quote_demo
    }
    pub fn quote_demo_mut(&mut self) -> &mut Option<usize> {
        &mut self.quote_demo
    }
    pub fn ad_scan_at(&self) -> Option<Instant> {
        self.ad_scan_at
    }
    pub fn ad_scan_at_mut(&mut self) -> &mut Option<Instant> {
        &mut self.ad_scan_at
    }
    pub fn ch_ad_at(&self) -> Option<Instant> {
        self.ch_ad_at
    }
    pub fn ch_ad_at_mut(&mut self) -> &mut Option<Instant> {
        &mut self.ch_ad_at
    }
    pub fn mcp_at(&self) -> Option<Instant> {
        self.mcp_at
    }
    pub fn mcp_at_mut(&mut self) -> &mut Option<Instant> {
        &mut self.mcp_at
    }
    pub fn hotkey_failed(&self) -> &[usize] {
        &self.hotkey_failed
    }
    pub fn hotkey_failed_mut(&mut self) -> &mut Vec<usize> {
        &mut self.hotkey_failed
    }
    pub fn hotkey_on(&self) -> &Arc<std::sync::atomic::AtomicBool> {
        &self.hotkey_on
    }
    pub fn ad_skipped(&self) -> Option<(f32, f32)> {
        self.ad_skipped
    }
    pub fn ad_skipped_mut(&mut self) -> &mut Option<(f32, f32)> {
        &mut self.ad_skipped
    }
    pub fn last_save(&self) -> Instant {
        self.last_save
    }
    pub fn last_save_mut(&mut self) -> &mut Instant {
        &mut self.last_save
    }
    pub fn keys_ready(&self) -> bool {
        self.keys_ready
    }
    pub fn keys_ready_mut(&mut self) -> &mut bool {
        &mut self.keys_ready
    }
    pub fn smtc_tx(&self) -> &Option<std::sync::mpsc::Sender<crate::smtc::SmtcCmd>> {
        &self.smtc_tx
    }
    pub fn smtc_tx_mut(&mut self) -> &mut Option<std::sync::mpsc::Sender<crate::smtc::SmtcCmd>> {
        &mut self.smtc_tx
    }
    pub fn smtc_last(&self) -> &Option<crate::smtc::SmtcState> {
        &self.smtc_last
    }
    pub fn smtc_last_mut(&mut self) -> &mut Option<crate::smtc::SmtcState> {
        &mut self.smtc_last
    }
}
