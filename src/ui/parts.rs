//! 开关、键值卡、进度线、分隔线与胶囊按钮。

use super::*;

/// GPUI 0.3 不支持 `background-clip: text`；把文字按字符拆开，按在整段中的位置
/// 在给定色标（`(0..=1, 0xRRGGBB)`）间线性插值，逐字着色，视觉等价于横向渐变文字。
pub fn text_gradient(
    family: &str,
    text: &str,
    size: f32,
    line_h: f32,
    weight: FontWeight,
    stops: &[(f32, u32)],
) -> Div {
    let chars: Vec<char> = text.chars().collect();
    let n = chars.len().max(1) as f32;
    let mut row = div()
        .flex()
        .items_center()
        .font_family(family)
        .text_size(crate::ui::fs(size))
        .line_height(crate::ui::fs(line_h))
        .font_weight(weight);
    for (i, ch) in chars.iter().enumerate() {
        let u = (i as f32 + 0.5) / n;
        let mut color = stops.last().map(|s| s.1).unwrap_or(0xffffff);
        for w in stops.windows(2) {
            let (p0, c0) = w[0];
            let (p1, c1) = w[1];
            if u >= p0 && u <= p1 {
                let t = if p1 > p0 { (u - p0) / (p1 - p0) } else { 0. };
                let lerp = |a: u32, b: u32| -> u32 {
                    (a as f32 + (b as f32 - a as f32) * t).round() as u32
                };
                let r = lerp((c0 >> 16) & 0xff, (c1 >> 16) & 0xff);
                let g = lerp((c0 >> 8) & 0xff, (c1 >> 8) & 0xff);
                let b = lerp(c0 & 0xff, c1 & 0xff);
                color = (r << 16) | (g << 8) | b;
            }
        }
        let display = if *ch == ' ' {
            "\u{00a0}".to_string()
        } else {
            ch.to_string()
        };
        row = row.child(div().text_color(gpui::rgb(color)).child(display));
    }
    row
}

pub fn switch(p: &Palette, on: bool) -> Div {
    let knob = div()
        .size(px(14.))
        .rounded_full()
        .bg(if on { p.on_accent } else { p.muted })
        .mt(px(1.));
    div()
        .flex()
        .items_center()
        .w(px(34.))
        .h(px(18.))
        .px(px(2.))
        .rounded_full()
        .border_1()
        .border_color(if on { p.accent } else { p.line })
        .bg(if on { p.accent } else { p.panel })
        .when(on, |el| el.justify_end())
        .when(!on, |el| el.justify_start())
        .child(knob)
}

