//! 生成封面：用名字首字和种子色画块。

use gpui::prelude::*;
use gpui::{AnimationExt, Div, FontWeight, div, linear_color_stop, linear_gradient, px, rgb, rgba};

use super::*;
use crate::icons;
use crate::theme::{self, Palette};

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

