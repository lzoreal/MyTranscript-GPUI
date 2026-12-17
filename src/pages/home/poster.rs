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
    linear_gradient, px, rgb, rgba,
};

const COLS: u8 = 12;
const ROWS: u8 = 8;
const GAP: f32 = 2.;
/// 视口纵向预渲染高度（设计稿逻辑像素，多留一截防底部露空）
const WALL_VIEW_H: f32 = 780.;
/// 滚轮平滑：80ms 时间常数、单帧上限 260px、积压上限 720px（对应真壳 rAF 惯量）
const WHEEL_TAU: f32 = 0.08;
const WHEEL_MAX_STEP: f32 = 260.;
const WHEEL_MAX_PENDING: f32 = 720.;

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
        let avail = if vw_ui > 100. { vw_ui } else { 1120. };
        let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
        let wrap_h = 4. * ROWS as f32 * (col_w + GAP);

        if let Some((start, fx, fy, dx, dy, sh0)) = self.ui.poster_cam() {
            let ms = 420_f32;
            let t = (now.duration_since(start).as_secs_f32() * 1000. / ms).clamp(0., 1.);
            let e = 1. - (1. - t).powi(5);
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
                *self.ui.poster_wall_anim_mut() = false;
                *self.ui.poster_wall_last_mut() = None;
            } else {
                *self.ui.poster_wall_anim_mut() = true;
                cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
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

        let mut nx = self.ui.poster_wall_x() + self.ui.poster_wall_mom_x();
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
        let ny = wall_y_next(
            self.ui.poster_wall_y(),
            step,
            self.ui.poster_wall_mom_y(),
            wrap_h,
        );
        let mut mx = self.ui.poster_wall_mom_x() * 0.94;
        let mut my = self.ui.poster_wall_mom_y() * 0.94;
        if mx.abs() < 0.3 {
            mx = 0.;
        }
        if my.abs() < 0.3 {
            my = 0.;
        }
        *self.ui.poster_wall_x_mut() = nx;
        *self.ui.poster_wall_shift_mut() = sh.rem_euclid(4);
        *self.ui.poster_wall_y_mut() = ny;
        *self.ui.poster_wall_mom_x_mut() = mx;
        *self.ui.poster_wall_mom_y_mut() = my;

        let more = remain.abs() > 0.5 || mx.abs() > 0.3 || my.abs() > 0.3;
        if more {
            *self.ui.poster_wall_anim_mut() = true;
            cx.on_next_frame(window, |this, w, cx| this.poster_wall_step(w, cx));
        } else {
            *self.ui.poster_wall_anim_mut() = false;
            *self.ui.poster_wall_last_mut() = None;
        }
        cx.notify();
    }

    pub(in crate::pages) fn home_poster(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let vw = self.ui.page_w();
        let avail = if vw > 100. { vw } else { 1120. };
        let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
        let row_h = col_w;

        // 节目池：默认与真壳一致按目录顺序；订阅集合优先但保持目录顺序。
        let all: Vec<crate::data::Show> = self
            .library
            .catalog()
            .shows
            .iter()
            .cloned()
            .chain(self.library.custom().iter().map(|c| c.as_show()))
            .collect();
        let subscribed = self.library.subscribed().clone();
        let mut pool: Vec<crate::data::Show> = all
            .iter()
            .filter(|s| subscribed.is_empty() || subscribed.contains(&s.slug))
            .cloned()
            .collect();
        if pool.is_empty() {
            pool = all;
        }
        if pool.is_empty() {
            return div().child("还没有订阅任何节目");
        }

        let blocks = 4usize;
        let block_h = ROWS as f32 * (row_h + GAP);
        let wrap_h = blocks as f32 * block_h;
        let total_h = blocks as f32 * ROWS as f32 * (row_h + GAP) + 128.;
        let wall_x = self.ui.poster_wall_x();
        let wall_y = self.ui.poster_wall_y();
        let shift = self.ui.poster_wall_shift();
        let hover = self.ui.poster_hover_tile();
        let peek = self.ui.poster_peek();
        let peek_from = self.ui.poster_peek_from();
        let now_playing = self.library.playing();
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();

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
                // 墙面自己消费滚轮（不滚外层页面），走 80ms 指数平滑
                let dy = match ev.delta {
                    ScrollDelta::Pixels(p) => f32::from(p.y),
                    ScrollDelta::Lines(p) => p.y * 32.,
                };
                if dy.abs() < 0.01 {
                    return;
                }
                cx.stop_propagation();
                *this.ui.poster_cam_mut() = None;
                // GPUI Windows 的 wheel delta：滚轮向上为正、向下为负；这里要的是
                // 「向下滚 = wall_y 增大（内容上移）」，所以取反。
                let mut pending = this.ui.poster_wall_pending_y() + wheel_pending_delta(dy);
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
                    *this.ui.poster_wall_moved_mut() = false;
                    *this.ui.poster_wall_mom_x_mut() = 0.;
                    *this.ui.poster_wall_mom_y_mut() = 0.;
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
                if dx.hypot(dy) > 7. {
                    *this.ui.poster_wall_moved_mut() = true;
                }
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
                *this.ui.poster_wall_mom_x_mut() = (dx * 0.55).clamp(-90., 90.);
                *this.ui.poster_wall_mom_y_mut() = (dy * 0.55).clamp(-90., 90.);
                *this.ui.poster_wall_drag_mut() = Some(x);
                *this.ui.poster_wall_drag_y_mut() = Some(y);
                cx.notify();
            }))
            .on_mouse_up(
                gpui::MouseButton::Left,
                cx.listener(|this, _, window, cx| {
                    let dragged = this.ui.poster_wall_drag().is_some();
                    *this.ui.poster_wall_drag_mut() = None;
                    *this.ui.poster_wall_drag_y_mut() = None;
                    if !dragged {
                        return;
                    }
                    if !this.ui.poster_wall_moved() {
                        *this.ui.poster_wall_mom_x_mut() = 0.;
                        *this.ui.poster_wall_mom_y_mut() = 0.;
                    }
                    if (this.ui.poster_wall_mom_x().abs() > 0.3
                        || this.ui.poster_wall_mom_y().abs() > 0.3)
                        && !this.ui.poster_wall_anim()
                    {
                        *this.ui.poster_wall_anim_mut() = true;
                        *this.ui.poster_wall_last_mut() = Some(std::time::Instant::now());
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
                    linear_color_stop(rgba(0xfd5c4726), 0.),
                    linear_color_stop(rgba(0x00000000), 0.55),
                )),
        );

        for k in 0..4i32 {
            let variant = (k - 1 + shift).rem_euclid(4) as usize;
            let col_left = wall_x + (k - 1) as f32 * avail;
            let mut col = div()
                .absolute()
                .top(px(0.))
                .left(px(col_left))
                .w(px(avail))
                .h(px(total_h));
            for b in 0..blocks {
                let tpl = &TEMPLATES[b % TEMPLATES.len()];
                // 在播瓦片所在块：该卡放大到 6×6，其余 11 张按真壳 reflowBlockRects 重排
                let play_slot = if now_playing && !cur_slug.is_empty() {
                    tpl.iter().enumerate().find_map(|(slot, _)| {
                        let idx = (b * 12 + slot + variant * 13) % pool.len();
                        (pool[idx].slug == cur_slug).then_some(slot)
                    })
                } else {
                    None
                };
                let layout = play_slot.and_then(|p| expanded_block(tpl, p));
                // 点选的封面也走同一套 6×6 展开 + 其余 11 张重排（真壳 `.is-peek`）
                let peek_slot = peek.and_then(|k| {
                    let v = k / 10000;
                    let n = k % 10000;
                    (v == variant && n / 12 == b).then_some(n % 12)
                });
                let layout = peek_slot.and_then(|p| expanded_block(tpl, p)).or(layout);
                // 纵向无限：整面墙高度取模，落到视口附近的两份都画（最多一屏两块）
                let sy0 = (b as f32 * block_h - wall_y).rem_euclid(wrap_h);
                for sy in [sy0, sy0 - wrap_h] {
                    if sy + block_h <= -24. || sy >= WALL_VIEW_H + 24. {
                        continue;
                    }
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
                        // 真壳三段 clamp；点选展开态 `.is-peek` 单独用 clamp(30px, 3vw, 52px)
                        let title_size = if is_peek_tile {
                            (vw * 0.03).clamp(30., 52.)
                        } else if big {
                            (vw * 0.027).clamp(24., 40.)
                        } else if small {
                            (vw * 0.0175).clamp(18., 23.)
                        } else {
                            (vw * 0.0235).clamp(22., 36.)
                        };
                        let px_pad = if is_peek_tile {
                            26.
                        } else if small {
                            10.
                        } else {
                            14.
                        };
                        let num_pad = if is_peek_tile {
                            (26., 26., 6.)
                        } else if small {
                            (16., 10., 4.)
                        } else {
                            (20., 14., 5.)
                        };
                        let title_pad = if is_peek_tile {
                            8.
                        } else if small {
                            9.
                        } else {
                            12.
                        };
                        let meta_pad = if is_peek_tile {
                            64.
                        } else if small {
                            8.
                        } else {
                            10.
                        };
                        let cover =
                            ui::cover_box(self.rt.art(), ui::initial_of(&name), w, h, &slug, 0.);
                        let hovered = hover == Some(key);
                        // 真壳 `.pod-card:hover .pod-art img { transform: scale(1.035) }
                        // transition: transform .7s`：GPUI 0.3 没有通用 transform，
                        // 用同一张图放大 3.5% 的中心裁切层 700ms 淡入，形成近似放大镜效果。
                        let zoom_cover = hovered.then(|| {
                            div()
                                .absolute()
                                .left(px(-w * 0.0175))
                                .top(px(-h * 0.0175))
                                .child(ui::cover_box(
                                    self.rt.art(),
                                    ui::initial_of(&name),
                                    w * 1.035,
                                    h * 1.035,
                                    &slug,
                                    0.,
                                ))
                                .with_animation(
                                    ("poster-zoom", key as u64),
                                    Animation::new(std::time::Duration::from_millis(700))
                                        .with_easing(gpui::ease_out_quint()),
                                    |el, t| el.opacity(t),
                                )
                                .into_any_element()
                        });
                        let is_playing_tile = now_playing && cur_slug == show.slug;

                        // 真壳 `.pod-card::after`：0 @34% → .18 @55% → .52 @78% → .74 @100%。
                        // GPUI 0.3 的 linear_gradient 只支持两段，这里按 34/55/78/100
                        // 拆成三段首尾相接的斜坡，视觉上等价四段停靠点。
                        let overlay = div()
                            .absolute()
                            .top(px(0.))
                            .left(px(0.))
                            .right(px(0.))
                            .bottom(px(0.))
                            .child(
                                div()
                                    .absolute()
                                    .top(px(h * 0.34))
                                    .left(px(0.))
                                    .right(px(0.))
                                    .h(px(h * 0.21))
                                    .bg(linear_gradient(
                                        180.,
                                        linear_color_stop(rgba(0x00000000), 0.),
                                        linear_color_stop(rgba(0x0000002e), 1.),
                                    )),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top(px(h * 0.55))
                                    .left(px(0.))
                                    .right(px(0.))
                                    .h(px(h * 0.23))
                                    .bg(linear_gradient(
                                        180.,
                                        linear_color_stop(rgba(0x0000002e), 0.),
                                        linear_color_stop(rgba(0x00000085), 1.),
                                    )),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top(px(h * 0.78))
                                    .left(px(0.))
                                    .right(px(0.))
                                    .h(px(h * 0.22))
                                    .bg(linear_gradient(
                                        180.,
                                        linear_color_stop(rgba(0x00000085), 0.),
                                        linear_color_stop(rgba(0x000000bd), 1.),
                                    )),
                            );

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
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .line_height(px(11.))
                                    .font_weight(FontWeight::EXTRA_BOLD)
                                    .text_color(p.accent)
                                    .child(ui::tracked(&num)),
                            )
                            .child(
                                div()
                                    .px(px(px_pad))
                                    .pt(px(title_pad))
                                    .pb(px(if small { 2. } else { 3. }))
                                    .text_size(px(title_size))
                                    .line_height(px(title_size * 1.04))
                                    .font_weight(FontWeight::EXTRA_BOLD)
                                    .text_color(p.ink)
                                    .line_clamp(if is_peek_tile || big { 3 } else { 2 })
                                    .child(name),
                            )
                            .child(
                                div()
                                    .pt(px(2.))
                                    .pl(px(px_pad))
                                    .pr(px(if is_peek_tile {
                                        px_pad
                                    } else if is_playing_tile {
                                        104.
                                    } else {
                                        px_pad
                                    }))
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
                                    .text_color(rgba(0xf7f4eeb8))
                                    .overflow_hidden()
                                    .whitespace_nowrap()
                                    .child(meta),
                            );

                        let from_rect = (
                            tpl[slot].0 as f32,
                            tpl[slot].1 as f32,
                            tpl[slot].2 as f32,
                            tpl[slot].3 as f32,
                        );
                        // 相机居中要按「放大后的 6×6 目标格」算；点击那一帧还没进入 peek，
                        // 此时渲染出的 gx..gh 仍是原格位，不能直接拿来算。
                        let exp_rect = expanded_block(tpl, slot)
                            .map(|arr| arr[slot])
                            .unwrap_or((gx, gy, gw, gh));
                        let target_rect = (
                            exp_rect.0 as f32,
                            exp_rect.1 as f32,
                            exp_rect.2 as f32,
                            exp_rect.3 as f32,
                        );
                        let block_idx = b;
                        let variant_i = variant;
                        let mut card = div()
                            .id(format!("poster-tile-{variant}-{n}"))
                            .absolute()
                            .overflow_hidden()
                            .cursor_pointer()
                            .when(hovered, |d| d.bg(rgba(0xffffff0a)))
                            .when(is_playing_tile, |d| d.border_2().border_color(p.accent))
                            .when(is_peek_tile && !is_playing_tile, |d| {
                                d.border_2().border_color(rgba(0xf7f4ee38))
                            })
                            // 真壳 `.pod-card:active { scale: .985 }`：GPUI 0.3 无 transform，
                            // 按下时轻微压暗模拟缩放反馈（见 chrome_nav 同样近似）。
                            .active(|d| d.opacity(0.93))
                            .on_hover(cx.listener(move |this, on: &bool, _, cx| {
                                let hit = if *on { Some(key) } else { None };
                                let cur = this.ui.poster_hover_tile();
                                if *on {
                                    if cur != Some(key) {
                                        *this.ui.poster_hover_tile_mut() = Some(key);
                                        cx.notify();
                                    }
                                } else if cur == Some(key) {
                                    *this.ui.poster_hover_tile_mut() = None;
                                    cx.notify();
                                }
                                let _ = hit;
                            }))
                            .on_click(cx.listener(move |this, _, window, cx| {
                                if this.ui.poster_wall_moved() {
                                    return;
                                }
                                // 真壳 bindTilePeek：点卡片先选中并放大到 6×6 居中，
                                // 再点一次收起；进入节目页/全屏/收起走放大卡底部按钮。
                                if this.ui.poster_peek() == Some(key) {
                                    *this.ui.poster_peek_mut() = None;
                                    *this.ui.poster_peek_from_mut() = None;
                                    *this.ui.poster_cam_mut() = None;
                                    cx.notify();
                                    return;
                                }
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
                                *this.ui.poster_peek_from_mut() = Some(from_rect);
                                let now_i = std::time::Instant::now();
                                *this.ui.poster_cam_mut() =
                                    Some((now_i, this.ui.poster_wall_x(), wall_y_now, dx, dy, sh0));
                                *this.ui.poster_wall_pending_y_mut() = 0.;
                                *this.ui.poster_wall_mom_x_mut() = 0.;
                                *this.ui.poster_wall_mom_y_mut() = 0.;
                                *this.ui.poster_wall_anim_mut() = true;
                                *this.ui.poster_wall_last_mut() = Some(now_i);
                                cx.on_next_frame(window, |this, w, cx| {
                                    this.poster_wall_step(w, cx)
                                });
                                cx.notify();
                            }))
                            .child(div().absolute().left(px(0.)).top(px(0.)).child(cover))
                            .when_some(zoom_cover, |d, z| d.child(z))
                            .child(overlay)
                            // 真壳 `.pod-card:hover img { filter: brightness(1.05) saturate(1.08) }`：
                            // 半透明白蒙层压在封面与压暗层之上、文字之下，近似提亮 5%。
                            // 常驻节点 + 按 hovered 切 id 重挂 180ms 淡入，避免瞬切。
                            .child(
                                div()
                                    .absolute()
                                    .top(px(0.))
                                    .left(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .bg(rgba(0xffffff0f))
                                    .with_animation(
                                        gpui::ElementId::Name(
                                            format!(
                                                "poster-tile-hv-{variant}-{n}-{}",
                                                hovered as u8
                                            )
                                            .into(),
                                        ),
                                        Animation::new(std::time::Duration::from_millis(180))
                                            .with_easing(gpui::ease_out_quint()),
                                        move |el, t| el.opacity(if hovered { t } else { 0. }),
                                    ),
                            )
                            .child(content);
                        if is_playing_tile {
                            // 真壳 `.pod-card.is-playing-tile-live::before`：
                            // 2px accent 内描边 + `foliaBadgePulse 1.6s ease infinite`
                            // （0/100% opacity 1，50% opacity .62），公共时钟驱动持续呼吸。
                            card = card.child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .top(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .border_2()
                                    .border_color(p.accent)
                                    .with_animation(
                                        ("poster-live-pulse", variant * 10000 + n),
                                        Animation::new(std::time::Duration::from_millis(1600))
                                            .repeat_synced(),
                                        |el, t| {
                                            let pulse =
                                                1. - 0.38 * (t * std::f32::consts::PI).sin();
                                            el.opacity(pulse)
                                        },
                                    ),
                            );
                        }

                        if hovered {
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
                                .right(px(14.))
                                .size(px(36.))
                                .rounded_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .bg(rgba(0x000000b8))
                                .border_1()
                                .border_color(rgba(0xffffff24))
                                .text_size(px(glyph_size))
                                .font_weight(FontWeight::BOLD)
                                .text_color(rgb(0xffffff))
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
                                    cx.stop_propagation();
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
                                    ("poster-act-in", variant * 10000 + n),
                                    Animation::new(std::time::Duration::from_millis(180))
                                        .with_easing(gpui::ease_out_quint()),
                                    |el, t| el.opacity(t).top(px(14. - 4. * (1. - t))),
                                ),
                            );
                        }
                        if is_playing_tile {
                            // 真壳 `.pod-card.is-playing-tile .pod-card-main::after`
                            card = card.child(
                                div()
                                    .absolute()
                                    .bottom(px(11.))
                                    .right(px(12.))
                                    .px(px(9.))
                                    .py(px(5.))
                                    .rounded_full()
                                    .bg(rgba(0xffffff14))
                                    .border_1()
                                    .border_color(rgba(0xffffff1a))
                                    .line_height(px(11.))
                                    .text_size(px(11.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.accent)
                                    .child("● 正在播放"),
                            );
                        }
                        if is_peek_tile {
                            // 真壳 `.tile-peek`：左下角集数 kicker + 右侧三枚胶囊按钮
                            // （进入节目页 / 全屏 / 收起），放大飞行结束后 180ms 淡入。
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
                                let bg = if primary { p.accent } else { rgba(0x08080ac7) };
                                let bd = if primary { p.accent } else { rgba(0xffffff29) };
                                let fg = if primary { rgb(0x0a0a0a) } else { p.ink };
                                let wash = if primary {
                                    rgb(0xff7a64)
                                } else {
                                    rgba(0xffffff24)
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
                                    .active(|d| d.opacity(0.86))
                                    .child(m.hover_wash(id, gpui::Hsla::from(wash), px(999.)))
                                    .child(label)
                            };
                            let enter =
                                mk_btn(format!("poster-peek-enter-{pk}"), "进入节目页", true)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        cx.stop_propagation();
                                        *this.ui.poster_peek_mut() = None;
                                        *this.ui.poster_peek_from_mut() = None;
                                        *this.ui.poster_cam_mut() = None;
                                        this.open_show(&slug_enter, cx);
                                    }));
                            let full = mk_btn(format!("poster-peek-full-{pk}"), "全屏", false)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    cx.stop_propagation();
                                    *this.ui.poster_cover_stage_mut() = Some(slug_full.clone());
                                    cx.notify();
                                }));
                            let collapse =
                                mk_btn(format!("poster-peek-collapse-{pk}"), "收起", false)
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        cx.stop_propagation();
                                        *this.ui.poster_peek_mut() = None;
                                        *this.ui.poster_peek_from_mut() = None;
                                        *this.ui.poster_cam_mut() = None;
                                        cx.notify();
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
                                        .text_color(rgba(0xf7f4ee99))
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
                                )
                                .with_animation(
                                    ("poster-peek-bar", pk),
                                    Animation::new(std::time::Duration::from_millis(260))
                                        .with_easing(gpui::ease_out_quint()),
                                    |el, t| el.opacity(t),
                                );
                            card = card.child(bar);
                        }
                        // 点选放大：从原格位 420ms 弹簧式长到 6×6 槽位；相机同时把目标滑到视口中心。
                        if is_peek_tile && peek_from.is_some() {
                            let (fx, fy, fw, fh) = peek_from.unwrap_or(from_rect);
                            let (tx, ty, tw, th) = target_rect;
                            col = col.child(
                                card.with_animation(
                                    ("poster-peek-grow", key as u64),
                                    Animation::new(std::time::Duration::from_millis(420))
                                        .with_easing(gpui::ease_out_quint()),
                                    move |el, t| {
                                        let gx_i = fx + (tx - fx) * t;
                                        let gy_i = fy + (ty - fy) * t;
                                        let gw_i = fw + (tw - fw) * t;
                                        let gh_i = fh + (th - fh) * t;
                                        let wpx = gw_i * col_w + (gw_i - 1.) * GAP;
                                        let hpx = gh_i * row_h + (gh_i - 1.) * GAP;
                                        el.left(px(gx_i * (col_w + GAP)))
                                            .top(px(sy + gy_i * (row_h + GAP)))
                                            .w(px(wpx.max(1.)))
                                            .h(px(hpx.max(1.)))
                                    },
                                ),
                            );
                        } else {
                            col = col.child(card.left(px(x)).top(px(y)).w(px(w)).h(px(h)));
                        }
                    }
                }
            }
            plane = plane.child(col);
        }
        div().child(plane)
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
}
