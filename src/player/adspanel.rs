//! 单集页顶部的「广告区间」面板（真壳 `adscan` 插件 slot `episode.body.before`）。
//!
//! 骨架照 `adscan/style.css`：panel（1px line / radius 12 / pad 14·16 / margin 14·0 /
//! bg panel）+ head（标题 + muted 副标 + 自动跳过） + 行（时间 / 原文 / 两个 ghost 按钮）
//! + note（11px，一行说明「宁可漏，不误杀」）。

use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};

impl AppState {
    /// 没有文字稿时返回 `None`（整块不渲染，同真壳把 `innerHTML` 清空）。
    pub fn ad_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        if !self.ad_ready() {
            return None;
        }
        let ranges = self.ad_ranges();
        let auto = self.prefs.skip_ads;

        let sub = if ranges.is_empty() {
            "没找到明显的赞助句式".to_string()
        } else {
            format!("疑似 {} 段 · 文本启发式", ranges.len())
        };

        // 「自动跳过」复选框：13px 方框 + 勾，点整行切换
        let box_bg = if auto { p.accent } else { p.panel };
        let box_border = if auto { p.accent } else { p.line };
        let check = if auto {
            div()
                .text_size(px(9.))
                .line_height(px(11.))
                .text_color(p.on_accent)
                .child("✓")
        } else {
            div()
        };
        let auto_row = div()
            .id("ads-auto")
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
                    .w(px(13.))
                    .h(px(13.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(px(3.))
                    .border_1()
                    .border_color(box_border)
                    .bg(box_bg)
                    .child(check),
            )
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("自动跳过"),
            );

        let head = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .mb(px(8.))
            .child(
                div()
                    .text_size(px(13.))
                    .text_color(p.ink)
                    .child(ui::display(p, "广告区间", 13.)),
            )
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(sub),
            )
            .child(auto_row);

        let body = if ranges.is_empty() {
            div()
                .text_size(px(12.))
                .line_height(px(19.))
                .text_color(p.muted)
                .child("这个 feed 的文字稿里没有出现「sponsored by / 本节目由…赞助」这类句子。宁可漏，不误杀。")
        } else {
            let mut list = div().flex().flex_col();
            for (i, r) in ranges.iter().enumerate() {
                let span = format!(
                    "{} → {}",
                    crate::data::clock(r.start),
                    crate::data::clock(r.end)
                );
                let skip_key = format!("ads-skip-{i}");
                let skip = div()
                    .id(("ads-skip", i))
                    .relative()
                    .flex_none()
                    .flex()
                    .items_center()
                    .h(px(24.))
                    .px(px(9.))
                    .rounded(px(6.))
                    .border_1()
                    .border_color(crate::motion::hover_color(&skip_key, p.line, p.line2))
                    .text_size(px(11.5))
                    .text_color(p.ink)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ad_skip_range(i, cx);
                    }))
                    .child(crate::motion::hover_wash(
                        &skip_key,
                        gpui::Hsla::from(p.soft),
                        px(6.),
                    ))
                    .child("跳过这段");
                let jump_key = format!("ads-jump-{i}");
                let jump = div()
                    .id(("ads-jump", i))
                    .relative()
                    .flex_none()
                    .flex()
                    .items_center()
                    .h(px(24.))
                    .px(px(9.))
                    .rounded(px(6.))
                    .border_1()
                    .border_color(crate::motion::hover_color(&jump_key, p.line, p.line2))
                    .text_size(px(11.5))
                    .text_color(p.ink)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ad_jump_range(i, cx);
                    }))
                    .child(crate::motion::hover_wash(
                        &jump_key,
                        gpui::Hsla::from(p.soft),
                        px(6.),
                    ))
                    .child("听开头");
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
                                .child(r.why.clone()),
                        )
                        .child(skip)
                        .child(jump),
                );
            }
            list
        };

        let note = div()
            .mt(px(8.))
            .text_size(px(11.))
            .line_height(px(17.))
            .text_color(p.dim)
            .child("只认字幕里明说的赞助句式；音乐、口播软广、方言广告都抓不到。自动跳过只在播放这一集时生效。");

        Some(
            div()
                .flex()
                .flex_col()
                .my(px(14.))
                .p(px(14.))
                .pl(px(16.))
                .pr(px(16.))
                .rounded(px(12.))
                .border_1()
                .border_color(p.line)
                .bg(p.panel)
                .child(head)
                .child(body)
                .child(note),
        )
    }
}
