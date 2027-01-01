//! 海报墙阅读器左右侧栏（真壳 `#seriesRail` / `#notesRail`）：
//! 左侧 220px 剧集栏、右侧 250px 笔记栏，top 0 → bottom 136px，底色 #0a0a0c，
//! 用 260ms ease-out 从两侧滑入；展开时正文与顶栏让出对应宽度。
use crate::app::{AppState, Page, Sheet};
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Animation, AnimationExt, AnyElement, Context, FontWeight, div, px, rgb, rgba};

const RAIL_BOTTOM: f32 = 136.;
const SERIES_W: f32 = 220.;
const NOTES_W: f32 = 250.;
const RAIL_BG: u32 = 0x0a0a0c;
const LINE: u32 = 0xffffff0e;

struct RailClose {
    id: &'static str,
    act: fn(&mut AppState),
}

impl AppState {
    fn rail_header(
        &self,
        p: &Palette,
        rail_w: f32,
        kicker: &'static str,
        title: String,
        close: RailClose,
        cx: &mut Context<Self>,
    ) -> gpui::Div {
        let close_id = close.id;
        let close = close.act;
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let poster = p.pack.poster();
        let inner_w = rail_w - 32.;
        let text_w = inner_w - 26. - 10.;
        // 普通主题的 reader-rail 直接吃 `--bg/--line/--ink/--accent-ink` 变量；
        // 海报墙与监控保留各自的暗房/终端配色。
        let edge = if poster {
            crate::theme::tokens::fixed_rgba_ffffff1a()
        } else {
            p.line
        };
        let kicker_color = if poster {
            crate::theme::tokens::fixed_rgba_f7f4ee73()
        } else if surv {
            p.accent
        } else {
            p.accent_ink
        };
        let close_wash = if poster {
            gpui::Hsla::from(crate::theme::tokens::fixed_rgba_ffffff0f())
        } else {
            gpui::Hsla::from(p.wash())
        };
        let close_hover_fg = if poster || surv {
            p.accent
        } else {
            p.accent_ink
        };
        let close_r = if poster || (!surv && !p.sharp) {
            px(999.)
        } else {
            px(0.)
        };
        div()
            .flex()
            .w(px(inner_w))
            .items_start()
            .justify_between()
            .gap(px(10.))
            .pb(px(14.))
            .mb(px(10.))
            .border_b_1()
            .border_color(edge)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w(px(text_w))
                    .flex_none()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(10.5))
                            .font_weight(FontWeight::BOLD)
                            .text_color(kicker_color)
                            .child(ui::tracked(kicker)),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .font_family(if poster { "Segoe UI" } else { p.font() })
                            .text_size(crate::ui::fs(if poster {
                                15.
                            } else if surv {
                                16.
                            } else {
                                17.
                            }))
                            .font_weight(if poster {
                                FontWeight::BOLD
                            } else {
                                FontWeight::NORMAL
                            })
                            .line_height(crate::ui::fs(if poster { 20. } else { 22. }))
                            .text_color(p.ink)
                            .line_clamp(2)
                            .child(title),
                    ),
            )
            .child(
                self.rt.motion().hover_fade(
                    close_id,
                    crate::theme::tokens::clear(),
                    crate::theme::tokens::clear(),
                    p.muted,
                    close_hover_fg,
                )(
                    div()
                        .id(close_id)
                        .relative()
                        .size(px(26.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(if poster || (!surv && !p.sharp) {
                            px(999.)
                        } else {
                            px(0.)
                        })
                        .border_1()
                        .border_color(crate::theme::tokens::clear())
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(close_id, close_wash, close_r))
                        .child("✕"),
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    close(this);
                    cx.notify();
                })),
            )
    }

    /// 左侧剧集栏：当前节目的剧集列表（最多 60 条，当前集靠前时补齐）。
    pub(crate) fn poster_series_rail(
        &mut self,
        p: &Palette,
        _vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let poster = p.pack.poster();
        // 进入阅读页默认收起剧集栏，由顶栏「剧集」按钮按需展开；
        // 不再按 1200 宽自动展开，避免一进来两侧栏把正文挤窄。
        let open = self.ui.reader_series_open();
        let (line, muted, accent, ink) = (
            if poster { rgba(LINE) } else { p.line },
            p.muted,
            if poster || surv {
                p.accent
            } else {
                p.accent_ink
            },
            p.ink,
        );
        let eps = self.library.episodes().clone();
        let cur = self.current_episode().cloned();
        let total = eps.len();
        let title = cur
            .as_ref()
            .map(|e| e.show.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "当前节目".into());
        let header = self.rail_header(
            p,
            SERIES_W,
            "SERIES",
            title,
            RailClose {
                id: "poster-series-close",
                act: |this| {
                    *this.ui.reader_series_open_mut() = false;
                    *this.ui.reader_series_anim_mut() += 1;
                },
            },
            cx,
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
                        .text_size(crate::ui::fs(13.))
                        .text_color(muted)
                        .child("这档节目还没有可显示的剧集。"),
                );
            }
            for (orig, ep) in list {
                let id = ep.id.clone();
                let on = cur.id == id;
                let num = format!("#{}", total.saturating_sub(orig));
                let rail_key = format!("poster-rail-ep-{orig}");
                let rail_hover_bg = if poster {
                    gpui::Hsla::from(ink).opacity(0.06)
                } else {
                    gpui::Hsla::from(p.wash())
                };
                body = body.child(self.rt.motion().hover_fade(
                    rail_key.clone(),
                    crate::theme::tokens::clear(),
                    crate::theme::tokens::clear(),
                    muted,
                    accent,
                )(
                    div()
                        .id(("poster-rail-ep", orig))
                        .relative()
                        .w_full()
                        .flex()
                        .items_start()
                        .gap(px(4.))
                        .py(px(10.))
                        .border_b_1()
                        .border_color(line)
                        .when(on && !poster, |d| d.bg(p.wash()))
                        .text_color(muted)
                        .cursor_pointer()
                        .child(
                            self.rt
                                .motion()
                                .hover_wash(rail_key.clone(), rail_hover_bg, px(0.)),
                        )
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
                                .text_size(crate::ui::fs(11.))
                                .line_height(crate::ui::fs(16.5))
                                .text_color(if on { accent } else { muted })
                                .child(num),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .text_size(crate::ui::fs(13.))
                                .line_height(crate::ui::fs(19.))
                                .line_clamp(3)
                                .text_color(if poster {
                                    if on { accent } else { muted }
                                } else if on {
                                    p.ink
                                } else {
                                    muted
                                })
                                .child(if ep.title.is_empty() {
                                    "(无标题)".to_string()
                                } else {
                                    ep.title.clone()
                                }),
                        ),
                ));
            }
        } else {
            body = body.child(
                div()
                    .pt(px(14.))
                    .text_size(crate::ui::fs(13.))
                    .text_color(muted)
                    .child("还没有打开单集。"),
            );
        }
        let rail = div()
            .id("poster-series-rail")
            .absolute()
            .top(px(0.))
            .bottom(px(if surv { 104. } else { RAIL_BOTTOM }))
            .w(px(SERIES_W))
            .flex()
            .flex_col()
            .overflow_hidden()
            .px(px(16.))
            .pt(px(70.))
            .pb(px(22.))
            .bg(if poster {
                rgb(RAIL_BG)
            } else if surv {
                p.nav
            } else {
                p.bg
            })
            .border_r_1()
            .border_color(line)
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
            // 首次进入阅读页：静态落在初始位置，不能播一遍滑出动画；默认收起。
            if open {
                rail.left(px(0.)).into_any_element()
            } else {
                rail.left(px(-SERIES_W)).into_any_element()
            }
        } else {
            rail.with_animation(
                ("poster-series-rail-anim", rev),
                Animation::new(crate::motion::anim_dur(240)).with_easing(gpui::ease_out_quint()),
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
    pub(crate) fn poster_notes_rail(
        &mut self,
        p: &Palette,
        _vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let poster = p.pack.poster();
        // 同左栏：进入阅读页默认收起，由顶栏「笔记」按钮按需浮出。
        let open = self.ui.reader_notes_open();
        let (line, edge, muted, accent, ink, r_small) = (
            if poster { rgba(LINE) } else { p.line },
            if poster {
                crate::theme::tokens::fixed_rgba_ffffff1a()
            } else {
                p.line
            },
            p.muted,
            if poster || surv {
                p.accent
            } else {
                p.accent_ink
            },
            p.ink,
            if poster {
                px(2.)
            } else if p.sharp {
                px(0.)
            } else {
                px(2.)
            },
        );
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
            p,
            NOTES_W,
            "MARGIN NOTES",
            "本集".into(),
            RailClose {
                id: "poster-notes-close",
                act: |this| {
                    *this.ui.reader_notes_open_mut() = false;
                    *this.ui.reader_notes_anim_mut() += 1;
                },
            },
            cx,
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
                    .border_color(edge)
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
                                    .text_size(crate::ui::fs(13.5))
                                    .line_height(crate::ui::fs(19.))
                                    .text_color(ink)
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
                                    .text_size(crate::ui::fs(11.))
                                    .line_height(crate::ui::fs(16.))
                                    .text_color(muted)
                                    .line_clamp(2)
                                    .child(format!("{} · {}", show, ep.date)),
                            ),
                    ),
            );
            let action = |id: &'static str, label: &'static str| {
                self.rt.motion().hover_fade(id, edge, accent, muted, accent)(
                    div()
                        .id(id)
                        .relative()
                        .w(px((NOTES_W - 32. - 4.) / 2.))
                        .flex_none()
                        .flex()
                        .items_center()
                        .justify_center()
                        .py(px(8.))
                        .px(px(6.))
                        .border_1()
                        .border_color(edge)
                        .rounded(r_small)
                        .text_size(crate::ui::fs(11.))
                        .text_color(muted)
                        .cursor_pointer()
                        .child(
                            self.rt
                                .motion()
                                .hover_wash(id, gpui::Hsla::from(p.wash()), r_small),
                        )
                        .child(label),
                )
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
                    .text_size(crate::ui::fs(11.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(muted)
                    .child(ui::tracked("本集笔记"))
                    .child(format!("{}", notes.len())),
            );
            if notes.is_empty() {
                body = body.child(
                    div()
                        .pt(px(14.))
                        .text_size(crate::ui::fs(13.))
                        .line_height(crate::ui::fs(22.))
                        .text_color(muted)
                        .child("还没有笔记。"),
                );
            }
            for (i, n) in notes.iter().enumerate() {
                body = body.child(
                    div()
                        .id(("poster-rail-note", i))
                        .py(px(9.))
                        .border_b_1()
                        .border_color(line)
                        .child(
                            div()
                                .text_size(crate::ui::fs(13.))
                                .line_height(crate::ui::fs(18.))
                                .text_color(ink)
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
                                .text_size(crate::ui::fs(11.))
                                .line_height(crate::ui::fs(16.5))
                                .text_color(muted)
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
                    .text_size(crate::ui::fs(13.))
                    .line_height(crate::ui::fs(22.))
                    .text_color(muted)
                    .child(""),
            );
        }
        let rail = div()
            .id("poster-notes-rail")
            .absolute()
            .top(px(0.))
            .bottom(px(if surv { 104. } else { RAIL_BOTTOM }))
            .w(px(NOTES_W))
            .flex()
            .flex_col()
            .overflow_hidden()
            .px(px(16.))
            .pt(px(70.))
            .pb(px(22.))
            .bg(if poster {
                rgb(RAIL_BG)
            } else if surv {
                p.nav
            } else {
                p.bg
            })
            .border_l_1()
            .border_color(line)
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
            // 首次进入阅读页：静态落在初始位置；默认收起。
            if open {
                rail.right(px(0.)).into_any_element()
            } else {
                rail.right(px(-NOTES_W)).into_any_element()
            }
        } else {
            rail.with_animation(
                ("poster-notes-rail-anim", rev),
                Animation::new(crate::motion::anim_dur(240)).with_easing(gpui::ease_out_quint()),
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
