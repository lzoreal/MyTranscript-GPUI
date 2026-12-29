//! 后台线程 → UI 的**唯一**回传通道。
//!
//! 以前每个后台任务各开一条 `mpsc`，`Runtime` 上挂着 16 个 `Option<Receiver<T>>`，
//! 各自在 tick 里 `try_recv`。两个后果：新增异步任务要同时改 `Runtime`、写 spawn 点、
//! 再补一处 `try_recv`（漏一处就「永远收不到结果」）；而且 `Option<Receiver>` 兼职
//! 「这个任务在飞」的标志，两件事混在一个字段里。
//!
//! 现在只有一条通道：
//! - **在飞状态**用 [`Task`] + `Runtime::inflight`（`busy` / `claim` / `done`）；
//! - **结果**一律 [`AppEvent`]，tick 里一个 `while let Ok(ev) = rx.try_recv()` 分发；
//! - 多块流（整集 / 章节 / 金句）用 [`StreamEnd`] 这个 RAII 守卫发「结束」事件——
//!   线程正常返回或 panic 展开都会走到 `Drop`，语义与以前的「发送端断开」一致，
//!   不会因为漏发结束就一直转圈。
//!
//! 事件带**身份**（`ep` / `path` / `key`）而不是靠「谁先到谁算」：换集之后迟到的旧结果
//! 在分发处被丢掉，不需要像以前那样把接收端置 `None` 来作废。

use std::path::PathBuf;
use std::sync::mpsc::{Receiver, Sender, TryRecvError, channel};

use crate::asr::Seg;
use crate::audiograph::Graph;
use crate::data::{CustomShow, DlFile};
use crate::error::AppResult;
use crate::transcript::Doc;

/// 整集下载的回传消息（后台线程 → UI）。
#[derive(Clone, Debug)]
pub enum DlMsg {
    /// (已收字节, 总字节)；总字节 0 表示服务器没给 `content-length`
    Progress(u64, u64),
    Done(u64),
    Err(String),
}

/// 跨集检索 / AI 问答两种后台命中回流共用 `AskLibHits`，用类型区分语义。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AskLibMode {
    Search,
    Ai,
}

