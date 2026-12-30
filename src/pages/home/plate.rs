//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::duration_label;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn home_plate(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let shows = self.library.catalog().shows.clone();
        let episodes = self.library.episodes().clone();
        let _subscribed = self.library.subscribed().clone();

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
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(ui::tracked("MYTRANSCRIPT · LISTEN · READ")),
                ),
            )
            .child(
                div()
                    .font_family(MONO)
                    .text_size(crate::ui::fs(11.))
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
            .when(self.ui.narrow(), |d| {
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
                            .episodes()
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
                                ui::cover(
                                    self.rt.art(),
                                    ui::initial_of(&ep.show),
                                    700.,
                                    &ep.slug,
                                    0.,
                                )
                                .w_full()
                                .h_full(),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top_0()
                                    .left_0()
                                    .size_full()
                                    .bg(crate::theme::tokens::plate_dim()),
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
                                    .text_size(crate::ui::fs(34.))
                                    .text_color(p.bright)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 46)),
                            )
                            .child(
                                div()
                                    .mt(px(8.))
                                    .font_family(MONO)
                                    .text_size(crate::ui::fs(11.))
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
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.soft)
                        .child("最近更新"),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.dim)
                        .child("RECENT"),
                ),
        );
        for ep in episodes.iter().skip(1).take(6) {
            let click_id = ep.id.clone();
            rail = rail.child(
                div()
                    .id(format!("prec-{}", ep.id))
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .mx(px(28.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("prec-{}", ep.id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = this
                            .library
                            .episodes()
                            .iter()
                            .find(|e| e.id == click_id)
                            .cloned()
                        {
                            this.play_episode(e, cx);
                        }
                    }))
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        34.,
                        &ep.slug,
                        0.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(crate::ui::fs(12.))
                                    .text_color(p.soft)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 34)),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .font_family(MONO)
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.dim)
                                    .child(short(&ep.show, 22).to_uppercase()),
                            ),
                    )
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(crate::ui::fs(10.5))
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
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.soft)
                        .child("推荐播客"),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(crate::ui::fs(11.))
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
                            .episodes()
                            .iter()
                            .find(|e| e.slug == pick_slug)
                            .cloned();
                        if let Some(e) = hit {
                            this.play_episode(e, cx);
                        } else {
                            this.go(Page::Library, cx);
                        }
                    }))
                    .child(ui::cover(self.rt.art(), ui::initial_of(&name), 96., &slug, 0.).w_full())
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(11.))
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
            .when(self.ui.narrow(), |d| d.flex_col().items_stretch())
            .child(poster)
            .child(rail);
        div().flex().flex_col().child(mast).child(row)
    }
}
