//! 会话 UI 的纯数据模型（从 `state/ui.rs` 抽离）。

/// 搜索页签。属于会话 UI，不落盘。
#[derive(Copy, Clone, Debug, PartialEq, Eq)]
pub(crate) enum SearchTab {
    All,
    Shows,
    Episodes,
    CurrentDoc,
    Library,
}

/// 需要用户确认的破坏性操作。只存参数，真正执行在 `app/confirm.rs`。
#[derive(Clone, PartialEq, Debug)]
pub enum ConfirmAction {
    ClearHistory,
    ClearQueue,
    ClearInbox,
    ClearLocalFiles,
    ClearStudyCache,
    RemoveModel(String),
    RemoveSubscription(String),
    RevokePlugin(String, String),
    ClearLocalData,
    /// 音频已下载到本机、但没有现成文字稿：询问是否立即跑本机整集转写。
    /// `fetch_failed` 表示 feed 本来有文字稿地址，只是公开稿拉取失败。
    TranscribeAfterDownload {
        id: String,
        fetch_failed: bool,
    },
}

/// 可在提示条上直接撤销的轻量操作（会话级，不落盘）。
#[derive(Clone, Debug, PartialEq)]
pub enum UndoAction {
    /// 取消收藏某集（撤销 = 重新收藏）
    FavEpisode { id: String },
    /// 从历史移除一条播放进度（撤销 = 写回进度）
    HistoryProgress { id: String, pos: f32 },
    /// 自动跳过广告 / 广告章节（撤销 = 回到起点，并让这段在本集内不再被自动跳过）
    AdSkip { start: f32, end: f32 },
    /// 「标记此刻」（撤销 = 删掉刚收进摘录本的那一条）
    ExcerptNew { id: String },
}

/// 查词面板的一次会话（真壳 `#wordPanel` + `wordCurrent`）。
/// `at` 是这个词在时间轴上的起点，有值时标题行给一个「本词 12:45」胶囊，点了跳播。
#[derive(Clone, Debug, PartialEq)]
pub struct WordPanel {
    pub word: String,
    pub at: Option<f64>,
    pub state: WordState,
}

#[derive(Clone, Debug, PartialEq)]
pub enum WordState {
    Loading,
    Ready(crate::word::Entry),
    Failed(String),
}

/// Folia 海报墙「安静的外壳」：侧栏 / 搜索药丸静置 10s 自动收起，鼠标靠近左缘或顶部再展开
/// （真壳 `bindFoliaQuietChrome`）。动画进度 0..1 由主 tick 按真实时间推进。
#[derive(Default)]
pub struct ChromeIdle {
    pub(crate) seen: bool,
    pub(crate) last_activity: Option<std::time::Instant>,
    pub(crate) nav_idle: bool,
    pub(crate) search_idle: bool,
    pub(crate) nav_hover: bool,
    /// 键盘唤出侧栏后的保留截止时间：墙页（首页/节目页）侧栏默认收起，
    /// 键盘唤出后仍保留 10s，保证不靠指针也能到达（键盘可达性）。
    pub(crate) nav_key_until: Option<std::time::Instant>,
    pub(crate) search_hover: bool,
    pub(crate) rail_hint: bool,
    pub(crate) nav_hide: f32,
    pub(crate) nav_anim: Option<(std::time::Instant, f32, f32, u32)>,
    pub(crate) search_hide: f32,
    pub(crate) search_anim: Option<(std::time::Instant, f32, f32, u32)>,
    pub(crate) rail_alpha: f32,
    pub(crate) rail_anim: Option<(std::time::Instant, f32, f32, u32)>,
}

/// `#studySheet` 的六个视图，顺序与真壳 tab 一致。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum StudyView {
    Card,
    Episode,
    Ask,
    Review,
    Practice,
    Vocab,
}

impl StudyView {
    pub const ALL: [StudyView; 6] = [
        StudyView::Card,
        StudyView::Episode,
        StudyView::Ask,
        StudyView::Review,
        StudyView::Practice,
        StudyView::Vocab,
    ];

    /// tab 文案（真壳 `data-study-view` 的按钮文字）
    pub fn label(self) -> &'static str {
        match self {
            StudyView::Card => "当前句",
            StudyView::Episode => "整集",
            StudyView::Ask => "问答",
            StudyView::Review => "复习",
            StudyView::Practice => "练习",
            StudyView::Vocab => "生词本",
        }
    }

    /// URL/环境变量里用的短名（`MYT_STUDY=review`）
    pub fn key(self) -> &'static str {
        match self {
            StudyView::Card => "card",
            StudyView::Episode => "episode",
            StudyView::Ask => "ask",
            StudyView::Review => "review",
            StudyView::Practice => "practice",
            StudyView::Vocab => "vocab",
        }
    }

    pub fn from_key(s: &str) -> Option<StudyView> {
        StudyView::ALL.into_iter().find(|v| v.key() == s)
    }
}

