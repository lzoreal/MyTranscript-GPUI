//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::form::Field;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, MouseButton, div, px};

impl AppState {
    pub(in crate::pages) fn library_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 目录用 Arc 持有，clone 是 O(1)；自建订阅数量很少，单独建一个小 Vec 再借用合并。
        let catalog_shows = self.library.catalog().shows.clone();
        let custom: Vec<_> = self.library.custom().iter().map(|c| c.as_show()).collect();
        let custom_slugs: std::collections::HashSet<String> =
            self.library.custom().iter().map(|c| c.slug()).collect();

        // 真壳 renderLibrary：只渲染“已订阅”的节目；顺序对齐真壳已订阅列表（见 data::LIB_ORDER）
        let mut shows: Vec<_> = catalog_shows
            .iter()
            .chain(custom.iter())
            .filter(|s| self.library.subscribed().contains(&s.slug))
            .collect();
        shows.sort_by_key(|s| {
            crate::data::LIB_ORDER
                .iter()
                .position(|k| *k == s.slug)
                .unwrap_or(usize::MAX)
        });
        let subs = shows.len();

        // 真壳 `#libraryFilter`：在节目名 + 简介里做小写包含匹配，就地过滤
        let query_raw = self.ui.library_q().trim().to_lowercase();
        if !query_raw.is_empty() {
            shows.retain(|s| {
                format!("{} {}", s.name, s.desc)
                    .to_lowercase()
                    .contains(&query_raw)
            });
        }
        let sub_label = if query_raw.is_empty() {
            format!("{} 个订阅", subs)
        } else {
            format!("{} 个订阅 · 匹配 {}", subs, shows.len())
        };

        // 输入框要 &mut self 建，放在不可变借用闭包之前
        let focused = self.ui.field_focus() == Some(Field::LibraryQ);
        let field = self.input_row_bare_grow(p, Field::LibraryQ, 43., cx);

