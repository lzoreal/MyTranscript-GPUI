//! 交互动效的共享状态：hover 开关表 + 统一的弹簧参数。
//!
//! GPUI 的 `.hover()` / `.active()` 是「瞬时样式」，没有过渡曲线；要做出「渐变」必须自己
//! 记住「鼠标是否在这个元素上」，再用 `with_spring` 把 0/1 变成颜色 alpha。
//!
//! 约定：
//! - key 用元素自己的稳定标识（导航 label、控件 id），不要每帧变化，否则弹簧每次重建。
//! - `on_hover` 只在 enter/leave 各触发一次，`notify` 一次即可，不会随鼠标移动刷帧。

use gpui::{Hsla, SpringAnimation, SpringConfig};
use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

fn table() -> &'static Mutex<HashMap<&'static str, bool>> {
    static T: OnceLock<Mutex<HashMap<&'static str, bool>>> = OnceLock::new();
    T.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn hovered(key: &'static str) -> bool {
    table().lock().map(|g| *g.get(key).unwrap_or(&false)).unwrap_or(false)
}

pub fn set_hovered(key: &'static str, on: bool) {
    let changed = table()
        .lock()
        .map(|mut g| {
            let old = *g.get(key).unwrap_or(&false);
            g.insert(key, on);
            old != on
        })
        .unwrap_or(false);
    if changed {
        crate::log_debug!("motion", "hover {key} -> {on}");
    }
}

/// 统一弹簧：临界阻尼附近（k=520 / c=46 / m=1），约 180ms 收敛，不回弹过冲。
/// 过冲会扫到相邻元素，叠图门禁对像素漂移很敏感，所以刻意选「不弹」的参数。
pub fn spring(target: f32) -> SpringAnimation<f32> {
    SpringAnimation::new(SpringConfig::new(520., 46., 1.))
        .to(target)
        .from(0.)
}

/// hover 渐变用的目标值：当前是否悬停在该 key 上。
pub fn hover_target(key: &'static str) -> f32 {
    if hovered(key) {
        1.0
    } else {
        0.0
    }
}

/// 稳定 element id：`with_spring` 靠它保存弹簧状态，前缀区分「洗底 / 当前页底色」两类弹簧。
pub fn eid(prefix: &str, key: &str) -> gpui::ElementId {
    gpui::ElementId::Name(format!("{prefix}-{key}").into())
}

/// 把 `color` 按弹簧值 0..1 叠成一层背景 alpha（用于「无底色 → hover 洗底」的过渡）。
pub fn fade_bg(color: Hsla, v: f32) -> Hsla {
    color.opacity(color.a * v)
}
