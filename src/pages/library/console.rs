//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::data::{Episode, duration_label};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn library_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let mut shows = self.library.catalog.shows.clone();
        for c in self.library.custom.iter() {
            shows.push(c.as_show());
        }
        // 播客库顺序对齐真壳已订阅列表（见 data::LIB_ORDER）
        shows.sort_by_key(|s| {
            crate::data::LIB_ORDER
                .iter()
                .position(|k| *k == s.slug)
                .unwrap_or(usize::MAX)
        });
        let subs = self
            .library
            .catalog
            .shows
            .iter()
            .filter(|s| self.library.subscribed.contains(&s.slug))
            .count()
            + self
                .library
                .custom
                .iter()
                .filter(|c| self.library.subscribed.contains(&c.slug()))
                .count();

        let btn = |p: &Palette, label: String, primary: bool| {
            let key = format!("lib-btn-{label}");
            crate::motion::hover_fade(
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
                                .child(format!("{} 个订阅", subs)),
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
                                    this.ui.sheet = Some(crate::app::Sheet::Builtin);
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
                                this.ui.sheet = Some(Sheet::AddRss);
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
            .border_1()
            .border_color(p.line)
            .bg(p.bg)
            .cursor_text()
            .child(icons::icon("search", 14., p.dim))
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .text_size(px(12.5))
                    .text_color(p.dim)
                    .child("在我的播客中搜索…"),
            )
            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx)));

        let mut grid = div().flex().flex_wrap().gap(px(12.));
        for show in shows.iter() {
            let slug = show.slug.clone();
            let on = self.library.subscribed.contains(&slug);
            let cats = show.categories.join(" · ");
            grid = grid.child(crate::motion::hover_fade(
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
                    .child(ui::cover(ui::initial_of(&show.name), 311., &show.slug, 0.))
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
                            ui::chip(p, "双语词级文字稿", false),
                            ui::chip(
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
                            .child(div().text_size(px(11.)).text_color(p.dim).child(if on {
                                format!("已订阅 · {} 集", show.episodes)
                            } else {
                                format!("{} 集", show.episodes)
                            }))
                            .child(
                                btn(
                                    p,
                                    if on {
                                        "管理中".into()
                                    } else {
                                        "打开".into()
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
