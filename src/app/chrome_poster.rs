//! 海报墙（`ct-pack-folia-poster`）专属外壳：
//! 浮在内容上的玻璃图标侧栏、顶部居中搜索药丸、底部 300px 药丸 / 悬停展开的 700px dock。
//! 逐条对应真壳 `themes/folia-poster.css` 的 281–345 / 541–554 段。

use crate::app::*;
use crate::data::clock;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::{
    Animation, AnimationExt, AnyElement, BoxShadow, Context, Div, FontWeight, MouseButton,
    TimedTransformation, Transformation, div, linear_color_stop, linear_gradient, point, px,
    relative, rgb, rgba,
};

const MONO: &str = crate::pages::MONO;
/// 阅读页顶栏高度与其渐变中段（真壳 `color-mix(82%) 56%`）。
const READER_TOP_H: f32 = 56.;
const READER_TOP_MID: f32 = 0.56;

fn glass_bg() -> gpui::Rgba {
    // 真壳 --folia-glass: rgba(18, 18, 20, .62) + backdrop-filter: blur(...)。
    // GPUI 0.3 没有背景模糊，纯 62% 透明会让亮海报的文字透出来糊在图标上；
    // 用约 90% 的深色底近似「模糊后的玻璃」，保住侧栏/搜索药丸/底栏的可读性。
    rgba(0x121214e6)
}

fn glass_line() -> gpui::Rgba {
    rgba(0xffffff1a)
}

/// 真壳底栏 `--ease`：`cubic-bezier(.22,.61,.36,1)`，用 easeOutCubic 近似（误差 < 0.03）。
fn dock_ease(t: f32) -> f32 {
    1. - (1. - t).powi(3)
}

/// 真壳 `@keyframes spin { to { transform: rotate(360deg) } }`（.8s linear infinite）：
/// GPUI 的 SVG timed transformation 在窗口侧连续旋转，不触发整页重绘。
fn spin_icon(size: f32, color: gpui::Rgba) -> gpui::Svg {
    icons::icon("spin", size, color).with_timed_transformation(TimedTransformation::rotation(
        std::time::Duration::from_millis(800),
        Transformation::default(),
    ))
}

