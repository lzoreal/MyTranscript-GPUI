//! 真文本输入框：按 gpui 官方 `EntityInputHandler` + `ElementInputHandler` 实现，
//! 走系统输入法（含中文）、系统剪贴板、退格/方向键，全部由平台送到当前聚焦字段。

use gpui::{
    App, Bounds, Context, Div, ElementInputHandler, EntityInputHandler, Font, Hsla,
    InteractiveElement, MouseButton, ParentElement, Pixels, Point, Styled, TextAlign,
    TextInputConfiguration, TextRun, UTF16Selection, Window, canvas, div, fill, point, px, size,
};

use std::cell::Cell;
use std::rc::Rc;

use crate::app::AppState;
use crate::theme::Palette;

mod geom;
mod ime;
mod input;
mod keys;
mod text;

/// 上一帧是否已把输入框的 handler 交给平台（只给日志去抖用：挂上/摘掉各打一行）。
static PAINT_ON: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

pub(crate) use geom::{FS, Geom, LH};

pub use text::*;

/// 所有可编辑字段。官方设置页里的文本框 / 文本域都在这里。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Field {
    AiKey,
    AiBase,
    AiModel,
    /// 自动翻译：接口地址 / Key / 模型（Azure 与 OpenAI 兼容用）
    TrEndpoint,
    TrKey,
    TrRegion,
    TrModel,
    Proxy,
    Css,
    Html,
    Region,
    /// 外观与主题：主题名称（存成网格卡片时用）
    ThemeName,
    /// 外观与主题：手机 CSS（官方只给手机版式用）
    ThemeMobile,
    /// 外观与主题：主题归档加密密码（仅本次会话）
    ThemeArchivePassword,
    /// 「添加 RSS」浮层里的 feed 地址（真输入框，订阅时真去拉）
    FeedUrl,
    /// 发现页「在线搜索」的关键词（走 Apple 目录）
    DiscQ,
    /// 电台页搜索关键词（走 radio-browser 目录）
    RadioQ,
    /// 电台在播歌曲歌词手动搜索关键词（LRCLIB）
    LyricQ,
    /// 「添加直播流」的台名 / 流地址（真壳是我电台 tab 里的内联表单）
    StName,
    StUrl,
    /// 笔记标题 / 正文（复用同一套 IME + 选区实现）
    NoteTitle,
    NoteBody,
    /// 精听第 4 步：一句话复述（保存进本集笔记）
    IntNote,
    /// 「加入播放列表」浮层里的新列表名
    PlaylistName,
    /// AI 学英语 › 练习：填空 / 听写的作答框
    StudyAnswer,
    /// AI 学英语 › 问答的输入框（真壳 `#studyAskInput`）
    AskInput,
    /// 下载管理页的过滤框（真壳 `#downloadsFilter`）
    DlQ,
    /// 播客库搜索框（真壳 `#libraryFilter`）
    LibraryQ,
    /// 单集页「本集问答」的提问框（真壳 `.ask-input`）
    AskQ,
    /// 本集文字稿查找栏（真壳 `#findInput`）
    FindQ,
    /// 剧集抽屉搜索框（真壳 `#drawer` 搜索）
    DrawerQ,
    /// 收藏页搜索框
    FavQ,
    /// 历史页搜索框
    HistQ,
    /// 设置-模块开关搜索框
    ModQ,
    /// 阅读页说话人自定义改名的输入框
    SpeakerRename,
    /// 智能规则改名输入框
    RuleName,
    /// 播客库节目分组改名输入框
    GroupName,
    /// 音源页搜索框（搜索插件化音乐 / 有声书）
    AudioQ,
    /// 搜索页（统一检索台）的关键词输入框
    SearchQ,
    /// 结构化主题编辑器字段（下标对应 `mt_core::theme::THEME_EDIT_FIELDS`）。
    ThemeField(u8),
}

