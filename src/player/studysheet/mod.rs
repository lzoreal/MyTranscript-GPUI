//! AI 学英语浮层（真壳 `#studySheet`，`site/player.css` 的 `.study-sheet`）。
//!
//! 定位照抄：`position:fixed; right:clamp(12px,2vw,26px); top:58px;
//! bottom:calc(dock + 14px); width:min(430px,92vw)`；圆角 8、`1px var(--edge)` 描边、
//! `panel 97%` 底、`0 30px 70px -34px rgba(0,0,0,.9)` 阴影、`overflow:hidden`。
//!
//! 六个 tab 与真壳同序：当前句 / 整集 / 问答 / 复习 / 练习 / 生词本。
//!
//! 按视图分文件，各有各的真壳出处：
//! - `vocab.rs`  生词本（`study/ui.js:833`）
//! - `review.rs` 复习 SRS（`study/ui.js:893`）
//! - `card.rs`   当前句（`study/ui.js:770`）
//! - `practice.rs` 填空 / 听写（`study/ui.js:939` / `1000`，纯本地，不调模型）
//!
//! 整集 / 问答两屏要模型，等 LLM 通道接上再落到 `ai.rs`。

mod ask;
mod card;
mod current;
mod episode;
mod practice;
mod quote_card;
mod review;
mod vocab;

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::icons;
use crate::pages::MONO;
use crate::state::ui::StudyView;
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
        self.study_sync_view();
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
        self.study_sync_view();
        cx.notify();
    }

    /// 切到「要网络结果」的视图时，先把落盘的缓存搬进 UI。
    ///
    /// 真壳 `studyRenderAsk` / `studyRenderEpisode` 一进来就读 `studyCache` 与
    /// `studyAskStore`，所以切回问答/整集不该是空白，也不该重发请求。
    pub fn study_sync_view(&mut self) {
        match self.ui.study.view {
            StudyView::Card => self.study_open_current(),
            StudyView::Ask => self.study_load_ask(),
            StudyView::Episode => {
                self.study_open_episode();
                self.study_open_extra();
            }
            _ => {}
        }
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

    /// ▶ 听本句 / 循环 3 次：播 `[start, end]` 这一小段，`loops` 次后自动停
    /// （真壳 `studyRuntime.playRange` → `audioTick`：`t >= end-0.06` 就该收）。
    pub fn study_play_range(&mut self, start: f32, end: f32, loops: u8, cx: &mut Context<Self>) {
        // 真壳同一处校验：时间戳不可用就直说，不要静悄悄定位到 0
        if !(start.is_finite() && end.is_finite()) || end <= start {
            self.toast("这一句没有可用的音频时间。", cx);
            return;
        }
        self.ui.practice.stop_at = None;
        self.ui.study.loop_range = Some((start, end, loops.max(1)));
        // 起播第一帧再跳：音频线程没起来时的 seek 会被丢掉（首次出声要 4–9 秒），
        // 直接 seek 会让 elapsed 被音频位置拉回 0，练习的 key 当场被判成换句。
        self.ui.study.loop_armed = Some(start);
        if !self.library.playing {
            self.set_playing(true);
        }
        cx.notify();
    }

    /// 生词条目 → ▶ 听本句（真壳 `studyPlayItem`）：跨集与缺时间戳各有专属文案。
    pub fn study_play_item(&mut self, word: &str, cx: &mut Context<Self>) {
        let Some(v) = self
            .library
            .study
            .vocab
            .iter()
            .find(|v| v.word == word)
            .cloned()
        else {
            return;
        };
        // 生词记的是别的一集：切过去才能听（真壳同款提示，不做隐式切集）
        if let Some(cur) = self.current_episode() {
            if !v.episode_id.is_empty() && v.episode_id != cur.id {
                self.toast("这条来自另一集，切到该集后可以听原句。", cx);
                return;
            }
        }
        if v.end <= v.start {
            self.toast("这条还没有绑定原句音频。", cx);
            return;
        }
        self.study_play_range(v.start, v.end, 1, cx);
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
            // 面板自己吃掉鼠标按下：不然点在按钮之间的空白处会穿透到下面的
            // 阅读页，正文的「点句跳转」会顺手把播放位置改掉（练习做到一半，
            // 当前句就跑了）。
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .into_any_element()
    }

    fn study_sheet(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let view = self.ui.study.view;
        let body = match view {
            StudyView::Vocab => self.study_vocab_view(p, cx),
            StudyView::Review => self.study_review_view(p, cx),
            StudyView::Card => self.study_card_view(p, cx),
            StudyView::Practice => self.study_practice_view(p, cx),
            StudyView::Ask => self.study_ask_view(p, cx),
            StudyView::Episode => self.study_episode_view(p, cx),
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
    pub(super) fn study_current_cue(&self) -> Option<crate::transcript::Cue> {
        let cues = self.cues();
        let at = self.library.elapsed;
        let ci = self.cue_index_at(at).unwrap_or(0);
        cues.get(ci).cloned().or_else(|| cues.first().cloned())
    }

    /// 第 `ci` 句的时长。真壳 `cueBounds` 的口径是 `speechEnd ?? end`，
    /// 也就是**下一句起点**；只有逐词时间戳真的带词尾时才用词尾。
    /// （目录里的文字稿多数只存 `[word, start]`，`e` 是 0，直接用词尾会退化成 0.4 秒，
    /// 一开口就跳句。）
    pub(crate) fn cue_span_at(&self, ci: usize) -> f32 {
        let cues = self.cues();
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

    /// 秒 → 句序号。落在所有句子之前就归第 0 句。
    pub(crate) fn cue_index_at(&self, at: f32) -> Option<usize> {
        let cues = self.cues();
        if cues.is_empty() {
            return None;
        }
        Some(
            (0..cues.len())
                .find(|i| {
                    let t = cues[*i].t as f32;
                    t <= at + 0.01 && t + self.cue_span_at(*i) > at
                })
                .unwrap_or(0),
        )
    }

    /// AI 配置状态（真壳 `syncStudySettings` 的 status 文案），点击跳设置页。
    pub(super) fn study_ai_status(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let has_key = !self.prefs.ai_key.trim().is_empty();
        let name = mt_core::llm::provider(&self.prefs.ai_provider)
            .map(|x| x.label)
            .unwrap_or("自定义");
        let label = if has_key {
            format!("已配置 · {name}")
        } else {
            "还缺 API Key".to_string()
        };
        let model = if self.prefs.ai_model.trim().is_empty() {
            mt_core::llm::provider(&self.prefs.ai_provider)
                .map(|x| x.model.to_string())
                .unwrap_or_default()
        } else {
            self.prefs.ai_model.clone()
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
                        .text_size(px(10.5))
                        .text_color(p.dim)
                        .child(model.clone()),
                )
            })
            .child(
                div()
                    .id("study-ai-set")
                    .cursor_pointer()
                    .text_size(px(11.))
                    .text_color(gpui::Rgba::from(crate::motion::hover_color(
                        "study-ai-set",
                        p.muted,
                        p.ink,
                    )))
                    .child("设置 › AI 学英语")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.study.open = false;
                        this.ui.page = crate::app::Page::Settings;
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
            .text_size(px(11.))
            .line_height(px(15.4))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-vocab small`
    pub(super) fn study_small(p: &Palette, text: impl Into<String>) -> Div {
        div()
            .mt(px(4.))
            .text_size(px(FS))
            .line_height(px(LH))
            .text_color(p.muted)
            .child(text.into())
    }

    /// `.study-empty`
    pub(super) fn study_empty(text: impl Into<String>) -> Div {
        div().py(px(8.)).line_height(px(21.3)).child(text.into())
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

/// 复习四档按钮的描边 hover：`border-color: line2 → accent_ink`（真壳 `.study-grade button:hover`）。
pub(super) trait GradeHover: Sized {
    fn hover_fade_border(self, p: &Palette, key: &str) -> Self;
}

impl GradeHover for Stateful<Div> {
    fn hover_fade_border(self, p: &Palette, key: &str) -> Self {
        let border = crate::motion::hover_color(format!("{key}-b"), p.line2, p.accent_ink);
        let text = crate::motion::hover_color(format!("{key}-t"), p.muted, p.bright);
        self.border_color(border).text_color(text)
    }
}
