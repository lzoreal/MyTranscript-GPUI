//! 单集页顶部的「广告区间」面板（真壳 `adscan` 插件 slot `episode.body.before`）。
//!
//! 骨架照 `adscan/style.css`：panel（1px line / radius 12 / pad 14·16 / margin 14·0 /
//! bg panel）+ head（标题 + muted 副标 + 自动跳过） + 行（时间 / 原文 / 两个 ghost 按钮）
//! + note（11px，一行说明「宁可漏，不误杀」）。

use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, FontWeight, Hsla, div, px};

impl AppState {
    /// 没有文字稿时返回 `None`（整块不渲染，同真壳把 `innerHTML` 清空）。
    pub fn ad_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        if !self.ad_ready() {
            return None;
        }
        let poster = p.pack.poster();
        self.ai_ads_ensure();
        let ranges = self.ad_ranges();
        let (busy_ai, ai_count, ai_err) = self.ai_ads_view();
        let has_ai = ai_count.is_some();
        let auto = self.prefs.skip_ads();

        let h_count = self.ad_heuristic_ranges().len();
        let sub = if busy_ai {
            "AI 正在识别广告…".to_string()
        } else if ranges.is_empty() {
            "没找到明显的广告段".to_string()
        } else if has_ai {
            if h_count > 0 {
                format!("疑似 {} 段 · 文本 + AI", ranges.len())
            } else {
                format!("AI 识别到 {} 段", ranges.len())
            }
        } else {
            format!("疑似 {} 段 · 文本启发式", ranges.len())
        };
        let ai_btn = ui::btn_ghost(
            self.rt.motion(),
            p,
            "ads-ai",
            if busy_ai {
                "识别中…"
            } else if has_ai {
                "↻ AI 重识"
            } else {
                "✦ AI 识别"
            },
        )
        .id("ads-ai")
        .tooltip(ui::tip(
            "调用已配置的 AI 扫描本集文字稿，找出主持人软广与品牌口播",
        ))
        .rounded(p.r(8.))
        .on_click(cx.listener(|this, _, _, cx| {
            this.ai_scan_ads(cx);
        }));

