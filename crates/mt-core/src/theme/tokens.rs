//! 颜色令牌：主题文件里的稀疏 `ThemeTokens` 与解析后的 `ResolvedTokens`。

use serde::{Deserialize, Serialize};

use super::color::Color;
use super::spec::parse_legacy_css;
use super::{Issue, ThemeMode};

/// `ThemeTokens` 的全部字段名（schema 生成与测试对齐用）。
pub const COLOR_FIELDS: [&str; 21] = [
    "bg",
    "panel",
    "panel2",
    "ink",
    "soft",
    "muted",
    "dim",
    "bright",
    "line",
    "line2",
    "accent",
    "accent2",
    "accent_ink",
    "on_accent",
    "track",
    "coverbg",
    "nav",
    "nav2",
    "nav_in",
    "nav_muted",
    "nav_line",
];

/// 没有这些字段就组不成一套主题；其余全部可派生。
pub const REQUIRED_FIELDS: [&str; 4] = ["bg", "panel", "ink", "accent"];

/// 主题文件中某一外观模式（亮/暗）的颜色集合。
///
/// 必填只有 `bg` / `panel` / `ink` / `accent`，其余字段缺省时由解析器按语义派生：
/// 文字层级从 `ink` 往 `bg` 混，表面/描边从 `panel` 往 `ink` 混，`on_accent` 按对比度取黑/白，
/// 导航系列默认与本体的 `panel` / `ink` / muted / line 一致。
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeTokens {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bg: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub panel: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub panel2: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub ink: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub soft: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub muted: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dim: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bright: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub line: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub line2: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub accent: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub accent2: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub accent_ink: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub on_accent: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub track: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub coverbg: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nav: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nav2: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nav_in: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nav_muted: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub nav_line: Option<String>,
}

impl ThemeTokens {
    /// 解析成完整色板。所有错误都带 `light.` / `dark.` 前缀，一次收齐。
    pub(crate) fn resolve(&self, prefix: &str) -> Result<ResolvedTokens, Vec<Issue>> {
        let mut issues = Vec::new();
        let mut get = |name: &str, value: &Option<String>, required: bool| -> Option<Color> {
            match value {
                Some(raw) => match Color::parse(raw) {
                    Ok(c) => Some(c),
                    Err(message) => {
                        issues.push(Issue::error(format!("{prefix}.{name}"), message));
                        None
                    }
                },
                None if required => {
                    issues.push(Issue::error(
                        format!("{prefix}.{name}"),
                        format!("缺少必填颜色 {name}"),
                    ));
                    None
                }
                None => None,
            }
        };

        let bg = get("bg", &self.bg, true);
        let panel = get("panel", &self.panel, true);
        let panel2 = get("panel2", &self.panel2, false);
        let ink = get("ink", &self.ink, true);
        let soft = get("soft", &self.soft, false);
        let muted = get("muted", &self.muted, false);
        let dim = get("dim", &self.dim, false);
        let bright = get("bright", &self.bright, false);
        let line = get("line", &self.line, false);
        let line2 = get("line2", &self.line2, false);
        let accent = get("accent", &self.accent, true);
        let accent2 = get("accent2", &self.accent2, false);
        let accent_ink = get("accent_ink", &self.accent_ink, false);
        let on_accent = get("on_accent", &self.on_accent, false);
        let track = get("track", &self.track, false);
        let coverbg = get("coverbg", &self.coverbg, false);
        let nav = get("nav", &self.nav, false);
        let nav2 = get("nav2", &self.nav2, false);
        let nav_in = get("nav_in", &self.nav_in, false);
        let nav_muted = get("nav_muted", &self.nav_muted, false);
        let nav_line = get("nav_line", &self.nav_line, false);
        drop(get);

        if !issues.is_empty() {
            return Err(issues);
        }
        let (Some(bg), Some(panel), Some(ink), Some(accent)) = (bg, panel, ink, accent) else {
            return Err(issues);
        };

        let panel2 = panel2.unwrap_or_else(|| panel.mix(ink, 0.04));
        let soft = soft.unwrap_or_else(|| ink.mix(bg, 0.25));
        let muted = muted.unwrap_or_else(|| ink.mix(bg, 0.45));
        let dim = dim.unwrap_or_else(|| ink.mix(bg, 0.55));
        let bright = bright.unwrap_or(ink);
        let line = line.unwrap_or_else(|| ink.mix(bg, 0.86));
        let line2 = line2.unwrap_or_else(|| ink.mix(bg, 0.92));
        let accent2 = accent2.unwrap_or(accent);
        let accent_ink = accent_ink.unwrap_or(accent);
        let on_accent = on_accent.unwrap_or_else(|| accent.best_on());
        let track = track.unwrap_or(line);
        let coverbg = coverbg.unwrap_or(panel2);
        let nav = nav.unwrap_or(panel);
        let nav2 = nav2.unwrap_or(panel2);
        let nav_in = nav_in.unwrap_or(ink);
        let nav_muted = nav_muted.unwrap_or(muted);
        let nav_line = nav_line.unwrap_or(line);

        Ok(ResolvedTokens {
            bg,
            panel,
            panel2,
            ink,
            soft,
            muted,
            dim,
            bright,
            line,
            line2,
            accent,
            accent2,
            accent_ink,
            on_accent,
            track,
            coverbg,
            nav,
            nav2,
            nav_in,
            nav_muted,
            nav_line,
        })
    }