impl Field {
    pub fn key(self) -> &'static str {
        match self {
            Field::AiKey => "ai_key",
            Field::AiBase => "ai_base",
            Field::AiModel => "ai_model",
            Field::TrEndpoint => "tr_endpoint",
            Field::TrKey => "tr_key",
            Field::TrRegion => "tr_region",
            Field::TrModel => "tr_model",
            Field::Proxy => "proxy",
            Field::Css => "css",
            Field::Html => "html",
            Field::Region => "region",
            Field::ThemeName => "theme_name",
            Field::ThemeMobile => "theme_mobile",
            Field::ThemeArchivePassword => "theme_archive_password",
            Field::FeedUrl => "feed_url",
            Field::DiscQ => "disc_q",
            Field::RadioQ => "radio_q",
            Field::LyricQ => "lyric_q",
            Field::StName => "st_name",
            Field::StUrl => "st_url",
            Field::NoteTitle => "note_title",
            Field::NoteBody => "note_body",
            Field::IntNote => "intensive_note",
            Field::PlaylistName => "pl_name",
            Field::StudyAnswer => "study_answer",
            Field::AskInput => "ask_input",
            Field::DlQ => "dl_q",
            Field::LibraryQ => "library_q",
            Field::AskQ => "ask_q",
            Field::FindQ => "find_q",
            Field::DrawerQ => "drawer_q",
            Field::FavQ => "fav_q",
            Field::HistQ => "hist_q",
            Field::ModQ => "mod_q",
            Field::SpeakerRename => "spk_name",
            Field::RuleName => "rule_name",
            Field::GroupName => "group_name",
            Field::AudioQ => "audio_q",
            Field::SearchQ => "search_q",
            Field::ThemeField(i) => mt_core::theme::THEME_EDIT_FIELDS
                .get(i as usize)
                .map(|f| f.path)
                .unwrap_or("theme_field"),
        }
    }
    pub fn placeholder(self) -> &'static str {
        match self {
            Field::AiKey => "sk-…",
            Field::AiBase => "https://api.openai.com/v1",
            Field::AiModel => "gpt-4o-mini / whisper-1",
            Field::TrEndpoint => "https://api.openai.com/v1",
            Field::TrKey => "sk-...",
            Field::TrRegion => "eastasia",
            Field::TrModel => "gpt-4o-mini",
            Field::Proxy => "http://127.0.0.1:7890",
            Field::Css => "--accent: #7c5cff;\n--bg: #0e0b16;",
            Field::Html => "<p>首页底部的自定义区块</p>",
            Field::Region => "{ \"catalog.order\": [] }",
            Field::ThemeName => "我的主题（留空自动编号）",
            Field::ThemeMobile => ":root{\n  --accent:#8fb3ff;\n  --surface-1:#141821;\n}",
            Field::ThemeArchivePassword => "留空不加密",
            Field::FeedUrl => "https://example.com/feed.xml",
            Field::DiscQ => "搜索全网播客并订阅，例如 SmartLess、design…",
            Field::RadioQ => "搜电台名，比如 BBC、爵士…",
            Field::LyricQ => "搜歌名、艺人或歌词…",
            Field::StName => "台名，比如 我的爵士台",
            Field::StUrl => "https://example.com/stream.mp3",
            Field::NoteTitle => "给这条笔记起个标题…",
            Field::NoteBody => "记录这段播客里的观点、摘录或想法…",
            Field::IntNote => "用一句话复述这一集，保存后进本集笔记…",
            Field::PlaylistName => "新列表名，例如「通勤」「睡前」",
            Field::StudyAnswer => "填入被挖掉的词",
            Field::AskInput => "例如：这集说的三个方法是什么？",
            Field::DlQ => "搜索节目或单集…",
            Field::LibraryQ => "在我的播客中搜索…",
            Field::AskQ => "问问这一集的内容…",
            Field::FindQ => "在本集文字稿里搜…",
            Field::DrawerQ => "搜索集号或标题…",
            Field::FavQ => "在收藏中搜索标题或节目…",
            Field::HistQ => "在历史中搜索标题或节目…",
            Field::ModQ => "搜索模块…",
            Field::SpeakerRename => "例如：主持人 小明",
            Field::RuleName => "例如：通勤精选",
            Field::GroupName => "例如：必听节目",
            Field::AudioQ => "搜索音乐或有声书…",
            Field::SearchQ => "在我的播客、单集中搜索…",
            Field::ThemeField(i) => mt_core::theme::THEME_EDIT_FIELDS
                .get(i as usize)
                .map(|f| f.placeholder)
                .unwrap_or(""),
        }
    }
    /// 直接当搜索框用：不套设置页那种「标题 + 副标 + 分隔线」的外壳。
    fn inline(self) -> bool {
        matches!(
            self,
            Field::DiscQ
                | Field::RadioQ
                | Field::LyricQ
                | Field::StName
                | Field::StUrl
                | Field::StudyAnswer
                | Field::AskInput
                | Field::DlQ
                | Field::LibraryQ
                | Field::AskQ
                | Field::FindQ
                | Field::DrawerQ
                | Field::FavQ
                | Field::HistQ
                | Field::ModQ
                | Field::SpeakerRename
                | Field::RuleName
                | Field::GroupName
                | Field::AudioQ
                | Field::SearchQ
        )
    }

    /// 密码类字段：界面只画掩码，永不回显明文，也禁止选中/查看原值。
    pub fn secret(self) -> bool {
        matches!(
            self,
            Field::AiKey | Field::TrKey | Field::ThemeArchivePassword
        )
    }
    fn tall(self) -> bool {
        matches!(
            self,
            Field::Css
                | Field::Html
                | Field::Region
                | Field::ThemeMobile
                | Field::NoteBody
                | Field::IntNote
        )
    }
    /// 反查（截图/自动化用 `MYT_FIELD=ai_base` 指定聚焦字段）。
    pub fn from_key(key: &str) -> Option<Field> {
        [
            Field::AiKey,
            Field::AiBase,
            Field::AiModel,
            Field::TrEndpoint,
            Field::TrKey,
            Field::TrRegion,
            Field::TrModel,
            Field::Proxy,
            Field::Css,
            Field::Html,
            Field::Region,
            Field::ThemeName,
            Field::ThemeMobile,
            Field::ThemeArchivePassword,
            Field::FeedUrl,
            Field::DiscQ,
            Field::RadioQ,
            Field::LyricQ,
            Field::StName,
            Field::StUrl,
            Field::NoteTitle,
            Field::NoteBody,
            Field::IntNote,
            Field::StudyAnswer,
            Field::AskInput,
            Field::DlQ,
            Field::LibraryQ,
            Field::AskQ,
            Field::FindQ,
            Field::DrawerQ,
            Field::FavQ,
            Field::HistQ,
            Field::ModQ,
            Field::SpeakerRename,
            Field::RuleName,
            Field::GroupName,
            Field::AudioQ,
            Field::SearchQ,
        ]
        .into_iter()
        .find(|f| f.key() == key)
        .or_else(|| {
            mt_core::theme::THEME_EDIT_FIELDS
                .iter()
                .enumerate()
                .find(|(_, f)| f.path == key)
                .map(|(i, _)| Field::ThemeField(i as u8))
        })
    }
}

