//! 发现页 · 年度榜单（原文榜单档案）。
//!
//! 数据来自 `data/year-end-lists.json`（GitHub Pages 主源 + 内置兜底）。
//! 只按原文形态展示：保留原榜标题、分区、名次 / 不排名 / 字母序与覆盖口径；
//! 不把多份榜单压成聚合总榜，也不改写原榜写法。能解析到 feed 的行复用
//! `subscribe_feed`，其余保留只读并标「暂无订阅源」。

use super::super::*;
use crate::app::{AppState, Sheet};
use crate::state::ui::{PodcastPreview, PodcastPreviewStatus};
use crate::theme::{Kind, Pack, Palette};
use crate::ui;
use gpui::{Div, FontWeight, div, px};
use mt_core::year_end::{
    Archive, ArchiveFilter, ArchiveShow, YearList, filter_lists, is_subscribable, rank_label,
};

impl AppState {
    /// 自定义主题（液态玻璃 / glass2 / 极简放大 / 单色终端）没有发现页标签条，
    /// 年度榜单作为独立卡片接在「本站目录」之后。
    pub(in crate::pages) fn year_end_card(
        &self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let archive = crate::data::year_end();
        let summary = archive_summary(archive);
        let head = year_end_card_head(p, "年度榜单", &summary);
        let body = self.year_end_body(p, cx);
        let d = div().flex().flex_col().child(head).child(body);
        if p.pack == Pack::MonoTech {
            d.mb(px(16.))
                .border_1()
                .border_color(p.line)
                .rounded(px(0.))
                .bg(p.nav)
        } else if p.pack == Pack::MinimalMaxi {
            d.mb(px(16.))
                .border_1()
                .border_color(p.line)
                .rounded(px(2.))
                .bg(p.panel)
        } else if p.pack == Pack::Glass2 {
            d.mb(px(12.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                .rounded(px(22.))
                .bg(crate::theme::tokens::fixed_rgba_ffffff73())
        } else {
            // LiquidGlass
            d.mb(px(12.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff1f())
                .rounded(px(20.))
                .bg(crate::theme::tokens::fixed_rgba_ffffff0d())
        }
    }

    /// 年度榜单卡内容（筛选条 + 原榜卡片）。供各主题的发现页共用。
    pub(in crate::pages) fn year_end_body(
        &self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.pack == Pack::Surveillance {
            return self.year_end_surveillance(p, cx);
        }
        let archive = crate::data::year_end();
        let poster = p.pack.poster();
        let console = p.kind == Kind::Console;
        let mono = p.pack == Pack::MonoTech;
        let maxi = p.pack == Pack::MinimalMaxi;

        let year_sel = self.ui.disc_ye_year();
        let outlet_sel = self.ui.disc_ye_outlet().to_string();
        let lang_sel = self.ui.disc_ye_lang().to_string();
        let filter = ArchiveFilter {
            year: (year_sel != 0).then_some(year_sel),
            outlet: (!outlet_sel.is_empty()).then_some(outlet_sel.as_str()),
            language: (!lang_sel.is_empty()).then_some(lang_sel.as_str()),
        };
        let lists = filter_lists(archive, &filter);
        let show_map = archive.show_map();

        // 当前筛选结果里的封面统一排队（固定 6 个 worker、首屏优先），
        // 避免每行各自起线程把首屏几十张图同时打满。
        let mut covers = Vec::new();
        for list in &lists {
            for section in &list.sections {
                for entry in &section.entries {
                    if let Some(show) = show_map.get(entry.show_id.as_str())
                        && let Some(art) = show.artwork.as_deref()
                        && art.starts_with("http")
                    {
                        covers.push((
                            format!("ye-{}", show.id),
                            art.to_string(),
                            entry.name.clone(),
                        ));
                    }
                }
            }
        }
        self.rt.art().fetch_missing(covers);

        let is_custom = p.pack != Pack::None;
        let px_h = px(if poster {
            0.
        } else if maxi || mono {
            24.
        } else if is_custom {
            18.
        } else {
            16.
        });
        let section_line = row_line(p, poster, console);
        let meta_color = if poster {
            crate::theme::tokens::fixed_rgba_f7f4ee80()
        } else {
            p.muted
        };

        let mut root = div()
            .flex()
            .flex_col()
            .when(poster, |d| d.pb(px(22.)))
            .when(!poster, |d| d.px(px_h).pb(px(18.)));

        // —— 筛选条：年份 / 语言 / 来源 ——
        let mut filters = div()
            .flex()
            .flex_col()
            .gap(px(8.))
            .pt(px(14.));
        let year_chips = chip_row(
            self,
            p,
            poster,
            console,
            mono,
            "ye-year",
            std::iter::once(("全部".to_string(), ChipVal::Year(0)))
                .chain(archive.years().into_iter().map(|y| (y.to_string(), ChipVal::Year(y)))),
            Some(ChipVal::Year(year_sel)),
            cx,
        );
        let lang_chips = chip_row(
            self,
            p,
            poster,
            console,
            mono,
            "ye-lang",
            [("全部", ""), ("中文", "zh"), ("英文", "en")]
                .into_iter()
                .map(|(l, v)| (l.to_string(), ChipVal::Text(v.to_string()))),
            Some(ChipVal::Text(lang_sel.clone())),
            cx,
        );
        filters = filters.child(
            div()
                .flex()
                .items_center()
                .flex_wrap()
                .gap(px(18.))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(filter_row_label(p, poster, mono, "年份"))
                        .child(year_chips),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(filter_row_label(p, poster, mono, "语言"))
                        .child(lang_chips),
                ),
        );

        // 来源只列出当前年份 + 语言下实际存在的媒体，避免选到空组合。
        let base_filter = ArchiveFilter {
            year: filter.year,
            outlet: None,
            language: filter.language,
        };
        let mut outlets: Vec<String> = Vec::new();
        for l in archive.lists.iter().filter(|l| base_filter.matches(l)) {
            if !outlets.contains(&l.outlet) {
                outlets.push(l.outlet.clone());
            }
        }
        let outlet_chips = chip_row(
            self,
            p,
            poster,
            console,
            mono,
            "ye-outlet",
            std::iter::once(("全部".to_string(), ChipVal::Text(String::new())))
                .chain(outlets.into_iter().map(|o| (o.clone(), ChipVal::Text(o)))),
            Some(ChipVal::Text(outlet_sel.clone())),
            cx,
        );
        filters = filters.child(
            div()
                .flex()
                .items_start()
                .gap(px(8.))
                .child(
                    div()
                        .h(px(27.))
                        .flex()
                        .items_center()
                        .child(filter_row_label(p, poster, mono, "来源")),
                )
                .child(outlet_chips),
        );

        let active = year_sel != 0 || !lang_sel.is_empty() || !outlet_sel.is_empty();
        let mut status = format!(
            "{} 条提及 · {} 档节目",
            archive.entry_count(),
            archive.shows.len()
        );
        let unresolved = archive.unresolved_shows();
        if unresolved > 0 {
            status.push_str(&format!(" · {} 档暂无订阅源", unresolved));
        }
        let mut summary = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .pt(px(12.))
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(meta_color)
                    .child(format!("{} · 当前 {} 份", status, lists.len())),
            );
        if active {
            summary = summary.child(
                div()
                    .id("ye-reset")
                    .flex()
                    .items_center()
                    .h(px(26.))
                    .px(px(10.))
                    .rounded(px(if mono || p.pack == Pack::Surveillance { 0. } else { 999. }))
                    .border_1()
                    .border_color(if poster {
                        crate::theme::tokens::fixed_rgba_ffffff1a()
                    } else {
                        p.line
                    })
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child("重置筛选")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.disc_ye_year_mut() = 0;
                        this.ui.disc_ye_outlet_mut().clear();
                        this.ui.disc_ye_lang_mut().clear();
                        cx.notify();
                    })),
            );
        }
        filters = filters.child(summary);
        root = root.child(filters);

        if lists.is_empty() {
            return root.child(
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .gap(px(10.))
                    .py(px(46.))
                    .child(
                        div()
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("没有符合筛选条件的榜单。"),
                    ),
            );
        }

        // —— 原榜卡片：一份榜单一块，不聚合、不重排 ——
        for (li, list) in lists.iter().enumerate() {
            let mut block = div()
                .flex()
                .flex_col()
                .pt(px(16.))
                .pb(px(18.))
                .when(li > 0, |d| d.border_t_1().border_color(section_line));

            // 原榜报头：媒体 / 年份 → 原标题 → 语言 / 类型 / 覆盖口径。
            let mut meta_parts = vec![list.language_label().to_string(), list.kind_label().to_string()];
            meta_parts.push(list.coverage_text());
            if list.completeness == "partial" {
                meta_parts.push("部分收录".to_string());
            }
            let mut head = div()
                .flex()
                .flex_col()
                .gap(px(4.));
            let head_top = div()
                .flex()
                .items_baseline()
                .justify_between()
                .gap(px(14.))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w(px(0.))
                        .gap(px(4.))
                        .child(
                            div()
                                .when(mono, |d| d.font_family("Consolas"))
                                .text_size(px(10.5))
                                .font_weight(if mono { FontWeight::NORMAL } else { FontWeight::SEMIBOLD })
                                .text_color(if poster { p.accent } else { p.accent_ink })
                                .child(format!("{} · {}", list.outlet, list.year)),
                        )
                        .child(
                            div()
                                .when(mono, |d| d.font_family("Consolas"))
                                .text_size(px(if maxi { 19. } else if poster { 16. } else { 15. }))
                                .line_height(px(if maxi { 25. } else if poster { 21. } else { 20. }))
                                .font_weight(if poster {
                                    FontWeight::EXTRA_BOLD
                                } else {
                                    FontWeight::SEMIBOLD
                                })
                                .text_color(p.ink)
                                .child(list.title.clone()),
                        ),
                )
                .child(
                    div()
                        .flex_none()
                        .text_size(px(11.))
                        .text_color(meta_color)
                        .child(meta_parts.join(" · ")),
                );
            head = head.child(head_top);
            if !list.note.trim().is_empty() {
                head = head.child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.dim)
                        .child(list.note.clone()),
                );
            }
            block = block.child(head);

            for (si, section) in list.sections.iter().enumerate() {
                let mut sec = div().flex().flex_col();
                if let Some(title) = section.display_title() {
                    sec = sec.child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .gap(px(10.))
                            .mt(px(if si == 0 { 12. } else { 16. }))
                            .mb(px(4.))
                            .child(
                                div()
                                    .when(mono, |d| d.font_family("Consolas"))
                                    .text_size(px(12.))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(if poster { p.ink } else { p.soft })
                                    .child(title.to_string()),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(meta_color)
                                    .child(format!("{} 条", section.entries.len())),
                            ),
                    );
                } else {
                    sec = sec.child(div().h(px(8.)));
                }

                for (ei, entry) in section.entries.iter().enumerate() {
                    let show = show_map.get(entry.show_id.as_str()).copied();
                    let row = self.year_end_row(
                        p,
                        archive,
                        list,
                        section,
                        entry,
                        show,
                        li,
                        si,
                        ei,
                        poster,
                        console,
                        mono,
                        &section_line,
                        &meta_color,
                        cx,
                    );
                    sec = sec.child(row);
                }
                block = block.child(sec);
            }
            root = root.child(block);
        }
        root
    }

