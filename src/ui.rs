//! 复用件：字距、眉标、分区标题、芯片、生成封面、开关、进度线。

use gpui::prelude::*;
use gpui::{AnimationExt, Div, FontWeight, div, linear_color_stop, linear_gradient, px, rgb, rgba};

use crate::icons;
use crate::theme::{self, Palette};

pub const SERIF: &str = "Georgia";

/// GPUI 0.3 的 TextStyle 没有 letter-spacing，这里用 U+2009（thin space）
/// 逐字插空模拟 `.18em` 字距，用于全大写眉标与小标签。
pub fn tracked(text: &str) -> String {
    let mut out = String::with_capacity(text.len() * 2);
    for (i, ch) in text.chars().enumerate() {
        if i > 0 {
            out.push('\u{2009}');
        }
        out.push(ch);
    }
    out
}

pub fn eyebrow(p: &Palette, text: &str) -> Div {
    div()
        .text_size(px(10.))
        .text_color(p.muted)
        .font_weight(FontWeight::MEDIUM)
        .child(tracked(text))
}

/// 大标题：Georgia 衬线，页面头统一用它。
/// 文本里有没有汉字。
pub fn has_cjk(s: &str) -> bool {
    s.chars()
        .any(|c| matches!(c, '\u{3400}'..='\u{4dbf}' | '\u{4e00}'..='\u{9fff}'))
}

/// 标题字体：衬线主题下 Georgia 没有汉字，会回退成系统无衬线（比真站粗一档）。
/// 含汉字时改用宋体，拉丁仍交给 Georgia，等价于真站的 `Georgia, Songti SC` 回退链。
pub fn head_font(p: &Palette, text: &str) -> &'static str {
    if matches!(
        p.kind,
        crate::theme::Kind::Prototype
            | crate::theme::Kind::News
            | crate::theme::Kind::Plate
            | crate::theme::Kind::Console
    ) && has_cjk(text)
    {
        return "SimSun";
    }
    p.font()
}

pub fn display(p: &Palette, text: &str, size: f32) -> Div {
    div()
        .font_family(head_font(p, text))
        .text_size(px(size))
        .text_color(p.ink)
        .child(text.to_string())
}

pub fn section_head(p: &Palette, title: &str, tail: &str, accent_tail: bool) -> Div {
    // 主题包：小节题改成「上细线 + 字号收小 + 等宽尾巴」，玻璃包再轻一点
    if p.pack != crate::theme::Pack::None {
        let small = p.pack.mono();
        return div()
            .flex()
            .items_baseline()
            .justify_between()
            .pt(px(8.))
            .pb(px(7.))
            .border_t_1()
            .border_color(if p.pack.island() { p.line2 } else { p.line })
            .child(
                div()
                    .when(small, |d| d.font_family("Consolas").text_size(px(11.)))
                    .when(!small, |d| d.font_family(p.font()).text_size(px(13.)))
                    .text_color(p.ink)
                    .child(if small {
                        tracked(&title.to_uppercase())
                    } else {
                        title.to_string()
                    }),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(10.))
                    .text_color(if accent_tail { p.accent } else { p.muted })
                    .child(tracked(tail)),
            );
    }
    // console：`.section-title` 是等宽大写 + 上细线；plate：`.ledger-section h3` 是 12px 衬线。
    if p.kind == crate::theme::Kind::Console {
        return div()
            .flex()
            .items_center()
            .justify_between()
            .pt(px(9.))
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(tracked(&title.to_uppercase())),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(10.5))
                    .text_color(if accent_tail { p.accent2 } else { p.dim })
                    .child(tracked(tail)),
            );
    }
    div()
        .flex()
        .items_end()
        .justify_between()
        .pb(px(8.))
        .border_b_1()
        .border_color(if p.kind == crate::theme::Kind::Plate {
            p.line2
        } else {
            p.line
        })
        .child(if p.kind == crate::theme::Kind::Plate {
            div()
                .font_family(p.font())
                .text_size(px(12.))
                .text_color(p.soft)
                .child(title.to_string())
        } else {
            display(p, title, 19.)
        })
        .child(
            div()
                .text_size(px(10.5))
                .text_color(if accent_tail { p.accent2 } else { p.muted })
                .child(tail.to_string()),
        )
}

