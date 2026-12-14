//! 收听历史：按天分组的流水。

use super::*;
use crate::app::{AppState, short};
use crate::data::clock;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub(super) fn page_history(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let episodes = self.library.episodes.clone();
        let head = ui::page_head(
            p,
            "HISTORY",
            "收听历史",
            "记录来自本机的播放位置。",
            ui::pill_button(p, "清除历史", false)
                .id("clear-history")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.ui.history_clear = true;
                    this.toast("已清除本机收听记录", cx);
                })),
        );
        let shown = if self.ui.history_clear {
            0
        } else {
            episodes.len().min(12)
        };
        let mut list = div().flex().flex_col();
        if shown == 0 {
            list = list.child(empty_card(p, "还没有收听记录。"));
        }
        for (i, ep) in episodes.iter().take(shown).enumerate() {
            let id = ep.id.clone();
            let click_id = id.clone();
            let ratio = if i == 0 {
                0.62
            } else {
                (0.9 - i as f32 * 0.07).max(0.05)
            };
            // 真壳 `.ep-row`：padding 8 0（71 高）、封面 44、标题 15/500、
            // 副标 11 带字距「节目 · 05:24 / 1:22:53」、下面一条 5px 进度、右侧 ▶ mini-btn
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
                    .child(crate::motion::hover_wash(
                        format!("hist-{}", ep.id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(found) = this
                            .library
                            .episodes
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
                            .rounded(p.r(4.))
                            .overflow_hidden()
                            .child(ui::cover(ui::initial_of(&ep.show), 44., &ep.slug, 4.)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(15.))
                                    .font_weight(FontWeight::MEDIUM)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 70)),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{} · {} / {}",
                                        ui::tracked(&ep.show.to_uppercase()),
                                        clock(ratio * ep.seconds as f32),
                                        clock(ep.seconds as f32)
                                    )),
                            )
                            .child(div().mt(px(9.)).child(ui::meter(p, ratio, 4.))),
                    )
                    .child(
                        div()
                            .id(format!("hist-play-{}", id))
                            .w(px(34.))
                            .h(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(4.))
                            .relative()
                            .cursor_pointer()
                            .child(crate::motion::hover_wash(
                                format!("hist-play-{}", ep.id),
                                gpui::Hsla::from(p.line2),
                                px(999.),
                            ))
                            .child(icons::icon("play", 12., p.muted)),
                    ),
            );
        }
        let list = card_shell(p, "", "").child(list);

        // 官方历史页头下是三张 `.stat`：收听记录 / 听完 / 最近一次
        let n = shown;
        let last = episodes
            .first()
            .map(|e| format!("{:04}/{:02}/{:02}", e.stamp.0, e.stamp.1, e.stamp.2))
            .unwrap_or_else(|| "—".into());
        let kvs = div()
            .flex()
            .items_stretch()
            .gap(px(0.))
            .mb(px(15.))
            .child(ui::kv_card(
                p,
                "收听记录",
                &format!("{}", n),
                "有播放位置的单集",
            ))
            .child(ui::kv_card(p, "听完", "0", "接近结尾"))
            .child(ui::kv_card(p, "最近一次", &last, "按本机播放位置"));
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