/// 监控美学 · 年度榜单：暗红档案头 + 仪表筛选条 + 双列排名卡。
    fn year_end_surveillance(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        use crate::theme::tokens::{
            fixed_rgba_28100eff, fixed_rgba_3e1613ff, fixed_rgba_5c2a24ff, white_04, white_17,
        };
        let archive = crate::data::year_end();
        let year_sel = self.ui.disc_ye_year();
        let outlet_sel = self.ui.disc_ye_outlet().to_string();
        let lang_sel = self.ui.disc_ye_lang().to_string();
        let filter = ArchiveFilter {
            year: (year_sel != 0).then_some(year_sel),
            outlet: (!outlet_sel.is_empty()).then_some(outlet_sel.as_str()),
            language: (!lang_sel.is_empty()).then_some(lang_sel.as_str()),
        };
        let lists = filter_lists(archive, &filter);
        let show_map = archive.show_map();

        // 当前筛选结果里的封面统一排队（固定 6 个 worker、首屏优先）。
        let mut covers = Vec::new();
        for list in &lists {
            for section in &list.sections {
                for entry in &section.entries {
                    if let Some(show) = show_map.get(entry.show_id.as_str())
                        && let Some(art) = show.artwork.as_deref()
                        && art.starts_with("http")
                    {
                        covers.push((
                            format!("ye-{}", show.id),
                            art.to_string(),
                            entry.name.clone(),
                        ));
                    }
                }
            }
        }
        self.rt.art().fetch_missing(covers);

        let active = year_sel != 0 || !lang_sel.is_empty() || !outlet_sel.is_empty();

        // —— 档案头：标题 + 总览计数 ——
        let stat = |value: String, label: &str, accent: bool| {
            div()
                .flex()
                .flex_col()
                .items_end()
                .gap(px(1.))
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(26.))
                        .line_height(px(28.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(if accent { p.accent } else { p.bright })
                        .child(value),
                )
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(9.5))
                        .text_color(p.soft)
                        .child(label.to_string()),
                )
        };
        let unresolved = archive.unresolved_shows();
        let mast = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(24.))
            .w_full()
            .px(px(24.))
            .py(px(19.))
            .bg(gpui::linear_gradient(
                115.,
                gpui::linear_color_stop(fixed_rgba_3e1613ff(), 0.),
                gpui::linear_color_stop(fixed_rgba_28100eff(), 1.),
            ))
            .border_b_1()
            .border_color(fixed_rgba_5c2a24ff())
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(5.))
                    .min_w(px(0.))
                    .flex_1()
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(9.))
                            .child(div().size(px(7.)).bg(p.accent))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(27.))
                                    .line_height(px(30.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.bright)
                                    .child("年度榜单"),
                            ),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.soft)
                            .child(format!(
                                "历年媒体年度十佳 · 覆盖 {} 个年份",
                                archive.years().len()
                            )),
                    )
                    .when(unresolved > 0, |d| {
                        d.child(
                            div()
                                .text_size(px(10.))
                                .text_color(p.soft)
                                .child(format!("{} 档暂无订阅源", unresolved)),
                        )
                    }),
            )
            .child(
                div()
                    .flex()
                    .flex_none()
                    .items_center()
                    .gap(px(20.))
                    .child(stat(archive.lists.len().to_string(), "原榜", false))
                    .child(div().w(px(1.)).h(px(32.)).bg(white_17()))
                    .child(stat(archive.shows.len().to_string(), "节目", false))
                    .child(div().w(px(1.)).h(px(32.)).bg(white_17()))
                    .child(stat(archive.entry_count().to_string(), "提及", true)),
            );

        // —— 筛选条：年份 / 语言 / 来源，紧凑两行 ——
        let label = |text: &str| {
            div()
                .w(px(32.))
                .flex_none()
                .font_family("Consolas")
                .text_size(px(10.))
                .text_color(p.dim)
                .child(text.to_string())
        };
        let year_chips = chip_row(
            self,
            p,
            false,
            false,
            false,
            "ye-year",
            std::iter::once(("全部".to_string(), ChipVal::Year(0)))
                .chain(archive.years().into_iter().map(|y| (y.to_string(), ChipVal::Year(y)))),
            Some(ChipVal::Year(year_sel)),
            cx,
        );
        let lang_chips = chip_row(
            self,
            p,
            false,
            false,
            false,
            "ye-lang",
            [("全部", ""), ("中文", "zh"), ("英文", "en")]
                .into_iter()
                .map(|(l, v)| (l.to_string(), ChipVal::Text(v.to_string()))),
            Some(ChipVal::Text(lang_sel.clone())),
            cx,
        );

        // 来源只列出当前年份 + 语言下实际存在的媒体，避免选到空组合。
        let base_filter = ArchiveFilter {
            year: filter.year,
            outlet: None,
            language: filter.language,
        };
        let mut outlets: Vec<String> = Vec::new();
        for l in archive.lists.iter().filter(|l| base_filter.matches(l)) {
            if !outlets.contains(&l.outlet) {
                outlets.push(l.outlet.clone());
            }
        }
        let outlet_chips = chip_row(
            self,
            p,
            false,
            false,
            false,
            "ye-outlet",
            std::iter::once(("全部".to_string(), ChipVal::Text(String::new())))
                .chain(outlets.into_iter().map(|o| (o.clone(), ChipVal::Text(o)))),
            Some(ChipVal::Text(outlet_sel.clone())),
            cx,
        );

        let row1 = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap_x(px(22.))
            .gap_y(px(8.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(label("年份"))
                    .child(year_chips),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(label("语言"))
                    .child(lang_chips),
            );

        let mut meta_row = div()
            .flex()
            .flex_none()
            .items_center()
            .gap(px(10.))
            .child(
                div()
                    .size(px(4.))
                    .bg(if active { p.accent } else { p.dim }),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(10.))
                    .text_color(p.muted)
                    .child(format!("当前 {} 份", lists.len())),
            );
        if active {
            let key = "ye-reset";
            meta_row = meta_row.child(
                div()
                    .id(key)
                    .relative()
                    .flex()
                    .items_center()
                    .h(px(25.))
                    .px(px(9.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color(key, p.line, p.accent))
                    .text_size(px(10.5))
                    .text_color(self.rt.motion().hover_color(key, p.muted, p.ink))
                    .cursor_pointer()
                    .child("重置筛选")
                    .child(self.rt.motion().hover_probe(key, key))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.disc_ye_year_mut() = 0;
                        this.ui.disc_ye_outlet_mut().clear();
                        this.ui.disc_ye_lang_mut().clear();
                        cx.notify();
                    })),
            );
        }
        let row2 = div()
            .flex()
            .items_center()
            .w_full()
            .gap_x(px(18.))
            .gap_y(px(8.)) 
            .flex_wrap()
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .min_w(px(0.))
                    .flex_1()
                    .child(label("来源"))
                    .child(outlet_chips),
            )
            .child(meta_row);
        let filters = div()
            .flex()
            .flex_col()
            .gap(px(9.))
            .w_full()
            .px(px(24.))
            .py(px(13.))
            .bg(p.bg)
            .border_b_1()
            .border_color(p.line)
            .child(row1)
            .child(row2);

        let root = div().flex().flex_col().w_full().child(mast).child(filters);

        if lists.is_empty() {
            return root.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .mx(px(24.))
                    .my(px(26.))
                    .px(px(18.))
                    .py(px(20.))
                    .border_1()
                    .border_dashed()
                    .border_color(p.line)
                    .bg(white_04())
                    .child(
                        div()
                            .flex_none()
                            .size(px(34.))
                            .bg(p.accent_soft())
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(crate::icons::icon("search", 16., p.accent)),
                    )
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.soft)
                            .child("没有符合筛选条件的榜单"),
                    ),
            );
        }

        // —— 原榜：每份榜单一块，块内双列排名卡 ——
        let mut area = div().flex().flex_col().w_full().px(px(24.)).pb(px(28.));
        for (li, list) in lists.iter().enumerate() {
            let mut block = div()
                .flex()
                .flex_col()
                .w_full()
                .when(li == 0, |d| d.pt(px(20.)))
                .when(li > 0, |d| {
                    d.mt(px(24.))
                        .pt(px(24.))
                        .border_t_1()
                        .border_color(p.line)
                });

            let mut meta_parts = vec![
                list.language_label().to_string(),
                list.kind_label().to_string(),
            ];
            meta_parts.push(list.coverage_text());
            if list.completeness == "partial" {
                meta_parts.push("部分收录".to_string());
            }
            let title_len = list.title.chars().count();
            let mut head_left = div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .gap(px(6.))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .h(px(21.))
                                .px(px(8.))
                                .bg(p.accent)
                                .text_color(p.on_accent)
                                .font_family(p.font())
                                .text_size(px(10.5))
                                .font_weight(FontWeight::BOLD)
                                .child(list.outlet.to_uppercase()),
                        )
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(10.5))
                                .text_color(p.soft)
                                .child(list.year.to_string()),
                        ),
                )
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(if title_len > 34 { 20. } else { 24. }))
                        .line_height(px(if title_len > 34 { 26. } else { 29. }))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.bright)
                        .line_clamp(2)
                        .child(list.title.clone()),
                )
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(meta_parts.join("  ·  ")),
                );
            if !list.note.trim().is_empty() {
                head_left = head_left.child(
                    div()
                        .text_size(px(10.5))
                        .line_height(px(15.))
                        .text_color(p.dim)
                        .child(list.note.clone()),
                );
            }
            let head = div()
                .flex()
                .items_end()
                .justify_between()
                .gap(px(18.))
                .w_full()
                .child(head_left)
                .child(
                    div()
                        .flex_none()
                        .font_family(p.font())
                        .text_size(px(56.))
                        .line_height(px(50.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.accent.opacity(0.18))
                        .child(list.year.to_string()),
                );
            block = block.child(head);

            for (si, section) in list.sections.iter().enumerate() {
                let mut sec = div().flex().flex_col();
                if let Some(title) = section.display_title() {
                    sec = sec.child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .gap(px(10.))
                            .mt(px(18.))
                            .mb(px(10.))
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(div().w(px(3.)).h(px(12.)).bg(p.accent))
                                    .child(
                                        div()
                                            .font_family(p.font())
                                            .text_size(px(13.))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.ink)
                                            .child(title.to_string()),
                                    ),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .child(format!("{} 条", section.entries.len())),
                            ),
                    );
                } else {
                    sec = sec.child(div().h(px(if si == 0 { 14. } else { 10. })));
                }

                let entries = &section.entries;
                let mut idx = 0;
                while idx < entries.len() {
                    let mut row = div()
                        .flex()
                        .items_stretch()
                        .gap(px(12.))
                        .w_full()
                        .when(idx > 0, |d| d.mt(px(10.)));
                    for off in 0..2 {
                        if let Some(entry) = entries.get(idx + off) {
                            let show = show_map.get(entry.show_id.as_str()).copied();
                            row = row.child(self.year_end_card_item(
                                p, list, section, entry, show, si, idx + off, cx,
                            ));
                        } else {
                            row = row.child(div().flex_1());
                        }
                    }
                    sec = sec.child(row);
                    idx += 2;
                }
                block = block.child(sec);
            }
            area = area.child(block);
        }
        root.child(area)
    }

    /// 年度榜单 · 监控美学的单张排名卡：名次 + 封面 + 标题/资料 + 订阅。
    #[allow(clippy::too_many_arguments)]
    fn year_end_card_item(
        &self,
        p: &Palette,
        list: &YearList,
        section: &mt_core::year_end::ListSection,
        entry: &mt_core::year_end::Entry,
        show: Option<&ArchiveShow>,
        si: usize,
        ei: usize,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        use crate::theme::tokens::{white_04, white_17};
        let feed = show.and_then(|s| s.feed_url.clone()).unwrap_or_default();
        let (art_key, art_url) = match show {
            Some(s) => (
                format!("ye-{}", s.id),
                s.artwork.clone().unwrap_or_default(),
            ),
            None => (format!("ye-{}", entry.name), String::new()),
        };
        if art_url.starts_with("http") {
            self.rt.art().ensure_remote(&art_key, &art_url);
        }
        let can_sub = show.is_some_and(is_subscribable);
        let on = !feed.is_empty()
            && (self.library.custom().iter().any(|c| !c.feed.is_empty() && c.feed == feed)
                || self.rt.pending_feeds().iter().any(|u| u == &feed)
                || self.rt.feed_waiting().as_deref() == Some(feed.as_str()));

        let mut meta_parts: Vec<String> = Vec::new();
        if let Some(s) = show {
            if let Some(g) = s.genre.as_deref().filter(|g| !g.trim().is_empty()) {
                meta_parts.push(g.to_string());
            }
            if s.episode_count > 0 {
                meta_parts.push(format!("{} 集", s.episode_count));
            }
            if let Some(a) = s.author.as_deref().filter(|a| !a.trim().is_empty()) {
                meta_parts.push(a.to_string());
            }
        }
        let meta = meta_parts.join(" · ");
        let detail_id = show.map(|s| s.id.clone());
        let key = format!("ye-card-{}-{}-{}", list.id, si, ei);
        let motion = self.rt.motion();
        let top = entry.rank == Some(1);
        let rl = rank_label(entry, section, list);
        let numeric = !rl.is_empty() && rl.chars().all(|c| c.is_ascii_digit());
        let rank_color = if top {
            p.accent
        } else if matches!(entry.rank, Some(2) | Some(3)) {
            p.soft
        } else {
            p.dim
        };
        let mut card = div()
            .id(key.clone())
            .relative()
            .flex()
            .items_center()
            .gap(px(12.))
            .flex_1()
            .min_w(px(0.))
            .h(px(96.))
            .px(px(12.))
            .border_1()
            .border_color(motion.hover_color(
                &key,
                if top { p.accent.opacity(0.55) } else { p.line },
                p.accent,
            ))
            .when(top, |d| d.bg(p.accent.opacity(0.10)))
            .when(!top, |d| d.bg(white_04()))
            .when(detail_id.is_some(), |d| d.cursor_pointer())
            .child(motion.hover_wash(
                key.clone(),
                gpui::Hsla::from(p.accent).opacity(0.07),
                px(0.),
            ))
            .child(
                div()
                    .flex_none()
                    .w(px(38.))
                    .flex()
                    .items_center()
                    .justify_start()
                    .when(numeric, |d| {
                        d.font_family(p.font())
                            .text_size(px(if top { 32. } else { 26. }))
                            .line_height(px(32.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(rank_color)
                    })
                    .when(!numeric, |d| {
                        d.font_family("Consolas")
                            .text_size(px(18.))
                            .text_color(rank_color)
                    })
                    .child(rl),
            )
            .child(
                ui::cover(
                    self.rt.art(),
                    ui::initial_of(&entry.name),
                    64.,
                    &art_key,
                    3.,
                )
                .border_1()
                .border_color(white_17()),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w(px(0.))
                    .gap(px(3.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(if top { 15. } else { 14. }))
                            .line_height(px(19.))
                            .font_weight(if top {
                                FontWeight::BOLD
                            } else {
                                FontWeight::SEMIBOLD
                            })
                            .text_color(if can_sub {
                                if top { p.bright } else { p.ink }
                            } else {
                                p.soft
                            })
                            .line_clamp(2)
                            .child(entry.name.clone()),
                    )
                    .when(!meta.is_empty(), |d| {
                        d.child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(10.))
                                .line_height(px(14.))
                                .text_color(p.muted)
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .text_ellipsis()
                                .child(meta.clone()),
                        )
                    }),
            );

        if !can_sub {
            card = card.child(
                div()
                    .flex_none()
                    .font_family("Consolas")
                    .text_size(px(9.5))
                    .text_color(p.dim)
                    .child("暂无订阅源"),
            );
        } else if on {
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .text_size(px(10.5))
                    .text_color(p.soft)
                    .child(crate::icons::icon("check", 11., p.accent2))
                    .child("已订阅"),
            );
        } else {
            let bkey = format!("{}-sub", key);
            let feed_click = feed.clone();
            let btn = div()
                .id(bkey.clone())
                .relative()
                .flex_none()
                .flex()
                .items_center()
                .justify_center()
                .h(px(27.))
                .px(px(10.))
                .border_1()
                .border_color(motion.hover_color(&bkey, p.accent.opacity(0.55), p.accent))
                .text_size(px(10.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(motion.hover_color(&bkey, p.accent, p.ink))
                .cursor_pointer()
                .child("订阅")
                .child(motion.hover_probe(bkey.clone(), bkey.clone()))
                .on_click(cx.listener(move |this, _, _, cx| {
                    cx.stop_propagation();
                    if feed_click.starts_with("http") {
                        this.subscribe_feed(feed_click.clone(), cx);
                    } else {
                        this.toast("这个节目暂无订阅源", cx);
                    }
                }));
            card = card.child(btn);
        }

        if let Some(id) = detail_id {
            div().flex_1().min_w(px(0.)).child(card.on_click(cx.listener(
                move |this, _, _, cx| {
                    this.open_podcast_detail(&id, cx);
                },
            )))
        } else {
            div().flex_1().min_w(px(0.)).child(card)
        }
    }

    /// 打开年度榜单里的节目详情：先显示档案里的资料和上榜记录，再异步补 RSS 最新单集。
    fn open_podcast_detail(&mut self, show_id: &str, cx: &mut gpui::Context<Self>) {
        let archive = crate::data::year_end();
        let Some(show) = archive.shows.iter().find(|s| s.id == show_id) else {
            return;
        };
        let mut ranks: Vec<String> = Vec::new();
        for list in &archive.lists {
            if ranks.len() >= 3 {
                break;
            }
            for section in &list.sections {
                if let Some(entry) = section.entries.iter().find(|e| e.show_id == show.id) {
                    let label = if let Some(r) = entry.rank {
                        format!("{} {} · 第 {} 名", list.outlet, list.year, r)
                    } else if let Some(title) = section.display_title() {
                        format!("{} {} · {}", list.outlet, list.year, title)
                    } else {
                        format!("{} {} 收录", list.outlet, list.year)
                    };
                    if !ranks.contains(&label) {
                        ranks.push(label);
                    }
                    break;
                }
            }
        }
        let feed = show.feed_url.clone().unwrap_or_default();
        let has_feed = feed.starts_with("http://") || feed.starts_with("https://");
        let artwork = show.artwork.clone().unwrap_or_default();
        let art_key = format!("ye-{}", show.id);
        if artwork.starts_with("http") {
            self.rt.art().ensure_remote(&art_key, &artwork);
        }
        *self.ui.podcast_detail_mut() = Some(PodcastPreview {
            key: show.id.clone(),
            art_key,
            name: show.name.clone(),
            author: show.author.clone().unwrap_or_default(),
            genre: show.genre.clone().unwrap_or_default(),
            artwork,
            feed: feed.clone(),
            episode_count: show.episode_count,
            ranks,
            status: if has_feed {
                PodcastPreviewStatus::Loading
            } else {
                PodcastPreviewStatus::Failed(String::new())
            },
        });
        *self.ui.sheet_mut() = Some(Sheet::PodcastDetail);
        if has_feed {
            let tx = self.rt.bus().sender();
            let proxy = self.rt.audio().proxy_setting();
            let key = show.id.clone();
            let feed_url = feed;
            let ok = crate::task::spawn("podcast-preview", move || {
                let res = crate::feed::fetch_feed(&feed_url, &proxy);
                let _ = tx.send(crate::events::AppEvent::PodcastPreview { key, res });
            });
            if !ok
                && let Some(pv) = self.ui.podcast_detail_mut().as_mut()
            {
                pv.status =
                    PodcastPreviewStatus::Failed("起后台线程失败，请重试".to_string());
            }
        }
        cx.notify();
    }

    #[allow(clippy::too_many_arguments)]
    fn year_end_row(
        &self,
        p: &Palette,
        _archive: &Archive,
        list: &YearList,
        section: &mt_core::year_end::ListSection,
        entry: &mt_core::year_end::Entry,
        show: Option<&ArchiveShow>,
        _li: usize,
        si: usize,
        ei: usize,
        poster: bool,
        console: bool,
        mono: bool,
        section_line: &gpui::Rgba,
        meta_color: &gpui::Rgba,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let feed = show.and_then(|s| s.feed_url.clone()).unwrap_or_default();
        let (art_key, art_url) = match show {
            Some(s) => (
                format!("ye-{}", s.id),
                s.artwork.clone().unwrap_or_default(),
            ),
            None => (format!("ye-{}", entry.name), String::new()),
        };
        if art_url.starts_with("http") {
            self.rt.art().ensure_remote(&art_key, &art_url);
        }
        let can_sub = show.is_some_and(is_subscribable);
        let on = !feed.is_empty()
            && (self.library.custom().iter().any(|c| !c.feed.is_empty() && c.feed == feed)
                || self.rt.pending_feeds().iter().any(|u| u == &feed)
                || self.rt.feed_waiting().as_deref() == Some(feed.as_str()));

        let meta = show.map(|s| {
            let mut parts = Vec::new();
            if let Some(a) = s.author.as_deref().filter(|a| !a.trim().is_empty()) {
                parts.push(a.to_string());
            }
            if let Some(g) = s.genre.as_deref().filter(|g| !g.trim().is_empty()) {
                parts.push(g.to_string());
            }
            if s.episode_count > 0 {
                parts.push(format!("{} 集", s.episode_count));
            }
            parts.join(" · ")
        });

        let detail_id = show.map(|s| s.id.clone());
        let mut row = div()
            .flex()
            .items_center()
            .gap(px(if poster { 12. } else { 10. }))
            .min_h(px(if poster { 58. } else { 54. }))
            .py(px(5.))
            .border_b_1()
            .border_color(*section_line)
            .child(
                div()
                    .w(px(if console { 26. } else { 28. }))
                    .flex_none()
                    .font_family(if mono || poster || console {
                        "Consolas"
                    } else {
                        p.font()
                    })
                    .text_size(px(11.5))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(if poster {
                        crate::theme::tokens::fixed_rgba_f7f4ee61()
                    } else {
                        p.dim
                    })
                    .child(rank_label(entry, section, list)),
            )
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&entry.name),
                if poster { 46. } else { 42. },
                &art_key,
                if poster { 6. } else { 4. },
            ))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w(px(0.))
                    .gap(px(2.))
                    .child(
                        div()
                            .text_size(px(if poster { 15.5 } else { 13.5 }))
                            .line_height(px(if poster { 20.5 } else { 19. }))
                            .font_weight(if poster {
                                FontWeight::BOLD
                            } else {
                                FontWeight::SEMIBOLD
                            })
                            .text_color(if can_sub { p.ink } else { p.soft })
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .child(entry.name.clone()),
                    )
                    .when(!meta.as_deref().unwrap_or("").is_empty(), |d| {
                        d.child(
                            div()
                                .text_size(px(10.5))
                                .text_color(*meta_color)
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .child(meta.unwrap_or_default()),
                        )
                    }),
            );

        if !can_sub {
            row = row.child(
                div()
                    .flex_none()
                    .h(px(28.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .text_size(px(11.))
                    .text_color(if poster {
                        crate::theme::tokens::fixed_rgba_f7f4ee55()
                    } else {
                        p.dim
                    })
                    .child("暂无订阅源"),
            );
        } else if on {
            row = row.child(
                div()
                    .flex_none()
                    .text_size(px(11.))
                    .text_color(if poster {
                        crate::theme::tokens::fixed_rgba_f7f4ee80()
                    } else {
                        p.muted
                    })
                    .child("已订阅"),
            );
        } else {
            let key = format!("ye-sub-{}-{}-{}", list.id, si, ei);
            let mut btn = div()
                .id(key.clone())
                .flex_none()
                .flex()
                .items_center()
                .justify_center()
                .h(px(28.))
                .px(px(12.))
                .rounded(px(if mono { 2. } else { 6. }))
                .border_1()
                .border_color(self.rt.motion().hover_color(&key, p.accent, p.accent2))
                .bg(if console || poster || mono || p.dark {
                    crate::theme::tokens::clear()
                } else {
                    p.accent
                })
                .text_size(px(11.))
                .text_color(if console || poster || mono || p.dark {
                    p.accent_ink
                } else {
                    p.on_accent
                })
                .cursor_pointer()
                .child("订阅");
            if p.pack != Pack::MonoTech && p.pack == Pack::LiquidGlass {
                btn = btn.child(
                    self.rt
                        .motion()
                        .hover_probe(key.clone(), key.clone()),
                );
            }
            let feed_click = feed.clone();
            row = row.child(btn.on_click(cx.listener(move |this, _, _, cx| {
                cx.stop_propagation();
                if feed_click.starts_with("http") {
                    this.subscribe_feed(feed_click.clone(), cx);
                } else {
                    this.toast("这个节目暂无订阅源", cx);
                }
            })));
        }
        if let Some(id) = detail_id {
            div().child(
                div()
                    .id(format!("ye-row-{}-{}-{}", list.id, si, ei))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.open_podcast_detail(&id, cx);
                    }))
                    .child(row),
            )
        } else {
            row
        }
    }
}

