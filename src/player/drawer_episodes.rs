//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, short};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{
    Animation, AnimationExt, AnyElement, BoxShadow, MouseButton, div, linear_color_stop,
    linear_gradient, px,
};
impl AppState {
    /// 真壳 `#drawer`（剧集栏）：右侧整高抽屉 368×700，`padding 20/20/16`，
    /// 抬头是衬线红字 `EPISODES` + `n / n` + 关闭；下面「节目」选择行、搜索框、集列表。
    pub(crate) fn episodes_drawer(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let eps = self.library.episodes().clone();
        let total = eps.len();
        let cur_id = self
            .current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_default();
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();
        let cur_show = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "全部节目".into());
        // 节目筛选项：按库中实际出现的节目去重，保持目录顺序
        let mut show_opts: Vec<(String, String)> = Vec::new();
        for e in &eps {
            if e.slug.is_empty() || show_opts.iter().any(|(s, _)| s == &e.slug) {
                continue;
            }
            show_opts.push((e.slug.clone(), e.show.clone()));
        }
        let selected = self.ui.drawer_show().clone();
        let filter_slug = if selected.is_empty() {
            cur_slug
        } else if selected == "__all__" {
            String::new()
        } else {
            selected.clone()
        };
        let show_name = if filter_slug.is_empty() {
            "全部节目".to_string()
        } else {
            show_opts
                .iter()
                .find(|(s, _)| s == &filter_slug)
                .map(|(_, n)| n.clone())
                .unwrap_or(cur_show)
        };

