//! Podcasting 2.0 扩展（真壳 `builtin-plugins/podcast20/main.js`）。
//!
//! 单集页 `episode.body.before`：有 `podcast:person` 就出「谁在这集里」，
//! 有 `podcast:alternateEnclosure` 就出「这一集的其他音源」，每条可「复制直链」。
//! 两样都没有时整块不渲染（真壳 `node.innerHTML = ''`）。

use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};

/// 真壳 `fmtBytes`：KB 取整、MB 一位、GB 两位；0 显示空串。
fn fmt_bytes(n: u64) -> String {
    if n == 0 {
        return String::new();
    }
    const KB: u64 = 1024;
    const MB: u64 = 1024 * 1024;
    const GB: u64 = 1024 * 1024 * 1024;
    if n < MB {
        format!("{} KB", n / KB)
    } else if n < GB {
        format!("{:.1} MB", n as f64 / MB as f64)
    } else {
        format!("{:.2} GB", n as f64 / GB as f64)
    }
}

impl AppState {
    pub fn p20_panel(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        if !self.plugin_on("podcast20") {
            return None;
        }
        let ep = self.current_episode()?.clone();
        if ep.persons.is_empty() && ep.alternates.is_empty() {
            return None;
        }

        let mut panel = div().flex().flex_col().gap(px(12.));

        if !ep.persons.is_empty() {
            let mut people = div().flex().items_center().gap(px(8.)).flex_wrap();
            for person in ep.persons.iter() {
                let tip = [person.role.as_str(), person.group.as_str()]
                    .iter()
                    .filter(|s| !s.is_empty())
                    .cloned()
                    .collect::<Vec<_>>()
                    .join(" · ");
                people = people.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .px(px(9.))
                        .h(px(24.))
                        .rounded(p.r(999.))
                        .border_1()
                        .border_color(p.line)
                        .when(!tip.is_empty(), |d| d.cursor_default())
                        .child(
                            div()
                                .text_size(crate::ui::fs(12.))
                                .text_color(p.ink)
                                .child(person.name.clone()),
                        )
                        .when(!person.role.is_empty(), |d| {
                            d.child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(person.role.clone()),
                            )
                        }),
                );
            }
            panel = panel.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.muted)
                            .child("谁在这集里"),
                    )
                    .child(people),
            );
        }

        if !ep.alternates.is_empty() {
            let alts = ep.alternates.clone();
            let mut block = div().flex().flex_col().gap(px(4.)).child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(12.))
                    .text_color(p.muted)
                    .child("这一集的其他音源"),
            );
            for (i, a) in alts.iter().enumerate() {
                let uri = a.uri.clone();
                let title = if a.title.is_empty() {
                    a.kind.clone()
                } else {
                    a.title.clone()
                };
                let title = if title.is_empty() {
                    "未命名音源".to_string()
                } else {
                    title
                };
                block = block.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(10.))
                        .py(px(6.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                        .child(
                            div()
                                .flex_none()
                                .px(px(6.))
                                .h(px(18.))
                                .flex()
                                .items_center()
                                .rounded(px(3.))
                                .border_1()
                                .border_color(if a.video { p.accent } else { p.line2 })
                                .text_size(crate::ui::fs(9.5))
                                .text_color(if a.video { p.accent } else { p.muted })
                                .child(if a.video { "视频" } else { "音频" }),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .overflow_hidden()
                                .whitespace_nowrap()
                                .text_ellipsis()
                                .text_size(crate::ui::fs(12.))
                                .text_color(p.ink)
                                .child(title),
                        )
                        .when(a.bytes > 0, |d| {
                            d.child(
                                div()
                                    .flex_none()
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(10.))
                                    .text_color(p.muted)
                                    .child(fmt_bytes(a.bytes)),
                            )
                        })
                        .child(
                            ui::btn_ghost(self.rt.motion(), p, format!("p20-copy-{i}"), "复制直链")
                                .id(("p20-copy", i))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.p20_copy(&uri, cx);
                                })),
                        ),
                );
            }
            panel = panel.child(block);
        }

        let card = super::island_glass(
            p,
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
                .bg(p.card_overlay_bg()),
        );
        Some(card.child(panel))
    }

    /// 「复制直链」：与片段库同一条剪贴板通道。
    pub fn p20_copy(&mut self, uri: &str, cx: &mut Context<Self>) {
        if uri.is_empty() {
            return;
        }
        self.bite_copy_path(uri, cx);
        // 真壳文案是「已复制直链」，这里覆盖掉通用那句
        if self.ui.toast().as_deref() == Some("片段路径已复制") {
            *self.ui.toast_mut() = Some("已复制直链".to_string());
        }
        crate::log_info!("podcast20", "复制直链 {uri}");
    }
}
