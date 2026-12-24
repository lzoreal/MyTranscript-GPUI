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

/// 监控美学 · 年度档案：单榜聚焦 + 纯文字榜单索引 + 每页 10 条封面懒加载；
    /// 「全部」不再堆叠所有榜单，而是按年份四/五列纯文字目录（封面数为 0）。
    fn year_end_surveillance(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let archive = crate::data::year_end();
        let years = archive.years();
        let lang = self.ui.disc_ye_lang().to_string();
        let all_years = self.ui.disc_ye_all();
        let raw_year = self.ui.disc_ye_year();
        let current_year = if !all_years && raw_year != 0 && years.contains(&raw_year) {
            raw_year
        } else {
            years.first().copied().unwrap_or(0)
        };
        let filtered_total = archive
            .lists
            .iter()
            .filter(|l| lang.is_empty() || l.language == lang)
            .count();

        let stage_h = (self.ui.page_h() - 414.).clamp(410., 760.);
        let stage_content = if all_years {
            self.ye_directory(p, archive, &years, &lang, cx)
        } else {
            let rail: Vec<&YearList> = archive
                .lists
                .iter()
                .filter(|l| l.year == current_year && (lang.is_empty() || l.language == lang))
                .collect();
            if rail.is_empty() {
                div()
                    .flex()
                    .flex_1()
                    .h_full()
                    .items_center()
                    .justify_center()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child("该语言下暂无原榜")
            } else {
                let stored = self.ui.disc_ye_list().to_string();
                let sel_idx = rail.iter().position(|l| l.id == stored).unwrap_or(0);
                let list: &YearList = rail[sel_idx];
                let sections = &list.sections;
                if sections.is_empty() {
                    div().flex().flex_1().items_center().justify_center().child("暂无榜单内容")
                } else {
                    let sec_idx = self.ui.disc_ye_section().min(sections.len() - 1);
                    let sec = &sections[sec_idx];
                    let total = sec.entries.len();
                    let pages = total.div_ceil(10).max(1);
                    let page = self.ui.disc_ye_page().min(pages - 1);
                    let start = page * 10;
                    let page_entries = &sec.entries[start..(start + 10).min(total)];
                    let show_map = archive.show_map();

                    // 只给当前页最多 10 条排队封面，切页/切榜时不会预取其它榜单。
                    let mut covers = Vec::with_capacity(page_entries.len());
                    for entry in page_entries {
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
                    self.rt.art().fetch_missing(covers);

                    div()
                        .flex()
                        .w_full()
                        .h_full()
                        .overflow_hidden()
                        .child(self.ye_rail(p, current_year, &rail, sel_idx, filtered_total, cx))
                        .child(self.ye_focus(
                            p,
                            list,
                            &rail,
                            sel_idx,
                            sec_idx,
                            page,
                            pages,
                            page_entries,
                            start,
                            &show_map,
                            cx,
                        ))
                }
            }
        };

        div()
            .flex()
            .flex_col()
            .w_full()
            .px(px(22.))
            .pt(px(6.))
            .pb(px(10.))
            .child(self.ye_masthead(p, archive, &years))
            .child(self.ye_yearbar(
                p,
                archive,
                &years,
                all_years,
                current_year,
                &lang,
                filtered_total,
                cx,
            ))
            .child(
                div()
                    .flex()
                    .w_full()
                    .h(px(stage_h))
                    .border_1()
                    .border_t_0()
                    .border_color(p.line)
                    .bg(p.bg)
                    .overflow_hidden()
                    .child(stage_content),
            )
    }

    /// 暗红报头：年份范围 + 档案数字（原榜 / 节目 / 提及）。
    fn ye_masthead(&self, p: &Palette, archive: &Archive, years: &[i32]) -> Div {
        use crate::theme::tokens::{fixed_rgba_28100eff, fixed_rgba_3e1613ff, fixed_rgba_5c2a24ff};

        let range = match (years.last(), years.first()) {
            (Some(lo), Some(hi)) => format!("{lo}—{hi}"),
            _ => String::new(),
        };
        let stat = |value: String, label: &str| {
            div()
                .flex()
                .flex_col()
                .items_end()
                .min_w(px(86.))
                .px(px(20.))
                .border_l_1()
                .border_color(p.bright.opacity(0.14))
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(21.))
                        .line_height(px(23.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.bright)
                        .child(value),
                )
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(8.5))
                        .line_height(px(11.))
                        .text_color(p.bright.opacity(0.68))
                        .child(label.to_string()),
                )
        };
        div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(76.))
            .px(px(22.))
            .border_1()
            .border_color(fixed_rgba_5c2a24ff())
            .bg(gpui::linear_gradient(
                100.,
                gpui::linear_color_stop(fixed_rgba_3e1613ff(), 0.),
                gpui::linear_color_stop(fixed_rgba_28100eff(), 1.),
            ))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(15.))
                            .bg(p.accent.opacity(0.15))
                            .child(div().size(px(7.)).bg(p.accent)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(4.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(8.5))
                                    .line_height(px(11.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.bright.opacity(0.72))
                                    .child(format!("ANNUAL ARCHIVE · {range}")),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(23.))
                                    .line_height(px(25.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.bright)
                                    .child("年度档案"),
                            ),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .child(stat(archive.lists.len().to_string(), "原榜"))
                    .child(stat(archive.shows.len().to_string(), "节目"))
                    .child(stat(archive.entry_count().to_string(), "提及")),
            )
    }

    /// 年份条：全部 + 各年份（附带当前语言下的榜数）与语言切换。
    #[allow(clippy::too_many_arguments)]
    fn ye_yearbar(
        &self,
        p: &Palette,
        archive: &Archive,
        years: &[i32],
        all_years: bool,
        current_year: i32,
        lang: &str,
        filtered_total: usize,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let label = |text: &str| {
            div()
                .font_family("Consolas")
                .text_size(px(8.5))
                .font_weight(FontWeight::BOLD)
                .text_color(p.dim)
                .mr(px(4.))
                .child(text.to_string())
        };
        let mut bar = div()
            .flex()
            .items_center()
            .gap(px(4.))
            .h(px(36.))
            .px(px(12.))
            .bg(p.nav)
            .border_1()
            .border_t_0()
            .border_color(p.line)
            .child(label("年份"));

        let mut all_tab = div()
            .id("ye-year-all")
            .flex()
            .items_center()
            .gap(px(4.))
            .h(px(24.))
            .px(px(9.))
            .cursor_pointer()
            .text_size(px(11.))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(if all_years { p.on_accent } else { p.soft })
            .when(all_years, |d| d.bg(p.accent))
            .child("全部")
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .font_weight(FontWeight::NORMAL)
                    .text_color(if all_years {
                        p.on_accent.opacity(0.68)
                    } else {
                        p.dim
                    })
                    .child(filtered_total.to_string()),
            );
        all_tab = all_tab.on_click(cx.listener(move |this, _, _, cx| {
            *this.ui.disc_ye_all_mut() = true;
            *this.ui.disc_ye_year_mut() = 0;
            this.ui.disc_ye_list_mut().clear();
            *this.ui.disc_ye_section_mut() = 0;
            *this.ui.disc_ye_page_mut() = 0;
            cx.notify();
        }));
        bar = bar.child(all_tab);

        for &y in years {
            let active = !all_years && current_year == y;
            let count = archive
                .lists
                .iter()
                .filter(|l| l.year == y && (lang.is_empty() || l.language == lang))
                .count();
            let tab = div()
                .id(format!("ye-year-{y}"))
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(24.))
                .px(px(9.))
                .cursor_pointer()
                .text_size(px(11.))
                .font_weight(if active {
                    FontWeight::EXTRA_BOLD
                } else {
                    FontWeight::SEMIBOLD
                })
                .text_color(if active { p.on_accent } else { p.soft })
                .when(active, |d| d.bg(p.accent))
                .child(y.to_string())
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(9.))
                        .font_weight(FontWeight::NORMAL)
                        .text_color(if active {
                            p.on_accent.opacity(0.68)
                        } else {
                            p.dim
                        })
                        .child(count.to_string()),
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    *this.ui.disc_ye_all_mut() = false;
                    *this.ui.disc_ye_year_mut() = y;
                    *this.ui.disc_ye_outlet_mut() = String::new();
                    this.ui.disc_ye_list_mut().clear();
                    *this.ui.disc_ye_section_mut() = 0;
                    *this.ui.disc_ye_page_mut() = 0;
                    cx.notify();
                }));
            bar = bar.child(tab);
        }

        let mut right = div()
            .flex()
            .items_center()
            .gap(px(2.))
            .ml_auto()
            .child(div().w(px(1.)).h(px(12.)).bg(p.line).mx(px(8.)))
            .child(label("语言"));
        for (value, text) in [("", "全部"), ("zh", "中文"), ("en", "英文")] {
            let active = lang == value;
            let value_owned = value.to_string();
            let lang_tab = div()
                .id(format!("ye-lang-{value}"))
                .flex()
                .items_center()
                .h(px(24.))
                .px(px(6.))
                .cursor_pointer()
                .text_size(px(10.5))
                .font_weight(if active {
                    FontWeight::BOLD
                } else {
                    FontWeight::NORMAL
                })
                .text_color(if active { p.accent } else { p.muted })
                .when(active, |d| d.border_b_2().border_color(p.accent))
                .child(text)
                .on_click(cx.listener(move |this, _, _, cx| {
                    let next = value_owned.clone();
                    let cur_list = this.ui.disc_ye_list().to_string();
                    let all_flag = this.ui.disc_ye_all();
                    let raw_year = this.ui.disc_ye_year();
                    let check_year = if all_flag { 0 } else { raw_year };
                    let keep_list = crate::data::year_end().lists.iter().any(|l| {
                        l.id == cur_list
                            && (next.is_empty() || l.language == next)
                            && (all_flag || l.year == check_year)
                    });
                    *this.ui.disc_ye_lang_mut() = next;
                    if !keep_list && !all_flag {
                        this.ui.disc_ye_list_mut().clear();
                    }
                    *this.ui.disc_ye_section_mut() = 0;
                    *this.ui.disc_ye_page_mut() = 0;
                    cx.notify();
                }));
            right = right.child(lang_tab);
        }
        bar.child(right)
    }

    /// 左侧纯文字榜单索引（0 封面）：当前年份的原榜 + 查看全部目录入口。
    fn ye_rail(
        &self,
        p: &Palette,
        year: i32,
        rail: &[&YearList],
        sel_idx: usize,
        all_count: usize,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let motion = self.rt.motion();
        let mut list = div()
            .id(format!("ye-rail-list-{year}"))
            .flex()
            .flex_col()
            .gap(px(5.))
            .flex_1()
            .min_h(px(0.))
            .overflow_y_scroll();
        for (i, l) in rail.iter().enumerate() {
            let active = i == sel_idx;
            let key = format!("ye-rail-{}", l.id);
            let id = l.id.clone();
            let lyear = l.year;
            let base_border = if active {
                p.accent.opacity(0.55)
            } else {
                p.line2
            };
            let mut item = div()
                .id(key.clone())
                .relative()
                .flex()
                .flex_col()
                .justify_center()
                .gap(px(4.))
                .h(px(63.))
                .flex_none()
                .pl(px(11.))
                .pr(px(9.))
                .py(px(7.))
                .cursor_pointer()
                .border_1()
                .border_color(motion.hover_color(&key, base_border, p.soft.opacity(0.4)))
                .when(active, |d| {
                    d.bg(gpui::linear_gradient(
                        90.,
                        gpui::linear_color_stop(p.accent.opacity(0.16), 0.),
                        gpui::linear_color_stop(p.accent.opacity(0.03), 1.),
                    ))
                })
                .when(!active, |d| d.bg(p.bright.opacity(0.014)))
                .child(motion.hover_wash(
                    key.clone(),
                    p.accent.opacity(if active { 0.03 } else { 0.07 }).into(),
                    px(0.),
                ))
                .when(active, |d| {
                    d.child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(0.))
                            .bottom(px(0.))
                            .w(px(2.))
                            .bg(p.accent),
                    )
                })
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(6.))
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .font_family("Consolas")
                                .text_size(px(9.))
                                .line_height(px(12.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(if active { p.accent } else { p.accent.opacity(0.62) })
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .text_ellipsis()
                                .child(l.outlet.to_uppercase()),
                        )
                        .child(
                            div()
                                .flex_none()
                                .font_family("Consolas")
                                .text_size(px(8.5))
                                .text_color(p.dim)
                                .child(format!("{} 条", l.entry_count())),
                        ),
                )
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(12.5))
                        .line_height(px(16.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(if active { p.bright } else { p.ink })
                        .line_clamp(2)
                        .child(l.title.clone()),
                );
            item = item.on_click(cx.listener(move |this, _, _, cx| {
                *this.ui.disc_ye_all_mut() = false;
                *this.ui.disc_ye_year_mut() = lyear;
                *this.ui.disc_ye_list_mut() = id.clone();
                *this.ui.disc_ye_section_mut() = 0;
                *this.ui.disc_ye_page_mut() = 0;
                cx.notify();
            }));
            list = list.child(item);
        }

        let foot_key = "ye-rail-all".to_string();
        let foot = div()
            .id(foot_key.clone())
            .relative()
            .flex()
            .items_center()
            .gap(px(5.))
            .flex_none()
            .mt(px(4.))
            .pt(px(5.))
            .px(px(6.))
            .border_t_1()
            .border_color(p.line2)
            .cursor_pointer()
            .text_size(px(10.5))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(p.accent)
            .child(motion.hover_wash(foot_key.clone(), p.accent.opacity(0.06).into(), px(0.)))
            .child(format!("查看全部 {all_count} 份原榜"))
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .child("→"),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.disc_ye_all_mut() = true;
                *this.ui.disc_ye_year_mut() = 0;
                this.ui.disc_ye_list_mut().clear();
                *this.ui.disc_ye_section_mut() = 0;
                *this.ui.disc_ye_page_mut() = 0;
                cx.notify();
            }));
        list = list.child(foot);

        div()
            .flex()
            .flex_col()
            .flex_none()
            .w(px(258.))
            .h_full()
            .pt(px(11.))
            .px(px(10.))
            .pb(px(9.))
            .border_r_1()
            .border_color(p.line)
            .bg(gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(p.panel, 0.),
                gpui::linear_color_stop(p.bg, 1.),
            ))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .flex_none()
                    .px(px(6.))
                    .pb(px(8.))
                    .mb(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(11.5))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(format!("{year} 年度原榜")),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(9.))
                            .text_color(p.dim)
                            .child(format!("{} 份", rail.len())),
                    ),
            )
            .child(list)
    }

    /// 右侧聚焦区：当前原榜头部 + 分榜标签 + 当前页双列卡 + 分页脚。
    #[allow(clippy::too_many_arguments)]
    fn ye_focus(
        &self,
        p: &Palette,
        list: &YearList,
        rail: &[&YearList],
        rail_idx: usize,
        sec_idx: usize,
        page: usize,
        pages: usize,
        page_entries: &[mt_core::year_end::Entry],
        start: usize,
        show_map: &std::collections::HashMap<&str, &ArchiveShow>,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let section = &list.sections[sec_idx];
        let total = section.entries.len();
        let domain = list
            .url
            .split("://")
            .nth(1)
            .unwrap_or("")
            .split('/')
            .next()
            .unwrap_or("")
            .trim_start_matches("www.")
            .to_string();
        let collected = list.coverage.collected.max(list.entry_count() as u32);
        let total_cov = if list.coverage.total > 0 {
            list.coverage.total
        } else {
            list.entry_count() as u32
        };
        let partial = collected < total_cov || list.completeness == "partial";

        let prev_id = (rail_idx > 0).then(|| rail[rail_idx - 1].id.clone());
        let next_id = (rail_idx + 1 < rail.len()).then(|| rail[rail_idx + 1].id.clone());
        let prev_year = list.year;
        let next_year = list.year;
        let prev_btn = {
            let mut b = div()
                .id("ye-prev-list")
                .flex()
                .items_center()
                .justify_center()
                .size(px(24.))
                .border_1()
                .border_color(p.line)
                .bg(p.bright.opacity(0.025))
                .font_family("Consolas")
                .text_size(px(12.))
                .text_color(p.soft)
                .child("‹");
            if let Some(id) = prev_id {
                b = b.cursor_pointer().on_click(cx.listener(move |this, _, _, cx| {
                    *this.ui.disc_ye_all_mut() = false;
                    *this.ui.disc_ye_year_mut() = prev_year;
                    *this.ui.disc_ye_list_mut() = id.clone();
                    *this.ui.disc_ye_section_mut() = 0;
                    *this.ui.disc_ye_page_mut() = 0;
                    cx.notify();
                }));
            } else {
                b = b.opacity(0.28);
            }
            b
        };
        let next_btn = {
            let mut b = div()
                .id("ye-next-list")
                .flex()
                .items_center()
                .justify_center()
                .size(px(24.))
                .border_1()
                .border_color(p.line)
                .bg(p.bright.opacity(0.025))
                .font_family("Consolas")
                .text_size(px(12.))
                .text_color(p.soft)
                .child("›");
            if let Some(id) = next_id {
                b = b.cursor_pointer().on_click(cx.listener(move |this, _, _, cx| {
                    *this.ui.disc_ye_all_mut() = false;
                    *this.ui.disc_ye_year_mut() = next_year;
                    *this.ui.disc_ye_list_mut() = id.clone();
                    *this.ui.disc_ye_section_mut() = 0;
                    *this.ui.disc_ye_page_mut() = 0;
                    cx.notify();
                }));
            } else {
                b = b.opacity(0.28);
            }
            b
        };

        let mut meta_row = div()
            .flex()
            .items_center()
            .gap(px(7.))
            .child(
                div()
                    .flex()
                    .items_center()
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .line_height(px(12.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.on_accent)
                    .bg(p.accent)
                    .px(px(6.))
                    .py(px(2.))
                    .child(list.outlet.to_uppercase()),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(9.5))
                    .text_color(p.accent.opacity(0.84))
                    .child(list.year.to_string()),
            )
            .child(div().w(px(1.)).h(px(9.)).bg(p.soft.opacity(0.25)))
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .text_color(p.muted)
                    .whitespace_nowrap()
                    .child(format!(
                        "{} · {} · ",
                        list.language_label(),
                        list.kind_label()
                    )),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .text_color(if partial { p.accent } else { p.muted })
                    .whitespace_nowrap()
                    .child(format!("收录 {collected} / {total_cov}")),
            );
        if !domain.is_empty() {
            meta_row = meta_row.child(
                div()
                    .ml(px(3.))
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .text_color(p.accent.opacity(0.78))
                    .whitespace_nowrap()
                    .child(format!("原榜 {domain} ↗")),
            );
        }

        let head_left = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .child(meta_row)
            .child(
                div()
                    .mt(px(7.))
                    .font_family(p.font())
                    .text_size(px(24.))
                    .line_height(px(28.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.bright)
                    .whitespace_nowrap()
                    .overflow_hidden()
                    .text_ellipsis()
                    .child(list.title.clone()),
            );

        let head = div()
            .relative()
            .flex()
            .items_start()
            .justify_between()
            .h(px(48.))
            .flex_none()
            .mb(px(5.))
            .child(head_left)
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(5.))
                    .flex_none()
                    .child(prev_btn)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .gap(px(3.))
                            .min_w(px(58.))
                            .font_family("Consolas")
                            .text_size(px(9.5))
                            .child(
                                div()
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.bright)
                                    .child(format!("{:02}", rail_idx + 1)),
                            )
                            .child(
                                div()
                                    .text_color(p.muted)
                                    .child(format!("/ {:02}", rail.len())),
                            ),
                    )
                    .child(next_btn),
            )
            .child(
                div()
                    .absolute()
                    .right(px(-2.))
                    .bottom(px(-26.))
                    .font_family("Consolas")
                    .text_size(px(72.))
                    .line_height(px(72.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.accent.opacity(0.075))
                    .child(list.year.to_string()),
            );

        let mut focus = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .h_full()
            .pt(px(8.))
            .pr(px(18.))
            .pb(px(6.))
            .pl(px(20.))
            .bg(p.bg)
            .child(head);

        if list.sections.len() > 1 {
            let mut tabs = div()
                .flex()
                .items_stretch()
                .gap(px(2.))
                .h(px(25.))
                .flex_none()
                .mb(px(6.))
                .border_b_1()
                .border_color(p.line)
                .overflow_hidden();
            for (i, s) in list.sections.iter().enumerate() {
                let active = i == sec_idx;
                let title = s.display_title().unwrap_or("总榜").to_string();
                let tab = div()
                    .id(format!("ye-sec-{}-{i}", list.id))
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .h(px(27.))
                    .flex_none()
                    .px(px(9.))
                    .cursor_pointer()
                    .text_size(px(11.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(if active { p.bright } else { p.muted })
                    .when(active, |d| {
                        d.bg(p.accent.opacity(0.10))
                            .border_b_2()
                            .border_color(p.accent)
                    })
                    .child(title)
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(8.5))
                            .font_weight(FontWeight::NORMAL)
                            .text_color(if active {
                                p.accent.opacity(0.8)
                            } else {
                                p.dim
                            })
                            .child(s.entries.len().to_string()),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.disc_ye_section_mut() = i;
                        *this.ui.disc_ye_page_mut() = 0;
                        cx.notify();
                    }));
                tabs = tabs.child(tab);
            }
            focus = focus.child(tabs);
        }

        let mut cards = div()
            .id(format!("ye-cards-{}-{}-{}-{}", list.id, sec_idx, page, start))
            .flex()
            .flex_col()
            .gap(px(5.))
            .flex_1()
            .min_h(px(0.))
            .overflow_y_scroll();
        let mut i = 0;
        while i < page_entries.len() {
            let mut row = div().flex().items_stretch().gap(px(8.)).w_full().flex_none();
            for off in 0..2 {
                if let Some(entry) = page_entries.get(i + off) {
                    let global_idx = start + i + off;
                    let top = sec_idx == 0 && global_idx == 0;
                    let show = show_map.get(entry.show_id.as_str()).copied();
                    row = row.child(self.ye_card(
                        p, list, section, sec_idx, entry, show, global_idx, top, cx,
                    ));
                } else {
                    row = row.child(div().flex_1().min_w(px(0.)));
                }
            }
            cards = cards.child(row);
            i += 2;
        }
        focus = focus.child(cards);

        if pages > 1 {
            let li = list.id.clone();
            let cur = page;
            let mut pager = div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(24.))
                .flex_none()
                .mt(px(4.))
                .pt(px(4.))
                .border_t_1()
                .border_color(p.line2)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(3.))
                        .font_family("Consolas")
                        .text_size(px(9.))
                        .text_color(p.muted)
                        .child("第")
                        .child(
                            div()
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.bright)
                                .child(format!("{}", page + 1)),
                        )
                        .child(format!("/ {pages} 页 · 共 {total} 条")),
                );
            let mut btns = div().flex().items_center().gap(px(4.));
            let mk_btn = |label: String,
                          target: Option<usize>,
                          active: bool,
                          key: String,
                          cx: &mut gpui::Context<Self>| {
                let mut b = div()
                    .id(key)
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(21.))
                    .min_w(px(21.))
                    .px(px(6.))
                    .border_1()
                    .border_color(if active { p.accent } else { p.line })
                    .bg(if active {
                        p.accent
                    } else {
                        p.bright.opacity(0.02)
                    })
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .text_color(if active { p.on_accent } else { p.soft })
                    .font_weight(if active {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .child(label);
                if let Some(pg) = target {
                    let li = li.clone();
                    b = b.cursor_pointer().on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.disc_ye_list_mut() = li.clone();
                        *this.ui.disc_ye_page_mut() = pg;
                        cx.notify();
                    }));
                } else {
                    b = b.opacity(0.28);
                }
                b
            };
            btns = btns.child(mk_btn(
                "‹".to_string(),
                cur.checked_sub(1),
                false,
                format!("ye-pg-prev-{}", list.id),
                cx,
            ));
            for pg in 0..pages {
                btns = btns.child(mk_btn(
                    (pg + 1).to_string(),
                    Some(pg),
                    pg == cur,
                    format!("ye-pg-{}-{pg}", list.id),
                    cx,
                ));
            }
            btns = btns.child(mk_btn(
                "›".to_string(),
                (cur + 1 < pages).then_some(cur + 1),
                false,
                format!("ye-pg-next-{}", list.id),
                cx,
            ));
            pager = pager.child(btns);
            focus = focus.child(pager);
        }

        focus
    }

    /// 单张紧凑排名卡（75px 高、49px 封面、双列）：名次 + 标题资料 + 订阅。
    #[allow(clippy::too_many_arguments)]
    fn ye_card(
        &self,
        p: &Palette,
        list: &YearList,
        section: &mt_core::year_end::ListSection,
        sec_idx: usize,
        entry: &mt_core::year_end::Entry,
        show: Option<&ArchiveShow>,
        global_idx: usize,
        top: bool,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        use crate::theme::tokens::white_17;
        let feed = show.and_then(|s| s.feed_url.clone()).unwrap_or_default();
        let art_key = match show {
            Some(s) => format!("ye-{}", s.id),
            None => format!("ye-{}", entry.name),
        };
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
        let meta = if meta_parts.is_empty() {
            "暂无节目资料".to_string()
        } else {
            meta_parts.join(" · ")
        };

        let label = if let Some(r) = entry.rank {
            format!("{r:02}")
        } else if list.kind == "alphabetical" {
            "·".to_string()
        } else if section.ranked {
            "–".to_string()
        } else {
            format!("{:02}", global_idx + 1)
        };
        let numeric = !label.is_empty() && label.chars().all(|c| c.is_ascii_digit());
        let rank_color = if top { p.accent } else { p.dim };

        let key = format!("ye-card-{}-{}-{}", list.id, sec_idx, global_idx);
        let motion = self.rt.motion();
        let base_border = if top {
            p.accent.opacity(0.5)
        } else {
            p.line2
        };
        let bg = if top {
            gpui::linear_gradient(
                100.,
                gpui::linear_color_stop(p.accent.opacity(0.14), 0.),
                gpui::linear_color_stop(p.accent.opacity(0.025), 1.),
            )
        } else {
            gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(p.bright.opacity(0.032), 0.),
                gpui::linear_color_stop(p.bright.opacity(0.014), 1.),
            )
        };
        let mut card = div()
            .id(key.clone())
            .relative()
            .flex()
            .items_center()
            .gap(px(9.))
            .flex_1()
            .min_w(px(0.))
            .h(px(68.))
            .pl(px(6.))
            .pr(px(9.))
            .py(px(7.))
            .border_1()
            .border_color(motion.hover_color(&key, base_border, p.soft.opacity(0.4)))
            .bg(bg)
            .when(show.is_some(), |d| d.cursor_pointer())
            .child(motion.hover_wash(
                key.clone(),
                p.accent.opacity(if top { 0.05 } else { 0.03 }).into(),
                px(0.),
            ))
            .when(top, |d| {
                d.child(
                    div()
                        .absolute()
                        .left(px(0.))
                        .top(px(0.))
                        .bottom(px(0.))
                        .w(px(2.))
                        .bg(p.accent),
                )
            })
            .child(
                div()
                    .flex()
                    .flex_none()
                    .items_center()
                    .justify_center()
                    .w(px(27.))
                    .font_family(if numeric { "Consolas" } else { p.font() })
                    .text_size(px(if numeric { 19. } else { 16. }))
                    .line_height(px(22.))
                    .font_weight(if numeric {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(rank_color)
                    .child(label),
            )
            .child(
                ui::cover(self.rt.art(), ui::initial_of(&entry.name), 49., &art_key, 0.)
                    .border_1()
                    .border_color(white_17()),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w(px(0.))
                    .gap(px(4.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .line_height(px(16.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(if top { p.bright } else { p.ink })
                            .line_clamp(2)
                            .child(entry.name.clone()),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(8.5))
                            .line_height(px(11.))
                            .text_color(p.dim)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(meta),
                    ),
            );

        if !can_sub {
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(23.))
                    .px(px(6.))
                    .border_1()
                    .border_color(p.line2)
                    .font_family("Consolas")
                    .text_size(px(9.))
                    .text_color(p.dim)
                    .child("暂无源"),
            );
        } else if on {
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .gap(px(4.))
                    .h(px(23.))
                    .px(px(8.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.bright.opacity(0.03))
                    .text_size(px(10.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(p.accent2)
                    .child(crate::icons::icon("check", 11., p.accent2))
                    .child("已订阅"),
            );
        } else {
            let bkey = format!("{key}-sub");
            let feed_click = feed.clone();
            let btn = div()
                .id(bkey.clone())
                .relative()
                .flex_none()
                .flex()
                .items_center()
                .justify_center()
                .h(px(23.))
                .px(px(8.))
                .border_1()
                .border_color(p.accent.opacity(0.55))
                .bg(p.accent.opacity(0.08))
                .text_size(px(10.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.accent)
                .cursor_pointer()
                .child(motion.hover_wash(
                    bkey.clone(),
                    p.accent.opacity(0.14).into(),
                    px(0.),
                ))
                .child("订阅")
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

        if let Some(s) = show {
            let id = s.id.clone();
            div()
                .flex_1()
                .min_w(px(0.))
                .child(card.on_click(cx.listener(move |this, _, _, cx| {
                    this.open_podcast_detail(&id, cx);
                })))
        } else {
            div().flex_1().min_w(px(0.)).child(card)
        }
    }

    /// 「全部」目录：按年份分列（当前 5 年一屏五列），每列纯文字原榜行、0 封面。
    fn ye_directory(
        &self,
        p: &Palette,
        archive: &Archive,
        years: &[i32],
        lang: &str,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let motion = self.rt.motion();
        let mut dir = div()
            .flex()
            .items_stretch()
            .gap(px(9.))
            .w_full()
            .h_full()
            .p(px(11.));
        for (yi, &year) in years.iter().enumerate() {
            let current = yi == 0;
            let lists: Vec<&YearList> = archive
                .lists
                .iter()
                .filter(|l| l.year == year && (lang.is_empty() || l.language == lang))
                .collect();
            let mut rows = div()
                .id(format!("ye-dir-rows-{year}"))
                .flex()
                .flex_col()
                .flex_1()
                .min_h(px(0.))
                .overflow_y_scroll();
            for l in &lists {
                let key = format!("ye-dir-{}", l.id);
                let id = l.id.clone();
                let lyear = l.year;
                let collected = l.coverage.collected.max(l.entry_count() as u32);
                let total_cov = if l.coverage.total > 0 {
                    l.coverage.total
                } else {
                    l.entry_count() as u32
                };
                let partial = collected < total_cov || l.completeness == "partial";
                let sub = if partial {
                    format!("仅收录 {collected} / {total_cov}")
                } else {
                    "完整收录".to_string()
                };
                let row = div()
                    .id(key.clone())
                    .relative()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .gap(px(3.))
                    .flex_none()
                    .min_h(px(62.))
                    .px(px(12.))
                    .py(px(4.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(motion.hover_wash(key.clone(), p.accent.opacity(0.085).into(), px(0.)))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .gap(px(6.))
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .font_family("Consolas")
                                    .text_size(px(8.5))
                                    .line_height(px(11.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.accent.opacity(0.68))
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .text_ellipsis()
                                    .child(l.outlet.to_uppercase()),
                            )
                            .child(
                                div()
                                    .flex_none()
                                    .font_family("Consolas")
                                    .text_size(px(8.))
                                    .text_color(p.dim)
                                    .child(format!("{} 条 · {}", l.entry_count(), l.language_label())),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .line_height(px(16.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .line_clamp(2)
                            .child(l.title.clone()),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(8.))
                                    .text_color(if partial { p.accent } else { p.dim })
                                    .child(format!("{} · {sub}", l.kind_label())),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .child("→"),
                            ),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.disc_ye_all_mut() = false;
                        *this.ui.disc_ye_year_mut() = lyear;
                        *this.ui.disc_ye_list_mut() = id.clone();
                        *this.ui.disc_ye_section_mut() = 0;
                        *this.ui.disc_ye_page_mut() = 0;
                        cx.notify();
                    }));
                rows = rows.child(row);
            }
            if lists.is_empty() {
                rows = rows.child(
                    div()
                        .px(px(13.))
                        .py(px(24.))
                        .font_family("Consolas")
                        .text_size(px(10.))
                        .text_color(p.dim)
                        .child("该语言下暂无原榜"),
                );
            }

            let col = div()
                .relative()
                .overflow_hidden()
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
                .h_full()
                .border_1()
                .border_color(p.line2)
                .when(current, |d| {
                    d.bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(p.accent.opacity(0.06), 0.),
                        gpui::linear_color_stop(p.bg, 0.7),
                    ))
                })
                .when(!current, |d| {
                    d.bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(p.panel, 0.),
                        gpui::linear_color_stop(p.bg, 1.),
                    ))
                })
                .child(
                    div()
                        .h(px(2.))
                        .flex_none()
                        .bg(if current {
                            p.accent
                        } else {
                            p.soft.opacity(0.25)
                        }),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .h(px(42.))
                        .flex_none()
                        .px(px(13.))
                        .border_b_1()
                        .border_color(p.line)
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(25.))
                                .line_height(px(25.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(if current { p.accent } else { p.ink })
                                .child(year.to_string()),
                        )
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(8.5))
                                .text_color(p.dim)
                                .child(format!("{} 份原榜", lists.len())),
                        ),
                )
                .child(rows)
                .child(
                    div()
                        .absolute()
                        .right(px(6.))
                        .bottom(px(-10.))
                        .font_family("Consolas")
                        .text_size(px(64.))
                        .line_height(px(64.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.bright.opacity(0.026))
                        .child(year.to_string()),
                );
            dir = dir.child(col);
        }
        dir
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
        // 封面统一由页面顶部的 `fetch_missing` 排队（固定 6 worker），渲染时不再逐行 ensure_remote。
        let art_key = match show {
            Some(s) => format!("ye-{}", s.id),
            None => format!("ye-{}", entry.name),
        };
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