/// 学英语浮层的一次会话。
///
/// 真壳默认落在「当前句」（`studyView` 初值 `card`），但那一屏的内容全靠 AI 分析；
/// 这里先把默认落在「生词本」——本机已经能完整跑通的一屏，AI 分析接上后再改回 `card`。
#[derive(Clone, Debug, PartialEq)]
pub struct StudySheet {
    pub open: bool,
    pub view: StudyView,
    /// 复习视图：点了「显示答案」才展开释义与四档评分（真壳 `studyReviewRevealed`）
    pub reveal: bool,
    /// 当前句视图：隐藏译文（真壳 `studyHideZh`）
    pub hide_zh: bool,
    /// 复读区间：`(start, end, 剩余次数)`，tick 里到 `end` 就重头或停
    /// （真壳 `studyRuntime.playRange(start, end, loops)` + `audioTick` 的 loop 分支）
    pub loop_range: Option<(f32, f32, u8)>,
    /// 待落点：音频线程还没真正起播时 `seek` 会被丢掉（首次出声要 4–9 秒），
    /// 所以先把目标记下来，等 `playing` 起来的第一帧再跳到 `start`。
    pub loop_armed: Option<f32>,
}

impl Default for StudySheet {
    fn default() -> Self {
        Self {
            open: false,
            view: StudyView::Vocab,
            reveal: false,
            hide_zh: false,
            loop_range: None,
            loop_armed: None,
        }
    }
}

/// 练习类型（真壳 `data-study-ex="cloze" / "dictation"`）。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum PracticeKind {
    Cloze,
    Dictation,
}

/// 逐句练习的一件事（真壳 `studyExercise`）。`kind == None` 就是「还没点开始」的
/// 选择态：两个大按钮 + 一句说明。
#[derive(Clone, Debug, Default)]
pub struct Practice {
    pub kind: Option<PracticeKind>,
    /// 出题时的那一句（`epId:ci`）：换句即视为没开始，和真壳按 key 重建同一口径
    pub key: String,
    /// 被挖掉的词（填空的正确答案）
    pub target: String,
    /// 挖空后的句子 / 听写时为空
    pub sentence: String,
    /// 听写的正确答案（整句）
    pub answer: String,
    pub input: String,
    pub checked: bool,
    pub correct: bool,
    /// 听写正确率（0–100）
    pub pct: u32,
    /// 「显示答案」把整屏换成答案页（真壳 `studyCheckExercise(true)`）
    pub show: bool,
    /// 播到这一秒就自动停：听本句用（真壳 `studyRuntime.playRange` 的 loop 收尾）
    pub stop_at: Option<f32>,
}

/// 当前句分析的一格（真壳 `studyCache[key]` + 「分析中/失败」三态）。
///
/// `key` 是 `epId:ci:hash(句子)`：换句就换 key，旧结果自然作废，不做手动清缓存。
#[derive(Clone, Debug, Default)]
pub struct AiCard {
    pub key: String,
    pub busy: bool,
    pub error: Option<String>,
    pub data: Option<mt_core::study_ai::Current>,
}

impl AiCard {
    /// 当前 key 命中缓存才算「有结果」（真壳 `const cached = studyCache[key]`）。
    pub fn at(&self, key: &str) -> Option<&mt_core::study_ai::Current> {
        if self.key == key {
            self.data.as_ref()
        } else {
            None
        }
    }
}

/// 问答的一轮。`a` 为空且 `busy` 为假表示失败（看 `error`）。
#[derive(Clone, Debug, Default)]
pub struct AskTurn {
    pub q: String,
    pub a: String,
    pub cites: Vec<u32>,
    pub busy: bool,
    pub error: Option<String>,
}

/// 问答面板：输入框 + 历史（真壳 `#studyAskLog`，只在会话内）。
#[derive(Clone, Debug, Default)]
pub struct AskBoard {
    /// 这份线程属于哪一集（切集时从存档换一份）。
    pub ep: String,
    pub input: String,
    pub turns: Vec<AskTurn>,
}

/// 整集总结的一格（真壳 `studyCache['ep:' + id]`）。
#[derive(Clone, Debug, Default)]
pub struct AiEpisode {
    pub key: String,
    pub busy: bool,
    /// 断点：已经完成的块数 / 总块数（真壳 `ep:<id>:partial`）
    pub done: usize,
    pub total: usize,
    pub error: Option<String>,
    pub data: Option<mt_core::study_ai::Episode>,
}

impl AiEpisode {
    pub fn at(&self, key: &str) -> Option<&mt_core::study_ai::Episode> {
        if self.key == key {
            self.data.as_ref()
        } else {
            None
        }
    }
}

/// 一章 / 一句金句这类「一个动作一份列表」的结果（章节 `ch:<id>`、金句 `q:<id>`）。
#[derive(Clone, Debug)]
pub struct AiList<T> {
    pub key: String,
    pub busy: bool,
    /// 已经算完的块数 / 总块数
    pub done: usize,
    pub total: usize,
    pub error: Option<String>,
    pub data: Option<Vec<T>>,
}

