//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::Palette;
use crate::ui;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_play(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(p, Pick::Speed, cx));
        let auto_next = self.prefs.auto_next;
        out = out.child(self.toggle_row(p, Togg::AutoNext, auto_next, cx));
        let remember = self.prefs.remember;
        out = out.child(self.toggle_row(p, Togg::Remember, remember, cx));
        out = out.child(self.pick_row(p, Pick::Lang, cx));
        out = out.child(self.pick_row(p, Pick::Advance, cx));
        let single = self.prefs.single_stream;
        out = out.child(self.toggle_row(p, Togg::SingleStream, single, cx));
        out = out.child(self.pick_row(p, Pick::QueueOrder, cx));
        out = out.child(self.pick_row(p, Pick::VolCap, cx));
        let ads = self.prefs.skip_ads;
        out = out.child(self.toggle_row(p, Togg::SkipAds, ads, cx));
        out = out.child(self.pick_row(p, Pick::SkipLevel, cx));
        let sil = self.prefs.skip_silence;
        out = out.child(self.toggle_row(p, Togg::SkipSilence, sil, cx));
        let loud = self.prefs.loudness;
        out = out.child(self.toggle_row(p, Togg::Loudness, loud, cx));
        let chad = self.prefs.skip_chapter_ads;
        out = out.child(self.toggle_row(p, Togg::SkipChapterAds, chad, cx));
        out
    }
    pub(crate) fn pane_modules(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(section(p, "页面模块", "关闭后侧边栏入口和整页一起隐藏"));
        for (id, name, sub) in PAGE_MODULES {
            let on = self.module_on(id);
            out = out.child(self.toggle_row_module(p, id, name, sub, on, cx));
        }
        out = out.child(div().mt(px(18.)).child(section(
            p,
            "播放器模块",
            "关闭后入口和后台能力一起停用",
        )));
        for (id, name, sub, wired) in PLAYER_MODULES {
            let on = self.module_on(id);
            if wired {
                out = out.child(self.toggle_row_module(p, id, name, sub, on, cx));
            } else {
                out = out.child(row(p, name, sub, unsupported(p, "本机没有对应引擎")));
            }
        }
        out.child(note(
            p,
            "首页、播客库、播放器、设置是核心模块，不提供关闭。",
        ))
    }
    pub(crate) fn pane_nav(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(section(p, "底栏", "4 个主槽，最右固定「更多」"));
        for (i, name) in ["首页", "播客库", "搜索", "更多"].into_iter().enumerate() {
            // 槽位胶囊原来只有样式没有监听，点下去零反应。底栏属于手机形态，
            // 桌面这一格改成「看得懂 + 点了有反馈」：点击说明为什么这里不渲染。
            let fixed = i == 3;
            out = out.child(row(
                p,
                &format!("槽 {}", i + 1),
                if fixed {
                    "固定槽，不可改"
                } else {
                    "仅移动端渲染 · 桌面用左侧工作台切换"
                },
                crate::motion::hover_fade(format!("nav-slot-{i}"), p.line, p.ink, p.muted, p.ink)(
                    div()
                        .id(("nav-slot", i))
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .child(name.to_string()),
                )
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.toast(
                        if fixed {
                            "底栏第 4 槽固定是「更多」，桌面形态不渲染底栏。"
                        } else {
                            "底栏只在手机形态渲染；桌面请在左侧工作台切换页面。"
                        },
                        cx,
                    );
                })),
            ));
        }
        out.child(note(
            p,
            "底栏属于移动端形态：桌面 1440×900 没有底栏，这里保留官方槽位只作对照。",
        ))
    }
    pub(crate) fn pane_sidebar(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        // 顺序表按官方做法存 id 序列，缺的按默认补齐
        if self.prefs.sidebar_order.is_empty() {
            self.prefs.sidebar_order = crate::app::AppState::nav_items()
                .iter()
                .map(|(id, _, _)| id.to_string())
                .collect();
        }
        let mut out = div().flex().flex_col();
        out = out.child(section(
            p,
            "工作台",
            "拖动排序暂未启用，用 ↑↓ 调整；右侧开关管显示",
        ));
        let items = crate::app::AppState::nav_items();
        let order = self.prefs.sidebar_order.clone();
        for (pos, id) in order.iter().enumerate() {
            let Some((_icon, label, _)) = items.iter().find(|(i, _, _)| i == id) else {
                continue;
            };
            let shown = !self.prefs.nav_hidden.iter().any(|h| h == id);
            let id_owned = id.clone();
            let id_up = id.clone();
            let id_dn = id.clone();
            let controls = div()
                .flex()
                .items_center()
                .gap(px(6.))
                .child(
                    div()
                        .id(("up", pos))
                        .relative()
                        .size(px(24.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("up-{pos}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(6.),
                        ))
                        .child(div().text_size(px(12.)).text_color(p.muted).child("↑"))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if let Some(i) =
                                this.prefs.sidebar_order.iter().position(|x| x == &id_up)
                            {
                                if i > 0 {
                                    this.prefs.sidebar_order.swap(i, i - 1);
                                    this.save();
                                    cx.notify();
                                }
                            }
                        })),
                )
                .child(
                    div()
                        .id(("dn", pos))
                        .relative()
                        .size(px(24.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("dn-{pos}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(6.),
                        ))
                        .child(div().text_size(px(12.)).text_color(p.muted).child("↓"))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let n = this.prefs.sidebar_order.len();
                            if let Some(i) =
                                this.prefs.sidebar_order.iter().position(|x| x == &id_dn)
                            {
                                if i + 1 < n {
                                    this.prefs.sidebar_order.swap(i, i + 1);
                                    this.save();
                                    cx.notify();
                                }
                            }
                        })),
                )
                .child(
                    ui::switch(p, shown)
                        .id(("sh", pos))
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let has = this.prefs.nav_hidden.iter().any(|h| h == &id_owned);
                            if has {
                                this.prefs.nav_hidden.retain(|h| h != &id_owned);
                            } else {
                                this.prefs.nav_hidden.push(id_owned.clone());
                            }
                            this.save();
                            cx.notify();
                        })),
                );
            out = out.child(row(p, label, "", controls));
        }
        out = out.child(
            div().mt(px(14.)).flex().justify_end().child(
                div()
                    .id("side-reset")
                    .px(px(12.))
                    .py(px(7.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(crate::motion::hover_color("set-恢复默认", p.line, p.ink))
                    .text_size(px(11.5))
                    .text_color(crate::motion::hover_color("set-恢复默认", p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(crate::motion::hover_probe("set-恢复默认", "set-恢复默认"))
                    .child("恢复默认")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sidebar_order.clear();
                        this.prefs.nav_hidden.clear();
                        this.save();
                        cx.notify();
                    })),
            ),
        );
        out.child(note(
            p,
            "模块开关关闭时，入口仍会隐藏；这里只控制侧边栏顺序和显示。",
        ))
    }
}
