//! 状态分层的第三块：**会话 UI**（不落盘、随窗口销毁）。
//!
//! 页面/浮层/焦点/草稿/几何快照都在这里。判断标准：
//! **关窗再开就不该保留**的东西 → `Ui`；要保留 → `prefs` / `library`。

use gpui::{FocusHandle, ScrollHandle};

use crate::app::{Page, Sheet};
use crate::form::Field;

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

/// AI 学英语里所有「需要打网络」的状态，集中一处，页面只读。
#[derive(Clone, Debug, Default)]
pub struct StudyAi {
    pub card: AiCard,
    pub ask: AskBoard,
    pub ep: AiEpisode,
    pub chapters: AiList<mt_core::study_ai::Chapter>,
    pub quotes: AiList<mt_core::study_ai::Quote>,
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

pub struct Ui {
    // —— 路由与浮层 ——
    pub page: Page,
    pub sheet: Option<Sheet>,
    /// 动画世代：页面/浮层/toast 每次「换内容」自增，充当 `with_animation` 的 element id。
    /// 元素重新 mount 才重播一次入场动画；同一浮层开着期间不会反复播。
    pub page_gen: u64,
    pub page_last: Page,
    pub sheet_gen: u64,
    pub sheet_last: Option<Sheet>,
    pub toast_gen: u64,
    pub toast_last: Option<String>,
    pub player_open: bool,
    pub float_open: bool,
    pub tab: usize,
    pub set_sec: usize,
    pub toast: Option<String>,
    pub toast_hide_at: Option<std::time::Instant>,
    /// 摘录本「清空」的确认态（真壳 `confirm()`，我们画一个浮层）
    pub excerpt_clear_ask: bool,

    // —— 发现 / 搜索 / 电台的页内 tab ——
    pub disc_sort: u8,
    pub disc_sub: u8,
    pub disc_tab: u8,
    pub disc_cat: u8,
    pub disc_q: String,
    /// 下载管理页的过滤词（真壳 `#downloadsFilter`）
    pub dl_q: String,
    pub radio_tab: u8,
    pub search_tab: u8,
    pub query: String,
    pub search_hits: Vec<crate::feed::Hit>,
    pub searching: bool,
    pub search_err: Option<String>,
    pub t_first: bool,

    // —— 输入与焦点 ——
    pub field_focus: Option<Field>,
    /// 上一次同步到窗口的字段焦点：render 里据此补 `window.focus`（注入路径不走点击）
    pub field_focus_last: Option<Field>,
    pub field_sel: (usize, usize),
    pub field_box: Option<(f32, f32)>,
    pub field_rect: Option<(f32, f32, f32, f32)>,
    pub field_family: &'static str,
    pub field_marked: Option<(usize, usize)>,
    pub field_scroll: f32,
    pub field_anchor: usize,
    pub field_drag: Option<Field>,
    pub field_handle: FocusHandle,
    pub caret: usize,
    pub focus: FocusHandle,
    pub keys: FocusHandle,

    // —— 设置页下拉 ——
    pub sel_menu: Option<(u8, f32, f32)>,
    pub sel_rect: Option<(f32, f32, f32, f32)>,

    // —— 查词面板（真壳 `#wordPanel`）——
    pub word: Option<WordPanel>,
    /// AI 学英语浮层（真壳 `#studySheet`）。会话内状态：开合、当前视图、复习是否已揭晓。
    pub study: StudySheet,
    /// 逐句练习（填空 / 听写），不进存档
    pub practice: Practice,
    /// 当前句分析 / 问答 / 整集（模型侧状态，不进存档）
    pub study_ai: StudyAi,
    /// 单集页「本集问答」面板状态（真壳 ask 插件；不进存档，换集重置）
    pub ask: crate::app::ask::AskPanel,
    /// 「本集问答」输入框的文本
    pub ask_input: String,
    /// 金句卡预览浮层（真壳 `#quoteCardWrap`），不进存档
    pub quote_card: Option<QuoteCard>,

    // —— 草稿（笔记 / RSS / 列表 / 电台）——
    pub note_title: String,
    pub note_body: String,
    pub note_field: u8,
    pub note_show: String,
    pub note_show_open: bool,
    pub history_clear: bool,
    pub feed_url: String,
    pub pl_name: String,
    pub st_name: String,
    pub st_url: String,

    // —— 窗口几何 ——
    pub scroll: ScrollHandle,
    /// 阅读页文字稿的滚动句柄（跟随当前句，按锚点摆位）
    pub reader_scroll: ScrollHandle,
    /// 上一帧跟着滚过的句子下标：换句才认一次，别每帧抢用户的手动滚动
    pub reader_cue: Option<usize>,
    /// 待按锚点摆正的句子下标。首帧还没量过行几何，得等下一帧 `bounds_for_item`
    /// 有值了再落位；摆正后清空，避免和用户手动滚动打架。
    pub reader_anchor: Option<usize>,
    pub win_box: (f32, f32, f32, f32),
    pub narrow: bool,
    pub content_w: f32,
    pub page_w: f32,
}

impl Ui {
    pub fn new(cx: &mut gpui::App) -> Self {
        Self {
            page: Page::Home,
            sheet: None,
            page_gen: 0,
            page_last: Page::Home,
            sheet_gen: 0,
            sheet_last: None,
            toast_gen: 0,
            toast_last: None,
            player_open: false,
            float_open: false,
            tab: 0,
            set_sec: 0,
            toast: None,
            toast_hide_at: None,
            excerpt_clear_ask: false,

            disc_sort: 0,
            disc_sub: 0,
            disc_tab: 0,
            disc_cat: 0,
            disc_q: String::new(),
            dl_q: String::new(),
            radio_tab: 0,
            search_tab: 0,
            query: String::new(),
            search_hits: Vec::new(),
            searching: false,
            search_err: None,
            t_first: false,

            field_focus: None,
            field_focus_last: None,
            field_sel: (0, 0),
            field_box: None,
            field_rect: None,
            field_family: "Inter",
            field_marked: None,
            field_scroll: 0.,
            field_anchor: 0,
            field_drag: None,
            field_handle: cx.focus_handle(),
            caret: 0,
            focus: cx.focus_handle(),
            keys: cx.focus_handle(),

            sel_menu: None,
            sel_rect: None,
            word: None,
            study: StudySheet::default(),
            practice: Practice::default(),
            study_ai: StudyAi::default(),
            ask: crate::app::ask::AskPanel::default(),
            ask_input: String::new(),
            quote_card: None,

            note_title: String::new(),
            note_body: String::new(),
            note_field: 0,
            note_show: String::new(),
            note_show_open: false,
            history_clear: false,
            feed_url: String::new(),
            pl_name: String::new(),
            st_name: String::new(),
            st_url: String::new(),

            scroll: ScrollHandle::new(),
            reader_scroll: ScrollHandle::new(),
            reader_cue: None,
            reader_anchor: None,
            win_box: (0., 0., crate::layout::WIN_W, crate::layout::WIN_H),
            narrow: false,
            content_w: crate::layout::CONTENT_W,
            page_w: crate::layout::CONTENT_W,
        }
    }
}
