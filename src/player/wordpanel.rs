//! 查词面板（真壳 `#wordPanel`，`site/player.css` 的 `.word-panel`）。
//!
//! 位置与尺寸照抄：`position:fixed; right:16px; bottom: calc(dock + 14px); width: min(330px, 86vw)`，
//! 内边距 13/14、圆角 8、`1px var(--edge)` 描边、`panel 98%` 底 + 大阴影 + 18px 背景模糊。
//! 行内结构：`header(strong 词 + span 音标 + 关闭)` + `word-body(flex-col gap8, max-h 240 可滚)`。
//!
//! 义项排布与真壳一致：`meanings.slice(0,4)`，每条 `definitions.slice(0,2)`；
//! 词性前缀用 mono 小字、accent2、大写（`.word-sense i`）。
//!
//! 真壳的词面板右上还有「本词 12:45」胶囊（`.word-at`，点它 seek 到词起点并关面板）——
//! 这个胶囊是 JS 动态插进 header 的，样式表里没有独立规则，按 `.dockquickbtn` 家族给了一档近似。

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::icons;
use crate::state::ui::{WordPanel, WordState};
use crate::theme::Palette;

/// 面板宽：真壳 `width:min(330px,86vw)`。桌面版内容宽固定，取 330。
const W: f32 = 330.;

/// 正文里「这个词在术语表里」的记号，对齐真壳 `.word.vocab-mark` + `.study-kind-*`。
///
/// 颜色优先级与真壳 CSS 的书写顺序一致：分类色（slang/idiom/phrasal/collocation/phrase）
/// > 术语表 accent（72%）> 三态（learning 金 / known 绿）。`ignored` 只是半透明，
/// > 与下划线共存（真壳 `.word.study-ignored{opacity:.55}`）。
pub fn word_term_mark<E: Styled>(
    d: E,
    p: &crate::theme::Palette,
    status: Option<&str>,
    term: Option<&(String, String)>,
    opacity: f32,
) -> E {
    use crate::store::{STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING};
    let dim = if status == Some(STATUS_IGNORED) {
        opacity * 0.55
    } else {
        opacity
    };
    let d = d.opacity(dim);
    let kind = term.and_then(|(_, k)| mt_core::study_ai::kind_class(k));
    let color: Option<gpui::Rgba> = match kind {
        // 真壳 site/player.css:552-556 的五个色（85% 透明）
        Some("slang") => Some(crate::theme::tokens::term_slang()),
        Some("idiom") => Some(crate::theme::tokens::term_idiom()),
        Some("phrasal") => Some(crate::theme::tokens::term_phrasal()),
        Some("collocation") => Some(crate::theme::tokens::term_collocation()),
        Some(_) => Some(p.accent2.opacity(0.8)),
        None => {
            if term.is_some() {
                // 在术语表但没有分类：accent 72%（真壳 .word.vocab-mark）
                Some(p.accent.opacity(0.72))
            } else {
                match status {
                    Some(STATUS_LEARNING) => Some(crate::theme::tokens::term_learning()),
                    Some(STATUS_KNOWN) => Some(crate::theme::tokens::term_known()),
                    _ => None,
                }
            }
        }
    };
    match color {
        Some(c) => d
            .text_decoration_solid()
            .text_decoration_1()
            .text_decoration_color(c),
        None => d,
    }
}

