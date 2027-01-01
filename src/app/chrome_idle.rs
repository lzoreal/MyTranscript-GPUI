//! Folia 海报墙「安静的外壳」：侧栏 / 搜索药丸静置 10s 自动收起，靠近左缘或顶部再展开。
//! 行为逐条对应真壳 `site/player/13-theme.js` 的 `bindFoliaQuietChrome`，
//! 动画时长/曲线对应 `themes/folia-poster.css`：
//! - 侧栏：transform 220ms cubic-bezier(.22,.61,.36,1)、opacity 180ms、visibility 延迟 220ms
//! - 搜索药丸：top/width/height/padding 240ms、opacity/translate 180ms
//! - 左缘提示条 rail-hint：opacity 180ms，仅首页侧栏收起时亮 0.78

use crate::app::*;
use crate::state::ui::ChromeIdle;
use gpui::Context;
use std::time::Instant;

/// 静置阈值（真壳 `const IDLE = 10000`）。
pub(crate) const CHROME_IDLE_MS: u128 = 10_000;
/// 收起/展开的落位窗口：AES-14 起不再用 220/240ms 的 easeOutCubic 定时补间，
/// 而是走墙面同一条弹簧（刚度 300 / 阻尼 34）。窗口沿用原来的 260/320/340ms，
/// 整条弹簧压缩进窗口（`motion::spring_fill`）：窗口末尾走到 99.4%，最后 0.6% 直接落位，
/// 肉眼不可见（早先按真实秒数取样，260ms 的 rail 只走到 94.6% 就被硬跳）。
const NAV_HIDE_MS: u32 = 320;
const SEARCH_HIDE_MS: u32 = 340;
const RAIL_MS: u32 = 260;

fn start_tween(
    slot: &mut Option<(Instant, f32, f32, u32)>,
    cur: f32,
    target: f32,
    now: Instant,
    dur: u32,
) {
    if (cur - target).abs() < 0.0005 {
        *slot = None;
        return;
    }
    if crate::motion::reduced_motion() {
        // AES-14：reduced-motion 下 chrome（侧栏/搜索药丸/左缘提示条）直接跳位，
        // 不走 220/240ms 补间；用 1ms 的同值补间把 cur 交给下一次 step_tween 落位。
        *slot = Some((now, target, target, 1));
        return;
    }
    if let Some((_, _, to, _)) = slot
        && (*to - target).abs() < 0.0005
    {
        return;
    }
    *slot = Some((now, cur, target, dur));
}

/// 推进一个补间；曲线用墙面同一条弹簧（`motion::spring_fill`），`dur` 是落位窗口，
/// 弹簧整条压缩在窗口内跑完。
fn step_tween(cur: &mut f32, slot: &mut Option<(Instant, f32, f32, u32)>, now: Instant) -> bool {
    let Some((start, from, to, dur)) = *slot else {
        return false;
    };
    let secs = now.saturating_duration_since(start).as_secs_f32();
    let t = (secs * 1000. / dur as f32).clamp(0., 1.);
    if t >= 1. {
        *cur = to;
        *slot = None;
        return true;
    }
    let e = crate::motion::spring_fill(t);
    *cur = from + (to - from) * e;
    true
}

type Rect = (f32, f32, f32, f32);
fn inside(rect: Rect, x: f32, y: f32, pad: f32) -> bool {
    let (rx, ry, rw, rh) = rect;
    x >= rx - pad && x <= rx + rw + pad && y >= ry - pad && y <= ry + rh + pad
}

impl AppState {
    fn chrome_sidebar_height(&self) -> f32 {
        let base = Self::sidebar_items();
        let order = self.sidebar_order_clean();
        let (mut top, mut bottom, mut bottom_has_fav) = (0usize, 0usize, false);
        for id in order.iter() {
            let Some((_, _, _, _)) = base.iter().find(|(i, _, _, _)| i == id) else {
                continue;
            };
            if !self.sidebar_module_on(id) || self.sidebar_hidden(id) {
                continue;
            }
            if Self::sidebar_is_top(id) {
                top += 1;
            } else {
                if *id == "favorites" && bottom > 0 {
                    bottom_has_fav = true;
                }
                bottom += 1;
            }
        }
        let group = |n: usize| {
            if n == 0 {
                0.
            } else {
                n as f32 * 32. + (n.saturating_sub(1)) as f32 * 2. + 4.
            }
        };
        group(top) + 8. + group(bottom) + if bottom_has_fav { 5. } else { 0. }
    }

