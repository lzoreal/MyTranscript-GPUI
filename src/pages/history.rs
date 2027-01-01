//! 收听历史：按天分组的流水。

use super::*;
use crate::app::short;
use crate::data::{Episode, clock};
use crate::icons;
use crate::ui::{self};

impl AppState {
    pub(super) fn page_history(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let episodes = self.library.episodes().clone();
        let head = ui::page_head(
            p,
            "HISTORY",
            "收听历史",
            "",
            ui::pill_button(self.rt.motion(), p, "清除历史", false)
                .id("clear-history")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.request_confirm(crate::state::ui::ConfirmAction::ClearHistory, cx);
                })),
        );
        let cleared = self.ui.history_clear();
        let cur_id = self.library.current_episode().map(|e| e.id.clone());
        let mut entries: Vec<(Episode, f32)> = Vec::new();
        if !cleared {
            if let Some(cur) = self.library.current_episode().cloned() {
                let pos = self.library.elapsed().max(0.);
                if pos > 1. {
                    entries.push((cur, pos));
                }
            }
            for item in self.rt.saved().progress.iter().rev() {
                if cur_id.as_deref() == Some(item.id.as_str()) || item.pos <= 1. {
                    continue;
                }
                if let Some(ep) = episodes.iter().find(|e| e.id == item.id && e.seconds > 0) {
                    entries.push((ep.clone(), item.pos));
                }
            }
        }
        let total_count = entries.len();
        let total_finished = entries
            .iter()
            .filter(|(ep, pos)| ep.seconds > 0 && *pos >= ep.seconds as f32 - 30.)
            .count();
        let q = self.ui.hist_q().trim().to_lowercase();
        if !q.is_empty() {
            entries.retain(|(ep, _)| {
                ep.title.to_lowercase().contains(&q) || ep.show.to_lowercase().contains(&q)
            });
        }
        let console = p.kind == crate::theme::Kind::Console || p.pack.poster();
        let mut list = div().flex().flex_col();
        for (i, (ep, pos)) in entries.iter().enumerate() {
            let id = ep.id.clone();
            let click_id = id.clone();
            let ratio = (pos / ep.seconds.max(1) as f32).clamp(0., 1.);
            // 真壳 console `.page.active .ep-row`：padding 8 0、封面 44 直角描边、
            // 标题 13.5/500 无衬线、副标 11 mono 大写带字距、4px 渐变进度条、右侧 ▶ mini-btn。
            list = list.child(
                div()
                    .id(format!("hist-{}", id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .when(p.pack.island(), |d| d.py(px(12.)))
                    .when(!p.pack.island(), |d| d.py(px(8.)))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .relative()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("hist-{}", ep.id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(found) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(found, cx);
                        }
                    }))
                    .child(
                        div()
                            .size(px(44.))
                            .flex_none()
                            .when(console, |d| d.border_1().border_color(p.line2))
                            .when(!console, |d| d.rounded(p.r(8.)))
                            .overflow_hidden()
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&ep.show),
                                44.,
                                &ep.slug,
                                if console { 0. } else { 8. },
                            )),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .when(console, |d| d.font_family("Segoe UI"))
                                    .when(!console, |d| d.font_family(p.font()))
                                    // 真壳 console `.page.active .ep-row .ep-title` 用 `--fs-body` 15px / 1.35。
                                    .text_size(crate::ui::fs(if console { 15. } else { 14. }))
                                    .line_height(crate::ui::fs(if console { 20.25 } else { 20. }))
                                    .font_weight(FontWeight::MEDIUM)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 78)),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .when(console, |d| d.font_family("Consolas"))
                                    .text_size(crate::ui::fs(11.))
                                    .line_height(crate::ui::fs(15.4))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(if console {
                                        format!(
                                            "{} · {} / {}",
                                            ui::tracked(&ep.show.to_uppercase()),
                                            clock(*pos),
                                            clock(ep.seconds as f32)
                                        )
                                    } else {
                                        format!(
                                            "{} · {} / {}",
                                            ep.show,
                                            clock(*pos),
                                            clock(ep.seconds as f32)
                                        )
                                    }),
                            )
                            .child(div().mt(px(9.)).child(ui::meter(p, ratio, 4.))),
                    )
                    .child(
                        div()
                            .id(format!("hist-play-{}", id))
                            .h(px(32.))
                            .px(px(10.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .gap(px(if p.pack.island() { 6. } else { 5. }))
                            .rounded(p.r(if console && !p.pack.island() {
                                8.
                            } else if p.pack.island() {
                                999.
                            } else {
                                4.
                            }))
                            .when(p.pack.island(), |d| d.h(px(30.)).px(px(8.)))
                            .border_1()
                            .border_color(p.line)
                            .when(!console || p.pack.island(), |d| d.border_0())
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("hist-play-{}", ep.id),
                                gpui::Hsla::from(p.line2),
                                px(if console { 8. } else { 999. }),
                            ))
                            .child(icons::icon("play", 11., p.muted))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(if p.pack.island() {
                                        12.
                                    } else {
                                        11.
                                    }))
                                    .font_weight(if p.pack.island() {
                                        FontWeight::MEDIUM
                                    } else {
                                        FontWeight::NORMAL
                                    })
                                    .text_color(p.muted)
                                    .child(if p.pack.island() {
                                        if *pos >= 1. {
                                            "继\u{2009}续"
                                        } else {
                                            "播\u{2009}放"
                                        }
                                    } else if *pos >= 1. {
                                        "继续"
                                    } else {
                                        "播放"
                                    }),
                            )
                            .tooltip(ui::tip(if *pos >= 1. {
                                "从上次位置继续播放"
                            } else {
                                "播放这一集"
                            })),
                    )
                    .child({
                        let rm_id = id.clone();
                        let rm_pos = *pos;
                        let rm_key = format!("hist-rm-{}", id);
                        let rm_base = div()
                            .id(rm_key.clone())
                            .relative()
                            .size(px(28.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(if console { 8. } else { 4. }))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                rm_key.clone(),
                                gpui::Hsla::from(p.line2),
                                p.r(if console { 8. } else { 4. }),
                            ))
                            .child(icons::icon(
                                "x",
                                12.,
                                gpui::Rgba::from(
                                    self.rt.motion().hover_color(&rm_key, p.muted, p.ink),
                                ),
                            ));
                        self.rt.motion().hover_fade(
                            rm_key,
                            crate::theme::tokens::clear(),
                            crate::theme::tokens::clear(),
                            p.muted,
                            p.ink,
                        )(rm_base)
                        .tooltip(ui::tip("从历史中移除这条记录"))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            let cur = this.library.current_episode().map(|e| e.id.clone());
                            if cur.as_deref() == Some(rm_id.as_str()) {
                                this.set_elapsed(0.);
                            } else {
                                this.rt.saved_mut().progress.retain(|p| p.id != rm_id);
                                this.save();
                            }
                            this.toast_undo(
                                "已从历史移除",
                                crate::state::ui::UndoAction::HistoryProgress {
                                    id: rm_id.clone(),
                                    pos: rm_pos,
                                },
                                cx,
                            );
                            cx.notify();
                        }))
                    }),
            );
        }
        let has_any_hist = total_count > 0;
        let list =
            if entries.is_empty() && !has_any_hist {
                if console {
                    Self::con_empty(
                        p,
                        "history",
                        "还没有收听记录。",
                        Some(
                            ui::pill_button(self.rt.motion(), p, "去播客库", false)
                                .id("hist-go-lib")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(crate::app::Page::Library, cx)
                                }))
                                .into_any_element(),
                        ),
                        210.,
                        0.,
                    )
                } else {
                    // 真壳 `renderHistory`：没有任何记录时是「还没有收听记录。」，
                    // 不能误用有历史但筛选无结果的「换个关键词」文案。
                    Self::con_empty(p, "history", "还没有收听记录。", None, 190., 0.)
                }
            } else if entries.is_empty() {
                Self::con_empty(
                    p,
                    "search",
                    "没有匹配的历史记录。",
                    Some(
                        ui::pill_button(self.rt.motion(), p, "清除搜索", false)
                            .id("hist-clear-q")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.hist_q_mut().clear();
                                *this.ui.field_focus_mut() = None;
                                cx.notify();
                            }))
                            .into_any_element(),
                    ),
                    190.,
                    0.,
                )
            } else {
                card_shell(p, "", "").child(list)
            };
        let searchbar = if has_any_hist {
            Some(self.filter_bar(p, crate::form::Field::HistQ, cx))
        } else {
            None
        };

        // 官方历史页头下是三张 `.stat`：收听记录 / 听完 / 最近一次
        let n = total_count;
        let finished = total_finished;
        let last = self
            .library
            .listen_log()
            .last()
            .filter(|l| l.at > 0)
            .map(|l| {
                let (y, m, d) = mt_core::time::ymd(l.at + 8 * 3_600_000);
                format!("{y:04}/{m:02}/{d:02}")
            })
            .unwrap_or_else(|| "—".into());
        let kvs = div()
            .flex()
            .items_stretch()
            // AES-01：海报墙下三列读数没有卡片边框，靠 32px 留白分开。
            .gap(px(if p.pack.poster() { 32. } else { 0. }))
            .mb(px(16.))
            .child(ui::kv_card_hist(p, "收听记录", &format!("{}", n), ""))
            .child(ui::kv_card_hist(p, "听完", &format!("{}", finished), ""))
            .child(ui::kv_card_hist(p, "最近一次", &last, ""));
        let mut root = div()
            .flex()
            .flex_col()
            // 真壳 `.page{padding:26px 26px 46px}`
            .when(p.kind == crate::theme::Kind::Console, |el| {
                el.px(px(26.)).pt(px(26.)).pb(px(46.))
            })
            .child(head)
            .child(kvs);
        if let Some(bar) = searchbar {
            root = root.child(bar);
        }
        root.child(list)
    }
}
