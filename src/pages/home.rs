//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnimationExt, Div, FontWeight, div, px, rgb, rgba};

impl AppState {
    pub(super) fn page_home(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.pack.poster() {
            return self.home_poster(p, cx);
        }
        if p.pack == crate::theme::Pack::MinimalMaxi {
            return self.home_maxi(p, cx);
        }
        match p.kind {
            crate::theme::Kind::News => return self.home_news(p, cx),
            crate::theme::Kind::Plate => return self.home_plate(p, cx),
            crate::theme::Kind::Console => return self.home_console(p, cx),
            _ => {}
        }
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();
        let subscribed = self.library.subscribed.clone();

        let mast = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .pb(px(9.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(ui::eyebrow(
                        p,
                        &self
                            .region_text("home.kicker", "PERSONAL PODCAST LEDGER · 12月12日星期六"),
                    ))
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family(p.font())
                            .text_size(px(46.))
                            .child(self.region_text("home.title", "Listen. Read.")),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(14.))
                            .mt(px(14.))
                            .child(
                                div()
                                    .id("home-search")
                                    .flex()
                                    .items_center()
                                    .gap(px(10.))
                                    .w(px(302.))
                                    .pb(px(7.))
                                    .border_b_1()
                                    .border_color(p.ink)
                                    .cursor_pointer()
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.go(Page::Search, cx);
                                    }))
                                    .child(icons::icon("search", 14., p.accent))
                                    .child(
                                        div()
                                            .flex_1()
                                            .text_size(px(15.))
                                            .text_color(p.muted)
                                            .font_family(p.font())
                                            .child("在播客和单集里搜索…"),
                                    ),
                            )
                            .child(
                                div()
                                    .size(px(30.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.ink)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .id("home-go")
                                    .hover(|s| s.bg(p.ink).text_color(p.bg))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.go(Page::Search, cx);
                                    }))
                                    .child(icons::icon("chevron_right", 14., p.ink)),
                            ),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_end()
                    .w(px(250.))
                    .pb(px(4.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child("今日编辑选择"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("从上次停下的地方继续。"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .flex()
                            .items_end()
                            .gap(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("你的订阅")
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(26.))
                                    .text_color(p.accent)
                                    .child(format!("{}", subscribed.len())),
                            )
                            .child("个节目"),
                    ),
            );

        let section_head =
            |title: &str, tail: &str, accent: bool| ui::section_head(p, title, tail, accent);

        let mut continue_col = div().flex().flex_col();
        if episodes.is_empty() {
            continue_col =
                continue_col.child(empty_card(p, "还没有收听记录；订阅后新单集会出现这里。"));
        }
        for ep in episodes.iter().take(2) {
            let ratio = self.ratio(ep);
            let left = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            continue_col = continue_col.child(
                div()
                    .id(format!("cont-{}", ep_id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .p(px(12.))
                    .mb(px(10.))
                    .rounded(p.r(8.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.line))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(ui::cover(ui::initial_of(&ep.show), 56., &ep.slug, 5.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .font_family(p.font())
                                    .text_size(px(13.5))
                                    .overflow_hidden()
                                    .child(short(&ep.title, 34)),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(div().flex_1().child(ui::meter(p, ratio, 2.)))
                                    .child(
                                        div()
                                            .text_size(px(9.5))
                                            .text_color(p.muted)
                                            .child(format!("还剩 {} 分钟", left)),
                                    ),
                            ),
                    )
                    .child(
                        div()
                            .size(px(30.))
                            .rounded_full()
                            .bg(p.ink)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("play", 12., p.bg)),
                    ),
            );
        }

        let mut recent_col = div()
            .flex()
            .flex_col()
            .w(px(264.))
            .flex_basis(px(264.))
            .min_w(px(200.))
            .flex_shrink_1()
            .overflow_hidden()
            .child(section_head("最近更新", "", false));
        for ep in episodes.iter().skip(2).take(5) {
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            recent_col = recent_col.child(
                div()
                    .id(format!("rec-{}", ep_id))
                    .flex()
                    .flex_col()
                    .justify_center()
                    .h(px(52.))
                    .when(p.kind != Kind::Console, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .overflow_hidden()
                            .child(short(&ep.title, 30)),
                    )
                    .child(
                        div()
                            .mt(px(3.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(format!("{} · {}", short(&ep.show, 16), ep.date)),
                    ),
            );
        }

        let mut picks_col = div()
            .flex()
            .flex_col()
            .w(px(250.))
            .flex_basis(px(250.))
            .min_w(px(200.))
            .flex_shrink_1()
            .overflow_hidden()
            .child(section_head("推荐播客", "编辑精选", true));
        for show in shows.iter().take(9) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let on = subscribed.contains(&slug);
            picks_col = picks_col.child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .h(px(52.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.))
                                    .overflow_hidden()
                                    .child(short(&name, 26)),
                            )
                            .child(div().text_size(px(9.5)).text_color(p.muted).child(format!(
                                "{} 集 · {}",
                                show.episodes,
                                show.categories.first().cloned().unwrap_or_default()
                            ))),
                    )
                    .child(
                        div()
                            .id(format!("sub-{}", slug))
                            .text_size(px(11.))
                            .text_color(if on { p.muted } else { p.accent2 })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed.remove(&slug) {
                                    this.library.subscribed.insert(slug.clone());
                                }
                                cx.notify();
                            })),
                    ),
            );
        }

        let grid = div()
            .flex()
            .flex_wrap()
            .w_full()
            .min_w_0()
            .gap(px(24.))
            .mt(px(4.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_grow(1.)
                    .flex_basis(px(276.))
                    .min_w(px(230.))
                    .child(section_head("继续收听", "最近 7 天", false))
                    .child(continue_col),
            )
            .child(recent_col)
            .child(picks_col);

        div().flex().flex_col().child(mast).child(grid)
    }

    // —— 首页 · 报纸（news）：三栏 + 双线报头，衬线、直角、灰度封面 ——

    /// 极简放大：字号顶到天花板，靠留白和 1px 线分栏，只有红色出现。

    pub(super) fn home_maxi(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let cur = self.current_episode().cloned();
        let episodes = self.library.episodes.clone();
        let shows = self.library.catalog.shows.clone();
        let title = cur
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = cur
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let slug = cur.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let secs = cur.as_ref().map(|e| e.seconds).unwrap_or(3720);
        let ratio = if secs > 0 {
            (self.library.elapsed / secs as f32).clamp(0., 1.)
        } else {
            0.
        };

        let mut rows = div().flex().flex_col().flex_1().min_w_0();
        for (i, ep) in episodes.iter().take(5).enumerate() {
            let id = ep.id.clone();
            let t = ep.title.clone();
            let s_name = ep.show.clone();
            rows = rows.child(
                div()
                    .id(("maxi", i))
                    .flex()
                    .items_center()
                    .gap(px(18.))
                    .py(px(16.))
                    .border_t_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(rgb(0xf1f0ea)))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes.iter().position(|e| e.id == id) {
                            this.library.current = pos;
                        }
                        this.ui.player_open = true;
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .w(px(34.))
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .flex()
                            .flex_col()
                            .gap(px(4.))
                            .child(
                                div()
                                    .text_size(px(20.))
                                    .line_height(px(24.))
                                    .text_color(p.ink)
                                    .child(short(&t, 52)),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&short(&s_name.to_uppercase(), 22))),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1180.))
            .px(px(56.))
            .pb(px(60.))
            // 报头：一行小字 + 一个红点
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(p.muted)
                            .child(ui::tracked("PERSONAL PODCAST LEDGER · 12.12")),
                    )
                    .child(div().size(px(10.)).rounded_full().bg(p.accent)),
            )
            // 标题：占满一行，字距收紧
            .child(
                div()
                    .mt(px(18.))
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_size(px(112.))
                    .line_height(px(112.))
                    .text_color(p.ink)
                    .child("Listen."),
            )
            .child(
                div()
                    .font_family("Segoe UI")
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_size(px(112.))
                    .line_height(px(112.))
                    .text_color(p.accent)
                    .child("Read."),
            )
            .child(
                div()
                    .mt(px(8.))
                    .pt(px(18.))
                    .border_t_2()
                    .border_color(p.ink)
                    .flex()
                    .items_start()
                    .gap(px(48.))
                    // 左：正在听的那一集，超大封面 + 标题
                    .child(
                        div()
                            .id("maxi-hero")
                            .flex()
                            .flex_col()
                            .gap(px(18.))
                            .w(px(520.))
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.player_open = true;
                                this.set_playing(true);
                                cx.notify();
                            }))
                            .child(ui::cover(ui::initial_of(&show), 300., &slug, 3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.accent)
                                    .child(ui::tracked(&show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .font_family("Segoe UI")
                                    .text_size(px(40.))
                                    .line_height(px(44.))
                                    .text_color(p.ink)
                                    .child(title),
                            )
                            .child(
                                div()
                                    .h(px(2.))
                                    .w(px(520.))
                                    .bg(p.line2)
                                    .child({
                                        let ra = crate::motion::ratio("home-hero-bar", ratio);
                                        let (from, to) = (ra.from, ra.to);
                                        div().h(px(2.)).w(px(520. * to)).bg(p.accent).with_animation(
                                            ra.id,
                                            gpui::Animation::new(std::time::Duration::from_millis(50))
                                                .with_easing(|d| d),
                                            move |d, t| {
                                                d.w(px(520. * (from + (to - from) * t)))
                                            },
                                        )
                                    }),
                            )
                            .child(
                                div()
                                    .flex()
                                    .justify_between()
                                    .w(px(520.))
                                    .child(
                                        div()
                                            .text_size(px(11.))
                                            .text_color(p.muted)
                                            .child(format!("{} 分钟 · 剩 {}", secs / 60, 26)),
                                    )
                                    .child(
                                        div()
                                            .font_family("Consolas")
                                            .text_size(px(11.))
                                            .text_color(p.ink)
                                            .child(ui::tracked("PLAY →")),
                                    ),
                            ),
                    )
                    // 右：编号列表
                    .child(rows),
            )
            // 底部：三组统计，只靠线分隔
            .child(
                div()
                    .mt(px(34.))
                    .pt(px(16.))
                    .border_t_1()
                    .border_color(p.line)
                    .flex()
                    .gap(px(64.))
                    .children(
                        [
                            ("订阅", format!("{}", self.library.subscribed.len())),
                            ("节目", format!("{}", shows.len())),
                            ("继续在听", format!("{}", self.library.progress_seed.len())),
                        ]
                        .into_iter()
                        .map(|(k, v)| {
                            div()
                                .flex()
                                .items_end()
                                .gap(px(8.))
                                .child(
                                    div()
                                        .font_family("Segoe UI")
                                        .font_weight(gpui::FontWeight::BOLD)
                                        .text_size(px(40.))
                                        .text_color(p.ink)
                                        .child(v),
                                )
                                .child(
                                    div()
                                        .pb(px(8.))
                                        .text_size(px(11.))
                                        .text_color(p.muted)
                                        .child(k),
                                )
                        }),
                    ),
            )
            // 推荐：只有名字，用 · 分隔
            .child(
                div()
                    .mt(px(26.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child(
                        shows
                            .iter()
                            .take(6)
                            .map(|s| s.name.clone())
                            .collect::<Vec<_>>()
                            .join("　·　"),
                    ),
            )
    }

    /// 海报墙：整页是一面墙，主视觉是一张丝网印刷海报，右边是挂着的其它海报，
    /// 底下露一点旧海报残片。字比界面重要，色只有纸白 / 墨黑 / 丝印红。

    pub(super) fn home_poster(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        const PAPER: u32 = 0xf2ece1;
        const INK: u32 = 0x14120f;
        const RED: u32 = 0xfd5c47;

        let cur = self.current_episode().cloned();
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();
        let title = cur
            .as_ref()
            .map(|e| e.title.clone())
            .unwrap_or_else(|| "The Charge of the Light Brigade".into());
        let show = cur
            .as_ref()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "THE REST IS HISTORY".into());
        let secs = cur.as_ref().map(|e| e.seconds).unwrap_or(3720);
        let _slug = cur.as_ref().map(|e| e.slug.clone()).unwrap_or_default();
        let ratio = if secs > 0 {
            (self.library.elapsed / secs as f32).clamp(0., 1.)
        } else {
            0.
        };

        let text_block = |size: f32, color: u32, body: String| {
            div()
                .font_family("Segoe UI")
                .text_size(px(size))
                .line_height(px(size * 1.06))
                .text_color(rgb(color))
                .child(body)
        };

        // 纸纹：横向纤维 48 条 + 纸屑点 150 个（确定性伪随机，别每帧跳）
        let mut paper = div().absolute().top_0().left_0().size_full();
        for i in 0..48 {
            paper = paper.child(
                div()
                    .absolute()
                    .top(px(i as f32 * 15.2))
                    .left_0()
                    .right_0()
                    .h(px(1.))
                    .bg(rgba(0x14120f06)),
            );
        }
        let mut seed: u32 = 0x2545_f491;
        for _ in 0..150 {
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let x = ((seed >> 9) % 540) as f32;
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            let y = ((seed >> 9) % 690) as f32;
            paper = paper.child(
                div()
                    .absolute()
                    .left(px(x))
                    .top(px(y))
                    .size(px(1.5))
                    .bg(rgba(0x14120f14)),
            );
        }

        // 主海报：纸面 + 巨字 + 红引文
        let hero = div()
            .id("poster-hero")
            .flex()
            .flex_col()
            .justify_between()
            .relative()
            .overflow_hidden()
            .w(px(516.))
            .h(px(483.))
            .p(px(30.))
            .bg(rgb(PAPER))
            .child(paper)
            .cursor_pointer()
            .shadow(vec![
                gpui::BoxShadow::new(px(0.), px(24.), gpui::rgba(0x000000cc).into())
                    .blur_radius(px(50.)),
            ])
            .on_click(cx.listener(|this, _, _, cx| {
                this.ui.player_open = true;
                this.set_playing(true);
                cx.notify();
            }))
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(rgb(0x6b6255))
                            .child(ui::tracked("MYTRANSCRIPT · POSTER Nº 01")),
                    )
                    .child(div().size(px(9.)).rounded_full().bg(rgb(RED))),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(13.))
                            .text_color(rgb(RED))
                            .child(ui::tracked(&show.to_uppercase())),
                    )
                    .child(text_block(58., INK, title.clone()))
                    .child(
                        div()
                            .mt(px(6.))
                            .pl(px(12.))
                            .border_l_2()
                            .border_color(rgb(RED))
                            .font_family(p.font())
                            .text_size(px(15.))
                            .line_height(px(22.))
                            .text_color(rgb(0x3b342a))
                            .child(format!("「{}」—— 这一集从一块被忽略的路缘讲起", show)),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(10.))
                    .child(
                        div()
                            .h(px(3.))
                            .w_full()
                            .bg(rgb(0x1a1712))
                            .child(div().h(px(3.)).w(px(516. * ratio)).bg(rgb(RED))),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_between()
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(rgb(0x6b6255))
                                    .child(format!(
                                        "{} / {} · 播放 {} 分钟",
                                        if self.library.playing { "NOW" } else { "HOLD" },
                                        duration_label(secs),
                                        secs / 60
                                    )),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(rgb(RED))
                                    .child(ui::tracked("TAP TO PLAY")),
                            ),
                    ),
            );

        // 挂着的其它海报：三张窄幅
        let mut stack = div().flex().flex_row().flex_wrap().gap(px(16.)).w(px(486.));
        for (i, ep) in episodes.iter().take(3).enumerate() {
            let id = ep.id.clone();
            let t = ep.title.clone();
            let s_name = ep.show.clone();
            let sl = ep.slug.clone();
            stack = stack.child(
                div()
                    .id(("wall", i))
                    .flex()
                    .flex_col()
                    .justify_between()
                    .w(px(150.))
                    .h(px(214.))
                    .p(px(14.))
                    .bg(rgb(PAPER))
                    .cursor_pointer()
                    .shadow(vec![
                        gpui::BoxShadow::new(px(0.), px(14.), gpui::rgba(0x000000aa).into())
                            .blur_radius(px(30.)),
                    ])
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes.iter().position(|e| e.id == id) {
                            this.library.current = pos;
                        }
                        this.ui.player_open = true;
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .flex()
                            .items_end()
                            .justify_between()
                            .child(ui::cover(ui::initial_of(&s_name), 46., &sl, 3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(9.))
                                    .text_color(rgb(0x6b6255))
                                    .child(format!("Nº {:02}", i + 2)),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(19.))
                            .line_height(px(21.))
                            .text_color(rgb(INK))
                            .child(short(&t, 46)),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(9.))
                            .text_color(rgb(RED))
                            .child(ui::tracked(&short(&s_name.to_uppercase(), 16))),
                    ),
            );
        }
        // 墙上残片：很淡的旧海报
        let mut scraps = div().flex().items_center().gap(px(10.)).mt(px(18.));
        for (i, sh) in shows.iter().take(6).enumerate() {
            scraps = scraps.child(
                div()
                    .opacity(0.28)
                    .child(ui::cover(ui::initial_of(&sh.name), 48., &sh.slug, 3.))
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(8.))
                            .text_color(p.dim)
                            .child(short(&sh.name, 12)),
                    ),
            );
            let _ = i;
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            .max_w(px(1240.))
            .px(px(44.))
            .pb(px(60.))
            .child(
                div()
                    .flex()
                    .items_end()
                    .justify_between()
                    .pb(px(16.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(6.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .child(ui::tracked("THE WALL · 海报墙")),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(44.))
                                    .text_color(p.ink)
                                    .child("墙上这场演出"),
                            ),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(p.dim)
                            .child(ui::tracked("SILKSCREEN · 2 COLORS · 2026")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_start()
                    .gap(px(40.))
                    .child(hero)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(14.))
                            .child(stack)
                            .child(scraps)
                            // 墙上的字：一段宣言 + 最近上墙的编号清单
                            .child(
                                div()
                                    .mt(px(26.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(10.))
                                    .child(
                                        div()
                                            .font_family("Consolas")
                                            .text_size(px(9.5))
                                            .text_color(p.accent)
                                            .child(ui::tracked("WALL STATEMENT")),
                                    )
                                    .child(
                                        div()
                                            .font_family(p.font())
                                            .text_size(px(15.))
                                            .line_height(px(24.))
                                            .text_color(p.soft)
                                            .child("每一集都印成一张纸，钉在墙上。字要大，颜色只用两种，剩下的交给你的耳朵。"),
                                    )
                                    .children(shows.iter().take(4).enumerate().map(|(i, sh)| {
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(10.))
                                            .pt(px(7.))
                                            .border_t_1()
                                            .border_color(p.line2)
                                            .child(
                                                div()
                                                    .w(px(22.))
                                                    .font_family("Consolas")
                                                    .text_size(px(9.5))
                                                    .text_color(p.dim)
                                                    .child(format!("{:02}", i + 1)),
                                            )
                                            .child(
                                                div()
                                                    .flex_1()
                                                    .text_size(px(11.5))
                                                    .text_color(p.muted)
                                                    .child(short(&sh.name, 22)),
                                            )
                                            .child(
                                                div()
                                                    .font_family("Consolas")
                                                    .text_size(px(9.))
                                                    .text_color(p.dim)
                                                    .child(format!("{} 集", sh.episodes)),
                                            )
                                    })),
                            ),
                    ),
            )
    }

    pub(super) fn home_news(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();
        let subscribed = self.library.subscribed.clone();

        let mast = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .pt(px(4.))
            .pb(px(9.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(ui::eyebrow(p, "PERSONAL PODCAST LEDGER · 12月12日星期六"))
                    .child(
                        div()
                            .mt(px(2.))
                            .font_family(p.font())
                            .text_size(px(46.))
                            .child("Listen. Read."),
                    )
                    .child(
                        div()
                            .id("news-search")
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .w(px(340.))
                            .mt(px(12.))
                            .pb(px(6.))
                            .border_b_1()
                            .border_color(p.ink)
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Search, cx)))
                            .child(icons::icon("search", 14., p.accent))
                            .child(
                                div()
                                    .flex_1()
                                    .text_size(px(15.))
                                    .font_family(p.font())
                                    .text_color(p.muted)
                                    .child("在播客和单集里搜索…"),
                            ),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_end()
                    .w(px(240.))
                    .flex_shrink_1()
                    .pb(px(4.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("今日编辑选择")),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("从上次停下的地方继续。"),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .flex()
                            .items_end()
                            .gap(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("你的订阅")
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(24.))
                                    .text_color(p.accent)
                                    .child(format!("{}", subscribed.len())),
                            )
                            .child("个节目"),
                    ),
            );

        let rule = div()
            .h(px(3.))
            .border_t_1()
            .border_b_1()
            .border_color(p.ink);

        let head = |title: &str, tail: &str| {
            div()
                .flex()
                .items_end()
                .justify_between()
                .mb(px(7.))
                .pb(px(6.))
                .border_b_1()
                .border_color(p.ink)
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(15.))
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(tail.to_string()),
                )
        };

        // 左栏：头条（灰度封面 + 32px 衬线标题）
        let mut lead = div()
            .flex()
            .flex_col()
            .flex_grow(1.62)
            .flex_basis(px(276.))
            .min_w(px(0.))
            .flex_shrink_1();
        lead = lead.child(head("继续收听", "CONTINUE"));
        if let Some(ep) = episodes.first().cloned() {
            let ratio = self.ratio(&ep);
            let click_id = ep.id.clone();
            let left_min = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            lead = lead.child(
                div()
                    .id("news-lead")
                    .flex()
                    .flex_col()
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .relative()
                            .w_full()
                            .h(px(176.))
                            .overflow_hidden()
                            .child(
                                ui::cover(ui::initial_of(&ep.show), 176., &ep.slug, 0.)
                                    .w_full()
                                    .h_full(),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top_0()
                                    .left_0()
                                    .size_full()
                                    .bg(gpui::rgba(0x14130f2e)),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(12.))
                            .font_family(p.font())
                            .text_size(px(32.))
                            .child(short(&ep.title, 40)),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(ui::tracked(&format!(
                                "{} · 还剩 {} 分钟",
                                ep.show.to_uppercase(),
                                left_min
                            ))),
                    )
                    .child(div().mt(px(10.)).child(ui::meter(p, ratio, 2.))),
            );
        } else {
            lead = lead.child(empty_card(p, "还没有收听记录；订阅后新单集会出现这里。"));
        }

        // 中栏：最近更新（纯文字条目）
        let mut recent = div()
            .flex()
            .flex_col()
            .flex_basis(px(264.))
            .min_w(px(0.))
            .flex_shrink_1()
            .pl(px(22.))
            .border_l_1()
            .border_color(p.line);
        recent = recent.child(head("最近更新", "RECENT"));
        for ep in episodes.iter().skip(1).take(6) {
            let click_id = ep.id.clone();
            recent = recent.child(
                div()
                    .id(format!("nrec-{}", ep.id))
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .gap(px(10.))
                    .py(px(9.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.))
                                    .overflow_hidden()
                                    .child(short(&ep.title, 26)),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(px(10.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            ),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }

        // 右栏：推荐播客（名字 + 订阅）
        let mut picks = div()
            .flex()
            .flex_col()
            .flex_basis(px(250.))
            .min_w(px(0.))
            .flex_shrink_1()
            .pl(px(22.))
            .border_l_1()
            .border_color(p.line);
        picks = picks.child(head("推荐播客", "EDITED"));
        for show in shows.iter().take(6) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let on = subscribed.contains(&slug);
            picks = picks.child(
                div()
                    .flex()
                    .items_baseline()
                    .justify_between()
                    .gap(px(8.))
                    .py(px(9.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .font_family(p.font())
                            .text_size(px(13.))
                            .overflow_hidden()
                            .child(short(&name, 22)),
                    )
                    .child(
                        div()
                            .id(format!("nsub-{}", slug))
                            .font_family(MONO)
                            .text_size(px(10.5))
                            .text_color(if on { p.muted } else { p.accent2 })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed.remove(&slug) {
                                    this.library.subscribed.insert(slug.clone());
                                }
                                cx.notify();
                            })),
                    ),
            );
        }

        // 第四行：三项统计，2px 上边线
        let stat = |num: String, label: &'static str| {
            div()
                .flex_grow(1.)
                .flex_basis(px(0.))
                .pt(px(8.))
                .pr(px(12.))
                .border_t_2()
                .border_color(p.ink)
                .child(div().font_family(p.font()).text_size(px(26.)).child(num))
                .child(
                    div()
                        .mt(px(2.))
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(ui::tracked(label)),
                )
        };
        let stats = div()
            .flex()
            .gap(px(0.))
            .mt(px(20.))
            .child(stat(format!("{}", subscribed.len()), "订阅节目"))
            .child(stat(format!("{}", episodes.len()), "最近单集"))
            .child(stat(
                format!("{}", self.library.progress_seed.len()),
                "继续在听",
            ));

        let columns = div()
            .flex()
            .flex_wrap()
            .items_start()
            .w_full()
            .min_w_0()
            .gap(px(24.))
            .child(lead.flex_shrink_1())
            .child(recent.flex_shrink_1())
            .child(picks.flex_shrink_1());

        div()
            .flex()
            .flex_col()
            .child(mast)
            .child(rule)
            .child(columns)
            .child(stats)
    }

    // —— 首页 · 影集（plate）：左侧整幅海报 + 右侧目录 ——

    pub(super) fn home_plate(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();
        let _subscribed = self.library.subscribed.clone();

        let mast = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(16.))
            .px(px(28.))
            .py(px(10.))
            .border_b_1()
            .border_color(p.line2)
            .child(
                div().flex().items_baseline().gap(px(16.)).child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(ui::tracked("MYTRANSCRIPT · LISTEN · READ")),
                ),
            )
            .child(
                div()
                    .font_family(MONO)
                    .text_size(px(11.))
                    .text_color(p.dim)
                    .child("12 / 12 / 2026"),
            );

        // 左侧整幅：封面撑满 + 底部信息条
        let mut poster = div()
            .flex()
            .flex_col()
            .flex_basis(px(716.))
            .min_w(px(0.))
            .flex_shrink_1()
            // 真壳窄窗（≤900）海报整幅在上、目录折到下方；这里同口径，别让右侧目录被压成 0 宽
            .when(self.ui.narrow, |d| {
                d.w_full().flex_basis(px(0.)).flex_none()
            });
        if let Some(ep) = episodes.first().cloned() {
            let ratio = self.ratio(&ep);
            let left_min = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let click_id = ep.id.clone();
            poster = poster.child(
                div()
                    .id("plate-poster")
                    .relative()
                    .flex()
                    .flex_col()
                    .h(px(483.))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .relative()
                            .flex_1()
                            .min_h_0()
                            .overflow_hidden()
                            .child(
                                ui::cover(ui::initial_of(&ep.show), 700., &ep.slug, 0.)
                                    .w_full()
                                    .h_full(),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top_0()
                                    .left_0()
                                    .size_full()
                                    .bg(gpui::rgba(0x15140f6b)),
                            ),
                    )
                    .child(
                        div()
                            .flex_shrink_0()
                            .px(px(34.))
                            .pt(px(18.))
                            .pb(px(20.))
                            .border_t_1()
                            .border_color(p.line)
                            .relative()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(34.))
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 46)),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child(ui::tracked(&format!(
                                        "{} · {} · 还剩 {} 分钟",
                                        ep.show.to_uppercase(),
                                        ep.date,
                                        left_min
                                    ))),
                            )
                            .child(div().mt(px(10.)).child(ui::meter(p, ratio, 2.)))
                            .child(
                                div()
                                    .absolute()
                                    .right(px(26.))
                                    .bottom(px(18.))
                                    .size(px(44.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.accent)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .child(icons::icon("play", 16., p.accent_ink)),
                            ),
                    ),
            );
        }

        // 右侧：最近更新 + 推荐 4 格
        let mut rail = div().flex().flex_col().flex_1().min_w_0();
        rail = rail.child(
            div()
                .flex()
                .items_end()
                .justify_between()
                .mx(px(28.))
                .mt(px(16.))
                .mb(px(6.))
                .pb(px(6.))
                .border_b_1()
                .border_color(p.line2)
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(12.))
                        .text_color(p.soft)
                        .child("最近更新"),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(px(11.))
                        .text_color(p.dim)
                        .child("RECENT"),
                ),
        );
        for ep in episodes.iter().skip(1).take(6) {
            let click_id = ep.id.clone();
            rail = rail.child(
                div()
                    .id(format!("prec-{}", ep.id))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .mx(px(28.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(ui::cover(ui::initial_of(&ep.show), 34., &ep.slug, 0.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(12.))
                                    .text_color(p.soft)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 34)),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .font_family(MONO)
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(short(&ep.show, 22).to_uppercase()),
                            ),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.5))
                            .text_color(p.dim)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }

        rail = rail.child(
            div()
                .flex()
                .items_end()
                .justify_between()
                .mx(px(28.))
                .mt(px(14.))
                .mb(px(6.))
                .pb(px(6.))
                .border_b_1()
                .border_color(p.line2)
                .child(
                    div()
                        .font_family(p.font())
                        .text_size(px(12.))
                        .text_color(p.soft)
                        .child("推荐播客"),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(px(11.))
                        .text_color(p.dim)
                        .child("PLATES"),
                ),
        );
        let mut strip = div().flex().gap(px(10.)).mx(px(28.)).mt(px(10.));
        for show in shows.iter().take(4) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let pick_slug = slug.clone();
            strip = strip.child(
                div()
                    .id(format!("ppick-{}", slug))
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .gap(px(4.))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let hit = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.slug == pick_slug)
                            .cloned();
                        if let Some(e) = hit {
                            this.play_episode(e, cx);
                        } else {
                            this.go(Page::Library, cx);
                        }
                    }))
                    .child(ui::cover(ui::initial_of(&name), 96., &slug, 0.).w_full())
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .overflow_hidden()
                            .child(short(&name, 18)),
                    ),
            );
        }
        rail = rail.child(strip);

        let row = div()
            .flex()
            .items_start()
            .when(self.ui.narrow, |d| d.flex_col().items_stretch())
            .child(poster)
            .child(rail);
        div().flex().flex_col().child(mast).child(row)
    }

    // —— 首页 · 播控台（console）：16:9 主控卡 + 右侧通告栏 ——

    pub(super) fn home_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        // 几何全部照真壳 1120×700 实测：页内 26 内距 → ledger 报头 h48（pad 0 22 / gap 32）→
        // 左列 flex（继续收听 2 条 186 高、推荐播客 4 列 169 宽）+ 右列固定 392（最近更新 54 行）。
        let shows = self.library.catalog.shows.clone();
        let episodes = self.library.episodes.clone();

        let head = |label: &'static str| {
            div()
                .flex()
                .items_center()
                .gap(px(10.))
                .pt(px(14.))
                .pb(px(10.))
                .px(px(4.))
                .child(div().text_size(px(11.)).text_color(p.muted).child(label))
        };

        let mast = div()
            .flex()
            .items_center()
            .gap(px(32.))
            .h(px(48.))
            .px(px(22.))
            .bg(p.panel)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .gap(px(7.))
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent_ink)
                            .child(format!("PERSONAL PODCAST LEDGER · {}", cn_today())),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child("LISTEN. READ."),
                    ),
            );

        // 左列：继续收听
        // 真壳窄窗（≤600）右列会整块折到左列下方，所以这里允许换行 + 给两列可读下限
        let mut left = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w(px(if self.ui.narrow { 0. } else { 320. }))
            .when(self.ui.narrow, |d| d.flex_none().w_full())
            .child(head("继续收听"));
        let narrow = self.ui.narrow;
        let mut rows = div().flex().flex_col().px(px(22.)).pb(px(18.));
        let mut order: Vec<Episode> = Vec::new();
        if let Some(cur) = self.current_episode().cloned() {
            order.push(cur);
        }
        for ep in episodes.iter() {
            if order.len() >= 2 {
                break;
            }
            if !order.iter().any(|o| o.id == ep.id) {
                order.push(ep.clone());
            }
        }
        for ep in order.iter() {
            let ratio = self.ratio(ep);
            let left_min = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let click_id = ep.id.clone();
            rows = rows.child(
                div()
                    .id(format!("chome-{}", ep.id))
                    .flex()
                    .items_stretch()
                    .when(narrow, |d| d.flex_col().h(px(372.)))
                    .when(!narrow, |d| d.h(px(186.)))
                    .w_full()
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .relative()
                            .when(narrow, |d| d.w_full().h(px(250.)))
                            .when(!narrow, |d| d.w(px(329.)).min_w(px(140.)).flex_shrink_1())
                            .overflow_hidden()
                            .border_1()
                            .border_color(p.line2)
                            .child(
                                div()
                                    .size_full()
                                    .bg(rgb(0x0b0d0e))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .child(ui::cover_box(
                                        ui::initial_of(&ep.show),
                                        if narrow { 480. } else { 329. },
                                        if narrow { 249. } else { 185. },
                                        &ep.slug,
                                        0.,
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .relative()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .pt(px(if narrow { 14. } else { 52. }))
                            .pl(px(20.))
                            .pr(px(20.))
                            .pb(px(18.))
                            .child(
                                div()
                                    .when(narrow, |d| d.mb(px(6.)))
                                    .when(!narrow, |d| d.absolute().top(px(14.)).left(px(20.)))
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(p.accent_ink)
                                    .child("NOW PLAYING"),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(24.))
                                    .line_height(px(26.))
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 52)),
                            )
                            .child(
                                div()
                                    .mt(px(11.))
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} · 还剩 {} 分钟",
                                        ep.show.to_uppercase(),
                                        left_min
                                    )),
                            )
                            .child(div().mt(px(12.)).child(ui::meter(p, ratio, 2.)))
                            .child(
                                div()
                                    .absolute()
                                    .right(px(19.))
                                    .bottom(px(18.))
                                    .size(px(42.))
                                    .border_1()
                                    .border_color(p.accent)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .child(icons::icon("play", 15., p.accent_ink)),
                            ),
                    ),
            );
        }

        left = left.child(rows);

        // 右列：最近更新
        let mut right = div()
            .w(px(392.))
            .min_w(px(280.))
            .flex_shrink_1()
            .flex()
            .flex_col()
            .when(narrow, |d| d.w_full())
            .child(head("最近更新"));
        let mut list = div().flex().flex_col();
        for ep in episodes.iter().take(7) {
            let click_id = ep.id.clone();
            list = list.child(
                div()
                    .id(format!("chome-row-{}", ep.id))
                    .flex()
                    .flex_col()
                    .justify_center()
                    .gap(px(4.))
                    .h(px(54.))
                    .px(px(16.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.soft)
                            .overflow_hidden()
                            .child(short(&ep.title, 42)),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(12.))
                            .text_color(p.dim)
                            .child(format!(
                                "{} · {} · {}",
                                ep.show.to_uppercase(),
                                ep.date.replace('-', "/"),
                                clock(ep.seconds as f32)
                            )),
                    ),
            );
        }
        right = right.child(list);

        div()
            .flex()
            .flex_col()
            .p(px(26.))
            .pb(px(46.))
            .bg(p.bg)
            .child(mast)
            .child(if narrow {
                // 真壳 600 宽：单列堆叠（继续收听在上、最近更新整块在下）
                left.child(right)
            } else {
                div().flex().items_start().child(left).child(right)
            })
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .pt(px(14.))
                    .pb(px(10.))
                    .px(px(4.))
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("全部节目"),
                    ),
            )
            .child({
                // 真壳 `.pod-grid`：676 宽 4 列，卡 169×209（pad 16 14 18）、封面 132、名称 11 两行
                let mut grid = div().flex().flex_wrap().w_full();
                for show in shows.iter() {
                    let slug = show.slug.clone();
                    grid = grid.child(
                        div()
                            .id(format!("home-grid-{}", slug))
                            .flex()
                            .flex_col()
                            .w(px(169.))
                            .h(px(209.))
                            .pt(px(16.))
                            .px(px(14.))
                            .pb(px(18.))
                            .cursor_pointer()
                            .hover(|el| el.bg(p.wash()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.open_show(&slug, cx);
                            }))
                            .child(ui::cover(ui::initial_of(&show.name), 132., &show.slug, 2.))
                            .child(
                                div()
                                    .mt(px(8.))
                                    .text_size(px(11.))
                                    .text_color(p.ink)
                                    .h(px(30.))
                                    .overflow_hidden()
                                    .child(show.name.clone()),
                            ),
                    );
                }
                grid
            })
    }
}
