//! 整集屏（真壳 `study/ui.js:802 studyRenderEpisode` + `:646 studyEpisodeHTML`）。
//!
//! 结构：集名 → 动作行（总结/章节/金句）→ 进度 → 内容摘要 → 广告点 →
//! 主题时间戳 → 重点 → 难句 → 可以想一下 → 词汇与表达 → 俚语与固定搭配。

use gpui::prelude::*;
use gpui::*;
use mt_core::study_ai;

use super::{AppState, FS, LH};
use crate::pages::MONO;
use crate::theme::Palette;

impl AppState {
    pub(super) fn study_episode_view(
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
            .text_size(crate::ui::fs(FS))
            .line_height(crate::ui::fs(LH))
            .text_color(p.muted);

        let Some(ep) = self.current_episode().cloned() else {
            return body.child(Self::study_empty("先选择一集。"));
        };
        body = body.child(div().py(px(4.)).child(ep.title.clone()));

        // 章节 / 金句：真壳渲染时直接读缓存（`studyChapterEntry()`），所以打开整集屏
        // 就该看见上次的结果；我们的屏读 UI 状态，这里按需从缓存回填一次。
        if self.ui.study_ai().chapters.data.is_none()
            && let Some(chs) = self.study_cached_chapters()
        {
            self.ui.study_ai_mut().chapters.key = format!("ch:{}", ep.id);
            self.ui.study_ai_mut().chapters.data = Some(chs);
        }
        if self.ui.study_ai().quotes.data.is_none()
            && let Some(qs) = self.study_cached_quotes()
        {
            self.ui.study_ai_mut().quotes.key = format!("q:{}", ep.id);
            self.ui.study_ai_mut().quotes.data = Some(qs);
        }

        let key = format!("ep:{}", ep.id);
        let busy = self.ui.study_ai().ep.busy && self.ui.study_ai().ep.key == key;
        let mine = self.ui.study_ai().ep.key == key;
        // 「已缓存」看缓存文件里有没有 **完整** 结果，不看 UI 里有没有半截数据 ——
        // 断点会把已完成的块也塞进 UI，那不是「已缓存」，是「可以接着做」。
        let has = self.study_cached_episode().is_some();
        let done = if mine { self.ui.study_ai().ep.done } else { 0 };
        let total = if mine { self.ui.study_ai().ep.total } else { 0 };
        // 断点态（做完一部分）：按钮文案与真壳一致仍是「总结整集」——真正的续做由
        // `study_episode_go(false)` 内部认断点完成，进度改由下面的 badge 说明。
        let resume = !busy && !has && done > 0 && total > done;
        let err = if self.ui.study_ai().ep.key == key {
            self.ui.study_ai().ep.error.clone()
        } else {
            None
        };

        let mut row = div()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(8.))
            .my(px(9.));
        row = row.child(
            self.study_btn(
                p,
                "study-ep-go",
                if has {
                    "重新总结整集"
                } else {
                    "总结整集"
                },
                !has,
            )
            .on_click(cx.listener(move |this, _, _, cx| {
                // 已有完整缓存 → 强制重算；否则交给续做/从头判断
                if has {
                    this.study_analyze_episode(cx);
                } else {
                    this.study_episode_resume(cx);
                }
            })),
        );
        // 「复制总结」只在有完整缓存时出现（真壳 `cached && cached.data` 才渲染）
        if has {
            row = row.child(
                self.study_btn(p, "study-ep-copy", "复制总结", false)
                    .on_click(cx.listener(|this, _, _, cx| this.study_copy_episode(cx))),
            );
        }
        row = row.child(Self::study_badge(
            p,
            if has {
                "已缓存".to_string()
            } else if busy {
                format!("进行中 {done}/{total}")
            } else if resume {
                format!("已完成 {done}/{total} 块")
            } else {
                "按 3 块请求".to_string()
            },
        ));
        // 章节 / 金句：各自一份缓存（`ch:<id>` / `q:<id>`），有缓存就变「重新生成」
        let ch_key = format!("ch:{}", ep.id);
        let q_key = format!("q:{}", ep.id);
        let ch_has = self.ui.study_ai().chapters.at(&ch_key).is_some()
            || self.study_cached_chapters().is_some();
        let q_has =
            self.ui.study_ai().quotes.at(&q_key).is_some() || self.study_cached_quotes().is_some();
        let ch_busy = self.ui.study_ai().chapters.busy;
        let q_busy = self.ui.study_ai().quotes.busy;
        row = row.child(
            self.study_btn(
                p,
                "study-ep-ch",
                if ch_busy {
                    "章节生成中…"
                } else if ch_has {
                    "重新生成章节"
                } else {
                    "生成章节"
                },
                false,
            )
            .on_click(cx.listener(|this, _, _, cx| {
                this.study_analyze_chapters(cx);
            })),
        );
        row = row.child(
            self.study_btn(
                p,
                "study-ep-quote",
                if q_busy {
                    "金句挑选中…"
                } else if q_has {
                    "重新挑金句"
                } else {
                    "挑金句"
                },
                false,
            )
            .on_click(cx.listener(|this, _, _, cx| {
                this.study_analyze_quotes(cx);
            })),
        );
        body = body.child(row);

