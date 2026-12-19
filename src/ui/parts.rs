//! 开关、键值卡、进度线、分隔线与胶囊按钮。

use super::*;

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
pub fn kv_card(p: &Palette, label: &str, value: &str, sub: &str) -> Div {
    let poster = p.pack.poster();
    let mut card = div().flex().flex_col().flex_1().min_w_0();
    if poster {
        // AES-01「去容器」：海报墙下读数卡不留底/描边/圆角/内距，
        // 标签 · 大数字 · 说明直接印在暗房底上，三列靠留白分开。
        card = card.pr(px(8.));
    } else {
        card = card
            .p(px(16.))
            // 真壳 `.stat`：radius 20（console 也是 20，不是直角）
            .rounded(if p.kind == crate::theme::Kind::Console {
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
            .text_size(px(11.))
            .line_height(px(if poster { 17. } else { 17.6 }))
            .text_color(p.muted)
            .child(label.to_string()),
    )
    .child(
        div()
            .mt(px(7.))
            .mb(px(2.))
            .text_size(px(20.))
            .line_height(px(23.))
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
            .text_size(px(11.))
            .line_height(px(15.4))
            .text_color(p.muted)
            .child(sub.to_string()),
    )
}

pub fn meter(p: &Palette, frac: f32, height: f32) -> Div {
    let frac = frac.clamp(0., 1.);
    div()
        .flex()
        .w_full()
        .h(px(height))
        .rounded_full()
        .bg(p.line2)
        .overflow_hidden()
        .child(div().h_full().flex_grow(frac).bg(p.accent))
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
    let base = div()
        .flex()
        .items_center()
        .justify_center()
        .gap(px(6.))
        .h(px(36.))
        .px(px(14.))
        // 主题各自覆盖 `.btn` 圆角：apple / spotify 是 999px 胶囊，news / plate 是直角
        .rounded(px(if p.sharp {
            0.
        } else {
            match p.kind {
                crate::theme::Kind::Apple | crate::theme::Kind::Spotify => 999.,
                crate::theme::Kind::News
                | crate::theme::Kind::Plate
                | crate::theme::Kind::Console => 0.,
                _ => 8.,
            }
        }))
        .border_1()
        .text_size(px(12.5))
        .font_weight(FontWeight::BOLD)
        .cursor_pointer();
    if filled {
        // `.btn.primary`：accent 实心；news 是 ink 实心
        let (bg, fg) = match p.kind {
            crate::theme::Kind::News => (p.ink, p.panel),
            _ => (p.accent, p.on_accent),
        };
        // 实心钮 hover 是「底色换成 accent2」，描边同色跟着走；底色也用 wash 叠一层，
        // 保证按下瞬间不出白闪（透明 wash 在 0 进度时不可见）。
        let edge = if p.kind == crate::theme::Kind::Console {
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
        let (ghost_bg, ghost_line) = if p.pack.poster() {
            (p.panel, p.line)
        } else {
            (crate::theme::tokens::clear(), p.line)
        };
        let hover_line = gpui::Hsla::from(p.accent).opacity(0.45);
        motion.hover_fade(format!("pill-{label}"), p.line, hover_line, p.muted, p.ink)(
            base.bg(ghost_bg)
                .border_color(ghost_line)
                .text_color(p.muted)
                .child(label_node(p, label)),
        )
    }
}
