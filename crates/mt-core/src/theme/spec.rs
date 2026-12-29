//! 主题规格：校验、亮暗解析、旧版 CSS 变量迁移。

use serde::{Deserialize, Serialize};

use super::color::Color;
use super::tokens::ThemeTokens;
use super::{
    Issue, ResolvedStyle, ResolvedTheme, SCHEMA, ThemeError, ThemeLayout, ThemeMode, ThemeStyle,
};

/// 旧版 `css_override` 支持的 13 个变量（与 `Palette::apply_css` 一致）。
pub const LEGACY_CSS_VARS: [&str; 13] = [
    "bg", "panel", "panel2", "ink", "soft", "muted", "dim", "line", "line2", "accent", "accent2",
    "track", "nav",
];

/// 解析旧版 CSS 覆盖文本，只返回已知变量的 `(name, raw value)` 对（不校验颜色合法性）。
pub fn parse_legacy_css(css: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for line in css.lines() {
        let line = line.trim();
        let Some(rest) = line.strip_prefix("--") else {
            continue;
        };
        let Some((name, value)) = rest.split_once(':') else {
            continue;
        };
        let name = name.trim();
        let value = value.trim().trim_end_matches(';').trim();
        if LEGACY_CSS_VARS.contains(&name) && !value.is_empty() {
            out.push((name.to_string(), value.to_string()));
        }
    }
    out
}

fn default_schema() -> u32 {
    SCHEMA
}

/// 一套主题的声明式规格（`theme.json`，schema v1）。
///
/// `light` / `dark` 至少给一套；只给一套时另一种模式会复用同一套颜色并在校验里得到警告。
/// 颜色是稀疏的：每套只要求 `bg` / `panel` / `ink` / `accent`，其余由解析器派生。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeSpec {
    #[serde(default = "default_schema")]
    pub schema: u32,
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub author: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub light: Option<ThemeTokens>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dark: Option<ThemeTokens>,
    #[serde(default)]
    pub style: ThemeStyle,
    #[serde(default)]
    pub layout: ThemeLayout,
}

impl ThemeSpec {
    pub fn new(id: impl Into<String>, name: impl Into<String>) -> Self {
        Self {
            schema: SCHEMA,
            id: id.into(),
            name: name.into(),
            author: String::new(),
            light: None,
            dark: None,
            style: ThemeStyle::default(),
            layout: ThemeLayout::default(),
        }
    }

    /// 从旧版单槽 `css_override` 迁移：两份基础色板来自原主题解析后的颜色，再叠旧 CSS 变量。
    pub fn from_legacy(
        id: impl Into<String>,
        name: impl Into<String>,
        mut light: ThemeTokens,
        mut dark: ThemeTokens,
        css: &str,
    ) -> Self {
        if !css.trim().is_empty() {
            light.overlay_legacy_css(css);
            dark.overlay_legacy_css(css);
        }
        let mut spec = Self::new(id, name);
        spec.light = Some(light);
        spec.dark = Some(dark);
        spec
    }

    pub fn parse(text: &str) -> Result<Self, ThemeError> {
        serde_json::from_str::<Self>(text)
            .map_err(|e| ThemeError::errors(vec![Issue::error("", e.to_string())]))
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string_pretty(self).unwrap_or_default()
    }

    /// 全部问题（错误 + 警告）：渲染/导入以错误为准，警告用于提示对比度与缺少另一模式。
    pub fn validate(&self) -> Vec<Issue> {
        let mut issues = Vec::new();

        if self.schema != SCHEMA {
            issues.push(Issue::error(
                "schema",
                format!("只支持 schema {SCHEMA}，收到 {}", self.schema),
            ));
        }

        if let Err(message) = check_id(&self.id) {
            issues.push(Issue::error("id", message));
        }
        let name = self.name.trim();
        if name.is_empty() {
            issues.push(Issue::error("name", "主题名称不能为空"));
        } else if name.chars().count() > 80 {
            issues.push(Issue::error("name", "主题名称不能超过 80 个字符"));
        }
        if self.author.chars().count() > 80 {
            issues.push(Issue::error("author", "作者名不能超过 80 个字符"));
        }

        if self.light.is_none() && self.dark.is_none() {
            issues.push(Issue::error("light", "至少需要 light 或 dark 之一"));
        } else {
            if self.light.is_none() {
                issues.push(Issue::warning(
                    "light",
                    "没有 light 令牌，浅色模式会复用 dark",
                ));
            }
            if self.dark.is_none() {
                issues.push(Issue::warning(
                    "dark",
                    "没有 dark 令牌，暗色模式会复用 light",
                ));
            }
        }

        for (prefix, tokens) in [("light", &self.light), ("dark", &self.dark)] {
            let Some(tokens) = tokens else { continue };
            match tokens.resolve(prefix) {
                Ok(resolved) => issues.extend(resolved.contrast_warnings(prefix)),
                Err(list) => issues.extend(list),
            }
        }

        check_range(&mut issues, "style.radius", self.style.radius, 0.0, 48.0);
        check_range(
            &mut issues,
            "style.card_radius",
            self.style.card_radius,
            0.0,
            48.0,
        );
        check_range(
            &mut issues,
            "style.border_width",
            self.style.border_width,
            0.0,
            4.0,
        );
        check_range(&mut issues, "style.shadow", self.style.shadow, 0.0, 4.0);
        check_range(&mut issues, "style.blur", self.style.blur, 0.0, 40.0);
        check_font(&mut issues, "style.font_ui", &self.style.font_ui);
        check_font(&mut issues, "style.font_body", &self.style.font_body);
        check_font(&mut issues, "style.font_mono", &self.style.font_mono);
        check_font(&mut issues, "style.font_title", &self.style.font_title);

        check_modules(
            &mut issues,
            "layout.home_modules",
            &self.layout.home_modules,
        );
        check_modules(
            &mut issues,
            "layout.library_modules",
            &self.layout.library_modules,
        );

        issues
    }