impl AppState {
    /// 点单词 → 开面板（真壳 `lookupWord(raw, at)`）。
    /// 词不合法（数字/标点）直接忽略，与真壳 `if (!word) return` 同义。
    pub fn word_open(&mut self, raw: &str, at: Option<f64>, cx: &mut Context<Self>) {
        let Some(word) = crate::word::clean_word(raw) else {
            return;
        };
        // 同一个词再点一次：面板已经开着且已就绪，就不重复请求（真壳有 wordCache）
        if let Some(p) = self.ui.word().as_ref()
            && p.word == word
            && matches!(p.state, WordState::Ready(_))
        {
            cx.notify();
            return;
        }
        *self.ui.word_mut() = Some(WordPanel {
            word: word.clone(),
            at,
            state: WordState::Loading,
        });
        // 查过的词直接复用本地缓存（AI 结果与词典结果都缓存），不再重复请求
        let wkey = crate::word::cache_key(&word);
        if let Some(entry) = self.library.study_store().cache.get(&wkey)
            && let Ok(e) = serde_json::from_value::<crate::word::Entry>(entry.data.clone())
        {
            *self.ui.word_mut() = Some(WordPanel {
                word,
                at,
                state: WordState::Ready(e),
            });
            cx.notify();
            return;
        }
        // 取点击处所在句作为 AI 查词的语境（没有就按词典查）
        let context = at
            .and_then(|t| {
                self.rt
                    .doc()
                    .as_ref()
                    .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t).map(|c| c.en.clone()))
            })
            .unwrap_or_default();
        let cfg = if self.study_ready() {
            Some(self.llm_config())
        } else {
            None
        };
        let lang = self.study_lang_name().to_string();
        let ok = self.spawn_word_lookup(word, context, cfg, lang);
        if !ok && let Some(wp) = self.ui.word_mut().as_mut() {
            wp.state = WordState::Failed("起后台线程失败，请重试".to_string());
        }
        cx.notify();
    }

    pub fn word_close(&mut self, cx: &mut Context<Self>) {
        *self.ui.word_mut() = None;
        cx.notify();
    }

    /// 标三态（真壳 `studyMarkWord`）：学习中没有 `aria-pressed` 之外的效果，
    /// 生词本里若有同词，`Study::mark` 会把它的 `status` 一起改掉。
    pub fn word_mark(&mut self, raw: &str, status: &str, cx: &mut Context<Self>) {
        self.library.study_mut().mark(raw, Some(status));
        self.save();
        cx.notify();
    }

    /// 加进生词本（真壳 `studyAddVocab`）：去重、插队首、标 learning、两条 toast 文案逐字一致。
    pub fn word_add_vocab(&mut self, cx: &mut Context<Self>) {
        let Some(panel) = self.ui.word().clone() else {
            return;
        };
        let now = crate::word::now_ms();
        let mut item = crate::store::VocabItem::new(panel.word.clone(), now);
        if let WordState::Ready(e) = &panel.state {
            item.phonetic = e.phonetic.clone();
            item.meaning = crate::word::meaning_of(e);
        }
        item.source = "本集".to_string();
        if let Some(at) = panel.at {
            item.start = at as f32;
            item.end = at as f32;
            if let Some(cue) = self.cues_ref().iter().find(|c| (c.t - at).abs() < 0.5) {
                item.end = item.start.max(0.);
                item.example = cue.en.clone();
                item.example_zh = cue.zh.clone().unwrap_or_default();
            }
            if let Some(ep) = self.current_episode() {
                item.episode_id = ep.id.clone();
                item.episode_title = ep.title.clone();
                item.show_slug = self.library.show_slug().clone();
            }
        }
        if self.library.study_mut().add(item) {
            self.save();
            let msg = format!("已加入生词本：{}（已排入复习）", panel.word);
            self.toast(msg, cx);
        } else {
            let msg = format!("生词本里已经有「{}」了。", panel.word);
            self.toast(msg, cx);
        }
        cx.notify();
    }

    /// 词义卡底部状态行（真壳 `.word-status`）：学习中 / 已掌握 / 忽略 + 「＋ 生词本」或「已在生词本」徽标。
    fn word_status_row(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(panel) = self.ui.word().clone() else {
            return div();
        };
        let word = panel.word.clone();
        let cur = self
            .library
            .study()
            .status_of(&word)
            .map(|s| s.to_string())
            .unwrap_or_default();
        let in_vocab = self.library.study().in_vocab(&word);
        let mut row = div()
            .flex()
            .flex_wrap()
            .gap(px(4.))
            .mt(px(10.))
            .pt(px(9.))
            .border_t_1()
            .border_color(p.line2);
        // 三个三态胶囊：pressed 时描边走 accent_ink、字走 bright、底 12% accent
        for st in [
            crate::store::STATUS_LEARNING,
            crate::store::STATUS_KNOWN,
            crate::store::STATUS_IGNORED,
        ] {
            let on = cur == st;
            let label = crate::store::Study::status_label(st);
            let key = format!("word-st-{st}");
            let w2 = word.clone();
            let st2 = st.to_string();
            let mut b = div()
                .id(key.clone())
                .relative()
                .h(px(30.))
                .px(px(9.))
                .flex()
                .items_center()
                .rounded(p.r(10.))
                .border_1()
                .text_size(crate::ui::fs(11.))
                .text_color(if on { p.bright } else { p.muted })
                .cursor_pointer()
                .child(self.rt.motion().hover_probe(key.clone(), key))
                .child(label);
            b = if on {
                b.border_color(p.accent_ink).bg(p.accent.opacity(0.12))
            } else {
                b.border_color(p.line2)
            };
            row = row.child(b.on_click(cx.listener(move |this, _, _, cx| {
                this.word_mark(&w2, &st2, cx);
            })));
        }
        if in_vocab {
            row = row.child(
                div()
                    .ml(px(6.))
                    .px(px(6.))
                    .py(px(2.))
                    .rounded(px(999.))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(crate::pages::MONO)
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .child("已在生词本"),
            );
        } else {
            row = row.child(
                div()
                    .id("word-add")
                    .h(px(30.))
                    .px(px(9.))
                    .flex()
                    .items_center()
                    .rounded(p.r(10.))
                    .border_1()
                    .border_color(p.line2)
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child("＋ 生词本")
                    .on_click(cx.listener(|this, _, _, cx| this.word_add_vocab(cx))),
            );
        }
        row
    }

    /// 视口级浮层：真壳 `#wordPanel` 是 `position:fixed`，必须挂在窗口根上，
    /// 不能挂在阅读页根里——那一层会被长稿撑高，`bottom:109px` 会落到视口外面。
    pub fn word_panel_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let (panel, ghost, word_generation) = if let Some(panel) = self.ui.word().clone() {
            (panel, false, self.ui.word_gen())
        } else if let Some((panel, g)) = self.ui.word_closing() {
            (panel, true, g)
        } else {
            return div().into_any_element();
        };
        let view = self.word_panel_for(panel, p, cx);
        let animated = if ghost {
            view.with_animation(
                ("word-panel-out", word_generation),
                Animation::new(crate::motion::anim_dur(crate::motion::WORD_OUT_MS))
                    .with_easing(|d| d * d),
                |el, t| el.opacity(1. - t).top(px(6. * t)),
            )
            .into_any_element()
        } else {
            view.with_animation(
                ("word-panel-in", word_generation),
                Animation::new(crate::motion::anim_dur(crate::motion::WORD_IN_MS))
                    .with_easing(gpui::ease_out_quint()),
                |el, t| el.opacity(t).top(px(6. * (1. - t))),
            )
            .into_any_element()
        };
        div()
            .absolute()
            .right(px(16.))
            // 真壳 `bottom: calc(var(--dock,120px) + 14px)`，桌面端 dock 量到 95
            .bottom(px(109.))
            .when(ghost, |d| d.occlude())
            .child(animated)
            .into_any_element()
    }

    /// 面板本体。`None` 时返回空元素，调用处直接 `.child(...)` 即可。
    pub fn word_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(panel) = self.ui.word().clone() else {
            return div().into_any_element();
        };
        self.word_panel_for(panel, p, cx).into_any_element()
    }

    fn word_panel_for(
        &mut self,
        panel: WordPanel,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> impl gpui::IntoElement + gpui::Styled + 'static {
        let bright = p.ink;
        let mono = crate::pages::MONO;

        // —— header：词 + 音标 + 本词胶囊 + 关闭 ——
        let mut head = div().flex().items_center().gap(px(8.)).child(
            div()
                .text_size(crate::ui::fs(13.5))
                .font_weight(FontWeight::SEMIBOLD)
                .line_height(crate::ui::fs(17.6))
                .text_color(bright)
                .child(panel.word.clone()),
        );
        if let WordState::Ready(e) = &panel.state
            && !e.phonetic.is_empty()
        {
            head = head.child(
                div()
                    .font_family(mono)
                    .text_size(crate::ui::fs(10.5))
                    .line_height(crate::ui::fs(13.6))
                    .text_color(p.accent2)
                    .child(e.phonetic.clone()),
            );
        }
        if let WordState::Ready(e) = &panel.state
            && e.ai
        {
            head = head.child(
                div()
                    .px(px(5.))
                    .h(px(16.))
                    .flex()
                    .items_center()
                    .rounded(px(4.))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(mono)
                    .text_size(crate::ui::fs(9.5))
                    .text_color(p.accent2)
                    .child("AI"),
            );
        }
        if let Some(at) = panel.at {
            let label = format!("本词 {}", crate::data::clock(at as f32));
            head = head.child(
                div()
                    .id("word-at")
                    .h(px(20.))
                    .flex()
                    .items_center()
                    .px(px(6.))
                    .rounded(px(4.))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(mono)
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at as f32);
                        this.word_close(cx);
                    })),
            );
        }
        // 关闭钮：24×24、圆角 ctl、字色 muted→bright（真壳 `header button:hover{color:var(--bright)}`）
        let icon_color = self.rt.motion().hover_color("word-close", p.muted, p.ink);
        head = head.child(
            self.rt.motion().hover_fade(
                "word-close",
                crate::theme::tokens::clear(),
                crate::theme::tokens::clear(),
                p.muted,
                p.ink,
            )(
                div()
                    .id("word-close")
                    .ml_auto()
                    .size(px(24.))
                    .rounded(p.r(6.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(icons::icon("x", 11., gpui::Rgba::from(icon_color))),
            )
            .on_click(cx.listener(|this, _, _, cx| this.word_close(cx))),
        );

        // —— body：义项 / 查词中 / 查不到 ——
        let body = match &panel.state {
            WordState::Loading => div()
                .text_size(crate::ui::fs(10.5))
                .line_height(crate::ui::fs(17.9))
                .text_color(p.muted)
                .child("正在查词…")
                .into_any_element(),
            WordState::Failed(msg) => div()
                .text_size(crate::ui::fs(10.5))
                .line_height(crate::ui::fs(17.9))
                .text_color(p.muted)
                .child(msg.clone())
                .into_any_element(),
            WordState::Ready(e) if e.senses.is_empty() => div()
                .text_size(crate::ui::fs(10.5))
                .line_height(crate::ui::fs(17.9))
                .text_color(p.muted)
                .child("这个词在词典里没有释义。")
                .into_any_element(),
            WordState::Ready(e) => div()
                .flex()
                .flex_col()
                .gap(px(8.))
                .children(e.senses.iter().map(|s| {
                    // 真壳 `<div class="word-sense"><i>NOUN</i>def</div>`：词性行内前缀 + 释义
                    // 每条定义 `<br>` 换行（definitions.slice(0,2).join('<br>')）
                    let defs: Vec<String> = if s.defs.is_empty() {
                        vec!["—".to_string()]
                    } else {
                        s.defs.clone()
                    };
                    div()
                        .flex()
                        .w_full()
                        .min_w_0()
                        .text_size(crate::ui::fs(12.))
                        .line_height(crate::ui::fs(20.4))
                        .text_color(p.muted)
                        .when(!s.pos.is_empty(), |d| {
                            d.child(
                                div()
                                    .flex_none()
                                    .font_family(mono)
                                    .text_size(crate::ui::fs(10.5))
                                    .line_height(crate::ui::fs(20.4))
                                    .text_color(p.accent2)
                                    .mr(px(5.))
                                    .child(s.pos.to_uppercase()),
                            )
                        })
                        .child(
                            div()
                                .flex_1()
                                .min_w_0()
                                .flex()
                                .flex_col()
                                .children(defs.into_iter().map(|d| div().child(d))),
                        )
                }))
                .when(!e.example.is_empty(), |d| {
                    d.child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(2.))
                            .mt(px(2.))
                            .pt(px(7.))
                            .border_t_1()
                            .border_color(p.line2)
                            .text_size(crate::ui::fs(11.5))
                            .line_height(crate::ui::fs(18.))
                            .child(
                                div()
                                    .text_color(p.muted)
                                    .child(format!("例：{}", e.example)),
                            )
                            .when(!e.example_zh.is_empty(), |d| {
                                d.child(div().text_color(p.dim).child(e.example_zh.clone()))
                            }),
                    )
                })
                .into_any_element(),
        };

        div()
            .id("word-panel")
            .relative()
            .flex()
            .flex_col()
            .gap(px(8.))
            .w(px(W))
            .px(px(14.))
            .py(px(13.))
            .rounded(px(8.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel.opacity(0.98))
            .text_color(p.muted)
            // 真壳 `box-shadow: 0 28px 56px -28px rgba(0,0,0,.85)`
            .shadow(vec![gpui::BoxShadow {
                color: gpui::Hsla::from(crate::theme::tokens::black_85()),
                offset: gpui::point(px(0.), px(28.)),
                blur_radius: px(56.),
                spread_radius: px(-28.),
                inset: false,
            }])
            .child(head)
            .child(
                div()
                    .id("word-body")
                    .flex()
                    .flex_col()
                    .gap(px(8.))
                    // 真壳 `.word-body{max-height:240px;overflow:auto}`
                    .max_h(px(240.))
                    .overflow_y_scroll()
                    .child(body)
                    // 状态行也在滚动区里（真壳 `wordStatusHTML` 拼进 wordBody）
                    .child(self.word_status_row(p, cx)),
            )
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|_, _: &gpui::MouseDownEvent, _, cx| cx.stop_propagation()),
            )
    }
}
