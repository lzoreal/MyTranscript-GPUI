//! 单集页「AI 概览卡」：一句话总结 + 带时间戳要点（点击跳转）+ 提及 chips（点开搜索），
//! 右上角「生成 / 重新生成」和「＋ 记此刻」（边听边记，把当前句存进笔记）。
//! 只负责画，数据与动作在 `src/app/overview.rs`。

use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};
use mt_core::ask::clock_label;

impl AppState {
    pub fn overview_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let card = self.ov_current();
        let has_doc = !self.cues_ref().is_empty();
        let mentions = self.ov_mentions();
        let regenerating = card.data.is_some();

        let head =
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(10.))
                .mb(px(8.))
                .child(
                    div()
                        .flex()
                        .items_baseline()
                        .gap(px(10.))
                        .child(
                            div()
                                .id("ov-panel")
                                .text_size(px(13.))
                                .font_weight(gpui::FontWeight::SEMIBOLD)
                                .text_color(p.ink)
                                .child("AI 概览卡"),
                        )
                        .child(
                            div()
                                .text_size(px(11.))
                                .text_color(p.muted)
                                .child("一句话 · 带时间戳要点 · 提及"),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .flex_wrap()
                        .items_center()
                        .justify_end()
                        .gap(px(8.))
                        // 导出 3–5 张可选：点小 chip 循环切换张数
                        .child(
                            div().flex().items_center().child(
                                ui::chip(
                                    self.rt.motion(),
                                    p,
                                    &format!("轮播图 {} 张", self.ui.carousel_n()),
                                    false,
                                )
                                .id("carousel-n")
                                .tooltip(ui::tip("点击切换导出张数：3 → 4 → 5 张"))
                                .on_click(cx.listener(|this, _, _, cx| this.carousel_cycle_n(cx))),
                            ),
                        )
                        .child(
                            ui::pill_button(self.rt.motion(), p, "导出轮播图", false)
                                .id("carousel-export")
                                .tooltip(ui::tip("导出竖屏金句轮播图（PNG）到导出目录"))
                                .on_click(cx.listener(|this, _, _, cx| this.carousel_export(cx))),
                        )
                        .child(
                            ui::pill_button(self.rt.motion(), p, "＋ 记此刻", false)
                                .id("qnote-add")
                                .tooltip(ui::tip("把当前播放位置的句子记进笔记（边听边记）"))
                                .on_click(cx.listener(|this, _, _, cx| this.quick_note_now(cx))),
                        )
                        .children(card.data.is_some().then(|| {
                            ui::pill_button(self.rt.motion(), p, "复制 Markdown", false)
                                .id("ov-copy")
                                .tooltip(ui::tip("把概览卡复制为带时间戳的 Markdown"))
                                .on_click(cx.listener(|this, _, _, cx| this.ov_copy_md(cx)))
                        }))
                        .children(if card.busy {
                            Some(
                                ui::pill_button(self.rt.motion(), p, "取消", false)
                                    .id("ov-cancel")
                                    .tooltip(ui::tip("停止本次生成，保留上一版概览"))
                                    .on_click(cx.listener(|this, _, _, cx| this.ov_cancel(cx))),
                            )
                        } else {
                            has_doc.then(|| {
                                ui::pill_button(
                                    self.rt.motion(),
                                    p,
                                    if regenerating {
                                        "重新生成"
                                    } else {
                                        "生成概览"
                                    },
                                    regenerating,
                                )
                                .id("ov-gen")
                                .tooltip(ui::tip(
                                    "调用已配置的 AI 读本集文字稿，生成一句话 + 要点 + 提及",
                                ))
                                .on_click(cx.listener(
                                    move |this, _, _, cx| this.ov_generate(regenerating, cx),
                                ))
                            })
                        }),
                );

        let mut body = div().flex().flex_col().gap(px(8.));
        if card.busy {
            body = body.child(
                div()
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("正在读文字稿生成概览…"),
            );
        }
        if let Some(err) = card.error.as_ref() {
            if err == "setup" {
                body = body
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("还没配置模型：请先在「设置 → AI 接口」填写 API 地址、Key 和模型，再回来生成概览。"),
                    )
                    .child(
                        div().flex().child(
                            ui::btn_ghost(self.rt.motion(), p, "ov-goto-settings", "去「AI 接口」设置")
                                .id("ov-goto-settings")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.page_mut() = crate::app::Page::Settings;
                                    *this.ui.set_sec_mut() = 4;
                                    cx.notify();
                                })),
                        ),
                    );
            } else {
                body = body.child(
                    div()
                        .text_size(px(11.5))
                        .text_color(p.accent)
                        .child(format!("概览生成失败：{}", short(err, 120))),
                );
            }
        }
        if let Some(data) = card.data.as_ref() {
            if !data.one_line.trim().is_empty() {
                body = body.child(
                    div()
                        .id("ov-one-line")
                        .px(px(12.))
                        .py(px(10.))
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(p.accent)
                        .text_size(px(13.))
                        .font_weight(gpui::FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(data.one_line.clone()),
                );
            }
            for (i, pt) in data.points.iter().enumerate() {
                let at = pt.at;
                body = body.child(
                    div()
                        .id(format!("ov-pt-{i}"))
                        .flex()
                        .items_baseline()
                        .gap(px(8.))
                        .cursor_pointer()
                        .text_color(self.rt.motion().hover_color(
                            format!("ov-pt-{i}"),
                            p.ink,
                            p.accent,
                        ))
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("ov-pt-{i}"), format!("ov-pt-{i}")),
                        )
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(10.5))
                                .text_color(p.accent)
                                .child(clock_label(at)),
                        )
                        .child(div().text_size(px(12.)).child(pt.text.clone()))
                        .on_click(cx.listener(move |this, _, _, cx| this.ask_jump(at, cx))),
                );
            }
        }
        if card.data.is_none() && !card.busy && card.error.as_deref() != Some("setup") {
            body = body.child(div().text_size(px(11.5)).text_color(p.muted).child(
                if has_doc {
                    "点「生成概览」，用当前模型把整集压成一句话 + 3–5 条带时间戳的要点；也可以先「＋ 记此刻」。"
                } else {
                    "这一集还没有文字稿；仍可以点「＋ 记此刻」把此刻存进笔记。"
                },
            ));
        }
        if !mentions.is_empty() {
            let mut row = div()
                .id("ov-mentions")
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(6.))
                .mt(px(2.))
                .child(div().text_size(px(10.5)).text_color(p.dim).child("提及"));
            for (i, m) in mentions.iter().enumerate() {
                let label = format!("{} · {}", m.kind, m.name);
                row = row.child(
                    div()
                        .id(format!("ov-m-{i}"))
                        .px(px(8.))
                        .py(px(3.))
                        .rounded(p.r(99.))
                        .border_1()
                        .border_color(p.line)
                        .cursor_pointer()
                        .text_size(px(11.))
                        .text_color(self.rt.motion().hover_color(
                            format!("ov-m-{i}"),
                            p.muted,
                            p.accent,
                        ))
                        .child(
                            self.rt
                                .motion()
                                .hover_probe(format!("ov-m-{i}"), format!("ov-m-{i}")),
                        )
                        .child(short(&label, 28))
                        .on_click(cx.listener(move |this, _, _, cx| this.ov_open_mention(i, cx))),
                );
            }
            body = body.child(row);
        }

        let mut panel = div().flex().flex_col().mt(px(14.));
        if !p.pack.poster() {
            panel = panel
                .p(px(14.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(12.))
                .bg(p.card_overlay_bg());
            panel = super::island_glass(p, panel);
        }
        panel.child(head).child(body)
    }
}
