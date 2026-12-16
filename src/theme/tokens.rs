//! 固定色令牌：不随 6 套主题变的媒体遮罩 / 叠层 / 设计稿专用色。
//!
//! 这些值原先以 `rgba(0x…)` 散在 30 多个页面里。它们**不是**主题语义色
//! （主题色请继续读 `Palette` 字段），所以不进 `Palette`，但必须收口到这里：
//! - 页面渲染代码不再出现裸十六进制；
//! - 以后要调「视频遮罩/术语标记/海报纸张」只改一处。
//!
//! 命名里的两位十六进制后缀是 alpha（GPUI 的 `rgba(0xRRGGBBAA)` 口径）。

use gpui::{Rgba, rgba};

// —— 透明 / 黑白叠层 ——
pub fn clear() -> Rgba {
    rgba(0x00000000)
}
pub fn white_0() -> Rgba {
    rgba(0xffffff00)
}
pub fn white_03() -> Rgba {
    rgba(0xffffff08)
}
pub fn white_04() -> Rgba {
    rgba(0xffffff0a)
}
pub fn white_08() -> Rgba {
    rgba(0xffffff14)
}
pub fn white_17() -> Rgba {
    rgba(0xffffff2b)
}
pub fn white_18() -> Rgba {
    rgba(0xffffff2e)
}
pub fn white_19() -> Rgba {
    rgba(0xffffff30)
}
pub fn white_20() -> Rgba {
    rgba(0xffffff33)
}
pub fn white_53() -> Rgba {
    rgba(0xffffff88)
}
pub fn white_80() -> Rgba {
    rgba(0xffffffcc)
}
pub fn white_87() -> Rgba {
    rgba(0xffffffdd)
}
pub fn white_91() -> Rgba {
    rgba(0xffffffe8)
}
pub fn white_solid() -> Rgba {
    rgba(0xffffffff)
}
pub fn black_0() -> Rgba {
    rgba(0x000000)
}
/// 与浏览器 SVG 默认填充一致的不透明纯黑。
pub fn black_solid() -> Rgba {
    rgba(0x000000ff)
}
pub fn black_18() -> Rgba {
    rgba(0x0000002e)
}
pub fn black_40() -> Rgba {
    rgba(0x00000066)
}
pub fn black_58() -> Rgba {
    rgba(0x00000094)
}
pub fn black_60() -> Rgba {
    rgba(0x00000099)
}
pub fn black_67() -> Rgba {
    rgba(0x000000aa)
}
pub fn black_70() -> Rgba {
    rgba(0x000000b3)
}
pub fn black_72() -> Rgba {
    rgba(0x000000b8)
}
pub fn black_80() -> Rgba {
    rgba(0x000000cc)
}
pub fn black_85() -> Rgba {
    rgba(0x000000d9)
}
pub fn black_90() -> Rgba {
    rgba(0x000000e6)
}

// —— 外壳：苹果/Spotify 导航激活态、警示红 ——
pub fn apple_nav_bg() -> Rgba {
    rgba(0xefe4f8ff)
}
pub fn apple_accent() -> Rgba {
    rgba(0x7d2bbd)
}
pub fn spotify_nav_bg() -> Rgba {
    rgba(0x1f1f1f)
}
pub fn alert_red() -> Rgba {
    rgba(0xc4503cff)
}
pub fn mini_red() -> Rgba {
    rgba(0xd13438)
}

// —— 报纸 / 影集 / 播控台 / 放大版 的设计稿固定色 ——
pub fn news_ink() -> Rgba {
    rgba(0x14130fff)
}
pub fn news_paper() -> Rgba {
    rgba(0xfaf8f3ff)
}
pub fn news_hair() -> Rgba {
    rgba(0x14130f2e)
}
pub fn plate_dim() -> Rgba {
    rgba(0x15140f6b)
}
pub fn console_bg() -> Rgba {
    rgba(0x0b0d0e)
}
pub fn tab_dark() -> Rgba {
    rgba(0x0e0f11ff)
}
pub fn maxi_paper() -> Rgba {
    rgba(0xf1f0ea)
}