        let q = self.ui.drawer_q().trim().to_lowercase();
        let show_total = eps
            .iter()
            .filter(|e| filter_slug.is_empty() || e.slug == filter_slug)
            .count();
        let rows: Vec<usize> = eps
            .iter()
            .enumerate()
            .filter(|(_, e)| filter_slug.is_empty() || e.slug == filter_slug)
            .filter(|(i, e)| {
                q.is_empty()
                    || e.title.to_lowercase().contains(&q)
                    || e.show.to_lowercase().contains(&q)
                    || format!("#{}", total.saturating_sub(*i)).contains(&q)
            })
            .map(|(i, _)| i)
            .collect();
        let rows_n = rows.len();
        // 首次打开抽屉：自动滚到当前播放集，别让用户从最新一集一路往下找。
        // 打开期间用户自己滚走后不再抢位置（pending 只认一次）。
        let cur_idx = rows.iter().position(|&ix| eps[ix].id == cur_id);
        if self.ui.drawer_pending_scroll() {
            if let Some(ix) = cur_idx {
                // 交给 GPUI 的实测几何按项滚动（单/双行标题、封面列高度都不再靠 88px 估算）；
                // active_item 在首帧还没量到 child_bounds 时会保留到下一次 prepaint 生效。
                self.ui.drawer_scroll().scroll_to_top_of_item(ix);
            }
            self.ui.set_drawer_pending_scroll(false);
        }
        let mut list = div()
            .id("drawer-list")
            .flex()
            .flex_col()
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .track_scroll(self.ui.drawer_scroll());
        for (row_idx, orig) in rows.iter().copied().enumerate() {
            let ep = &eps[orig];
            let id = ep.id.clone();
            let on = id == cur_id;
            // 循环计数用原全集序号 orig（id/hover key/集号都按它）。
            list = list.child(
                div()
                    .id(("epd", orig))
                    .relative()
                    .flex()
                    .items_start()
                    .gap(px(12.))
                    .px(px(8.))
                    .py(px(11.))
                    // 真壳 `.ep`：分隔线走 --line2、末行无线；选中底 = accent 5% + 左 1px 竖条。
                    .when(row_idx + 1 < rows_n, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .cursor_pointer()
                    .when(on, |d| d.bg(p.accent.opacity(0.05)))
                    .child(self.rt.motion().hover_wash(
                        format!("epd-{orig}"),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes().iter().position(|e| e.id == id) {
                            this.play_index(pos, cx);
                        }
                        *this.ui.sheet_mut() = None;
                        *this.ui.drawer_q_mut() = String::new();
                        *this.ui.drawer_show_mut() = String::new();
                        this.ui.set_drawer_show_open(false);
                        this.ui.set_drawer_pending_scroll(true);
                        cx.notify();
                    }))
                    .when(on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .top(px(10.))
                                .bottom(px(10.))
                                .w(px(1.))
                                .bg(p.accent),
                        )
                    })
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        36.,
                        &ep.slug,
                        0.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    // 真壳写的是集号（#269 = 最新一集），不是内部 id
                                    .child(format!("#{}", total.saturating_sub(orig))),
                            )
                            .child(
                                div()
                                    .font_family(ui::head_font(p, &ep.title))
                                    .text_size(crate::ui::fs(13.5))
                                    .line_height(crate::ui::fs(19.))
                                    .text_color(if on { p.ink } else { p.soft.opacity(0.78) })
                                    .line_clamp(2)
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child({
                                        let d = ep
                                            .date
                                            .replace('月', "/")
                                            .replace('日', "")
                                            .replace("年", "/");
                                        let joined = if d.len() <= 5 {
                                            format!("2026/{}", d)
                                        } else {
                                            d
                                        };
                                        let parts: Vec<&str> = joined.split('/').collect();
                                        if parts.len() == 3 {
                                            format!(
                                                "{}/{:02}/{:02}",
                                                parts[0],
                                                parts[1].parse::<u32>().unwrap_or(0),
                                                parts[2].parse::<u32>().unwrap_or(0)
                                            )
                                        } else {
                                            joined
                                        }
                                    }),
                            ),
                    )
                    // 真壳 `.ep.active .eq`：右侧三根 1px 音柱（3/6/4 高），accent 90%。
                    .when(on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .right(px(8.))
                                .top(px(12.))
                                .flex()
                                .items_end()
                                .gap(px(2.))
                                .h(px(9.))
                                .child(div().w(px(1.)).h(px(3.)).bg(p.accent.opacity(0.9)))
                                .child(div().w(px(1.)).h(px(6.)).bg(p.accent.opacity(0.9)))
                                .child(div().w(px(1.)).h(px(4.)).bg(p.accent.opacity(0.9))),
                        )
                    }),
            );
        }

        let panel = div()
            .size_full()
            .px(px(20.))
            .pt(px(20.))
            .pb(px(16.))
            .border_l_1()
            .border_color(p.line)
            .shadow(vec![
                BoxShadow::new(px(-18.), px(0.), crate::theme::tokens::black_70().into())
                    .blur_radius(px(48.)),
            ])
            .flex()
            .flex_col();
        // 海报墙主题的 --panel2 是 7% 白玻璃，直接铺满会透出顶栏文字；
        // 真壳 CSS 是叠在变暗的遮罩上，这里用同色系不透明渐变还原合成后的观感。
        let panel = if p.pack.poster() {
            panel.bg(crate::theme::tokens::fixed_rgb_151413())
        } else {
            // 真壳 `.drawer`：`linear-gradient(175deg, var(--panel2), var(--panel) 60%, var(--bg))`。
            // 浮岛主题 panel2/panel 带透明度，只铺 panel2 会把阅读页正文透出来。
            panel.bg(linear_gradient(
                175.,
                linear_color_stop(p.panel2, 0.),
                linear_color_stop(p.bg, 1.),
            ))
        };
        let ghost = self.ui.sheet_ghost();
        div()
            .id("drawer-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .occlude()
            .when(p.pack.poster(), |d| {
                d.bg(linear_gradient(
                    90.,
                    linear_color_stop(crate::theme::tokens::clear(), 0.),
                    linear_color_stop(crate::theme::tokens::fixed_rgba_000000a6(), 1.),
                ))
            })
            .when(!p.pack.poster(), |d| {
                d.bg(crate::theme::tokens::fixed_rgba_00000085())
            })
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = None;
                    *this.ui.drawer_q_mut() = String::new();
                    *this.ui.drawer_show_mut() = String::new();
                    this.ui.set_drawer_show_open(false);
                    this.ui.set_drawer_pending_scroll(true);
                    cx.notify();
                }),
            )
            .child(
                // 真壳 #drawer 带 `.anim-drawer`：translateX 102% → 0，240ms cubic-bezier(.16,1,.3,1)。
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(368.))
                    .child(
                        panel
                            .on_mouse_down(
                                MouseButton::Left,
                                cx.listener(|_this, _, _, cx| cx.stop_propagation()),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(10.))
                                    .pb(px(12.))
                                    .mb(px(16.))
                                    .border_b_1()
                                    .border_color(p.line2)
                                    .child(
                                        div()
                                            .flex()
                                            .flex_col()
                                            .gap(px(2.))
                                            .child(
                                                div()
                                                    .font_family("Consolas")
                                                    .text_size(crate::ui::fs(9.5))
                                                    .text_color(p.muted)
                                                    .child(ui::tracked("EPISODES")),
                                            )
                                            .child(
                                                div()
                                                    .font_family(p.font())
                                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                                    .text_size(crate::ui::fs(23.))
                                                    .line_height(crate::ui::fs(27.))
                                                    .text_color(p.ink)
                                                    .child("全部单集"),
                                            ),
                                    )
                                    .child(div().flex_1())
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(10.5))
                                            .text_color(p.dim)
                                            .child(format!("{rows_n} / {show_total}")),
                                    )
                                    .child(
                                        div()
                                            .id("drawer-x")
                                            .relative()
                                            .size(px(32.))
                                            .rounded(px(8.))
                                            .border_1()
                                            .border_color(p.line)
                                            .flex()
                                            .items_center()
                                            .justify_center()
                                            .cursor_pointer()
                                            .child(self.rt.motion().hover_wash(
                                                "drawer-x",
                                                gpui::Hsla::from(p.wash()),
                                                px(8.),
                                            ))
                                            .tooltip(ui::tip("关闭单集抽屉（Esc）"))
                                            .on_click(cx.listener(|this, _, _, cx| {
                                                *this.ui.sheet_mut() = None;
                                                *this.ui.drawer_q_mut() = String::new();
                                                *this.ui.drawer_show_mut() = String::new();
                                                this.ui.set_drawer_show_open(false);
                                                this.ui.set_drawer_pending_scroll(true);
                                                cx.notify();
                                            }))
                                            .child(icons::icon("x", 14., p.muted)),
                                    ),
                            )
                            .child(
                                div()
                                    .mt(px(14.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(4.))
                                    .child(
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(8.))
                                            .child(
                                                div()
                                                    .w(px(28.))
                                                    .text_size(crate::ui::fs(11.))
                                                    .text_color(p.muted)
                                                    .child("节目"),
                                            )
                                            .child(
                                                div()
                                                    .id("drawer-show")
                                                    .relative()
                                                    .flex_1()
                                                    .h(px(32.))
                                                    .px(px(6.))
                                                    .flex()
                                                    .items_center()
                                                    .justify_between()
                                                    .border_b_1()
                                                    .border_color(if self.ui.drawer_show_open() {
                                                        p.accent
                                                    } else {
                                                        p.line
                                                    })
                                                    .cursor_pointer()
                                                    .child(
                                                        div()
                                                            .text_size(crate::ui::fs(11.5))
                                                            .text_color(p.ink)
                                                            .overflow_hidden()
                                                            .child(short(&show_name, 30)),
                                                    )
                                                    .child(icons::icon(
                                                        if self.ui.drawer_show_open() {
                                                            "chevron_up"
                                                        } else {
                                                            "chevron_down"
                                                        },
                                                        11.,
                                                        p.muted,
                                                    ))
                                                    .on_click(cx.listener(|this, _, _, cx| {
                                                        let open = this.ui.drawer_show_open();
                                                        this.ui.set_drawer_show_open(!open);
                                                        cx.notify();
                                                    })),
                                            ),
                                    )
                                    .when(self.ui.drawer_show_open(), |d| {
                                        let mut menu = div()
                                            .id("drawer-show-menu")
                                            .ml(px(36.))
                                            .mt(px(2.))
                                            .rounded(p.r(6.))
                                            .border_1()
                                            .border_color(p.line)
                                            .bg(p.bg)
                                            .flex()
                                            .flex_col()
                                            .max_h(px(164.))
                                            .overflow_y_scroll();
                                        // 全部节目（不做节目过滤）
                                        let all_on = filter_slug.is_empty();
                                        menu = menu.child(
                                            div()
                                                .id("drawer-show-all")
                                                .h(px(30.))
                                                .px(px(10.))
                                                .flex()
                                                .items_center()
                                                .text_size(crate::ui::fs(11.5))
                                                .text_color(if all_on {
                                                    p.accent_ink
                                                } else {
                                                    p.soft
                                                })
                                                .cursor_pointer()
                                                .child("全部节目")
                                                .on_click(cx.listener(|this, _, _, cx| {
                                                    *this.ui.drawer_show_mut() = "__all__".into();
                                                    this.ui.set_drawer_show_open(false);
                                                    this.ui.set_drawer_pending_scroll(true);
                                                    cx.notify();
                                                })),
                                        );
                                        for (slug, name) in &show_opts {
                                            let on = filter_slug == *slug;
                                            let slug2 = slug.clone();
                                            menu = menu.child(
                                                div()
                                                    .id(format!("drawer-show-{slug}"))
                                                    .h(px(30.))
                                                    .px(px(10.))
                                                    .flex()
                                                    .items_center()
                                                    .text_size(crate::ui::fs(11.5))
                                                    .text_color(if on {
                                                        p.accent_ink
                                                    } else {
                                                        p.soft
                                                    })
                                                    .cursor_pointer()
                                                    .child(short(name, 30))
                                                    .on_click(cx.listener(
                                                        move |this, _, _, cx| {
                                                            *this.ui.drawer_show_mut() =
                                                                slug2.clone();
                                                            this.ui.set_drawer_show_open(false);
                                                            this.ui.set_drawer_pending_scroll(true);
                                                            cx.notify();
                                                        },
                                                    )),
                                            );
                                        }
                                        d.child(menu)
                                    }),
                            )
                            .child({
                                let focused =
                                    self.ui.field_focus() == Some(crate::form::Field::DrawerQ);
                                let field = self.input_row_bare_grow(
                                    p,
                                    crate::form::Field::DrawerQ,
                                    32.,
                                    cx,
                                );
                                div()
                                    .mt(px(12.))
                                    .mb(px(8.))
                                    .h(px(34.))
                                    .px(px(2.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .border_b_1()
                                    .border_color(if focused { p.accent } else { p.line })
                                    .cursor_text()
                                    .on_mouse_down(
                                        gpui::MouseButton::Left,
                                        cx.listener(|this, _, window, cx| {
                                            *this.ui.field_focus_mut() =
                                                Some(crate::form::Field::DrawerQ);
                                            let handle = this.ui.field_handle().clone();
                                            window.focus(&handle, cx);
                                            cx.stop_propagation();
                                            cx.notify();
                                        }),
                                    )
                                    .child(icons::icon("search", 12., p.dim))
                                    .child(field)
                            })
                            .child(
                                div()
                                    .mt(px(8.))
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_h(px(0.))
                                    .child(list),
                            )
                            .with_animation(
                                ("episodes-drawer-in", self.ui.sheet_gen()),
                                Animation::new(crate::motion::anim_dur(if ghost {
                                    1
                                } else {
                                    240
                                }))
                                .with_easing(gpui::ease_out_quint()),
                                move |el, t| {
                                    if ghost {
                                        el.opacity(1.0)
                                    } else {
                                        el.opacity(t).relative().left(px(375.36 * (1.0 - t)))
                                    }
                                },
                            ),
                    ),
            )
            .into_any_element()
    }
}
