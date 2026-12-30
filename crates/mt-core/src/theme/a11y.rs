//! 无障碍主题变换：高对比、E-Ink 与全局字体缩放。
//!
//! 这些选项是用户级覆盖，不改写主题声明本身；渲染层在解析后的
//! [`ResolvedTheme`] 上应用，关闭时输出与原始解析结果逐字节一致。

use serde::{Deserialize, Serialize};

use super::color::Color;
use super::extras::ThemeBackground;
use super::tokens::ResolvedTokens;
use super::ResolvedTheme;

/// 全局字体缩放下限 / 上限（UI 侧按同一范围限制滑杆与持久化值）。
pub const FONT_SCALE_MIN: f32 = 0.8;
pub const FONT_SCALE_MAX: f32 = 1.6;

/// 把任意字体缩放系数夹到可用范围；NaN 回退 1.0。
pub fn clamp_font_scale(scale: f32) -> f32 {
    if !scale.is_finite() {
        return 1.0;
    }
    scale.clamp(FONT_SCALE_MIN, FONT_SCALE_MAX)
}

/// 按全局字体缩放系数放大一个逻辑像素值。
pub fn scale_px(px: f32, scale: f32) -> f32 {
    px * clamp_font_scale(scale)
}

fn default_font_scale() -> f32 {
    1.0
}

/// 用户级无障碍选项；默认全部关闭，保证默认渲染不变。
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct AccessibilityOptions {
    /// 提高文字、强调色与背景的对比度阈值。
    #[serde(default)]
    pub high_contrast: bool,
    /// 灰度化令牌、提高对比度并关闭背景图、卡片材质与装饰特效。
    #[serde(default)]
    pub eink: bool,
    /// 全局字体缩放系数（`FONT_SCALE_MIN..=FONT_SCALE_MAX`）。
    #[serde(default = "default_font_scale")]
    pub font_scale: f32,
}

impl Default for AccessibilityOptions {
    fn default() -> Self {
        Self {
            high_contrast: false,
            eink: false,
            font_scale: 1.0,
        }
    }
}

impl AccessibilityOptions {
    pub fn is_default_visual(&self) -> bool {
        !self.high_contrast && !self.eink
    }

    pub fn normalized(mut self) -> Self {
        self.font_scale = clamp_font_scale(self.font_scale);
        self
    }
}

fn gray(c: Color) -> Color {
    let y = (0.2126 * f32::from(c.r) + 0.7152 * f32::from(c.g) + 0.0722 * f32::from(c.b))
        .round()
        .clamp(0.0, 255.0) as u8;
    Color {
        r: y,
        g: y,
        b: y,
        a: c.a,
    }
}

impl ResolvedTokens {
    /// 高对比令牌：正文 ≥ 7:1，次要文字/强调色 ≥ 4.5:1，导航区同样拉高。
    pub fn high_contrast(mut self) -> Self {
        let bg = self.bg;
        self.ink = self.ink.ensure_contrast(bg, 7.0);
        self.bright = self.bright.ensure_contrast(bg, 7.0);
        self.soft = self.soft.ensure_contrast(bg, 4.5);
        self.muted = self.muted.ensure_contrast(bg, 4.5);
        self.dim = self.dim.ensure_contrast(bg, 4.5);
        self.accent = self.accent.ensure_contrast(bg, 4.5);
        self.accent2 = self.accent2.ensure_contrast(bg, 4.5);
        self.accent_ink = self.accent_ink.ensure_contrast(bg, 4.5);
        self.on_accent = self.on_accent.ensure_contrast(self.accent, 4.5);
        self.line = self.line.ensure_contrast(bg, 1.8);
        self.line2 = self.line2.ensure_contrast(bg, 1.5);
        self.track = self.track.ensure_contrast(bg, 1.8);
        self.nav_in = self.nav_in.ensure_contrast(self.nav, 7.0);
        self.nav_muted = self.nav_muted.ensure_contrast(self.nav, 4.5);
        self.nav_line = self.nav_line.ensure_contrast(self.nav, 1.8);
        self
    }

    /// E-Ink 令牌：先去色，再套用高对比阈值；alpha 保持不变。
    pub fn eink(mut self) -> Self {
        let g = gray;
        self.bg = g(self.bg);
        self.panel = g(self.panel);
        self.panel2 = g(self.panel2);
        self.ink = g(self.ink);
        self.soft = g(self.soft);
        self.muted = g(self.muted);
        self.dim = g(self.dim);
        self.bright = g(self.bright);
        self.line = g(self.line);
        self.line2 = g(self.line2);
        self.accent = g(self.accent);
        self.accent2 = g(self.accent2);
        self.accent_ink = g(self.accent_ink);
        self.on_accent = g(self.on_accent);
        self.track = g(self.track);
        self.coverbg = g(self.coverbg);
        self.nav = g(self.nav);
        self.nav2 = g(self.nav2);
        self.nav_in = g(self.nav_in);
        self.nav_muted = g(self.nav_muted);
        self.nav_line = g(self.nav_line);
        self.high_contrast()
    }
}

impl ResolvedTheme {
    /// 原地应用无障碍选项；默认选项下不改变任何字段。
    pub fn apply_accessibility(&mut self, options: AccessibilityOptions) {
        if options.eink {
            self.tokens = self.tokens.clone().eink();
            self.background = ThemeBackground::default();
            self.card_background = None;
            self.effects.background = super::EffectKind::None;
            self.effects.cover_glow = false;
            self.style.shadow = 0.0;
            self.style.blur = 0.0;
        } else if options.high_contrast {
            self.tokens = self.tokens.clone().high_contrast();
        }
    }
}
