//! `Palette` 的便捷取值：圆角、字体、洗底色、阴影、封面渐变。

use super::*;

impl Palette {
    /// 圆角：报纸 / 影集 / 播控台一律直角；自定义主题可全局指定圆角令牌。
    pub fn r(&self, v: f32) -> Pixels {
        px(if self.sharp {
            0.
        } else {
            self.radius.unwrap_or(v)
        })
    }

    /// 标题/界面字体：自定义主题走解析出的字体角色；内置主题保持原硬编码。
    pub fn font(&self) -> &'static str {
        if !self.font_ui.is_empty() {
            return self.font_ui;
        }
        if self.pack == Pack::Surveillance {
            return "Bahnschrift";
        }
        if self.pack.mono() {
            return "Consolas";
        }
        if self.serif { "Georgia" } else { "Segoe UI" }
    }

    /// 正文字体（文字稿/阅读）。
    pub fn font_body(&self) -> &'static str {
        if !self.font_body.is_empty() {
            self.font_body
        } else {
            self.font()
        }
    }

    /// 标题字体。
    pub fn font_title(&self) -> &'static str {
        if !self.font_title.is_empty() {
            self.font_title
        } else {
            self.font()
        }
    }

    /// 等宽字体（时间码/读数）。
    pub fn font_mono(&self) -> &'static str {
        if !self.font_mono.is_empty() {
            self.font_mono
        } else {
            "Consolas"
        }
    }

    /// 悬浮/按压用的浅洗色。
    pub fn wash(&self) -> Rgba {
        if self.dark {
            rgba(0xffffff0a)
        } else {
            rgba(0x14130f0a)
        }
    }

    pub fn wash_strong(&self) -> Rgba {
        if self.dark {
            rgba(0xffffff14)
        } else {
            rgba(0x14130f14)
        }
    }

    // —— Folia 海报墙语义表面令牌 ——
    // 真壳 `themes/folia-poster.css` 的 `.card{background:rgba(255,255,255,.055);
    // border-color:rgba(255,255,255,.085)}` 与 `--folia-glass` / 强调色薄洗底。
    // 全站卡片、浮层、按钮等都从这里取值，避免各页各写一套近似 hex 造成深浅/圆角漂移；
    // 其它主题维持原有色板，行为不变。

    /// 页面卡片表面（真壳 `.card`：白 5.5%）。
    pub fn surface(&self) -> Rgba {
        if self.pack.poster() {
            rgba(0xffffff0e)
        } else {
            self.panel
        }
    }

    /// 卡片描边（真壳 `.card`：白 8.5%）。
    pub fn surface_line(&self) -> Rgba {
        if self.pack.poster() {
            rgba(0xffffff16)
        } else {
            self.line
        }
    }

    /// 真壳 `.card` 圆角：Glass2 22px、LiquidGlass 26px，其它主题沿用 13px；
    /// 自定义主题优先用卡片圆角令牌，缺省跟全局圆角。
    pub fn card_r(&self) -> Pixels {
        if self.sharp {
            return px(0.);
        }
        if let Some(v) = self.card_radius {
            return px(v);
        }
        match self.pack {
            Pack::Glass2 => px(22.),
            Pack::LiquidGlass => px(26.),
            _ => self.r(13.),
        }
    }

    /// 阴影强度系数（自定义主题 `style.shadow`，内置为 1）。
    pub fn shadow_alpha(&self, base: f32) -> f32 {
        (base * self.shadow_strength).clamp(0., 1.)
    }

    /// 卡片内 hover / 次级表面（真壳 `--panel2`：白 7%）。
    pub fn surface_hover(&self) -> Rgba {
        if self.pack.poster() {
            rgba(0xffffff12)
        } else {
            self.panel2
        }
    }

    /// Folia 玻璃容器（侧栏 / 搜索药丸 / 底栏 / 阅读顶栏）：真壳 `--folia-glass` 的实底近似。
    pub fn glass(&self) -> Rgba {
        if self.pack.poster() {
            rgba(0x121214e6)
        } else {
            self.panel2
        }
    }

    /// 玻璃容器描边（真壳 `--folia-glass-line`：白 10%）。
    pub fn glass_line(&self) -> Rgba {
        if self.pack.poster() {
            rgba(0xffffff1a)
        } else {
            self.line
        }
    }

    /// 强调色淡底（真壳 `color-mix(accent 15%, transparent)`）。
    pub fn accent_soft(&self) -> Rgba {
        self.accent.opacity(0.15)
    }

    /// 强调色描边（真壳 `color-mix(accent 38%, transparent)`）。
    pub fn accent_soft_line(&self) -> Rgba {
        self.accent
            .opacity(if self.pack.poster() { 0.38 } else { 0.45 })
    }

    /// 提示/错误条（真壳 `.online-state.err`：accent 6% 底 + 18% 线）。
    pub fn alert_bg(&self) -> Rgba {
        self.accent
            .opacity(if self.pack.poster() { 0.06 } else { 0.08 })
    }

    pub fn alert_line(&self) -> Rgba {
        self.accent
            .opacity(if self.pack.poster() { 0.18 } else { 0.30 })
    }

    pub fn hair(&self) -> Rgba {
        self.line
    }

    pub fn shadow(&self) -> Rgba {
        let base = if self.dark { 0xa6 } else { 0x2e };
        let a = (base as f32 * self.shadow_strength).clamp(0., 255.) as u8;
        if self.dark {
            rgba(a as u32)
        } else {
            rgba(0x14130f00 | a as u32)
        }
    }

    pub fn shade(&self) -> Rgba {
        if self.dark {
            rgba(0x00000066)
        } else {
            rgba(0x14130f14)
        }
    }

    /// 阅读页「当前词」的高亮带。
    ///
    /// 真壳 `.word.active` 的 `background-image: linear-gradient(..., color-mix(in srgb,
    /// var(--accent) 52%, #fff4dc) ...)`：accent 先往奶油色 #fff4dc 提一档，整条带再压半透明。
    /// 落在深底上约 `rgb(113,97,61)`——`shots/player-1120.png` 里 "used" 下面那条实测就是这个值。
    /// 注意：换词那 160ms 里整个词还带淡入系数（`--motion-fast`），别在词首那一刻量色，会叠暗。
    pub fn word_band(&self) -> Rgba {
        if self.pack.poster() {
            return self.accent;
        }
        // 与 #fff4dc 按 25% 相混：小比例就够，多了在浅色主题上会糊掉
        const CREAM: (f32, f32, f32) = (1.0, 0.957, 0.863);
        const T: f32 = 0.25;
        let mix = |c: f32, k: f32| c * (1. - T) + k * T;
        Rgba {
            r: mix(self.accent.r, CREAM.0),
            g: mix(self.accent.g, CREAM.1),
            b: mix(self.accent.b, CREAM.2),
            a: 0.48,
        }
    }

    /// 把当前解析后的调色板导成一份完整主题令牌（所有 21 个角色显式写入）。
    pub fn to_theme_tokens(&self) -> mt_core::theme::ThemeTokens {
        let h = |c: Rgba| -> String { theme_color(c).to_hex() };
        mt_core::theme::ThemeTokens {
            bg: Some(h(self.bg)),
            panel: Some(h(self.panel)),
            panel2: Some(h(self.panel2)),
            ink: Some(h(self.ink)),
            soft: Some(h(self.soft)),
            muted: Some(h(self.muted)),
            dim: Some(h(self.dim)),
            bright: Some(h(self.bright)),
            line: Some(h(self.line)),
            line2: Some(h(self.line2)),
            accent: Some(h(self.accent)),
            accent2: Some(h(self.accent2)),
            accent_ink: Some(h(self.accent_ink)),
            on_accent: Some(h(self.on_accent)),
            track: Some(h(self.track)),
            coverbg: Some(h(self.coverbg)),
            nav: Some(h(self.nav)),
            nav2: Some(h(self.nav2)),
            nav_in: Some(h(self.nav_in)),
            nav_muted: Some(h(self.nav_muted)),
            nav_line: Some(h(self.nav_line)),
        }
    }

    /// 以当前外观为底生成可入主题库的主题规格：只填当前外观对应的模式槽（另一模式缺省
    /// 回退同一套，不会把深色令牌错放进浅色槽导致 `dark` 标记翻转），样式沿用当前形态。
    pub fn to_theme_spec(&self, id: &str, name: &str) -> mt_core::theme::ThemeSpec {
        let tokens = self.to_theme_tokens();
        let mut spec = mt_core::theme::ThemeSpec::new(id, name);
        if self.dark {
            spec.dark = Some(tokens);
        } else {
            spec.light = Some(tokens);
        }
        spec.style.serif = Some(self.serif);
        spec.style.sharp = Some(self.sharp);
        if let Some(r) = self.radius {
            spec.style.radius = Some(r);
        }
        if let Some(r) = self.card_radius {
            spec.style.card_radius = Some(r);
        }
        if (self.border_width - 1.).abs() > f32::EPSILON {
            spec.style.border_width = Some(self.border_width);
        }
        if (self.shadow_strength - 1.).abs() > f32::EPSILON {
            spec.style.shadow = Some(self.shadow_strength);
        }
        if self.blur > 0. {
            spec.style.blur = Some(self.blur);
        }
        if !self.font_ui.is_empty() && self.font_ui != "Segoe UI" {
            spec.style.font_ui = Some(self.font_ui.to_string());
        }
        if !self.font_body.is_empty() {
            spec.style.font_body = Some(self.font_body.to_string());
        }
        if !self.font_mono.is_empty() && self.font_mono != "Consolas" {
            spec.style.font_mono = Some(self.font_mono.to_string());
        }
        if !self.font_title.is_empty() {
            spec.style.font_title = Some(self.font_title.to_string());
        }
        spec.layout.shell = match self.shell {
            Shell::Side => mt_core::theme::Shell::Side,
            Shell::Top => mt_core::theme::Shell::Top,
        };
        if let Some(sk) = self.skeleton {
            spec.layout.home = sk.home;
            spec.layout.library = sk.library;
            spec.layout.player = sk.player;
            spec.layout.transcript = sk.transcript;
            spec.layout.settings = sk.settings;
        }
        spec
    }
}

