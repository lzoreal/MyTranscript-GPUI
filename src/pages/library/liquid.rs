//! 液态玻璃播客库：真壳 `.card` 玻璃面板 + 面板内搜索条 + 四列竖向 `.pod-card`。

use super::super::*;
use crate::app::{AppState, Sheet, short};
use crate::data::Show;
use crate::form::Field;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, MouseButton, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn library_liquid(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
        shows: Vec<Show>,
        sub_label: &str,
        query_empty: bool,
    ) -> Div {
        let light = p.pack == crate::theme::Pack::Glass2;
        let head = ui::page_head(
            p,
            "YOUR COLLECTION",
            "播客库",
            sub_label,
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(self.rt.motion(), p, "⇩ 选择导入内置源", false)
                        .when(light, |d| d.rounded(px(999.)))
                        .id("lib-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "⇧ OPML 导入", false)
                        .when(light, |d| d.rounded(px(999.)))
                        .id("lib-opml-in")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "⇩ OPML 导出", false)
                        .when(light, |d| d.rounded(px(999.)))
                        .id("lib-opml-out")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 添加播客", true)
                        .when(light, |d| d.rounded(px(999.)))
                        .id("lib-add")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
        );

        // 面板内全宽搜索条（保留原生输入与即时过滤）
        let focused = self.ui.field_focus() == Some(Field::LibraryQ);
        let field = self.input_row_bare_grow(p, Field::LibraryQ, 32., cx);
        let searchbar = div()
            .id("lib-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(42.))
            .px(px(14.))
            .mb(px(16.))
            .rounded(px(12.))
            .border_1()
            .border_color(if focused {
                p.accent
            } else if light {
                gpui::rgba(0xffffffd9)
            } else {
                rgba(0xffffff24)
            })
            .bg(if light {
                gpui::rgba(0xffffffb3)
            } else {
                rgba(0x060a1466)
            })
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

        let inner_w = (self.ui.content_w() - 36.).max(560.);
        let cols = if inner_w >= 920. {
            4.
        } else if inner_w >= 680. {
            3.
        } else {
            2.
        };
        // 预留 4px 亚像素余量：GPUI flex-wrap 在总宽恰好等于容器宽时会折行。
        let card_w = (((inner_w - (cols - 1.) * 16.) / cols).floor() - 1.).max(150.);
        let cover = (card_w - 24.).max(120.);
        let text_w = cover;

        let episodes = self.library.episodes().clone();
        let mut grid = div().flex().flex_wrap().gap(px(16.));
        if shows.is_empty() {
            grid = grid.child(
                div()
                    .w_full()
                    .py(px(40.))
                    .flex()
                    .flex_col()
                    .items_center()
                    .gap(px(8.))
                    .text_size(px(12.5))
                    .text_color(p.dim)
                    .child(if query_empty {
                        "还没有订阅。"
                    } else {
                        "没有匹配的播客。"
                    }),
            );
        }
        for show in shows.iter() {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let meta = {
                let mut parts: Vec<String> = show
                    .categories
                    .iter()
                    .take(2)
                    .map(|c| crate::pages::home::poster::cn_cat(c))
                    .collect();
                // 真壳卡片元信息末尾带语言（目录无语言字段，英语内容统一标「英语」）。
                parts.push("英语".into());
                parts.join(" · ")
            };
            let latest = episodes
                .iter()
                .find(|e| e.slug == show.slug)
                .map(|e| format!("最新：{} · {}", short(&e.title, 36), e.date))
                .unwrap_or_else(|| format!("{} 集", show.episodes));
            // 目录简介里带 RSS 的 HTML 标签（`<p>` 等）；真壳用 html 渲染，这里压成纯文本。
            let desc_plain: String = {
                let mut out = String::new();
                let mut in_tag = false;
                for ch in show.desc.chars() {
                    match ch {
                        '<' => in_tag = true,
                        '>' => in_tag = false,
                        _ if !in_tag => out.push(ch),
                        _ => {}
                    }
                }
                out.replace("&amp;", "&")
                    .replace("&#39;", "'")
                    .replace("&quot;", "\"")
                    .replace("&nbsp;", " ")
            };
            // 两行简介：按显示宽度（中文 2 单位/英文 1 单位）截到约 80 单位并补省略号，
            // 不依赖 GPUI line_clamp 的截断（0.3 只裁行不加省略号）。
            let desc_short: String = {
                let mut units = 0usize;
                let mut out = String::new();
                for ch in desc_plain.chars() {
                    let u = if ch.is_ascii() { 1 } else { 2 };
                    if units + u > 80 {
                        break;
                    }
                    units += u;
                    out.push(ch);
                }
                if units < desc_plain.chars().count() {
                    while out.ends_with(' ') {
                        out.pop();
                    }
                    out.push('…');
                }
                out
            };
            let tile = div()
                .id(format!("show-{slug}"))
                .flex()
                .flex_col()
                .w(px(card_w))
                .p(px(12.))
                .rounded(if light { px(22.) } else { px(18.) })
                .border_1()
                .border_color(if light {
                    gpui::rgba(0xffffffcc)
                } else {
                    rgba(0xffffff1c)
                })
                .bg(if light {
                    gpui::linear_gradient(
                        160.,
                        gpui::linear_color_stop(gpui::rgba(0xfffffff2), 0.),
                        gpui::linear_color_stop(gpui::rgba(0xffffff8c), 1.),
                    )
                } else {
                    gpui::Background::from(rgba(0xffffff0d))
                })
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.open_show(&slug, cx);
                }))
                .child(
                    div()
                        .rounded(px(14.))
                        .overflow_hidden()
                        .child(ui::cover_box(
                            self.rt.art(),
                            ui::initial_of(&name),
                            cover,
                            cover,
                            &show.slug,
                            0.,
                        )),
                )
                .child(
                    div()
                        .w(px(text_w))
                        .min_w(px(0.))
                        .mt(px(12.))
                        .overflow_hidden()
                        .text_size(px(15.5))
                        .line_height(px(21.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .line_clamp(2)
                        .child(name),
                )
                .child(
                    div()
                        .w(px(text_w))
                        .min_w(px(0.))
                        .mt(px(4.))
                        .overflow_hidden()
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child(meta),
                )
                .child(
                    div()
                        .w(px(text_w))
                        .min_w(px(0.))
                        .mt(px(8.))
                        .h(px(36.))
                        .overflow_hidden()
                        .text_size(px(11.5))
                        .line_height(px(17.))
                        .text_color(p.soft)
                        .line_clamp(2)
                        .child(desc_short),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .child(
                            div()
                                .h(px(22.))
                                .px(px(8.))
                                .flex()
                                .items_center()
                                .rounded_full()
                                .border_1()
                                .border_color(if light {
                                    gpui::rgba(0xffffffcc)
                                } else {
                                    rgba(0xffffff1f)
                                })
                                .bg(if light {
                                    gpui::rgba(0xffffff8c)
                                } else {
                                    rgba(0xffffff0a)
                                })
                                .text_size(px(10.5))
                                .text_color(p.soft)
                                .child("网页版仅音频"),
                        )
                        .child(
                            div()
                                .h(px(22.))
                                .px(px(8.))
                                .flex()
                                .items_center()
                                .rounded_full()
                                .border_1()
                                .border_color(if light {
                                    gpui::rgba(0xffffffcc)
                                } else {
                                    rgba(0xffffff1f)
                                })
                                .bg(if light {
                                    gpui::rgba(0xffffff8c)
                                } else {
                                    rgba(0xffffff0a)
                                })
                                .text_size(px(10.5))
                                .text_color(p.soft)
                                .child(format!("{} 集", show.episodes)),
                        ),
                )
                .child(
                    div()
                        .w(px(text_w))
                        .mt(px(12.))
                        .flex()
                        .items_end()
                        .justify_between()
                        .gap(px(8.))
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .overflow_hidden()
                                .text_size(px(11.))
                                .line_height(px(15.))
                                .text_color(p.muted)
                                .line_clamp(2)
                                .child(latest),
                        )
                        .child(
                            div()
                                .h(px(26.))
                                .px(px(10.))
                                .flex()
                                .items_center()
                                .rounded_full()
                                .border_1()
                                .border_color(if light {
                                    gpui::rgba(0xffffffcc)
                                } else {
                                    rgba(0xffffff24)
                                })
                                .bg(if light {
                                    gpui::rgba(0xffffff8c)
                                } else {
                                    rgba(0xffffff0a)
                                })
                                .text_size(px(11.))
                                .text_color(p.soft)
                                .child("管理中"),
                        ),
                );
            grid = grid.child(tile);
        }

        div().flex().flex_col().w_full().child(head).child(
            div()
                .mt(px(4.))
                .p(px(16.))
                .rounded(if light { px(22.) } else { px(20.) })
                .border_1()
                .border_color(if light {
                    gpui::rgba(0xffffffc7)
                } else {
                    rgba(0xffffff1c)
                })
                .bg(if light {
                    gpui::rgba(0xffffff59)
                } else {
                    rgba(0xffffff0d)
                })
                .flex()
                .flex_col()
                .child(searchbar)
                .child(grid),
        )
    }
}