/// 细进度线：底轨 + 已播段。
/// 官方 `.stat` 小卡：上标签、大数字、下说明，三张并排（历史 / 统计页头下面那排）。
/// 历史页的 `.stat`：玻璃主题只在 `#page-stats` 给大号强调样式，历史页走基础
/// `.stat`（20px 数值、20 圆角、无左侧彩条）。
pub fn kv_card_hist(p: &Palette, label: &str, value: &str, sub: &str) -> Div {
    if p.pack == crate::theme::Pack::Glass2 || p.pack == crate::theme::Pack::LiquidGlass {
        let g2 = p.pack == crate::theme::Pack::Glass2;
        return div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .px(px(16.))
            .py(px(18.))
            .rounded(px(20.))
            .border_1()
            .border_color(if g2 {
                crate::theme::tokens::fixed_rgba_ffffffb8()
            } else {
                crate::theme::tokens::fixed_rgba_ffffff1f()
            })
            .bg(if g2 {
                crate::theme::tokens::fixed_rgba_ffffff73()
            } else {
                crate::theme::tokens::fixed_rgba_ffffff0d()
            })
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .child(label.to_string()),
            )
            .child(
                div()
                    .mt(px(7.))
                    .mb(px(2.))
                    .font_family(p.font())
                    .text_size(crate::ui::fs(20.))
                    .line_height(crate::ui::fs(23.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(value.to_string()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .when(!sub.is_empty(), |d| d.child(sub.to_string())),
            );
    }
    kv_card(p, label, value, sub)
}

pub fn kv_card(p: &Palette, label: &str, value: &str, sub: &str) -> Div {
    let poster = p.pack.poster();
    if p.pack == crate::theme::Pack::Surveillance {
        // 真壳 `.stat`：直角框 + 左侧 2px 红竖条；label 等宽 11，数值 Bahnschrift 30 粗体。
        return div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .overflow_hidden()
            .px(px(16.))
            .py(px(14.))
            .border_1()
            .border_color(p.line)
            .bg(crate::theme::tokens::fixed_rgba_0e1311ff())
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .bottom(px(0.))
                    .w(px(2.))
                    .bg(p.accent),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(label.to_string()),
            )
            .child(
                div()
                    .mt(px(5.))
                    .mb(px(2.))
                    .font_family(p.font())
                    .text_size(crate::ui::fs(30.))
                    .line_height(crate::ui::fs(34.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.bright)
                    .child(value.to_string()),
            )
            .child(
                div()
                    .mt(px(2.))
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.dim)
                    .when(!sub.is_empty(), |d| d.child(sub.to_string())),
            );
    }
    if p.pack == crate::theme::Pack::Glass2 {
        // 真壳 glass2 `#page-stats .stat`：白玻璃圆角 22，左缘 2px 蓝→粉竖条，
        // 数值 32 粗体，眉标 0.16em 大写。
        return div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .overflow_hidden()
            .px(px(22.))
            .py(px(20.))
            .rounded(px(22.))
            .border_1()
            .border_color(crate::theme::tokens::white_80())
            .bg(gpui::linear_gradient(
                160.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff99(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff40(), 1.),
            ))
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .bottom(px(0.))
                    .w(px(2.))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_4d6bff(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_ff9ec7(), 1.),
                    )),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .child(tracked(label)),
            )
            .child(
                div()
                    .mt(px(8.))
                    .mb(px(4.))
                    .text_size(crate::ui::fs(32.))
                    .line_height(crate::ui::fs(36.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.ink)
                    .child(value.to_string()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .when(!sub.is_empty(), |d| d.child(sub.to_string())),
            );
    }
    if p.pack == crate::theme::Pack::LiquidGlass {
        // 真壳 liquid-glass `#page-stats .stat`：圆角 24、p22/24、左缘 3px accent→accent2，
        // 数值 30 粗体渐变文字（GPUI 无渐变文字，取最亮端近白青色）。
        return div()
            .relative()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .overflow_hidden()
            .px(px(24.))
            .py(px(22.))
            .rounded(px(24.))
            .border_1()
            .border_color(crate::theme::tokens::fixed_rgba_ffffff29())
            .bg(gpui::linear_gradient(
                155.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a12204d(), 1.),
            ))
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .bottom(px(0.))
                    .w(px(3.))
                    .bg(gpui::linear_gradient(
                        180.,
                        gpui::linear_color_stop(p.accent, 0.),
                        gpui::linear_color_stop(p.accent2, 1.),
                    )),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(crate::theme::tokens::fixed_rgb_9db3d4())
                    .child(tracked(label)),
            )
            .child(div().mt(px(10.)).mb(px(4.)).child(text_gradient(
                p.font(),
                value,
                30.,
                34.,
                FontWeight::BOLD,
                &[(0., 0xffffff), (0.55, 0xa8e6ff), (1., 0xcdbcff)],
            )))
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(crate::theme::tokens::fixed_rgb_8ea6c6())
                    .when(!sub.is_empty(), |d| d.child(sub.to_string())),
            );
    }
    let mut card = div().flex().flex_col().flex_1().min_w_0();
    if poster {
        // AES-01「去容器」：海报墙下读数卡不留底/描边/圆角/内距，
        // 标签 · 大数字 · 说明直接印在暗房底上，三列靠留白分开。
        card = card.pr(px(8.));
    } else {
        card = card
            .p(px(16.))
            // 真壳 `.stat`：radius 20（console 也是 20，不是直角）
            .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                px(16.)
            } else if p.kind == crate::theme::Kind::Console {
                px(20.)
            } else {
                p.r(12.)
            })
            .border_1()
            .border_color(p.line)
            .bg(p.panel);
    }
    card.child(
        div()
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(if poster { 17. } else { 17.6 }))
            .text_color(p.muted)
            .child(label.to_string()),
    )
    .child(
        div()
            .mt(px(7.))
            .mb(px(2.))
            .text_size(crate::ui::fs(20.))
            .line_height(crate::ui::fs(23.))
            .font_weight(if poster {
                FontWeight::EXTRA_BOLD
            } else {
                FontWeight::BOLD
            })
            .text_color(p.ink)
            .child(value.to_string()),
    )
    .child(
        div()
            .mt(px(6.))
            .text_size(crate::ui::fs(11.))
            .line_height(crate::ui::fs(15.4))
            .text_color(p.muted)
            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
    )
}

