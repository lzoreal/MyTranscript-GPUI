//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, short};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, BoxShadow, MouseButton, div, px, rgba};
impl AppState {
    /// 真壳 `#drawer`（剧集栏）：右侧整高抽屉 368×700，`padding 20/20/16`，
    /// 抬头是衬线红字 `EPISODES` + `n / n` + 关闭；下面「节目」选择行、搜索框、集列表。
    pub(crate) fn episodes_drawer(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let eps = self.library.episodes.clone();
        let total = eps.len();
        let cur_id = self
            .current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_default();
        let show_name = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "全部节目".into());

        let mut rows = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_h(px(0.))
            .overflow_hidden();
        for (i, ep) in eps.iter().enumerate() {
            let id = ep.id.clone();
            let on = id == cur_id;
            rows = rows.child(
                div()
                    .id(("epd", i))
                    .relative()
                    .flex()
                    .items_start()
                    .gap(px(6.))
                    .px(px(10.))
                    .py(px(10.))
                    .rounded(p.r(3.))
                    .cursor_pointer()
                    .when(on, |d| d.bg(rgba(0xd8a33c12)))
                    .child(crate::motion::hover_wash(
                        format!("epd-{i}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(3.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes.iter().position(|e| e.id == id) {
                            this.play_index(pos, cx);
                        }
                        this.ui.sheet = None;
                        cx.notify();
                    }))
                    .when(on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .top(px(4.))
                                .bottom(px(4.))
                                .w(px(3.))
                                .bg(p.accent),
                        )
                    })
                    .child(ui::cover(ui::initial_of(&ep.show), 44., &ep.slug, 0.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    // 真壳写的是集号（#269 = 最新一集），不是内部 id
                                    .child(format!("#{}", total.saturating_sub(i))),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(14.))
                                    .line_height(px(19.))
                                    .text_color(if on { p.ink } else { p.soft })
                                    .overflow_hidden()
                                    .child(short(&ep.title, 66)),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child({
                                        let d = ep
                                            .date
                                            .replace('月', "/")
                                            .replace('日', "")
                                            .replace("年", "/");
                                        if d.len() <= 5 {
                                            format!("2026/{}", d)
                                        } else {
                                            d
                                        }
                                    }),
                            ),
                    ),
            );
        }

        div()
            .id("drawer-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(368.))
                    .px(px(20.))
                    .pt(px(20.))
                    .pb(px(16.))
                    .bg(p.panel)
                    .border_l_1()
                    .border_color(p.line)
                    .shadow(vec![
                        BoxShadow::new(px(-18.), px(0.), rgba(0x000000b3).into())
                            .blur_radius(px(48.)),
                    ])
                    .flex()
                    .flex_col()
                    .on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {}))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .flex_1()
                                    .font_family(p.font())
                                    .font_weight(gpui::FontWeight::BOLD)
                                    .text_size(px(22.))
                                    .text_color(p.accent2)
                                    .child("EPISODES"),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(format!("{total} / {total}")),
                            )
                            .child(
                                div()
                                    .id("drawer-x")
                                    .relative()
                                    .size(px(26.))
                                    .rounded(p.r(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(crate::motion::hover_wash(
                                        "drawer-x",
                                        gpui::Hsla::from(p.wash()),
                                        p.r(6.),
                                    ))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.ui.sheet = None;
                                        cx.notify();
                                    }))
                                    .child(icons::icon("x", 14., p.muted)),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(14.))
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .w(px(28.))
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child("节目"),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .h(px(32.))
                                    .px(px(10.))
                                    .flex()
                                    .items_center()
                                    .justify_between()
                                    .rounded(p.r(6.))
                                    .border_1()
                                    .border_color(p.line)
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .text_color(p.ink)
                                            .overflow_hidden()
                                            .child(short(&show_name, 30)),
                                    )
                                    .child(icons::icon("chevron_down", 11., p.muted)),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(10.))
                            .h(px(32.))
                            .px(px(10.))
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .child(icons::icon("search", 12., p.dim))
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child("搜索集号或标题…"),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h(px(0.))
                            .overflow_hidden()
                            .child(rows),
                    ),
            )
            .into_any_element()
    }
}
