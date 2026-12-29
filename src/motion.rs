//! 交互动效的共享状态：hover 开关表 + 统一的弹簧参数。
//!
//! GPUI 的 `.hover()` / `.active()` 是「瞬时样式」，没有过渡曲线；要做出「渐变」必须自己
//! 记住「鼠标是否在这个元素上」，再用 `with_spring` 把 0/1 变成颜色 alpha。
//!
//! 约定：
//! - key 用元素自己的稳定标识（导航 label、控件 id），不要每帧变化，否则弹簧每次重建。
//! - `on_hover` 只在 enter/leave 各触发一次，`notify` 一次即可，不会随鼠标移动刷帧。
//!
//! 三张表（hover / fade / ratio）以前是三个模块级 `OnceLock<Mutex<..>>`；现在统一收进
//! [`Motion`] 实例，由 `Runtime.motion` 持有。字段都是 `Arc`，克隆句柄很便宜，
//! 所以事件回调与返回的 element 闭包（要求 `'static`）都能各拿一份 owned 句柄。

use gpui::prelude::*;
use gpui::{AnimationExt, Hsla, InteractiveElement, Pixels, SpringAnimation, SpringConfig, div};
use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, AtomicU8, Ordering};
use std::sync::{Arc, Mutex};

/// hover / fade 两张表都是渲染期按 key 生长的（`format!("cs-item-{i}")` 一类），
/// 元素消失后没人删键，换页翻列表只增不减。上限到了直接清空：
/// 代价只是少量元素的动画落到终态（`fade` 首见即终态、hover 读到 false），
/// 比「长会话内存一直涨」划算得多。
const ANIM_TABLE_CAP: usize = 4096;

/// 窗口级「立刻重绘」回调：由 AppState / Mini 在渲染时各绑一次。
type Waker = Arc<dyn Fn(&mut gpui::App) + Send + Sync>;

#[derive(Default)]
struct MotionTable {
    /// hover 表用 `String` 键：页面里的行/卡按 `id` 生成 key（`chome-row-<id>`），
    /// 只要同一个元素每帧用同一个串，状态就连续；元素消失后留下的键不影响渲染。
    hover: HashMap<String, bool>,
    /// hover 颜色渐变的进度表：**只存曾经用 fade 读过的 key**（hover_color / hover_fade）。
    /// 单纯用 `with_spring` 的洗底层不在这里，避免白白拖起逐帧驱动。
    fade: HashMap<String, f32>,
    /// 正在过渡的 key（最多是鼠标刚扫过的那一两个），`advance` 只遍历它，
    /// 不再每 16ms 扫全表、也不对每个 key 再锁一次 hover 表。
    active: HashSet<String>,
}

/// 环境变量强制开关（`MYT_REDUCED_MOTION=1|true`，测试与命令行用）。
pub fn env_reduced_motion() -> bool {
    std::env::var("MYT_REDUCED_MOTION")
        .map(|v| v == "1" || v.eq_ignore_ascii_case("true"))
        .unwrap_or(false)
}

/// 生效规则（纯函数，方便单测）：设置页开关 **或** 环境变量，任一为真即减弱。
pub fn reduced_effective(pref_on: bool, env_on: bool) -> bool {
    pref_on || env_on
}

/// 进程级状态：0 = 尚未定（读一次环境变量），1 = 关，2 = 开。
static REDUCED: AtomicU8 = AtomicU8::new(0);

/// 等价于 CSS `prefers-reduced-motion` 的开关：开时 hover 渐变、chrome 收起/展开、
/// 海报墙飞行与所有 `with_animation` 定时动画全部直接跳位。
/// 来源两处（AES-14）：设置页「外观与主题 → 减弱动效」（落盘 `Saved.reduced_motion`，
/// 启动时由 [`set_reduced_motion`] 灌进来）与环境变量 `MYT_REDUCED_MOTION=1|true`（强制开）。
pub fn reduced_motion() -> bool {
    match REDUCED.load(Ordering::Relaxed) {
        1 => false,
        2 => true,
        _ => {
            let v = env_reduced_motion();
            REDUCED.store(if v { 2 } else { 1 }, Ordering::Relaxed);
            v
        }
    }
}

