//! 几何常量：版心宽度、栏宽、页内距的唯一出处。
//!
//! 规矩：页面代码里不许再出现 `1120.` / `1440.` / `1068.` 这类裸数字。
//! 真壳改了尺寸，只改这里；门禁对照的是 `REF_W`（shots/*-1120.png 的宽度）。

use crate::theme::Kind;

/// 默认窗口（逻辑像素）：1440×900，DPI 1.5 下物理 2160×1350
pub const WIN_W: f32 = 1440.;
pub const WIN_H: f32 = 900.;

/// 门禁/对照基准尺寸：真壳参考图都是这个宽度裁出来的
pub const REF_W: f32 = 1120.;
pub const REF_H: f32 = 700.;

/// 真壳 `.page{padding:26px}` 的页内距
pub const PAGE_PAD: f32 = 26.;
/// 1120 窗口扣掉左右 26 内距后的版心宽度（`REF_W - 2×PAGE_PAD`）
pub const CONTENT_W: f32 = 1068.;

/// 浮岛侧栏（液态玻璃 / 玻璃拟态 2.0）从整幅里吃掉的竖带：14 边距 + 262 岛宽
pub const RAIL_W: f32 = 276.;
/// 普通浮岛侧栏保留的最小让位宽度
pub const SIDEBAR_W: f32 = 220.;

/// 版式目标宽度：真壳各主题 `max-width`
pub const PAGE_NEWS_W: f32 = 1160.;
pub const PAGE_PLATE_W: f32 = 1100.;
pub const PAGE_DEFAULT_W: f32 = 1032.;

/// 再窄就不做布局了（窄窗/分屏）
pub const MIN_PAGE_W: f32 = 320.;
/// 单列版式的最小可读宽度
pub const MIN_COL_W: f32 = 720.;

/// Folia 浮动 dock 的安全区：展开态约 103 逻辑像素高 + 距底 20 + 顶部间距。
/// 页面底部留白、阅读页跟随舒适带都要扣掉这一段，避免内容被 dock 压住。
pub const FOLIA_DOCK_SAFE: f32 = 136.;

/// 阅读页跟随滚动时，当前句摆在视口高度的哪一档（0=顶、1=底）。
/// 取 0.38 是中偏上——对照真壳参考帧 `shots/player-1120.png`，当前句在正文区
/// 中部偏上，视线不用上下追；贴底会出现「下划线快掉到 dock 里」的观感。
pub const READER_FOLLOW_AT: f32 = 0.38;

/// 跟随滚动的「舒适带」：当前句落在这段高度区间里就不动滚动条
/// （真壳 `scrollCue` 的 edge 档——每换一句都重摆位会读成整页抽搐）。
pub const READER_COMFY: (f32, f32) = (0.10, 0.78);

/// 非 console 主题的版心目标宽度；console 铺满整幅，没有定宽
pub fn design_w(kind: Kind) -> Option<f32> {
    match kind {
        Kind::Console => None,
        Kind::Plate => Some(PAGE_PLATE_W),
        Kind::News => Some(PAGE_NEWS_W),
        _ => Some(PAGE_DEFAULT_W),
    }
}

/// 给定窗口宽与侧栏占位，算出这一页实际可用的宽度（含下限保护）。
pub fn avail_w(viewport: f32, side: f32, own_pad: bool) -> f32 {
    let gutters = if own_pad { 0. } else { PAGE_PAD * 2. };
    (viewport - side - gutters).max(MIN_PAGE_W)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ref_content_matches_padding() {
        assert!((REF_W - PAGE_PAD * 2. - CONTENT_W).abs() < 0.01);
    }

    #[test]
    fn narrow_window_keeps_positive_width() {
        // 640 宽的窄窗 + 浮岛侧栏也要能算出正宽度，而不是负数
        assert!(avail_w(640., RAIL_W, false) >= MIN_PAGE_W);
    }

    #[test]
    fn console_has_no_fixed_width() {
        assert!(design_w(Kind::Console).is_none());
        assert_eq!(design_w(Kind::News), Some(PAGE_NEWS_W));
    }
}
