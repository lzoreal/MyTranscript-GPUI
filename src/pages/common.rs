//! 页面通用组件：卡片外壳、小节标题、空态、拖动幽灵。
//!
//! 只放「与具体页面无关」的小部件；任何依赖某个页面状态的逻辑都不要放进来。

use gpui::prelude::*;
use gpui::{Div, FontWeight, IntoElement, Render, Window, div, px};

use crate::theme::{Kind, Palette};
use crate::ui;

/// 官方 `.card.card-pad`：面板底 + 1px 边 + 18 内边距，标题是 `.section-title`
pub(super) fn card_shell(p: &Palette, title: &str, small: &str) -> Div {
    let mut card = div().flex().flex_col();
    // AES-01「去容器」：海报墙下外层卡不再有底、描边、圆角与内距，
    // 列表行直接落在暗房底上，靠留白与字重分层（调用方自己加 mt 分隔）。
    if !p.pack.poster() {
        let surv = p.pack == crate::theme::Pack::Surveillance;
        if p.skeleton.is_some() {
            // 自定义主题：卡片外观走 `card` Recipe（圆角/内距/表面/描边），缺省回落风格令牌。
            card = card
                .relative()
                .overflow_hidden()
                .p(p.card_pad())
                .rounded(p.card_r())
                .border(p.recipe_border_width("card", 1.))
                .border_color(p.card_line())
                .bg(p.card_fill());
            if let Some(layer) = p.card_backdrop_layer() {
                card = card.child(layer);
            }
        } else if p.pack == crate::theme::Pack::Glass2 {
            // 真壳 glass2 `.card`：白玻璃渐变（.56→.26）、白 72% 描边、22px 圆角、p18。
            card = card
                .p(px(18.))
                .rounded(px(22.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                .bg(gpui::linear_gradient(
                    160.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff8f(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff42(), 1.),
                ));
        } else if p.pack == crate::theme::Pack::LiquidGlass {
            // 真壳 liquid-glass `.card`：白 10%→3%→深蓝 .22 渐变、白 14% 描边、26px 圆角、p18。
            card = card
                .p(px(18.))
                .rounded(px(26.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                .bg(gpui::linear_gradient(
                    155.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                ));
        } else {
            // 真壳 `.card`（console 主题）radius 0，只有原型/其它主题才是圆角
            card = card
                .when(surv, |d| d.px(px(16.)).py(px(14.)))
                .when(!surv, |d| d.p(px(18.)))
                .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
                    px(2.)
                } else if p.kind == Kind::Console {
                    px(0.)
                } else {
                    p.r(8.)
                })
                .bg(if surv {
                    crate::theme::tokens::fixed_rgba_0e1311ff()
                } else {
                    p.panel
                })
                .border_1()
                .border_color(p.line);
        }
    }
    if !title.is_empty() {
        card = card.child(sub_title(p, title, small));
    }
    card
}

pub(super) fn sub_title(p: &Palette, title: &str, small: &str) -> Div {
    if p.pack.poster() {
        let mut row = div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .mb(px(13.))
            .child(
                div()
                    .text_size(crate::ui::fs(15.))
                    .line_height(crate::ui::fs(19.5))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(title.to_string()),
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(small.to_string()),
            );
        }
        return row;
    }
    // 监控美学真壳 `.section-title`：mono 11 大写 + 底部虚线，small 在右侧 mono 11。
    if p.pack == crate::theme::Pack::Surveillance {
        let mut row = div()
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
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.muted)
                    .child(small.to_string()),
            );
        }
        return row;
    }
    // 官方 `.section-title` 基础样式（Glass2 / LiquidGlass 继承）：
    // `font:800 15px/1.3 var(--sans); margin:0 0 13px`，small 为 500 11px muted。
    // 之前 island 落入 console 分支被压成 11px mono muted，卡片标题整体又小又灰。
    if p.pack.island() {
        let mut row = div()
            .flex()
            .items_baseline()
            .justify_between()
            .gap(px(12.))
            .mb(px(13.))
            .child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(15.))
                    .line_height(crate::ui::fs(19.5))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child(title.to_string()),
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(p.muted)
                    .child(small.to_string()),
            );
        }
        return row;
    }
    // 官方 `.section-title`：console 为 11 mono muted 带字距、顶部 1px 分隔线 + padding-top 9 / mb 13；
    // 其它主题保持 11 小字无分隔线。
    if p.kind == Kind::Console {
        let mut row = div()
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
            );
        if !small.is_empty() {
            row = row.child(
                div()
                    .font_family(p.font())
                    .text_size(crate::ui::fs(11.))
                    .font_weight(FontWeight::MEDIUM)
                    .text_color(p.muted)
                    .child(ui::tracked(small)),
            );
        }
        return row;
    }
    let mut row = div()
        .flex()
        .items_baseline()
        .justify_between()
        .gap(px(12.))
        .pt(px(9.))
        .mb(px(12.))
        .child(
            div()
                .font_family(p.font())
                .text_size(crate::ui::fs(11.))
                .text_color(p.ink)
                .child(ui::tracked(title)),
        );
    if !small.is_empty() {
        row = row.child(
            div()
                .text_size(crate::ui::fs(11.))
                .font_weight(FontWeight::MEDIUM)
                .text_color(p.muted)
                .child(ui::tracked(small)),
        );
    }
    row
}

