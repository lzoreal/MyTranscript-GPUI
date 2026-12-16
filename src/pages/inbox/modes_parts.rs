use super::super::*;
use crate::theme::{Kind, Palette};
use crate::ui;
use gpui::{FontWeight, div, px, svg};

// 真壳 `listenIcon(...)` 的 5 个内联 SVG：桌面 CSS 未给尺寸，浏览器按容器宽等比
// 放大成整张预览图；默认填充黑色，`fill="currentColor"` 取 `accent-ink`。
// GPUI 的 SVG 是单色着色，所以按「黑色主体 + 金色细节」拆成两层叠放。
const DOC_BASE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><rect x="3.5" y="4" width="17" height="16" rx="2.5"/></svg>"#;
const DOC_HI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><rect x="6.5" y="15.4" width="11" height="2.2" rx="1.1"/></svg>"#;
const DRIVE_BASE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="7.6"/></svg>"#;
const DRIVE_HI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M10.4 9.4 15.2 12l-4.8 2.6z"/></svg>"#;
const STOP_BASE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"></svg>"#;
const STOP_HI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><rect x="16.4" y="7.4" width="3.8" height="9.2" rx="1.2"/></svg>"#;
const LOOP_BASE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M5.2 12a6.8 6.8 0 0 1 11.4-5z"/><path d="M16.6 3.6v3.6h-3.6z"/><path d="M18.8 12a6.8 6.8 0 0 1-11.4 5z"/><path d="M7.4 20.4V16.8h3.6z"/></svg>"#;
const LOOP_HI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"></svg>"#;
const RADIO_BASE: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="10" r="2.1"/></svg>"#;
const RADIO_HI: &str = r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"></svg>"#;

pub(super) fn big_card(p: &Palette) -> Div {
    let d = div()
        .flex()
        .flex_col()
        .p(px(18.))
        .border_1()
        .border_color(p.line)
        .bg(p.panel);
    if p.pack.poster() {
        d.rounded(p.r(14.))
            .border_color(gpui::rgba(0xffffff16))
            .bg(gpui::rgba(0xffffff0e))
    } else {
        d
    }
}

pub(super) fn indep_card(p: &Palette) -> Div {
    let d = div()
        .flex()
        .flex_col()
        .p(px(18.))
        .border_1()
        .border_color(p.line)
        .bg(p.panel);
    if p.pack.poster() {
        d.rounded(p.r(14.))
            .border_color(gpui::rgba(0xffffff16))
            .bg(gpui::rgba(0xffffff0e))
    } else {
        d
    }
}

pub(super) fn sechead(p: &Palette, title: &str, note: &str) -> Div {
    if p.pack.poster() {
        return div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .h(px(19.5))
            .mb(px(13.))
            .child(
                div()
                    .text_size(px(15.))
                    .line_height(px(19.5))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(title.to_string()),
            )
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(note.to_string()),
            );
    }
    if p.kind == Kind::Console {
        return div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .pt(px(9.))
            .mb(px(13.))
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .font_weight(FontWeight::NORMAL)
                    .text_color(p.muted)
                    .child(ui::tracked(title)),
            )
            .child(
                div()
                    .font_family(p.font())
                    .text_size(px(11.))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(p.muted)
                    .child(note.to_string()),
            );
    }
    div()
        .flex()
        .items_center()
        .justify_between()
        .h(px(26.))
        .child(
            div()
                .text_size(px(12.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .child(title.to_string()),
        )
        .child(
            div()
                .text_size(px(10.5))
                .text_color(p.dim)
                .child(note.to_string()),
        )
}

pub(super) fn preview(p: &Palette, glyph: &str, h: f32) -> Div {
    let (base, hi) = match glyph {
        "drive" => (DRIVE_BASE, DRIVE_HI),
        "stop" => (STOP_BASE, STOP_HI),
        "loop" => (LOOP_BASE, LOOP_HI),
        "radio" => (RADIO_BASE, RADIO_HI),
        _ => (DOC_BASE, DOC_HI),
    };
    div()
        .relative()
        .w_full()
        .h(px(h))
        .child(
            svg()
                .data(base.as_bytes())
                .w_full()
                .h(px(h))
                .text_color(crate::theme::tokens::black_solid()),
        )
        .child(
            div().absolute().top_0().left_0().w_full().h(px(h)).child(
                svg()
                    .data(hi.as_bytes())
                    .w_full()
                    .h(px(h))
                    .text_color(p.accent_ink),
            ),
        )
}