/// gpui 的浮点 RGBA → 主题领域颜色（按 8 位量化）。
fn theme_color(c: Rgba) -> mt_core::theme::Color {
    let ch = |v: f32| (v.clamp(0., 1.) * 255.).round() as u8;
    mt_core::theme::Color {
        r: ch(c.r),
        g: ch(c.g),
        b: ch(c.b),
        a: ch(c.a),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn theme_spec_roundtrip_preserves_tokens_and_shape() {
        for kind in [Kind::Prototype, Kind::News, Kind::Console] {
            let p = kind.palette().with_pack(Pack::None);
            let spec = p.to_theme_spec("copy", "副本");
            assert_eq!(spec.light.is_some(), !p.dark);
            assert_eq!(spec.dark.is_some(), p.dark);
            let mode = if p.dark {
                mt_core::theme::ThemeMode::Dark
            } else {
                mt_core::theme::ThemeMode::Light
            };
            let resolved = spec.resolve(mode).unwrap();
            let back = Palette::from_resolved(&resolved);
            assert_eq!(back.dark, p.dark);
            assert_eq!(back.serif, p.serif);
            assert_eq!(back.sharp, p.sharp);
            assert_eq!(back.shell, p.shell);
            for (a, b) in [
                (p.bg, back.bg),
                (p.panel, back.panel),
                (p.ink, back.ink),
                (p.accent, back.accent),
                (p.accent_ink, back.accent_ink),
                (p.on_accent, back.on_accent),
                (p.nav, back.nav),
                (p.nav_line, back.nav_line),
            ] {
                assert_eq!(theme_color(a), theme_color(b));
            }
            // 另一模式缺省回退：仍解析为原模式，dark 标记不翻。
            let fallback = spec
                .resolve(if p.dark {
                    mt_core::theme::ThemeMode::Light
                } else {
                    mt_core::theme::ThemeMode::Dark
                })
                .unwrap();
            assert_eq!(fallback.dark, p.dark);
        }
    }
}

/// 生成封面用的八组渐变（照原版「渐变 + 首字母」的兜底封面配色）。
pub const COVER_GRADIENTS: [(u32, u32); 8] = [
    (0x2f4f4a, 0x0f2a26),
    (0x4a2f4a, 0x1b1220),
    (0x8a5a15, 0x3b2a12),
    (0x2b3a5c, 0x121a2c),
    (0x6b2f2f, 0x2a1212),
    (0x3f4a2f, 0x1a1f12),
    (0x53306b, 0x1e1226),
    (0x7a4a2a, 0x2e1a0f),
];

/// 稳定的封面配色下标（对 slug 做 FNV-1a，避免每次渲染跳色）。
pub fn gradient_for(seed: &str) -> (u32, u32) {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in seed.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    COVER_GRADIENTS[(h % COVER_GRADIENTS.len() as u64) as usize]
}