// —— 海报（`pages/home/poster.rs`）：纸张纤维与印刷油墨 ——
pub fn poster_paper() -> Rgba {
    rgba(0xf2ece1)
}
pub fn poster_ink() -> Rgba {
    rgba(0x14120f)
}
pub fn poster_red() -> Rgba {
    rgba(0xfd5c47)
}
pub fn poster_fiber() -> Rgba {
    rgba(0x14120f06)
}
pub fn poster_speck() -> Rgba {
    rgba(0x14120f14)
}
pub fn poster_warm_text() -> Rgba {
    rgba(0x6b6255)
}
pub fn poster_shadow_text() -> Rgba {
    rgba(0x3b342a)
}
pub fn poster_dark() -> Rgba {
    rgba(0x1a1712)
}

// —— 主题包：玻璃辉光与 CRT 显像管叠层（`app/theme.rs`）——
pub fn glass_glow_a() -> Rgba {
    rgba(0x8fe3ff24)
}
pub fn glass_glow_b() -> Rgba {
    rgba(0xc9b4ff1f)
}
pub fn glass_alt_a() -> Rgba {
    rgba(0xff9ec72e)
}
pub fn glass_alt_b() -> Rgba {
    rgba(0x9fd8ff33)
}
pub fn crt_bracket() -> Rgba {
    rgba(0x9fb3a85c)
}
pub fn crt_phosphor() -> Rgba {
    rgba(0x3f7f5f0a)
}
pub fn crt_band_start() -> Rgba {
    rgba(0xd5ddd800)
}
pub fn crt_band() -> Rgba {
    rgba(0xd5ddd814)
}
pub fn crt_bezel_hi() -> Rgba {
    rgba(0xc8d6cd0f)
}
pub fn crt_fringe_red() -> Rgba {
    rgba(0xff3b3014)
}
pub fn crt_fringe_cyan() -> Rgba {
    rgba(0x6fe0ff12)
}

// —— 播控台 / 影集强调色的淡底（真壳按主题的 rgba 常量）——
pub fn console_accent_06() -> Rgba {
    rgba(0xd8a33c0f)
}
pub fn console_accent_07() -> Rgba {
    rgba(0xd8a33c12)
}
pub fn console_accent_08() -> Rgba {
    rgba(0xd8a33c14)
}
/// 真壳 `.listen-card.selected`：`color-mix(accent 9%, panel)`。
pub fn console_accent_09() -> Rgba {
    rgba(0xd8a33c17)
}
pub fn console_accent_10() -> Rgba {
    rgba(0xd8a33c1f)
}
pub fn console_accent_15() -> Rgba {
    rgba(0xd8a33c26)
}
pub fn plate_accent_10() -> Rgba {
    rgba(0xc8b98f1a)
}

// —— 查词术语标记（`site/player.css:552-556` 与三态）——
pub fn term_slang() -> Rgba {
    rgba(0xd9a15bd9)
}
pub fn term_idiom() -> Rgba {
    rgba(0xb48ad6d9)
}
pub fn term_phrasal() -> Rgba {
    rgba(0x74a9d8d9)
}
pub fn term_collocation() -> Rgba {
    rgba(0x6fbf8fd9)
}
pub fn term_learning() -> Rgba {
    rgba(0xd9a15bcc)
}
pub fn term_known() -> Rgba {
    rgba(0x6fbf8fbf)
}

// —— 精听练习：正确绿 / 错误红 ——
pub fn practice_ok() -> Rgba {
    rgba(0x6fbf8fff)
}
pub fn practice_bad() -> Rgba {
    rgba(0xc96363ff)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// alpha 后缀与 `Rgba::a` 一致（防止改名时把透明度写错）。
    #[test]
    fn alpha_suffix_matches_channel() {
        let cases = [
            (clear(), 0.0),
            (white_04(), 0x0a as f32 / 255.),
            (white_87(), 0xdd as f32 / 255.),
            (white_solid(), 1.0),
            (black_40(), 0x66 as f32 / 255.),
            (black_90(), 0xe6 as f32 / 255.),
            (term_slang(), 0xd9 as f32 / 255.),
        ];
        for (c, a) in cases {
            assert!((c.a - a).abs() < 1e-4, "{c:?} 期望 alpha {a}");
        }
    }
}
