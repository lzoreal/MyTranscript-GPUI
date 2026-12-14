//! AI 学英语浮层（真壳 `#studySheet`，`site/player.css` 的 `.study-sheet`）。
//!
//! 定位照抄：`position:fixed; right:clamp(12px,2vw,26px); top:58px;
//! bottom:calc(dock + 14px); width:min(430px,92vw)`；圆角 8、`1px var(--edge)` 描边、
//! `panel 97%` 底、`0 30px 70px -34px rgba(0,0,0,.9)` 阴影、`overflow:hidden`。
//!
//! 六个 tab 与真壳同序：当前句 / 整集 / 问答 / 复习 / 练习 / 生词本。
//! **生词本**与**复习**两屏完全落在本地 `study` 存档上（SM-2 变体在 `mt-core::study`），
//! 已经是 1:1；**当前句**只做不需要模型的那半（本句文本 + 译文 + 听本句 + 隐藏译文），
//! 需要模型的三屏（整集 / 问答 / 练习）与「分析当前句」先把真实原因写在面板里，
//! 等 AI 分析链路接上再补。

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::icons;
use crate::pages::MONO;
use crate::state::ui::{StudySheet, StudyView};
use crate::store::VocabItem;
use crate::theme::Palette;

/// 面板宽：真壳 `width:min(430px,92vw)`。
const W: f32 = 430.;
/// `.study-body` 字号（`--fs-caption`）。
const FS: f32 = 12.5;
/// `.study-body` 行高（`1.65`）。
const LH: f32 = 20.6;

impl AppState {
    // ——————————————————————— 状态切换 ———————————————————————

    /// 打开面板（真壳 `openStudySheet(view)`）。
    pub fn study_open(&mut self, view: Option<StudyView>, cx: &mut Context<Self>) {
        self.ui.study.open = true;
        if let Some(v) = view {
            self.ui.study.view = v;
        }
        self.ui.study.reveal = false;
        cx.notify();
    }

    pub fn study_close(&mut self, cx: &mut Context<Self>) {
        self.ui.study.open = false;
        cx.notify();
    }

    pub fn study_set_view(&mut self, view: StudyView, cx: &mut Context<Self>) {
        self.ui.study.view = view;
        // 真壳 `setStudyView`：切走再切回来，揭晓状态要重置
        self.ui.study.reveal = false;
        cx.notify();
    }

    /// 复习视图「显示答案」（真壳 `studyReviewRevealed = true`）。
    pub fn study_reveal(&mut self, cx: &mut Context<Self>) {
        self.ui.study.reveal = true;
        cx.notify();
    }

    /// 四档评分（真壳 `study-grade` 的 0..3）：忘记 / 模糊 / 记得 / 很简单。
    pub fn study_grade(&mut self, grade: u8, cx: &mut Context<Self>) {
        let now = crate::word::now_ms();
        let Some(word) = self
            .library
            .study
            .due_items(now)
            .first()
            .map(|v| v.word.clone())
        else {
            return;
        };
        if self.library.study.review(&word, grade, now) {
            self.save();
            crate::log_info!("study", "复习 {} → 档 {grade}", word);
        }
        self.ui.study.reveal = false;
        cx.notify();
    }

    /// 生词条目的「标记已掌握 / 恢复学习」（真壳 `data-study-status-vocab`）。
    pub fn study_toggle_known(&mut self, word: &str, cx: &mut Context<Self>) {
        let cur = self.library.study.status_of(word).unwrap_or("");
        let next = if cur == crate::store::STATUS_KNOWN {
            crate::store::STATUS_LEARNING
        } else {
            crate::store::STATUS_KNOWN
        };
        self.library.study.mark(word, Some(next));
        self.save();
        cx.notify();
    }

    /// 移出生词本（真壳 `data-study-del-vocab`：只清三态 + 从 vocab 里删掉）。
    pub fn study_remove(&mut self, word: &str, cx: &mut Context<Self>) {
        let key = mt_core::study::clean(word);
        self.library
            .study
            .vocab
            .retain(|v| mt_core::study::clean(&v.word) != key);
        self.library.study.mark(word, None);
        self.save();
        cx.notify();
    }

    /// ▶ 听原句 / ▶ 原句：定位到该词的起点并开始播。
    pub fn study_play(&mut self, start: f32, cx: &mut Context<Self>) {
        self.set_elapsed(start.max(0.));
        if !self.library.playing {
            self.set_playing(true);
        }
        cx.notify();
    }

