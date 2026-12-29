//! 颜色值：主题文件里统一写成 `#rgb` / `#rrggbb` / `#rrggbbaa`。

use serde::{Deserialize, Deserializer, Serialize, Serializer};
use std::fmt;

/// 8 位 RGBA 颜色。解析/格式化都走十六进制文本，派生（混色、对比度）在领域层完成。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Color {
    pub r: u8,
    pub g: u8,
    pub b: u8,
    pub a: u8,
}

impl Color {
    pub const BLACK: Color = Color {
        r: 0,
        g: 0,
        b: 0,
        a: 255,
    };
    pub const WHITE: Color = Color {
        r: 255,
        g: 255,
        b: 255,
        a: 255,
    };

    /// 只接受 `#rgb`、`#rrggbb`、`#rrggbbaa`（大小写不限）。
    pub fn parse(raw: &str) -> Result<Self, String> {
        let text = raw.trim();
        let Some(hex) = text.strip_prefix('#') else {
            return Err(format!("颜色必须写成 #rgb / #rrggbb / #rrggbbaa：{raw}"));
        };
        if !hex.is_ascii() {
            return Err(format!("颜色含非 ASCII 十六进制字符：{raw}"));
        }
        let byte =
            |s: &str| u8::from_str_radix(s, 16).map_err(|_| format!("颜色不是合法十六进制：{raw}"));
        match hex.len() {
            3 => Ok(Color {
                r: byte(&hex[0..1])? * 0x11,
                g: byte(&hex[1..2])? * 0x11,
                b: byte(&hex[2..3])? * 0x11,
                a: 255,
            }),
            6 => Ok(Color {
                r: byte(&hex[0..2])?,
                g: byte(&hex[2..4])?,
                b: byte(&hex[4..6])?,
                a: 255,
            }),
            8 => Ok(Color {
                r: byte(&hex[0..2])?,
                g: byte(&hex[2..4])?,
                b: byte(&hex[4..6])?,
                a: byte(&hex[6..8])?,
            }),
            _ => Err(format!("颜色长度必须是 3 / 6 / 8 位十六进制：{raw}")),
        }
    }

    /// 不透明颜色输出 6 位，带 alpha 的输出 8 位。
    pub fn to_hex(self) -> String {
        if self.a == 255 {
            format!("#{:02x}{:02x}{:02x}", self.r, self.g, self.b)
        } else {
            format!("#{:02x}{:02x}{:02x}{:02x}", self.r, self.g, self.b, self.a)
        }
    }

    /// 从 0xRRGGBBAA 数值还原（与 `rgba_u32` 互逆）。
    pub fn from_rgba_u32(v: u32) -> Color {
        Color {
            r: (v >> 24) as u8,
            g: (v >> 16) as u8,
            b: (v >> 8) as u8,
            a: v as u8,
        }
    }

    /// 与 `gpui::rgba` / `from_hex` 的 0xRRGGBBAA 数值一致。
    pub fn rgba_u32(self) -> u32 {
        (u32::from(self.r) << 24)
            | (u32::from(self.g) << 16)
            | (u32::from(self.b) << 8)
            | u32::from(self.a)
    }

    /// 线性混色：`t=0` 得到 `self`，`t=1` 得到 `other`；alpha 同步混。
    pub fn mix(self, other: Color, t: f32) -> Color {
        let t = t.clamp(0.0, 1.0);
        let ch = |a: u8, b: u8| -> u8 {
            (f32::from(a) * (1. - t) + f32::from(b) * t)
                .round()
                .clamp(0., 255.) as u8
        };
        Color {
            r: ch(self.r, other.r),
            g: ch(self.g, other.g),
            b: ch(self.b, other.b),
            a: ch(self.a, other.a),
        }
    }

    pub fn with_alpha(self, alpha: f32) -> Color {
        Color {
            a: (alpha.clamp(0., 1.) * 255.).round() as u8,
            ..self
        }
    }

    /// WCAG 相对亮度（忽略 alpha）。
    pub fn luminance(self) -> f64 {
        let lin = |c: u8| {
            let s = f64::from(c) / 255.;
            if s <= 0.04045 {
                s / 12.92
            } else {
                ((s + 0.055) / 1.055).powf(2.4)
            }
        };
        0.2126 * lin(self.r) + 0.7152 * lin(self.g) + 0.0722 * lin(self.b)
    }

    /// WCAG 对比度（1.0–21.0，忽略 alpha）。
    pub fn contrast(self, other: Color) -> f64 {
        let a = self.luminance();
        let b = other.luminance();
        let (hi, lo) = if a >= b { (a, b) } else { (b, a) };
        (hi + 0.05) / (lo + 0.05)
    }

    /// 在黑色和白色里挑一个在 `self` 上对比度更高的前景色。
    pub fn best_on(self) -> Color {
        if self.contrast(Color::WHITE) >= self.contrast(Color::BLACK) {
            Color::WHITE
        } else {
            Color::BLACK
        }
    }

    /// 把当前颜色朝黑/白调整到与 `other` 至少达到 `min` 对比度；已达标返回自身。
    pub fn ensure_contrast(self, other: Color, min: f64) -> Color {
        if self.contrast(other) >= min {
            return self;
        }
        let target = if Color::BLACK.contrast(other) >= Color::WHITE.contrast(other) {
            Color::BLACK
        } else {
            Color::WHITE
        };
        if self.mix(target, 1.0).contrast(other) < min {
            return target;
        }
        let (mut lo, mut hi) = (0.0f32, 1.0f32);
        for _ in 0..20 {
            let mid = (lo + hi) / 2.0;
            if self.mix(target, mid).contrast(other) >= min {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        self.mix(target, hi)
    }
}

impl fmt::Display for Color {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.to_hex())
    }
}

impl Serialize for Color {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(&self.to_hex())
    }
}

impl<'de> Deserialize<'de> for Color {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        let text = String::deserialize(d)?;
        Color::parse(&text).map_err(serde::de::Error::custom)
    }
}
