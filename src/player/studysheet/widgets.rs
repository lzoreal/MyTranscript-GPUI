//! 各屏共用的小件：当前句 / 句位换算、AI 状态块、徽标与小字、空态、
//! 术语高亮 `study_annotated`（唯一入口）、按钮、评分按钮的悬停过渡。

use super::*;

/// 第 `ci` 句的时长（借句子算，不 clone 整份稿子）。口径见 `cue_span_at`。
pub(crate) fn cue_span(cues: &[crate::transcript::Cue], ci: usize) -> f32 {
    let Some(c) = cues.get(ci) else {
        return 4.;
    };
    let by_words = c.words.last().map(|w| w.e - c.t).unwrap_or(0.);
    if by_words > 0.2 {
        return by_words as f32;
    }
    let next = cues.get(ci + 1).map(|n| n.t).unwrap_or(c.t + 4.);
    (next - c.t).max(0.4) as f32
}

impl AppState {
    pub(super) fn study_current_cue(&self) -> Option<crate::transcript::Cue> {
        let at = self.library.elapsed();
        let ci = self.cue_index_at(at).unwrap_or(0);
        // 只带出这一句，别把整份稿子 clone 出来（`cues()` 是 907 句深拷贝）
        let cues = self.cues_ref();
        cues.get(ci).cloned().or_else(|| cues.first().cloned())
    }

    /// 第 `ci` 句的时长。真壳 `cueBounds` 的口径是 `speechEnd ?? end`，
    /// 也就是**下一句起点**；只有逐词时间戳真的带词尾时才用词尾。
    /// （目录里的文字稿多数只存 `[word, start]`，`e` 是 0，直接用词尾会退化成 0.4 秒，
    /// 一开口就跳句。）
    pub(crate) fn cue_span_at(&self, ci: usize) -> f32 {
        cue_span(self.cues_ref(), ci)
    }

    /// 秒 → 句序号。落在所有句子之前就归第 0 句。
    ///
    /// **不要在这里 clone 稿子**：`cues()` 是整份 907 句的深拷贝，而 `study_card_key`
    /// 每次读屏都要调一次，加上逐句 `cue_span_at` 再来一遍，实测单帧 186ms。
    pub(crate) fn cue_index_at(&self, at: f32) -> Option<usize> {
        let cues = self.cues_ref();
        if cues.is_empty() {
            return None;
        }
        Some(
            (0..cues.len())
                .find(|&i| {
                    let t = cues[i].t as f32;
                    t <= at + 0.01 && t + cue_span(cues, i) > at
                })
                .unwrap_or(0),
        )
    }

    /// AI 配置状态（真壳 `syncStudySettings` 的 status 文案），点击跳设置页。
    pub(super) fn study_ai_status(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let has_key = !self.prefs.ai_key().trim().is_empty();
        let name = mt_core::llm::provider(self.prefs.ai_provider())
            .map(|x| x.label)
            .unwrap_or("自定义");
        let label = if has_key {
            format!("已配置 · {name}")
        } else {
            "还缺 API Key".to_string()
        };
        let model = if self.prefs.ai_model().trim().is_empty() {
            mt_core::llm::provider(self.prefs.ai_provider())
                .map(|x| x.model.to_string())
                .unwrap_or_default()
        } else {
            self.prefs.ai_model().clone()
        };
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(Self::study_badge(p, label))
            .when(!model.is_empty(), |d| {
                d.child(
                    div()
                        .font_family(MONO)
                        .text_size(crate::ui::fs(10.5))
                        .text_color(p.dim)
                        .child(model.clone()),
                )
            })
            .child(
                div()
                    .id("study-ai-set")
                    .cursor_pointer()
                    .text_size(crate::ui::fs(11.))
                    .text_color(gpui::Rgba::from(self.rt.motion().hover_color(
                        "study-ai-set",
                        p.muted,
                        p.ink,
                    )))
                    .child("设置 › AI 学英语")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.study_mut().open = false;
                        *this.ui.page_mut() = crate::app::Page::Settings;
                        cx.notify();
                    })),
            )
    }

    // ——————————————————————— 小组件 ———————————————————————

    /// `.study-badge`：mono 11、圆角 999、`1px line2` 描边。
    pub(super) fn study_badge(p: &Palette, text: impl Into<String>) -> Div {
        div()
            .ml(px(6.))
            .px(px(6.))
            .py(px(2.))
            .rounded(px(999.))
            .border_1()
            .border_color(p.line2)
            .font_family(MONO)
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(15.4))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-vocab small`
    pub(super) fn study_small(p: &Palette, text: impl Into<String>) -> Div {
        div()
            .mt(px(4.))
            .text_size(crate::ui::fs(FS))
            .line_height(crate::ui::fs(LH))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-empty`
    pub(super) fn study_empty(text: impl Into<String>) -> Div {
        div()
            .py(px(8.))
            .line_height(crate::ui::fs(21.3))
            .child(text.into())
    }

    /// 术语高亮（真壳 `studyAnnotateText`）：标题 / 摘要 / 理由里命中术语表的词
    /// 走 1px accent 62% 下划线，与宿主 `.study-term` 同口径。
    ///
    /// 平台能力声明（两处近似，都写在这里而不是散在调用点）：
    /// - GPUI 没有 `text-decoration-style:dotted` → 用 1px 实线，截图尺度下差别 < 1px；
    /// - `platform::CursorStyle` 里没有 `help`（只有 Arrow/IBeam/PointingHand 等 21 个）
    ///   → 不给光标，避免用 `PointingHand` 假装「可点」。
    ///
    /// 无命中时原样返回一个纯文本 `Div`，保证中文摘要的换行排版一个字都不动。
    pub(super) fn study_annotated(
        &self,
        p: &Palette,
        text: &str,
        terms: &std::collections::HashMap<String, String>,
    ) -> Div {
        if text.is_empty() || terms.is_empty() || !text.contains(' ') {
            return div().child(text.to_string());
        }
        let words: Vec<String> = text.split(' ').map(|w| w.to_string()).collect();
        let hits = mt_core::study_ai::match_terms(&words, terms);
        if hits.iter().all(|h| h.is_none()) {
            return div().child(text.to_string());
        }
        let mut row = div().flex().flex_wrap().items_start();
        for (i, w) in words.iter().enumerate() {
            let mut cell = div().child(format!("{w} "));
            if hits.get(i).map(|h| h.is_some()).unwrap_or(false) {
                cell = cell
                    .text_decoration_solid()
                    .text_decoration_1()
                    .text_decoration_color(p.accent.opacity(0.62));
            }
            row = row.child(cell);
        }
        row
    }

    /// `.btn.ghost.small` / `.btn.primary.small`：h 32、px 10、字号 11。
    pub(super) fn study_btn(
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
            .text_size(crate::ui::fs(11.))
            .cursor_pointer()
            .child(self.rt.motion().hover_probe(key.clone(), key));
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

/// 复习四档按钮的描边 hover：`border-color: line2 → accent_ink`（真壳 `.study-grade button:hover`）。
pub(crate) trait GradeHover: Sized {
    fn hover_fade_border(self, motion: &crate::motion::Motion, p: &Palette, key: &str) -> Self;
}

impl GradeHover for Stateful<Div> {
    fn hover_fade_border(self, motion: &crate::motion::Motion, p: &Palette, key: &str) -> Self {
        let border = motion.hover_color(format!("{key}-b"), p.line2, p.accent_ink);
        let text = motion.hover_color(format!("{key}-t"), p.muted, p.bright);
        self.border_color(border).text_color(text)
    }
}
