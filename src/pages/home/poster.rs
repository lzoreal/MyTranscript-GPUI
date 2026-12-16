//! 海报墙主题首页（真壳 `ct-pack-folia-poster`）：
//! 12 列满幅瓦片墙（模板 0..3 每块 8 行、块高 2 格间隔）+ 顶部搜索药丸已由外壳画。
//! 布局逐条对应真壳 `07-routes-pages.js` 的 BLOCK_TEMPLATES / renderHomeCards 与
//! `themes/folia-poster.css` 的 `#homeRecommended` 段。

use super::super::*;
use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;
use gpui::{Div, FontWeight, div, linear_color_stop, linear_gradient, px, rgb, rgba};

const COLS: u8 = 12;
const ROWS: u8 = 8;
const GAP: f32 = 2.;

// 4 套 12 格拼块模板（每块 12 张卡，满 12×8 网格）
const TEMPLATES: [[(u8, u8, u8, u8); 12]; 4] = [
    [
        (0, 0, 6, 4),
        (6, 0, 3, 2),
        (9, 0, 3, 2),
        (6, 2, 3, 2),
        (9, 2, 3, 2),
        (0, 4, 3, 2),
        (3, 4, 3, 2),
        (6, 4, 3, 4),
        (9, 4, 3, 2),
        (9, 6, 3, 2),
        (0, 6, 4, 2),
        (4, 6, 2, 2),
    ],
    [
        (0, 0, 3, 2),
        (3, 0, 3, 2),
        (6, 0, 6, 4),
        (0, 2, 3, 2),
        (3, 2, 3, 2),
        (0, 4, 3, 2),
        (3, 4, 3, 2),
        (0, 6, 2, 2),
        (2, 6, 2, 2),
        (4, 6, 2, 2),
        (6, 4, 6, 2),
        (6, 6, 6, 2),
    ],
    [
        (0, 0, 6, 2),
        (6, 0, 3, 4),
        (9, 0, 3, 4),
        (0, 2, 3, 2),
        (3, 2, 3, 2),
        (0, 4, 6, 4),
        (6, 4, 2, 2),
        (8, 4, 2, 2),
        (10, 4, 2, 2),
        (6, 6, 2, 2),
        (8, 6, 2, 2),
        (10, 6, 2, 2),
    ],
    [
        (0, 0, 4, 4),
        (4, 0, 4, 4),
        (8, 0, 2, 2),
        (10, 0, 2, 2),
        (8, 2, 2, 2),
        (10, 2, 2, 2),
        (0, 4, 6, 2),
        (6, 4, 6, 2),
        (0, 6, 3, 2),
        (3, 6, 3, 2),
        (6, 6, 3, 2),
        (9, 6, 3, 2),
    ],
];

pub(crate) fn cn_cat(raw: &str) -> String {
    match raw.trim() {
        "Arts" => "艺术",
        "Design" => "设计",
        "Technology" => "科技",
        "True Crime" => "真实犯罪",
        "Society & Culture" => "社会与文化",
        "Documentary" => "纪录片",
        "History" => "历史",
        "Comedy" => "喜剧",
        "TV & Film" => "影视",
        "Film Reviews" => "影视评论",
        "Science" => "科学",
        "Social Sciences" => "社会科学",
        "Language Learning" => "语言学习",
        "Education" => "教育",
        "Health & Fitness" => "健康",
        "Mental Health" => "心理健康",
        "News" => "新闻",
        "Daily News" => "每日新闻",
        "Business" => "商业",
        "Music" => "音乐",
        "Leisure" => "休闲",
        "Psychology" => "心理学",
        other => other,
    }
    .to_string()
}

fn poster_meta(show: &crate::data::Show) -> String {
    let mut parts: Vec<String> = show.categories.iter().take(2).map(|c| cn_cat(c)).collect();
    if !parts.iter().any(|c| c == "英语") {
        parts.push("英语".into());
    }
    parts.join(" · ")
}

