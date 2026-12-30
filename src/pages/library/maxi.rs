//! 极简放大播客库：白底描边大面板 + 四列竖向节目卡 + 药丸描边按钮。

use super::super::*;
use crate::app::{AppState, Sheet};
use crate::form::Field;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, MouseButton, div, px};

impl AppState {
    pub(in crate::pages) fn library_maxi(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: &[&crate::data::Show],
        subs: usize,
        query: &str,
    ) -> Div {
        let ink = crate::theme::tokens::fixed_rgb_0b0b0c();
        let dim = crate::theme::tokens::fixed_rgb_5f5f66();
        let line = crate::theme::tokens::fixed_rgb_deddd6();
        let line2 = crate::theme::tokens::fixed_rgb_eceae2();

        let head = div()
            .w_full()
            .pt(px(18.))
            .pb(px(12.))
            .flex()
            .items_end()
            .justify_between()
            .gap(px(20.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(ui::tracked("YOUR COLLECTION")),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family("Segoe UI")
                            .text_size(crate::ui::fs(28.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(ink)
                            .child("播客库"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(crate::ui::fs(13.))
                            .text_color(dim)
                            .child(format!("{subs} 个订阅")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        div()
                            .id("maxi-lib-builtin")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded_full()
                            .border_1()
                            .border_color(ink)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .cursor_pointer()
                            .child("⇩ 选择导入内置源")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(Sheet::Builtin);
                                cx.notify();
                            })),
                    )
                    .child(
                        div()
                            .id("maxi-lib-opml-in")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded_full()
                            .border_1()
                            .border_color(ink)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .cursor_pointer()
                            .child("⇧ OPML 导入")
                            .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                    )
                    .child(
                        div()
                            .id("maxi-lib-opml-out")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded_full()
                            .border_1()
                            .border_color(ink)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .cursor_pointer()
                            .child("⇧ OPML 导出")
                            .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                    )
                    .child(
                        div()
                            .id("maxi-lib-add")
                            .h(px(36.))
                            .px(px(18.))
                            .rounded_full()
                            .bg(ink)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(crate::theme::tokens::fixed_rgb_ffffff())
                            .cursor_pointer()
                            .child("+ 添加播客")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(Sheet::AddRss);
                                cx.notify();
                            })),
                    ),
            );

        let focused = self.ui.field_focus() == Some(Field::LibraryQ);
        let field = self.input_row_bare_grow(p, Field::LibraryQ, 32., cx);
        let searchbar = div()
            .id("maxi-lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(44.))
            .px(px(14.))
            .border_1()
            .border_color(if focused { p.accent } else { line })
            .rounded(px(8.))
            .bg(crate::theme::tokens::fixed_rgb_ffffff())
            .cursor_text()
            .child(icons::icon("search", 14., dim))
            .child(field)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, window, cx| {
                    *this.ui.field_focus_mut() = Some(Field::LibraryQ);
                    let handle = this.ui.field_handle().clone();
                    window.focus(&handle, cx);
                    cx.stop_propagation();
                    cx.notify();
                }),
            );

        let inner_w = (self.ui.content_w() - 298.).max(600.);
        let card_w = ((inner_w - 3. * 18. - 10.) / 4.).floor().max(140.);
        let episodes = self.library.episodes().clone();
        let mut grid = div().mt(px(22.)).flex().flex_wrap().gap(px(18.));
        for show in shows.iter() {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let meta = show
                .categories
                .iter()
                .take(2)
                .map(|c| crate::pages::home::poster::cn_cat(c))
                .collect::<Vec<_>>()
                .join(" · ");
            let meta = if meta.is_empty() {
                "英语".to_string()
            } else {
                format!("{meta} · 英语")
            };
            let desc = wrap_desc(&strip_tags(show.desc.trim()), 26, 3);
            let latest = episodes
                .iter()
                .find(|e| e.show == show.name)
                .map(|e| {
                    let d = if e.date.is_empty() {
                        String::new()
                    } else {
                        format!(" · {}", e.date.replace('-', "/"))
                    };
                    format!("最新：{}{}", e.title, d)
                })
                .unwrap_or_else(|| "最新：暂无单集".to_string());
            let slug_open = slug.clone();
            let slug_btn = slug.clone();
            let cover = div()
                .flex_none()
                .w(px(card_w - 28.))
                .h(px(card_w - 28.))
                .overflow_hidden()
                .rounded(px(2.))
                .child(ui::cover_box(
                    self.rt.art(),
                    ui::initial_of(&name),
                    card_w - 28.,
                    card_w - 28.,
                    &show.slug,
                    2.,
                ));
            let card = div()
                .id(format!("maxi-show-{slug}"))
                .w(px(card_w))
                .flex()
                .flex_col()
                .p(px(13.))
                .border_1()
                .border_color(line2)
                .rounded(px(2.))
                .bg(crate::theme::tokens::fixed_rgb_ffffff())
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.open_show(&slug_open, cx);
                }))
                .child(cover)
                .child(
                    div()
                        .mt(px(10.))
                        .font_family("Segoe UI")
                        .text_size(crate::ui::fs(14.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(ink)
                        .line_clamp(2)
                        .child(name),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .text_size(crate::ui::fs(11.))
                        .text_color(dim)
                        .child(meta),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .h(px(54.))
                        .w(px(card_w - 24.))
                        .text_size(crate::ui::fs(12.))
                        .line_height(crate::ui::fs(18.))
                        .text_color(dim)
                        .child(desc),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .child(
                            div()
                                .px(px(7.))
                                .py(px(3.))
                                .rounded(px(2.))
                                .bg(crate::theme::tokens::fixed_rgb_f3f2ec())
                                .text_size(crate::ui::fs(10.5))
                                .text_color(dim)
                                .child("网页版仅音频"),
                        )
                        .child(
                            div()
                                .px(px(7.))
                                .py(px(3.))
                                .rounded(px(2.))
                                .bg(crate::theme::tokens::fixed_rgb_f3f2ec())
                                .text_size(crate::ui::fs(10.5))
                                .text_color(dim)
                                .child(format!("{} 集", show.episodes)),
                        ),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .text_size(crate::ui::fs(11.))
                        .text_color(dim)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(latest),
                )
                .child(
                    div().mt(px(12.)).flex().justify_end().child(
                        div()
                            .id(format!("maxi-manage-{slug}"))
                            .h(px(32.))
                            .px(px(16.))
                            .rounded_full()
                            .border_1()
                            .border_color(ink)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(11.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .child("管理中")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.open_show(&slug_btn, cx);
                                cx.stop_propagation();
                            })),
                    ),
                );
            grid = grid.child(card);
        }

        let body: Div = if shows.is_empty() {
            div()
                .py(px(80.))
                .flex()
                .flex_col()
                .items_center()
                .gap(px(6.))
                .child(
                    div()
                        .text_size(crate::ui::fs(14.))
                        .text_color(dim)
                        .child(if query.is_empty() {
                            "还没有订阅。"
                        } else {
                            "没有匹配的播客。"
                        }),
                )
        } else {
            grid
        };

        let panel = div()
            .w_full()
            .p(px(24.))
            .border_1()
            .border_color(line)
            .bg(crate::theme::tokens::fixed_rgb_ffffff())
            .flex()
            .flex_col()
            .child(searchbar)
            .child(body);

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1180.))
            .px(px(30.))
            .pb(px(130.))
            .child(head)
            .child(panel)
    }
}