    /// 导出 CSV（真壳 `studyExportCsv`）：存到存档目录 `exports/`，文件名同真壳。
    pub fn study_export(&mut self, cx: &mut Context<Self>) {
        if self.library.study.vocab.is_empty() {
            self.toast("生词本还是空的。".to_string(), cx);
            return;
        }
        let (y, m, d) = mt_core::study::ymd(crate::word::now_ms());
        let dir = crate::store::dir().join("exports");
        let _ = std::fs::create_dir_all(&dir);
        let path = dir.join(format!("myt-study-vocab-{y:04}-{m:02}-{d:02}.csv"));
        let csv = self.study_csv();
        match std::fs::write(&path, csv) {
            Ok(()) => {
                crate::log_info!("study", "导出 {}", path.display());
                self.toast("已导出生词本 CSV。".to_string(), cx);
            }
            Err(e) => self.toast(format!("导出失败：{e}"), cx),
        }
    }

    /// CSV 正文：表头与字段顺序照真壳，只保留本机有值的列。
    fn study_csv(&self) -> String {
        let cell = |s: &str| {
            if s.contains([',', '"', '\n']) {
                format!("\"{}\"", s.replace('"', "\"\""))
            } else {
                s.to_string()
            }
        };
        let mut out = String::from(
            "word,phonetic,meaning,example,exampleZh,source,status,due,interval,ease,reps,lapses,episodeId\n",
        );
        for v in &self.library.study.vocab {
            let due = if v.due > 0 {
                let (y, m, d) = mt_core::study::ymd(v.due);
                format!("{y:04}-{m:02}-{d:02}")
            } else {
                String::new()
            };
            let row = [
                v.word.clone(),
                v.phonetic.clone(),
                v.meaning.clone(),
                v.example.clone(),
                v.example_zh.clone(),
                v.source.clone(),
                v.status.clone(),
                due,
                format!("{}", v.interval),
                format!("{}", v.ease),
                v.reps.to_string(),
                v.lapses.to_string(),
                v.episode_id.clone(),
            ]
            .map(|s| cell(&s))
            .join(",");
            out.push_str(&row);
            out.push('\n');
        }
        out
    }

    // ——————————————————————— 渲染 ———————————————————————

