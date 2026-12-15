//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, short};
use crate::data::{clock, duration_label};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{BoxShadow, Context, Div, div, px};
impl AppState {
    pub fn page_episode(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        if p.kind == crate::theme::Kind::Console {
            return self.page_episode_console(p, cx);
        }
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let fav = self.library.favorites().contains(&ep.id);
        let got = self.library.downloaded().contains(&ep.id);
        let in_queue = self.library.queue().iter().any(|e| e.id == ep.id);

        let back = div()
            .id("ep-back")
            .relative()
            .flex()
            .items_center()
            .gap(px(6.))
            .cursor_pointer()
            .text_size(px(11.))
            .text_color(self.rt.motion().hover_color("ep-back", p.muted, p.ink))
            .child(self.rt.motion().hover_probe("ep-back", "ep-back"))
            .on_click(cx.listener(|this, _, _, cx| {
                this.go(Page::Library, cx);
            }))
            .child(icons::icon(
                "chevron_left",
                14.,
                gpui::Rgba::from(self.rt.motion().hover_color("ep-back", p.muted, p.ink)),
            ))
            .child("播客库");

        let ep_for_queue = ep.clone();

        let chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .mt(px(14.))
            .child(
                ui::pill_button(self.rt.motion(), p, "▶  播放", true)
                    .id("ep-play")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = true;
                        this.set_playing(true);
                        cx.notify();
                    })),
            )
            .child(
                ui::ghost_chip(
                    self.rt.motion(),
                    p,
                    "list",
                    if in_queue {
                        "已在队列"
                    } else {
                        "加入队列"
                    },
                )
                .id("ep-queue")
                .on_click(cx.listener(move |this, _, _, cx| {
                    if !this.library.queue().iter().any(|e| e.id == ep_for_queue.id) {
                        this.library.queue_mut().push(ep_for_queue.clone());
                    }
                    this.toast("已加入队列", cx);
                })),
            )
            .child(
                ui::ghost_chip(
                    self.rt.motion(),
                    p,
                    "star",
                    if fav { "已收藏" } else { "收藏" },
                )
                .id("ep-fav")
                .on_click(cx.listener({
                    let id = ep.id.clone();
                    move |this, _, _, cx| {
                        this.toggle_fav(&id);
                        cx.notify();
                    }
                })),
            )
            .child(
                self.gate(
                    self.module_on("offline"),
                    ui::ghost_chip(
                        self.rt.motion(),
                        p,
                        "download",
                        if got { "已下载" } else { "下载" },
                    )
                    .id("ep-dl")
                    .on_click(cx.listener({
                        let id = ep.id.clone();
                        move |this, _, _, cx| {
                            this.library.downloaded_mut().insert(id.clone());
                            this.toast("已加入离线下载队列", cx);
                        }
                    })),
                ),
            )
            .child(
                self.gate(
                    self.module_on("exportShare"),
                    ui::ghost_chip(self.rt.motion(), p, "share", "分享")
                        .id("ep-share")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.share_cue_card(cx);
                            cx.notify();
                        })),
                ),
            )
            .child(
                ui::ghost_chip(self.rt.motion(), p, "list", "＋ 列表")
                    .id("ep-plist")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(crate::app::Sheet::AddPlaylist);
                        this.ui.pl_name_mut().clear();
                        cx.notify();
                    })),
            );

        let hero = div()
            .flex()
            .gap(px(26.))
            .mt(px(14.))
            .child(
                div()
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(12.), p.shadow().into()).blur_radius(px(32.)),
                    ])
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        196.,
                        &ep.slug,
                        4.,
                    )),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked(&ep.show.to_uppercase())),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .font_family(p.font())
                            .text_size(px(27.))
                            .child(ep.title.clone()),
                    )
                    .child(
                        div()
                            .mt(px(6.))
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(format!(
                                "{} · {} · 词级双语",
                                ep.date,
                                duration_label(ep.seconds)
                            )),
                    )
                    .child(chips),
            );

        let desc = div()
            .mt(px(18.))
            .font_family(p.font())
            .text_size(px(13.))
            .text_color(p.muted)
            .child(short(
                if ep.desc.is_empty() {
                    "这一集从一块被忽略的路缘讲起：为什么有些设计会「消失」，以及当它消失时我们失去了什么。"
                } else {
                    ep.desc.as_str()
                },
                240,
            ));

        let mut chapters = div().flex().flex_col();
        for (i, (at, name)) in self.chapters().into_iter().enumerate() {
            chapters = chapters.child(
                div()
                    .id(("echap", i))
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(42.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("echap-{i}"),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        this.set_playing(true);
                        *this.ui.player_open_mut() = true;
                        cx.notify();
                    }))
                    .child(
                        div()
                            .w(px(42.))
                            .text_size(px(10.))
                            .text_color(p.accent)
                            .child(clock(at)),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .child(name.to_string()),
                    )
                    .child(div().flex_1())
                    .child(icons::icon("play", 11., p.muted)),
            );
        }

        let cues: Vec<(String, String, String)> = self
            .cues_ref()
            .iter()
            .take(6)
            .map(|c| {
                (
                    clock(c.t as f32),
                    c.en.clone(),
                    c.zh.clone().unwrap_or_default(),
                )
            })
            .collect();
        let mut transcript = div().flex().flex_col();
        if cues.is_empty() {
            transcript = transcript.child(self.doc_placeholder(&ep, p));
        }
        for (i, (t, en, zh)) in cues.iter().enumerate() {
            transcript = transcript.child(
                div()
                    .flex()
                    .gap(px(12.))
                    .py(px(9.))
                    .px(px(8.))
                    .border_l_2()
                    .border_color(if i == 0 {
                        p.accent
                    } else {
                        crate::theme::tokens::clear()
                    })
                    .when(i == 0, |el| el.bg(p.wash()))
                    .child(
                        div()
                            .w(px(38.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(t.to_string()),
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
                                    .child(en.to_string()),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .text_size(px(11.))
                                    .text_color(if self.prefs.bilingual() {
                                        p.muted
                                    } else {
                                        p.line
                                    })
                                    .child(zh.to_string()),
                            ),
                    ),
            );
        }

        // `.ep-hero`：真站把封面+标题+描述装进一张描边卡片，console 还带左 3px 金线
        let hero_card = div()
            .flex()
            .flex_col()
            .mt(px(10.))
            .p(px(20.))
            .rounded(p.r(14.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            // console 的左侧 3px 金线：用内嵌实条，别去覆盖整圈描边色
            .when(p.kind == crate::theme::Kind::Console, |d| {
                d.relative().child(
                    div()
                        .absolute()
                        .left(px(0.))
                        .top(px(0.))
                        .bottom(px(0.))
                        .w(px(3.))
                        .bg(p.accent),
                )
            })
            .child(hero)
            .child(desc);

        div()
            .flex()
            .flex_col()
            .child(back)
            .child(hero_card)
            .child(
                div()
                    .mt(px(22.))
                    .child(ui::section_head(p, "章节", "点击跳转", false)),
            )
            .child(chapters)
            .child(
                div()
                    .mt(px(22.))
                    .flex()
                    .items_end()
                    .justify_between()
                    .child(ui::section_head(p, "文字稿", "", false).flex_1())
                    .child(
                        div()
                            .id("ep-reader")
                            .relative()
                            .flex()
                            .items_center()
                            .gap(px(3.))
                            .pb(px(6.))
                            .text_size(px(10.5))
                            .text_color(self.rt.motion().hover_color("ep-reader", p.accent2, p.ink))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("ep-reader", "ep-reader"))
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.page_mut() = Page::Reader;
                                cx.notify();
                            }))
                            .child("进入阅读")
                            .child(icons::icon("chevron_right", 11., p.accent2)),
                    ),
            )
            .child(transcript)
            .child(
                div()
                    .mt(px(12.))
                    .text_size(px(10.))
                    .text_color(p.muted)
                    .child("逐词高亮、长按查词与句级书签在阅读页；这里先保证结构与排版一致。"),
            )
    }
}
