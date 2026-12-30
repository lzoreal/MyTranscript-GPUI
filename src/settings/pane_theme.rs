//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::{Kind, Pack, Palette};
use crate::ui;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_theme(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let now_kind = self.prefs.kind();
        let now_pack = self.prefs.pack();
        let builtin_active = self.prefs.theme_library().active_spec().is_none();
        let lib = self.prefs.theme_library().clone();
        // 官方 `.theme-grid`：4 列等宽（卡宽 = (面板宽 - 3×10) / 4，1120 下 196），
        // 12 张内置卡 + 第 4 行第 1 张「存为自定义主题」。
        type Card = (
            &'static str,
            Option<&'static str>,
            Palette,
            bool,
            Option<Kind>,
            Option<Pack>,
        );
        let mut cards: Vec<Card> = vec![];
        for k in Kind::ALL {
            cards.push((
                k.label(),
                None,
                k.palette(),
                builtin_active && now_pack == Pack::None && now_kind == k,
                Some(k),
                None,
            ));
        }
        for pk in Pack::PACKS {
            cards.push((
                pk.label(),
                Some("竖栏档"),
                now_kind.palette().with_pack(pk),
                builtin_active && now_pack == pk,
                None,
                Some(pk),
            ));
        }
        let mut groups: Vec<Vec<AnyElement>> = Vec::new();
        for (i, (label, eyebrow, kp, on, kk, pp)) in cards.iter().enumerate() {
            let label = *label;
            let eyebrow = *eyebrow;
            let kp = *kp;
            let on = *on;
            let kk = *kk;
            let pp = *pp;
            let (sw_bg, sw_accent, sw_a2) = match (kk, pp) {
                (Some(k), _) => {
                    let (b, a) = k.swatch();
                    (b, a, a)
                }
                (_, Some(pk)) => pk.swatch(),
                _ => Pack::None.swatch(),
            };
            // 官方两套外观：
            //  - 基础主题卡 = `.theme-card`，底色 `--panel`、边线 `--line`、名字 `--muted` 全部取该主题自己的变量；
            //  - 主题包卡 = `.theme-card.custom-card`，卡壳取**当前**主题（播控台）的 panel/line/muted，
            //    只有预览条 `.sw` 用它自己的底色（`data-custom-preset` 内联 style），右侧 `b` 块 = 包 accent2 @ .85、宽 26%。
            let (card_bg, card_line, card_ink) = if pp.is_some() {
                (p.panel, p.line, p.muted)
            } else {
                (kp.panel, kp.line, kp.muted)
            };
            let card_ink = if on && pp.is_none() { kp.ink } else { card_ink };
            // 未选中的主题卡：悬停时描边渐亮到 `line2`（与「存为自定义主题」同一套 hover 探针 + 表驱动插值）；
            // 已选中的卡保持强调描边不动。
            let hkey = format!("thc-{i}");
            let border_col: gpui::Hsla = if on {
                p.accent_ink.into()
            } else {
                self.rt.motion().hover_color(&hkey, card_line, p.line2)
            };
            let cell = div()
                .relative()
                .id(("thc", i))
                .flex_1()
                .min_w(px(0.))
                .h(px(if p.pack.poster() {
                    if pp.is_some() { 85. } else { 83. }
                } else {
                    79.
                }))
                .p(px(if p.pack.poster() { 10. } else { 9. }))
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(8.))
                .rounded(p.r(if p.pack.poster() {
                    12.
                } else if p.sharp {
                    0.
                } else {
                    11.
                }))
                .bg(card_bg)
                .border_1()
                .border_color(border_col)
                .cursor_pointer()
                .when(on, |d| {
                    // 真壳：`box-shadow: inset 0 0 0 1px var(--accent)`
                    d.shadow(vec![BoxShadow {
                        color: p.accent.opacity(0.9).into(),
                        blur_radius: px(0.),
                        spread_radius: px(1.),
                        inset: true,
                        offset: point(px(0.), px(0.)),
                    }])
                })
                .child(
                    div()
                        .w_full()
                        .h(px(38.))
                        .relative()
                        .rounded(p.r(7.))
                        .bg(rgb(sw_bg))
                        .border_1()
                        .border_color(if kp.dark {
                            crate::theme::tokens::white_19()
                        } else {
                            kp.ink.opacity(0.18)
                        })
                        // 包卡右侧 `b` 块：top/bottom 都贴边（压在 accent 条上也照样叠），宽 26%，opacity .85
                        .when(pp.is_some(), |d| {
                            d.child(
                                div()
                                    .absolute()
                                    .top(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .w(relative(0.26))
                                    .bg(rgb(sw_a2).opacity(0.85)),
                            )
                        })
                        .child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .h(px(8.))
                                .bg(rgb(sw_accent)),
                        ),
                )
                .child(
                    div().h(px(13.75)).w_full().flex().justify_center().child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .text_color(card_ink)
                            .child(match eyebrow {
                                Some(e) => format!("{label} · {e}"),
                                None => label.to_string(),
                            }),
                    ),
                )
                // 选中态除了描边/内阴影，再给一个明确角标，避免只看边框分不清当前主题
                .when(on, |d| {
                    d.child(
                        div()
                            .absolute()
                            .top(px(5.))
                            .right(px(6.))
                            .px(px(6.))
                            .py(px(2.))
                            .rounded_full()
                            .bg(p.accent)
                            .text_size(crate::ui::fs(8.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.on_accent)
                            .child("使用中"),
                    )
                })
                // 悬停探针直接挂在卡片自己（Stateful + on_hover），不放子层：子层探针会被封面预览条 /
                // 名称挡掉，指针落在正中时收不到 hover（实拍发现）。父级 on_hover 与 dock 药丸同款，
                // 指针在任一子元素上都会上报。
                .on_hover({
                    let motion = self.rt.motion().clone();
                    let key = hkey;
                    move |on: &bool, _w: &mut gpui::Window, app: &mut gpui::App| {
                        motion.hover(&key, *on, app);
                    }
                })
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(k) = kk {
                        *this.prefs.kind_mut() = k;
                        *this.prefs.pack_mut() = Pack::None;
                    }
                    if let Some(pk) = pp {
                        *this.prefs.pack_mut() = pk;
                    }
                    this.prefs.theme_library_mut().deactivate();
                    this.save();
                    cx.notify();
                }));
            if i % 4 == 0 {
                groups.push(Vec::new());
            }
            groups.last_mut().unwrap().push(cell.into_any_element());
        }
        let mut rows: Vec<Div> = Vec::new();
        for g in groups {
            let mut line = div().flex().w_full().gap(px(10.));
            for c in g {
                line = line.child(c);
            }
            rows.push(line);
        }
        // 第 13 张：与卡片同宽同高
        let custom = div()
            .id("theme-custom")
            .w(px(196.))
            .h(px(79.))
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(4.))
            .rounded(p.r(if p.sharp { 0. } else { 11. }))
            .border_1()
            .border_color(
                self.rt
                    .motion()
                    .hover_color("set-存为自定义主题", p.line2, p.muted),
            )
            .cursor_pointer()
            .relative()
            .child(
                self.rt
                    .motion()
                    .hover_probe("set-存为自定义主题", "set-存为自定义主题"),
            )
            .child(div().text_size(crate::ui::fs(20.)).text_color(p.muted).child("＋"))
            .child(
                div()
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.muted)
                    .child("存为自定义主题"),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                let p = this.palette();
                let name = {
                    let n = this.prefs.theme_name().trim().to_string();
                    if n.is_empty() {
                        "自定义主题".to_string()
                    } else {
                        n
                    }
                };
                let id = this.prefs.theme_library().unique_id(&name);
                let spec = p.to_theme_spec(&id, &name);
                let mode = if p.dark {
                    mt_core::theme::ThemeMode::Dark
                } else {
                    mt_core::theme::ThemeMode::Light
                };
                let lib = this.prefs.theme_library_mut();
                lib.upsert(spec);
                lib.activate(&id, mode);
                this.save();
                this.toast("已保存为自定义主题", cx);
                cx.notify();
            }));
        rows.push(div().flex().w_full().gap(px(10.)).child(custom));

        // 真壳网格：列间 10、行间 14
        // 真壳 `.theme-grid` 顶边在 271（标题 baseline 253、行高 20、标题底距 6）；
        // 通用标题的 mb 是 8，这里把网格上提 4px 让首行卡顶边落在 271。
        let mut grid = div().flex().flex_col().w_full().gap(px(10.)).mt(px(-4.));
        for r in rows {
            grid = grid.child(r);
        }

        let motion = self.rt.motion().clone();
        let btn = |label: &'static str, key: &'static str, filled: bool| {
            ui::pill_button(&motion, p, label, filled)
                .id(key)
                .cursor_pointer()
        };

        // ---- 我的主题：主题库里的自定义主题卡 + 当前启用的复制/删除 ----
        let mut custom_section: Option<Div> = None;
        if !lib.themes.is_empty() {
            let mode_now = if p.dark {
                mt_core::theme::ThemeMode::Dark
            } else {
                mt_core::theme::ThemeMode::Light
            };
            let fallback_mode = if mode_now == mt_core::theme::ThemeMode::Dark {
                mt_core::theme::ThemeMode::Light
            } else {
                mt_core::theme::ThemeMode::Dark
            };
            let mut cards: Vec<AnyElement> = Vec::new();
            for (i, t) in lib.themes.iter().enumerate() {
                let on = lib.active == t.id;
                let resolved = t
                    .resolve(mode_now)
                    .or_else(|_| t.resolve(fallback_mode))
                    .ok();
                let (preview_bg, preview_accent): (gpui::Rgba, gpui::Rgba) = match resolved {
                    Some(r) => (
                        gpui::rgba(r.tokens.bg.rgba_u32()),
                        gpui::rgba(r.tokens.accent.rgba_u32()),
                    ),
                    None => (p.coverbg, p.accent),
                };
                let hkey = format!("thc-custom-{i}");
                let border_col: gpui::Hsla = if on {
                    p.accent_ink.into()
                } else {
                    self.rt.motion().hover_color(&hkey, p.line, p.line2)
                };
                let tid = t.id.clone();
                let readonly = t.readonly;
                let cell = div()
                    .relative()
                    .id(("thc-custom", i))
                    .flex_1()
                    .min_w(px(0.))
                    .h(px(79.))
                    .p(px(9.))
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(8.))
                    .rounded(p.r(if p.sharp { 0. } else { 11. }))
                    .bg(p.panel)
                    .border_1()
                    .border_color(border_col)
                    .cursor_pointer()
                    .when(on, |d| {
                        d.shadow(vec![BoxShadow {
                            color: p.accent.opacity(0.9).into(),
                            blur_radius: px(0.),
                            spread_radius: px(1.),
                            inset: true,
                            offset: point(px(0.), px(0.)),
                        }])
                    })
                    .child(
                        div()
                            .w_full()
                            .h(px(38.))
                            .relative()
                            .rounded(p.r(7.))
                            .bg(preview_bg)
                            .border_1()
                            .border_color(if p.dark {
                                crate::theme::tokens::white_19()
                            } else {
                                p.ink.opacity(0.18)
                            })
                            .child(
                                div()
                                    .absolute()
                                    .left(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .h(px(8.))
                                    .bg(preview_accent),
                            ),
                    )
                    .child(
                        div().h(px(13.75)).w_full().flex().justify_center().child(
                            div()
                                .text_size(crate::ui::fs(11.))
                                .text_color(if on { p.ink } else { p.muted })
                                .child(t.name.clone()),
                        ),
                    )
                    .when(on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .top(px(5.))
                                .right(px(6.))
                                .px(px(6.))
                                .py(px(2.))
                                .rounded_full()
                                .bg(p.accent)
                                .text_size(crate::ui::fs(8.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(p.on_accent)
                                .child("使用中"),
                        )
                    })
                    .when(readonly && !on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .top(px(5.))
                                .left(px(6.))
                                .px(px(6.))
                                .py(px(2.))
                                .rounded_full()
                                .bg(p.panel2)
                                .text_size(crate::ui::fs(8.5))
                                .text_color(p.muted)
                                .child("只读"),
                        )
                    })
                    .on_hover({
                        let motion = self.rt.motion().clone();
                        let key = hkey;
                        move |on: &bool, _w: &mut gpui::Window, app: &mut gpui::App| {
                            motion.hover(&key, *on, app);
                        }
                    })
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let mode = if this.palette().dark {
                            mt_core::theme::ThemeMode::Dark
                        } else {
                            mt_core::theme::ThemeMode::Light
                        };
                        if this.prefs.theme_library_mut().activate(&tid, mode) {
                            this.save();
                            cx.notify();
                        }
                    }));
                cards.push(cell.into_any_element());
            }
            let mut cgrid = div().flex().flex_col().w_full().gap(px(10.));
            let mut it = cards.into_iter();
            loop {
                let mut line = div().flex().w_full().gap(px(10.));
                let mut any = false;
                for _ in 0..4 {
                    if let Some(c) = it.next() {
                        line = line.child(c);
                        any = true;
                    }
                }
                if !any {
                    break;
                }
                cgrid = cgrid.child(line);
            }
            let mut block = div()
                .flex()
                .flex_col()
                .w_full()
                .gap(px(10.))
                .mt(px(4.))
                .child(section(p, "我的主题", ""))
                .child(cgrid);
            if let Some(active) = lib.active_spec() {
                let aid = active.id.clone();
                let aname = active.name.clone();
                let readonly = active.readonly;
                let copy_id = lib.unique_id(&format!("{aid}-copy"));
                let copy_name = format!("{aname} 副本");
                let (asset_count, asset_bytes) = AppState::theme_asset_stats(&aid);
                let aid_clean = aid.clone();
                let info = if readonly {
                    format!(
                        "当前：{aname} · 作者只读 · 资源 {asset_count} · {} KB",
                        asset_bytes / 1024
                    )
                } else {
                    format!(
                        "当前：{aname} · 资源 {asset_count} · {} KB",
                        asset_bytes / 1024
                    )
                };
                block = block.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .child(
                            div()
                                .flex_1()
                                .text_size(crate::ui::fs(11.))
                                .text_color(p.muted)
                                .child(info),
                        )
                        .child(btn("清理", "thb-clean", false).on_click(cx.listener(
                            move |this, _, _, cx| {
                                let declared: Vec<String> = this
                                    .prefs
                                    .theme_library()
                                    .active_spec()
                                    .map(|s| s.assets.iter().map(|a| a.path.clone()).collect())
                                    .unwrap_or_default();
                                let removed = AppState::cleanup_theme_assets(&aid_clean, &declared);
                                this.toast(format!("已清理 {removed} 个未声明资源文件"), cx);
                                cx.notify();
                            },
                        )))
                        .child(btn("编辑", "thb-edit", false).on_click(cx.listener(
                            |this, _, _, cx| {
                                if let Some(active) =
                                    this.prefs.theme_library().active_spec().cloned()
                                {
                                    if active.readonly {
                                        this.toast("主题为作者只读，不能编辑", cx);
                                        cx.notify();
                                        return;
                                    }
                                    this.ui.begin_theme_edit(&active.id, &active.to_json());
                                    cx.notify();
                                }
                            },
                        )))
                        .child(btn("复制", "thb-dup", false).on_click(cx.listener(
                            move |this, _, _, cx| {
                                let Some(active) =
                                    this.prefs.theme_library().active_spec().cloned()
                                else {
                                    return;
                                };
                                let mut copy = active;
                                copy.id = copy_id.clone();
                                copy.name = copy_name.clone();
                                copy.readonly = false;
                                let mode = this.prefs.theme_library().active_mode;
                                let lib = this.prefs.theme_library_mut();
                                let _ = lib.try_upsert(copy);
                                lib.activate(&copy_id, mode);
                                this.save();
                                this.toast("已复制自定义主题", cx);
                                cx.notify();
                            },
                        )))
                        .child(btn("删除", "thb-del", false).on_click(cx.listener(
                            move |this, _, _, cx| {
                                if this.prefs.theme_library().is_readonly(&aid) {
                                    this.toast("主题为作者只读，不能删除", cx);
                                    cx.notify();
                                    return;
                                }
                                if this.prefs.theme_library_mut().remove(&aid) {
                                    AppState::remove_theme_assets(&aid);
                                    this.save();
                                    this.toast("已删除自定义主题", cx);
                                    cx.notify();
                                }
                            },
                        ))),
                );
            }
            let schedule = lib.schedule.clone();
            let mix = lib.mix.clone();
            let active_id = lib.active_spec().map(|s| s.id.clone());
            let other_id = active_id.as_ref().and_then(|aid| {
                lib.themes
                    .iter()
                    .find(|t| &t.id != aid)
                    .map(|t| t.id.clone())
            });
            let status = match (&schedule, &mix) {
                (Some(s), Some(m)) => format!(
                    "{} · {} × {}",
                    if s.random {
                        "每日随机".to_string()
                    } else {
                        format!("{} / {}", s.light_at, s.dark_at)
                    },
                    m.base,
                    m.overlay
                ),
                (Some(s), None) => {
                    if s.random {
                        "每日随机".to_string()
                    } else {
                        format!("{} / {}", s.light_at, s.dark_at)
                    }
                }
                (None, Some(m)) => format!("{} × {}", m.base, m.overlay),
                (None, None) => String::new(),
            };
            let mut row = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .mt(px(6.))
                .child(
                    div()
                        .flex_1()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(status),
                )
                .child(btn("定时", "thb-sched", false).on_click(cx.listener(
                    |this, _, _, cx| {
                        let lib = this.prefs.theme_library_mut();
                        let is_timed = lib
                            .schedule
                            .as_ref()
                            .is_some_and(|s| !s.random);
                        if is_timed {
                            lib.clear_schedule();
                        } else {
                            let _ = lib.set_schedule(mt_core::theme::ThemeSchedule {
                                light_at: "07:00".into(),
                                dark_at: "19:00".into(),
                                random: false,
                            });
                        }
                        this.save();
                        cx.notify();
                    },
                )))
                .child(btn("随机", "thb-rand", false).on_click(cx.listener(
                    |this, _, _, cx| {
                        let lib = this.prefs.theme_library_mut();
                        let is_random = lib
                            .schedule
                            .as_ref()
                            .is_some_and(|s| s.random);
                        if is_random {
                            lib.clear_schedule();
                        } else {
                            let _ = lib.set_schedule(mt_core::theme::ThemeSchedule {
                                light_at: "07:00".into(),
                                dark_at: "19:00".into(),
                                random: true,
                            });
                        }
                        this.save();
                        cx.notify();
                    },
                )));
            if let (Some(active_id), Some(other_id)) = (active_id, other_id) {
                let mixing = mix.is_some();
                row = row.child(btn("混搭", "thb-mix", false).on_click(cx.listener(
                    move |this, _, _, cx| {
                        let lib = this.prefs.theme_library_mut();
                        if mixing {
                            lib.clear_mix();
                        } else if lib.set_mix(&active_id, &other_id) {
                            // 已设置
                        }
                        this.save();
                        cx.notify();
                    },
                )));
            }
            block = block.child(row);
            if !lib.bindings.is_empty() {
                let mut binds = div().flex().flex_col().gap(px(4.)).mt(px(4.));
                for (show, theme_id) in lib.bindings.clone() {
                    let theme_name = lib
                        .get(&theme_id)
                        .map(|s| s.name.clone())
                        .unwrap_or_else(|| theme_id.clone());
                    let show_id = show.clone();
                    binds = binds.child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .flex_1()
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child(format!("{show} → {theme_name}")),
                            )
                            .child(btn("解除", "thb-unbind", false).on_click(cx.listener(
                                move |this, _, _, cx| {
                                    this.prefs
                                        .theme_library_mut()
                                        .bind_show(&show_id, "");
                                    this.save();
                                    cx.notify();
                                },
                            ))),
                    );
                }
                block = block.child(binds);
            }
            let inventory = lib.asset_inventory();
            let declared_total = inventory.len();
            let unused_total = lib.unused_declared_assets().len();
            let mut disk_files = 0usize;
            let mut disk_bytes = 0u64;
            for t in &lib.themes {
                let (c, b) = AppState::theme_asset_stats(&t.id);
                disk_files += c;
                disk_bytes += b;
            }
            block = block.child(
                div()
                    .mt(px(6.))
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .child(section(p, "资源中心", ""))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .flex_1()
                                    .text_size(crate::ui::fs(11.))
                                    .text_color(p.muted)
                                    .child(format!(
                                        "{} 个主题 · 声明 {declared_total} 项 · 未引用 {unused_total} 项 · {disk_files} 个文件 / {} KB",
                                        lib.themes.len(),
                                        disk_bytes / 1024
                                    )),
                            )
                            .child(btn("清理未引用", "thb-res-clean", false).on_click(
                                cx.listener(|this, _, _, cx| {
                                    let (declared, files) = this.cleanup_theme_resources();
                                    this.save();
                                    this.toast(
                                        format!(
                                            "已移除 {declared} 项未引用声明，删除 {files} 个文件"
                                        ),
                                        cx,
                                    );
                                    cx.notify();
                                }),
                            )),
                    ),
            );
            custom_section = Some(block);
        }

        // ---- 自定义主题：结构化表单（直接编辑 schema 字段，不手写 CSS/HTML/JSON）----
        let editing_id = self.ui.theme_edit().id.clone();
        let editing_spec = self
            .prefs
            .theme_library()
            .active_spec()
            .filter(|s| !editing_id.is_empty() && s.id == editing_id)
            .cloned();
        let editor_error = self.ui.theme_edit().error.clone();
        let mut form = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "自定义主题", ""))
            .child(self.input_row(p, crate::form::Field::ThemeName, "名称", "", 300., cx));
        if let Some(spec) = editing_spec.clone() {
            let mut fields = div().flex().flex_col().w_full();
            if !editor_error.is_empty() {
                fields = fields.child(
                    div()
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.accent)
                        .child(editor_error.clone()),
                );
            }
            for (i, f) in mt_core::theme::THEME_EDIT_FIELDS.iter().enumerate() {
                fields = fields.child(self.input_row(
                    p,
                    crate::form::Field::ThemeField(i as u8),
                    f.label,
                    "",
                    420.,
                    cx,
                ));
            }
            let mode = if p.dark {
                mt_core::theme::ThemeMode::Dark
            } else {
                mt_core::theme::ThemeMode::Light
            };
            form = form.child(
                div()
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .py(px(10.))
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child(format!("编辑：{}（{}）", spec.name, spec.id)),
                    )
                    .child(fields)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .py(px(14.))
                            .child(btn("保存", "thb-edit-save", true).on_click(cx.listener(
                                move |this, _, _, cx| {
                                    let edit = this.ui.theme_edit().clone();
                                    let result = mt_core::theme::apply_edit(
                                        &edit.base_json,
                                        &edit.values,
                                    );
                                    let next = match result {
                                        Ok(json) => json,
                                        Err(e) => {
                                            this.ui.theme_edit_mut().error = e;
                                            cx.notify();
                                            return;
                                        }
                                    };
                                    let spec = match mt_core::theme::ThemeSpec::parse(&next) {
                                        Ok(s) => s,
                                        Err(e) => {
                                            this.ui.theme_edit_mut().error = e.to_string();
                                            cx.notify();
                                            return;
                                        }
                                    };
                                    if let Some(first) =
                                        spec.validate().into_iter().find(|i| i.is_error())
                                    {
                                        let field = if first.field.is_empty() {
                                            String::new()
                                        } else {
                                            format!("{}: ", first.field)
                                        };
                                        this.ui.theme_edit_mut().error =
                                            format!("{field}{}", first.message);
                                        cx.notify();
                                        return;
                                    }
                                    if spec.id != edit.id {
                                        this.ui.theme_edit_mut().error =
                                            format!("主题 id 不一致：{} / {}", edit.id, spec.id);
                                        cx.notify();
                                        return;
                                    }
                                    if this.prefs.theme_library().is_readonly(&edit.id) {
                                        this.ui.theme_edit_mut().error =
                                            "主题为作者只读，不能修改".into();
                                        cx.notify();
                                        return;
                                    }
                                    let id = spec.id.clone();
                                    if let Err(e) =
                                        this.prefs.theme_library_mut().try_upsert(spec)
                                    {
                                        this.ui.theme_edit_mut().error = e;
                                        cx.notify();
                                        return;
                                    }
                                    if this.prefs.theme_library().active == id {
                                        let _ = this.prefs.theme_library_mut().activate(&id, mode);
                                    }
                                    this.ui.theme_edit_mut().close();
                                    this.save();
                                    this.toast("已保存自定义主题", cx);
                                    cx.notify();
                                },
                            )))
                            .child(btn("修正对比度", "thb-edit-fix", false).on_click(
                                cx.listener(|this, _, _, cx| {
                                    let edit = this.ui.theme_edit().clone();
                                    let Ok(json) =
                                        mt_core::theme::apply_edit(&edit.base_json, &edit.values)
                                    else {
                                        this.ui.theme_edit_mut().error = "数值格式无效".into();
                                        cx.notify();
                                        return;
                                    };
                                    let Ok(mut spec) = mt_core::theme::ThemeSpec::parse(&json)
                                    else {
                                        this.ui.theme_edit_mut().error = "主题解析失败".into();
                                        cx.notify();
                                        return;
                                    };
                                    let fixes = spec.fix_contrast();
                                    if fixes.is_empty() {
                                        this.toast("对比度已达标", cx);
                                    } else {
                                        this.ui
                                            .begin_theme_edit(&edit.id, &spec.to_json());
                                        this.toast(
                                            format!("已修正 {} 项对比度", fixes.len()),
                                            cx,
                                        );
                                    }
                                    cx.notify();
                                }),
                            ))
                            .child(btn("取消编辑", "thb-edit-cancel", false).on_click(
                                cx.listener(|this, _, _, cx| {
                                    this.ui.theme_edit_mut().close();
                                    cx.notify();
                                }),
                            )),
                    ),
            );
        }
        let active_now = self.prefs.theme_library().active_spec().cloned();
        form = form
            .child(
                div()
                    .flex()
                    .flex_wrap()
                    .items_center()
                    .gap(px(8.))
                    .py(px(14.))
                    .child(btn("停用", "thb-off", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.prefs.theme_library_mut().deactivate();
                            this.ui.theme_edit_mut().close();
                            this.save();
                            this.toast("已停用自定义主题，回到内置主题", cx);
                            cx.notify();
                        },
                    )))
                    .child(btn("导入主题", "thb-in", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let Some(path) = pick_file(&["json"], "导入主题（theme.json）")
                            else {
                                return;
                            };
                            match crate::store::read_text_file(&path) {
                                Ok(text) => {
                                    if let Ok(spec) = mt_core::theme::ThemeSpec::parse(&text) {
                                        if let Some(first) =
                                            spec.validate().into_iter().find(|i| i.is_error())
                                        {
                                            let field = if first.field.is_empty() {
                                                String::new()
                                            } else {
                                                format!("{}: ", first.field)
                                            };
                                            this.toast(
                                                format!("主题校验失败：{field}{}", first.message),
                                                cx,
                                            );
                                        } else {
                                            let id = spec.id.clone();
                                            let name = spec.name.clone();
                                            if this.prefs.theme_library().is_readonly(&id) {
                                                this.toast("该主题为作者只读，不能覆盖", cx);
                                                cx.notify();
                                                return;
                                            }
                                            let assets_dir = path
                                                .parent()
                                                .unwrap_or_else(|| std::path::Path::new("."))
                                                .to_path_buf();
                                            if let Err(e) =
                                                this.import_theme_assets(&spec, &assets_dir)
                                            {
                                                this.toast(format!("主题导入失败：{e}"), cx);
                                                cx.notify();
                                                return;
                                            }
                                            let mode = if this.palette().dark {
                                                mt_core::theme::ThemeMode::Dark
                                            } else {
                                                mt_core::theme::ThemeMode::Light
                                            };
                                            if let Err(e) =
                                                this.prefs.theme_library_mut().try_upsert(spec)
                                            {
                                                this.toast(format!("主题导入失败：{e}"), cx);
                                                cx.notify();
                                                return;
                                            }
                                            let lib = this.prefs.theme_library_mut();
                                            lib.activate(&id, mode);
                                            this.save();
                                            this.toast(format!("已导入主题「{name}」"), cx);
                                        }
                                    } else {
                                        // 旧版 CSS/HTML 主题 JSON：转成正式主题对象迁入主题库。
                                        match serde_json::from_str::<serde_json::Value>(&text) {
                                            Ok(v) => {
                                                let get = |k: &str| {
                                                    v.get(k)
                                                        .and_then(|x| x.as_str())
                                                        .unwrap_or("")
                                                        .to_string()
                                                };
                                                let name = {
                                                    let n = get("name");
                                                    if n.trim().is_empty() {
                                                        "旧版主题".to_string()
                                                    } else {
                                                        n
                                                    }
                                                };
                                                let id = this.prefs.theme_library().unique_id(&name);
                                                let base = this.palette().to_theme_spec(&id, &name);
                                                let mut light = base
                                                    .light
                                                    .clone()
                                                    .or_else(|| base.dark.clone())
                                                    .unwrap_or_default();
                                                let mut dark = base
                                                    .dark
                                                    .clone()
                                                    .or_else(|| base.light.clone())
                                                    .unwrap_or_default();
                                                let css = get("css");
                                                let mobile = get("mobileCss");
                                                let style_css = if css.is_empty() {
                                                    mobile.as_str()
                                                } else {
                                                    css.as_str()
                                                };
                                                if !style_css.is_empty() {
                                                    light.overlay_legacy_css(style_css);
                                                    dark.overlay_legacy_css(style_css);
                                                }
                                                let mut spec = mt_core::theme::ThemeSpec::from_legacy(
                                                    &id, &name, light, dark, "",
                                                );
                                                spec.style = base.style;
                                                spec.layout = base.layout;
                                                let mode = if this.palette().dark {
                                                    mt_core::theme::ThemeMode::Dark
                                                } else {
                                                    mt_core::theme::ThemeMode::Light
                                                };
                                                let lib = this.prefs.theme_library_mut();
                                                lib.upsert(spec);
                                                lib.activate(&id, mode);
                                                this.save();
                                                this.toast("已导入旧版主题并迁入主题库", cx);
                                            }
                                            Err(e) => {
                                                this.toast(format!("主题文件解析失败：{e}"), cx);
                                            }
                                        }
                                    }
                                }
                                Err(e) => this.toast(format!("主题文件读取失败：{e}"), cx),
                            }
                            cx.notify();
                        },
                    )))
                    .child(btn("导入主题包", "thb-inb", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let Some(dir) = pick_dir("导入主题包目录（含 theme.json 与 assets/）")
                            else {
                                return;
                            };
                            let file = dir.join("theme.json");
                            let text = match crate::store::read_text_file(&file) {
                                Ok(t) => t,
                                Err(e) => {
                                    this.toast(format!("读取 theme.json 失败：{e}"), cx);
                                    cx.notify();
                                    return;
                                }
                            };
                            let spec = match mt_core::theme::ThemeSpec::parse(&text) {
                                Ok(s) => s,
                                Err(e) => {
                                    this.toast(format!("主题包解析失败：{e}"), cx);
                                    cx.notify();
                                    return;
                                }
                            };
                            if let Some(first) = spec.validate().into_iter().find(|i| i.is_error())
                            {
                                let field = if first.field.is_empty() {
                                    String::new()
                                } else {
                                    format!("{}: ", first.field)
                                };
                                this.toast(format!("主题包校验失败：{field}{}", first.message), cx);
                                cx.notify();
                                return;
                            }
                            let id = spec.id.clone();
                            let name = spec.name.clone();
                            if this.prefs.theme_library().is_readonly(&id) {
                                this.toast("该主题为作者只读，不能覆盖", cx);
                                cx.notify();
                                return;
                            }
                            if let Err(e) = this.import_theme_assets(&spec, &dir) {
                                this.toast(format!("主题包导入失败：{e}"), cx);
                                cx.notify();
                                return;
                            }
                            let mode = if this.palette().dark {
                                mt_core::theme::ThemeMode::Dark
                            } else {
                                mt_core::theme::ThemeMode::Light
                            };
                            if let Err(e) = this.prefs.theme_library_mut().try_upsert(spec) {
                                this.toast(format!("主题包导入失败：{e}"), cx);
                                cx.notify();
                                return;
                            }
                            let lib = this.prefs.theme_library_mut();
                            lib.activate(&id, mode);
                            this.save();
                            this.toast(format!("已导入主题包「{name}」"), cx);
                            cx.notify();
                        },
                    )))
                    .child(btn("导出主题包", "thb-outb", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let Some(spec) = this.prefs.theme_library().active_spec().cloned()
                            else {
                                this.toast("请先启用自定义主题再导出主题包", cx);
                                cx.notify();
                                return;
                            };
                            let Some(dir) = pick_dir("导出主题包到目录") else {
                                return;
                            };
                            if let Err(e) = this.export_theme_assets(&spec, &dir) {
                                this.toast(format!("主题包导出失败：{e}"), cx);
                                cx.notify();
                                return;
                            }
                            let manifest = serde_json::json!({
                                "schema": spec.schema,
                                "id": spec.id,
                                "name": spec.name,
                                "author": spec.author,
                                "theme": "theme.json",
                                "preview": "preview.png",
                                "assets": spec.assets,
                            });
                            let preview_path = dir.join("preview.png");
                            let preview_ok = crate::theme::raster::write_package_preview(
                                &spec,
                                &preview_path,
                                &|rel| {
                                    let p = AppState::theme_asset_dir(&spec.id).join(rel);
                                    p.is_file().then_some(p)
                                },
                            );
                            let write = crate::store::write_text_file(
                                &dir.join("theme.json"),
                                &spec.to_json(),
                            )
                            .and_then(|_| {
                                crate::store::write_text_file(
                                    &dir.join("manifest.json"),
                                    &serde_json::to_string_pretty(&manifest).unwrap_or_default(),
                                )
                            })
                            ;
                            match write {
                                Ok(()) => match preview_ok {
                                    Ok(()) => this.toast("主题包已导出", cx),
                                    Err(e) => this.toast(format!("主题包导出失败：{e}"), cx),
                                },
                                Err(e) => this.toast(format!("主题包导出失败：{e}"), cx),
                            }
                            cx.notify();
                        },
                    )))
                    .child(btn("导出主题", "thb-out", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let active_spec = this.prefs.theme_library().active_spec().cloned();
                            if let Some(spec) = active_spec {
                                let name = format!("{}.json", spec.id);
                                if let Some(path) = save_file("json", &name, "导出主题") {
                                    match crate::store::write_text_file(&path, &spec.to_json()) {
                                        Ok(()) => this.toast("主题已导出", cx),
                                        Err(e) => this.toast(format!("主题导出失败：{e}"), cx),
                                    }
                                }
                            } else {
                                let name = {
                                    let n = this.prefs.theme_name().trim();
                                    if n.is_empty() {
                                        "my-theme"
                                    } else {
                                        n
                                    }
                                };
                                let spec = this.palette().to_theme_spec("custom", name);
                                if let Some(path) =
                                    save_file("json", &format!("{name}.json"), "导出主题")
                                {
                                    match crate::store::write_text_file(&path, &spec.to_json()) {
                                        Ok(()) => this.toast("主题已导出", cx),
                                        Err(e) => this.toast(format!("主题导出失败：{e}"), cx),
                                    }
                                }
                            }
                        },
                    )))
                    .child(btn("复制配置", "thb-copy", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let body = if let Some(spec) =
                                this.prefs.theme_library().active_spec().cloned()
                            {
                                spec.to_json()
                            } else {
                                let name = {
                                    let n = this.prefs.theme_name().trim();
                                    if n.is_empty() {
                                        "自定义主题"
                                    } else {
                                        n
                                    }
                                };
                                this.palette().to_theme_spec("custom", name).to_json()
                            };
                            crate::app::copy_to_clipboard(&body);
                            this.toast("主题 JSON 已复制", cx);
                        },
                    )))
                    .child(btn("恢复默认", "thb-reset", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.prefs.theme_name_mut().clear();
                            this.prefs.css_override_mut().clear();
                            this.prefs.theme_mobile_mut().clear();
                            this.prefs.html_override_mut().clear();
                            this.prefs.region_json_mut().clear();
                            this.prefs.theme_library_mut().deactivate();
                            this.ui.theme_edit_mut().close();
                            this.save();
                            this.toast("已恢复默认主题配置", cx);
                            cx.notify();
                        },
                    ))),
            )
            .child(note(p, ""));
        let _ = (editing_spec, active_now);

        let archive_section = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "主题归档", ""))
            .child(self.input_row(
                p,
                crate::form::Field::ThemeArchivePassword,
                "密码",
                "",
                300.,
                cx,
            ))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .py(px(14.))
                    .child(btn("导出归档", "thb-arc-out", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let pwd = this.ui.theme_archive_password().trim().to_string();
                            let password = if pwd.is_empty() {
                                None
                            } else {
                                Some(pwd.as_str())
                            };
                            match this.export_library_archive(password, false) {
                                Ok((text, n)) => {
                                    if let Some(path) = save_file(
                                        "json",
                                        &format!("themes-{n}.archive.json"),
                                        "导出主题归档",
                                    ) {
                                        match crate::store::write_text_file(&path, &text) {
                                            Ok(()) => this.toast(
                                                format!("已导出 {n} 个主题到归档"),
                                                cx,
                                            ),
                                            Err(e) => this.toast(
                                                format!("主题归档写入失败：{e}"),
                                                cx,
                                            ),
                                        }
                                    }
                                }
                                Err(e) => this.toast(format!("主题归档导出失败：{e}"), cx),
                            }
                            cx.notify();
                        },
                    )))
                    .child(btn("导出只读归档", "thb-arc-out-ro", false).on_click(
                        cx.listener(|this, _, _, cx| {
                            let pwd = this.ui.theme_archive_password().trim().to_string();
                            let password = if pwd.is_empty() {
                                None
                            } else {
                                Some(pwd.as_str())
                            };
                            match this.export_library_archive(password, true) {
                                Ok((text, n)) => {
                                    let default_name = format!("themes-{n}.readonly.archive.json");
                                    if let Some(path) =
                                        save_file("json", &default_name, "导出只读主题归档")
                                    {
                                        match crate::store::write_text_file(&path, &text) {
                                            Ok(()) => this.toast(
                                                format!("已导出 {n} 个只读主题到归档"),
                                                cx,
                                            ),
                                            Err(e) => this.toast(
                                                format!("主题归档写入失败：{e}"),
                                                cx,
                                            ),
                                        }
                                    }
                                }
                                Err(e) => this.toast(format!("主题归档导出失败：{e}"), cx),
                            }
                            cx.notify();
                        }),
                    ))
                    .child(btn("导入归档", "thb-arc-in", false).on_click(cx.listener(
                        |this, _, _, cx| {
                            let Some(path) = pick_file(&["json"], "导入主题归档") else {
                                return;
                            };
                            let text = match crate::store::read_text_file(&path) {
                                Ok(t) => t,
                                Err(e) => {
                                    this.toast(format!("归档读取失败：{e}"), cx);
                                    cx.notify();
                                    return;
                                }
                            };
                            let pwd = this.ui.theme_archive_password().trim().to_string();
                            let password = if pwd.is_empty() {
                                None
                            } else {
                                Some(pwd.as_str())
                            };
                            match this.import_library_archive(&text, password) {
                                Ok((n, _)) => {
                                    this.save();
                                    this.toast(format!("已导入 {n} 个主题"), cx);
                                }
                                Err(e) => this.toast(format!("主题归档导入失败：{e}"), cx),
                            }
                            cx.notify();
                        },
                    ))),
            );

        let motion_row = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "动效", ""))
            .child(self.toggle_row(p, Togg::ReducedMotion, self.prefs.reduced_motion(), cx));

        let font_scale_label = format!("{:.0}%", self.prefs.font_scale() * 100.);
        let a11y_row = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "无障碍", ""))
            .child(self.toggle_row(p, Togg::HighContrast, self.prefs.high_contrast(), cx))
            .child(self.toggle_row(p, Togg::Eink, self.prefs.eink(), cx))
            .child(self.slider_row(p, Slide::FontScale, &font_scale_label, cx));

        let mut root = div().flex().flex_col().child(grid);
        if let Some(section) = custom_section {
            root = root.child(section);
        }
        root.child(archive_section)
            .child(a11y_row)
            .child(motion_row)
            .child(form)
    }
}