/// 后台任务回传的全部消息。
pub enum AppEvent {
    /// 文字稿：`ep` 是发起时的单集 id，用来丢掉换集之后迟到的结果
    Doc {
        ep: String,
        doc: Option<Doc>,
    },
    /// 后台读到的本地文字稿缓存（与远程拉取的 `Doc` 区分：不能改写缓存/清 ASR 标记）。
    DocCached {
        ep: String,
        doc: Option<Doc>,
    },
    Graph {
        ep: String,
        res: AppResult<Graph>,
    },
    AiProbe(String),
    AiModels(AppResult<Vec<(String, String)>>),
    TrProbe(AppResult<String>),
    TrPrime {
        attempted: Vec<String>,
        pairs: Vec<(String, String)>,
    },
    Asr {
        ep: String,
        res: AppResult<Vec<Seg>>,
    },
    /// 精听刚才 15 秒：ffmpeg 截取当前播放窗口 → 本地 ASR 重识别
    ClipNow {
        seq: u64,
        res: AppResult<String>,
    },
    /// 桌面字幕（系统混音 loopback + 本地 ASR）状态推送
    Caption {
        seq: u64,
        text: String,
        listening: bool,
        silent: bool,
        active: bool,
        err: Option<String>,
    },
    /// 实时识别：一段采样跑出的最新一句文本（`ep` 用于丢掉换集后的迟到结果）。
    LiveAsr {
        ep: String,
        seq: u64,
        /// 这段识别结果对应的正片起始秒（提前识别时落在播放头之后）
        at: f32,
        /// 识别完成时领先播放头的秒数
        ahead: f32,
        res: AppResult<String>,
    },
    VidAsr {
        path: String,
        res: AppResult<Vec<Seg>>,
    },
    Word {
        word: String,
        res: AppResult<crate::word::Entry>,
    },
    StudyCard {
        key: String,
        res: AppResult<mt_core::study_ai::Current>,
    },
    StudyAsk {
        idx: usize,
        res: AppResult<mt_core::study_ai::Answer>,
    },
    /// 整集：`(key, 已完成块数, 结果)`，每完成一块发一次
    StudyEp {
        key: String,
        done: usize,
        res: AppResult<mt_core::study_ai::Episode>,
    },
    StudyEpEnd,
    /// 直播电台在播曲目轮询回包（`station_id` 用于丢掉已切台后的迟到结果）。
    RadioNowPlaying {
        station_id: String,
        now: Option<crate::feed::RadioNowPlaying>,
    },
    /// 直播电台节目单回包。
    RadioSchedule {
        station_id: String,
        schedule: Option<crate::feed::RadioSchedule>,
    },
    /// 电台详情浮层节目单回包（`url` 用于丢弃已切台/关浮层后的迟到结果）。
    RadioDetailSchedule {
        url: String,
        schedule: Option<crate::feed::RadioSchedule>,
    },
    /// 在播歌曲歌词版本回包（`key` = 艺人|歌名）。
    RadioLyrics {
        key: String,
        versions: Vec<crate::feed::RadioLyricsVersion>,
    },
    /// 手动搜索歌词版本回包（`query` 用于丢弃过期结果）。
    RadioLyricsSearch {
        query: String,
        versions: Vec<crate::feed::RadioLyricsVersion>,
    },
    /// 单集 AI 概览卡：`(缓存键 ov:<epId>, 结果)`。
    Ov {
        key: String,
        res: AppResult<mt_core::overview::Overview>,
    },
    StudyCh {
        key: String,
        done: usize,
        res: AppResult<Vec<mt_core::study_ai::Chapter>>,
    },
    StudyChEnd,
    StudyQ {
        key: String,
        done: usize,
        res: AppResult<Vec<mt_core::study_ai::Quote>>,
    },
    StudyQEnd,
    Feed(AppResult<CustomShow>),
    /// 节目页「加载全部单集 / 重新读取 feed」结果：`slug` 是发起时的节目，用于归属与丢弃迟到结果
    ShowFeed {
        slug: String,
        res: AppResult<CustomShow>,
    },
    /// 发现页「播客详情」预览：按归属键回填 RSS 标题/作者与最近单集（只读，不进订阅库）。
    PodcastPreview {
        key: String,
        res: AppResult<CustomShow>,
    },
    Ask(AppResult<String>),
    Download {
        id: String,
        msg: DlMsg,
    },
    Model {
        id: String,
        msg: DlMsg,
    },
    Chapters {
        ep: String,
        url: String,
        res: Result<Vec<mt_core::models::Chapter>, String>,
    },
    /// 视频准备完成：远程/本地视频的音轨抽取在后台线程做完后回传。
    VideoReady {
        path: String,
        wav: Option<String>,
        base: f64,
    },
    /// 本地文件批量预转写：逐条回传（id 是本地条目键，done/total 是进度）
    LocalAsr {
        id: String,
        done: usize,
        total: usize,
        res: AppResult<usize>,
    },
    /// 下载管理页整集转写：逐条回传；`next` 是队列里下一条（单条为 None），
    /// `finished` 标记整批是否到此结束（取消 / 最后一条）。
    DlAsr {
        id: String,
        next: Option<String>,
        done: usize,
        total: usize,
        res: AppResult<Vec<Seg>>,
        finished: bool,
    },
    /// 下载管理页整集转写进度（0..100）：Python 侧每出一个分段回传一次。
    DlAsrProg {
        id: String,
        pct: f32,
    },
    /// 单集页「AI 识别广告」结果（`ep` 用于丢掉换集后的迟到结果）。
    AiAds {
        ep: String,
        res: AppResult<Vec<mt_core::adscan::AdRange>>,
    },
    /// 个人电台离线混剪导出（ffmpeg 拼接各段 → m4a，后台线程完成回传）。
    RadioMix(Result<String, String>),
    /// 分享图后台生成：失败时由分发处降级为复制文案。
    ShareCard {
        show: String,
        time: String,
        en: String,
        zh: String,
        res: AppResult<PathBuf>,
    },
    /// 学习金句卡后台生成：`seq` 用于丢弃关掉预览后的迟到结果。
    StudyQuoteCard {
        seq: u64,
        stem: String,
        text: String,
        stamp: String,
        res: AppResult<PathBuf>,
    },
    /// 金句轮播图整批后台导出：Ok 为成功 toast，Err 为失败 toast。
    Carousel(Result<String, String>),
    /// 裁片段后台完成：Ok 带回输出字节数，Err 带回 ffmpeg 错误文案。
    SoundBite {
        bite: crate::store::Bite,
        res: Result<u64, String>,
    },
    /// 全局热键 `RegisterHotKey` 失败（被其他程序占用等），`id` 对应 `HotkeyAction::from_id`。
    HotkeyFail {
        id: i32,
        err: String,
    },
    /// 先前被占用的全局热键在后台重试成功，`id` 对应 `HotkeyAction::from_id`。
    HotkeyOk {
        id: i32,
    },
    /// 全局热键（`RegisterHotKey` 线程 → UI）。
    Hotkey(crate::hotkey::HotkeyAction),
    /// 系统媒体控制按钮（通知中心 / 锁屏 / 蓝牙耳机媒体键 → UI）。
    MediaButton(crate::smtc::MediaButton),
    /// 本地数据 JSON 导出完成：成功带回导出路径，失败带回 AppError（文案由分发处生成）。
    DataExport(AppResult<PathBuf>),
    /// OPML 后台读盘并解析完成，回传 `(text, xmlUrl)` 列表供状态机合并订阅。
    OpmlImport(AppResult<Vec<(String, String)>>),
    /// OPML 导出写盘完成。
    OpmlExport {
        n: usize,
        path: PathBuf,
        res: AppResult<()>,
    },
    /// 生词本 Anki TSV 后台写盘完成。
    AnkiExport {
        n: usize,
        path: PathBuf,
        res: AppResult<()>,
    },
    /// 知识库 Markdown 后台批量导出完成（`ok` 为实际写出的文件数）。
    KbExport {
        ok: usize,
        root: PathBuf,
    },
    /// 后台扫描 `media/` 的结果，回填 `library.dl_files`。`seq` 是最新扫描代号，旧回包会被丢弃。
    MediaScan {
        seq: u64,
        files: Vec<DlFile>,
    },
    /// 下载完成后后台确认了这集有没有可用文字稿，由分发处继续离线分流。
    /// `fetch_failed = true` 表示公开稿刚拉取失败，本次只复核缓存、不再重新拉取。
    PostDownload {
        id: String,
        n: u64,
        has_doc: bool,
        fetch_failed: bool,
    },
    /// 搜索/跨集问答在后台批量读到的文字稿缓存（UI 线程不再同步读盘）。
    SearchDocs {
        items: Vec<(String, Option<Doc>)>,
    },
    /// 后台检查哪些单集有文字稿缓存，供「索引当前节目 / 索引全部订阅」写 indexed。
    IndexScan {
        ids: Vec<String>,
    },
    /// 跨集检索/问答在后台算出的命中（`req` 是面板请求代号，丢弃迟到的旧结果）。
    AskLibHits {
        ep: String,
        req: u64,
        mode: AskLibMode,
        hits: Vec<mt_core::crossask::LibHit>,
        corpus_n: usize,
    },
}