fn archive_summary(archive: &Archive) -> String {
    format!(
        "{} 份原榜 · {} 档节目",
        archive.lists.len(),
        archive.shows.len()
    )
}

fn year_end_card_head(p: &Palette, title: &str, tail: &str) -> Div {
    let maxi = p.pack == Pack::MinimalMaxi;
    let mono = p.pack == Pack::MonoTech;
    let title_c = p.ink;
    let tail_c = if p.dark {
        crate::theme::tokens::fixed_rgba_b9cde6ff()
    } else {
        p.muted
    };
    div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(12.))
        .px(px(if maxi || mono { 24. } else { 18. }))
        .pt(px(if mono { 20. } else { 18. }))
        .pb(px(12.))
        .when(mono, |d| d.font_family("Consolas"))
        .child(
            div()
                .text_size(px(if maxi { 18. } else { 14. }))
                .font_weight(if maxi {
                    FontWeight::BOLD
                } else {
                    FontWeight::SEMIBOLD
                })
                .text_color(title_c)
                .child(title.to_string()),
        )
        .child(div().text_size(px(11.)).text_color(tail_c).child(tail.to_string()))
}

fn filter_row_label(p: &Palette, poster: bool, mono: bool, text: &str) -> Div {
    div()
        .text_size(px(10.5))
        .when(mono, |d| d.font_family("Consolas"))
        .text_color(if poster {
            crate::theme::tokens::fixed_rgba_f7f4ee61()
        } else {
            p.dim
        })
        .child(text.to_string())
}

