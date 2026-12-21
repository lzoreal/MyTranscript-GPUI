//! 节目页 — 节目级设置卡（倍速菜单 / 开关 / 跳过头尾步进）。

use super::super::*;
use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use gpui::{BoxShadow, Context, Div, FontWeight, Hsla, div, point, px};

impl AppState {
    /// 底部全宽卡：这档节目的设置（只影响本节目）。
    pub(in crate::pages) fn show_settings_card(
        &mut self,
        p: &Palette,
        slug: &str,
        cx: &mut Context<Self>,
    ) -> Div {
        let pref = self.show_pref(slug);
        let speed_ctl = self.show_speed_ctl(p, slug, pref.speed, cx);
        let eq_ctl = self.show_eq_ctl(p, slug, pref.eq, cx);
        let auto_ctl = self.show_switch_ctl(p, slug, "auto", pref.auto_download, cx);
        let notify_ctl = self.show_switch_ctl(p, slug, "notify", pref.notify, cx);
        let intro_ctl = self.show_skip_ctl(p, slug, 0, pref.skip_intro, cx);
        let outro_ctl = self.show_skip_ctl(p, slug, 1, pref.skip_outro, cx);

        let right_note = div()
            .text_size(px(11.))
            .text_color(p.muted)
            .when(p.pack.poster(), |d| {
                d.font_family(crate::pages::MONO)
                    .text_size(px(11.5))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(crate::theme::tokens::fixed_rgba_f7f4ee73())
            })
            .child("只影响本节目");
        let poster = p.pack.poster();
        let mut card = div()
            .flex()
            .flex_col()
            .w_full()
            .mt(px(if poster { 34. } else { 16. }))
            .when(poster, |d| {
                d.p(px(0.))
                    .border_0()
                    .rounded(px(0.))
                    .bg(crate::theme::tokens::clear())
            })
            .when(!poster, |d| {
                d.p(px(18.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line)
                    .rounded(if p.sharp { px(0.) } else { px(12.) })
            })
            .child(self.show_card_title(
                p,
                "这档节目的设置",
                None,
                Some(right_note.into_any_element()),
            ));
        card = card
            .child(setting_row(
                p,
                "播放速度",
                "进入本节目时使用；播放器里改速度只影响本次",
                speed_ctl,
                poster,
            ))
            .child(setting_row(
                p,
                "音效预设",
                "点一下循环切换：人声增强提亮 2.8kHz 并切掉低频轰鸣，护耳压刺耳齿音",
                eq_ctl,
                poster,
            ))
            .child(setting_row(
                p,
                "自动下载新集",
                "只对刷新发现的新单集生效",
                auto_ctl,
                poster,
            ))
            .child(setting_row(
                p,
                "新集通知",
                "这档节目有新集时发通知",
                notify_ctl,
                poster,
            ))
            .child(setting_row(
                p,
                "跳过开头",
                "从第几秒开始播放，0 表示关闭",
                intro_ctl,
                poster,
            ))
            .child(setting_row(
                p,
                "跳过结尾",
                "剩余多少秒时结束或续播，0 表示关闭",
                outro_ctl,
                poster,
            ));
        card
    }

    fn show_switch_ctl(
        &mut self,
        p: &Palette,
        slug: &str,
        which: &'static str,
        on: bool,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let slug = slug.to_string();
        let id_str = if which == "auto" {
            "show-sw-auto"
        } else {
            "show-sw-notify"
        };
        div()
            .id(id_str)
            .flex()
            .items_center()
            .w(px(36.))
            .h(px(20.))
            .px(px(2.))
            .rounded(p.r(8.))
            .border_1()
            .border_color(if on { p.accent.opacity(0.65) } else { p.line })
            .bg(if on { p.accent.opacity(0.22) } else { p.panel })
            .cursor_pointer()
            .when(on, |el| el.justify_end())
            .when(!on, |el| el.justify_start())
            .child(
                div()
                    .size(px(14.))
                    .rounded_full()
                    .bg(if on { p.accent } else { p.muted }),
            )
            .on_click(cx.listener(move |this, _, _, cx| {
                let s = slug.clone();
                let cur = this.show_pref(&s);
                let next_val = if which == "auto" {
                    !cur.auto_download
                } else {
                    !cur.notify
                };
                this.set_show_pref(
                    &s,
                    move |pf| {
                        if which == "auto" {
                            pf.auto_download = next_val;
                        } else {
                            pf.notify = next_val;
                        }
                    },
                    cx,
                );
            }))
    }

    fn show_skip_ctl(
        &mut self,
        p: &Palette,
        slug: &str,
        which: usize,
        value: u32,
        cx: &mut Context<Self>,
    ) -> Div {
        let dec_slug = slug.to_string();
        let inc_slug = slug.to_string();
        let h = px(32.);
        div()
            .flex()
            .items_center()
            .h(h)
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line)
            .overflow_hidden()
            .child(
                div()
                    .id(("show-step-dec", which))
                    .size(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .font_family(MONO)
                    .text_size(px(14.))
                    .text_color(if value == 0 { p.dim } else { p.muted })
                    .cursor_pointer()
                    .child("−")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let s = dec_slug.clone();
                        this.set_show_pref(
                            &s,
                            move |pf| {
                                let f = if which == 0 {
                                    &mut pf.skip_intro
                                } else {
                                    &mut pf.skip_outro
                                };
                                *f = f.saturating_sub(5).min(600);
                            },
                            cx,
                        );
                    })),
            )
            .child(
                div()
                    .w(px(48.))
                    .h_full()
                    .flex()
                    .items_center()
                    .justify_center()
                    .border_l_1()
                    .border_r_1()
                    .border_color(p.line)
                    .font_family(MONO)
                    .text_size(px(12.))
                    .text_color(if value == 0 { p.dim } else { p.ink })
                    .child(format!("{value}")),
            )
            .child(
                div()
                    .id(("show-step-inc", which))
                    .size(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .font_family(MONO)
                    .text_size(px(14.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child("＋")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let s = inc_slug.clone();
                        this.set_show_pref(
                            &s,
                            move |pf| {
                                let f = if which == 0 {
                                    &mut pf.skip_intro
                                } else {
                                    &mut pf.skip_outro
                                };
                                *f = f.saturating_add(5).min(600);
                            },
                            cx,
                        );
                    })),
            )
    }

    fn show_eq_ctl(
        &mut self,
        p: &Palette,
        slug: &str,
        eq: u8,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let names = crate::audio::EQ_NAMES;
        let cur = (eq as usize).min(names.len() - 1);
        let label = names[cur];
        let key = "show-eq-btn";
        let slug = slug.to_string();
        let hover_col = self.rt.motion().hover_color(key, p.ink, p.accent);
        div()
            .relative()
            .id(key)
            .tooltip(ui::tip("点击切换本节目音效预设（3 段 EQ，进节目自动套用）"))
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(32.))
            .px(px(12.))
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("show-eq-border", p.line, p.accent),
            )
            .rounded(p.r(8.))
            .text_size(px(11.5))
            .text_color(hover_col)
            .cursor_pointer()
            .child(label)
            .child(icons::icon("chevron_right", 10., p.muted))
            .child(self.rt.motion().hover_probe(key, key))
            .on_click(cx.listener(move |this, _, _, cx| {
                let s = slug.clone();
                let next = ((cur + 1) % names.len()) as u8;
                let name = names[next as usize];
                this.set_show_pref(&s, move |pf| pf.eq = next, cx);
                this.toast(format!("本节目音效：{name}"), cx);
            }))
    }

    fn show_speed_ctl(
        &mut self,
        p: &Palette,
        slug: &str,
        speed: f32,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        const OPTS: [f32; 9] = crate::app::SPEED_RATES;
        let effective = if speed > 0.0 { speed } else { 1.0 };
        let label = crate::app::speed_label(effective);
        let key = "show-speed-btn";
        let hover_col = self.rt.motion().hover_color(key, p.muted, p.ink);
        let ctl = div()
            .relative()
            .id(key)
            .tooltip(ui::tip("点击选择本节目固定倍速（进入该节目自动套用）"))
            .flex()
            .items_center()
            .gap(px(8.))
            .h(px(32.))
            .px(px(12.))
            .border_1()
            .border_color(if self.ui.show_speed_menu().is_some() {
                p.accent
            } else {
                p.line
            })
            .rounded(p.r(8.))
            .font_family(MONO)
            .text_size(px(11.))
            .text_color(hover_col)
            .cursor_pointer()
            .child(label)
            .child(icons::icon("chev-d", 10., p.muted))
            .child(self.rt.motion().hover_probe(key, key))
            .on_click(cx.listener(move |this, ev: &gpui::ClickEvent, window, cx| {
                let pos = ev.position();
                let mw = 112.;
                let n = OPTS.len() as f32;
                let mh = 8. + n * 28.;
                let vp = (
                    f32::from(window.viewport_size().width).max(320.),
                    f32::from(window.viewport_size().height).max(240.),
                );
                let anchor = crate::place::Rect::new(pos.x.as_f32() - 40., pos.y.as_f32(), 80., 0.);
                let pl = crate::place::place(
                    anchor,
                    (mw, mh),
                    vp,
                    crate::place::Side::Bottom,
                    crate::place::AlignX::Start,
                    8.,
                    14.,
                );
                *this.ui.show_speed_menu_mut() = Some((pl.x, pl.y, pl.w, pl.h));
                cx.notify();
            }));
        let mut wrap = ctl;
        if let Some((x, y, w, _)) = self.ui.show_speed_menu() {
            let w = w.max(112.);
            let slug = slug.to_string();
            let mut menu = div()
                .flex()
                .flex_col()
                .py(px(4.))
                .w(px(w))
                .bg(p.panel)
                .border_1()
                .border_color(p.line)
                .rounded(px(if p.sharp { 0. } else { 4. }));
            if !p.sharp {
                menu = menu.shadow(vec![
                    BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(26.)),
                ]);
            }
            for (i, v) in OPTS.iter().enumerate() {
                let on = (effective - v).abs() < 0.01;
                let vals = *v;
                let slug = slug.clone();
                menu = menu.child(
                    div()
                        .id(("show-speed-opt", i))
                        .h(px(28.))
                        .px(px(10.))
                        .flex()
                        .items_center()
                        .text_size(px(12.))
                        .font_family(MONO)
                        .text_color(if on { p.accent_ink } else { p.ink })
                        .when(on, |d| d.bg(p.accent.opacity(0.12)))
                        .cursor_pointer()
                        .relative()
                        .child(self.rt.motion().hover_wash(
                            format!("show-speed-opt-{i}"),
                            Hsla::from(p.wash()),
                            p.r(0.),
                        ))
                        .child(crate::app::speed_label(vals))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let s = slug.clone();
                            this.set_show_pref(&s, move |pf| pf.speed = vals, cx);
                            *this.ui.show_speed_menu_mut() = None;
                            this.toast(
                                format!("本节目倍速：{}", crate::app::speed_label(vals)),
                                cx,
                            );
                            cx.notify();
                        })),
                );
            }
            wrap = wrap.child(
                gpui::deferred(gpui::anchored().position(point(px(x), px(y))).child(menu))
                    .with_priority(41),
            );
        }
        wrap
    }
}

/// 设置行：左侧标题 + 说明，右侧控件；底边细线。
fn setting_row(p: &Palette, title: &str, desc: &str, ctl: impl IntoElement, poster: bool) -> Div {
    div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(16.))
        .w_full()
        .py(px(14.))
        .when(poster, |d| d.px(px(4.)))
        .border_b_1()
        .border_color(if poster {
            crate::theme::tokens::white_08()
        } else {
            p.line
        })
        .child(
            div()
                .flex()
                .flex_col()
                .gap(px(3.))
                .min_w(px(0.))
                .child(
                    div()
                        .font_family("Segoe UI")
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .font_family("Segoe UI")
                        .text_size(px(11.5))
                        .line_height(px(18.4))
                        .text_color(p.muted)
                        .child(desc.to_string()),
                ),
        )
        .child(div().flex_none().child(ctl))
}