/// 页面头：眉标 + 衬线大标题 + 说明 + 右侧统计。
pub fn page_head(
    p: &Palette,
    kicker: &str,
    title: &str,
    sub: &str,
    right: impl IntoElement,
) -> Div {
    // 官方 console：`.page-head{…margin-bottom:20px}` 无底线，`h1{font:400 26px/1.12 var(--serif)}`，
    // eyebrow 是 `.mono` 10.5 加字距，副标 12.5 muted。
    if p.kind == crate::theme::Kind::Console {
        return div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .mb(px(20.))
            .flex_wrap()
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    // 真壳实测（1120）：eyebrow 132..147.4（11/800 accent，字距），
                    // h1 154.4..183.5（26/1.12），subtitle 189.5..209.5（12.5）；
                    // 三段都写死行高，页头总高恰好 78，卡片才能落在 y=230。
                    .child(
                        div()
                            .h(px(15.))
                            .flex()
                            .items_center()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(tracked(kicker)),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .line_height(px(29.))
                            .font_family(head_font(p, title))
                            .text_size(px(26.))
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .h(px(20.))
                            .text_size(px(12.5))
                            .text_color(p.muted)
                            .child(sub.to_string()),
                    ),
            )
            .child(right);
    }
    div()
        .flex()
        .flex_wrap()
        .items_end()
        .justify_between()
        .gap(px(16.))
        .pb(px(14.))
        .border_b_1()
        .border_color(p.ink)
        .child(
            div()
                .flex()
                .flex_col()
                .items_start()
                .flex_shrink_1()
                .min_w(px(0.))
                .child(eyebrow(p, kicker))
                .child(
                    div()
                        .mt(px(6.))
                        .font_family(head_font(p, title))
                        .text_size(px(38.))
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(sub.to_string()),
                ),
        )
        .child(right)
}

/// 按钮/芯片文字：console 主题是等宽 + 加字距的小标签（`.btn` 的 mono/uppercase 覆盖）。
fn label_node(p: &Palette, label: &str) -> Div {
    if p.kind == crate::theme::Kind::Console {
        div()
            .font_family("Consolas")
            .text_size(px(10.5))
            .child(tracked(label))
    } else {
        div().child(label.to_string())
    }
}

pub fn chip(p: &Palette, label: &str, active: bool) -> Div {
    let base = div()
        .flex()
        .items_center()
        .gap(px(5.))
        .h(px(28.))
        .px(px(11.))
        .rounded(if p.sharp { px(0.) } else { px(999.) })
        .border_1()
        .text_size(px(11.5))
        .cursor_pointer()
        .child(label_node(p, label));
    if active {
        // `.chip.active`：默认 accent 实心；news 是 ink 实心；console 是透明底 + accent 描边
        match p.kind {
            crate::theme::Kind::News => base.border_color(p.ink).bg(p.ink).text_color(p.panel),
            crate::theme::Kind::Console => base
                .border_color(p.accent_ink)
                .bg(p.accent.opacity(0.1))
                .text_color(p.bright),
            _ => base
                .border_color(p.accent)
                .bg(p.accent)
                .text_color(p.on_accent),
        }
    } else {
        base.border_color(p.line)
            .bg(p.panel)
            .text_color(p.muted)
            .hover(|s| s.border_color(p.accent).text_color(p.ink))
    }
}

/// 原型 `#pv-cover` 的芯片：`.pv-sec .chip{height:40px;padding:0 14px;border-radius:14px;
/// background:color-mix(in oklab, var(--t1) 6%, transparent);font-size:13px;font-weight:500;gap:7px}`。
/// 播放器覆盖层的八枚芯片按它做，别跟页面上的小 chip 混用。
/// `#pv-cover` 底部那条里的小芯片（真壳底部播放器：−15″ / +30″ / 摘录 这类 26 高的描边钮）。
/// 播放器覆盖层右下那排速控芯片（真壳 `.dockquickbtn`）。
/// 原型/苹果/Spotify 是 999 胶囊（32 高、透明边框、hover 才描边），
/// 报纸/影集/播控台是直角（28/28/26 高、常驻 line2 边框、mono 大写 + 字距）。
/// `on` 对应真壳 `.dockquickbtn.on`：accent 字色 + 52% accent 描边 + 7% accent 底。
pub fn mini_chip_on(p: &Palette, id: &'static str, label: &str, on: bool) -> gpui::Stateful<Div> {
    let pill = matches!(
        p.kind,
        crate::theme::Kind::Prototype | crate::theme::Kind::Apple | crate::theme::Kind::Spotify
    );
    let h = match p.kind {
        crate::theme::Kind::Console | crate::theme::Kind::News | crate::theme::Kind::Plate => 26.,
        _ => 32.,
    };
    let r = if pill { px(999.) } else { px(0.) };
    let mut c = div()
        .id(id)
        .relative()
        .flex()
        .items_center()
        .justify_center()
        .h(px(h))
        .px(px(8.))
        .rounded(r)
        .border_1()
        .border_color(if on {
            p.accent.opacity(0.52)
        } else if pill {
            rgba(0x00000000)
        } else {
            p.line2
        })
        .text_size(px(11.))
        .font_family(crate::pages::MONO)
        .text_color(if on { p.accent } else { p.muted })
        .cursor_pointer()
        .hover(|s| s.border_color(p.line).text_color(p.ink))
        .child(crate::motion::hover_wash(
            id,
            gpui::Hsla::from(p.wash()),
            r,
        ))
        .child(label.to_string());
    if on {
        c = c.bg(p.accent.opacity(0.07));
    }
    c
}

