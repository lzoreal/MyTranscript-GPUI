//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

use super::modes_parts::{big_card, indep_card, preview, sechead};

impl AppState {
    pub(in crate::pages) fn modes_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let poster = p.pack.poster();
        // 官方 #page-listening 的骨架：
        //   界面（2 张卡：默认界面 / 简洁驾驶）
        //   播完行为（3 张卡：播完即停 / 连续播放 / 节目电台）
        //   睡眠定时（6 枚 chip + 当前状态）
        //   队列（行内 ▶ / ✕）+ 底部「去播客库」
        let head = ui::page_head(
            p,
            "LISTEN YOUR WAY",
            "收听模式",
            "切换只影响播放体验，不改变订阅或收听记录。",
            div(),
        );

        // 真壳 #page-listening：一张大卡包住「界面 / 播完之后」，下面依次是
        // 「睡眠定时」「播放列表」「离线单集」三张独立卡；卡宽 1068、内距 19。

        // 预览块（真壳 listen-ico：476×483，圆角 17）：默认界面画「封面 + 芯片 + 进度」的小播放器，简洁驾驶画一颗大播放键

        let appearance = [
            (
                "默认界面",
                false,
                "正文与底栏都在，适合边听边读。",
                "日常使用",
            ),
            (
                "简洁驾驶",
                true,
                "隐藏正文，放大核心播放按钮。",
                "驾驶或走路时用",
            ),
        ];
        let mut cards = div().flex().gap(px(12.));
        for (i, (label, car, desc, scene)) in appearance.into_iter().enumerate() {
            let on = (self.prefs.mode() == 1) == car;
            cards = cards.child(
                div()
                    .id(("l-app", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .flex_1()
                    .min_w(px(0.))
                    .rounded(p.r(13.))
                    .border_1()
                    .border_color(if on { p.accent_ink } else { p.line })
                    .bg(if on {
                        if p.pack.poster() {
                            p.accent.opacity(0.09)
                        } else {
                            crate::theme::tokens::console_accent_09()
                        }
                    } else if poster {
                        gpui::rgba(0xffffff0b)
                    } else {
                        p.panel
                    })
                    .cursor_pointer()
                    .child(preview(
                        p,
                        if car { "drive" } else { "doc" },
                        if poster { 451.4 } else { 475. },
                    ))
                    .child(
                        div()
                            .mt(px(0.))
                            .text_size(px(13.5))
                            .line_height(px(if poster { 20.925 } else { 19. }))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(label),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .line_height(px(17.6))
                            .text_color(p.muted)
                            .child(desc),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .line_height(px(15.4))
                            .text_color(p.accent_ink)
                            .child(scene),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.mode_mut() = if car { 1 } else { 0 };
                        this.save();
                        this.toast(
                            if car {
                                "界面：简洁驾驶（封面缩小、芯片收起）"
                            } else {
                                "界面：默认"
                            },
                            cx,
                        );
                    })),
            );
        }

        let behaviors = [
            (
                "播完即停",
                "这一集播完就停下，不自动往下走。",
                "适合精听一集",
                "stop",
            ),
            (
                "连续播放",
                "播完接着放队列里的下一集。",
                "适合长时间收听",
                "loop",
            ),
            (
                "节目电台",
                "围绕当前节目连续往下播。",
                "适合连听一档节目",
                "radio",
            ),
        ];
        let mut bc = div().flex().flex_wrap().gap(px(12.));
        for (i, (label, desc, scene, icon)) in behaviors.into_iter().enumerate() {
            let on = self.prefs.cont_mode() == crate::store::ContMode::from_index(i);
            bc = bc.child(
                div()
                    .id(("l-cont", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .when(poster, |d| d.flex_1().min_w(px(0.)))
                    .when(!poster, |d| d.w(px(509.)))
                    .rounded(p.r(13.))
                    .border_1()
                    .border_color(if on { p.accent_ink } else { p.line })
                    .bg(if on {
                        if p.pack.poster() {
                            p.accent.opacity(0.09)
                        } else {
                            crate::theme::tokens::console_accent_09()
                        }
                    } else if poster {
                        gpui::rgba(0xffffff0b)
                    } else {
                        p.panel
                    })
                    .cursor_pointer()
                    .child(preview(p, icon, if poster { 288.1 } else { 475. }))
                    .child(
                        div()
                            .mt(px(0.))
                            .text_size(px(13.5))
                            .line_height(px(if poster { 20.925 } else { 19. }))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(label),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .line_height(px(17.6))
                            .text_color(p.muted)
                            .child(desc),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .line_height(px(15.4))
                            .text_color(p.accent_ink)
                            .child(scene),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.cont_mode_mut() = crate::store::ContMode::from_index(i);
                        *this.prefs.auto_next_mut() = i != 0;
                        this.save();
                        this.toast(format!("播完行为：{label}"), cx);
                    })),
            );
        }

