//! 颜色解析与派生：复用 `mt_core::theme::Color`（sRGB 十六进制、混色、WCAG 对比度）。

use mt_core::theme::Color as HexColor;
use nsh_core::prelude::*;

/// 解析后的 RGBA：`r/g/b` 0–255，`a` 0–1。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct Rgba {
    pub r: u32,
    pub g: u32,
    pub b: u32,
    pub a: f64,
}

/// 颜色工具（`#rgb` / `#rgba` / `#rrggbb` / `#rrggbbaa`）。
#[module]
pub struct Color;

/// 与主题入口一致：额外接受 `#rgba`，展开成 `#rrggbbaa` 后再交给 `mt-core` 解析。
fn parse_hex(raw: &str) -> Result<HexColor, String> {
    let text = raw.trim();
    let Some(hex) = text.strip_prefix('#') else {
        return Err(format!("颜色必须写成 #rgb / #rgba / #rrggbb / #rrggbbaa：{raw}"));
    };
    if hex.len() == 4 && hex.is_ascii() {
        let full: String = hex.chars().flat_map(|c| [c, c]).collect();
        return HexColor::parse(&format!("#{full}"));
    }
    HexColor::parse(text)
}

#[module]
impl Color {
    /// 解析十六进制颜色；非法返回 null。
    pub fn parse(hex: String) -> Option<Rgba> {
        parse_hex(&hex).ok().map(|c| Rgba {
            r: u32::from(c.r),
            g: u32::from(c.g),
            b: u32::from(c.b),
            a: f64::from(c.a) / 255.0,
        })
    }

    /// 规范化为小写十六进制：不透明输出 6 位，带 alpha 输出 8 位。
    pub fn normalize(hex: String) -> Option<String> {
        parse_hex(&hex).ok().map(HexColor::to_hex)
    }

    /// 是否为合法的 `#rgb` / `#rgba` / `#rrggbb` / `#rrggbbaa`。
    pub fn is_hex(input: String) -> bool {
        let text = input.trim();
        let Some(hex) = text.strip_prefix('#') else {
            return false;
        };
        matches!(hex.len(), 3 | 4 | 6 | 8) && hex.bytes().all(|b| b.is_ascii_hexdigit())
    }

    /// 线性混色（含 alpha）：`t=0` 为 `a`，`t=1` 为 `b`。
    pub fn mix(a: String, b: String, t: f64) -> Result<String, String> {
        let x = parse_hex(&a)?;
        let y = parse_hex(&b)?;
        Ok(x.mix(y, t as f32).to_hex())
    }

    /// 替换 alpha（0–1）。
    pub fn with_alpha(color: String, alpha: f64) -> Result<String, String> {
        Ok(parse_hex(&color)?.with_alpha(alpha as f32).to_hex())
    }

    /// WCAG 相对亮度（忽略 alpha）。
    pub fn luminance(color: String) -> Result<f64, String> {
        Ok(parse_hex(&color)?.luminance())
    }

    /// WCAG 对比度（1.0–21.0，忽略 alpha）。
    pub fn contrast(a: String, b: String) -> Result<f64, String> {
        Ok(parse_hex(&a)?.contrast(parse_hex(&b)?))
    }

    /// 黑 / 白中在 `bg` 上对比度更高的前景色。
    pub fn best_on(bg: String) -> Result<String, String> {
        Ok(parse_hex(&bg)?.best_on().to_hex())
    }

    /// 把 `fg` 朝黑或白调整到与 `bg` 至少达到 `min` 对比度；已达标原样返回。
    pub fn ensure_contrast(fg: String, bg: String, min: f64) -> Result<String, String> {
        Ok(parse_hex(&fg)?.ensure_contrast(parse_hex(&bg)?, min).to_hex())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_short_and_alpha_forms() {
        assert_eq!(Color::normalize("#FFF".into()).as_deref(), Some("#ffffff"));
        assert_eq!(Color::normalize(" #1234 ".into()).as_deref(), Some("#11223344"));
        assert_eq!(Color::normalize("nope".into()), None);
        assert!(Color::is_hex("#abc".into()));
        assert!(!Color::is_hex("#ab".into()));
        let rgba = Color::parse("#11223380".into()).unwrap();
        assert_eq!((rgba.r, rgba.g, rgba.b), (0x11, 0x22, 0x33));
        assert!((rgba.a - 128.0 / 255.0).abs() < 1e-9);
    }

    #[test]
    fn derives_mix_contrast_like_mt_core() {
        assert_eq!(Color::mix("#000000".into(), "#ffffff".into(), 0.5).unwrap(), "#808080");
        assert_eq!(Color::best_on("#ffffff".into()).unwrap(), "#000000");
        assert!(Color::contrast("#000000".into(), "#ffffff".into()).unwrap() > 20.0);
        let fixed = Color::ensure_contrast("#777777".into(), "#ffffff".into(), 4.5).unwrap();
        assert!(Color::contrast(fixed, "#ffffff".into()).unwrap() >= 4.5);
    }
}
