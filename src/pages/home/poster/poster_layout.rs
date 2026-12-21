//! 海报墙首页的纯布局/动效数学：12 列模板、几何重排、惯性滚动、飞行时长与展开布局。
//! 不持有 `AppState`、不渲染节点，供 `poster.rs` 与单测直接复用。
pub(super) const COLS: u8 = 12;
pub(super) type PosterRect = (f32, f32, f32, f32);
pub(super) type PosterCardHit = (usize, PosterRect);

/// 锚点瓦片在当前布局中的块内格位（f32 为列/行单位）
pub(super) struct PosterAnchor {
    pub(super) variant: usize,
    pub(super) block: usize,
    pub(super) x: f32,
    pub(super) y: f32,
    pub(super) w: f32,
    pub(super) h: f32,
}
pub(super) const ROWS: u8 = 8;
pub(super) const GAP: f32 = 2.;

/// 滚轮平滑：80ms 时间常数、单帧上限 260px、积压上限 720px（对应真壳 rAF 惯量）
pub(super) const WHEEL_TAU: f32 = 0.08;
pub(super) const WHEEL_MAX_STEP: f32 = 260.;
pub(super) const WHEEL_MAX_PENDING: f32 = 720.;
/// Folia `WALL_WHEEL_SMOOTHING`：像素模式单轴增量不小于它才可能是鼠标滚轮一格；
/// 两次事件间隔超过它算新手势，重新判别滚轮/触控板。
pub(super) const WHEEL_MIN_NOTCH: f32 = 50.;
pub(super) const WHEEL_GESTURE_GAP_MS: f32 = 120.;
/// Folia `useWallPointerPan`：指针移动超过 7px 才算拖拽，避免点选时手抖把墙面带跑。
pub(super) const DRAG_THRESHOLD: f32 = 7.;
/// Folia `WALL_REFLOW_SPRING`：点开/收起卡片重排的弹簧参数（质量 1）。
/// 与 chrome 的展开收起共用同一组参数（`crate::motion::WALL_SPRING_*`）。
pub(super) const REFLOW_STIFFNESS: f32 = crate::motion::WALL_SPRING_STIFFNESS;
pub(super) const REFLOW_DAMPING: f32 = crate::motion::WALL_SPRING_DAMPING;
/// Folia `WALL_FLIGHT_MS`：重排飞行时长 260..560ms（按真实弹簧积分到静止，4ms 步进）。
pub(super) const FLIGHT_MIN_MS: f32 = 260.;
pub(super) const FLIGHT_MAX_MS: f32 = 560.;