/// 真壳 `.skipbtn`（−15″ / +30″）：36×36、直角、边框透明（console 主题连底都没有），
/// mono 11、dim 字色，hover 才上 accent。
pub fn skip_btn(p: &Palette, id: &'static str, label: &str) -> gpui::Stateful<Div> {
    div()
        .id(id)
        .size(px(36.))
        .flex()
        .items_center()
        .justify_center()
        .rounded(
            if p.kind == crate::theme::Kind::Console
                || p.kind == crate::theme::Kind::News
                || p.kind == crate::theme::Kind::Plate
            {
                px(0.)
            } else {
                px(999.)
            },
        )
        .border_1()
        .border_color(rgba(0x00000000))
        .text_size(px(11.))
        .font_family(crate::pages::MONO)
        .text_color(p.muted)
        .cursor_pointer()
        .hover(|s| s.text_color(p.accent).border_color(p.accent.opacity(0.5)))
        .child(label.to_string())
}

pub fn mini_chip(p: &Palette, id: &'static str, label: &str) -> gpui::Stateful<Div> {
    mini_chip_on(p, id, label, false)
}

pub fn pv_chip(p: &Palette, icon: &str, label: &str) -> Div {
    div()
        .flex()
        .items_center()
        .gap(px(7.))
        .h(px(40.))
        .px(px(14.))
        .rounded(px(14.))
        .bg(p.ink.opacity(0.06))
        .text_size(px(13.))
        .font_weight(FontWeight::MEDIUM)
        .text_color(p.ink)
        .cursor_pointer()
        .hover(|s| s.bg(p.ink.opacity(0.12)))
        .child(icons::icon(icon, 18., p.ink))
        .child(label.to_string())
}

pub fn mini_chip_icon(
    p: &Palette,
    id: &'static str,
    icon: &str,
    label: &str,
) -> gpui::Stateful<Div> {
    div()
        .id(id)
        .flex()
        .items_center()
        .justify_center()
        .gap(px(6.))
        .h(px(34.))
        .px(px(14.))
        .rounded(if p.sharp { px(0.) } else { px(4.) })
        .border_1()
        .border_color(p.line)
        .text_size(px(11.))
        .text_color(p.muted)
        .cursor_pointer()
        .hover(|s| s.border_color(p.ink).text_color(p.ink))
        .child(icons::icon(icon, 13., p.muted))
        .child(label.to_string())
}

pub fn ghost_chip(p: &Palette, icon: &str, label: &str) -> Div {
    div()
        .flex()
        .items_center()
        .gap(px(6.))
        .h(px(28.))
        .px(px(10.))
        .rounded(if p.sharp { px(0.) } else { px(999.) })
        .border_1()
        .border_color(p.line)
        .text_size(px(11.5))
        .text_color(p.muted)
        .cursor_pointer()
        .hover(|s| s.border_color(p.accent).text_color(p.ink))
        .child(icons::icon(icon, 13., p.muted))
        .child(label_node(p, label))
}

/// 封面：真站画的是 feed artwork（`.podart img`），本地没有时退回渐变 + 首字母。
/// `seed` 是节目 slug / 在线结果的 key；`art::` 里登记过就画 `<img>`，否则画生成封面。
pub fn cover(initial: &str, size: f32, seed: &str, radius: f32) -> Div {
    let (a, b) = theme::gradient_for(seed);
    let base = div()
        .size(px(size))
        .flex_shrink_0()
        .rounded(px(radius))
        .overflow_hidden()
        .bg(linear_gradient(
            135.,
            linear_color_stop(rgb(a), 0.),
            linear_color_stop(rgb(b), 1.),
        ))
        .flex()
        .items_center()
        .justify_center();
    if let Some(pic) = crate::art::bitmap(seed) {
        return base.child(
            gpui::img(pic)
                .object_fit(gpui::ObjectFit::Cover)
                .size_full(),
        );
    }
    base.child(
        div()
            .font_family(SERIF)
            .text_size(px((size * 0.36).min(120.)))
            .text_color(rgba(0xffffffe8))
            .child(initial.to_string()),
    )
}