impl AppState {
    pub(in crate::pages) fn home_poster(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let vw = self.ui.page_w();
        let avail = if vw > 100. { vw } else { 1120. };
        let col_w = (avail - (COLS as f32 - 1.) * GAP) / COLS as f32;
        let row_h = col_w;

        // 节目池：默认与真壳一致按目录顺序；订阅集合优先但保持目录顺序。
        let all: Vec<crate::data::Show> = self
            .library
            .catalog()
            .shows
            .iter()
            .cloned()
            .chain(self.library.custom().iter().map(|c| c.as_show()))
            .collect();
        let subscribed = self.library.subscribed().clone();
        let mut pool: Vec<crate::data::Show> = all
            .iter()
            .filter(|s| subscribed.is_empty() || subscribed.contains(&s.slug))
            .cloned()
            .collect();
        if pool.is_empty() {
            pool = all;
        }
        if pool.is_empty() {
            return div().child("还没有订阅任何节目");
        }

        let blocks = 4usize;
        let total_h = blocks as f32 * ROWS as f32 * (row_h + GAP) + 128.;
        let wall_x = self.ui.poster_wall_x();
        let shift = self.ui.poster_wall_shift();
        let hover = self.ui.poster_hover_tile();
        let now_playing = self.library.playing();
        let cur_slug = self
            .current_episode()
            .map(|e| e.slug.clone())
            .unwrap_or_default();

        // 三列无限平面：4 列平铺（左右各多一列），偏移到边界时换相位，视觉无缝
        let mut plane = div()
            .id("poster-wall-plane")
            .relative()
            .w_full()
            .h(px(total_h))
            .overflow_hidden()
            .bg(p.bg)
            .cursor_grab()
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                    *this.ui.poster_wall_drag_mut() = Some(f32::from(ev.position.x));
                    *this.ui.poster_wall_moved_mut() = false;
                    cx.notify();
                }),
            )
            .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, _, cx| {
                let Some(last) = this.ui.poster_wall_drag() else {
                    return;
                };
                let x = f32::from(ev.position.x);
                let dx = x - last;
                if dx.abs() < 0.01 {
                    return;
                }
                if dx.abs() > 2. {
                    *this.ui.poster_wall_moved_mut() = true;
                }
                let vw = this.ui.page_w().max(100.);
                let mut nx = this.ui.poster_wall_x() + dx;
                let mut sh = this.ui.poster_wall_shift();
                while nx >= vw {
                    nx -= vw;
                    sh -= 1;
                }
                while nx < 0. {
                    nx += vw;
                    sh += 1;
                }
                *this.ui.poster_wall_x_mut() = nx;
                *this.ui.poster_wall_shift_mut() = sh.rem_euclid(4);
                *this.ui.poster_wall_drag_mut() = Some(x);
                cx.notify();
            }))
            .on_mouse_up(
                gpui::MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    *this.ui.poster_wall_drag_mut() = None;
                    cx.notify();
                }),
            );
        // 墙面环境微光（近似真壳两团径向渐变）
        plane = plane.child(
            div()
                .absolute()
                .top(px(0.))
                .left(px(0.))
                .w(px(avail))
                .h(px(env_h()))
                .bg(linear_gradient(
                    115.,
                    linear_color_stop(rgba(0xfd5c4726), 0.),
                    linear_color_stop(rgba(0x00000000), 0.55),
                )),
        );

        for k in 0..4i32 {
            let variant = (k - 1 + shift).rem_euclid(4) as usize;
            let col_left = wall_x + (k - 1) as f32 * avail;
            let mut col = div()
                .absolute()
                .top(px(0.))
                .left(px(col_left))
                .w(px(avail))
                .h(px(total_h));
            let mut n = 0usize;
            for b in 0..blocks {
                let tpl = &TEMPLATES[b % TEMPLATES.len()];
                for (gx, gy, gw, gh) in tpl.iter() {
                    let idx = (n + variant * 13) % pool.len();
                    let show = &pool[idx];
                    let slug = show.slug.clone();
                    let slug_play = show.slug.clone();
                    let name = show.name.clone();
                    let meta = poster_meta(show);
                    let num = format!("{:02}", n + 1);
                    let x = *gx as f32 * (col_w + GAP);
                    let y = b as f32 * ROWS as f32 * (row_h + GAP) + *gy as f32 * (row_h + GAP);
                    let w = *gw as f32 * col_w + (*gw as f32 - 1.) * GAP;
                    let h = *gh as f32 * row_h + (*gh as f32 - 1.) * GAP;
                    let big = *gw >= 4;
                    let small = *gw <= 2;
                    let title_size = if big {
                        30.2
                    } else if small {
                        18.5
                    } else {
                        24.5
                    };
                    let px_pad = if small { 10. } else { 14. };
                    let num_pad = if small {
                        (16., 10., 4.)
                    } else {
                        (20., 14., 5.)
                    };
                    let title_pad = if small { 9. } else { 12. };
                    let meta_pad = if small { 8. } else { 10. };
                    let cover =
                        ui::cover_box(self.rt.art(), ui::initial_of(&name), w, h, &slug, 0.);
                    let key = variant * 10000 + n;
                    let hovered = hover == Some(key);
                    let is_playing_tile = now_playing && cur_slug == show.slug;

                    let overlay = div()
                        .absolute()
                        .top(px(0.))
                        .left(px(0.))
                        .right(px(0.))
                        .bottom(px(0.))
                        .bg(linear_gradient(
                            180.,
                            linear_color_stop(rgba(0x00000000), 0.34),
                            linear_color_stop(rgba(0x000000c2), 1.),
                        ));

                    let content = div()
                        .absolute()
                        .left(px(0.))
                        .right(px(0.))
                        .bottom(px(0.))
                        .flex()
                        .flex_col()
                        .child(
                            div()
                                .pt(px(num_pad.0))
                                .px(px(num_pad.1))
                                .pb(px(num_pad.2))
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .font_weight(FontWeight::BOLD)
                                .text_color(rgb(0xf08a68))
                                .child(num),
                        )
                        .child(
                            div()
                                .px(px(px_pad))
                                .pt(px(title_pad))
                                .pb(px(if small { 2. } else { 3. }))
                                .text_size(px(title_size))
                                .line_height(px(title_size * 1.04))
                                .font_weight(FontWeight::BOLD)
                                .text_color(rgb(0xf6f2ea))
                                .line_clamp(if big { 3 } else { 2 })
                                .child(name),
                        )
                        .child(
                            div()
                                .px(px(px_pad))
                                .pb(px(meta_pad))
                                .text_size(px(if small { 10. } else { 11.5 }))
                                .font_weight(FontWeight::MEDIUM)
                                .text_color(rgba(0xf6f2eabd))
                                .overflow_hidden()
                                .whitespace_nowrap()
                                .child(meta),
                        );

                    let mut card = div()
                        .id(format!("poster-tile-{variant}-{n}"))
                        .absolute()
                        .left(px(x))
                        .top(px(y))
                        .w(px(w))
                        .h(px(h))
                        .overflow_hidden()
                        .cursor_pointer()
                        .when(hovered, |d| d.bg(rgba(0xffffff0a)))
                        .when(is_playing_tile, |d| d.border_2().border_color(p.accent))
                        .on_hover(cx.listener(move |this, on: &bool, _, cx| {
                            let hit = if *on { Some(key) } else { None };
                            let cur = this.ui.poster_hover_tile();
                            if *on {
                                if cur != Some(key) {
                                    *this.ui.poster_hover_tile_mut() = Some(key);
                                    cx.notify();
                                }
                            } else if cur == Some(key) {
                                *this.ui.poster_hover_tile_mut() = None;
                                cx.notify();
                            }
                            let _ = hit;
                        }))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if this.ui.poster_wall_moved() {
                                return;
                            }
                            this.open_show(&slug, cx);
                        }))
                        .child(cover)
                        .child(overlay)
                        .child(content);

                    if hovered {
                        let subbed = self.library.subscribed().contains(&show.slug);
                        let slug_sub = show.slug.clone();
                        let slug_open = show.slug.clone();
                        let btn = |id: String, icon: &'static str, col: gpui::Rgba| {
                            div()
                                .id(id)
                                .size(px(36.))
                                .rounded_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .bg(rgba(0x121214cc))
                                .border_1()
                                .border_color(rgba(0xffffff24))
                                .cursor_pointer()
                                .hover(|s| s.bg(rgba(0xfd5c47ee)))
                                .child(crate::icons::icon(icon, 15., col))
                        };
                        card = card.child(
                            div()
                                .absolute()
                                .top(px(14.))
                                .right(px(14.))
                                .flex()
                                .items_center()
                                .gap(px(6.))
                                .child(
                                    btn(
                                        format!("poster-act-sub-{variant}-{n}"),
                                        if subbed { "check" } else { "plus" },
                                        rgb(0xf7f4ee),
                                    )
                                    .on_click(cx.listener(
                                        move |this, _, _, cx| {
                                            cx.stop_propagation();
                                            if this.library.subscribed().contains(&slug_sub) {
                                                this.library.subscribed_mut().remove(&slug_sub);
                                                this.toast("已退订", cx);
                                            } else {
                                                this.library
                                                    .subscribed_mut()
                                                    .insert(slug_sub.clone());
                                                this.toast("已订阅", cx);
                                            }
                                            this.save();
                                            cx.notify();
                                        },
                                    )),
                                )
                                .child(
                                    btn(
                                        format!("poster-act-play-{variant}-{n}"),
                                        "play",
                                        rgb(0xf7f4ee),
                                    )
                                    .on_click(cx.listener(
                                        move |this, _, _, cx| {
                                            cx.stop_propagation();
                                            if let Some(ep) = this
                                                .library
                                                .episodes()
                                                .iter()
                                                .find(|e| e.slug == slug_play)
                                                .cloned()
                                            {
                                                this.play_episode(ep, cx);
                                            } else {
                                                this.open_show(&slug_play, cx);
                                            }
                                        },
                                    )),
                                )
                                .child(
                                    btn(
                                        format!("poster-act-open-{variant}-{n}"),
                                        "chevron_right",
                                        rgb(0xf7f4ee),
                                    )
                                    .on_click(cx.listener(
                                        move |this, _, _, cx| {
                                            cx.stop_propagation();
                                            this.open_show(&slug_open, cx);
                                        },
                                    )),
                                ),
                        );
                    }
                    if is_playing_tile {
                        card = card.child(
                            div()
                                .absolute()
                                .bottom(px(58.))
                                .right(px(12.))
                                .flex()
                                .items_center()
                                .gap(px(5.))
                                .px(px(9.))
                                .h(px(22.))
                                .rounded_full()
                                .bg(rgba(0x0b0b0cd9))
                                .border_1()
                                .border_color(rgba(0xfd5c4780))
                                .text_size(px(10.))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(rgb(0xf7f4ee))
                                .child("● 正在播放"),
                        );
                    }
                    col = col.child(card);
                    n += 1;
                }
            }
            plane = plane.child(col);
        }
        div().child(plane)
    }
}

/// 首页环境光高度：取主滚动窗一屏高（700 设计稿；视口由 GPUI 像素换算）
fn env_h() -> f32 {
    700.
}