    pub fn is_valid(&self) -> bool {
        !self.validate().iter().any(Issue::is_error)
    }

    /// 解析为指定模式下的完整令牌。只要 `validate()` 没有错误就一定能解析。
    pub fn resolve(&self, mode: ThemeMode) -> Result<ResolvedTheme, ThemeError> {
        let errors: Vec<Issue> = self
            .validate()
            .into_iter()
            .filter(Issue::is_error)
            .collect();
        if !errors.is_empty() {
            return Err(ThemeError::errors(errors));
        }

        let picked = match mode {
            ThemeMode::Light => self
                .light
                .as_ref()
                .map(|t| (t, ThemeMode::Light))
                .or_else(|| self.dark.as_ref().map(|t| (t, ThemeMode::Dark))),
            ThemeMode::Dark => self
                .dark
                .as_ref()
                .map(|t| (t, ThemeMode::Dark))
                .or_else(|| self.light.as_ref().map(|t| (t, ThemeMode::Light))),
        };
        let Some((tokens_spec, actual)) = picked else {
            return Err(ThemeError::errors(vec![Issue::error(
                "light",
                "至少需要 light 或 dark 之一",
            )]));
        };

        let tokens = tokens_spec
            .resolve(actual.key())
            .map_err(ThemeError::errors)?;

        let s = &self.style;
        let sharp = s.sharp.unwrap_or(false) || s.radius == Some(0.0);
        let serif = s.serif.unwrap_or(false);
        let font_ui = s.font_ui.clone().unwrap_or_else(|| "Segoe UI".into());
        let font_mono = s.font_mono.clone().unwrap_or_else(|| "Consolas".into());
        let font_body = s.font_body.clone().unwrap_or_else(|| {
            if serif {
                "Georgia".into()
            } else {
                font_ui.clone()
            }
        });
        let font_title = s.font_title.clone().unwrap_or_else(|| font_body.clone());

        Ok(ResolvedTheme {
            id: self.id.clone(),
            name: self.name.clone(),
            mode: actual,
            dark: actual.is_dark(),
            tokens,
            style: ResolvedStyle {
                radius: s.radius,
                card_radius: s.card_radius,
                border_width: s.border_width.unwrap_or(1.0),
                shadow: s.shadow.unwrap_or(1.0),
                blur: s.blur.unwrap_or(0.0),
                serif,
                sharp,
                font_ui,
                font_body,
                font_mono,
                font_title,
            },
            layout: self.layout.clone(),
        })
    }
}

fn check_id(id: &str) -> Result<(), String> {
    if id.is_empty() {
        return Err("主题 id 不能为空".into());
    }
    if id.chars().count() > 64 {
        return Err("主题 id 不能超过 64 个字符".into());
    }
    if id.contains("..") {
        return Err("主题 id 不能包含 ..".into());
    }
    let first = id.chars().next().unwrap_or_default();
    if !first.is_ascii_alphanumeric() {
        return Err("主题 id 必须以 ASCII 字母或数字开头".into());
    }
    if !id
        .chars()
        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.'))
    {
        return Err("主题 id 只能包含 ASCII 字母、数字、-、_、.".into());
    }
    Ok(())
}

fn check_range(issues: &mut Vec<Issue>, field: &str, value: Option<f32>, lo: f32, hi: f32) {
    let Some(x) = value else { return };
    if !x.is_finite() || !(lo..=hi).contains(&x) {
        issues.push(Issue::error(
            field,
            format!("必须在 {lo}–{hi} 之间，收到 {x}"),
        ));
    }
}

fn check_modules<T: Eq + std::fmt::Debug>(issues: &mut Vec<Issue>, field: &str, value: &[T]) {
    if value.is_empty() {
        issues.push(Issue::error(field, "至少保留一个模块"));
        return;
    }
    for (i, item) in value.iter().enumerate() {
        if value[..i].contains(item) {
            issues.push(Issue::error(
                field,
                format!("模块重复：{item:?}（每个模块只能出现一次）"),
            ));
            break;
        }
    }
}

fn check_font(issues: &mut Vec<Issue>, field: &str, value: &Option<String>) {
    let Some(name) = value else { return };
    let trimmed = name.trim();
    if trimmed.is_empty() {
        issues.push(Issue::error(field, "字体名不能为空"));
    } else if name.chars().count() > 80 {
        issues.push(Issue::error(field, "字体名不能超过 80 个字符"));
    } else if name.chars().any(char::is_control) {
        issues.push(Issue::error(field, "字体名不能包含控制字符"));
    }
}

/// 解析一个主题颜色字符串（给调用方做单字段校验用）。
pub fn parse_color(raw: &str) -> Result<Color, String> {
    Color::parse(raw)
}
