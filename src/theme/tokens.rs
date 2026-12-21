//! 固定色令牌：不随 6 套主题变的媒体遮罩 / 叠层 / 设计稿专用色。
//!
//! 这些值原先以 `rgba(0x…)` 散在 30 多个页面里。它们**不是**主题语义色
//! （主题色请继续读 `Palette` 字段），所以不进 `Palette`，但必须收口到这里：
//! - 页面渲染代码不再出现裸十六进制；
//! - 以后要调「视频遮罩/术语标记/海报纸张」只改一处。
//!
//! 命名里的两位十六进制后缀是 alpha（GPUI 的 `rgba(0xRRGGBBAA)` 口径）。

use gpui::{Rgba, rgb, rgba};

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

// —— 页面/播放器固定色（2026-12-21 裸色值收口）——
// 这些是各主题页面/播放器设计稿里的固定色，按原值收口到令牌表，页面代码不再写十六进制。
// 函数名里的 `rgb_/rgba_` 与十六进制就是原字面量，方便回溯；新代码请优先使用语义色板字段或上方命名令牌。
pub fn fixed_rgba_fd5c4766() -> Rgba {
    rgba(0xfd5c4766)
}
pub fn fixed_rgb_000000() -> Rgba {
    rgb(0x000000)
}
pub fn fixed_rgb_040406() -> Rgba {
    rgb(0x040406)
}
pub fn fixed_rgb_04060d() -> Rgba {
    rgb(0x04060d)
}
pub fn fixed_rgb_06101c() -> Rgba {
    rgb(0x06101c)
}
pub fn fixed_rgb_070708() -> Rgba {
    rgb(0x070708)
}
pub fn fixed_rgb_07070c() -> Rgba {
    rgb(0x07070c)
}
pub fn fixed_rgb_070d1a() -> Rgba {
    rgb(0x070d1a)
}
pub fn fixed_rgb_0a0a0a() -> Rgba {
    rgb(0x0a0a0a)
}
pub fn fixed_rgb_0a0a0b() -> Rgba {
    rgb(0x0a0a0b)
}
pub fn fixed_rgb_0a0b0c() -> Rgba {
    rgb(0x0a0b0c)
}
pub fn fixed_rgb_0b0b0c() -> Rgba {
    rgb(0x0b0b0c)
}
pub fn fixed_rgb_0b0d0f() -> Rgba {
    rgb(0x0b0d0f)
}
pub fn fixed_rgb_121212() -> Rgba {
    rgb(0x121212)
}
pub fn fixed_rgb_140b0a() -> Rgba {
    rgb(0x140b0a)
}
pub fn fixed_rgb_141008() -> Rgba {
    rgb(0x141008)
}
pub fn fixed_rgb_14100f() -> Rgba {
    rgb(0x14100f)
}
pub fn fixed_rgb_141417() -> Rgba {
    rgb(0x141417)
}
pub fn fixed_rgb_151311() -> Rgba {
    rgb(0x151311)
}
pub fn fixed_rgb_151413() -> Rgba {
    rgb(0x151413)
}
pub fn fixed_rgb_16223a() -> Rgba {
    rgb(0x16223a)
}
pub fn fixed_rgb_19191d() -> Rgba {
    rgb(0x19191d)
}
pub fn fixed_rgb_1d2023() -> Rgba {
    rgb(0x1d2023)
}
pub fn fixed_rgb_1db954() -> Rgba {
    rgb(0x1db954)
}
pub fn fixed_rgb_262320() -> Rgba {
    rgb(0x262320)
}
pub fn fixed_rgb_2a2c2e() -> Rgba {
    rgb(0x2a2c2e)
}
pub fn fixed_rgb_2c2c2c() -> Rgba {
    rgb(0x2c2c2c)
}
pub fn fixed_rgb_2f3d1a() -> Rgba {
    rgb(0x2f3d1a)
}
pub fn fixed_rgb_3356ff() -> Rgba {
    rgb(0x3356ff)
}
pub fn fixed_rgb_4d534e() -> Rgba {
    rgb(0x4d534e)
}
pub fn fixed_rgb_4d6bff() -> Rgba {
    rgb(0x4d6bff)
}
pub fn fixed_rgb_5f5f66() -> Rgba {
    rgb(0x5f5f66)
}
pub fn fixed_rgb_6d756f() -> Rgba {
    rgb(0x6d756f)
}
pub fn fixed_rgb_7d2bbd() -> Rgba {
    rgb(0x7d2bbd)
}
pub fn fixed_rgb_8ea6c6() -> Rgba {
    rgb(0x8ea6c6)
}
pub fn fixed_rgb_9b4bd6() -> Rgba {
    rgb(0x9b4bd6)
}
pub fn fixed_rgb_9db3d4() -> Rgba {
    rgb(0x9db3d4)
}
pub fn fixed_rgb_a3b8d5() -> Rgba {
    rgb(0xa3b8d5)
}
pub fn fixed_rgb_b7f22f() -> Rgba {
    rgb(0xb7f22f)
}
pub fn fixed_rgb_c6ff3d() -> Rgba {
    rgb(0xc6ff3d)
}
pub fn fixed_rgb_deddd6() -> Rgba {
    rgb(0xdeddd6)
}
pub fn fixed_rgb_e10d00() -> Rgba {
    rgb(0xe10d00)
}
pub fn fixed_rgb_e3e2db() -> Rgba {
    rgb(0xe3e2db)
}
pub fn fixed_rgb_e6efff() -> Rgba {
    rgb(0xe6efff)
}
pub fn fixed_rgb_e9eef8() -> Rgba {
    rgb(0xe9eef8)
}
pub fn fixed_rgb_eceae2() -> Rgba {
    rgb(0xeceae2)
}
pub fn fixed_rgb_eef3fb() -> Rgba {
    rgb(0xeef3fb)
}
pub fn fixed_rgb_eef7ff() -> Rgba {
    rgb(0xeef7ff)
}
pub fn fixed_rgb_f0efe9() -> Rgba {
    rgb(0xf0efe9)
}
pub fn fixed_rgb_f1f0ea() -> Rgba {
    rgb(0xf1f0ea)
}
pub fn fixed_rgb_f3f2ec() -> Rgba {
    rgb(0xf3f2ec)
}
pub fn fixed_rgb_f7f4ee() -> Rgba {
    rgb(0xf7f4ee)
}
pub fn fixed_rgb_fbe4e1() -> Rgba {
    rgb(0xfbe4e1)
}
pub fn fixed_rgb_fd5c47() -> Rgba {
    rgb(0xfd5c47)
}
pub fn fixed_rgb_ff3b2f() -> Rgba {
    rgb(0xff3b2f)
}
pub fn fixed_rgb_ff7a64() -> Rgba {
    rgb(0xff7a64)
}
pub fn fixed_rgb_ff9ec7() -> Rgba {
    rgb(0xff9ec7)
}
pub fn fixed_rgb_ffffff() -> Rgba {
    rgb(0xffffff)
}
pub fn fixed_rgb_ffffffff() -> Rgba {
    rgb(0xffffffff)
}
pub fn fixed_rgba_0000000d() -> Rgba {
    rgba(0x0000000d)
}
pub fn fixed_rgba_00000014() -> Rgba {
    rgba(0x00000014)
}
pub fn fixed_rgba_00000017() -> Rgba {
    rgba(0x00000017)
}
pub fn fixed_rgba_0000001a() -> Rgba {
    rgba(0x0000001a)
}
pub fn fixed_rgba_00000033() -> Rgba {
    rgba(0x00000033)
}
pub fn fixed_rgba_0000003d() -> Rgba {
    rgba(0x0000003d)
}
pub fn fixed_rgba_00000057() -> Rgba {
    rgba(0x00000057)
}
pub fn fixed_rgba_00000059() -> Rgba {
    rgba(0x00000059)
}
pub fn fixed_rgba_00000067() -> Rgba {
    rgba(0x00000067)
}
pub fn fixed_rgba_0000006b() -> Rgba {
    rgba(0x0000006b)
}
pub fn fixed_rgba_00000073() -> Rgba {
    rgba(0x00000073)
}
pub fn fixed_rgba_00000075() -> Rgba {
    rgba(0x00000075)
}
pub fn fixed_rgba_00000080() -> Rgba {
    rgba(0x00000080)
}
pub fn fixed_rgba_00000085() -> Rgba {
    rgba(0x00000085)
}
pub fn fixed_rgba_0000008a() -> Rgba {
    rgba(0x0000008a)
}
pub fn fixed_rgba_0000008c() -> Rgba {
    rgba(0x0000008c)
}
pub fn fixed_rgba_00000090() -> Rgba {
    rgba(0x00000090)
}
pub fn fixed_rgba_000000a6() -> Rgba {
    rgba(0x000000a6)
}
pub fn fixed_rgba_000000c4() -> Rgba {
    rgba(0x000000c4)
}
pub fn fixed_rgba_000000c7() -> Rgba {
    rgba(0x000000c7)
}
pub fn fixed_rgba_000000e0() -> Rgba {
    rgba(0x000000e0)
}
pub fn fixed_rgba_000000eb() -> Rgba {
    rgba(0x000000eb)
}
pub fn fixed_rgba_000000f0() -> Rgba {
    rgba(0x000000f0)
}
pub fn fixed_rgba_00040ef2() -> Rgba {
    rgba(0x00040ef2)
}
pub fn fixed_rgba_020403ff() -> Rgba {
    rgba(0x020403ff)
}
pub fn fixed_rgba_020504f0() -> Rgba {
    rgba(0x020504f0)
}
pub fn fixed_rgba_0208058a() -> Rgba {
    rgba(0x0208058a)
}
pub fn fixed_rgba_03060dff() -> Rgba {
    rgba(0x03060dff)
}
pub fn fixed_rgba_030705eb() -> Rgba {
    rgba(0x030705eb)
}
pub fn fixed_rgba_04071100() -> Rgba {
    rgba(0x04071100)
}
pub fn fixed_rgba_040711a8() -> Rgba {
    rgba(0x040711a8)
}
pub fn fixed_rgba_040812ff() -> Rgba {
    rgba(0x040812ff)
}
pub fn fixed_rgba_040c08b8() -> Rgba {
    rgba(0x040c08b8)
}
pub fn fixed_rgba_040c08f0() -> Rgba {
    rgba(0x040c08f0)
}
pub fn fixed_rgba_04120aff() -> Rgba {
    rgba(0x04120aff)
}
pub fn fixed_rgba_05050900() -> Rgba {
    rgba(0x05050900)
}
pub fn fixed_rgba_050509c9() -> Rgba {
    rgba(0x050509c9)
}
pub fn fixed_rgba_050509cf() -> Rgba {
    rgba(0x050509cf)
}
pub fn fixed_rgba_050b088c() -> Rgba {
    rgba(0x050b088c)
}
pub fn fixed_rgba_050c09b8() -> Rgba {
    rgba(0x050c09b8)
}
pub fn fixed_rgba_050e0ab8() -> Rgba {
    rgba(0x050e0ab8)
}
pub fn fixed_rgba_05101bff() -> Rgba {
    rgba(0x05101bff)
}
pub fn fixed_rgba_060a08ff() -> Rgba {
    rgba(0x060a08ff)
}
pub fn fixed_rgba_060a0cdb() -> Rgba {
    rgba(0x060a0cdb)
}
pub fn fixed_rgba_060a0cf0() -> Rgba {
    rgba(0x060a0cf0)
}
pub fn fixed_rgba_060a1466() -> Rgba {
    rgba(0x060a1466)
}
pub fn fixed_rgba_060b1566() -> Rgba {
    rgba(0x060b1566)
}
pub fn fixed_rgba_06101cff() -> Rgba {
    rgba(0x06101cff)
}
pub fn fixed_rgba_06120aff() -> Rgba {
    rgba(0x06120aff)
}
pub fn fixed_rgba_07070800() -> Rgba {
    rgba(0x07070800)
}
pub fn fixed_rgba_070708ff() -> Rgba {
    rgba(0x070708ff)
}
pub fn fixed_rgba_070c17ff() -> Rgba {
    rgba(0x070c17ff)
}
pub fn fixed_rgba_08050300() -> Rgba {
    rgba(0x08050300)
}
pub fn fixed_rgba_080503c7() -> Rgba {
    rgba(0x080503c7)
}
pub fn fixed_rgba_08080ac7() -> Rgba {
    rgba(0x08080ac7)
}
pub fn fixed_rgba_08080acc() -> Rgba {
    rgba(0x08080acc)
}
pub fn fixed_rgba_08080ae6() -> Rgba {
    rgba(0x08080ae6)
}
pub fn fixed_rgba_08090af2() -> Rgba {
    rgba(0x08090af2)
}
pub fn fixed_rgba_08090aff() -> Rgba {
    rgba(0x08090aff)
}
pub fn fixed_rgba_080b0dff() -> Rgba {
    rgba(0x080b0dff)
}
pub fn fixed_rgba_080c0aff() -> Rgba {
    rgba(0x080c0aff)
}
pub fn fixed_rgba_080e1a6b() -> Rgba {
    rgba(0x080e1a6b)
}
pub fn fixed_rgba_090e1abd() -> Rgba {
    rgba(0x090e1abd)
}
pub fn fixed_rgba_090e1aff() -> Rgba {
    rgba(0x090e1aff)
}
pub fn fixed_rgba_090f1b6b() -> Rgba {
    rgba(0x090f1b6b)
}
pub fn fixed_rgba_09101e00() -> Rgba {
    rgba(0x09101e00)
}
pub fn fixed_rgba_09101e57() -> Rgba {
    rgba(0x09101e57)
}
pub fn fixed_rgba_0a0a0aff() -> Rgba {
    rgba(0x0a0a0aff)
}
pub fn fixed_rgba_0a0a0ccc() -> Rgba {
    rgba(0x0a0a0ccc)
}
pub fn fixed_rgba_0a0a0ce0() -> Rgba {
    rgba(0x0a0a0ce0)
}
pub fn fixed_rgba_0a0a0ceb() -> Rgba {
    rgba(0x0a0a0ceb)
}
pub fn fixed_rgba_0a0b0cff() -> Rgba {
    rgba(0x0a0b0cff)
}
pub fn fixed_rgba_0a0e0cff() -> Rgba {
    rgba(0x0a0e0cff)
}
pub fn fixed_rgba_0a101e38() -> Rgba {
    rgba(0x0a101e38)
}
pub fn fixed_rgba_0a122038() -> Rgba {
    rgba(0x0a122038)
}
pub fn fixed_rgba_0a12204d() -> Rgba {
    rgba(0x0a12204d)
}
pub fn fixed_rgba_0a12229c() -> Rgba {
    rgba(0x0a12229c)
}
pub fn fixed_rgba_0b0b0c0d() -> Rgba {
    rgba(0x0b0b0c0d)
}
pub fn fixed_rgba_0b0b0c1f() -> Rgba {
    rgba(0x0b0b0c1f)
}
pub fn fixed_rgba_0b0b0c8c() -> Rgba {
    rgba(0x0b0b0c8c)
}
pub fn fixed_rgba_0b0b0c9e() -> Rgba {
    rgba(0x0b0b0c9e)
}
pub fn fixed_rgba_0b0b0cff() -> Rgba {
    rgba(0x0b0b0cff)
}
pub fn fixed_rgba_0b0c0dff() -> Rgba {
    rgba(0x0b0c0dff)
}
pub fn fixed_rgba_0b0c0edb() -> Rgba {
    rgba(0x0b0c0edb)
}
pub fn fixed_rgba_0b0d0fff() -> Rgba {
    rgba(0x0b0d0fff)
}
pub fn fixed_rgba_0b100eff() -> Rgba {
    rgba(0x0b100eff)
}
pub fn fixed_rgba_0b1210ff() -> Rgba {
    rgba(0x0b1210ff)
}
pub fn fixed_rgba_0c0a07ff() -> Rgba {
    rgba(0x0c0a07ff)
}
pub fn fixed_rgba_0c0c0feb() -> Rgba {
    rgba(0x0c0c0feb)
}
pub fn fixed_rgba_0d0906ff() -> Rgba {
    rgba(0x0d0906ff)
}
pub fn fixed_rgba_0d0d11f2() -> Rgba {
    rgba(0x0d0d11f2)
}
pub fn fixed_rgba_0d1210ff() -> Rgba {
    rgba(0x0d1210ff)
}
pub fn fixed_rgba_0e1012ff() -> Rgba {
    rgba(0x0e1012ff)
}
pub fn fixed_rgba_0e1311ff() -> Rgba {
    rgba(0x0e1311ff)
}
pub fn fixed_rgba_100a06db() -> Rgba {
    rgba(0x100a06db)
}
pub fn fixed_rgba_120b06f0() -> Rgba {
    rgba(0x120b06f0)
}
pub fn fixed_rgba_120f0bff() -> Rgba {
    rgba(0x120f0bff)
}
pub fn fixed_rgba_121214d1() -> Rgba {
    rgba(0x121214d1)
}
pub fn fixed_rgba_121214eb() -> Rgba {
    rgba(0x121214eb)
}
pub fn fixed_rgba_122a55ff() -> Rgba {
    rgba(0x122a55ff)
}
pub fn fixed_rgba_131318f7() -> Rgba {
    rgba(0x131318f7)
}
pub fn fixed_rgba_140c0785() -> Rgba {
    rgba(0x140c0785)
}
pub fn fixed_rgba_141416b8() -> Rgba {
    rgba(0x141416b8)
}
pub fn fixed_rgba_141417ff() -> Rgba {
    rgba(0x141417ff)
}
pub fn fixed_rgba_141b18ff() -> Rgba {
    rgba(0x141b18ff)
}
pub fn fixed_rgba_151824ff() -> Rgba {
    rgba(0x151824ff)
}
pub fn fixed_rgba_16223a0d() -> Rgba {
    rgba(0x16223a0d)
}
pub fn fixed_rgba_16223a12() -> Rgba {
    rgba(0x16223a12)
}
pub fn fixed_rgba_16223a14() -> Rgba {
    rgba(0x16223a14)
}
pub fn fixed_rgba_16223a1f() -> Rgba {
    rgba(0x16223a1f)
}
pub fn fixed_rgba_16223a24() -> Rgba {
    rgba(0x16223a24)
}
pub fn fixed_rgba_16223a26() -> Rgba {
    rgba(0x16223a26)
}
pub fn fixed_rgba_16223a40() -> Rgba {
    rgba(0x16223a40)
}
pub fn fixed_rgba_16223a59() -> Rgba {
    rgba(0x16223a59)
}
pub fn fixed_rgba_16223a8c() -> Rgba {
    rgba(0x16223a8c)
}
pub fn fixed_rgba_16223a99() -> Rgba {
    rgba(0x16223a99)
}
pub fn fixed_rgba_16223aad() -> Rgba {
    rgba(0x16223aad)
}
pub fn fixed_rgba_16223ab3() -> Rgba {
    rgba(0x16223ab3)
}
pub fn fixed_rgba_16223aff() -> Rgba {
    rgba(0x16223aff)
}
pub fn fixed_rgba_17110ba0() -> Rgba {
    rgba(0x17110ba0)
}
pub fn fixed_rgba_17110bff() -> Rgba {
    rgba(0x17110bff)
}
pub fn fixed_rgba_17120dff() -> Rgba {
    rgba(0x17120dff)
}
pub fn fixed_rgba_17140f66() -> Rgba {
    rgba(0x17140f66)
}
pub fn fixed_rgba_17140f8c() -> Rgba {
    rgba(0x17140f8c)
}
pub fn fixed_rgba_17140fff() -> Rgba {
    rgba(0x17140fff)
}
pub fn fixed_rgba_171411f5() -> Rgba {
    rgba(0x171411f5)
}
pub fn fixed_rgba_17151c0d() -> Rgba {
    rgba(0x17151c0d)
}
pub fn fixed_rgba_17151c29() -> Rgba {
    rgba(0x17151c29)
}
pub fn fixed_rgba_17151c2e() -> Rgba {
    rgba(0x17151c2e)
}
pub fn fixed_rgba_17151c4d() -> Rgba {
    rgba(0x17151c4d)
}
pub fn fixed_rgba_17151c57() -> Rgba {
    rgba(0x17151c57)
}
pub fn fixed_rgba_17151c75() -> Rgba {
    rgba(0x17151c75)
}
pub fn fixed_rgba_17151c8c() -> Rgba {
    rgba(0x17151c8c)
}
pub fn fixed_rgba_17151c94() -> Rgba {
    rgba(0x17151c94)
}
pub fn fixed_rgba_17151cb3() -> Rgba {
    rgba(0x17151cb3)
}
pub fn fixed_rgba_17151cff() -> Rgba {
    rgba(0x17151cff)
}
pub fn fixed_rgba_17d6c438() -> Rgba {
    rgba(0x17d6c438)
}
pub fn fixed_rgba_18171cf5() -> Rgba {
    rgba(0x18171cf5)
}
pub fn fixed_rgba_182640ff() -> Rgba {
    rgba(0x182640ff)
}
pub fn fixed_rgba_192234ff() -> Rgba {
    rgba(0x192234ff)
}
pub fn fixed_rgba_1d1d1f8f() -> Rgba {
    rgba(0x1d1d1f8f)
}
pub fn fixed_rgba_1d1d1f94() -> Rgba {
    rgba(0x1d1d1f94)
}
pub fn fixed_rgba_1d1d1fff() -> Rgba {
    rgba(0x1d1d1fff)
}
pub fn fixed_rgba_1db954a6() -> Rgba {
    rgba(0x1db954a6)
}
pub fn fixed_rgba_1e2e5873() -> Rgba {
    rgba(0x1e2e5873)
}
pub fn fixed_rgba_1ed7608c() -> Rgba {
    rgba(0x1ed7608c)
}
pub fn fixed_rgba_1ed760ff() -> Rgba {
    rgba(0x1ed760ff)
}
pub fn fixed_rgba_1f2723ff() -> Rgba {
    rgba(0x1f2723ff)
}
pub fn fixed_rgba_20305cff() -> Rgba {
    rgba(0x20305cff)
}
pub fn fixed_rgba_211d1638() -> Rgba {
    rgba(0x211d1638)
}
pub fn fixed_rgba_2214098f() -> Rgba {
    rgba(0x2214098f)
}
pub fn fixed_rgba_232628ff() -> Rgba {
    rgba(0x232628ff)
}
pub fn fixed_rgba_28100eff() -> Rgba {
    rgba(0x28100eff)
}
pub fn fixed_rgba_2a282dff() -> Rgba {
    rgba(0x2a282dff)
}
pub fn fixed_rgba_2a2940ff() -> Rgba {
    rgba(0x2a2940ff)
}
pub fn fixed_rgba_2a2c2eff() -> Rgba {
    rgba(0x2a2c2eff)
}
pub fn fixed_rgba_2c351aff() -> Rgba {
    rgba(0x2c351aff)
}
pub fn fixed_rgba_2f381bff() -> Rgba {
    rgba(0x2f381bff)
}
pub fn fixed_rgba_2f3c55e6() -> Rgba {
    rgba(0x2f3c55e6)
}
pub fn fixed_rgba_2f7bff6b() -> Rgba {
    rgba(0x2f7bff6b)
}
pub fn fixed_rgba_334039ff() -> Rgba {
    rgba(0x334039ff)
}
pub fn fixed_rgba_3356ff12() -> Rgba {
    rgba(0x3356ff12)
}
pub fn fixed_rgba_3356ff40() -> Rgba {
    rgba(0x3356ff40)
}
pub fn fixed_rgba_3356ffb3() -> Rgba {
    rgba(0x3356ffb3)
}
pub fn fixed_rgba_3356ffff() -> Rgba {
    rgba(0x3356ffff)
}
pub fn fixed_rgba_382f24ff() -> Rgba {
    rgba(0x382f24ff)
}
pub fn fixed_rgba_3a2517ff() -> Rgba {
    rgba(0x3a2517ff)
}
pub fn fixed_rgba_3e1613ff() -> Rgba {
    rgba(0x3e1613ff)
}
pub fn fixed_rgba_435123ff() -> Rgba {
    rgba(0x435123ff)
}
pub fn fixed_rgba_455324ff() -> Rgba {
    rgba(0x455324ff)
}
pub fn fixed_rgba_4d5262ff() -> Rgba {
    rgba(0x4d5262ff)
}
pub fn fixed_rgba_4d6bff57() -> Rgba {
    rgba(0x4d6bff57)
}
pub fn fixed_rgba_4d6bffff() -> Rgba {
    rgba(0x4d6bffff)
}
pub fn fixed_rgba_5a5244ff() -> Rgba {
    rgba(0x5a5244ff)
}
pub fn fixed_rgba_5a6985e6() -> Rgba {
    rgba(0x5a6985e6)
}
pub fn fixed_rgba_5c2a24ff() -> Rgba {
    rgba(0x5c2a24ff)
}
pub fn fixed_rgba_6558ee33() -> Rgba {
    rgba(0x6558ee33)
}
pub fn fixed_rgba_6558ee3d() -> Rgba {
    rgba(0x6558ee3d)
}
pub fn fixed_rgba_6558eeff() -> Rgba {
    rgba(0x6558eeff)
}
pub fn fixed_rgba_6a6f80ff() -> Rgba {
    rgba(0x6a6f80ff)
}
pub fn fixed_rgba_6b635485() -> Rgba {
    rgba(0x6b635485)
}
pub fn fixed_rgba_78d2a05c() -> Rgba {
    rgba(0x78d2a05c)
}
pub fn fixed_rgba_78ffaa6b() -> Rgba {
    rgba(0x78ffaa6b)
}
pub fn fixed_rgba_78ffaa8c() -> Rgba {
    rgba(0x78ffaa8c)
}
pub fn fixed_rgba_78ffaaff() -> Rgba {
    rgba(0x78ffaaff)
}
pub fn fixed_rgba_7d2bbd33() -> Rgba {
    rgba(0x7d2bbd33)
}
pub fn fixed_rgba_7d2bbd73() -> Rgba {
    rgba(0x7d2bbd73)
}
pub fn fixed_rgba_7d2bbdff() -> Rgba {
    rgba(0x7d2bbdff)
}
pub fn fixed_rgba_7f91ff59() -> Rgba {
    rgba(0x7f91ff59)
}
pub fn fixed_rgba_8cffbe0f() -> Rgba {
    rgba(0x8cffbe0f)
}
pub fn fixed_rgba_8cffbe29() -> Rgba {
    rgba(0x8cffbe29)
}
pub fn fixed_rgba_8cffbe33() -> Rgba {
    rgba(0x8cffbe33)
}
pub fn fixed_rgba_8cffbe3d() -> Rgba {
    rgba(0x8cffbe3d)
}
pub fn fixed_rgba_8cffbe42() -> Rgba {
    rgba(0x8cffbe42)
}
pub fn fixed_rgba_8cffbe4d() -> Rgba {
    rgba(0x8cffbe4d)
}
pub fn fixed_rgba_8dffb9ff() -> Rgba {
    rgba(0x8dffb9ff)
}
pub fn fixed_rgba_8fc8ff30() -> Rgba {
    rgba(0x8fc8ff30)
}
pub fn fixed_rgba_8fe3ff17() -> Rgba {
    rgba(0x8fe3ff17)
}
pub fn fixed_rgba_8fe3ff29() -> Rgba {
    rgba(0x8fe3ff29)
}
pub fn fixed_rgba_8fe3ff3d() -> Rgba {
    rgba(0x8fe3ff3d)
}
pub fn fixed_rgba_8fe3ff4d() -> Rgba {
    rgba(0x8fe3ff4d)
}
pub fn fixed_rgba_8fe3ff6b() -> Rgba {
    rgba(0x8fe3ff6b)
}
pub fn fixed_rgba_8fe3ff8c() -> Rgba {
    rgba(0x8fe3ff8c)
}
pub fn fixed_rgba_8fe3ffeb() -> Rgba {
    rgba(0x8fe3ffeb)
}
pub fn fixed_rgba_96ffc84d() -> Rgba {
    rgba(0x96ffc84d)
}
pub fn fixed_rgba_9a9a9acc() -> Rgba {
    rgba(0x9a9a9acc)
}
pub fn fixed_rgba_9a9a9ad9() -> Rgba {
    rgba(0x9a9a9ad9)
}
pub fn fixed_rgba_9a9a9aff() -> Rgba {
    rgba(0x9a9a9aff)
}
pub fn fixed_rgba_9bd0ffd9() -> Rgba {
    rgba(0x9bd0ffd9)
}
pub fn fixed_rgba_9dffc4ff() -> Rgba {
    rgba(0x9dffc4ff)
}
pub fn fixed_rgba_9eecbe85() -> Rgba {
    rgba(0x9eecbe85)
}
pub fn fixed_rgba_9fe8ff42() -> Rgba {
    rgba(0x9fe8ff42)
}
pub fn fixed_rgba_9fe8ffff() -> Rgba {
    rgba(0x9fe8ffff)
}
pub fn fixed_rgba_a0ffcd00() -> Rgba {
    rgba(0xa0ffcd00)
}
pub fn fixed_rgba_a0ffcd0e() -> Rgba {
    rgba(0xa0ffcd0e)
}
pub fn fixed_rgba_a0ffcd6b() -> Rgba {
    rgba(0xa0ffcd6b)
}
pub fn fixed_rgba_a24f2a29() -> Rgba {
    rgba(0xa24f2a29)
}
pub fn fixed_rgba_a24f2aff() -> Rgba {
    rgba(0xa24f2aff)
}
pub fn fixed_rgba_a35cff5c() -> Rgba {
    rgba(0xa35cff5c)
}
pub fn fixed_rgba_a3e8ff57() -> Rgba {
    rgba(0xa3e8ff57)
}
pub fn fixed_rgba_adbbfce9() -> Rgba {
    rgba(0xadbbfce9)
}
pub fn fixed_rgba_afebff2b() -> Rgba {
    rgba(0xafebff2b)
}
pub fn fixed_rgba_b0eccc70() -> Rgba {
    rgba(0xb0eccc70)
}
pub fn fixed_rgba_b3a184ff() -> Rgba {
    rgba(0xb3a184ff)
}
pub fn fixed_rgba_b6c5ffe6() -> Rgba {
    rgba(0xb6c5ffe6)
}
pub fn fixed_rgba_b8b8b8ff() -> Rgba {
    rgba(0xb8b8b8ff)
}
pub fn fixed_rgba_b9cde6ff() -> Rgba {
    rgba(0xb9cde6ff)
}
pub fn fixed_rgba_bcd4ffff() -> Rgba {
    rgba(0xbcd4ffff)
}
pub fn fixed_rgba_beffd7a1() -> Rgba {
    rgba(0xbeffd7a1)
}
pub fn fixed_rgba_bff2e4ff() -> Rgba {
    rgba(0xbff2e4ff)
}
pub fn fixed_rgba_c4e8d4b3() -> Rgba {
    rgba(0xc4e8d4b3)
}
pub fn fixed_rgba_c4e8d4c2() -> Rgba {
    rgba(0xc4e8d4c2)
}
pub fn fixed_rgba_c6f0d899() -> Rgba {
    rgba(0xc6f0d899)
}
pub fn fixed_rgba_c6f0d8b8() -> Rgba {
    rgba(0xc6f0d8b8)
}
pub fn fixed_rgba_c6ff3d0b() -> Rgba {
    rgba(0xc6ff3d0b)
}
pub fn fixed_rgba_c6ff3d33() -> Rgba {
    rgba(0xc6ff3d33)
}
pub fn fixed_rgba_c6ff3d4d() -> Rgba {
    rgba(0xc6ff3d4d)
}
pub fn fixed_rgba_c6ff3d59() -> Rgba {
    rgba(0xc6ff3d59)
}
pub fn fixed_rgba_c6ff3d80() -> Rgba {
    rgba(0xc6ff3d80)
}
pub fn fixed_rgba_c6ff3d8c() -> Rgba {
    rgba(0xc6ff3d8c)
}
pub fn fixed_rgba_c6ff3dff() -> Rgba {
    rgba(0xc6ff3dff)
}
pub fn fixed_rgba_c7d6f0b8() -> Rgba {
    rgba(0xc7d6f0b8)
}
pub fn fixed_rgba_c9b4ff38() -> Rgba {
    rgba(0xc9b4ff38)
}
pub fn fixed_rgba_c9b4ffff() -> Rgba {
    rgba(0xc9b4ffff)
}
pub fn fixed_rgba_cdecdebf() -> Rgba {
    rgba(0xcdecdebf)
}
pub fn fixed_rgba_cfbf9fff() -> Rgba {
    rgba(0xcfbf9fff)
}
pub fn fixed_rgba_d0d8ff84() -> Rgba {
    rgba(0xd0d8ff84)
}
pub fn fixed_rgba_d6e7deff() -> Rgba {
    rgba(0xd6e7deff)
}
pub fn fixed_rgba_d6ffe6ff() -> Rgba {
    rgba(0xd6ffe6ff)
}
pub fn fixed_rgba_d7f27a57() -> Rgba {
    rgba(0xd7f27a57)
}
pub fn fixed_rgba_d7f27aff() -> Rgba {
    rgba(0xd7f27aff)
}
pub fn fixed_rgba_dce9ffc7() -> Rgba {
    rgba(0xdce9ffc7)
}
pub fn fixed_rgba_dfe4ffe6() -> Rgba {
    rgba(0xdfe4ffe6)
}
pub fn fixed_rgba_e10d0014() -> Rgba {
    rgba(0xe10d0014)
}
pub fn fixed_rgba_e10d0057() -> Rgba {
    rgba(0xe10d0057)
}
pub fn fixed_rgba_e10d0099() -> Rgba {
    rgba(0xe10d0099)
}
pub fn fixed_rgba_e10d00ff() -> Rgba {
    rgba(0xe10d00ff)
}
pub fn fixed_rgba_e14a343f() -> Rgba {
    rgba(0xe14a343f)
}
pub fn fixed_rgba_e14a3442() -> Rgba {
    rgba(0xe14a3442)
}
pub fn fixed_rgba_e14a348c() -> Rgba {
    rgba(0xe14a348c)
}
pub fn fixed_rgba_e14a34eb() -> Rgba {
    rgba(0xe14a34eb)
}
pub fn fixed_rgba_e14a34ff() -> Rgba {
    rgba(0xe14a34ff)
}
pub fn fixed_rgba_e2fff0ff() -> Rgba {
    rgba(0xe2fff0ff)
}
pub fn fixed_rgba_e4938d80() -> Rgba {
    rgba(0xe4938d80)
}
pub fn fixed_rgba_e6e6ecff() -> Rgba {
    rgba(0xe6e6ecff)
}
pub fn fixed_rgba_e6ebffd9() -> Rgba {
    rgba(0xe6ebffd9)
}
pub fn fixed_rgba_e6f2ffff() -> Rgba {
    rgba(0xe6f2ffff)
}
pub fn fixed_rgba_e6f6ffff() -> Rgba {
    rgba(0xe6f6ffff)
}
pub fn fixed_rgba_e7d8b9ff() -> Rgba {
    rgba(0xe7d8b9ff)
}
pub fn fixed_rgba_e8e8e8ff() -> Rgba {
    rgba(0xe8e8e8ff)
}
pub fn fixed_rgba_eafff2ff() -> Rgba {
    rgba(0xeafff2ff)
}
pub fn fixed_rgba_eef2faff() -> Rgba {
    rgba(0xeef2faff)
}
pub fn fixed_rgba_eef4ffff() -> Rgba {
    rgba(0xeef4ffff)
}
pub fn fixed_rgba_eef6ffff() -> Rgba {
    rgba(0xeef6ffff)
}
pub fn fixed_rgba_efe4ca33() -> Rgba {
    rgba(0xefe4ca33)
}
pub fn fixed_rgba_efe4cf80() -> Rgba {
    rgba(0xefe4cf80)
}
pub fn fixed_rgba_f1e6d0ff() -> Rgba {
    rgba(0xf1e6d0ff)
}
pub fn fixed_rgba_f2eee3ff() -> Rgba {
    rgba(0xf2eee3ff)
}
pub fn fixed_rgba_f2eee5ff() -> Rgba {
    rgba(0xf2eee5ff)
}
pub fn fixed_rgba_f2f2f2ff() -> Rgba {
    rgba(0xf2f2f2ff)
}
pub fn fixed_rgba_f2fff7ff() -> Rgba {
    rgba(0xf2fff7ff)
}
pub fn fixed_rgba_f3b5b0ff() -> Rgba {
    rgba(0xf3b5b0ff)
}
pub fn fixed_rgba_f3f4f9ff() -> Rgba {
    rgba(0xf3f4f9ff)
}
pub fn fixed_rgba_f4e8d79e() -> Rgba {
    rgba(0xf4e8d79e)
}
pub fn fixed_rgba_f4eadcff() -> Rgba {
    rgba(0xf4eadcff)
}
pub fn fixed_rgba_f4eef7ff() -> Rgba {
    rgba(0xf4eef7ff)
}
pub fn fixed_rgba_f4fff9ff() -> Rgba {
    rgba(0xf4fff9ff)
}
pub fn fixed_rgba_f5c04ed9() -> Rgba {
    rgba(0xf5c04ed9)
}
pub fn fixed_rgba_f5f5f7ff() -> Rgba {
    rgba(0xf5f5f7ff)
}
pub fn fixed_rgba_f6ecd4ff() -> Rgba {
    rgba(0xf6ecd4ff)
}
pub fn fixed_rgba_f7f4ee33() -> Rgba {
    rgba(0xf7f4ee33)
}
pub fn fixed_rgba_f7f4ee38() -> Rgba {
    rgba(0xf7f4ee38)
}
pub fn fixed_rgba_f7f4ee55() -> Rgba {
    rgba(0xf7f4ee55)
}
pub fn fixed_rgba_f7f4ee61() -> Rgba {
    rgba(0xf7f4ee61)
}
pub fn fixed_rgba_f7f4ee6b() -> Rgba {
    rgba(0xf7f4ee6b)
}
pub fn fixed_rgba_f7f4ee73() -> Rgba {
    rgba(0xf7f4ee73)
}
pub fn fixed_rgba_f7f4ee75() -> Rgba {
    rgba(0xf7f4ee75)
}
pub fn fixed_rgba_f7f4ee80() -> Rgba {
    rgba(0xf7f4ee80)
}
pub fn fixed_rgba_f7f4ee85() -> Rgba {
    rgba(0xf7f4ee85)
}
pub fn fixed_rgba_f7f4ee8a() -> Rgba {
    rgba(0xf7f4ee8a)
}
pub fn fixed_rgba_f7f4ee8c() -> Rgba {
    rgba(0xf7f4ee8c)
}
pub fn fixed_rgba_f7f4ee8f() -> Rgba {
    rgba(0xf7f4ee8f)
}
pub fn fixed_rgba_f7f4ee99() -> Rgba {
    rgba(0xf7f4ee99)
}
pub fn fixed_rgba_f7f4ee9e() -> Rgba {
    rgba(0xf7f4ee9e)
}
pub fn fixed_rgba_f7f4eea8() -> Rgba {
    rgba(0xf7f4eea8)
}
pub fn fixed_rgba_f7f4eeb8() -> Rgba {
    rgba(0xf7f4eeb8)
}
pub fn fixed_rgba_f7f4eebb() -> Rgba {
    rgba(0xf7f4eebb)
}
pub fn fixed_rgba_f7f4eeff() -> Rgba {
    rgba(0xf7f4eeff)
}
pub fn fixed_rgba_f7f9fffa() -> Rgba {
    rgba(0xf7f9fffa)
}
pub fn fixed_rgba_f8cbc6ff() -> Rgba {
    rgba(0xf8cbc6ff)
}
pub fn fixed_rgba_f8f0e4ff() -> Rgba {
    rgba(0xf8f0e4ff)
}
pub fn fixed_rgba_faf4e6ff() -> Rgba {
    rgba(0xfaf4e6ff)
}
pub fn fixed_rgba_fafaf70a() -> Rgba {
    rgba(0xfafaf70a)
}
pub fn fixed_rgba_fafaf724() -> Rgba {
    rgba(0xfafaf724)
}
pub fn fixed_rgba_fafaf733() -> Rgba {
    rgba(0xfafaf733)
}
pub fn fixed_rgba_fafaf747() -> Rgba {
    rgba(0xfafaf747)
}
pub fn fixed_rgba_fafaf78c() -> Rgba {
    rgba(0xfafaf78c)
}
pub fn fixed_rgba_fafaf799() -> Rgba {
    rgba(0xfafaf799)
}
pub fn fixed_rgba_fafaf7b3() -> Rgba {
    rgba(0xfafaf7b3)
}
pub fn fixed_rgba_fafaf7eb() -> Rgba {
    rgba(0xfafaf7eb)
}
pub fn fixed_rgba_fafaf7ff() -> Rgba {
    rgba(0xfafaf7ff)
}
pub fn fixed_rgba_fd5c4700() -> Rgba {
    rgba(0xfd5c4700)
}
pub fn fixed_rgba_fd5c470f() -> Rgba {
    rgba(0xfd5c470f)
}
pub fn fixed_rgba_fd5c4714() -> Rgba {
    rgba(0xfd5c4714)
}
pub fn fixed_rgba_fd5c471f() -> Rgba {
    rgba(0xfd5c471f)
}
pub fn fixed_rgba_fd5c4721() -> Rgba {
    rgba(0xfd5c4721)
}
pub fn fixed_rgba_fd5c4724() -> Rgba {
    rgba(0xfd5c4724)
}
pub fn fixed_rgba_fd5c4726() -> Rgba {
    rgba(0xfd5c4726)
}
pub fn fixed_rgba_fd5c472e() -> Rgba {
    rgba(0xfd5c472e)
}
pub fn fixed_rgba_fd5c4770() -> Rgba {
    rgba(0xfd5c4770)
}
pub fn fixed_rgba_fd5c478c() -> Rgba {
    rgba(0xfd5c478c)
}
pub fn fixed_rgba_fd5c47b8() -> Rgba {
    rgba(0xfd5c47b8)
}
pub fn fixed_rgba_fd5c47ff() -> Rgba {
    rgba(0xfd5c47ff)
}
pub fn fixed_rgba_fd6a55ff() -> Rgba {
    rgba(0xfd6a55ff)
}
pub fn fixed_rgba_fe8b7cff() -> Rgba {
    rgba(0xfe8b7cff)
}
pub fn fixed_rgba_fe9d91ff() -> Rgba {
    rgba(0xfe9d91ff)
}
pub fn fixed_rgba_fea094ff() -> Rgba {
    rgba(0xfea094ff)
}
pub fn fixed_rgba_ff3b30ff() -> Rgba {
    rgba(0xff3b30ff)
}
pub fn fixed_rgba_ffc9e0ff() -> Rgba {
    rgba(0xffc9e0ff)
}
pub fn fixed_rgba_ffd89c00() -> Rgba {
    rgba(0xffd89c00)
}
pub fn fixed_rgba_ffd89c29() -> Rgba {
    rgba(0xffd89c29)
}
pub fn fixed_rgba_fff5e8d1() -> Rgba {
    rgba(0xfff5e8d1)
}
pub fn fixed_rgba_fff6e6ff() -> Rgba {
    rgba(0xfff6e6ff)
}
pub fn fixed_rgba_fff8e200() -> Rgba {
    rgba(0xfff8e200)
}
pub fn fixed_rgba_fff8e22e() -> Rgba {
    rgba(0xfff8e22e)
}
pub fn fixed_rgba_fff8ecff() -> Rgba {
    rgba(0xfff8ecff)
}
pub fn fixed_rgba_fffaf0d1() -> Rgba {
    rgba(0xfffaf0d1)
}
pub fn fixed_rgba_ffffff05() -> Rgba {
    rgba(0xffffff05)
}
pub fn fixed_rgba_ffffff07() -> Rgba {
    rgba(0xffffff07)
}
pub fn fixed_rgba_ffffff09() -> Rgba {
    rgba(0xffffff09)
}
pub fn fixed_rgba_ffffff0b() -> Rgba {
    rgba(0xffffff0b)
}
pub fn fixed_rgba_ffffff0d() -> Rgba {
    rgba(0xffffff0d)
}
pub fn fixed_rgba_ffffff0e() -> Rgba {
    rgba(0xffffff0e)
}
pub fn fixed_rgba_ffffff0f() -> Rgba {
    rgba(0xffffff0f)
}
pub fn fixed_rgba_ffffff10() -> Rgba {
    rgba(0xffffff10)
}
pub fn fixed_rgba_ffffff12() -> Rgba {
    rgba(0xffffff12)
}
pub fn fixed_rgba_ffffff17() -> Rgba {
    rgba(0xffffff17)
}
pub fn fixed_rgba_ffffff1a() -> Rgba {
    rgba(0xffffff1a)
}
pub fn fixed_rgba_ffffff1c() -> Rgba {
    rgba(0xffffff1c)
}
pub fn fixed_rgba_ffffff1f() -> Rgba {
    rgba(0xffffff1f)
}
pub fn fixed_rgba_ffffff20() -> Rgba {
    rgba(0xffffff20)
}
pub fn fixed_rgba_ffffff22() -> Rgba {
    rgba(0xffffff22)
}
pub fn fixed_rgba_ffffff24() -> Rgba {
    rgba(0xffffff24)
}
pub fn fixed_rgba_ffffff26() -> Rgba {
    rgba(0xffffff26)
}
pub fn fixed_rgba_ffffff29() -> Rgba {
    rgba(0xffffff29)
}
pub fn fixed_rgba_ffffff38() -> Rgba {
    rgba(0xffffff38)
}
pub fn fixed_rgba_ffffff3d() -> Rgba {
    rgba(0xffffff3d)
}
pub fn fixed_rgba_ffffff40() -> Rgba {
    rgba(0xffffff40)
}
pub fn fixed_rgba_ffffff42() -> Rgba {
    rgba(0xffffff42)
}
pub fn fixed_rgba_ffffff45() -> Rgba {
    rgba(0xffffff45)
}
pub fn fixed_rgba_ffffff47() -> Rgba {
    rgba(0xffffff47)
}
pub fn fixed_rgba_ffffff4d() -> Rgba {
    rgba(0xffffff4d)
}
pub fn fixed_rgba_ffffff59() -> Rgba {
    rgba(0xffffff59)
}
pub fn fixed_rgba_ffffff66() -> Rgba {
    rgba(0xffffff66)
}
pub fn fixed_rgba_ffffff6b() -> Rgba {
    rgba(0xffffff6b)
}
pub fn fixed_rgba_ffffff73() -> Rgba {
    rgba(0xffffff73)
}
pub fn fixed_rgba_ffffff80() -> Rgba {
    rgba(0xffffff80)
}
pub fn fixed_rgba_ffffff85() -> Rgba {
    rgba(0xffffff85)
}
pub fn fixed_rgba_ffffff8c() -> Rgba {
    rgba(0xffffff8c)
}
pub fn fixed_rgba_ffffff8f() -> Rgba {
    rgba(0xffffff8f)
}
pub fn fixed_rgba_ffffff94() -> Rgba {
    rgba(0xffffff94)
}
pub fn fixed_rgba_ffffff99() -> Rgba {
    rgba(0xffffff99)
}
pub fn fixed_rgba_ffffff9e() -> Rgba {
    rgba(0xffffff9e)
}
pub fn fixed_rgba_ffffffa3() -> Rgba {
    rgba(0xffffffa3)
}
pub fn fixed_rgba_ffffffa6() -> Rgba {
    rgba(0xffffffa6)
}
pub fn fixed_rgba_ffffffa8() -> Rgba {
    rgba(0xffffffa8)
}
pub fn fixed_rgba_ffffffb0() -> Rgba {
    rgba(0xffffffb0)
}
pub fn fixed_rgba_ffffffb3() -> Rgba {
    rgba(0xffffffb3)
}
pub fn fixed_rgba_ffffffb8() -> Rgba {
    rgba(0xffffffb8)
}
pub fn fixed_rgba_ffffffbd() -> Rgba {
    rgba(0xffffffbd)
}
pub fn fixed_rgba_ffffffc7() -> Rgba {
    rgba(0xffffffc7)
}
pub fn fixed_rgba_ffffffd1() -> Rgba {
    rgba(0xffffffd1)
}
pub fn fixed_rgba_ffffffd6() -> Rgba {
    rgba(0xffffffd6)
}
pub fn fixed_rgba_ffffffd9() -> Rgba {
    rgba(0xffffffd9)
}
pub fn fixed_rgba_ffffffe0() -> Rgba {
    rgba(0xffffffe0)
}
pub fn fixed_rgba_ffffffe6() -> Rgba {
    rgba(0xffffffe6)
}
pub fn fixed_rgba_ffffffeb() -> Rgba {
    rgba(0xffffffeb)
}
pub fn fixed_rgba_fffffff2() -> Rgba {
    rgba(0xfffffff2)
}
pub fn fixed_rgba_fffffff5() -> Rgba {
    rgba(0xfffffff5)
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
