//! 几何常量：版心宽度、栏宽、页内距的唯一出处。
//!
//! 规矩：页面代码里不许再出现 `1120.` / `1440.` / `1068.` 这类裸数字。
//! 真壳改了尺寸，只改这里；门禁对照的是 `REF_W`（shots/*-1120.png 的宽度）。

use crate::theme::{Kind, Pack};

/// 默认窗口（逻辑像素）：1440×900，DPI 1.5 下物理 2160×1350
pub const WIN_W: f32 = 1440.;
pub const WIN_H: f32 = 900.;

/// 门禁/对照基准尺寸：真壳参考图都是这个宽度裁出来的
pub const REF_W: f32 = 1120.;
pub const REF_H: f32 = 700.;

/// 真壳 `.page{padding:26px 0 100px}` 的纵向页内距（旧版误当横向内距用）
pub const PAGE_PAD: f32 = 26.;
/// 1120 窗口扣掉左右 26 内距后的版心宽度（`REF_W - 2×PAGE_PAD`）
pub const CONTENT_W: f32 = 1068.;

/// 浮岛侧栏（液态玻璃 / 玻璃拟态 2.0）从整幅里吃掉的竖带：14 边距 + 岛宽
pub const RAIL_W: f32 = 276.;
/// 真壳 `.app{grid-template-columns:238px minmax(0,1fr)}`：普通侧栏固定宽
pub const SIDEBAR_W: f32 = 238.;

/// 当前主题包侧栏占用的整幅竖带。液态玻璃把 `.app` 列宽改成 276（14 边 + 262 岛）；
/// 玻璃拟态 2.0 继承基础 `.app` 的 238px 列（14 边 + 224 岛），内容从 238 起算。
pub fn rail_w(pack: Pack) -> f32 {
    match pack {
        Pack::LiquidGlass => RAIL_W,
        Pack::Glass2 => SIDEBAR_W,
        _ => 0.,
    }
}

/// 真壳基础 `.page{max-width:1480px;margin:0 auto}`：页面版心上限（不含 `.main` 左右内距）
pub const PAGE_MAX_W: f32 = 1480.;

/// 真壳 `.main` 的左右内距（按主题包取；`.page` 本身横向 padding 为 0）。
/// 基础/玻璃2/极简 32；液态玻璃 26；技术单色/监控美学 20；海报墙自己走满幅布局。
pub fn main_gutter(pack: Pack) -> f32 {
    match pack {
        Pack::LiquidGlass => 26.,
        Pack::MonoTech | Pack::Surveillance => 20.,
        Pack::FoliaPoster => 0.,
        Pack::None | Pack::Glass2 | Pack::MinimalMaxi => 32.,
    }
}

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

/// 真壳主内容区：`.main` 占侧栏右侧剩余宽度，带左右 `gutter`；`.page` 居中且上限 1480。
/// 返回页面容器总宽（含两侧 `gutter`，padding 画在容器内部）。
pub fn page_w(viewport: f32, side: f32, gutter: f32, max_w: f32) -> f32 {
    let max_total = max_w + gutter * 2.;
    (viewport - side).min(max_total).max(MIN_PAGE_W)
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
        // 1440 监控：238 侧栏 + 20 内距 → 页面内容 1162；宽窗到 1920 时 `.page` 封顶 1480。
        assert_eq!(page_w(1440., SIDEBAR_W, 20., PAGE_MAX_W), 1202.);
        assert_eq!(page_w(1920., SIDEBAR_W, 20., PAGE_MAX_W), 1520.);
        assert_eq!(main_gutter(Pack::LiquidGlass), 26.);
        assert_eq!(main_gutter(Pack::Surveillance), 20.);
        // 液态玻璃列宽 276；Glass2 继承基础 238 列（不是 276）
        assert_eq!(rail_w(Pack::LiquidGlass), RAIL_W);
        assert_eq!(rail_w(Pack::Glass2), SIDEBAR_W);
        assert_eq!(rail_w(Pack::None), 0.);
    }

    #[test]
    fn console_has_no_fixed_width() {
        assert!(design_w(Kind::Console).is_none());
        assert_eq!(design_w(Kind::News), Some(PAGE_NEWS_W));
    }
}