    /// 当前帧侧栏 / 搜索药丸的命中矩形（随收起进度平移/收缩，与真壳 DOM rect 口径一致）。
    fn chrome_boxes(&self, vw: f32, vh: f32) -> (Rect, Rect) {
        let ci = self.ui.chrome_idle();
        let side_h = self.chrome_sidebar_height();
        // CSS translate(-140%, -50%)：宽 44px 的 140% = 61.6px
        let side_rect = (
            14. - 61.6 * ci.nav_hide,
            (vh - side_h) / 2.,
            44.,
            side_h.max(1.),
        );
        let w_exp = 520.0_f32.min(vw * 0.52);
        let t = ci.search_hide;
        let sw = w_exp + (80. - w_exp) * t;
        let sh = 42. + (12. - 42.) * t;
        let stop = 14. * (1. - t);
        let search_rect = ((vw - sw) / 2., stop, sw, sh);
        (side_rect, search_rect)
    }

    fn chrome_show_nav(ci: &mut ChromeIdle, now: Instant) -> bool {
        let mut changed = false;
        if ci.nav_idle {
            ci.nav_idle = false;
            start_tween(&mut ci.nav_anim, ci.nav_hide, 0., now, NAV_HIDE_MS);
            changed = true;
        }
        if ci.rail_hint {
            ci.rail_hint = false;
            changed = true;
        }
        changed
    }

    fn chrome_show_search(ci: &mut ChromeIdle, now: Instant) -> bool {
        if ci.search_idle {
            ci.search_idle = false;
            start_tween(&mut ci.search_anim, ci.search_hide, 0., now, SEARCH_HIDE_MS);
            return true;
        }
        false
    }

    /// 主 tick 每轮调用：推进动画 + 10s 静置计时。
    pub(crate) fn chrome_tick(&mut self) -> bool {
        let now = Instant::now();
        if !self.prefs.pack().poster() {
            let ci = self.ui.chrome_idle_mut();
            if ci.seen {
                *ci = ChromeIdle::default();
                return true;
            }
            return false;
        }
        let collapsed = !self.prefs.sidebar();
        let on_home = self.ui.page() == Page::Home;
        // 墙页 = 满幅页面（首页海报墙 / 节目页），侧栏在这些页面上默认收起
        let wall_page = on_home || self.ui.page() == Page::Show;
        let mut dirty = false;
        let ci = self.ui.chrome_idle_mut();
        if !ci.seen {
            ci.seen = true;
            ci.last_activity = Some(now);
        }
        dirty |= step_tween(&mut ci.nav_hide, &mut ci.nav_anim, now);
        dirty |= step_tween(&mut ci.search_hide, &mut ci.search_anim, now);
        dirty |= step_tween(&mut ci.rail_alpha, &mut ci.rail_anim, now);

        let fire = ci
            .last_activity
            .is_some_and(|t| now.duration_since(t).as_millis() >= CHROME_IDLE_MS);
        if fire {
            ci.last_activity = None;
            let nav_quiet = !ci.nav_hover && !collapsed;
            if nav_quiet && !ci.nav_idle {
                ci.nav_idle = true;
                start_tween(&mut ci.nav_anim, ci.nav_hide, 1., now, NAV_HIDE_MS);
                dirty = true;
            }
            if ci.nav_idle {
                let hint = nav_quiet && on_home;
                if ci.rail_hint != hint {
                    ci.rail_hint = hint;
                    dirty = true;
                }
            }
            if !ci.search_hover && !ci.search_idle {
                ci.search_idle = true;
                start_tween(&mut ci.search_anim, ci.search_hide, 1., now, SEARCH_HIDE_MS);
                dirty = true;
            }
        }
        // AES-07：墙页不再等 10s —— 指针不在左缘热区就立刻收起侧栏，
        // 免得浮动图标栏压住第一列瓦片与页面标题。键盘唤出后保留 10s（键盘可达性）。
        let key_hold = ci.nav_key_until.is_some_and(|t| now < t);
        if wall_page && !collapsed && !ci.nav_hover && !key_hold && !ci.nav_idle {
            ci.nav_idle = true;
            start_tween(&mut ci.nav_anim, ci.nav_hide, 1., now, NAV_HIDE_MS);
            dirty = true;
        }
        if ci.nav_idle && on_home && !collapsed && !ci.nav_hover && !ci.rail_hint {
            ci.rail_hint = true;
            dirty = true;
        }
        // 左缘提示条：只在首页且侧栏收起时亮；离开首页/侧栏重新展开时淡出
        if ci.rail_hint && (!ci.nav_idle || !on_home) {
            ci.rail_hint = false;
            dirty = true;
        }
        let rail_target = if ci.nav_idle && on_home && ci.rail_hint {
            1.
        } else {
            0.
        };
        let rail_anim_to = ci.rail_anim.map(|a| a.2).unwrap_or(ci.rail_alpha);
        if (ci.rail_alpha - rail_target).abs() > 0.001 && (rail_anim_to - rail_target).abs() > 0.001
        {
            start_tween(&mut ci.rail_anim, ci.rail_alpha, rail_target, now, RAIL_MS);
            dirty = true;
        }
        dirty
    }