        // 「自动跳过」复选框：14px 圆角方框 + 勾，点整行切换；hover 描边/字色向 accent/ink 靠
        let box_bg = if auto { p.accent } else { p.panel };
        let box_border: Hsla = if auto {
            p.accent.into()
        } else {
            self.rt
                .motion()
                .hover_color("ads-auto", p.line, p.accent_ink)
        };
        let label_col: Hsla = self.rt.motion().hover_color("ads-auto", p.muted, p.ink);
        let check = if auto {
            div()
                .text_size(px(10.))
                .line_height(px(12.))
                .font_weight(FontWeight::BOLD)
                .text_color(p.on_accent)
                .child("✓")
        } else {
            div()
        };
        let auto_row = div()
            .id("ads-auto")
            .relative()
            .tooltip(ui::tip(
                "播放到广告区间时自动跳到段尾；推广（级别 2）和寒暄（级别 3）是否一起跳由 设置 → 播放 →「跳过级别」决定",
            ))
            .flex()
            .items_center()
            .gap(px(6.))
            .cursor_pointer()
            .on_click(cx.listener(|this, _, _, cx| {
                this.ad_auto_toggle(cx);
            }))
            .child(
                div()
                    .flex_none()
                    .w(px(14.))
                    .h(px(14.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(px(4.))
                    .border_1()
                    .border_color(box_border)
                    .bg(box_bg)
                    .child(check),
            )
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(label_col)
                    .child("自动跳过"),
            )
            .child(self.rt.motion().hover_probe("ads-auto", "ads-auto"));

        let head = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .mb(px(8.))
            .child(
                div()
                    .text_size(px(if poster { 15. } else { 13. }))
                    .font_weight(if poster {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(p.ink)
                    .child(ui::display(p, "广告区间", if poster { 15. } else { 13. })),
            )
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .overflow_hidden()
                    .whitespace_nowrap()
                    .text_ellipsis()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(sub),
            )
            .child(ai_btn)
            .child(auto_row);

        let body = if ranges.is_empty() {
            let msg = if has_ai {
                "文字启发式与 AI 都没有找到明显的广告口播。宁可漏，不误杀。"
            } else {
                "文字稿里没有出现「sponsored by / 本节目由…赞助」这类句子。可以点「✦ AI 识别」找主持人软广、品牌口播。宁可漏，不误杀。"
            };
            div()
                .text_size(px(12.))
                .line_height(px(19.))
                .text_color(p.muted)
                .child(msg)
        } else {
            let mut list = div().flex().flex_col();
            for (i, r) in ranges.iter().enumerate() {
                let span = format!(
                    "{} → {}",
                    crate::data::clock(r.start),
                    crate::data::clock(r.end)
                );
                let skip = ui::btn_ghost(self.rt.motion(), p, format!("ads-skip-{i}"), "跳过这段")
                    .id(("ads-skip", i))
                    .tooltip(ui::tip("把播放位置跳到这段广告的结尾"))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ad_skip_range(i, cx);
                    }));
                let jump = ui::btn_ghost(self.rt.motion(), p, format!("ads-jump-{i}"), "听开头")
                    .id(("ads-jump", i))
                    .tooltip(ui::tip("把播放位置跳到这段开头前 1 秒，亲耳确认是不是广告"))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ad_jump_range(i, cx);
                    }));
                let del = ui::btn_ghost(self.rt.motion(), p, format!("ads-del-{i}"), "✕")
                    .id(("ads-del", i))
                    .tooltip(ui::tip("忽略这段：本集不再把它当广告（按单集保存）"))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ad_remove_range(i, cx);
                    }));
                list = list.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .py(px(7.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(12.))
                                .text_color(p.ink)
                                .child(span),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .overflow_hidden()
                                .whitespace_nowrap()
                                .text_ellipsis()
                                .text_size(px(12.))
                                .text_color(p.muted)
                                .child(if r.ai {
                                    format!("AI · {}", r.why)
                                } else {
                                    r.why.clone()
                                }),
                        )
                        .child(skip)
                        .child(jump)
                        .child(del),
                );
            }
            list
        };

        // 手动修正：⏺ 记起点 → ⏹ 到此为止；手动段/被忽略的自动段都按单集落盘
        let cur_id = self.current_episode().map(|e| e.id.clone());
        let marking = self
            .ui
            .ad_mark()
            .clone()
            .filter(|(id, _)| Some(id) == cur_id.as_ref());
        let mark_bar = if let Some((_, start)) = marking {
            let now = self.library.elapsed();
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .mt(px(10.))
                .pt(px(9.))
                .border_t_1()
                .border_color(p.line)
                .child(
                    div()
                        .flex_1()
                        .min_w(px(0.))
                        .text_size(px(12.))
                        .text_color(p.accent)
                        .child(format!(
                            "正在标记广告：起点 {} · 当前 {}",
                            crate::data::clock(start),
                            crate::data::clock(now)
                        )),
                )
                .child(
                    ui::btn_ghost(self.rt.motion(), p, "ads-mark-end", "⏹ 到此为止")
                        .id("ads-mark-end")
                        .tooltip(ui::tip("以当前播放位置作为广告终点，保存这一段"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ad_mark_finish(cx);
                        })),
                )
                .child(
                    ui::btn_ghost(self.rt.motion(), p, "ads-mark-cancel", "取消")
                        .id("ads-mark-cancel")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ad_mark_cancel(cx);
                        })),
                )
        } else {
            div().flex().items_center().mt(px(10.)).child(
                ui::btn_ghost(
                    self.rt.motion(),
                    p,
                    "ads-mark-begin",
                    "⏺ 从当前时间标记广告",
                )
                .id("ads-mark-begin")
                .tooltip(ui::tip(
                    "记下当前时间作为广告起点，播到结束处再点「⏹ 到此为止」",
                ))
                .on_click(cx.listener(|this, _, _, cx| {
                    this.ad_mark_begin(cx);
                })),
            )
        };

        let note = div()
            .mt(px(8.))
            .text_size(px(11.))
            .line_height(px(17.))
            .text_color(p.dim)
            .child("文本启发式只认字幕里明说的赞助句式；「✦ AI 识别」可补出主持人软广、品牌口播。手动标记 / ✕ 忽略的区间按单集保存，自动跳过与进度条红段都会跟着变。");

        let mut panel = div().flex().flex_col().my(px(14.));
        // AES-01：海报墙「去容器」——广告面板不留底/描边/圆角/内距，直接落在暗房底上。
        if !poster {
            panel = panel
                .p(px(14.))
                .pl(px(16.))
                .pr(px(16.))
                .rounded(px(12.))
                .border_1()
                .border_color(p.line)
                .bg(p.card_overlay_bg());
            panel = super::island_glass(p, panel);
        }
        let mut panel = panel.child(head).child(body).child(mark_bar);
        if let Some(err) = ai_err {
            panel = panel.child(
                div()
                    .mt(px(7.))
                    .text_size(px(11.5))
                    .line_height(px(18.))
                    .text_color(p.accent)
                    .child(format!("AI 识别失败：{err}")),
            );
        }
        Some(panel.child(note))
    }
}
