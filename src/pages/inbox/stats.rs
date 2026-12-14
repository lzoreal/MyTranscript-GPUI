//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, NoteItem, Page, short};
use crate::data::{Episode, clock};
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, IntoElement, div, px, rgba};
use mt_core::time::{fmt_hours, ymd};

impl AppState {
    pub(in crate::pages) fn page_stats(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 官方 renderStats()：三张 .stat → 「听最多的节目」卡 → 「最近 7 天」卡 → 年度回顾
        let now_ms = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        let day_ms: u64 = 86_400_000;
        let today0 = now_ms - (now_ms % day_ms);
        let (cur_year, _, _) = ymd(now_ms);

        // —— 最近 7 天（`for (i = 6; i >= 0; i--)`，label 是周几短名） ——
        let mut days: Vec<(String, u32, u32)> = Vec::new();
        for i in (0..7).rev() {
            let start = today0.saturating_sub(i * day_ms);
            let end = start + day_ms;
            let mut secs = 0u32;
            let mut n = 0u32;
            for (at, sec, _, _) in self.library.listen_log.iter() {
                if *at >= start && *at < end {
                    secs += *sec;
                    n += 1;
                }
            }
            let weekday = (start / day_ms + 4) % 7;
            let label = ["日", "一", "二", "三", "四", "五", "六"][weekday as usize].to_string();
            days.push((label, secs, n));
        }
        let max_day = days.iter().map(|d| d.1).max().unwrap_or(0).max(1) as f32;

        // —— 逐集累计（听最多 / 听完 / 年度都从这一份派生） ——
        use std::collections::HashMap;
        let mut ep_secs: HashMap<String, u32> = HashMap::new();
        for (_, sec, _, id) in self.library.listen_log.iter() {
            *ep_secs.entry(id.clone()).or_insert(0) += *sec;
        }
        let listened_eps = ep_secs.len();
        let dur_of = |id: &str| -> u32 {
            self.library
                .episodes
                .iter()
                .find(|e| e.id == id)
                .map(|e| e.seconds as u32)
                .unwrap_or(0)
        };
        let finished = ep_secs
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                d > 0 && **sec >= d / 100 * 95
            })
            .count();
        let total_sec: u32 = self.library.listen_log.iter().map(|(_, s, _, _)| *s).sum();

        let head = ui::page_head(
            p,
            "LISTENING STATS",
            "统计与年度回顾",
            "根据本机播放位置和已听记录估算，换设备不会自动合并。",
            div(),
        );

        let kvs = div()
            .flex()
            .items_stretch()
            .gap(px(0.))
            .mb(px(16.))
            .child(ui::kv_card(
                p,
                "累计收听",
                &format!("{:.1} 小时", total_sec as f32 / 3600.),
                "按播放位置估算",
            ))
            .child(ui::kv_card(
                p,
                "听过的单集",
                &listened_eps.to_string(),
                "有播放记录",
            ))
            .child(ui::kv_card(p, "听完", &finished.to_string(), "接近结尾"));

        // —— 卡一：听最多的节目 ——
        let mut by_show: HashMap<String, (u32, u32)> = HashMap::new();
        for (_, sec, slug, _) in self.library.listen_log.iter() {
            let e = by_show.entry(slug.clone()).or_insert((0, 0));
            e.0 += *sec;
            e.1 += 1;
        }
        let mut top: Vec<(String, u32, u32)> = by_show
            .into_iter()
            .map(|(k, (sec, n))| (k, sec, n))
            .collect();
        top.sort_by(|a, b| b.1.cmp(&a.1));
        let top: Vec<(String, u32, u32)> = top.into_iter().take(6).collect();
        let max_sec = top.first().map(|t| t.1).unwrap_or(0).max(1);
        let shows_card = {
            let mut body = div().flex().flex_col();
            if top.is_empty() {
                body = body.child(empty_card(p, "还没有足够的收听记录。"));
            }
            for (_idx, (slug, sec, n)) in top.iter().enumerate() {
                let name = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom
                            .iter()
                            .find(|c| &c.slug() == slug)
                            .map(|c| c.name.clone())
                    })
                    .unwrap_or_else(|| slug.clone());
                let frac = (*sec as f32 / max_sec as f32).clamp(0.02, 1.);
                body = body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .text_color(p.ink)
                                        .child(short(&name, 40)),
                                )
                                .child(
                                    div().text_size(px(11.)).text_color(p.muted).child(format!(
                                        "{} · {} 集",
                                        fmt_hours(*sec),
                                        n
                                    )),
                                ),
                        )
                        .child(ui::meter(p, frac, 5.)),
                );
            }
            card_shell(p, "听最多的节目", "全部时间").child(body)
        };

        // —— 卡二：最近 7 天 ——
        let mut week_body = div().flex().flex_col();
        for (i, (label, secs, n)) in days.iter().enumerate() {
            let _today = i == 6;
            let label = label.clone();
            let label_for_click = label.clone();
            let secs = *secs;
            let n = *n;
            let frac = if secs > 0 {
                (secs as f32 / max_day).clamp(0.02, 1.)
            } else {
                0.
            };
            let last = i + 1 == days.len();
            let mut row =
                div()
                    .id(format!("day-{}", i))
                    .flex()
                    .flex_col()
                    .py(px(8.))
                    // week-row-border：真壳 `.stat-bar` 行间 0.67px 线，最后一行没有
                    .when(!last, |el| el.border_b_1().border_color(p.line2))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.toast(
                            if secs == 0 {
                                format!("周{} · 这天没有收听记录", label_for_click)
                            } else {
                                format!(
                                    "周{} · 听了 {}（{} 段）",
                                    label_for_click,
                                    fmt_hours(secs),
                                    n
                                )
                            },
                            cx,
                        );
                    }))
                    .child(
                        div()
                            .flex()
                            .items_baseline()
                            .justify_between()
                            .gap(px(12.))
                            .mb(px(9.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .child(format!("周{}", label)),
                            )
                            .child(div().text_size(px(11.)).text_color(p.muted).child(
                                if secs == 0 {
                                    "—".to_string()
                                } else {
                                    format!("{} · {} 集", fmt_hours(secs), n)
                                },
                            )),
                    );
            if secs > 0 {
                row = row.child(ui::meter(p, frac, 5.));
            }
            week_body = week_body.child(row);
        }
        // 标题里的空格在这套 CJK 字体里是 0 宽，三段拼出来才有官方那两处间隙
        let week_title = div()
            .flex()
            .items_baseline()
            .mb(px(13.))
            .font_family(p.font())
            .text_size(px(13.))
            .font_weight(FontWeight::BOLD)
            .child(div().child("最近"))
            .child(div().mx(px(4.)).child("7"))
            .child(div().child("天"));
        let week_card = card_shell(p, "", "")
            .child(week_title)
            .child(week_body)
            .mt(px(15.));

        // —— 年度回顾 ——
        let mut years: Vec<i32> = self
            .library
            .listen_log
            .iter()
            .map(|(at, _, _, _)| ymd(*at).0)
            .collect();
        years.push(cur_year);
        years.sort_unstable();
        years.dedup();
        years.reverse();
        let want = if self.library.echo_year == 0 {
            cur_year
        } else {
            self.library.echo_year as i32
        };
        let want = if years.contains(&want) {
            want
        } else {
            cur_year
        };

        let mut year_sec = 0u32;
        let mut year_count = 0u32;
        let mut months = [0u32; 12];
        let mut by_show_year: HashMap<String, (u32, u32)> = HashMap::new();
        let mut year_eps: HashMap<String, u32> = HashMap::new();
        for (at, sec, slug, id) in self.library.listen_log.iter() {
            let (y, m, _) = ymd(*at);
            if y != want {
                continue;
            }
            year_sec += *sec;
            year_count += 1;
            if (1..=12).contains(&m) {
                months[(m - 1) as usize] += *sec;
            }
            let e = by_show_year.entry(slug.clone()).or_insert((0, 0));
            e.0 += *sec;
            e.1 += 1;
            *year_eps.entry(id.clone()).or_insert(0) += *sec;
        }
        let year_finished = year_eps
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                d > 0 && **sec >= d / 100 * 95
            })
            .count();
        let busiest = months
            .iter()
            .enumerate()
            .max_by_key(|(_, v)| **v)
            .map(|(i, v)| (i + 1, *v))
            .unwrap_or((0, 0));

        let echo_cards = div()
            .flex()
            .items_stretch()
            .gap(px(14.))
            .mb(px(16.))
            .child(ui::kv_card(
                p,
                "这一年听了",
                &fmt_hours(year_sec),
                &format!("{} 集有记录", year_eps.len()),
            ))
            .child(ui::kv_card(
                p,
                "听完",
                &year_finished.to_string(),
                "接近结尾",
            ))
            .child(ui::kv_card(
                p,
                "最忙月份",
                &if year_sec == 0 {
                    "—".to_string()
                } else {
                    format!("{} 月", busiest.0)
                },
                &if year_sec == 0 {
                    String::new()
                } else {
                    fmt_hours(busiest.1)
                },
            ));

        let mut echo_body = div().flex().flex_col();
        if year_eps.is_empty() {
            echo_body = echo_body.child(empty_card(p, "这一年还没有收听记录。"));
        } else {
            let mut tops: Vec<(String, u32, u32)> = by_show_year
                .into_iter()
                .map(|(k, (sec, n))| (k, sec, n))
                .collect();
            tops.sort_by(|a, b| b.1.cmp(&a.1));
            let tops: Vec<(String, u32, u32)> = tops.into_iter().take(5).collect();
            let max_top = tops.first().map(|t| t.1).unwrap_or(1).max(1);
            echo_body = echo_body.child(sub_title(p, "年度最常听", "按累计播放位置"));
            for (i, (slug, sec, n)) in tops.iter().enumerate() {
                let name = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom
                            .iter()
                            .find(|c| &c.slug() == slug)
                            .map(|c| c.name.clone())
                    })
                    .unwrap_or_else(|| slug.clone());
                echo_body = echo_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(
                                    div()
                                        .flex()
                                        .items_baseline()
                                        .text_size(px(12.))
                                        .child(format!("{}.", i + 1))
                                        .child(div().ml(px(4.)).child(short(&name, 40))),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{} · {} 集", fmt_hours(*sec), n)),
                                ),
                        )
                        .child(ui::meter(
                            p,
                            (*sec as f32 / max_top as f32).clamp(0.02, 1.),
                            5.,
                        )),
                );
            }
            let max_month = months.iter().copied().max().unwrap_or(0).max(1);
            echo_body = echo_body.child(div().mt(px(22.)).child(sub_title(
                p,
                "每月收听",
                "按最后播放时间归属",
            )));
            for (i, sec) in months.iter().enumerate() {
                echo_body = echo_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(div().text_size(px(12.)).child(format!("{} 月", i + 1)))
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(fmt_hours(*sec)),
                                ),
                        )
                        .when(*sec > 0, |d| {
                            d.child(ui::meter(
                                p,
                                (*sec as f32 / max_month as f32).clamp(0.02, 1.),
                                5.,
                            ))
                        }),
                );
            }
        }
        let echo_card = card_shell(p, "", "").child(echo_body).mt(px(15.));

        let year_head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .mt(px(28.))
            .mb(px(16.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.accent)
                            .child(ui::tracked("YOUR YEAR IN LISTENING")),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(20.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .child("年度回顾"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("按最后播放时间归属年份；没有记录的月份显示为 —。"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .children(years.iter().map(|y| {
                        let y = *y;
                        let on = y == want;
                        div()
                            .id(("echo-year", y as usize))
                            .flex()
                            .items_center()
                            .h(px(30.))
                            .px(px(11.))
                            .rounded(if p.sharp { px(0.) } else { px(6.) })
                            .border_1()
                            .border_color(if on { p.ink } else { p.line })
                            .text_size(px(11.5))
                            .text_color(if on { p.ink } else { p.muted })
                            .cursor_pointer()
                            .child(format!("{} 年", y))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.echo_year = y as u32;
                                cx.notify();
                            }))
                    })),
            );

        div()
            .flex()
            .flex_col()
            // 官方 console：`.page{padding:26px 26px 46px}`
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(kvs)
            .child(shows_card)
            .child(week_card)
            .child(year_head)
            .child(echo_cards)
            .child(echo_card)
    }

    // —— 收藏 ——
}
