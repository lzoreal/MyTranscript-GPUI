//! 播控台版发现页：报头 + tab 条 + 一张卡（排行榜 / 在线搜索 / 本站目录）。
//! 拆法：`head` 报头与 tab 条、`rank` 排行榜、`search` 在线检索、`catalog` 本站目录。

use super::super::*;

impl AppState {
    pub(in crate::pages) fn discover_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let tab = (self.ui.disc_tab() as usize).min(3);
        let region = self.ui.disc_region().to_string();
        self.rt
            .feed()
            .ensure_top_in(&region, Self::disc_genre(self.ui.disc_cat()));

        let head = self.disc_head(p, cx);
        let tabs = self.disc_tabs(p, tab, cx);
        if tab == 3 {
            // 年度档案自带报头、年份条与舞台，不再套「年度榜单」卡头，避免双标题。
            return div()
                .flex()
                .flex_col()
                .px(px(26.))
                .pt(px(18.))
                .pb(px(46.))
                .child(head)
                .child(tabs)
                .child(div().mt(px(16.)).child(self.year_end_body(p, cx)));
        }
        let body = match tab {
            0 => self.disc_rank(p, cx),
            1 => self.disc_search(p, cx),
            _ => self.disc_catalog(p, cx),
        };

        let mut card = div().flex().flex_col().mt(px(16.));
        // AES-01：海报墙「去容器」——发现页正文卡不留底与描边，榜单直接落在暗房底上。
        if !p.pack.poster() {
            card = card.border_1().border_color(p.line).bg(p.panel);
        }
        let card = card
            .child(Self::disc_card_head(
                p,
                match tab {
                    0 => "排行榜",
                    1 => "在线搜索",
                    _ => "本站目录",
                },
                match tab {
                    0 => "APPLE PODCASTS · 总榜 / 分类榜",
                    1 => "APPLE PODCASTS · 目录检索",
                    _ => "LOCAL CATALOG · 增强源",
                },
            ))
            .child(body);

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(tabs)
            .child(card)
    }

    /// 卡片头：左侧标题，右侧机器读数。海报墙下改成小节标题（无内距、字重分层）。
    fn disc_card_head(p: &Palette, title: &str, tail: &str) -> Div {
        if p.pack.poster() {
            return div()
                .flex()
                .items_baseline()
                .justify_between()
                .gap(px(12.))
                .mb(px(13.))
                .child(
                    div()
                        .text_size(crate::ui::fs(15.))
                        .line_height(crate::ui::fs(19.5))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(tail.to_string()),
                );
        }
        div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(48.))
            .px(px(16.))
            .child(
                div()
                    .text_size(crate::ui::fs(11.5))
                    .text_color(p.ink)
                    .child(title.to_string()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(10.))
                    .text_color(p.dim)
                    .child(ui::tracked(tail)),
            )
    }
}

mod catalog;
mod head;
mod rank;
mod search;
