//! 复习视图（真壳 study/ui.js:893 studyRenderReview）。

use gpui::prelude::*;
use gpui::*;

use super::GradeHover;
use super::{AppState, FS, LH};
use crate::pages::MONO;
use crate::store::VocabItem;
use crate::theme::Palette;

impl AppState {
    // ——————————————————————— 复习 ———————————————————————

    pub(super) fn study_review_view(
        &mut self,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Stateful<Div> {
        let now = crate::word::now_ms();
        let stats = self.library.study().stats(now);
        let due: Vec<VocabItem> = self
            .library
            .study()
            .due_items(now)
            .into_iter()
            .cloned()
            .collect();
        let reveal = self.ui.study().reveal;

        let mut body = div()
            .id("study-body")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .px(px(14.))
            .pt(px(12.))
            .pb(px(18.))
            .text_size(px(FS))
            .line_height(px(LH))
            .text_color(p.muted);

        if self.library.study().vocab.is_empty() {
            return body.child(Self::study_empty(
                "生词本还是空的。先在句子卡片里收几个词，再回来复习。",
            ));
        }

        body = body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .mt(px(2.))
                .child(Self::study_badge(p, format!("待复习 {}", due.len())))
                .child(Self::study_badge(p, format!("已掌握 {}", stats.known)))
                .child(Self::study_badge(
                    p,
                    format!("今日已复习 {}", stats.reviewed),
                )),
        );

        let Some(v) = due.first().cloned() else {
            // 队列清空：给出下一次到期时间（真壳同款文案）
            let next = self
                .library
                .study()
                .next_due()
                .map(|v| (mt_core::study::due_label(v.due, now), v.word.clone()));
            let mut sec = div()
                .mt(px(14.))
                .pt(px(11.))
                .border_t_1()
                .border_color(p.line2)
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(px(11.))
                        .text_color(p.accent2)
                        .child("今天清空了"),
                );
            let line = match next {
                Some((label, word)) => format!("下一次复习：{label}（{word}）"),
                None => "还没有排期的词条。".to_string(),
            };
            sec = sec.child(div().mt(px(7.)).child(line));
            return body.child(sec);
        };

        body = body.child(
            div()
                .mt(px(8.))
                .text_size(px(26.))
                .line_height(px(33.8))
                .font_family("Segoe UI")
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.bright)
                .child(v.word.clone()),
        );
        if !v.phonetic.is_empty() {
            body = body.child(
                div()
                    .font_family(MONO)
                    .text_size(px(11.))
                    .line_height(px(16.5))
                    .text_color(p.muted)
                    .child(v.phonetic.clone()),
            );
        }

        let mut acts = div().flex().flex_wrap().gap(px(8.)).my(px(11.));
        if v.start > 0. {
            let (start, end) = (v.start, v.end);
            acts = acts.child(
                self.study_btn(p, "study-rev-play", "▶ 听原句", false)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        // 有句尾就播一段（播完自动停），没有就退回只定位起点
                        if end > start {
                            this.study_play_range(start, end, 1, cx);
                        } else {
                            this.study_play(start, cx);
                        }
                    })),
            );
        }
        if !reveal {
            acts = acts.child(
                self.study_btn(p, "study-reveal", "显示答案", true)
                    .on_click(cx.listener(|this, _, _, cx| this.study_reveal(cx))),
            );
        }
        body = body.child(acts);

        if reveal {
            let mut ans = div()
                .ml(px(-2.))
                .border_l_2()
                .border_color(p.accent)
                .px(px(10.))
                .py(px(7.))
                .my(px(9.))
                .bg(p.accent.opacity(0.06))
                .child(
                    div()
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(if v.meaning.is_empty() {
                            "（没有释义）".to_string()
                        } else {
                            v.meaning.clone()
                        }),
                );
            if !v.example.is_empty() {
                ans = ans.child(div().mt(px(6.)).child(v.example.clone()));
            }
            if !v.example_zh.is_empty() {
                ans = ans.child(div().text_color(p.muted).child(v.example_zh.clone()));
            }
            if !v.source.is_empty() {
                ans = ans.child(
                    div()
                        .mt(px(6.))
                        .font_family(MONO)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(v.source.clone()),
                );
            }
            body = body.child(ans);

            let mut grade = div().flex().gap(px(4.)).mt(px(12.));
            for (g, label) in [(0u8, "忘记"), (1, "模糊"), (2, "记得"), (3, "很简单")] {
                let key = format!("study-grade-{g}");
                grade = grade.child(
                    div()
                        .id(key.clone())
                        .flex_1()
                        .h(px(30.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(10.))
                        .border_1()
                        .border_color(p.line2)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover_fade_border(self.rt.motion(), p, &key)
                        .child(label)
                        .on_click(cx.listener(move |this, _, _, cx| this.study_grade(g, cx))),
                );
            }
            body = body.child(grade).child(Self::study_empty(
                "忘记：10 分钟后；模糊/记得/很简单：按记忆曲线往后排。",
            ));
        } else {
            body = body.child(Self::study_empty(
                "先在心里回想，再显示答案。上下文已保存。",
            ));
        }
        body
    }
}
