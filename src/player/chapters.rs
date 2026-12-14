//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use crate::data::clock;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{AnyElement, BoxShadow, MouseButton, div, px, rgba};
impl AppState {
    /// 真壳 `#chapterSheet`：右上角浮层（不是居中弹窗）。几何照 `.chapter-sheet`：
    /// fixed → 这里用 absolute；top 58 / right clamp(12px,2vw,26px)（1120 下 22.4）/ width 300 /
    /// max-height 540 / 圆角 8（播控台被覆盖成 0）/ 1px `--line` / `--panel` 底 / 0 30px 60px -30px 阴影。
    pub(crate) fn chapters_popover(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let list = self.chapters();
        let mut body = div()
            .flex()
            .flex_col()
            .py(px(6.))
            .px(px(4.))
            .overflow_hidden()
            .max_h(px(480.));
        if list.is_empty() {
            body = body.child(
                div()
                    .px(px(12.))
                    .py(px(14.))
                    .text_size(px(12.5))
                    .line_height(px(21.25))
                    .text_color(p.muted)
                    .child("该集没有章节信息。")
                    .child(div().child("带章节的节目会从 feed 自动读取。")),
            );
        } else {
            let now = self.library.elapsed;
            for (i, (at, name)) in list.iter().enumerate() {
                let at = *at;
                let name = name.clone();
                let on = {
                    let next = list.get(i + 1).map(|(t, _)| *t).unwrap_or(f32::MAX);
                    now >= at && now < next
                };
                body = body.child(
                    div()
                        .id(("cs-item", i))
                        .relative()
                        .flex()
                        .items_baseline()
                        .gap(px(8.))
                        .px(px(9.))
                        .py(px(7.))
                        .rounded(p.r(8.))
                        .cursor_pointer()
                        .when(on, |d| d.bg(rgba(0xd8a33c26)))
                        .child(crate::motion::hover_wash(
                            format!("cs-item-{i}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(8.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.set_elapsed(at);
                            this.ui.sheet = None;
                            this.ui.player_open = true;
                            cx.notify();
                        }))
                        .child(
                            div()
                                .min_w(px(42.))
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .text_color(p.accent2)
                                .child(clock(at)),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .text_size(px(12.5))
                                .line_height(px(18.75))
                                .overflow_hidden()
                                .child(name),
                        ),
                );
            }
        }

        let status = if list.is_empty() {
            "无章节".to_string()
        } else {
            list.iter()
                .rev()
                .find(|(t, _)| self.library.elapsed >= *t)
                .map(|(_, n)| n.clone())
                .unwrap_or_else(|| "—".to_string())
        };

        div()
            .id("chapter-backdrop")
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
                    .top(px(58.))
                    .right(px(22.4))
                    .w(px(300.))
                    .max_h(px(540.))
                    .flex()
                    .flex_col()
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(30.), rgba(0x000000cc).into())
                            .blur_radius(px(60.)),
                    ])
                    .on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {}))
                    .child(
                        // header：padding 11/14、底边 1px、章节 mono 11、状态 accent2 600 11、X 24
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .px(px(14.))
                            .py(px(11.))
                            .border_b_1()
                            .border_color(p.line)
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child("章节"),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .text_size(px(11.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.accent2)
                                    .overflow_hidden()
                                    .child(status),
                            )
                            .child(
                                div()
                                    .id("chapter-x")
                                    .relative()
                                    .size(px(24.))
                                    .rounded(p.r(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(crate::motion::hover_wash(
                                        "chapter-x",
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
                    .child(body),
            )
            .into_any_element()
    }
}
