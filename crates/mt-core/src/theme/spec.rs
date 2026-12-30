//! 主题规格：校验、亮暗解析、旧版 CSS 变量迁移。

use serde::{Deserialize, Serialize};

use super::color::Color;
use super::extras::{
    AssetKind, BackgroundLayer, NineSlice, RECIPE_SLOTS, Recipe, ThemeAsset, ThemeBackground,
    ThemeEffects, ThemeRecipes,
};
use super::tokens::ThemeTokens;
use super::{
    Issue, LyricStyleSpec, PlayerStyleSpec, ResolvedStyle, ResolvedTheme, SCHEMA,
    ThemeError, ThemeLayout, ThemeMode, ThemeStyle, schema_supported,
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
    /// 作者只读：导入后本地库拒绝覆盖、编辑与删除（只影响本地写操作）。
    #[serde(default)]
    pub readonly: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub light: Option<ThemeTokens>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dark: Option<ThemeTokens>,
    #[serde(default)]
    pub style: ThemeStyle,
    #[serde(default)]
    pub layout: ThemeLayout,
    /// 主题包携带的资源清单（字体 / 位图），路径相对 `assets/`。
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub assets: Vec<ThemeAsset>,
    /// 亮 / 暗页面背景图。
    #[serde(default, skip_serializing_if = "ThemeBackground::is_empty")]
    pub background: ThemeBackground,
    /// 装饰特效。
    #[serde(default)]
    pub effects: ThemeEffects,
    /// 组件级 Recipe 覆盖（键必须是 [`RECIPE_SLOTS`] 之一）。
    #[serde(default, skip_serializing_if = "ThemeRecipes::is_empty")]
    pub recipes: ThemeRecipes,
    /// schema 2：播放器局部样式（可选）。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub player_style: Option<PlayerStyleSpec>,
    /// schema 2：歌词局部样式（可选）。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub lyric_style: Option<LyricStyleSpec>,
}

