//! 问答屏（真壳 `study/ui.js:1450 studyRenderAsk` + `:1436 studyAskMsgHTML`）。
//!
//! 结构：说明段 → 建议问题（无历史时）→ 对话流 → 载入态 → 输入框 + 提问。
//! 回答里的引用按钮点一下跳到那句原句。

use gpui::prelude::*;
use gpui::*;
use mt_core::study_ai;

use super::{AppState, FS, LH};
use crate::pages::MONO;
use crate::theme::Palette;

impl AppState {
    pub(super) fn study_ask_view(&mut self, p: &Palette, cx: &mut Context<Self>) -> Stateful<Div> {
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

        if self.current_episode().is_none() {
            return body.child(Self::study_empty("先选择一集。"));
        }
        body = body.child(
            div()
                .py(px(4.))
                .child("问这一集的内容。答案只依据本集文字稿，引用按钮直接跳到原句；文字稿里没有的内容它会直说不知道。"),
        );

        let turns = self.ui.study_ai().ask.turns.clone();
        let busy = turns.iter().any(|t| t.busy);
        if turns.is_empty() {
            let cur = self.study_current_cue().map(|c| c.en).unwrap_or_default();
            let mut row = div().flex().flex_wrap().gap(px(8.)).my(px(9.));
            for (i, q) in study_ai::ask_suggestions(&cur).into_iter().enumerate() {
                let short = if q.chars().count() > 20 {
                    format!("{}…", q.chars().take(20).collect::<String>())
                } else {
                    q.clone()
                };
                let ask = q.clone();
                row = row.child(
                    self.study_btn(p, format!("study-ask-s{i}"), &short, false)
                        .on_click(cx.listener(move |this, _, _, cx| this.study_ask(&ask, cx))),
                );
            }
            body = body.child(row);
        }

        let mut log = div().flex().flex_col().gap(px(8.)).my(px(6.));
        for (i, t) in turns.iter().enumerate() {
            // 用户气泡
            log = log.child(
                div().flex().justify_end().child(
                    div()
                        .max_w(px(280.))
                        .px(px(10.))
                        .py(px(7.))
                        .rounded(p.r(8.))
                        .bg(p.accent.opacity(0.14))
                        .border_1()
                        .border_color(p.accent.opacity(0.28))
                        .text_size(px(FS))
                        .line_height(px(LH))
                        .text_color(p.ink)
                        .child(t.q.clone()),
                ),
            );
            // 机器人气泡
            let mut bubble = div()
                .flex()
                .flex_col()
                .px(px(10.))
                .py(px(7.))
                .rounded(p.r(8.))
                .border_1()
                .border_color(if t.error.is_some() { p.line } else { p.line2 })
                .bg(p.panel2.opacity(0.7))
                .text_size(px(FS))
                .line_height(px(LH))
                .text_color(if t.error.is_some() { p.muted } else { p.ink });
            if t.busy {
                bubble = bubble.child("正在读文字稿并回答…");
            } else {
                bubble = bubble.child(t.a.clone());
                if !t.cites.is_empty() {
                    // 只取要用的句号与起点，别 clone 整份稿子（907 句深拷贝）
                    let cites: Vec<(u32, f32)> = {
                        let cues = self.cues_ref();
                        t.cites
                            .iter()
                            .filter_map(|ci| cues.get(*ci as usize).map(|c| (*ci, c.t as f32)))
                            .collect()
                    };
                    let mut src = div().flex().flex_wrap().gap(px(6.)).mt(px(7.));
                    for (j, (_ci, at)) in cites.iter().enumerate() {
                        let at = *at;
                        src = src.child(
                            self.study_btn(
                                p,
                                format!("study-cite-{i}-{j}"),
                                &format!("▶ {}", mt_core::clock(at)),
                                false,
                            )
                            .on_click(cx.listener(
                                move |this, _, _, cx| {
                                    this.study_play(at, cx);
                                },
                            )),
                        );
                    }
                    bubble = bubble
                        .child(
                            div()
                                .mt(px(7.))
                                .font_family(MONO)
                                .text_size(px(10.))
                                .line_height(px(14.))
                                .text_color(p.dim)
                                .child("依据"),
                        )
                        .child(src);
                }
            }
            log = log.child(bubble);
        }
        body = body.child(log);

        // 输入框 + 提问
        let input = self.input_row_as(
            p,
            crate::form::Field::AskInput,
            "例如：这集说的三个方法是什么？",
            320.,
            40.,
            cx,
        );
        body = body.child(
            div()
                .flex()
                .items_end()
                .gap(px(8.))
                .mt(px(10.))
                .child(input)
                .child(
                    self.study_btn(p, "study-ask-send", "提问", true)
                        .on_click(cx.listener(|this, _, _, cx| {
                            let q = this.ui.study_ai().ask.input.clone();
                            this.study_ask(&q, cx);
                        })),
                )
                .when(busy, |d| d.opacity(0.5)),
        );
        body
    }
}