/// 设置页开关变动 / 存档回灌时调用：把「偏好 or 环境变量」写进进程级状态，立刻生效。
pub fn set_reduced_motion(pref_on: bool) {
    let eff = reduced_effective(pref_on, env_reduced_motion());
    REDUCED.store(if eff { 2 } else { 1 }, Ordering::Relaxed);
}

/// reduced-motion 下的毫秒口径：开关打开时压到 1ms，否则原样、但至少 1ms。
/// 既给 `with_animation` 用，也给那些「按动画时长挂清理定时器」的地方用，
/// 避免动效已经落位后，不可见的残影层还继续挂着等 200ms+。
pub fn anim_ms(ms: u64) -> u64 {
    anim_ms_with(ms, reduced_motion())
}

/// `with_animation` 时长的唯一出口：reduced-motion 时压到 1ms（动画直接落终态），
/// 否则原样、但至少 1ms（GPUI 的 `Animation::new(0)` 首帧会留下未应用样式的残影）。
pub fn anim_dur(ms: u64) -> std::time::Duration {
    std::time::Duration::from_millis(anim_ms(ms))
}

fn anim_ms_with(ms: u64, reduced: bool) -> u64 {
    if reduced { 1 } else { ms.max(1) }
}

/// 墙面弹簧参数（质量 1）。AES-14：海报墙的飞行/重排与 chrome（侧栏、搜索药丸、dock、
/// 顶栏）的展开收起共用这一条曲线——原先 chrome 走 220/240ms 的定时缓动，两套运动语言。
pub const WALL_SPRING_STIFFNESS: f32 = 300.;
pub const WALL_SPRING_DAMPING: f32 = 34.;

/// hover 弹簧参数（质量 1）：刚度 520 / 阻尼 46 → 阻尼比约 1.01，无过冲，约 200ms 落位。
pub const HOVER_SPRING_STIFFNESS: f32 = 520.;
pub const HOVER_SPRING_DAMPING: f32 = 46.;

/// 表驱动 hover 渐变（描边/字色/图标）的时间常数：与 hover 弹簧同速，99% 在约 200ms 内到位。
/// 之前是 90ms 指数常数，实际要 ~480ms 才落位，与洗底弹簧明显不同步。
const HOVER_FADE_TAU_SECS: f32 = 0.044;

/// hover 弹簧与表驱动渐变的统一收尾窗口：残差 < 0.5%，移出后挂载/清理最长保留到此刻。
pub const HOVER_SETTLE_SECS: f32 = 0.30;

/// 桌面端瞬时界面的语义时长（ms）：进场略缓，退场更快，统一落在 120–240ms。
/// 这些常量只决定 `with_animation` 的窗口，实际动画仍必须走 [`anim_dur`] 以受减弱动效门控。
pub const PLAYER_ENTER_MS: u64 = 220;
pub const PLAYER_EXIT_MS: u64 = 160;
pub const TOAST_ENTER_MS: u64 = 220;
pub const TOAST_EXIT_MS: u64 = 150;
pub const MINI_ENTER_MS: u64 = 180;
pub const WORD_IN_MS: u64 = 180;
pub const WORD_OUT_MS: u64 = 140;
pub const THEME_POP_IN_MS: u64 = 160;
pub const THEME_POP_OUT_MS: u64 = 120;
/// 页内切页签/设置分组时的内容轻换场（只动正文，不重播页头）。
pub const PANE_SWAP_MS: u64 = 180;