impl AppState {
    /// 左侧 44px 玻璃图标栏：两组 `.nav`，无 brand、无文字、无添加 RSS。
    pub(crate) fn poster_sidebar(
        &self,
        _p: &Palette,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let base = Self::sidebar_items();
        let order = self.sidebar_order_clean();
        let mut top = div().flex().flex_col().gap(px(2.));
        let mut bottom = div().flex().flex_col().gap(px(2.));
        let mut bottom_any = false;
        for id in order.iter() {
            let Some((_, icon, label, page)) = base.iter().find(|(i, _, _, _)| i == id) else {
                continue;
            };
            if !self.sidebar_module_on(id) || self.sidebar_hidden(id) {
                continue;
            }
            // 真壳节目页属于播客库子页，但左侧玻璃栏不点亮任何项（参考 ref-folia-show）
            let active = self.nav_active(page) && self.ui.page() != Page::Show;
            let key = format!("poster-nav-{id}");
            let motion = self.rt.motion().clone();
            // 0→1 的 hover 渐变进度：同时驱动底色洗底、图标变色与右侧提示气泡
            let hv = motion.fade(&key);
            let base_fg = if active {
                rgb(0x111113)
            } else {
                rgba(0xf7f4ee99)
            };
            let target_fg = if active { rgb(0xfffaf1) } else { rgb(0xf4efe6) };
            let fg: gpui::Rgba = if active {
                base_fg
            } else {
                motion.hover_color(&key, base_fg, target_fg).into()
            };
            let mut row = div()
                .id(format!("poster-nav-{id}"))
                .relative()
                .size(px(32.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .when(active, |d| d.bg(rgb(0xf4efe6)))
                .when(!active, |d| {
                    d.child(motion.hover_wash(
                        key.clone(),
                        gpui::Hsla::from(rgba(0xffffff14)),
                        px(999.),
                    ))
                })
                .child(icons::icon(icon, 15., fg))
                .on_hover({
                    let motion = motion.clone();
                    let keep = key.clone();
                    move |on: &bool, _, app: &mut gpui::App| {
                        if *on && motion.clear_hover_prefix("poster-nav-", Some(&keep)) {
                            motion.advance(0.016);
                            motion.wake(app);
                        }
                    }
                })
                .on_click({
                    let page = *page;
                    let motion = motion.clone();
                    cx.listener(move |this, _, _, cx| {
                        if motion.clear_hover_prefix("poster-nav-", None) {
                            motion.advance(0.016);
                            this.drive_hover(cx);
                        }
                        this.go(page, cx);
                    })
                });
            if hv > 0.01 && !active {
                // 真壳 `button::after` 提示条：右侧 12px，translate -4px→0，140ms
                row = row.child(
                    div()
                        .absolute()
                        .top(px(3.5))
                        .left(px(48. + 4. * (1. - hv)))
                        .px(px(11.))
                        .py(px(7.))
                        .rounded(px(10.))
                        .border_1()
                        .border_color(rgba(0xffffff24))
                        .bg(rgba(0x0a0a0ceb))
                        .opacity(hv)
                        .text_size(px(11.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(rgb(0xf7f4ee))
                        .whitespace_nowrap()
                        .child(ui::tracked(label)),
                );
            }
            if Self::sidebar_is_top(id) {
                top = top.child(row);
            } else {
                // 真壳下半组里「收藏」前有一条 20×1 的分隔线（统计与回顾 / 收藏之间）
                if *id == "favorites" && bottom_any {
                    bottom = bottom.child(
                        div()
                            .w(px(20.))
                            .h(px(1.))
                            .mx(px(6.))
                            .my(px(2.))
                            .bg(rgba(0xffffff1a)),
                    );
                }
                bottom_any = true;
                bottom = bottom.child(row);
            }
        }
        let nav_style = |d: Div| {
            d.p(px(2.))
                .rounded(px(13.))
                .border_1()
                .border_color(glass_line())
                .bg(glass_bg())
        };
        let leave_motion = self.rt.motion().clone();
        div()
            .id("poster-sidebar")
            .flex()
            .flex_col()
            .items_center()
            .gap(px(8.))
            .on_hover(move |on: &bool, _, app: &mut gpui::App| {
                if !*on && leave_motion.clear_hover_prefix("poster-nav-", None) {
                    leave_motion.advance(0.016);
                    leave_motion.wake(app);
                }
            })
            .child(nav_style(top))
            .child(nav_style(bottom))
    }

    /// 顶部居中搜索药丸（520×42），固定在窗口顶 14px。
    pub(crate) fn poster_search_pill(
        &self,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let ci = self.ui.chrome_idle();
        let t = ci.search_hide;
        let w_rest = 520.0_f32.min(vw * 0.52);
        let w = w_rest + (80. - w_rest) * t;
        let h = 42. + (12. - 42.) * t;
        let top = 14. * (1. - t);
        let pad_l = 16. * (1. - t);
        let pad_r = 6. * (1. - t);
        let radius = if t > 0.5 { 16. } else { 999. };
        let content_a = (1. - t).clamp(0., 1.);
        let mut pill = div()
            .id("poster-search")
            .w(px(w))
            .h(px(h))
            .flex()
            .items_center()
            .gap(px(8. * (1. - t)))
            .pl(px(pad_l))
            .pr(px(pad_r))
            .rounded(px(radius))
            .border_1()
            .border_color(glass_line())
            .when(t >= 0.02, |d| d.border_t_0())
            .bg(glass_bg())
            .overflow_hidden()
            .opacity(1. - 0.2 * t)
            .when(ci.search_idle, |d| d.occlude());
        if !ci.search_idle {
            pill = pill
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| {
                    this.go(Page::Search, cx);
                }));
        }
        let body = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .w_full()
            .opacity(content_a)
            .child(icons::icon("search", 15., rgba(0xf7f4ee80)))
            .child(
                div()
                    .flex_1()
                    .text_size(px(13.5))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(p.muted)
                    .child("在播客和单集里搜索…"),
            )
            .child(
                div()
                    .size(px(32.))
                    .rounded_full()
                    .bg(rgba(0xffffff1a))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("chevron_right", 14., p.ink)),
            );
        pill = pill.child(body);
        if t > 0.01 {
            // 收起态 `::after`：居中 26×2 横线
            pill = pill.child(
                div()
                    .absolute()
                    .left(px((w - 26.) / 2.))
                    .top(px((h - 2.) / 2.))
                    .w(px(26.))
                    .h(px(2.))
                    .rounded_full()
                    .bg(rgba(0xffffff66))
                    .opacity(t),
            );
        }
        div()
            .absolute()
            .top(px(top))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child(pill)
            .into_any_element()
    }

    /// 海报墙顶栏：真壳 `themes/folia-poster.css` 的 `.topbar` —— 顶部 18px 感应条，
    /// 鼠标移入展开到 62px，右上角 40px 玻璃圆钮（主题选择 / 设置）从 -6px 淡入。
    /// 平时按钮不渲染（opacity 0 且不吃点击），和真壳一致。
    pub(crate) fn poster_topbar(
        &self,
        _p: &Palette,
        maximized: bool,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let opened = self.ui.poster_top_open() || self.ui.theme_pop_open();
        let shown = opened || self.ui.poster_top_shown();
        let top_gen = self.ui.poster_top_gen();
        let motion = self.rt.motion().clone();
        let btn = |id: &'static str, icon: &'static str| {
            let motion = motion.clone();
            div()
                .id(id)
                .relative()
                .size(px(40.))
                .rounded_full()
                .bg(rgba(0xffffff14))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .shadow(vec![BoxShadow {
                    color: rgba(0x0000003d).into(),
                    blur_radius: px(30.),
                    spread_radius: px(0.),
                    inset: false,
                    offset: point(px(0.), px(10.)),
                }])
                .child(motion.hover_wash(id, gpui::Hsla::from(rgba(0xffffff24)), px(999.)))
                .child(icons::icon(icon, 16., rgb(0xf7f4ee)))
        };
        // 桌面窗口的自绘窗口三键：按真壳桌面壳 `.win-ctl-app` 挂进 `.top-actions`
        // 末尾（主题 / 设置右侧），带 4px 外边距 + 10px 内边距 + 1px 分隔线；
        // 按钮 26×30、圆角 10、默认 60% 墨色透明，hover 提亮并加淡底，关闭键 hover 红底白字。
        // 顶栏未展开时 `.top-actions` 整体不渲染，三键随主题/设置一起淡入。
        let win_btn = |id: &'static str, icon: &'static str, close: bool| {
            let motion = motion.clone();
            let wash = if close {
                gpui::Hsla::from(crate::theme::tokens::mini_red())
            } else {
                gpui::Hsla::from(rgba(0xffffff24))
            };
            let (base, bright) = if close {
                (rgba(0xf7f4ee99), rgb(0xffffffff))
            } else {
                (rgba(0xf7f4ee99), rgba(0xf7f4eef5))
            };
            let col = gpui::Rgba::from(motion.hover_color(id, base, bright));
            div()
                .id(id)
                .relative()
                .flex_none()
                .w(px(26.))
                .h(px(30.))
                .rounded(px(10.))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(motion.hover_probe(id, id))
                .child(motion.hover_wash(id, wash, px(10.)))
                .child(icons::icon(icon, 15., col))
        };
        let mut strip = div()
            .id("poster-topbar")
            .absolute()
            .top(px(0.))
            .left(px(0.))
            .right(px(0.))
            .h(px(if opened { 62. } else { 18. }))
            .flex()
            .justify_end()
            // 透明感应条也要挡住下面瓦片的点击，否则点右上角会误开节目页
            .occlude()
            .on_hover(cx.listener(|this, on: &bool, _, cx| {
                if *on {
                    *this.ui.poster_top_open_mut() = true;
                    if !this.ui.poster_top_shown() {
                        *this.ui.poster_top_shown_mut() = true;
                        *this.ui.poster_top_gen_mut() += 1;
                    }
                    cx.notify();
                } else {
                    this.poster_top_hide(cx);
                }
            }));
        if shown {
            let actions = div()
                .absolute()
                .top(px(12.))
                .right(px(14.))
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    btn("poster-top-theme", "theme").on_click(cx.listener(|this, _, _, cx| {
                        let next = !this.ui.theme_pop_open();
                        *this.ui.theme_pop_open_mut() = next;
                        if next {
                            *this.ui.theme_pop_gen_mut() += 1;
                            *this.ui.poster_top_open_mut() = true;
                        }
                        cx.notify();
                    })),
                )
                .child(btn("poster-top-settings", "settings").on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.ui.theme_pop_open_mut() = false;
                        this.go(Page::Settings, cx);
                    },
                )))
                .child(
                    div()
                        .id("poster-win-ctl")
                        .ml(px(4.))
                        .pl(px(10.))
                        .h(px(30.))
                        .border_l_1()
                        .border_color(rgba(0xffffff1a))
                        .flex()
                        .items_center()
                        .gap(px(2.))
                        .child(
                            win_btn("poster-win-min", "win_min", false)
                                .on_click(cx.listener(|_, _, window, _| window.minimize_window())),
                        )
                        .child(
                            win_btn(
                                "poster-win-max",
                                if maximized { "win_restore" } else { "win_max" },
                                false,
                            )
                            .on_click(cx.listener(|_, _, window, _| window.zoom_window())),
                        )
                        .child(win_btn("poster-win-close", "x", true).on_click(cx.listener(
                            |this, _, _, cx| {
                                this.flush_store();
                                cx.quit();
                            },
                        ))),
                )
                .with_animation(
                    ("poster-top-actions", top_gen),
                    // 真壳 `.topbar .top-actions`：opacity / translateY(-6px→0) 240ms --ease
                    Animation::new(std::time::Duration::from_millis(240)),
                    move |el, t| {
                        let e = dock_ease(t);
                        let (o, dy) = if opened {
                            (e, 6. * (1. - e))
                        } else {
                            (1. - e, 6. * e)
                        };
                        el.opacity(o).top(px(12. - dy)).right(px(14.))
                    },
                );
            strip = strip.child(actions);
        }
        strip.into_any_element()
    }

    /// 收起海报墙顶栏右侧按钮组：真正卸载由 250ms 定时器完成（期间保留淡出层）。
    /// 主题弹层还开着时只记下悬停离开，等弹层关闭再走淡出（真壳 `.top-actions:focus-within`）。
    pub(crate) fn poster_top_hide(&mut self, cx: &mut Context<Self>) {
        *self.ui.poster_top_open_mut() = false;
        if self.ui.theme_pop_open() {
            cx.notify();
            return;
        }
        if !self.ui.poster_top_shown() {
            cx.notify();
            return;
        }
        *self.ui.poster_top_gen_mut() += 1;
        let top_gen = self.ui.poster_top_gen();
        cx.notify();
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(std::time::Duration::from_millis(250))
                .await;
            let _ = this.update(cx, |this, cx| {
                if !this.ui.poster_top_open()
                    && !this.ui.theme_pop_open()
                    && this.ui.poster_top_gen() == top_gen
                {
                    *this.ui.poster_top_shown_mut() = false;
                    cx.notify();
                }
            });
        })
        .detach();
    }

    /// 底部播放器（folia-poster）：阅读态 580px；普通页有封面固定 700px 常开；
    /// 无封面缩成 300px，悬停/聚焦展开到 340px，且只保留封面占位、标题与播放键。
    pub(crate) fn poster_dock(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> AnyElement {
        let on_reader = self.ui.page() == Page::Reader;
        let ep = self.current_episode().cloned();
        let playing = self.library.playing();
        let live = self.library.live();
        // 真壳 `body.buffering` 时播放按钮换成 `.playbtn .spin` 旋转圈
        let buffering = self
            .rt
            .audio()
            .shared
            .loading
            .load(std::sync::atomic::Ordering::Relaxed);
        let ratio = match ep.as_ref() {
            Some(ep) if !live => (self.library.elapsed() / ep.seconds.max(1) as f32).clamp(0., 1.),
            _ => 0.,
        };
        // 真壳 folia-poster 底部两层：
        // - 普通页静止态是独立的 300px 药丸 `.dockpill`（body:not(.player-open)），
        //   鼠标移入药丸 → 药丸淡出、700px `.dock` 淡入展开；移出 dock 再回到药丸。
        // - 阅读页 `body.player-open .dock` 没有药丸，固定 580px 展开。
        // - 无封面/无单集时 `.dock:has(.cover[hidden])` 收成 340px（悬停态）。
        let compact = !on_reader && ep.is_none() && !live;
        // 放大卡 peek 打开时收起 dock（只保留药丸），避免展开的 dock 遮挡 peek 操作条。
        let peek_block = !on_reader && self.ui.poster_peek().is_some();
        let open = self.ui.poster_dock_open() && !peek_block;
        let shown = self.ui.poster_dock_shown() && !peek_block;
        let dock_gen = self.ui.poster_dock_gen();
        let w = if on_reader {
            580.0_f32.min(vw - 32.)
        } else if compact {
            340.0_f32.min(vw - 32.)
        } else {
            700.0_f32.min(vw - 140.)
        };
        let ep_title = if live {
            let n = short(self.library.live_name(), 46);
            if n.is_empty() {
                "直播电台".to_string()
            } else {
                n
            }
        } else {
            ep.as_ref()
                .map(|e| short(&e.title, 46))
                .unwrap_or_else(|| "从剧集列表选一集".to_string())
        };
        let show_name = ep.as_ref().map(|e| e.show.clone()).unwrap_or_default();
        let show_date = ep.as_ref().map(|e| e.date.clone()).unwrap_or_default();
        let cover: AnyElement = if live {
            div()
                .size(px(46.))
                .flex_none()
                .rounded(px(13.))
                .bg(rgb(0x19191d))
                .border_1()
                .border_color(rgba(0xffffff14))
                .flex()
                .items_center()
                .justify_center()
                .child(icons::icon("radio", 18., p.accent))
                .into_any_element()
        } else {
            match ep.as_ref() {
                Some(e) => ui::cover(self.rt.art(), ui::initial_of(&e.show), 46., &e.slug, 13.)
                    .into_any_element(),
                None => div()
                    .size(px(46.))
                    .flex_none()
                    .rounded(px(13.))
                    .bg(rgb(0x141417))
                    .border_1()
                    .border_color(rgba(0xffffff14))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("waves", 18., rgba(0xf7f4ee55)))
                    .into_any_element(),
            }
        };
        let mut pill_layer: Option<AnyElement> = None;
        if !on_reader {
            let idle = ep.is_none() && !live;
            let pill_title = if idle {
                "还没有在播的单集".to_string()
            } else {
                ep_title.clone()
            };
            let pill_meta = if live {
                "RADIO · LIVE".to_string()
            } else if idle {
                "去播客库挑一集".to_string()
            } else {
                [show_name.as_str(), show_date.as_str()]
                    .into_iter()
                    .filter(|s| !s.is_empty())
                    .collect::<Vec<_>>()
                    .join(" · ")
            };
            let pill_cover: AnyElement = if live {
                div()
                    .size(px(36.))
                    .flex_none()
                    .rounded_full()
                    .bg(rgb(0x19191d))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("radio", 15., p.accent))
                    .into_any_element()
            } else {
                match ep.as_ref() {
                    Some(e) => match self.rt.art().bitmap(&e.slug) {
                        Some(pic) => div()
                            .size(px(36.))
                            .flex_none()
                            .rounded(px(18.))
                            .overflow_hidden()
                            .child(
                                gpui::img(pic)
                                    .object_fit(gpui::ObjectFit::Cover)
                                    .size_full()
                                    .rounded(px(18.)),
                            )
                            .into_any_element(),
                        None => {
                            ui::cover(self.rt.art(), ui::initial_of(&e.show), 36., &e.slug, 18.)
                                .into_any_element()
                        }
                    },
                    None => div()
                        .size(px(36.))
                        .flex_none()
                        .rounded_full()
                        .bg(gpui::linear_gradient(
                            135.,
                            gpui::linear_color_stop(rgba(0x3b2523ff), 0.),
                            gpui::linear_color_stop(rgba(0x171518ff), 1.),
                        ))
                        .border_1()
                        .border_color(rgba(0xffffff14))
                        .into_any_element(),
                }
            };
            let pill_play = div()
                .size(px(36.))
                .flex_none()
                .rounded_full()
                .border_1()
                .border_color(rgba(0xfe9d91ff))
                .bg(gpui::linear_gradient(
                    160.,
                    gpui::linear_color_stop(rgba(0xfe8b7cff), 0.),
                    gpui::linear_color_stop(rgba(0xfd5c47ff), 1.),
                ))
                .flex()
                .items_center()
                .justify_center()
                .shadow(vec![BoxShadow {
                    color: rgba(0xfd5c47b8).into(),
                    blur_radius: px(30.),
                    spread_radius: px(-14.),
                    inset: false,
                    offset: point(px(0.), px(14.)),
                }])
                .child(icons::icon(
                    if playing { "pause" } else { "play" },
                    15.,
                    rgb(0x14100f),
                ));
            let mut pfill = div().h_full().rounded_full().bg(p.accent);
            if ratio > 0. {
                pfill = pfill.w(relative(ratio));
            } else {
                pfill = pfill.w(px(0.));
            }
            let pill_el = div()
                .absolute()
                .bottom(px(16.))
                .left(px(0.))
                .right(px(0.))
                .flex()
                .justify_center()
                .child(
                    div()
                        .id("poster-pill")
                        .w(px(300.0_f32.min(vw - 32.)))
                        .px(px(14.))
                        .py(px(6.))
                        .flex()
                        .flex_col()
                        .gap(px(4.))
                        .rounded(px(25.))
                        .border_1()
                        .border_color(glass_line())
                        .bg(glass_bg())
                        .occlude()
                        .shadow(vec![
                            BoxShadow {
                                color: rgba(0x000000e6).into(),
                                blur_radius: px(40.),
                                spread_radius: px(-22.),
                                inset: false,
                                offset: point(px(0.), px(18.)),
                            },
                            BoxShadow {
                                color: rgba(0xfd5c471f).into(),
                                blur_radius: px(0.),
                                spread_radius: px(1.),
                                inset: true,
                                offset: point(px(0.), px(0.)),
                            },
                            BoxShadow {
                                color: rgba(0xffffff1a).into(),
                                blur_radius: px(0.),
                                spread_radius: px(0.),
                                inset: true,
                                offset: point(px(0.), px(1.)),
                            },
                        ])
                        .on_hover(cx.listener(|this, on: &bool, _, cx| {
                            if *on
                                && this.ui.poster_peek().is_none()
                                && !*this.ui.poster_dock_open_mut()
                            {
                                *this.ui.poster_dock_open_mut() = true;
                                *this.ui.poster_dock_shown_mut() = true;
                                *this.ui.poster_dock_gen_mut() += 1;
                                cx.notify();
                            }
                        }))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            if idle {
                                this.go(Page::Library, cx);
                            } else {
                                this.open_player(cx);
                            }
                        }))
                        .child(
                            div()
                                .h(px(36.))
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(pill_cover)
                                .child(
                                    div()
                                        .flex_1()
                                        .min_w(px(0.))
                                        .flex()
                                        .flex_col()
                                        .child(
                                            div()
                                                .text_size(px(12.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.ink)
                                                .overflow_hidden()
                                                .whitespace_nowrap()
                                                .text_ellipsis()
                                                .child(pill_title),
                                        )
                                        .child(
                                            div()
                                                .mt(px(2.))
                                                .font_family(MONO)
                                                .text_size(px(10.))
                                                .text_color(rgba(0xf7f4ee80))
                                                .overflow_hidden()
                                                .whitespace_nowrap()
                                                .text_ellipsis()
                                                .child(pill_meta),
                                        ),
                                )
                                .child(pill_play),
                        )
                        .child(
                            div()
                                .h(px(2.))
                                .w_full()
                                .rounded(px(2.))
                                .bg(rgba(0xffffff1a))
                                .overflow_hidden()
                                .child(pfill),
                        ),
                );
            // 药丸始终挂载（收起/展开重叠在同一层里交叉淡变）；每次开合用新的 gen 作为
            // 动画 id，避免同 id 已完成状态导致「收起瞬间出现 / 再次展开瞬间消失」。
            let pill_el = if dock_gen == 0 {
                pill_el.into_any_element()
            } else {
                pill_el
                    .with_animation(
                        ("poster-pill-fade", dock_gen),
                        Animation::new(std::time::Duration::from_millis(180)),
                        move |el, t| {
                            let e = dock_ease(t);
                            el.opacity(if open { 1. - e } else { e })
                        },
                    )
                    .into_any_element()
            };
            pill_layer = Some(pill_el);
        }
        // 收起稳定态只画药丸；展开/收起淡出期间同时挂载药丸与 dock 做交叉淡变。
        // 两种状态都用同一个 layer 包一层，保证药丸的 tree path 不变（动画状态不被重置）。
        if !on_reader && !shown {
            let mut layer = div().absolute().top(px(0.)).left(px(0.)).size_full();
            if let Some(pill_el) = pill_layer {
                layer = layer.child(pill_el);
            }
            return layer.into_any_element();
        }
        let cur = self.library.elapsed();
        let total = ep.as_ref().map(|e| e.seconds).unwrap_or(0);
        // 真壳 `body.player-open .dock`：按钮行在上，进度条在底部；未开字幕模块时
        // `#dockModeBtn/#dockLangBtn` 被 `body.subs-off` 隐藏，只留速度与更多。
        let motion = self.rt.motion();
        // 真壳非阅读态底栏控件入场：opacity/translate 120ms cubic-bezier(.22,.61,.36,1)，
        // pmeta 延迟 0、切集/快进 18ms、quick 36ms、tools 54ms；收起时随整块 180ms 淡出。
        let step_in = |id: &'static str, delay_ms: f32, child: AnyElement| -> AnyElement {
            if on_reader || !open {
                return child;
            }
            let total = 120. + delay_ms;
            div()
                .flex()
                .relative()
                .child(child)
                .with_animation(
                    (id, dock_gen),
                    Animation::new(std::time::Duration::from_millis(total as u64)),
                    move |el, t| {
                        let u = ((t * total - delay_ms) / 120.).clamp(0., 1.);
                        let e = dock_ease(u);
                        el.opacity(e).top(px(5. * (1. - e)))
                    },
                )
                .into_any_element()
        };
        let epstep = |id: &'static str, icon: &'static str| {
            let col = gpui::Rgba::from(motion.hover_color(id, rgba(0xf7f4ee6b), p.ink));
            div()
                .id(id)
                .relative()
                .size(px(28.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(rgba(0xffffff0d)))
                .child(motion.hover_probe(id, id))
                .child(icons::icon(icon, 14., col))
        };
        let skip_btn = |id: &'static str, label: &'static str| {
            div()
                .id(id)
                .size(px(34.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .font_family(MONO)
                .text_size(px(11.))
                .font_weight(FontWeight::MEDIUM)
                .text_color(rgba(0xf7f4ee80))
                .hover(|s| s.bg(rgba(0xffffff0f)).text_color(rgba(0xf7f4eeff)))
                .child(label)
        };
        let quick_btn = |id: &'static str, label: &str, on: bool| {
            let (fg, bg) = if on {
                (p.accent, rgba(0xfd5c4724))
            } else {
                (p.ink, rgba(0xffffff12))
            };
            div()
                .id(id)
                .h(px(28.))
                .px(px(9.))
                .rounded_full()
                .bg(bg)
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .text_size(px(11.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(fg)
                .hover(|s| s.bg(rgba(0xffffff1a)).text_color(rgba(0xf7f4eeff)))
                .child(label.to_string())
        };
        let mut quick = div()
            .flex()
            .items_center()
            .gap(px(0.))
            .p(px(2.))
            .rounded_full()
            .border_1()
            .border_color(rgba(0xffffff0b))
            .bg(rgba(0xffffff0b));
        if self.module_on("transcript") {
            let word_label = if self.prefs.word_mode() {
                "逐词"
            } else {
                "逐句"
            };
            quick = quick.child(
                quick_btn("poster-mode", word_label, !self.prefs.word_mode()).on_click(
                    cx.listener(|this, _, _, cx| {
                        *this.prefs.word_mode_mut() = !this.prefs.word_mode();
                        this.save();
                        cx.notify();
                    }),
                ),
            );
        }
        quick = quick.child(
            quick_btn(
                "poster-rate",
                &crate::app::speed_label(self.prefs.speed()),
                false,
            )
            .on_click(cx.listener(|this, _, _, cx| {
                const RATES: [f32; 6] = [1., 1.25, 1.5, 1.75, 2., 0.75];
                let at = RATES
                    .iter()
                    .position(|r| (this.prefs.speed() - r).abs() < 0.01);
                *this.prefs.speed_mut() = RATES[(at.map(|i| i + 1).unwrap_or(0)) % RATES.len()];
                this.save();
                cx.notify();
            })),
        );
        if self.module_on("transcript") {
            let lang_label = if self.prefs.bilingual() {
                "双语"
            } else if self.prefs.lang() == crate::store::LangMode::Zh {
                "中文"
            } else {
                "EN"
            };
            quick = quick.child(
                quick_btn("poster-lang", lang_label, self.prefs.bilingual()).on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                        this.save();
                        cx.notify();
                    },
                )),
            );
        }
        let time_col = |text: String, end: bool| {
            div()
                .w(px(38.))
                .font_family(MONO)
                .text_size(px(11.))
                .font_weight(FontWeight::MEDIUM)
                .text_color(rgba(0xf7f4ee75))
                .when(end, |d| d.flex().justify_end())
                .child(text)
        };
        let pbar: AnyElement = if live {
            // body.live-stream：隐藏 seek/已播填充/总时长与切集/快进，只留当前时间与 LIVE。
            div()
                .mx(px(2.))
                .mt(px(12.))
                .flex()
                .items_center()
                .gap(px(10.))
                .child(time_col(clock(cur), false))
                .child(div().flex_1())
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(5.))
                        .text_size(px(11.))
                        .text_color(p.accent)
                        .child(div().size(px(6.)).rounded_full().bg(p.accent))
                        .child("LIVE"),
                )
                .into_any_element()
        } else {
            let knob_shadow = vec![
                BoxShadow {
                    color: rgba(0x00000059).into(),
                    blur_radius: px(0.),
                    spread_radius: px(1.),
                    inset: false,
                    offset: point(px(0.), px(0.)),
                },
                BoxShadow {
                    color: rgba(0xfd5c478c).into(),
                    blur_radius: px(12.),
                    spread_radius: px(0.),
                    inset: false,
                    offset: point(px(0.), px(0.)),
                },
            ];
            div()
                .mx(px(2.))
                .mt(px(12.))
                .flex()
                .items_center()
                .gap(px(10.))
                .child(time_col(clock(cur), false))
                .child(
                    // 真壳 `.track` 里叠透明 range；这里用同一套 scrub 流程：按下/拖动只动
                    // UI 位置，松手才真 seek 音频。
                    div()
                        .id("poster-seek")
                        .relative()
                        .flex_1()
                        .h(px(18.))
                        .flex()
                        .items_center()
                        .cursor_pointer()
                        .track_scroll(self.ui.seek_track())
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                                if !this.library.live() {
                                    this.scrub_from_x(f32::from(ev.position.x));
                                    cx.notify();
                                }
                            }),
                        )
                        .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, _, cx| {
                            if ev.pressed_button == Some(MouseButton::Left) && !this.library.live()
                            {
                                this.scrub_from_x(f32::from(ev.position.x));
                                cx.notify();
                            }
                        }))
                        .on_mouse_up(
                            MouseButton::Left,
                            cx.listener(|this, _, _, cx| {
                                this.scrub_end();
                                cx.notify();
                            }),
                        )
                        .child(
                            div()
                                .relative()
                                .w_full()
                                .h(px(4.))
                                .rounded_full()
                                .bg(rgba(0xffffff1a))
                                .child(
                                    div()
                                        .relative()
                                        .h_full()
                                        .w(relative(ratio.max(0.0001)))
                                        .min_w(px(0.))
                                        .rounded_full()
                                        .bg(gpui::linear_gradient(
                                            90.,
                                            gpui::linear_color_stop(rgba(0xfea094ff), 0.),
                                            gpui::linear_color_stop(rgba(0xfd5c47ff), 1.),
                                        ))
                                        .child(
                                            div()
                                                .absolute()
                                                .top(px(-1.5))
                                                .right(px(-3.5))
                                                .size(px(7.))
                                                .rounded_full()
                                                .bg(rgb(0xffffffff))
                                                .shadow(knob_shadow),
                                        ),
                                ),
                        ),
                )
                .child(time_col(clock(total as f32), true))
                .into_any_element()
        };
        let mut info = div().flex_1().min_w(px(0.)).flex().flex_col().child(
            div()
                .text_size(px(15.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .overflow_hidden()
                .whitespace_nowrap()
                .text_ellipsis()
                .child(ep_title),
        );
        if !compact && live {
            let meta = div()
                .mt(px(3.))
                .text_size(px(11.))
                .text_color(rgba(0xf7f4ee80))
                .overflow_hidden()
                .whitespace_nowrap()
                .child("RADIO · LIVE")
                .into_any_element();
            info = info.child(step_in("poster-dock-meta", 0., meta));
        } else if !compact && ep.is_some() {
            let meta = div()
                .mt(px(3.))
                .flex()
                .items_center()
                .gap(px(8.))
                .text_size(px(11.))
                .overflow_hidden()
                .whitespace_nowrap()
                .child(div().text_color(rgba(0xf7f4ee80)).child(show_name))
                .child(div().text_color(rgba(0xf7f4ee33)).child("·"))
                .child(div().text_color(rgba(0xf7f4ee80)).child(show_date))
                .into_any_element();
            info = info.child(step_in("poster-dock-meta", 0., meta));
        }
        let mut controls = div().flex().items_center().gap(px(6.));
        if !live && !compact {
            let left = div()
                .flex()
                .items_center()
                .gap(px(6.))
                .child(epstep("poster-prev", "skip_prev").on_click(cx.listener(
                    |this, _, _, cx| {
                        this.prev_episode();
                        cx.notify();
                    },
                )))
                .child(
                    skip_btn("poster-back15", "−15″").on_click(cx.listener(|this, _, _, cx| {
                        this.skip_by(-15.);
                        cx.notify();
                    })),
                )
                .into_any_element();
            controls = controls.child(step_in("poster-dock-left", 18., left));
        }
        let play_inner: AnyElement = if buffering && playing {
            // 真壳 `.playbtn.buffering .spin`：17px 圆环 + 顶部高亮弧，.8s 线性无限旋转
            div()
                .size(px(17.))
                .flex()
                .items_center()
                .justify_center()
                .child(spin_icon(17., rgb(0x101013)))
                .into_any_element()
        } else {
            icons::icon(if playing { "pause" } else { "play" }, 16., rgb(0x101013))
                .into_any_element()
        };
        controls = controls.child(
            div()
                .id("poster-play")
                .size(px(44.))
                .rounded_full()
                .bg(rgb(0xf4efe6))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(rgb(0xf0ebe2)))
                .shadow(vec![
                    BoxShadow {
                        color: rgba(0x000000e6).into(),
                        blur_radius: px(24.),
                        spread_radius: px(-10.),
                        inset: false,
                        offset: point(px(0.), px(10.)),
                    },
                    BoxShadow {
                        color: rgba(0xffffffff).into(),
                        blur_radius: px(0.),
                        spread_radius: px(0.),
                        inset: true,
                        offset: point(px(0.), px(1.)),
                    },
                ])
                .child(play_inner)
                .on_click(cx.listener(move |this, _, _, cx| {
                    if compact {
                        this.go(Page::Library, cx);
                    } else {
                        this.toggle_play();
                        cx.notify();
                    }
                })),
        );
        if !live && !compact {
            let right = div()
                .flex()
                .items_center()
                .gap(px(6.))
                .child(
                    skip_btn("poster-fwd30", "+30″").on_click(cx.listener(|this, _, _, cx| {
                        this.skip_by(30.);
                        cx.notify();
                    })),
                )
                .child(epstep("poster-next", "skip_next").on_click(cx.listener(
                    |this, _, _, cx| {
                        this.next_episode();
                        cx.notify();
                    },
                )))
                .into_any_element();
            controls = controls.child(step_in("poster-dock-right", 18., right));
        }
        // 底栏（药丸/展开 dock）的封面与标题区：点击进入字幕页（阅读页）。
        let opens_reader = !on_reader && (ep.is_some() || live);
        let mut head = div()
            .id("poster-dock-open")
            .flex()
            .items_center()
            .gap(px(12.))
            .flex_1()
            .min_w(px(0.))
            .child(cover)
            .child(info);
        if !on_reader && compact {
            head = head
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| {
                    cx.stop_propagation();
                    this.go(Page::Library, cx);
                }));
        } else if opens_reader {
            head = head
                .cursor_pointer()
                .on_click(cx.listener(|this, _, _, cx| {
                    cx.stop_propagation();
                    this.open_player(cx);
                }));
        }
        let mut dock = div()
            .flex()
            .items_center()
            .gap(px(12.))
            .child(head)
            .child(controls);
        if !compact {
            dock = dock.child(step_in("poster-dock-quick", 36., quick.into_any_element()));
            let tools = div()
                .id("poster-tools")
                .size(px(34.))
                .rounded_full()
                .bg(rgba(0xffffff0b))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .text_color(rgba(0xf7f4ee85))
                .hover(|s| s.bg(rgba(0xffffff17)).text_color(rgba(0xf7f4eeff)))
                .child(icons::icon("more", 14., rgba(0xf7f4ee85)))
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = Some(Sheet::Tools);
                    cx.notify();
                }))
                .into_any_element();
            dock = dock.child(step_in("poster-dock-tools", 54., tools));
        }
        let dock_el = div()
            .absolute()
            .bottom(px(20.))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child({
                let mut card = div()
                    .id("poster-dock-full")
                    .w(px(w))
                    .px(px(16.))
                    .pt(px(14.))
                    .pb(px(12.))
                    .flex()
                    .flex_col()
                    .rounded(px(26.))
                    .border_1()
                    .border_color(glass_line())
                    .bg(glass_bg())
                    .overflow_hidden()
                    // 真壳 dock 是覆盖页面的实体层：整块拦截点击，不能漏给下面的逐句。
                    .occlude()
                    .shadow(vec![
                        BoxShadow {
                            color: rgba(0x000000eb).into(),
                            blur_radius: px(70.),
                            spread_radius: px(-28.),
                            inset: false,
                            offset: point(px(0.), px(26.)),
                        },
                        BoxShadow {
                            color: rgba(0x00000042).into(),
                            blur_radius: px(10.),
                            spread_radius: px(0.),
                            inset: false,
                            offset: point(px(0.), px(2.)),
                        },
                        BoxShadow {
                            color: rgba(0xffffff17).into(),
                            blur_radius: px(0.),
                            spread_radius: px(0.),
                            inset: true,
                            offset: point(px(0.), px(1.)),
                        },
                    ])
                    .child(dock);
                if ep.is_some() || live {
                    card = card.child(pbar);
                }
                if !on_reader {
                    card = card.on_hover(cx.listener(|this, on: &bool, _, cx| {
                        if !*on && *this.ui.poster_dock_open_mut() {
                            *this.ui.poster_dock_open_mut() = false;
                            *this.ui.poster_dock_gen_mut() += 1;
                            let dock_gen = this.ui.poster_dock_gen();
                            cx.notify();
                            // 收起动画 180ms：结束后再卸载 dock，期间药丸已同步淡入。
                            cx.spawn(async move |this, cx| {
                                cx.background_executor()
                                    .timer(std::time::Duration::from_millis(200))
                                    .await;
                                let _ = this.update(cx, |this, cx| {
                                    if !this.ui.poster_dock_open()
                                        && this.ui.poster_dock_gen() == dock_gen
                                    {
                                        *this.ui.poster_dock_shown_mut() = false;
                                        cx.notify();
                                    }
                                });
                            })
                            .detach();
                        }
                    }));
                }
                card
            });
        if on_reader {
            // 阅读页固定 580px 常开：保留入场淡入即可。
            let dock_el = dock_el.with_animation(
                ("poster-dock-fade-reader", self.ui.page_gen()),
                Animation::new(std::time::Duration::from_millis(180)),
                move |el, t| el.opacity(dock_ease(t)).bottom(px(20.)),
            );
            return dock_el.into_any_element();
        }
        // 非阅读态：180ms 交叉淡变 + 2px 上浮（真壳 .dock.is-open translateY(-2px)）。
        // 展开/收起都以 gen 作为动画 id，保证每次切换都从 0 重新开始且两个方向都平滑。
        let dock_el = dock_el.with_animation(
            ("poster-dock-fade", dock_gen),
            Animation::new(std::time::Duration::from_millis(180)),
            move |el, t| {
                let e = dock_ease(t);
                let (o, bottom) = if open {
                    (e, 20. + 2. * e)
                } else {
                    (1. - e, 22. - 2. * e)
                };
                el.opacity(o).bottom(px(bottom))
            },
        );
        let mut layer = div().absolute().top(px(0.)).left(px(0.)).size_full();
        if let Some(pill_el) = pill_layer {
            layer = layer.child(pill_el);
        }
        layer.child(dock_el).into_any_element()
    }

    /// 海报墙阅读页顶栏（真壳 `#readerTop.reader-top-actions`）：
    /// fixed 左/右 clamp(18px,3vw,48px)、top 15、h56、下边框 line2、玻璃黑底；
    /// 左组「← 主页 / 剧集 / 笔记 / 精听」，右组「◉ 精听刚才 + 当前节目名」。
    /// 真壳 `.reader-top-actions` 是 position:fixed，不能跟着正文滚走。
    pub(crate) fn poster_reader_top(
        &self,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let side = (vw * 0.03).clamp(18., 48.);
        let split_y = READER_TOP_H * READER_TOP_MID;
        let edge = rgba(0xffffff24);
        let open_series = self.ui.reader_series_open();
        let open_notes = self.ui.reader_notes_open();
        let series_rev = self.ui.reader_series_anim();
        let notes_rev = self.ui.reader_notes_anim();
        let pill = |id: &'static str, label: &'static str, on: bool| {
            div()
                .id(id)
                .relative()
                .h(px(30.))
                .px(px(12.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(999.))
                .border_1()
                .border_color(edge)
                .bg(rgba(0x00000000))
                .occlude()
                .text_size(px(11.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .cursor_pointer()
                .hover(|s| s.border_color(rgba(0xffffff42)).bg(rgba(0xffffff0f)))
                .when(on, |s| {
                    s.text_color(rgb(0xfd5c47))
                        .border_color(rgba(0xfd5c478c))
                        .bg(rgba(0xfd5c4714))
                })
                .child(label)
        };
        let mut left = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                pill("poster-rd-back", "← 主页", false).on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Home;
                    cx.notify();
                })),
            )
            .child(
                pill("poster-rd-series", "剧集", open_series).on_click(cx.listener(
                    |this, _, _, cx| {
                        let v = !this.ui.reader_series_open();
                        *this.ui.reader_series_open_mut() = v;
                        *this.ui.reader_series_anim_mut() += 1;
                        cx.notify();
                    },
                )),
            )
            .child(
                pill("poster-rd-notes", "笔记", open_notes).on_click(cx.listener(
                    |this, _, _, cx| {
                        let v = !this.ui.reader_notes_open();
                        *this.ui.reader_notes_open_mut() = v;
                        *this.ui.reader_notes_anim_mut() += 1;
                        cx.notify();
                    },
                )),
            );
        if self.library.intensive_collapsed() {
            left = left.child(pill("poster-rd-sharp", "精听", false).on_click(cx.listener(
                |this, _, _, cx| {
                    this.toggle_intensive(cx);
                },
            )));
        }
        let show_name = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_default();
        let mut right = div().flex().items_center().gap(px(8.)).child(
            pill("poster-rd-clipnow", "◉ 精听刚才", false).on_click(cx.listener(
                |this, _, _, cx| {
                    this.clip_now_click(15, cx);
                },
            )),
        );
        // 真壳 @media(max-width:1320px)：阅读页隐藏右上节目名药丸，给侧栏让位。
        if vw > 1320. {
            right = right.child(
                div()
                    .max_w(px(vw * 0.42))
                    .overflow_hidden()
                    .whitespace_nowrap()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(rgba(0xf7f4ee8c))
                    .child(ui::tracked(&show_name)),
            );
        }
        let bar = div()
            .relative()
            .flex_1()
            .min_w(px(0.))
            .h_full()
            .px(px(14.))
            .flex()
            .items_center()
            .justify_between()
            // 真壳 `body.player-open .reader-top-actions`：
            // linear-gradient(player-bg 0%, color-mix(82%) 56%, transparent 100%)、无下边框。
            // 两段线性层精确还原 0/56/100 三档 alpha；容器不 occlude，按钮以外的区域
            // 保持真壳 `pointer-events:none`，正文逐句仍可点击。
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .right(px(0.))
                    .h(px(split_y))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(rgba(0x070708ff), 0.),
                        gpui::linear_color_stop(rgba(0x070708d2), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top(px(split_y))
                    .left(px(0.))
                    .right(px(0.))
                    .bottom(px(0.))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(rgba(0x070708d2), 0.),
                        gpui::linear_color_stop(rgba(0x07070800), 1.),
                    )),
            )
            .child(left)
            .child(right)
            .into_any_element();
        let mut inner = bar;
        if series_rev > 0 {
            inner = div()
                .flex()
                .w_full()
                .h_full()
                .child(inner)
                .with_animation(
                    ("poster-top-left", series_rev),
                    Animation::new(std::time::Duration::from_millis(240))
                        .with_easing(gpui::ease_out_quint()),
                    move |el, t| {
                        let w = if open_series {
                            220. * t
                        } else {
                            220. * (1. - t)
                        };
                        el.pl(px(w))
                    },
                )
                .into_any_element();
        }
        if notes_rev > 0 {
            inner = div()
                .flex()
                .w_full()
                .h_full()
                .child(inner)
                .with_animation(
                    ("poster-top-right", notes_rev),
                    Animation::new(std::time::Duration::from_millis(240))
                        .with_easing(gpui::ease_out_quint()),
                    move |el, t| {
                        let w = if open_notes {
                            250. * t
                        } else {
                            250. * (1. - t)
                        };
                        el.pr(px(w))
                    },
                )
                .into_any_element();
        }
        div()
            .absolute()
            .top(px(15.))
            .left(px(side))
            .right(px(side))
            .h(px(READER_TOP_H))
            .flex()
            .child(inner)
            .into_any_element()
    }

    /// 真壳 `.folia-locate`：首页右下角「正在播放」悬浮胶囊（三根跳动柱 + 文字；aria 才是定位到正在播放）。
    /// 点击把在播瓦片滑回视口中央并闪一圈；位置固定 right 24 / bottom 104，不占 dock。
    pub(crate) fn poster_locate_btn(&self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let motion = self.rt.motion().clone();
        let mut bars = div().flex().items_end().gap(px(2.)).h(px(14.));
        for (i, (h, delay)) in [(7., 0.0f32), (13., 0.16), (9., 0.42)]
            .into_iter()
            .enumerate()
        {
            let phase = delay / 0.9 * std::f32::consts::TAU;
            bars = bars.child(
                div()
                    .w(px(2.))
                    .h(px(h))
                    .rounded(px(1.))
                    .bg(rgb(0xf7f4ee))
                    .with_animation(
                        ("poster-locate-bar", i),
                        Animation::new(std::time::Duration::from_millis(900)).repeat_synced(),
                        move |el, t| {
                            let w = 0.5
                                + 0.5
                                    * (t * std::f32::consts::TAU + phase
                                        - std::f32::consts::FRAC_PI_2)
                                        .sin();
                            let k = 0.55 + 0.45 * w;
                            el.h(px(h * k)).opacity(0.55 + 0.45 * w)
                        },
                    ),
            );
        }
        let btn = div()
            .id("poster-locate")
            .relative()
            .w_full()
            .h_full()
            .pl(px(12.))
            .pr(px(16.))
            .rounded_full()
            .border_1()
            .border_color(rgba(0xffffff24))
            .bg(rgba(0x0a0a0ce0))
            .flex()
            .items_center()
            .gap(px(9.))
            .cursor_pointer()
            .shadow(vec![BoxShadow {
                color: rgba(0x00000085).into(),
                blur_radius: px(38.),
                spread_radius: px(0.),
                inset: false,
                offset: point(px(0.), px(16.)),
            }])
            .text_size(px(12.))
            .line_height(px(12.))
            .font_weight(FontWeight::BOLD)
            .text_color(rgb(0xf7f4ee))
            .child(motion.hover_wash("poster-locate-wash", gpui::Hsla::from(p.accent), px(999.)))
            .child(bars)
            .child("正在播放")
            .on_click(cx.listener(|this, _, window, cx| {
                cx.stop_propagation();
                this.poster_locate_playing(window, cx);
            }))
            .with_animation(
                ("poster-locate-in", self.ui.page_gen()),
                Animation::new(std::time::Duration::from_millis(260))
                    .with_easing(gpui::ease_out_quint()),
                |el, t| el.opacity(t).top(px(8. * (1. - t))),
            );
        div()
            .absolute()
            .right(px(24.))
            .bottom(px(104.))
            // 真壳高度 42、宽度随内容（padding 0 12/16 + 三柱 10 + gap 9 + 12px 四字 ≈ 98）
            .w(px(101.))
            .h(px(42.))
            .occlude()
            .child(btn)
            .into_any_element()
    }

    /// 打开封面全屏舞台：换一个代次，让入场动画每次都完整重播。
    pub(crate) fn poster_stage_open(&mut self, slug: String, cx: &mut Context<Self>) {
        *self.ui.poster_cover_stage_gen_mut() += 1;
        *self.ui.poster_cover_stage_close_mut() = None;
        *self.ui.poster_cover_stage_mut() = Some(slug);
        cx.notify();
    }

    /// 关闭封面全屏舞台：保留 180ms 淡出层，结束定时器再真正卸载。
    pub(crate) fn poster_stage_close(&mut self, cx: &mut Context<Self>) {
        let Some(slug) = self.ui.poster_cover_stage_mut().take() else {
            return;
        };
        let stage_gen = self.ui.poster_cover_stage_gen();
        *self.ui.poster_cover_stage_close_mut() =
            Some((slug, std::time::Instant::now(), stage_gen));
        cx.notify();
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(std::time::Duration::from_millis(220))
                .await;
            let _ = this.update(cx, |this, cx| {
                if matches!(this.ui.poster_cover_stage_close(), Some((_, _, g)) if *g == stage_gen)
                {
                    *this.ui.poster_cover_stage_close_mut() = None;
                    cx.notify();
                }
            });
        })
        .detach();
    }

    /// 封面全屏舞台（真壳 `#coverStage`）：整窗铺满封面 + 左下标题区 + 右上关闭。
    /// 由首页点选放大卡的「全屏」按钮打开；点背景、关闭按钮或 Esc 关闭。
    pub(crate) fn poster_cover_stage_layer(
        &self,
        p: &Palette,
        vw: f32,
        vh: f32,
        cx: &mut Context<Self>,
    ) -> Option<AnyElement> {
        let (slug, closing, stage_gen, close_t0) = if let Some(s) = self.ui.poster_cover_stage() {
            (s.to_string(), false, self.ui.poster_cover_stage_gen(), None)
        } else if let Some((s, t0, g)) = self.ui.poster_cover_stage_close().cloned() {
            // 淡出期间继续画最后一帧；超过 220ms 由定时器卸载，兜底这里也不再返回。
            if t0.elapsed().as_secs_f32() > 0.24 {
                return None;
            }
            (s, true, g, Some(t0))
        } else {
            return None;
        };
        let show = self
            .library
            .catalog()
            .shows
            .iter()
            .cloned()
            .chain(self.library.custom().iter().map(|c| c.as_show()))
            .find(|s| s.slug == slug)?;
        let playing_this = !self.library.live()
            && self
                .current_episode()
                .map(|e| e.slug == slug)
                .unwrap_or(false);
        let kicker = if playing_this {
            "正在播放"
        } else {
            "节目封面"
        };
        let ep_title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        let h2 = if playing_this && !ep_title.is_empty() {
            ep_title
        } else {
            show.name.clone()
        };
        let sub = if playing_this {
            show.name.clone()
        } else {
            let cats: Vec<String> = show.categories.iter().take(2).cloned().collect();
            if cats.is_empty() {
                format!("{} 集", show.episodes)
            } else {
                format!("{} · {} 集", cats.join(" · "), show.episodes)
            }
        };
        // 真壳 cover-stage.lyric-on：在播且有文字稿时底部换歌词，左上标题区缩成小字
        let lyric = if playing_this {
            self.poster_lyric_box(p, (vw * 0.0235).clamp(20., 34.), true)
        } else {
            None
        };
        let has_lyric = lyric.is_some();
        let copy_left = (vw * 0.04).clamp(24., 56.);
        let copy_right = (vw * 0.04).clamp(24., 56.);
        let h2_size = if has_lyric {
            (vw * 0.019).clamp(17., 28.)
        } else {
            (vw * 0.04).clamp(30., 64.)
        };
        let h2_lh = if has_lyric {
            h2_size * 1.04
        } else {
            h2_size * 0.98
        };
        let motion = self.rt.motion().clone();
        let mut layer = div()
            .id("poster-cover-stage")
            .absolute()
            .left(px(0.))
            .top(px(0.))
            .w(px(vw))
            .h(px(vh))
            .overflow_hidden()
            .occlude()
            .bg(rgb(0x040406))
            .on_click(cx.listener(|this, _, _, cx| {
                cx.stop_propagation();
                this.poster_stage_close(cx);
            }))
            .child(
                div()
                    .absolute()
                    .left(px(0.))
                    .top(px(0.))
                    .child(ui::cover_box(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        vw,
                        vh,
                        &show.slug,
                        0.,
                    )),
            )
            .child(
                div()
                    .absolute()
                    .left(px(0.))
                    .right(px(0.))
                    .bottom(px(0.))
                    .h(px(vh * 0.62))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x00000000), 0.),
                        linear_color_stop(rgba(0x000000d9), 1.),
                    )),
            );
        let copy = if has_lyric {
            div()
                .absolute()
                .left(px(copy_left))
                .top(px((vh * 0.03).clamp(20., 34.)))
                .max_w(px(540.0_f32.min(vw * 0.56)))
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(11.))
                        .line_height(px(11.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.accent)
                        .child(ui::tracked(kicker)),
                )
                .child(
                    div()
                        .mt(px(6.))
                        .text_size(px(h2_size))
                        .line_height(px(h2_lh))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(rgb(0xf7f4ee))
                        .child(h2),
                )
                .child(
                    div()
                        .mt(px(6.))
                        .text_size(px(11.))
                        .line_height(px(15.4))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(rgba(0xf7f4ee8f))
                        .child(sub),
                )
        } else {
            div()
                .absolute()
                .left(px(copy_left))
                .right(px(copy_right))
                .bottom(px((vh * 0.06).clamp(26., 64.)))
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(11.))
                        .line_height(px(11.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.accent)
                        .child(ui::tracked(kicker)),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .max_w(px(vw * 0.76))
                        .text_size(px(h2_size))
                        .line_height(px(h2_lh))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(rgb(0xf7f4ee))
                        .child(h2),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .text_size(px(12.))
                        .line_height(px(16.8))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(rgba(0xf7f4ee8f))
                        .child(sub),
                )
        };
        layer = layer.child(copy);
        if let Some(lyric) = lyric {
            let lw = 980.0_f32.min(vw * 0.84);
            layer = layer.child(
                div()
                    .absolute()
                    .left(px((vw - lw) / 2.))
                    .bottom(px((vh * 0.08).clamp(44., 96.)))
                    .w(px(lw))
                    .child(lyric),
            );
        }
        let layer = layer.child(
            div()
                .id("poster-cover-stage-close")
                .absolute()
                .top(px(22.))
                .right(px(22.))
                .size(px(40.))
                .rounded_full()
                .border_1()
                .border_color(rgba(0xffffff24))
                .bg(rgba(0x0a0a0ccc))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(motion.hover_wash(
                    "poster-cover-stage-close-wash",
                    gpui::Hsla::from(rgba(0xffffff1f)),
                    px(999.),
                ))
                .child(icons::icon("x", 16., rgb(0xf7f4ee)))
                .on_click(cx.listener(|this, _, _, cx| {
                    cx.stop_propagation();
                    this.poster_stage_close(cx);
                })),
        );
        let layer = if let (true, Some(t0)) = (closing, close_t0) {
            let elapsed = t0.elapsed().as_secs_f32() * 1000.;
            let start = (elapsed / 180.).clamp(0., 1.);
            let base = 1. - start;
            layer
                .child(
                    div()
                        .id("poster-stage-closing-hit")
                        .absolute()
                        .top(px(0.))
                        .left(px(0.))
                        .size_full()
                        .occlude(),
                )
                .with_animation(
                    gpui::ElementId::Name(format!("poster-cover-stage-out-{stage_gen}").into()),
                    // 从当前进度继续淡出（base→0），即使定时器补帧也能接上。
                    Animation::new(std::time::Duration::from_millis(
                        (180. * base).max(1.) as u64
                    ))
                    .with_easing(gpui::ease_out_quint()),
                    move |el, t| el.opacity(base * (1. - t)),
                )
        } else {
            layer.with_animation(
                gpui::ElementId::Name(format!("poster-cover-stage-in-{stage_gen}").into()),
                Animation::new(std::time::Duration::from_millis(260))
                    .with_easing(gpui::ease_out_quint()),
                |el, t| el.opacity(t),
            )
        };
        Some(layer.into_any_element())
    }
}
