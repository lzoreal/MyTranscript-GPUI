//! 播放队列：拖动排序与位置换算。

use super::*;
use crate::app::short;
use crate::icons;
use crate::ui::{self};
use gpui::AppContext;

impl AppState {
    pub(super) fn page_queue(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let queue = self.library.queue().clone();
        let current = self.library.current();
        let _total: u32 = queue.iter().map(|e| e.seconds).sum();
        let sub = if p.kind == crate::theme::Kind::Console {
            format!("{} 集待播", queue.len())
        } else {
            "按加入顺序依次播放。".to_string()
        };
        let head = ui::page_head(
            p,
            "UP NEXT",
            "播放队列",
            &sub,
            ui::pill_button(self.rt.motion(), p, "清空队列", false)
                .id("clear-q")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.library.queue_mut().clear();
                    *this.library.current_mut() = 0;
                    this.set_elapsed(0.);
                    this.set_playing(false);
                    this.toast("队列已清空", cx);
                })),
        );

        let mut list = div().flex().flex_col();
        if queue.is_empty() {
            list = list.child(empty_card(p, "队列是空的：在单集页点「加入队列」。"));
        }
        for (i, ep) in queue.iter().enumerate() {
            let id = ep.id.clone();
            let remove_id = id.clone();
            let is_current = i == current;
            let drag_label = format!("第 {} 集 · {}", i + 1, short(&ep.title, 22));
            let drop_to = i;
            // 真壳 `.ep-row`：padding 8 0（行高 61）、序号列 25、封面 44、标题 15/500、副标 11 带字距
            list = list.child(
                div()
                    .id(format!("qrow-{}", id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(8.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .relative()
                    .cursor_pointer()
                    .when(is_current, |el| el.bg(p.wash()))
                    .child(self.rt.motion().hover_wash(
                        format!("qrow-{}", id),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_drag(i, move |_v, _off, _window, cx| {
                        cx.new(|_| DragGhost::new(drag_label.clone()))
                    })
                    .on_drop::<usize>(cx.listener(move |this, src: &usize, _, cx| {
                        this.move_queue_item(*src, drop_to, cx);
                    }))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.play_index(i, cx);
                    }))
                    .child(
                        div()
                            .w(px(25.))
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(if is_current { p.accent } else { p.dim })
                            .child(format!("{:02}", i + 1)),
                    )
                    .child(
                        div()
                            .size(px(44.))
                            .flex_none()
                            .rounded(p.r(4.))
                            .overflow_hidden()
                            .child(ui::cover(
                                self.rt.art(),
                                ui::initial_of(&ep.show),
                                44.,
                                &ep.slug,
                                4.,
                            )),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(15.))
                                    .font_weight(FontWeight::MEDIUM)
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&ep.title, 60)),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{} · {:04}/{:02}",
                                        ui::tracked(&ep.show.to_uppercase()),
                                        ep.stamp.0,
                                        ep.stamp.1
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("qx-{}", remove_id))
                            .size(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(4.))
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("qx-{}", remove_id),
                                gpui::Hsla::from(p.line2),
                                p.r(4.),
                            ))
                            .child(icons::icon("x", 13., p.muted))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if let Some(pos) =
                                    this.library.queue().iter().position(|e| e.id == remove_id)
                                {
                                    // 只有删掉的正好是正在播的那一集才归零；
                                    // 删别的行不能把当前播放位置也一并 reset 掉（以前会把音频拉回 0）
                                    let was_current = this.library.current() == pos;
                                    this.library.queue_mut().remove(pos);
                                    if this.library.current() > pos {
                                        *this.library.current_mut() -= 1;
                                    }
                                    if this.library.current() >= this.library.queue().len() {
                                        *this.library.current_mut() =
                                            this.library.queue().len().saturating_sub(1);
                                    }
                                    if was_current {
                                        this.set_elapsed(0.);
                                    }
                                    cx.notify();
                                }
                            })),
                    ),
            );
        }
        let list = card_shell(p, "", "").child(list);

        let footer = div()
            .flex()
            .items_center()
            .justify_between()
            .mt(px(14.))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("按住行拖到目标位置即可重排；右键或末尾 × 移除。右侧可点「播放全部」。"),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "播放全部", true)
                    .id("play-all")
                    .on_click(cx.listener(|this, _, _, cx| {
                        if !this.library.queue().is_empty() {
                            this.play_index(0, cx);
                        }
                    })),
            );

        // 真壳队列页没有底部提示条与「播放全部」，只有一张卡
        let page = div()
            .flex()
            .flex_col()
            .when(p.kind == crate::theme::Kind::Console, |el| {
                el.px(px(26.)).pt(px(26.)).pb(px(46.))
            })
            .child(head)
            .child(list);
        if p.kind == crate::theme::Kind::Console {
            page
        } else {
            page.child(footer)
        }
    }

    /// 队列拖动重排：把第 from 集插到第 to 位（当前播放跟着挪，不换集）。
    pub fn move_queue_item(&mut self, from: usize, to: usize, cx: &mut gpui::Context<Self>) {
        if from >= self.library.queue().len() || to >= self.library.queue().len() || from == to {
            return;
        }
        let ep = self.library.queue_mut().remove(from);
        self.library.queue_mut().insert(to, ep);
        if self.library.current() == from {
            *self.library.current_mut() = to;
        } else if from < self.library.current() && to >= self.library.current() {
            *self.library.current_mut() -= 1;
        } else if from > self.library.current() && to <= self.library.current() {
            *self.library.current_mut() += 1;
        }
        self.save();
        self.toast(format!("已把第 {} 集移到第 {} 位", from + 1, to + 1), cx);
    }

    // —— 历史 ——
}
