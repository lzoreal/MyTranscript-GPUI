//! 海报墙主题首页（真壳 `ct-pack-folia-poster`）：
//! 12 列满幅瓦片墙（模板 0..3 每块 8 行、块高 2 格间隔）+ 顶部搜索药丸已由外壳画。
//! 布局逐条对应真壳 `07-routes-pages.js` 的 BLOCK_TEMPLATES / renderHomeCards 与
//! `themes/folia-poster.css` 的 `#homeRecommended` 段。

use super::super::*;
use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;
use gpui::{
    Animation, AnimationExt, Div, FontWeight, ScrollDelta, ScrollEvent, div, linear_color_stop,
    linear_gradient, px,
};

const COLS: u8 = 12;
type PosterRect = (f32, f32, f32, f32);
type PosterCardHit = (usize, PosterRect);

/// 锚点瓦片在当前布局中的块内格位（f32 为列/行单位）
struct PosterAnchor {
    variant: usize,
    block: usize,
    x: f32,
    y: f32,
    w: f32,
    h: f32,
}
const ROWS: u8 = 8;
const GAP: f32 = 2.;

/// 单层整幅渐变：覆盖整个父布局，避免分段拼接在缩放时因亚像素取整露出亮线。
fn poster_grad_layer(angle: f32, from: gpui::LinearColorStop, to: gpui::LinearColorStop) -> Div {
    div()
        .absolute()
        .top(px(0.))
        .left(px(0.))
        .right(px(0.))
        .bottom(px(0.))
        .bg(linear_gradient(angle, from, to))
}
/// 滚轮平滑：80ms 时间常数、单帧上限 260px、积压上限 720px（对应真壳 rAF 惯量）
const WHEEL_TAU: f32 = 0.08;
const WHEEL_MAX_STEP: f32 = 260.;
const WHEEL_MAX_PENDING: f32 = 720.;
/// Folia `WALL_WHEEL_SMOOTHING`：像素模式单轴增量不小于它才可能是鼠标滚轮一格；
/// 两次事件间隔超过它算新手势，重新判别滚轮/触控板。
const WHEEL_MIN_NOTCH: f32 = 50.;
const WHEEL_GESTURE_GAP_MS: f32 = 120.;
/// Folia `useWallPointerPan`：指针移动超过 7px 才算拖拽，避免点选时手抖把墙面带跑。
const DRAG_THRESHOLD: f32 = 7.;
/// Folia `WALL_REFLOW_SPRING`：点开/收起卡片重排的弹簧参数（质量 1）。
/// 与 chrome 的展开收起共用同一组参数（`crate::motion::WALL_SPRING_*`）。
const REFLOW_STIFFNESS: f32 = crate::motion::WALL_SPRING_STIFFNESS;
const REFLOW_DAMPING: f32 = crate::motion::WALL_SPRING_DAMPING;
/// Folia `WALL_FLIGHT_MS`：重排飞行时长 260..560ms（按真实弹簧积分到静止，4ms 步进）。
const FLIGHT_MIN_MS: f32 = 260.;
const FLIGHT_MAX_MS: f32 = 560.;

/// CSS `cubic-bezier(x1,y1,x2,y2)` 求值（x 方向二分/牛顿迭代，y 输出）。
fn cubic_bezier(t: f32, x1: f32, y1: f32, x2: f32, y2: f32) -> f32 {
    let t = t.clamp(0., 1.);
    if t <= 0. || t >= 1. {
        return t;
    }
    let bez = |a: f32, b: f32, u: f32| {
        let inv = 1. - u;
        3. * inv * inv * u * a + 3. * inv * u * u * b + u * u * u
    };
    let (mut lo, mut hi) = (0f32, 1f32);
    let mut u = t;
    for _ in 0..10 {
        let x = bez(x1, x2, u);
        if x < t {
            lo = u;
        } else {
            hi = u;
        }
        u = (lo + hi) / 2.;
    }
    bez(y1, y2, u)
}

/// Folia 海报墙动效曲线。
fn poster_ease(t: f32) -> f32 {
    if crate::motion::reduced_motion() {
        return 1.;
    }
    cubic_bezier(t, 0.2, 0.76, 0.22, 1.0)
}
fn poster_enter_ease(t: f32) -> f32 {
    if crate::motion::reduced_motion() {
        return 1.;
    }
    cubic_bezier(t, 0.18, 0.78, 0.2, 1.0)
}

/// Folia `wallSpringTrack`：按弹簧积分求从 0 到 `reach` 的静止时长（260..560ms, 4ms 步进）。
fn wall_flight_ms(reach: f32) -> f32 {
    // AES-14：reduced-motion 下不飞，直接跳位（1ms 让调用方的 `elapsed / ms` 不除零）。
    if crate::motion::reduced_motion() {
        return 1.;
    }
    let reach = reach.abs().max(1.);
    let (mut x, mut v) = (0f32, 0f32);
    let dt = 0.004;
    let mut ms = FLIGHT_MAX_MS;
    for i in 1..=(FLIGHT_MAX_MS as usize / 4) {
        let acc = REFLOW_STIFFNESS * (reach - x) - REFLOW_DAMPING * v;
        v += acc * dt;
        x += v * dt;
        if (reach - x).abs() <= 0.5 && v.abs() <= 2. {
            ms = (i as f32 * 4.).clamp(FLIGHT_MIN_MS, FLIGHT_MAX_MS);
            break;
        }
    }
    ms
}

/// 点选/收起飞行时长：按格位变化最大的像素位移估算 reach。
fn poster_flight_ms(key: usize, closing: bool, col_w: f32, row_h: f32, pan_reach: f32) -> f32 {
    let (variant, n) = (key / 10000, key % 10000);
    let _ = variant;
    let b = n / 12;
    let slot = n % 12;
    if slot >= 12 || b >= 4 {
        return wall_flight_ms(pan_reach);
    }
    let tpl = &TEMPLATES[b % TEMPLATES.len()];
    let Some(arr) = expanded_block(tpl, slot) else {
        return wall_flight_ms(pan_reach);
    };
    let (sx, sy, sw, sh) = tpl[slot];
    let (ex, ey, ew, eh) = arr[slot];
    let s = (sx as f32, sy as f32, sw as f32, sh as f32);
    let e = (ex as f32, ey as f32, ew as f32, eh as f32);
    let (a, z) = if closing { (e, s) } else { (s, e) };
    let dx = (z.0 - a.0).abs() * (col_w + GAP);
    let dy = (z.1 - a.1).abs() * (row_h + GAP);
    let dw = (z.2 - a.2).abs() * col_w;
    let dh = (z.3 - a.3).abs() * row_h;
    wall_flight_ms(dx.max(dy).max(dw).max(dh).max(pan_reach.abs()))
}

/// 弹簧阶跃响应（0→1，质量 1，刚度 300，阻尼 34）：t 为 0..1 的归一化进度（对应 ms）。
/// 曲线本体在 `crate::motion::spring_step`（chrome 的展开收起共用同一条）。
fn spring_reflow_ms(t: f32, ms: f32) -> f32 {
    let t = t.clamp(0., 1.);
    if t >= 1. {
        return 1.;
    }
    crate::motion::spring_step(t * ms / 1000.)
}

/// 滚轮来源判别（Folia `createWallWheelClassifier`）：同一手势里出现过触控板式事件，
/// 整次手势都按触控板直接跟手；否则单轴、步长 ≥ 50px 的像素增量按鼠标滚轮走平滑。
fn wheel_source_is_trackpad(
    dx: f32,
    dy: f32,
    lines: bool,
    touch: bool,
    same_gesture: bool,
    prev_trackpad: bool,
) -> bool {
    if touch {
        return true;
    }
    if lines {
        return false;
    }
    let x = dx.abs();
    let y = dy.abs();
    let single_axis = (x == 0.) != (y == 0.);
    !single_axis || x.max(y) < WHEEL_MIN_NOTCH || (same_gesture && prev_trackpad)
}

/// Windows 的 wheel delta 向上为正；墙面偏移取「wall_y 越大内容越往上」，
/// 所以滚轮向下（dy<0）要让 pending 增加，整体取反。
fn wheel_pending_delta(dy: f32) -> f32 {
    -dy
}

/// 墙面纵坐标（模整面墙高）：滚轮步进让内容上移，拖拽/惯性 dy 让内容跟手下移。
fn wall_y_next(wall_y: f32, wheel_step: f32, mom_y: f32, wrap_h: f32) -> f32 {
    (wall_y + wheel_step - mom_y).rem_euclid(wrap_h)
}

/// 指针纵向位移 dy 换算成墙偏移：向下拖 dy>0 → wall_y 减小 → 瓦片 y 增大（跟手）。
fn wall_y_drag(wall_y: f32, dy: f32, wrap_h: f32) -> f32 {
    (wall_y - dy).rem_euclid(wrap_h)
}

/// 抬手惯性常量对齐真壳当前 `bindWallDragPan`（07-routes-pages.js）：
/// 松手距最后移动 >100ms 或速度 <60px/s 不触发；每 rAF 先位移再乘 0.94 衰减，
/// 衰减后速度 <40px/s 停止（停止帧的位移仍生效）；不限幅、不乘 power。
const MOM_MIN_SPEED: f32 = 60.;
const MOM_STALE_SECS: f32 = 0.10;
const MOM_DECAY_PER_FRAME: f32 = 0.94;
const MOM_STOP_SPEED: f32 = 40.;
/// 纯几何：按新视口宽高重算墙面相机，使锚点瓦片中心落在 `(avail/2, vh/2-20)`。
/// 返回 `(wall_x, shift, wall_y)`；横向相位归一化到 `[0, avail)`，纵向按 4 块循环取模。
fn poster_recentered_wall(
    avail: f32,
    vh: f32,
    anchor: &PosterAnchor,
    mut wx: f32,
    mut sh: i32,
) -> (f32, i32, f32) {
    let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
    let row_h = col_w;
    let block_h = ROWS as f32 * (row_h + GAP);
    let wrap_h = 4. * block_h;
    let tw = anchor.w * col_w + (anchor.w - 1.) * GAP;
    let th = anchor.h * row_h + (anchor.h - 1.) * GAP;
    let tx = anchor.x * (col_w + GAP) + tw / 2.;
    let ty = anchor.y * (row_h + GAP) + th / 2.;

    while wx >= avail {
        wx -= avail;
        sh -= 1;
    }
    while wx < 0. {
        wx += avail;
        sh += 1;
    }
    let k = (anchor.variant as i32 + 1 - sh).rem_euclid(4);
    let col_left = wx + (k - 1) as f32 * avail;
    let dx = avail / 2. - (col_left + tx);
    let mut nx = wx + dx;
    while nx >= avail {
        nx -= avail;
        sh -= 1;
    }
    while nx < 0. {
        nx += avail;
        sh += 1;
    }
    let target_y = (vh / 2. - 20.).max(0.);
    // 让渲染的循环副本（sy0 或 sy0 - wrap_h 中贴住视口的那一份）正好落在 target_y
    let desired_sy = target_y - ty;
    let ny = (anchor.block as f32 * block_h - desired_sy).rem_euclid(wrap_h);
    (nx, sh.rem_euclid(4), ny)
}

/// 点选放大态对其余瓦片的压暗（参考 Folia `.is-lights-out`，但收敛到 42%，
/// 用户反馈 80% 太重：仍能分出焦点，又看清周围封面）
/// 点选其余瓦片压暗淡幕（真壳 `.folia-wall-plane::after`，色 #07070c，opacity .48，280ms）。
/// 在播键是否指向当前节目的合法格位：`variant` 0..4、`n` 0..48，且该格位在池里映射到 `slug`。
fn poster_key_is_current(
    key: usize,
    pool_len: usize,
    matches_slug: impl Fn(usize) -> bool,
) -> bool {
    if pool_len == 0 {
        return false;
    }
    let variant = key / 10000;
    let n = key % 10000;
    variant < 4 && n < 48 && matches_slug((n + variant * 13) % pool_len)
}

/// 纵向周期性块副本：返回 `base_y + m*wh` 中离视口中心最近的一份 y（瓦片高 `h`）。
/// 墙面纵向按 `wh = 4 块`循环，同一块在屏幕上下各有一份无限重复的副本。
fn poster_nearest_copy_y(base_y: f32, h: f32, wh: f32, vh: f32) -> f32 {
    if wh <= 0. {
        return base_y;
    }
    let m = ((vh / 2. - (base_y + h / 2.)) / wh).round();
    base_y + m * wh
}

/// 进入海报墙首页时是否要把在播大卡居中：对齐真壳回首页时
/// `centerTileAnywhere(playing)` 的判定——卡心与视口中心偏差超过 40px，
/// 或卡片有任意一边越出视口，就滑回中央。否则首屏会停在原地，
/// 窄/矮视口（如 1120×700）里在播大卡的标题与底部徽标会被截断。
fn poster_home_needs_center(rect: PosterRect, avail: f32, vh: f32) -> bool {
    let dx = (rect.0 + rect.2 / 2. - avail / 2.).abs();
    let dy = (rect.1 + rect.3 / 2. - vh / 2.).abs();
    dx > 40.
        || dy > 40.
        || rect.0 < 0.
        || rect.1 < 0.
        || rect.0 + rect.2 > avail + 0.5
        || rect.1 + rect.3 > vh + 0.5
}

const POSTER_DIM: f32 = 0.48;
const POSTER_DIM_MS: f32 = 280.;

/// 整墙压暗目标：墙池里有正在播的节目时始终保持满量，不随视口里能否看到在播副本变化；
/// 没有在播节目时才交回 peek 的展开/收起曲线。
fn poster_dim_target(playing_on_wall: bool, peek_dim: f32) -> f32 {
    if playing_on_wall {
        POSTER_DIM
    } else {
        peek_dim
    }
}

/// 拖拽速度采样：按真实时间间隔换算 px/s（不是每事件像素，避免帧率影响手感）。
fn drag_velocity_sample(dx: f32, dy: f32, dt_secs: f32) -> Option<(f32, f32)> {
    if !dt_secs.is_finite() || dt_secs < 0.0005 {
        return None;
    }
    // 两帧间隔很长时（卡顿/离开窗口）不把偶尔的微动误判成高速
    let dt = dt_secs.min(0.1);
    Some((dx / dt, dy / dt))
}

/// 松手速度 → 初始惯性速度（px/s）：过期或低于阈值归零，否则原速进入甩动。
fn release_momentum(vx: f32, vy: f32, age_secs: f32) -> (f32, f32) {
    if !age_secs.is_finite() || age_secs > MOM_STALE_SECS {
        return (0., 0.);
    }
    let speed = vx.hypot(vy);
    if !speed.is_finite() || speed < MOM_MIN_SPEED {
        return (0., 0.);
    }
    (vx, vy)
}

/// 一帧惯性：返回 (本帧位移 px, 下一帧速度 px/s)。
/// 精确复刻真壳 rAF `step(now)`：`dt = min(50ms, now-last)`，先按当前速度位移，
/// 再把速度乘 0.94；若衰减后的合速度 <40px/s 则本帧后停下。
fn inertia_step(vx: f32, vy: f32, dt: f32) -> ((f32, f32), (f32, f32)) {
    if (vx == 0. && vy == 0.) || !dt.is_finite() || dt <= 0. {
        return ((0., 0.), (0., 0.));
    }
    let dt = dt.min(0.05);
    let d = (vx * dt, vy * dt);
    let (nx, ny) = (vx * MOM_DECAY_PER_FRAME, vy * MOM_DECAY_PER_FRAME);
    if nx.hypot(ny) < MOM_STOP_SPEED {
        return (d, (0., 0.));
    }
    (d, (nx, ny))
}

// 4 套 12 格拼块模板（每块 12 张卡，满 12×8 网格）
const TEMPLATES: [[(u8, u8, u8, u8); 12]; 4] = [
    [
        (0, 0, 6, 4),
        (6, 0, 3, 2),
        (9, 0, 3, 2),
        (6, 2, 3, 2),
        (9, 2, 3, 2),
        (0, 4, 3, 2),
        (3, 4, 3, 2),
        (6, 4, 3, 4),
        (9, 4, 3, 2),
        (9, 6, 3, 2),
        (0, 6, 4, 2),
        (4, 6, 2, 2),
    ],
    [
        (0, 0, 3, 2),
        (3, 0, 3, 2),
        (6, 0, 6, 4),
        (0, 2, 3, 2),
        (3, 2, 3, 2),
        (0, 4, 3, 2),
        (3, 4, 3, 2),
        (0, 6, 2, 2),
        (2, 6, 2, 2),
        (4, 6, 2, 2),
        (6, 4, 6, 2),
        (6, 6, 6, 2),
    ],
    [
        (0, 0, 6, 2),
        (6, 0, 3, 4),
        (9, 0, 3, 4),
        (0, 2, 3, 2),
        (3, 2, 3, 2),
        (0, 4, 6, 4),
        (6, 4, 2, 2),
        (8, 4, 2, 2),
        (10, 4, 2, 2),
        (6, 6, 2, 2),
        (8, 6, 2, 2),
        (10, 6, 2, 2),
    ],
    [
        (0, 0, 4, 4),
        (4, 0, 4, 4),
        (8, 0, 2, 2),
        (10, 0, 2, 2),
        (8, 2, 2, 2),
        (10, 2, 2, 2),
        (0, 4, 6, 2),
        (6, 4, 6, 2),
        (0, 6, 3, 2),
        (3, 6, 3, 2),
        (6, 6, 3, 2),
        (9, 6, 3, 2),
    ],
];

pub(crate) fn cn_cat(raw: &str) -> String {
    match raw.trim() {
        "Arts" => "艺术",
        "Design" => "设计",
        "Technology" => "科技",
        "True Crime" => "真实犯罪",
        "Society & Culture" => "社会与文化",
        "Documentary" => "纪录片",
        "History" => "历史",
        "Comedy" => "喜剧",
        "TV & Film" => "影视",
        "Film Reviews" => "影视评论",
        "Science" => "科学",
        "Social Sciences" => "社会科学",
        "Language Learning" => "语言学习",
        "Education" => "教育",
        "Health & Fitness" => "健康",
        "Mental Health" => "心理健康",
        "News" => "新闻",
        "Daily News" => "每日新闻",
        "Business" => "商业",
        "Music" => "音乐",
        "Leisure" => "休闲",
        "Psychology" => "心理学",
        other => other,
    }
    .to_string()
}

fn poster_meta(show: &crate::data::Show) -> String {
    let mut parts: Vec<String> = show.categories.iter().take(2).map(|c| cn_cat(c)).collect();
    if !parts.iter().any(|c| c == "英语") {
        parts.push("英语".into());
    }
    parts.join(" · ")
}

