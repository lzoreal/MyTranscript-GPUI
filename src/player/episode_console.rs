//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, short};
use crate::data::{clock, duration_label};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, div, px};
impl AppState {
    /// 单集页（console）按真壳 `#/podcast/<slug>` 的 `.detail-hero` 骨架重画：
    /// 页头 78（eyebrow 11/800 accent、h1 26 衬线、副标 12.5）+ 右侧一颗 36 的 ghost，
    /// hero 卡 1068 宽 / pad 22 / 封面 150 / 元信息 11 mono / 标题 24 衬线 / 摘要 598 宽 /
    /// 操作条 36 —— 都在 1120 宽实测过。
    pub fn page_episode_console(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            // 真壳空态：一整块 1068 卡片 + 圆点 + 「找不到这一集。」+ 「返回节目」
            return div().px(px(26.)).pt(px(26.)).pb(px(46.)).child(
                div()
                    .w_full()
                    .py(px(120.))
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(14.))
                    .rounded(px(12.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .child(
                        div()
                            .size(px(30.))
                            .rounded(px(999.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(div().size(px(6.)).rounded(px(999.)).bg(p.accent2)),
                    )
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(p.ink)
                            .child("找不到这一集。"),
                    )
                    .child(
                        ui::ghost_chip(self.rt.motion(), p, "arrow_left", "返回节目")
                            .id("epc-missing-back")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.go(Page::Library, cx);
                            })),
                    ),
            );
        };
        let fav = self.library.favorites().contains(&ep.id);
        // 以磁盘上的 media 文件为准（重启后标记集合可能还没读回来）；用扫描缓存，别每帧打 IO
        let safe = crate::app::soundbite::safe_id(&ep.id);
        let got = self.library.downloaded().contains(&ep.id)
            || self.library.dl_files().iter().any(|f| f.id == safe);
        let in_queue = self.library.queue().iter().any(|e| e.id == ep.id);
        let chapter_list = self.chapters();
        let chapter_n = chapter_list.len().max(1);

        let head = ui::page_head(
            p,
            "EPISODE",
            &ep.show,
            &format!("{} · {} · 词级双语", ep.date, duration_label(ep.seconds)),
            ui::pill_button(self.rt.motion(), p, "‹ 播客库", false)
                .id("ep-back-c")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.go(Page::Library, cx);
                })),
        );

        let meta = div()
            .flex()
            .items_center()
            .gap(px(12.))
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child(ui::tracked(&format!(
                        "{} · #{} · {} 章",
                        short(&ep.slug.to_uppercase(), 26),
                        chapter_n,
                        chapter_n
                    ))),
            )
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(if got { p.accent } else { p.dim })
                    .child(if got { "已下载" } else { "未下载" }),
            );

        let actions = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                ui::pill_button(self.rt.motion(), p, "▶  播放", true)
                    .id("epc-play")
                    .on_click(cx.listener({
                        // 桌面壳点播放进「阅读页」（逐句稿 + 底部 dock），不是覆盖层
                        let e = ep.clone();
                        move |this, _, _, cx| {
                            this.play_episode(e.clone(), cx);
                        }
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
                .id("epc-queue")
                .on_click(cx.listener({
                    let e = ep.clone();
                    move |this, _, _, cx| {
                        if !this.library.queue().iter().any(|x| x.id == e.id) {
                            this.library.queue_mut().push(e.clone());
                        }
                        cx.notify();
                    }
                })),
            )
            .child(
                ui::ghost_chip(
                    self.rt.motion(),
                    p,
                    "star",
                    if fav { "已收藏" } else { "收藏" },
                )
                .id("epc-fav")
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
                    .id("epc-dl")
                    .on_click(cx.listener({
                        let id = ep.id.clone();
                        move |this, _, _, cx| {
                            this.ep_download(&id, cx);
                        }
                    })),
                ),
            );

        let bite_n = self.bite_count(&ep.id);
        let bite_btn = {
            let key = "epc-bite".to_string();
            div()
                .id(key.clone())
                .flex()
                .child(self
                    .rt
                    .motion()
                    .hover_fade(key, p.line, p.line2, p.ink, p.ink)(
                    div()
                        .h(px(30.))
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.ink)
                        .cursor_pointer()
                        .child(if bite_n > 0 {
                            format!("✂ 片段（{bite_n}）")
                        } else {
                            "✂ 片段".to_string()
                        }),
                ))
                .on_click(cx.listener(|this, _, _, cx| {
                    this.bite_cut(cx);
                }))
        };

        let actions = actions.child(bite_btn);

        let hero = div()
            .w_full()
            .p(px(22.))
            .flex()
            .gap(px(20.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .child(div().flex_none().child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                150.,
                &ep.slug,
                0.,
            )))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w(px(0.))
                    .gap(px(10.))
                    .child(meta)
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(24.))
                            .line_height(px(29.))
                            .text_color(p.ink)
                            .child(ep.title.clone()),
                    )
                    .child(
                        div()
                            .max_w(px(598.))
                            .text_size(px(12.5))
                            .line_height(px(19.))
                            .text_color(p.muted)
                            .child(short(
                                if ep.desc.is_empty() {
                                    "这一集还没有简介；文字稿与章节仍可正常使用。"
                                } else {
                                    ep.desc.as_str()
                                },
                                220,
                            )),
                    )
                    .child(actions),
            );

        let mut chapters = div().flex().flex_col().mt(px(18.));
        for (i, (at, name)) in chapter_list.into_iter().enumerate() {
            chapters = chapters.child(
                div()
                    .id(("epc-chap", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(42.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .relative()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        // 从章节进播放：同样是阅读页（真壳 body.player-open 的逐句稿）
                        *this.ui.player_open_mut() = false;
                        this.set_elapsed(at);
                        this.set_playing(true);
                        *this.ui.page_mut() = Page::Reader;
                        cx.notify();
                    }))
                    .child(self.rt.motion().hover_wash(
                        format!("epc-chap-{i}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(0.),
                    ))
                    .child(
                        div()
                            .w(px(52.))
                            .font_family("Consolas")
                            .text_size(px(10.5))
                            .text_color(p.accent)
                            .child(clock(at)),
                    )
                    .child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.ink)
                            .child(name.to_string()),
                    )
                    .child(div().flex_1())
                    .child(icons::icon("play", 11., p.muted)),
            );
        }

        let cues: Vec<(String, String)> = self
            .cues_ref()
            .iter()
            .take(6)
            .map(|c| (clock(c.t as f32), c.en.clone()))
            .collect();
        let mut transcript = div().flex().flex_col();
        if cues.is_empty() {
            transcript = transcript.child(self.doc_placeholder(&ep, p));
        }
        for (i, (t, en)) in cues.iter().enumerate() {
            transcript = transcript.child(
                div()
                    .flex()
                    .gap(px(14.))
                    .py(px(9.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .w(px(52.))
                            .font_family("Consolas")
                            .text_size(px(10.5))
                            .text_color(if i == 0 { p.accent } else { p.dim })
                            .child(t.to_string()),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .text_size(px(13.))
                            .line_height(px(20.))
                            .text_color(if i == 0 { p.ink } else { p.muted })
                            .child(en.to_string()),
                    ),
            );
        }

        let p20 = self.p20_panel(p, cx);
        let ad_panel = self.ad_panel(p, cx);
        let ask = self.ask_panel(p, cx);

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(hero)
            .children(p20)
            .children(ad_panel)
            .child(ask)
            .child(ui::section_head(p, "章节", "点击跳转", false).mt(px(22.)))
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
                            .id("epc-reader")
                            .flex()
                            .items_center()
                            .gap(px(3.))
                            .pb(px(6.))
                            .text_size(px(10.5))
                            .text_color(p.accent2)
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.page_mut() = Page::Reader;
                                cx.notify();
                            }))
                            .child("进入阅读")
                            .child(icons::icon("chevron_right", 11., p.accent2)),
                    ),
            )
            .child(transcript)
    }
}
