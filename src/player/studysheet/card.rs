//! 当前句视图（真壳 study/ui.js:770 studyRenderCurrent 的本地部分）。

use gpui::prelude::*;
use gpui::*;

use super::{AppState, FS, LH};
use crate::theme::Palette;

impl AppState {
    // ——————————————————————— 当前句 / 其余三屏 ———————————————————————

    pub(super) fn study_card_view(&mut self, p: &Palette, cx: &mut Context<Self>) -> Stateful<Div> {
        let hide_zh = self.ui.study().hide_zh;
        let cue = self.study_current_cue();
        let mut body = div()
            .id("study-body")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .px(px(14.))
            .pt(px(12.))
            .pb(px(18.))
            .text_size(crate::ui::fs(FS))
            .line_height(crate::ui::fs(LH))
            .text_color(p.muted);

        let Some(cue) = cue else {
            return body.child(Self::study_empty(if self.current_episode().is_some() {
                "字幕加载中…"
            } else {
                "这一集没有可用的文字稿。"
            }));
        };

        body = body.child(
            div()
                .text_size(crate::ui::fs(14.))
                .line_height(crate::ui::fs(22.4))
                .font_family(p.font())
                .text_color(p.bright)
                .child(cue.en.clone()),
        );
        if !hide_zh && let Some(zh) = cue.zh.clone().filter(|s| !s.is_empty()) {
            body = body.child(div().py(px(8.)).child(zh));
        }

        let at = cue.t as f32;
        let mut acts = div().flex().flex_wrap().gap(px(8.)).my(px(11.));
        acts = acts.child(
            self.study_btn(p, "study-cur-play", "▶ 听本句", false)
                .on_click(cx.listener(move |this, _, _, cx| this.study_play(at, cx))),
        );
        acts = acts.child(
            self.study_btn(
                p,
                "study-cur-zh",
                if hide_zh {
                    "显示译文"
                } else {
                    "隐藏译文"
                },
                false,
            )
            .on_click(cx.listener(|this, _, _, cx| {
                this.ui.study_mut().hide_zh = !this.ui.study().hide_zh;
                cx.notify();
            })),
        );
        body = body.child(acts);

        body = body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .mb(px(8.))
                .child(self.study_ai_status(p, cx)),
        );
        body = body.child(self.study_analysis_actions(p, cx));
        body.child(self.study_analysis_result(p, cx))
    }
}