/// 把矩形按最均衡面积切 k 份（真壳 `partitionRect` 的逐行移植）。
fn partition_rect(x: u8, y: u8, w: u8, h: u8, k: u8, out: &mut Vec<(u8, u8, u8, u8)>) -> bool {
    if k == 1 {
        out.push((x, y, w, h));
        return true;
    }
    if w < 2 || h < 2 || (w as u32) * (h as u32) < 4 * (k as u32) {
        return false;
    }
    let mut cuts: Vec<(u8, u8, u8, f32)> = Vec::new();
    if w >= 4 {
        for cut in 2..=w - 2 {
            let a1 = (cut as u32) * (h as u32);
            let a2 = ((w - cut) as u32) * (h as u32);
            for k1 in 1..k {
                if a1 >= 4 * (k1 as u32) && a2 >= 4 * ((k - k1) as u32) {
                    let skew = (a1 as f32 / k1 as f32 - a2 as f32 / (k - k1) as f32).abs();
                    cuts.push((0, cut, k1, skew));
                }
            }
        }
    }
    if h >= 4 {
        for cut in 2..=h - 2 {
            let a1 = (w as u32) * (cut as u32);
            let a2 = (w as u32) * ((h - cut) as u32);
            for k1 in 1..k {
                if a1 >= 4 * (k1 as u32) && a2 >= 4 * ((k - k1) as u32) {
                    let skew = (a1 as f32 / k1 as f32 - a2 as f32 / (k - k1) as f32).abs();
                    cuts.push((1, cut, k1, skew));
                }
            }
        }
    }
    cuts.sort_by(|a, b| a.3.total_cmp(&b.3));
    for (axis, cut, k1, _) in cuts {
        let mark = out.len();
        let ok = if axis == 0 {
            partition_rect(x, y, cut, h, k1, out)
                && partition_rect(x + cut, y, w - cut, h, k - k1, out)
        } else {
            partition_rect(x, y, w, cut, k1, out)
                && partition_rect(x, y + cut, w, h - cut, k - k1, out)
        };
        if ok {
            return true;
        }
        out.truncate(mark);
    }
    false
}

/// 真壳 `reflowBlockRects`：在播瓦片占 6×6，其余 11 张按剩余条带面积均衡重排。
/// 返回 12 个 `(x, y, w, h)`，首项固定是放大的在播瓦片。
fn reflow_block_rects(ax: u8, ay: u8) -> Option<Vec<(u8, u8, u8, u8)>> {
    let mut free: Vec<(u8, u8, u8, u8)> = Vec::new();
    if ay > 0 {
        free.push((0, 0, 12, ay));
    }
    if ay + 6 < 8 {
        free.push((0, ay + 6, 12, 8 - ay - 6));
    }
    if ax > 0 {
        free.push((0, ay, ax, 6));
    }
    if ax + 6 < 12 {
        free.push((ax + 6, ay, 12 - ax - 6, 6));
    }
    let k = 11usize;
    let mut counts: Vec<usize> = vec![1; free.len()];
    let mut assigned = free.len();
    while assigned < k {
        let mut pick: Option<usize> = None;
        let mut best = -1f32;
        for (i, r) in free.iter().enumerate() {
            let area = (r.2 as f32) * (r.3 as f32);
            if counts[i] >= ((area / 4.) as usize) {
                continue;
            }
            let per = area / counts[i] as f32;
            if per > best {
                best = per;
                pick = Some(i);
            }
        }
        let Some(p) = pick else { break };
        counts[p] += 1;
        assigned += 1;
    }
    let mut out: Vec<(u8, u8, u8, u8)> = Vec::new();
    for (i, r) in free.iter().enumerate() {
        if !partition_rect(r.0, r.1, r.2, r.3, counts[i] as u8, &mut out) {
            return None;
        }
    }
    if out.len() != k {
        return None;
    }
    let mut rects = Vec::with_capacity(12);
    rects.push((ax, ay, 6, 6));
    rects.extend(out);
    Some(rects)
}

/// 海报墙几何：`(列宽, 行高, 块高, 整面循环高)`。
fn poster_metrics(avail: f32) -> (f32, f32, f32, f32) {
    let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
    let row_h = col_w;
    let block_h = ROWS as f32 * (row_h + GAP);
    (col_w, row_h, block_h, 4. * block_h)
}

/// 单块 12 格在播展开：命中在播卡则返回重排后的 12 个格位，否则 None。
fn expanded_block(tpl: &[(u8, u8, u8, u8); 12], play_slot: usize) -> Option<Vec<(u8, u8, u8, u8)>> {
    let (sx, sy, _, _) = tpl[play_slot];
    let ax = match sx {
        1 => 2,
        5 => 4,
        v => v,
    }
    .min(6);
    let ay = if sy <= 1 { 0 } else { 2 };
    let rs = reflow_block_rects(ax, ay)?;
    let mut arr = vec![(0u8, 0u8, 0u8, 0u8); 12];
    arr[play_slot] = rs[0];
    let mut pool: Vec<(u8, u8, u8, u8)> = rs[1..].to_vec();
    for slot in 0..12 {
        if slot == play_slot {
            continue;
        }
        let ox = tpl[slot].0 as f32 + 0.5;
        let oy = tpl[slot].1 as f32 + 0.5;
        let mut pick = 0usize;
        let mut best = f32::INFINITY;
        for (i, r) in pool.iter().enumerate() {
            let cx = r.0 as f32 + r.2 as f32 / 2.;
            let cy = r.1 as f32 + r.3 as f32 / 2.;
            let d = (cx - ox) * (cx - ox) + (cy - oy) * (cy - oy);
            if d < best {
                best = d;
                pick = i;
            }
        }
        arr[slot] = pool.remove(pick);
    }
    Some(arr)
}

impl AppState {
    /// 首页海报墙的节目池：与渲染路径共用一份口径（订阅集合优先但保持目录顺序）。
    fn poster_pool(&self) -> Vec<crate::data::Show> {
        // 真壳 `renderHome()`：海报墙固定展示目录里带 RSS 的全部节目（按 slug），
        // 与「订阅」无关——订阅按钮只改行动作和播客库，不能让整面墙随订阅数塌缩成几档节目。
        self.library
            .catalog()
            .shows
            .iter()
            .filter(|s| !s.feed.is_empty())
            .cloned()
            .chain(self.library.custom().iter().map(|c| c.as_show()))
            .collect()
    }

    /// 当前在播节目是否真的出现在海报墙池子里；不在时隐藏“正在播放”定位胶囊，
    /// 避免空墙/失效节目上挂着一个点了没反应的按钮。
    pub(crate) fn poster_has_playing_tile(&self) -> bool {
        let Some(ep) = self.current_episode() else {
            return false;
        };
        let slug = ep.slug.as_str();
        self.poster_pool().iter().any(|s| s.slug == slug)
    }

    fn poster_slug_of_key(&self, key: usize) -> Option<String> {
        let pool = self.poster_pool();
        if pool.is_empty() {
            return None;
        }
        let variant = key / 10000;
        let n = key % 10000;
        let idx = (n + variant * 13) % pool.len();
        pool.get(idx).map(|s| s.slug.clone())
    }

    /// 在播键 `key` 是否仍指向当前节目的合法格位（4 个变体 × 4 块 × 12 格 = variant 0..4、n 0..48）。
    /// 只看「键与节目在池里的排布是否对得上」，**不看它此刻是否落在视口里**：
    /// 在播瓦片是墙上固定的一张卡，滚动不该把它换成另一份副本去跟随视角。
    fn poster_key_is_current(&self, key: usize, pool: &[crate::data::Show], slug: &str) -> bool {
        poster_key_is_current(key, pool.len(), |i| pool[i].slug == slug)
    }

    /// 当前墙面上在播节目的副本：覆盖 4 个变体列（`k = -1..=2`，各取距视口最近的一列），
    /// 每块纵向取距视口中心最近的一份周期副本（按「它就是在播大卡」的 6×6 展开格位算）。
    /// 同一节目在不同列/纵向循环块里会出现多次，位置必须用展开后的格位，
    /// 否则和真正渲染出来的大卡位置对不上，会出现定位偏/闪错瓦片。
    ///
    /// 返回的 rect 可能在视口外：首次选在播卡和定位按钮会按可见/距离挑选。
    fn poster_playing_copies(
        &self,
        avail: f32,
        vh: f32,
        pool: &[crate::data::Show],
        cur_slug: &str,
    ) -> Vec<PosterCardHit> {
        let mut out = Vec::new();
        if pool.is_empty() {
            return out;
        }
        let (cw, rh, bh, wh) = poster_metrics(avail);
        let wall_x = self.ui.poster_wall_x();
        let wall_y = self.ui.poster_wall_y();
        let shift = self.ui.poster_wall_shift();
        // 渲染口径：列 k 的左侧在 wall_x + (k-1)*avail、变体 (k-1+shift) mod 4。
        // k=-1..=2 恰好覆盖 4 个变体，且每列都是该变体离视口最近的一份横向副本。
        for k in -1..=2i32 {
            let variant = (k - 1 + shift).rem_euclid(4) as usize;
            let col_left = wall_x + (k - 1) as f32 * avail;
            for b in 0..4usize {
                let tpl = &TEMPLATES[b % TEMPLATES.len()];
                for slot in 0..12usize {
                    let n = b * 12 + slot;
                    let idx = (n + variant * 13) % pool.len();
                    if pool[idx].slug != cur_slug {
                        continue;
                    }
                    let (gx, gy, gw, gh) = expanded_block(tpl, slot)
                        .map(|a| a[slot])
                        .unwrap_or(tpl[slot]);
                    let key = variant * 10000 + n;
                    let x = col_left + gx as f32 * (cw + GAP);
                    let w = gw as f32 * cw + (gw as f32 - 1.) * GAP;
                    let h = gh as f32 * rh + (gh as f32 - 1.) * GAP;
                    // 纵向周期副本：y = b*bh - wall_y + gy*(rh+GAP) + m*wh，取离视口中心最近的一份。
                    let base_y = b as f32 * bh - wall_y + gy as f32 * (rh + GAP);
                    let y = poster_nearest_copy_y(base_y, h, wh, vh);
                    out.push((key, (x, y, w, h)));
                }
            }
        }
        out
    }

    fn poster_pick_playing_key(
        &self,
        avail: f32,
        vh: f32,
        pool: &[crate::data::Show],
    ) -> Option<usize> {
        let ep = self.current_episode()?;
        if self.library.live() || pool.is_empty() {
            return None;
        }
        let cur_slug = ep.slug.as_str();
        // 同一节目的另一份副本被点开 peek / 正在收起时，由这张被居中的副本接管在播态：
        // 真壳只标一张在播卡；如果继续标旧的（可能半露在屏边）那张，居中封面就会缺歌词、
        // 缺 accent 边，还会和旧在播大卡同时 6×6 展开。
        for mk in [
            self.ui.poster_peek(),
            self.ui.poster_peek_close().map(|(k, _)| k),
        ]
        .into_iter()
        .flatten()
        {
            if self.poster_key_is_current(mk, pool, cur_slug) {
                return Some(mk);
            }
        }
        // 已选定的在播瓦片只要仍指向当前节目就原地保留，不看它此刻是否在视口内：
        // 真壳 syncPlayingTiles 优先保留已有那张在播卡，滚动期间（wall-scrolling）也直接 return，
        // 不会换一份可见副本让在播大卡跟着视角跑；滚出视口后由「正在播放」按钮定位回来。
        let stored = self.ui.poster_playing_key();
        if let Some(k) = stored
            && self.poster_key_is_current(k, pool, cur_slug)
        {
            return Some(k);
        }
        // 首次/切节目/墙池变化：挑视口内可见、离中心最近的一份副本作为固定在播瓦片。
        let candidates = self.poster_playing_copies(avail, vh, pool, cur_slug);
        candidates
            .into_iter()
            .filter(|(_, r)| r.0 < avail && r.0 + r.2 > 0. && r.1 < vh && r.1 + r.3 > 0.)
            .min_by(|a, b| {
                let da = (a.1.0 + a.1.2 / 2. - avail / 2.).powi(2)
                    + (a.1.1 + a.1.3 / 2. - vh / 2.).powi(2);
                let db = (b.1.0 + b.1.2 / 2. - avail / 2.).powi(2)
                    + (b.1.1 + b.1.3 / 2. - vh / 2.).powi(2);
                da.total_cmp(&db)
            })
            .map(|(key, _)| key)
    }

    fn poster_wall_cards(&self, avail: f32) -> Vec<PosterCardHit> {
        let pool = self.poster_pool();
        if pool.is_empty() {
            return Vec::new();
        }
        let (cw, rh, bh, wh) = poster_metrics(avail);
        let wall_x = self.ui.poster_wall_x();
        let wall_y = self.ui.poster_wall_y();
        let shift = self.ui.poster_wall_shift();
        let now_playing = !self.library.live() && self.current_episode().is_some();
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();
        let vh = self.ui.page_h().max(200.);
        let playing_key = if now_playing && !cur_slug.is_empty() {
            self.ui
                .poster_playing_key()
                .filter(|k| self.poster_slug_of_key(*k).as_deref() == Some(cur_slug.as_str()))
                .or_else(|| self.poster_pick_playing_key(avail, vh, &pool))
        } else {
            None
        };
        let mut out = Vec::new();
        for k in 0..4i32 {
            let variant = (k - 1 + shift).rem_euclid(4) as usize;
            let col_left = wall_x + (k - 1) as f32 * avail;
            for b in 0..4usize {
                let tpl = &TEMPLATES[b % TEMPLATES.len()];
                let play_slot = playing_key.and_then(|pk| {
                    let pv = pk / 10000;
                    let pn = pk % 10000;
                    (pv == variant && pn / 12 == b).then_some(pn % 12)
                });
                let layout = play_slot.and_then(|p| expanded_block(tpl, p));
                let sy0 = (b as f32 * bh - wall_y).rem_euclid(wh);
                for sy in [sy0, sy0 - wh] {
                    if sy + bh <= -360. || sy >= vh + 360. {
                        continue;
                    }
                    for slot in 0..12usize {
                        let (gx, gy, gw, gh) = match &layout {
                            Some(arr) => arr[slot],
                            None => tpl[slot],
                        };
                        let x = col_left + gx as f32 * (cw + GAP);
                        let y = sy + gy as f32 * (rh + GAP);
                        let w = gw as f32 * cw + (gw as f32 - 1.) * GAP;
                        let h = gh as f32 * rh + (gh as f32 - 1.) * GAP;
                        if x + w <= -avail * 1.2 || x >= avail * 2.2 {
                            continue;
                        }
                        let key = variant * 10000 + b * 12 + slot;
                        out.push((key, (x, y, w, h)));
                    }
                }
            }
        }
        out
    }

    /// 求锚点瓦片在当前布局下的格位 `(variant, block, (gx, gy, gw, gh))`。
    /// 与渲染同口径：peek 优先，其次在播块展开，否则原始模板。
    fn poster_anchor_cell(&self, key: usize, pool: &[crate::data::Show]) -> Option<PosterAnchor> {
        if pool.is_empty() {
            return None;
        }
        let variant = key / 10000;
        let n = key % 10000;
        let b = n / 12;
        let slot = n % 12;
        let tpl = &TEMPLATES[b % TEMPLATES.len()];
        let peek = self.ui.poster_peek();
        let peek_slot = peek.and_then(|k| {
            let v = k / 10000;
            let n2 = k % 10000;
            (v == variant && n2 / 12 == b).then_some(n2 % 12)
        });
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();
        let now_playing = !self.library.live() && !cur_slug.is_empty();
        let play_slot = if now_playing {
            tpl.iter().enumerate().find_map(|(s, _)| {
                let idx = (b * 12 + s + variant * 13) % pool.len();
                (pool[idx].slug == cur_slug).then_some(s)
            })
        } else {
            None
        };
        let layout = peek_slot
            .and_then(|p| expanded_block(tpl, p))
            .or_else(|| play_slot.and_then(|p| expanded_block(tpl, p)));
        let cell = match &layout {
            Some(arr) => arr[slot],
            None => tpl[slot],
        };
        Some(PosterAnchor {
            variant,
            block: b,
            x: cell.0 as f32,
            y: cell.1 as f32,
            w: cell.2 as f32,
            h: cell.3 as f32,
        })
    }

    /// 窗口放大/缩小时保持当前居中的封面（peek / 光标 / 定位在播）仍在视口中央：
    /// 卡片列宽和块高都跟视口走，旧的 wall_x/wall_y 不重算就会漂走。
    fn poster_recenter_anchor(&mut self, avail: f32, vh: f32, pool: &[crate::data::Show]) {
        let Some(key) = self.ui.poster_center_key() else {
            return;
        };
        let Some(anchor) = self.poster_anchor_cell(key, pool) else {
            return;
        };
        let nx = poster_recentered_wall(
            avail,
            vh,
            &anchor,
            self.ui.poster_wall_x(),
            self.ui.poster_wall_shift(),
        );

        *self.ui.poster_wall_x_mut() = nx.0;
        *self.ui.poster_wall_shift_mut() = nx.1;
        *self.ui.poster_wall_y_mut() = nx.2;
        *self.ui.poster_wall_pending_y_mut() = 0.;
        *self.ui.poster_wall_mom_x_mut() = 0.;
        *self.ui.poster_wall_mom_y_mut() = 0.;
        *self.ui.poster_cam_mut() = None;
        if self.ui.poster_peek_start().is_none() && self.ui.poster_peek_close().is_none() {
            *self.ui.poster_wall_anim_mut() = false;
            *self.ui.poster_wall_last_mut() = None;
        }
    }

    /// 相机滑行把 `rect` 摆到视口中心（纵向沿用真壳中心略上 20px 的落点）。
    fn poster_center_rect(
        &mut self,
        key: usize,
        rect: PosterRect,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) {
        let avail_now = self.ui.page_w().max(100.);
        self.poster_clear_hover();
        *self.ui.poster_center_key_mut() = Some(key);
        let vh = window.viewport_size().height.as_f32().max(200.);
        let dx = avail_now / 2. - (rect.0 + rect.2 / 2.);
        let dy = (rect.1 + rect.3 / 2.) - vh / 2. + 20.;
        let now = std::time::Instant::now();
        *self.ui.poster_cam_mut() = Some((
            now,
            self.ui.poster_wall_x(),
            self.ui.poster_wall_y(),
            dx,
            dy,
            self.ui.poster_wall_shift(),
        ));
        *self.ui.poster_wall_pending_y_mut() = 0.;
        *self.ui.poster_wall_mom_x_mut() = 0.;
        *self.ui.poster_wall_mom_y_mut() = 0.;
        *self.ui.poster_wall_anim_mut() = true;
        *self.ui.poster_wall_last_mut() = Some(now);
        cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
        cx.notify();
    }

