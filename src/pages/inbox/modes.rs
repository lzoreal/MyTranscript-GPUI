//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

use super::modes_parts::{
    big_card, card_pad_x, indep_card, poster_art_stage, poster_empty, poster_mode_disc,
    poster_radio_dot, preview, sechead,
};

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
        // 真壳 `.listen-grid{grid-template-columns:repeat(2,minmax(0,1fr))}`：
        // 「播完之后」3 张卡也按两列铺（不足一行留空），不能硬编码 509 导致右侧空一截。
        let col_w = ((self.ui.content_w() - card_pad_x(p) * 2. - 12.) / 2.).max(160.);
        for (i, (label, car, desc, scene)) in appearance.into_iter().enumerate() {
            let on = (self.prefs.mode() == 1) == car;
            if poster {
                let hk = format!("l-app-h-{i}");
                let m = self.rt.motion();
                let border: gpui::Hsla = if on {
                    p.accent_ink.into()
                } else {
                    m.hover_color(
                        &hk,
                        crate::theme::tokens::white_08(),
                        p.accent.opacity(0.55),
                    )
                };
                cards = cards.child(
                    div()
                        .id(("l-app", i))
                        .relative()
                        .flex()
                        .flex_col()
                        .p(px(14.))
                        .flex_1()
                        .min_w(px(0.))
                        .rounded(px(14.))
                        .border_1()
                        .border_color(border)
                        .bg(if on { p.accent.opacity(0.09) } else { p.panel })
                        .cursor_pointer()
                        .child(m.hover_probe(&hk, &hk))
                        .child(poster_art_stage(p, if car { "drive" } else { "doc" }, on))
                        .child(
                            div()
                                .mt(px(13.))
                                .flex()
                                .items_center()
                                .justify_between()
                                .gap(px(10.))
                                .child(
                                    div()
                                        .flex()
                                        .flex_col()
                                        .gap(px(3.))
                                        .child(
                                            div()
                                                .text_size(px(14.5))
                                                .line_height(px(20.))
                                                .font_weight(FontWeight::BOLD)
                                                .text_color(p.ink)
                                                .child(label),
                                        )
                                        .child(
                                            div()
                                                .text_size(px(11.5))
                                                .line_height(px(18.))
                                                .text_color(p.muted)
                                                .child(desc),
                                        ),
                                )
                                .child(if on {
                                    div()
                                        .flex_none()
                                        .h(px(24.))
                                        .px(px(9.))
                                        .rounded_full()
                                        .border_1()
                                        .border_color(p.accent.opacity(0.34))
                                        .bg(p.accent.opacity(0.15))
                                        .flex()
                                        .items_center()
                                        .gap(px(4.))
                                        .child(icons::icon("check", 10., p.accent_ink))
                                        .child(
                                            div()
                                                .text_size(px(10.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.accent_ink)
                                                .child("使用中"),
                                        )
                                        .into_any_element()
                                } else {
                                    poster_radio_dot(p, false).into_any_element()
                                }),
                        )
                        .child(
                            div()
                                .mt(px(9.))
                                .flex()
                                .items_center()
                                .gap(px(6.))
                                .child(div().size(px(5.)).rounded_full().bg(p.accent_ink))
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .line_height(px(15.4))
                                        .text_color(p.accent_ink)
                                        .child(scene),
                                ),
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
                continue;
            }
            cards = cards.child(
                div()
                    .id(("l-app", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .flex_1()
                    .min_w(px(0.))
                    // 真壳 `.listen-card{border-radius:13px}` 不随主题直角化。
                    .rounded(px(13.))
                    .border_1()
                    .border_color(if on { p.accent_ink } else { p.line })
                    // `.listen-card.selected{background:color-mix(accent 9%,panel)}`：
                    // 各主题跟自己的 accent 混，console 的金色只属于 console。
                    .bg(if on { p.accent.opacity(0.09) } else { p.panel })
                    .cursor_pointer()
                    // DOM 顺序 `listen-ico → strong → small → em`：巨型预览图标在上，
                    // 名称/说明/场景在下，与真壳一致。
                    .child(preview(
                        p,
                        if car { "drive" } else { "doc" },
                        if poster { 288.1 } else { 475. },
                    ))
                    .child(
                        div()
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
            if poster {
                let hk = format!("l-cont-h-{i}");
                let m = self.rt.motion();
                let border: gpui::Hsla = if on {
                    p.accent_ink.into()
                } else {
                    m.hover_color(
                        &hk,
                        crate::theme::tokens::white_08(),
                        p.accent.opacity(0.55),
                    )
                };
                bc = bc.child(
                    div()
                        .id(("l-cont", i))
                        .relative()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .p(px(14.))
                        .flex_1()
                        .min_w(px(0.))
                        .rounded(px(14.))
                        .border_1()
                        .border_color(border)
                        .bg(if on { p.accent.opacity(0.09) } else { p.panel })
                        .cursor_pointer()
                        .child(m.hover_probe(&hk, &hk))
                        .child(poster_mode_disc(p, icon, on))
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .gap(px(8.))
                                        .child(
                                            div()
                                                .text_size(px(13.5))
                                                .line_height(px(20.))
                                                .font_weight(FontWeight::BOLD)
                                                .text_color(p.ink)
                                                .child(label),
                                        )
                                        .when(on, |d| {
                                            d.child(
                                                div()
                                                    .text_size(px(10.))
                                                    .font_weight(FontWeight::SEMIBOLD)
                                                    .text_color(p.accent_ink)
                                                    .child("使用中"),
                                            )
                                        }),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.5))
                                        .line_height(px(17.6))
                                        .text_color(p.muted)
                                        .child(desc),
                                )
                                .child(
                                    div()
                                        .mt(px(2.))
                                        .text_size(px(10.5))
                                        .line_height(px(15.4))
                                        .text_color(p.accent_ink)
                                        .child(scene),
                                ),
                        )
                        .child(poster_radio_dot(p, on))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.prefs.cont_mode_mut() = crate::store::ContMode::from_index(i);
                            *this.prefs.auto_next_mut() = i != 0;
                            this.save();
                            this.toast(format!("播完行为：{label}"), cx);
                        })),
                );
                continue;
            }
            bc = bc.child(
                div()
                    .id(("l-cont", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .when(poster, |d| d.flex_1().min_w(px(0.)))
                    .when(!poster, |d| d.w(px(col_w)))
                    .rounded(px(13.))
                    .border_1()
                    .border_color(if on { p.accent_ink } else { p.line })
                    .bg(if on { p.accent.opacity(0.09) } else { p.panel })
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
            let on = self.prefs.sleep_min() == mins
                && !self.prefs.sleep_episode()
                && !self.prefs.sleep_chapter();
            sleep = sleep.child(
                ui::chip(self.rt.motion(), p, label, on)
                    .id(("l-sleep", mins as usize))
                    .h(px(36.))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_sleep(mins, cx);
                    })),
            );
        }
        sleep = sleep
            .child(
                ui::chip(self.rt.motion(), p, "本章结束", self.prefs.sleep_chapter())
                    .id("l-sleep-ch")
                    .h(px(36.))
                    .on_click(cx.listener(|this, _, _, cx| this.set_sleep_chapter(cx))),
            )
            .child(
                ui::chip(self.rt.motion(), p, "本集结束", self.prefs.sleep_episode())
                    .id("l-sleep-ep")
                    .h(px(36.))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.set_sleep(0, cx);
                        *this.prefs.sleep_episode_mut() = true;
                        this.save();
                        this.toast("本集播完就停", cx);
                    })),
            )
            .child(
                ui::chip(
                    self.rt.motion(),
                    p,
                    "关闭",
                    self.prefs.sleep_min() == 0
                        && !self.prefs.sleep_episode()
                        && !self.prefs.sleep_chapter(),
                )
                .id("l-sleep-off")
                .h(px(36.))
                .on_click(cx.listener(|this, _, _, cx| this.set_sleep(0, cx))),
            );
        let sleep_state = if self.prefs.sleep_chapter() {
            "本章播完就暂停（最后 30 秒渐弱）".to_string()
        } else if self.prefs.sleep_episode() {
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
            let go = ui::pill_button(self.rt.motion(), p, "去播客库", false)
                .id("l-go-lib")
                .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx)));
            if poster {
                pl_rows = pl_rows.child(
                    poster_empty(
                        p,
                        "list",
                        "还没有播放列表",
                        "在单集页点「＋ 列表」，把想连着听的一组节目收进来。",
                    )
                    .pb(px(26.))
                    .child(div().mt(px(6.)).child(go)),
                );
            } else {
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
                        .child(go),
                );
            }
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
                    .gap(px(if poster { 12. } else { 10. }))
                    .px(px(if poster { 4. } else { 8. }))
                    .h(px(if poster { 66. } else { 54. }))
                    .border_b_1()
                    .border_color(p.line2)
                    .when(poster, |d| {
                        d.child(
                            div()
                                .size(px(36.))
                                .flex_none()
                                .rounded(px(10.))
                                .border_1()
                                .border_color(p.line2)
                                .bg(p.accent.opacity(0.12))
                                .flex()
                                .items_center()
                                .justify_center()
                                .child(icons::icon("list", 16., p.accent_ink)),
                        )
                    })
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(if poster { 2. } else { 3. }))
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(
                                        div()
                                            .text_size(px(if poster { 13. } else { 12.5 }))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.ink)
                                            .child(l.name.clone()),
                                    )
                                    .child(
                                        div()
                                            .when(!poster, |d| d.font_family(MONO))
                                            .text_size(px(if poster { 10. } else { 9.5 }))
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
                                    .text_size(px(if poster { 10.5 } else { 9.5 }))
                                    .line_height(px(if poster { 16. } else { 14. }))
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
                            .justify_center()
                            .gap(px(5.))
                            .when(poster, |d| {
                                d.size(px(32.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(p.accent.opacity(0.3))
                                    .bg(p.accent.opacity(0.12))
                            })
                            .when(!poster, |d| {
                                d.h(px(30.))
                                    .px(px(10.))
                                    .rounded(p.r(6.))
                                    .border_1()
                                    .border_color(p.line)
                            })
                            .relative()
                            .cursor_pointer()
                            .border_color(self.rt.motion().hover_color(
                                format!("mode-play-a-{i}"),
                                if poster {
                                    p.accent.opacity(0.3)
                                } else {
                                    p.line
                                },
                                p.accent,
                            ))
                            .child(self.rt.motion().hover_probe(
                                format!("mode-play-a-{i}"),
                                format!("mode-play-a-{i}"),
                            ))
                            .child(icons::icon(
                                "play",
                                if poster { 13. } else { 11. },
                                if poster { p.accent_ink } else { p.muted },
                            ))
                            .when(!poster, |d| {
                                d.child(div().text_size(px(10.5)).text_color(p.muted).child("播放"))
                            })
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_play(i, cx))),
                    )
                    .child(
                        div()
                            .id(("pl-del", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(if poster { 28. } else { 24. }))
                            .rounded_full()
                            .relative()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("mode-x-a-{i}"),
                                gpui::Hsla::from(p.wash()),
                                px(999.),
                            ))
                            .when(poster, |d| {
                                d.child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .justify_center()
                                        .child(icons::icon("x", 12., p.dim)),
                                )
                            })
                            .when(!poster, |d| {
                                d.child(div().text_size(px(12.)).text_color(p.dim).child("✕"))
                            })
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
        let mut off_rows = div().flex().flex_col();
        let off_note = if poster {
            // 海报墙：离线列表以 media/ 实际落盘（dl_files）为准，体积/文字稿大小
            // 都读真实元数据；✕ 走 dl_remove，真的删本机文件与派生文字稿。
            let files: Vec<crate::data::DlFile> = self.library.dl_files().clone();
            if files.is_empty() {
                off_rows = off_rows.child(poster_empty(
                    p,
                    "download",
                    "还没有离线单集",
                    "在单集页点「⤓」下载，通勤、飞行也能接着听。",
                ));
            }
            for (i, f) in files.iter().take(6).enumerate() {
                let id = f.id.clone();
                let ep = self
                    .library
                    .episodes()
                    .iter()
                    .find(|e| e.id == f.id)
                    .cloned()
                    .or_else(|| self.library.queue().iter().find(|e| e.id == f.id).cloned());
                let title = ep
                    .as_ref()
                    .map(|e| e.title.clone())
                    .unwrap_or_else(|| format!("单集 {}", short(&f.id, 12)));
                let show = ep
                    .as_ref()
                    .map(|e| e.show.clone())
                    .unwrap_or_else(|| "本机文件".to_string());
                let meta = if f.has_tr {
                    format!(
                        "{} · 文字稿 {}",
                        crate::app::soundbite::bytes_label(f.bytes),
                        crate::app::soundbite::bytes_label(f.tr_bytes)
                    )
                } else {
                    format!("{} · 仅音频", crate::app::soundbite::bytes_label(f.bytes))
                };
                let id_x = id.clone();
                off_rows = off_rows.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .px(px(4.))
                        .h(px(66.))
                        .border_b_1()
                        .border_color(p.line2)
                        .child(
                            div()
                                .size(px(36.))
                                .flex_none()
                                .rounded(px(10.))
                                .border_1()
                                .border_color(p.line2)
                                .bg(p.panel)
                                .flex()
                                .items_center()
                                .justify_center()
                                .child(icons::icon(
                                    if f.has_tr { "text" } else { "headphones" },
                                    16.,
                                    p.accent_ink,
                                )),
                        )
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w(px(0.))
                                .gap(px(2.))
                                .child(
                                    div()
                                        .flex()
                                        .items_center()
                                        .gap(px(8.))
                                        .child(
                                            div()
                                                .min_w(px(0.))
                                                .overflow_hidden()
                                                .text_size(px(13.))
                                                .font_weight(FontWeight::SEMIBOLD)
                                                .text_color(p.ink)
                                                .child(title),
                                        )
                                        .child(
                                            div()
                                                .flex_none()
                                                .text_size(px(10.))
                                                .text_color(p.dim)
                                                .child(show),
                                        ),
                                )
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .line_height(px(16.))
                                        .text_color(p.muted)
                                        .child(meta),
                                ),
                        )
                        .child(
                            div()
                                .id(("loff-play", i))
                                .size(px(32.))
                                .flex()
                                .items_center()
                                .justify_center()
                                .rounded_full()
                                .border_1()
                                .relative()
                                .cursor_pointer()
                                .border_color(self.rt.motion().hover_color(
                                    format!("mode-play-b-{i}"),
                                    p.accent.opacity(0.3),
                                    p.accent,
                                ))
                                .bg(p.accent.opacity(0.12))
                                .child(self.rt.motion().hover_probe(
                                    format!("mode-play-b-{i}"),
                                    format!("mode-play-b-{i}"),
                                ))
                                .child(icons::icon("play", 13., p.accent_ink))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    let ep = this
                                        .library
                                        .episodes()
                                        .iter()
                                        .find(|e| e.id == id)
                                        .cloned()
                                        .or_else(|| {
                                            this.library
                                                .queue()
                                                .iter()
                                                .find(|e| e.id == id)
                                                .cloned()
                                        });
                                    if let Some(ep) = ep {
                                        this.play_episode(ep, cx);
                                    } else {
                                        this.toast(
                                            "找不到这一集的目录条目，可在下载管理页查看文件",
                                            cx,
                                        );
                                    }
                                })),
                        )
                        .child(
                            div()
                                .id(("loff-x", i))
                                .flex()
                                .items_center()
                                .justify_center()
                                .size(px(28.))
                                .rounded_full()
                                .relative()
                                .cursor_pointer()
                                .child(self.rt.motion().hover_wash(
                                    format!("mode-x-b-{i}"),
                                    gpui::Hsla::from(p.wash()),
                                    px(999.),
                                ))
                                .child(icons::icon("trash", 13., p.dim))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dl_remove(&id_x, cx);
                                })),
                        ),
                );
            }
            let total: u64 = files.iter().map(|f| f.bytes + f.tr_bytes).sum();
            format!(
                "{} 集 · {} · {} 集含文字稿",
                files.len(),
                crate::app::soundbite::bytes_label(total),
                files.iter().filter(|f| f.has_tr).count()
            )
        } else {
            let off: Vec<crate::data::Episode> = self
                .library
                .episodes()
                .iter()
                .filter(|e| self.library.downloaded().contains(&e.id))
                .cloned()
                .collect();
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
            format!(
                "{} 集 · {} MB · {} 集含字幕",
                off.len(),
                off.len() * 32,
                off.iter().filter(|e| !e.transcript_url.is_empty()).count()
            )
        };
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

        let sleep_active =
            self.prefs.sleep_episode() || self.prefs.sleep_chapter() || self.prefs.sleep_min() > 0;
        let sleepp = indep_card(p)
            .child(sechead(p, "睡眠定时", "结束后自动暂停"))
            .child(sleep)
            .child(
                div()
                    .mt(px(if poster { 14. } else { 12. }))
                    .flex()
                    .items_center()
                    .gap(px(7.))
                    .when(poster, |d| d.pt(px(12.)).border_t_1().border_color(p.line2))
                    .child(div().flex_none().child(icons::icon(
                        "moon",
                        13.,
                        if sleep_active { p.accent_ink } else { p.muted },
                    )))
                    .child(
                        div()
                            .text_size(px(if poster { 11.5 } else { 11. }))
                            .text_color(if sleep_active && poster {
                                p.accent_ink
                            } else {
                                p.muted
                            })
                            .child(sleep_state),
                    ),
            );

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
            // 海报墙底栏常驻窗口底部：页尾留出安全区，最后一行能滚到药丸上方。
            .pb(px(if poster { 132. } else { 46. }))
            .child(head)
            .child(big)
            .child(div().mt(px(15.)).child(sleepp))
            .child(div().mt(px(15.)).child(playlists))
            .child(div().mt(px(15.)).child(offline))
    }
}