/// 页内内容轻换场：180ms ease-out-quint 淡入 + 6px 上浮，只包切换的正文区。
/// geometry wrapper 由调用方保持原有布局，这里只加 `.relative()` 做位移。
pub fn swap_in<E>(el: E, key: &'static str, generation: u64) -> impl gpui::IntoElement
where
    E: gpui::Styled + gpui::IntoElement + 'static,
{
    el.with_animation(
        gpui::ElementId::Name(format!("swap-{key}-{generation}").into()),
        gpui::Animation::new(anim_dur(PANE_SWAP_MS)).with_easing(gpui::ease_out_quint()),
        |el, t| el.opacity(t).relative().top(gpui::px(6. * (1. - t))),
    )
}

/// 弹簧阶跃响应（0→1）：`secs` 为经过的秒数，返回 0..1。
/// 刚度 300 / 阻尼 34 → 阻尼比约 0.98，几乎不回弹；320ms 走到 97.9%，400ms 走到 99.4%。
pub fn spring_step(secs: f32) -> f32 {
    if secs <= 0. {
        return 0.;
    }
    if reduced_motion() {
        return 1.;
    }
    let w0 = WALL_SPRING_STIFFNESS.sqrt();
    let zeta = WALL_SPRING_DAMPING / (2. * w0);
    let wd = w0 * (1. - zeta * zeta).max(0.).sqrt();
    let env = (-zeta * w0 * secs).exp();
    let decay = zeta / (1. - zeta * zeta).max(1e-4).sqrt();
    (1. - env * ((wd * secs).cos() + decay * (wd * secs).sin())).clamp(0., 1.)
}

/// 一条完整弹簧（收敛窗口）的名义时长：0.4s 时走到 99.4%，窗口末尾只剩 < 0.6% 的残差。
pub const SPRING_SPAN_SECS: f32 = 0.4;

/// `with_animation` / 归一化补间用的弹簧入口：把同一条 400ms 弹簧**压缩进各自窗口**。
/// `t` 是动画归一化进度 0..=1；`t >= 1` 精确落 1（终态不留 0.6% 残差、隐藏层不残留可点）。
/// 与早先按真实秒数取样的写法相比，窗口末尾不会再出现「弹簧只走到 90% 就被硬跳到 1」
/// 的末帧跃迁——不管窗口是 120 / 180 / 240 / 320ms，形状都是同一条弹簧。
pub fn spring_fill(t: f32) -> f32 {
    let t = t.clamp(0., 1.);
    if t <= 0. {
        return 0.;
    }
    if t >= 1. {
        return 1.;
    }
    spring_step(t * SPRING_SPAN_SECS)
}

/// hover / fade / ratio 三张表 + hover 过渡逻辑的持有者（`Runtime.motion`）。
#[derive(Clone, Default)]
pub struct Motion {
    table: Arc<Mutex<MotionTable>>,
    /// 进度条的插值状态：记住上一帧的比例，变化时生成新的 animation id（GPUI 靠 id 重启动画）。
    ratio: Arc<Mutex<HashMap<&'static str, RatioState>>>,
    /// 主窗/迷你窗各自注册的「立刻重绘」回调（键是 EntityId）。
    /// 以前 on_hover 只改表不通知视图：空闲 tick 400ms 一轮，hover 要先干等最多 400ms
    /// 才第一次重绘，整页的描边/洗底/字色都像卡住一样。
    wakers: Arc<Mutex<HashMap<gpui::EntityId, Waker>>>,
    /// 同一时刻只有一个 hover 驱动循环在按 16ms 推 fade 表。
    driver: Arc<AtomicBool>,
}

impl Motion {
    pub fn new() -> Self {
        Self::default()
    }

    fn table(&self) -> std::sync::MutexGuard<'_, MotionTable> {
        self.table.lock().unwrap_or_else(|p| p.into_inner())
    }

    pub fn bind_waker(&self, id: gpui::EntityId, waker: Waker) {
        let mut g = self.wakers.lock().unwrap_or_else(|p| p.into_inner());
        g.insert(id, waker);
    }

    pub fn has_waker(&self, id: gpui::EntityId) -> bool {
        self.wakers
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .contains_key(&id)
    }

    /// 通知所有挂载的窗口立刻重绘（hover 事件与驱动帧共用）。
    pub fn wake(&self, app: &mut gpui::App) {
        let list: Vec<_> = self
            .wakers
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .values()
            .cloned()
            .collect();
        for w in list {
            w(app);
        }
    }

    pub fn claim_driver(&self) -> bool {
        self.driver
            .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
            .is_ok()
    }

    pub fn release_driver(&self) {
        self.driver.store(false, Ordering::Release);
    }

    pub fn hovered(&self, key: &str) -> bool {
        *self.table().hover.get(key).unwrap_or(&false)
    }

    pub fn set_hovered(&self, key: &str, on: bool) -> bool {
        let mut t = self.table();
        if t.hover.len() > ANIM_TABLE_CAP {
            t.hover.clear();
        }
        let old = *t.hover.get(key).unwrap_or(&false);
        if old != on {
            t.hover.insert(key.to_string(), on);
            // 只有用过 fade 的 key 才需要表驱动颜色渐变；hover_wash 走 with_spring，
            // 重绘后自己动，不要为了它拉起 16ms 循环。
            if let Some(v) = t.fade.get(key) {
                let target = if on { 1.0 } else { 0.0 };
                if (target - *v).abs() > 0.004 {
                    t.active.insert(key.to_string());
                }
            }
        }
        if old != on {
            crate::log_debug!("motion", "hover {key} -> {on}");
        }
        old != on
    }

    /// hover 事件统一入口：改状态 → 推进第一帧 → 立刻通知窗口（并视需要启动驱动）。
    pub fn hover(&self, key: &str, on: bool, app: &mut gpui::App) {
        if self.set_hovered(key, on) {
            if self.animating() {
                self.advance(0.016);
            }
            self.wake(app);
        }
    }

    /// 清除某个前缀下仍被标记为悬停的 key（`keep` 指定的除外）。
    /// 侧栏快速扫过或页面重绘时 GPUI 偶发漏发 mouse-out，旧 key 会一直卡在 hover=true，
    /// 提示气泡便残留；这里在进入新项 / 指针离开整栏 / 点击导航时兜底收回。
    pub fn clear_hover_prefix(&self, prefix: &str, keep: Option<&str>) -> bool {
        let mut t = self.table();
        let stale: Vec<String> = t
            .hover
            .iter()
            .filter(|(k, v)| **v && k.starts_with(prefix) && Some(k.as_str()) != keep)
            .map(|(k, _)| k.clone())
            .collect();
        if stale.is_empty() {
            return false;
        }
        for k in stale {
            t.hover.insert(k.clone(), false);
            if let Some(v) = t.fade.get(&k)
                && (*v).abs() > 0.004
            {
                t.active.insert(k);
            }
        }
        true
    }

    /// hover 渐变用的目标值：当前是否悬停在该 key 上。
    pub fn hover_target(&self, key: &str) -> f32 {
        if *self.table().hover.get(key).unwrap_or(&false) {
            1.0
        } else {
            0.0
        }
    }

    /// 当前进度；第一次见到的 key 直接落在终态，避免首帧从 0 弹一下。
    pub fn fade(&self, key: &str) -> f32 {
        let mut t = self.table();
        let target = if *t.hover.get(key).unwrap_or(&false) {
            1.0
        } else {
            0.0
        };
        if reduced_motion() {
            t.fade.insert(key.to_string(), target);
            return target;
        }
        if let Some(v) = t.fade.get(key) {
            return *v;
        }
        if t.fade.len() > ANIM_TABLE_CAP {
            t.fade.clear();
            t.active.clear();
        }
        t.fade.insert(key.to_string(), target);
        target
    }

    /// 只推进 `active` 里的 key：`dt` 秒，指数逼近，约 200ms 落位（与 hover 弹簧同速）。
    /// 返回「还有元素在动」——驱动循环据此决定是否继续下一帧。
    pub fn advance(&self, dt: f32) -> bool {
        let mut t = self.table();
        if t.active.is_empty() {
            return false;
        }
        if reduced_motion() {
            // 直接跳到终态：把 active 里的 key 全部落位并清空，不再逐帧逼近。
            let keys: Vec<String> = t.active.iter().cloned().collect();
            for k in keys {
                let target = if *t.hover.get(&k).unwrap_or(&false) {
                    1.0
                } else {
                    0.0
                };
                t.fade.insert(k, target);
            }
            t.active.clear();
            return false;
        }
        let keys: Vec<String> = t.active.iter().cloned().collect();
        let mut moving = false;
        for k in keys {
            let target = if *t.hover.get(&k).unwrap_or(&false) {
                1.0
            } else {
                0.0
            };
            let mut done = false;
            if let Some(v) = t.fade.get_mut(&k) {
                let d = target - *v;
                if d.abs() > 0.004 {
                    *v += d * (dt / HOVER_FADE_TAU_SECS).min(1.0);
                    if (target - *v).abs() <= 0.004 {
                        *v = target;
                        done = true;
                    } else {
                        moving = true;
                    }
                } else {
                    *v = target;
                    done = true;
                }
            } else {
                done = true;
            }
            if done {
                t.active.remove(&k);
            }
        }
        moving
    }

    /// 是否还有 hover 渐变在跑。
    pub fn animating(&self) -> bool {
        !self.table().active.is_empty()
    }

    /// 当前进度对应的颜色：给图标之类「不能自己挂 hover」的子元素用。
    pub fn hover_color(
        &self,
        key: impl AsRef<str>,
        from: impl Into<Hsla>,
        to: impl Into<Hsla>,
    ) -> Hsla {
        tween(from.into(), to.into(), self.fade(key.as_ref()))
    }

    /// 当前进度对应的数值：给透明度 / 位移这类非颜色属性用（`fade` 同一条约 200ms 曲线）。
    /// 用法：配合 `hover_probe`（或已带探针的 `hover_wash`）读，`from` 为常态值、`to` 为 hover 值。
    pub fn hover_lerp(&self, key: impl AsRef<str>, from: f32, to: f32) -> f32 {
        from + (to - from) * self.fade(key.as_ref())
    }

    /// hover 描边 + 字色工厂：泛型保留调用方的元素类型（`Div` / `Stateful<Div>`），
    /// 颜色按当前进度逐通道插值。
    /// 用法：删掉原 `.hover(|s| s.border_color(..).text_color(..))`，把
    /// `motion.hover_fade(key, 常态描边, hover 描边, 常态字色, hover 字色)(div()...)` 包在最外层；
    /// 弹簧颜色要盖住外层终态色，所以工厂必须在最外层。
    pub fn hover_fade<E>(
        &self,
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
        let v = self.fade(&key);
        let (fb, tb): (Hsla, Hsla) = (from_border.into(), to_border.into());
        let (ft, tt): (Hsla, Hsla) = (from_text.into(), to_text.into());
        let probe_key = key;
        let motion = self.clone();
        move |el: E| {
            // `on_hover` 只挂在 Stateful 上，所以用一层透明的绝对定位探针接鼠标，
            // 主角元素类型不变（调用方的 `.id()/.on_click()` 链不受影响）。
            el.relative()
                .border_color(tween(fb, tb, v))
                .text_color(tween(ft, tt, v))
                .child(motion.hover_probe(probe_key.clone(), probe_key.clone()))
        }
    }

    /// 透明悬停探针：铺满父元素，只负责把 hover 状态写进本实例的 hover 表。
    pub fn hover_probe(
        &self,
        key: impl Into<String>,
        id: impl Into<String>,
    ) -> impl gpui::IntoElement {
        let key: String = key.into();
        let id: String = id.into();
        let motion = self.clone();
        div()
            .id(gpui::ElementId::Name(format!("probe-{id}").into()))
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_hover(
                move |on: &bool, _w: &mut gpui::Window, app: &mut gpui::App| {
                    motion.hover(&key, *on, app);
                },
            )
    }

    /// 通用「hover 洗底」层：绝对定位铺满父元素，自管 hover 状态并让背景 alpha 走弹簧。
    /// 用法：父元素 `.relative()`，把这个 layer 作为**第一个 child**（画在内容下面）。
    /// 只有背景会渐变；描边/字色仍由 `.hover()` 瞬切——叠图门禁按像素比对，
    /// 逐通道插值要等所有站点都迁完再统一，别一半渐变一半瞬切造成「更怪」的观感。
    pub fn hover_wash(
        &self,
        key: impl Into<String>,
        color: Hsla,
        radius: Pixels,
    ) -> impl gpui::IntoElement {
        let key: String = key.into();
        let hit = eid("wash-hit", &key);
        let anim = eid("wash-bg", &key);
        let target = self.hover_target(&key);
        let hover_key = key.clone();
        let motion = self.clone();
        div()
            .id(hit)
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .rounded(radius)
            .on_hover(
                move |on: &bool, _w: &mut gpui::Window, app: &mut gpui::App| {
                    motion.hover(&hover_key, *on, app);
                },
            )
            .with_spring(anim, spring(target), move |d, v| {
                d.bg(color.opacity(color.a * v))
            })
    }

    /// 读取/推进某个进度条的插值状态。key 必须在这个进度条上稳定且唯一
    /// （同一个 key 只能对应一个元素，否则两个条会互抢上一帧值）。
    pub fn ratio(&self, key: &'static str, to: f32) -> RatioAnim {
        let to = to.clamp(0., 1.);
        // 毒锁不 panic：ratio 只是进度动画的上一帧比例，读半截脏数据最多闪一帧，
        // 比「渲染线程直接 panic → 整窗白屏」可接受得多（和 audio/winchrome 的处理一致）。
        let mut g = self
            .ratio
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
}

/// 统一弹簧：临界阻尼附近（k=520 / c=46 / m=1），约 200ms 收敛，不回弹过冲。
/// 过冲会扫到相邻元素，叠图门禁对像素漂移很敏感，所以刻意选「不弹」的参数。
/// reduced-motion 下用 Completed 直接落目标值：即使调用方没有把 `App::set_reduce_motion`
/// 同步到 GPUI，hover 洗底与导航激活底也不会再跑弹簧。
pub fn spring(target: f32) -> SpringAnimation<f32> {
    let anim = SpringAnimation::new(SpringConfig::new(
        HOVER_SPRING_STIFFNESS,
        HOVER_SPRING_DAMPING,
        1.,
    ))
    .to(target)
    .from(0.);
    if reduced_motion() {
        anim.playback(gpui::SpringPlayback::Completed)
    } else {
        anim
    }
}

/// 稳定 element id：`with_spring` 靠它保存弹簧状态，前缀区分「洗底 / 当前页底色」两类弹簧。
pub fn eid(prefix: &str, key: &str) -> gpui::ElementId {
    gpui::ElementId::Name(format!("{prefix}-{key}").into())
}

/// 颜色线性插值（h 走最短弧），用于「常态色 → hover 色」的过渡；v=1 必须等于目标色，
/// 否则动画结束态与无动画时像素不一致，叠图门禁会漂。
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

/// 进度条的插值状态：记住上一帧的比例，变化时生成新的 animation id（GPUI 靠 id 重启动画）。
struct RatioState {
    last: f32,
    generation: u64,
}

/// 一次进度动画：`from` 是上一帧比例，`to` 是这一次算出来的比例，`id` 每次变化都换。
pub struct RatioAnim {
    pub from: f32,
    pub to: f32,
    pub id: gpui::ElementId,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fade_seeds_at_rest_and_animates_on_hover() {
        let m = Motion::new();
        // 首次渲染读到常态 0，并登记这个 key 用表驱动
        assert_eq!(m.fade("card"), 0.0);
        assert!(!m.animating());
        assert!(m.set_hovered("card", true));
        assert!(m.animating());
        assert_eq!(m.fade("card"), 0.0);
        let mut steps = 0;
        while m.advance(0.016) {
            steps += 1;
            assert!(steps < 18, "hover 渐变应在约 200ms 内收敛，实际 {steps} 帧");
        }
        // 16ms 驱动帧 + 首帧推进：落位应 ≤ 240ms（标准 150–300ms）
        assert!((steps + 1) as f32 * 0.016 <= 0.24, "steps={steps}");
        assert_eq!(m.fade("card"), 1.0);
        assert!(!m.animating());
        assert!(m.set_hovered("card", false));
        assert!(m.animating());
        while m.advance(0.016) {}
        assert_eq!(m.fade("card"), 0.0);
        assert!(!m.animating());
    }

    #[test]
    fn spring_only_key_does_not_start_fade_driver() {
        let m = Motion::new();
        assert!(m.set_hovered("wash-only", true));
        assert_eq!(m.hover_target("wash-only"), 1.0);
        // hover_wash 走 with_spring，不该拉起 16ms 表驱动
        assert!(!m.animating());
        assert!(!m.advance(0.016));
        // 之后才出现的 hover_color 首帧直接落终态
        assert_eq!(m.fade("wash-only"), 1.0);
        assert!(!m.animating());
    }

    #[test]
    fn hovered_before_first_fade_snaps_to_target() {
        let m = Motion::new();
        assert!(m.set_hovered("fresh", true));
        assert_eq!(m.fade("fresh"), 1.0);
        assert!(!m.animating());
    }

    #[test]
    fn repeated_hover_signal_is_ignored() {
        let m = Motion::new();
        assert_eq!(m.fade("btn"), 0.0);
        assert!(m.set_hovered("btn", true));
        assert!(m.advance(0.016));
        let mid = m.fade("btn");
        assert!(mid > 0.0 && mid < 1.0);
        // 同一个 on_hover 布尔重复送出，不应重置当前进度
        assert!(!m.set_hovered("btn", true));
        assert_eq!(m.fade("btn"), mid);
    }

    /// 瞬时浮层：进场不拖沓，退场必须快于进场且不短于 100ms。
    #[test]
    fn transient_surface_tokens_stay_brisk_and_exit_faster() {
        for (enter, exit) in [
            (PLAYER_ENTER_MS, PLAYER_EXIT_MS),
            (TOAST_ENTER_MS, TOAST_EXIT_MS),
            (WORD_IN_MS, WORD_OUT_MS),
            (THEME_POP_IN_MS, THEME_POP_OUT_MS),
        ] {
            assert!((120..=240).contains(&enter), "enter={enter}");
            assert!(exit <= enter && exit >= 100, "enter={enter} exit={exit}");
        }
        assert_eq!(MINI_ENTER_MS, 180);
        assert_eq!(PANE_SWAP_MS, 180);
    }

    /// AES-14：chrome 与墙面共用的弹簧曲线（刚度 300 / 阻尼 34）。
    #[test]
    fn spring_step_is_the_wall_curve() {
        assert_eq!(spring_step(-1.), 0.);
        assert_eq!(spring_step(0.), 0.);
        // 约 105ms 时走到一半多一点，378ms 时已过 98%，远期收敛到 1
        let early = spring_step(0.105);
        assert!(early > 0.4 && early < 0.8, "early={early}");
        let late = spring_step(0.378);
        assert!(late > 0.98, "late={late}");
        assert_eq!(spring_step(10.), 1.);
        // 单调：弹簧几乎不回弹（阻尼比 ≈ 0.98）
        let mut prev = 0.;
        for i in 1..=40 {
            let v = spring_step(i as f32 * 0.01);
            assert!(v >= prev - 1e-4, "step {i} 回弹：{prev} -> {v}");
            prev = v;
        }
    }

    /// 减弱动效的两处来源取「或」：设置页开关（落盘）或环境变量，任一为真即生效。
    #[test]
    fn reduced_motion_pref_or_env_both_turn_it_on() {
        assert!(!reduced_effective(false, false));
        assert!(reduced_effective(true, false));
        assert!(reduced_effective(false, true));
        assert!(reduced_effective(true, true));
    }

    /// reduced-motion 覆盖所有 `with_animation`：开关打开时时长一律压到 1ms，关闭时至少 1ms。
    #[test]
    fn anim_dur_collapses_under_reduced_motion() {
        assert_eq!(anim_ms_with(240, false), 240);
        assert_eq!(anim_ms_with(0, false), 1);
        assert_eq!(anim_ms_with(240, true), 1);
        assert_eq!(anim_ms_with(0, true), 1);
        // 清理定时器与动画共用同一毫秒口径
        assert_eq!(anim_ms(250), 250);
        assert_eq!(anim_dur(180), std::time::Duration::from_millis(180));
    }

    /// hover 弹簧与表驱动渐变必须同速：阻尼比接近 1（不弹跳），300ms 内残差 < 0.5%。
    #[test]
    fn hover_spring_is_near_critically_damped_and_unified() {
        let w0 = HOVER_SPRING_STIFFNESS.sqrt();
        let zeta = HOVER_SPRING_DAMPING / (2. * w0);
        assert!((zeta - 1.).abs() < 0.05, "hover zeta={zeta}");
        let tail = (-zeta * w0 * HOVER_SETTLE_SECS).exp();
        assert!(tail < 0.005, "300ms 后弹簧残差过大：{tail}");
        // 表驱动指数渐变在 300ms 后残差 < 0.5%
        let fade_tail = (-HOVER_SETTLE_SECS / HOVER_FADE_TAU_SECS).exp();
        assert!(fade_tail < 0.005, "fade 300ms 残差 {fade_tail}");
    }

    /// `spring_fill`：整条弹簧压缩进动画窗口。端点精确（0→0、1→1），窗口 9 成处已到 98%+，
    /// 末尾残差 < 1%，单调递增——替换掉「按名义时长取样、到点硬跳」的末帧跃迁。
    #[test]
    fn spring_fill_covers_the_full_spring_inside_any_window() {
        assert_eq!(spring_fill(-0.5), 0.);
        assert_eq!(spring_fill(0.), 0.);
        assert_eq!(spring_fill(1.), 1.);
        assert_eq!(spring_fill(2.), 1.);
        let near = spring_fill(0.9);
        assert!(near > 0.975 && near < 0.995, "near={near}");
        // 末帧跃迁幅度：从 t=0.99 到 1 的增量远小于旧实现（180ms 窗口旧写法 ≈ 0.06 / 240ms ≈ 0.04）
        let tail = 1. - spring_fill(0.99);
        assert!(tail < 0.02, "tail={tail}");
        let mut prev = 0.;
        for i in 1..=100 {
            let v = spring_fill(i as f32 * 0.01);
            assert!(v >= prev - 1e-5, "frac {i} 回弹：{prev} -> {v}");
            prev = v;
        }
    }

    /// 60fps 逐帧复核：把弹簧压进各真实窗口（120/180/240/260/320/340/560ms），按 16.67ms 采样——
    /// 全程单调、无台阶，单帧增量有上限，末帧（含落 1）的增量很小，不会出现「到点硬跳」。
    /// 另按真实秒数复核墙面飞行用的 `spring_step`（400ms 窗口）。
    #[test]
    fn spring_fill_is_smooth_at_sixty_fps() {
        for window_ms in [120u32, 180, 240, 260, 320, 340, 560] {
            let frames = (window_ms as f32 * 60. / 1000.).ceil().max(1.) as u32;
            let mut prev = 0.;
            let mut max_step: f32 = 0.;
            let mut last_step = 0.;
            for i in 1..=frames {
                let v = if i == frames {
                    1.
                } else {
                    spring_fill(i as f32 / frames as f32)
                };
                let d = v - prev;
                assert!(d >= -1e-5, "{window_ms}ms 第 {i} 帧回弹 {prev} -> {v}");
                max_step = max_step.max(d);
                last_step = d;
                prev = v;
            }
            assert_eq!(prev, 1., "{window_ms}ms 末帧必须精确落 1");
            assert!(
                max_step <= 0.40,
                "{window_ms}ms 单帧增量 {max_step:.3} 过大"
            );
            assert!(last_step <= 0.08, "{window_ms}ms 末帧仍跃迁 {last_step:.3}");
        }
        // 墙面飞行：按真实秒数采样 400ms（24 帧），峰值单帧增量 ~0.11
        let mut prev = 0.;
        let mut peak: f32 = 0.;
        for i in 1..=24 {
            let v = spring_step(i as f32 / 60.);
            let d = v - prev;
            assert!(d >= -1e-4, "墙面弹簧第 {i} 帧回弹 {prev} -> {v}");
            peak = peak.max(d);
            prev = v;
        }
        assert!(peak <= 0.15, "墙面弹簧单帧峰值 {peak:.3}");
        assert!(prev > 0.99, "400ms 时墙面弹簧应已过 99%，实际 {prev:.4}");
    }
}