pub fn utf16_len(s: &str) -> usize {
    s.chars().map(|c| c.len_utf16()).sum()
}

/// 机密字段的界面掩码：与原文等字符数的圆点，明文永不出现在界面/剪贴板/日志里。
pub(crate) fn mask_secret(s: &str) -> String {
    "•".repeat(s.chars().count())
}

/// UTF-16 下标 → 字节下标（越界收敛到末尾）。
pub(crate) fn byte_at(s: &str, mut i: usize) -> usize {
    let mut acc = 0;
    for (b, c) in s.char_indices() {
        if acc >= i {
            return b;
        }
        acc += c.len_utf16();
        if acc > i {
            // 落在代理对中间：退回该字符起点
            return b;
        }
    }
    let _ = &mut i;
    s.len()
}

impl AppState {
    pub fn field_value(&self, f: Field) -> &String {
        match f {
            Field::AiKey => self.prefs.ai_key(),
            Field::AiBase => self.prefs.ai_base(),
            Field::AiModel => self.prefs.ai_model(),
            Field::TrEndpoint => self.prefs.tr_endpoint(),
            Field::TrKey => self.prefs.tr_key(),
            Field::TrRegion => self.prefs.tr_region(),
            Field::TrModel => self.prefs.tr_model(),
            Field::Proxy => self.prefs.proxy(),
            Field::Css => self.prefs.css_override(),
            Field::Html => self.prefs.html_override(),
            Field::Region => self.prefs.region_json(),
            Field::ThemeName => self.prefs.theme_name(),
            Field::ThemeMobile => self.prefs.theme_mobile(),
            Field::ThemeArchivePassword => self.ui.theme_archive_password(),
            Field::FeedUrl => self.ui.feed_url(),
            Field::DiscQ => self.ui.disc_q(),
            Field::RadioQ => self.library.radio_q(),
            Field::LyricQ => self.ui.lyrics_q(),
            Field::StName => self.ui.st_name(),
            Field::StUrl => self.ui.st_url(),
            Field::NoteTitle => self.ui.note_title(),
            Field::NoteBody => self.ui.note_body(),
            Field::IntNote => self.library.intensive_note(),
            Field::PlaylistName => self.ui.pl_name(),
            Field::StudyAnswer => &self.ui.practice().input,
            Field::AskInput => &self.ui.study_ai().ask.input,
            Field::DlQ => self.ui.dl_q(),
            Field::LibraryQ => self.ui.library_q(),
            Field::AskQ => self.ui.ask_input(),
            Field::FindQ => self.ui.find_q(),
            Field::DrawerQ => self.ui.drawer_q(),
            Field::FavQ => self.ui.fav_q(),
            Field::HistQ => self.ui.hist_q(),
            Field::ModQ => self.ui.mod_q(),
            Field::SpeakerRename => self.ui.spk_draft(),
            Field::RuleName => self.ui.rule_draft(),
            Field::GroupName => self.ui.group_draft(),
            Field::AudioQ => &self.ui.audio().query,
            Field::SearchQ => self.ui.query(),
            Field::ThemeField(i) => self.ui.theme_field(i as usize),
        }
    }

