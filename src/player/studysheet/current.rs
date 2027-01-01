//! 当前句分析屏（真壳 `study/ui.js:770 studyRenderCurrent` + `:590 studyCardHTML`）。
//!
//! 结构对齐真壳：句子 → 动作行（听本句/译文/自动暂停）→ 分析按钮 + 状态 →
//! 参考译文 / 直译 / 这句话在说什么 / 换一种说法 / 语法点 / 词汇与表达 /
//! 俚语与固定搭配。模型没给合法 JSON 时只摊「模型原文」。

use gpui::prelude::*;
use gpui::*;
use mt_core::study_ai::{Current, Phrase, VocabNote};

use super::{AppState, FS, LH};
use crate::pages::MONO;
use crate::theme::Palette;

impl AppState {
    /// `.study-section h4`：mono 11 / accent2 / 上间距 12。
    pub(super) fn study_h4(p: &Palette, text: &str) -> Div {
        div()
            .mt(px(13.))
            .mb(px(4.))
            .font_family(MONO)
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(15.4))
            .text_color(p.accent2)
            .child(text.to_string())
    }

    /// 分析按钮 + 缓存徽标 + 失败重试（真壳 785-797）。
    pub(super) fn study_analysis_actions(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let key = self.study_card_key().map(|(k, _)| k).unwrap_or_default();
        let busy = self.ui.study_ai().card.busy;
        let has = self.ui.study_ai().card.at(&key).is_some();
        let mut row = div()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(8.))
            .mt(px(2.));
        row = row.child(
            self.study_btn(
                p,
                "study-analyze",
                if has {
                    "重新分析当前句"
                } else {
                    "分析当前句"
                },
                !has,
            )
            .on_click(cx.listener(move |this, _, _, cx| this.study_analyze_current(has, cx))),
        );
        row = row.child(Self::study_badge(
            p,
            if has {
                "已缓存"
            } else if busy {
                "分析中"
            } else {
                "按需调用"
            },
        ));
        if busy {
            row = row.child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child("正在分析当前句…"),
            );
        }
        row
    }

    /// 分析结果区：错误 / 原文 / 七个 section。
    pub(super) fn study_analysis_result(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let key = self.study_card_key().map(|(k, _)| k).unwrap_or_default();
        let mut out = div().flex().flex_col();
        if self.ui.study_ai().card.key == key
            && let Some(err) = self.ui.study_ai().card.error.clone()
        {
            out =
                out.child(Self::study_h4(p, "分析失败"))
                    .child(
                        div()
                            .text_size(crate::ui::fs(FS))
                            .line_height(crate::ui::fs(LH))
                            .text_color(p.muted)
                            .child(err),
                    )
                    .child(self.study_btn(p, "study-retry", "重试", false).on_click(
                        cx.listener(|this, _, _, cx| this.study_analyze_current(true, cx)),
                    ));
            return out;
        }
        let Some(data) = self.ui.study_ai().card.at(&key).cloned() else {
            return out;
        };
        out = out.child(self.study_card_sections(p, &data, cx));
        out
    }

    fn study_card_sections(&self, p: &Palette, d: &Current, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        if !d.raw.is_empty() {
            return out.child(Self::study_h4(p, "模型原文")).child(
                div()
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .text_color(p.muted)
                    .child(d.raw.clone()),
            );
        }
        let section = |title: &str, body: &str| {
            div()
                .flex()
                .flex_col()
                .child(Self::study_h4(p, title))
                .child(
                    div()
                        .text_size(crate::ui::fs(FS))
                        .line_height(crate::ui::fs(LH))
                        .text_color(p.ink)
                        .child(body.to_string()),
                )
        };
        if !d.translation.is_empty() {
            out = out.child(section("参考译文", &d.translation));
        }
        if !d.literal.is_empty() && d.literal != d.translation {
            out = out.child(section("直译", &d.literal));
        }
        if !d.explanation.is_empty() {
            out = out.child(section("这句话在说什么", &d.explanation));
        }
        if !d.paraphrase.is_empty() {
            out = out.child(section("换一种说法", &d.paraphrase));
        }
        if !d.grammar.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "语法点"));
            for g in &d.grammar {
                block = block.child(
                    div()
                        .mb(px(4.))
                        .text_size(crate::ui::fs(FS))
                        .line_height(crate::ui::fs(LH))
                        .text_color(p.muted)
                        .child(
                            div()
                                .flex()
                                .flex_wrap()
                                .items_baseline()
                                .child(
                                    div()
                                        .mr(px(6.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .child(g.point.clone()),
                                )
                                .child(div().child(g.detail.clone())),
                        ),
                );
            }
            out = out.child(block);
        }
        if !d.vocabulary.is_empty() {
            let mut block = div()
                .flex()
                .flex_col()
                .child(Self::study_h4(p, "词汇与表达"));
            for (i, v) in d.vocabulary.iter().enumerate() {
                block = block.child(self.study_note_card(p, i, v, cx));
            }
            out = out.child(block);
        }
        if !d.phrases.is_empty() {
            let mut block = div()
                .flex()
                .flex_col()
                .child(Self::study_h4(p, "俚语与固定搭配"));
            for (i, ph) in d.phrases.iter().enumerate() {
                block = block.child(self.study_phrase_card(p, i, ph, cx));
            }
            out = out.child(block);
        }
        out
    }

    /// `.study-vocab` 卡：词 + 音标 + 释义 + 例句 + 词根 + ＋生词本。
    pub(super) fn study_note_card(
        &self,
        p: &Palette,
        i: usize,
        v: &VocabNote,
        cx: &mut Context<Self>,
    ) -> Div {
        let in_vocab = self.library.study().in_vocab(&v.word);
        let mut card = div()
            .flex()
            .flex_col()
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line2)
            .px(px(10.))
            .py(px(9.))
            .mt(px(7.))
            .bg(p.panel2.opacity(0.6));
        let mut head = div().flex().items_baseline().flex_wrap().child(
            div()
                .text_size(crate::ui::fs(12.5))
                .line_height(crate::ui::fs(17.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.bright)
                .child(v.word.clone()),
        );
        if !v.phonetic.is_empty() {
            head = head.child(
                div()
                    .ml(px(6.))
                    .font_family(MONO)
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.accent2)
                    .child(v.phonetic.clone()),
            );
        }
        card = card.child(head);
        if !v.meaning.is_empty() {
            card = card.child(Self::study_small(p, v.meaning.clone()));
        }
        if !v.example.is_empty() {
            let mut ex = div()
                .mt(px(4.))
                .text_size(crate::ui::fs(FS))
                .line_height(crate::ui::fs(LH))
                .text_color(p.muted)
                .flex()
                .flex_wrap()
                .items_baseline()
                .child(
                    div()
                        .mr(px(2.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .child("例："),
                )
                .child(v.example.clone());
            if !v.example_zh.is_empty() {
                ex = ex.child(div().w(px(9999.)).child(v.example_zh.clone()));
            }
            card = card.child(ex);
        }
        if v.has_root() {
            card = card.child(Self::study_root_block(p, v));
        }
        let note = v.clone();
        card = card.child(
            div()
                .flex()
                .flex_wrap()
                .gap(px(8.))
                .mt(px(9.))
                .child(if in_vocab {
                    Self::study_badge(p, "已在生词本").into_any_element()
                } else {
                    self.study_btn(
                        p,
                        format!("study-add-{i}"),
                        "＋ 生词本（含原句音频）",
                        false,
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.study_add_from_note(&note, cx);
                    }))
                    .into_any_element()
                }),
        );
        card
    }

    /// 词根块（真壳 `studyRootHTML`）：词根 / 字面 / 同根 / 记忆 四条。
    fn study_root_block(p: &Palette, v: &VocabNote) -> Div {
        let mut block = div()
            .mt(px(7.))
            .px(px(9.))
            .py(px(7.))
            .rounded(p.r(6.))
            .bg(p.wash())
            .border_1()
            .border_color(p.line2)
            .flex()
            .flex_col()
            .gap(px(3.));
        let line = |tag: &str, body: Div| {
            div()
                .flex()
                .items_baseline()
                .gap(px(7.))
                .child(
                    div()
                        .flex_shrink_0()
                        .font_family(MONO)
                        .text_size(crate::ui::fs(10.))
                        .line_height(crate::ui::fs(14.))
                        .text_color(p.muted)
                        .child(tag.to_string()),
                )
                .child(body)
        };
        if !v.root_breakdown.is_empty() {
            block = block.child(line(
                "词根",
                div()
                    .font_family(MONO)
                    .text_size(crate::ui::fs(11.5))
                    .line_height(crate::ui::fs(16.))
                    .text_color(p.bright)
                    .child(v.root_breakdown.clone()),
            ));
        }
        if !v.root_meaning.is_empty() {
            block = block.child(line(
                "字面",
                div()
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .text_color(p.muted)
                    .child(v.root_meaning.clone()),
            ));
        }
        if !v.same_root.is_empty() {
            let joined = v
                .same_root
                .iter()
                .map(|r| {
                    if r.meaning.is_empty() {
                        r.word.clone()
                    } else {
                        format!("{}（{}）", r.word, r.meaning)
                    }
                })
                .collect::<Vec<_>>()
                .join(" · ");
            block = block.child(line(
                "同根",
                div()
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .text_color(p.muted)
                    .child(joined),
            ));
        }
        if !v.memory_hook.is_empty() {
            block = block.child(line(
                "记忆",
                div()
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .text_color(p.muted)
                    .child(v.memory_hook.clone()),
            ));
        }
        block
    }

    /// `.study-vocab.study-expression`：短语 + 类型标签 + 释义 + 例句 + ＋收入复习。
    pub(super) fn study_phrase_card(
        &self,
        p: &Palette,
        i: usize,
        ph: &Phrase,
        cx: &mut Context<Self>,
    ) -> Div {
        let in_vocab = self.library.study().in_vocab(&ph.phrase);
        let label = mt_core::study_ai::kind_label(&ph.kind);
        let mut card = div()
            .flex()
            .flex_col()
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line2)
            .px(px(10.))
            .py(px(9.))
            .mt(px(7.))
            .bg(p.panel2.opacity(0.6));
        let mut head = div().flex().items_baseline().flex_wrap().gap(px(6.)).child(
            div()
                .text_size(crate::ui::fs(12.5))
                .line_height(crate::ui::fs(17.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.bright)
                .child(ph.phrase.clone()),
        );
        if !label.is_empty() {
            head = head.child(
                div()
                    .px(px(5.))
                    .py(px(1.))
                    .rounded(px(4.))
                    .border_1()
                    .border_color(p.accent2.opacity(0.45))
                    .bg(p.accent2.opacity(0.10))
                    .font_family(MONO)
                    .text_size(crate::ui::fs(10.))
                    .line_height(crate::ui::fs(14.))
                    .text_color(p.accent2)
                    .child(label.to_string()),
            );
        }
        card = card.child(head);
        if !ph.meaning.is_empty() {
            card = card.child(Self::study_small(p, ph.meaning.clone()));
        }
        if !ph.example.is_empty() {
            let mut ex = div()
                .mt(px(4.))
                .text_size(crate::ui::fs(FS))
                .line_height(crate::ui::fs(LH))
                .text_color(p.muted)
                .flex()
                .flex_wrap()
                .items_baseline()
                .child(
                    div()
                        .mr(px(2.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .child("例："),
                )
                .child(ph.example.clone());
            if !ph.example_zh.is_empty() {
                ex = ex.child(div().w(px(9999.)).child(ph.example_zh.clone()));
            }
            card = card.child(ex);
        }
        let phrase = ph.clone();
        card = card.child(
            div()
                .flex()
                .flex_wrap()
                .gap(px(8.))
                .mt(px(9.))
                .child(if in_vocab {
                    Self::study_badge(p, "已在生词本").into_any_element()
                } else {
                    self.study_btn(p, format!("study-add-p{i}"), "＋ 收入复习", false)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let note = VocabNote {
                                word: phrase.phrase.clone(),
                                meaning: phrase.meaning.clone(),
                                example: phrase.example.clone(),
                                example_zh: phrase.example_zh.clone(),
                                ..Default::default()
                            };
                            this.study_add_from_note(&note, cx);
                        }))
                        .into_any_element()
                }),
        );
        card
    }

    /// 收进生词本（真壳 `studyAddVocab` 的默认分支）：带上原句区间与来源。
    pub(super) fn study_add_from_note(&mut self, note: &VocabNote, cx: &mut Context<Self>) {
        let Some(word) = mt_core::study::clean(&note.word) else {
            return;
        };
        let now = crate::word::now_ms();
        let mut item = crate::store::VocabItem::new(word.clone(), now);
        item.phonetic = note.phonetic.clone();
        item.meaning = note.meaning.clone();
        item.example = note.example.clone();
        item.example_zh = note.example_zh.clone();
        item.root_breakdown = note.root_breakdown.clone();
        item.root_meaning = note.root_meaning.clone();
        item.same_root = note
            .same_root
            .iter()
            .map(|r| mt_core::study::RootWord {
                word: r.word.clone(),
                meaning: r.meaning.clone(),
            })
            .collect();
        item.memory_hook = note.memory_hook.clone();
        let at = self.library.elapsed();
        if let Some(ci) = self.cue_index_at(at) {
            let span = self.cue_span_at(ci);
            if let Some(cue) = self.rt.doc().as_ref().and_then(|d| d.cues.get(ci)).cloned() {
                item.start = cue.t as f32;
                item.end = cue.t as f32 + span;
            }
        }
        if let Some(ep) = self.current_episode().cloned() {
            item.episode_id = ep.id;
            item.show_slug = ep.slug;
            item.episode_title = ep.title.clone();
            item.source = format!("{} · {}", ep.show, ep.title);
        }
        let added = self.library.study_mut().add(item);
        if added {
            self.save();
            self.toast(format!("已加入生词本：{word}"), cx);
        } else {
            self.toast(format!("「{word}」已经在生词本里"), cx);
        }
        cx.notify();
    }
}