    /// 真壳 `.folia-locate`：把当前在播瓦片的最近副本滑到视口中央并闪一下。
    pub(crate) fn poster_locate_playing(
        &mut self,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) {
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();
        if cur_slug.is_empty() || self.library.live() {
            return;
        }
        // 真壳先走 collapseTiles 的缩回动画再定位：直接清空 peek 会让展开瓦片瞬间消失，
        // 且几何还是按 peek 展开布局算的。这里先触发收起，布局立即恢复、缩回动画保留，
        // 下面再按收起后的真实格位滑镜头并闪圈。
        if self.ui.poster_peek().is_some() {
            self.poster_peek_collapse(window, cx);
        }
        // 真壳 `.folia-locate`：定位固定那张在播瓦片（同节目副本里离视口最近的一份），
        // 即使它已经随着墙面滚出视口，也能把镜头滑回去并闪一下。
        let avail = self.ui.page_w().max(100.);
        let vh = window.viewport_size().height.as_f32().max(200.);
        let pool = self.poster_pool();
        let cx0 = avail / 2.;
        let cy0 = vh / 2.;
        // 直接按「候选自己成为在播大卡」的展开格位求位置；不要复用上一次渲染的
        // playing_key 布局，否则别的副本展开时会把目标算偏，相机与渲染对不上。
        let fixed = self
            .ui
            .poster_playing_key()
            .filter(|k| self.poster_key_is_current(*k, &pool, &cur_slug));
        let copies = self.poster_playing_copies(avail, vh, &pool, &cur_slug);
        let mut best: Option<(usize, PosterRect, f32, bool)> = None;
        for (key, rect) in copies {
            // 已有固定在播卡时只找它自己的副本；它失效/还没有时才退回任意副本。
            if let Some(fk) = fixed
                && key != fk
            {
                continue;
            }
            let ix = (rect.0 + rect.2).min(avail) - rect.0.max(0.);
            let iy = (rect.1 + rect.3).min(vh) - rect.1.max(0.);
            let area = (ix.max(0.) * iy.max(0.)) / (rect.2 * rect.3).max(1.);
            let dx = rect.0 + rect.2 / 2. - cx0;
            let dy = rect.1 + rect.3 / 2. - cy0;
            let d = dx * dx + dy * dy;
            let visible = area > 0.;
            let better = match best {
                None => true,
                Some((_, _, bd, bvis)) => {
                    if visible != bvis {
                        visible
                    } else {
                        d < bd
                    }
                }
            };
            if better {
                best = Some((key, rect, d, visible));
            }
        }
        if let Some((key, rect, _, _)) = best {
            *self.ui.poster_peek_mut() = None;
            *self.ui.poster_peek_from_mut() = None;
            *self.ui.poster_peek_start_mut() = None;
            *self.ui.poster_peek_close_mut() = None;
            // 让渲染侧锁定同一张副本为在播大卡：位置、边框、歌词和闪圈才不会落在两张不同瓦片上。
            *self.ui.poster_playing_key_mut() = Some(key);
            let seq = self.ui.poster_locate_seq() + 1;
            *self.ui.poster_locate_seq_mut() = seq;
            *self.ui.poster_locate_flash_mut() = Some((key, seq));
            self.poster_center_rect(key, rect, window, cx);
        }
    }

    /// 收起当前点选放大的瓦片：布局立刻恢复小格，同时记录 420ms 反向缩回动画，
    /// 对齐真壳 `collapseTiles()` / `flipTile()` 的收起飞行。
    ///
    /// 收起只在原地恢复布局，不移动镜头——真壳 `collapseTiles()` 里只有
    /// `resetWallCameraShift()`（清掉贴边滚动产生的临时偏移），不会把画面滚到在播瓦片；
    /// 「定位到正在播放」只属于 `.folia-locate` 按钮（见 `poster_locate_playing`）。
    /// 之前在这里把相机滑回在播卡，导致悬停底栏收起 peek 时墙面自己定位到在播瓦片。
    pub(crate) fn poster_peek_collapse(
        &mut self,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) {
        if let Some(key) = self.ui.poster_peek() {
            self.poster_clear_hover();
            let now = std::time::Instant::now();
            let had_cam = self.ui.poster_cam().is_some();
            *self.ui.poster_peek_mut() = None;
            *self.ui.poster_peek_from_mut() = None;
            *self.ui.poster_peek_start_mut() = None;
            *self.ui.poster_cam_mut() = None;
            // 在播 6×6 大卡原地收起：格位不变、镜头也没动，直接回到普通在播大卡，
            // 不跑 420ms 收起飞行，避免整墙进入 wall_busy 把 hover 按钮和一个在播徽标闪掉。
            if self.ui.poster_playing_key() == Some(key) && !had_cam {
                *self.ui.poster_wall_pending_y_mut() = 0.;
                *self.ui.poster_wall_mom_x_mut() = 0.;
                *self.ui.poster_wall_mom_y_mut() = 0.;
                cx.notify();
                return;
            }
            *self.ui.poster_peek_close_mut() = Some((key, now));
            *self.ui.poster_wall_pending_y_mut() = 0.;
            *self.ui.poster_wall_mom_x_mut() = 0.;
            *self.ui.poster_wall_mom_y_mut() = 0.;
            *self.ui.poster_wall_anim_mut() = true;
            *self.ui.poster_wall_last_mut() = Some(now);
            cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
            cx.notify();
        }
    }

    /// 清掉瓦片悬停态并代次 +1：滚轮/拖动让瓦片从静止指针下移走后，
    /// GPUI 不会补发 hover leave，旧卡会残留推近/右上快捷钮，直到下次鼠标移动。
    fn poster_clear_hover(&mut self) {
        if self.ui.poster_hover_tile().is_some() || !self.ui.poster_hover_out().is_empty() {
            *self.ui.poster_hover_tile_mut() = None;
            self.ui.poster_hover_out_mut().clear();
            *self.ui.poster_hover_gen_mut() += 1;
        }
    }

    /// 真壳 `moveWallCursor`：方向键按当前几何选最近邻格，并居中 + 高亮 `.is-cursor`。
    pub(crate) fn poster_cursor_move(
        &mut self,
        dir: &str,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) -> bool {
        // 真壳：方向键先把展开的 peek 收起，再移动光标
        if self.ui.poster_peek().is_some() {
            self.poster_peek_collapse(window, cx);
        }
        let avail = self.ui.page_w().max(100.);
        let vh = window.viewport_size().height.as_f32().max(200.);
        let cards = self.poster_wall_cards(avail);
        if cards.is_empty() {
            return false;
        }
        let cur = self.ui.poster_cursor();
        let cur_rect = cur.and_then(|k| {
            cards
                .iter()
                .filter(|(key, _)| *key == k)
                .map(|(_, r)| *r)
                .min_by(|a, b| {
                    let da =
                        (a.0 + a.2 / 2. - avail / 2.).powi(2) + (a.1 + a.3 / 2. - vh / 2.).powi(2);
                    let db =
                        (b.0 + b.2 / 2. - avail / 2.).powi(2) + (b.1 + b.3 / 2. - vh / 2.).powi(2);
                    da.total_cmp(&db)
                })
        });
        let (next_key, next_rect) = match (cur, cur_rect) {
            (Some(k), Some(r)) => {
                let sign = if dir == "right" || dir == "down" {
                    1.
                } else {
                    -1.
                };
                let horizontal = dir == "left" || dir == "right";
                let sizes: Vec<f32> = cards
                    .iter()
                    .map(|(_, r)| r.2.min(r.3))
                    .filter(|s| *s > 1.)
                    .collect();
                let cell = sizes.iter().cloned().fold(f32::INFINITY, f32::min) / 2.;
                let cell = if cell.is_finite() { cell } else { 48. };
                let mut best: Option<(usize, PosterRect, f32, f32)> = None;
                for (key, box_rect) in cards.iter().copied() {
                    if key == k || box_rect.2 < 1. || box_rect.3 < 1. {
                        continue;
                    }
                    let (along_a, along_sz, cross_a, cross_sz) = if horizontal {
                        (0, 2, 1, 3)
                    } else {
                        (1, 3, 0, 2)
                    };
                    let (a_pos, a_size) = match along_a {
                        0 => (box_rect.0, box_rect.2),
                        _ => (box_rect.1, box_rect.3),
                    };
                    let (c_pos, c_size) = match cross_a {
                        0 => (box_rect.0, box_rect.2),
                        _ => (box_rect.1, box_rect.3),
                    };
                    let cur_a = if horizontal { r.0 } else { r.1 };
                    let cur_a_sz = if horizontal { r.2 } else { r.3 };
                    let cur_c = if horizontal { r.1 } else { r.0 };
                    let cur_c_sz = if horizontal { r.3 } else { r.2 };
                    let _ = (along_sz, cross_sz);
                    let gap = if sign > 0. {
                        a_pos - (cur_a + cur_a_sz)
                    } else {
                        cur_a - (a_pos + a_size)
                    };
                    if gap < -0.5 {
                        continue;
                    }
                    let overlap = (cur_c + cur_c_sz).min(c_pos + c_size) - cur_c.max(c_pos);
                    let cross_gap = ((c_pos + c_size / 2.) - (cur_c + cur_c_sz / 2.)).abs();
                    let cost =
                        gap + if overlap > 0. {
                            0.
                        } else {
                            -overlap * 2. + cell
                        } + cross_gap * 1.6;
                    let better = match best {
                        None => true,
                        Some((_, _, bc, bcr)) => {
                            cost < bc - 0.01 || ((cost - bc).abs() <= 0.01 && cross_gap < bcr)
                        }
                    };
                    if better {
                        best = Some((key, box_rect, cost, cross_gap));
                    }
                }
                match best {
                    Some((k2, r2, _, _)) => (k2, r2),
                    None => return false,
                }
            }
            _ => {
                // 首次按键：选离视口中心最近的一张（真壳 nearestWallCard）
                let mut best: Option<(usize, PosterRect, f32)> = None;
                for (key, r) in cards.iter().copied() {
                    let dx = r.0 + r.2 / 2. - avail / 2.;
                    let dy = r.1 + r.3 / 2. - vh / 2.;
                    let d = dx * dx + dy * dy;
                    let better = match best {
                        None => true,
                        Some((_, _, bd)) => d < bd,
                    };
                    if better {
                        best = Some((key, r, d));
                    }
                }
                match best {
                    Some((k2, r2, _)) => (k2, r2),
                    None => return false,
                }
            }
        };
        *self.ui.poster_cursor_mut() = Some(next_key);
        self.poster_center_rect(next_key, next_rect, window, cx);
        true
    }

    pub(crate) fn poster_cursor_enter(&mut self, cx: &mut gpui::Context<Self>) -> bool {
        let Some(key) = self.ui.poster_cursor() else {
            return false;
        };
        let Some(slug) = self.poster_slug_of_key(key) else {
            return false;
        };
        *self.ui.poster_cursor_mut() = None;
        self.open_show(&slug, cx);
        true
    }

    /// 当前句 + 前后句的歌词条；无稿/尚未到首句返回空。
    fn poster_lyric_ctx(&self) -> Option<(usize, f64)> {
        if self.library.live() {
            return None;
        }
        let cues = self.cues_ref();
        if cues.is_empty() {
            return None;
        }
        let t = self.library.elapsed() as f64;
        let i = cues.iter().rposition(|c| c.t <= t + 0.001)?;
        Some((i, t))
    }

    /// 真壳 `.tile-live-lyric` / `.cs-lyric`：上一句 / 当前句（逐词高亮） / 下一句。
    /// `cover=true` 用于封面全屏舞台（居中大字、当前词实心 accent 底），
    /// 否则用于首页在播卡（贴标题上方、当前词 accent 30% 底）。
    pub(crate) fn poster_lyric_box(
        &self,
        p: &Palette,
        fs: f32,
        cover: bool,
    ) -> Option<gpui::AnyElement> {
        // 实时识别开启时（真壳 `body.live-on`）：封面墙在播卡改用本次识别的字幕，
        // 最新一行高亮，上一行做上下文；不再显示原文字稿的静态歌词。
        if self.rt.live_on() {
            let lines = self.rt.live_lines();
            if lines.is_empty() {
                // 实时识别刚开启、尚无字幕：给安静的状态提示；出错时直接显错误文案，
                // 不再让封面墙“看起来什么也没发生”。
                let err = self.rt.live_err();
                let msg = if err {
                    self.rt.live_text().to_string()
                } else {
                    "实时识别中…".to_string()
                };
                if msg.trim().is_empty() {
                    return None;
                }
                let status = div()
                    .w_full()
                    .when(cover, |d| d.text_center())
                    .text_size(px(fs * 0.72))
                    .line_height(px(fs * 0.96))
                    .font_family(p.font())
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(if err {
                        p.accent_ink
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffffa6()
                    })
                    .child(msg);
                return Some(status.into_any_element());
            }
            let mut box_el = div()
                .flex()
                .flex_col()
                .w_full()
                .gap(px(fs * 0.55))
                .font_family(p.font())
                .font_weight(FontWeight::BOLD)
                .text_size(px(fs))
                .line_height(px(fs * 1.3));
            if cover {
                box_el = box_el.items_center().text_center();
            }
            // 墙面在播卡只留最新一行（美学评审 AES-08：展开卡同一时刻只允许一层文字）；
            // 封面全屏舞台仍保留上一行做上下文。
            let start = lines.len().saturating_sub(if cover { 2 } else { 1 });
            let mut any = false;
            for (k, line) in lines[start..].iter().enumerate() {
                let text = line.text.trim();
                if text.is_empty() {
                    continue;
                }
                any = true;
                let is_last = start + k + 1 == lines.len();
                let row = if is_last {
                    // 实时识别没有词级时间戳，整句直接作为一个文本块自然换行：
                    // 中文没有空格，如果按空白拆成子节点会把整句变成不可断行的 flex item。
                    div()
                        .w_full()
                        .when(cover, |d| d.text_center())
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .line_height(px(fs * 1.34))
                        .text_color(if cover {
                            crate::theme::tokens::fixed_rgba_fffffff2()
                        } else {
                            crate::theme::tokens::fixed_rgba_ffffffeb()
                        })
                        .child(text.to_string())
                } else {
                    div()
                        .w_full()
                        .font_weight(FontWeight::SEMIBOLD)
                        .when(!cover, |d| d.line_clamp(2))
                        .when(cover, |d| d.text_center())
                        .text_color(if cover {
                            crate::theme::tokens::fixed_rgba_ffffff9e()
                        } else {
                            crate::theme::tokens::fixed_rgba_ffffff8c()
                        })
                        .child(text.to_string())
                };
                box_el = box_el.child(row);
            }
            return any.then(|| box_el.into_any_element());
        }
        let (i, t) = self.poster_lyric_ctx()?;
        let cues = self.cues_ref();
        let mut box_el = div()
            .flex()
            .flex_col()
            .w_full()
            .gap(px(fs * 0.55))
            .font_family(p.font())
            .font_weight(FontWeight::BOLD)
            .text_size(px(fs))
            .line_height(px(fs * 1.3));
        if cover {
            box_el = box_el.items_center().text_center();
        }
        let mut any = false;
        // 墙面在播卡只渲染当前句（美学评审 AES-08）；封面全屏舞台保留上一句 / 下一句做上下文。
        let rels: &[i32] = if cover { &[-1, 0, 1] } else { &[0] };
        for &rel in rels {
            let idx = i as i32 + rel;
            if idx < 0 {
                continue;
            }
            let Some(cue) = cues.get(idx as usize) else {
                continue;
            };
            let text = cue.en.trim();
            if text.is_empty() {
                continue;
            }
            any = true;
            let line = if rel == 0 {
                let synth: Vec<crate::transcript::Word> = if cue.words.is_empty() {
                    text.split(' ')
                        .map(|w| crate::transcript::Word {
                            text: w.to_string(),
                            s: 0.,
                            e: 0.,
                        })
                        .collect()
                } else {
                    Vec::new()
                };
                let words: &[crate::transcript::Word] = if cue.words.is_empty() {
                    &synth
                } else {
                    &cue.words
                };
                let timed = cue.words.iter().any(|w| w.e > 0.);
                let cur_word = if timed {
                    words.iter().rposition(|w| w.s <= t)
                } else {
                    None
                };
                let mut line = div()
                    .flex()
                    .flex_wrap()
                    .items_center()
                    .when(cover, |d| d.justify_center())
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .line_height(px(fs * 1.34))
                    .text_color(if cover {
                        crate::theme::tokens::fixed_rgba_fffffff2()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffffeb()
                    });
                for (wi, w) in words.iter().enumerate() {
                    let on = Some(wi) == cur_word;
                    let past = cur_word.is_some_and(|k| wi < k);
                    let mut wd = div()
                        .mr(px(fs * 0.26))
                        .rounded(px(if cover { 4. } else { 3. }))
                        .text_color(if on {
                            if cover {
                                crate::theme::tokens::fixed_rgb_0a0a0a()
                            } else {
                                crate::theme::tokens::fixed_rgb_ffffff()
                            }
                        } else if past || !timed {
                            if cover {
                                crate::theme::tokens::fixed_rgb_ffffff()
                            } else {
                                crate::theme::tokens::fixed_rgba_fffffff5()
                            }
                        } else {
                            crate::theme::tokens::fixed_rgba_ffffff80()
                        });
                    if on {
                        wd = wd.px(px(if cover { 3. } else { 2. })).bg(if cover {
                            p.accent
                        } else {
                            p.accent.opacity(0.30)
                        });
                    }
                    line = line.child(wd.child(w.text.clone()));
                }
                // 词级高亮带可能带 px 内边距，行内用负边距抵消首尾偏差，不追求像素级。
                line
            } else {
                div()
                    .w_full()
                    .font_weight(FontWeight::SEMIBOLD)
                    .when(!cover, |d| d.line_clamp(2))
                    .when(cover, |d| d.text_center())
                    .text_color(if cover {
                        crate::theme::tokens::fixed_rgba_ffffff9e()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff8c()
                    })
                    .child(text.to_string())
            };
            box_el = box_el.child(line);
        }
        any.then(|| box_el.into_any_element())
    }

