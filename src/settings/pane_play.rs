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
        let pp = self.prefs.preserve_pitch();
        out = out.child(self.toggle_row(p, Togg::PreservePitch, pp, cx));
        let auto_next = self.prefs.auto_next();
        out = out.child(self.toggle_row(p, Togg::AutoNext, auto_next, cx));
        let remember = self.prefs.remember();
        out = out.child(self.toggle_row(p, Togg::Remember, remember, cx));
        // 真壳 `subs-off-hide`：字幕插件不可用（这里等同文字稿模块关闭）时藏字幕相关行
        let subs_on = self.module_on("transcript");
        if subs_on {
            out = out.child(self.pick_row(p, Pick::Lang, cx));
            out = out.child(self.pick_row(p, Pick::Advance, cx));
            let single = self.prefs.single_stream();
            out = out.child(self.toggle_row(p, Togg::SingleStream, single, cx));
        }
        out = out.child(self.pick_row(p, Pick::QueueOrder, cx));
        out = out.child(self.pick_row(p, Pick::VolCap, cx));
        if subs_on {
            let ads = self.prefs.skip_ads();
            out = out.child(self.toggle_row(p, Togg::SkipAds, ads, cx));
        }
        out = out.child(self.pick_row(p, Pick::SkipLevel, cx));
        let sil = self.prefs.skip_silence();
        out = out.child(self.toggle_row(p, Togg::SkipSilence, sil, cx));
        let loud = self.prefs.loudness();
        out = out.child(self.toggle_row(p, Togg::Loudness, loud, cx));
        let chad = self.prefs.skip_chapter_ads();
        out = out.child(self.toggle_row(p, Togg::SkipChapterAds, chad, cx));
        let gh = self.prefs.global_hotkeys();
        out = out.child(self.toggle_row(p, Togg::GlobalHotkeys, gh, cx));
        // 快捷键一览（只读）：窗口内按键（render.rs）+ 系统级全局热键（hotkey.rs）
        let mut keys = div().flex().flex_col();
        let key_row = |p: &Palette, k: &str, desc: &str| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.))
                .py(px(7.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(p.ink)
                        .child(desc.to_string()),
                )
                .child(
                    div()
                        .flex_none()
                        .px(px(7.))
                        .h(px(22.))
                        .flex()
                        .items_center()
                        .rounded(p.r(4.))
                        .border_1()
                        .border_color(p.line)
                        .font_family("Consolas")
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(k.to_string()),
                )
        };
        for (k, desc) in SHORTCUTS {
            keys = keys.child(key_row(p, k, desc));
        }
        for (k, desc) in crate::hotkey::GLOBAL_HOTKEYS {
            keys = keys.child(key_row(p, k, desc));
        }
        // 注册失败的全局热键（被其他程序占用等）：在快捷键列表下方直接点名，不让它只躺在日志里
        let failed = self.rt.hotkey_failed();
        if !failed.is_empty() {
            let names: Vec<&str> = failed
                .iter()
                .filter_map(|&i| crate::hotkey::GLOBAL_HOTKEYS.get(i).map(|(k, _)| *k))
                .collect();
            keys = keys.child(note(
                p,
                &format!(
                    "有 {} 个全局热键注册失败（可能被其他程序占用）：{}。关掉占用它的软件后重启应用即可重试。",
                    failed.len(),
                    names.join("、")
                ),
            ));
        }
        out = out
            .child(div().mt(px(24.)).child(section(
                p,
                "快捷键",
                "窗口内直接控播（输入框聚焦时不抢键）；Ctrl+Alt+… 为系统级全局热键，应用不在前台也生效",
            )))
            .child(keys);
        out
    }
    pub(crate) fn pane_modules(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.filter_bar(p, crate::form::Field::ModQ, cx));
        let q = self.ui.mod_q().trim().to_lowercase();
        let hit = |name: &str, sub: &str, id: &str| {
            q.is_empty()
                || name.to_lowercase().contains(&q)
                || sub.to_lowercase().contains(&q)
                || id.to_lowercase().contains(&q)
        };
        let pages: Vec<_> = PAGE_MODULES
            .iter()
            .copied()
            .filter(|(id, name, sub)| hit(name, sub, id))
            .collect();
        let players: Vec<_> = PLAYER_MODULES
            .iter()
            .copied()
            .filter(|(id, name, sub, _)| hit(name, sub, id))
            .collect();
        if pages.is_empty() && players.is_empty() {
            out = out.child(note(
                p,
                "没有匹配的模块。换个关键词，或点右侧按钮清空搜索。",
            ));
        }
        if !pages.is_empty() {
            out = out.child(section(p, "页面模块", "关闭后侧边栏入口和整页一起隐藏"));
            for (id, name, sub) in pages {
                let on = self.module_on(id);
                out = out.child(self.toggle_row_module(p, id, name, sub, on, cx));
            }
        }
        if !players.is_empty() {
            out = out.child(div().mt(px(18.)).child(section(
                p,
                "播放器模块",
                "关闭后入口和后台能力一起停用",
            )));
            for (id, name, sub, wired) in players {
                let on = self.module_on(id);
                if wired {
                    out = out.child(self.toggle_row_module(p, id, name, sub, on, cx));
                } else {
                    out = out.child(row(p, name, sub, unsupported(p, "本机没有对应引擎")));
                }
            }
        }
        let has_off = !self.prefs.off_modules().is_empty();
        out = out.child(
            div()
                .mt(px(14.))
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.))
                .child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.dim)
                        .child(if has_off {
                            "已关闭部分模块；恢复默认会全部重新开启。"
                        } else {
                            "当前全部模块均已开启。"
                        }),
                )
                .child(
                    div()
                        .id("mod-reset-all")
                        .h(px(30.))
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .rounded(p.r(7.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(if has_off { p.ink } else { p.dim })
                        .when(has_off, |d| d.cursor_pointer())
                        .when(!has_off, |d| d.opacity(0.45))
                        .child("恢复默认（全部开启）")
                        .on_click(cx.listener(|this, _, _, cx| {
                            if this.prefs.off_modules().is_empty() {
                                return;
                            }
                            this.prefs.off_modules_mut().clear();
                            this.save();
                            this.toast("已恢复全部模块", cx);
                            cx.notify();
                        })),
                ),
        );
        out.child(note(
            p,
            "首页、播客库、播放器、设置是核心模块，不提供关闭。",
        ))
    }
    pub(crate) fn pane_nav(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let _ = cx;
        div()
            .flex()
            .flex_col()
            .child(section(p, "底栏", "固定布局，无需配置"))
            .child(div().mt(px(4.)).child(note(
                p,
                "底栏保留 4 个主槽，最右固定「更多」；其他入口都在「更多」弹出的面板里。",
            )))
            .child(note(p, "桌面版的入口显隐与顺序请在「侧边栏」面板中调整。"))
    }
    pub(crate) fn pane_sidebar(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        // 真壳 `#pane-sidebar`：工作台（top 7）+ 你的收听（bottom 9）两组，各自排序/显隐
        let order = self.sidebar_order_clean();
        let items = crate::app::AppState::sidebar_items();
        let mut out = div().flex().flex_col();
        out = out.child(section(p, "工作台", "用 ↑↓ 调整顺序"));
        for (group_top, title, small) in [(true, "", ""), (false, "你的收听", "显示/隐藏与顺序")]
        {
            if !group_top {
                out = out.child(div().mt(px(20.)).child(section(p, title, small)));
            }
            let group: Vec<&String> = order
                .iter()
                .filter(|id| AppState::sidebar_is_top(id) == group_top)
                .collect();
            let total = group.len();
            for (gi, id) in group.into_iter().enumerate() {
                let Some((_, icon, label, _)) = items.iter().find(|(i, _, _, _)| *i == id.as_str())
                else {
                    continue;
                };
                let id_owned = id.clone();
                let id_up = id.clone();
                let id_dn = id.clone();
                let shown = !self.sidebar_hidden(id);
                let up_on = gi > 0;
                let dn_on = gi + 1 < total;
                let uid = gi + if group_top { 0 } else { 32 };
                let up = div()
                    .id(("sb-up", uid))
                    .h(px(30.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .when(!up_on, |d| d.opacity(0.35))
                    .when(up_on, |d| {
                        d.cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.sidebar_move(&id_up, -1);
                                this.save();
                                cx.notify();
                            }))
                    })
                    .child("↑");
                let dn = div()
                    .id(("sb-dn", uid))
                    .h(px(30.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .when(!dn_on, |d| d.opacity(0.35))
                    .when(dn_on, |d| {
                        d.cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.sidebar_move(&id_dn, 1);
                                this.save();
                                cx.notify();
                            }))
                    })
                    .child("↓");
                let sw = ui::switch(p, shown)
                    .id(("sb-sw", uid))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let route = id_owned.clone();
                        let was = this.sidebar_hidden(&route);
                        this.prefs
                            .nav_hidden_mut()
                            .retain(|h| AppState::sidebar_route_of(h) != route);
                        if !was {
                            this.prefs.nav_hidden_mut().push(route);
                        }
                        this.save();
                        cx.notify();
                    }));
                let controls = div()
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .flex_shrink_0()
                    .child(up)
                    .child(dn)
                    .child(sw);
                let label_row = div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        div()
                            .size(px(18.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(8.))
                            .border_1()
                            .border_color(p.line2)
                            .child(crate::icons::icon(icon, 11., p.accent2)),
                    )
                    .child(
                        div()
                            .text_size(px(13.))
                            .font_weight(gpui::FontWeight::SEMIBOLD)
                            .line_height(px(17.))
                            .text_color(p.ink)
                            .child(*label),
                    );
                out = out.child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(16.))
                        .py(px(9.))
                        .border_b_1()
                        .border_color(p.line)
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .flex()
                                .flex_col()
                                .child(label_row)
                                .child(
                                    div()
                                        .mt(px(4.))
                                        .text_size(px(11.))
                                        .text_color(p.muted)
                                        .line_height(px(17.6))
                                        .child(if shown {
                                            "显示在侧边栏"
                                        } else {
                                            "已从侧边栏隐藏"
                                        }),
                                ),
                        )
                        .child(controls),
                );
            }
        }
        out = out.child(
            div().mt(px(16.)).flex().justify_end().child(
                div()
                    .id("side-reset")
                    .px(px(10.))
                    .h(px(28.))
                    .flex()
                    .items_center()
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color("set-恢复默认", p.line, p.ink))
                    .text_size(px(11.5))
                    .text_color(self.rt.motion().hover_color("set-恢复默认", p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(self.rt.motion().hover_probe("set-恢复默认", "set-恢复默认"))
                    .child("恢复默认")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sidebar_order_mut().clear();
                        this.prefs.nav_hidden_mut().clear();
                        this.save();
                        this.toast("侧边栏已恢复默认。", cx);
                        cx.notify();
                    })),
            ),
        );
        out.child(div().mt(px(10.)).child(note(
            p,
            "模块开关关闭时，入口仍会隐藏；这里只控制侧边栏顺序和显示。移动端底栏会跟随显示/隐藏。",
        )))
    }
}

/// 窗口内生效的快捷键（与 `src/app/render.rs` 根节点键盘分发一一对应）。
const SHORTCUTS: &[(&str, &str)] = &[
    ("空格", "播放 / 暂停"),
    ("← / →", "后退 15 秒 / 前进 30 秒"),
    ("↑ / ↓ · J / K · [ ]", "上一句 / 下一句"),
    ("/", "查找文字稿"),
    ("M", "静音 / 取消静音"),
    ("S", "打开 / 关闭 AI 学英语浮层"),
    ("N / P", "下一集 / 上一集"),
    ("Esc", "关闭最上层浮层 / 退出沉浸阅读"),
    ("方向键 · Enter", "海报墙首页：选格并进入节目页"),
];