    /// 指针移动：真壳 `onMove`。靠近左缘/侧栏/搜索条会唤醒并重置 10s 计时。
    pub(crate) fn chrome_pointer_move(
        &mut self,
        x: f32,
        y: f32,
        vw: f32,
        vh: f32,
        cx: &mut Context<Self>,
    ) {
        if !self.prefs.pack().poster() {
            return;
        }
        let now = Instant::now();
        let (side_rect, search_rect) = self.chrome_boxes(vw, vh);
        let on_home = self.ui.page() == Page::Home;
        let wall_page = on_home || self.ui.page() == Page::Show;
        let collapsed = !self.prefs.sidebar();
        let mut dirty = false;
        let ci = self.ui.chrome_idle_mut();
        if !ci.seen {
            ci.seen = true;
        }
        ci.last_activity = Some(now);
        // 指针一动就交还控制权：键盘唤出的保留期到此为止。
        ci.nav_key_until = None;
        let edge_rail = x <= 8. || (wall_page && !ci.nav_idle && x <= 24.);
        let on_side = inside(side_rect, x, y, 8.);
        let rail_shown = !ci.nav_idle;
        let want_rail = edge_rail || (on_side && (!wall_page || rail_shown));
        if !collapsed && want_rail {
            dirty |= Self::chrome_show_nav(ci, now);
            if !ci.nav_hover {
                ci.nav_hover = true;
                dirty = true;
            }
            ci.last_activity = Some(now);
        } else if ci.nav_hover {
            ci.nav_hover = false;
            dirty = true;
        }
        if inside(search_rect, x, y, 18.) {
            dirty |= Self::chrome_show_search(ci, now);
            if !ci.search_hover {
                ci.search_hover = true;
                dirty = true;
            }
            ci.last_activity = Some(now);
        } else if ci.search_hover {
            ci.search_hover = false;
            dirty = true;
        }
        if dirty {
            cx.notify();
        }
    }

    /// 指针按下：真壳 `pointerdown` 捕获阶段，边缘/侧栏/搜索条按下也会唤醒。
    pub(crate) fn chrome_pointer_down(
        &mut self,
        x: f32,
        y: f32,
        vw: f32,
        vh: f32,
        cx: &mut Context<Self>,
    ) {
        if !self.prefs.pack().poster() {
            return;
        }
        let now = Instant::now();
        let (side_rect, search_rect) = self.chrome_boxes(vw, vh);
        let on_home = self.ui.page() == Page::Home;
        let wall_page = on_home || self.ui.page() == Page::Show;
        let collapsed = !self.prefs.sidebar();
        let mut dirty = false;
        let ci = self.ui.chrome_idle_mut();
        ci.last_activity = Some(now);
        let rail_hit = x <= 8.
            || (wall_page && !ci.nav_idle && x <= 24.)
            || (inside(side_rect, x, y, 8.) && (!wall_page || !ci.nav_idle));
        if !collapsed && rail_hit {
            dirty |= Self::chrome_show_nav(ci, now);
            ci.nav_hover = true;
        }
        if inside(search_rect, x, y, 18.) {
            dirty |= Self::chrome_show_search(ci, now);
            ci.search_hover = true;
        }
        if dirty {
            cx.notify();
        }
    }

    /// 任意按键：真壳 `keydown` 捕获，唤醒侧栏与搜索条并重置计时。
    pub(crate) fn chrome_key_activity(&mut self, cx: &mut Context<Self>) {
        if !self.prefs.pack().poster() {
            return;
        }
        let now = Instant::now();
        let ci = self.ui.chrome_idle_mut();
        let a = Self::chrome_show_nav(ci, now);
        let b = Self::chrome_show_search(ci, now);
        ci.last_activity = Some(now);
        // 键盘唤出的侧栏在墙页上保留 10s（墙页默认收起，见 chrome_tick）
        ci.nav_key_until = Some(now + std::time::Duration::from_millis(CHROME_IDLE_MS as u64));
        if a || b {
            cx.notify();
        }
    }
}