    /// 海报墙动画帧：消费滚轮积压（指数步进）+ 拖拽抬手惯性，横向无限换列、纵向无限换行；
    /// 点选封面放大时优先跑 420ms 相机滑行，把放大卡居中。
    fn poster_wall_step(&mut self, window: &mut gpui::Window, cx: &mut gpui::Context<Self>) {
        use std::time::Instant;
        let now = Instant::now();
        let dt = self
            .ui
            .poster_wall_last()
            .map(|t| now.duration_since(t).as_secs_f32().clamp(0.001, 0.05))
            .unwrap_or(0.016);
        *self.ui.poster_wall_last_mut() = Some(now);

        let vw_ui = self.ui.page_w();
        let avail = if vw_ui > 100. {
            vw_ui
        } else {
            crate::layout::REF_W
        };
        let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;

        // 点选放大/收起的弹簧飞行：按真实布局逐帧改几何，命中区跟着卡片走；
        // 时长按位移积分（260..560ms）与真壳 WALL_FLIGHT_MS 一致。
        let open_pan = self
            .ui
            .poster_cam()
            .map(|(_, _, _, dx, dy, _)| (dx * dx + dy * dy).sqrt())
            .unwrap_or(0.);
        let open_ms = self
            .ui
            .poster_peek()
            .map(|k| poster_flight_ms(k, false, col_w, col_w, open_pan))
            .unwrap_or(420.);
        let close_ms = self
            .ui
            .poster_peek_close()
            .map(|(k, _)| poster_flight_ms(k, true, col_w, col_w, open_pan))
            .unwrap_or(420.);
        let mut peek_animating = false;
        if let Some(t0) = self.ui.poster_peek_start() {
            if now.duration_since(t0).as_secs_f32() * 1000. >= open_ms {
                *self.ui.poster_peek_start_mut() = None;
            } else {
                peek_animating = true;
            }
        }
        if let Some((_, t0)) = self.ui.poster_peek_close() {
            if now.duration_since(t0).as_secs_f32() * 1000. >= close_ms {
                *self.ui.poster_peek_close_mut() = None;
            } else {
                peek_animating = true;
            }
        }

        let wrap_h = 4. * ROWS as f32 * (col_w + GAP);

        if let Some((start, fx, fy, dx, dy, sh0)) = self.ui.poster_cam() {
            // 点选换卡时相机滑行会与旧卡 420ms 收起飞行同时进行：以较长的收起飞行时长为准，
            // 否则相机会在旧卡还在缩回时提前收尾并把动画标志清掉，后续帧就冻住/跳变。
            let ms = if self.ui.poster_peek_close().is_some() {
                close_ms
            } else {
                open_ms
            };
            let t = (now.duration_since(start).as_secs_f32() * 1000. / ms).clamp(0., 1.);
            let e = spring_reflow_ms(t, ms);
            let mut nx = fx + dx * e;
            let mut sh = sh0;
            while nx >= avail {
                nx -= avail;
                sh -= 1;
            }
            while nx < 0. {
                nx += avail;
                sh += 1;
            }
            let ny = (fy + dy * e).rem_euclid(wrap_h);
            *self.ui.poster_wall_x_mut() = nx;
            *self.ui.poster_wall_shift_mut() = sh.rem_euclid(4);
            *self.ui.poster_wall_y_mut() = ny;
            *self.ui.poster_wall_pending_y_mut() = 0.;
            *self.ui.poster_wall_mom_x_mut() = 0.;
            *self.ui.poster_wall_mom_y_mut() = 0.;
            if t >= 1. {
                *self.ui.poster_cam_mut() = None;
            }
            if t < 1. || peek_animating {
                *self.ui.poster_wall_anim_mut() = true;
                cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
            } else {
                let was_anim = self.ui.poster_wall_anim();
                *self.ui.poster_wall_anim_mut() = false;
                *self.ui.poster_wall_last_mut() = None;
                if was_anim {
                    // 相机滑行结束，停稳后指针下若仍压着瓦片，hover 动画需要重新入场。
                    *self.ui.poster_hover_gen_mut() += 1;
                }
            }
            cx.notify();
            return;
        }

        let pending = self.ui.poster_wall_pending_y();
        let step =
            (pending * (1. - (-dt / WHEEL_TAU).exp())).clamp(-WHEEL_MAX_STEP, WHEEL_MAX_STEP);
        let remain = if (pending - step).abs() < 0.5 {
            0.
        } else {
            pending - step
        };
        *self.ui.poster_wall_pending_y_mut() = remain;

        // 抬手惯性按真壳 rAF 模型：每帧位移后乘 0.94，衰减后合速度 <40px/s 即停。
        let ((dx_m, dy_m), (mut mx, mut my)) =
            inertia_step(self.ui.poster_wall_mom_x(), self.ui.poster_wall_mom_y(), dt);
        let mut nx = self.ui.poster_wall_x() + dx_m;
        let mut sh = self.ui.poster_wall_shift();
        while nx >= avail {
            nx -= avail;
            sh -= 1;
        }
        while nx < 0. {
            nx += avail;
            sh += 1;
        }
        // 渲染口径：瓦片 y = 基准 - wall_y（wall_y 越大内容越往上）。
        // - 滚轮向下（Windows wheel delta 为负）→ `pending` 取反为正 → wall_y 增大 → 内容上移（正常向下浏览）；
        // - 指针向下拖（dy 为正）→ wall_y 减小 → 内容跟手下移；抬手惯性 mom_y 同向继续减 wall_y。
        let ny = wall_y_next(self.ui.poster_wall_y(), step, dy_m, wrap_h);
        if mx.abs() < 0.01 {
            mx = 0.;
        }
        if my.abs() < 0.01 {
            my = 0.;
        }
        *self.ui.poster_wall_x_mut() = nx;
        *self.ui.poster_wall_shift_mut() = sh.rem_euclid(4);
        *self.ui.poster_wall_y_mut() = ny;
        *self.ui.poster_wall_mom_x_mut() = mx;
        *self.ui.poster_wall_mom_y_mut() = my;

        let more = remain.abs() > 0.5 || mx.abs() > 0.01 || my.abs() > 0.01 || peek_animating;
        if more {
            *self.ui.poster_wall_anim_mut() = true;
            cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
        } else {
            let was_anim = self.ui.poster_wall_anim();
            *self.ui.poster_wall_anim_mut() = false;
            *self.ui.poster_wall_last_mut() = None;
            if was_anim {
                // 墙面停稳后 hover 动画重新入场：换新代次，避免复用滚动前已经完成态的动画 id。
                *self.ui.poster_hover_gen_mut() += 1;
            }
        }
        cx.notify();
    }

