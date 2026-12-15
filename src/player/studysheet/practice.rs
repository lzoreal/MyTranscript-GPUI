//! 练习视图（真壳 `study/ui.js:939 studyStartExercise` / `952 studyRenderPractice`
//! / `1000 studyCheckExercise`）。
//!
//! 两种练法都不调模型，全在本机算：
//! - **填空**：挖掉当前句里最有信息量的词（最长纯词），输入比对忽略大小写与空白；
//! - **听写**：先听原句，再写整句，按词逐位比对算正确率，≥90% 判过。
//!
//! 「听本句」要播到句尾就停（真壳 `studyPlayCue(cue,1)`），靠 `practice.stop_at`
//! 让 tick 在句尾收手——不然会一路播到下一句，练习就没意义了。

use gpui::prelude::*;
use gpui::*;

use super::{AppState, FS, LH};
use crate::form::Field;
use crate::state::ui::PracticeKind;
use crate::theme::Palette;

/// `.study-ok` / `.study-bad` 的固定色（真壳写死十六进制，不走主题变量）。
/// GPUI 的 `rgba()` 吃 `0xRRGGBBAA`，所以末尾带 `ff` 表示不透明。
impl AppState {
    /// 当前句的练习上下文：`(key, 句序号, 句子)`。没有字幕时给 `None`。
    fn practice_ctx(&self) -> Option<(String, usize, crate::transcript::Cue)> {
        let ep = self.current_episode()?;
        let ci = self.cue_index_at(self.library.elapsed())?;
        // 只 clone 这一句（原来 clone 整份 907 句稿子）
        let cue = self.cues_ref().get(ci)?.clone();
        Some((format!("{}:{}", ep.id, ci), ci, cue))
    }

    /// 开一道题（真壳 `studyStartExercise(type)`）。
    pub(super) fn study_start_exercise(&mut self, kind: PracticeKind, cx: &mut Context<Self>) {
        let Some((key, _, cue)) = self.practice_ctx() else {
            return;
        };
        let words: Vec<&str> = cue.words.iter().map(|w| w.text.as_str()).collect();
        let target = mt_core::practice::target_word(words, &cue.en);
        let sentence = match kind {
            PracticeKind::Cloze => mt_core::practice::cloze(&cue.en, &target),
            PracticeKind::Dictation => String::new(),
        };
        let p = self.ui.practice_mut();
        p.kind = Some(kind);
        p.key = key;
        p.target = target.clone();
        p.sentence = sentence;
        p.answer = cue.en.clone();
        p.input.clear();
        p.checked = false;
        p.correct = false;
        p.pct = 0;
        p.show = false;
        crate::log_info!(
            "study",
            "开题 {:?} 挖空词 {} elapsed={:.1} playing={}",
            kind,
            target,
            self.library.elapsed(),
            self.library.playing()
        );
        // 输入框换一份草稿：真壳每次出题都是空 input
        *self.ui.field_sel_mut() = (0, 0);
        cx.notify();
    }

    /// 检查答案 / 显示答案（真壳 `studyCheckExercise(showOnly)`）。
    pub(crate) fn study_check_exercise(&mut self, show_only: bool, cx: &mut Context<Self>) {
        if self.ui.practice().kind.is_none() {
            return;
        }
        if show_only {
            self.ui.practice_mut().show = true;
            self.ui.practice_mut().checked = false;
            cx.notify();
            return;
        }
        let p = self.ui.practice().clone();
        let (correct, pct) = match p.kind {
            Some(PracticeKind::Cloze) => {
                let ok = mt_core::practice::check_cloze(&p.input, &p.target);
                (ok, if ok { 100 } else { 0 })
            }
            Some(PracticeKind::Dictation) => {
                let pct = mt_core::practice::dictation_pct(&p.input, &p.answer);
                (pct >= 90, pct)
            }
            None => (false, 0),
        };
        crate::log_info!(
            "study",
            "检查 input={:?} 判定 correct={} pct={}",
            self.ui.practice().input,
            correct,
            pct
        );
        self.ui.practice_mut().correct = correct;
        self.ui.practice_mut().pct = pct;
        self.ui.practice_mut().checked = true;
        // 填空错了把目标词标成「学习中」（真壳 `studyMarkWord(target,'learning')`）
        if !correct && p.kind == Some(PracticeKind::Cloze) && !p.target.is_empty() {
            self.library
                .study_mut()
                .mark(&p.target, Some(crate::store::STATUS_LEARNING));
            self.save();
        }
        cx.notify();
    }

