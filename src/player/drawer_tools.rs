//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Animation, AnimationExt, AnyElement, BoxShadow, MouseButton, div, px};
impl AppState {
    /// 真壳「更多」浮层（`#dockSheet`）：`.docksheet` 固定贴右下角，
    /// 阅读页（`body.player-open`）`bottom: calc(104px + 10px); right: clamp(14px, 3vw, 44px)`，
    /// 其余页面 `bottom: calc(var(--bottom) + 8px); right: max(20px, calc((100vw - 1040px)/2 + 26px))`；
    /// 宽 `min(380px, 100vw - 28px)`、内距 `12px 15px 8px`、圆角 8。四段（前三段双列 tile，
    /// 最后一段是音量滑杆、实时识别药丸和可展开的快捷键提示）。
    pub(crate) fn tools_drawer(
        &mut self,
        p: &Palette,
        vw: f32,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        type Tile = (&'static str, &'static str, String);
        let sleep = self.sleep_tile_label();
        let mut play_tiles: Vec<Tile> = vec![
            ("info", "info", "剧集信息".into()),
            ("list", "list", "全部单集".into()),
        ];
        if self.module_on("chapters") {
            play_tiles.push(("chapters", "text", "本集章节".into()));
        }
        play_tiles.push(("sleep", "moon", sleep));
        play_tiles.push(("immersive", "headphones", "沉浸阅读".into()));

        let mut view_tiles: Vec<Tile> = vec![
            ("type", "sliders", "阅读排版".into()),
            ("theme", "sun", "外观与主题".into()),
            ("wallpaper", "panel", "壁纸模式".into()),
        ];
        if self.module_on("floatWindow") {
            view_tiles.push(("float", "drag", "悬浮窗".into()));
        }

        let mut learn_tiles: Vec<Tile> = Vec::new();
        if self.module_on("study") {
            learn_tiles.push(("study", "study", "AI 学英语".into()));
        }
        if self.module_on("exportShare") {
            learn_tiles.push(("export", "download", "导出字幕".into()));
            learn_tiles.push(("share", "share", "分享当前句".into()));
        }
        learn_tiles.push(("bookmark", "bookmark", "收藏句子".into()));
        if self.plugin_on("soundbite") {
            learn_tiles.push(("bite", "download", "裁 60 秒片段".into()));
        }

        let sections: Vec<(&str, Vec<Tile>)> = vec![
            ("播放", play_tiles),
            ("视图", view_tiles),
            ("学习与 AI", learn_tiles),
        ];

        let mut panel = div().flex().flex_col().gap(px(4.)).flex_shrink_0().child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .pb(px(6.))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(2.))
                        .child(div().text_size(px(13.)).text_color(p.ink).child("播放工具"))
                        .child(
                            div()
                                .text_size(px(9.5))
                                .text_color(p.muted)
                                .child("点击启用 · Esc 关闭"),
                        ),
                )
                .child(
                    div()
                        .id("tools-x")
                        .relative()
                        .size(px(30.))
                        .rounded(px(8.))
                        .border_1()
                        .border_color(p.line)
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            "tools-x",
                            gpui::Hsla::from(p.wash()),
                            px(8.),
                        ))
                        .tooltip(ui::tip("关闭播放工具（Esc）"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = None;
                            cx.notify();
                        }))
                        .child(icons::icon("x", 13., p.muted)),
                ),
        );

        for (sec, items) in sections {
            panel = panel.child(
                div()
                    .mt(px(10.))
                    .mb(px(4.))
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(ui::tracked(sec)),
            );
            let mut grid = div().flex().flex_wrap().gap(px(8.)).w_full();
            for (key, ico, label) in items {
                let active = match key {
                    "sleep" => {
                        self.prefs.sleep_episode()
                            || self.prefs.sleep_chapter()
                            || self.rt.sleep_until().is_some()
                    }
                    "immersive" => self.ui.immersive(),
                    _ => false,
                };
                let (fg, bd) = if active {
                    (p.accent_ink, p.accent.opacity(0.45))
                } else {
                    (p.muted, p.line)
                };
                let shown_label = if key == "sleep" {
                    if let Some(until) = self.rt.sleep_until() {
                        let mins = until
                            .saturating_duration_since(std::time::Instant::now())
                            .as_secs()
                            .div_ceil(60);
                        format!("睡眠 · 剩 {mins} 分")
                    } else if self.prefs.sleep_chapter() {
                        "睡眠 · 本章结束".to_string()
                    } else if self.prefs.sleep_episode() {
                        "睡眠 · 本集结束".to_string()
                    } else {
                        label.to_string()
                    }
                } else {
                    label.to_string()
                };
                let tip_text = if key == "sleep" {
                    "选择睡眠定时（15 / 30 / 45 / 60 分钟、本章结束或本集结束）".to_string()
                } else {
                    label.to_string()
                };
                let hover_key = format!("tool-{key}");
                grid = grid.child(
                    div()
                        .id(format!("tool-{key}"))
                        .relative()
                        .w(px(171.))
                        .h(px(35.))
                        .px(px(10.))
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(if active {
                            gpui::Hsla::from(bd)
                        } else {
                            self.rt.motion().hover_color(hover_key.clone(), bd, p.muted)
                        })
                        .when(active, |d| d.bg(p.accent.opacity(0.08)))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .text_size(px(11.5))
                        .text_color(fg)
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            hover_key,
                            gpui::Hsla::from(p.wash()),
                            p.r(8.),
                        ))
                        .child(icons::icon(
                            ico,
                            13.,
                            if active { p.accent_ink } else { p.muted },
                        ))
                        .child(shown_label)
                        .tooltip(ui::tip(tip_text.as_str()))
                        // down 也停在自己的节点上：只靠面板根 stop 时，click 的落点会被算到
                        // 面板那一层，tile 的 on_click 收不到（第一版就栽在这）
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|_, _, _, cx| cx.stop_propagation()),
                        )
                        .on_click(cx.listener(move |this, _, window, cx| {
                            this.tools_action(key, window, cx);
                        })),
                );
            }
            panel = panel.child(grid);
        }

        // ---- 声音与识别（真壳 `.dsgroup` 最后一段：两行 + 快捷键折叠提示）----
        panel = panel.child(
            div()
                .mt(px(10.))
                .mb(px(4.))
                .text_size(px(9.5))
                .text_color(p.muted)
                .child(ui::tracked("声音与识别")),
        );
        let muted = self.rt.muted();
        let pct = self.rt.volume().clamp(0., 1.);
        let mut steps = div()
            .absolute()
            .left_0()
            .top_0()
            .size_full()
            .flex()
            .items_center();
        for i in 0..=20 {
            let frac = i as f32 / 20.;
            steps = steps.child(
                div()
                    .id(format!("vol-step-{i}"))
                    .flex_1()
                    .h_full()
                    .cursor_pointer()
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|_, _, _, cx| cx.stop_propagation()),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_volume(frac);
                        cx.notify();
                    })),
            );
        }
        let vol_track = div()
            .relative()
            .w(px(112.))
            .h(px(16.))
            .flex()
            .items_center()
            .child(
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .h(px(3.))
                    .rounded_full()
                    .bg(p.track),
            )
            .child(
                div()
                    .absolute()
                    .left_0()
                    .h(px(3.))
                    .w(px(112. * pct))
                    .rounded_full()
                    .bg(if muted { p.dim } else { p.accent_ink }),
            )
            .child(
                div()
                    .absolute()
                    .left(px((112. * pct - 5.).clamp(0., 102.)))
                    .size(px(10.))
                    .rounded_full()
                    .bg(if muted { p.muted } else { p.accent_ink }),
            )
            .child(steps);
        let mute_btn = div()
            .id("tool-mute")
            .size(px(27.))
            .rounded_full()
            .border_1()
            .border_color(if muted {
                p.status().opacity(0.45)
            } else {
                p.line2
            })
            .flex()
            .items_center()
            .justify_center()
            .cursor_pointer()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.toggle_mute(cx)))
            .child(icons::icon(
                "speaker",
                12.,
                if muted { p.status() } else { p.muted },
            ));
        let vol_row = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .py(px(11.))
            .border_b_1()
            .border_color(p.line2)
            .child(div().text_size(px(11.5)).text_color(p.muted).child("音量"))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(mute_btn)
                    .child(vol_track)
                    .child(
                        div()
                            .min_w(px(36.))
                            .text_size(px(9.5))
                            .font_family("Consolas")
                            .text_color(p.muted)
                            .child(format!("{:.0}%", pct * 100.)),
                    ),
            );
        let live_on = self.rt.live_on();
        let live_row = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .py(px(11.))
            .border_b_1()
            .border_color(p.line2)
            .child(
                div()
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("实时识别"),
            )
            .child(
                div()
                    .id("tool-live")
                    .tooltip(ui::tip(
                        "本机实时识别当前播放：每约 5 秒识别一批，只在本次会话显示，不写回文字稿；再点停止",
                    ))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .px(px(12.))
                    .py(px(7.))
                    .rounded_full()
                    .border_1()
                    .border_color(if live_on {
                        p.accent.opacity(0.55)
                    } else {
                        p.line2
                    })
                    .when(live_on, |d| d.bg(p.accent.opacity(0.08)))
                    .text_size(px(11.5))
                    .text_color(if live_on { p.accent_ink } else { p.muted })
                    .cursor_pointer()
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|_, _, _, cx| cx.stop_propagation()),
                    )
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.live_toggle(cx);
                    }))
                    .child(icons::icon(
                        "waves",
                        11.5,
                        if live_on { p.accent_ink } else { p.muted },
                    ))
                    .child("实时识别"),
            );
        panel = panel.child(vol_row);
        // 真壳 `body.mod-off-liveAsr #liveBtn, #liveBar{display:none}`：模块关了整行隐藏
        if self.module_on("liveAsr") {
            panel = panel.child(live_row);
        }

        // 快捷键提示（真壳 `<details class="dshint-wrap">`，默认折叠）
        let hint_open = self.ui.tools_hint_open();
        let subs = self.prefs.subtitles_on();
        let study = self.module_on("study");
        let hint = format!(
            "空格 播放/暂停 · {}{}{}{} · Esc 关闭面板",
            if subs { "↑↓ 逐句 · " } else { "" },
            "←→ −15/+30",
            if subs { " · / 搜本集" } else { "" },
            if study { " · S AI 学英语" } else { "" }
        );
        let mut hint_wrap = div()
            .mt(px(4.))
            .pt(px(9.))
            .border_t_1()
            .border_color(p.line2)
            .child(
                div()
                    .id("tools-hint")
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .cursor_pointer()
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|_, _, _, cx| cx.stop_propagation()),
                    )
                    .on_click(cx.listener(|this, _, _, cx| {
                        let v = !this.ui.tools_hint_open();
                        *this.ui.tools_hint_open_mut() = v;
                        cx.notify();
                    }))
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.accent_ink)
                            .child("⌘"),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .font_family("Consolas")
                            .text_color(p.muted)
                            .child("快捷键"),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .font_family("Consolas")
                            .text_color(p.dim)
                            .child(if hint_open { "收起" } else { "展开" }),
                    ),
            );
        if hint_open {
            hint_wrap = hint_wrap.child(
                div()
                    .mt(px(7.))
                    .text_size(px(9.5))
                    .font_family("Consolas")
                    .line_height(px(16.))
                    .text_color(p.dim)
                    .child(hint),
            );
        }
        panel = panel.child(hint_wrap);

        // 真壳 `.docksheet`：阅读页（字幕页）贴右下角，`bottom:104px+10px; right:clamp(14px,3vw,44px)`；
        // 其余页面 `bottom:var(--bottom)+8px; right:max(20px, calc((100vw - 1040px)/2 + 26px))`。
        let on_reader = self.ui.page() == crate::app::Page::Reader;
        let right = if on_reader {
            (vw * 0.03).clamp(14., 44.)
        } else {
            20.0_f32.max((vw - 1040.) / 2. + 26.)
        };
        let bottom = if on_reader { 114. } else { 144. };
        let w = 380.0_f32.min((vw - 28.).max(240.));
        let max_h = (self.ui.page_h() - bottom - 24.).max(220.);
        let ghost = self.ui.sheet_ghost();
        div()
            .id("tools-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _ev: &gpui::MouseDownEvent, _, cx| {
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                }),
            )
            .child(
                div()
                    .absolute()
                    .bottom(px(bottom))
                    .right(px(right))
                    .w(px(w))
                    .child(
                        div()
                            .id("tools-sheet")
                            .w_full()
                            .max_h(px(max_h))
                            .px(px(15.))
                            .pt(px(12.))
                            .rounded(p.r(8.))
                            // Folia 的 `--panel` 只有 4% 白，浮层不能直接用它；真壳 `.docksheet` 是
                            // `linear-gradient(var(--menu1), var(--menu2))` 的实底菜单，这里给近黑色实底。
                            .bg(p.overlay_bg())
                            .border_1()
                            .border_color(p.hair())
                            .shadow(vec![
                                BoxShadow::new(px(0.), px(18.), p.shadow().into())
                                    .blur_radius(px(48.)),
                            ])
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .id("tools-scroll")
                                    .flex_1()
                                    .min_h_0()
                                    .overflow_y_scroll()
                                    .child(panel),
                            )
                            .child(
                                // 600 逻辑高视口里面板通常装不下全部工具；给常驻滚动提示，避免底部章节标题
                                // 像被裁掉一样悄悄漏一截。
                                div()
                                    .flex_none()
                                    .mt(px(6.))
                                    .pt(px(6.))
                                    .border_t_1()
                                    .border_color(p.hair())
                                    .flex()
                                    .justify_center()
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .child("上下滚动查看全部工具"),
                            )
                            .on_mouse_down(
                                MouseButton::Left,
                                cx.listener(|_, _ev: &gpui::MouseDownEvent, _, cx| {
                                    cx.stop_propagation();
                                }),
                            )
                            // 真壳 #dockSheet 带 `.anim-sheet`：translateY 8px → 0 + 淡入，180ms
                            // cubic-bezier(.16,1,.3,1)（ease_out_quint 逼近）。
                            .with_animation(
                                ("tools-sheet-in", self.ui.sheet_gen()),
                                Animation::new(crate::motion::anim_dur(if ghost {
                                    1
                                } else {
                                    180
                                }))
                                .with_easing(gpui::ease_out_quint()),
                                move |el, t| {
                                    if ghost {
                                        el.opacity(1.0)
                                    } else {
                                        el.opacity(t).relative().top(px(8.0 * (1.0 - t)))
                                    }
                                },
                            ),
                    ),
            )
            .into_any_element()
    }

    /// 沉浸阅读左下角的封面缩略图（真壳 `#frameBtn.coverframe`）：点它退出沉浸。
    /// 尺寸 `clamp(64px, 6.2vw, 96px)`，padding 6，accent 42% 描边，hover 右上角浮 `⤢`。
    pub(crate) fn coverframe_layer(
        &self,
        p: &Palette,
        vw: f32,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        let Some(ep) = self.current_episode().cloned() else {
            return div().into_any_element();
        };
        let size = (vw * 0.062).clamp(64., 96.);
        let inner = size - 12.;
        let hover = self.rt.motion().hovered("coverframe");
        div()
            .id("coverframe")
            .absolute()
            .left(px(24.))
            .bottom(px(22.))
            .size(px(size))
            .p(px(6.))
            .rounded(px(8.))
            .border_1()
            .border_color(p.accent.opacity(if hover { 0.85 } else { 0.42 }))
            .bg(p.panel.opacity(0.72))
            .shadow(vec![
                BoxShadow::new(px(0.), px(20.), p.shadow().into()).blur_radius(px(46.)),
            ])
            .cursor_pointer()
            .child(self.rt.motion().hover_probe("coverframe", "coverframe"))
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                inner,
                &ep.slug,
                1.,
            ))
            .when(hover, |d| {
                d.child(
                    div()
                        .absolute()
                        .right(px(2.))
                        .top(px(-14.))
                        .text_size(px(11.5))
                        .font_family("Consolas")
                        .text_color(p.accent2)
                        .child("⤢"),
                )
            })
            .on_click(cx.listener(|this, _, _, cx| this.set_immersive(false, cx)))
            .into_any_element()
    }

    pub(crate) fn tools_action(
        &mut self,
        key: &'static str,
        window: &mut gpui::Window,
        cx: &mut gpui::Context<Self>,
    ) {
        match key {
            "info" => {
                *self.ui.sheet_mut() = None;
                *self.ui.page_mut() = crate::app::Page::Episode;
            }
            "list" => *self.ui.sheet_mut() = Some(Sheet::Queue),
            "chapters" => *self.ui.sheet_mut() = Some(Sheet::Chapters),
            "sleep" => {
                // 不再盲循环：打开时长选择面板（打开即看见当前档位/剩余分钟）
                *self.ui.sheet_mut() = Some(Sheet::Sleep);
            }
            "immersive" => {
                // 真壳 `#immersiveBtn` → `setImmersive(!state.immersive)`：全屏专注阅读
                let on = !self.ui.immersive();
                self.set_immersive(on, cx);
                return;
            }
            "type" => {
                *self.ui.sheet_mut() = Some(Sheet::Type);
            }
            "theme" => {
                // 真壳 `#themeBtn` → 在当前明暗之间切换，不跳设置页
                *self.ui.sheet_mut() = None;
                self.toggle_light_dark(cx);
                return;
            }
            "wallpaper" => {
                // 真壳 `#wallpaperBtn`：全屏壁纸模式（只留字幕、暂停和退出），与主题包无关
                *self.ui.sheet_mut() = None;
                self.wallpaper_toggle(window, cx);
                return;
            }
            "float" => {
                // 真壳 `#floatBtn` → `invoke('open_mini')`：344×132 置顶迷你窗
                *self.ui.sheet_mut() = None;
                self.toggle_float(cx);
            }
            "export" => {
                // 真壳 `#exportSubBtn`：先弹格式选择（SRT / VTT / 纯文本），不直接落盘
                *self.ui.sheet_mut() = Some(Sheet::ExportSub);
                cx.notify();
                return;
            }
            "study" => {
                // 真壳 `#studyBtn` → `openStudySheet()`：先收抽屉，再开 430 宽浮层
                *self.ui.sheet_mut() = None;
                self.study_open(None, cx);
            }
            "share" => {
                *self.ui.sheet_mut() = None;
                self.share_cue_card(cx);
            }
            "bite" => {
                *self.ui.sheet_mut() = None;
                self.bite_cut(cx);
                return;
            }
            "bookmark" => {
                let Some(ep) = self.current_episode().cloned() else {
                    self.toast("还没有在播的单集", cx);
                    return;
                };
                let t = self.library.elapsed() as f64;
                let text = self
                    .rt
                    .doc()
                    .as_ref()
                    .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t))
                    .map(|c| c.en.trim().to_string())
                    .unwrap_or_default();
                if text.is_empty() {
                    self.toast("这一句还没有文字稿", cx);
                    return;
                }
                self.library.cue_favs_mut().push(crate::store::CueFav {
                    show: ep.show.clone(),
                    ep: ep.title.clone(),
                    text,
                });
                *self.ui.sheet_mut() = None;
                self.save();
                self.toast("这一句已收藏（收藏页可看）", cx);
            }
            _ => {}
        }
        cx.notify();
    }
}