impl AppEvent {
    /// 事件名（调试日志用：`MYT_LOG=debug` 下能看到结果回流的顺序）。
    pub fn name(&self) -> &'static str {
        match self {
            Self::Doc { .. } => "doc",
            Self::DocCached { .. } => "doc-cached",
            Self::Graph { .. } => "graph",
            Self::AiProbe(_) => "ai-probe",
            Self::AiModels(_) => "ai-models",
            Self::TrProbe(_) => "tr-probe",
            Self::TrPrime { .. } => "tr-prime",
            Self::Asr { .. } => "asr",
            Self::ClipNow { .. } => "clip-now",
            Self::Caption { .. } => "caption",
            Self::LiveAsr { .. } => "live-asr",
            Self::VidAsr { .. } => "vid-asr",
            Self::Word { .. } => "word",
            Self::StudyCard { .. } => "study-card",
            Self::StudyAsk { .. } => "study-ask",
            Self::StudyEp { .. } => "study-ep",
            Self::StudyEpEnd => "study-ep-end",
            Self::Ov { .. } => "ov",
            Self::StudyCh { .. } => "study-ch",
            Self::StudyChEnd => "study-ch-end",
            Self::StudyQ { .. } => "study-q",
            Self::StudyQEnd => "study-q-end",
            Self::Feed(_) => "feed",
            Self::ShowFeed { .. } => "show-feed",
            Self::PodcastPreview { .. } => "podcast-preview",
            Self::Ask(_) => "ask",
            Self::Download { .. } => "download",
            Self::Model { .. } => "model",
            Self::Chapters { .. } => "chapters",
            Self::VideoReady { .. } => "video-ready",
            Self::LocalAsr { .. } => "local-asr",
            Self::DlAsr { .. } => "dl-asr",
            Self::DlAsrProg { .. } => "dl-asr-prog",
            Self::AiAds { .. } => "ai-ads",
            Self::RadioMix(_) => "radio-mix",
            Self::ShareCard { .. } => "share-card",
            Self::StudyQuoteCard { .. } => "study-quote-card",
            Self::Carousel(_) => "carousel",
            Self::SoundBite { .. } => "sound-bite",
            Self::RadioNowPlaying { .. } => "radio-now-playing",
            Self::RadioSchedule { .. } => "radio-schedule",
            Self::RadioDetailSchedule { .. } => "radio-detail-schedule",
            Self::RadioLyrics { .. } => "radio-lyrics",
            Self::RadioLyricsSearch { .. } => "radio-lyrics-search",
            Self::HotkeyFail { .. } => "hotkey-fail",
            Self::HotkeyOk { .. } => "hotkey-ok",
            Self::Hotkey(_) => "hotkey",
            Self::MediaButton(_) => "media-button",
            Self::SearchDocs { .. } => "search-docs",
            Self::IndexScan { .. } => "index-scan",
            Self::AskLibHits { .. } => "ask-lib-hits",
            Self::DataExport(_) => "data-export",
            Self::OpmlImport(_) => "opml-import",
            Self::OpmlExport { .. } => "opml-export",
            Self::AnkiExport { .. } => "anki-export",
            Self::KbExport { .. } => "kb-export",
            Self::MediaScan { .. } => "media-scan",
            Self::PostDownload { .. } => "post-download",
        }
    }
}

