//! 播放器与歌词局部样式（schema v2 的可选顶层字段 `player_style` / `lyric_style`）。
//!
//! 全部是受约束的声明式枚举与数值：不携带用户脚本、CSS 或任意资源类型。
//! 颜色继续走主题令牌与 Recipe，资源只引用同一主题包里的 `image` / `font`。

use serde::{Deserialize, Serialize};

use super::Issue;

/// 播放器版式大类。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerStyleArchetype {
    #[default]
    Cover,
    Vinyl,
    Poster,
    Minimal,
}

impl PlayerStyleArchetype {
    pub const ALL: [Self; 4] = [Self::Cover, Self::Vinyl, Self::Poster, Self::Minimal];

    pub fn key(self) -> &'static str {
        match self {
            Self::Cover => "cover",
            Self::Vinyl => "vinyl",
            Self::Poster => "poster",
            Self::Minimal => "minimal",
        }
    }
}

/// 封面呈现方式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerCoverStyle {
    #[default]
    Square,
    Circle,
    Disc,
    Hidden,
}

impl PlayerCoverStyle {
    pub const ALL: [Self; 4] = [Self::Square, Self::Circle, Self::Disc, Self::Hidden];

    pub fn key(self) -> &'static str {
        match self {
            Self::Square => "square",
            Self::Circle => "circle",
            Self::Disc => "disc",
            Self::Hidden => "hidden",
        }
    }
}

/// 播放器控制按钮项（`controls` 数组按顺序组合）。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerControl {
    Prev,
    Play,
    Next,
    Shuffle,
    Repeat,
    Like,
    Queue,
}

impl PlayerControl {
    pub const ALL: [Self; 7] = [
        Self::Prev,
        Self::Play,
        Self::Next,
        Self::Shuffle,
        Self::Repeat,
        Self::Like,
        Self::Queue,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Prev => "prev",
            Self::Play => "play",
            Self::Next => "next",
            Self::Shuffle => "shuffle",
            Self::Repeat => "repeat",
            Self::Like => "like",
            Self::Queue => "queue",
        }
    }
}

/// 进度条样式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerProgressStyle {
    #[default]
    Line,
    Waveform,
    Segmented,
    Hidden,
}

impl PlayerProgressStyle {
    pub const ALL: [Self; 4] = [Self::Line, Self::Waveform, Self::Segmented, Self::Hidden];

    pub fn key(self) -> &'static str {
        match self {
            Self::Line => "line",
            Self::Waveform => "waveform",
            Self::Segmented => "segmented",
            Self::Hidden => "hidden",
        }
    }
}

/// 调色来源：跟随主题令牌，或从当前封面取主色（渲染层仍需经无障碍护栏）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerPaletteMode {
    #[default]
    Theme,
    Cover,
}

impl PlayerPaletteMode {
    pub const ALL: [Self; 2] = [Self::Theme, Self::Cover];

    pub fn key(self) -> &'static str {
        match self {
            Self::Theme => "theme",
            Self::Cover => "cover",
        }
    }
}

/// 播放器背景来源。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PlayerBackgroundMode {
    #[default]
    Theme,
    CoverBlur,
    /// 引用 `background_asset` 指向的图片资源。
    Asset,
}

impl PlayerBackgroundMode {
    pub const ALL: [Self; 3] = [Self::Theme, Self::CoverBlur, Self::Asset];

    pub fn key(self) -> &'static str {
        match self {
            Self::Theme => "theme",
            Self::CoverBlur => "cover_blur",
            Self::Asset => "asset",
        }
    }
}

fn default_player_controls() -> Vec<PlayerControl> {
    vec![PlayerControl::Prev, PlayerControl::Play, PlayerControl::Next]
}

/// 播放器局部样式。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct PlayerStyleSpec {
    #[serde(default)]
    pub archetype: PlayerStyleArchetype,
    #[serde(default)]
    pub cover: PlayerCoverStyle,
    #[serde(default = "default_player_controls")]
    pub controls: Vec<PlayerControl>,
    #[serde(default)]
    pub progress: PlayerProgressStyle,
    #[serde(default)]
    pub palette: PlayerPaletteMode,
    #[serde(default)]
    pub background: PlayerBackgroundMode,
    /// `background = "asset"` 时引用的图片资源 id。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub background_asset: Option<String>,
}

impl Default for PlayerStyleSpec {
    fn default() -> Self {
        Self {
            archetype: PlayerStyleArchetype::Cover,
            cover: PlayerCoverStyle::Square,
            controls: default_player_controls(),
            progress: PlayerProgressStyle::Line,
            palette: PlayerPaletteMode::Theme,
            background: PlayerBackgroundMode::Theme,
            background_asset: None,
        }
    }
}

/// 歌词版式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LyricLayout {
    #[default]
    Scroll,
    Focus,
    Split,
    Paper,
}

impl LyricLayout {
    pub const ALL: [Self; 4] = [Self::Scroll, Self::Focus, Self::Split, Self::Paper];

    pub fn key(self) -> &'static str {
        match self {
            Self::Scroll => "scroll",
            Self::Focus => "focus",
            Self::Split => "split",
            Self::Paper => "paper",
        }
    }
}

/// 歌词对齐方式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LyricAlign {
    #[default]
    Center,
    Left,
}

impl LyricAlign {
    pub const ALL: [Self; 2] = [Self::Center, Self::Left];

    pub fn key(self) -> &'static str {
        match self {
            Self::Center => "center",
            Self::Left => "left",
        }
    }
}

