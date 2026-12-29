//! 主题的资产清单、背景图、9-Slice 卡片材质、装饰特效与组件 Recipe。
//!
//! 全部是声明式数据：主题文件只引用同一主题包里的相对资源路径，不开放任意代码。
//! 领域层只做结构、范围与引用校验；文件读写由桌面 / CLI 侧完成。

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

/// 资源种类。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum AssetKind {
    /// 字体文件（ttf / otf / ttc）。
    Font,
    /// 位图资源（背景图 / 卡片 9-Slice / 纹理）。
    #[default]
    Image,
}

impl AssetKind {
    pub const ALL: [AssetKind; 2] = [AssetKind::Font, AssetKind::Image];

    pub fn key(self) -> &'static str {
        match self {
            Self::Font => "font",
            Self::Image => "image",
        }
    }
}

/// 主题包里的一个资源引用。`path` 是相对主题包 `assets/` 的路径（正斜杠）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeAsset {
    pub id: String,
    #[serde(default)]
    pub kind: AssetKind,
    pub path: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha256: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bytes: Option<u64>,
}

/// 背景图填充方式。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum BackgroundFit {
    #[default]
    Cover,
    Contain,
    Tile,
    Stretch,
}

impl BackgroundFit {
    pub const ALL: [BackgroundFit; 4] = [
        BackgroundFit::Cover,
        BackgroundFit::Contain,
        BackgroundFit::Tile,
        BackgroundFit::Stretch,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Cover => "cover",
            Self::Contain => "contain",
            Self::Tile => "tile",
            Self::Stretch => "stretch",
        }
    }
}

fn default_opacity() -> f32 {
    1.0
}

/// 页面背景图图层（引用 [`ThemeAsset::id`]）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct BackgroundLayer {
    pub asset: String,
    #[serde(default)]
    pub fit: BackgroundFit,
    #[serde(default = "default_opacity")]
    pub opacity: f32,
    #[serde(default)]
    pub blur: f32,
    #[serde(default)]
    pub dim: f32,
}

/// 亮 / 暗两套页面背景；缺省哪边就不铺图。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeBackground {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub light: Option<BackgroundLayer>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dark: Option<BackgroundLayer>,
}

impl ThemeBackground {
    pub fn is_empty(&self) -> bool {
        self.light.is_none() && self.dark.is_none()
    }

    pub fn for_mode(&self, dark: bool) -> Option<&BackgroundLayer> {
        if dark {
            self.dark.as_ref().or(self.light.as_ref())
        } else {
            self.light.as_ref().or(self.dark.as_ref())
        }
    }
}

/// 卡片背景九宫格（9-Slice）材质。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct NineSlice {
    pub asset: String,
    pub slice: f32,
    #[serde(default)]
    pub tile: bool,
    #[serde(default = "default_opacity")]
    pub opacity: f32,
}

/// 装饰特效种类（低动效模式下由渲染层自动降级）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum EffectKind {
    #[default]
    None,
    /// 封面主色辉光。
    Glow,
    /// CRT 扫描线。
    Scanlines,
    /// 细颗粒噪点。
    Grain,
    /// 玻璃折射微波纹。
    Ripple,
}

impl EffectKind {
    pub const ALL: [EffectKind; 5] = [
        EffectKind::None,
        EffectKind::Glow,
        EffectKind::Scanlines,
        EffectKind::Grain,
        EffectKind::Ripple,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::Glow => "glow",
            Self::Scanlines => "scanlines",
            Self::Grain => "grain",
            Self::Ripple => "ripple",
        }
    }
}

fn default_intensity() -> f32 {
    0.5
}

/// 装饰特效参数。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeEffects {
    #[serde(default)]
    pub background: EffectKind,
    #[serde(default = "default_intensity")]
    pub intensity: f32,
    #[serde(default)]
    pub cover_glow: bool,
}

impl Default for ThemeEffects {
    fn default() -> Self {
        Self {
            background: EffectKind::None,
            intensity: default_intensity(),
            cover_glow: false,
        }
    }
}

/// 语义表面角色（Recipe 引用主题令牌）。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum SurfaceRole {
    Bg,
    Panel,
    Panel2,
    Accent,
    Accent2,
    Nav,
    Track,
    Transparent,
}

impl SurfaceRole {
    pub const ALL: [SurfaceRole; 8] = [
        SurfaceRole::Bg,
        SurfaceRole::Panel,
        SurfaceRole::Panel2,
        SurfaceRole::Accent,
        SurfaceRole::Accent2,
        SurfaceRole::Nav,
        SurfaceRole::Track,
        SurfaceRole::Transparent,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Bg => "bg",
            Self::Panel => "panel",
            Self::Panel2 => "panel2",
            Self::Accent => "accent",
            Self::Accent2 => "accent2",
            Self::Nav => "nav",
            Self::Track => "track",
            Self::Transparent => "transparent",
        }
    }
}

/// 字体角色。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub enum FontRole {
    Ui,
    Body,
    Title,
    Mono,
}

impl FontRole {
    pub const ALL: [FontRole; 4] = [
        FontRole::Ui,
        FontRole::Body,
        FontRole::Title,
        FontRole::Mono,
    ];

    pub fn key(self) -> &'static str {
        match self {
            Self::Ui => "ui",
            Self::Body => "body",
            Self::Title => "title",
            Self::Mono => "mono",
        }
    }
}

/// 组件级 Recipe：按插槽覆盖表面/边框/文字角色、圆角、描边、阴影、模糊、内边距与字体。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Recipe {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub surface: Option<SurfaceRole>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub border: Option<SurfaceRole>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub text: Option<SurfaceRole>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub radius: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub border_width: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub shadow: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub blur: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub padding: Option<f32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub font: Option<FontRole>,
}

/// 可被主题 Recipe 覆盖的组件插槽（键名即 JSON 里的 recipe 名）。
pub const RECIPE_SLOTS: [&str; 10] = [
    "panel", "card", "button", "chip", "input", "nav", "dock", "overlay", "badge", "tab",
];

/// 组件 Recipe 表（键为插槽名）。
pub type ThemeRecipes = BTreeMap<String, Recipe>;
