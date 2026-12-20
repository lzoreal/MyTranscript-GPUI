//! 技术单色播客库：lime 等宽眉标 + 暗色方角面板 + 四列竖向节目卡 + 方角描边按钮。

use super::super::*;
use crate::app::{AppState, Sheet};
use crate::form::Field;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, MouseButton, div, px};

impl AppState {
    pub(in crate::pages) fn library_mono(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: &[&crate::data::Show],
        subs: usize,
        query: &str,
    ) -> Div {
        let ink = p.ink;
        let dim = p.muted;
        let line = p.line;
        let line2 = p.line;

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
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(ui::tracked("YOUR COLLECTION")),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family("Consolas")
                            .text_size(px(28.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(ink)
                            .child("播客库"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(13.))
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
                            .id("mono-lib-builtin")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded(px(2.))
                            .border_1()
                            .border_color(line)
                            .flex()
                            .items_center()
                            .text_size(px(12.))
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
                            .id("mono-lib-opml-in")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded(px(2.))
                            .border_1()
                            .border_color(line)
                            .flex()
                            .items_center()
                            .text_size(px(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .cursor_pointer()
                            .child("⇧ OPML 导入")
                            .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                    )
                    .child(
                        div()
                            .id("mono-lib-opml-out")
                            .h(px(36.))
                            .px(px(16.))
                            .rounded(px(2.))
                            .border_1()
                            .border_color(line)
                            .flex()
                            .items_center()
                            .text_size(px(12.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(ink)
                            .cursor_pointer()
                            .child("⇧ OPML 导出")
                            .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                    )
                    .child(
                        div()
                            .id("mono-lib-add")
                            .h(px(36.))
                            .px(px(18.))
                            .rounded(px(2.))
                            .bg(p.accent)
                            .flex()
                            .items_center()
                            .font_family("Consolas")
                            .text_size(px(11.5))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.on_accent)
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
            .id("mono-lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(44.))
            .px(px(14.))
            .border_1()
            .border_color(if focused { p.accent } else { line })
            .rounded(px(0.))
            .bg(p.nav)
            .cursor_text()
            .child(icons::icon("search", 14., p.muted))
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
        let card_w = ((inner_w - 3. * 14. - 12.) / 4.).floor().max(140.);
        let episodes = self.library.episodes().clone();
        let mut grid = div().mt(px(22.)).flex().flex_wrap().gap(px(14.));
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
            let desc = if show.desc.trim().is_empty() {
                "暂无简介".to_string()
            } else {
                let plain = strip_tags(show.desc.trim());
                if plain.chars().count() > 66 {
                    format!("{}…", plain.chars().take(66).collect::<String>())
                } else {
                    plain
                }
            };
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
                .w(px(card_w - 24.))
                .h(px(card_w - 24.))
                .overflow_hidden()
                .rounded(px(2.))
                .child(ui::cover_box(
                    self.rt.art(),
                    ui::initial_of(&name),
                    card_w - 24.,
                    card_w - 24.,
                    &show.slug,
                    2.,
                ));
            let card = div()
                .id(format!("mono-show-{slug}"))
                .w(px(card_w))
                .flex()
                .flex_col()
                .p(px(11.))
                .border_1()
                .border_color(line2)
                .rounded(px(0.))
                .bg(p.nav)
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.open_show(&slug_open, cx);
                }))
                .child(cover)
                .child(
                    div()
                        .mt(px(10.))
                        .font_family("Consolas")
                        .text_size(px(14.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(ink)
                        .line_clamp(2)
                        .child(name),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .text_size(px(11.))
                        .text_color(dim)
                        .child(meta),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .h(px(52.))
                        .w(px(card_w - 24.))
                        .text_size(px(12.))
                        .line_height(px(18.))
                        .text_color(dim)
                        .line_clamp(3)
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
                                .bg(p.panel2)
                                .text_size(px(10.5))
                                .text_color(dim)
                                .child("网页版仅音频"),
                        )
                        .child(
                            div()
                                .px(px(7.))
                                .py(px(3.))
                                .rounded(px(2.))
                                .bg(p.panel2)
                                .text_size(px(10.5))
                                .text_color(dim)
                                .child(format!("{} 集", show.episodes)),
                        ),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .text_size(px(11.))
                        .text_color(dim)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(latest),
                )
                .child(
                    div().mt(px(12.)).flex().justify_end().child(
                        div()
                            .id(format!("mono-manage-{slug}"))
                            .h(px(32.))
                            .px(px(16.))
                            .rounded(px(2.))
                            .border_1()
                            .border_color(line)
                            .flex()
                            .items_center()
                            .text_size(px(11.5))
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
                        .text_size(px(14.))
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
            .p(px(14.))
            .border_1()
            .border_color(line)
            .bg(p.nav)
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
