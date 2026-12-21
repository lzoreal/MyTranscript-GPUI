//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui;
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn reader_full_top(
        &self,
        p: &Palette,
        window: &gpui::Window,
        cx: &mut Context<Self>,
    ) -> Div {
        // 非 console / 非监控：真壳 base `.reader-top-actions`（58 高、92% bg 条、
        // ← 主页 + 剧集/笔记圆角胶囊 + 右缘节目名），供 Glass/Liquid/Mono/Minimal
        // 的 player-open 阅读器使用（见 render.rs full_reader 条件）。
        if p.kind != crate::theme::Kind::Console && p.pack != crate::theme::Pack::Surveillance {
            let vw = f32::from(window.viewport_size().width);
            let series_open =
                self.ui.reader_series_open() || (self.ui.reader_series_anim() == 0 && vw >= 1200.);
            let notes_open =
                self.ui.reader_notes_open() || (self.ui.reader_notes_anim() == 0 && vw >= 1200.);
            let show = self
                .current_episode()
                .map(|e| e.show.clone())
                .unwrap_or_default();
            let back = div()
                .id("grdx-back")
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(30.))
                .px(px(8.))
                .text_size(px(11.))
                .text_color(p.muted)
                .cursor_pointer()
                .hover(|s| s.text_color(p.ink))
                .child("←")
                .child("主页")
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.page_mut() = Page::Home;
                    cx.notify();
                }));
            let pill = |id: &'static str, label: &'static str, on: bool| {
                div()
                    .id(id)
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(30.))
                    .px(px(12.))
                    .rounded_full()
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .bg(if on {
                        p.accent.opacity(0.08)
                    } else {
                        crate::theme::tokens::clear()
                    })
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(if on { p.accent_ink } else { p.muted })
                    .cursor_pointer()
                    .hover(|s| s.text_color(p.accent_ink))
                    .child(label)
            };
            let series_btn = pill("grdx-series", "剧集", series_open).on_click(cx.listener(
                |this, _, window, cx| {
                    let wide = f32::from(window.viewport_size().width) >= 1200.;
                    let open =
                        this.ui.reader_series_open() || (this.ui.reader_series_anim() == 0 && wide);
                    *this.ui.reader_series_open_mut() = !open;
                    *this.ui.reader_series_anim_mut() += 1;
                    cx.notify();
                },
            ));
            let notes_btn = pill("grdx-notes", "笔记", notes_open).on_click(cx.listener(
                |this, _, window, cx| {
                    let wide = f32::from(window.viewport_size().width) >= 1200.;
                    let open =
                        this.ui.reader_notes_open() || (this.ui.reader_notes_anim() == 0 && wide);
                    *this.ui.reader_notes_open_mut() = !open;
                    *this.ui.reader_notes_anim_mut() += 1;
                    cx.notify();
                },
            ));
            return div()
                .h(px(58.))
                .flex_none()
                .w_full()
                .flex()
                .items_center()
                .justify_between()
                .px(px((vw * 0.03).clamp(18., 48.)))
                .bg(p.bg.opacity(0.92))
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
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .when(vw > 1320. && !show.is_empty(), |d| {
                            d.child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.accent2)
                                    .child(ui::tracked(&show.to_lowercase())),
                            )
                        })
                        .child(self.win_ctl_app(
                            p,
                            (
                                "rdx-win-mini",
                                "rdx-win-min",
                                "rdx-win-max",
                                "rdx-win-close",
                            ),
                            false,
                            window,
                            cx,
                        )),
                );
        }
        if p.pack == crate::theme::Pack::Surveillance {
            let vw = f32::from(window.viewport_size().width);
            let series_open =
                self.ui.reader_series_open() || (self.ui.reader_series_anim() == 0 && vw >= 1200.);
            let notes_open =
                self.ui.reader_notes_open() || (self.ui.reader_notes_anim() == 0 && vw >= 1200.);
            // ≤1080 时正文不再被侧栏挤窄（侧栏改浮层），但顶栏动作仍按真壳让出侧栏宽度；
            // ≤820 真壳把顶栏范围收回整宽。
            let narrow_inset = vw <= 1080. && vw > 820.;
            let pad_l = if narrow_inset && series_open {
                220.
            } else {
                0.
            };
            let pad_r = if narrow_inset && notes_open { 250. } else { 0. };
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
                        crate::theme::tokens::clear()
                    })
                    .font_family("Consolas")
                    .text_size(px(11.))
                    .text_color(if on { p.accent } else { p.muted })
                    .cursor_pointer()
                    .child(label)
            };
            let series_btn = tab("rdx-tab-series", "剧集", series_open).on_click(cx.listener(
                |this, _, window, cx| {
                    let wide = f32::from(window.viewport_size().width) >= 1200.;
                    let open =
                        this.ui.reader_series_open() || (this.ui.reader_series_anim() == 0 && wide);
                    *this.ui.reader_series_open_mut() = !open;
                    *this.ui.reader_series_anim_mut() += 1;
                    cx.notify();
                },
            ));
            let notes_btn = tab("rdx-tab-notes", "笔记", notes_open).on_click(cx.listener(
                |this, _, window, cx| {
                    let wide = f32::from(window.viewport_size().width) >= 1200.;
                    let open =
                        this.ui.reader_notes_open() || (this.ui.reader_notes_anim() == 0 && wide);
                    *this.ui.reader_notes_open_mut() = !open;
                    *this.ui.reader_notes_anim_mut() += 1;
                    cx.notify();
                },
            ));
            return div()
                .h(px(52.))
                .flex_none()
                .w_full()
                .flex()
                .items_center()
                .justify_between()
                .px(px(16.))
                .when(pad_l > 0., |d| d.pl(px(pad_l)))
                .when(pad_r > 0., |d| d.pr(px(pad_r)))
                .bg(crate::theme::tokens::fixed_rgba_0a0e0cff())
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
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .when(vw > 1320., |d| {
                            d.child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(show.to_lowercase()),
                            )
                        })
                        .child(self.win_ctl_app(
                            p,
                            (
                                "rdx-win-mini",
                                "rdx-win-min",
                                "rdx-win-max",
                                "rdx-win-close",
                            ),
                            false,
                            window,
                            cx,
                        )),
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
                    .child(
                        winbtn("rdx-min", "win_min", 12., 40.)
                            .on_click(cx.listener(|_, _, window, _| window.minimize_window())),
                    )
                    .child(
                        winbtn(
                            "rdx-max",
                            if window.is_maximized() {
                                "win_restore"
                            } else {
                                "win_max"
                            },
                            11.,
                            40.,
                        )
                        .on_click(cx.listener(|_, _, window, _| window.zoom_window())),
                    )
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