        // 睡眠定时：15/30/45/60 分钟、本集结束、关闭（真壳 chip 36 高，左对齐一行）
        let mut sleep = div().flex().items_center().gap(px(8.)).flex_wrap();
        for (mins, label) in [
            (15u32, "15 分钟"),
            (30, "30 分钟"),
            (45, "45 分钟"),
            (60, "60 分钟"),
        ] {
            let on = self.prefs.sleep_min() == mins && !self.prefs.sleep_episode();
            sleep = sleep.child(
                ui::chip(self.rt.motion(), p, label, on)
                    .id(("l-sleep", mins as usize))
                    .h(px(36.))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.sleep_episode_mut() = false;
                        this.set_sleep(mins, cx);
                    })),
            );
        }
        sleep = sleep
            .child(
                ui::chip(self.rt.motion(), p, "本集结束", self.prefs.sleep_episode())
                    .id("l-sleep-ep")
                    .h(px(36.))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.prefs.sleep_episode_mut() = true;
                        *this.prefs.sleep_min_mut() = 0;
                        *this.rt.sleep_until_mut() = None;
                        this.save();
                        this.toast("本集播完就停", cx);
                    })),
            )
            .child(
                ui::chip(
                    self.rt.motion(),
                    p,
                    "关闭",
                    self.prefs.sleep_min() == 0 && !self.prefs.sleep_episode(),
                )
                .id("l-sleep-off")
                .h(px(36.))
                .on_click(cx.listener(|this, _, _, cx| this.set_sleep(0, cx))),
            );
        let sleep_state = if self.prefs.sleep_episode() {
            "本集播完就暂停".to_string()
        } else if self.prefs.sleep_min() > 0 {
            format!("{} 分钟后暂停", self.prefs.sleep_min())
        } else {
            "未设置睡眠定时".to_string()
        };

        // 播放列表（真壳 renderPlaylists()：qrow 54 高，名字 + N 集 · 首集 + 预览，右侧 ▶ 播放 / ✕）
        let lists = self.library.playlists().clone();
        let mut pl_rows = div().flex().flex_col();
        if lists.is_empty() {
            pl_rows = pl_rows.child(
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(14.))
                    .h(px(210.))
                    .w_full()
                    .child(
                        div()
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("还没有播放列表。在单集页点「＋ 列表」建一个。"),
                    )
                    .child(
                        ui::pill_button(self.rt.motion(), p, "去播客库", false)
                            .id("l-go-lib")
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx))),
                    ),
            );
        }
        for (i, l) in lists.iter().enumerate() {
            let first = l
                .items
                .first()
                .map(|it| it.title.clone())
                .unwrap_or_else(|| "还是空的：单集页点「＋ 列表」加入。".into());
            let preview: Vec<String> = l.items.iter().take(3).map(|it| it.title.clone()).collect();
            let more = l.items.len().saturating_sub(3);
            pl_rows = pl_rows.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .px(px(8.))
                    .h(px(54.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(
                                        div()
                                            .text_size(px(12.5))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.ink)
                                            .child(l.name.clone()),
                                    )
                                    .child(
                                        div()
                                            .font_family(MONO)
                                            .text_size(px(9.5))
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} 集 · 首集 {}",
                                                l.items.len(),
                                                short(&first, 28)
                                            )),
                                    ),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{}{}",
                                        preview.join(" / "),
                                        if more > 0 {
                                            format!(" …其余 {} 集", more)
                                        } else {
                                            String::new()
                                        }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(("pl-play", i))
                            .flex()
                            .items_center()
                            .gap(px(5.))
                            .h(px(30.))
                            .px(px(10.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .relative()
                            .cursor_pointer()
                            .border_color(self.rt.motion().hover_color(
                                format!("mode-play-a-{i}"),
                                p.line,
                                p.accent,
                            ))
                            .child(self.rt.motion().hover_probe(
                                format!("mode-play-a-{i}"),
                                format!("mode-play-a-{i}"),
                            ))
                            .child(icons::icon("play", 11., p.muted))
                            .child(div().text_size(px(10.5)).text_color(p.muted).child("播放"))
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_play(i, cx))),
                    )
                    .child(
                        div()
                            .id(("pl-del", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(24.))
                            .rounded_full()
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("mode-x-a-{i}"),
                                gpui::Hsla::from(p.wash()),
                                px(999.),
                            ))
                            .child(div().text_size(px(12.)).text_color(p.dim).child("✕"))
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_del(i, cx))),
                    ),
            );
        }
        let pl_note = if lists.is_empty() {
            "保存在本机".to_string()
        } else {
            format!("{} 个列表", lists.len())
        };
        let playlists = indep_card(p)
            .child(sechead(p, "播放列表", &pl_note))
            .child(pl_rows);

        // 离线单集：本机已下载的单集（真壳 qrow 54 高、行内 ▶ 播放 / ✕）
        let off: Vec<crate::data::Episode> = self
            .library
            .episodes()
            .iter()
            .filter(|e| self.library.downloaded().contains(&e.id))
            .cloned()
            .collect();
        let mut off_rows = div().flex().flex_col();
        if off.is_empty() {
            off_rows = off_rows.child(
                div()
                    .flex()
                    .items_center()
                    .h(px(54.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("还没有下载的单集：在单集页点「⤓ 下载」。"),
            );
        }
        for (i, ep) in off.iter().take(6).enumerate() {
            let e = ep.clone();
            let idx = self
                .library
                .episodes()
                .iter()
                .position(|x| x.id == ep.id)
                .unwrap_or(0);
            off_rows = off_rows.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .px(px(8.))
                    .h(px(54.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(4.))
                            .child(
                                div()
                                    .text_size(px(12.))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(format!("{} · 单集 {}", e.show, short(&e.id, 8))),
                            )
                            .child(
                                div()
                                    .font_family(MONO)
                                    .text_size(px(9.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} MB · 文字稿 {} KB · 存在本机",
                                        (e.seconds / 60).max(1),
                                        if e.transcript_url.is_empty() { 0 } else { 333 }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(("loff-play", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .h(px(30.))
                            .px(px(10.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .relative()
                            .cursor_pointer()
                            .border_color(self.rt.motion().hover_color(
                                format!("mode-play-b-{i}"),
                                p.line,
                                p.accent,
                            ))
                            .child(self.rt.motion().hover_probe(
                                format!("mode-play-b-{i}"),
                                format!("mode-play-b-{i}"),
                            ))
                            .child(icons::icon("play", 11., p.muted))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if let Some(ep) = this.library.episodes().get(idx).cloned() {
                                    this.play_episode(ep, cx);
                                }
                            })),
                    )
                    .child(
                        div()
                            .id(("loff-x", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(24.))
                            .rounded_full()
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("mode-x-b-{i}"),
                                gpui::Hsla::from(p.wash()),
                                px(999.),
                            ))
                            .child(div().text_size(px(12.)).text_color(p.dim).child("✕"))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.downloaded_mut().remove(&e.id);
                                this.save();
                                this.toast("已移出离线", cx);
                            })),
                    ),
            );
        }
        let off_note = format!(
            "{} 集 · {} MB · {} 集含字幕",
            off.len(),
            off.len() * 32,
            off.iter().filter(|e| !e.transcript_url.is_empty()).count()
        );
        let offline = indep_card(p)
            .child(sechead(p, "离线单集", &off_note))
            .child(off_rows);

        let big = big_card(p)
            .child(sechead(p, "界面", "正文与底栏怎么显示"))
            .child(cards)
            .child(
                div()
                    .mt(px(22.))
                    .child(sechead(p, "播完之后", "自动续播到哪里")),
            )
            .child(bc);

        let sleepp = indep_card(p)
            .child(sechead(p, "睡眠定时", "结束后自动暂停"))
            .child(sleep)
            .child(
                div()
                    .mt(px(if poster { 13. } else { 12. }))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(sleep_state),
            );

        div()
            .flex()
            .flex_col()
            .px(px(if p.pack.poster() { 0. } else { 26. }))
            .pt(px(if p.pack.poster() { 0. } else { 26. }))
            .pb(px(46.))
            .child(head)
            .child(big)
            .child(div().mt(px(15.)).child(sleepp))
            .child(div().mt(px(15.)).child(playlists))
            .child(div().mt(px(15.)).child(offline))
    }
}
