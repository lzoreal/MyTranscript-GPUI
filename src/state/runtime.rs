//! 状态分层的第四块：**运行时**（音频/线程/通道/缓存，不落盘）。
//!
//! 这里只放「进程活着才成立」的东西：解码线程、分析结果、转写/翻译队列、
//! 封面注册表、窗口外框染色记忆、上次落盘时间。页面只读状态，写入口在外壳层。

use std::collections::HashSet;
use std::sync::mpsc::Receiver;
use std::time::Instant;

use crate::asr::Seg;
use crate::audio;
use crate::audiograph::Graph;
use crate::store::Saved;
use crate::transcript::Doc;
use crate::video::Frames;

/// 后台任务回传通道：`Receiver<...>` 太长，统一在这里起名，字段与签名都不用再展开。
pub type AiModelsRx = Receiver<Result<Vec<(String, String)>, String>>;
pub type AsrRx = Receiver<(String, Result<Vec<Seg>, String>)>;
pub type StudyEpRx = Receiver<(String, usize, Result<mt_core::study_ai::Episode, String>)>;
pub type StudyChRx = Receiver<(
    String,
    usize,
    Result<Vec<mt_core::study_ai::Chapter>, String>,
)>;
pub type StudyQRx = Receiver<(String, usize, Result<Vec<mt_core::study_ai::Quote>, String>)>;

pub struct Runtime {
    // —— 音频与音频图 ——
    pub audio: audio::Audio,
    /// 在线目录缓存（榜单/电台/搜索）。
    pub feed: crate::services::feed::FeedService,
    pub volume: f32,
    pub graph_env_forced: bool,
    pub graph: Option<Graph>,
    pub graph_key: String,
    pub graph_busy: bool,
    pub graph_fail: String,
    pub graph_rx: Option<Receiver<(String, Result<Graph, String>)>>,
    pub loud_gain: f32,

    // —— 文字稿 ——
    pub doc: Option<Doc>,
    pub doc_rx: Option<Receiver<Option<Doc>>>,
    pub doc_for: String,

    // —— AI / 翻译 / ASR ——
    pub ai_probe: Option<Receiver<String>>,
    /// 「拉模型列表」：(结果)
    pub ai_models_rx: Option<AiModelsRx>,
    /// 拉到/点选过的模型清单（只活在本次会话）
    pub ai_models: Vec<(String, String)>,
    pub ai_models_busy: bool,
    /// 模型列表状态行：(文案, 是否失败)
    pub ai_models_status: Option<(String, bool)>,
    pub tr_status: Option<(String, bool)>,
    pub tr_probe: Option<Receiver<Result<String, String>>>,
    /// 查词结果（后台线程 → UI）：(词, 结果)；None 表示这次请求已作废（面板关了）。
    pub word_rx: Option<Receiver<(String, Result<crate::word::Entry, String>)>>,
    pub tr_inflight: HashSet<String>,
    pub tr_rx: Option<Receiver<Vec<(String, String)>>>,
    pub tr_last_prime: Instant,
    pub tr_autotest: bool,
    pub asr_autotest: bool,
    pub asr_busy: bool,
    pub asr_status: Option<(String, bool)>,
    pub asr_rx: Option<AsrRx>,

    // —— AI 学英语（模型侧请求，一次一个在飞）——
    /// 当前句分析：(key, 结果)
    pub study_card_rx: Option<Receiver<(String, Result<mt_core::study_ai::Current, String>)>>,
    /// 问答：(第几条 turn, 结果)
    pub study_ask_rx: Option<Receiver<(usize, Result<mt_core::study_ai::Answer, String>)>>,
    /// 整集：(ep id, 已完成块数, 结果)；每完成一块发一次，界面据此显示进度
    pub study_ep_rx: Option<StudyEpRx>,
    /// 章节：`(key, 已完成块数, 合并后的列表)`
    pub study_ch_rx: Option<StudyChRx>,
    /// 金句：`(key, 已完成块数, 合并后的列表)`
    pub study_q_rx: Option<StudyQRx>,

    // —— 视频 ——
    pub vid: Option<Frames>,
    pub vid_img: Option<std::sync::Arc<gpui::RenderImage>>,
    pub vid_playing: bool,
    pub vid_cues: Vec<Seg>,
    pub vid_asr: Option<(String, bool)>,
    pub vid_asr_rx: Option<Receiver<Result<Vec<Seg>, String>>>,
    pub vid_dur: f64,
    pub vid_err: Option<String>,
    pub autoplay_video: bool,
    pub no_chapters: bool,

    // —— 网络队列 ——
    pub feed_rx: Option<Receiver<Result<crate::data::CustomShow, String>>>,
    pub feed_waiting: Option<String>,
    pub pending_feeds: Vec<String>,
    pub search_rx: Option<Receiver<Result<Vec<crate::feed::Hit>, String>>>,

    // —— 缓存与生命周期 ——
    pub saved: Saved,
    pub log_seen: Option<(String, u32)>,
    pub art_seen: usize,
    pub chrome_for: Option<(u8, u8, u8)>,
    pub sleep_until: Option<Instant>,
    /// 本集问答：模型回答（Ok 原文 / Err 文案）
    pub ask_rx: Option<Receiver<Result<String, String>>>,
    /// 整集下载：后台线程回传（集 id, 结果）
    pub dl_rx: Option<Receiver<(String, crate::app::download::DlMsg)>>,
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
            graph_busy: false,
            graph_fail: String::new(),
            graph_rx: None,
            loud_gain: 1.,

            doc: None,
            doc_rx: None,
            doc_for: String::new(),

            ai_probe: None,
            ai_models_rx: None,
            ai_models: Vec::new(),
            ai_models_busy: false,
            ai_models_status: None,
            tr_status: None,
            tr_probe: None,
            word_rx: None,
            tr_inflight: HashSet::new(),
            tr_rx: None,
            tr_last_prime: Instant::now(),
            tr_autotest: false,
            asr_autotest: false,
            asr_busy: false,
            asr_status: None,
            asr_rx: None,

            study_card_rx: None,
            study_ask_rx: None,
            study_ep_rx: None,
            study_ch_rx: None,
            study_q_rx: None,

            vid: None,
            vid_img: None,
            vid_playing: false,
            vid_cues: Vec::new(),
            vid_asr: None,
            vid_asr_rx: None,
            vid_dur: 0.,
            vid_err: None,
            autoplay_video: false,
            no_chapters: false,

            feed_rx: None,
            feed_waiting: None,
            pending_feeds: Vec::new(),
            search_rx: None,

            saved: Saved::default(),
            log_seen: None,
            art_seen: 0,
            chrome_for: None,
            sleep_until: None,
            ask_rx: None,
            dl_rx: None,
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