fn row_line(p: &Palette, poster: bool, console: bool) -> gpui::Rgba {
    if poster {
        crate::theme::tokens::fixed_rgba_ffffff12()
    } else if console {
        crate::theme::tokens::white_04()
    } else if p.pack == Pack::MonoTech || p.pack == Pack::MinimalMaxi || p.pack == Pack::Glass2 {
        p.line2
    } else {
        p.line
    }
}

#[derive(Clone, PartialEq)]
enum ChipVal {
    Year(i32),
    Text(String),
}

#[allow(clippy::too_many_arguments)]
fn chip_row(
    app: &AppState,
    p: &Palette,
    poster: bool,
    console: bool,
    mono: bool,
    key_prefix: &'static str,
    options: impl Iterator<Item = (String, ChipVal)>,
    selected: Option<ChipVal>,
    cx: &mut gpui::Context<AppState>,
) -> Div {
    let mut row = div().flex().items_center().flex_wrap().gap(px(6.));
    for (i, (label, value)) in options.enumerate() {
        let on = selected.as_ref().is_some_and(|s| *s == value);
        let key = format!("{key_prefix}-{i}");
        let unselected_bg = if poster {
            crate::theme::tokens::fixed_rgba_ffffff0b()
        } else if mono {
            p.nav
        } else if p.pack == Pack::MinimalMaxi {
            p.bg
        } else if p.pack == Pack::Glass2 {
            crate::theme::tokens::fixed_rgba_ffffff8c()
        } else if p.pack == Pack::LiquidGlass {
            crate::theme::tokens::fixed_rgba_ffffff0b()
        } else {
            p.panel
        };
        let mut chip = div()
            .id(key.clone())
            .flex()
            .items_center()
            .h(px(27.))
            .px(px(10.))
            .rounded(px(if mono || p.pack == Pack::Surveillance { 0. } else { 999. }))
            .border_1()
            .border_color(app.rt.motion().hover_color(
                &key,
                if on { p.accent } else if poster { crate::theme::tokens::fixed_rgba_ffffff1a() } else { p.line },
                p.accent,
            ))
            .bg(if on {
                if console {
                    crate::theme::tokens::console_accent_10()
                } else {
                    p.accent.opacity(0.14)
                }
            } else {
                unselected_bg
            })
            .when(mono, |d| d.font_family("Consolas"))
            .text_size(px(11.))
            .text_color(app.rt.motion().hover_color(
                &key,
                if on {
                    if poster || p.dark { p.accent_ink } else { p.accent }
                } else {
                    p.muted
                },
                p.ink,
            ))
            .cursor_pointer()
            .child(label)
            .child(app.rt.motion().hover_probe(&key, &key));
        if let ChipVal::Year(y) = value {
            chip = chip.on_click(cx.listener(move |this, _, _, cx| {
                let next = if this.ui.disc_ye_year() == y { 0 } else { y };
                *this.ui.disc_ye_year_mut() = next;
                let outlet = this.ui.disc_ye_outlet().to_string();
                if !outlet.is_empty() {
                    let lang = this.ui.disc_ye_lang().to_string();
                    let ok = crate::data::year_end().lists.iter().any(|l| {
                        (next == 0 || l.year == next)
                            && (lang.is_empty() || l.language == lang)
                            && l.outlet == outlet
                    });
                    if !ok {
                        this.ui.disc_ye_outlet_mut().clear();
                    }
                }
                cx.notify();
            }));
        } else if key_prefix == "ye-lang" {
            let ChipVal::Text(lang) = value else {
                unreachable!()
            };
            chip = chip.on_click(cx.listener(move |this, _, _, cx| {
                let next = if *this.ui.disc_ye_lang() == lang {
                    String::new()
                } else {
                    lang.clone()
                };
                *this.ui.disc_ye_lang_mut() = next;
                let outlet = this.ui.disc_ye_outlet().to_string();
                if !outlet.is_empty() {
                    let year = this.ui.disc_ye_year();
                    let ok = crate::data::year_end().lists.iter().any(|l| {
                        (year == 0 || l.year == year)
                            && (this.ui.disc_ye_lang().is_empty()
                                || l.language == this.ui.disc_ye_lang())
                            && l.outlet == outlet
                    });
                    if !ok {
                        this.ui.disc_ye_outlet_mut().clear();
                    }
                }
                cx.notify();
            }));
        } else {
            let ChipVal::Text(outlet) = value else {
                unreachable!()
            };
            chip = chip.on_click(cx.listener(move |this, _, _, cx| {
                let next = if this.ui.disc_ye_outlet() == outlet {
                    String::new()
                } else {
                    outlet.clone()
                };
                *this.ui.disc_ye_outlet_mut() = next;
                cx.notify();
            }));
        }
        row = row.child(chip);
    }
    row
}