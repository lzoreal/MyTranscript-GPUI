//! 原生音乐播放器：封面、曲目信息、同步歌词与运输控制，复用全局播放队列。

use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::*;

impl AppState {
    pub(crate) fn player_overlay_music(
        &mut self,
        p: &Palette,
        ep: &mt_core::Episode,
        cx: &mut Context<Self>,
    ) -> Div {
        let duration = ep.seconds.max(1) as f32;
        let elapsed = self.library.elapsed();
        let ratio = (elapsed / duration).clamp(0., 1.);
        let music = self.ui.audio().music.clone();
        let motion = self.rt.motion().clone();
        let playing = self.library.playing();
        let buffering = self
            .rt
            .audio()
            .shared
            .loading
            .load(std::sync::atomic::Ordering::Relaxed);

        let initial = ep
            .title
            .chars()
            .next()
            .map(|c| c.to_string())
            .unwrap_or_default();
        let muted_meta = ep.show.clone();
        let sub = ep.desc.clone();

        let mut root = div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .bg(p.bg)
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(18.))
            .px(px(28.))
            .py(px(24.));

        // 顶栏：收起
        root = root.child(
            div().absolute().top(px(18.)).right(px(22.)).child(
                ui::pill_button(&motion, p, "收起", false)
                    .id("pv-music-close")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = false;
                        cx.notify();
                    })),
            ),
        );

        // 封面
        root = root.child(
            div()
                .w(px(168.))
                .h(px(168.))
                .flex_none()
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(20.))
                .bg(p.wash())
                .text_size(px(56.))
                .font_weight(FontWeight::BOLD)
                .text_color(p.muted)
                .child(initial),
        );

        // 曲目信息
        root = root.child(
            div()
                .flex()
                .flex_col()
                .items_center()
                .gap(px(4.))
                .child(
                    div()
                        .text_size(px(22.))
                        .line_height(px(28.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child(ep.title.clone()),
                )
                .child(
                    div()
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(muted_meta.clone()),
                )
                .when(!sub.is_empty(), |d| {
                    d.child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(sub.clone()),
                    )
                }),
        );

        // 同步歌词
        let mut lyric_box = div()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(6.))
            .h(px(196.))
            .w_full()
            .overflow_hidden();
        if music.lyrics.is_empty() {
            let msg = if music.lyrics_loading {
                "歌词加载中…"
            } else if let Some(err) = music.lyrics_error.as_ref() {
                err.as_str()
            } else {
                "暂无歌词"
            };
            lyric_box = lyric_box.child(
                div()
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(msg.to_string()),
            );
        } else {
            let active = mt_core::lyrics::active_line(&music.lyrics, (elapsed * 1000.) as u64);
            let total = music.lyrics.len();
            let (start, end) = match active {
                Some(idx) => {
                    let s = idx.saturating_sub(3);
                    let e = (idx + 4).min(total);
                    (s, e)
                }
                None => (0, total.min(7)),
            };
            for (i, line) in music.lyrics[start..end].iter().enumerate() {
                let idx = start + i;
                let is_active = active == Some(idx);
                lyric_box = lyric_box.child(
                    div()
                        .text_size(if is_active { px(16.) } else { px(13.) })
                        .line_height(if is_active { px(23.) } else { px(19.) })
                        .font_weight(if is_active {
                            FontWeight::BOLD
                        } else {
                            FontWeight::NORMAL
                        })
                        .text_color(if is_active { p.ink } else { p.dim })
                        .text_center()
                        .overflow_hidden()
                        .child(line.text.clone()),
                );
            }
        }
        root = root.child(lyric_box);

        // 进度条（分段刻度，可点击定位）
        let mut segments = div()
            .flex()
            .items_center()
            .gap(px(2.))
            .w(px(420.))
            .max_w_full()
            .h(px(14.));
        for k in 0..20usize {
            let target = (k as f32 + 0.5) / 20.;
            let mut a = (ratio * 20. - k as f32).clamp(0., 1.);
            if k == 0 && ratio > 0.0005 {
                a = a.max(0.55);
            }
            let fill = crate::motion::tween(p.line2.into(), p.ink.into(), a);
            segments = segments.child(
                div()
                    .id(("music-seg", k))
                    .flex_1()
                    .h(px(3.))
                    .rounded(px(2.))
                    .bg(fill)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let d = this
                            .current_episode()
                            .map(|e| e.seconds.max(1) as f32)
                            .unwrap_or(1.);
                        this.set_elapsed(target * d);
                        cx.notify();
                    })),
            );
        }
        root = root.child(
            div()
                .flex()
                .flex_col()
                .items_center()
                .gap(px(6.))
                .child(segments)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .w(px(420.))
                        .max_w_full()
                        .text_size(px(10.5))
                        .font_family("Consolas")
                        .text_color(p.dim)
                        .child(crate::data::clock(elapsed))
                        .child(crate::data::clock(duration)),
                ),
        );

        // 运输键
        let (btn_bg, btn_fg) = if p.kind == crate::theme::Kind::Console {
            (p.accent, p.bg)
        } else {
            (p.ink, p.bg)
        };
        root =
            root.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(16.))
                    .child(
                        ui::skip_btn(&motion, p, "pv-music-back15", "−15″").on_click(cx.listener(
                            |this, _, _, cx| {
                                this.skip_by(-15.);
                                cx.notify();
                            },
                        )),
                    )
                    .child(
                        div()
                            .id("pv-music-play")
                            .relative()
                            .size(px(44.))
                            .rounded(px(999.))
                            .bg(btn_bg)
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(motion.hover_wash(
                                "pv-music-play",
                                gpui::Hsla::from(p.accent2),
                                px(999.),
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            }))
                            .child(icons::icon(
                                if playing { "pause" } else { "play" },
                                18.,
                                btn_fg,
                            )),
                    )
                    .child(ui::skip_btn(&motion, p, "pv-music-fwd30", "+30″").on_click(
                        cx.listener(|this, _, _, cx| {
                            this.skip_by(30.);
                            cx.notify();
                        }),
                    )),
            );

        if buffering {
            root = root.child(
                div()
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("缓冲中…"),
            );
        }

        root
    }
}
