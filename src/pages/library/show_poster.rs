//! 海报墙主题的节目页：54vh 全幅封面 hero + 绝对定位大标题 + 透明卡片单集列表。
//! 对齐真壳 `#page-podcast` 段（themes/folia-poster.css 1132–1370）。

use super::super::*;
use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui;
use gpui::{
    Div, FontWeight, ObjectFit, div, img, linear_color_stop, linear_gradient, px, rgb, rgba,
};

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
        let on = self.library.subscribed().contains(&slug);
        let eps: Vec<crate::data::Episode> = self
            .library
            .episodes()
            .iter()
            .filter(|e| e.slug == slug)
            .cloned()
            .collect();
        let n = eps.len();
        let total = show.episodes.max(n as u32);
        let tab = self.library.show_tab().min(4) as usize;
        let show_all = self.library.show_all();
        let back = self.ui.show_back();
        let vw = self.ui.page_w().max(320.);
        let win_h = self.ui.win_box().3;
        let hero_h = (if win_h > 100. { win_h } else { 700. } * 0.54).max(260.);
        let pad = vw * 0.032;

        // ---- 全幅 Hero ----
        // 真壳：封面 blur(2.5px) saturate(1.08) brightness(.88) scale(1.03)，默认拿模糊缓冲叠在 103% 画幅上
        let mut hero = div()
            .relative()
            .w_full()
            .h(px(hero_h))
            .overflow_hidden()
            .bg(rgb(0x0a0a0b));
        if let Some(pic) = self.rt.art().blurred(&show.slug) {
            let ox = vw * 0.015;
            let oy = hero_h * 0.015;
            hero = hero.child(
                div()
                    .absolute()
                    .left(px(-ox))
                    .top(px(-oy))
                    .w(px(vw * 1.03))
                    .h(px(hero_h * 1.03))
                    .child(img(pic).object_fit(ObjectFit::Cover).size_full()),
            );
        } else {
            hero = hero.child(ui::cover_box(
                self.rt.art(),
                ui::initial_of(&show.name),
                vw,
                hero_h,
                &show.slug,
                0.,
            ));
        }
        // brightness(.88) 的压暗
        hero = hero
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(rgba(0x00000024)),
            )
            // 顶部压暗 + 底部过渡到页面底色（分段叠加近似真壳 5 段渐变）
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .h(px(hero_h * 0.34))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x0000008c), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .h(px(hero_h * 0.56))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x00000000), 0.),
                        linear_color_stop(rgba(0x000000e0), 0.72),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .h(px(hero_h * 0.24))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(p.bg, 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            );

        // Hero 底部操作按钮
        let first = eps.first().cloned();
        let play_btn = {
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
                        this.toast("已退订", cx);
                    } else {
                        this.library.subscribed_mut().insert(s.clone());
                        this.toast("已订阅", cx);
                    }
                    this.save();
                    cx.notify();
                }))
        };
        let actions_bar = div()
            .absolute()
            .left(px(pad))
            .right(px(pad))
            .bottom(px(18.))
            .flex()
            .items_center()
            .gap(px(10.))
            .child(play_btn)
            .child(sub_btn);

        // 绝对定位大标题（top = 54vh - 150px）
        let eyebrow = if builtin {
            "BUILT-IN SHOW"
        } else {
            "EXTERNAL FEED"
        };
        let suffix = if builtin {
            " · 双语词级文字稿"
        } else {
            " · 站外节目仅音频"
        };
        let head = div()
            .absolute()
            .left_0()
            .right_0()
            .top(px((hero_h - 150.).max(12.)))
            .px(px(pad))
            .flex()
            .flex_col()
            .items_start()
            .child(
                div()
                    .mb(px(10.))
                    .text_size(px(11.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.accent)
                    .child(ui::tracked(eyebrow)),
            )
            .child(
                div()
                    .line_height(px(50.))
                    .font_family(p.font())
                    .text_size(px(50.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .line_clamp(1)
                    .child(show.name.clone()),
            )
            .child(
                div()
                    .mt(px(8.))
                    .text_size(px(13.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(rgba(0xf7f4eeb8))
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
            .bg(rgba(0x00000075))
            .border_1()
            .border_color(rgba(0xffffff24))
            .text_size(px(12.))
            .text_color(p.ink)
            .cursor_pointer()
            .hover(|s| s.bg(rgba(0x000000a6)))
            .child("←")
            .child(back_label)
            .on_click(cx.listener(move |this, _, _, cx| this.go(back, cx)));

        // ---- 单集列表（透明、行间细线） ----
        let base_len = if show_all {
            eps.len()
        } else {
            eps.len().min(20)
        };
        let mut filtered: Vec<(usize, crate::data::Episode)> = Vec::new();
        for (i, ep) in eps.iter().take(base_len).enumerate() {
            let listened = self.is_played(ep);
            let keep = match tab {
                1 => !listened,
                2 => listened,
                3 => self.library.favorites().contains(&ep.id),
                4 => self.library.downloaded().contains(&ep.id),
                _ => true,
            };
            if keep {
                filtered.push((i, ep.clone()));
            }
        }
        let mut rows = div().flex().flex_col();
        let last_idx = filtered.len().saturating_sub(1);
        for (pos, (orig_i, ep)) in filtered.iter().enumerate() {
            rows = rows.child(self.show_episode_row(
                p,
                &show.name,
                ep,
                pos * 1000 + orig_i + 1,
                pos == last_idx,
                cx,
            ));
        }
        if filtered.is_empty() {
            rows = rows.child(
                div()
                    .py(px(22.))
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child(if eps.is_empty() {
                        "还没有读取单集。"
                    } else {
                        "这个筛选下没有单集。"
                    }),
            );
        }
        let count_label = if show_all {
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
            chips = chips.child(
                div()
                    .id(("show-chip", i))
                    .h(px(28.))
                    .px(px(12.))
                    .flex()
                    .items_center()
                    .rounded(px(999.))
                    .bg(if active { p.accent } else { rgba(0xffffff0f) })
                    .text_size(px(12.))
                    .text_color(if active {
                        rgb(0xffffff)
                    } else {
                        rgba(0xf7f4eea8)
                    })
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.library.show_tab_mut() = i as u8;
                        cx.notify();
                    })),
            );
        }
        let load_btn = if !show_all && total as usize > n {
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
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child("加载全部单集")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.library.show_all_mut() = true;
                        *this.library.show_tab_mut() = 0;
                        cx.notify();
                    })),
            )
        } else {
            None
        };
        let list_title = self.show_card_title(
            p,
            "单集",
            Some(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(count_label)
                    .into_any_element(),
            ),
            load_btn.map(|b| b.into_any_element()),
        );
        let list = div()
            .flex()
            .flex_col()
            .w_full()
            .child(list_title)
            .child(div().mt(px(12.)).child(chips))
            .child(rows);

        let info = self.show_info_card(p, &show, builtin, cx);
        let settings = self.show_settings_card(p, &slug, cx);

        div()
            .relative()
            .flex()
            .flex_col()
            .w_full()
            .child(hero)
            .child(actions_bar)
            .child(head)
            .child(back_btn)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .w_full()
                    .px(px(pad))
                    .pb(px(40.))
                    .child(list)
                    .child(info)
                    .child(settings),
            )
    }
}