/// 非方形封面（真壳 `.pod-art` 329×185）：有真图就 Cover 填满，没有就渐变 + 首字母。
pub fn cover_box(initial: &str, w: f32, h: f32, seed: &str, radius: f32) -> Div {
    let (a, b) = theme::gradient_for(seed);
    let base = div()
        .w(px(w))
        .h(px(h))
        .flex_shrink_0()
        .rounded(px(radius))
        .overflow_hidden()
        .bg(linear_gradient(
            135.,
            linear_color_stop(rgb(a), 0.),
            linear_color_stop(rgb(b), 1.),
        ))
        .flex()
        .items_center()
        .justify_center();
    if let Some(pic) = crate::art::bitmap(seed) {
        return base.child(
            gpui::img(pic)
                .object_fit(gpui::ObjectFit::Cover)
                .size_full(),
        );
    }
    base.child(
        div()
            .font_family(SERIF)
            .text_size(px((h * 0.42).min(120.)))
            .text_color(rgba(0xffffffe8))
            .child(initial.to_string()),
    )
}

pub fn cover_ring(p: &Palette, size: f32, seed: &str) -> Div {
    div()
        .p(px(4.))
        .border_1()
        .border_color(p.line)
        .rounded(p.r(4.))
        .child(cover(initial_of(seed), size, seed, 2.))
}

pub fn initial_of(name: &str) -> &str {
    name.trim()
        .char_indices()
        .next()
        .map(|(i, c)| &name[i..i + c.len_utf8()])
        .unwrap_or("?")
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
pub fn kv_card(p: &Palette, label: &str, value: &str, sub: &str) -> Div {
    div()
        .flex()
        .flex_col()
        .flex_1()
        .min_w_0()
        .p(px(16.))
        // 真壳 `.stat`：radius 20（console 也是 20，不是直角）
        .rounded(if p.kind == crate::theme::Kind::Console {
            px(20.)
        } else {
            p.r(12.)
        })
        .border_1()
        .border_color(p.line)
        .bg(p.panel)
        .child(
            div()
                .text_size(px(11.))
                .text_color(p.muted)
                .child(label.to_string()),
        )
        .child(
            div()
                .mt(px(6.))
                .text_size(px(20.))
                .font_weight(FontWeight::BOLD)
                .text_color(p.ink)
                .child(value.to_string()),
        )
        .child(
            div()
                .mt(px(8.))
                .text_size(px(11.))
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
    p: &Palette,
    frac: f32,
    height: f32,
    key: &'static str,
) -> impl gpui::IntoElement {
    let anim = crate::motion::ratio(key, frac);
    let (from, to) = (anim.from, anim.to);
    div()
        .flex()
        .w_full()
        .h(px(height))
        .rounded_full()
        .bg(p.line2)
        .overflow_hidden()
        .child(
            div()
                .h_full()
                .flex_grow(to)
                .bg(p.accent)
                .with_animation(
                    anim.id,
                    gpui::Animation::new(std::time::Duration::from_millis(50))
                        .with_easing(|d| d),
                    move |d, t| d.flex_grow(from + (to - from) * t),
                ),
        )
        .child(div().h_full().flex_grow(1. - to))
}

pub fn hairline(p: &Palette) -> Div {
    div().h(px(1.)).w_full().bg(p.line)
}

pub fn pill_button(p: &Palette, label: &str, filled: bool) -> Div {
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
        .rounded(px(match p.kind {
            crate::theme::Kind::Apple | crate::theme::Kind::Spotify => 999.,
            crate::theme::Kind::News | crate::theme::Kind::Plate => 0.,
            _ => 8.,
        }))
        .border_1()
        .text_size(px(12.5))
        .font_weight(FontWeight::BOLD)
        .cursor_pointer()
        .child(label_node(p, label));
    if filled {
        // `.btn.primary`：accent 实心；news 是 ink 实心
        let (bg, fg) = match p.kind {
            crate::theme::Kind::News => (p.ink, p.panel),
            _ => (p.accent, p.on_accent),
        };
        base.bg(bg).border_color(bg).text_color(fg).hover(|s| {
            s.bg(p.accent2)
                .border_color(p.accent2)
                .text_color(p.on_accent)
        })
    } else {
        base.bg(rgba(0x00000000))
            .border_color(p.line)
            .text_color(p.muted)
            .hover(|s| s.border_color(p.ink).text_color(p.ink))
    }
}
