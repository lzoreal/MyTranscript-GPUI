//! 发现页 · 年度榜单（原文榜单档案）。
//!
//! 数据来自 `data/year-end-lists.json`（GitHub Pages 主源 + 内置兜底）。
//! 只按原文形态展示：保留原榜标题、分区、名次 / 不排名 / 字母序与覆盖口径；
//! 不把多份榜单压成聚合总榜，也不改写原榜写法。能解析到可用 feed 的行复用
//! `subscribe_feed`，其余保留只读并按 feedStatus 标注精确状态；作品型条目显示作品类型。
//!
//! 全主题共用同一套「年度档案」展示逻辑：单榜聚焦、左侧纯文字榜单索引（0 封面）、
//! 只对当前页最多 10 条排队封面、长榜分页；「全部」进入按年份分列的纯文字目录。
//! 各主题只通过 Palette token 决定材质、圆角、字体与强调色，不另起一套结构。

use super::super::*;
use crate::app::{AppState, Sheet};
use crate::state::ui::{PodcastPreview, PodcastPreviewStatus};
use crate::theme::{Pack, Palette};
use crate::ui;
use gpui::{Div, FontWeight, div, px};
use mt_core::year_end::{Archive, ArchiveShow, YearList, is_subscribable, source_type_label};

impl AppState {
    /// 自定义主题（液态玻璃 / glass2 / 极简放大 / 单色终端）没有发现页标签条，
    /// 年度榜单作为独立档案卡接在「本站目录」之后。
    pub(in crate::pages) fn year_end_card(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let body = self.year_end_body(p, cx);
        let d = div().flex().flex_col().overflow_hidden().child(body);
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

    /// 年度档案内容：所有主题共用。
    pub(in crate::pages) fn year_end_body(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        self.year_end_archive(p, cx)
    }

    /// 年度档案：单榜聚焦 + 纯文字榜单索引 + 每页 10 条封面懒加载；
    /// 「全部」是按年份分列的纯文字目录（封面数为 0）。
    fn year_end_archive(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let archive = crate::data::year_end();
        if archive.lists.is_empty() {
            return div()
                .flex()
                .flex_1()
                .w_full()
                .h(px((self.ui.page_h() - 300.).clamp(320., 760.)))
                .items_center()
                .justify_center()
                .font_family(ye_meta_font(p))
                .text_size(crate::ui::fs(11.))
                .text_color(p.dim)
                .child("正在同步年度榜单…");
        }
        let years = archive.years();
        let lang = self.ui.disc_ye_lang().to_string();
        let source = self.ui.disc_ye_source().to_string();
        let raw_subject = self.ui.disc_ye_subject().to_string();
        let subject = if raw_subject.is_empty() {
            "show".to_string()
        } else {
            raw_subject
        };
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
            .filter(|l| {
                l.subject == subject
                    && (lang.is_empty() || l.language == lang)
                    && (source.is_empty() || l.source_type == source)
            })
            .count();

        let embedded = ye_embedded(p);
        let stage_h = if embedded {
            (self.ui.page_h() - 300.).clamp(520., 760.)
        } else {
            (self.ui.page_h() - 414.).clamp(410., 760.)
        };
        let stage_content = if all_years {
            self.ye_directory(p, &archive, &years, &lang, &source, &subject, cx)
        } else {
            let rail: Vec<&YearList> = archive
                .lists
                .iter()
                .filter(|l| {
                    l.year == current_year
                        && l.subject == subject
                        && (lang.is_empty() || l.language == lang)
                        && (source.is_empty() || l.source_type == source)
                })
                .collect();
            if rail.is_empty() {
                div()
                    .flex()
                    .flex_1()
                    .h_full()
                    .items_center()
                    .justify_center()
                    .font_family(ye_meta_font(p))
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.dim)
                    .child("该筛选下暂无原榜")
            } else {
                let stored = self.ui.disc_ye_list().to_string();
                let sel_idx = rail.iter().position(|l| l.id == stored).unwrap_or(0);
                let list: &YearList = rail[sel_idx];
                let sections = &list.sections;
                if sections.is_empty() {
                    div()
                        .flex()
                        .flex_1()
                        .items_center()
                        .justify_center()
                        .child("暂无榜单内容")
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

        let surv = p.pack == Pack::Surveillance;
        let stage = {
            let s = div()
                .flex()
                .w_full()
                .h(px(stage_h))
                .overflow_hidden()
                .bg(if embedded { p.panel2 } else { p.bg })
                .child(stage_content);
            if surv {
                s.border_1().border_t_0().border_color(p.line)
            } else {
                s.border_t_1().border_color(p.line)
            }
        };
        let content = div()
            .flex()
            .flex_col()
            .w_full()
            .child(self.ye_masthead(p, &archive, &years))
            .child(self.ye_yearbar(
                p,
                &archive,
                &years,
                all_years,
                current_year,
                &lang,
                &source,
                &subject,
                filtered_total,
                cx,
            ))
            .child(stage);

        let mut outer = div().flex().flex_col().w_full();
        if !embedded {
            outer = outer.px(px(22.)).pt(px(6.)).pb(px(10.));
        }
        if surv || embedded {
            outer.child(content)
        } else {
            outer.child(
                div()
                    .flex()
                    .flex_col()
                    .w_full()
                    .border_1()
                    .border_color(p.line)
                    .rounded(px(ye_frame_radius(p)))
                    .overflow_hidden()
                    .bg(p.bg)
                    .child(content),
            )
        }
    }

    /// 报头：年份范围 + 档案数字（原榜 / 节目 / 提及）。
    fn ye_masthead(&self, p: &Palette, archive: &Archive, years: &[i32]) -> Div {
        use crate::theme::tokens::{fixed_rgba_3e1613ff, fixed_rgba_5c2a24ff, fixed_rgba_28100eff};

        let surv = p.pack == Pack::Surveillance;
        let meta_font = ye_meta_font(p);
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
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(21.))
                        .line_height(crate::ui::fs(23.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.bright)
                        .child(value),
                )
                .child(
                    div()
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(8.5))
                        .line_height(crate::ui::fs(11.))
                        .text_color(p.bright.opacity(0.68))
                        .child(label.to_string()),
                )
        };
        let mut mast = div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(76.))
            .px(px(22.));
        if surv {
            mast = mast
                .border_1()
                .border_color(fixed_rgba_5c2a24ff())
                .bg(gpui::linear_gradient(
                    100.,
                    gpui::linear_color_stop(fixed_rgba_3e1613ff(), 0.),
                    gpui::linear_color_stop(fixed_rgba_28100eff(), 1.),
                ));
        } else {
            mast = mast
                .border_b_1()
                .border_color(p.line)
                .bg(gpui::linear_gradient(
                    100.,
                    gpui::linear_color_stop(
                        p.accent.opacity(if p.dark { 0.16 } else { 0.085 }),
                        0.,
                    ),
                    gpui::linear_color_stop(p.accent.opacity(0.0), 1.),
                ));
        }
        mast.child(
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
                        .when(!p.sharp, |d| d.rounded(px(4.)))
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
                                .font_family(meta_font)
                                .text_size(crate::ui::fs(8.5))
                                .line_height(crate::ui::fs(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.bright.opacity(0.72))
                                .child(format!("ANNUAL ARCHIVE · {range}")),
                        )
                        .child(
                            div()
                                .font_family(p.font())
                                .text_size(crate::ui::fs(23.))
                                .line_height(crate::ui::fs(25.))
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
        source: &str,
        subject: &str,
        filtered_total: usize,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let surv = p.pack == Pack::Surveillance;
        let meta_font = ye_meta_font(p);
        let rad = ye_rad(p, 5.);
        let label = |text: &str| {
            div()
                .font_family(meta_font)
                .text_size(crate::ui::fs(8.5))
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
            .bg(p.nav);
        if surv {
            bar = bar.border_1().border_t_0().border_color(p.line);
        }
        bar = bar.child(label("年份"));

        let mut all_tab = div()
            .id("ye-year-all")
            .flex()
            .items_center()
            .gap(px(4.))
            .h(px(24.))
            .px(px(9.))
            .rounded(px(rad))
            .cursor_pointer()
            .text_size(crate::ui::fs(11.))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(if all_years { p.on_accent } else { p.soft })
            .when(all_years, |d| d.bg(p.accent))
            .child("全部")
            .child(
                div()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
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
                .filter(|l| {
                    l.year == y
                        && l.subject == subject
                        && (lang.is_empty() || l.language == lang)
                        && (source.is_empty() || l.source_type == source)
                })
                .count();
            let tab = div()
                .id(format!("ye-year-{y}"))
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(24.))
                .px(px(9.))
                .rounded(px(rad))
                .cursor_pointer()
                .text_size(crate::ui::fs(11.))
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
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(9.))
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

        // 来源类型筛选：只列出当前数据里出现的类型，顺序固定。
        let types: Vec<(&str, &str)> = [
            "editorial",
            "platform_chart",
            "audience_metric",
            "audience_choice",
            "industry_award",
            "genre_selection",
        ]
        .into_iter()
        .filter(|v| archive.lists.iter().any(|l| l.source_type == *v))
        .map(|v| (v, source_type_label(v)))
        .collect();
        if !types.is_empty() {
            bar = bar
                .child(div().w(px(1.)).h(px(12.)).bg(p.line).mx(px(6.)))
                .child(label("类型"));
            for (value, text) in std::iter::once(("", "全部")).chain(types) {
                let active = source == value;
                let value_owned = value.to_string();
                let type_tab = div()
                    .id(format!("ye-type-{value}"))
                    .flex()
                    .items_center()
                    .h(px(24.))
                    .px(px(6.))
                    .cursor_pointer()
                    .text_size(crate::ui::fs(10.5))
                    .font_weight(if active {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(if active { p.accent } else { p.muted })
                    .whitespace_nowrap()
                    .when(active, |d| d.border_b_2().border_color(p.accent))
                    .child(text)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let next = value_owned.clone();
                        let cur_list = this.ui.disc_ye_list().to_string();
                        let all_flag = this.ui.disc_ye_all();
                        let raw_year = this.ui.disc_ye_year();
                        let check_year = if all_flag { 0 } else { raw_year };
                        let cur_lang = this.ui.disc_ye_lang().to_string();
                        let keep_list = crate::data::year_end().lists.iter().any(|l| {
                            l.id == cur_list
                                && (next.is_empty() || l.source_type == next)
                                && (cur_lang.is_empty() || l.language == cur_lang)
                                && (all_flag || l.year == check_year)
                        });
                        *this.ui.disc_ye_source_mut() = next;
                        if !keep_list && !all_flag {
                            this.ui.disc_ye_list_mut().clear();
                        }
                        *this.ui.disc_ye_section_mut() = 0;
                        *this.ui.disc_ye_page_mut() = 0;
                        cx.notify();
                    }));
                bar = bar.child(type_tab);
            }
        }

        // 对象筛选：单集榜 / 频道榜不与节目榜混排；默认只看节目。
        let subjects: Vec<(&str, &str)> =
            [("show", "节目"), ("episode", "单集"), ("channel", "频道")]
                .into_iter()
                .filter(|(value, _)| {
                    *value == "show" || archive.lists.iter().any(|l| l.subject == *value)
                })
                .collect();
        if subjects.len() > 1 {
            bar = bar
                .child(div().w(px(1.)).h(px(12.)).bg(p.line).mx(px(6.)))
                .child(label("对象"));
            for (value, text) in subjects {
                let active = subject == value;
                let value_owned = value.to_string();
                let subject_tab = div()
                    .id(format!("ye-subject-{value}"))
                    .flex()
                    .items_center()
                    .h(px(24.))
                    .px(px(6.))
                    .cursor_pointer()
                    .text_size(crate::ui::fs(10.5))
                    .font_weight(if active {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(if active { p.accent } else { p.muted })
                    .whitespace_nowrap()
                    .when(active, |d| d.border_b_2().border_color(p.accent))
                    .child(text)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let next = value_owned.clone();
                        let cur_list = this.ui.disc_ye_list().to_string();
                        let all_flag = this.ui.disc_ye_all();
                        let raw_year = this.ui.disc_ye_year();
                        let check_year = if all_flag { 0 } else { raw_year };
                        let cur_lang = this.ui.disc_ye_lang().to_string();
                        let cur_source = this.ui.disc_ye_source().to_string();
                        let keep_list = crate::data::year_end().lists.iter().any(|l| {
                            l.id == cur_list
                                && l.subject == next
                                && (cur_lang.is_empty() || l.language == cur_lang)
                                && (cur_source.is_empty() || l.source_type == cur_source)
                                && (all_flag || l.year == check_year)
                        });
                        *this.ui.disc_ye_subject_mut() = next;
                        if !keep_list && !all_flag {
                            this.ui.disc_ye_list_mut().clear();
                        }
                        *this.ui.disc_ye_section_mut() = 0;
                        *this.ui.disc_ye_page_mut() = 0;
                        cx.notify();
                    }));
                bar = bar.child(subject_tab);
            }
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
                .text_size(crate::ui::fs(10.5))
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
                    let cur_source = this.ui.disc_ye_source().to_string();
                    let keep_list = crate::data::year_end().lists.iter().any(|l| {
                        l.id == cur_list
                            && (next.is_empty() || l.language == next)
                            && (cur_source.is_empty() || l.source_type == cur_source)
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

    /// 左侧纯文字榜单索引（0 封面）：当前年份的原榜 + 固定底部「查看全部」入口。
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
        let meta_font = ye_meta_font(p);
        let rad = ye_rad(p, 8.);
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
                .rounded(px(rad))
                .overflow_hidden()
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
                                .font_family(meta_font)
                                .text_size(crate::ui::fs(9.))
                                .line_height(crate::ui::fs(12.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(if active {
                                    p.accent
                                } else {
                                    p.accent.opacity(0.62)
                                })
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .text_ellipsis()
                                .child(l.outlet.to_uppercase()),
                        )
                        .child(
                            div()
                                .flex_none()
                                .font_family(meta_font)
                                .text_size(crate::ui::fs(8.5))
                                .text_color(p.dim)
                                .child(format!("{} 条", l.entry_count())),
                        ),
                )
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(crate::ui::fs(12.5))
                        .line_height(crate::ui::fs(16.))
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
            .mt(px(6.))
            .pt(px(7.))
            .px(px(6.))
            .border_t_1()
            .border_color(p.line2)
            .cursor_pointer()
            .text_size(crate::ui::fs(10.5))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(p.accent)
            .child(motion.hover_wash(foot_key.clone(), p.accent.opacity(0.06).into(), px(0.)))
            .child(format!("查看全部 {all_count} 份原榜"))
            .child(
                div()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(11.))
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

        let mut col = div()
            .flex()
            .flex_col()
            .flex_none()
            .w(px(258.))
            .h_full()
            .pt(px(11.))
            .px(px(10.))
            .pb(px(9.))
            .border_r_1()
            .border_color(p.line);
        if ye_embedded(p) {
            col = col.bg(gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(p.panel, 0.),
                gpui::linear_color_stop(p.panel2, 1.),
            ));
        } else {
            col = col.bg(gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(p.panel, 0.),
                gpui::linear_color_stop(p.bg, 1.),
            ));
        }
        col.child(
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
                        .text_size(crate::ui::fs(11.5))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child(format!("{year} 年度原榜")),
                )
                .child(
                    div()
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(9.))
                        .text_color(p.dim)
                        .child(format!("{} 份", rail.len())),
                ),
        )
        .child(list)
        .child(foot)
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
        let meta_font = ye_meta_font(p);
        let rad = ye_rad(p, 5.);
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
                .rounded(px(rad))
                .border_1()
                .border_color(p.line)
                .bg(p.bright.opacity(0.025))
                .font_family(meta_font)
                .text_size(crate::ui::fs(12.))
                .text_color(p.soft)
                .child("‹");
            if let Some(id) = prev_id {
                b = b
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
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
                .rounded(px(rad))
                .border_1()
                .border_color(p.line)
                .bg(p.bright.opacity(0.025))
                .font_family(meta_font)
                .text_size(crate::ui::fs(12.))
                .text_color(p.soft)
                .child("›");
            if let Some(id) = next_id {
                b = b
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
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
            .min_w(px(0.))
            .overflow_hidden()
            .child(
                div()
                    .flex_none()
                    .max_w(px(190.))
                    .overflow_hidden()
                    .text_ellipsis()
                    .whitespace_nowrap()
                    .flex()
                    .items_center()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .line_height(crate::ui::fs(12.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.on_accent)
                    .bg(p.accent)
                    .px(px(6.))
                    .py(px(2.))
                    .child(list.outlet.to_uppercase()),
            )
            .child(
                div()
                    .flex_none()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.5))
                    .text_color(p.accent.opacity(0.84))
                    .child(list.year.to_string()),
            )
            .child(
                div()
                    .flex_none()
                    .w(px(1.))
                    .h(px(9.))
                    .bg(p.soft.opacity(0.25)),
            )
            .child(
                div()
                    .flex_none()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(p.muted)
                    .whitespace_nowrap()
                    .child(format!(
                        "{} · {} · {}{} · ",
                        list.language_label(),
                        list.source_type_label(),
                        list.kind_label(),
                        if list.is_show_list() {
                            String::new()
                        } else {
                            format!(" · {}", list.subject_label())
                        }
                    )),
            )
            .child(
                div()
                    .flex_none()
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(if partial { p.accent } else { p.muted })
                    .whitespace_nowrap()
                    .child(format!("收录 {collected} / {total_cov}")),
            );
        if !domain.is_empty() {
            meta_row = meta_row.child(
                div()
                    .flex_none()
                    .ml(px(3.))
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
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
                    .text_size(crate::ui::fs(24.))
                    .line_height(crate::ui::fs(28.))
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
                            .font_family(meta_font)
                            .text_size(crate::ui::fs(9.5))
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
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(72.))
                    .line_height(crate::ui::fs(72.))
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
            .pl(px(20.));
        if !ye_embedded(p) {
            focus = focus.bg(p.bg);
        }
        focus = focus.child(head);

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
                    .text_size(crate::ui::fs(11.))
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
                            .font_family(meta_font)
                            .text_size(crate::ui::fs(8.5))
                            .font_weight(FontWeight::NORMAL)
                            .text_color(if active { p.accent.opacity(0.8) } else { p.dim })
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
            .id(format!(
                "ye-cards-{}-{}-{}-{}",
                list.id, sec_idx, page, start
            ))
            .flex()
            .flex_col()
            .gap(px(5.))
            .flex_1()
            .min_h(px(0.))
            .overflow_y_scroll();
        let mut i = 0;
        while i < page_entries.len() {
            let mut row = div()
                .flex()
                .items_stretch()
                .gap(px(8.))
                .w_full()
                .flex_none();
            for off in 0..2 {
                if let Some(entry) = page_entries.get(i + off) {
                    let global_idx = start + i + off;
                    let top = sec_idx == 0 && global_idx == 0;
                    let show = show_map.get(entry.show_id.as_str()).copied();
                    row = row.child(
                        self.ye_card(p, list, section, sec_idx, entry, show, global_idx, top, cx),
                    );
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
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(9.))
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
                    .rounded(px(ye_rad(p, 4.)))
                    .border_1()
                    .border_color(if active { p.accent } else { p.line })
                    .bg(if active {
                        p.accent
                    } else {
                        p.bright.opacity(0.02)
                    })
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(if active { p.on_accent } else { p.soft })
                    .font_weight(if active {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .child(label);
                if let Some(pg) = target {
                    let li = li.clone();
                    b = b
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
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

    /// 单张紧凑排名卡（68px 高、49px 封面、双列）：名次 + 标题资料 + 订阅。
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
        use crate::theme::tokens::{fixed_rgba_ffffffb8, fixed_rgba_ffffffe6, white_17};
        let meta_font = ye_meta_font(p);
        let rad = ye_rad(p, 8.);
        let small_rad = ye_rad(p, 5.);
        let feed = show.and_then(|s| s.feed_url.clone()).unwrap_or_default();
        let art_key = match show {
            Some(s) => format!("ye-{}", s.id),
            None => format!("ye-{}", entry.name),
        };
        let can_sub = show.is_some_and(is_subscribable);
        let on = !feed.is_empty()
            && (self
                .library
                .custom()
                .iter()
                .any(|c| !c.feed.is_empty() && c.feed == feed)
                || self.rt.pending_feeds().iter().any(|u| u == &feed)
                || self.rt.feed_waiting().as_deref() == Some(feed.as_str()));

        let is_piece = entry.is_piece();
        let meta = if !list.is_show_list() {
            if entry.subtitle.trim().is_empty() {
                list.subject_label().to_string()
            } else {
                entry.subtitle.clone()
            }
        } else if is_piece {
            let sub = entry.subtitle.trim();
            if sub.is_empty() {
                "未关联节目档案".to_string()
            } else {
                format!("未关联节目档案 · {sub}")
            }
        } else {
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
            if meta_parts.is_empty() {
                if show.is_some() {
                    "暂无节目资料".to_string()
                } else {
                    "未关联节目档案".to_string()
                }
            } else {
                meta_parts.join(" · ")
            }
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
        } else if p.pack == Pack::Glass2 {
            fixed_rgba_ffffffb8()
        } else {
            p.line2
        };
        let bg = if top {
            gpui::linear_gradient(
                100.,
                gpui::linear_color_stop(p.accent.opacity(0.14), 0.),
                gpui::linear_color_stop(p.accent.opacity(0.025), 1.),
            )
        } else if p.pack == Pack::Glass2 {
            gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(fixed_rgba_ffffffe6(), 0.),
                gpui::linear_color_stop(fixed_rgba_ffffffb8(), 1.),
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
            .rounded(px(rad))
            .overflow_hidden()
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
                    .font_family(if numeric { meta_font } else { p.font() })
                    .text_size(crate::ui::fs(if numeric { 19. } else { 16. }))
                    .line_height(crate::ui::fs(22.))
                    .font_weight(if numeric {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(rank_color)
                    .child(label),
            )
            .child(
                ui::cover(
                    self.rt.art(),
                    ui::initial_of(&entry.name),
                    49.,
                    &art_key,
                    0.,
                )
                .border_1()
                .border_color(if p.dark { white_17() } else { p.line }),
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
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(16.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(if top { p.bright } else { p.ink })
                            .line_clamp(2)
                            .child(entry.name.clone()),
                    )
                    .child(
                        div()
                            .font_family(meta_font)
                            .text_size(crate::ui::fs(8.5))
                            .line_height(crate::ui::fs(11.))
                            .text_color(p.dim)
                            .whitespace_nowrap()
                            .overflow_hidden()
                            .text_ellipsis()
                            .child(meta),
                    ),
            );

        if !list.is_show_list() {
            let badge = if is_piece {
                entry.entry_type_label()
            } else {
                list.subject_label()
            };
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(23.))
                    .px(px(6.))
                    .rounded(px(small_rad))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(p.dim)
                    .child(badge),
            );
        } else if is_piece {
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(23.))
                    .px(px(6.))
                    .rounded(px(small_rad))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(p.dim)
                    .child(entry.entry_type_label()),
            );
        } else if !can_sub {
            let badge = show.map(|s| s.feed_status_label()).unwrap_or("待匹配");
            card = card.child(
                div()
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(23.))
                    .px(px(6.))
                    .rounded(px(small_rad))
                    .border_1()
                    .border_color(p.line2)
                    .font_family(meta_font)
                    .text_size(crate::ui::fs(9.))
                    .text_color(p.dim)
                    .child(badge),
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
                    .rounded(px(small_rad))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.bright.opacity(0.03))
                    .text_size(crate::ui::fs(10.))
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
                .rounded(px(small_rad))
                .border_1()
                .border_color(p.accent.opacity(0.55))
                .bg(p.accent.opacity(0.08))
                .text_size(crate::ui::fs(10.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.accent)
                .cursor_pointer()
                .child(motion.hover_wash(bkey.clone(), p.accent.opacity(0.14).into(), px(0.)))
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
    #[allow(clippy::too_many_arguments)]
    fn ye_directory(
        &self,
        p: &Palette,
        archive: &Archive,
        years: &[i32],
        lang: &str,
        source: &str,
        subject: &str,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let motion = self.rt.motion();
        let meta_font = ye_meta_font(p);
        let rad = ye_rad(p, 10.);
        let embedded = ye_embedded(p);
        let mut dir = div()
            .flex()
            .items_stretch()
            .gap(px(9.))
            .w_full()
            .h_full()
            .p(px(11.));
        // 只展示当前语言/类型筛选下确实有榜单的年份，避免出现整列空占位。
        let active_years: Vec<i32> = years
            .iter()
            .copied()
            .filter(|&y| {
                archive.lists.iter().any(|l| {
                    l.year == y
                        && l.subject == subject
                        && (lang.is_empty() || l.language == lang)
                        && (source.is_empty() || l.source_type == source)
                })
            })
            .collect();
        let active_years = if active_years.is_empty() {
            years.to_vec()
        } else {
            active_years
        };
        for (yi, &year) in active_years.iter().enumerate() {
            let current = yi == 0;
            let lists: Vec<&YearList> = archive
                .lists
                .iter()
                .filter(|l| {
                    l.year == year
                        && l.subject == subject
                        && (lang.is_empty() || l.language == lang)
                        && (source.is_empty() || l.source_type == source)
                })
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
                                    .font_family(meta_font)
                                    .text_size(crate::ui::fs(8.5))
                                    .line_height(crate::ui::fs(11.))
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
                                    .font_family(meta_font)
                                    .text_size(crate::ui::fs(8.))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} 条 · {}",
                                        l.entry_count(),
                                        l.language_label()
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(16.))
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
                                    .font_family(meta_font)
                                    .text_size(crate::ui::fs(8.))
                                    .text_color(if partial { p.accent } else { p.dim })
                                    .child(format!(
                                        "{} · {}{} · {sub}",
                                        l.source_type_label(),
                                        l.kind_label(),
                                        if l.is_show_list() {
                                            String::new()
                                        } else {
                                            format!(" · {}", l.subject_label())
                                        }
                                    )),
                            )
                            .child(
                                div()
                                    .font_family(meta_font)
                                    .text_size(crate::ui::fs(10.))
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
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(10.))
                        .text_color(p.dim)
                        .child("该筛选下暂无原榜"),
                );
            }

            let end_bg = if embedded { p.panel2 } else { p.bg };
            let col = div()
                .relative()
                .overflow_hidden()
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
                .h_full()
                .rounded(px(rad))
                .border_1()
                .border_color(p.line2)
                .when(current, |d| {
                    d.bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(p.accent.opacity(0.06), 0.),
                        gpui::linear_color_stop(end_bg, 0.7),
                    ))
                })
                .when(!current, |d| {
                    d.bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(p.panel, 0.),
                        gpui::linear_color_stop(end_bg, 1.),
                    ))
                })
                .child(div().h(px(2.)).flex_none().bg(if current {
                    p.accent
                } else {
                    p.soft.opacity(0.25)
                }))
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
                                .font_family(meta_font)
                                .text_size(crate::ui::fs(25.))
                                .line_height(crate::ui::fs(25.))
                                .font_weight(FontWeight::EXTRA_BOLD)
                                .text_color(if current { p.accent } else { p.ink })
                                .child(year.to_string()),
                        )
                        .child(
                            div()
                                .font_family(meta_font)
                                .text_size(crate::ui::fs(8.5))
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
                        .font_family(meta_font)
                        .text_size(crate::ui::fs(64.))
                        .line_height(crate::ui::fs(64.))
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
                if let Some(entry) = section
                    .entries
                    .iter()
                    .find(|e| !e.show_id.is_empty() && e.show_id == show.id)
                {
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
        let has_feed = is_subscribable(show);
        let feed = if has_feed {
            show.feed_url.clone().unwrap_or_default()
        } else {
            String::new()
        };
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
            feed_status: show.effective_feed_status().to_string(),
            feed_status_note: show.feed_status_note.clone(),
        });
        *self.ui.sheet_mut() = Some(Sheet::PodcastDetail);
        if has_feed {
            let tx = self.rt.bus().sender();
            let proxy = self.rt.audio().proxy_setting();
            let key = show.id.clone();
            let feed_url = feed;
            let ok = crate::task::net_pool().submit(move || {
                let res = crate::feed::fetch_feed(&feed_url, &proxy);
                let _ = tx.send(crate::events::AppEvent::PodcastPreview { key, res });
            });
            if !ok && let Some(pv) = self.ui.podcast_detail_mut().as_mut() {
                pv.status = PodcastPreviewStatus::Failed("起后台线程失败，请重试".to_string());
            }
        }
        cx.notify();
    }
}

