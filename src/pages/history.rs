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
            "记录来自本机的播放位置。",
            ui::pill_button(self.rt.motion(), p, "清除历史", false)
                .id("clear-history")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.rt.saved_mut().progress.clear();
                    this.library.listen_log_mut().clear();
                    *this.ui.history_clear_mut() = true;
                    this.save();
                    this.toast("已清除本机收听记录", cx);
                    cx.notify();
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
        let console = p.kind == crate::theme::Kind::Console;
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
                    .py(px(8.))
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
                                    .text_size(px(if console { 15. } else { 14. }))
                                    .line_height(px(if console { 20.25 } else { 20. }))
                                    .font_weight(FontWeight::MEDIUM)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 78)),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .when(console, |d| d.font_family("Consolas"))
                                    .text_size(px(11.))
                                    .line_height(px(15.4))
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
                            .w(px(if console { 32. } else { 34. }))
                            .h(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .when(!console, |d| d.rounded(p.r(4.)))
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("hist-play-{}", ep.id),
                                gpui::Hsla::from(p.line2),
                                px(if console { 0. } else { 999. }),
                            ))
                            .child(icons::icon("play", 12., p.muted)),
                    ),
            );
        }
        let list = if console && entries.is_empty() {
            Self::con_empty(p, "还没有收听记录。", None, 210., 0.)
        } else {
            card_shell(p, "", "").child(list)
        };

        // 官方历史页头下是三张 `.stat`：收听记录 / 听完 / 最近一次
        let n = entries.len();
        let finished = entries
            .iter()
            .filter(|(ep, pos)| ep.seconds > 0 && *pos >= ep.seconds as f32 - 30.)
            .count();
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
            .gap(px(0.))
            .mb(px(16.))
            .child(ui::kv_card(
                p,
                "收听记录",
                &format!("{}", n),
                "有播放位置的单集",
            ))
            .child(ui::kv_card(p, "听完", &format!("{}", finished), "接近结尾"))
            .child(ui::kv_card(p, "最近一次", &last, ""));
        div()
            .flex()
            .flex_col()
            // 真壳 `.page{padding:26px 26px 46px}`
            .when(p.kind == crate::theme::Kind::Console, |el| {
                el.px(px(26.)).pt(px(26.)).pb(px(46.))
            })
            .child(head)
            .child(kvs)
            .child(list)
    }
}