pub fn meter(p: &Palette, frac: f32, height: f32) -> Div {
    let frac = frac.clamp(0., 1.);
    let surv = p.pack == crate::theme::Pack::Surveillance;
    let radius = if p.sharp { px(0.) } else { px(999.) };
    let g2 = p.pack == crate::theme::Pack::Glass2;
    let fill = div()
        .h_full()
        .flex_grow(frac)
        .rounded(radius)
        .when(g2, |d| {
            d.bg(gpui::linear_gradient(
                90.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_4d6bff(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_ff9ec7(), 1.),
            ))
        })
        .when(!g2, |d| d.bg(p.accent))
        .when(surv, |d| {
            d.shadow(vec![
                gpui::BoxShadow::new(px(0.), px(0.), gpui::Hsla::from(p.accent.opacity(0.6)))
                    .blur_radius(px(8.)),
            ])
        });
    div()
        .flex()
        .w_full()
        .h(px(height))
        .rounded(radius)
        .bg(if surv {
            crate::theme::tokens::fixed_rgba_1f2723ff()
        } else {
            p.line2
        })
        .when(!surv, |d| d.overflow_hidden())
        .child(fill)
        .child(div().h_full().flex_grow(1. - frac))
}

/// 会「补间」的进度条：两次 tick 之间沿上一帧比例线性插值，视觉上不再一格一格跳。
/// `key` 必须在这个进度条上唯一且稳定（同 key 被两处复用会互相抢上一帧值）。
/// 播控条这类长期可见的进度用它；列表里的静态进度仍用 `meter`（不做无谓动画）。
pub fn meter_anim(
    motion: &crate::motion::Motion,
    p: &Palette,
    frac: f32,
    height: f32,
    key: &'static str,
) -> impl gpui::IntoElement {
    let anim = motion.ratio(key, frac);
    let (from, to) = (anim.from, anim.to);
    div()
        .flex()
        .w_full()
        .h(px(height))
        .rounded_full()
        .bg(p.line2)
        .overflow_hidden()
        .child(div().h_full().flex_grow(to).bg(p.accent).with_animation(
            anim.id,
            gpui::Animation::new(crate::motion::anim_dur(50)).with_easing(|d| d),
            move |d, t| d.flex_grow(from + (to - from) * t),
        ))
        .child(div().h_full().flex_grow(1. - to))
}

pub fn hairline(p: &Palette) -> Div {
    div().h(px(1.)).w_full().bg(p.line)
}