    /// 视口级浮层：真壳 `.study-sheet` 是 `position:fixed`，所以挂窗口根。
    pub fn study_sheet_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        if !self.ui.study.open {
            return div().into_any_element();
        }
        let sheet = self.study_sheet(p, cx);
        div()
            .absolute()
            .right(px(26.))
            .top(px(58.))
            .bottom(px(109.))
            .w(px(W))
            .child(sheet)
            .into_any_element()
    }

    fn study_sheet(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let view = self.ui.study.view;
        let body = match view {
            StudyView::Vocab => self.study_vocab_view(p, cx),
            StudyView::Review => self.study_review_view(p, cx),
            StudyView::Card => self.study_card_view(p, cx),
            other => self.study_ai_todo(p, other),
        };
        div()
            .flex()
            .flex_col()
            .size_full()
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel.opacity(0.97))
            .overflow_hidden()
            .shadow(vec![BoxShadow {
                color: Hsla::from(rgba(0x000000e6)),
                blur_radius: px(70.),
                spread_radius: px(-34.),
                offset: point(px(0.), px(30.)),
                inset: false,
            }])
            .child(self.study_head(p, cx))
            .child(self.study_tabs(p, cx))
            .child(body)
    }

    /// header：`AI 学英语` 小标题 + 当前句预览 + 关闭。
    fn study_head(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let now = self.study_now_label();
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .px(px(14.))
            .py(px(11.))
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex_shrink_0()
                    .font_family(MONO)
                    .text_size(px(11.))
                    .line_height(px(15.4))
                    .text_color(p.muted)
                    .child("AI 学英语"),
            )
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .text_size(px(11.))
                    .line_height(px(15.4))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(p.accent2)
                    .overflow_hidden()
                    .child(now),
            )
            .child(
                div()
                    .id("study-x")
                    .relative()
                    .size(px(24.))
                    .rounded(p.r(10.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(crate::motion::hover_wash(
                        "study-x",
                        Hsla::from(p.wash()),
                        p.r(10.),
                    ))
                    .child(icons::icon(
                        "x",
                        12.,
                        gpui::Rgba::from(crate::motion::hover_color("study-x", p.muted, p.ink)),
                    ))
                    .on_click(cx.listener(|this, _, _, cx| this.study_close(cx))),
            )
    }

    /// 六个 tab（真壳 `.study-tabs`）：`flex:1 1 58px`，选中底色 accent 16%。
    fn study_tabs(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let cur = self.ui.study.view;
        let mut row = div()
            .flex()
            .flex_wrap()
            .gap(px(2.))
            .px(px(10.))
            .py(px(7.))
            .border_b_1()
            .border_color(p.line2);
        for v in StudyView::ALL {
            let on = v == cur;
            row = row.child(
                div()
                    .id(format!("study-tab-{}", v.key()))
                    .flex_1()
                    .min_w(px(58.))
                    .h(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(10.))
                    .text_size(px(11.))
                    .cursor_pointer()
                    .when(on, |d| d.bg(p.accent.opacity(0.16)))
                    .text_color(if on { p.bright } else { p.muted })
                    .child(v.label())
                    .on_click(cx.listener(move |this, _, _, cx| this.study_set_view(v, cx))),
            );
        }
        row
    }

    /// header 里的「当前句」预览：`12:34 · 前 34 字…`（真壳 `studyRenderNow`）。
    fn study_now_label(&self) -> String {
        let Some(cue) = self.study_current_cue() else {
            return "—".to_string();
        };
        let text = cue.en.split_whitespace().collect::<Vec<_>>().join(" ");
        let cut = if text.chars().count() > 34 {
            // 按词边界截断，别留半截词
            let head: String = text.chars().take(34).collect();
            let head = match head.rfind(' ') {
                Some(i) if i > 0 => head[..i].to_string(),
                _ => head,
            };
            format!(
                "{}…",
                head.trim_end_matches([',', '.', ';', ':', '!', '?', '\'', '’', '"', '-'])
            )
        } else {
            text
        };
        format!("{} · {}", crate::data::clock(cue.t as f32), cut)
    }

    /// 当前播放位置所在的句子（真壳 `studyCurrentCue`）。
    fn study_current_cue(&self) -> Option<crate::transcript::Cue> {
        let cues = self.cues();
        let at = self.library.elapsed;
        cues.iter()
            .find(|c| c.t as f32 <= at + 0.01 && (c.t as f32 + cue_span(c)) > at)
            .or_else(|| cues.first())
            .cloned()
    }

    // ——————————————————————— 生词本 ———————————————————————

    fn study_vocab_view(&mut self, p: &Palette, cx: &mut Context<Self>) -> Stateful<Div> {
        let now = crate::word::now_ms();
        let stats = self.library.study.stats(now);
        let words: Vec<String> = self
            .library
            .study
            .vocab
            .iter()
            .map(|v| v.word.clone())
            .collect();
        let cov = {
            let cues = self.cues();
            self.library.study.coverage(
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
            .text_size(px(FS))
            .line_height(px(LH))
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
            body = body.child(Self::study_empty(
                "生词本还是空的。在句子卡片里点「＋ 生词本」就会收进来。",
            ));
            return body;
        }

        for (i, word) in words.into_iter().enumerate() {
            let Some(item) = self
                .library
                .study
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
                .text_size(px(12.5))
                .line_height(px(17.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.bright)
                .child(v.word.clone()),
        );
        if !v.phonetic.is_empty() {
            head = head.child(
                div()
                    .ml(px(6.))
                    .font_family(MONO)
                    .text_size(px(11.))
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
                .text_size(px(FS))
                .line_height(px(LH))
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
        let start = v.start;
        let known = v.status == crate::store::STATUS_KNOWN;
        let mut acts = div().flex().flex_wrap().gap(px(8.)).mt(px(9.));
        if start > 0. {
            acts = acts.child(
                self.study_btn(p, format!("study-go-{i}"), "▶ 原句", false)
                    .on_click(cx.listener(move |this, _, _, cx| this.study_play(start, cx))),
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

    // ——————————————————————— 复习 ———————————————————————

    fn study_review_view(&mut self, p: &Palette, cx: &mut Context<Self>) -> Stateful<Div> {
        let now = crate::word::now_ms();
        let stats = self.library.study.stats(now);
        let due: Vec<VocabItem> = self
            .library
            .study
            .due_items(now)
            .into_iter()
            .cloned()
            .collect();
        let reveal = self.ui.study.reveal;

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

        if self.library.study.vocab.is_empty() {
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
                .study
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
            let start = v.start;
            acts = acts.child(
                self.study_btn(p, "study-rev-play", "▶ 听原句", false)
                    .on_click(cx.listener(move |this, _, _, cx| this.study_play(start, cx))),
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
                        .hover_fade_border(p, &key)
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

    // ——————————————————————— 当前句 / 其余三屏 ———————————————————————

    fn study_card_view(&mut self, p: &Palette, cx: &mut Context<Self>) -> Stateful<Div> {
        let hide_zh = self.ui.study.hide_zh;
        let cue = self.study_current_cue();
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

        let Some(cue) = cue else {
            return body.child(Self::study_empty(if self.current_episode().is_some() {
                "字幕加载中…"
            } else {
                "这一集没有可用的文字稿。"
            }));
        };

        body = body.child(
            div()
                .text_size(px(14.))
                .line_height(px(22.4))
                .font_family(p.font())
                .text_color(p.bright)
                .child(cue.en.clone()),
        );
        if !hide_zh {
            if let Some(zh) = cue.zh.clone().filter(|s| !s.is_empty()) {
                body = body.child(div().py(px(8.)).child(zh));
            }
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
                this.ui.study.hide_zh = !this.ui.study.hide_zh;
                cx.notify();
            })),
        );
        body = body.child(acts);

        body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .child(self.study_ai_status(p)),
        )
    }

    /// 需要模型的三屏：说清真实状态，而不是画一个点不动的按钮。
    fn study_ai_todo(&mut self, p: &Palette, view: StudyView) -> Stateful<Div> {
        let what = match view {
            StudyView::Episode => "整集总结 / 章节 / 金句",
            StudyView::Ask => "就这一集提问",
            _ => "逐句练习（填空、复述、造句）",
        };
        div()
            .id("study-body")
            .flex_1()
            .min_h_0()
            .overflow_y_scroll()
            .px(px(14.))
            .pt(px(12.))
            .pb(px(18.))
            .text_size(px(FS))
            .line_height(px(LH))
            .text_color(p.muted)
            .child(Self::study_empty(format!(
                "{what}要靠模型：设置 › AI 接口里配好地址与 Key，分析链路接上后这一屏才会出内容。"
            )))
            .child(self.study_ai_status(p))
    }

    /// AI 配置状态（真壳 `syncStudySettings` 的 status 文案），点击跳设置页。
    fn study_ai_status(&mut self, p: &Palette) -> Div {
        let has_key = !self.prefs.ai_key.trim().is_empty();
        let label = if has_key {
            "已配置 · 分析链路待接"
        } else {
            "还缺 API Key"
        };
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(Self::study_badge(p, label))
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("设置 › AI 接口"),
            )
    }

    // ——————————————————————— 小组件 ———————————————————————

    /// `.study-badge`：mono 11、圆角 999、`1px line2` 描边。
    fn study_badge(p: &Palette, text: impl Into<String>) -> Div {
        div()
            .ml(px(6.))
            .px(px(6.))
            .py(px(2.))
            .rounded(px(999.))
            .border_1()
            .border_color(p.line2)
            .font_family(MONO)
            .text_size(px(11.))
            .line_height(px(15.4))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-vocab small`
    fn study_small(p: &Palette, text: impl Into<String>) -> Div {
        div()
            .mt(px(4.))
            .text_size(px(FS))
            .line_height(px(LH))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-empty`
    fn study_empty(text: impl Into<String>) -> Div {
        div().py(px(8.)).line_height(px(21.3)).child(text.into())
    }

    /// `.btn.ghost.small` / `.btn.primary.small`：h 32、px 10、字号 11。
    fn study_btn(
        &self,
        p: &Palette,
        key: impl Into<String>,
        label: &str,
        primary: bool,
    ) -> Stateful<Div> {
        let key: String = key.into();
        let mut d = div()
            .id(key.clone())
            .relative()
            .h(px(32.))
            .px(px(10.))
            .flex()
            .items_center()
            .justify_center()
            .rounded(p.r(8.))
            .border_1()
            .text_size(px(11.))
            .cursor_pointer()
            .child(crate::motion::hover_probe(key.clone(), key));
        d = if primary {
            d.bg(p.accent)
                .border_color(p.accent)
                .text_color(p.on_accent)
        } else {
            d.bg(p.panel).border_color(p.line).text_color(p.muted)
        };
        d.child(label.to_string())
    }
}

/// 句子时长：用到下一句的起点，末句给 4 秒（与阅读页的判定同一口径）。
fn cue_span(c: &crate::transcript::Cue) -> f32 {
    if c.words.is_empty() {
        4.
    } else {
        let end = c.words.last().map(|w| w.e).unwrap_or(c.t + 4.);
        (end - c.t).max(0.4) as f32
    }
}

/// 复习四档按钮的描边 hover：`border-color: line2 → accent_ink`（真壳 `.study-grade button:hover`）。
trait GradeHover: Sized {
    fn hover_fade_border(self, p: &Palette, key: &str) -> Self;
}

impl GradeHover for Stateful<Div> {
    fn hover_fade_border(self, p: &Palette, key: &str) -> Self {
        let border = crate::motion::hover_color(format!("{key}-b"), p.line2, p.accent_ink);
        let text = crate::motion::hover_color(format!("{key}-t"), p.muted, p.bright);
        self.border_color(border).text_color(text)
    }
}
