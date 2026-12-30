//! 主题领域模型（schema v1）：纯数据结构，不碰 UI / IO。
//!
//! - [`ThemeSpec`] 是主题文件（`theme.json`）的完整声明：亮/暗颜色令牌、形状/字体与外壳骨架；
//! - 解析器把稀疏令牌补全为 [`ResolvedTokens`]（派生文字层级、描边、`on_accent` 等），
//!   渲染层只读解析结果，不再自己猜默认值；
//! - [`ThemeSpec::validate`] 收齐字段错误与对比度警告，供 CLI / 设置页 / agent 共用；
//! - 旧版单槽 `css_override` 通过 [`ThemeSpec::from_legacy`] 迁成正式主题。

mod a11y;
pub mod archive;
mod color;
mod editor;
mod extras;
mod library;
mod schema;
mod spec;
mod style;
#[cfg(test)]
mod tests;
mod tokens;

pub use a11y::{
    AccessibilityOptions, FONT_SCALE_MAX, FONT_SCALE_MIN, clamp_font_scale, scale_px,
};
pub use archive::{
    ARCHIVE_FORMAT, ArchiveError, BundleManifest, BundleThemeRef, ENVELOPE_FORMAT, Envelope,
    ThemeArchive, ThemeArchiveEntry, b64_decode, b64_encode, decrypt_envelope, encrypt_envelope,
    encrypt_envelope_with, read_archive_text, text_looks_encrypted, theme_json_is_readonly,
    write_archive_text,
};
pub use color::Color;
pub use editor::{EditKind, THEME_EDIT_FIELDS, ThemeEditField, apply_edit, edit_values};
pub use extras::{
    AssetKind, BackgroundFit, BackgroundLayer, EffectKind, FontRole, NineSlice, RECIPE_SLOTS,
    Recipe, SurfaceRole, ThemeAsset, ThemeBackground, ThemeEffects, ThemeRecipes,
};
pub use library::{ThemeAssetUsage, ThemeLibrary, ThemeMix, ThemeSchedule};
pub use schema::json_schema;
pub use spec::{ContrastFix, LEGACY_CSS_VARS, ThemeSpec, parse_color, parse_legacy_css};
pub use style::{
    LyricAlign, LyricEffect, LyricHighlight, LyricLayout, LyricSizes, LyricStyleSpec,
    PlayerBackgroundMode, PlayerControl, PlayerCoverStyle, PlayerPaletteMode,
    PlayerProgressStyle, PlayerStyleArchetype, PlayerStyleSpec,
};
pub use tokens::{COLOR_FIELDS, REQUIRED_FIELDS, ResolvedTokens, ThemeTokens, tokens_for_mode};

use serde::{Deserialize, Serialize};
use std::fmt;

/// 当前主题文件格式版本。schema 2 新增可选 `player_style` / `lyric_style`。
pub const SCHEMA: u32 = 2;
/// 仍受支持的最旧主题格式版本（schema 1 缺少 v2 字段时按默认值解析）。
pub const MIN_SCHEMA: u32 = 1;

/// 校验/解析是否接受该主题格式版本。
pub fn schema_supported(version: u32) -> bool {
    (MIN_SCHEMA..=SCHEMA).contains(&version)
}

/// 亮 / 暗模式（只表达主题里选哪套令牌，不表达系统主题）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum ThemeMode {
    #[default]
    Light,
    Dark,
}

impl ThemeMode {
    pub fn key(self) -> &'static str {
        match self {
            Self::Light => "light",
            Self::Dark => "dark",
        }
    }

    pub fn is_dark(self) -> bool {
        matches!(self, Self::Dark)
    }
}

/// 外壳骨架：左侧栏或顶部横栏。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum Shell {
    #[default]
    Side,
    Top,
}

/// 首页骨架：同一套颜色可换完全不同结构的首页。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum HomeArchetype {
    /// 模块化账本：大标题 + 可编排分区（默认）。
    #[default]
    Ledger,
    /// 报纸头版式多栏。
    Editorial,
    /// 货架式封面墙。
    Shelf,
    /// 三栏播控台。
    Console,
    /// 大字号聚焦主推。
    Spotlight,
    /// 终端式高密度列表。
    Terminal,
    /// 玻璃卡片仪表盘。
    Glass,
}

