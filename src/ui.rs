//! 复用件：字距、眉标、分区标题、芯片、生成封面、开关、进度线。

use gpui::prelude::*;
use gpui::{
    AnimationExt, Div, FontWeight, Pixels, div, linear_color_stop, linear_gradient, px, rgb,
};

/// 无障碍全局字体缩放：进程级 f32 位模式，默认 1.0（乘 1.0 像素结果不变）。
static FONT_SCALE: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(0x3f80_0000);

pub fn set_font_scale(scale: f32) {
    let scale = mt_core::theme::clamp_font_scale(scale);
    FONT_SCALE.store(scale.to_bits(), std::sync::atomic::Ordering::Relaxed);
}

pub fn font_scale() -> f32 {
    f32::from_bits(FONT_SCALE.load(std::sync::atomic::Ordering::Relaxed))
}

/// 所有文字字号 / 行高统一走这里，按全局 `font_scale` 缩放。
pub fn fs(size: f32) -> Pixels {
    px(size * font_scale())
}

use crate::icons;
use crate::theme::Palette;

mod chips;
mod covers;
mod parts;
mod tooltip;
mod wave;

pub use chips::*;
pub use covers::*;
pub use parts::*;
pub use tooltip::*;
pub use wave::*;

pub const SERIF: &str = "Georgia";

/// GPUI 0.3 的 TextStyle 没有 letter-spacing，这里用 U+2009（thin space）
/// 逐字插空模拟 `.18em` 字距，用于全大写眉标与小标签。
pub fn tracked(text: &str) -> String {
    let mut out = String::with_capacity(text.len() * 2);
    let mut prev: Option<char> = None;
    for ch in text.chars() {
        if ch == ' ' {
            // 一个普通空格加一枚 thin space，既保留词间距，又不会在中点两侧
            // 叠出三倍空白。
            out.push('\u{2009}');
            out.push(' ');
        } else {
            // 只有拉丁字母/数字之间需要字距；中文保持连写（否则「最近笔记」会变成
            // 「最 近 笔 记」，和真壳 section-title 差得很明显），标点前后也不插。
            if let Some(p) = prev
                && p.is_ascii_alphanumeric()
                && ch.is_ascii_alphanumeric()
                && !(p.is_ascii_digit() && ch.is_ascii_digit())
            {
                out.push('\u{2009}');
            }
            out.push(ch);
        }
        prev = Some(ch);
    }
    out
}

pub fn eyebrow(p: &Palette, text: &str) -> Div {
    div()
        .text_size(crate::ui::fs(10.))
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
    // 主题包不走报纸/影集的宋体回退：监控美学标题是 Bahnschrift/雅黑粗体。
    if p.pack.poster() {
        return p.font();
    }
    if p.pack == crate::theme::Pack::Surveillance {
        return p.font();
    }
    if p.pack.island() {
        // 液态玻璃/玻璃 2：--serif 是 SF Pro Display / system-ui 无衬线，不走宋体回退。
        return p.font();
    }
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
        .text_size(crate::ui::fs(size))
        .text_color(p.ink)
        .child(text.to_string())
}