    /// 换一句（真壳 `nextEx`）：清掉本题，跳到下一句起点，回到「选练法」。
    pub(super) fn study_next_exercise(&mut self, cx: &mut Context<Self>) {
        let Some((_, ci, _cue)) = self.practice_ctx() else {
            return;
        };
        crate::log_info!("study", "换一句");
        let next = self.cues_ref().get(ci + 1).cloned();
        *self.ui.practice_mut() = Default::default();
        if let Some(next) = next {
            let at = next.t as f32;
            self.set_elapsed(at);
        }
        cx.notify();
    }

    /// 听本句：播到句尾自动停（真壳 `studyPlayCue(cue, 1)`）。
    pub(super) fn study_play_cue(&mut self, cx: &mut Context<Self>) {
        self.study_play_cue_loops(1, cx);
    }

    /// 听本句连播 `loops` 遍（真壳练习屏的「循环 3 次」）。
    pub(super) fn study_play_cue_loops(&mut self, loops: u8, cx: &mut Context<Self>) {
        let Some((_, ci, cue)) = self.practice_ctx() else {
            return;
        };
        // 落点比句首多 20ms：`cue_index_at` 在句与句的交界上按 `t >= start` 取句，
        // 正好等于边界时会被判回上一句，练习的 key 随之重建、题面当场作废。
        let start = cue.t as f32 + 0.02;
        let end = cue.t as f32 + self.cue_span_at(ci);
        crate::log_info!("study", "听本句 {start:.2}..{end:.2} ×{loops}");
        self.ui.practice_mut().stop_at = None;
        self.study_play_range(start, end, loops, cx);
        cx.notify();
    }

