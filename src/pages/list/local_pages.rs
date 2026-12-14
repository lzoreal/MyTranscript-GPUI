//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::{AppState, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn page_local_files(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.local_console(p, cx);
        }
        let files = [
            ("design-lecture.m4a", "1 小时 12 分", "128 MB", true),
            ("interview-raw.mp3", "42 分钟", "38 MB", true),
            ("field-recording.wav", "18 分钟", "96 MB", false),
        ];
        let head = ui::page_head(
            p,
            "LOCAL FILES",
            "本地文件",
            "导入的音频留在本机，转写走本机模型，不上传。",
            ui::ghost_chip(p, "plus", "导入音频"),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, (name, dur, size, done)) in files.into_iter().enumerate() {
            list = list.child(
                div()
                    .id(format!("file-{}", i))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(62.))
                    .border_b_1()
                    .border_color(p.line2)
                    .relative()
                    .cursor_pointer()
                    .child(crate::motion::hover_wash(
                        format!("locpage-row-{}", i),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this.library.episodes.get(i).cloned() {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(
                        div()
                            .size(px(34.))
                            .rounded(p.r(5.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("waves", 15., p.muted)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.))
                                    .child(name.to_string()),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", dur, size)),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(10.))
                            .text_color(if done { p.accent } else { p.muted })
                            .child(if done { "已转写" } else { "待转写" }),
                    )
                    .child(icons::icon("play", 12., p.muted)),
            );
        }
        div()
            .flex()
            .flex_col()
            .child(head)
            .child(list)
            .child(empty_note(
                p,
                "导入走系统文件选择器；音频留在本机，不上传。",
            ))
    }

    // —— 下载管理 ——

    pub(in crate::pages) fn page_downloads(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.downloads_console(p, cx);
        }
        let eps = self
            .library
            .episodes
            .iter()
            .take(4)
            .cloned()
            .collect::<Vec<_>>();
        let done = self.library.downloaded.len();
        let head = ui::page_head(
            p,
            "DOWNLOADS",
            "下载管理",
            &format!("{} 集已离线；整集下载带文字稿与封面", done),
            ui::pill_button(p, "全部开始", true)
                .id("dl-all")
                .on_click(cx.listener({
                    let eps = eps.clone();
                    move |this, _, _, cx| {
                        for ep in &eps {
                            this.library.downloaded.insert(ep.id.clone());
                        }
                        this.toast("已全部加入下载", cx);
                    }
                })),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, ep) in eps.iter().enumerate() {
            let id = ep.id.clone();
            let got = self.library.downloaded.contains(&id);
            let frac = if got { 1.0 } else { 0.32 + i as f32 * 0.11 };
            list = list.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(66.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(ui::initial_of(&ep.show), 38., &ep.slug, 4.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(12.5))
                                    .child(short(&ep.title, 44)),
                            )
                            .child(
                                div()
                                    .mt(px(6.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(div().w(px(200.)).child(ui::meter(p, frac, 2.)))
                                    .child(div().text_size(px(9.)).text_color(p.muted).child(
                                        if got {
                                            "已下载".to_string()
                                        } else {
                                            format!("{}%", (frac * 100.) as u32)
                                        },
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }
        div()
            .flex()
            .flex_col()
            .px(px(if p.kind == Kind::Console { 26. } else { 0. }))
            .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
            .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
            .child(head)
            .child(list)
    }
}
