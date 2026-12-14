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

impl AppState {
    /// 点单词 → 开面板（真壳 `lookupWord(raw, at)`）。
    /// 词不合法（数字/标点）直接忽略，与真壳 `if (!word) return` 同义。
    pub fn word_open(&mut self, raw: &str, at: Option<f64>, cx: &mut Context<Self>) {
        let Some(word) = crate::word::clean_word(raw) else {
            return;
        };
        // 同一个词再点一次：面板已经开着且已就绪，就不重复请求（真壳有 wordCache）
        if let Some(p) = self.ui.word.as_ref() {
            if p.word == word && matches!(p.state, WordState::Ready(_)) {
                cx.notify();
                return;
            }
        }
        self.ui.word = Some(WordPanel {
            word: word.clone(),
            at,
            state: WordState::Loading,
        });
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.word_rx = Some(rx);
        std::thread::spawn(move || {
            let res = crate::word::lookup(&word);
            let _ = tx.send((word, res));
        });
        cx.notify();
    }

    pub fn word_close(&mut self, cx: &mut Context<Self>) {
        self.ui.word = None;
        self.rt.word_rx = None;
        cx.notify();
    }

    /// 视口级浮层：真壳 `#wordPanel` 是 `position:fixed`，必须挂在窗口根上，
    /// 不能挂在阅读页根里——那一层会被长稿撑高，`bottom:109px` 会落到视口外面。
    pub fn word_panel_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        if self.ui.word.is_none() {
            return div().into_any_element();
        }
        div()
            .absolute()
            .right(px(16.))
            // 真壳 `bottom: calc(var(--dock,120px) + 14px)`，桌面端 dock 量到 95
            .bottom(px(109.))
            .child(self.word_panel(p, cx))
            .into_any_element()
    }

    /// 面板本体。`None` 时返回空元素，调用处直接 `.child(...)` 即可。
    pub fn word_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(panel) = self.ui.word.clone() else {
            return div().into_any_element();
        };
        let bright = p.ink;
        let mono = crate::pages::MONO;

        // —— header：词 + 音标 + 本词胶囊 + 关闭 ——
        let mut head = div().flex().items_center().gap(px(8.)).child(
            div()
                .text_size(px(13.5))
                .font_weight(FontWeight::SEMIBOLD)
                .line_height(px(17.6))
                .text_color(bright)
                .child(panel.word.clone()),
        );
        if let WordState::Ready(e) = &panel.state {
            if !e.phonetic.is_empty() {
                head = head.child(
                    div()
                        .font_family(mono)
                        .text_size(px(10.5))
                        .line_height(px(13.6))
                        .text_color(p.accent2)
                        .child(e.phonetic.clone()),
                );
            }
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
                    .text_size(px(10.))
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
        let icon_color = crate::motion::hover_color("word-close", p.muted, p.ink);
        head = head.child(
            crate::motion::hover_fade(
                "word-close",
                rgba(0x00000000),
                rgba(0x00000000),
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
                .text_size(px(10.5))
                .line_height(px(17.9))
                .text_color(p.muted)
                .child("正在查词…")
                .into_any_element(),
            WordState::Failed(msg) => div()
                .text_size(px(10.5))
                .line_height(px(17.9))
                .text_color(p.muted)
                .child(msg.clone())
                .into_any_element(),
            WordState::Ready(e) if e.senses.is_empty() => div()
                .text_size(px(10.5))
                .line_height(px(17.9))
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
                        .text_size(px(12.))
                        .line_height(px(20.4))
                        .text_color(p.muted)
                        .when(!s.pos.is_empty(), |d| {
                            d.child(
                                div()
                                    .flex_none()
                                    .font_family(mono)
                                    .text_size(px(10.5))
                                    .line_height(px(20.4))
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
                color: gpui::Hsla::from(gpui::rgba(0x000000d9)),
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
                    .child(body),
            )
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|_, _: &gpui::MouseDownEvent, _, cx| cx.stop_propagation()),
            )
            .into_any_element()
    }
}