impl HomeArchetype {
    pub const ALL: [HomeArchetype; 7] = [
        HomeArchetype::Ledger,
        HomeArchetype::Editorial,
        HomeArchetype::Shelf,
        HomeArchetype::Console,
        HomeArchetype::Spotlight,
        HomeArchetype::Terminal,
        HomeArchetype::Glass,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Ledger => "ledger",
            Self::Editorial => "editorial",
            Self::Shelf => "shelf",
            Self::Console => "console",
            Self::Spotlight => "spotlight",
            Self::Terminal => "terminal",
            Self::Glass => "glass",
        }
    }
}

/// 资料库骨架。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum LibraryArchetype {
    /// 模块化卡片网格：筛选/分组/节目/最新单集（默认）。
    #[default]
    Grid,
    /// 索引栏 + 密集行列表。
    List,
    /// 播控台三栏资料库。
    Console,
    /// 大字号主推卡片。
    Spotlight,
    /// 终端式目录树。
    Terminal,
    /// 玻璃卡片墙。
    Glass,
}

impl LibraryArchetype {
    pub const ALL: [LibraryArchetype; 6] = [
        LibraryArchetype::Grid,
        LibraryArchetype::List,
        LibraryArchetype::Console,
        LibraryArchetype::Spotlight,
        LibraryArchetype::Terminal,
        LibraryArchetype::Glass,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Grid => "grid",
            Self::List => "list",
            Self::Console => "console",
            Self::Spotlight => "spotlight",
            Self::Terminal => "terminal",
            Self::Glass => "glass",
        }
    }
}

/// 播放器骨架。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum PlayerArchetype {
    /// 贴底播放器条 + 文字稿条（默认）。
    #[default]
    Dock,
    /// 居中舞台：大封面 + 大标题 + 大控制。
    Stage,
    /// 左右分栏：左封面信息 + 右文字稿/队列预览。
    Split,
    /// 极简窄卡：小封面 + 单行进度 + 运输键。
    Minimal,
}

impl PlayerArchetype {
    pub const ALL: [PlayerArchetype; 4] = [
        PlayerArchetype::Dock,
        PlayerArchetype::Stage,
        PlayerArchetype::Split,
        PlayerArchetype::Minimal,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Dock => "dock",
            Self::Stage => "stage",
            Self::Split => "split",
            Self::Minimal => "minimal",
        }
    }
}

/// 文字稿（阅读）页骨架。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum TranscriptArchetype {
    /// 居中通栏逐句稿（默认）。
    #[default]
    Flow,
    /// 左侧信息/大纲栏 + 右侧正文。
    Split,
    /// 窄栏大字专注模式。
    Focus,
    /// 纸页卡片：内嵌带边框的文稿页。
    Paper,
}

impl TranscriptArchetype {
    pub const ALL: [TranscriptArchetype; 4] = [
        TranscriptArchetype::Flow,
        TranscriptArchetype::Split,
        TranscriptArchetype::Focus,
        TranscriptArchetype::Paper,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Flow => "flow",
            Self::Split => "split",
            Self::Focus => "focus",
            Self::Paper => "paper",
        }
    }
}

/// 设置页骨架。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum SettingsArchetype {
    /// 左侧菜单 + 右侧面板（默认）。
    #[default]
    Sidebar,
    /// 顶部标签条 + 通栏面板。
    Tabs,
    /// 顶部平铺卡片网格 + 下方面板。
    Cards,
}

impl SettingsArchetype {
    pub const ALL: [SettingsArchetype; 3] = [
        SettingsArchetype::Sidebar,
        SettingsArchetype::Tabs,
        SettingsArchetype::Cards,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Sidebar => "sidebar",
            Self::Tabs => "tabs",
            Self::Cards => "cards",
        }
    }
}

/// 首页可编排模块（`layout.home_modules` 的顺序即渲染顺序，缺省全开）。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum HomeModule {
    Hero,
    Search,
    Continue,
    Latest,
    Shows,
    Picks,
}

impl HomeModule {
    pub const ALL: [HomeModule; 6] = [
        HomeModule::Hero,
        HomeModule::Search,
        HomeModule::Continue,
        HomeModule::Latest,
        HomeModule::Shows,
        HomeModule::Picks,
    ];
}

/// 资料库可编排模块（`layout.library_modules` 的顺序即渲染顺序，缺省全开）。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum LibraryModule {
    Search,
    Tabs,
    Groups,
    Shows,
    Episodes,
}

