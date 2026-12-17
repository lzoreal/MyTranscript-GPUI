//! 海报墙阅读器左右侧栏（真壳 `#seriesRail` / `#notesRail`）：
//! 左侧 220px 剧集栏、右侧 250px 笔记栏，top 0 → bottom 136px，底色 #0a0a0c，
//! 用 260ms ease-out 从两侧滑入；展开时正文与顶栏让出对应宽度。
use crate::app::{AppState, Page, Sheet};
use crate::ui;
use gpui::prelude::*;
use gpui::{Animation, AnimationExt, AnyElement, Context, FontWeight, div, px, rgb, rgba};

const RAIL_BOTTOM: f32 = 136.;
const SERIES_W: f32 = 220.;
const NOTES_W: f32 = 250.;
const RAIL_BG: u32 = 0x0a0a0c;
const LINE: u32 = 0xffffff0e;
const INK: u32 = 0xf7f4ee;
const MUTED: u32 = 0xf7f4ee99;

impl AppState {
    fn rail_header(
        &self,
        rail_w: f32,
        kicker: &'static str,
        title: String,
        close_id: &'static str,
        cx: &mut Context<Self>,
        close: fn(&mut Self),
    ) -> gpui::Div {
        let inner_w = rail_w - 32.;
        let text_w = inner_w - 26. - 10.;
        div()
            .flex()
            .w(px(inner_w))
            .items_start()
            .justify_between()
            .gap(px(10.))
            .pb(px(14.))
            .mb(px(10.))
            .border_b_1()
            .border_color(rgba(0xffffff1a))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w(px(text_w))
                    .flex_none()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(rgba(0xf7f4ee73))
                            .child(ui::tracked(kicker)),
                    )
                    .child(
                        div()
                            .mt(px(5.))
                            .text_size(px(15.))
                            .font_weight(FontWeight::BOLD)
                            .line_height(px(19.))
                            .text_color(rgb(INK))
                            .line_clamp(2)
                            .child(title),
                    ),
            )
            .child(
                div()
                    .id(close_id)
                    .relative()
                    .size(px(26.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(px(999.))
                    .text_size(px(12.))
                    .text_color(rgba(MUTED))
                    .cursor_pointer()
                    .hover(|s| s.bg(rgba(0xffffff0f)).text_color(rgb(0xfd5c47)))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        close(this);
                        cx.notify();
                    }))
                    .child("✕"),
            )
    }

    /// 左侧剧集栏：当前节目的剧集列表（最多 60 条，当前集靠前时补齐）。
    pub(crate) fn poster_series_rail(&mut self, cx: &mut Context<Self>) -> AnyElement {
        let open = self.ui.reader_series_open();
        let eps = self.library.episodes().clone();
        let cur = self.current_episode().cloned();
        let total = eps.len();
        let title = cur
            .as_ref()
            .map(|e| e.show.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "当前节目".into());
        let header = self.rail_header(
            SERIES_W,
            "SERIES",
            title,
            "poster-series-close",
            cx,
            |this| {
                *this.ui.reader_series_open_mut() = false;
                *this.ui.reader_series_anim_mut() += 1;
            },
        );
        let mut body = div()
            .id("poster-series-body")
            .flex()
            .w_full()
            .flex_col()
            .min_h_0()
            .flex_1()
            .overflow_y_scroll();
        if let Some(cur) = &cur {
            let mut list: Vec<(usize, &crate::data::Episode)> = eps
                .iter()
                .enumerate()
                .filter(|(_, e)| e.slug == cur.slug)
                .collect();
            if list.len() > 60 {
                let at = list.iter().position(|(i, _)| eps[*i].id == cur.id);
                if let Some(at) = at.filter(|&at| at >= 60) {
                    let first = list[at];
                    list.truncate(59);
                    list.insert(0, first);
                } else {
                    list.truncate(60);
                }
            }
            if list.is_empty() {
                body = body.child(
                    div()
                        .pt(px(14.))
                        .text_size(px(13.))
                        .text_color(rgba(MUTED))
                        .child("这档节目还没有可显示的剧集。"),
                );
            }
            for (orig, ep) in list {
                let id = ep.id.clone();
                let on = cur.id == id;
                let num = format!("#{}", total.saturating_sub(orig));
                body = body.child(
                    div()
                        .id(("poster-rail-ep", orig))
                        .relative()
                        .w_full()
                        .flex()
                        .items_start()
                        .gap(px(4.))
                        .py(px(10.))
                        .border_b_1()
                        .border_color(rgba(LINE))
                        .text_color(if on { rgb(0xfd5c47) } else { rgba(MUTED) })
                        .cursor_pointer()
                        .hover(|s| s.bg(rgba(0xffffff0f)).text_color(rgb(0xfd5c47)))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if let Some(pos) =
                                this.library.episodes().iter().position(|e| e.id == id)
                            {
                                this.play_index(pos, cx);
                            }
                            cx.notify();
                        }))
                        .child(
                            div()
                                .w(px(26.))
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .line_height(px(16.5))
                                .text_color(if on { rgb(0xfd5c47) } else { rgba(MUTED) })
                                .child(num),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .text_size(px(13.))
                                .line_height(px(19.))
                                .line_clamp(3)
                                .child(if ep.title.is_empty() {
                                    "(无标题)".to_string()
                                } else {
                                    ep.title.clone()
                                }),
                        ),
                );
            }
        } else {
            body = body.child(
                div()
                    .pt(px(14.))
                    .text_size(px(13.))
                    .text_color(rgba(MUTED))
                    .child("还没有打开单集。"),
            );
        }
        let rail = div()
            .id("poster-series-rail")
            .absolute()
            .top(px(0.))
            .bottom(px(RAIL_BOTTOM))
            .w(px(SERIES_W))
            .flex()
            .flex_col()
            .overflow_hidden()
            .px(px(16.))
            .pt(px(70.))
            .pb(px(22.))
            .bg(rgb(RAIL_BG))
            .border_r_1()
            .border_color(rgba(LINE))
            .occlude()
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w(px(SERIES_W - 32.))
                    .flex_1()
                    .min_h_0()
                    .child(header)
                    .child(body),
            );
        let rev = self.ui.reader_series_anim();
        if rev == 0 {
            // 首次进入阅读页：静态收起在屏幕外，不能播一遍滑出动画。
            rail.left(px(-SERIES_W)).into_any_element()
        } else {
            rail.with_animation(
                ("poster-series-rail-anim", rev),
                Animation::new(std::time::Duration::from_millis(240))
                    .with_easing(gpui::ease_out_quint()),
                move |el, t| {
                    let left = if open {
                        -SERIES_W + SERIES_W * t
                    } else {
                        -SERIES_W * t
                    };
                    el.left(px(left))
                },
            )
            .into_any_element()
        }
    }

    /// 右侧笔记栏：当前单集卡 + 快捷动作 + 本集笔记。
    pub(crate) fn poster_notes_rail(&mut self, cx: &mut Context<Self>) -> AnyElement {
        let open = self.ui.reader_notes_open();
        let cur = self.current_episode().cloned();
        let notes: Vec<_> = cur
            .as_ref()
            .map(|ep| {
                self.library
                    .notes()
                    .iter()
                    .filter(|n| n.show == ep.show || n.show.is_empty())
                    .take(5)
                    .cloned()
                    .collect()
            })
            .unwrap_or_default();
        let header = self.rail_header(
            NOTES_W,
            "MARGIN NOTES",
            "本集".into(),
            "poster-notes-close",
            cx,
            |this| {
                *this.ui.reader_notes_open_mut() = false;
                *this.ui.reader_notes_anim_mut() += 1;
            },
        );
        let mut body = div()
            .id("poster-notes-body")
            .flex()
            .w_full()
            .flex_col()
            .min_h_0()
            .flex_1()
            .overflow_y_scroll();
        if let Some(ep) = &cur {
            let show = if ep.show.is_empty() {
                &ep.slug
            } else {
                &ep.show
            };
            body = body.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .pb(px(14.))
                    .border_b_1()
                    .border_color(rgba(0xffffff1a))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(show),
                        78.,
                        &ep.slug,
                        2.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .child(
                                div()
                                    .text_size(px(13.5))
                                    .line_height(px(19.))
                                    .text_color(rgb(INK))
                                    .line_clamp(3)
                                    .child(if ep.title.is_empty() {
                                        "(无标题)".to_string()
                                    } else {
                                        ep.title.clone()
                                    }),
                            )
                            .child(
                                div()
                                    .mt(px(5.))
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .line_height(px(16.))
                                    .text_color(rgba(MUTED))
                                    .line_clamp(2)
                                    .child(format!("{} · {}", show, ep.date)),
                            ),
                    ),
            );
            let action = |id: &'static str, label: &'static str| {
                div()
                    .id(id)
                    .w(px((NOTES_W - 32. - 4.) / 2.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .py(px(8.))
                    .px(px(6.))
                    .border_1()
                    .border_color(rgba(0xffffff1a))
                    .rounded(px(2.))
                    .text_size(px(11.))
                    .text_color(rgba(MUTED))
                    .cursor_pointer()
                    .hover(|s| {
                        s.border_color(rgb(0xfd5c47))
                            .text_color(rgb(0xfd5c47))
                            .bg(rgba(0xffffff0f))
                    })
                    .child(label)
            };
            let mut grid = div().flex().flex_wrap().gap(px(4.)).mt(px(12.)).mb(px(16.));
            if self.module_on("study") {
                grid = grid.child(action("poster-notes-act-study", "✎ 学英语").on_click(
                    cx.listener(|this, _, _, cx| {
                        this.study_open(None, cx);
                    }),
                ));
            }
            if self.module_on("transcript") {
                grid = grid.child(action("poster-notes-act-mark", "☆ 收藏当前句").on_click(
                    cx.listener(|this, _, _, cx| {
                        this.toggle_bookmark_cue(cx);
                    }),
                ));
            }
            grid = grid.child(
                action("poster-notes-act-chapters", "☰ 章节").on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(Sheet::Chapters);
                        cx.notify();
                    },
                )),
            );
            grid = grid.child(
                action("poster-notes-act-info", "ⓘ 单集信息").on_click(cx.listener(
                    |this, _, _, cx| {
                        *this.ui.page_mut() = Page::Episode;
                        cx.notify();
                    },
                )),
            );
            body = body.child(grid);
            body = body.child(
                div()
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .mb(px(5.))
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(rgba(MUTED))
                    .child(ui::tracked("本集笔记"))
                    .child(format!("{}", notes.len())),
            );
            if notes.is_empty() {
                body = body.child(
                    div()
                        .pt(px(14.))
                        .text_size(px(13.))
                        .line_height(px(22.))
                        .text_color(rgba(MUTED))
                        .child("还没有这集的笔记。点上面的“记笔记”或在下方正文里选中一句。"),
                );
            }
            for (i, n) in notes.iter().enumerate() {
                body = body.child(
                    div()
                        .id(("poster-rail-note", i))
                        .py(px(9.))
                        .border_b_1()
                        .border_color(rgba(LINE))
                        .child(
                            div()
                                .text_size(px(13.))
                                .line_height(px(18.))
                                .text_color(rgb(INK))
                                .child(if n.title.is_empty() {
                                    "笔记".into()
                                } else {
                                    n.title.clone()
                                }),
                        )
                        .child(
                            div()
                                .mt(px(3.))
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .line_height(px(16.5))
                                .text_color(rgba(MUTED))
                                .line_clamp(3)
                                .child({
                                    let mut s: String = n.body.chars().take(120).collect();
                                    if !n.at.is_empty() {
                                        if !s.is_empty() {
                                            s.push_str(" · ");
                                        }
                                        s.push_str(&n.at);
                                    }
                                    s
                                }),
                        ),
                );
            }
        } else {
            body = body.child(
                div()
                    .pt(px(14.))
                    .text_size(px(13.))
                    .line_height(px(22.))
                    .text_color(rgba(MUTED))
                    .child("打开一集后，这里会显示封面、笔记和快捷阅读操作。"),
            );
        }
        let rail = div()
            .id("poster-notes-rail")
            .absolute()
            .top(px(0.))
            .bottom(px(RAIL_BOTTOM))
            .w(px(NOTES_W))
            .flex()
            .flex_col()
            .overflow_hidden()
            .px(px(16.))
            .pt(px(70.))
            .pb(px(22.))
            .bg(rgb(RAIL_BG))
            .border_l_1()
            .border_color(rgba(LINE))
            .occlude()
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w(px(NOTES_W - 32.))
                    .flex_1()
                    .min_h_0()
                    .child(header)
                    .child(body),
            );
        let rev = self.ui.reader_notes_anim();
        if rev == 0 {
            rail.right(px(-NOTES_W)).into_any_element()
        } else {
            rail.with_animation(
                ("poster-notes-rail-anim", rev),
                Animation::new(std::time::Duration::from_millis(240))
                    .with_easing(gpui::ease_out_quint()),
                move |el, t| {
                    let right = if open {
                        -NOTES_W + NOTES_W * t
                    } else {
                        -NOTES_W * t
                    };
                    el.right(px(right))
                },
            )
            .into_any_element()
        }
    }
}
