//! 海报墙（`ct-pack-folia-poster`）专属外壳：
//! 浮在内容上的玻璃图标侧栏、顶部居中搜索药丸、底部 300px 药丸 / 悬停展开的 700px dock。
//! 逐条对应真壳 `themes/folia-poster.css` 的 281–345 / 541–554 段。

use crate::app::*;
use crate::data::clock;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::{AnyElement, Context, Div, FontWeight, div, px, rgb, rgba};

fn glass_bg() -> gpui::Rgba {
    // 真壳 --folia-glass: rgba(18, 18, 20, .62)
    rgba(0x1212149e)
}

fn glass_line() -> gpui::Rgba {
    rgba(0xffffff1a)
}

impl AppState {
    /// 左侧 44px 玻璃图标栏：两组 `.nav`，无 brand、无文字、无添加 RSS。
    pub(crate) fn poster_sidebar(&self, _p: &Palette, cx: &mut Context<Self>) -> Div {
        let base = Self::sidebar_items();
        let order = self.sidebar_order_clean();
        let mut top = div().flex().flex_col().gap(px(2.));
        let mut bottom = div().flex().flex_col().gap(px(2.));
        for id in order.iter() {
            let Some((_, icon, label, page)) = base.iter().find(|(i, _, _, _)| i == id) else {
                continue;
            };
            if !self.sidebar_module_on(id) || self.sidebar_hidden(id) {
                continue;
            }
            // 真壳节目页属于播客库子页，但左侧玻璃栏不点亮任何项（参考 ref-folia-show）
            let active = self.nav_active(page) && self.ui.page() != Page::Show;
            let fg = if active {
                rgb(0x111113)
            } else {
                rgba(0xf7f4ee99)
            };
            let row = div()
                .id(format!("poster-nav-{id}"))
                .size(px(32.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .when(active, |d| d.bg(rgb(0xf4efe6)))
                .when(!active, |d| d.text_color(fg))
                .hover(move |s| {
                    if active {
                        s.bg(rgb(0xfffaf1))
                    } else {
                        s.bg(rgba(0xffffff14))
                    }
                })
                .child(icons::icon(icon, 15., fg))
                .on_click({
                    let page = *page;
                    cx.listener(move |this, _, _, cx| {
                        this.go(page, cx);
                    })
                });
            let _ = label;
            if Self::sidebar_is_top(id) {
                top = top.child(row);
            } else {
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
        div()
            .flex()
            .flex_col()
            .items_center()
            .gap(px(8.))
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
        let w = 520.0_f32.min(vw * 0.52);
        div()
            .absolute()
            .top(px(14.))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child(
                div()
                    .id("poster-search")
                    .w(px(w))
                    .h(px(42.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .pl(px(16.))
                    .pr(px(6.))
                    .rounded_full()
                    .border_1()
                    .border_color(glass_line())
                    .bg(glass_bg())
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.go(Page::Search, cx);
                    }))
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
                    ),
            )
            .into_any_element()
    }

    /// 底部播放器：收起态 300px 药丸，鼠标移入展开 700px 玻璃 dock。
    pub(crate) fn poster_dock(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> AnyElement {
        let on_reader = self.ui.page() == Page::Reader;
        let open = self.ui.poster_dock_open() || on_reader;
        let ep = self.current_episode().cloned();
        let playing = self.library.playing();
        let ratio = match ep.as_ref() {
            Some(ep) if !self.library.live() => {
                (self.library.elapsed() / ep.seconds.max(1) as f32).clamp(0., 1.)
            }
            _ => 0.,
        };
        let timeout =
            div()
                .id("poster-dock-hit")
                .on_hover(cx.listener(|this, on: &bool, _, cx| {
                    let v = *on;
                    if *this.ui.poster_dock_open_mut() != v {
                        *this.ui.poster_dock_open_mut() = v;
                        cx.notify();
                    }
                }));

        if !open {
            let title = ep
                .as_ref()
                .map(|e| short(&e.title, 26))
                .unwrap_or_else(|| "还没有在播的单集".to_string());
            let meta = match ep.as_ref() {
                Some(e) => format!("{} · {}", short(&e.show, 14), clock(self.library.elapsed())),
                None => "去播客库挑一集".to_string(),
            };
            let cover: AnyElement = match ep.as_ref() {
                Some(e) => ui::cover(self.rt.art(), ui::initial_of(&e.show), 36., &e.slug, 999.)
                    .into_any_element(),
                None => div()
                    .size(px(36.))
                    .flex_none()
                    .rounded_full()
                    .bg(rgb(0x19191d))
                    .border_1()
                    .border_color(rgba(0xffffff14))
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("waves", 15., rgba(0xf7f4ee55)))
                    .into_any_element(),
            };
            let bar = div()
                .h(px(2.))
                .w_full()
                .rounded_full()
                .bg(rgba(0xffffff1a))
                .overflow_hidden()
                .child(div().h_full().w(px(272. * ratio)).bg(p.accent));
            return div()
                .absolute()
                .bottom(px(16.))
                .left(px(0.))
                .right(px(0.))
                .flex()
                .justify_center()
                .child(
                    timeout
                        .w(px(300.))
                        .px(px(14.))
                        .py(px(6.))
                        .flex()
                        .flex_col()
                        .gap(px(4.))
                        .rounded(px(25.))
                        .border_1()
                        .border_color(glass_line())
                        .bg(rgb(0x141417))
                        .child(
                            div()
                                .h(px(36.))
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(cover)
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
                                                .child(title),
                                        )
                                        .child(
                                            div()
                                                .mt(px(1.))
                                                .font_family("Consolas")
                                                .text_size(px(10.))
                                                .text_color(p.dim)
                                                .overflow_hidden()
                                                .whitespace_nowrap()
                                                .child(meta),
                                        ),
                                )
                                .child(
                                    div()
                                        .id("poster-pill-play")
                                        .size(px(36.))
                                        .flex_none()
                                        .rounded_full()
                                        .bg(rgb(0xf4efe6))
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .cursor_pointer()
                                        .child(icons::icon(
                                            if playing { "pause" } else { "play" },
                                            15.,
                                            rgb(0x101013),
                                        ))
                                        .on_click(cx.listener(|this, _, _, cx| {
                                            this.toggle_play();
                                            cx.notify();
                                        })),
                                ),
                        )
                        .child(bar),
                )
                .into_any_element();
        }

        // 展开态：700px 玻璃 dock（阅读页 580），进度条 + 封面/标题/控制
        let w = if on_reader {
            580.0_f32.min(vw - 32.)
        } else {
            700.0_f32.min(vw - 140.)
        };
        let ep_title = ep
            .as_ref()
            .map(|e| short(&e.title, 46))
            .unwrap_or_else(|| "还没有在播的单集".to_string());
        let ep_meta = ep
            .as_ref()
            .map(|e| format!("{} · {}", e.show.to_uppercase(), e.date))
            .unwrap_or_else(|| "去播客库挑一集".to_string());
        let cover: AnyElement = match ep.as_ref() {
            Some(e) => ui::cover(self.rt.art(), ui::initial_of(&e.show), 46., &e.slug, 13.)
                .into_any_element(),
            None => div()
                .size(px(46.))
                .flex_none()
                .rounded(px(13.))
                .bg(rgb(0x19191d))
                .border_1()
                .border_color(rgba(0xffffff14))
                .flex()
                .items_center()
                .justify_center()
                .child(icons::icon("waves", 18., rgba(0xf7f4ee55)))
                .into_any_element(),
        };
        let cur = self.library.elapsed();
        let total = ep.as_ref().map(|e| e.seconds).unwrap_or(0);
        let step = |id: &'static str, icon: &'static str, color: gpui::Rgba| {
            div()
                .id(id)
                .size(px(34.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(rgba(0xffffff10)))
                .child(icons::icon(icon, 15., color))
        };
        div()
            .absolute()
            .bottom(px(20.))
            .left(px(0.))
            .right(px(0.))
            .flex()
            .justify_center()
            .child(
                timeout
                    .w(px(w))
                    .px(px(16.))
                    .pt(px(14.))
                    .pb(px(12.))
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .rounded(px(26.))
                    .border_1()
                    .border_color(rgba(0xfd5c4724))
                    .bg(glass_bg())
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .child(
                                div()
                                    .w(px(38.))
                                    .text_size(px(11.))
                                    .font_family("Consolas")
                                    .text_color(p.dim)
                                    .child(clock(cur)),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .h(px(4.))
                                    .rounded_full()
                                    .bg(rgba(0xffffff1a))
                                    .overflow_hidden()
                                    .child(div().h_full().w(px((w - 120.) * ratio)).bg(p.accent)),
                            )
                            .child(
                                div()
                                    .w(px(38.))
                                    .text_size(px(11.))
                                    .font_family("Consolas")
                                    .text_color(p.dim)
                                    .flex()
                                    .justify_end()
                                    .child(clock(total as f32)),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(12.))
                            .child(cover)
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .flex()
                                    .flex_col()
                                    .child(
                                        div()
                                            .text_size(px(15.))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.ink)
                                            .overflow_hidden()
                                            .whitespace_nowrap()
                                            .child(ep_title),
                                    )
                                    .child(
                                        div()
                                            .mt(px(4.))
                                            .text_size(px(11.))
                                            .text_color(p.muted)
                                            .overflow_hidden()
                                            .whitespace_nowrap()
                                            .child(ep_meta),
                                    ),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(6.))
                                    .child(step("poster-prev", "skip_prev", p.muted).on_click(
                                        cx.listener(|this, _, _, cx| {
                                            this.prev_episode();
                                            cx.notify();
                                        }),
                                    ))
                                    .child(
                                        div()
                                            .id("poster-play")
                                            .size(px(44.))
                                            .rounded_full()
                                            .bg(rgb(0xf4efe6))
                                            .flex()
                                            .items_center()
                                            .justify_center()
                                            .cursor_pointer()
                                            .hover(|s| s.bg(rgb(0xfffffff2)))
                                            .child(icons::icon(
                                                if playing { "pause" } else { "play" },
                                                16.,
                                                rgb(0x101013),
                                            ))
                                            .on_click(cx.listener(|this, _, _, cx| {
                                                this.toggle_play();
                                                cx.notify();
                                            })),
                                    )
                                    .child(step("poster-next", "skip_next", p.muted).on_click(
                                        cx.listener(|this, _, _, cx| {
                                            this.next_episode();
                                            cx.notify();
                                        }),
                                    )),
                            ),
                    ),
            )
            .into_any_element()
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
        let edge = rgba(0xffffff24);
        let pill = |id: &'static str, label: &'static str| {
            div()
                .id(id)
                .h(px(30.))
                .px(px(12.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(999.))
                .border_1()
                .border_color(edge)
                .bg(rgba(0x00000000))
                .text_size(px(11.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .cursor_pointer()
                .hover(|s| s.border_color(rgba(0xffffff42)).bg(rgba(0xffffff0f)))
                .child(label)
        };
        let mut left = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                pill("poster-rd-back", "← 主页").on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Episode;
                    cx.notify();
                })),
            )
            .child(
                pill("poster-rd-series", "剧集").on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = Some(Sheet::Chapters);
                    cx.notify();
                })),
            )
            .child(
                pill("poster-rd-notes", "笔记").on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Notes;
                    cx.notify();
                })),
            );
        if self.library.intensive_collapsed() {
            left = left.child(pill("poster-rd-sharp", "精听").on_click(cx.listener(
                |this, _, _, cx| {
                    this.toggle_intensive(cx);
                },
            )));
        }
        let show_name = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_default();
        let right = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                pill("poster-rd-clipnow", "◉ 精听刚才").on_click(cx.listener(|this, _, _, cx| {
                    this.clip_now_click(15, cx);
                })),
            )
            .child(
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
        div()
            .absolute()
            .top(px(15.))
            .left(px(side))
            .right(px(side))
            .h(px(56.))
            .px(px(14.))
            .flex()
            .items_center()
            .justify_between()
            .border_b_1()
            .border_color(rgba(0xffffff0e))
            .bg(rgba(0x08080af0))
            .child(left)
            .child(right)
            .into_any_element()
    }
}
