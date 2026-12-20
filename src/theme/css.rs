//! 把原型 `player.css` 里的颜色值解析成 `Rgba`。

use super::*;

/// 只认 CSS 变量式的换肤：`--accent: #7c5cff;`
pub(crate) fn css_color(v: &str) -> Option<gpui::Rgba> {
    let v = v.trim().trim_end_matches(';').trim();
    let hex = v.strip_prefix('#')?;
    if !hex.is_ascii() {
        return None;
    }
    let h = |s: &str| u8::from_str_radix(s, 16).ok();
    match hex.len() {
        3 => {
            let r = h(&hex[0..1].repeat(2))?;
            let g = h(&hex[1..2].repeat(2))?;
            let b = h(&hex[2..3].repeat(2))?;
            Some(rgba(u32::from_be_bytes([r, g, b, 0xff])))
        }
        6 => {
            let r = h(&hex[0..2])?;
            let g = h(&hex[2..4])?;
            let b = h(&hex[4..6])?;
            Some(rgba(u32::from_be_bytes([r, g, b, 0xff])))
        }
        8 => {
            let r = h(&hex[0..2])?;
            let g = h(&hex[2..4])?;
            let b = h(&hex[4..6])?;
            let a = h(&hex[6..8])?;
            Some(rgba(u32::from_be_bytes([r, g, b, a])))
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn non_ascii_hex_is_rejected_without_panicking() {
        assert!(css_color("#你好").is_none());
        assert!(css_color("#abc").is_some());
        assert!(css_color("#7c5cff").is_some());
        assert!(css_color("#7c5cff80").is_some());
    }
}