    /// 把旧版 `css_override` 的 13 个变量覆盖到当前令牌，返回有效覆盖数。
    /// 与旧 `Palette::apply_css` 同语义：非法值跳过，`accent` 同时写 `accent` 与 `accent_ink`。
    pub fn overlay_legacy_css(&mut self, css: &str) -> usize {
        let mut n = 0;
        for (name, value) in parse_legacy_css(css) {
            let Ok(color) = Color::parse(&value) else {
                continue;
            };
            if name == "accent" {
                // 旧 `apply_css` 同时把 accent_ink 同步成 accent。
                let hex = color.to_hex();
                self.accent = Some(hex.clone());
                self.accent_ink = Some(hex);
                n += 1;
                continue;
            }
            let slot = match name.as_str() {
                "bg" => &mut self.bg,
                "panel" => &mut self.panel,
                "panel2" => &mut self.panel2,
                "ink" => &mut self.ink,
                "soft" => &mut self.soft,
                "muted" => &mut self.muted,
                "dim" => &mut self.dim,
                "line" => &mut self.line,
                "line2" => &mut self.line2,
                "accent2" => &mut self.accent2,
                "track" => &mut self.track,
                "nav" => &mut self.nav,
                _ => continue,
            };
            *slot = Some(color.to_hex());
            n += 1;
        }
        n
    }
}

/// 解析后的完整颜色令牌：每个角色都有确定值，渲染层只读它。
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct ResolvedTokens {
    pub bg: Color,
    pub panel: Color,
    pub panel2: Color,
    pub ink: Color,
    pub soft: Color,
    pub muted: Color,
    pub dim: Color,
    pub bright: Color,
    pub line: Color,
    pub line2: Color,
    pub accent: Color,
    pub accent2: Color,
    pub accent_ink: Color,
    pub on_accent: Color,
    pub track: Color,
    pub coverbg: Color,
    pub nav: Color,
    pub nav2: Color,
    pub nav_in: Color,
    pub nav_muted: Color,
    pub nav_line: Color,
}

impl ResolvedTokens {
    /// 对比度体检项（仅警告，不阻断解析）。
    pub(crate) fn contrast_warnings(&self, prefix: &str) -> Vec<Issue> {
        let mut out = Vec::new();
        let mut check = |field: &str, ratio: f64, min: f64, label: &str| {
            if ratio < min {
                out.push(Issue::warning(
                    format!("{prefix}.{field}"),
                    format!("{label}对比度 {ratio:.2} 低于 {min:.1}"),
                ));
            }
        };
        check("ink", self.ink.contrast(self.bg), 4.5, "正文与背景");
        check("muted", self.muted.contrast(self.bg), 3.0, "次要文字与背景");
        check("accent", self.accent.contrast(self.bg), 3.0, "强调色与背景");
        check(
            "on_accent",
            self.on_accent.contrast(self.accent),
            3.0,
            "强调色上的文字与强调色",
        );
        out
    }
}

/// 某个字段是否属于亮/暗模式（供上层做模式级覆盖时判空用）。
pub fn tokens_for_mode<'a>(
    light: &'a Option<ThemeTokens>,
    dark: &'a Option<ThemeTokens>,
    mode: ThemeMode,
) -> Option<&'a ThemeTokens> {
    match mode {
        ThemeMode::Light => light.as_ref().or(dark.as_ref()),
        ThemeMode::Dark => dark.as_ref().or(light.as_ref()),
    }
}
