//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};
use mt_core::time::{fmt_hours, ymd};

impl AppState {
    pub(in crate::pages) fn page_stats(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 官方 renderStats()：三张 .stat → 「听最多的节目」卡 → 「最近 7 天」卡 → 年度回顾
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let now_ms = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        let day_ms: u64 = 86_400_000;
        let today0 = now_ms - (now_ms % day_ms);
        let (cur_year, _, _) = ymd(now_ms);

        use std::collections::{HashMap, HashSet};
        // —— 最近 7 天（`for (i = 6; i >= 0; i--)`，label 是周几短名） ——
        // 真壳 readAllProgress() 一集一条记录，`N 集` 按**去重单集数**算；我们的
        // listen_log 是增量流水（同一集可有多行），必须按 ep 去重，不能按行数报「146 集」。
        let mut days: Vec<(String, u32, u32)> = Vec::new();
        for i in (0..7).rev() {
            let start = today0.saturating_sub(i * day_ms);
            let end = start + day_ms;
            let mut secs = 0u32;
            let mut eps: HashSet<&str> = HashSet::new();
            for e in self.library.listen_log().iter() {
                if e.at >= start && e.at < end {
                    secs += e.secs;
                    eps.insert(e.ep.as_str());
                }
            }
            let n = eps.len() as u32;
            let weekday = (start / day_ms + 4) % 7;
            let label = ["日", "一", "二", "三", "四", "五", "六"][weekday as usize].to_string();
            days.push((label, secs, n));
        }
        let max_day = days.iter().map(|d| d.1).max().unwrap_or(0).max(1) as f32;

        let stats_range = self.ui.stats_range();
        let range_days: u64 = match stats_range {
            1 => 7,
            2 => 30,
            _ => 0,
        };
        let cutoff = now_ms.saturating_sub(range_days * day_ms);
        let in_range = |at: u64| range_days == 0 || at >= cutoff;
        // —— 逐集累计（听最多 / 听完 / 年度都从这一份派生） ——
        let mut ep_secs: HashMap<String, u32> = HashMap::new();
        for e in self.library.listen_log().iter().filter(|e| in_range(e.at)) {
            *ep_secs.entry(e.ep.clone()).or_insert(0) += e.secs;
        }
        let listened_eps = ep_secs.len();
        let dur_of = |id: &str| -> u32 {
            self.library
                .episodes()
                .iter()
                .find(|e| e.id == id)
                .map(|e| e.seconds)
                .unwrap_or(0)
        };
        let capped = |id: &str, sec: u32| -> u32 {
            let d = dur_of(id);
            if d > 0 { sec.min(d) } else { sec }
        };
        let finished = ep_secs
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                let v = capped(id, **sec);
                d > 0 && v >= d / 100 * 95
            })
            .count();
        let total_sec: u32 = ep_secs.iter().map(|(id, sec)| capped(id, *sec)).sum();

        let g2 = p.pack == crate::theme::Pack::Glass2;
        let lg = p.pack == crate::theme::Pack::LiquidGlass;
        let mt = p.pack == crate::theme::Pack::MonoTech;
        let mx = p.pack == crate::theme::Pack::MinimalMaxi;
        let head = if mx {
            // 真壳 minimal-maxi 统计页：巨字黑标题 + 红色大写眉标，不走通用 page_head。
            div()
                .flex()
                .flex_col()
                .mt(px(2.))
                .mb(px(10.))
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.accent)
                        .child(ui::tracked("LISTENING STATS")),
                )
                .child(
                    div()
                        .mt(px(6.))
                        .font_family(p.font())
                        .text_size(crate::ui::fs(58.))
                        .line_height(crate::ui::fs(64.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.ink)
                        .child("统计与年度回顾"),
                )
                .child(
                    div()
                        .mt(px(10.))
                        .max_w(px(250.))
                        .text_size(crate::ui::fs(13.))
                        .line_height(crate::ui::fs(20.))
                        .text_color(p.muted)
                        .child(""),
                )
        } else if g2 {
            // 真壳 glass2 `#page-stats .page-head`：整块白玻璃页头（圆角 28、p32），
            // 标题走独立的 clamp(32px, 4.6vw, 56px) / 800，而不是通用 26px。
            div()
                .mt(px(18.))
                .mb(px(18.))
                .py(px(30.))
                .px(px(32.))
                .rounded(px(28.))
                .border_1()
                .border_color(crate::theme::tokens::white_80())
                .bg(gpui::linear_gradient(
                    150.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff9e(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff45(), 1.),
                ))
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.accent)
                        .child(ui::tracked("LISTENING STATS")),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .font_family(p.font())
                        .text_size(crate::ui::fs(56.))
                        .line_height(crate::ui::fs(64.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(crate::theme::tokens::fixed_rgb_16223a())
                        .child("统计与年度回顾"),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .text_size(crate::ui::fs(13.))
                        .line_height(crate::ui::fs(20.))
                        .text_color(p.muted)
                        .child(""),
                )
        } else if lg {
            // 真壳 liquid-glass `#page-stats .page-head`：深色玻璃块（圆角 30、p26/28），
            // 34px 半粗白青标题，副标 56ch 内收。
            div()
                .relative()
                .overflow_hidden()
                .mb(px(18.))
                .px(px(28.))
                .py(px(26.))
                .rounded(px(30.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff29())
                .bg(gpui::linear_gradient(
                    150.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_090f1b6b(), 1.),
                ))
                // 真壳两团 radial：620×220 @ 8% -30% 青、560×200 @ 92% -40% 紫。
                .child(radial_glow(
                    crate::theme::tokens::fixed_rgba_8fe3ff3d(),
                    620.,
                    220.,
                    89.,
                    -42.,
                ))
                .child(radial_glow(
                    crate::theme::tokens::fixed_rgba_c9b4ff38(),
                    560.,
                    200.,
                    1022.,
                    -56.,
                ))
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .font_weight(FontWeight::EXTRA_BOLD)
                        .text_color(p.accent)
                        .child(ui::tracked("LISTENING STATS")),
                )
                .child(div().mt(px(8.)).child(ui::text_gradient(
                    p.font(),
                    "统计与年度回顾",
                    34.,
                    37.4,
                    FontWeight::SEMIBOLD,
                    &[(0., 0xffffff), (0.46, 0xbfe9ff), (1., 0xd9c9ff)],
                )))
                .child(
                    div()
                        .mt(px(8.))
                        .max_w(px(560.))
                        .text_size(crate::ui::fs(12.5))
                        .line_height(crate::ui::fs(20.))
                        .text_color(crate::theme::tokens::fixed_rgb_a3b8d5())
                        .child(""),
                )
        } else {
            ui::page_head(p, "LISTENING STATS", "统计与年度回顾", "", div())
                .when(mt, |d| {
                    d.mt(px(14.))
                        .mb(px(16.))
                        .px(px(20.))
                        .py(px(4.))
                        .border_1()
                        .border_color(p.line)
                        .bg(p.nav)
                })
                .when(surv, |d| {
                    d.mt(px(14.))
                        .mb(px(16.))
                        .px(px(20.))
                        .py(px(18.))
                        .border_1()
                        .border_color(crate::theme::tokens::fixed_rgba_334039ff())
                        .bg(crate::theme::tokens::fixed_rgba_0b100eff())
                })
        };
        let mut range_bar = div().flex().items_center().gap(px(8.)).mb(px(14.));
        for (v, label) in [(0u8, "全部时间"), (1, "近 7 天"), (2, "近 30 天")] {
            let on = stats_range == v;
            range_bar = range_bar.child(
                ui::chip(self.rt.motion(), p, label, on)
                    .id(("stats-range", v as usize))
                    .h(px(30.))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.stats_range_mut() = v;
                        cx.notify();
                    })),
            );
        }

        let v_total = format!("{:.1} 小时", total_sec as f32 / 3600.);
        let v_eps = listened_eps.to_string();
        let v_fin = finished.to_string();
        let kvs = if mx {
            // 真壳 minimal-maxi `.stat`：无卡片，顶部 1px 黑线，三列细体巨数。
            let col = |label: &str, value: &str, sub: &str| {
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child(label.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(10.))
                            .font_family(p.font())
                            .text_size(crate::ui::fs(62.))
                            .line_height(crate::ui::fs(68.))
                            .font_weight(FontWeight::LIGHT)
                            .text_color(p.ink)
                            .child(value.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child(sub.to_string()),
                    )
            };
            div()
                .flex()
                .items_stretch()
                .border_t_1()
                .border_color(p.ink)
                .pt(px(20.))
                .pb(px(26.))
                .mb(px(22.))
                .border_b_1()
                .border_color(p.line)
                .child(col("累计收听", &v_total, "按播放位置估算"))
                .child(col("听过的单集", &v_eps, "有播放记录"))
                .child(col("听完", &v_fin, "接近结尾"))
        } else {
            div()
                .flex()
                .items_stretch()
                // AES-01：海报墙下三列读数没有卡片边框，靠 32px 留白分开。
                .gap(if p.pack.poster() { px(32.) } else { px(0.) })
                .mb(px(16.))
                .child(ui::kv_card(p, "累计收听", &v_total, ""))
                .child(ui::kv_card(p, "听过的单集", &v_eps, ""))
                .child(ui::kv_card(p, "听完", &v_fin, ""))
        };

        // —— 卡一：听最多的节目（集数按单集 ID 去重；秒数也按单集时长封顶，
        // 保证三项相加 = 累计收听，不会像早先那样明细加起来超过总数） ——
        let mut ep_show: HashMap<&str, &str> = HashMap::new();
        for row in self.library.listen_log().iter().filter(|e| in_range(e.at)) {
            ep_show.entry(row.ep.as_str()).or_insert(row.show.as_str());
        }
        let mut by_show: HashMap<String, (u32, HashSet<String>)> = HashMap::new();
        for (id, sec) in ep_secs.iter() {
            let show = ep_show.get(id.as_str()).copied().unwrap_or("未知节目");
            let e = by_show
                .entry(show.to_string())
                .or_insert_with(|| (0, HashSet::new()));
            e.0 += capped(id, *sec);
            e.1.insert(id.clone());
        }
        let mut top: Vec<(String, u32, u32)> = by_show
            .into_iter()
            .map(|(k, (sec, eps))| (k, sec, eps.len() as u32))
            .collect();
        top.sort_by_key(|t| std::cmp::Reverse(t.1));
        let top: Vec<(String, u32, u32)> = top.into_iter().take(6).collect();
        let max_sec = top.first().map(|t| t.1).unwrap_or(0).max(1);
        let shows_card = if top.is_empty() && p.pack.poster() {
            poster_empty_state(p, "还没有足够的收听记录。", None, 16.)
        } else {
            let mut body = div().flex().flex_col();
            if top.is_empty() {
                body = body.child(empty_card(p, "还没有足够的收听记录。"));
            }
            for (i, (slug, sec, n)) in top.iter().enumerate() {
                let name = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom()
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
                        .when(lg, |d| {
                            d.px(px(14.))
                                .py(px(11.))
                                .my(px(6.))
                                .rounded(px(16.))
                                .bg(crate::theme::tokens::fixed_rgba_ffffff0b())
                        })
                        .when(!lg, |d| {
                            d.py(px(if surv { 7. } else { 8. }))
                                .when(i + 1 < top.len(), |x| {
                                    x.border_b_1()
                                        .when(surv, |y| y.border_dashed())
                                        .border_color(p.line)
                                })
                        })
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(if surv { 4. } else { 6. }))
                                .child(
                                    div()
                                        .when(surv, |d| d.font_family("Consolas"))
                                        .text_size(crate::ui::fs(if lg {
                                            12.5
                                        } else if surv {
                                            11.
                                        } else {
                                            12.5
                                        }))
                                        .text_color(if lg {
                                            crate::theme::tokens::fixed_rgb_e6efff()
                                        } else {
                                            p.ink
                                        })
                                        .child(short(&name, 40)),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(crate::ui::fs(11.))
                                        .line_height(crate::ui::fs(11.))
                                        .text_color(p.muted)
                                        .child(format!("{} · {} 集", fmt_hours(*sec), n)),
                                ),
                        )
                        .child(ui::meter(
                            p,
                            frac,
                            if surv {
                                4.
                            } else if mx {
                                2.
                            } else if lg {
                                8.
                            } else {
                                5.
                            },
                        )),
                );
            }
            let small = match stats_range {
                1 => "近 7 天",
                2 => "近 30 天",
                _ => "全部时间",
            };
            if mx {
                div()
                    .flex()
                    .flex_col()
                    .mb(px(20.))
                    .child(
                        div()
                            .flex()
                            .items_baseline()
                            .justify_between()
                            .mb(px(12.))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(15.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.ink)
                                    .child("听最多的节目"),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child(small),
                            ),
                    )
                    .child(body)
            } else if lg {
                div()
                    .flex()
                    .flex_col()
                    .px(px(22.))
                    .py(px(20.))
                    .rounded(px(26.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                    .bg(gpui::linear_gradient(
                        155.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                    ))
                    .child(
                        div()
                            .flex()
                            .items_baseline()
                            .justify_between()
                            .pb(px(10.))
                            .mb(px(4.))
                            .border_b_1()
                            .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                            .child(
                                div()
                                    .text_size(crate::ui::fs(15.))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(crate::theme::tokens::fixed_rgb_eef7ff())
                                    .child("听最多的节目"),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(crate::theme::tokens::fixed_rgb_8ea6c6())
                                    .child(small),
                            ),
                    )
                    .child(body)
            } else {
                card_shell(p, "听最多的节目", small).child(body)
            }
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
            let mut row = div()
                .id(format!("day-{}", i))
                .flex()
                .flex_col()
                .when(lg, |d| {
                    d.px(px(14.))
                        .py(px(8.))
                        .my(px(3.))
                        .rounded(px(16.))
                        .bg(crate::theme::tokens::fixed_rgba_ffffff0b())
                })
                .when(!lg, |d| {
                    d.py(px(if surv { 7. } else { 8. }))
                        // week-row-border：真壳 `.stat-bar` 行间点线，最后一行没有
                        .when(!last, |el| {
                            el.border_b_1()
                                .when(surv, |x| x.border_dashed())
                                .border_color(if surv { p.line } else { p.line2 })
                        })
                })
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
                                .when(surv, |d| d.font_family("Consolas"))
                                .text_size(crate::ui::fs(if surv { 11. } else { 12.5 }))
                                .text_color(p.ink)
                                .child(format!("周{}", label)),
                        )
                        .child(
                            div()
                                .when(surv, |d| d.font_family("Consolas"))
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.muted)
                                .child(if secs == 0 {
                                    "—".to_string()
                                } else {
                                    format!("{} · {} 集", fmt_hours(secs), n)
                                }),
                        ),
                );
            let week_row = row;
            if secs > 0 {
                row = week_row.child(ui::meter(
                    p,
                    frac,
                    if surv {
                        4.
                    } else if mx {
                        2.
                    } else if lg {
                        8.
                    } else {
                        5.
                    },
                ));
            } else {
                row = week_row;
            }
            week_body = week_body.child(row);
        }
        let week_card = if mx {
            div()
                .flex()
                .flex_col()
                .mt(px(18.))
                .mb(px(18.))
                .pt(px(18.))
                .border_t_1()
                .border_color(p.line)
                .child(
                    div()
                        .text_size(crate::ui::fs(15.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .mb(px(10.))
                        .child("最近 7 天"),
                )
                .child(week_body)
        } else if lg {
            div()
                .flex()
                .flex_col()
                .mt(px(15.))
                .px(px(22.))
                .py(px(20.))
                .rounded(px(26.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                .bg(gpui::linear_gradient(
                    155.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                ))
                .child(
                    div()
                        .flex()
                        .items_baseline()
                        .justify_between()
                        .pb(px(10.))
                        .mb(px(4.))
                        .border_b_1()
                        .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                        .child(
                            div()
                                .text_size(crate::ui::fs(15.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(crate::theme::tokens::fixed_rgb_eef7ff())
                                .child("最近 7 天"),
                        )
                        .child(
                            div()
                                .text_size(crate::ui::fs(11.))
                                .text_color(crate::theme::tokens::fixed_rgb_8ea6c6())
                                .child("点一天看明细"),
                        ),
                )
                .child(week_body)
        } else {
            card_shell(p, "", "")
                .child(sub_title(p, "最近 7 天", ""))
                .child(week_body)
                .mt(px(15.))
        };

        // —— 年度回顾 ——
        let mut years: Vec<i32> = self
            .library
            .listen_log()
            .iter()
            .map(|e| ymd(e.at).0)
            .collect();
        years.push(cur_year);
        years.sort_unstable();
        years.dedup();
        years.reverse();
        let want = if self.library.echo_year() == 0 {
            cur_year
        } else {
            self.library.echo_year() as i32
        };
        let want = if years.contains(&want) {
            want
        } else {
            cur_year
        };

        let mut months = [0u32; 12];
        let mut year_eps: HashMap<String, u32> = HashMap::new();
        // 月度柱状图也按「每集封顶后的年度总秒数」折算：listen_log 是增量流水，
        // 直接累加各行会超过该集真实时长，和上面「听最多的节目」口径对不上。
        let mut month_raw: HashMap<(String, usize), u32> = HashMap::new();
        for row in self.library.listen_log().iter() {
            let (y, m, _) = ymd(row.at);
            if y != want {
                continue;
            }
            if (1..=12).contains(&m) {
                *month_raw
                    .entry((row.ep.clone(), (m - 1) as usize))
                    .or_insert(0) += row.secs;
            }
            *year_eps.entry(row.ep.clone()).or_insert(0) += row.secs;
        }
        for ((id, mi), raw) in month_raw {
            let total_raw = year_eps.get(&id).copied().unwrap_or(0);
            if total_raw == 0 {
                continue;
            }
            let share =
                (capped(&id, total_raw) as f64 * raw as f64 / total_raw as f64).round() as u32;
            months[mi] += share;
        }
        let year_sec: u32 = year_eps.iter().map(|(id, sec)| capped(id, *sec)).sum();
        let year_finished = year_eps
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                let v = capped(id, **sec);
                d > 0 && v >= d / 100 * 95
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
            .gap(px(if p.pack.poster() { 32. } else { 14. }))
            .mb(px(16.))
            .child(ui::kv_card(p, "这一年听了", &fmt_hours(year_sec), ""))
            .child(ui::kv_card(p, "听完", &year_finished.to_string(), ""))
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
            let mut tops: Vec<(String, u32, u32)> = {
                let mut by: HashMap<String, (u32, HashSet<String>)> = HashMap::new();
                for (id, sec) in year_eps.iter() {
                    let show = ep_show.get(id.as_str()).copied().unwrap_or("未知节目");
                    let e = by
                        .entry(show.to_string())
                        .or_insert_with(|| (0, HashSet::new()));
                    e.0 += capped(id, *sec);
                    e.1.insert(id.clone());
                }
                by.into_iter()
                    .map(|(k, (sec, eps))| (k, sec, eps.len() as u32))
                    .collect()
            };
            tops.sort_by_key(|t| std::cmp::Reverse(t.1));
            let tops: Vec<(String, u32, u32)> = tops.into_iter().take(5).collect();
            let max_top = tops.first().map(|t| t.1).unwrap_or(1).max(1);
            echo_body = echo_body.child(sub_title(p, "年度最常听", "按累计播放位置"));
            for (i, (slug, sec, n)) in tops.iter().enumerate() {
                let name = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom()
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
                                        .text_size(crate::ui::fs(12.))
                                        .child(format!("{}.", i + 1))
                                        .child(div().ml(px(4.)).child(short(&name, 40))),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(crate::ui::fs(10.5))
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
            echo_body = echo_body.child(div().mt(px(22.)).child(sub_title(p, "每月收听", "")));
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
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(12.))
                                        .child(format!("{} 月", i + 1)),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(crate::ui::fs(10.5))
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
        let echo_card = if year_eps.is_empty() && p.pack.poster() {
            poster_empty_state(p, "这一年还没有收听记录。", None, 15.)
        } else {
            card_shell(p, "", "").child(echo_body).mt(px(15.))
        };

        let year_head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .mt(px(30.))
            .pt(px(24.))
            .mb(px(16.))
            .border_t_1()
            .border_color(p.line2)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(
                        div()
                            .mb(px(7.))
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .line_height(crate::ui::fs(15.4))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent_ink)
                            .child(ui::tracked("YOUR YEAR IN LISTENING")),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(20.))
                            .line_height(crate::ui::fs(23.))
                            .font_weight(FontWeight::BOLD)
                            .child("年度回顾"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(20.))
                            .text_color(p.muted)
                            .child(""),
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
                            .text_size(crate::ui::fs(11.5))
                            .text_color(if on { p.ink } else { p.muted })
                            .cursor_pointer()
                            .child(format!("{} 年", y))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                *this.library.echo_year_mut() = y as u32;
                                cx.notify();
                            }))
                    })),
            );

        div()
            .flex()
            .flex_col()
            // console：`.page{padding:26px 26px 46px}` 自己画内距；其余主题的左右内距由
            // page_body 按 `.main` gutter 统一提供（mono-tech / surveillance 已是 20）。
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(range_bar)
            .child(kvs)
            .child(shows_card)
            .child(week_card)
            .child(year_head)
            .child(echo_cards)
            .child(echo_card)
    }

    // —— 收藏 ——
}

/// GPUI 0.3 无径向渐变：用同心椭圆叠出线性 alpha 回落的径向光斑（同 `home/liquid.rs`）。
fn radial_glow(color: gpui::Rgba, rx: f32, ry: f32, cx: f32, cy: f32) -> Div {
    let n = 32usize;
    let mut layer = div().absolute().top_0().left_0().size_full();
    for i in (1..=n).rev() {
        let t = i as f32 / n as f32;
        let a = color.a / (n as f32 - color.a * (n - i) as f32);
        layer = layer.child(
            div()
                .absolute()
                .left(px(cx - rx * t))
                .top(px(cy - ry * t))
                .w(px(rx * t * 2.))
                .h(px(ry * t * 2.))
                .rounded_full()
                .bg(gpui::Rgba { a, ..color }),
        );
    }
    layer
}
