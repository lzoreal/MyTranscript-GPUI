use super::super::*;
use crate::icons;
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

/// 真壳 `.card.card-pad` 的主题内距：基础 18，`minimal-maxi` 覆盖为 30×28，
/// `mono-tech` / `surveillance` 覆盖为 14×16。
pub(super) fn card_pad_x(p: &Palette) -> f32 {
    match p.pack {
        crate::theme::Pack::MinimalMaxi => 28.,
        crate::theme::Pack::MonoTech | crate::theme::Pack::Surveillance => 16.,
        _ => 18.,
    }
}

pub(super) fn big_card(p: &Palette) -> Div {
    let d = div().flex().flex_col();
    if p.pack.poster() {
        // AES-01「去容器」：海报墙下分区不留底/描边/圆角/内距，
        // 靠 sechead 的字重与留白分层（调用方已有 15px 间距，这里补到 26）。
        d.pb(px(11.))
    } else {
        let pad_x = card_pad_x(p);
        let pad_y = match p.pack {
            crate::theme::Pack::MinimalMaxi => 30.,
            crate::theme::Pack::MonoTech | crate::theme::Pack::Surveillance => 14.,
            _ => 18.,
        };
        d.px(px(pad_x))
            .py(px(pad_y))
            .rounded(p.card_r())
            .border_1()
            .border_color(if p.pack == crate::theme::Pack::Glass2 {
                crate::theme::tokens::fixed_rgba_ffffffb8()
            } else if p.pack == crate::theme::Pack::LiquidGlass {
                crate::theme::tokens::fixed_rgba_ffffff24()
            } else {
                p.line
            })
            .bg(if p.pack == crate::theme::Pack::Glass2 {
                gpui::linear_gradient(
                    160.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff8f(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff42(), 1.),
                )
            } else if p.pack == crate::theme::Pack::LiquidGlass {
                gpui::linear_gradient(
                    155.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                )
            } else {
                p.panel.into()
            })
    }
}

