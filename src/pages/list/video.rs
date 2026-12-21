//! 本地文件、下载、视频集这几类「列表型」页面。

use super::super::*;
use crate::app::{AppState, Page};
use crate::data::clock;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn page_video(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let sub = match self.video_current() {
            Some((_, name)) => name,
            None => "没有可播放的视频".to_string(),
        };

        let back = ui::pill_button(self.rt.motion(), p, "← 返回", false)
            .id("video-back")
            .on_click(cx.listener(|this, _, _, cx| {
                *this.rt.vid_mut() = None;
                *this.rt.vid_playing_mut() = false;
                *this.rt.vid_loading_mut() = false;
                this.rt.audio().pause();
                this.go(Page::LocalFiles, cx);
            }));

        let head = ui::page_head(p, "VIDEO EPISODE", "视频播放", &sub, back);

        // 海报墙真壳空态仍是 `.card.card-pad` 里 150 高的深色块，但不要把假 `<video>`
        // 播放/音量/全屏控件画成可点——那只像坏掉的播放器。改成明确的空态说明 + 导入 CTA。
        // 非海报墙主题无视频时：给一个与主题一致的玻璃空态卡（原来直接落黑色 `<video>` 框，
        // 浅色主题下白字白底不可见，页尾还铺出整宽蓝色 CTA 压到播放药丸）。
        if !p.pack.poster() && self.video_current().is_none() {
            let body = card_shell(p, "", "")
                .w_full()
                .min_h(px(220.))
                .items_center()
                .justify_center()
                .gap(px(10.))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_center()
                        .size(px(44.))
                        .rounded_full()
                        .bg(p.panel)
                        .border_1()
                        .border_color(p.line)
                        .child(icons::icon("play", 16., p.muted)),
                )
                .child(
                    div()
                        .text_size(px(14.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child("还没有可播放的视频"),
                )
                .child(
                    div()
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child("从本机选择视频导入，或先在「本地文件」里放入视频文件。"),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 导入视频", true)
                        .id("video-import")
                        .on_click(cx.listener(|this, _, _, cx| this.video_import(cx))),
                );
            return div().flex().flex_col().pb(px(46.)).child(head).child(body);
        }

        if p.pack.poster() && self.video_current().is_none() {
            let body = div()
                .id("video-import-frame")
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(10.))
                .w_full()
                .h(px(220.))
                .rounded(px(14.))
                .border_1()
                .border_color(crate::theme::tokens::fixed_rgba_ffffff1a())
                .bg(gpui::linear_gradient(
                    180.,
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_262320(), 0.),
                    gpui::linear_color_stop(crate::theme::tokens::fixed_rgb_151311(), 1.),
                ))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_center()
                        .size(px(44.))
                        .rounded_full()
                        .bg(crate::theme::tokens::fixed_rgba_ffffff12())
                        .child(icons::icon("play", 16., crate::theme::tokens::white_87())),
                )
                .child(
                    div()
                        .text_size(px(14.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(crate::theme::tokens::white_87())
                        .child("还没有可播放的视频"),
                )
                .child(
                    div()
                        .text_size(px(12.))
                        .text_color(crate::theme::tokens::fixed_rgba_ffffff8c())
                        .child("从本机选择视频导入，或先在「本地文件」里放入视频文件。"),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 导入视频", true)
                        .id("video-import")
                        .on_click(cx.listener(|this, _, _, cx| this.video_import(cx))),
                );
            return div()
                .flex()
                .flex_col()
                .pb(px(if p.pack.poster() {
                    crate::layout::FOLIA_DOCK_SAFE
                } else {
                    46.
                }))
                .child(head)
                .child(body);
        }

        let total = self.video_total().max(0.);
        let now = self.video_clock().max(0.);
        let ratio = if total > 0. {
            (now / total).clamp(0., 1.) as f32
        } else {
            0.
        };

        // 视频帧：宽度铺满卡片，高度按 16:9 且不超过 70vh（真壳 `max-height:70vh`）
        let _vw_page = self.ui.page_w().max(320.);
        let cue = self.video_cue(now);

        // 真壳 `<video>` 是 `width:100%;max-height:70vh`。版心宽度已知，这里按 16:9 定高，
        // 字幕用负上边距压在画面里（同一个 flex 流里后画的元素盖在前面，和真壳的 absolute 层一个效果），
        // 控制条跟在画面下方一条深色带（Chromium 的原生条是浮在画面上的，这里改成同宽的等结构条）。
        // 真壳 `<video>` 是 `width:100%;max-height:70vh`，16:9。画面用 `gpui::img` 画；
        // 注意 gpui 的 `img` 会走到窗口级后置绘制层、压过同父的兄弟节点（实测控制条/字幕被整块盖掉），
        // 所以控制条与字幕不叠在画面上，而是接在画面下方（同宽、同底色的深色带），
        // 视觉上仍是「画面 + 底部控制条 + 字幕」这一套，结构也仍然是真的可点/可拖。
        // 真壳 `<video style="width:100%;max-height:70vh">`：按 16:9 取高，但不超过视口七成。
        let vh = if self.ui.win_box().3 > 1. {
            self.ui.win_box().3
        } else {
            crate::layout::REF_H
        };
        let frame_h = (self.ui.page_w() * 9. / 16.).min(vh * 0.7).max(160.);
        let mut picture = div()
            .id("video-frame")
            .relative()
            .w_full()
            .h(px(frame_h))
            .bg(crate::theme::tokens::black_0())
            .overflow_hidden()
            .cursor_pointer()
            .on_click(cx.listener(|this, _, _, cx| this.video_toggle(cx)));
        if let Some(img) = self.rt.vid_img().clone() {
            picture = picture.child(
                gpui::img(img)
                    .w(px(frame_h * 16. / 9.))
                    .h(px(frame_h))
                    .mx_auto(),
            );
        } else if self.rt.vid_err().is_none() {
            picture = picture.child(
                div()
                    .size_full()
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(crate::theme::tokens::white_53())
                            .child(if self.rt.vid_loading() {
                                "正在准备视频…"
                            } else if self.video_current().is_some() {
                                "点播放键开始；画面走 ffmpeg 抽帧，声音走本机音轨"
                            } else {
                                "还没有导入视频"
                            }),
                    ),
            );
        }

        // 压在画面里的层：`.video-cues`（absolute left/right 0、bottom 48、居中）+ 底部控制条。
        // gpui 的 `img` 走窗口级后置层会盖掉同父兄弟，所以这一层放进 `deferred`（延后到祖先之后绘制），
        // 才能真的叠在帧上面——这是真壳 `<video>` + absolute 字幕/原生控制条的等价结构。
        let cue_abs = div()
            .absolute()
            .left(px(18.))
            .right(px(18.))
            .bottom(px(48.))
            .text_size(px(12.5))
            .line_height(px(19.))
            .text_align(gpui::TextAlign::Center)
            .text_color(crate::theme::tokens::white_87())
            .child(cue.clone().unwrap_or_default());
        let pbar = div()
            .absolute()
            .left_0()
            .right_0()
            .bottom_0()
            .h(px(2.))
            .bg(crate::theme::tokens::white_20())
            .child(div().h_full().w(gpui::relative(ratio)).bg(p.accent));
        let ctrl = div()
            .absolute()
            .left_0()
            .right_0()
            .bottom(px(2.))
            .h(px(40.))
            .flex()
            .items_center()
            .gap(px(10.))
            .px(px(12.))
            .bg(crate::theme::tokens::black_72())
            .child(
                div()
                    .id("video-ctl-play")
                    .size(px(22.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(icons::icon(
                        if self.rt.vid_playing() {
                            "pause"
                        } else {
                            "play"
                        },
                        11.,
                        crate::theme::tokens::white_87(),
                    ))
                    .on_click(cx.listener(|this, _, _, cx| this.video_toggle(cx))),
            )
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(crate::theme::tokens::white_80())
                    .child(format!("{} / {}", clock(now as f32), clock(total as f32))),
            )
            .child(
                div()
                    .id("video-progress")
                    .flex_1()
                    .h(px(14.))
                    .flex()
                    .items_center()
                    .cursor_pointer()
                    .track_scroll(self.ui.video_track())
                    .on_mouse_down(
                        gpui::MouseButton::Left,
                        cx.listener(|this, ev: &gpui::MouseDownEvent, _, cx| {
                            this.video_scrub_x(f32::from(ev.position.x), false, cx);
                        }),
                    )
                    .on_mouse_move(cx.listener(|this, ev: &gpui::MouseMoveEvent, _, cx| {
                        if ev.pressed_button == Some(gpui::MouseButton::Left) {
                            this.video_scrub_x(f32::from(ev.position.x), true, cx);
                        }
                    }))
                    .child(
                        div()
                            .w_full()
                            .h(px(2.))
                            .rounded_full()
                            .bg(crate::theme::tokens::white_18())
                            .child(
                                div()
                                    .h_full()
                                    .w(gpui::relative(ratio))
                                    .rounded_full()
                                    .bg(p.accent),
                            ),
                    )
                    .child(
                        div()
                            .ml(px(10.))
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .child(icons::icon("list", 11., crate::theme::tokens::white_87()))
                            .child(icons::icon(
                                "speaker",
                                11.,
                                crate::theme::tokens::white_87(),
                            )),
                    ),
            );

        let overlay = div()
            .absolute()
            .left_0()
            .top_0()
            .size_full()
            .child(cue_abs)
            .child(ctrl)
            .child(pbar);
        if self.video_current().is_some() {
            picture = picture.child(
                gpui::deferred(overlay)
                    .with_priority(120)
                    .into_any_element(),
            );
        }

        // 错误 / 转写状态 / 说明（真壳：`.video-asr` 一行 + 小字一段）
        let mut body = div().flex().flex_col().w_full().child(
            div()
                .w_full()
                .overflow_hidden()
                .bg(crate::theme::tokens::black_0())
                .border_1()
                .border_color(p.line)
                .child(picture),
        );
        if let Some(err) = self.rt.vid_err().clone() {
            body = body.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.5))
                    .text_color(p.status())
                    .child(err),
            );
        }
        if let Some((text, warn)) = self.rt.vid_asr().clone() {
            body = body.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.5))
                    .text_color(if warn { p.status() } else { p.muted })
                    .child(text),
            );
        }
        if self.video_current().is_some() {
            body = body.child(
                div()
                    .mt(px(10.))
                    .text_size(px(11.5))
                    .line_height(px(18.))
                    .text_color(p.muted)
                    .child(
                        "画面走本进程的 ffmpeg 抽帧 + 本机音轨，边看边用本机模型转写：字幕晚一两句出现，拖动后从新位置重来。关掉再打开也能从上次的位置继续。",
                    ),
            );
        }
        // 真壳页头只有「← 返回」；导入入口放在页尾（无视频时露出，避免和参考页头错位）。
        if self.video_current().is_none() {
            body = body.child(
                div().mt(px(16.)).child(
                    ui::pill_button(self.rt.motion(), p, "＋ 导入视频", true)
                        .id("video-import")
                        .on_click(cx.listener(|this, _, _, cx| this.video_import(cx))),
                ),
            );
        }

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
}
