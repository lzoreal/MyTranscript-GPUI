//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Animation, AnimationExt, AnyElement, BoxShadow, MouseButton, div, px};
impl AppState {
    /// 真壳 `#typeSheet`「阅读排版」：320×462，贴在窗口右下（x=777/y=125 @1120），
    /// 不是居中模态。顺序：阅读排版 / 字幕语言 / 按句拆分 / 阅读宽度 / 字号 /
    /// 行距 / 段间距 / 字间距 / 未读文字 / 实验数据。
    pub(crate) fn typesheet(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
        // 面板贴右下：top 125 / right 23 / 320×462（相对窗口，不按 1120 基准算 -- 窗口一变就错位）
        let track_w = 320. - 32.;
        let can_restore = self.rt.doc_base().is_some();
        let import_note = self.ui.type_note().clone();
        let import_kind = self.ui.type_note_kind();
        let mut panel = div()
            .size_full()
            .flex()
            .flex_col()
            .pt(px(14.))
            .px(px(16.))
            .pb(px(6.))
            .bg(p.overlay_bg())
            .border_1()
            .border_color(p.line2)
            .rounded(px(if p.sharp { 0. } else { 2. }));
        if !p.sharp {
            panel = panel.shadow(vec![
                BoxShadow::new(px(0.), px(12.), p.shadow().into()).blur_radius(px(34.)),
            ]);
        }
        // 头部：小字眉标 + 重置 + ✕
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .pb(px(9.))
                .mb(px(12.))
                .border_b_1()
                .border_color(p.line2)
                .child(
                    div()
                        .flex_1()
                        .text_size(crate::ui::fs(11.))
                        .font_weight(gpui::FontWeight::MEDIUM)
                        .text_color(p.muted)
                        .child(ui::tracked("阅读排版")),
                )
                .child(
                    div()
                        .id("ts-reset")
                        .relative()
                        .px(px(7.))
                        .py(px(4.))
                        .text_size(crate::ui::fs(11.))
                        .text_color(self.rt.motion().hover_color("ts-reset", p.muted, p.ink))
                        .cursor_pointer()
                        .child(self.rt.motion().hover_probe("ts-reset", "ts-reset"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.reader_scale_mut() = 100.;
                            *this.prefs.reader_lh_mut() = 1.78;
                            *this.prefs.reader_w_mut() = 780.;
                            *this.prefs.reader_gap_mut() = 4.;
                            *this.prefs.reader_ls_mut() = 0.06;
                            *this.prefs.reader_pending_mut() = 42.;
                            this.save();
                            cx.notify();
                        }))
                        .child("重置"),
                )
                .child(
                    div()
                        .id("ts-close")
                        .relative()
                        .size(px(22.))
                        .rounded_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            "ts-close",
                            gpui::Hsla::from(p.wash()),
                            px(999.),
                        ))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = None;
                            cx.notify();
                        }))
                        .child(icons::icon("x", 11., p.muted)),
                ),
        );
        // 字幕语言：EN / 中文 / 双语（等宽分段，贴右）
        let lang = self.prefs.lang();
        let mut seg = div()
            .flex()
            .h(px(31.))
            .rounded(px(if p.sharp { 0. } else { 4. }))
            .border_1()
            .border_color(p.line)
            .overflow_hidden();
        for (i, mode) in crate::store::LangMode::ALL.iter().enumerate() {
            let on = lang == *mode;
            let label = mode.label();
            seg = seg.child(
                div()
                    .id(format!("ts-lang-{i}"))
                    .h_full()
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .text_size(crate::ui::fs(11.5))
                    .text_color(if on { p.ink } else { p.muted })
                    .when(on, |d| d.bg(p.accent.opacity(0.16)))
                    .when(i > 0, |d| d.border_l_1().border_color(p.line))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.lang_mut() = *mode;
                        *this.prefs.bilingual_mut() =
                            this.prefs.lang() != crate::store::LangMode::En;
                        this.save();
                        cx.notify();
                    }))
                    .child(label.to_string()),
            );
        }
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .h(px(31.))
                .gap(px(8.))
                .child(
                    div()
                        .text_size(crate::ui::fs(12.5))
                        .text_color(p.ink)
                        .child("字幕语言"),
                )
                .child(div().flex_1())
                .child(seg),
        );
        // 按句拆分 · AntennaPod
        let rd_seg = self.prefs.rd_segment();
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .h(px(20.))
                .mt(px(12.))
                .mb(px(0.))
                .child(
                    div()
                        .flex_1()
                        .text_size(crate::ui::fs(12.5))
                        .text_color(p.ink)
                        .child("按句拆分 · AntennaPod"),
                )
                .child(
                    ui::switch(p, rd_seg)
                        .id("ts-seg")
                        .cursor_pointer()
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.prefs.rd_segment_mut() = !this.prefs.rd_segment();
                            this.save();
                            cx.notify();
                        })),
                ),
        );

        // 六个滑杆：标签 + 右值 + 2px 轨道 + 16px 圆钮（整条按格可点）
        let rows: Vec<(&'static str, String, f32, f32, f32)> = vec![
            (
                "阅读宽度",
                format!("{} px", self.prefs.reader_w().round() as i32),
                (self.prefs.reader_w() - 560.) / 540.,
                560.,
                1100.,
            ),
            (
                "字号",
                format!("{}%", self.prefs.reader_scale().round() as i32),
                (self.prefs.reader_scale() - 85.) / 55.,
                85.,
                140.,
            ),
            (
                "行距",
                format!("{:.2}", self.prefs.reader_lh()),
                (self.prefs.reader_lh() - 1.4) / 0.8,
                1.4,
                2.2,
            ),
            (
                "段间距",
                format!("{} px", self.prefs.reader_gap().round() as i32),
                self.prefs.reader_gap() / 32.,
                0.,
                32.,
            ),
            (
                "字间距",
                format!("{:.2} px", self.prefs.reader_ls()),
                self.prefs.reader_ls() / 2.,
                0.,
                2.,
            ),
            (
                "未读文字",
                format!("{}%", self.prefs.reader_pending().round() as i32),
                (self.prefs.reader_pending() - 15.) / 65.,
                15.,
                80.,
            ),
        ];
        for (idx, (label, text, frac, lo, hi)) in rows.iter().enumerate() {
            let label = *label;
            let text = text.clone();
            let frac = frac.clamp(0., 1.);
            let lo = *lo;
            let hi = *hi;
            let cells = 40usize;
            let mut bar = div().flex().h_full().w_full();
            for c in 0..cells {
                let v = lo + (hi - lo) * (c as f32 / (cells - 1) as f32);
                bar = bar.child(
                    div()
                        .id(("ts-cell", idx * 100 + c))
                        .flex_1()
                        .h_full()
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            match idx {
                                0 => *this.prefs.reader_w_mut() = v.round(),
                                1 => *this.prefs.reader_scale_mut() = v.round(),
                                2 => *this.prefs.reader_lh_mut() = (v * 50.).round() / 50.,
                                3 => *this.prefs.reader_gap_mut() = v.round(),
                                4 => *this.prefs.reader_ls_mut() = (v * 50.).round() / 50.,
                                _ => *this.prefs.reader_pending_mut() = v.round(),
                            }
                            this.save();
                            cx.notify();
                        })),
                );
            }
            panel = panel.child(
                div()
                    .flex()
                    .flex_col()
                    .mt(px(if idx == 0 { 19. } else { 8. }))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .h(px(15.))
                            .child(
                                div()
                                    .flex_1()
                                    .text_size(crate::ui::fs(12.5))
                                    .text_color(p.ink)
                                    .child(label),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(11.))
                                    .font_family("Consolas")
                                    .text_color(p.muted)
                                    .child(text),
                            ),
                    )
                    .child(
                        div()
                            .relative()
                            .h(px(14.))
                            .w(px(track_w))
                            .mt(px(2.))
                            .child(
                                div()
                                    .absolute()
                                    .left_0()
                                    .right_0()
                                    .top(px(6.))
                                    .h(px(2.))
                                    .bg(p.line2),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .left_0()
                                    .top(px(6.))
                                    .h(px(2.))
                                    .w(gpui::relative(frac))
                                    .bg(p.accent),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top(px(0.))
                                    .left(gpui::relative(frac))
                                    .ml(px(-7.))
                                    .size(px(14.))
                                    .rounded_full()
                                    .bg(p.accent)
                                    .border_1()
                                    .border_color(p.panel),
                            )
                            .child(bar),
                    ),
            );
        }
        // 实验数据：两个文本按钮 + 说明（真壳里导入按钮在本地音频时才可用，这里给同样的可见结构）
        panel = panel
            .child(
                div()
                    .mt(px(6.))
                    .flex()
                    .items_center()
                    .h(px(22.))
                    .child(
                        div()
                            .flex_1()
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.ink)
                            .child("实验数据"),
                    )
                    .child(
                        div()
                            .id("ts-import")
                            .relative()
                            .px(px(6.))
                            .text_size(crate::ui::fs(11.5))
                            .text_color(self.rt.motion().hover_color("ts-import", p.muted, p.ink))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("ts-import", "ts-import"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                if let Some(path) =
                                    crate::settings::pick_file(&["json", "vtt"], "导入实验数据")
                                {
                                    this.import_experiment_path(&path, cx);
                                }
                            }))
                            .child("导入 JSON / VTT…"),
                    )
                    .child(
                        div()
                            .id("ts-restore")
                            .px(px(6.))
                            .text_size(crate::ui::fs(11.5))
                            .text_color(if can_restore { p.muted } else { p.dim })
                            .when(can_restore, |d| {
                                d.cursor_pointer().on_click(cx.listener(|this, _, _, cx| {
                                    this.restore_experiment(cx);
                                }))
                            })
                            .child("还原"),
                    ),
            )
            .when(!import_note.is_empty(), |d| {
                d.child(
                    div()
                        .mt(px(2.))
                        .text_size(crate::ui::fs(11.5))
                        .line_height(crate::ui::fs(17.8))
                        .text_color(match import_kind {
                            1 => p.ink,
                            2 => p.accent,
                            _ => p.muted,
                        })
                        .child(import_note),
                )
            });
        let ghost = self.ui.sheet_ghost();
        div()
            .absolute()
            .inset_0()
            .child(div().absolute().inset_0().on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                }),
            ))
            // 真壳 #typeSheet 带 `.anim-sheet`：translateY 8px → 0 + 淡入，180ms。
            .child(
                div()
                    .absolute()
                    .top(px(125.))
                    .right(px(23.))
                    .w(px(320.))
                    .h(px(462.))
                    .child(
                        panel.with_animation(
                            ("type-sheet-in", self.ui.sheet_gen()),
                            Animation::new(crate::motion::anim_dur(if ghost { 1 } else { 180 }))
                                .with_easing(gpui::ease_out_quint()),
                            move |el, t| {
                                if ghost {
                                    el.opacity(1.0)
                                } else {
                                    el.opacity(t).relative().top(px(8.0 * (1.0 - t)))
                                }
                            },
                        ),
                    ),
            )
            .into_any_element()
    }
}