/// 「哪个后台任务在飞」。单通道没有 `Option<Receiver>` 的天然标志，用这张表表达。
///
/// 只登记**会被查询**的任务：一次性的探针（连测试、下载文字稿、查词）不需要表里的项，
/// 它们的结果直接落到 UI 状态上。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Task {
    AiProbe,
    TrProbe,
    Graph,
    AiModels,
    Asr,
    VidAsr,
    TrPrime,
    StudyCard,
    StudyAsk,
    StudyEp,
    StudyCh,
    StudyQ,
    Feed,
    Download,
    Model,
    LocalAsr,
    IndexScan,
}

/// 一条通道的两端。`Runtime` 持有它，克隆 `tx` 交给后台线程。
pub struct Bus {
    pub tx: Sender<AppEvent>,
    rx: Receiver<AppEvent>,
}

impl Bus {
    pub fn new() -> Self {
        let (tx, rx) = channel();
        Self { tx, rx }
    }

    /// 非阻塞取一条；`Empty` 之后调用方应停止本轮泵。
    pub fn try_recv(&self) -> Result<AppEvent, TryRecvError> {
        self.rx.try_recv()
    }

    /// 交给后台线程用的发送端。
    pub fn sender(&self) -> Sender<AppEvent> {
        self.tx.clone()
    }
}

impl Default for Bus {
    fn default() -> Self {
        Self::new()
    }
}

/// 多块流的「结束」守卫：`Drop` 时把结束事件发出去。
///
/// 用它替代以前的「发送端断开即结束」：线程正常收工、提前 `return`、甚至 panic 展开，
/// `Drop` 都会跑到，UI 那一侧的 `busy` 不会永远挂着。
pub struct StreamEnd {
    tx: Sender<AppEvent>,
    end: Option<AppEvent>,
}

impl StreamEnd {
    pub fn new(tx: Sender<AppEvent>, end: AppEvent) -> Self {
        Self { tx, end: Some(end) }
    }
}

impl Drop for StreamEnd {
    fn drop(&mut self) {
        if let Some(ev) = self.end.take() {
            let _ = self.tx.send(ev);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 结束事件由 `Drop` 发出：提前 return 也不会漏。
    #[test]
    fn stream_end_fires_on_drop() {
        let bus = Bus::new();
        {
            let _guard = StreamEnd::new(bus.sender(), AppEvent::StudyQEnd);
            // 模拟线程做了一半就 return
        }
        assert!(matches!(bus.try_recv(), Ok(AppEvent::StudyQEnd)));
    }

    /// 两条后端消息按发送顺序到达（单通道不重排）。
    #[test]
    fn bus_keeps_order_and_reports_empty() {
        let bus = Bus::new();
        bus.sender().send(AppEvent::AiProbe("a".into())).unwrap();
        bus.sender().send(AppEvent::AiProbe("b".into())).unwrap();
        for want in ["a", "b"] {
            match bus.try_recv() {
                Ok(AppEvent::AiProbe(got)) => assert_eq!(got, want),
                _ => panic!("顺序错"),
            }
        }
        assert!(matches!(bus.try_recv(), Err(TryRecvError::Empty)));
    }
}