pub fn pill_button(motion: &crate::motion::Motion, p: &Palette, label: &str, filled: bool) -> Div {
    // 官方 `player.css`：`.btn{height:var(--ctl-h) 36px;padding:0 14px;border-radius:8px;
    // font-size:var(--fs-caption) 12.5;font-weight:700;border:1px solid transparent;gap:8px}`
    let custom = p.skeleton.is_some();
    let base = div()
        .flex()
        .items_center()
        .justify_center()
        .gap(px(6.))
        .h(px(36.))
        .px(if custom {
            p.recipe_padding("button", 14.)
        } else {
            px(14.)
        })
        // 主题各自覆盖 `.btn` 圆角：apple / spotify 是 999px 胶囊，news / plate 是直角
        .rounded(if custom {
            p.recipe_radius("button", 8.)
        } else {
            px(if p.pack == crate::theme::Pack::MinimalMaxi {
                // 真壳 minimal-maxi `.btn`：无衬线大写胶囊（border-radius 999px）。
                999.
            } else if p.pack.island() {
                // Glass2 / LiquidGlass `.btn` 统一胶囊圆角。
                999.
            } else if p.sharp {
                0.
            } else {
                match p.kind {
                    crate::theme::Kind::Apple | crate::theme::Kind::Spotify => 999.,
                    crate::theme::Kind::News
                    | crate::theme::Kind::Plate
                    | crate::theme::Kind::Console => 0.,
                    _ => 8.,
                }
            })
        })
        .border(if custom {
            p.recipe_border_width("button", 1.)
        } else {
            px(1.)
        })
        .text_size(crate::ui::fs(12.5))
        .font_weight(FontWeight::BOLD)
        .cursor_pointer();
    if filled {
        // `.btn.primary`：accent 实心；news 是 ink 实心
        let (mut bg, mut fg) = if p.pack == crate::theme::Pack::MinimalMaxi {
            // 真壳 minimal-maxi `.btn.primary`：墨黑底白字（红色只用于眉标/进度）。
            (p.ink, p.panel)
        } else {
            match p.kind {
                crate::theme::Kind::News => (p.ink, p.panel),
                _ => (p.accent, p.on_accent),
            }
        };
        if custom {
            // 自定义主题：`button` Recipe 的 surface/text 覆盖实心按钮底色与字色。
            if let Some(v) = p.recipe_surface("button") {
                bg = v;
            }
            if let Some(v) = p.recipe_text("button") {
                fg = v;
            }
        }
        // 实心钮 hover 是「底色换成 accent2」，描边同色跟着走；底色也用 wash 叠一层，
        // 保证按下瞬间不出白闪（透明 wash 在 0 进度时不可见）。
        let edge = if custom {
            p.recipe_border("button").unwrap_or(bg)
        } else if p.kind == crate::theme::Kind::Console {
            p.accent_ink
        } else {
            bg
        };
        // Folia 海报墙：真壳 `.btn.primary` hover 只上移 1px，不变底色/字色
        // （accent2 紫色是主色之外的装饰色，拿来做按钮 hover 会非常跳）
        if p.pack.poster() {
            base.bg(bg)
                .border_color(edge)
                .text_color(fg)
                .child(label_node(p, label))
        } else {
            motion.hover_fade(
                format!("pill-fill-{label}"),
                edge,
                p.accent2,
                fg,
                p.on_accent,
            )(
                base.relative()
                    .bg(bg)
                    .border_color(edge)
                    .text_color(fg)
                    .child(motion.hover_wash(
                        format!("pill-fill-bg-{label}"),
                        gpui::Hsla::from(p.accent2),
                        px(if p.kind == crate::theme::Kind::Console {
                            0.
                        } else {
                            999.
                        }),
                    ))
                    .child(label_node(p, label)),
            )
        }
    } else {
        let mx = p.pack == crate::theme::Pack::MinimalMaxi;
        let (ghost_bg, ghost_line) = if p.pack.poster() {
            (p.panel, p.line)
        } else {
            (crate::theme::tokens::clear(), p.line)
        };
        let hover_line = gpui::Hsla::from(p.accent).opacity(0.45);
        if mx {
            // 真壳 minimal-maxi `.btn` 非主按钮：黑描边胶囊 + 黑字。
            motion.hover_fade(format!("pill-{label}"), p.ink, p.accent, p.ink, p.accent)(
                base.bg(ghost_bg)
                    .border_color(p.ink)
                    .text_color(p.ink)
                    .child(label_node(p, label)),
            )
        } else if p.pack.island() {
            // 真壳 `.btn`：Glass2 白玻璃实底 / LiquidGlass 白 7% 玻璃，胶囊、亮字。
            let g2 = p.pack == crate::theme::Pack::Glass2;
            let (bg, line, ink) = if g2 {
                (
                    crate::theme::tokens::fixed_rgba_ffffff9e(),
                    crate::theme::tokens::white_80(),
                    crate::theme::tokens::fixed_rgb_16223a(),
                )
            } else {
                (
                    crate::theme::tokens::fixed_rgba_ffffff12(),
                    crate::theme::tokens::fixed_rgba_ffffff29(),
                    p.ink,
                )
            };
            motion.hover_fade(format!("pill-{label}"), line, hover_line, ink, ink)(
                base.bg(bg)
                    .border_color(line)
                    .text_color(ink)
                    .child(label_node(p, label)),
            )
        } else {
            let surface = if custom {
                p.recipe_surface("button").unwrap_or(ghost_bg)
            } else {
                ghost_bg
            };
            let line = if custom {
                p.recipe_border("button").unwrap_or(ghost_line)
            } else {
                ghost_line
            };
            let ink = if custom {
                p.recipe_text("button").unwrap_or(p.muted)
            } else {
                p.muted
            };
            motion.hover_fade(format!("pill-{label}"), line, hover_line, ink, p.ink)(
                base.bg(surface)
                    .border_color(line)
                    .text_color(ink)
                    .child(label_node(p, label)),
            )
        }
    }
}