/// CSS `cubic-bezier(x1,y1,x2,y2)` 求值（x 方向二分/牛顿迭代，y 输出）。
pub(super) fn cubic_bezier(t: f32, x1: f32, y1: f32, x2: f32, y2: f32) -> f32 {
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
pub(super) fn poster_ease(t: f32) -> f32 {
    if crate::motion::reduced_motion() {
        return 1.;
    }
    cubic_bezier(t, 0.2, 0.76, 0.22, 1.0)
}
pub(super) fn poster_enter_ease(t: f32) -> f32 {
    if crate::motion::reduced_motion() {
        return 1.;
    }
    cubic_bezier(t, 0.18, 0.78, 0.2, 1.0)
}

/// Folia `wallSpringTrack`：按弹簧积分求从 0 到 `reach` 的静止时长（260..560ms, 4ms 步进）。
pub(super) fn wall_flight_ms(reach: f32) -> f32 {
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
pub(super) fn poster_flight_ms(
    key: usize,
    closing: bool,
    col_w: f32,
    row_h: f32,
    pan_reach: f32,
) -> f32 {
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
pub(super) fn spring_reflow_ms(t: f32, ms: f32) -> f32 {
    let t = t.clamp(0., 1.);
    if t >= 1. {
        return 1.;
    }
    crate::motion::spring_step(t * ms / 1000.)
}

/// 滚轮来源判别（Folia `createWallWheelClassifier`）：同一手势里出现过触控板式事件，
/// 整次手势都按触控板直接跟手；否则单轴、步长 ≥ 50px 的像素增量按鼠标滚轮走平滑。
pub(super) fn wheel_source_is_trackpad(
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
pub(super) fn wheel_pending_delta(dy: f32) -> f32 {
    -dy
}

/// 墙面纵坐标（模整面墙高）：滚轮步进让内容上移，拖拽/惯性 dy 让内容跟手下移。
pub(super) fn wall_y_next(wall_y: f32, wheel_step: f32, mom_y: f32, wrap_h: f32) -> f32 {
    (wall_y + wheel_step - mom_y).rem_euclid(wrap_h)
}

/// 指针纵向位移 dy 换算成墙偏移：向下拖 dy>0 → wall_y 减小 → 瓦片 y 增大（跟手）。
pub(super) fn wall_y_drag(wall_y: f32, dy: f32, wrap_h: f32) -> f32 {
    (wall_y - dy).rem_euclid(wrap_h)
}

/// 抬手惯性常量对齐真壳当前 `bindWallDragPan`（07-routes-pages.js）：
/// 松手距最后移动 >100ms 或速度 <60px/s 不触发；每 rAF 先位移再乘 0.94 衰减，
/// 衰减后速度 <40px/s 停止（停止帧的位移仍生效）；不限幅、不乘 power。
pub(super) const MOM_MIN_SPEED: f32 = 60.;
pub(super) const MOM_STALE_SECS: f32 = 0.10;
pub(super) const MOM_DECAY_PER_FRAME: f32 = 0.94;
pub(super) const MOM_STOP_SPEED: f32 = 40.;
/// 纯几何：按新视口宽高重算墙面相机，使锚点瓦片中心落在 `(avail/2, vh/2-20)`。
/// 返回 `(wall_x, shift, wall_y)`；横向相位归一化到 `[0, avail)`，纵向按 4 块循环取模。
pub(super) fn poster_recentered_wall(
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
pub(super) fn poster_key_is_current(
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
pub(super) fn poster_nearest_copy_y(base_y: f32, h: f32, wh: f32, vh: f32) -> f32 {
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
pub(super) fn poster_home_needs_center(rect: PosterRect, avail: f32, vh: f32) -> bool {
    let dx = (rect.0 + rect.2 / 2. - avail / 2.).abs();
    let dy = (rect.1 + rect.3 / 2. - vh / 2.).abs();
    dx > 40.
        || dy > 40.
        || rect.0 < 0.
        || rect.1 < 0.
        || rect.0 + rect.2 > avail + 0.5
        || rect.1 + rect.3 > vh + 0.5
}

pub(super) const POSTER_DIM: f32 = 0.48;
pub(super) const POSTER_DIM_MS: f32 = 280.;

/// 整墙压暗目标：墙池里有正在播的节目时始终保持满量，不随视口里能否看到在播副本变化；
/// 没有在播节目时才交回 peek 的展开/收起曲线。
pub(super) fn poster_dim_target(playing_on_wall: bool, peek_dim: f32) -> f32 {
    if playing_on_wall {
        POSTER_DIM
    } else {
        peek_dim
    }
}

/// 拖拽速度采样：按真实时间间隔换算 px/s（不是每事件像素，避免帧率影响手感）。
pub(super) fn drag_velocity_sample(dx: f32, dy: f32, dt_secs: f32) -> Option<(f32, f32)> {
    if !dt_secs.is_finite() || dt_secs < 0.0005 {
        return None;
    }
    // 两帧间隔很长时（卡顿/离开窗口）不把偶尔的微动误判成高速
    let dt = dt_secs.min(0.1);
    Some((dx / dt, dy / dt))
}

/// 松手速度 → 初始惯性速度（px/s）：过期或低于阈值归零，否则原速进入甩动。
pub(super) fn release_momentum(vx: f32, vy: f32, age_secs: f32) -> (f32, f32) {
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
pub(super) fn inertia_step(vx: f32, vy: f32, dt: f32) -> ((f32, f32), (f32, f32)) {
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
pub(super) const TEMPLATES: [[(u8, u8, u8, u8); 12]; 4] = [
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

pub(super) fn poster_meta(show: &crate::data::Show) -> String {
    let mut parts: Vec<String> = show.categories.iter().take(2).map(|c| cn_cat(c)).collect();
    if !parts.iter().any(|c| c == "英语") {
        parts.push("英语".into());
    }
    parts.join(" · ")
}

/// 把矩形按最均衡面积切 k 份（真壳 `partitionRect` 的逐行移植）。
pub(super) fn partition_rect(
    x: u8,
    y: u8,
    w: u8,
    h: u8,
    k: u8,
    out: &mut Vec<(u8, u8, u8, u8)>,
) -> bool {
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
pub(super) fn reflow_block_rects(ax: u8, ay: u8) -> Option<Vec<(u8, u8, u8, u8)>> {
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
pub(super) fn poster_metrics(avail: f32) -> (f32, f32, f32, f32) {
    let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
    let row_h = col_w;
    let block_h = ROWS as f32 * (row_h + GAP);
    (col_w, row_h, block_h, 4. * block_h)
}

/// 单块 12 格在播展开：命中在播卡则返回重排后的 12 个格位，否则 None。
pub(super) fn expanded_block(
    tpl: &[(u8, u8, u8, u8); 12],
    play_slot: usize,
) -> Option<Vec<(u8, u8, u8, u8)>> {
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