/// 自定义主题里账号档案嵌在独立卡片中：不再额外包一层边框与内边距。
fn ye_embedded(p: &Palette) -> bool {
    matches!(
        p.pack,
        Pack::LiquidGlass | Pack::Glass2 | Pack::MinimalMaxi | Pack::MonoTech
    )
}

/// 元信息字体：等宽主题延续 Consolas，其余主题跟随各自正文字体。
fn ye_meta_font(p: &Palette) -> &'static str {
    if p.pack.mono() { "Consolas" } else { p.font() }
}

/// 通用圆角：直角主题保持 0，玻璃主题略大，极简放大收敛到小圆角。
fn ye_rad(p: &Palette, base: f32) -> f32 {
    if p.sharp {
        0.
    } else {
        match p.pack {
            Pack::Glass2 => base.max(10.),
            Pack::LiquidGlass => base.max(12.),
            Pack::MinimalMaxi => base.min(4.),
            _ => base,
        }
    }
}

/// 独立档案外框圆角：与各主题卡片语言对齐。
fn ye_frame_radius(p: &Palette) -> f32 {
    match p.pack {
        Pack::Glass2 => 22.,
        Pack::LiquidGlass => 20.,
        Pack::MinimalMaxi => 2.,
        Pack::MonoTech => 0.,
        _ if p.sharp => 0.,
        _ => 13.,
    }
}
