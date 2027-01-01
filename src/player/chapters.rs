//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use crate::data::clock;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui;
use gpui::{Animation, AnimationExt, AnyElement, BoxShadow, MouseButton, div, px};
impl AppState {
    /// 真壳 `#chapterSheet`：右上角浮层（不是居中弹窗）。几何照 `.chapter-sheet`：
    /// fixed → 这里用 absolute；top 58 / right clamp(12px,2vw,26px)（1120 下 22.4）/ width 300 /
    /// max-height 540 / 圆角 8（播控台被覆盖成 0）/ 1px `--line` / `--panel` 底 / 0 30px 60px -30px 阴影。
    pub(crate) fn chapters_popover(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let list = self.chapters_with_img();
        let ai_active = self.chapters_is_ai();
        let ch_key = self
            .current_episode()
            .map(|e| format!("ch:{}", e.id))
            .unwrap_or_default();
        let st = &self.ui.study_ai().chapters;
        let gen_busy = st.busy && st.key == ch_key;
        let gen_err = if st.key == ch_key && !st.busy {
            st.error.clone()
        } else {
            None
        };
        let mut body = div()
            .flex()
            .flex_col()
            .py(px(6.))
            .px(px(4.))
            .overflow_hidden()
            .max_h(px(480.));
        if list.is_empty() {
            let gen_btn = ui::btn_ghost(
                self.rt.motion(),
                p,
                "chapters-ai-gen",
                if gen_busy {
                    "AI 生成中…"
                } else {
                    "✦ AI 生成章节"
                },
            )
            .id("chapters-ai-gen")
            .rounded(p.r(8.))
            .on_click(cx.listener(|this, _, _, cx| {
                this.study_analyze_chapters(cx);
            }));
            let mut empty = div()
                .px(px(12.))
                .py(px(12.))
                .flex()
                .flex_col()
                .items_start()
                .gap(px(8.))
                .text_size(crate::ui::fs(12.5))
                .line_height(crate::ui::fs(21.25))
                .text_color(p.muted)
                .child(
                    div()
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.dim)
                        .child(if gen_busy {
                            "AI 正在按文字稿划分章节，稍等…"
                        } else {
                            ""
                        }),
                )
                .child(gen_btn);
            if let Some(err) = gen_err.filter(|_| !gen_busy) {
                empty = empty.child(
                    div()
                        .text_size(crate::ui::fs(11.5))
                        .line_height(crate::ui::fs(18.))
                        .text_color(p.accent)
                        .child(format!("生成失败：{err}")),
                );
            }
            body = body.child(empty);
        } else {
            let now = self.library.elapsed();
            for (i, (at, name, img)) in list.iter().enumerate() {
                let at = *at;
                let name = name.clone();
                let on = {
                    let next = list.get(i + 1).map(|(t, _, _)| *t).unwrap_or(f32::MAX);
                    now >= at && now < next
                };
                let thumb = img.as_ref().map(|url| {
                    let key = format!("chapimg-{}", crate::art::key_of(url));
                    self.rt.art().ensure_remote(&key, url);
                    (key, ui::initial_of(&name).to_string())
                });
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
                        .when(on, |d| d.bg(crate::theme::tokens::console_accent_15()))
                        .child(self.rt.motion().hover_wash(
                            format!("cs-item-{i}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(8.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.set_elapsed(at);
                            *this.ui.sheet_mut() = None;
                            *this.ui.player_open_mut() = true;
                            cx.notify();
                        }))
                        .when(thumb.is_some(), |row| {
                            let (key, initial) = thumb.clone().unwrap();
                            row.items_center().child(ui::cover(
                                self.rt.art(),
                                &initial,
                                34.,
                                &key,
                                4.,
                            ))
                        })
                        .child(
                            div()
                                .min_w(px(42.))
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.accent2)
                                .child(clock(at)),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .text_size(crate::ui::fs(12.5))
                                .line_height(crate::ui::fs(18.75))
                                .overflow_hidden()
                                .child(name),
                        ),
                );
            }
        }

        let status = if list.is_empty() {
            String::new()
        } else {
            list.iter()
                .rev()
                .find(|(t, _, _)| self.library.elapsed() >= *t)
                .map(|(_, n, _)| n.clone())
                .unwrap_or_else(|| "—".to_string())
        };

        let ghost = self.ui.sheet_ghost();
        div()
            .id("chapter-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                }),
            )
            .child(
                // 真壳 #chapterSheet 带 `.anim-sheet`：translateY 6px → 0 + 淡入，180ms
                // cubic-bezier(.16,1,.3,1)（此处 ease_out_quint 逼近）。
                div()
                    .absolute()
                    .top(px(58.))
                    .right(px(22.4))
                    .w(px(300.))
                    .child(
                        div()
                            .w_full()
                            .max_h(px(540.))
                            .flex()
                            .flex_col()
                            .rounded(p.r(8.))
                            .border_1()
                            .border_color(p.line)
                            .bg(p.overlay_bg())
                            .shadow(vec![
                                BoxShadow::new(
                                    px(0.),
                                    px(30.),
                                    crate::theme::tokens::black_80().into(),
                                )
                                .blur_radius(px(60.)),
                            ])
                            .on_mouse_down(
                                MouseButton::Left,
                                cx.listener(|_, _, _, cx| cx.stop_propagation()),
                            )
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
                                            .text_size(crate::ui::fs(11.))
                                            .text_color(p.muted)
                                            .child("章节"),
                                    )
                                    .when(ai_active, |d| {
                                        d.child(
                                            div()
                                                .px(px(5.))
                                                .h(px(16.))
                                                .flex()
                                                .items_center()
                                                .rounded(px(4.))
                                                .border_1()
                                                .border_color(p.line2)
                                                .font_family("Consolas")
                                                .text_size(crate::ui::fs(9.5))
                                                .text_color(p.status())
                                                .child("AI"),
                                        )
                                    })
                                    .child(
                                        div()
                                            .flex_1()
                                            .min_w(px(0.))
                                            .text_size(crate::ui::fs(11.))
                                            .font_weight(gpui::FontWeight::SEMIBOLD)
                                            .text_color(if list.is_empty() {
                                                p.muted
                                            } else {
                                                p.status()
                                            })
                                            .overflow_hidden()
                                            .child(if list.is_empty() {
                                                "本集没有章节信息".to_string()
                                            } else {
                                                status
                                            }),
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
                                            .child(self.rt.motion().hover_wash(
                                                "chapter-x",
                                                gpui::Hsla::from(p.wash()),
                                                p.r(6.),
                                            ))
                                            .on_click(cx.listener(|this, _, _, cx| {
                                                *this.ui.sheet_mut() = None;
                                                cx.notify();
                                            }))
                                            .child(icons::icon("x", 14., p.muted)),
                                    ),
                            )
                            .child(body)
                            .when(ai_active, |d| {
                                let regen = ui::btn_ghost(
                                    self.rt.motion(),
                                    p,
                                    "chapters-ai-regen",
                                    if gen_busy {
                                        "AI 生成中…"
                                    } else {
                                        "↻ 重新生成章节"
                                    },
                                )
                                .id("chapters-ai-regen")
                                .rounded(p.r(8.))
                                .on_click(cx.listener(
                                    |this, _, _, cx| {
                                        this.study_analyze_chapters(cx);
                                    },
                                ));
                                d.child(
                                    div()
                                        .px(px(14.))
                                        .py(px(8.))
                                        .border_t_1()
                                        .border_color(p.line)
                                        .flex()
                                        .child(regen),
                                )
                            })
                            .with_animation(
                                ("chapter-sheet-in", self.ui.sheet_gen()),
                                Animation::new(crate::motion::anim_dur(if ghost {
                                    1
                                } else {
                                    180
                                }))
                                .with_easing(gpui::ease_out_quint()),
                                move |el, t| {
                                    if ghost {
                                        el.opacity(1.0)
                                    } else {
                                        el.opacity(t).relative().top(px(6.0 * (1.0 - t)))
                                    }
                                },
                            ),
                    ),
            )
            .into_any_element()
    }
}
