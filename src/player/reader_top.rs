//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn reader_full_top(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        if p.pack == crate::theme::Pack::Surveillance {
            let series_open = self.ui.reader_series_open() || self.ui.reader_series_anim() == 0;
            let notes_open = self.ui.reader_notes_open() || self.ui.reader_notes_anim() == 0;
            let show = self
                .current_episode()
                .map(|e| e.show.clone())
                .unwrap_or_default();
            let back = div()
                .id("rdx-back")
                .flex()
                .items_center()
                .gap(px(6.))
                .h(px(32.))
                .px(px(12.))
                .rounded(px(4.))
                .border_1()
                .border_color(p.line)
                .font_family("Consolas")
                .text_size(px(11.))
                .text_color(p.muted)
                .cursor_pointer()
                .hover(|s| s.border_color(p.accent).text_color(p.accent))
                .child("←")
                .child("主页")
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Home;
                    cx.notify();
                }));
            let tab = |id: &'static str, label: &'static str, on: bool| {
                div()
                    .id(id)
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(32.))
                    .px(px(18.))
                    .rounded_full()
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .bg(if on {
                        p.accent.opacity(0.08)
                    } else {
                        gpui::rgba(0x00000000)
                    })
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(if on { p.accent } else { p.muted })
                    .cursor_pointer()
                    .child(label)
            };
            let series_btn = tab("rdx-tab-series", "剧集", series_open).on_click(cx.listener(
                |this, _, _, cx| {
                    let open = this.ui.reader_series_open() || this.ui.reader_series_anim() == 0;
                    *this.ui.reader_series_open_mut() = !open;
                    *this.ui.reader_series_anim_mut() += 1;
                    cx.notify();
                },
            ));
            let notes_btn =
                tab("rdx-tab-notes", "笔记", notes_open).on_click(cx.listener(|this, _, _, cx| {
                    let open = this.ui.reader_notes_open() || this.ui.reader_notes_anim() == 0;
                    *this.ui.reader_notes_open_mut() = !open;
                    *this.ui.reader_notes_anim_mut() += 1;
                    cx.notify();
                }));
            return div()
                .h(px(52.))
                .flex_none()
                .w_full()
                .flex()
                .items_center()
                .justify_between()
                .px(px(16.))
                .bg(gpui::rgba(0x0a0e0cff))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(back)
                        .child(series_btn)
                        .child(notes_btn),
                )
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(show.to_lowercase()),
                );
        }
        // ---- 顶部阅读器条（console：真壳 `.reader-top-actions` 后段覆盖） ----
        // 紧贴 62px 通道条：`html[data-theme="console"] .reader-top-actions` 高 52
        // 为背景 panel、下边框 line2；所有按钮高 26、直角、line2 描边、等宽 11px。
        let rail = |id: &'static str, label: &'static str, on: bool| {
            let edge = |hovered: gpui::Hsla| {
                if on {
                    gpui::Hsla::from(p.accent_ink)
                } else {
                    hovered
                }
            };
            div()
                .id(id)
                .relative()
                .h(px(26.))
                .min_w(px(44.))
                .px(px(10.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(0.))
                .border_1()
                .border_color(edge(self.rt.motion().hover_color(
                    id,
                    p.line2,
                    p.accent_ink,
                )))
                .when(on, |d| d.bg(p.accent.opacity(0.08)))
                .font_family("Consolas")
                .text_size(px(11.))
                .text_color(edge(self.rt.motion().hover_color(
                    id,
                    p.muted,
                    p.accent_ink,
                )))
                .cursor_pointer()
                .child(self.rt.motion().hover_probe(id, id))
                .child(label)
        };
        let winbtn = |id: &'static str, icon: &'static str, size: f32, w: f32| {
            div()
                .id(id)
                .relative()
                .w(px(w))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(
                    self.rt
                        .motion()
                        .hover_wash(id, gpui::Hsla::from(p.wash()), px(0.)),
                )
                .child(icons::icon(icon, size, p.dim))
        };

        let back = div()
            .id("rdx-back")
            .relative()
            .flex()
            .items_center()
            .gap(px(4.))
            .h(px(26.))
            .px(px(8.))
            .rounded(px(0.))
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("rdx-back", p.line2, p.accent_ink),
            )
            .font_family("Consolas")
            .text_size(px(11.))
            .text_color(
                self.rt
                    .motion()
                    .hover_color("rdx-back", p.muted, p.accent_ink),
            )
            .cursor_pointer()
            .child(self.rt.motion().hover_probe("rdx-back", "rdx-back"))
            .child(icons::icon(
                "chevron_left",
                11.,
                gpui::Rgba::from(
                    self.rt
                        .motion()
                        .hover_color("rdx-back", p.muted, p.accent_ink),
                ),
            ))
            .child("主页")
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.page_mut() = Page::Home;
                cx.notify();
            }));

        div()
            .h(px(52.))
            .flex_none()
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .px(px(22.))
            .bg(p.panel)
            .border_b_1()
            .border_color(p.line2)
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(back)
                    .child(rail("rdx-tab-series", "剧集", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::Queue);
                            cx.notify();
                        },
                    )))
                    .child(rail("rdx-tab-notes", "笔记", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.go(Page::Notes, cx);
                        },
                    )))
                    .when(self.library.intensive_collapsed(), |d| {
                        d.child(rail("rdx-tab-sharp", "精听", true).on_click(cx.listener(
                            |this, _, _, cx| {
                                this.toggle_intensive(cx);
                            },
                        )))
                    }),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .h_full()
                    .gap(px(8.))
                    .child(
                        // 真壳 `#clipNowBtn.reader-rail-btn`：◉ 精听刚才（不依赖文字稿重识别刚才 15 秒）。
                        // 这里只保留入口与样式；等本地实时识别接好后直接走同一按钮。
                        div()
                            .id("rdx-clip-now")
                            .relative()
                            .flex()
                            .items_center()
                            .gap(px(5.))
                            .h(px(26.))
                            .min_w(px(44.))
                            .px(px(10.))
                            .rounded(px(0.))
                            .border_1()
                            .border_color(self.rt.motion().hover_color(
                                "rdx-clip-now",
                                p.line2,
                                p.accent_ink,
                            ))
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(self.rt.motion().hover_color(
                                "rdx-clip-now",
                                p.muted,
                                p.accent_ink,
                            ))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("rdx-clip-now", "rdx-clip-now"))
                            .child("◉ 精听刚才")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.clip_now_click(15, cx);
                            })),
                    )
                    .child(
                        // 真壳 `data-win="mini"`：两片叠放方框，点开桌面迷你窗。
                        winbtn("rdx-mini", "win_mini", 13., 28.).on_click(cx.listener(
                            |this, _, _, cx| {
                                this.toggle_float(cx);
                            },
                        )),
                    )
                    .child(winbtn("rdx-min", "win_min", 12., 40.))
                    .child(winbtn("rdx-max", "win_max", 11., 40.))
                    .child(
                        div()
                            .id("rdx-close")
                            .relative()
                            .w(px(44.))
                            .h_full()
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                "rdx-close",
                                gpui::Hsla::from(crate::theme::tokens::alert_red()),
                                px(0.),
                            ))
                            .child(icons::icon("x", 12., p.dim))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.flush_store();
                                cx.quit()
                            })),
                    ),
            )
    }
}