pub(super) fn indep_card(p: &Palette) -> Div {
    let d = div().flex().flex_col();
    if p.pack.poster() {
        d.pb(px(11.))
    } else {
        let pad_x = card_pad_x(p);
        let pad_y = match p.pack {
            crate::theme::Pack::MinimalMaxi => 30.,
            crate::theme::Pack::MonoTech | crate::theme::Pack::Surveillance => 14.,
            _ => 18.,
        };
        d.px(px(pad_x))
            .py(px(pad_y))
            .rounded(p.card_r())
            .border_1()
            .border_color(if p.pack == crate::theme::Pack::Glass2 {
                crate::theme::tokens::fixed_rgba_ffffffb8()
            } else if p.pack == crate::theme::Pack::LiquidGlass {
                crate::theme::tokens::fixed_rgba_ffffff24()
            } else {
                p.line
            })
            .bg(if p.pack == crate::theme::Pack::Glass2 {
                gpui::linear_gradient(
                    160.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff8f(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff42(), 1.),
                )
            } else if p.pack == crate::theme::Pack::LiquidGlass {
                gpui::linear_gradient(
                    155.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                )
            } else {
                p.panel.into()
            })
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
                    .text_size(crate::ui::fs(15.))
                    .line_height(crate::ui::fs(19.5))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(title.to_string()),
            )
            .child(
                div()
                    .text_size(crate::ui::fs(11.))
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
                    .text_size(crate::ui::fs(11.))
                    .font_weight(FontWeight::NORMAL)
                    .text_color(p.muted)
                    .child(ui::tracked(title)),
            )
            .child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(11.))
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
                .text_size(crate::ui::fs(12.5))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .child(title.to_string()),
        )
        .child(
            div()
                .text_size(crate::ui::fs(10.5))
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

// ── 海报墙（Folia）收听模式：纯 GPUI 绘制的示意舞台 ─────────────────────────
// 真壳内联 SVG 在浏览器里会按容器宽度无上限放大；GPUI 的 svg() 又会把 24×24
// viewBox 非等比拉伸到整个宽高，结果卡片出现溢出文字的巨型黑块。这里改用
// 有边界的 div + 图标搭出「迷你播放器 / 驾驶播放键 / 播完行为」三种示意，
// 既可控又能在 196px 高的舞台里把信息讲清楚。

fn hairlin(a: u32) -> gpui::Rgba {
    gpui::rgba(a)
}

fn poster_bar(w: f32, h: f32, color: gpui::Rgba) -> Div {
    div().w(px(w)).h(px(h)).rounded_full().bg(color)
}

/// 「默认界面」示意：一张小播放器卡片（封面、标题、进度、播放键）+ 下方悬浮底栏胶囊。
fn poster_doc_art(p: &Palette) -> Div {
    let cover = div()
        .size(px(44.))
        .flex_none()
        .rounded(px(9.))
        .border_1()
        .border_color(hairlin(0xffffff1f))
        .bg(gpui::linear_gradient(
            145.,
            gpui::linear_color_stop(p.accent.opacity(0.85), 0.),
            gpui::linear_color_stop(hairlin(0x2a1a20ff), 1.),
        ));
    let play = div()
        .size(px(34.))
        .flex_none()
        .rounded_full()
        .bg(p.accent)
        .flex()
        .items_center()
        .justify_center()
        .child(icons::icon("play", 13., p.bg));
    let window = div()
        .w(px(360.))
        .h(px(104.))
        .rounded(px(14.))
        .border_1()
        .border_color(hairlin(0xffffff1c))
        .bg(crate::theme::tokens::fixed_rgba_0d0d11f2())
        .shadow(vec![gpui::BoxShadow {
            color: hairlin(0x000000a6).into(),
            blur_radius: px(26.),
            spread_radius: px(-8.),
            inset: false,
            offset: gpui::point(px(0.), px(12.)),
        }])
        .flex()
        .items_center()
        .gap(px(12.))
        .px(px(14.))
        .child(cover)
        .child(
            div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .gap(px(6.))
                .child(poster_bar(116., 7., hairlin(0xffffffd9)))
                .child(poster_bar(72., 5., hairlin(0xffffff45)))
                .child(
                    div()
                        .mt(px(2.))
                        .w_full()
                        .h(px(3.))
                        .rounded_full()
                        .bg(hairlin(0xffffff1c))
                        .child(div().w(px(88.)).h_full().rounded_full().bg(p.accent)),
                ),
        )
        .child(play);
    let dock = div()
        .w(px(238.))
        .h(px(30.))
        .rounded_full()
        .border_1()
        .border_color(hairlin(0xffffff1a))
        .bg(crate::theme::tokens::fixed_rgba_18171cf5())
        .shadow(vec![gpui::BoxShadow {
            color: hairlin(0x0000008c).into(),
            blur_radius: px(20.),
            spread_radius: px(-6.),
            inset: false,
            offset: gpui::point(px(0.), px(8.)),
        }])
        .flex()
        .items_center()
        .gap(px(8.))
        .px(px(8.))
        .child(
            div()
                .size(px(14.))
                .rounded_full()
                .bg(p.accent.opacity(0.85)),
        )
        .child(
            div()
                .flex()
                .flex_col()
                .gap(px(3.))
                .child(poster_bar(62., 4., hairlin(0xffffffb8)))
                .child(poster_bar(94., 3., p.accent.opacity(0.75))),
        )
        .child(
            div()
                .ml_auto()
                .size(px(18.))
                .rounded_full()
                .bg(p.accent)
                .flex()
                .items_center()
                .justify_center()
                .child(icons::icon("play", 8., p.bg)),
        );
    div()
        .flex()
        .flex_col()
        .items_center()
        .gap(px(10.))
        .child(window)
        .child(dock)
}

/// 「简洁驾驶」示意：深色圆盘里一颗放大的强调色播放键，外圈一道很淡的轨道环。
fn poster_drive_art(p: &Palette, active: bool) -> Div {
    div()
        .relative()
        .size(px(168.))
        .flex()
        .items_center()
        .justify_center()
        .child(
            div()
                .absolute()
                .size(px(168.))
                .rounded_full()
                .border_1()
                .border_color(hairlin(if active { 0xffffff14 } else { 0xffffff0a })),
        )
        .child(
            div()
                .size(px(132.))
                .rounded_full()
                .border_1()
                .border_color(p.accent.opacity(if active { 0.42 } else { 0.2 }))
                .bg(gpui::linear_gradient(
                    150.,
                    gpui::linear_color_stop(hairlin(0x2b171cff), 0.),
                    gpui::linear_color_stop(hairlin(0x120f13ff), 1.),
                ))
                .shadow(vec![gpui::BoxShadow {
                    color: p.accent.opacity(if active { 0.26 } else { 0.12 }).into(),
                    blur_radius: px(46.),
                    spread_radius: px(-10.),
                    inset: false,
                    offset: gpui::point(px(0.), px(14.)),
                }])
                .flex()
                .items_center()
                .justify_center()
                .child(div().ml(px(5.)).child(icons::icon(
                    "play",
                    54.,
                    if active {
                        p.accent
                    } else {
                        p.accent.opacity(0.82)
                    },
                ))),
        )
}

/// 海报墙卡片里的预览舞台（固定 196 高，圆角裁切，选中时借强调色冷暖）。
pub(super) fn poster_art_stage(p: &Palette, kind: &str, active: bool) -> Div {
    let glow = p.accent.opacity(if active { 0.17 } else { 0.07 });
    let stage = div()
        .relative()
        .w_full()
        .h(px(196.))
        .rounded(px(12.))
        .overflow_hidden()
        .flex()
        .items_center()
        .justify_center()
        .border_1()
        .border_color(if active {
            p.accent.opacity(0.32)
        } else {
            hairlin(0xffffff12)
        })
        .bg(if active {
            gpui::linear_gradient(
                155.,
                gpui::linear_color_stop(hairlin(0x28191dff), 0.),
                gpui::linear_color_stop(hairlin(0x111014ff), 1.),
            )
        } else {
            gpui::linear_gradient(
                155.,
                gpui::linear_color_stop(hairlin(0x1d1c22ff), 0.),
                gpui::linear_color_stop(hairlin(0x101014ff), 1.),
            )
        })
        .child(
            div()
                .absolute()
                .top(px(-90.))
                .right(px(-70.))
                .size(px(230.))
                .rounded_full()
                .bg(glow),
        )
        .child(
            div()
                .absolute()
                .bottom(px(-110.))
                .left(px(-50.))
                .size(px(200.))
                .rounded_full()
                .bg(p.accent.opacity(if active { 0.07 } else { 0.03 })),
        );
    if kind == "drive" {
        stage.child(poster_drive_art(p, active))
    } else {
        stage.child(poster_doc_art(p))
    }
}

/// 「播完之后」三种行为的小圆徽：停 / 循环 / 电台。
pub(super) fn poster_mode_disc(p: &Palette, glyph: &str, active: bool) -> Div {
    let fg = if active {
        p.accent
    } else {
        p.accent.opacity(0.7)
    };
    let mark: gpui::AnyElement = match glyph {
        "stop" => div()
            .size(px(13.))
            .rounded(px(3.))
            .bg(fg)
            .into_any_element(),
        "loop" => icons::icon("refresh", 21., fg).into_any_element(),
        _ => icons::icon("radio", 21., fg).into_any_element(),
    };
    div()
        .size(px(46.))
        .flex_none()
        .rounded_full()
        .flex()
        .items_center()
        .justify_center()
        .border_1()
        .border_color(if active {
            p.accent.opacity(0.46)
        } else {
            hairlin(0xffffff16)
        })
        .bg(if active {
            p.accent.opacity(0.15)
        } else {
            hairlin(0xffffff0a)
        })
        .child(mark)
}

/// 右侧单选指示：选中为强调色实心 + 勾；未选中为空心圈。
pub(super) fn poster_radio_dot(p: &Palette, active: bool) -> Div {
    let dot = div()
        .size(px(18.))
        .flex_none()
        .rounded_full()
        .border_1()
        .border_color(if active {
            p.accent
        } else {
            hairlin(0xffffff2b)
        })
        .bg(if active {
            p.accent
        } else {
            hairlin(0x00000000)
        })
        .flex()
        .items_center()
        .justify_center();
    if active {
        dot.child(icons::icon("check", 11., p.bg))
    } else {
        dot
    }
}

/// 海报墙空态：居中图标 + 主句 + 提示句，可继续 .child 追加动作按钮。
pub(super) fn poster_empty(p: &Palette, icon: &str, title: &str, hint: &str) -> Div {
    div()
        .flex()
        .flex_col()
        .items_center()
        .justify_center()
        .gap(px(7.))
        .w_full()
        .pt(px(26.))
        .pb(px(22.))
        .child(
            div()
                .size(px(40.))
                .rounded_full()
                .flex()
                .items_center()
                .justify_center()
                .border_1()
                .border_color(hairlin(0xffffff12))
                .bg(hairlin(0xffffff08))
                .child(icons::icon(icon, 18., p.muted)),
        )
        .child(
            div()
                .mt(px(2.))
                .text_size(crate::ui::fs(13.))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .child(title.to_string()),
        )
        .child(
            div()
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(17.6))
                .text_color(p.muted)
                .child(hint.to_string()),
        )
}
