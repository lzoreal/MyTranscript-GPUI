//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_home(
        &mut self,
        p: &Palette,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 自定义主题：页面骨架由主题 layout 声明，与配色解耦（同一套颜色可换任意骨架）。
        if let Some(sk) = p.skeleton {
            use mt_core::theme::HomeArchetype as H;
            return match sk.home {
                H::Ledger => self.home_ledger_modular(p, cx),
                H::Editorial => self.home_news(p, cx),
                H::Shelf => self.home_plate(p, cx),
                H::Console => self.home_console(p, cx),
                H::Spotlight => self.home_maxi(p, cx),
                H::Terminal => self.home_mono(p, cx),
                H::Glass => self.home_liquid(p, cx),
            };
        }
        if p.pack.poster() {
            return self.home_poster(p, window, cx);
        }
        if p.pack == crate::theme::Pack::MinimalMaxi {
            return self.home_maxi(p, cx);
        }
        if p.pack == crate::theme::Pack::MonoTech {
            return self.home_mono(p, cx);
        }
        if p.pack == crate::theme::Pack::Surveillance {
            return self.home_surv(p, cx);
        }
        if p.pack == crate::theme::Pack::LiquidGlass || p.pack == crate::theme::Pack::Glass2 {
            return self.home_liquid(p, cx);
        }
        match p.kind {
            crate::theme::Kind::News => return self.home_news(p, cx),
            crate::theme::Kind::Plate => return self.home_plate(p, cx),
            crate::theme::Kind::Console => return self.home_console(p, cx),
            _ => {}
        }
        let shows = self.library.catalog().shows.clone();
        let episodes = self.visible_episodes();
        let subscribed = self.library.subscribed().clone();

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
                        &self.region_text(
                            "home.kicker",
                            &format!("PERSONAL PODCAST LEDGER · {}", crate::pages::cn_today()),
                        ),
                    ))
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family(p.font())
                            .text_size(crate::ui::fs(46.))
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
                                    .on_click(cx.listener(|this, _, window, cx| {
                                        this.open_search_blank(window, cx);
                                    }))
                                    .child(icons::icon("search", 14., p.accent))
                                    .child(
                                        div()
                                            .flex_1()
                                            .text_size(crate::ui::fs(15.))
                                            .text_color(p.muted)
                                            .font_family(p.font())
                                            .child("在播客和单集里搜索…"),
                                    ),
                            )
                            .child(
                                div()
                                    .id("home-go")
                                    .relative()
                                    .size(px(30.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.ink)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        "home-go",
                                        gpui::Hsla::from(p.ink),
                                        px(999.),
                                    ))
                                    .on_click(cx.listener(|this, _, window, cx| {
                                        this.open_search_blank(window, cx);
                                    }))
                                    .child(icons::icon(
                                        "chevron_right",
                                        14.,
                                        self.rt.motion().hover_color("home-go", p.ink, p.bg).into(),
                                    )),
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
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.muted)
                            .child("今日编辑选择"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .flex()
                            .items_end()
                            .gap(px(6.))
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child("你的订阅")
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(26.))
                                    .text_color(p.accent)
                                    .child(format!("{}", subscribed.len())),
                            )
                            .child("个节目"),
                    ),
            );

        let section_head =
            |title: &str, tail: &str, accent: bool| ui::section_head(p, title, tail, accent);

        // 「继续收听」只收真正听过、还没听完的单集（进度来自存档；当前在听的集也算）
        let progress_ids: std::collections::HashSet<String> = self
            .library
            .continued()
            .iter()
            .map(|(id, _)| id.clone())
            .collect();
        let mut cont_eps: Vec<crate::data::Episode> = episodes
            .iter()
            .filter(|e| progress_ids.contains(&e.id))
            .cloned()
            .collect();
        if let Some(cur) = self.current_episode()
            && self.library.elapsed() > 1.
            && cont_eps.iter().all(|e| e.id != cur.id)
            && subscribed.contains(&cur.slug)
        {
            cont_eps.insert(0, cur.clone());
        }
        cont_eps.truncate(2);
        let recent_eps: Vec<crate::data::Episode> = episodes
            .iter()
            .filter(|e| cont_eps.iter().all(|c| c.id != e.id))
            .take(5)
            .cloned()
            .collect();

        let mut continue_col = div().flex().flex_col();
        if cont_eps.is_empty() {
            continue_col = continue_col.child(empty_card(p, "还没有收听记录。"));
        }
        for ep in cont_eps.iter() {
            let ratio = self.ratio(ep);
            let left = ((1.0 - ratio) * ep.seconds as f32 / 60.).max(1.) as u32;
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            continue_col = continue_col.child(self.rt.motion().hover_fade(
                format!("cont-{}", ep_id),
                p.line2,
                p.line,
                p.ink,
                p.ink,
            )(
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
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        56.,
                        &ep.slug,
                        5.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .text_size(crate::ui::fs(9.5))
                                    .text_color(p.muted)
                                    .child(ui::tracked(&ep.show.to_uppercase())),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.5))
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
                                            .text_size(crate::ui::fs(9.5))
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
            ));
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
        if recent_eps.is_empty() {
            recent_col = recent_col.child(empty_card(
                p,
                if subscribed.is_empty() {
                    "订阅节目后，新单集会出现在这里。"
                } else {
                    "最近没有新单集。"
                },
            ));
        }
        for ep in recent_eps.iter() {
            let ep_id = ep.id.clone();
            let click_id = ep_id.clone();
            recent_col = recent_col.child(
                div()
                    .id(format!("rec-{}", ep_id))
                    .relative()
                    .flex()
                    .flex_col()
                    .justify_center()
                    .h(px(52.))
                    .when(p.kind != Kind::Console, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("rec-{}", ep_id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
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
                            .text_size(crate::ui::fs(12.5))
                            .overflow_hidden()
                            .child(short(&ep.title, 30)),
                    )
                    .child(
                        div()
                            .mt(px(3.))
                            .text_size(crate::ui::fs(9.5))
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
                                    .text_size(crate::ui::fs(13.))
                                    .overflow_hidden()
                                    .child(short(&name, 26)),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(9.5))
                                    .text_color(p.muted)
                                    .child(format!(
                                        "{} 集 · {}",
                                        show.episodes,
                                        show.categories.first().cloned().unwrap_or_default()
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("sub-{}", slug))
                            .text_size(crate::ui::fs(11.))
                            .text_color(if on { p.muted } else { p.accent2 })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed_mut().remove(&slug) {
                                    this.library.subscribed_mut().insert(slug.clone());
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

    /// 监控美学首页（真壳 `themes/surveillance.css` 的 ledger 形态）：
    /// 框线台账 mast（右上 REC、双行 LISTEN./READ.、说明与通栏搜索）、
    /// 整宽继续收听卡、整宽最近更新台账、推荐播客方卡。全部直角 + 等宽小标签。
    pub(in crate::pages) fn home_surv(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let episodes = self.visible_episodes();
        let subscribed = self.library.subscribed().clone();
        let shows = self.library.catalog().shows.clone();
        let raw = self.region_text("home.title", "Listen. Read.");
        let words: Vec<String> = raw.split_whitespace().map(|w| w.to_uppercase()).collect();
        let kicker = self
            .region_text(
                "home.kicker",
                &format!("PERSONAL PODCAST LEDGER · {}", crate::pages::cn_today()),
            )
            .to_uppercase();
        let edge = crate::theme::tokens::fixed_rgba_334039ff();

        // —— mast 框 ——
        let title_col = div()
            .flex()
            .flex_col()
            .items_start()
            .when(words.is_empty(), |d| {
                d.child(
                    div()
                        .font_family(p.font())
                        .text_size(crate::ui::fs(52.))
                        .font_weight(gpui::FontWeight::BOLD)
                        .text_color(p.bright)
                        .child("LISTEN."),
                )
            })
            .when(!words.is_empty(), |mut d| {
                for (i, w) in words.iter().enumerate() {
                    d = d.child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(52.))
                            .line_height(crate::ui::fs(54.))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(if i + 1 == words.len() && words.len() > 1 {
                                p.accent
                            } else {
                                p.bright
                            })
                            .child(w.clone()),
                    );
                }
                d
            });

        let right_col = div()
            .flex()
            .flex_col()
            .items_start()
            .w(px(240.))
            .flex_none()
            .pb(px(4.))
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(p.accent)
                    .child("今日编辑选择"),
            )
            .child(div().my(px(14.)).w_full().h(px(1.)).bg(p.line))
            .child(
                div()
                    .flex()
                    .items_end()
                    .gap(px(7.))
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child("你的订阅")
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(26.))
                            .line_height(crate::ui::fs(26.))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(format!("{}", subscribed.len())),
                    )
                    .child("个节目"),
            );

        let mast = div()
            .relative()
            .flex()
            .justify_between()
            .items_end()
            .gap(px(28.))
            .mt(px(16.))
            .mb(px(22.))
            .p(px(22.))
            .border_1()
            .border_color(edge)
            .bg(gpui::linear_gradient(
                180.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_141b18ff(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0b100eff(), 1.),
            ))
            .child(
                div()
                    .absolute()
                    .top(px(10.))
                    .right(px(12.))
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .child(div().size(px(6.)).rounded_full().bg(p.accent))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.accent)
                            .child("REC CAM-01"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_1()
                    .min_w_0()
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .font_weight(gpui::FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(kicker),
                    )
                    .child(div().mt(px(8.)).child(title_col))
                    .child(
                        div()
                            .mt(px(18.))
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .w(px(520.))
                            .max_w(gpui::relative(1.))
                            .child(
                                div()
                                    .id("home-search")
                                    .flex()
                                    .items_center()
                                    .gap(px(10.))
                                    .flex_1()
                                    .min_w_0()
                                    .pb(px(8.))
                                    .border_b_1()
                                    .border_color(p.line)
                                    .cursor_pointer()
                                    .on_click(cx.listener(|this, _, window, cx| {
                                        this.open_search_blank(window, cx);
                                    }))
                                    .child(icons::icon("search", 14., p.accent))
                                    .child(
                                        div()
                                            .flex_1()
                                            .font_family("Consolas")
                                            .text_size(crate::ui::fs(11.5))
                                            .text_color(p.muted)
                                            .child("在播客和单集里搜索…"),
                                    ),
                            )
                            .child(
                                div()
                                    .id("home-go")
                                    .relative()
                                    .size(px(34.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.line)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        "home-go",
                                        gpui::Hsla::from(p.ink),
                                        px(999.),
                                    ))
                                    .on_click(cx.listener(|this, _, window, cx| {
                                        this.open_search_blank(window, cx);
                                    }))
                                    .child(icons::icon("chevron_right", 14., p.ink)),
                            ),
                    ),
            )
            .child(right_col);

        // —— 继续收听：整宽卡片 ——
        let cont_title = div()
            .flex()
            .items_end()
            .justify_between()
            .mb(px(10.))
            .child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(17.))
                    .line_height(crate::ui::fs(24.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(p.bright)
                    .child("继续收听"),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child("上次停在这里"),
            );
        let cont = self
            .current_episode()
            .cloned()
            .or_else(|| episodes.first().cloned())
            .as_ref()
            .map(|ep| {
                let ratio = self.ratio(ep);
                let ep_id = ep.id.clone();
                let click_id = ep.id.clone();
                let show = ep.show.clone();
                let title = short(&ep.title, 60).to_string();
                let date = ep.date.clone();
                let elapsed = crate::data::clock(self.library.elapsed().min(ep.seconds as f32));
                let total = crate::data::clock(ep.seconds as f32);
                div()
                    .id(format!("surv-cont-{}", ep_id))
                    .flex()
                    .items_center()
                    .gap(px(22.))
                    .p(px(18.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(div().flex_none().child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show),
                        148.,
                        &ep.slug,
                        0.,
                    )))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(19.))
                                    .font_weight(gpui::FontWeight::MEDIUM)
                                    .text_color(p.bright)
                                    .child(title),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child(format!(
                                        "{} · {} · 已听 {} / {}",
                                        show, date, elapsed, total
                                    )),
                            )
                            .child(
                                div()
                                    .mt(px(14.))
                                    .w_full()
                                    .max_w(px(640.))
                                    .child(ui::meter(p, ratio, 3.)),
                            ),
                    )
                    .child(
                        div()
                            .flex_none()
                            .size(px(42.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.muted)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("play", 14., p.bright)),
                    )
            });
        let cont_block = div()
            .flex()
            .flex_col()
            .mb(px(22.))
            .child(cont_title)
            .when(cont.is_none(), |d| {
                d.child(empty_card(p, "还没有收听记录。"))
            })
            .when(cont.is_some(), |d| d.child(cont.unwrap()));

        // —— 最近更新：整宽台账行 ——
        let recent_title = div()
            .flex()
            .items_end()
            .justify_between()
            .mb(px(8.))
            .child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(17.))
                    .line_height(crate::ui::fs(24.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(p.bright)
                    .child("最近更新"),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(format!("来自 {} 个节目", shows.len())),
            );
        let mut recent = div().flex().flex_col().child(recent_title);
        for ep in episodes.iter().take(6) {
            let ep_id = ep.id.clone();
            let click_id = ep.id.clone();
            let enq_ep = ep.clone();
            let show = ep.show.clone();
            let title = short(&ep.title, 56).to_string();
            let date = ep.date.clone();
            recent = recent.child(
                div()
                    .id(format!("surv-rec-{}", ep_id))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .py(px(12.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(div().flex_none().child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show),
                        46.,
                        &ep.slug,
                        0.,
                    )))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(13.5))
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .child(title),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .font_family("Consolas")
                                    .text_size(crate::ui::fs(10.))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", show, date)),
                            ),
                    )
                    .child(
                        div()
                            .flex_none()
                            .size(px(26.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("play", 11., p.muted)),
                    )
                    .child(
                        div()
                            .id(format!("surv-enq-{}", ep_id))
                            .flex_none()
                            .relative()
                            .size(px(26.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.enqueue(&enq_ep, cx);
                            }))
                            .child(icons::icon("plus", 13., p.muted)),
                    ),
            );
        }
        if episodes.is_empty() {
            recent = recent.child(empty_card(p, "还没有单集。"));
        }

        // —— 推荐播客：方卡网格 ——
        let picks_title = div()
            .flex()
            .items_end()
            .justify_between()
            .mt(px(22.))
            .mb(px(10.))
            .child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(17.))
                    .line_height(crate::ui::fs(24.))
                    .font_weight(gpui::FontWeight::BOLD)
                    .text_color(p.bright)
                    .child("推荐播客"),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.accent)
                    .child("编辑精选"),
            );
        let mut picks = div().flex().flex_wrap().gap(px(12.));
        for show in shows.iter().take(6) {
            let slug = show.slug.clone();
            let name = show.name.clone();
            let on = subscribed.contains(&slug);
            picks = picks.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .flex_grow(1.)
                    .flex_basis(px(240.))
                    .min_w(px(220.))
                    .p(px(16.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(14.))
                            .font_weight(gpui::FontWeight::MEDIUM)
                            .text_color(p.bright)
                            .overflow_hidden()
                            .child(short(&name, 28)),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(10.))
                            .text_color(p.muted)
                            .child(format!(
                                "{} 集 · {}",
                                show.episodes,
                                show.categories.first().cloned().unwrap_or_default()
                            )),
                    )
                    .child(
                        div()
                            .id(format!("surv-sub-{}", slug))
                            .mt(px(6.))
                            .self_end()
                            .px(px(10.))
                            .py(px(5.))
                            .border_1()
                            .border_color(if on { p.line } else { p.accent })
                            .bg(if on {
                                crate::theme::tokens::clear()
                            } else {
                                p.accent
                            })
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(10.5))
                            .text_color(if on {
                                gpui::Hsla::from(p.muted)
                            } else {
                                gpui::Hsla::from(p.on_accent)
                            })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "订阅" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if !this.library.subscribed_mut().remove(&slug) {
                                    this.library.subscribed_mut().insert(slug.clone());
                                }
                                cx.notify();
                            })),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            // 真壳 `.ledger-home{max-width:1120px;margin:0 auto}`：监控首页内容居中定宽，
            // 不是贴着侧栏左对齐（否则 1440 下左挤 0 边、右侧空一大块）。
            .max_w(px(crate::layout::REF_W))
            .mx_auto()
            .child(mast)
            .child(cont_block)
            .child(recent)
            .when(!shows.is_empty(), |d| d.child(picks_title).child(picks))
    }
}
