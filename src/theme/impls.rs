//! `Palette` 的便捷取值：圆角、字体、洗底色、阴影、封面渐变。

use super::*;
use gpui::{Pixels, Rgba, px, rgb, rgba};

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
