//! 单集页「本集问答」面板（真壳 `builtin-plugins/ask`，slot `slot:ask-episode`）。
//!
//! 骨架照 `ask/style.css`：panel（1px line / radius 12 / pad 14·16 / margin 14·0 / bg panel）
//! + head（「本集问答」+ muted 副标）+ box（输入框 + 「检索原话」「AI 回答」）+ 回答区
//! + 命中行（时间 / 原文 / 中文译文，可点跳）+ note（「回答只基于本集文字稿里的 8 段原话…」）。
//!
//! 只负责画；动作在 `app/ask.rs`。

use crate::app::{AppState, short};
use crate::form::Field;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, FontWeight, StyledText, div, px};
use mt_core::ask;
use mt_core::crossask;

impl AppState {
    /// 命中行里要高亮的下标区间（按当前词表做大小写不敏感匹配，字节区间）。
    fn ask_marks(text: &str, query: &str) -> Vec<(std::ops::Range<usize>, gpui::HighlightStyle)> {
        let (_, terms) = ask::query_terms(query);
        let low = text.to_lowercase();
        let mut out: Vec<(std::ops::Range<usize>, gpui::HighlightStyle)> = Vec::new();
        for t in terms {
            if t.is_empty() {
                continue;
            }
            let mut from = 0usize;
            while let Some(pos) = low[from..].find(&t) {
                let start = from + pos;
                let end = start + t.len();
                // 小写化可能改字节长度（罕见），只在边界合法时收
                if text.is_char_boundary(start) && text.is_char_boundary(end) {
                    out.push((start..end, gpui::HighlightStyle::default()));
                }
                from = end.max(start + 1);
                if from >= low.len() {
                    break;
                }
            }
        }
        out.sort_by_key(|(r, _)| r.start);
        out
    }

    pub fn ask_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let poster = p.pack.poster();
        let ep_id = self
            .current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_default();
        self.ui.ask_mut().reset_for(&ep_id);
        let has_doc = self
            .rt
            .doc()
            .as_ref()
            .map(|d| !d.cues.is_empty())
            .unwrap_or(false);
        let q = self.ui.ask_input().trim().to_string();
        let scope = self.ui.ask().scope;
        let hits = self.ui.ask().hits.clone();
        let lib_hits = self.ui.ask().lib_hits.clone();
        let searched = self.ui.ask().searched;
        let answer = self.ui.ask().answer.clone();
        let error = self.ui.ask().error.clone();
        let busy = self.ui.ask().busy;

