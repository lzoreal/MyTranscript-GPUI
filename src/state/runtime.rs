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
    pub asr_rx: Option<Receiver<(String, Result<Vec<Seg>, String>)>>,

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
