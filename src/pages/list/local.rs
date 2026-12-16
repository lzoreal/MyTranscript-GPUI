//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px};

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
        let acts = div()
            .flex()
            .items_center()
            .flex_none()
            .gap(px(8.))
            .child(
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
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "清空列表", false)
                    .id("lf-clear")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.library.local_files_mut().clear();
                        cx.notify();
                    })),
            );

        let head = ui::page_head(p, "LOCAL AUDIO", "本地文件", &sub, acts);

        let body = if self.library.local_files().is_empty() {
            div().child(Self::con_empty(
                p,
                "还没有本地音频，导入文件夹会递归扫描 3 层内的音频文件。",
                None,
                210.,
                0.,
            ))
        } else {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for (i, (path, size)) in self.library.local_files().clone().into_iter().enumerate() {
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
                        .child(self.rt.motion().hover_wash(
                            format!("local-row-{}", i),
                            gpui::Hsla::from(p.wash()),
                            px(0.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.library.live_mut() = false;
                            *this.library.playing_mut() = true;
                            this.rt.audio().play(&play_path, &play_name, 0);
                            this.toast(format!("正在播放本地文件 {play_name}"), cx);
                        }))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(62.))
                        .px(px(16.))
                        .border_b_1()
                        .border_color(crate::theme::tokens::white_04())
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
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(body)
    }
}
