//! 生词本视图（真壳 study/ui.js:833 studyRenderVocab + 557 studyVocabCards）。

use gpui::prelude::*;
use gpui::*;

use super::{AppState, FS, LH};
use crate::pages::MONO;
use crate::store::VocabItem;
use crate::theme::Palette;

impl AppState {
    // ——————————————————————— 生词本 ———————————————————————

    pub(super) fn study_vocab_view(
        &mut self,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Stateful<Div> {
        let now = crate::word::now_ms();
        let stats = self.library.study().stats(now);
        let words: Vec<String> = self
            .library
            .study()
            .vocab
            .iter()
            .map(|v| v.word.clone())
            .collect();
        let cov = {
            let cues = self.cues_ref();
            self.library.study().coverage(
                cues.iter()
                    .flat_map(|c| c.words.iter())
                    .map(|w| w.text.as_str()),
            )
        };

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

        body = body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .mt(px(2.))
                .mb(px(4.))
                .when(cov.total > 0, |d| {
                    d.child(Self::study_badge(p, format!("本集覆盖 {}%", cov.pct())))
                })
                .child(Self::study_badge(p, format!("{} 个词条", stats.total)))
                .child(Self::study_badge(p, format!("待复习 {}", stats.due)))
                .child(Self::study_badge(p, format!("已掌握 {}", stats.known)))
                .child(
                    self.study_btn(p, "study-export", "导出 CSV", false)
                        .on_click(cx.listener(|this, _, _, cx| this.study_export(cx))),
                ),
        );

        if words.is_empty() {
            body = body.child(Self::study_empty("生词本还是空的。"));
            return body;
        }

        for (i, word) in words.into_iter().enumerate() {
            let Some(item) = self
                .library
                .study()
                .vocab
                .iter()
                .find(|v| v.word == word)
                .cloned()
            else {
                continue;
            };
            body = body.child(self.study_vocab_card(p, i, &item, cx));
        }
        body
    }

    fn study_vocab_card(
        &self,
        p: &Palette,
        i: usize,
        v: &VocabItem,
        cx: &mut Context<Self>,
    ) -> Div {
        let status_label = mt_core::study::Study::status_label(&v.status);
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
        head = head.child(Self::study_badge(p, status_label));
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
        if !v.source.is_empty() {
            card = card.child(Self::study_small(p, v.source.clone()));
        }
        let due = mt_core::study::due_label(v.due, crate::word::now_ms());
        card = card.child(Self::study_small(
            p,
            format!("下次复习：{due} · 复习 {} 次", v.reps),
        ));

        let word = v.word.clone();
        let known = v.status == crate::store::STATUS_KNOWN;
        let mut acts = div().flex().flex_wrap().gap(px(8.)).mt(px(9.));
        // 「▶ 听本句」：真壳 `studyPlayItem` —— 有句尾就播一段再停，跨集/缺时间各有提示
        if v.start > 0. {
            let w1 = word.clone();
            acts = acts.child(
                self.study_btn(p, format!("study-go-{i}"), "▶ 听本句", false)
                    .on_click(cx.listener(move |this, _, _, cx| this.study_play_item(&w1, cx))),
            );
        }
        let w2 = word.clone();
        acts = acts.child(
            self.study_btn(
                p,
                format!("study-known-{i}"),
                if known {
                    "恢复学习"
                } else {
                    "标记已掌握"
                },
                false,
            )
            .on_click(cx.listener(move |this, _, _, cx| this.study_toggle_known(&w2, cx))),
        );
        acts = acts.child(
            self.study_btn(p, format!("study-del-{i}"), "移出生词本", false)
                .on_click(cx.listener(move |this, _, _, cx| this.study_remove(&word, cx))),
        );
        card.child(acts)
    }
}
