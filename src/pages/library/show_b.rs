//! 节目页下部：单集行、节目资料卡、节目级设置卡（对齐真壳 `renderPodcast`）。

use super::super::*;
use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui;
use gpui::{Context, Div, FontWeight, Hsla, div, px};

impl AppState {
    /// 列表点进来查看单集详情（不影响正在播放的队列位置）。
    pub(crate) fn open_episode_detail(&mut self, id: String, cx: &mut Context<Self>) {
        *self.ui.episode_preview_mut() = Some(id);
        *self.ui.ep_more_menu_mut() = None;
        *self.ui.sheet_mut() = None;
        *self.ui.page_mut() = Page::Episode;
        cx.notify();
    }

    /// console 卡片标题行：顶部细线 + mono 小标（真壳 `.section-title`）。
    pub(in crate::pages) fn show_card_title(
        &self,
        p: &Palette,
        title: &str,
        mid: Option<gpui::AnyElement>,
        right: Option<gpui::AnyElement>,
    ) -> Div {
        let mx = p.pack == crate::theme::Pack::MinimalMaxi;
        let left = if p.pack.poster() {
            div()
                .font_family(p.font())
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(11.))
                .font_weight(FontWeight::EXTRA_BOLD)
                .text_color(crate::theme::tokens::fixed_rgba_f7f4ee9e())
                .child(ui::tracked(title))
        } else if mx {
            // 真壳 minimal-maxi `.section-title`：无衬线 15 粗体，无顶部虚线。
            div()
                .font_family(p.font())
                .text_size(crate::ui::fs(15.))
                .line_height(crate::ui::fs(20.))
                .font_weight(FontWeight::BOLD)
                .text_color(p.ink)
                .child(title.to_string())
        } else if p.sharp {
            div()
                .font_family(MONO)
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(14.3))
                .text_color(p.muted)
                .child(ui::tracked(title))
        } else {
            div()
                .text_size(crate::ui::fs(13.))
                .line_height(crate::ui::fs(16.9))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .child(title.to_string())
        };
        let base = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .w_full()
            .pt(px(if p.pack.poster() || mx { 0. } else { 9. }))
            .pb(px(if p.pack.poster() {
                10.
            } else if mx {
                12.
            } else {
                13.
            }))
            .when(p.pack.poster(), |d| {
                d.border_b_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
            })
            .when(!p.pack.poster() && !mx, |d| {
                d.border_t_1().border_color(p.line)
            });
        match (mid, right) {
            (Some(m), Some(r)) => base.child(left.into_any_element()).child(m).child(r),
            (Some(m), None) => base.child(left.into_any_element()).child(m),
            (None, Some(r)) => base.child(left.into_any_element()).child(r),
            (None, None) => base.child(left),
        }
    }

    /// 节目页单集列表窗口：跟着外层 `#scroller` 的视口带，只返回需要渲染的
    /// `[first, last)` 以及上/下等高占位高度；842 集也只构树视口上下各 500px 内的行。
    pub(in crate::pages) fn show_list_window(
        &mut self,
        key: &str,
        total: usize,
        fallback_h: f32,
    ) -> (usize, usize, f32, f32) {
        let handle = self.ui.show_rows().clone();
        let same_key = self.ui.show_rows_for() == key;
        // 上一帧摆出来的第一行（子节点 0 是顶部占位，所以下标 1）回填实测行高。
        if same_key && let Some(b) = handle.bounds_for_item(1) {
            let h: f32 = b.size.height.into();
            if (4. ..300.).contains(&h) {
                *self.ui.show_row_h_mut() = h;
            }
        }
        if !same_key {
            *self.ui.show_rows_for_mut() = key.to_string();
            *self.ui.show_row_h_mut() = 0.;
        }
        let h = self.ui.show_row_h();
        if total == 0 {
            return (0, 0, 0., 0.);
        }
        if total <= 30 {
            return (0, total, 0., 0.);
        }
        let row_h = if h > 4. { h } else { fallback_h };
        let vb = self.ui.scroll().bounds();
        let rb = handle.bounds();
        let vp_h: f32 = vb.size.height.into();
        let rb_h: f32 = rb.size.height.into();
        if h <= 0. || vp_h < 40. || rb_h < 1. {
            // 首帧还没量到真实几何：先摆前 60 行，下一帧再切到视口窗口。
            let last = total.min(60);
            return (0, last, 0., (total - last) as f32 * row_h);
        }
        const PAD: f32 = 500.;
        let rows_top = f32::from(rb.top());
        let lo = f32::from(vb.top()) - rows_top - PAD;
        let hi = f32::from(vb.bottom()) - rows_top + PAD;
        let mut first = if lo <= 0. {
            0
        } else {
            (lo / row_h).floor() as usize
        };
        let mut last = if hi <= 0. {
            0
        } else {
            ((hi / row_h).ceil() as usize).min(total)
        };
        if first >= total {
            first = total.saturating_sub(1);
        }
        if last <= first {
            last = (first + 1).min(total);
        }
        let head = first as f32 * row_h;
        let tail = (total - last) as f32 * row_h;
        (first, last, head, tail)
    }

    /// 单集行：44 封面 + 标题/副行 + ▶ / ＋ 两枚 32 透明小钮。
    pub(in crate::pages) fn show_episode_row(
        &mut self,
        p: &Palette,
        show_name: &str,
        ep: &crate::data::Episode,
        row_key: usize,
        last: bool,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let ep_row = ep.clone();
        let ep_play = ep.clone();
        let ep_add = ep.clone();
        let key_wash = format!("show-ep-wash-{row_key}");
        let play_key = format!("show-ep-play-{row_key}");
        let add_key = format!("show-ep-add-{row_key}");
        let poster = p.pack.poster();
        // 海报墙主题的单集行小按钮：hover 边框 白08→橙、底色叠橙 0x2e，走 motion 同一 180ms 曲线。
        let btn_bd = self.rt.motion().hover_color(
            &play_key,
            crate::theme::tokens::white_08(),
            crate::theme::tokens::fixed_rgba_fd5c4770(),
        );
        let btn_wash = gpui::Hsla::from(crate::theme::tokens::fixed_rgba_fd5c472e());
        let cur_ep_id = self.current_episode().map(|e| e.id.clone());
        let is_playing_row = cur_ep_id.as_deref() == Some(ep.id.as_str());
        let is_live_row = is_playing_row && self.library.playing();
        let play_col = if poster {
            self.rt.motion().hover_color(
                &play_key,
                crate::theme::tokens::fixed_rgba_f7f4eeb8(),
                p.accent,
            )
        } else {
            self.rt
                .motion()
                .hover_color(&play_key, p.muted, p.accent_ink)
        };
        let add_col = if poster {
            self.rt.motion().hover_color(
                &add_key,
                crate::theme::tokens::fixed_rgba_f7f4eeb8(),
                p.accent,
            )
        } else {
            self.rt
                .motion()
                .hover_color(&add_key, p.muted, p.accent_ink)
        };
        let cover_size = if poster { 46. } else { 44. };
        let cover_r = if poster {
            px(6.)
        } else if p.sharp {
            px(0.)
        } else {
            px(8.)
        };
        let art = ui::cover(
            self.rt.art(),
            ui::initial_of(show_name),
            cover_size,
            &ep.slug,
            if p.sharp {
                0.
            } else if poster {
                6.
            } else {
                8.
            },
        );
        let row_bg = div()
            .id(("show-ep-row", row_key))
            .relative()
            .w_full()
            .flex()
            .items_center()
            .gap(px(if poster { 14. } else { 12. }))
            .when(poster, |d| d.py(px(10.)).px(px(4.)))
            .when(!poster, |d| d.py(px(8.)))
            .cursor_pointer()
            .child(
                self.rt
                    .motion()
                    .hover_wash(key_wash, Hsla::from(p.wash()), px(0.)),
            );
        let mut row = row_bg;
        if !last || poster {
            row = row.border_b_1().border_color(if poster {
                crate::theme::tokens::white_08()
            } else {
                p.line
            });
        }
        if poster && is_playing_row {
            // 真壳 `.ep-row.is-playing`：左侧 2px accent 竖条 + 14%→透明横向渐变
            row = row
                .child(
                    div()
                        .absolute()
                        .top(px(0.))
                        .bottom(px(0.))
                        .left(px(0.))
                        .w(px(2.))
                        .bg(p.accent),
                )
                .child(
                    div()
                        .absolute()
                        .top(px(0.))
                        .bottom(px(0.))
                        .left(px(0.))
                        .right(px(0.))
                        .bg(gpui::linear_gradient(
                            90.,
                            gpui::linear_color_stop(
                                crate::theme::tokens::fixed_rgba_fd5c4724(),
                                0.,
                            ),
                            gpui::linear_color_stop(crate::theme::tokens::clear(), 0.5),
                        )),
                );
        }
        row.child(
            div()
                .flex_none()
                .w(px(cover_size))
                .h(px(cover_size))
                .overflow_hidden()
                .rounded(cover_r)
                .border_1()
                .border_color(if p.sharp { p.line } else { p.line2 })
                .child(art),
        )
        .child(
            div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .gap(px(if poster { 4. } else { 3. }))
                .child(
                    div()
                        .font_family("Segoe UI")
                        .when(poster, |d| {
                            d.text_size(crate::ui::fs(19.))
                                .line_height(crate::ui::fs(25.1))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.ink)
                        })
                        .when(!poster, |d| {
                            d.text_size(crate::ui::fs(13.))
                                .line_height(crate::ui::fs(17.5))
                                .font_weight(FontWeight::MEDIUM)
                                .text_color(p.ink)
                        })
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(ep.title.clone()),
                )
                .child(
                    div()
                        .font_family(if poster { p.font() } else { MONO })
                        .when(poster, |d| {
                            d.text_size(crate::ui::fs(12.))
                                .line_height(crate::ui::fs(18.6))
                                .text_color(crate::theme::tokens::fixed_rgba_f7f4ee8c())
                        })
                        .when(!poster, |d| {
                            d.text_size(crate::ui::fs(10.5))
                                .line_height(crate::ui::fs(14.))
                                .text_color(p.muted)
                        })
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .child(format!(
                            "{} · {} · {}",
                            if poster {
                                ep.show.clone()
                            } else {
                                ep.show.to_uppercase()
                            },
                            crate::app::episode_date(ep),
                            crate::app::show_time(ep.seconds)
                        )),
                ),
        )
        .child(
            div()
                .flex_none()
                .flex()
                .items_center()
                .when(poster, |d| d.gap(px(4.)))
                .child(
                    div()
                        .id(("show-ep-play-btn", row_key))
                        .relative()
                        .flex_none()
                        .when(poster, |d| d.w(px(32.)).h(px(28.)))
                        .when(!poster, |d| d.size(px(32.)))
                        .when(poster, |d| {
                            d.rounded_full()
                                .bg(crate::theme::tokens::fixed_rgba_ffffff12())
                                .border_1()
                                .border_color(btn_bd)
                                .child(self.rt.motion().hover_wash(
                                    play_key.clone(),
                                    btn_wash,
                                    px(999.),
                                ))
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .text_size(crate::ui::fs(11.))
                        .text_color(play_col)
                        .when(poster, |d| {
                            let col = if is_live_row {
                                p.accent
                            } else {
                                play_col.into()
                            };
                            d.child(crate::icons::icon(
                                if is_live_row { "pause" } else { "play" },
                                12.,
                                col,
                            ))
                        })
                        .when(!poster, |d| d.child("▶"))
                        .child(self.rt.motion().hover_probe(&play_key, &play_key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            this.play_episode(ep_play.clone(), cx);
                        })),
                )
                .child(
                    div()
                        .id(("show-ep-add-btn", row_key))
                        .relative()
                        .flex_none()
                        .when(poster, |d| d.w(px(32.)).h(px(28.)))
                        .when(!poster, |d| d.size(px(32.)))
                        .when(poster, |d| {
                            d.rounded_full()
                                .bg(crate::theme::tokens::fixed_rgba_ffffff12())
                                .border_1()
                                .border_color(btn_bd)
                                .child(self.rt.motion().hover_wash(
                                    add_key.clone(),
                                    btn_wash,
                                    px(999.),
                                ))
                        })
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .text_size(crate::ui::fs(15.))
                        .font_family(MONO)
                        .text_color(add_col)
                        .when(poster, |d| {
                            d.child(crate::icons::icon("plus", 12., add_col.into()))
                        })
                        .when(!poster, |d| d.child("＋"))
                        .child(self.rt.motion().hover_probe(&add_key, &add_key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            if !this.library.queue().iter().any(|q| q.id == ep_add.id) {
                                this.library.queue_mut().push(ep_add.clone());
                                this.save();
                            }
                            this.toast("已加入队列", cx);
                        })),
                ),
        )
        .on_click(cx.listener(move |this, _, _, cx| {
            this.open_episode_detail(ep_row.id.clone(), cx);
        }))
    }

    /// 右卡：节目资料（类型 / Feed / 文字稿 / 宿主）+ 复制 Feed。
    pub(in crate::pages) fn show_info_card(
        &mut self,
        p: &Palette,
        show: &crate::data::Show,
        builtin: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let kind = if builtin { "内置" } else { "站外" };
        let feed_kind = if builtin {
            "增强 RSS"
        } else if show.feed.trim().is_empty() {
            "—"
        } else {
            "站外 RSS"
        };
        let transcript = if builtin { "双语词级" } else { "无" };
        let host = if builtin {
            "本站 GitHub Pages".to_string()
        } else {
            let h = crate::app::show_host(&show.feed);
            if h.is_empty() { "—".to_string() } else { h }
        };
        let rows: [(&str, String); 4] = [
            ("类型", kind.to_string()),
            ("Feed", feed_kind.to_string()),
            ("文字稿", transcript.to_string()),
            ("宿主", host),
        ];
        let poster = p.pack.poster();
        let mut kv = div().flex().flex_col().w_full();
        for (k, v) in rows.into_iter() {
            let r = div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.))
                .when(poster, |d| d.py(px(12.)).px(px(4.)))
                .when(!poster, |d| d.py(px(9.)))
                .border_b_1()
                .border_color(if poster {
                    crate::theme::tokens::white_08()
                } else {
                    p.line
                });
            kv = kv.child(
                r.child(
                    div()
                        .text_size(crate::ui::fs(12.5))
                        .line_height(crate::ui::fs(19.375))
                        .text_color(p.muted)
                        .child(k),
                )
                .child(
                    div()
                        .text_size(crate::ui::fs(12.5))
                        .line_height(crate::ui::fs(19.375))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .text_align(gpui::TextAlign::Right)
                        .child(v),
                ),
            );
        }
        let mut card = div()
            .w_full()
            .when(poster, |d| {
                d.mt(px(34.))
                    .p(px(0.))
                    .border_0()
                    .rounded(px(0.))
                    .bg(crate::theme::tokens::clear())
            })
            .when(!poster, |d| {
                d.p(px(18.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line)
                    .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                        px(2.)
                    } else if p.sharp {
                        px(0.)
                    } else {
                        px(12.)
                    })
            })
            .flex()
            .flex_col()
            .child(self.show_card_title(p, "节目资料", None, None))
            .child(kv);
        let feed_url = crate::app::show_absolute_feed(&show.feed);
        if !show.feed.trim().is_empty() {
            let key = "show-copy-feed";
            let col = self.rt.motion().hover_color(key, p.muted, p.ink);
            card = card.child(
                div().flex().pt(px(14.)).child(
                    div()
                        .id(key)
                        .relative()
                        .h(px(32.))
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .border_1()
                        .border_color(if p.pack == crate::theme::Pack::MinimalMaxi {
                            p.ink
                        } else {
                            p.line
                        })
                        .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                            px(999.)
                        } else {
                            p.r(8.)
                        })
                        .when(p.pack != crate::theme::Pack::MinimalMaxi, |d| {
                            d.font_family(MONO).text_size(crate::ui::fs(10.5))
                        })
                        .when(p.pack == crate::theme::Pack::MinimalMaxi, |d| {
                            d.font_family(p.font())
                                .text_size(crate::ui::fs(11.5))
                                .font_weight(FontWeight::BOLD)
                        })
                        .text_color(col)
                        .cursor_pointer()
                        .child("复制 Feed 地址")
                        .child(self.rt.motion().hover_probe(key, key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            crate::app::copy_to_clipboard(&feed_url);
                            this.toast("已复制 Feed 地址", cx);
                            cx.notify();
                        })),
                ),
            );
        }
        card
    }
}