    pub fn field_mut(&mut self, f: Field) -> &mut String {
        match f {
            Field::AiKey => self.prefs.ai_key_mut(),
            Field::AiBase => self.prefs.ai_base_mut(),
            Field::AiModel => self.prefs.ai_model_mut(),
            Field::TrEndpoint => self.prefs.tr_endpoint_mut(),
            Field::TrKey => self.prefs.tr_key_mut(),
            Field::TrRegion => self.prefs.tr_region_mut(),
            Field::TrModel => self.prefs.tr_model_mut(),
            Field::Proxy => self.prefs.proxy_mut(),
            Field::Css => self.prefs.css_override_mut(),
            Field::Html => self.prefs.html_override_mut(),
            Field::Region => self.prefs.region_json_mut(),
            Field::ThemeName => self.prefs.theme_name_mut(),
            Field::ThemeMobile => self.prefs.theme_mobile_mut(),
            Field::ThemeArchivePassword => self.ui.theme_archive_password_mut(),
            Field::FeedUrl => self.ui.feed_url_mut(),
            Field::DiscQ => self.ui.disc_q_mut(),
            Field::RadioQ => self.library.radio_q_mut(),
            Field::LyricQ => self.ui.lyrics_q_mut(),
            Field::StName => self.ui.st_name_mut(),
            Field::StUrl => self.ui.st_url_mut(),
            Field::NoteTitle => self.ui.note_title_mut(),
            Field::NoteBody => self.ui.note_body_mut(),
            Field::IntNote => self.library.intensive_note_mut(),
            Field::PlaylistName => self.ui.pl_name_mut(),
            Field::StudyAnswer => &mut self.ui.practice_mut().input,
            Field::AskInput => &mut self.ui.study_ai_mut().ask.input,
            Field::DlQ => self.ui.dl_q_mut(),
            Field::LibraryQ => self.ui.library_q_mut(),
            Field::AskQ => self.ui.ask_input_mut(),
            Field::FindQ => self.ui.find_q_mut(),
            Field::DrawerQ => self.ui.drawer_q_mut(),
            Field::FavQ => self.ui.fav_q_mut(),
            Field::HistQ => self.ui.hist_q_mut(),
            Field::ModQ => self.ui.mod_q_mut(),
            Field::SpeakerRename => self.ui.spk_draft_mut(),
            Field::RuleName => self.ui.rule_draft_mut(),
            Field::GroupName => self.ui.group_draft_mut(),
            Field::AudioQ => &mut self.ui.audio_mut().query,
            Field::SearchQ => self.ui.query_mut(),
            Field::ThemeField(i) => self.ui.theme_field_mut(i as usize),
        }
    }

    /// 长内容跟光标：用最近一次绘制的框宽重排，把光标行夹进可视区。
    /// 只对多行字段生效；单行永远滚 0。
    pub fn sync_field_scroll(&mut self, window: &Window) {
        let (Some(f), Some((w, h))) = (self.ui.field_focus(), self.ui.field_box()) else {
            return;
        };
        if !f.tall() {
            *self.ui.field_scroll_mut() = 0.;
            return;
        }
        let value = self.field_value(f).clone();
        let wrap = (w - 18.).max(24.);
        let g = Geom::build(window, &value, "Consolas", gpui::black(), wrap);
        let caret = g.pos_of(byte_at(&value, self.ui.field_sel().1)).y.as_f32();
        let vis = (h - 16.).max(LH);
        let max = (g.height - vis).max(0.);
        let mut sc = self.ui.field_scroll().clamp(0., max);
        if caret + LH - sc > vis {
            sc = caret + LH - vis;
        }
        if caret - sc < 0. {
            sc = caret;
        }
        *self.ui.field_scroll_mut() = sc.clamp(0., max);
    }
}