/// 海报墙统一空态：真壳 `.empty-line`（34px 圆环 + accent 26% 芯点 + 12.5/1.8 文案 + 可选动作）。
/// 圆角与描边跟全站卡片使用同一组语义令牌；底色用不透明的 `surface` 代替
/// `panel @ 40%`——Windows 上「圆角 + 半透明填充」会渲染出对角斜纹带。
/// `con_empty` / `empty_card` 都走这里，保证所有页的「空」长一样。
pub(super) fn poster_empty_state(
    p: &Palette,
    caption: &str,
    action: Option<gpui::AnyElement>,
    mt: f32,
) -> Div {
    let mut card = div()
        .flex()
        .flex_col()
        .items_center()
        .justify_center()
        .gap(px(8.))
        .h(px(210.))
        .mt(px(mt))
        .px(px(20.))
        .py(px(26.))
        .rounded(p.r(14.))
        .border_1()
        .border_color(p.surface_line())
        .bg(p.surface())
        .child(
            div()
                .flex()
                .items_center()
                .justify_center()
                .size(px(34.))
                .mb(px(2.))
                .rounded_full()
                .border_1()
                .border_color(p.line)
                .child(
                    div()
                        .size(px(10.))
                        .rounded_full()
                        .bg(p.accent.opacity(0.26)),
                ),
        )
        .child(
            div()
                .text_size(crate::ui::fs(12.5))
                .line_height(crate::ui::fs(22.5))
                .text_color(p.muted)
                .text_align(gpui::TextAlign::Center)
                .child(caption.to_string()),
        );
    if let Some(a) = action {
        card = card.child(a);
    }
    card
}

pub(super) fn empty_card(p: &Palette, caption: &str) -> Div {
    if p.pack.poster() {
        return poster_empty_state(p, caption, None, 16.);
    }
    div()
        .flex()
        .flex_col()
        .items_center()
        .justify_center()
        .gap(px(14.))
        .h(px(250.))
        .mt(px(16.))
        .rounded(p.r(8.))
        .border_1()
        .border_dashed()
        .border_color(p.hair())
        .child(
            div()
                .size(px(if p.pack == crate::theme::Pack::MinimalMaxi {
                    34.
                } else {
                    18.
                }))
                .rounded_full()
                .when(p.pack != crate::theme::Pack::MinimalMaxi, |d| {
                    d.bg(p.wash_strong()).border_1().border_color(p.hair())
                })
                .when(p.pack == crate::theme::Pack::MinimalMaxi, |d| {
                    d.border_1()
                        .border_color(p.line)
                        .flex()
                        .items_center()
                        .justify_center()
                        .child(
                            div()
                                .size(px(10.))
                                .rounded_full()
                                .bg(crate::theme::tokens::fixed_rgba_e10d0099()),
                        )
                }),
        )
        .child(
            div()
                .text_size(crate::ui::fs(12.5))
                .text_color(p.muted)
                .child(caption.to_string()),
        )
}

/// 拖动队列行时跟着指针的小卡片。
pub(super) struct DragGhost {
    label: String,
}

impl DragGhost {
    pub fn new(label: String) -> Self {
        Self { label }
    }
}

impl Render for DragGhost {
    fn render(&mut self, _window: &mut Window, _cx: &mut gpui::Context<Self>) -> impl IntoElement {
        div()
            .px(px(12.))
            .py(px(7.))
            .rounded(px(5.))
            .bg(crate::theme::tokens::news_ink())
            .text_color(crate::theme::tokens::news_paper())
            .text_size(crate::ui::fs(11.5))
            .shadow(vec![
                gpui::BoxShadow::new(px(0.), px(8.), gpui::hsla(0., 0., 0., 0.2))
                    .blur_radius(px(20.)),
            ])
            .child(self.label.clone())
    }
}
