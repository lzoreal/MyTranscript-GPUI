//! `Palette` 的便捷取值：圆角、字体、洗底色、阴影、封面渐变。

use super::*;

impl Palette {
    /// 圆角：报纸 / 影集 / 播控台一律直角。
    pub fn r(&self, v: f32) -> Pixels {
        px(if self.sharp { 0. } else { v })
    }

    /// 标题字体：报纸 / 影集用衬线，其余主题跟着系统无衬线（对应各主题覆盖 --serif）。
    pub fn font(&self) -> &'static str {
        if self.pack == Pack::Surveillance {
            return "Bahnschrift";
        }
        if self.pack.mono() {
            return "Consolas";
        }
        if self.serif { "Georgia" } else { "Segoe UI" }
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

    pub fn hair(&self) -> Rgba {
        self.line
    }

    pub fn shadow(&self) -> Rgba {
        if self.dark {
            rgba(0x000000a6)
        } else {
            rgba(0x14130f2e)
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
