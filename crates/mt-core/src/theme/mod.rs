//! 主题领域模型（schema v1）：纯数据结构，不碰 UI / IO。
//!
//! - [`ThemeSpec`] 是主题文件（`theme.json`）的完整声明：亮/暗颜色令牌、形状/字体与外壳骨架；
//! - 解析器把稀疏令牌补全为 [`ResolvedTokens`]（派生文字层级、描边、`on_accent` 等），
//!   渲染层只读解析结果，不再自己猜默认值；
//! - [`ThemeSpec::validate`] 收齐字段错误与对比度警告，供 CLI / 设置页 / agent 共用；
//! - 旧版单槽 `css_override` 通过 [`ThemeSpec::from_legacy`] 迁成正式主题。

mod color;
mod library;
mod schema;
mod spec;
#[cfg(test)]
mod tests;
mod tokens;

pub use color::Color;
pub use library::ThemeLibrary;
pub use schema::json_schema;
pub use spec::{LEGACY_CSS_VARS, ThemeSpec, parse_color, parse_legacy_css};
pub use tokens::{COLOR_FIELDS, REQUIRED_FIELDS, ResolvedTokens, ThemeTokens, tokens_for_mode};

use serde::{Deserialize, Serialize};
use std::fmt;

/// 主题文件格式版本。字段语义变化必须升版本并在校验里拒绝未知版本。
pub const SCHEMA: u32 = 1;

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

/// 页面级骨架与模块编排（P0 只开放外壳；后续增加首页/资料库/播放器/文字稿骨架）。
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeLayout {
    #[serde(default)]
    pub shell: Shell,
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