/// 歌词高亮方式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LyricHighlight {
    /// 整行点亮。
    #[default]
    Line,
    /// 按词取词级时间点亮。
    Word,
    /// 按词进度做扫光。
    WordSweep,
    /// 整行渐变。
    Gradient,
}

impl LyricHighlight {
    pub const ALL: [Self; 4] = [Self::Line, Self::Word, Self::WordSweep, Self::Gradient];

    pub fn key(self) -> &'static str {
        match self {
            Self::Line => "line",
            Self::Word => "word",
            Self::WordSweep => "word_sweep",
            Self::Gradient => "gradient",
        }
    }
}

/// 歌词局部特效（整页背景特效仍由 `effects` 控制）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum LyricEffect {
    #[default]
    None,
    Glow,
    Snow,
    Sand,
    Ripple,
    Wave,
}

impl LyricEffect {
    pub const ALL: [Self; 6] = [
        Self::None,
        Self::Glow,
        Self::Snow,
        Self::Sand,
        Self::Ripple,
        Self::Wave,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::Glow => "glow",
            Self::Snow => "snow",
            Self::Sand => "sand",
            Self::Ripple => "ripple",
            Self::Wave => "wave",
        }
    }
}

fn default_lyric_current_size() -> f32 {
    1.15
}

fn default_lyric_other_size() -> f32 {
    1.0
}

fn default_lyric_effect_intensity() -> f32 {
    0.5
}

/// 当前句 / 其余行相对字号（倍数）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct LyricSizes {
    #[serde(default = "default_lyric_current_size")]
    pub current: f32,
    #[serde(default = "default_lyric_other_size")]
    pub other: f32,
}

impl Default for LyricSizes {
    fn default() -> Self {
        Self {
            current: default_lyric_current_size(),
            other: default_lyric_other_size(),
        }
    }
}

/// 歌词局部样式。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct LyricStyleSpec {
    #[serde(default)]
    pub layout: LyricLayout,
    #[serde(default)]
    pub align: LyricAlign,
    /// 歌词字体资源 id（必须是 `assets` 里的 `font`）。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font_asset: Option<String>,
    #[serde(default)]
    pub highlight: LyricHighlight,
    #[serde(default)]
    pub effect: LyricEffect,
    #[serde(default = "default_lyric_effect_intensity")]
    pub effect_intensity: f32,
    #[serde(default)]
    pub sizes: LyricSizes,
}

impl Default for LyricStyleSpec {
    fn default() -> Self {
        Self {
            layout: LyricLayout::Scroll,
            align: LyricAlign::Center,
            font_asset: None,
            highlight: LyricHighlight::Line,
            effect: LyricEffect::None,
            effect_intensity: default_lyric_effect_intensity(),
            sizes: LyricSizes::default(),
        }
    }
}

pub(crate) fn validate_player_style(
    issues: &mut Vec<Issue>,
    style: &PlayerStyleSpec,
    image_ids: &[&str],
) {
    if style.controls.is_empty() {
        issues.push(Issue::error(
            "player_style.controls",
            "至少保留一个控制按钮",
        ));
    } else {
        for (i, item) in style.controls.iter().enumerate() {
            if style.controls[..i].contains(item) {
                issues.push(Issue::error(
                    "player_style.controls",
                    format!("控制按钮重复：{}（每项只能出现一次）", item.key()),
                ));
                break;
            }
        }
        if !style.controls.contains(&PlayerControl::Play) {
            issues.push(Issue::error(
                "player_style.controls",
                "控制按钮必须包含 play",
            ));
        }
    }

    if style.background == PlayerBackgroundMode::Asset && style.background_asset.is_none() {
        issues.push(Issue::error(
            "player_style.background_asset",
            "background=asset 时必须指定图片资源 id",
        ));
    }
    if let Some(asset) = &style.background_asset {
        if asset.trim().is_empty() {
            issues.push(Issue::error(
                "player_style.background_asset",
                "资源 id 不能为空",
            ));
        } else if !image_ids.contains(&asset.as_str()) {
            issues.push(Issue::error(
                "player_style.background_asset",
                format!("引用了不存在的图片资源：{asset}"),
            ));
        }
    }
}

pub(crate) fn validate_lyric_style(
    issues: &mut Vec<Issue>,
    style: &LyricStyleSpec,
    font_ids: &[&str],
) {
    if let Some(font) = &style.font_asset {
        if font.trim().is_empty() {
            issues.push(Issue::error(
                "lyric_style.font_asset",
                "资源 id 不能为空",
            ));
        } else if !font_ids.contains(&font.as_str()) {
            issues.push(Issue::error(
                "lyric_style.font_asset",
                format!("引用了不存在的字体资源：{font}"),
            ));
        }
    }

    let intensity = style.effect_intensity;
    if !intensity.is_finite() || !(0.0..=1.0).contains(&intensity) {
        issues.push(Issue::error(
            "lyric_style.effect_intensity",
            format!("必须在 0–1 之间，收到 {intensity}"),
        ));
    } else if style.effect != LyricEffect::None && intensity <= 0.0 {
        issues.push(Issue::warning(
            "lyric_style.effect_intensity",
            "歌词特效强度为 0，不会产生可见效果",
        ));
    }

    for (field, value) in [
        ("lyric_style.sizes.current", style.sizes.current),
        ("lyric_style.sizes.other", style.sizes.other),
    ] {
        if !value.is_finite() || !(0.5..=2.5).contains(&value) {
            issues.push(Issue::error(
                field,
                format!("必须在 0.5–2.5 之间，收到 {value}"),
            ));
        }
    }
}
