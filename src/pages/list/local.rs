//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn local_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .min_w(px(0.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("LOCAL AUDIO")),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .text_size(px(26.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("本地文件"),
                    )
                    .child(
                        div()
                            .mt(px(9.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("从本机文件夹导入音频；不会上传，也不占离线目录。"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .flex_none()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(p, "＋ 导入文件夹", true)
                            .id("lf-import")
                            .on_click(cx.listener(|this, _, _, cx| {
                                let Some(dir) = rfd::FileDialog::new().pick_folder() else {
                                    return;
                                };
                                let mut found = Vec::new();
                                Self::scan_audio(&dir, 3, &mut found);
                                let n = found.len();
                                this.library.local_files.extend(found);
                                this.toast(
                                    &format!("从「{}」导入 {} 个音频", dir.display(), n),
                                    cx,
                                );
                            })),
                    )
                    .child(
                        ui::pill_button(p, "清空列表", false)
                            .id("lf-clear")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.library.local_files.clear();
                                cx.notify();
                            })),
                    ),
            );

        let body = if self.library.local_files.is_empty() {
            div()
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(14.))
                .h(px(210.))
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_center()
                        .size(px(28.))
                        .rounded_full()
                        .border_1()
                        .border_color(p.dim)
                        .child(div().size(px(4.)).rounded_full().bg(p.dim)),
                )
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child("还没有本地音频，导入文件夹会递归扫描 3 层内的音频文件。"),
                )
        } else {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for (i, (path, size)) in self.library.local_files.clone().into_iter().enumerate() {
                let name = std::path::Path::new(&path)
                    .file_name()
                    .and_then(|x| x.to_str())
                    .unwrap_or("音频")
                    .to_string();
                let mb = size as f64 / (1024. * 1024.);
                let play_path = path.clone();
                let play_name = name.clone();
                list = list.child(
                    div()
                        .id(("lf-row", i))
                        .relative()
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("local-row-{}", i),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.library.live = false;
                            this.library.playing = true;
                            this.rt.audio.play(&play_path, &play_name, 0);
                            this.toast(format!("正在播放本地文件 {play_name}"), cx);
                        }))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(62.))
                        .px(px(16.))
                        .border_b_1()
                        .border_color(rgba(0xffffff0a))
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .justify_center()
                                .size(px(34.))
                                .rounded(p.r(6.))
                                .border_1()
                                .border_color(p.line)
                                .child(icons::icon("waves", 15., p.muted)),
                        )
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w(px(0.))
                                .child(div().text_size(px(13.)).text_color(p.ink).child(name))
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{:.1} MB", mb)),
                                ),
                        )
                        .child(icons::icon("chevron_right", 12., p.dim)),
                );
            }
            list
        };

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(body)
    }
}
