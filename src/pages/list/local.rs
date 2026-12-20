//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::AppState;
use crate::theme::Palette;
use crate::theme::tokens;
use crate::ui::{self};
use gpui::{Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn local_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let local_n = self.library.local_files().len();
        let sub = if local_n > 0 {
            format!("{local_n} 个本地音频 · 只读本机文件")
        } else {
            "从本机文件夹导入音频；不会上传，也不占离线目录。".to_string()
        };
        let acts = div().flex().items_center().flex_none().gap(px(8.)).child(
            ui::pill_button(self.rt.motion(), p, "＋ 导入文件夹", true)
                .id("lf-import")
                .on_click(cx.listener(|this, _, _, cx| {
                    let Some(dir) = rfd::FileDialog::new().pick_folder() else {
                        return;
                    };
                    let mut found = Vec::new();
                    Self::scan_audio(&dir, 3, &mut found);
                    let n = found.len();
                    this.library.local_files_mut().extend(found);
                    this.toast(format!("从「{}」导入 {} 个音频", dir.display(), n), cx);
                })),
        );
        let acts = if local_n > 0 {
            acts.child(
                ui::pill_button(self.rt.motion(), p, "清空列表", false)
                    .id("lf-clear")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.request_confirm(crate::state::ui::ConfirmAction::ClearLocalFiles, cx);
                    })),
            )
        } else {
            acts
        };

        let head = ui::page_head(p, "LOCAL AUDIO", "本地文件", &sub, acts);

        let body = if self.library.local_files().is_empty() {
            let empty = Self::con_empty(
                p,
                "还没有本地音频，导入文件夹会递归扫描 3 层内的音频文件。",
                Some(
                    ui::pill_button(self.rt.motion(), p, "＋ 导入文件夹", true)
                        .id("lf-empty-import")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let Some(dir) = rfd::FileDialog::new().pick_folder() else {
                                return;
                            };
                            let mut found = Vec::new();
                            Self::scan_audio(&dir, 3, &mut found);
                            let n = found.len();
                            this.library.local_files_mut().extend(found);
                            this.toast(format!("从「{}」导入 {} 个音频", dir.display(), n), cx);
                        }))
                        .into_any_element(),
                ),
                140.,
                0.,
            );
            if p.pack.poster() {
                // 真壳 `html[data-theme] .card:has(.empty-line)`：外层卡透明无边框，
                // 空态本身就是唯一面板，别再套一层卡片形成双框。
                div().my(px(14.)).child(empty)
            } else {
                div().child(empty)
            }
        } else {
            self.local_list_body(p, cx)
        };

        div()
            .flex()
            .flex_col()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(body)
    }

    /// 非空本地列表：真壳 `#localList.card.card-pad` → `.ep-filter-row` + `.ep-row` × N。
    fn local_list_body(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let files = self.library.local_files().clone();
        let batch_txt = self.rt.local_asr().map(|(d, t)| {
            if t > 0 && d == 0 {
                format!("排队 {} 个 · 已完成 0/{t}", t)
            } else {
                let pct = d.saturating_mul(100).checked_div(t).unwrap_or(0);
                format!("正在预转写 {pct}% · 已完成 {d}/{t}")
            }
        });
        let mut count = format!("{} 个文件", files.len());
        if let Some(b) = &batch_txt {
            count.push_str(" · ");
            count.push_str(b);
        }
        let batch_key = "lf-batch";
        let batch_col = self.rt.motion().hover_color(batch_key, p.muted, p.ink);
        let batch_btn = div()
            .id(batch_key)
            .tooltip(ui::tip(
                "用本机 Whisper 逐个转写列表里还没有文字稿的本地文件；已有稿的自动跳过，结果存本机缓存",
            ))
            .relative()
            .h(px(30.))
            .px(px(10.))
            .flex()
            .items_center()
            .justify_center()
            .gap(px(4.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(8.))
            .font_family(p.font())
            .text_size(px(11.))
            .text_color(batch_col)
            .cursor_pointer()
            .overflow_hidden()
            .on_click(cx.listener(|this, _, _, cx| this.local_batch_transcribe(cx)))
            .child("⚡ 批量预转写");
        let filter_row = div()
            .flex()
            .items_center()
            .justify_between()
            .flex_wrap()
            .gap(px(4.))
            .mb(px(8.))
            .child(div().text_size(px(11.)).text_color(p.muted).child(count))
            .child(div().flex().ml_auto().child(batch_btn));
        let mut list = div().flex().flex_col().child(filter_row);

        for (i, (path, size)) in files.into_iter().enumerate() {
            let it = crate::local::item(&path, size);
            let row_key = format!("lf-row-{i}");
            let title_col = self.rt.motion().hover_color(&row_key, p.ink, p.accent_ink);
            let art_label = if it.video {
                "▶".to_string()
            } else {
                it.title.chars().take(2).collect::<String>().to_uppercase()
            };
            let mut sub_parts = vec![it.path.clone()];
            if it.size > 0 {
                sub_parts.push(crate::models::fmt_bytes(it.size));
            }
            if it.video {
                sub_parts.push("视频".to_string());
            }
            let sub_txt = sub_parts.join(" · ");
            let (play_path, play_title, is_video) = (it.path.clone(), it.title.clone(), it.video);
            let del_path = it.path.clone();
            let del_key = format!("lf-del-{i}");
            let del_btn = self.rt.motion().hover_fade(
                del_key.clone(),
                p.line.opacity(0.),
                p.line,
                p.muted,
                p.ink,
            )(
                div()
                    .id(del_key.clone())
                    .relative()
                    .size(px(32.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(8.))
                    .border_1()
                    .text_size(px(12.5))
                    .cursor_pointer()
                    .overflow_hidden()
                    .child(self.rt.motion().hover_wash(
                        del_key.clone(),
                        gpui::Hsla::from(p.accent.opacity(0.08)),
                        p.r(8.),
                    ))
                    .child("✕")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.local_remove(&del_path, cx);
                    })),
            );
            let row = div()
                .id(("lf-row", i))
                .relative()
                .flex()
                .items_center()
                .gap(px(12.))
                .py(if p.sharp { px(8.) } else { px(12.) })
                .when(!p.sharp, |d| d.min_h(px(64.)))
                .border_b_1()
                .border_color(p.line)
                .cursor_pointer()
                .overflow_hidden()
                .child(self.rt.motion().hover_wash(
                    row_key.clone(),
                    gpui::Hsla::from(p.accent.opacity(0.06)),
                    px(0.),
                ))
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.local_open(&play_path, &play_title, is_video, cx);
                }))
                .child(
                    div()
                        .size(px(44.))
                        .flex_none()
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(p.line)
                        .bg(gpui::linear_gradient(
                            145.,
                            gpui::linear_color_stop(p.bg, 0.),
                            gpui::linear_color_stop(mix_rgba(p.accent, p.bg, 0.45), 1.),
                        ))
                        .font_family(p.font())
                        .font_weight(FontWeight::BOLD)
                        .text_size(px(11.))
                        .text_color(tokens::white_solid())
                        .child(art_label),
                )
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w(px(0.))
                        .child(
                            div()
                                .font_family(if p.sharp { "Segoe UI" } else { p.font() })
                                .font_weight(if p.sharp {
                                    FontWeight::MEDIUM
                                } else {
                                    FontWeight::NORMAL
                                })
                                .text_size(if p.sharp { px(15.) } else { px(12.5) })
                                .line_height(if p.sharp { px(20.25) } else { px(18.125) })
                                .text_color(title_col)
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .child(it.title.clone()),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .font_family(p.font())
                                .text_size(px(11.))
                                .text_color(p.muted)
                                .whitespace_nowrap()
                                .overflow_hidden()
                                .child(if p.sharp {
                                    sub_txt.to_uppercase()
                                } else {
                                    sub_txt
                                }),
                        ),
                )
                .child(del_btn);
            // 点击 ✕ 不应顺带打开文件：事件在子元素处理，gpui 不向上冒泡到 on_click。
            list = list.child(row);
        }
        div()
            .mt(px(20.))
            // AES-01：海报墙「去容器」——本地文件列表不留外层卡，行直接落在暗房底上。
            .when(!p.pack.poster(), |d| {
                d.p(px(18.))
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.r(10.))
                    .bg(p.surface())
            })
            .child(list)
    }
}

fn mix_rgba(a: gpui::Rgba, b: gpui::Rgba, t: f32) -> gpui::Rgba {
    gpui::Rgba {
        r: a.r * t + b.r * (1. - t),
        g: a.g * t + b.g * (1. - t),
        b: a.b * t + b.b * (1. - t),
        a: 1.,
    }
}
