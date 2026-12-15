//! 交互动效的共享状态：hover 开关表 + 统一的弹簧参数。
//!
//! GPUI 的 `.hover()` / `.active()` 是「瞬时样式」，没有过渡曲线；要做出「渐变」必须自己
//! 记住「鼠标是否在这个元素上」，再用 `with_spring` 把 0/1 变成颜色 alpha。
//!
//! 约定：
//! - key 用元素自己的稳定标识（导航 label、控件 id），不要每帧变化，否则弹簧每次重建。
//! - `on_hover` 只在 enter/leave 各触发一次，`notify` 一次即可，不会随鼠标移动刷帧。

use gpui::prelude::*;
use gpui::{AnimationExt, Hsla, InteractiveElement, Pixels, SpringAnimation, SpringConfig, div};
use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

/// hover / fade 两张表都是渲染期按 key 生长的（`format!("cs-item-{i}")` 一类），
/// 元素消失后没人删键，换页翻列表只增不减。上限到了直接清空：
/// 代价只是少量元素的动画落到终态（`fade` 首见即终态、hover 读到 false），
/// 比「长会话内存一直涨」划算得多。
const ANIM_TABLE_CAP: usize = 4096;

/// hover 表用 `String` 键：页面里的行/卡按 `id` 生成 key（`chome-row-<id>`），
/// 只要同一个元素每帧用同一个串，弹簧状态就连续；元素消失后留下的键不影响渲染。
fn table() -> &'static Mutex<HashMap<String, bool>> {
    static T: OnceLock<Mutex<HashMap<String, bool>>> = OnceLock::new();
    T.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn hovered(key: &str) -> bool {
    table()
        .lock()
        .map(|g| *g.get(key).unwrap_or(&false))
        .unwrap_or(false)
}

