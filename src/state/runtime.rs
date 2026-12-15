//! 状态分层的第四块：**运行时**（音频/线程/通道/缓存，不落盘）。
//!
//! 这里只放「进程活着才成立」的东西：解码线程、分析结果、转写/翻译队列、
//! 封面注册表、窗口外框染色记忆、上次落盘时间。页面只读状态，写入口在外壳层。
//!
//! 后台结果**只有一条通道**：`bus`（见 `crate::events`）。任务在飞用 `inflight` 表达，
//! 不再为每个任务挂一个 `Option<Receiver<T>>`。

use std::collections::HashSet;
use std::time::Instant;

use crate::asr::Seg;
use crate::audio;
use crate::audiograph::Graph;
use crate::events::{Bus, Task};
use crate::store::Saved;
use crate::transcript::Doc;
use crate::video::Frames;

pub struct Runtime {
    // —— 音频与音频图 ——
    pub audio: audio::Audio,
    /// 在线目录缓存（榜单/电台/搜索）。
    pub feed: crate::services::feed::FeedService,
    pub volume: f32,
    pub graph_env_forced: bool,
    pub graph: Option<Graph>,
    pub graph_key: String,
    pub graph_fail: String,
    pub loud_gain: f32,

    // —— 文字稿 ——
    pub doc: Option<Doc>,
    pub doc_for: String,

    // —— AI / 翻译 / ASR ——
    /// 拉到/点选过的模型清单（只活在本次会话）
    pub ai_models: Vec<(String, String)>,
    /// 模型列表状态行：(文案, 是否失败)
    pub ai_models_status: Option<(String, bool)>,
    pub tr_status: Option<(String, bool)>,
    pub tr_inflight: HashSet<String>,
    pub tr_last_prime: Instant,
    pub tr_autotest: bool,
    pub asr_autotest: bool,
    pub asr_status: Option<(String, bool)>,

    // —— 视频 ——
    pub vid: Option<Frames>,
    pub vid_img: Option<std::sync::Arc<gpui::RenderImage>>,
    pub vid_playing: bool,
    pub vid_cues: Vec<Seg>,
    pub vid_asr: Option<(String, bool)>,
    pub vid_dur: f64,
    pub vid_err: Option<String>,
    pub autoplay_video: bool,
    pub no_chapters: bool,

    // —— 后台任务（单通道 + 在飞表）——
    /// 后台线程 → UI 的唯一回传通道（`crate::events`）
    pub bus: Bus,
    /// 哪些任务在飞。以前是 16 个 `Option<Receiver<_>>` 兼职当标志，现在只有这一张表。
    pub inflight: HashSet<Task>,

    // —— 网络队列 ——
    pub feed_waiting: Option<String>,
    pub pending_feeds: Vec<String>,

    // —— 缓存与生命周期 ——
    pub saved: Saved,
    pub log_seen: Option<(String, u32)>,
    pub art_seen: usize,
    pub chrome_for: Option<(u8, u8, u8)>,
    pub sleep_until: Option<Instant>,
    /// 在飞下载的进度（集 id, 已收字节, 总字节；总字节 0 表示未知）
    pub dl_progress: Option<(String, u64, u64)>,
    /// 上一次失败的下载（集 id, 错误文案），供下载管理页显示「失败 + ↻ 重试」
    pub dl_err: Option<(String, String)>,
    /// 自动化钩子：进 tick 后立刻下载这一集（MYT_DL_TEST）
    pub dl_want: Option<String>,
    /// 自动化钩子：下载完成后立刻裁一个片段（`MYT_BITE_TEST`）
    pub bite_want: bool,
    /// 自动化钩子：文字稿到位后立刻生成第 N 句的金句卡并开预览（`MYT_QUOTE=<下标>`）
    pub quote_demo: Option<usize>,

    /// 广告区间自动跳过的下一次轮询时刻（真壳 `setInterval(..., 1000)`）
    pub ad_scan_at: Option<Instant>,
    /// 刚自动跳过的那一段：同一段只跳一次。没有音频源时 `pos()` 会把 elapsed
    /// 拉回起点，不记这一笔就会在区间里反复跳（真壳有音频，不存在这种回拉）。
    pub ad_skipped: Option<(f32, f32)>,
    pub last_save: Instant,
    pub keys_ready: bool,
}

impl Runtime {
    pub fn new() -> Self {
        Self {
            audio: audio::Audio::new(),
            feed: crate::services::feed::FeedService::new(),
            volume: 0.8,
            graph_env_forced: false,
            graph: None,
            graph_key: String::new(),
            graph_fail: String::new(),
            loud_gain: 1.,

            doc: None,
            doc_for: String::new(),

            ai_models: Vec::new(),
            ai_models_status: None,
            tr_status: None,
            tr_inflight: HashSet::new(),
            tr_last_prime: Instant::now(),
            tr_autotest: false,
            asr_autotest: false,
            asr_status: None,

            vid: None,
            vid_img: None,
            vid_playing: false,
            vid_cues: Vec::new(),
            vid_asr: None,
            vid_dur: 0.,
            vid_err: None,
            autoplay_video: false,
            no_chapters: false,

            bus: Bus::new(),
            inflight: HashSet::new(),

            feed_waiting: None,
            pending_feeds: Vec::new(),

            saved: Saved::default(),
            log_seen: None,
            art_seen: 0,
            chrome_for: None,
            sleep_until: None,
            dl_progress: None,
            dl_err: None,
            dl_want: None,
            bite_want: false,
            quote_demo: None,
            ad_scan_at: None,
            ad_skipped: None,
            last_save: Instant::now(),
            keys_ready: false,
        }
    }
}

impl Default for Runtime {
    fn default() -> Self {
        Self::new()
    }
}