        let head = div()
            .flex()
            .items_baseline()
            .gap(px(10.))
            .mb(px(8.))
            .child(
                div()
                    .text_size(px(if poster { 15. } else { 13. }))
                    .font_weight(if poster {
                        FontWeight::BOLD
                    } else {
                        FontWeight::SEMIBOLD
                    })
                    .text_color(p.ink)
                    .child(match scope {
                        0 => "本集问答",
                        1 => "本节目问答",
                        _ => "跨集问答",
                    }),
            )
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(match scope {
                        0 => "检索 + AI 作答 · 复用「设置 → AI 接口」的 Key",
                        1 => "在本节目所有已加载文字稿的单集里检索 + AI 作答",
                        _ => "在全部已索引文字稿里检索 + AI 作答",
                    }),
            );

        let search_btn = ui::btn_ghost(self.rt.motion(), p, "ask-search", "检索原话")
            .id("ask-search")
            .tooltip(ui::tip("不调用 AI，直接在文字稿里搜相关原话"))
            .on_click(cx.listener(|this, _, _, cx| this.ask_search(cx)));
        let ai_btn = ui::btn_ghost(
            self.rt.motion(),
            p,
            "ask-ai",
            if busy { "作答中…" } else { "AI 回答" },
        )
        .id("ask-ai")
        .tooltip(ui::tip("检索相关原话后交给 AI 作答（Enter 直接提问）"))
        .when(busy, |d| d.opacity(0.55))
        .when(!busy, |d| {
            d.on_click(cx.listener(|this, _, _, cx| this.ask_ai(cx)))
        });

        let box_row = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(self.input_row_grow_h(p, Field::AskQ, 36., cx))
            .child(search_btn)
            .child(ai_btn);

        let scope_bar = div()
            .flex()
            .items_center()
            .gap(px(6.))
            .flex_wrap()
            .mb(px(8.))
            .children(
                ["本集", "本节目", "全部已索引"]
                    .into_iter()
                    .enumerate()
                    .map(|(i, label)| {
                        ui::chip(self.rt.motion(), p, label, scope as usize == i)
                            .id(("ask-scope", i))
                            .tooltip(ui::tip(match i {
                                0 => "只检索当前这一集的文字稿",
                                1 => "检索同一节目里所有已加载文字稿的单集",
                                _ => "检索本地全部已索引文字稿的单集，引用会带节目名",
                            }))
                            .on_click(
                                cx.listener(move |this, _, _, cx| this.ask_set_scope(i as u8, cx)),
                            )
                    }),
            );

        let mut panel = div().flex().flex_col().mt(px(14.));
        // AES-01：海报墙「去容器」——问答面板不留底/描边/圆角/内距，直接落在暗房底上。
        if !poster {
            panel = panel
                .p(px(14.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(12.))
                .bg(p.card_overlay_bg());
            panel = super::island_glass(p, panel);
        }
        let mut panel = panel.child(head).child(scope_bar).child(box_row);

        // —— 回答区 ——
        if busy && answer.is_empty() {
            // 真壳 doAsk：await 期间先贴「正在检索原话并让模型作答…」
            panel = panel.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("正在检索原话并让模型作答…"),
            );
        }
        if !answer.is_empty() {
            let mut body = div()
                .flex()
                .flex_col()
                .gap(px(6.))
                .mt(px(10.))
                .text_size(px(13.))
                .line_height(px(20.))
                .text_color(p.ink);
            if error.as_deref() == Some("setup") {
                body = body.child(div().text_size(px(12.)).text_color(p.muted).child(answer));
                body = body.child(
                    // 真壳是行内 `.btn.ghost`：包一层 flex 免得被纵向拉伸成整行
                    div().mt(px(8.)).flex().child(
                        ui::btn_ghost(
                            self.rt.motion(),
                            p,
                            "ask-goto-settings",
                            "去「AI 接口」设置",
                        )
                        .id("ask-goto-settings")
                        .on_click(cx.listener(|this, _, _, cx| {
                            // 真壳 `openSettings('study')`：落到设置页的 AI 接口分区
                            *this.ui.page_mut() = crate::app::Page::Settings;
                            *this.ui.set_sec_mut() = 4;
                            cx.notify();
                        })),
                    ),
                );
            } else if scope == 0 {
                // 真壳 `renderAnswer`：把 `[m:ss]` 换行内小按钮，文本按行流式排。
                // gpui 没有 inline-block，所以用 StyledText 高亮 + InteractiveText
                // 做行内可点引用（下划线 + accent），换行交给文本自身。
                // 一行文本 + 行内可点引用（字节区间 → 时间码）
                type RefSpan = (std::ops::Range<usize>, f64);
                let mut lines: Vec<(String, Vec<RefSpan>)> = vec![(String::new(), Vec::new())];
                for (part, at) in ask::split_citations(&answer) {
                    match at {
                        Some(at) => {
                            let label = ask::clock_label(at);
                            let cur = lines.last_mut().unwrap();
                            let start = cur.0.len();
                            cur.0.push_str(&label);
                            cur.1.push((start..cur.0.len(), at));
                        }
                        None => {
                            for (i, chunk) in part.split('\n').enumerate() {
                                if i > 0 {
                                    lines.push((String::new(), Vec::new()));
                                }
                                lines.last_mut().unwrap().0.push_str(chunk);
                            }
                        }
                    }
                }
                for (li, (text, cites)) in lines.into_iter().enumerate() {
                    if text.trim().is_empty() {
                        continue;
                    }
                    let ranges: Vec<std::ops::Range<usize>> =
                        cites.iter().map(|(r, _)| r.clone()).collect();
                    let ats: Vec<f64> = cites.iter().map(|(_, a)| *a).collect();
                    let mut st = StyledText::new(text);
                    if !ranges.is_empty() {
                        let accent: gpui::Hsla = p.accent.into();
                        let hl: Vec<(std::ops::Range<usize>, gpui::HighlightStyle)> = ranges
                            .iter()
                            .map(|r| {
                                (
                                    r.clone(),
                                    gpui::HighlightStyle {
                                        color: Some(accent),
                                        underline: Some(gpui::UnderlineStyle {
                                            thickness: px(1.),
                                            color: Some(accent),
                                            wavy: false,
                                        }),
                                        ..Default::default()
                                    },
                                )
                            })
                            .collect();
                        st = st.with_highlights(hl);
                    }
                    let ent = cx.entity();
                    let el = gpui::InteractiveText::new(("ask-ans", li), st).on_click(
                        ranges,
                        move |ix, _, cx| {
                            if let Some(at) = ats.get(ix).copied() {
                                ent.update(cx, |this, cx| this.ask_jump(at, cx));
                            }
                        },
                    );
                    body = body.child(div().child(el));
                }
            } else {
                // 跨集回答：`[节目名 m:ss]` 引用可点跳；纯 `[m:ss]` 按当前集跳
                type LibRefSpan = (std::ops::Range<usize>, (String, f64));
                let mut lines: Vec<(String, Vec<LibRefSpan>)> = vec![(String::new(), Vec::new())];
                for (part, cite) in crossask::split_library_citations(&answer) {
                    match cite {
                        Some((name, at)) => {
                            let label = if name.is_empty() {
                                ask::clock_label(at)
                            } else {
                                format!("{name} {}", ask::clock_label(at))
                            };
                            let cur = lines.last_mut().unwrap();
                            let start = cur.0.len();
                            cur.0.push_str(&label);
                            cur.1.push((start..cur.0.len(), (name, at)));
                        }
                        None => {
                            for (i, chunk) in part.split('\n').enumerate() {
                                if i > 0 {
                                    lines.push((String::new(), Vec::new()));
                                }
                                lines.last_mut().unwrap().0.push_str(chunk);
                            }
                        }
                    }
                }
                for (li, (text, cites)) in lines.into_iter().enumerate() {
                    if text.trim().is_empty() {
                        continue;
                    }
                    let ranges: Vec<std::ops::Range<usize>> =
                        cites.iter().map(|(r, _)| r.clone()).collect();
                    let refs: Vec<(String, f64)> = cites.iter().map(|(_, a)| a.clone()).collect();
                    let mut st = StyledText::new(text);
                    if !ranges.is_empty() {
                        let accent: gpui::Hsla = p.accent.into();
                        let hl: Vec<(std::ops::Range<usize>, gpui::HighlightStyle)> = ranges
                            .iter()
                            .map(|r| {
                                (
                                    r.clone(),
                                    gpui::HighlightStyle {
                                        color: Some(accent),
                                        underline: Some(gpui::UnderlineStyle {
                                            thickness: px(1.),
                                            color: Some(accent),
                                            wavy: false,
                                        }),
                                        ..Default::default()
                                    },
                                )
                            })
                            .collect();
                        st = st.with_highlights(hl);
                    }
                    let ent = cx.entity();
                    let el = gpui::InteractiveText::new(("ask-lib-ans", li), st).on_click(
                        ranges,
                        move |ix, _, cx| {
                            if let Some((name, at)) = refs.get(ix).cloned() {
                                ent.update(cx, |this, cx| this.lib_citation_jump(&name, at, cx));
                            }
                        },
                    );
                    body = body.child(div().child(el));
                }
            }
            panel = panel.child(body);
            if error.as_deref() != Some("setup") {
                panel = panel.child(
                    div().flex().justify_end().mt(px(4.)).child(
                        ui::pill_button(self.rt.motion(), p, "复制回答", false)
                            .id("ask-copy")
                            .tooltip(ui::tip("把 AI 回答（含引用）复制到剪贴板"))
                            .on_click(cx.listener(|this, _, _, cx| this.ask_copy_answer(cx))),
                    ),
                );
            }
        }

        // —— 命中行 ——
        if searched && scope == 0 && !hits.is_empty() {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(10.))
                .border_t_1()
                .border_color(p.line2);
            for (i, h) in hits.iter().enumerate() {
                let at = h.start;
                let marks = Self::ask_marks(&h.text, &q);
                let text_el = if marks.is_empty() {
                    StyledText::new(h.text.clone())
                } else {
                    StyledText::new(h.text.clone()).with_highlights(marks)
                };
                let row = div()
                    .id(format!("ask-hit-{i}"))
                    .flex()
                    .items_baseline()
                    .gap(px(10.))
                    .py(px(8.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .cursor_pointer()
                    .text_color(self.rt.motion().hover_color(
                        format!("ask-hit-{i}"),
                        p.ink,
                        p.accent,
                    ))
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("ask-hit-{i}"), format!("ask-hit-{i}")),
                    )
                    .child(
                        div()
                            .flex_none()
                            .w(px(42.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(ask::clock_label(at)),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(2.))
                            .text_size(px(13.))
                            .line_height(px(20.))
                            .child(text_el)
                            .when(!h.zh.is_empty(), |d| {
                                d.child(
                                    div()
                                        .text_size(px(11.5))
                                        .text_color(p.muted)
                                        .child(h.zh.clone()),
                                )
                            }),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| this.ask_jump(at, cx)));
                list = list.child(row);
            }
            panel = panel.child(list);
        }

        // —— 跨集命中行（带节目名 · 单集标题，可点跳到那一集的时间点）——
        if searched && scope != 0 && !lib_hits.is_empty() {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(10.))
                .border_t_1()
                .border_color(p.line2);
            for (i, h) in lib_hits.iter().enumerate() {
                let at = h.start;
                let ep = h.ep.clone();
                let marks = Self::ask_marks(&h.text, &q);
                let text_el = if marks.is_empty() {
                    StyledText::new(h.text.clone())
                } else {
                    StyledText::new(h.text.clone()).with_highlights(marks)
                };
                let row = div()
                    .id(format!("ask-lhit-{i}"))
                    .flex()
                    .items_baseline()
                    .gap(px(10.))
                    .py(px(8.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .cursor_pointer()
                    .text_color(self.rt.motion().hover_color(
                        format!("ask-lhit-{i}"),
                        p.ink,
                        p.accent,
                    ))
                    .child(
                        self.rt
                            .motion()
                            .hover_probe(format!("ask-lhit-{i}"), format!("ask-lhit-{i}")),
                    )
                    .child(
                        div()
                            .flex_none()
                            .w(px(42.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(ask::clock_label(at)),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(2.))
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!("{} · {}", h.show, short(&h.title, 36))),
                            )
                            .child(div().text_size(px(13.)).line_height(px(20.)).child(text_el))
                            .when(!h.zh.is_empty(), |d| {
                                d.child(
                                    div()
                                        .text_size(px(11.5))
                                        .text_color(p.muted)
                                        .child(h.zh.clone()),
                                )
                            }),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| this.lib_jump(&ep, at, cx)));
                list = list.child(row);
            }
            panel = panel.child(list);
        }

        // —— 空态（逐字对齐真壳）——
        // 没有文字稿时真壳只给「还没加载文字稿」，不再叠一句「没有找到相关原话」
        if searched && scope == 0 && hits.is_empty() && !q.is_empty() && has_doc {
            let msg = if ask::has_cjk(&q) {
                "没有找到相关原话。中文检索只覆盖带中文译文的集；也可以换英文关键词试试。"
            } else {
                "没有找到相关原话。换个更短的说法试试。"
            };
            panel = panel.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(msg),
            );
        }
        if searched && scope != 0 && lib_hits.is_empty() && !q.is_empty() {
            let msg = if ask::has_cjk(&q) {
                "这些单集里没有找到相关原话。中文检索只覆盖带中文译文的集；也可以换英文关键词试试。"
            } else {
                "这些单集里没有找到相关原话。换个更短的说法试试。"
            };
            panel = panel.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(msg),
            );
        }
        if !has_doc && scope == 0 {
            panel = panel.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("这一集还没有加载文字稿。先点「▶ 播放单集」，等字幕出来再问。"),
            );
        }

        panel.child(
            div()
                .mt(px(8.))
                .text_size(px(11.))
                .text_color(p.dim)
                .child(if scope == 0 {
                    "回答只基于本集文字稿里的 8 段原话，时间点可点跳；没有依据时会直接说没有。"
                } else {
                    "回答只基于所选范围内的 8 段原话，引用 [节目名 m:ss] 与命中行都可点跳到对应单集；没有依据时会直接说没有。"
                }),
        )
    }
}