impl LibraryModule {
    pub const ALL: [LibraryModule; 5] = [
        LibraryModule::Search,
        LibraryModule::Tabs,
        LibraryModule::Groups,
        LibraryModule::Shows,
        LibraryModule::Episodes,
    ];
}

fn default_home_modules() -> Vec<HomeModule> {
    HomeModule::ALL.to_vec()
}

fn default_library_modules() -> Vec<LibraryModule> {
    LibraryModule::ALL.to_vec()
}

/// 页面级骨架与模块编排。
///
/// 每个页面可以独立选骨架；`home_modules` / `library_modules` 决定模块化骨架里的
/// 分区顺序与显隐（省略时使用默认全集，顺序固定）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeLayout {
    #[serde(default)]
    pub shell: Shell,
    #[serde(default)]
    pub home: HomeArchetype,
    #[serde(default)]
    pub library: LibraryArchetype,
    #[serde(default)]
    pub player: PlayerArchetype,
    #[serde(default)]
    pub transcript: TranscriptArchetype,
    #[serde(default)]
    pub settings: SettingsArchetype,
    #[serde(default = "default_home_modules")]
    pub home_modules: Vec<HomeModule>,
    #[serde(default = "default_library_modules")]
    pub library_modules: Vec<LibraryModule>,
}

impl Default for ThemeLayout {
    fn default() -> Self {
        Self {
            shell: Shell::Side,
            home: HomeArchetype::Ledger,
            library: LibraryArchetype::Grid,
            player: PlayerArchetype::Dock,
            transcript: TranscriptArchetype::Flow,
            settings: SettingsArchetype::Sidebar,
            home_modules: default_home_modules(),
            library_modules: default_library_modules(),
        }
    }
}

/// 形状、材质、字体等非颜色令牌（亮暗共用）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeStyle {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub radius: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub card_radius: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub border_width: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shadow: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub blur: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub serif: Option<bool>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sharp: Option<bool>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font_ui: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font_body: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font_mono: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font_title: Option<String>,
    /// 卡片背景九宫格材质（引用 `assets` 里的图片）。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub card_background: Option<NineSlice>,
}

/// 解析后的形状/材质/字体令牌（缺省值已经补齐）。
#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct ResolvedStyle {
    pub radius: Option<f32>,
    pub card_radius: Option<f32>,
    pub border_width: f32,
    pub shadow: f32,
    pub blur: f32,
    pub serif: bool,
    pub sharp: bool,
    pub font_ui: String,
    pub font_body: String,
    pub font_mono: String,
    pub font_title: String,
}

/// 某套主题在某个模式下的最终解析结果。
#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct ResolvedTheme {
    pub id: String,
    pub name: String,
    pub mode: ThemeMode,
    pub dark: bool,
    pub tokens: ResolvedTokens,
    pub style: ResolvedStyle,
    pub layout: ThemeLayout,
    pub assets: Vec<ThemeAsset>,
    pub background: ThemeBackground,
    pub card_background: Option<NineSlice>,
    pub effects: ThemeEffects,
    pub recipes: ThemeRecipes,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub player_style: Option<PlayerStyleSpec>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub lyric_style: Option<LyricStyleSpec>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Severity {
    Error,
    Warning,
}

/// 校验问题：`field` 用点路径（`light.bg`、`style.radius`），空串表示整份文件。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Issue {
    pub severity: Severity,
    pub field: String,
    pub message: String,
}

impl Issue {
    pub fn error(field: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            severity: Severity::Error,
            field: field.into(),
            message: message.into(),
        }
    }

    pub fn warning(field: impl Into<String>, message: impl Into<String>) -> Self {
        Self {
            severity: Severity::Warning,
            field: field.into(),
            message: message.into(),
        }
    }

    pub fn is_error(&self) -> bool {
        self.severity == Severity::Error
    }
}

/// 校验/解析失败时携带的问题列表。
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ThemeError {
    pub issues: Vec<Issue>,
}

impl ThemeError {
    pub fn errors(issues: Vec<Issue>) -> Self {
        Self { issues }
    }
}

impl fmt::Display for ThemeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let text = self
            .issues
            .iter()
            .map(|i| {
                if i.field.is_empty() {
                    i.message.clone()
                } else {
                    format!("{}: {}", i.field, i.message)
                }
            })
            .collect::<Vec<_>>()
            .join("; ");
        f.write_str(&text)
    }
}

impl std::error::Error for ThemeError {}
