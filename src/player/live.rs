//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, div, px};
impl AppState {
    /// 电台直播时的播放器：没有进度条，只有台标、台名和暂停/收起。
    pub(crate) fn live_overlay(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        const NAMES: [&str; 3] = ["BBC World Service", "NPR News Now", "Radio Swiss Classic"];
        const METAS: [&str; 3] = [
            "伦敦 · 全球新闻",
            "华盛顿 · 每小时新闻",
            "巴塞尔 · 古典音乐",
        ];
        let i = self.prefs.station().unwrap_or(0).min(2);

        let top = div()
            .flex()
            .w_full()
            .items_center()
            .justify_between()
            .h(px(64.))
            .px(px(28.))
            .border_b_1()
            .border_color(p.hair())
            .child(
                div()
                    .id("live-back")
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .text_size(px(11.5))
                    .text_color(self.rt.motion().hover_color("live-back", p.muted, p.ink))
                    .cursor_pointer()
                    .child(self.rt.motion().hover_probe("live-back", "live-back"))
                    .child(icons::icon(
                        "chevron_left",
                        13.,
                        gpui::Rgba::from(self.rt.motion().hover_color("live-back", p.muted, p.ink)),
                    ))
                    .child("电台")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = false;
                        *this.ui.page_mut() = Page::Radio;
                        cx.notify();
                    })),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(7.))
                    .child(icons::icon("waves", 12., p.status()))
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked("NOW PLAYING")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .child(div().size(px(6.)).rounded_full().bg(p.status()))
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.status())
                            .child(ui::tracked("LIVE")),
                    ),
            );

        // 电平条跟着播放状态动：每 250ms 重绘一次，相位来自已播秒数
        let phase = (self.library.elapsed() * 4.) as usize;
        let mut eq = div().flex().items_end().gap(px(3.)).h(px(34.));
        for b in 0..28 {
            let h = 6. + ((b * 37 + phase * 11) % 26) as f32;
            eq = eq.child(
                div()
                    .w(px(3.))
                    .h(px(h))
                    .rounded_full()
                    .bg(if b % 4 == 0 { p.accent } else { p.line })
                    .opacity(if self.library.playing() { 1. } else { 0.4 }),
            );
        }

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col()
            .bg(p.bg)
            .child(top)
            .child(
                div()
                    .flex_1()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(22.))
                    .child(ui::cover(
                        self.rt.art(),
                        &NAMES[i][..1],
                        200.,
                        NAMES[i],
                        78.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .items_center()
                            .gap(px(9.))
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.status())
                                    .child(ui::tracked("ON AIR · 直播")),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(34.))
                                    .child(NAMES[i]),
                            )
                            .child(div().text_size(px(12.)).text_color(p.muted).child(METAS[i])),
                    )
                    .child(eq)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(14.))
                            .child(
                                div()
                                    .id("live-play")
                                    .relative()
                                    .size(px(62.))
                                    .rounded_full()
                                    .bg(p.ink)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        "live-play",
                                        gpui::Hsla::from(p.accent),
                                        px(999.),
                                    ))
                                    .child(icons::icon(
                                        if self.library.playing() {
                                            "pause"
                                        } else {
                                            "play"
                                        },
                                        24.,
                                        p.bg,
                                    ))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.toggle_play();
                                        cx.notify();
                                    })),
                            )
                            .child(
                                ui::pill_button(self.rt.motion(), p, "收起播放器", false)
                                    .id("live-close")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.player_open_mut() = false;
                                        cx.notify();
                                    })),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child("直播流没有进度；音量、睡眠定时与播客共用一套。"),
                    ),
            )
    }
}
