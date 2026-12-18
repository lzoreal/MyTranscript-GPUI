//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Page, Sheet, short};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn sheet_arm_type(
        &mut self,
        body: Div,
        _p: &Palette,
        _cx: &mut Context<Self>,
    ) -> Div {
        body
    }
    pub(crate) fn sheet_arm_builtin(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        // 官方 `.sheet` 里的内置源清单：每行封面 + 名称 + 集数，右侧「导入 / 已订阅」，
        // 点一下真的并入/移出订阅（与库页同一份 subscribed 集合）。
        let shows = &self.library.catalog().shows;
        let subs = self.library.subscribed().clone();
        // 真壳：全部订阅后浮层只剩一句「所有内置源都已订阅。」+ 关闭
        let all_on = !shows.is_empty() && shows.iter().all(|x| subs.contains(&x.slug));
        let mut list = div()
            .flex()
            .flex_col()
            .id("bi-list")
            .max_h(px(420.))
            .overflow_y_scroll()
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .pb(px(6.))
                    .child("内置目录 14 档：勾选后并入「我的播客」，与 OPML 导入同一套订阅表。"),
            );
        for show in shows.iter() {
            let slug = show.slug.clone();
            let feed = show.feed.clone();
            let on = subs.contains(&slug);
            list = list.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .py(px(7.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        34.,
                        &show.slug,
                        0.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&show.name, 34)),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(9.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} 集 · {}",
                                        show.episodes,
                                        show.categories.first().cloned().unwrap_or_default()
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("bi-{}", slug))
                            .h(px(26.))
                            .px(px(12.))
                            .rounded(px(999.))
                            .border_1()
                            .border_color(if on { p.line } else { p.accent })
                            .bg(if on { p.panel } else { p.accent })
                            .flex()
                            .items_center()
                            .text_size(px(11.))
                            .text_color(if on { p.muted } else { p.on_accent })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "导入" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if this.library.subscribed().contains(&slug) {
                                    this.library.subscribed_mut().remove(&slug);
                                    this.toast(format!("已移出订阅：{}", short(&slug, 24)), cx);
                                } else {
                                    this.library.subscribed_mut().insert(slug.clone());
                                    let _ = feed;
                                    this.toast(format!("已订阅：{}", short(&slug, 24)), cx);
                                }
                                this.save();
                                cx.notify();
                            })),
                    ),
            );
        }
        let all = self.library.catalog().shows.len() as i32;
        let footer = div()
            .flex()
            .items_center()
            .justify_between()
            .pt(px(10.))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("导入是本地动作，不重新下载音频。"),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "全部导入", true)
                    .id("bi-all")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.library.subscribed_mut() = this
                            .library
                            .catalog()
                            .shows
                            .iter()
                            .map(|s| s.slug.clone())
                            .collect();
                        this.save();
                        this.toast(format!("已订阅全部 {all} 档内置源"), cx);
                    })),
            );
        if all_on {
            body = body.child(
                div()
                    .py(px(18.))
                    .flex()
                    .flex_col()
                    .gap(px(12.))
                    .child(
                        div()
                            .text_size(px(12.5))
                            .line_height(px(20.))
                            .text_color(p.muted)
                            .child("所有内置源都已订阅。可以直接去播客库开始听，或去发现页搜站外节目。"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                ui::pill_button(self.rt.motion(), p, "去播客库", true)
                                    .id("bi-go-lib")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.sheet_mut() = None;
                                        this.go(Page::Library, cx);
                                    })),
                            )
                            .child(
                                ui::pill_button(self.rt.motion(), p, "去发现页", false)
                                    .id("bi-go-disc")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        *this.ui.sheet_mut() = None;
                                        this.go(Page::Discover, cx);
                                    })),
                            ),
                    ),
            );
        } else {
            body = body.child(list).child(footer);
        }
        body
    }
    pub(crate) fn sheet_arm_tools(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        // 真壳这块没有「播放速度」（倍速在播放设置 / dock 的 1× 循环里）
        let tiles: [(&str, &str, Sheet); 2] = [
            ("note", "剧集信息", Sheet::Chapters),
            ("list", "全部单集", Sheet::Queue),
        ];
        let mut grid = div().flex().gap(px(8.)).flex_wrap();
        for (ico, label, target) in tiles {
            grid = grid.child(
                div()
                    .id(label)
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .h(px(40.))
                    .px(px(12.))
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(12.))
                    .text_color(p.ink)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("tile-{label}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(8.),
                    ))
                    .child(icons::icon(ico, 14., p.muted))
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(target);
                        cx.notify();
                    })),
            );
        }
        body = body.child(grid);
        body
    }

    /// 睡眠定时：明确的时长选择 + 当前状态/剩余时间，替代在底栏盲循环。
    pub(crate) fn sheet_arm_sleep(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        let ep_on = self.prefs.sleep_episode();
        let ch_on = self.prefs.sleep_chapter();
        let min = self.prefs.sleep_min();
        let status = if ch_on {
            "当前：本章播完后自动暂停（最后 30 秒渐弱）".to_string()
        } else if ep_on {
            "当前：本集播完后自动暂停".to_string()
        } else if let Some(until) = self.rt.sleep_until() {
            let mins = until
                .saturating_duration_since(std::time::Instant::now())
                .as_secs()
                .div_ceil(60);
            format!("当前：{mins} 分钟后暂停播放")
        } else {
            "当前：未开启睡眠定时".to_string()
        };
        let mut picker = div()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(8.))
            .pt(px(4.));
        for (mins, label) in [
            (15u32, "15 分钟"),
            (30, "30 分钟"),
            (45, "45 分钟"),
            (60, "60 分钟"),
        ] {
            let on = !ep_on && !ch_on && min == mins;
            picker = picker.child(
                ui::chip(self.rt.motion(), p, label, on)
                    .id(("sheet-sleep", mins as usize))
                    .h(px(34.))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_sleep(mins, cx);
                        *this.ui.sheet_mut() = None;
                        cx.notify();
                    })),
            );
        }
        picker = picker.child(
            ui::chip(self.rt.motion(), p, "本章结束", ch_on)
                .id("sheet-sleep-ch")
                .h(px(34.))
                .on_click(cx.listener(|this, _, _, cx| {
                    this.set_sleep_chapter(cx);
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                })),
        );
        picker = picker.child(
            ui::chip(self.rt.motion(), p, "本集结束", ep_on)
                .id("sheet-sleep-ep")
                .h(px(34.))
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.prefs.sleep_episode_mut() = true;
                    *this.prefs.sleep_chapter_mut() = false;
                    *this.prefs.sleep_min_mut() = 0;
                    *this.rt.sleep_until_mut() = None;
                    *this.rt.sleep_gain_mut() = 1.0;
                    this.apply_volume();
                    this.save();
                    this.toast("本集播完后自动暂停", cx);
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                })),
        );
        if ep_on || ch_on || min > 0 || self.rt.sleep_until().is_some() {
            picker = picker.child(
                ui::chip(self.rt.motion(), p, "关闭定时", false)
                    .id("sheet-sleep-off")
                    .h(px(34.))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.set_sleep(0, cx);
                        *this.ui.sheet_mut() = None;
                        cx.notify();
                    })),
            );
        }
        body = body
            .child(
                div()
                    .text_size(px(12.5))
                    .line_height(px(20.))
                    .text_color(p.ink)
                    .child(status),
            )
            .child(picker)
            .child(
                div()
                    .pt(px(4.))
                    .text_size(px(11.))
                    .line_height(px(17.))
                    .text_color(p.dim)
                    .child("到点会暂停播放并在最后 30 秒渐弱；计时在应用运行期间保持，可随时回来改档或关闭。"),
            );
        body
    }
}