        if busy {
            body = body.child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(16.))
                    .text_color(p.muted)
                    .child(format!(
                        "正在总结第 {} / {} 块…（已完成 {done} 块）",
                        (done + 1).min(total.max(1)),
                        total
                    )),
            );
        }
        let failed = err.is_some();
        if let Some(e) = err.clone() {
            // 失败态照真壳 1271-1276：第 N / T 块失败 + 已保留前 K / T 块 + 只重试第 M 块
            let all = total.max(1);
            let at = done.saturating_add(1).min(all);
            let mut msg = format!("第 {at} / {all} 块失败。");
            if done > 0 {
                msg.push_str(&format!("已保留前 {done} / {all} 块。"));
            }
            if done < total {
                msg.push_str(&format!(" 点「继续剩余块」只重试第 {} 块。", done + 1));
            }
            let mut acts = div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .mt(px(9.));
            acts = acts.child(
                self.study_btn(
                    p,
                    "study-ep-retry",
                    if done > 0 {
                        "继续剩余块"
                    } else {
                        "重试"
                    },
                    false,
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    if done > 0 {
                        this.study_episode_resume(cx);
                    } else {
                        this.study_analyze_episode(cx);
                    }
                })),
            );
            // 只有已经保住几块时才有「从头开始」（扔断点重算，真壳 episodeFresh）
            if done > 0 {
                acts = acts.child(
                    self.study_btn(p, "study-ep-fresh", "从头开始", false)
                        .on_click(cx.listener(|this, _, _, cx| this.study_episode_fresh(cx))),
                );
            }
            body = body
                .child(Self::study_h4(p, "分析失败"))
                .child(
                    div()
                        .text_size(crate::ui::fs(FS))
                        .line_height(crate::ui::fs(LH))
                        .text_color(p.muted)
                        .child(msg),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .text_size(crate::ui::fs(11.))
                        .line_height(crate::ui::fs(16.))
                        .text_color(p.dim)
                        .child(e),
                )
                .child(acts);
        }

        let Some(d) = self.ui.study_ai().ep.at(&key).cloned() else {
            if !busy && !failed {
                body = body.child(Self::study_empty("还没有分析结果。"));
            }
            return body;
        };
        body.child(self.study_episode_body(p, &d, &ch_key, &q_key, cx))
    }

    fn study_episode_body(
        &self,
        p: &Palette,
        d: &study_ai::Episode,
        ch_key: &str,
        q_key: &str,
        cx: &mut Context<Self>,
    ) -> Div {
        let mut out = div().flex().flex_col();
        if !d.summary.is_empty() {
            out = out.child(Self::study_h4(p, "内容摘要")).child(
                div()
                    .text_size(crate::ui::fs(FS))
                    .line_height(crate::ui::fs(LH))
                    .text_color(p.ink)
                    .child(d.summary.clone()),
            );
        }
        if !d.ads.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "广告点"));
            for (i, ad) in d.ads.iter().enumerate() {
                let (Some(s), Some(e)) = (ad.start, ad.end) else {
                    continue;
                };
                block =
                    block.child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .py(px(5.))
                            .child(
                                self.study_btn(p, format!("study-ad-{i}"), "跳过", false)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.study_play(e as f32, cx)
                                    })),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .min_w_0()
                                    .flex()
                                    .flex_col()
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(12.))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.bright)
                                            .child(if ad.label.is_empty() {
                                                "广告".to_string()
                                            } else {
                                                ad.label.clone()
                                            }),
                                    )
                                    .child(
                                        div()
                                            .font_family(MONO)
                                            .text_size(crate::ui::fs(10.5))
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} – {}",
                                                mt_core::clock(s as f32),
                                                mt_core::clock(e as f32)
                                            )),
                                    ),
                            ),
                    );
            }
            out = out.child(block);
        }
        if !d.topics.is_empty() {
            let mut block = div()
                .flex()
                .flex_col()
                .child(Self::study_h4(p, "主题时间戳"));
            for (i, t) in d.topics.iter().enumerate() {
                let at = t.start.unwrap_or(0.0) as f32;
                let mut line = div().flex().items_start().gap(px(8.)).py(px(5.));
                if t.start.is_some() {
                    line = line.child(
                        self.study_btn(
                            p,
                            format!("study-topic-{i}"),
                            &format!("▶ {}", mt_core::clock(at)),
                            false,
                        )
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.study_play(at, cx);
                        })),
                    );
                }
                let mut col = div().flex_1().min_w_0().flex().flex_col();
                if !t.title.is_empty() {
                    col = col.child(
                        div()
                            .text_size(crate::ui::fs(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.bright)
                            .child(t.title.clone()),
                    );
                }
                if !t.summary.is_empty() {
                    col = col.child(
                        div()
                            .mt(px(2.))
                            .text_size(crate::ui::fs(FS))
                            .line_height(crate::ui::fs(LH))
                            .text_color(p.muted)
                            .child(t.summary.clone()),
                    );
                }
                block = block.child(line.child(col));
            }
            out = out.child(block);
        }
        if !d.key_points.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "重点"));
            for k in &d.key_points {
                block = block.child(
                    div()
                        .py(px(2.))
                        .text_size(crate::ui::fs(FS))
                        .line_height(crate::ui::fs(LH))
                        .text_color(p.ink)
                        .child(format!("· {k}")),
                );
            }
            out = out.child(block);
        }
        if !d.hard_sentences.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "难句"));
            for h in &d.hard_sentences {
                let mut card = div()
                    .flex()
                    .flex_col()
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line2)
                    .px(px(10.))
                    .py(px(9.))
                    .mt(px(7.))
                    .bg(p.panel2.opacity(0.6))
                    .child(
                        div()
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(18.))
                            .font_family(p.font())
                            .text_color(p.bright)
                            .child(h.en.clone()),
                    );
                if !h.zh.is_empty() {
                    card = card.child(Self::study_small(p, h.zh.clone()));
                }
                if !h.why.is_empty() {
                    card = card.child(Self::study_small(p, format!("难点：{}", h.why)));
                }
                block = block.child(card);
            }
            out = out.child(block);
        }
        if !d.questions.is_empty() {
            let mut block = div()
                .flex()
                .flex_col()
                .child(Self::study_h4(p, "可以想一下"));
            for q in &d.questions {
                block = block.child(
                    div()
                        .py(px(2.))
                        .text_size(crate::ui::fs(FS))
                        .line_height(crate::ui::fs(LH))
                        .text_color(p.muted)
                        .child(format!("· {q}")),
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
        // 章节（真壳 `studyChaptersHTML`）：▶ mm:ss + 标题 + 摘要，标题与摘要走
        // `studyAnnotateText`（术语表命中处下划线），所以这里取一次术语表。
        let terms = self.study_term_map();
        let chs = self
            .ui
            .study_ai()
            .chapters
            .at(ch_key)
            .cloned()
            .unwrap_or_default();
        if !chs.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "章节"));
            for (i, c) in chs.iter().enumerate() {
                let at = self
                    .rt
                    .doc()
                    .as_ref()
                    .and_then(|d| d.cues.get(c.ci))
                    .map(|x| x.t)
                    .unwrap_or(0.0) as f32;
                let mut line = div().flex().items_start().gap(px(8.)).py(px(5.));
                line = line.child(
                    self.study_btn(
                        p,
                        format!("study-ch-{i}"),
                        &format!("▶ {}", mt_core::clock(at)),
                        false,
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.study_play(at, cx);
                    })),
                );
                let mut col = div().flex_1().min_w_0().flex().flex_col();
                let title = if c.title.trim().is_empty() {
                    "未命名章节".to_string()
                } else {
                    c.title.clone()
                };
                col = col.child(
                    div()
                        .text_size(crate::ui::fs(12.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.bright)
                        .child(self.study_annotated(p, &title, &terms)),
                );
                if !c.summary.is_empty() {
                    col = col.child(
                        div()
                            .mt(px(2.))
                            .text_size(crate::ui::fs(FS))
                            .line_height(crate::ui::fs(LH))
                            .text_color(p.muted)
                            .child(self.study_annotated(p, &c.summary, &terms)),
                    );
                }
                block = block.child(line.child(col));
            }
            out = out.child(block);
        }
        // 金句（真壳 `studyQuotesHTML`）：原文 + 译文 + 理由 + 跳转 + 生成卡片
        let qs = self
            .ui
            .study_ai()
            .quotes
            .at(q_key)
            .cloned()
            .unwrap_or_default();
        if !qs.is_empty() {
            let mut block = div().flex().flex_col().child(Self::study_h4(p, "金句卡片"));
            for (i, q) in qs.iter().enumerate() {
                let Some(cue) = self
                    .rt
                    .doc()
                    .as_ref()
                    .and_then(|d| d.cues.get(q.ci).cloned())
                else {
                    continue;
                };
                let at = cue.t as f32;
                let mut card = div()
                    .flex()
                    .flex_col()
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line2)
                    .px(px(10.))
                    .py(px(9.))
                    .mt(px(7.))
                    .bg(p.panel2.opacity(0.6))
                    .child(
                        div()
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(18.))
                            .font_family(p.font())
                            .text_color(p.bright)
                            .child(cue.en.clone()),
                    );
                if let Some(zh) = cue.zh.clone()
                    && !zh.trim().is_empty()
                {
                    card = card.child(Self::study_small(p, zh));
                }
                if !q.reason.is_empty() {
                    card = card.child(
                        div()
                            .mt(px(4.))
                            .text_size(crate::ui::fs(FS))
                            .line_height(crate::ui::fs(LH))
                            .text_color(p.muted)
                            .child(self.study_annotated(p, &q.reason, &terms)),
                    );
                }
                let ci = q.ci;
                let mut row = div().flex().items_center().gap(px(8.)).mt(px(6.));
                row = row.child(
                    self.study_btn(
                        p,
                        format!("study-q-{i}"),
                        &format!("▶ {}", mt_core::clock(at)),
                        false,
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.study_play(at, cx);
                    })),
                );
                row = row.child(
                    self.study_btn(p, format!("study-qcard-{i}"), "生成卡片", false)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.study_quote_card(ci, cx);
                        })),
                );
                block = block.child(card.child(row));
            }
            out = out.child(block);
        }
        out
    }
}
