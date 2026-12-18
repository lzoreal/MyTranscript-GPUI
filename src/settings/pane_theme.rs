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
                now_pack == Pack::None && now_kind == k,
                Some(k),
                None,
            ));
        }
        for pk in Pack::PACKS {
            cards.push((
                pk.label(),
                Some("竖栏档"),
                now_kind.palette().with_pack(pk),
                now_pack == pk,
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
                            .text_size(px(11.))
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
                            .text_size(px(8.5))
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
            .child(div().text_size(px(20.)).text_color(p.muted).child("＋"))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("存为自定义主题"),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                *this.ui.field_focus_mut() = Some(crate::form::Field::ThemeName);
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

        // ---- 自定义主题表单（官方 #themeForm 的字段顺序）----
        let mut chips = div().flex().items_center().gap(px(6.));
        for (id, key, label) in [
            ("base", "skel-base", "默认结构 base"),
            ("a", "skel-a", "变体 a"),
            ("b", "skel-b", "变体 b"),
            ("c", "skel-c", "变体 c"),
        ] {
            let on = self.prefs.skeleton() == id;
            chips = chips.child(
                ui::chip(self.rt.motion(), p, label, on)
                    .id(key)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.skeleton_mut() = id.to_string();
                        this.save();
                        cx.notify();
                    })),
            );
        }

        let motion = self.rt.motion().clone();
        let btn = |label: &'static str, key: &'static str, filled: bool| {
            ui::pill_button(&motion, p, label, filled)
                .id(key)
                .cursor_pointer()
        };

        let form = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "自定义主题", "桌面读「CSS 覆盖」＋「手机 CSS」；手机只读「手机 CSS」。"))
            .child(self.input_row(
                p,
                crate::form::Field::ThemeName,
                "主题名称",
                "存成网格卡片时用这个名字；留空自动编号",
                300.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Css,
                "CSS 覆盖",
                "桌面与手机共用；手机版式是独立骨架，建议把手机专用的写进下一格",
                800.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::ThemeMobile,
                "手机 CSS",
                "只作用于手机版；留空则沿用来源主题的手机层",
                800.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Html,
                "HTML 区块",
                "显示在首页顶部；给顶层元素加 data-zone=\"reader\" / \"player\" 可分别投到阅读页、手机播放页，不加标记仍进首页",
                800.,
                cx,
            ))
            .child(row(
                p,
                "结构（骨架）",
                "整块换掉区域；保存后会重载页面。",
                chips,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Region,
                "区域覆盖 JSON",
                "可空：shell / topbar / home / reader-top / dock",
                800.,
                cx,
            ))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .py(px(14.))
                    .child(btn("保存并应用", "thb-save", true).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.save();
                            this.toast("已保存并应用自定义主题", cx);
                        },
                    )))
                    .child(btn("停用", "thb-off", false).on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.css_override_mut().clear();
                        this.prefs.theme_mobile_mut().clear();
                        this.prefs.html_override_mut().clear();
                        this.prefs.region_json_mut().clear();
                        this.save();
                        this.toast("已停用自定义主题，回到内置主题", cx);
                        cx.notify();
                    })))
                    .child(btn("插入模板", "thb-tpl", false).on_click(cx.listener(|this, _, _, cx| {
                        *this.prefs.css_override_mut() =
                            ":root{\n  --accent:#8fb3ff;\n  --surface-1:#141821;\n}".to_string();
                        cx.notify();
                    })))
                    .child(btn("导入主题", "thb-in", false).on_click(cx.listener(|this, _, _, cx| {
                        if let Some(path) = pick_file(&["json"], "导入主题（theme.json）")
                            && let Ok(text) = std::fs::read_to_string(&path) {
                                match serde_json::from_str::<serde_json::Value>(&text) {
                                    Ok(v) => {
                                        let get = |k: &str| {
                                            v.get(k).and_then(|x| x.as_str()).unwrap_or("").to_string()
                                        };
                                        *this.prefs.theme_name_mut() = get("name");
                                        *this.prefs.css_override_mut() = v
                                            .get("css")
                                            .and_then(|x| x.as_str())
                                            .unwrap_or("")
                                            .to_string();
                                        *this.prefs.theme_mobile_mut() = v
                                            .get("mobileCss")
                                            .and_then(|x| x.as_str())
                                            .unwrap_or("")
                                            .to_string();
                                        *this.prefs.html_override_mut() = get("html");
                                        *this.prefs.region_json_mut() = get("region");
                                        let sk = get("skeleton");
                                        if !sk.is_empty() {
                                            *this.prefs.skeleton_mut() = sk;
                                        }
                                        this.save();
                                        this.toast("已导入主题并应用", cx);
                                    }
                                    Err(e) => {
                                        this.toast(format!("主题文件解析失败：{e}"), cx);
                                    }
                                }
                            }
                        cx.notify();
                    })))
                    .child(btn("导出主题", "thb-out", false).on_click(cx.listener(|this, _, _, cx| {
                        let payload = serde_json::json!({
                            "name": this.prefs.theme_name(),
                            "css": this.prefs.css_override(),
                            "mobileCss": this.prefs.theme_mobile(),
                            "html": this.prefs.html_override(),
                            "region": this.prefs.region_json(),
                            "skeleton": this.prefs.skeleton(),
                        });
                        let name = if this.prefs.theme_name().is_empty() {
                            "my-theme.json".to_string()
                        } else {
                            format!("{}.json", this.prefs.theme_name())
                        };
                        if let Some(path) = save_file("json", &name, "导出主题") {
                            let _ = std::fs::write(
                                &path,
                                serde_json::to_string_pretty(&payload).unwrap_or_default(),
                            );
                            this.toast("主题已导出", cx);
                        }
                    })))
                    .child(btn("复制配置", "thb-copy", false).on_click(cx.listener(|this, _, _, cx| {
                        let payload = serde_json::json!({
                            "name": this.prefs.theme_name(),
                            "css": this.prefs.css_override(),
                            "mobileCss": this.prefs.theme_mobile(),
                            "html": this.prefs.html_override(),
                            "region": this.prefs.region_json(),
                            "skeleton": this.prefs.skeleton(),
                        });
                        crate::app::copy_to_clipboard(&payload.to_string());
                        this.toast("配置 JSON 已复制", cx);
                    })))
                    .child(btn("恢复默认", "thb-reset", false).on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.theme_name_mut().clear();
                        this.prefs.css_override_mut().clear();
                        this.prefs.theme_mobile_mut().clear();
                        this.prefs.html_override_mut().clear();
                        this.prefs.region_json_mut().clear();
                        *this.prefs.skeleton_mut() = "base".to_string();
                        this.save();
                        this.toast("已恢复默认主题配置", cx);
                        cx.notify();
                    }))),
            )
            .child(note(
                p,
                "桌面读「CSS 覆盖」＋「手机 CSS」，手机只读「手机 CSS」（留空则用来源主题的手机层）。HTML 只接受静态标记：script / iframe / 内联事件会被移除。CSS 写坏导致界面不可读时，点「停用」即可立刻回到当前主题。",
            ));

        let motion_row = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(
                p,
                "动效",
                "等价 prefers-reduced-motion；环境变量 MYT_REDUCED_MOTION=1 仍可强制开启",
            ))
            .child(self.toggle_row(p, Togg::ReducedMotion, self.prefs.reduced_motion(), cx));

        div()
            .flex()
            .flex_col()
            .child(grid)
            .child(motion_row)
            .child(form)
    }
}
