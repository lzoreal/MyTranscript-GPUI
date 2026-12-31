//! 海报墙主题的节目页：54vh 全幅封面 hero + 绝对定位大标题 + 透明卡片单集列表。
//! 对齐真壳 `#page-podcast` 段（themes/folia-poster.css 1132–1370）。

use super::super::*;
use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui;
use gpui::{Div, FontWeight, div, linear_color_stop, linear_gradient, px};

impl AppState {
    pub(in crate::pages) fn page_show_poster(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let slug = self.library.show_slug().clone();
        let Some(show) = self.show_by_slug(&slug) else {
            *self.ui.page_mut() = Page::Library;
            return self.page_library(p, cx);
        };
        let builtin = self.library.catalog().shows.iter().any(|s| s.slug == slug);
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
        let back = self.ui.show_back();
        let vw = self.ui.page_w().max(320.);
        let win_h = self.ui.win_box().3;
        let hero_h = (if win_h > 100. { win_h } else { 700. } * 0.54).max(260.);
        let pad = vw * 0.032;

        // ---- 全幅 Hero ----
        // AES-01：头部不再是模糊洗底，改成**该节目的封面墙**——12 列、2px 缝、无圆角无描边，
        // 与首页海报墙同一套语言；标题与 chip 仍印在墙上（标准①③）。
        let cols = 12usize;
        let gap = 2.0_f32;
        let col_w = ((vw - (cols as f32 - 1.) * gap) / cols as f32).max(24.);
        let rows = ((hero_h / (col_w + gap)).ceil() as usize).clamp(1, 12);
        let mut wall = div()
            .absolute()
            .top_0()
            .left_0()
            .w(px(vw))
            .h(px(hero_h))
            .flex()
            .flex_col()
            .gap(px(gap));
        for _ in 0..rows {
            let mut row = div().flex().gap(px(gap)).h(px(col_w));
            for _ in 0..cols {
                row = row.child(ui::cover_box(
                    self.rt.art(),
                    ui::initial_of(&show.name),
                    col_w,
                    col_w,
                    &show.slug,
                    0.,
                ));
            }
            wall = wall.child(row);
        }
        let mut hero = div()
            .relative()
            .w_full()
            .h(px(hero_h))
            .overflow_hidden()
            .bg(crate::theme::tokens::fixed_rgb_0a0a0b())
            .child(wall);
        // 真壳双层遮罩：
        // 1) `.show-hero > div` 整幅纵向黑幕（顶 .05 → 底 .92）
        // 2) `.show-hero::after` 顶段 .34→0 + 从 28% 高度开始渐隐到页面底色的下段
        // （brightness(.88) 已烘进 hero 纹理，不再叠一层 14% 黑幕造成双重压暗）
        hero = hero
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000000d(), 0.),
                        linear_color_stop(crate::theme::tokens::fixed_rgba_000000eb(), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .h(px(hero_h * 0.30))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(crate::theme::tokens::fixed_rgba_00000057(), 0.),
                        linear_color_stop(crate::theme::tokens::clear(), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top(px(hero_h * 0.28))
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000001a(), 0.),
                        linear_color_stop(p.bg, 1.),
                    )),
            );

        // 真壳 `#page-podcast .show-hero > div` 两个子块各占 100% 高度，`detail-actions`
        // 被第二块推到 hero 外并被 `overflow:hidden` 裁掉，实际节目页不渲染可见操作栏
        // （参考图 ref-folia-show.png 中 hero 底部为空）；这里不再挂错误定位到整页底部的 actions。
        // 绝对定位大标题（top = 54vh - 176px）
        let eyebrow = if builtin {
            "BUILT-IN SHOW"
        } else {
            "EXTERNAL FEED"
        };
        let suffix = if builtin {
            " · 支持字幕"
        } else {
            " · 站外节目"
        };
        let h1_size = (vw * 0.042).clamp(34., 60.);
        let head = div()
            .absolute()
            .left_0()
            .right_0()
            .top(px((hero_h - 176.).max(12.)))
            // 左侧留出浮动图标栏的沟槽：侧栏被左缘热区唤出时标题不被压住。
            .pl(px(pad.max(76.)))
            .pr(px(pad))
            .flex()
            .flex_col()
            .items_start()
            .child(
                div()
                    .mb(px(10.))
                    .text_size(crate::ui::fs(11.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.accent)
                    .child(ui::tracked(eyebrow)),
            )
            .child(
                div()
                    .line_height(crate::ui::fs(h1_size * 0.98))
                    .font_family(p.font())
                    .text_size(crate::ui::fs(h1_size))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .line_clamp(1)
                    .child(show.name.clone()),
            )
            .child(
                div()
                    .mt(px(10.))
                    .text_size(crate::ui::fs(12.5))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(p.muted)
                    .child(format!("{total} 集{suffix}")),
            );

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
        let back_btn = div()
            .id("show-back")
            .absolute()
            .top(px(62.))
            .right(px(18.))
            .h(px(36.))
            .px(px(14.))
            .flex()
            .items_center()
            .gap(px(6.))
            .rounded(px(999.))
            .bg(crate::theme::tokens::fixed_rgba_00000075())
            .border_1()
            .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
            .text_size(crate::ui::fs(12.))
            .text_color(p.ink)
            .cursor_pointer()
            .child(self.rt.motion().hover_wash(
                "show-back",
                gpui::Hsla::from(crate::theme::tokens::fixed_rgba_000000a6()),
                px(999.),
            ))
            .child("←")
            .child(back_label)
            .on_click(cx.listener(move |this, _, _, cx| this.go(back, cx)));

        // ---- 单集列表（透明、行间细线） ----
        // 真壳：未加载完整 feed 时列表只展示最近 20 集（catalog latest），
        // feed 加载完成后展示全部 filtered 集；`show_all` 不再独自决定是否截断。
        let base_len = if full_loaded { n } else { n.min(20) };
        // 只收全局下标，不克隆整集；视口窗口里再按需取回那一行的 Episode。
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
        let row_metric_key = format!("poster-{}-{}", slug, p.font());
        let (first, last, head_h, tail_h) =
            self.show_list_window(&row_metric_key, filtered.len(), 68.7);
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
            rows = rows.child(self.show_episode_row(
                p,
                &show.name,
                &ep,
                pos * 1000 + orig_i + 1,
                pos == last_idx,
                cx,
            ));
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
        let mut chips = div().flex().items_center().flex_wrap().gap(px(6.));
        for (i, label) in ["全部", "未听", "已听", "收藏", "离线"]
            .into_iter()
            .enumerate()
        {
            let active = i == tab;
            // 真壳海报墙最终覆盖（folia-poster.css:2553-2558）：h26 / px11 / 11.5px；
            // 选中态不是实心强调色，而是 15% 底 + 38% 边框 + 强调色字。
            chips = chips.child(
                div()
                    .id(("show-chip", i))
                    .h(px(26.))
                    .px(px(11.))
                    .flex()
                    .items_center()
                    .rounded(px(999.))
                    .when(active, |d| {
                        d.border_1()
                            .border_color(p.accent_soft_line())
                            .bg(p.accent_soft())
                    })
                    .when(!active, |d| d.bg(p.panel))
                    .text_size(crate::ui::fs(11.5))
                    .text_color(if active { p.accent } else { p.muted })
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.library.show_tab_mut() = i as u8;
                        cx.notify();
                    })),
            );
        }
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
                    .rounded(px(8.))
                    .bg(p.panel)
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
        let count_el = div()
            .font_family(MONO)
            .text_size(crate::ui::fs(11.5))
            .font_weight(FontWeight::MEDIUM)
            .text_color(crate::theme::tokens::fixed_rgba_f7f4ee73())
            .child(count_label);
        let mut right_meta = div().flex().items_center().gap(px(12.)).child(count_el);
        if let Some(b) = load_btn {
            right_meta = right_meta.child(b);
        }
        // 真壳 `.section-title small { margin-left: auto }` 把集数推到右侧、紧跟加载按钮；
        // 不是三等分布局（之前中段居中，和按钮之间空出一大截）。
        let list_title = self.show_card_title(p, "单集", None, Some(right_meta.into_any_element()));
        let list = div()
            .flex()
            .flex_col()
            .w_full()
            .child(list_title)
            .child(div().mt(px(12.)).child(chips))
            .when_some(feed_err, |d, err| {
                d.child(
                    div()
                        .mt(px(10.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.accent)
                        .child(format!("读取 feed 失败：{err}")),
                )
            })
            .child(rows);

        let info = self.show_info_card(p, &show, builtin, total, cx);
        let settings = self.show_settings_card(p, &slug, cx);

        div()
            .relative()
            .flex()
            .flex_col()
            .w_full()
            .child(hero)
            .child(head)
            .child(back_btn)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w_full()
                    .px(px(pad))
                    // 真壳模板 `<div class="grid two" style="margin-top:16px">` 的内联上边距
                    // 海报墙覆盖规则 `margin:0` 压不过它，节目列表与 hero 之间保留 16px。
                    .pt(px(16.))
                    .pb(px(if p.pack.poster() {
                        crate::layout::FOLIA_DOCK_SAFE
                    } else {
                        40.
                    }))
                    .child(list)
                    .child(info)
                    .child(settings),
            )
    }
}