pub fn set_hovered(key: &str, on: bool) {
    let changed = table()
        .lock()
        .map(|mut g| {
            if g.len() > ANIM_TABLE_CAP {
                g.clear();
            }
            let old = *g.get(key).unwrap_or(&false);
            g.insert(key.to_string(), on);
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
pub fn hover_target(key: &str) -> f32 {
    if hovered(key) { 1.0 } else { 0.0 }
}

/// 稳定 element id：`with_spring` 靠它保存弹簧状态，前缀区分「洗底 / 当前页底色」两类弹簧。
pub fn eid(prefix: &str, key: &str) -> gpui::ElementId {
    gpui::ElementId::Name(format!("{prefix}-{key}").into())
}

/// 把 `color` 按弹簧值 0..1 叠成一层背景 alpha（用于「无底色 → hover 洗底」的过渡）。
pub fn fade_bg(color: Hsla, v: f32) -> Hsla {
    color.opacity(color.a * v)
}

/// 颜色线性插值（h 走最短弧），用于「常态色 → hover 色」的过渡；v=1 必须等于目标色，
/// 否则动画结束态与无动画时像素不一致，叠图门禁会漂。
#[allow(dead_code)]
pub fn tween(from: Hsla, to: Hsla, v: f32) -> Hsla {
    let v = v.clamp(0., 1.);
    let mut dh = to.h - from.h;
    if dh > 0.5 {
        dh -= 1.0;
    } else if dh < -0.5 {
        dh += 1.0;
    }
    Hsla {
        h: (from.h + dh * v).rem_euclid(1.0),
        s: from.s + (to.s - from.s) * v,
        l: from.l + (to.l - from.l) * v,
        a: from.a + (to.a - from.a) * v,
    }
}

/// hover 渐变的「浮点表」：0..1 的进度由 `tick` 推进，渲染时直接读，元素仍是普通 `Div`。
/// 之前用 `with_spring` 会把元素包成 `SpringAnimationElement`，`chip()` 的返回型就保不住 `Div`，
/// 调用方的 `.id()/.on_click()` 链会断（E0061）。改成表驱动后签名零变化。
fn fade_table() -> &'static Mutex<HashMap<String, f32>> {
    static T: OnceLock<Mutex<HashMap<String, f32>>> = OnceLock::new();
    T.get_or_init(|| Mutex::new(HashMap::new()))
}

/// 当前进度；第一次见到的 key 直接落在终态，避免首帧从 0 弹一下。
pub fn fade(key: &str) -> f32 {
    let target = hover_target(key);
    fade_table()
        .lock()
        .map(|mut g| {
            if g.len() > ANIM_TABLE_CAP {
                g.clear();
            }
            *g.entry(key.to_string()).or_insert(target)
        })
        .unwrap_or(target)
}

/// 推进所有 key：`dt` 秒，指数逼近，约 180ms 收敛（与 `spring` 的手感一致）。
/// 返回「还有元素在动」——调用方据此把这一帧标 dirty 并继续以 16ms 轮询。
pub fn advance(dt: f32) -> bool {
    let mut moving = false;
    if let Ok(mut g) = fade_table().lock() {
        for (k, v) in g.iter_mut() {
            let target = if hovered(k) { 1.0 } else { 0.0 };
            let d = target - *v;
            if d.abs() > 0.004 {
                *v += d * (dt / 0.09).min(1.0);
                moving = true;
            } else if *v != target {
                *v = target;
            }
        }
    }
    moving
}

/// 是否还有 hover 渐变在跑：`tick_delay` 据此把空闲的 400ms 收紧到 16ms。
pub fn animating() -> bool {
    fade_table()
        .lock()
        .map(|g| {
            g.iter().any(|(k, v)| {
                let target = if hovered(k) { 1.0 } else { 0.0 };
                (target - *v).abs() > 0.004
            })
        })
        .unwrap_or(false)
}

/// 当前进度对应的颜色：给图标之类「不能自己挂 hover」的子元素用。
pub fn hover_color(key: impl AsRef<str>, from: impl Into<Hsla>, to: impl Into<Hsla>) -> Hsla {
    tween(from.into(), to.into(), fade(key.as_ref()))
}

/// hover 描边 + 字色工厂：泛型保留调用方的元素类型（`Div` / `Stateful<Div>`），
/// 颜色按当前进度逐通道插值。
/// 用法：删掉原 `.hover(|s| s.border_color(..).text_color(..))`，把
/// `motion::hover_fade(key, 常态描边, hover 描边, 常态字色, hover 字色)(div()...)` 包在最外层；
/// 弹簧颜色要盖住外层终态色，所以工厂必须在最外层。
pub fn hover_fade<E>(
    key: impl Into<String>,
    from_border: impl Into<Hsla>,
    to_border: impl Into<Hsla>,
    from_text: impl Into<Hsla>,
    to_text: impl Into<Hsla>,
) -> impl FnOnce(E) -> E
where
    E: gpui::Styled + gpui::ParentElement + 'static,
{
    let key: String = key.into();
    let v = fade(&key);
    let (fb, tb): (Hsla, Hsla) = (from_border.into(), to_border.into());
    let (ft, tt): (Hsla, Hsla) = (from_text.into(), to_text.into());
    let probe_key = key;
    move |el: E| {
        // `on_hover` 只挂在 Stateful 上，所以用一层透明的绝对定位探针接鼠标，
        // 主角元素类型不变（调用方的 `.id()/.on_click()` 链不受影响）。
        el.relative()
            .border_color(tween(fb, tb, v))
            .text_color(tween(ft, tt, v))
            .child(hover_probe(probe_key.clone(), probe_key.clone()))
    }
}

/// 透明悬停探针：铺满父元素，只负责把 hover 状态写进全局表。
pub fn hover_probe(key: impl Into<String>, id: impl Into<String>) -> impl gpui::IntoElement {
    let key: String = key.into();
    let id: String = id.into();
    div()
        .id(gpui::ElementId::Name(format!("probe-{id}").into()))
        .absolute()
        .top_0()
        .left_0()
        .size_full()
        .on_hover(
            move |on: &bool, _w: &mut gpui::Window, _cx: &mut gpui::App| {
                set_hovered(&key, *on);
            },
        )
}

/// 通用「hover 洗底」层：绝对定位铺满父元素，自管 hover 状态并让背景 alpha 走弹簧。
/// 用法：父元素 `.relative()`，把这个 layer 作为**第一个 child**（画在内容下面）。
/// 只有背景会渐变；描边/字色仍由 `.hover()` 瞬切——叠图门禁按像素比对，
/// 逐通道插值要等所有站点都迁完再统一，别一半渐变一半瞬切造成「更怪」的观感。
pub fn hover_wash(key: impl Into<String>, color: Hsla, radius: Pixels) -> impl gpui::IntoElement {
    let key: String = key.into();
    let hit = eid("wash-hit", &key);
    let anim = eid("wash-bg", &key);
    let target = hover_target(&key);
    let hover_key = key.clone();
    div()
        .id(hit)
        .absolute()
        .top_0()
        .left_0()
        .size_full()
        .rounded(radius)
        .on_hover(
            move |on: &bool, _w: &mut gpui::Window, _cx: &mut gpui::App| {
                set_hovered(&hover_key, *on);
            },
        )
        .with_spring(anim, spring(target), move |d, v| {
            d.bg(color.opacity(color.a * v))
        })
}

/// 进度条的插值状态：记住上一帧的比例，变化时生成新的 animation id（GPUI 靠 id 重启动画）。
struct RatioState {
    last: f32,
    generation: u64,
}

fn ratio_table() -> &'static Mutex<HashMap<&'static str, RatioState>> {
    static T: OnceLock<Mutex<HashMap<&'static str, RatioState>>> = OnceLock::new();
    T.get_or_init(|| Mutex::new(HashMap::new()))
}

/// 一次进度动画：`from` 是上一帧比例，`to` 是这一次算出来的比例，`id` 每次变化都换。
pub struct RatioAnim {
    pub from: f32,
    pub to: f32,
    pub id: gpui::ElementId,
}

/// 读取/推进某个进度条的插值状态。key 必须在这个进度条上稳定且唯一
/// （同一个 key 只能对应一个元素，否则两个条会互抢上一帧值）。
pub fn ratio(key: &'static str, to: f32) -> RatioAnim {
    let to = to.clamp(0., 1.);
    // 毒锁不 panic：ratio 只是进度动画的上一帧比例，读半截脏数据最多闪一帧，
    // 比「渲染线程直接 panic → 整窗白屏」可接受得多（和 audio/winchrome 的处理一致）。
    let mut g = ratio_table()
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner());
    let st = g.entry(key).or_insert(RatioState {
        last: to,
        generation: 0,
    });
    if (st.last - to).abs() > 0.0002 {
        st.generation += 1;
    }
    let from = st.last;
    st.last = to;
    RatioAnim {
        from,
        to,
        id: gpui::ElementId::Name(format!("ratio-{key}-{}", st.generation).into()),
    }
}