impl ThemeSpec {
    pub fn new(id: impl Into<String>, name: impl Into<String>) -> Self {
        Self {
            schema: SCHEMA,
            id: id.into(),
            name: name.into(),
            author: String::new(),
            readonly: false,
            light: None,
            dark: None,
            style: ThemeStyle::default(),
            layout: ThemeLayout::default(),
            assets: Vec::new(),
            background: ThemeBackground::default(),
            effects: ThemeEffects::default(),
            recipes: ThemeRecipes::new(),
            player_style: None,
            lyric_style: None,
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

    /// 自动修正对比度警告：调整 ink/muted/accent 对 bg 以及 on_accent 对 accent 的对比度。
    /// 返回每项实际修改（已达标项不动）。
    pub fn fix_contrast(&mut self) -> Vec<ContrastFix> {
        let mut fixes = Vec::new();
        for mode in [ThemeMode::Light, ThemeMode::Dark] {
            let Ok(resolved) = self.resolve(mode) else {
                continue;
            };
            let tokens = resolved.tokens;
            let bg = tokens.bg;
            let new_ink = tokens.ink.ensure_contrast(bg, 4.5);
            let new_muted = tokens.muted.ensure_contrast(bg, 3.0);
            let new_accent = tokens.accent.ensure_contrast(bg, 3.0);
            let new_on_accent = tokens.on_accent.ensure_contrast(new_accent, 3.0);
            let slot = if mode == ThemeMode::Light {
                self.light.as_mut()
            } else {
                self.dark.as_mut()
            };
            let Some(slot) = slot else { continue };
            let mut record = |field: &'static str, before: Color, after: Color, out: &mut Option<String>| {
                if before != after {
                    fixes.push(ContrastFix {
                        mode: mode.key(),
                        field,
                        from: before.to_hex(),
                        to: after.to_hex(),
                    });
                    *out = Some(after.to_hex());
                }
            };
            let mut ink = slot.ink.clone();
            let mut muted = slot.muted.clone();
            let mut accent = slot.accent.clone();
            let mut on_accent = slot.on_accent.clone();
            record("ink", tokens.ink, new_ink, &mut ink);
            record("muted", tokens.muted, new_muted, &mut muted);
            record("accent", tokens.accent, new_accent, &mut accent);
            record("on_accent", tokens.on_accent, new_on_accent, &mut on_accent);
            slot.ink = ink;
            slot.muted = muted;
            slot.accent = accent;
            slot.on_accent = on_accent;
        }
        fixes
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

        if !schema_supported(self.schema) {
            issues.push(Issue::error(
                "schema",
                format!("只支持 schema 1 或 {SCHEMA}，收到 {}", self.schema),
            ));
        } else if self.schema < 2 {
            if self.player_style.is_some() {
                issues.push(Issue::error(
                    "player_style",
                    "schema 2 才支持 player_style",
                ));
            }
            if self.lyric_style.is_some() {
                issues.push(Issue::error(
                    "lyric_style",
                    "schema 2 才支持 lyric_style",
                ));
            }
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

        check_assets(&mut issues, &self.assets);
        let image_ids: Vec<&str> = self
            .assets
            .iter()
            .filter(|a| a.kind == AssetKind::Image)
            .map(|a| a.id.as_str())
            .collect();
        for (field, layer) in [
            ("background.light", &self.background.light),
            ("background.dark", &self.background.dark),
        ] {
            if let Some(layer) = layer {
                check_background_layer(&mut issues, field, layer, &image_ids);
            }
        }
        if let Some(card) = &self.style.card_background {
            check_nine_slice(&mut issues, "style.card_background", card, &image_ids);
        }
        check_effects(&mut issues, &self.effects);
        check_recipes(&mut issues, &self.recipes);
        let font_ids: Vec<&str> = self
            .assets
            .iter()
            .filter(|a| a.kind == AssetKind::Font)
            .map(|a| a.id.as_str())
            .collect();
        if let Some(player) = &self.player_style {
            super::style::validate_player_style(&mut issues, player, &image_ids);
        }
        if let Some(lyric) = &self.lyric_style {
            super::style::validate_lyric_style(&mut issues, lyric, &font_ids);
        }

        issues
    }

    pub fn is_valid(&self) -> bool {
        !self.validate().iter().any(Issue::is_error)
    }

    /// 解析并应用用户级无障碍选项（高对比 / E-Ink）。
    pub fn resolve_with_accessibility(
        &self,
        mode: ThemeMode,
        options: super::AccessibilityOptions,
    ) -> Result<ResolvedTheme, ThemeError> {
        let mut resolved = self.resolve(mode)?;
        resolved.apply_accessibility(options.normalized());
        Ok(resolved)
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
            assets: self.assets.clone(),
            background: self.background.clone(),
            card_background: self.style.card_background.clone(),
            effects: self.effects.clone(),
            recipes: self.recipes.clone(),
            player_style: self.player_style.clone(),
            lyric_style: self.lyric_style.clone(),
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

fn check_assets(issues: &mut Vec<Issue>, assets: &[ThemeAsset]) {
    let mut ids: Vec<&str> = Vec::new();
    for (i, asset) in assets.iter().enumerate() {
        let base = format!("assets[{i}]");
        if let Err(message) = check_asset_id(&asset.id) {
            issues.push(Issue::error(format!("{base}.id"), message));
        } else if ids.contains(&asset.id.as_str()) {
            issues.push(Issue::error(
                format!("{base}.id"),
                format!("资源 id 重复：{}", asset.id),
            ));
        } else {
            ids.push(asset.id.as_str());
        }
        if let Err(message) = check_asset_path(&asset.path) {
            issues.push(Issue::error(format!("{base}.path"), message));
        }
        if let Some(hash) = &asset.sha256
            && (hash.len() != 64 || !hash.chars().all(|c| c.is_ascii_hexdigit()))
        {
            issues.push(Issue::error(
                format!("{base}.sha256"),
                "sha256 必须是 64 位十六进制",
            ));
        }
        if let Some(bytes) = asset.bytes
            && bytes > 512 * 1024 * 1024
        {
            issues.push(Issue::error(
                format!("{base}.bytes"),
                "资源体积不能超过 512MB",
            ));
        }
    }
}

fn check_asset_id(id: &str) -> Result<(), String> {
    if id.is_empty() {
        return Err("资源 id 不能为空".into());
    }
    if id.chars().count() > 64 {
        return Err("资源 id 不能超过 64 个字符".into());
    }
    if !id
        .chars()
        .all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.') || c == '/')
    {
        return Err("资源 id 只能包含 ASCII 字母、数字、-、_、.、/".into());
    }
    if id.starts_with('/') || id.contains("..") {
        return Err("资源 id 不能以 / 开头或包含 ..".into());
    }
    Ok(())
}

fn check_asset_path(path: &str) -> Result<(), String> {
    let p = path.trim();
    if p.is_empty() {
        return Err("资源路径不能为空".into());
    }
    if p.chars().count() > 200 {
        return Err("资源路径不能超过 200 个字符".into());
    }
    if p.contains('\\') {
        return Err("资源路径必须使用 / 分隔".into());
    }
    if p.starts_with('/') || p.contains(':') {
        return Err("资源路径必须是相对路径".into());
    }
    if p.chars().any(char::is_control) {
        return Err("资源路径不能包含控制字符".into());
    }
    for part in p.split('/') {
        if part.is_empty() || part == "." || part == ".." {
            return Err("资源路径不能包含空段、. 或 ..".into());
        }
    }
    Ok(())
}

fn check_asset_ref(issues: &mut Vec<Issue>, field: &str, asset_id: &str, image_ids: &[&str]) {
    if asset_id.trim().is_empty() {
        issues.push(Issue::error(field, "未填写引用资源 id"));
    } else if !image_ids.contains(&asset_id) {
        issues.push(Issue::error(
            field,
            format!("引用了不存在的图片资源：{asset_id}"),
        ));
    }
}

fn check_background_layer(
    issues: &mut Vec<Issue>,
    field: &str,
    layer: &BackgroundLayer,
    image_ids: &[&str],
) {
    check_asset_ref(issues, &format!("{field}.asset"), &layer.asset, image_ids);
    check_range(
        issues,
        &format!("{field}.opacity"),
        Some(layer.opacity),
        0.0,
        1.0,
    );
    check_range(
        issues,
        &format!("{field}.blur"),
        Some(layer.blur),
        0.0,
        40.0,
    );
    check_range(issues, &format!("{field}.dim"), Some(layer.dim), 0.0, 1.0);
}

fn check_nine_slice(issues: &mut Vec<Issue>, field: &str, card: &NineSlice, image_ids: &[&str]) {
    check_asset_ref(issues, &format!("{field}.asset"), &card.asset, image_ids);
    check_range(
        issues,
        &format!("{field}.slice"),
        Some(card.slice),
        1.0,
        128.0,
    );
    check_range(
        issues,
        &format!("{field}.opacity"),
        Some(card.opacity),
        0.0,
        1.0,
    );
}

fn check_effects(issues: &mut Vec<Issue>, effects: &ThemeEffects) {
    check_range(
        issues,
        "effects.intensity",
        Some(effects.intensity),
        0.0,
        1.0,
    );
    if effects.background != super::EffectKind::None && effects.intensity <= 0.0 {
        issues.push(Issue::warning(
            "effects.intensity",
            "背景特效强度为 0，不会产生可见效果",
        ));
    }
}

fn check_recipes(issues: &mut Vec<Issue>, recipes: &ThemeRecipes) {
    for (slot, recipe) in recipes {
        if !RECIPE_SLOTS.contains(&slot.as_str()) {
            issues.push(Issue::error(
                format!("recipes.{slot}"),
                format!("未知组件插槽，可用：{}", RECIPE_SLOTS.join(", ")),
            ));
        }
        check_recipe(issues, &format!("recipes.{slot}"), recipe);
    }
}

fn check_recipe(issues: &mut Vec<Issue>, field: &str, recipe: &Recipe) {
    check_range(issues, &format!("{field}.radius"), recipe.radius, 0.0, 48.0);
    check_range(
        issues,
        &format!("{field}.border_width"),
        recipe.border_width,
        0.0,
        4.0,
    );
    check_range(issues, &format!("{field}.shadow"), recipe.shadow, 0.0, 4.0);
    check_range(issues, &format!("{field}.blur"), recipe.blur, 0.0, 40.0);
    check_range(
        issues,
        &format!("{field}.padding"),
        recipe.padding,
        0.0,
        64.0,
    );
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
/// 对比度自动修正记录。
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
pub struct ContrastFix {
    pub mode: &'static str,
    pub field: &'static str,
    pub from: String,
    pub to: String,
}

pub fn parse_color(raw: &str) -> Result<Color, String> {
    Color::parse(raw)
}