/// 去掉 RSS 描述里的简单 HTML 标签（`<p>` / `<br>` 等），只留纯文本。
fn strip_tags(raw: &str) -> String {
    let mut out = String::new();
    let mut in_tag = false;
    for ch in raw.chars() {
        match ch {
            '<' => in_tag = true,
            '>' => in_tag = false,
            _ if !in_tag => out.push(ch),
            _ => {}
        }
    }
    out.replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .trim()
        .to_string()
}

/// 按显示宽度把简介手动折成最多 `max_lines` 行（ASCII 宽 1、中文宽 2），
/// 最后一行放不下时补省略号；避免 GPUI `line_clamp` 在某些宽度下横向硬裁切。
fn wrap_desc(raw: &str, max_units: usize, max_lines: usize) -> String {
    let mut tokens: Vec<String> = Vec::new();
    let mut buf = String::new();
    for ch in raw.chars() {
        if ch.is_whitespace() {
            if !buf.is_empty() {
                tokens.push(std::mem::take(&mut buf));
            }
        } else if !ch.is_ascii() {
            if !buf.is_empty() {
                tokens.push(std::mem::take(&mut buf));
            }
            tokens.push(ch.to_string());
        } else {
            buf.push(ch);
        }
    }
    if !buf.is_empty() {
        tokens.push(buf);
    }
    if tokens.is_empty() {
        return "暂无简介".to_string();
    }
    let units = |s: &str| {
        s.chars()
            .map(|c| if c.is_ascii() { 1 } else { 2 })
            .sum::<usize>()
    };
    let mut lines: Vec<String> = Vec::new();
    let mut cur = String::new();
    let mut cu = 0usize;
    let mut i = 0usize;
    while i < tokens.len() {
        let w = &tokens[i];
        let wu = units(w);
        let sep = if cur.is_empty() { 0 } else { 1 };
        if cu + sep + wu <= max_units {
            if sep > 0 {
                cur.push(' ');
            }
            cur.push_str(w);
            cu += sep + wu;
            i += 1;
        } else if cur.is_empty() {
            // 单个词超宽：按宽度硬裁
            let mut cut = String::new();
            let mut u = 0usize;
            for ch in w.chars() {
                let cu1 = if ch.is_ascii() { 1 } else { 2 };
                if u + cu1 > max_units.saturating_sub(1) {
                    break;
                }
                u += cu1;
                cut.push(ch);
            }
            if lines.len() + 1 >= max_lines {
                lines.push(format!("{cut}…"));
                return lines.join("\n");
            }
            lines.push(cut);
            cu = 0;
            i += 1;
        } else if lines.len() + 1 >= max_lines {
            lines.push(format!("{cur}…"));
            return lines.join("\n");
        } else {
            lines.push(std::mem::take(&mut cur));
            cu = 0;
        }
    }
    if !cur.is_empty() {
        lines.push(cur);
    }
    while lines.len() > max_lines {
        lines.pop();
    }
    lines.join("\n")
}
