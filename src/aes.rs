//! 海报墙美学契约（`docs/reviews/海报墙美学一致性评审.md` §6「验收方式变更」的可自动化部分）。
//!
//! §6 建议的三项美学验收里，两项能固化成纯数学断言，放进 `cargo test --lib aes` 做回归护栏：
//!
//! 1. **对比度**：编号底牌（丝印红 `#fd5c47` 压近黑底牌 `0x000000e0`）与叠印标题
//!    （纸白 `#f7f4ee` 压底部双洗底）压在最坏情况封面（纯白 `0xffffff` / 纯黑 `0x000000`）上
//!    仍满足 WCAG AA 4.5:1；改色板、底牌透明度或洗底停点时会在这里被拦住。
//! 2. **浮层不透底**：模态浮层表面 `Palette::overlay_bg()` 必须完全不透明；玻璃容器
//!    `Palette::glass()` 至少 90% 实底，且在纯白封面之上叠出来的底色仍让纸白文字 ≥ 4.5:1。
//!
//! 第三项「叠字重叠（封面自带标题 vs 叠印标题）」无法从像素/源码自动判定——封面里的标题
//! 是位图的一部分，与叠印文字同为亮像素，需要 OCR 或人工看图；沿用 `shots/self/` 基线与人工评审。
//!
//! 口径：WCAG 2.x 相对亮度与对比度（正文 4.5:1，大号粗体 3:1）。

/// WCAG 2.x 相对亮度（入参 `0xRRGGBB`，返回 0..=1）。
pub fn rel_luma(rgb6: u32) -> f32 {
    let ch = |v: u32| {
        let s = (v & 0xff) as f32 / 255.;
        if s <= 0.03928 {
            s / 12.92
        } else {
            ((s + 0.055) / 1.055).powf(2.4)
        }
    };
    0.2126 * ch((rgb6 >> 16) & 0xff) + 0.7152 * ch((rgb6 >> 8) & 0xff) + 0.0722 * ch(rgb6 & 0xff)
}

/// WCAG 对比度（1..=21，不分前后景）。
pub fn contrast(a: u32, b: u32) -> f32 {
    let (la, lb) = (rel_luma(a), rel_luma(b));
    (la.max(lb) + 0.05) / (la.min(lb) + 0.05)
}

/// 把 `0xRRGGBBAA` 的半透明层叠在实底 `0xRRGGBB` 上，返回合成色 `0xRRGGBB`。
pub fn over(bottom: u32, top: u32) -> u32 {
    let a = (top & 0xff) as f32 / 255.;
    // top 是 8 位 RGBA：红/绿/蓝在 24/16/8 位；bottom 是 6 位 RGB：红/绿/蓝在 16/8/0 位
    let mix = |top_shift: u32, bottom_shift: u32| {
        let b = ((bottom >> bottom_shift) & 0xff) as f32;
        let t = ((top >> top_shift) & 0xff) as f32;
        (t * a + b * (1. - a)).round().clamp(0., 255.) as u32
    };
    (mix(24, 16) << 16) | (mix(16, 8) << 8) | mix(8, 0)
}

/// 自下而上依次叠多层半透明色（`layers[0]` 紧贴底面）。
pub fn stack(bottom: u32, layers: &[u32]) -> u32 {
    layers.iter().fold(bottom, |acc, &l| over(acc, l))
}

#[cfg(test)]
mod tests {
    use super::*;

    // —— 海报墙（`Pack::FoliaPoster`）实拍用到的颜色，与源码一一对应 ——
    /// `theme.rs` 海报墙包 `p.accent`（丝印红）。
    const ACCENT: u32 = 0xfd5c47;
    /// `theme.rs` 海报墙包 `p.ink`（纸白）。
    const INK: u32 = 0xf7f4ee;
    /// `poster.rs` AES-09 编号黑底牌 `rgba(0x000000e0)`。
    const INDEX_PLATE: u32 = 0x000000e0;
    /// `poster.rs` 普通卡双洗底两层（底部 0x90 / 0x67，合起来 ≈ 0.74）。
    const SCRIM_A: u32 = 0x00000090;
    const SCRIM_B: u32 = 0x00000067;
    /// `theme/impls.rs` 玻璃容器 `glass()` = `rgba(0x121214e6)`。
    const GLASS: u32 = 0x121214e6;

    /// 把 gpui `Rgba` 还原成 `0xRRGGBB`（gpui 的 `rgb(0x…)` 是直通 0..1 的 sRGB 分量）。
    fn hex6(c: gpui::Rgba) -> u32 {
        let b = |v: f32| (v.clamp(0., 1.) * 255.).round() as u32;
        (b(c.r) << 16) | (b(c.g) << 8) | b(c.b)
    }

