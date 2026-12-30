//! 节目页：页头 + hero + 单集列表 + 资料卡 + 节目级设置卡（对齐真壳 `renderPodcast`）。

use super::super::*;
use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui::{self, SERIF};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_show(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.pack.poster() {
            return self.page_show_poster(p, cx);
        }
        let slug = self.library.show_slug().clone();
        let Some(show) = self.show_by_slug(&slug) else {
            *self.ui.page_mut() = Page::Library;
            return self.page_library(p, cx);
        };
        let builtin = self.library.catalog().shows.iter().any(|s| s.slug == slug);
        let on = self.library.subscribed().contains(&slug);
        let n = self
            .library
            .episodes()
            .iter()
            .filter(|e| e.slug == slug)
            .count();
        let full_loaded = self.rt.show_feeds().contains_key(&slug);
        let feed_loading = self.rt.show_feed_loading().contains(&slug);
        let feed_err = self.rt.show_feed_errors().get(&slug).cloned();
        let total = if full_loaded {
            n as u32
        } else {
            show.episodes.max(n as u32)
        };
        let tab = self.library.show_tab().min(4) as usize;
        let _show_all = self.library.show_all();
        let desc_open = self.library.show_desc();
        let back = self.ui.show_back();
        let back_label = match back {
            Page::Home => "返回首页",
            Page::Search => "返回搜索",
            Page::Discover => "返回发现",
            Page::Radio => "返回电台",
            Page::Modes => "返回收听模式",
            Page::Inbox => "返回收件箱",
            Page::Favorites => "返回收藏",
            _ => "返回播客库",
        };

        // 页头：eyebrow / 大标题 / N 集 + 口径后缀 / 右上返回按钮
        let back_key = format!("nav-back-{back_label}");
        let back_col = self.rt.motion().hover_color(&back_key, p.muted, p.ink);
        let back_btn = self
            .rt
            .motion()
            .hover_fade(&back_key, p.line, p.accent, p.muted, p.ink)(
            div()
                .id("show-back")
                .relative()
                .flex()
                .items_center()
                .gap(px(6.))
                .h(px(if p.pack == crate::theme::Pack::MinimalMaxi {
                    34.
                } else {
                    32.
                }))
                .px(px(if p.pack == crate::theme::Pack::MinimalMaxi {
                    16.
                } else {
                    12.
                }))
                .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                    px(999.)
                } else {
                    p.r(8.)
                })
                .border_1()
                .border_color(if p.pack == crate::theme::Pack::MinimalMaxi {
                    p.ink
                } else {
                    p.line
                })
                .text_size(crate::ui::fs(11.5))
                .font_weight(if p.pack == crate::theme::Pack::MinimalMaxi {
                    FontWeight::BOLD
                } else {
                    FontWeight::NORMAL
                })
                .text_color(if p.pack == crate::theme::Pack::MinimalMaxi {
                    gpui::Hsla::from(p.ink)
                } else {
                    back_col
                })
                .cursor_pointer()
                .child("←")
                .child(back_label)
                .child(self.rt.motion().hover_probe(&back_key, &back_key))
                .on_click(cx.listener(move |this, _, _, cx| this.go(back, cx))),
        );
        let suffix = if builtin {
            " · 双语词级文字稿"
        } else {
            " · 站外节目仅音频"
        };
        let head = ui::page_head(
            p,
            if builtin {
                "BUILT-IN SHOW"
            } else {
                "EXTERNAL FEED"
            },
            &show.name,
            &format!("{total} 集{suffix}"),
            back_btn,
        );

        // 简介：超过 260 字才出展开/收起；展开态不再截断
        let desc_full = show.desc.trim().to_string();
        let long_desc = desc_full.chars().count() > 260;
        let desc_text = if desc_full.is_empty() {
            "这档节目还没有简介。".to_string()
        } else if long_desc && !desc_open {
            // 真壳 `-webkit-line-clamp:3`：交给 GPUI 原生 line_clamp 在第三行末尾补省略号，
            // 不再按固定字数硬切（之前 317 字会在参考仍能排下的地方提前截断）。
            desc_full.split_whitespace().collect::<Vec<_>>().join(" ")
        } else {
            desc_full
        };
        let mut desc_col = div()
            .max_w(px(if p.pack == crate::theme::Pack::Surveillance {
                760.
            } else {
                610.
            }))
            .mb(px(16.))
            .flex()
            .flex_col()
            .items_start()
            .child(
                div()
                    .when(long_desc && !desc_open, |d| d.line_clamp(3))
                    .font_family(
                        if p.pack == crate::theme::Pack::Surveillance || p.pack.island() {
                            p.font()
                        } else {
                            SERIF
                        },
                    )
                    .text_size(crate::ui::fs(13.))
                    .line_height(crate::ui::fs(21.84))
                    .text_color(if p.pack == crate::theme::Pack::Surveillance {
                        p.soft
                    } else {
                        p.muted
                    })
                    .child(desc_text),
            );
        if long_desc {
            let key = "show-desc-toggle";
            let tcol = self.rt.motion().hover_color(key, p.accent_ink, p.accent);
            desc_col = desc_col.child(
                div()
                    .id(key)
                    .relative()
                    .mt(px(8.))
                    .text_size(crate::ui::fs(10.5))
                    .text_color(tcol)
                    .cursor_pointer()
                    .child(if desc_open {
                        "收起简介"
                    } else {
                        "展开简介"
                    })
                    .child(self.rt.motion().hover_probe(key, key))
                    .on_click(cx.listener(|this, _, _, cx| {
                        let v = !this.library.show_desc();
                        *this.library.show_desc_mut() = v;
                        cx.notify();
                    })),
            );
        }

        // 操作：播放最新 + 订阅/退订
        let play_latest = {
            let first = self
                .library
                .episodes()
                .iter()
                .find(|e| e.slug == slug)
                .cloned();
            let m = self.rt.motion();
            ui::pill_button(m, p, "▶ 播放最新", true)
                .id("show-play-latest")
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(ep) = first.clone() {
                        this.play_episode(ep, cx);
                    }
                }))
        };
        let sub_label = match (builtin, on) {
            (true, true) => "✓ 已订阅 · 退订",
            (true, false) => "＋ 订阅",
            (false, true) => "移除订阅",
            (false, false) => "＋ 订阅",
        };
        let sub_btn = {
            let m = self.rt.motion();
            ui::pill_button(m, p, sub_label, !on)
                .id("show-sub")
                .on_click(cx.listener(move |this, _, _, cx| {
                    let s = this.library.show_slug().clone();
                    if this.library.subscribed().contains(&s) {
                        this.library.subscribed_mut().remove(&s);
                    } else {
                        this.library.subscribed_mut().insert(s.clone());
                    }
                    this.save();
                    this.toast(
                        if this.library.subscribed().contains(&s) {
                            "已订阅"
                        } else {
                            "已退订"
                        },
                        cx,
                    );
                    cx.notify();
                }))
        };

        // 按节目绑定主题：在「默认 → 各自定义主题 → 默认」之间循环。
        let bound_theme = self
            .prefs
            .theme_library()
            .spec_for_show(&slug)
            .map(|s| s.name.clone());
        let theme_label = match &bound_theme {
            Some(name) => format!("主题：{name}"),
            None => "主题：默认".to_string(),
        };
        let theme_btn = {
            let m = self.rt.motion();
            ui::pill_button(m, p, &theme_label, bound_theme.is_some())
                .id("show-theme-bind")
                .on_click(cx.listener(|this, _, _, cx| {
                    let show = this.library.show_slug().clone();
                    let lib = this.prefs.theme_library();
                    let current = lib.binding_for_show(&show).map(str::to_string);
                    let ids: Vec<String> = lib.themes.iter().map(|t| t.id.clone()).collect();
                    let next = match current.as_deref().and_then(|cur| {
                        ids.iter().position(|id| id == cur).map(|i| {
                            if i + 1 < ids.len() {
                                ids[i + 1].clone()
                            } else {
                                String::new()
                            }
                        })
                    }) {
                        Some(id) => id,
                        None if !ids.is_empty() => ids[0].clone(),
                        None => String::new(),
                    };
                    let lib = this.prefs.theme_library_mut();
                    let ok = lib.bind_show(&show, &next);
                    if ok {
                        let label = lib
                            .spec_for_show(&show)
                            .map(|s| s.name.clone())
                            .unwrap_or_else(|| "默认".to_string());
                        this.save();
                        this.toast(format!("已绑定主题：{label}"), cx);
                    }
                    cx.notify();
                }))
        };
        let hero_actions = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .child(play_latest)
            .child(sub_btn)
            .child(theme_btn);

        // Hero 三列：封面 150 + meta（无分类尾巴）+ 简介/操作
        let meta = if builtin {
            vec![
                "内容增强 Feed".to_string(),
                "本站".to_string(),
                format!("{total} 集"),
            ]
        } else {
            vec![
                "站外订阅".to_string(),
                crate::app::show_host(&show.feed),
                format!("{total} 集"),
            ]
        };
        let mut meta_row = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap_x(px(if p.pack == crate::theme::Pack::MinimalMaxi {
                14.
            } else {
                10.
            }))
            .gap_y(px(4.))
            .mb(px(13.));
        for t in &meta {
            meta_row = meta_row.child(
                div()
                    .when(p.pack != crate::theme::Pack::MinimalMaxi, |d| {
                        d.font_family(MONO).text_size(crate::ui::fs(10.5))
                    })
                    .when(p.pack == crate::theme::Pack::MinimalMaxi, |d| {
                        d.font_family(p.font()).text_size(crate::ui::fs(11.5))
                    })
                    .text_color(p.muted)
                    .child(t.clone()),
            );
        }
        let surv = p.pack == crate::theme::Pack::Surveillance;
        let mt = p.pack == crate::theme::Pack::MonoTech;
        let mx = p.pack == crate::theme::Pack::MinimalMaxi;
        let g2 = p.pack == crate::theme::Pack::Glass2;
        let lg = p.pack == crate::theme::Pack::LiquidGlass;
        let hero = div()
            .relative()
            .flex()
            .items_start()
            .gap(px(20.))
            .w_full()
            .p(px(22.))
            .when(surv, |el| {
                el.bg(gpui::linear_gradient(
                    115.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_3e1613ff(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_28100eff(), 1.),
                ))
                .border_color(crate::theme::tokens::fixed_rgba_5c2a24ff())
            })
            .when(mt, |el| {
                el.bg(gpui::linear_gradient(
                    115.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_435123ff(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_2c351aff(), 1.),
                ))
                .border_color(crate::theme::tokens::fixed_rgba_c6ff3d4d())
            })
            .when(mx, |el| {
                // 真壳 minimal-maxi 节目 hero：与单集页同款浅粉渐变、细粉描边、8px 圆角。
                el.gap(px(16.))
                    .px(px(22.))
                    .py(px(18.))
                    .border_color(crate::theme::tokens::fixed_rgba_e4938d80())
                    .bg(gpui::linear_gradient(
                        135.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_f8cbc6ff(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_f3b5b0ff(), 1.),
                    ))
            })
            .when(g2, |el| {
                // 真壳 `.detail-hero`：115° 的 accent 12%→28% 分别与 --panel/.45、--panel2/.62 混色。
                el.bg(gpui::linear_gradient(
                    115.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_d0d8ff84(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_adbbfce9(), 1.),
                ))
            })
            .when(lg, |el| {
                // LG：同一公式代入 accent #8fe3ff、panel .055、panel2 .085 → 青蓝玻璃渐变。
                el.bg(gpui::linear_gradient(
                    115.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_afebff2b(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_a3e8ff57(), 1.),
                ))
            })
            .when(!surv && !mt && !mx && !g2 && !lg, |el| {
                el.bg(if p.sharp { p.panel2 } else { p.panel })
            })
            .border_1()
            .when(!surv && !mt && !mx, |el| el.border_color(p.line))
            .rounded(if mx || g2 || lg {
                px(8.)
            } else if p.sharp {
                px(0.)
            } else {
                px(12.)
            })
            .overflow_hidden()
            .when(p.sharp && !surv && !mt && !mx, |el| {
                el.child(
                    div()
                        .absolute()
                        .top(px(0.))
                        .left(px(0.))
                        .bottom(px(0.))
                        .w(px(3.))
                        .bg(p.accent),
                )
            })
            .child(
                div()
                    .flex_none()
                    .w(px(150.))
                    .h(px(150.))
                    .overflow_hidden()
                    .when(mx, |d| d.rounded(px(4.)))
                    .when(!mx, |d| d.rounded(if p.sharp { px(0.) } else { px(10.) }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        150.,
                        &show.slug,
                        if p.sharp { 0. } else { 8. },
                    )),
            )
            .child(
                div()
                    .flex_none()
                    .flex()
                    .flex_col()
                    .min_w(px(120.))
                    .pt(px(2.))
                    .child(meta_row),
            )
            .child(
                div()
                    .flex_1()
                    .min_w(px(0.))
                    .flex()
                    .flex_col()
                    .child(desc_col)
                    .child(hero_actions),
            );

        // 左卡：单集列表（未加载完整 feed 时先取最近 20 集再筛选；加载后展示全部）
        let base_len = if full_loaded { n } else { n.min(20) };
        let mut filtered: Vec<usize> = Vec::new();
        for (i, ep) in self
            .library
            .episodes()
            .iter()
            .enumerate()
            .filter(|(_, e)| e.slug == slug)
            .take(base_len)
        {
            let listened = self.is_played(ep);
            let keep = match tab {
                1 => !listened,
                2 => listened,
                3 => self.library.favorites().contains(&ep.id),
                4 => self.library.downloaded().contains(&ep.id),
                _ => true,
            };
            if keep {
                filtered.push(i);
            }
        }
        let row_metric_key = format!("plain-{}-{}", slug, p.font());
        let (first, last, head_h, tail_h) =
            self.show_list_window(&row_metric_key, filtered.len(), 60.5);
        let rows_handle = self.ui.show_rows().clone();
        let mut rows = div()
            .id("show-rows")
            .flex()
            .flex_col()
            .w_full()
            .track_scroll(&rows_handle);
        if !filtered.is_empty() {
            rows = rows.child(div().h(px(head_h)).flex_none());
        }
        let last_idx = filtered.len().saturating_sub(1);
        for (pos, &orig_i) in filtered.iter().enumerate().take(last).skip(first) {
            let Some(ep) = self.library.episodes().get(orig_i).cloned() else {
                continue;
            };
            let row = self.show_episode_row(
                p,
                &show.name,
                &ep,
                pos * 1000 + orig_i + 1,
                pos == last_idx,
                cx,
            );
            rows = rows.child(row);
        }
        if !filtered.is_empty() {
            rows = rows.child(div().h(px(tail_h)).flex_none());
        }
        if filtered.is_empty() {
            rows = rows.child(
                div()
                    .py(px(22.))
                    .text_size(crate::ui::fs(12.5))
                    .text_color(p.muted)
                    .child(if n == 0 {
                        "还没有读取单集。"
                    } else {
                        "这个筛选下没有单集。"
                    }),
            );
        }

        let count_label = if full_loaded {
            format!("{n} 集")
        } else if total as usize > n {
            format!("最近 {} / {} 集", n.min(20), total)
        } else {
            format!("{total} 集")
        };
        let count_div = div()
            .font_family(MONO)
            .text_size(crate::ui::fs(11.))
            .text_color(p.muted)
            .child(count_label);
        let load_btn = if !full_loaded && !show.feed.trim().is_empty() {
            let slug_click = slug.clone();
            let label = if feed_loading {
                "正在读取 feed…"
            } else if builtin {
                "加载全部单集"
            } else {
                "重新读取 feed"
            };
            Some(
                div()
                    .id("show-load-all")
                    .flex()
                    .items_center()
                    .h(px(30.))
                    .px(px(10.))
                    .border_1()
                    .border_color(p.line)
                    .rounded(if p.sharp { px(0.) } else { px(8.) })
                    .font_family(MONO)
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.muted)
                    .when(feed_loading, |d| d.opacity(0.62))
                    .when(!feed_loading, |d| d.cursor_pointer())
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if this.rt.show_feed_loading().contains(&slug_click) {
                            return;
                        }
                        this.load_show_feed(&slug_click, cx);
                    })),
            )
        } else {
            None
        };
        let card_title = self.show_card_title(
            p,
            "单集",
            Some(count_div.into_any_element()),
            load_btn.map(|b| b.into_any_element()),
        );

        let mut chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .mt(px(12.))
            .mb(px(4.));
        for (i, label) in ["全部", "未听", "已听", "收藏", "离线"]
            .into_iter()
            .enumerate()
        {
            let active = i == tab;
            let key = format!("show-chip-{i}");
            let col =
                self.rt
                    .motion()
                    .hover_color(&key, if active { p.ink } else { p.muted }, p.ink);
            chips = chips.child(
                div()
                    .id(("show-chip", i))
                    .relative()
                    .h(px(24.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .rounded(if p.sharp { px(6.) } else { px(999.) })
                    .border_1()
                    .border_color(if active { p.accent_ink } else { p.line })
                    .bg(if active {
                        p.accent.opacity(0.12)
                    } else {
                        p.panel
                    })
                    .text_size(crate::ui::fs(11.))
                    .text_color(col)
                    .cursor_pointer()
                    .child(label)
                    .child(self.rt.motion().hover_probe(&key, &key))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.library.show_tab_mut() = i as u8;
                        cx.notify();
                    })),
            );
        }

        let left_card = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(0.))
            .p(px(18.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .rounded(if p.sharp { px(0.) } else { px(12.) })
            .child(card_title)
            .child(chips)
            .when_some(feed_err, |d, err| {
                d.child(
                    div()
                        .mb(px(8.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.accent)
                        .child(format!("读取 feed 失败：{err}")),
                )
            })
            .child(rows);

        // 右卡：节目资料
        let right_card = self.show_info_card(p, &show, builtin, cx);

        let grid = div()
            .flex()
            .items_start()
            .gap(px(16.))
            .mt(px(16.))
            // 真壳 `minmax(0,1.35fr) minmax(260px,.9fr)`：左宽右窄约 3:2
            .child(left_card)
            .child(
                div()
                    .w(px(421.))
                    .max_w(px(421.))
                    .flex_none()
                    .child(right_card),
            );

        let settings = self.show_settings_card(p, &slug, cx);

        div()
            .flex()
            .flex_col()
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
            .child(hero)
            .child(grid)
            .child(settings)
    }
}