        let btn = |p: &Palette, label: String, primary: bool| {
            let key = format!("lib-btn-{label}");
            self.rt.motion().hover_fade(
                key,
                if primary { p.accent } else { p.line },
                p.accent_ink,
                if primary { p.on_accent } else { p.muted },
                if primary { p.on_accent } else { p.muted },
            )(
                div()
                    .h(px(36.))
                    .px(px(14.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .border_1()
                    .border_color(if primary { p.accent } else { p.line })
                    .bg(if primary { p.accent } else { p.panel })
                    .text_color(if primary { p.on_accent } else { p.muted })
                    .text_size(px(12.))
                    .cursor_pointer()
                    .child(label),
            )
        };

        let head =
            div()
                .flex()
                .items_end()
                .justify_between()
                .gap(px(16.))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .h(px(15.))
                                .flex()
                                .items_center()
                                .font_family(MONO)
                                .text_size(px(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.accent)
                                .child(ui::tracked("YOUR COLLECTION")),
                        )
                        .child(
                            div()
                                .mt(px(7.))
                                .line_height(px(29.))
                                .font_family(p.font())
                                .text_size(px(26.))
                                .text_color(p.ink)
                                .child("播客库"),
                        )
                        .child(
                            div()
                                .mt(px(6.))
                                .h(px(20.))
                                .text_size(px(12.5))
                                .text_color(p.muted)
                                .child(sub_label),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            btn(p, "⇩ 选择导入内置源".into(), false)
                                .id("lib-builtin")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                                    cx.notify();
                                })),
                        )
                        .child(
                            btn(p, "⇧ OPML 导入".into(), false)
                                .id("lib-opml-in")
                                .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                        )
                        .child(
                            btn(p, "⇩ OPML 导出".into(), false)
                                .id("lib-opml-out")
                                .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                        )
                        .child(btn(p, "＋ 添加播客".into(), true).id("lib-add").on_click(
                            cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = Some(Sheet::AddRss);
                                cx.notify();
                            }),
                        )),
                );

        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(45.))
            .pl(px(13.))
            .pr(px(6.))
            .rounded(px(11.))
            .border_1()
            .border_color(if focused { p.accent } else { p.line })
            .bg(p.panel)
            .cursor_text()
            .child(icons::icon("search", 14., p.dim))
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

        let mut grid = div().flex().flex_wrap().gap(px(12.)).w_full();
        if shows.is_empty() {
            let mut empty = div()
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(4.))
                .w_full()
                .min_h(px(180.))
                .py(px(24.))
                .text_align(gpui::TextAlign::Center)
                .text_size(px(12.5))
                .text_color(p.dim)
                .child(if query_raw.is_empty() {
                    "还没有订阅。"
                } else {
                    "没有匹配的播客。"
                });
            if query_raw.is_empty() {
                empty = empty.child(
                    div()
                        .mt(px(8.))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            btn(p, "选择导入内置源".into(), true)
                                .id("lib-empty-builtin")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                                    cx.notify();
                                })),
                        )
                        .child(
                            btn(p, "去发现页".into(), false)
                                .id("lib-empty-discover")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.go(Page::Discover, cx);
                                })),
                        ),
                );
            }
            grid = grid.child(empty);
        }
        for show in shows.iter() {
            let slug = show.slug.clone();
            let cats = show.categories.join(" · ");
            grid = grid.child(self.rt.motion().hover_fade(
                format!("lib-{slug}"),
                p.line2,
                p.line,
                p.ink,
                p.ink,
            )(
                div()
                    .id(format!("lib-{}", slug))
                    .flex()
                    .flex_col()
                    .gap(px(8.))
                    .p(px(11.))
                    .w(px(335.))
                    .border_1()
                    .border_color(p.line2)
                    .bg(p.panel)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_show(&slug, cx);
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        311.,
                        &show.slug,
                        0.,
                    ))
                    .child(
                        div()
                            .font_family(p.font())
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .text_size(px(12.5))
                            .text_color(p.ink)
                            .overflow_hidden()
                            .child(short(&show.name, 34)),
                    )
                    .when(!cats.is_empty(), |el| {
                        el.child(
                            div()
                                .font_family(MONO)
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .overflow_hidden()
                                .child(cats.to_uppercase()),
                        )
                    })
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.muted)
                            .h(px(39.))
                            .overflow_hidden()
                            .child(short(&show.desc, 78)),
                    )
                    .child(div().flex().items_center().gap(px(4.)).child(
                        div().flex().items_center().gap(px(4.)).children([
                            ui::chip(self.rt.motion(), p, "双语词级文字稿", false),
                            ui::chip(
                                self.rt.motion(),
                                p,
                                &format!(
                                                "文字稿 {}/{} 集 · {}%",
                                                show.transcripts,
                                                show.episodes,
                                                (show.transcripts as f32
                                                    / show.episodes.max(1) as f32
                                                    * 100.)
                                                    .round()
                                                    as u32
                                            ),
                                false,
                            ),
                        ]),
                    ))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(32.))
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child(format!("已订阅 · {} 集", show.episodes)),
                            )
                            .child(
                                btn(
                                    p,
                                    if custom_slugs.contains(&show.slug) {
                                        "打开".into()
                                    } else {
                                        "管理中".into()
                                    },
                                    false,
                                )
                                .id(format!("libbtn-{}", show.slug))
                                .on_click(cx.listener({
                                    let slug = show.slug.clone();
                                    move |this, _, _, cx| this.open_show(&slug, cx)
                                })),
                            ),
                    ),
            ));
        }

        div()
            .flex()
            .flex_col()
            .p(px(26.))
            .pb(px(46.))
            .bg(p.bg)
            .child(head)
            .child(
                div()
                    .mt(px(16.))
                    .p(px(18.))
                    .border_1()
                    .border_color(p.line2)
                    .bg(p.panel)
                    .flex()
                    .flex_col()
                    .gap(px(16.))
                    .child(searchbar)
                    .child(grid),
            )
    }
}