impl<T> Default for AiList<T> {
    fn default() -> Self {
        Self {
            key: String::new(),
            busy: false,
            done: 0,
            total: 0,
            error: None,
            data: None,
        }
    }
}

impl<T> AiList<T> {
    pub fn at(&self, key: &str) -> Option<&Vec<T>> {
        if self.key == key {
            self.data.as_ref()
        } else {
            None
        }
    }
}

/// 单集页「AI 概览卡」的会话状态（缓存另存 study_store：`ov:<epId>`）。
#[derive(Clone, Debug, Default)]
pub struct OvCard {
    pub key: String,
    pub busy: bool,
    pub error: Option<String>,
    pub data: Option<mt_core::overview::Overview>,
}

/// AI 学英语里所有「需要打网络」的状态，集中一处，页面只读。
#[derive(Clone, Debug, Default)]
pub struct StudyAi {
    pub card: AiCard,
    pub ask: AskBoard,
    pub ep: AiEpisode,
    pub chapters: AiList<mt_core::study_ai::Chapter>,
    pub quotes: AiList<mt_core::study_ai::Quote>,
    /// 单集页「AI 识别广告」的会话状态（`key = "ads:<epId>"`；缓存另存 study_store）。
    pub ads: AiList<mt_core::adscan::AdRange>,
}

/// 金句卡预览（真壳 `#quoteCardWrap`）：生成后先看，再决定下载 / 复制文字。
///
/// 会话内状态，不进存档：`path` 是预览用的 PNG 缓存路径。
#[derive(Clone, Debug)]
pub struct QuoteCard {
    pub path: std::path::PathBuf,
    /// 「复制文字」要写进剪贴板的成品文本（真壳 `cue.text / cue.zh / — 节目 · 集 · 时间`）
    pub text: String,
    /// 标题行：`MM:SS · 节目名`
    pub stamp: String,
    /// 下载用的文件名（`myt-quote-<秒>.png`）
    pub stem: String,
}

/// 发现页「播客详情」浮层：先展示榜单档案里的节目资料，再异步补 RSS 的最新单集。
/// 不写订阅库，关闭即丢弃（要保留就点「订阅」）。
#[derive(Clone, Debug, PartialEq)]
pub struct PodcastPreview {
    /// 归属键（archive show id / feed hash），后台回包按它丢弃过期结果。
    pub key: String,
    /// 封面缓存键（与列表行共用同一份已下载图）。
    pub art_key: String,
    pub name: String,
    pub author: String,
    pub genre: String,
    pub artwork: String,
    pub feed: String,
    pub episode_count: u32,
    /// 这份榜单档案里的上榜记录：`TIME · 2024 · 第 1 名`
    pub ranks: Vec<String>,
    pub status: PodcastPreviewStatus,
    /// 精确的订阅源状态（available / private / platform_only / feed_missing / feed_broken ...）
    pub feed_status: String,
    pub feed_status_note: String,
}

#[derive(Clone, Debug, PartialEq)]
pub enum PodcastPreviewStatus {
    Loading,
    Ready(Vec<PodcastPreviewEpisode>),
    Failed(String),
}

#[derive(Clone, Debug, PartialEq)]
pub struct PodcastPreviewEpisode {
    pub title: String,
    pub date: String,
    pub seconds: u32,
}

/// 结构化主题编辑器会话（桌面设置页「我的主题」）。
#[derive(Clone, Default)]
pub struct ThemeEditUi {
    /// 正在编辑的自定义主题 id；空表示未打开编辑器。
    pub id: String,
    /// 原始 theme.json 底稿（保留未在表单展开的声明）。
    pub base_json: String,
    /// 与 `mt_core::theme::THEME_EDIT_FIELDS` 一一对应的输入值。
    pub values: Vec<String>,
    pub error: String,
}

impl ThemeEditUi {
    pub fn begin(id: &str, json: &str) -> Self {
        let mut values = mt_core::theme::edit_values(json);
        values.resize(mt_core::theme::THEME_EDIT_FIELDS.len(), String::new());
        Self {
            id: id.to_string(),
            base_json: json.to_string(),
            values,
            error: String::new(),
        }
    }
    pub fn close(&mut self) {
        self.id.clear();
        self.base_json.clear();
        self.values.clear();
        self.error.clear();
    }
    pub fn field(&self, i: usize) -> &String {
        static EMPTY: std::sync::OnceLock<String> = std::sync::OnceLock::new();
        self.values
            .get(i)
            .unwrap_or_else(|| EMPTY.get_or_init(String::new))
    }
    pub fn field_mut(&mut self, i: usize) -> &mut String {
        if self.values.len() < mt_core::theme::THEME_EDIT_FIELDS.len() {
            self.values
                .resize(mt_core::theme::THEME_EDIT_FIELDS.len(), String::new());
        }
        &mut self.values[i]
    }
}