    /// 练习屏。
    pub(super) fn study_practice_view(
        &mut self,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Stateful<Div> {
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

        let Some((key, _, _cue)) = self.practice_ctx() else {
            return body.child(Self::study_empty(if self.current_episode().is_some() {
                "字幕加载中…"
            } else {
                "这一集没有可用的文字稿。"
            }));
        };

        // 换句之后原来的题作废（真壳按 key 重建 `studyExercise`）
        if self.ui.practice().kind.is_some() && self.ui.practice().key != key {
            crate::log_info!("study", "换句重建 {} -> {}", self.ui.practice().key, key);
            *self.ui.practice_mut() = Default::default();
        }

        if self.ui.practice().kind.is_none() {
            body = body.child(
                div()
                    .flex()
                    .flex_wrap()
                    .gap(px(8.))
                    .my(px(11.))
                    .child(
                        self.study_btn(p, "study-ex-cloze", "填空练习", true)
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.study_start_exercise(PracticeKind::Cloze, cx)
                            })),
                    )
                    .child(
                        self.study_btn(p, "study-ex-dict", "听写练习", false)
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.study_start_exercise(PracticeKind::Dictation, cx)
                            })),
                    ),
            );
            return body.child(Self::study_empty(
                "填空：挖掉原句里最有信息量的词。听写：先听原句，再写下你听到的内容。两者都不调用 LLM。",
            ));
        }

        // 显示答案：整屏换成答案页（真壳 `studyCheckExercise(true)`）
        if self.ui.practice().show {
            let answer = if self.ui.practice().kind == Some(PracticeKind::Cloze) {
                self.ui.practice().target.clone()
            } else {
                self.ui.practice().answer.clone()
            };
            return body
                .child(Self::study_section_title(p, "答案"))
                .child(div().mb(px(8.)).text_color(p.ink).child(answer))
                .child(
                    div().flex().items_center().child(
                        self.study_btn(p, "study-ex-back", "继续练习", false)
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.practice_mut().show = false;
                                this.ui.practice_mut().checked = false;
                                cx.notify();
                            })),
                    ),
                );
        }

        let kind = self.ui.practice().kind.unwrap_or(PracticeKind::Cloze);
        let cloze_on = kind == PracticeKind::Cloze;

        body = body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .my(px(11.))
                .child(Self::study_toggle(
                    p,
                    "study-ex-t-cloze",
                    "填空",
                    cloze_on,
                    cx,
                ))
                .child(Self::study_toggle(
                    p,
                    "study-ex-t-dict",
                    "听写",
                    !cloze_on,
                    cx,
                ))
                .child(
                    self.study_btn(p, "study-ex-play", "▶ 听本句", false)
                        .on_click(cx.listener(|this, _, _, cx| this.study_play_cue(cx))),
                )
                // 真壳练习屏的复读按钮：同一句连播 3 遍再停
                .child(
                    self.study_btn(p, "study-ex-loop", "循环 3 次", false)
                        .on_click(cx.listener(|this, _, _, cx| this.study_play_cue_loops(3, cx))),
                )
                .child(
                    self.study_btn(p, "study-ex-next", "换一句", false)
                        .on_click(cx.listener(|this, _, _, cx| this.study_next_exercise(cx))),
                ),
        );

        if cloze_on {
            body = body.child(
                div()
                    .mb(px(10.))
                    .font_family("Georgia")
                    .text_size(px(14.))
                    .line_height(px(22.4))
                    .text_color(p.bright)
                    .child(self.ui.practice().sentence.clone()),
            );
        } else {
            body = body.child(Self::study_empty(
                "听原句，然后写下你听到的完整句子。可以重复听。",
            ));
        }

        let ph = if cloze_on {
            "填入被挖掉的词"
        } else {
            "写下你听到的句子"
        };
        let input = self.input_row_as(p, Field::StudyAnswer, ph, 402., 38., cx);
        body = body.child(div().my(px(8.)).child(input));

        body = body.child(
            div()
                .flex()
                .flex_wrap()
                .gap(px(8.))
                .child(
                    self.study_btn(p, "study-ex-check", "检查答案", true)
                        .on_click(
                            cx.listener(|this, _, _, cx| this.study_check_exercise(false, cx)),
                        ),
                )
                .child(
                    self.study_btn(p, "study-ex-show", "显示答案", false)
                        .on_click(
                            cx.listener(|this, _, _, cx| this.study_check_exercise(true, cx)),
                        ),
                ),
        );

        if self.ui.practice().checked {
            let (correct, pct, kind_t) = (
                self.ui.practice().correct,
                self.ui.practice().pct,
                self.ui.practice().kind,
            );
            let verdict = if correct {
                "✓ 正确".to_string()
            } else if kind_t == Some(PracticeKind::Dictation) {
                format!("正确率约 {pct}%")
            } else {
                "再试一次".to_string()
            };
            let color = if correct {
                crate::theme::tokens::practice_ok()
            } else {
                crate::theme::tokens::practice_bad()
            };
            let answer = if kind_t == Some(PracticeKind::Cloze) {
                self.ui.practice().target.clone()
            } else {
                self.ui.practice().answer.clone()
            };
            body = body.child(
                div()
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
                            .text_color(color)
                            .child(verdict),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_color(p.muted)
                            .child(format!("答案：{answer}")),
                    ),
            );
        }
        body
    }

    /// `.study-toggle`：`1px line2` / 透明底；按下态 `accent 55% 描边 + accent 12% 底 + bright 字`。
    fn study_toggle(
        p: &Palette,
        key: &str,
        label: &str,
        on: bool,
        cx: &mut Context<Self>,
    ) -> Stateful<Div> {
        let kind = if label == "填空" {
            PracticeKind::Cloze
        } else {
            PracticeKind::Dictation
        };
        let mut d = div()
            .id(key.to_string())
            .h(px(26.))
            .px(px(9.))
            .flex()
            .items_center()
            .justify_center()
            .rounded(p.r(8.))
            .border_1()
            .text_size(px(11.))
            .line_height(px(14.3))
            .cursor_pointer()
            .child(label.to_string());
        d = if on {
            d.border_color(p.accent.opacity(0.55))
                .bg(p.accent.opacity(0.12))
                .text_color(p.bright)
        } else {
            d.border_color(p.line2)
                .bg(p.panel.opacity(0.))
                .text_color(p.muted)
        };
        d.on_click(cx.listener(move |this, _, _, cx| this.study_start_exercise(kind, cx)))
    }

    /// `.study-section h4`：mono 11、字距 .16em、accent2。
    fn study_section_title(p: &Palette, title: &str) -> Div {
        div()
            .mt(px(14.))
            .pt(px(11.))
            .border_t_1()
            .border_color(p.line2)
            .mb(px(7.))
            .font_family(crate::pages::MONO)
            .text_size(px(11.))
            .line_height(px(15.4))
            .text_color(p.accent2)
            .child(title.to_string())
    }
}