    #[test]
    fn contrast_has_the_wcag_anchor_points() {
        assert!((contrast(0x000000, 0xffffff) - 21.).abs() < 0.01);
        assert!((contrast(0x808080, 0x808080) - 1.).abs() < 1e-6);
        // over：全透明不改变底色、全不透明取上层颜色
        assert_eq!(over(0xffffff, 0x12345600), 0xffffff);
        assert_eq!(over(0xffffff, 0x123456ff), 0x123456);
    }

    #[test]
    fn index_plate_keeps_accent_legible_on_any_cover() {
        // 亮封面（纯白、亮黄）、中灰、暗封面、纯黑：编号都要 ≥ 4.5:1
        for cover in [0xffffff, 0xffe14d, 0xbfe3ff, 0x8a8a8a, 0x000000] {
            let plate = over(cover, INDEX_PLATE);
            let c = contrast(ACCENT, plate);
            assert!(c >= 4.5, "编号在封面 {cover:#08x} 上对比只有 {c:.2}:1");
        }
        // 评审 §AES-09 记录的两个锚点：亮封面 ≈ 5.4:1、暗封面 ≈ 6.8:1
        let bright = contrast(ACCENT, over(0xffffff, INDEX_PLATE));
        let dark = contrast(ACCENT, over(0x000000, INDEX_PLATE));
        assert!((5.0..5.8).contains(&bright), "亮封面编号对比 {bright:.2}");
        assert!((6.2..7.2).contains(&dark), "暗封面编号对比 {dark:.2}");
        // 对照：不加底牌时丝印红在白底上只有 3:1 出头（AES-09 的原始问题）
        assert!(contrast(ACCENT, 0xffffff) < 3.5);
    }

    #[test]
    fn printed_title_keeps_ink_legible_over_bottom_scrim() {
        // 亮封面 + 普通卡双洗底（最坏情况当标题已落到最底部）
        let worst = stack(0xffffff, &[SCRIM_A, SCRIM_B]);
        let c = contrast(INK, worst);
        assert!(c >= 4.5, "叠印标题在亮封面洗底上只有 {c:.2}:1");
        // 洗底确实在干活：不洗底时纸白压纯白只有 ~1.1:1
        assert!(contrast(INK, 0xffffff) < 1.2);
        // 回归保护：底牌颜色的 alpha 没有掉下去，洗底两层合起来仍 ≥ 0.70
        let sa = (SCRIM_A & 0xff) as f32 / 255.;
        let sb = (SCRIM_B & 0xff) as f32 / 255.;
        let scrim_a = 1. - (1. - sa) * (1. - sb);
        assert!(scrim_a >= 0.70, "双洗底合成 alpha {scrim_a:.2}");
    }

    #[test]
    fn poster_palette_matches_the_contract_constants() {
        let p = crate::theme::Kind::Console
            .palette()
            .with_pack(crate::theme::Pack::FoliaPoster);
        assert_eq!(hex6(p.accent), ACCENT);
        assert_eq!(hex6(p.ink), INK);
        let g = p.glass();
        assert_eq!(hex6(g), GLASS >> 8);
        assert!(((GLASS & 0xff) as f32 / 255. - g.a).abs() < 0.005);
    }

    #[test]
    fn floating_surfaces_do_not_let_underlying_text_through() {
        let p = crate::theme::Kind::Console
            .palette()
            .with_pack(crate::theme::Pack::FoliaPoster);
        // 模态浮层（抽屉 / 弹层 / 工具面板 / 确认框）：完全不透明，底下文字不可见
        assert!(
            (p.overlay_bg().a - 1.).abs() < 1e-4,
            "overlay_bg alpha = {}",
            p.overlay_bg().a
        );
        // 模态压暗层：≥ 0.8
        assert!((p.overlay_scrim(gpui::rgba(0x00000066)).a - 0.8).abs() < 0.01);
        // 玻璃容器（侧栏 / 搜索药丸 / 底栏 / 阅读顶栏）：≥ 90% 实底
        assert!(p.glass().a >= 0.9, "glass alpha = {}", p.glass().a);
        // 且压在纯白封面上时，纸白文字仍 ≥ 4.5:1
        let over_white = over(0xffffff, GLASS);
        let c = contrast(INK, over_white);
        assert!(c >= 4.5, "玻璃容器压白底后纸白文字对比 {c:.2}:1");
    }
}