pub fn section_head(p: &Palette, title: &str, tail: &str, accent_tail: bool) -> Div {
    if p.pack == crate::theme::Pack::Surveillance {
        // 真壳 `.section-title`：mono 11 大写 + 底部虚线，尾巴在右侧等宽 11。
        return div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .pb(px(8.))
            .mb(px(13.))
            .border_b_1()
            .border_dashed()
            .border_color(p.line)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.ink)
                    .child(title.to_uppercase()),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(if accent_tail { p.accent } else { p.muted })
                    .child(tail.to_string()),
            );
    }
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
                    .when(small, |d| {
                        d.font_family("Consolas").text_size(crate::ui::fs(11.))
                    })
                    .when(!small, |d| {
                        d.font_family(p.font()).text_size(crate::ui::fs(13.))
                    })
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
                    .text_size(crate::ui::fs(10.))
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
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(tracked(&title.to_uppercase())),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(10.5))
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
                .text_size(crate::ui::fs(12.))
                .text_color(p.soft)
                .child(title.to_string())
        } else {
            display(p, title, 19.)
        })
        .child(
            div()
                .text_size(crate::ui::fs(10.5))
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
    // 海报墙（ct-pack-folia-poster）：`.page-head` 无底线，eyebrow 800 11 accent 字距，
    // h1 800 clamp(34px,4.2vw,60px)/.98，副标 13 muted，右按钮与标题底对齐。
    if p.pack.poster() {
        return div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(20.))
            .pt(px(6.))
            .pb(px(18.))
            .mb(px(20.))
            .flex_wrap()
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    // 真壳实测（1120）：eyebrow 32..43（11/800，字距，mb7），
                    // h1 50..96.1（47/46.1），subtitle 102.1..122.1（12.5/20，mt6），
                    // 页头底 160.1 = pb18 + mb20。
                    .child(
                        div()
                            .h(px(11.))
                            .line_height(crate::ui::fs(11.))
                            .mb(px(7.))
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(p.accent)
                            .child(tracked(kicker)),
                    )
                    .child(
                        div()
                            .line_height(crate::ui::fs(46.1))
                            .font_family(p.font())
                            .text_size(crate::ui::fs(47.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(p.ink)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .line_height(crate::ui::fs(20.))
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                    ),
            )
            .child(right);
    }
    // 监控美学真壳 `.page-head`：红色 mono 眉标 + 加粗无衬线标题 + 11px 等宽副标，
    // 不画底线（统计页自己在外面套一层 `#page-stats .page-head` 方框）。
    if p.pack == crate::theme::Pack::Surveillance {
        return div()
            .flex()
            .flex_wrap()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(kicker.to_uppercase()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .line_height(crate::ui::fs(42.))
                            .font_family(head_font(p, title))
                            .text_size(crate::ui::fs(36.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.bright)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.5))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                    ),
            )
            .child(right);
    }
    // 玻璃包（液态玻璃）：真壳 `.page-head` 无底线，眉标是 11px 字距 accent，
    // 标题 sans 40/1.1，副标 12.5 muted（对齐 1440-liquid-glass-settings/library）。
    if p.pack == crate::theme::Pack::MinimalMaxi {
        return div()
            .flex()
            .flex_wrap()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .pt(px(18.))
            .pb(px(14.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(tracked(kicker)),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .font_family("Segoe UI")
                            .text_size(crate::ui::fs(26.))
                            .line_height(crate::ui::fs(30.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(p.ink)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                    ),
            )
            .child(right);
    }
    // 技术单色（Mono Tech）：lime 等宽大写眉标 + 38px 等宽大写白标题 + 11.5px 等宽副标，无分隔线。
    if p.pack == crate::theme::Pack::MonoTech {
        return div()
            .flex()
            .flex_wrap()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .pt(px(18.))
            .pb(px(14.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(tracked(&kicker.to_uppercase())),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(38.))
                            .line_height(crate::ui::fs(44.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.bright)
                            .child(title.to_uppercase()),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.5))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                    ),
            )
            .child(right);
    }
    if p.pack.island() {
        // Glass2 沿用基础 `.page h1{font:800 var(--fs-h2)/1.15}` = 26px；
        // 液态玻璃覆写为 `font:600 clamp(26px,2.6vw,34px)/1.15`，1440 下 34px。
        let (title_size, title_weight) = if p.pack == crate::theme::Pack::Glass2 {
            (26., FontWeight::EXTRA_BOLD)
        } else {
            (34., FontWeight::SEMIBOLD)
        };
        return div()
            .flex()
            .flex_wrap()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .pb(px(14.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .flex_shrink_1()
                    .min_w(px(0.))
                    .child(
                        div()
                            .h(px(15.4))
                            .mb(px(7.))
                            .flex()
                            .items_center()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::EXTRA_BOLD)
                            .text_color(p.accent)
                            .child(tracked(&kicker.to_uppercase())),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .line_height(crate::ui::fs(title_size * 1.15))
                            .text_size(crate::ui::fs(title_size))
                            .font_weight(title_weight)
                            .text_color(p.ink)
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(20.))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                    ),
            )
            .child(right);
    } // 官方 console：`.page-head{…margin-bottom:20px}` 无底线，`h1{font:400 26px/1.12 var(--serif)}`，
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
                            .text_size(crate::ui::fs(11.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.accent)
                            .child(tracked(kicker)),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .line_height(crate::ui::fs(29.))
                            .font_family(head_font(p, title))
                            .text_size(crate::ui::fs(26.))
                            .child(title.to_string()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .h(px(20.))
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.muted)
                            .when(!sub.is_empty(), |d| d.child(sub.to_string())),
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
                        .text_size(crate::ui::fs(38.))
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .mt(px(8.))
                        .text_size(crate::ui::fs(12.))
                        .text_color(p.muted)
                        .when(!sub.is_empty(), |d| d.child(sub.to_string())),
                ),
        )
        .child(right)
}