    pub(in crate::pages) fn home_poster(
        &mut self,
        p: &Palette,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let vw = self.ui.page_w();
        let avail = if vw > 100. { vw } else { crate::layout::REF_W };
        let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
        let row_h = col_w;

        // 节目池：默认与真壳一致按目录顺序；订阅集合优先但保持目录顺序。
        let pool = self.poster_pool();
        let vh_now = self.ui.page_h().max(200.);
        if pool.is_empty() {
            // 目录和自定义节目都为空：给一个可恢复的空态（说明 + 去发现页/播客库入口），
            // 不再把一行裸文字丢在页面左上角。
            let btn = |id: &'static str, label: &'static str, primary: bool| {
                let bg = if primary {
                    p.accent
                } else {
                    crate::theme::tokens::fixed_rgba_ffffff12()
                };
                let fg = if primary {
                    crate::theme::tokens::fixed_rgb_140b0a()
                } else {
                    p.ink
                };
                div()
                    .id(id)
                    .px(px(18.))
                    .py(px(9.))
                    .rounded_full()
                    .bg(bg)
                    .border_1()
                    .border_color(if primary {
                        crate::theme::tokens::clear()
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff26()
                    })
                    .cursor_pointer()
                    .text_size(px(12.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(fg)
                    .hover(|d| d.opacity(0.86))
                    .child(label)
            };
            return div()
                .size_full()
                .min_h(px(vh_now))
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(14.))
                .bg(p.bg)
                .child(
                    div()
                        .size(px(58.))
                        .rounded_full()
                        .bg(crate::theme::tokens::fixed_rgba_ffffff0d())
                        .border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_ffffff1c())
                        .flex()
                        .flex_col()
                        .items_center()
                        .justify_center()
                        .gap(px(4.))
                        .child(
                            div()
                                .flex()
                                .gap(px(4.))
                                .child(div().size(px(13.)).rounded(px(3.)).bg(p.accent))
                                .child(div().size(px(13.)).rounded(px(3.)).bg(p.accent).opacity(0.45)),
                        )
                        .child(
                            div()
                                .flex()
                                .gap(px(4.))
                                .child(div().size(px(13.)).rounded(px(3.)).bg(p.accent).opacity(0.45))
                                .child(div().size(px(13.)).rounded(px(3.)).bg(p.accent)),
                        ),
                )
                .child(
                    div()
                        .text_size(px(18.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.ink)
                        .child("海报墙上还没有节目"),
                )
                .child(
                    div()
                        .max_w(px(360.))
                        .text_center()
                        .text_size(px(12.))
                        .line_height(px(19.))
                        .text_color(crate::theme::tokens::fixed_rgba_f7f4ee8c())
                        .child("节目目录为空，或节目还没有可用的 RSS 订阅源。去发现页挑一档，或在播客库里添加 RSS 后再回来。"),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .child(btn("poster-empty-discover", "去发现页", true).on_click(
                            cx.listener(|this, _, _, cx| this.go(Page::Discover, cx)),
                        ))
                        .child(btn("poster-empty-library", "去播客库", false).on_click(
                            cx.listener(|this, _, _, cx| this.go(Page::Library, cx)),
                        )),
                );
        }
        // 窗口缩放（最大化/还原/拖拽边框）后，按新视口宽高把原本居中的封面重新摆回中心
        let prev_w = self.ui.poster_layout_w();
        let prev_h = self.ui.poster_layout_h();
        if prev_w > 0. && ((avail - prev_w).abs() > 0.5 || (vh_now - prev_h).abs() > 0.5) {
            self.poster_recenter_anchor(avail, vh_now, &pool);
        }
        *self.ui.poster_layout_w_mut() = avail;
        *self.ui.poster_layout_h_mut() = vh_now;

        let blocks = 4usize;
        let block_h = ROWS as f32 * (row_h + GAP);
        let wrap_h = blocks as f32 * block_h;
        let total_h = blocks as f32 * ROWS as f32 * (row_h + GAP) + vh_now + 128.;
        let wall_x = self.ui.poster_wall_x();
        let wall_y = self.ui.poster_wall_y();
        let shift = self.ui.poster_wall_shift();
        let hover = self.ui.poster_hover_tile();
        let hover_gen = self.ui.poster_hover_gen();
        let peek_seq = self.ui.poster_peek_seq();
        let peek = self.ui.poster_peek();
        let peek_from = self.ui.poster_peek_from();
        let peek_start = self.ui.poster_peek_start();
        let peek_close = self.ui.poster_peek_close();
        let now_render = std::time::Instant::now();
        // 入场只在建墙/换主题时播一次（真壳 revealFoliaWall）：记录签名与起始时刻，
        // 之后滚动新挂载的瓦片不再重复从中心错峰弹入。
        let cur_sig = (self.ui.page_gen(), self.prefs.pack());
        let entering_home = self.ui.poster_enter_sig() != Some(cur_sig);
        if entering_home {
            *self.ui.poster_enter_sig_mut() = Some(cur_sig);
            *self.ui.poster_enter_at_mut() = Some(now_render);
        }
        let enter_start = self.ui.poster_enter_at().unwrap_or(now_render);
        let enter_ms_elapsed = now_render.duration_since(enter_start).as_secs_f32() * 1000.;
        let enter_active = enter_ms_elapsed < 800.;
        // 刚移出 hover 的瓦片各自保留 560ms 缩回/斜光淡出（真壳每张卡独立 transition）
        let hover_out = self.ui.poster_hover_out().to_vec();
        let hover_out_seq = |key: usize| -> Option<u64> {
            hover_out
                .iter()
                .rev()
                .find(|(k, t0, _)| *k == key && now_render.duration_since(*t0).as_secs_f32() < 0.70)
                .map(|(_, _, seq)| *seq)
        };
        let open_pan = self
            .ui
            .poster_cam()
            .map(|(_, _, _, dx, dy, _)| (dx * dx + dy * dy).sqrt())
            .unwrap_or(0.);
        let peek_ms = peek
            .map(|k| poster_flight_ms(k, false, col_w, row_h, open_pan))
            .unwrap_or(420.);
        let close_ms = peek_close
            .map(|(k, _)| poster_flight_ms(k, true, col_w, row_h, open_pan))
            .unwrap_or(420.);
        let peek_t = if peek_start.is_some() {
            spring_reflow_ms(
                now_render
                    .duration_since(peek_start.unwrap_or(now_render))
                    .as_secs_f32()
                    * 1000.
                    / peek_ms,
                peek_ms,
            )
        } else {
            1.
        };
        let peek_close_t = if peek_close.is_some() {
            spring_reflow_ms(
                now_render
                    .duration_since(peek_close.map(|(_, t0)| t0).unwrap_or(now_render))
                    .as_secs_f32()
                    * 1000.
                    / close_ms,
                close_ms,
            )
        } else {
            1.
        };
        let cur_slug_now = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();
        let now_playing = !self.library.live() && self.current_episode().is_some();
        // 真壳 syncPlayingTiles：只标一张在播瓦片（同节目的其他副本保持普通卡，不再重复显示歌词/放大）。
        let playing_key = if now_playing {
            self.poster_pick_playing_key(avail, vh_now, &pool)
        } else {
            None
        };
        *self.ui.poster_playing_key_mut() = playing_key;
        // 回首页/首次进墙：真壳会把偏离视口中心的在播大卡滑回中央（centerTileAnywhere）。
        // 只在进入首页这一次判定，用户之后主动滚走不会把它拽回来（定位只交给右下胶囊）。
        if entering_home
            && let Some(pk) = playing_key
            && self.ui.poster_peek().is_none()
            && let Some((_, rect)) = self
                .poster_playing_copies(avail, vh_now, &pool, &cur_slug_now)
                .into_iter()
                .find(|(k, _)| *k == pk)
            && poster_home_needs_center(rect, avail, vh_now)
        {
            self.poster_center_rect(pk, rect, window, cx);
        }
        // Folia `.is-lights-out`：点选放大时其余瓦片压暗，让焦点落在展开卡上；
        // 开合各 260ms 平滑过渡，放大飞行结束后保持全量压暗。
        let dim_ease = |t: f32| 1. - (1. - t).powi(3);
        let peek_dim = if peek.is_some() {
            if peek_close.is_some() {
                POSTER_DIM
            } else {
                let t = peek_start
                    .map(|t0| now_render.duration_since(t0).as_secs_f32() * 1000. / POSTER_DIM_MS)
                    .unwrap_or(1.)
                    .clamp(0., 1.);
                POSTER_DIM * dim_ease(t)
            }
        } else if let Some((_, t0)) = peek_close {
            let t =
                (now_render.duration_since(t0).as_secs_f32() * 1000. / POSTER_DIM_MS).clamp(0., 1.);
            POSTER_DIM * (1. - dim_ease(t))
        } else {
            0.
        };
        // 决策 2026-12-18（海报墙美学评审 AES-06）：在播大卡与点选展开共享同一套层级——
        // 在播瓦片放大时其余瓦片同样压暗，不再出现「放大卡在、整墙全亮」。
        // 在播压暗只取决于「墙池里有没有正在播的节目」，与当前视口里能否看到它的副本无关：
        // 节目数不是 12 的约数时，纵向滚动会经过「这一屏的块都没有该节目」的区段，
        // 此时 playing_key 为 None；若跟着它把 dim 归零，滚动中整墙会一段暗一段亮。
        // 无在播时压暗仍由 peek 的展开/收起曲线决定（280ms 渐入渐出）。
        let playing_on_wall =
            now_playing && !cur_slug_now.is_empty() && pool.iter().any(|s| s.slug == cur_slug_now);
        let dim_amount = poster_dim_target(playing_on_wall, peek_dim);
        let closing_key = peek_close.map(|(k, _)| k);
        let cursor = self.ui.poster_cursor();
        // 真壳定位闪圈等相机落定（scrollend / 620ms 兜底）才触发，不在滑行途中就开始衰减。
        let locate_flash = if self.ui.poster_cam().is_none() {
            self.ui.poster_locate_flash()
        } else {
            None
        };
        let dim_active = dim_amount > 0.004;
        // 入场延迟基准：可见卡中离视口中心最近的距离（first），其他卡按差值×360ms 错峰。
        let mut first_dist = f32::INFINITY;
        if enter_active {
            for k in 0..2i32 {
                let col_left = wall_x + (k - 1) as f32 * avail;
                if col_left >= avail || col_left + avail <= 0. {
                    continue;
                }
                for b in 0..blocks {
                    let tpl = &TEMPLATES[b % TEMPLATES.len()];
                    let sy0 = (b as f32 * block_h - wall_y).rem_euclid(wrap_h);
                    for sy in [sy0, sy0 - wrap_h] {
                        if sy + block_h <= -24. || sy >= vh_now + 24. {
                            continue;
                        }
                        for &(gx, gy, gw, gh) in tpl.iter() {
                            let x = col_left + gx as f32 * (col_w + GAP);
                            let y = sy + gy as f32 * (row_h + GAP);
                            let w = gw as f32 * col_w + (gw as f32 - 1.) * GAP;
                            let h = gh as f32 * row_h + (gh as f32 - 1.) * GAP;
                            if x + w <= 0. || x >= avail || y + h <= 0. || y >= vh_now {
                                continue;
                            }
                            let nx = (x + w * 0.5) / avail - 0.5;
                            let ny = (y + h * 0.5) / vh_now - 0.5;
                            first_dist = first_dist.min((nx * nx + ny * ny).sqrt());
                        }
                    }
                }
            }
        }
        let first_dist = if first_dist.is_finite() {
            first_dist
        } else {
            0.
        };

        // 三列无限平面：4 列平铺（左右各多一列），偏移到边界时换相位，视觉无缝
        let mut plane = div()
            .id("poster-wall-plane")
            .relative()
            .w_full()
            .h(px(total_h))
            .overflow_hidden()
            .bg(p.bg)
            .cursor_grab()
            .on_scroll(cx.listener(|this, ev: &ScrollEvent, window, cx| {
                // 墙面自己消费滚轮（不滚外层页面）：
                // 鼠标滚轮走 80ms 指数平滑；触控板自带连续增量与系统惯性，直接跟手不再二次平滑。
                *this.ui.poster_center_key_mut() = None;
                let now = std::time::Instant::now();
                let same_gesture = this
                    .ui
                    .poster_wheel_last()
                    .map(|t| now.duration_since(t).as_secs_f32() * 1000. <= WHEEL_GESTURE_GAP_MS)
                    .unwrap_or(false);
                let prev_trackpad = if same_gesture {
                    this.ui.poster_wheel_trackpad()
                } else {
                    false
                };
                let (dx, dy, lines) = match ev.delta {
                    ScrollDelta::Pixels(p) => (f32::from(p.x), f32::from(p.y), false),
                    ScrollDelta::Lines(p) => (p.x, p.y * 16., true),
                };
                let trackpad = wheel_source_is_trackpad(
                    dx,
                    dy,
                    lines,
                    ev.source == gpui::ScrollSource::Touch,
                    same_gesture,
                    prev_trackpad,
                );
                *this.ui.poster_wheel_last_mut() = Some(now);
                *this.ui.poster_wheel_trackpad_mut() = trackpad;
                if dy.abs() < 0.01 && dx.abs() < 0.01 {
                    return;
                }
                cx.stop_propagation();
                *this.ui.poster_cam_mut() = None;
                this.poster_clear_hover();
                // GPUI Windows 的 wheel delta：滚轮向上为正、向下为负；这里要的是
                // 「向下滚 = wall_y 增大（内容上移）」，所以取反。
                let wall_step = wheel_pending_delta(if dy.abs() >= 0.01 { dy } else { dx });
                if trackpad {
                    let vw = this.ui.page_w().max(100.);
                    let col_w = (vw - (COLS as f32 - 1.) * GAP) / COLS as f32;
                    let wrap_h = 4. * ROWS as f32 * (col_w + GAP);
                    *this.ui.poster_wall_y_mut() =
                        wall_y_next(this.ui.poster_wall_y(), wall_step, 0., wrap_h);
                    *this.ui.poster_wall_pending_y_mut() = 0.;
                    // 触控板直接跟手不走 poster_wall_step：同样要暂停 hover 推近，
                    // 并在最后一次滚动 140ms 后用新代次重播 hover 入场。
                    *this.ui.poster_wheel_settle_gen_mut() += 1;
                    let settle_gen = this.ui.poster_wheel_settle_gen();
                    cx.spawn(async move |this, cx| {
                        cx.background_executor()
                            .timer(std::time::Duration::from_millis(140))
                            .await;
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.poster_wheel_settle_gen() == settle_gen {
                                *this.ui.poster_hover_gen_mut() += 1;
                                cx.notify();
                            }
                        });
                    })
                    .detach();
                    cx.notify();
                    return;
                }
                let mut pending = this.ui.poster_wall_pending_y() + wall_step;
                pending = pending.clamp(-WHEEL_MAX_PENDING, WHEEL_MAX_PENDING);
                *this.ui.poster_wall_pending_y_mut() = pending;
                *this.ui.poster_wall_mom_x_mut() = 0.;
                *this.ui.poster_wall_mom_y_mut() = 0.;
                if !this.ui.poster_wall_anim() {
                    *this.ui.poster_wall_anim_mut() = true;
                    *this.ui.poster_wall_last_mut() = Some(std::time::Instant::now());
                    cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
                }
                cx.notify();
            }))
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                    *this.ui.poster_wall_drag_mut() = Some(f32::from(ev.position.x));
                    *this.ui.poster_wall_drag_y_mut() = Some(f32::from(ev.position.y));
                    *this.ui.poster_wall_drag_t_mut() = Some(std::time::Instant::now());
                    *this.ui.poster_wall_moved_mut() = false;
                    *this.ui.poster_center_key_mut() = None;
                    *this.ui.poster_click_guard_mut() = false;
                    *this.ui.poster_wall_mom_x_mut() = 0.;
                    *this.ui.poster_wall_mom_y_mut() = 0.;
                    // 真壳 pointerdown 会先停掉滚轮平滑（wallWheelStop），否则拖拽时残余滚轮动量还在推墙。
                    *this.ui.poster_wall_pending_y_mut() = 0.;
                    *this.ui.poster_cam_mut() = None;
                    cx.notify();
                }),
            )
            .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, _, cx| {
                let (Some(last), Some(last_y)) =
                    (this.ui.poster_wall_drag(), this.ui.poster_wall_drag_y())
                else {
                    return;
                };
                let x = f32::from(ev.position.x);
                let y = f32::from(ev.position.y);
                let dx = x - last;
                let dy = y - last_y;
                if dx.abs() < 0.01 && dy.abs() < 0.01 {
                    return;
                }
                // Folia `useWallPointerPan`：从按下点算起超过 7px 才接管相机，
                // 之前只是点选时的手抖，不能把墙面拖动、也不清点击保护。
                if !this.ui.poster_wall_moved() {
                    if dx.hypot(dy) <= DRAG_THRESHOLD {
                        return;
                    }
                    *this.ui.poster_wall_moved_mut() = true;
                    this.poster_clear_hover();
                }
                // 真壳在越过 7px 的那次 pointermove 上也立刻采样速度（从按下点算段），
                // 否则快速甩动只跨过一次阈值事件时抬手速度还是 0，甩不起来。
                let now = std::time::Instant::now();
                if let Some(last_t) = this.ui.poster_wall_drag_t() {
                    let dt = now.duration_since(last_t).as_secs_f32();
                    if let Some((vx, vy)) = drag_velocity_sample(dx, dy, dt) {
                        *this.ui.poster_wall_mom_x_mut() = vx;
                        *this.ui.poster_wall_mom_y_mut() = vy;
                    }
                }
                *this.ui.poster_wall_drag_t_mut() = Some(now);
                let vw = this.ui.page_w().max(100.);
                let col_w = (vw - (COLS as f32 - 1.) * GAP) / COLS as f32;
                let wrap_h = 4. * ROWS as f32 * (col_w + GAP);
                let mut nx = this.ui.poster_wall_x() + dx;
                let mut sh = this.ui.poster_wall_shift();
                while nx >= vw {
                    nx -= vw;
                    sh -= 1;
                }
                while nx < 0. {
                    nx += vw;
                    sh += 1;
                }
                *this.ui.poster_wall_x_mut() = nx;
                *this.ui.poster_wall_shift_mut() = sh.rem_euclid(4);
                *this.ui.poster_wall_y_mut() = wall_y_drag(this.ui.poster_wall_y(), dy, wrap_h);
                *this.ui.poster_wall_drag_mut() = Some(x);
                *this.ui.poster_wall_drag_y_mut() = Some(y);
                cx.notify();
            }))
            .on_mouse_up(
                gpui::MouseButton::Left,
                cx.listener(|this, _, window, cx| {
                    let now = std::time::Instant::now();
                    let dragged = this.ui.poster_wall_drag().is_some();
                    let moved = this.ui.poster_wall_moved();
                    let age = this
                        .ui
                        .poster_wall_drag_t()
                        .map(|t| now.duration_since(t).as_secs_f32())
                        .unwrap_or(1.);
                    *this.ui.poster_wall_drag_mut() = None;
                    *this.ui.poster_wall_drag_y_mut() = None;
                    *this.ui.poster_wall_drag_t_mut() = None;
                    if !dragged {
                        return;
                    }
                    if !moved {
                        *this.ui.poster_wall_mom_x_mut() = 0.;
                        *this.ui.poster_wall_mom_y_mut() = 0.;
                    } else {
                        let (mx, my) = release_momentum(
                            this.ui.poster_wall_mom_x(),
                            this.ui.poster_wall_mom_y(),
                            age,
                        );
                        *this.ui.poster_wall_mom_x_mut() = mx;
                        *this.ui.poster_wall_mom_y_mut() = my;
                    }
                    if (this.ui.poster_wall_mom_x().abs() > 0.01
                        || this.ui.poster_wall_mom_y().abs() > 0.01)
                        && !this.ui.poster_wall_anim()
                    {
                        *this.ui.poster_wall_anim_mut() = true;
                        *this.ui.poster_wall_last_mut() = Some(now);
                        cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
                    }
                    cx.notify();
                }),
            );
        // 墙面环境微光（近似真壳两团径向渐变）
        plane = plane.child(
            div()
                .absolute()
                .top(px(0.))
                .left(px(0.))
                .w(px(avail))
                .h(px(env_h()))
                .bg(linear_gradient(
                    115.,
                    linear_color_stop(crate::theme::tokens::fixed_rgba_fd5c4726(), 0.),
                    linear_color_stop(crate::theme::tokens::clear(), 0.55),
                )),
        );

        // 点空白处收起点选放大 / 清除键盘光标（真壳 bindTilePeek 的 outside click）
        plane = plane.child(
            div()
                .id("poster-wall-bg")
                .absolute()
                .top(px(0.))
                .left(px(0.))
                .size_full()
                .on_click(cx.listener(|this, _, window, cx| {
                    if this.ui.poster_click_guard() {
                        *this.ui.poster_click_guard_mut() = false;
                        return;
                    }
                    if this.ui.poster_wall_moved() {
                        return;
                    }
                    let had_peek = this.ui.poster_peek().is_some();
                    let had_cursor = this.ui.poster_cursor().is_some();
                    if had_peek {
                        this.poster_peek_collapse(window, cx);
                    }
                    *this.ui.poster_cursor_mut() = None;
                    this.ui.poster_hover_tile_mut().take();
                    if had_cursor {
                        cx.notify();
                    }
                })),
        );

        // 横向无限平面：任一时刻最多两列在视口内（wall_x∈[0,avail) 时 k=0 为左侧接缝、k=1 为右列；
        // 原来固定画 4 列，k=2/3 永远完全在视口外，拖拽每帧白建一半卡片树，这里只画可见列。
        for k in 0..2i32 {
            let variant = (k - 1 + shift).rem_euclid(4) as usize;
            let col_left = wall_x + (k - 1) as f32 * avail;
            if col_left >= avail || col_left + avail <= 0. {
                continue;
            }
            let mut col = div()
                .absolute()
                .top(px(0.))
                .left(px(col_left))
                .w(px(avail))
                .h(px(total_h));
            // GPUI 0.3 无 z-index，用 DOM 顺序模拟真壳层级：普通卡 → 飞行主卡/peek（z8）。
            let mut col_cards: Vec<gpui::AnyElement> = Vec::new();
            let mut col_top: Vec<gpui::AnyElement> = Vec::new();
            for b in 0..blocks {
                let tpl = &TEMPLATES[b % TEMPLATES.len()];
                // 纵向无限：整面墙高度取模，先筛出落在视口附近的块（最多一屏两块），
                // 完全在屏外的块连布局/在播扫描都不做。
                let sy0 = (b as f32 * block_h - wall_y).rem_euclid(wrap_h);
                let mut visible_sy = [0f32; 2];
                let mut visible_n = 0usize;
                for sy in [sy0, sy0 - wrap_h] {
                    if sy + block_h > -24. && sy < vh_now + 24. {
                        visible_sy[visible_n] = sy;
                        visible_n += 1;
                    }
                }
                if visible_n == 0 {
                    continue;
                }
                // 在播瓦片所在块：该卡放大到 6×6，其余 11 张按真壳 reflowBlockRects 重排。
                // peek 打开时全局只保留 peek 这一张大卡：别的列里的在播副本退成普通小格，
                // 避免跨列「两处 6×6 同时展开」造成的叠压观感和重绘掉帧。
                let play_slot_any = playing_key.and_then(|pk| {
                    let pv = pk / 10000;
                    let pn = pk % 10000;
                    (pv == variant && pn / 12 == b).then_some(pn % 12)
                });
                let play_slot = if peek.is_some() { None } else { play_slot_any };
                let layout = play_slot.and_then(|p| expanded_block(tpl, p));
                // peek 飞行起点：点开瞬间屏幕上的真实布局（在播大卡也处于展开态时，
                // 邻卡应从在播展开布局的格位出发，而不是退回基础模板格位，否则首帧整块跳变）。
                let prev_layout = play_slot_any.and_then(|p| expanded_block(tpl, p));
                // 点选的封面也走同一套 6×6 展开 + 其余 11 张重排（真壳 `.is-peek`）
                let peek_slot = peek.and_then(|k| {
                    let v = k / 10000;
                    let n = k % 10000;
                    (v == variant && n / 12 == b).then_some(n % 12)
                });
                // 收起中的卡所在块：邻卡从展开态格位滑回普通格位
                let close_slot = closing_key.and_then(|k| {
                    let v = k / 10000;
                    let n = k % 10000;
                    (v == variant && n / 12 == b).then_some(n % 12)
                });
                let close_layout = close_slot.and_then(|p| expanded_block(tpl, p));
                let layout = peek_slot.and_then(|p| expanded_block(tpl, p)).or(layout);
                for &sy in visible_sy.iter().take(visible_n) {
                    for slot in 0..12usize {
                        let n = b * 12 + slot;
                        let key = variant * 10000 + n;
                        let is_peek_tile = peek == Some(key);
                        let (gx, gy, gw, gh) = match &layout {
                            Some(arr) => arr[slot],
                            None => tpl[slot],
                        };
                        let idx = (n + variant * 13) % pool.len();
                        let show = &pool[idx];
                        let slug = show.slug.clone();
                        let name = show.name.clone();
                        let meta = poster_meta(show);
                        let num = format!("{:02}", n + 1);
                        let x = gx as f32 * (col_w + GAP);
                        let y = sy + gy as f32 * (row_h + GAP);
                        let w = gw as f32 * col_w + (gw as f32 - 1.) * GAP;
                        let h = gh as f32 * row_h + (gh as f32 - 1.) * GAP;
                        let big = gw >= 4;
                        let small = gw <= 2;
                        let is_playing_tile = playing_key == Some(key);
                        let is_live_tile = is_playing_tile && self.library.playing();
                        // 同一块里 peek 优先于在播展开（真壳 applyBlockLayout）：在播卡退成小格时
                        // 保留边框/徽标，但不再按 6×6 字号、歌词和全屏钮渲染，避免溢出。
                        let play_big = is_playing_tile
                            && (play_slot == Some(slot)
                                || (is_peek_tile && play_slot_any == Some(slot)));
                        let expanded = is_peek_tile || play_big;
                        // 真壳最终覆盖：在播 6×6 仍是 clamp(22px, 2.2vw, 36px) 两行；
                        // 点选展开的非在播 peek 才是 clamp(30px, 3vw, 52px) 三行。
                        let title_size = if play_big {
                            (vw * 0.022).clamp(22., 36.)
                        } else if expanded {
                            (vw * 0.03).clamp(30., 52.)
                        } else if big {
                            (vw * 0.027).clamp(24., 40.)
                        } else if small {
                            (vw * 0.0175).clamp(18., 23.)
                        } else {
                            (vw * 0.0235).clamp(22., 36.)
                        };
                        let px_pad = if expanded {
                            26.
                        } else if small {
                            10.
                        } else {
                            14.
                        };
                        let num_pad = if expanded {
                            (26., 26., 6.)
                        } else if small {
                            (16., 10., 4.)
                        } else {
                            (20., 14., 5.)
                        };
                        let title_pad = if expanded {
                            8.
                        } else if small {
                            9.
                        } else {
                            12.
                        };
                        let meta_pad = if play_big {
                            44.
                        } else if is_peek_tile {
                            64.
                        } else if small {
                            8.
                        } else {
                            10.
                        };
                        let hovered = hover == Some(key);
                        // 真壳 `:not(.wall-scrolling)`：滚轮/惯性/拖拽/相机滑行时暂停 hover 推近（560ms 缩回），
                        // 墙停稳后若指针仍压在卡上再推近，避免整墙移动时像在「拖着放大卡」。
                        let wall_busy = self.ui.poster_wall_anim()
                            || self.ui.poster_wall_drag().is_some()
                            || self.ui.poster_wall_pending_y().abs() > 0.5
                            || self.ui.poster_wall_mom_x().abs() > 0.01
                            || self.ui.poster_wall_mom_y().abs() > 0.01
                            || (self.ui.poster_wheel_trackpad()
                                && self.ui.poster_wheel_last().is_some_and(|t| {
                                    now_render.duration_since(t).as_secs_f32() < 0.14
                                }));
                        // 原在播 6×6 大卡（或同几何的格位）点选进入 peek / 收起时，起止格位完全重合：
                        // 没有真正的飞行，不能按「飞行中藏内容」处理，否则每次点击都会闪掉文字和操作条。
                        let open_in_place = is_peek_tile
                            && peek_from.is_some_and(|(fx, fy, fw, fh)| {
                                fx == gx as f32
                                    && fy == gy as f32
                                    && fw == gw as f32
                                    && fh == gh as f32
                            });
                        let close_in_place = closing_key == Some(key)
                            && close_layout.as_ref().is_some_and(|arr| {
                                let (fx, fy, fw, fh) = arr[slot];
                                fx == gx && fy == gy && fw == gw && fh == gh
                            });
                        // 放大/收起飞行期（真壳 `.is-tile-flight`）：飞行中隐藏 hover 缩放、右上快捷钮与底部操作条，
                        // 避免窗口还在变大时控件提前钉在角上。落地后操作条再按弹簧 p>=0.86 进入。
                        let peek_in_flight =
                            (is_peek_tile && peek_start.is_some() && !open_in_place)
                                || (closing_key == Some(key) && !close_in_place);
                        // 焦点卡（点选展开或在播放大）不压暗；peek 打开时在播卡退成小格，按普通卡压暗。
                        let is_focus_tile = is_peek_tile || play_big;
                        let is_dimmed = dim_active && !is_focus_tile && closing_key != Some(key);
                        // 换位邻卡（真壳 `.is-tile-swap`）：展开/收起期间把邻卡从旧格位滑到新格位，
                        // 并等弹簧进度 p>=0.86 再显示文字/操作条（避免尺寸变化时文字先跳位）。
                        let open_swap =
                            peek_slot.is_some() && peek_start.is_some() && !is_peek_tile;
                        let close_swap = close_slot.is_some() && peek_close.is_some();
                        let swap_pair = if open_swap {
                            let from = prev_layout.as_ref().map(|a| a[slot]).unwrap_or(tpl[slot]);
                            layout.as_ref().map(|a| (from, a[slot]))
                        } else if close_swap {
                            close_layout.as_ref().map(|a| (a[slot], (gx, gy, gw, gh)))
                        } else {
                            None
                        };
                        let swap_moving = swap_pair.is_some_and(|(a, b)| a != b);
                        // 相机居中要按「放大后的 6×6 目标格」算；点击那一帧还没进入 peek，
                        // 此时布局里的 gx..gh 仍是原格位，不能直接拿来算。
                        let exp_rect = expanded_block(tpl, slot)
                            .map(|arr| arr[slot])
                            .unwrap_or((gx, gy, gw, gh));
                        let target_rect = (
                            exp_rect.0 as f32,
                            exp_rect.1 as f32,
                            exp_rect.2 as f32,
                            exp_rect.3 as f32,
                        );
                        // 卡片几何（逻辑像素）必须先生效：封面/遮罩的大小要跟着飞行中的外框一起插值，
                        // 否则旧在播大卡缩小时封面仍按「最终小格」尺寸绘制，外框其余部分会露出透明/黑块。
                        let cv = |gxf: f32, gyf: f32, gwf: f32, ghf: f32| -> (f32, f32, f32, f32) {
                            (
                                gxf * (col_w + GAP),
                                sy + gyf * (row_h + GAP),
                                (gwf * col_w + (gwf - 1.) * GAP).max(1.),
                                (ghf * row_h + (ghf - 1.) * GAP).max(1.),
                            )
                        };
                        let mut px_l = x;
                        let mut px_t = y;
                        let mut px_w = w;
                        let mut px_h = h;
                        if is_peek_tile && peek_from.is_some() {
                            let (fx, fy, fw, fh) =
                                peek_from.unwrap_or((gx as f32, gy as f32, gw as f32, gh as f32));
                            let t = peek_t;
                            (px_l, px_t, px_w, px_h) = cv(
                                fx + (gx as f32 - fx) * t,
                                fy + (gy as f32 - fy) * t,
                                fw + (gw as f32 - fw) * t,
                                fh + (gh as f32 - fh) * t,
                            );
                        } else if closing_key == Some(key) {
                            if let (Some(arr), t) = (close_layout.as_ref(), peek_close_t) {
                                let (fx, fy, fw, fh) = arr[slot];
                                let (fx, fy, fw, fh) = (fx as f32, fy as f32, fw as f32, fh as f32);
                                (px_l, px_t, px_w, px_h) = cv(
                                    fx + (gx as f32 - fx) * t,
                                    fy + (gy as f32 - fy) * t,
                                    fw + (gw as f32 - fw) * t,
                                    fh + (gh as f32 - fh) * t,
                                );
                            }
                        } else if swap_moving && let Some((a, _)) = swap_pair {
                            let t = if open_swap { peek_t } else { peek_close_t };
                            (px_l, px_t, px_w, px_h) = cv(
                                a.0 as f32 + (gx as f32 - a.0 as f32) * t,
                                a.1 as f32 + (gy as f32 - a.1 as f32) * t,
                                a.2 as f32 + (gw as f32 - a.2 as f32) * t,
                                a.3 as f32 + (gh as f32 - a.3 as f32) * t,
                            );
                        }
                        let flight_hold = (is_peek_tile
                            && peek_start.is_some()
                            && peek_t < 0.86
                            && !open_in_place)
                            || (swap_moving
                                && ((open_swap && peek_t < 0.86)
                                    || (close_swap && peek_close_t < 0.86)));
                        // 真壳最新样式：`#homeRecommended .pod-card { filter:none }`，hover 已无整卡提亮；
                        // 只有封面真实推近 1.055（560ms cubic-bezier(.2,.76,.22,1)）、标题/元信息上抬 4px（320ms）、
                        // 斜光从 -18% 扫到 0（460ms）。移出时同样平滑缩回（hover_out 记录 560ms 窗口）。
                        let hover_fx = hovered
                            && !wall_busy
                            && !peek_in_flight
                            && !expanded
                            && !is_playing_tile;
                        let hover_out_seq = hover_out_seq(key);
                        let hover_out_active = ((hover_out_seq.is_some() && !hovered)
                            || (hovered && wall_busy))
                            && !peek_in_flight
                            && !expanded
                            && !is_playing_tile;
                        let hover_motion_gen = if hover_fx {
                            hover_gen
                        } else if let Some(seq) = hover_out_seq {
                            seq
                        } else {
                            hover_gen
                        };
                        let item_visible = col_left + x < avail
                            && col_left + x + w > 0.
                            && y < vh_now
                            && y + h > 0.;
                        // 入场动画（真壳 revealFoliaWall）：只给建墙时可见的卡做错峰；滚动新挂载的卡不重播。
                        let card_cx = (col_left + x + w * 0.5) / avail.max(1.);
                        let card_cy = (y + h * 0.5) / vh_now.max(1.);
                        let card_dist = ((card_cx - 0.5).powi(2) + (card_cy - 0.5).powi(2)).sqrt();
                        let enter_delay_ms = ((card_dist - first_dist) * 360.).clamp(0., 175.);
                        let enter_this = enter_active && item_visible;
                        let art_c = self.rt.art().clone();
                        let initial_c = ui::initial_of(&name).to_string();
                        let slug_c = slug.clone();
                        let cover_zoom_ease = |t: f32| cubic_bezier(t, 0.2, 0.76, 0.22, 1.);
                        let base_scale = if is_playing_tile { 1.07 } else { 1. };
                        let cover_node: AnyElement = if enter_this {
                            let total = 560. + enter_delay_ms;
                            let delay = enter_delay_ms;
                            let art_e = art_c.clone();
                            let init_e = initial_c.clone();
                            let slug_e = slug_c.clone();
                            div()
                                .with_animation(
                                    gpui::ElementId::Name(
                                        format!(
                                            "poster-art-enter-{}-{:?}-{key}",
                                            self.ui.page_gen(),
                                            self.prefs.pack()
                                        )
                                        .into(),
                                    ),
                                    Animation::new(crate::motion::anim_dur(total.round() as u64))
                                        .with_easing(move |t| {
                                            let u = ((t * total - delay) / 560.).clamp(0., 1.);
                                            cover_zoom_ease(poster_enter_ease(u))
                                        }),
                                    move |el, e| {
                                        // 入场从 1.12 收到静态基线（在播瓦片收在 1.07）。
                                        let s = 1.12 + (base_scale - 1.12) * e;
                                        let (cw, ch) = (px_w, px_h);
                                        el.absolute()
                                            .left(px(-cw * (s - 1.) * 0.5))
                                            .top(px(-ch * (s - 1.) * 0.5))
                                            .w(px(cw * s))
                                            .h(px(ch * s))
                                            .child(ui::cover_box(
                                                &art_e,
                                                &init_e,
                                                cw * s,
                                                ch * s,
                                                &slug_e,
                                                0.,
                                            ))
                                    },
                                )
                                .into_any_element()
                        } else if hover_fx || hover_out_active {
                            let dir_in = hover_fx;
                            let art_e = art_c.clone();
                            let init_e = initial_c.clone();
                            let slug_e = slug_c.clone();
                            let anim_id = gpui::ElementId::Name(
                                format!(
                                    "poster-art-{}-{key}-{hover_motion_gen}",
                                    if dir_in { "in" } else { "out" }
                                )
                                .into(),
                            );
                            div()
                                .with_animation(
                                    anim_id,
                                    Animation::new(crate::motion::anim_dur(560))
                                        .with_easing(cover_zoom_ease),
                                    move |el, t| {
                                        let k = if dir_in { t } else { 1. - t };
                                        let s = 1. + 0.055 * k;
                                        let (cw, ch) = (px_w, px_h);
                                        el.absolute()
                                            .left(px(-cw * (s - 1.) * 0.5))
                                            .top(px(-ch * (s - 1.) * 0.5))
                                            .w(px(cw * s))
                                            .h(px(ch * s))
                                            .child(ui::cover_box(
                                                &art_e,
                                                &init_e,
                                                cw * s,
                                                ch * s,
                                                &slug_e,
                                                0.,
                                            ))
                                    },
                                )
                                .into_any_element()
                        } else if base_scale != 1. {
                            // 真壳 `.pod-card.is-playing-tile .pod-art img { transform: scale(1.07) }`。
                            let s = base_scale;
                            div()
                                .absolute()
                                .left(px(-px_w * (s - 1.) * 0.5))
                                .top(px(-px_h * (s - 1.) * 0.5))
                                .w(px(px_w * s))
                                .h(px(px_h * s))
                                .child(ui::cover_box(
                                    self.rt.art(),
                                    &initial_c,
                                    px_w * s,
                                    px_h * s,
                                    &slug_c,
                                    0.,
                                ))
                                .into_any_element()
                        } else {
                            div()
                                .absolute()
                                .left(px(0.))
                                .top(px(0.))
                                .w(px(px_w))
                                .h(px(px_h))
                                .child(ui::cover_box(
                                    self.rt.art(),
                                    &initial_c,
                                    px_w,
                                    px_h,
                                    &slug_c,
                                    0.,
                                ))
                                .into_any_element()
                        };
                        let is_cursor_tile = cursor == Some(key);
                        let is_flash_tile = locate_flash.map(|(k, _)| k) == Some(key);
                        let flash_seq = locate_flash.map(|(_, s)| s).unwrap_or(0);

                        // 真壳 `themes/folia-poster.css` 的三种卡片暗场：
                        // 1) 普通卡 `.pod-card::after`：0@34% → .18@55% → .52@78% → .74@100%；
                        // 2) peek 且非在播 `.is-peek:not(.is-playing-tile)::after`：透明@24% →
                        //    rgba(5,5,9,.28)@51% → .82@82% → .96@100%；
                        // 3) 在播卡 `.is-playing-tile::after`：竖向底深 + 横向左深两层叠合。
                        // GPUI 0.3 的 linear_gradient 只支持两个停点；这里不按停点切分段 div
                        // （相邻分段独立取整会在 55%/78% 留下亚像素亮缝，缩放时闪烁），
                        // 而是用整幅贯通的两层 alpha 叠合去逼近多停点曲线，边缘无缝。
                        let overlay = if is_peek_tile && !is_playing_tile {
                            div()
                                .absolute()
                                .top(px(0.))
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .child(poster_grad_layer(
                                    180.,
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_05050900(),
                                        0.24,
                                    ),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_050509c9(),
                                        1.,
                                    ),
                                ))
                                .child(poster_grad_layer(
                                    180.,
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_05050900(),
                                        0.51,
                                    ),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_050509cf(),
                                        1.,
                                    ),
                                ))
                        } else if is_playing_tile {
                            div()
                                .absolute()
                                .top(px(0.))
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                // 竖向（CSS 0deg → 自上而下）：30% 处透明 → 底部 .88
                                .child(poster_grad_layer(
                                    180.,
                                    linear_color_stop(crate::theme::tokens::clear(), 0.30),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_000000e0(),
                                        1.,
                                    ),
                                ))
                                // 横向（CSS 90deg → 自左向右）：左 .88 → 右 .08
                                .child(poster_grad_layer(
                                    90.,
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_000000e0(),
                                        0.,
                                    ),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_00000014(),
                                        1.,
                                    ),
                                ))
                        } else {
                            div()
                                .absolute()
                                .top(px(0.))
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                // 第一层：0@34% → .565@100%（匹配 55% 处的 .18）
                                .child(poster_grad_layer(
                                    180.,
                                    linear_color_stop(crate::theme::tokens::clear(), 0.34),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_00000090(),
                                        1.,
                                    ),
                                ))
                                // 第二层：0@55% → .404@100%（补齐 78% 的 .52 与底部 .74）
                                .child(poster_grad_layer(
                                    180.,
                                    linear_color_stop(crate::theme::tokens::clear(), 0.55),
                                    linear_color_stop(
                                        crate::theme::tokens::fixed_rgba_00000067(),
                                        1.,
                                    ),
                                ))
                        };

                        let content = div()
                            .absolute()
                            .left(px(0.))
                            .right(px(0.))
                            .bottom(px(0.))
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .pt(px(num_pad.0))
                                    .px(px(num_pad.1))
                                    .pb(px(num_pad.2))
                                    .flex()
                                    .flex_col()
                                    .items_start()
                                    .child(
                                        // AES-09：丝印红编号在亮封面上对比不足（约 3:1），
                                        // 加一块近乎不透明的黑底牌，亮封面下约 5.4:1。
                                        div()
                                            .px(px(3.))
                                            .py(px(1.))
                                            .bg(crate::theme::tokens::fixed_rgba_000000e0())
                                            .font_family("Consolas")
                                            .text_size(px(11.))
                                            .line_height(px(11.))
                                            .font_weight(FontWeight::EXTRA_BOLD)
                                            .text_color(p.accent)
                                            .child(ui::tracked(&num)),
                                    ),
                            )
                            .child(
                                div()
                                    .px(px(px_pad))
                                    .pt(px(title_pad))
                                    .pb(px(if play_big {
                                        meta_pad
                                    } else if small {
                                        2.
                                    } else {
                                        3.
                                    }))
                                    .text_size(px(title_size))
                                    .line_height(px(title_size * 1.04))
                                    .font_weight(FontWeight::EXTRA_BOLD)
                                    .text_color(if is_cursor_tile {
                                        crate::theme::tokens::fixed_rgb_ffffff()
                                    } else {
                                        p.ink
                                    })
                                    .line_clamp(if play_big {
                                        2
                                    } else if expanded || big {
                                        3
                                    } else {
                                        2
                                    })
                                    .child(name),
                            )
                            .when(!is_playing_tile, |d| {
                                d.child(
                                    div()
                                        .pt(px(2.))
                                        .pl(px(px_pad))
                                        .pr(px(px_pad))
                                        .pb(px(meta_pad))
                                        .text_size(px(if is_peek_tile {
                                            14.
                                        } else if small {
                                            10.5
                                        } else {
                                            11.5
                                        }))
                                        .line_height(px(if is_peek_tile {
                                            20.
                                        } else if small {
                                            15.75
                                        } else {
                                            17.25
                                        }))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(crate::theme::tokens::fixed_rgba_f7f4eeb8())
                                        .overflow_hidden()
                                        .whitespace_nowrap()
                                        .child(meta),
                                )
                            });
                        // 真壳最新：`.pod-card-main::before` / 标题 / 元信息统一由 --poster-lift 上抬 4px（320ms）。
                        // hover 进入时 0→4px；移出时 4px→0（hover_out 窗口内）；首次挂载保持静止，不再从 4px 滑入。
                        let content: gpui::AnyElement = if hover_fx {
                            content
                                .with_animation(
                                    gpui::ElementId::Name(
                                        format!("poster-lift-in-{key}-{hover_motion_gen}").into(),
                                    ),
                                    Animation::new(crate::motion::anim_dur(320))
                                        .with_easing(poster_ease),
                                    move |el, t| el.bottom(px(4. * t)),
                                )
                                .into_any_element()
                        } else if hover_out_active {
                            content
                                .with_animation(
                                    gpui::ElementId::Name(
                                        format!("poster-lift-out-{key}-{hover_motion_gen}").into(),
                                    ),
                                    Animation::new(crate::motion::anim_dur(320))
                                        .with_easing(poster_ease),
                                    move |el, t| el.bottom(px(4. * (1. - t))),
                                )
                                .into_any_element()
                        } else {
                            content.into_any_element()
                        };

                        // 点选飞行的起点必须是这张卡「此刻屏幕上的真实格位」：
                        // 普通块里它就是模板格，但在播块/已有重排里它可能已经被重排成别的小格，
                        // 用模板格当起点会让放大动画先闪回原格再飞。
                        let from_rect = (gx as f32, gy as f32, gw as f32, gh as f32);
                        let block_idx = b;
                        let variant_i = variant;
                        let mut card = div()
                            .id(format!("poster-tile-{variant}-{n}"))
                            .absolute()
                            .overflow_hidden()
                            .cursor_pointer()
                            .when(is_playing_tile, |d| d.border_2().border_color(p.accent))
                            .when(is_peek_tile && !is_playing_tile, |d| {
                                d.border_2()
                                    .border_color(crate::theme::tokens::fixed_rgba_f7f4ee38())
                            })
                            // Folia 的悬浮/聚焦投影（`--lattice-focus-lift` 与展开态 `--lattice-expanded-shadow`）：
                            // GPUI 0.3 不能直接给已有卡片做 transform，用外投影补出层级与“浮起”手感。
                            .when(expanded, |d| {
                                d.shadow(vec![gpui::BoxShadow {
                                    color: crate::theme::tokens::fixed_rgba_000000a6().into(),
                                    blur_radius: px(72.),
                                    spread_radius: px(0.),
                                    inset: false,
                                    offset: gpui::point(px(0.), px(26.)),
                                }])
                            })
                            .when(hover_fx, |d| {
                                d.shadow(vec![gpui::BoxShadow {
                                    color: crate::theme::tokens::fixed_rgba_00000073().into(),
                                    blur_radius: px(28.),
                                    spread_radius: px(0.),
                                    inset: false,
                                    offset: gpui::point(px(0.), px(10.)),
                                }])
                            })
                            .when(is_cursor_tile && !expanded && !hovered, |d| {
                                d.shadow(vec![gpui::BoxShadow {
                                    color: crate::theme::tokens::black_40().into(),
                                    blur_radius: px(24.),
                                    spread_radius: px(0.),
                                    inset: false,
                                    offset: gpui::point(px(0.), px(8.)),
                                }])
                            })
                            // 真壳 `.pod-card:active { scale: .985 }`：GPUI 0.3 无 transform，
                            // 按下时轻微压暗模拟缩放反馈（见 chrome_nav 同样近似）。
                            .active(|d| d.opacity(0.95))
                            .on_hover(cx.listener(move |this, on: &bool, _, cx| {
                                let cur = this.ui.poster_hover_tile();
                                let now = std::time::Instant::now();
                                if *on {
                                    if cur != Some(key) {
                                        *this.ui.poster_hover_tile_mut() = Some(key);
                                        // 不清上一张卡的退出记录：让它继续走完 560ms 缩回；
                                        // 同时把同 key 的旧记录替换掉并清掉过期项，避免队列无限增长。
                                        this.ui.poster_hover_out_mut().retain(|(k, t0, _)| {
                                            *k != key
                                                && now.duration_since(*t0).as_secs_f32() < 0.70
                                        });
                                        *this.ui.poster_hover_gen_mut() += 1;
                                        cx.notify();
                                    }
                                } else if cur == Some(key) {
                                    *this.ui.poster_hover_tile_mut() = None;
                                    // 记录移出时刻与独立动画序号：封面 560ms 真实缩回 / 斜光 180ms 淡出 / 文字 320ms 落回。
                                    // 其他瓦片随后移入只会推进全局 hover_gen，不会改写这里的序号而重启退出动画。
                                    let seq = {
                                        let g = this.ui.poster_hover_gen_mut();
                                        *g += 1;
                                        *g
                                    };
                                    this.ui.poster_hover_out_mut().retain(|(k, t0, _)| {
                                        *k != key && now.duration_since(*t0).as_secs_f32() < 0.70
                                    });
                                    this.ui.poster_hover_out_mut().push((key, now, seq));
                                    cx.notify();
                                }
                            }))
                            .on_click(cx.listener(move |this, _, window, cx| {
                                // 子按钮已处理 / 本次点击已归属本卡；不用 stop_propagation，
                                // 否则会把外层墙面的 on_mouse_up 一起拦掉导致拖拽状态残留。
                                if this.ui.poster_click_guard() {
                                    return;
                                }
                                *this.ui.poster_click_guard_mut() = true;
                                if this.ui.poster_wall_moved() {
                                    return;
                                }
                                // 真壳 bindTilePeek：点卡片先选中并放大到 6×6 居中，
                                // 再点一次收起；进入节目页/全屏/收起走放大卡底部按钮。
                                *this.ui.poster_cursor_mut() = Some(key);
                                if this.ui.poster_peek() == Some(key) {
                                    this.poster_peek_collapse(window, cx);
                                    return;
                                }
                                // 已有别的放大卡：先让它缩回（真壳 collapseTiles(card)）。
                                // 若当前没有 peek、但从「在播 6×6 大卡」点了同节目的另一份副本，
                                // 也要把旧在播大卡记成收起对象，让旧块邻卡走完整的反向重排，
                                // 而不是在 focus 接管的一帧里整个块瞬移回小格。
                                let now_open = std::time::Instant::now();
                                let cur_slug_now = this
                                    .current_episode()
                                    .map(|e| e.slug.clone())
                                    .unwrap_or_default();
                                let closing_prev = if let Some(k) = this.ui.poster_peek() {
                                    Some(k)
                                } else if let Some(pk) = this.ui.poster_playing_key()
                                    && pk != key
                                    && !cur_slug_now.is_empty()
                                    && this.poster_slug_of_key(pk).as_deref()
                                        == Some(cur_slug_now.as_str())
                                {
                                    Some(pk)
                                } else {
                                    None
                                };
                                *this.ui.poster_peek_close_mut() =
                                    closing_prev.map(|k| (k, now_open));
                                let avail_now = this.ui.page_w().max(100.);
                                let cw = (avail_now - (COLS as f32 - 1.) * GAP) / COLS as f32;
                                let rh = cw;
                                let bh = ROWS as f32 * (rh + GAP);
                                let wh = 4. * bh;
                                let (ax_t, ay_t, gw_t, gh_t) = target_rect;
                                let tx = ax_t * (cw + GAP);
                                let ty = ay_t * (rh + GAP);
                                let tw = gw_t * cw + (gw_t - 1.) * GAP;
                                let th = gh_t * rh + (gh_t - 1.) * GAP;
                                let vh = window.viewport_size().height.as_f32().max(200.);
                                let sh0 = this.ui.poster_wall_shift();
                                let k = (variant_i as i32 + 1 - sh0).rem_euclid(4);
                                let col_left = this.ui.poster_wall_x() + (k - 1) as f32 * avail_now;
                                let dx = avail_now / 2. - (col_left + tx + tw / 2.);
                                let wall_y_now = this.ui.poster_wall_y();
                                let bf = block_idx as f32 * bh;
                                let target_sy = vh / 2. - (ty + th / 2. + 20.);
                                let target_wy = (bf - target_sy).rem_euclid(wh);
                                let mut dy = target_wy - wall_y_now;
                                if dy > wh / 2. {
                                    dy -= wh;
                                } else if dy < -wh / 2. {
                                    dy += wh;
                                }
                                *this.ui.poster_peek_mut() = Some(key);
                                *this.ui.poster_peek_seq_mut() += 1;
                                // 居中/重排后静止指针下已经不是原来那张卡，悬停态必须清掉重算，
                                // 否则旧卡会残留 ✓ 快捷钮（真壳 :hover 会自动重新命中）。
                                this.poster_clear_hover();
                                *this.ui.poster_center_key_mut() = Some(key);
                                // 进入 peek 时收起底栏 dock：避免悬停展开的 dock 盖住
                                // 放大卡底部操作条（收起/全屏/进入节目页）。
                                *this.ui.poster_dock_open_mut() = false;
                                *this.ui.poster_dock_shown_mut() = false;
                                *this.ui.poster_dock_gen_mut() += 1;
                                *this.ui.poster_peek_from_mut() = Some(from_rect);
                                *this.ui.poster_peek_start_mut() = Some(now_open);
                                let now_i = now_open;
                                // 在播 6×6 大卡原地进入 peek：格位没变且镜头已经居中，
                                // 不必再跑一轮相机滑行——否则 wall_busy 会压掉 hover 按钮、
                                // 整张卡像闪了一下。
                                let in_place_cast = from_rect
                                    == (target_rect.0, target_rect.1, target_rect.2, target_rect.3)
                                    && dx.abs() < 0.5
                                    && dy.abs() < 0.5;
                                *this.ui.poster_wall_pending_y_mut() = 0.;
                                *this.ui.poster_wall_mom_x_mut() = 0.;
                                *this.ui.poster_wall_mom_y_mut() = 0.;
                                if !in_place_cast {
                                    *this.ui.poster_cam_mut() = Some((
                                        now_i,
                                        this.ui.poster_wall_x(),
                                        wall_y_now,
                                        dx,
                                        dy,
                                        sh0,
                                    ));
                                    *this.ui.poster_wall_anim_mut() = true;
                                    *this.ui.poster_wall_last_mut() = Some(now_i);
                                    cx.on_next_frame(window, |this, w, cx| {
                                        this.poster_wall_step(w, cx)
                                    });
                                }
                                cx.notify();
                            }))
                            .child(cover_node)
                            .child(overlay)
                            // 真壳最新 `.pod-art::after` 斜光：hover 从 -18% 扫到 0（460ms，透明度 180ms 淡入）；
                            // 移出时 180ms 淡出。
                            .when(hover_fx, |d| {
                                d.child(
                                    div()
                                        .absolute()
                                        .top(px(0.))
                                        .left(px(0.))
                                        .w(px(w * 1.16))
                                        .h(px(h))
                                        .bg(linear_gradient(
                                            116.,
                                            linear_color_stop(
                                                crate::theme::tokens::fixed_rgba_fff8e22e(),
                                                0.,
                                            ),
                                            linear_color_stop(
                                                crate::theme::tokens::fixed_rgba_fff8e200(),
                                                0.42,
                                            ),
                                        ))
                                        .with_animation(
                                            gpui::ElementId::Name(
                                                format!("poster-sweep-in-{key}-{hover_motion_gen}")
                                                    .into(),
                                            ),
                                            Animation::new(crate::motion::anim_dur(460))
                                                .with_easing(poster_ease),
                                            move |el, t| {
                                                let op =
                                                    ((t * 460. / 180.).clamp(0., 1.)).powf(0.7);
                                                el.left(px(-w * 0.18 * (1. - t))).opacity(op)
                                            },
                                        ),
                                )
                            })
                            .when(hover_out_active, |d| {
                                d.child(
                                    div()
                                        .absolute()
                                        .top(px(0.))
                                        .left(px(0.))
                                        .w(px(w * 1.16))
                                        .h(px(h))
                                        .bg(linear_gradient(
                                            116.,
                                            linear_color_stop(
                                                crate::theme::tokens::fixed_rgba_fff8e22e(),
                                                0.,
                                            ),
                                            linear_color_stop(
                                                crate::theme::tokens::fixed_rgba_fff8e200(),
                                                0.42,
                                            ),
                                        ))
                                        .with_animation(
                                            gpui::ElementId::Name(
                                                format!(
                                                    "poster-sweep-out-{key}-{hover_motion_gen}"
                                                )
                                                .into(),
                                            ),
                                            Animation::new(crate::motion::anim_dur(180))
                                                .with_easing(gpui::ease_out_quint()),
                                            move |el, t| el.opacity(1. - t),
                                        ),
                                )
                            })
                            // 真壳最新 `#homeRecommended .pod-card { filter:none }`：已移除整卡提亮蒙层。
                            // 真壳最新：暗幕是整面墙统一层 `.folia-wall-plane::after`（#07070c .48 / 280ms），
                            // 盖住非焦点卡的全部内容（含标题/元信息），这里放在 content / 歌词之后。
                            .when(!flight_hold, |d| d.child(content))
                            .when_some(
                                // 真壳在播卡始终带 `.tile-live-lyric`（即使被点选成 peek 也是 6×6 展开），
                                // 之前只按 play_big 判断，点选/居中的在播封面会把字幕整块丢掉。
                                (is_playing_tile && expanded && !flight_hold)
                                    .then(|| self.poster_lyric_box(p, 26., false))
                                    .flatten(),
                                |d, lyric| {
                                    d.child(
                                        div()
                                            .absolute()
                                            .left(px(24.))
                                            .right(px(24.))
                                            .bottom(px(164.))
                                            .child(lyric),
                                    )
                                },
                            )
                            .when(is_dimmed && dim_amount > 0.004, |d| {
                                d.child(
                                    div()
                                        .absolute()
                                        .top(px(0.))
                                        .left(px(0.))
                                        .right(px(0.))
                                        .bottom(px(0.))
                                        .bg(crate::theme::tokens::fixed_rgb_07070c())
                                        .opacity(dim_amount),
                                )
                            });
                        if is_flash_tile {
                            // 真壳 `.pod-card.locate-flash::before`：常驻 2px 描边 +
                            // `foliaLocateFlash` 900ms（0→40% 内描边 0→6px，40→100% 收回到 0）。
                            // 原版 outline 向盒内压成实心带，不是向外扩散的透明圈。
                            let flash_col = p.accent;
                            let flash_ease = |t: f32| cubic_bezier(t, 0.22, 0.61, 0.36, 1.);
                            card = card.child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .top(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .border(px(2.))
                                    .border_color(flash_col)
                                    .with_animation(
                                        ("poster-locate-flash", flash_seq),
                                        Animation::new(crate::motion::anim_dur(900)),
                                        move |el, t| {
                                            let w = if t <= 0.4 {
                                                let e = flash_ease((t / 0.4).clamp(0., 1.));
                                                2. + 4. * e
                                            } else {
                                                let e = flash_ease(((t - 0.4) / 0.6).clamp(0., 1.));
                                                6. - 4. * e
                                            };
                                            let op = if t > 0.97 {
                                                (1. - (t - 0.97) / 0.03).clamp(0., 1.)
                                            } else {
                                                1.
                                            };
                                            el.border(px(w)).opacity(op)
                                        },
                                    ),
                            );
                        }
                        if is_live_tile {
                            // 真壳 `.pod-card.is-playing-tile-live::before`：
                            // 2px accent 内描边 + `foliaBadgePulse 1.6s ease infinite`
                            // （0/100% opacity 1，50% opacity .62）。
                            // 不挂 `repeat_synced()`：循环动画会让 GPUI 每帧重建整棵首页；
                            // 按墙钟算相位，播放期间由 30fps 主 tick 顺带刷新。
                            let clock = std::time::SystemTime::now()
                                .duration_since(std::time::UNIX_EPOCH)
                                .map(|d| d.as_secs_f32())
                                .unwrap_or(0.);
                            let pulse = 1.
                                - 0.38
                                    * ((clock / 1.6).rem_euclid(1.) * std::f32::consts::PI).sin();
                            card = card.child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .top(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .border_2()
                                    .border_color(p.accent)
                                    .opacity(pulse),
                            );
                        }

                        if is_cursor_tile {
                            // 真壳 `.pod-card.is-cursor`：2px accent 内描边（outline-offset -3px）；
                            // 在播卡本身已有 accent 外框，改用 1px 亮内沿 + accent 内辉光，避免双层描边抖动。
                            if is_playing_tile {
                                card = card.child(
                                    div()
                                        .absolute()
                                        .left(px(0.))
                                        .top(px(0.))
                                        .right(px(0.))
                                        .bottom(px(0.))
                                        .border_1()
                                        .border_color(crate::theme::tokens::fixed_rgba_ffffff47())
                                        .shadow(vec![gpui::BoxShadow {
                                            color: p.accent.into(),
                                            blur_radius: px(18.),
                                            spread_radius: px(-6.),
                                            inset: true,
                                            offset: gpui::point(px(0.), px(0.)),
                                        }]),
                                );
                            } else {
                                card = card.child(
                                    div()
                                        .absolute()
                                        .left(px(3.))
                                        .top(px(3.))
                                        .right(px(3.))
                                        .bottom(px(3.))
                                        .border_2()
                                        .border_color(p.accent),
                                );
                            }
                        }
                        if hovered && !peek_in_flight && !wall_busy {
                            // 真壳 `.pod-actions` 只有一枚 36px 圆钮（右上 14,14）：
                            // 内置未订阅＝＋（点击订阅）、已订阅＝✓（点击进节目管理）、
                            // 站外节目＝↗（打开节目）。之前在悬停时铺了三枚按钮，和真壳不一致。
                            let subbed = self.library.subscribed().contains(&show.slug);
                            let builtin = self
                                .library
                                .catalog()
                                .shows
                                .iter()
                                .any(|s| s.slug == show.slug);
                            let slug_act = show.slug.clone();
                            let toggle_sub = builtin && !subbed;
                            let glyph = if builtin {
                                if subbed { "✓" } else { "＋" }
                            } else {
                                "↗"
                            };
                            let glyph_size = if glyph == "＋" { 16. } else { 14. };
                            let act_motion = self.rt.motion().clone();
                            let act_hover_key = format!("poster-act-hv-{variant}-{n}");
                            let act = div()
                                .id(format!("poster-act-{variant}-{n}"))
                                .absolute()
                                .top(px(14.))
                                .right(px(if play_big { 56. } else { 14. }))
                                .size(px(36.))
                                .rounded_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .bg(crate::theme::tokens::black_72())
                                .border_1()
                                .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                                .text_size(px(glyph_size))
                                .font_weight(FontWeight::BOLD)
                                .text_color(crate::theme::tokens::fixed_rgb_ffffff())
                                .cursor_pointer()
                                .active(|d| d.opacity(0.82))
                                // 真壳 `.btn:hover{background:accent}` 的 180ms 渐变
                                .child(act_motion.hover_wash(
                                    act_hover_key,
                                    gpui::Hsla::from(p.accent),
                                    px(999.),
                                ))
                                .child(glyph)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    *this.ui.poster_click_guard_mut() = true;
                                    if toggle_sub {
                                        if this.library.subscribed().contains(&slug_act) {
                                            this.library.subscribed_mut().remove(&slug_act);
                                            this.toast("已退订", cx);
                                        } else {
                                            this.library.subscribed_mut().insert(slug_act.clone());
                                            this.toast("已订阅", cx);
                                        }
                                        this.save();
                                        cx.notify();
                                    } else {
                                        this.open_show(&slug_act, cx);
                                    }
                                }));
                            // 真壳 `.pod-actions`：opacity 0→1 + translateY(-4px→0)，180ms
                            card = card.child(
                                act.with_animation(
                                    gpui::ElementId::Name(
                                        format!("poster-act-in-{variant}-{n}-{hover_motion_gen}")
                                            .into(),
                                    ),
                                    Animation::new(crate::motion::anim_dur(180))
                                        .with_easing(gpui::ease_out_quint()),
                                    |el, t| el.opacity(t).top(px(14. - 4. * (1. - t))),
                                ),
                            );
                        }
                        // peek 操作条（进入节目页 / 全屏 / 收起）占住底部约 52px：
                        // 在播大卡无论展开 peek 与否都用同一套底部留白（在播态固定上移 60px），
                        // 点击「正在播放」切换 peek 时标题、编号、徽标与角标不再上下跳动。
                        // peek 优先占块时在播卡会被重排成小格：此时只保留 accent 边框，
                        // 不再画第二枚「● 正在播放」徽标——它常在右下角与固定的定位胶囊粘成一条。
                        if is_playing_tile && play_big {
                            // 真壳 `.tile-full`：在播卡右上角常驻 34px 全屏按钮（打开封面舞台）
                            let slug_stage = show.slug.clone();
                            let full_id = format!("poster-tile-full-{variant}-{n}");
                            let full_motion = self.rt.motion().clone();
                            card = card.child(
                                div()
                                    .id(full_id.clone())
                                    .absolute()
                                    .top(px(14.))
                                    .right(px(14.))
                                    .size(px(34.))
                                    .rounded_full()
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .bg(crate::theme::tokens::fixed_rgba_08080acc())
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                                    .cursor_pointer()
                                    .active(|d| d.opacity(0.88))
                                    .child(full_motion.hover_wash(
                                        full_id,
                                        gpui::Hsla::from(p.accent),
                                        px(999.),
                                    ))
                                    .child(crate::icons::icon(
                                        "expand",
                                        15.,
                                        crate::theme::tokens::fixed_rgb_ffffff(),
                                    ))
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        *this.ui.poster_click_guard_mut() = true;
                                        this.poster_stage_open(slug_stage.clone(), cx);
                                    })),
                            );
                            // 真壳 `.pod-card.is-playing-tile .pod-card-main::after`
                            card = card.child(
                                div()
                                    .absolute()
                                    .bottom(px(if is_peek_tile { 60. } else { 16. }))
                                    .right(px(16.))
                                    .px(px(9.))
                                    .py(px(5.))
                                    .rounded_full()
                                    .bg(crate::theme::tokens::white_08())
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                                    .line_height(px(11.))
                                    .text_size(px(11.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(if is_live_tile {
                                        crate::theme::tokens::fixed_rgb_ffffff()
                                    } else {
                                        p.accent
                                    })
                                    .child("● 正在播放"),
                            );
                        }
                        let controls_ready =
                            peek_start.is_none() || peek_t >= 0.86 || open_in_place;
                        if is_peek_tile && controls_ready {
                            // 真壳 `.tile-peek`：左下角集数 kicker + 右侧三枚胶囊按钮
                            // （进入节目页 / 全屏 / 收起）。Folia `wallReflowMotion`：
                            // 展开后延迟 140ms，从下方 12px 处 240ms 淡入上浮。
                            let kicker = if show.episodes > 0 {
                                format!("{} 集", show.episodes)
                            } else {
                                "节目".to_string()
                            };
                            let slug_enter = show.slug.clone();
                            let slug_full = show.slug.clone();
                            let pk = key as u64;
                            let mk_btn = |id: String, label: &'static str, primary: bool| {
                                let m = self.rt.motion().clone();
                                let bg = if primary {
                                    p.accent
                                } else {
                                    crate::theme::tokens::fixed_rgba_08080ac7()
                                };
                                let bd = if primary {
                                    p.accent
                                } else {
                                    crate::theme::tokens::fixed_rgba_ffffff29()
                                };
                                let fg = if primary {
                                    crate::theme::tokens::fixed_rgb_0a0a0a()
                                } else {
                                    p.ink
                                };
                                let wash = if primary {
                                    crate::theme::tokens::fixed_rgb_ff7a64()
                                } else {
                                    crate::theme::tokens::fixed_rgba_ffffff24()
                                };
                                div()
                                    .id(id.clone())
                                    .relative()
                                    .overflow_hidden()
                                    .rounded_full()
                                    .border_1()
                                    .border_color(bd)
                                    .bg(bg)
                                    .px(px(14.))
                                    .py(px(9.))
                                    .text_size(px(12.))
                                    .line_height(px(12.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(fg)
                                    .cursor_pointer()
                                    .hover(|d| d.top(px(-1.)))
                                    // 真壳 `.tile-peek-btn:active { scale: .96 }`：用内缩 padding + 等量
                                    // 外边距抵消槽位，保持行布局不动，只让按钮本体的视觉尺寸收缩。
                                    .active(|d| {
                                        d.opacity(0.92)
                                            .top(px(0.))
                                            .px(px(12.8))
                                            .py(px(8.35))
                                            .mx(px(1.2))
                                            .my(px(0.65))
                                    })
                                    .child(m.hover_wash(id, gpui::Hsla::from(wash), px(999.)))
                                    .child(label)
                            };
                            let enter =
                                mk_btn(format!("poster-peek-enter-{pk}"), "进入节目页", true)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        *this.ui.poster_click_guard_mut() = true;
                                        *this.ui.poster_peek_mut() = None;
                                        *this.ui.poster_peek_from_mut() = None;
                                        *this.ui.poster_peek_start_mut() = None;
                                        *this.ui.poster_peek_close_mut() = None;
                                        *this.ui.poster_cam_mut() = None;
                                        this.open_show(&slug_enter, cx);
                                    }));
                            let full = mk_btn(format!("poster-peek-full-{pk}"), "全屏", false)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    *this.ui.poster_click_guard_mut() = true;
                                    this.poster_stage_open(slug_full.clone(), cx);
                                }));
                            let collapse =
                                mk_btn(format!("poster-peek-collapse-{pk}"), "收起", false)
                                    .on_click(cx.listener(|this, _, window, cx| {
                                        *this.ui.poster_click_guard_mut() = true;
                                        this.poster_peek_collapse(window, cx);
                                    }));
                            let bar = div()
                                .absolute()
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .px(px(22.))
                                .pb(px(20.))
                                .child(
                                    div()
                                        .flex_1()
                                        .text_size(px(11.))
                                        .line_height(px(11.))
                                        .font_weight(FontWeight::BOLD)
                                        .text_color(crate::theme::tokens::fixed_rgba_f7f4ee99())
                                        .child(ui::tracked(&kicker)),
                                )
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .gap(px(6.))
                                        .child(enter)
                                        .child(full)
                                        .child(collapse),
                                );
                            // 原地展开（在播 6×6 大卡点开 peek）：操作条直接出现在终态，
                            // 不播 305ms 延迟淡入，否则每次点击都像按钮闪了一下才回来。
                            let bar: gpui::AnyElement = if open_in_place {
                                bar.into_any_element()
                            } else {
                                bar.with_animation(
                                    gpui::ElementId::Name(
                                        format!("poster-peek-bar-{pk}-{peek_seq}").into(),
                                    ),
                                    // 真壳 `.tile-peek`：is-tile-ready 后 delay 65ms，opacity 180ms / 位移 260ms
                                    Animation::new(crate::motion::anim_dur(305))
                                        .with_easing(gpui::ease_out_quint()),
                                    |el, t| {
                                        let u = ((t * 305. - 65.) / 240.).clamp(0., 1.);
                                        el.opacity(u).bottom(px(-12. * (1. - u)))
                                    },
                                )
                                .into_any_element()
                            };
                            card = card.child(bar);
                        }
                        let card = card.left(px(px_l)).top(px(px_t)).w(px(px_w)).h(px(px_h));
                        // 真壳最新 `revealFoliaWall`：只对建墙时与视口相交的卡错峰入场
                        // （delay = min(175, round((dist - first) * 360))；410ms，opacity .18→1 + translateY 9→0）。
                        // 滚动后新挂载的瓦片 enter_active=false，直接停在终态。
                        let card: gpui::AnyElement = if enter_this {
                            let total = 410. + enter_delay_ms;
                            let delay = enter_delay_ms;
                            card.with_animation(
                                gpui::ElementId::Name(
                                    format!(
                                        "poster-enter-{}-{:?}-{key}",
                                        self.ui.page_gen(),
                                        self.prefs.pack()
                                    )
                                    .into(),
                                ),
                                Animation::new(crate::motion::anim_dur(total.round() as u64)),
                                move |el, t| {
                                    let u = ((t * total - delay) / 410.).clamp(0., 1.);
                                    let e = poster_enter_ease(u);
                                    el.opacity(0.18 + 0.82 * e).top(px(px_t + 9. * (1. - e)))
                                },
                            )
                            .into_any_element()
                        } else {
                            card.into_any_element()
                        };
                        // 邻卡旧封面快照已移除：位置/尺寸由上面的弹簧插值直接接管，避免双影叠层。
                        if is_peek_tile || closing_key == Some(key) {
                            col_top.push(card);
                        } else {
                            col_cards.push(card);
                        }
                    }
                }
            }
            for c in col_cards {
                col = col.child(c);
            }
            for t in col_top {
                col = col.child(t);
            }
            plane = plane.child(col);
        }
        // 底栏展开时不再铺满宽不透明暗底：之前用整条暗房底色盖住 dock 所在高度，
        // 展开后屏幕底部整条变黑、并把左右两张瓦片一起吞掉。现在只在悬浮 dock 自身
        // 投下局部阴影，墙面保持可见。
        div().relative().child(plane)
    }
}

/// 首页环境光高度：取主滚动窗一屏高（700 设计稿；视口由 GPUI 像素换算）
fn env_h() -> f32 {
    700.
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recenter_keeps_anchor_centered_across_viewport_sizes() {
        let anchor = PosterAnchor {
            variant: 2,
            block: 3,
            x: 2.,
            y: 1.,
            w: 6.,
            h: 6.,
        };
        for (avail, vh) in [(480., 320.), (1000., 700.), (1344., 860.)] {
            let (nx, sh, ny) = poster_recentered_wall(avail, vh, &anchor, 120., 1);
            assert!((0. ..avail).contains(&nx));
            let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
            let row_h = col_w;
            let block_h = ROWS as f32 * (row_h + GAP);
            let wrap_h = 4. * block_h;
            let tw = anchor.w * col_w + (anchor.w - 1.) * GAP;
            let th = anchor.h * row_h + (anchor.h - 1.) * GAP;
            let k = (anchor.variant as i32 + 1 - sh).rem_euclid(4);
            let col_left = nx + (k - 1) as f32 * avail;
            let cx = col_left + anchor.x * (col_w + GAP) + tw / 2.;
            let sy0 = (anchor.block as f32 * block_h - ny).rem_euclid(wrap_h);
            let target_y = (vh / 2. - 20.).max(0.);
            // 渲染只画 sy0 与 sy0 - wrap_h 两份循环副本，取离目标中心最近的那份
            let cy = [sy0, sy0 - wrap_h]
                .into_iter()
                .map(|sy| sy + anchor.y * (row_h + GAP) + th / 2.)
                .min_by(|a, b| {
                    (a - target_y)
                        .abs()
                        .partial_cmp(&(b - target_y).abs())
                        .unwrap()
                })
                .unwrap();
            assert!((cx - avail / 2.).abs() < 0.1, "avail={avail}: cx={cx}");
            assert!((cy - target_y).abs() < 0.1, "vh={vh}: cy={cy}");
        }
    }

    #[test]
    fn reflow_covers_grid_without_overlap() {
        for ax in 0..=6u8 {
            for ay in [0u8, 2u8] {
                let rs = reflow_block_rects(ax, ay).expect("reflow should exist");
                assert_eq!(rs.len(), 12);
                assert_eq!(rs[0], (ax, ay, 6, 6));
                let mut cells = [0u8; 12 * 8];
                for (i, (x, y, w, h)) in rs.iter().enumerate() {
                    assert!(*w >= 1 && *h >= 1, "ax={ax} ay={ay} idx={i} empty");
                    assert!(*x + *w <= 12 && *y + *h <= 8);
                    for yy in *y..*y + *h {
                        for xx in *x..*x + *w {
                            cells[(yy as usize) * 12 + xx as usize] += 1;
                        }
                    }
                }
                assert!(
                    cells.iter().all(|&c| c == 1),
                    "ax={ax} ay={ay}: grid must be tiled exactly once: {cells:?}"
                );
            }
        }
    }

    #[test]
    fn expanded_block_keeps_play_tile_and_others() {
        for tpl in &TEMPLATES {
            for play in 0..12 {
                let arr = expanded_block(tpl, play).expect("expanded layout");
                assert_eq!(arr.len(), 12);
                assert_eq!(arr[play].2, 6);
                assert_eq!(arr[play].3, 6);
            }
        }
    }

    #[test]
    fn wall_follows_scroll_and_drag_direction() {
        // 瓦片 y = 基准 - wall_y：wall_y 变大 = 内容上移。
        let wrap = 1000.0;
        // Windows 滚轮向下 delta < 0 → pending 取反为正 → wall_y 增大 → 内容上移（向下浏览）。
        let pending = wheel_pending_delta(-120.0);
        assert_eq!(pending, 120.0);
        let after_wheel = wall_y_next(300.0, pending, 0.0, wrap);
        assert!(after_wheel > 300.0);
        // 指针向下拖 dy > 0 → wall_y 减小 → 瓦片 y 增大（内容跟手下移）。
        let after_drag = wall_y_drag(300.0, 40.0, wrap);
        assert!(after_drag < 300.0);
        // 抬手惯性 dy > 0（mom_y > 0）继续向下：wall_y 继续减小。
        let after_mom = wall_y_next(after_drag, 0.0, 20.0, wrap);
        assert!(after_mom < after_drag);
    }

    #[test]
    fn drag_velocity_uses_real_elapsed_time() {
        // 同样 12px 位移：16ms 一帧 = 750px/s，8ms 一帧 = 1500px/s（高刷屏不会变慢一倍）
        let (vx, vy) = drag_velocity_sample(12.0, -6.0, 0.016).unwrap();
        assert!((vx - 750.0).abs() < 0.01 && (vy + 375.0).abs() < 0.01);
        let (vx2, _) = drag_velocity_sample(12.0, 0.0, 0.008).unwrap();
        assert!((vx2 - 1500.0).abs() < 0.01);
        // 零/异常 dt 不产生假速度；超长卡顿时长按 0.1s 封顶
        assert!(drag_velocity_sample(5.0, 0.0, 0.0).is_none());
        let (v_slow, _) = drag_velocity_sample(5.0, 0.0, 5.0).unwrap();
        assert!((v_slow - 50.0).abs() < 0.01);
    }

    #[test]
    fn release_momentum_matches_folia_thresholds() {
        // 低于 60px/s 不甩；松手距最后移动超过 100ms 不算速度
        assert_eq!(release_momentum(59.9, 0.0, 0.0), (0.0, 0.0));
        assert_eq!(release_momentum(999.0, 0.0, 0.101), (0.0, 0.0));
        // 不乘 power、不限幅，原样保留方向与速度
        let (mx, my) = release_momentum(300.0, -400.0, 0.0);
        assert!((mx - 300.0).abs() < 0.01);
        assert!((my + 400.0).abs() < 0.01);
        let (fast, _) = release_momentum(10000.0, 0.0, 0.0);
        assert!((fast - 10000.0).abs() < 0.01);
    }

    #[test]
    fn wheel_classifier_matches_folia_rules() {
        // 鼠标滚轮一格：单轴 ≥ 50px → 平滑
        assert!(!wheel_source_is_trackpad(
            0., -120., false, false, false, false
        ));
        // 触控板：双轴或有小增量 → 直接跟手
        assert!(wheel_source_is_trackpad(
            4., -6., false, false, false, false
        ));
        assert!(wheel_source_is_trackpad(
            0., -30., false, false, false, false
        ));
        // 按行报告的滚轮 → 平滑
        assert!(!wheel_source_is_trackpad(0., 3., true, false, false, false));
        // 同一次手势里出现过触控板，后续单轴大增量也继续按触控板
        assert!(wheel_source_is_trackpad(
            0., -120., false, false, true, true
        ));
        // 新手势重新判别
        assert!(!wheel_source_is_trackpad(
            0., -120., false, false, false, true
        ));
        // 触摸来源永远跟手
        assert!(wheel_source_is_trackpad(
            0., -120., false, true, false, false
        ));
    }

    #[test]
    fn poster_easing_and_flight_duration_match_folia() {
        assert_eq!(cubic_bezier(0., 0.2, 0.76, 0.22, 1.), 0.);
        assert_eq!(cubic_bezier(1., 0.2, 0.76, 0.22, 1.), 1.);
        let mut prev = 0.;
        for i in 1..=10 {
            let v = poster_ease(i as f32 / 10.);
            assert!(v >= prev, "poster_ease must be monotonic");
            prev = v;
        }
        assert!(poster_enter_ease(0.5) > 0.8);
        assert_eq!(wall_flight_ms(1.), FLIGHT_MIN_MS);
        assert_eq!(wall_flight_ms(2000.), FLIGHT_MAX_MS);
        let mid = wall_flight_ms(300.);
        assert!((FLIGHT_MIN_MS..=FLIGHT_MAX_MS).contains(&mid));
    }

    #[test]
    fn spring_reflow_is_normalized_and_monotonic() {
        assert_eq!(spring_reflow_ms(0., 420.), 0.);
        assert_eq!(spring_reflow_ms(1., 420.), 1.);
        let mut prev = 0.;
        for i in 0..=20 {
            let v = spring_reflow_ms(i as f32 / 20., 420.);
            assert!(v >= prev - 1e-6, "t={i} 不倒退");
            assert!((0. ..=1.).contains(&v));
            prev = v;
        }
        // 起步比 expo 慢、收尾接近 1（ζ≈0.98 近临界阻尼）
        assert!(spring_reflow_ms(0.25, 420.) < 0.8);
        assert!(spring_reflow_ms(0.9, 420.) > 0.98);
    }

    #[test]
    fn inertia_matches_folia_raf_model() {
        // 真壳每 rAF 先位移再 ×0.94，衰减后合速度 <40px/s 停；60Hz 下接近 545px。
        let run = |vx: f32, vy: f32, hz: f32| {
            let (mut mx, mut my) = release_momentum(vx, vy, 0.0);
            let mut total = 0.0;
            let dt = 1.0 / hz;
            for _ in 0..((4.5 * hz) as usize) {
                let ((dx, _), (nmx, nmy)) = inertia_step(mx, my, dt);
                total += dx.abs();
                mx = nmx;
                my = nmy;
                if mx == 0.0 && my == 0.0 {
                    break;
                }
            }
            total
        };
        let d60 = run(2000.0, 0.0, 60.0);
        // K=64 帧：2000 * (1/60) * (1 - 0.94^64) / (1 - 0.94)
        let expected = 2000.0 / 60.0 * (1.0 - 0.94f32.powi(64)) / 0.06;
        assert!(
            (d60 - expected).abs() < 1.0,
            "60Hz total {d60} vs {expected}"
        );
        // 真壳按帧衰减：高刷每帧位移更小，滑行距离更短（不是按时间积分到同一总位移）
        assert!(run(2000.0, 0.0, 144.0) < d60);
        // 合速度低于 40 时才停：两轴各 32（合 45.3，衰减后 42.5）还要继续
        let ((dx, dy), (nx, ny)) = inertia_step(32.0, 32.0, 1.0 / 60.0);
        assert!(dx > 0.0 && dy > 0.0 && nx > 0.0 && ny > 0.0);
        // 轴速度 30 单独存在：衰减后 28.2 < 40，位移生效后立即停
        let ((dx, _), (nx, ny)) = inertia_step(30.0, 0.0, 1.0 / 60.0);
        assert!(dx > 0.0 && nx == 0.0 && ny == 0.0);
        // 零速度与异常 dt
        let ((dx, dy), (nx, ny)) = inertia_step(0.0, 0.0, 0.016);
        assert_eq!((dx, dy, nx, ny), (0.0, 0.0, 0.0, 0.0));
    }

    #[test]
    fn playing_wall_dim_stays_full_regardless_of_peek_and_viewport() {
        // 有在播节目落在墙池里：压暗恒为满量，不因滚动到「视口内无在播副本」（playing_key=None）
        // 或 peek 收起曲线而掉到 0。此前 dim 绑在 playing_key 上，滚动会一段暗一段亮。
        assert_eq!(poster_dim_target(true, 0.0), POSTER_DIM);
        assert_eq!(poster_dim_target(true, POSTER_DIM), POSTER_DIM);
        assert_eq!(poster_dim_target(true, 0.2), POSTER_DIM);
        // 无在播节目时才跟随 peek 的展开/收起曲线。
        assert_eq!(poster_dim_target(false, 0.0), 0.0);
        assert_eq!(poster_dim_target(false, 0.2), 0.2);
        assert_eq!(poster_dim_target(false, POSTER_DIM), POSTER_DIM);
    }

    #[test]
    fn playing_key_is_kept_as_long_as_it_points_at_the_playing_show() {
        // 池里只有下标 3 是在播节目。
        let on_ep = |i: usize| i == 3;
        assert!(poster_key_is_current(3, 15, on_ep)); // variant0 n=3 → idx3
        assert!(poster_key_is_current(10005, 15, on_ep)); // variant1 n=5 → (5+13)%15=3
        assert!(poster_key_is_current(20007, 15, on_ep)); // variant2 n=7 → (7+26)%15=3
        assert!(!poster_key_is_current(10003, 15, on_ep)); // variant1 n=3 → idx1
        assert!(!poster_key_is_current(40003, 15, on_ep)); // variant 越界
        assert!(!poster_key_is_current(48, 15, on_ep)); // n 越界（块只有 0..4）
        assert!(!poster_key_is_current(3, 0, on_ep));
    }

    #[test]
    fn playing_copy_picks_nearest_vertical_periodic_copy() {
        let wh = 3845.3_f32;
        let vh = 900.;
        // 在视口内的那一份保持原位，不跳到别的周期。
        assert!((poster_nearest_copy_y(100., 500., wh, vh) - 100.).abs() < 0.01);
        // 掉到视口下方很远的那一份会被换到离视口中心最近的周期副本。
        let near = poster_nearest_copy_y(5000., 720., wh, vh);
        let k = (5000. - near) / wh;
        assert!((k - k.round()).abs() < 1e-3 && near > -wh && near < vh + wh);
        // 高出视口很远的一份往上找最近副本（负方向）。
        let above = poster_nearest_copy_y(-6000., 720., wh, vh);
        let k2 = (-6000. - above) / wh;
        assert!((k2 - k2.round()).abs() < 1e-3 && above > -wh && above < vh + wh);
    }

    #[test]
    fn home_entry_centers_off_center_or_clipped_playing_card() {
        let (avail, vh) = (1120., 700.);
        // 1120×700 初始布局：在播 6×6（约 558 高）落在夹在屏幕下沿的位置，
        // 标题/徽标出画——必须触发回正。
        assert!(poster_home_needs_center(
            (491., 187.3, 558., 558.),
            avail,
            vh
        ));
        // 已居中（居中落点 y = vh/2 - 20，底边 609 仍在视口内且不压底栏）：不再重复回正。
        assert!(!poster_home_needs_center(
            (281., 51., 558., 558.),
            avail,
            vh
        ));
        // 中心偏差在真壳 40px 容差内不打扰。
        assert!(!poster_home_needs_center(
            (281., 70., 558., 558.),
            avail,
            vh
        ));
        // 中心精确对齐但卡片比视口还高（上下都出画）：仍必须回正。
        assert!(poster_home_needs_center(
            (281., -50., 558., 800.),
            avail,
            vh
        ));
    }
}
