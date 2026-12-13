//! 播放器覆盖层、底部浮层、单集页。

use gpui::prelude::*;
use gpui::{AnyElement, BoxShadow, Context, Div, IntoElement, MouseButton, Window, div, px, rgba};

use crate::app::{AppState, Page, Sheet, short};
use crate::data::{clock, duration_label};
use crate::icons;
use crate::pages::MONO;
use crate::theme::Palette;
use crate::ui::{self};

impl AppState {
    /// 全屏播放器：封面 + 八枚芯片 + 可点的进度线 + 运输键 + 文字稿条。
    pub fn player_overlay(
        &mut self,
        p: &Palette,
        _window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().absolute().top_0().left_0().size_full().bg(p.bg);
        };
        if self.library.live {
            return self.live_overlay(p, cx);
        }
        let duration = ep.seconds.max(1) as f32;
        let ratio = (self.library.elapsed / duration).clamp(0., 1.);
        let _fav = self.library.favorites.contains(&ep.id);
        let _got = self.library.downloaded.contains(&ep.id);
        let _sleeping = self.prefs.sleep_min > 0;
        let buffering = self
            .rt
            .audio
            .shared
            .loading
            .load(std::sync::atomic::Ordering::Relaxed);

        // 真壳 `#pv-cover`：贴底的一条播放器（不是整页卡片）。
        // 结构：进度线一行（两端时间） → 信息行（60 封面 + 标题/来源 + 控件）。
        let mut segments = div()
            .flex()
            .items_center()
            .flex_grow(1.)
            .flex_basis(px(0.))
            .h(px(14.));
        for k in 0..20 {
            let target = (k as f32 + 0.5) / 20.;
            segments = segments.child(
                div()
                    .id(("seg", k as usize))
                    .flex_1()
                    .h(px(3.))
                    .when(k == 0, |el| el.rounded_l(px(2.)))
                    .when(k == 19, |el| el.rounded_r(px(2.)))
                    .bg(if target <= ratio + 0.001 {
                        p.ink
                    } else {
                        p.line2
                    })
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let d = this
                            .current_episode()
                            .map(|e| e.seconds.max(1) as f32)
                            .unwrap_or(1.);
                        this.set_elapsed(target * d);
                        cx.notify();
                    })),
            );
        }

        // 控件：−15 / 播放 / +30 / 分隔 / 1.0× / 逐词 / EN / 摘录 / ⋯
        let transport = div()
            .flex()
            .items_center()
            .gap(px(18.))
            .child(
                // 真壳 `#pv-cover` 顺序：‹ / −15″ / 播放 / +30″ / › / 分隔 / 逐词 / 1× / EN / 摘录 / ⋯
                div()
                    .id("pv-prev")
                    .size(px(26.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .hover(|s| s.opacity(0.75))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prev_episode();
                        cx.notify();
                    }))
                    .child(icons::icon("chevron_left", 16., p.muted)),
            )
            .child(
                ui::skip_btn(p, "pv-back15", "−15″").on_click(cx.listener(|this, _, _, cx| {
                    this.skip_by(-15.);
                    cx.notify();
                })),
            )
            .child({
                let (btn_bg, btn_fg) = if p.kind == crate::theme::Kind::Console {
                    (p.accent, p.bg)
                } else {
                    (p.ink, p.bg)
                };
                div()
                    .id("pv-play")
                    .size(px(44.))
                    .rounded(if p.sharp { px(0.) } else { px(999.) })
                    .bg(btn_bg)
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .hover(|s| s.bg(p.accent2))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.toggle_play();
                        cx.notify();
                    }))
                    .child(icons::icon(
                        if self.library.playing {
                            "pause"
                        } else {
                            "play"
                        },
                        18.,
                        btn_fg,
                    ))
            })
            .child(
                ui::skip_btn(p, "pv-fwd30", "+30″").on_click(cx.listener(|this, _, _, cx| {
                    this.library.elapsed += 30.;
                    cx.notify();
                })),
            )
            .child(
                div()
                    .id("pv-next")
                    .size(px(26.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .hover(|s| s.opacity(0.75))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.next_episode();
                        cx.notify();
                    }))
                    .child(icons::icon("chevron_right", 16., p.muted)),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .pl(px(12.))
                    .border_l_1()
                    .border_color(p.hair())
                    .child(
                        // 真壳 dockModeBtn：不是「双语」，是「逐词/逐句」高亮粒度切换，
                        // 标签跟着模式变，切到逐句时按钮点亮（aria-pressed=true → .on）。
                        ui::mini_chip_on(
                            p,
                            "pv-words",
                            if self.prefs.word_mode {
                                "逐词"
                            } else {
                                "逐句"
                            },
                            !self.prefs.word_mode,
                        )
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.word_mode = !this.prefs.word_mode;
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child({
                        // 真壳 dockRateBtn：点一下在 DOCK_RATES 里循环，没有弹层。
                        let label = if (self.prefs.speed - self.prefs.speed.round()).abs() < 0.01 {
                            format!("{}×", self.prefs.speed.round() as i32)
                        } else {
                            format!("{}×", self.prefs.speed)
                        };
                        ui::mini_chip(p, "pv-speed", &label).on_click(cx.listener(
                            |this, _, _, cx| {
                                const RATES: [f32; 6] = [1., 1.25, 1.5, 1.75, 2., 0.75];
                                let at = RATES
                                    .iter()
                                    .position(|r| (this.prefs.speed - r).abs() < 0.01);
                                this.prefs.speed =
                                    RATES[(at.map(|i| i + 1).unwrap_or(0)) % RATES.len()];
                                this.save();
                                cx.notify();
                            },
                        ))
                    })
                    .child({
                        let label = if self.prefs.bilingual {
                            "双语".to_string()
                        } else if self.prefs.lang == "zh" {
                            "中文".to_string()
                        } else {
                            "EN".to_string()
                        };
                        ui::mini_chip_on(p, "pv-lang", &label, self.prefs.bilingual).on_click(
                            cx.listener(|this, _, _, cx| {
                                this.prefs.bilingual = !this.prefs.bilingual;
                                this.save();
                                cx.notify();
                            }),
                        )
                    })
                    .child(
                        ui::mini_chip_icon(p, "pv-excerpt", "bookmark", "摘录").on_click(
                            cx.listener(|this, _, _, cx| {
                                this.share_cue_card(cx);
                                cx.notify();
                            }),
                        ),
                    )
                    .child(
                        div()
                            .id("pv-more")
                            .size(px(26.))
                            .rounded(px(4.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .hover(|s| s.border_color(p.ink))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.page = Page::Episode;
                                cx.notify();
                            }))
                            .child(icons::icon("more", 13., p.muted)),
                    ),
            );

        let dock = div()
            .w_full()
            .flex()
            .flex_col()
            .bg(if p.kind == crate::theme::Kind::Console {
                rgba(0x0e0f11ff)
            } else {
                p.bg
            })
            .border_t_1()
            .border_color(p.hair())
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(24.))
                    .px(px(18.))
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.))
                            .text_color(p.muted)
                            .child(clock(self.library.elapsed)),
                    )
                    .child(segments)
                    .child(
                        div()
                            .font_family(MONO)
                            .text_size(px(10.))
                            .text_color(p.muted)
                            .when(buffering && self.library.playing, |el| {
                                el.child(ui::tracked(" · 缓冲中"))
                            })
                            .child(clock(duration - self.library.elapsed)),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(16.))
                    .px(px(18.))
                    .pb(px(8.))
                    .child(ui::cover(ui::initial_of(&ep.show), 56., &ep.slug, 2.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family("Segoe UI")
                                    .text_size(px(15.))
                                    .font_weight(gpui::FontWeight::BOLD)
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(
                                        div()
                                            .flex()
                                            .items_center()
                                            .gap(px(8.))
                                            .child(ui::tracked(&format!(
                                                "{} · {}",
                                                ep.show.to_uppercase(),
                                                ep.date
                                            )))
                                            .child(
                                                div()
                                                    .text_size(px(9.5))
                                                    .text_color(p.accent2)
                                                    .child("词级"),
                                            ),
                                    ),
                            ),
                    )
                    .child(div().flex_shrink_0().child(transport)),
            );

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col()
            .child(div().flex_1())
            .child(dock)
    }

    /// 电台直播时的播放器：没有进度条，只有台标、台名和暂停/收起。
    fn live_overlay(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        const NAMES: [&str; 3] = ["BBC World Service", "NPR News Now", "Radio Swiss Classic"];
        const METAS: [&str; 3] = [
            "伦敦 · 全球新闻",
            "华盛顿 · 每小时新闻",
            "巴塞尔 · 古典音乐",
        ];
        let i = self.prefs.station.unwrap_or(0).min(2);

        let top = div()
            .flex()
            .w_full()
            .items_center()
            .justify_between()
            .h(px(64.))
            .px(px(28.))
            .border_b_1()
            .border_color(p.hair())
            .child(
                div()
                    .id("live-back")
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .hover(|s| s.text_color(p.ink))
                    .child(icons::icon("chevron_left", 13., p.muted))
                    .child("电台")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.player_open = false;
                        this.ui.page = Page::Radio;
                        cx.notify();
                    })),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(7.))
                    .child(icons::icon("waves", 12., p.accent2))
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked("NOW PLAYING")),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(6.))
                    .child(div().size(px(6.)).rounded_full().bg(p.accent2))
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.accent2)
                            .child(ui::tracked("LIVE")),
                    ),
            );

        // 电平条跟着播放状态动：每 250ms 重绘一次，相位来自已播秒数
        let phase = (self.library.elapsed * 4.) as usize;
        let mut eq = div().flex().items_end().gap(px(3.)).h(px(34.));
        for b in 0..28 {
            let h = 6. + ((b * 37 + phase * 11) % 26) as f32;
            eq = eq.child(
                div()
                    .w(px(3.))
                    .h(px(h))
                    .rounded_full()
                    .bg(if b % 4 == 0 { p.accent } else { p.line })
                    .opacity(if self.library.playing { 1. } else { 0.4 }),
            );
        }

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col()
            .bg(p.bg)
            .child(top)
            .child(
                div()
                    .flex_1()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(22.))
                    .child(ui::cover(&NAMES[i][..1], 200., NAMES[i], 78.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .items_center()
                            .gap(px(9.))
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.accent2)
                                    .child(ui::tracked("ON AIR · 直播")),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(34.))
                                    .child(NAMES[i]),
                            )
                            .child(div().text_size(px(12.)).text_color(p.muted).child(METAS[i])),
                    )
                    .child(eq)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(14.))
                            .child(
                                div()
                                    .id("live-play")
                                    .size(px(62.))
                                    .rounded_full()
                                    .bg(p.ink)
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .hover(|s| s.bg(p.accent))
                                    .child(icons::icon(
                                        if self.library.playing {
                                            "pause"
                                        } else {
                                            "play"
                                        },
                                        24.,
                                        p.bg,
                                    ))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.toggle_play();
                                        cx.notify();
                                    })),
                            )
                            .child(
                                ui::pill_button(p, "收起播放器", false)
                                    .id("live-close")
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.ui.player_open = false;
                                        cx.notify();
                                    })),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child("直播流没有进度；音量、睡眠定时与播客共用一套。"),
                    ),
            )
    }

    /// 真壳「更多」抽屉：右上角 386 宽，播放 / 视图 / 学习与 AI / 声音与识别 四段双列。
    fn tools_drawer(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
        let sections: [(&str, &[(&str, &str)]); 4] = [
            (
                "播放",
                &[
                    ("info", "剧集信息"),
                    ("list", "全部单集"),
                    ("text", "本集章节"),
                    ("moon", "睡眠"),
                    ("headphones", "沉浸阅读"),
                ],
            ),
            (
                "视图",
                &[
                    ("sliders", "阅读排版"),
                    ("sun", "外观与主题"),
                    ("panel", "壁纸模式"),
                    ("drag", "悬浮窗"),
                ],
            ),
            (
                "学习与 AI",
                &[
                    ("download", "导出字幕"),
                    ("share", "分享当前句"),
                    ("bookmark", "收藏句子"),
                ],
            ),
            (
                "声音与识别",
                &[
                    ("speaker", "音量上限"),
                    ("waves", "实时识别"),
                    ("globe", "自动翻译"),
                ],
            ),
        ];

        let mut panel = div().flex().flex_col().gap(px(4.)).child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .pb(px(6.))
                .child(
                    div()
                        .flex()
                        .items_end()
                        .gap(px(8.))
                        .child(div().text_size(px(13.)).text_color(p.ink).child("更多"))
                        .child(
                            div()
                                .text_size(px(9.5))
                                .text_color(p.muted)
                                .child("播放工具"),
                        ),
                )
                .child(
                    div()
                        .id("tools-x")
                        .size(px(22.))
                        .rounded_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = None;
                            cx.notify();
                        }))
                        .child(icons::icon("x", 11., p.muted)),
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
            for (ico, label) in items {
                grid = grid.child(
                    div()
                        .id(format!("tool-{}", label))
                        .w(px(171.))
                        .h(px(35.))
                        .px(px(10.))
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(p.line)
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .text_size(px(11.5))
                        .text_color(p.ink)
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()).border_color(p.muted))
                        .child(icons::icon(ico, 13., p.muted))
                        .child(*label)
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.tools_action(label, cx);
                        })),
                );
            }
            panel = panel.child(grid);
        }

        div()
            .id("tools-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            )
            .child(
                div()
                    .absolute()
                    .top(px(56.))
                    .right(px(24.))
                    .w(px(386.))
                    .p(px(16.))
                    .rounded(p.r(14.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.hair())
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(18.), p.shadow().into()).blur_radius(px(48.)),
                    ])
                    .flex()
                    .flex_col()
                    .child(panel)
                    .on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {})),
            )
            .into_any_element()
    }

    /// 真壳 `#chapterSheet`：右上角浮层（不是居中弹窗）。几何照 `.chapter-sheet`：
    /// fixed → 这里用 absolute；top 58 / right clamp(12px,2vw,26px)（1120 下 22.4）/ width 300 /
    /// max-height 540 / 圆角 8（播控台被覆盖成 0）/ 1px `--line` / `--panel` 底 / 0 30px 60px -30px 阴影。
    fn chapters_popover(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
        let list = self.chapters();
        let mut body = div()
            .flex()
            .flex_col()
            .py(px(6.))
            .px(px(4.))
            .overflow_hidden()
            .max_h(px(480.));
        if list.is_empty() {
            body = body.child(
                div()
                    .px(px(12.))
                    .py(px(14.))
                    .text_size(px(12.5))
                    .line_height(px(21.25))
                    .text_color(p.muted)
                    .child("该集没有章节信息。")
                    .child(div().child("带章节的节目会从 feed 自动读取。")),
            );
        } else {
            let now = self.library.elapsed;
            for (i, (at, name)) in list.iter().enumerate() {
                let at = *at;
                let name = name.clone();
                let on = {
                    let next = list.get(i + 1).map(|(t, _)| *t).unwrap_or(f32::MAX);
                    now >= at && now < next
                };
                body = body.child(
                    div()
                        .id(("cs-item", i))
                        .flex()
                        .items_baseline()
                        .gap(px(8.))
                        .px(px(9.))
                        .py(px(7.))
                        .rounded(p.r(8.))
                        .cursor_pointer()
                        .when(on, |d| d.bg(rgba(0xd8a33c26)))
                        .hover(|s| s.bg(p.wash()))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.set_elapsed(at);
                            this.ui.sheet = None;
                            this.ui.player_open = true;
                            cx.notify();
                        }))
                        .child(
                            div()
                                .min_w(px(42.))
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .text_color(p.accent2)
                                .child(clock(at)),
                        )
                        .child(
                            div()
                                .flex_1()
                                .min_w(px(0.))
                                .text_size(px(12.5))
                                .line_height(px(18.75))
                                .overflow_hidden()
                                .child(name),
                        ),
                );
            }
        }

        let status = if list.is_empty() {
            "无章节".to_string()
        } else {
            list.iter()
                .rev()
                .find(|(t, _)| self.library.elapsed >= *t)
                .map(|(_, n)| n.clone())
                .unwrap_or_else(|| "—".to_string())
        };

        div()
            .id("chapter-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            )
            .child(
                div()
                    .absolute()
                    .top(px(58.))
                    .right(px(22.4))
                    .w(px(300.))
                    .max_h(px(540.))
                    .flex()
                    .flex_col()
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .shadow(vec![
                        BoxShadow::new(px(0.), px(30.), rgba(0x000000cc).into())
                            .blur_radius(px(60.)),
                    ])
                    .on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {}))
                    .child(
                        // header：padding 11/14、底边 1px、章节 mono 11、状态 accent2 600 11、X 24
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .px(px(14.))
                            .py(px(11.))
                            .border_b_1()
                            .border_color(p.line)
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child("章节"),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .text_size(px(11.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.accent2)
                                    .overflow_hidden()
                                    .child(status),
                            )
                            .child(
                                div()
                                    .id("chapter-x")
                                    .size(px(24.))
                                    .rounded(p.r(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .hover(|s| s.bg(p.wash()))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.ui.sheet = None;
                                        cx.notify();
                                    }))
                                    .child(icons::icon("x", 14., p.muted)),
                            ),
                    )
                    .child(body),
            )
            .into_any_element()
    }

    /// 真壳 `#drawer`（剧集栏）：右侧整高抽屉 368×700，`padding 20/20/16`，
    /// 抬头是衬线红字 `EPISODES` + `n / n` + 关闭；下面「节目」选择行、搜索框、集列表。
    fn episodes_drawer(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
        let eps = self.library.episodes.clone();
        let total = eps.len();
        let cur_id = self
            .current_episode()
            .map(|e| e.id.clone())
            .unwrap_or_default();
        let show_name = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "全部节目".into());

        let mut rows = div()
            .flex()
            .flex_col()
            .flex_1()
            .min_h(px(0.))
            .overflow_hidden();
        for (i, ep) in eps.iter().enumerate() {
            let id = ep.id.clone();
            let on = id == cur_id;
            rows = rows.child(
                div()
                    .id(("epd", i))
                    .relative()
                    .flex()
                    .items_start()
                    .gap(px(6.))
                    .px(px(10.))
                    .py(px(10.))
                    .rounded(p.r(3.))
                    .cursor_pointer()
                    .when(on, |d| d.bg(rgba(0xd8a33c12)))
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(pos) = this.library.episodes.iter().position(|e| e.id == id) {
                            this.play_index(pos, cx);
                        }
                        this.ui.sheet = None;
                        cx.notify();
                    }))
                    .when(on, |d| {
                        d.child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .top(px(4.))
                                .bottom(px(4.))
                                .w(px(3.))
                                .bg(p.accent),
                        )
                    })
                    .child(ui::cover(ui::initial_of(&ep.show), 44., &ep.slug, 0.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    // 真壳写的是集号（#269 = 最新一集），不是内部 id
                                    .child(format!("#{}", total.saturating_sub(i))),
                            )
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(14.))
                                    .line_height(px(19.))
                                    .text_color(if on { p.ink } else { p.soft })
                                    .overflow_hidden()
                                    .child(short(&ep.title, 66)),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child({
                                        let d = ep
                                            .date
                                            .replace('月', "/")
                                            .replace('日', "")
                                            .replace("年", "/");
                                        if d.len() <= 5 {
                                            format!("2026/{}", d)
                                        } else {
                                            d
                                        }
                                    }),
                            ),
                    ),
            );
        }

        div()
            .id("drawer-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(368.))
                    .px(px(20.))
                    .pt(px(20.))
                    .pb(px(16.))
                    .bg(p.panel)
                    .border_l_1()
                    .border_color(p.line)
                    .shadow(vec![
                        BoxShadow::new(px(-18.), px(0.), rgba(0x000000b3).into())
                            .blur_radius(px(48.)),
                    ])
                    .flex()
                    .flex_col()
                    .on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {}))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .flex_1()
                                    .font_family(p.font())
                                    .font_weight(gpui::FontWeight::BOLD)
                                    .text_size(px(22.))
                                    .text_color(p.accent2)
                                    .child("EPISODES"),
                            )
                            .child(
                                div()
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(format!("{total} / {total}")),
                            )
                            .child(
                                div()
                                    .id("drawer-x")
                                    .size(px(26.))
                                    .rounded(p.r(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .hover(|s| s.bg(p.wash()))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.ui.sheet = None;
                                        cx.notify();
                                    }))
                                    .child(icons::icon("x", 14., p.muted)),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(14.))
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .w(px(28.))
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child("节目"),
                            )
                            .child(
                                div()
                                    .flex_1()
                                    .h(px(32.))
                                    .px(px(10.))
                                    .flex()
                                    .items_center()
                                    .justify_between()
                                    .rounded(p.r(6.))
                                    .border_1()
                                    .border_color(p.line)
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .text_color(p.ink)
                                            .overflow_hidden()
                                            .child(short(&show_name, 30)),
                                    )
                                    .child(icons::icon("chevron_down", 11., p.muted)),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(10.))
                            .h(px(32.))
                            .px(px(10.))
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .child(icons::icon("search", 12., p.dim))
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .text_color(p.dim)
                                    .child("搜索集号或标题…"),
                            ),
                    )
                    .child(
                        div()
                            .mt(px(8.))
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h(px(0.))
                            .overflow_hidden()
                            .child(rows),
                    ),
            )
            .into_any_element()
    }

    fn tools_action(&mut self, label: &'static str, cx: &mut gpui::Context<Self>) {
        match label {
            "剧集信息" => {
                self.ui.sheet = None;
                self.ui.page = crate::app::Page::Episode;
            }
            "全部单集" => self.ui.sheet = Some(Sheet::Queue),
            "本集章节" => self.ui.sheet = Some(Sheet::Chapters),
            "睡眠" => {
                self.ui.sheet = None;
                self.sleep_cycle(cx);
            }
            "沉浸阅读" => {
                self.ui.sheet = None;
                self.ui.player_open = false;
                self.ui.page = crate::app::Page::Reader;
            }
            "阅读排版" => {
                self.ui.sheet = Some(Sheet::Type);
            }
            "外观与主题" => {
                self.ui.sheet = None;
                self.ui.page = crate::app::Page::Settings;
                self.ui.set_sec = 8;
            }
            "壁纸模式" => {
                // 真壳切的是海报墙那套壁纸外观；我们落在同一个包上并保存
                self.prefs.pack = crate::theme::Pack::FoliaPoster;
                self.ui.sheet = None;
                self.save();
                self.toast("已切到海报墙（壁纸模式）", cx);
            }
            "悬浮窗" => {
                // 真壳 `#floatBtn` → `invoke('open_mini')`：344×132 置顶迷你窗
                self.ui.sheet = None;
                self.toggle_float(cx);
            }
            "导出字幕" => {
                self.ui.sheet = None;
                self.share_action(1, cx);
                return;
            }
            "分享当前句" => {
                self.ui.sheet = None;
                self.share_cue_card(cx);
            }
            "收藏句子" => {
                let Some(ep) = self.current_episode().cloned() else {
                    self.toast("还没有在播的单集", cx);
                    return;
                };
                let t = self.library.elapsed as f64;
                let text = self
                    .rt
                    .doc
                    .as_ref()
                    .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t))
                    .map(|c| c.en.trim().to_string())
                    .unwrap_or_default();
                if text.is_empty() {
                    self.toast("这一句还没有文字稿", cx);
                    return;
                }
                self.library
                    .cue_favs
                    .push((ep.show.clone(), ep.title.clone(), text));
                self.ui.sheet = None;
                self.save();
                self.toast("这一句已收藏（收藏页可看）", cx);
            }
            "音量上限" => {
                self.ui.sheet = None;
                self.ui.page = crate::app::Page::Settings;
                self.ui.set_sec = 0;
            }
            "实时识别" | "自动翻译" => {
                self.ui.sheet = None;
                self.ui.page = crate::app::Page::Settings;
                self.ui.set_sec = 1;
            }
            _ => {}
        }
        cx.notify();
    }

    /// 真壳 `#typeSheet`「阅读排版」：320×462，贴在窗口右下（x=777/y=125 @1120），
    /// 不是居中模态。顺序：阅读排版 / 字幕语言 / 按句拆分 / 阅读宽度 / 字号 /
    /// 行距 / 段间距 / 字间距 / 未读文字 / 实验数据。
    fn typesheet(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
        // 面板贴右下：top 125 / right 23 / 320×462（相对窗口，不按 1120 基准算 -- 窗口一变就错位）
        let track_w = 320. - 32.;
        let mut panel = div()
            .absolute()
            .top(px(125.))
            .right(px(23.))
            .w(px(320.))
            .h(px(462.))
            .flex()
            .flex_col()
            .pt(px(14.))
            .px(px(16.))
            .pb(px(6.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line2)
            .rounded(px(if p.sharp { 0. } else { 2. }));
        if !p.sharp {
            panel = panel.shadow(vec![
                BoxShadow::new(px(0.), px(12.), p.shadow().into()).blur_radius(px(34.)),
            ]);
        }
        // 头部：小字眉标 + 重置 + ✕
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .pb(px(9.))
                .mb(px(12.))
                .border_b_1()
                .border_color(p.line2)
                .child(
                    div()
                        .flex_1()
                        .text_size(px(11.))
                        .font_weight(gpui::FontWeight::MEDIUM)
                        .text_color(p.muted)
                        .child(ui::tracked("阅读排版")),
                )
                .child(
                    div()
                        .id("ts-reset")
                        .px(px(7.))
                        .py(px(4.))
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.text_color(p.ink))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.reader_scale = 100.;
                            this.prefs.reader_lh = 1.78;
                            this.prefs.reader_w = 780.;
                            this.prefs.reader_gap = 4.;
                            this.prefs.reader_ls = 0.06;
                            this.prefs.reader_pending = 42.;
                            this.save();
                            cx.notify();
                        }))
                        .child("重置"),
                )
                .child(
                    div()
                        .id("ts-close")
                        .size(px(22.))
                        .rounded_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = None;
                            cx.notify();
                        }))
                        .child(icons::icon("x", 11., p.muted)),
                ),
        );
        // 字幕语言：EN / 中文 / 双语（等宽分段，贴右）
        let lang = self.prefs.lang.clone();
        let mut seg = div()
            .flex()
            .h(px(31.))
            .rounded(px(if p.sharp { 0. } else { 4. }))
            .border_1()
            .border_color(p.line)
            .overflow_hidden();
        for (i, (v, label)) in [("en", "EN"), ("zh", "中文"), ("both", "双语")]
            .iter()
            .enumerate()
        {
            let v = v.to_string();
            let on = lang == v;
            seg = seg.child(
                div()
                    .id(format!("ts-lang-{i}"))
                    .h_full()
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .text_size(px(11.5))
                    .text_color(if on { p.ink } else { p.muted })
                    .when(on, |d| d.bg(p.accent.opacity(0.16)))
                    .when(i > 0, |d| d.border_l_1().border_color(p.line))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.lang = v.clone();
                        this.prefs.bilingual = this.prefs.lang != "en";
                        this.save();
                        cx.notify();
                    }))
                    .child(label.to_string()),
            );
        }
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .h(px(31.))
                .gap(px(8.))
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(p.ink)
                        .child("字幕语言"),
                )
                .child(div().flex_1())
                .child(seg),
        );
        // 按句拆分 · AntennaPod
        let rd_seg = self.prefs.rd_segment;
        panel = panel.child(
            div()
                .flex()
                .items_center()
                .h(px(20.))
                .mt(px(12.))
                .mb(px(0.))
                .child(
                    div()
                        .flex_1()
                        .text_size(px(12.5))
                        .text_color(p.ink)
                        .child("按句拆分 · AntennaPod"),
                )
                .child(
                    ui::switch(p, rd_seg)
                        .id("ts-seg")
                        .cursor_pointer()
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.rd_segment = !this.prefs.rd_segment;
                            this.save();
                            cx.notify();
                        })),
                ),
        );

        // 六个滑杆：标签 + 右值 + 2px 轨道 + 16px 圆钮（整条按格可点）
        let rows: Vec<(&'static str, String, f32, f32, f32)> = vec![
            (
                "阅读宽度",
                format!("{} px", self.prefs.reader_w.round() as i32),
                (self.prefs.reader_w - 560.) / 540.,
                560.,
                1100.,
            ),
            (
                "字号",
                format!("{}%", self.prefs.reader_scale.round() as i32),
                (self.prefs.reader_scale - 85.) / 55.,
                85.,
                140.,
            ),
            (
                "行距",
                format!("{:.2}", self.prefs.reader_lh),
                (self.prefs.reader_lh - 1.4) / 0.8,
                1.4,
                2.2,
            ),
            (
                "段间距",
                format!("{} px", self.prefs.reader_gap.round() as i32),
                self.prefs.reader_gap / 32.,
                0.,
                32.,
            ),
            (
                "字间距",
                format!("{:.2} px", self.prefs.reader_ls),
                self.prefs.reader_ls / 2.,
                0.,
                2.,
            ),
            (
                "未读文字",
                format!("{}%", self.prefs.reader_pending.round() as i32),
                (self.prefs.reader_pending - 15.) / 65.,
                15.,
                80.,
            ),
        ];
        for (idx, (label, text, frac, lo, hi)) in rows.iter().enumerate() {
            let label = *label;
            let text = text.clone();
            let frac = frac.clamp(0., 1.);
            let lo = *lo;
            let hi = *hi;
            let cells = 40usize;
            let mut bar = div().flex().h_full().w_full();
            for c in 0..cells {
                let v = lo + (hi - lo) * (c as f32 / (cells - 1) as f32);
                bar = bar.child(
                    div()
                        .id(("ts-cell", idx * 100 + c))
                        .flex_1()
                        .h_full()
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            match idx {
                                0 => this.prefs.reader_w = v.round(),
                                1 => this.prefs.reader_scale = v.round(),
                                2 => this.prefs.reader_lh = (v * 50.).round() / 50.,
                                3 => this.prefs.reader_gap = v.round(),
                                4 => this.prefs.reader_ls = (v * 50.).round() / 50.,
                                _ => this.prefs.reader_pending = v.round(),
                            }
                            this.save();
                            cx.notify();
                        })),
                );
            }
            panel = panel.child(
                div()
                    .flex()
                    .flex_col()
                    .mt(px(if idx == 0 { 19. } else { 8. }))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .h(px(15.))
                            .child(
                                div()
                                    .flex_1()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .child(label),
                            )
                            .child(
                                div()
                                    .text_size(px(11.))
                                    .font_family("Consolas")
                                    .text_color(p.muted)
                                    .child(text),
                            ),
                    )
                    .child(
                        div()
                            .relative()
                            .h(px(14.))
                            .w(px(track_w))
                            .mt(px(2.))
                            .child(
                                div()
                                    .absolute()
                                    .left_0()
                                    .right_0()
                                    .top(px(6.))
                                    .h(px(2.))
                                    .bg(p.line2),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .left_0()
                                    .top(px(6.))
                                    .h(px(2.))
                                    .w(gpui::relative(frac))
                                    .bg(p.accent),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .top(px(0.))
                                    .left(gpui::relative(frac))
                                    .ml(px(-7.))
                                    .size(px(14.))
                                    .rounded_full()
                                    .bg(p.accent)
                                    .border_1()
                                    .border_color(p.panel),
                            )
                            .child(bar),
                    ),
            );
        }
        // 实验数据：两个文本按钮 + 说明（真壳里导入按钮在本地音频时才可用，这里给同样的可见结构）
        panel = panel
            .child(
                div()
                    .mt(px(6.))
                    .flex()
                    .items_center()
                    .h(px(22.))
                    .child(
                        div()
                            .flex_1()
                            .text_size(px(12.5))
                            .text_color(p.ink)
                            .child("实验数据"),
                    )
                    .child(
                        div()
                            .id("ts-import")
                            .px(px(6.))
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .hover(|s| s.text_color(p.ink))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toast("可从本地文件页导入 VTT / JSON 文字稿", cx);
                            }))
                            .child("导入 JSON / VTT…"),
                    )
                    .child(
                        div()
                            .px(px(6.))
                            .text_size(px(11.5))
                            .text_color(p.dim)
                            .child("还原"),
                    ),
            )
            .child(
                div()
                    .mt(px(2.))
                    .text_size(px(11.5))
                    .line_height(px(17.8))
                    .text_color(p.muted)
                    .child("timings sidecar、实验包 JSON，或本地 .vtt；也可直接拖进正文。"),
            );
        div()
            .absolute()
            .inset_0()
            .child(div().absolute().inset_0().on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            ))
            .child(panel)
            .into_any_element()
    }

    pub fn sheet_overlay(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(kind) = self.ui.sheet else {
            return div().into_any_element();
        };
        // 真壳的「更多」不是居中弹层，而是右上角抽屉（四段 11 项）
        if kind == Sheet::Tools {
            return self.tools_drawer(p, cx);
        }
        if kind == Sheet::Chapters {
            return self.chapters_popover(p, cx);
        }
        if kind == Sheet::Queue {
            return self.episodes_drawer(p, cx);
        }
        if kind == Sheet::Type {
            return self.typesheet(p, cx);
        }
        let (title, tail) = match kind {
            Sheet::Chapters => {
                let n = self.chapters().len();
                (
                    "章节",
                    if n == 0 {
                        String::new()
                    } else {
                        format!("{n} 段")
                    },
                )
            }
            Sheet::Queue => ("播放队列", "按顺序播".to_string()),
            Sheet::Speed => ("倍速", "1.0× 默认".to_string()),
            Sheet::Downloads => ("下载管理", "离线可用".to_string()),
            Sheet::AddRss => ("添加 RSS", "订阅源 URL".to_string()),
            Sheet::AddPlaylist => (
                "加入播放列表",
                format!("{} 个列表", self.library.playlists.len()),
            ),
            Sheet::NoteShow => ("关联节目", "只列已订阅".to_string()),
            Sheet::RadioQ => ("搜索电台", "radio-browser · 目录检索".to_string()),
            Sheet::AddStation => ("添加直播流", "自建电台".to_string()),
            Sheet::Type => ("阅读排版", String::new()),
            Sheet::Builtin => {
                let n = self.library.catalog.shows.len();
                let on = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .filter(|s| self.library.subscribed.contains(&s.slug))
                    .count();
                let _ = (on, n);
                ("导入内置源", String::new())
            }
            Sheet::Intensive => {
                let k = self
                    .current_episode()
                    .map(|e| e.id.clone())
                    .unwrap_or_default();
                let n = self
                    .library
                    .intensive
                    .get(&k)
                    .map(|v| v.iter().filter(|b| **b).count())
                    .unwrap_or(0);
                ("精听四步", format!("{n}/4"))
            }
            Sheet::Tools => ("更多", "播放工具".to_string()),
            Sheet::Type => ("阅读排版", String::new()),
            Sheet::Type => ("阅读排版", String::new()),
        };

        let mut body = div()
            .flex()
            .flex_col()
            .gap(px(6.))
            .mt(px(10.))
            .min_h(px(120.));

        match kind {
            Sheet::AddPlaylist => {
                let lists = self.library.playlists.clone();
                if lists.is_empty() {
                    body = body.child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("还没有列表：下面填个名字就是第一个。"),
                    );
                }
                for (i, l) in lists.iter().enumerate() {
                    let name = l.name.clone();
                    let n = l.items.len();
                    body = body.child(
                        div()
                            .id(("pl-pick", i))
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(36.))
                            .px(px(10.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line2)
                            .cursor_pointer()
                            .hover(|s| s.border_color(p.accent))
                            .child(
                                div()
                                    .text_size(px(11.5))
                                    .text_color(p.ink)
                                    .child(format!("{}（{}）", name, n)),
                            )
                            .child(icons::icon("plus", 12., p.muted))
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_add(Some(i), cx))),
                    );
                }
                let input = self.input_row(
                    p,
                    crate::form::Field::PlaylistName,
                    "新列表名",
                    "或新建：例如「通勤」「睡前」",
                    300.,
                    cx,
                );
                body = body.child(input).child(
                    div().flex().justify_end().mt(px(6.)).child(
                        ui::pill_button(p, "加入", true)
                            .id("pl-go")
                            .on_click(cx.listener(|this, _, _, cx| this.pl_confirm(0, cx))),
                    ),
                );
            }
            Sheet::Chapters => {
                let chapters = self.chapters();
                for (i, (at, name)) in chapters.iter().enumerate() {
                    let at = *at;
                    let name = name.clone();
                    body = body.child(
                        div()
                            .id(("chap", i))
                            .flex()
                            .items_center()
                            .gap(px(12.))
                            .h(px(40.))
                            .px(px(6.))
                            .rounded(p.r(6.))
                            .cursor_pointer()
                            .hover(|s| s.bg(p.wash()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.set_elapsed(at);
                                this.ui.sheet = None;
                                this.ui.player_open = true;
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
                            ),
                    );
                }
            }
            Sheet::Queue => {
                let queue = self.library.queue.clone();
                let current = self.library.current;
                for (i, ep) in queue.iter().enumerate() {
                    let id = ep.id.clone();
                    body = body.child(
                        div()
                            .id(format!("sq-{}", id))
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .h(px(44.))
                            .px(px(4.))
                            .rounded(p.r(6.))
                            .cursor_pointer()
                            .when(i == current, |el| el.bg(p.wash()))
                            .hover(|s| s.bg(p.wash()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.current = i;
                                this.set_elapsed(0.);
                                this.set_playing(true);
                                this.ui.sheet = None;
                                cx.notify();
                            }))
                            .child(ui::cover(ui::initial_of(&ep.show), 28., &ep.slug, 3.))
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_w_0()
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .font_family(p.font())
                                            .child(short(&ep.title, 38)),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(9.))
                                            .text_color(p.muted)
                                            .child(ep.show.clone()),
                                    ),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(if i == current { p.accent } else { p.muted })
                                    .child(if i == current { "正在播" } else { "待播" }),
                            ),
                    );
                }
            }
            Sheet::Type => {}
            Sheet::Speed => {
                let row = div().flex().items_center().gap(px(8.)).flex_wrap();
                let mut row = row;
                for s in [0.8f32, 1.0, 1.25, 1.5, 2.0] {
                    let on = (self.prefs.speed - s).abs() < 0.01;
                    row = row.child(
                        ui::chip(p, &format!("{:.2}×", s).replace("1.00×", "1.0×"), on)
                            .id(("ss", (s * 100.) as usize))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.prefs.speed = s;
                                this.ui.sheet = None;
                                this.toast(format!("倍速 {:.2}×", s), cx);
                            })),
                    );
                }
                body = body.child(row).child(
                    div()
                        .mt(px(8.))
                        .text_size(px(10.))
                        .text_color(p.muted)
                        .child("倍速同时作用在进度推进与剩余时间上。"),
                );
            }
            Sheet::Downloads => {
                let eps = self
                    .library
                    .episodes
                    .iter()
                    .take(3)
                    .cloned()
                    .collect::<Vec<_>>();
                for (_i, ep) in eps.iter().enumerate() {
                    let done = self.library.downloaded.contains(&ep.id);
                    body = body.child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .h(px(44.))
                            .child(ui::cover(ui::initial_of(&ep.show), 28., &ep.slug, 3.))
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_w_0()
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .font_family(p.font())
                                            .child(short(&ep.title, 34)),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(9.))
                                            .text_color(p.muted)
                                            .child(duration_label(ep.seconds)),
                                    ),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(if done { p.accent } else { p.muted })
                                    .child(if done { "已下载" } else { "排队中" }),
                            ),
                    );
                }
            }
            Sheet::AddRss => {
                // 真输入框：手输 feed 地址 → 后台拉 XML → 解析成订阅（带封面与最近单集）
                let waiting = self.rt.feed_waiting.clone();
                let input = self.input_row(
                    p,
                    crate::form::Field::FeedUrl,
                    "RSS 地址",
                    "粘贴 feed 的 xml 地址，订阅会真的去拉一次",
                    500.,
                    cx,
                );
                let action =
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .child(
                            div()
                                .text_size(px(10.5))
                                .text_color(if waiting.is_some() {
                                    p.accent2
                                } else {
                                    p.muted
                                })
                                .child(match waiting {
                                    Some(u) => format!("正在读取 {}", short(&u, 46)),
                                    None => {
                                        "支持 RSS 2.0 / Atom；opml 请在播客库整包导入。".to_string()
                                    }
                                }),
                        )
                        .child(ui::pill_button(p, "订阅", true).id("feed-go").on_click(
                            cx.listener(|this, _, _, cx| {
                                let url = this.ui.feed_url.trim().to_string();
                                this.subscribe_feed(url, cx);
                            }),
                        ));
                body = body.child(input).child(div().mt(px(4.)).child(action));
            }
            Sheet::Builtin => {
                // 官方 `.sheet` 里的内置源清单：每行封面 + 名称 + 集数，右侧「导入 / 已订阅」，
                // 点一下真的并入/移出订阅（与库页同一份 subscribed 集合）。
                let shows: Vec<crate::data::Show> = self.library.catalog.shows.clone();
                let subs = self.library.subscribed.clone();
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
                for show in shows {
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
                            .child(ui::cover(ui::initial_of(&show.name), 34., &show.slug, 0.))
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
                                                show.categories
                                                    .first()
                                                    .cloned()
                                                    .unwrap_or_default()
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
                                        if this.library.subscribed.contains(&slug) {
                                            this.library.subscribed.remove(&slug);
                                            this.toast(
                                                format!("已移出订阅：{}", short(&slug, 24)),
                                                cx,
                                            );
                                        } else {
                                            this.library.subscribed.insert(slug.clone());
                                            let _ = feed;
                                            this.toast(format!("已订阅：{}", short(&slug, 24)), cx);
                                        }
                                        this.save();
                                        cx.notify();
                                    })),
                            ),
                    );
                }
                let all = self.library.catalog.shows.len() as i32;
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
                    .child(ui::pill_button(p, "全部导入", true).id("bi-all").on_click(
                        cx.listener(move |this, _, _, cx| {
                            this.library.subscribed = this
                                .library
                                .catalog
                                .shows
                                .iter()
                                .map(|s| s.slug.clone())
                                .collect();
                            this.save();
                            this.toast(format!("已订阅全部 {all} 档内置源"), cx);
                        }),
                    ));
                if all_on {
                    body = body
                        .child(
                            div().py(px(34.)).flex().justify_center().child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.muted)
                                    .child("所有内置源都已订阅。"),
                            ),
                        )
                        .child(
                            div().flex().justify_end().pt(px(22.)).child(
                                ui::pill_button(p, "关闭", false).id("bi-close").on_click(
                                    cx.listener(|this, _, _, cx| {
                                        this.ui.sheet = None;
                                        cx.notify();
                                    }),
                                ),
                            ),
                        );
                } else {
                    body = body.child(list).child(footer);
                }
            }
            // 电台搜索：真检索（radio-browser /stations/search?name=）
            Sheet::RadioQ => {
                let input = self.input_row(
                    p,
                    crate::form::Field::RadioQ,
                    "关键词",
                    "台名、城市或风格，例如 BBC、jazz",
                    500.,
                    cx,
                );
                let go = ui::pill_button(p, "搜索", true)
                    .id("rq-go")
                    .on_click(cx.listener(|this, _, _, cx| {
                        let q = this.library.radio_q.trim().to_string();
                        if q.is_empty() {
                            this.toast("先输入要搜的台名或关键词", cx);
                            return;
                        }
                        let url = crate::feed::radio_search_url(&q);
                        this.radio_load(format!("q:{q}"), url, cx);
                        this.ui.radio_tab = 5;
                        this.ui.sheet = None;
                        cx.notify();
                    }));
                body = body.child(input).child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .mt(px(6.))
                        .child(
                            div()
                                .text_size(px(10.5))
                                .text_color(p.muted)
                                .child("检索的是 radio-browser 的公开目录，不需要 key。"),
                        )
                        .child(go),
                );
            }
            // 自建电台：一条流地址就能播（mp3 / aac / ogg）
            Sheet::AddStation => {
                let input = self.input_row(
                    p,
                    crate::form::Field::StUrl,
                    "流地址",
                    "https 直播流（mp3 / aac / ogg），保存后出现在「我的电台」",
                    500.,
                    cx,
                );
                let save = ui::pill_button(p, "保存", true)
                    .id("st-save")
                    .on_click(cx.listener(|this, _, _, cx| {
                        let url = this.ui.st_url.trim().to_string();
                        if !url.starts_with("http") {
                            this.toast("流地址要以 http(s):// 开头", cx);
                            return;
                        }
                        let name = url
                            .split("://")
                            .nth(1)
                            .unwrap_or(&url)
                            .split('/')
                            .next()
                            .unwrap_or("自建电台")
                            .to_string();
                        this.library.my_stations.push(crate::feed::Station {
                            name: name.clone(),
                            url: url.clone(),
                            ..Default::default()
                        });
                        this.ui.st_url.clear();
                        this.save();
                        this.ui.sheet = None;
                        this.ui.radio_tab = 4;
                        this.toast(format!("已添加 {name}"), cx);
                        cx.notify();
                    }));
                body = body
                    .child(input)
                    .child(div().mt(px(6.)).flex().justify_end().child(save));
            }
            // 笔记「关联节目」：不关联 + 已订阅节目（点一下填回表单）
            Sheet::NoteShow => {
                let mut rows = div().flex().flex_col().gap(px(2.));
                rows = rows.child(
                    div()
                        .id("ns-none")
                        .h(px(32.))
                        .px(px(8.))
                        .rounded(p.r(6.))
                        .flex()
                        .items_center()
                        .cursor_pointer()
                        .hover(|el| el.bg(p.wash()))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child("不关联节目")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.note_show.clear();
                            this.ui.sheet = None;
                            cx.notify();
                        })),
                );
                let subs: Vec<String> = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .filter(|s| self.library.subscribed.contains(&s.slug))
                    .map(|s| s.name.clone())
                    .collect();
                for name in subs {
                    let n = name.clone();
                    rows = rows.child(
                        div()
                            .id(format!("ns-{name}"))
                            .h(px(32.))
                            .px(px(8.))
                            .rounded(p.r(6.))
                            .flex()
                            .items_center()
                            .cursor_pointer()
                            .hover(|el| el.bg(p.wash()))
                            .text_size(px(12.))
                            .text_color(p.ink)
                            .child(name)
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.ui.note_show = n.clone();
                                this.ui.sheet = None;
                                cx.notify();
                            })),
                    );
                }
                body = body.child(
                    div()
                        .id("ns-list")
                        .max_h(px(360.))
                        .overflow_y_scroll()
                        .child(rows),
                );
            }
            // 官方 dockSheet：四块瓦片（剧集信息 / 全部单集 / 播放速度 / 睡眠）
            Sheet::Intensive => {
                let key = self
                    .current_episode()
                    .map(|e| e.id.clone())
                    .unwrap_or_default();
                let steps = self
                    .library
                    .intensive
                    .get(&key)
                    .cloned()
                    .unwrap_or_else(|| vec![false; 4]);
                let next = steps.iter().position(|b| !*b).unwrap_or(4);
                let names = ["听大意", "看文字", "跟读 ×3", "复述写笔记"];
                let hints = [
                    "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
                    "恢复文字：对着当前句看一遍生词和连读。",
                    "当前句连播 3 遍，跟着音频开口。",
                    "合上文字，用一句话复述；写下来就存进本集笔记。",
                ];
                let done_n = steps.iter().filter(|b| **b).count();
                body = body.child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .h(px(26.))
                        .child(div().text_size(px(11.)).text_color(p.muted).child(format!(
                            "进度 {}/4 · 下一步：{}",
                            done_n,
                            names[next.min(3)]
                        )))
                        .child(
                            div()
                                .id("in-reset")
                                .h(px(24.))
                                .px(px(10.))
                                .rounded(p.r(6.))
                                .border_1()
                                .border_color(p.line)
                                .text_size(px(11.))
                                .text_color(p.muted)
                                .flex()
                                .items_center()
                                .cursor_pointer()
                                .hover(|s| s.border_color(p.accent))
                                .child("清空进度")
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    let k = this
                                        .current_episode()
                                        .map(|e| e.id.clone())
                                        .unwrap_or_default();
                                    this.library.intensive.insert(k, vec![false; 4]);
                                    this.library.intensive_note.clear();
                                    this.save();
                                    cx.notify();
                                })),
                        ),
                );
                for i in 0..4 {
                    let done = steps[i];
                    let active = i == next;
                    body = body.child(
                        div()
                            .id(("in-step", i))
                            .flex()
                            .items_start()
                            .gap(px(12.))
                            .p(px(10.))
                            .rounded(p.r(8.))
                            .border_1()
                            .border_color(if active { p.accent } else { p.line2 })
                            .when(done, |d| d.bg(p.wash()))
                            .cursor_pointer()
                            .hover(|s| s.border_color(p.accent))
                            .child(
                                div()
                                    .size(px(22.))
                                    .rounded_full()
                                    .border_1()
                                    .border_color(if done { p.accent } else { p.line })
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .when(done, |d| {
                                        d.child(icons::icon("check", 12., p.accent_ink))
                                    })
                                    .when(!done, |d| {
                                        d.child(
                                            div()
                                                .font_family(crate::pages::MONO)
                                                .text_size(px(11.))
                                                .text_color(if active {
                                                    p.accent_ink
                                                } else {
                                                    p.muted
                                                })
                                                .child((i + 1).to_string()),
                                        )
                                    }),
                            )
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .gap(px(3.))
                                    .flex_1()
                                    .child(
                                        div().text_size(px(13.)).text_color(p.ink).child(names[i]),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(11.))
                                            .line_height(px(16.))
                                            .text_color(p.muted)
                                            .child(hints[i]),
                                    ),
                            )
                            .on_click(cx.listener(move |this, _, _, cx| {
                                let k = this
                                    .current_episode()
                                    .map(|e| e.id.clone())
                                    .unwrap_or_default();
                                let mut v = this
                                    .library
                                    .intensive
                                    .get(&k)
                                    .cloned()
                                    .unwrap_or_else(|| vec![false; 4]);
                                v[i] = true;
                                this.library.intensive.insert(k, v);
                                // 第 3 步：当前句连播 3 遍
                                if i == 2 {
                                    this.repeat_cue(3);
                                }
                                this.save();
                                cx.notify();
                            })),
                    );
                }
                let field = self.input_row(p, crate::form::Field::IntNote, "", "", 520., cx);
                body = body.child(field).child(
                    div().flex().items_center().justify_end().gap(px(8.)).child(
                        ui::pill_button(p, "保存为笔记", true)
                            .id("in-save-note")
                            .on_click(cx.listener(|this, _, _, cx| {
                                let body_text = this.library.intensive_note.trim().to_string();
                                if body_text.is_empty() {
                                    this.toast("先写一句复述再保存", cx);
                                    return;
                                }
                                let ep = this.current_episode().cloned();
                                let (title, show) = match ep {
                                    Some(e) => {
                                        (format!("精听 · {}", short(&e.title, 24)), e.show.clone())
                                    }
                                    None => ("精听".to_string(), String::new()),
                                };
                                this.library.notes.push(crate::app::NoteItem {
                                    title,
                                    body: body_text,
                                    show,
                                    at: "刚刚".into(),
                                });
                                this.library.intensive_note.clear();
                                this.save();
                                this.toast("已存进笔记", cx);
                            })),
                    ),
                );
            }
            Sheet::Tools => {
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
                            .hover(|s| s.bg(p.wash()))
                            .child(icons::icon(ico, 14., p.muted))
                            .child(label)
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.ui.sheet = Some(target);
                                cx.notify();
                            })),
                    );
                }
                body = body.child(grid);
            }
        }

        // 真壳 `.modal-card`：width min(600px,100%) / padding 20 / radius 8（播控台覆盖成 0）
        let panel = div()
            .w(px(600.))
            .p(px(20.))
            .rounded(p.r(8.))
            .bg(p.panel)
            .border_1()
            .border_color(p.hair())
            .shadow(vec![
                BoxShadow::new(px(0.), px(18.), p.shadow().into()).blur_radius(px(48.)),
            ])
            .flex()
            .flex_col()
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .flex()
                            .items_end()
                            .gap(px(8.))
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(17.))
                                    .child(title.to_string()),
                            )
                            .child(
                                div()
                                    .text_size(px(10.))
                                    .text_color(p.muted)
                                    .child(tail.to_string()),
                            ),
                    )
                    .child(
                        div()
                            .id("sheet-x")
                            .size(px(26.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .hover(|s| s.border_color(p.ink))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = None;
                                cx.notify();
                            }))
                            .child(icons::icon("x", 12., p.muted)),
                    ),
            )
            .child(body);

        div()
            .id("sheet-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .bg(rgba(0x00000066))
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    this.ui.sheet = None;
                    cx.notify();
                }),
            )
            .child(
                // 面板自己吃掉点击，避免点内容也关浮层
                panel.on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {})),
            )
            .into_any_element()
    }

    /// 阅读页：44px 阅读顶栏 + 720 版心逐句双语文字稿 + 底部控制条。
    pub fn page_reader(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let duration = ep.seconds.max(1) as f32;
        let cues: Vec<(String, f32, String, String, Vec<(String, f64, f64)>)> = self
            .cues()
            .iter()
            .map(|c| {
                (
                    clock(c.t as f32),
                    c.t as f32,
                    c.en.clone(),
                    c.zh.clone().unwrap_or_default(),
                    c.words.iter().map(|w| (w.text.clone(), w.s, w.e)).collect(),
                )
            })
            .collect();
        // 「实时字幕提前量」：高亮按设置领先播放（真壳 1 分钟），0 就是只跟随播放
        let lead = self.prefs.advance_secs as f32;
        let active = cues
            .iter()
            .rposition(|(_, start, _, _, _)| *start <= self.library.elapsed + lead);
        let first_shown = active.map(|a| a.saturating_sub(2)).unwrap_or(0);

        let icon_btn = |icon: &'static str, tip: &str| {
            let mut b = div()
                .size(px(30.))
                .rounded(p.r(6.))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(p.panel));
            b = b.child(icons::icon(icon, 15., p.muted)).child(
                div()
                    .absolute()
                    .top(px(30.))
                    .text_size(px(9.))
                    .text_color(p.muted),
            );
            let _ = tip;
            b
        };

        let mut top =
            div()
                .h(px(44.))
                .w_full()
                .flex()
                .items_center()
                .justify_between()
                .px(px(10.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .id("rd-back")
                        .flex()
                        .items_center()
                        .gap(px(4.))
                        .px(px(8.))
                        .h(px(26.))
                        .rounded(p.r(5.))
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.text_color(p.ink))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.page = Page::Episode;
                            cx.notify();
                        }))
                        .child(icons::icon("chevron_left", 12., p.muted))
                        .child("主页"),
                )
                .child(
                    div()
                        .text_size(px(9.))
                        .text_color(p.muted)
                        .child(ui::tracked("READING")),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(2.))
                        .child(
                            icon_btn("list", "剧集栏")
                                .id("rd-series")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.ui.sheet = Some(Sheet::Chapters);
                                    cx.notify();
                                })),
                        )
                        .child(
                            icon_btn("note", "笔记栏")
                                .id("rd-notes")
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.ui.page = Page::Notes;
                                    cx.notify();
                                })),
                        )
                        .child(icon_btn("headphones", "精听四步").id("rd-sharp").on_click(
                            cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::Intensive);
                                cx.notify();
                            }),
                        ))
                        .child(
                            // 真壳 `#readerBookmarkBtn`：句级 ☆，`syncBookmarkBtn` 让 ±2s 内有书签时点亮
                            div()
                                .id("rd-clip")
                                .size(px(30.))
                                .rounded(p.r(6.))
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .hover(|s| s.bg(p.panel))
                                .child(icons::icon(
                                    "bookmark",
                                    15.,
                                    if self.bookmark_on() {
                                        p.accent
                                    } else {
                                        p.muted
                                    },
                                ))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.toggle_bookmark_cue(cx);
                                    cx.notify();
                                })),
                        )
                        .child(
                            div()
                                .ml(px(8.))
                                .max_w(px(230.))
                                .overflow_hidden()
                                .text_size(px(9.))
                                .text_color(p.accent2)
                                .child(ui::tracked("NOW PLAYING")),
                        ),
                );

        if self.prefs.subtitles_on {
            top = top.child(div());
        }

        // 阅读面板的五根滑杆真正落到排版上
        let scale = self.prefs.reader_scale / 100.;
        let en_size = 21.5 * scale;
        let zh_size = 17.5 * scale;
        let lh_en = en_size * self.prefs.reader_lh;
        let lh_zh = zh_size * (self.prefs.reader_lh - 0.08).max(1.3);
        let gap_y = 6. + self.prefs.reader_gap / 2.;
        let pending = self.prefs.reader_pending / 100.;
        let mut column = div()
            .flex()
            .flex_col()
            .w(px(self.prefs.reader_w))
            .max_w_full()
            .min_w_0()
            .py(px(18.));
        for (i, (stamp, start, en, zh, tw)) in cues.iter().enumerate().skip(first_shown) {
            let is_active = Some(i) == active;
            let frac = if is_active {
                let next = cues.get(i + 1).map(|c| c.1).unwrap_or(duration);
                ((self.library.elapsed - start) / (next - start).max(1.)).clamp(0., 1.)
            } else {
                0.
            };
            let words: Vec<(String, f64, f64)> = if tw.is_empty() {
                en.split(' ').map(|w| (w.to_string(), 0., 0.)).collect()
            } else {
                tw.clone()
            };
            let timed = words.iter().any(|(_, _, e)| *e > 0.);
            let lit = if !self.prefs.word_mode && is_active {
                // 逐句模式：当前句整句点亮（官方 dock 的「逐句」）
                words.len()
            } else if timed {
                words
                    .iter()
                    .take_while(|(_, _, e)| (*e as f32) <= self.library.elapsed)
                    .count()
            } else {
                ((frac * words.len() as f32).ceil() as usize).min(words.len())
            };
            let seek_to = *start;
            column = column.child(
                div()
                    .id(format!("cue-{}", i))
                    .relative()
                    .mx(px(-14.))
                    .px(px(14.))
                    .py(px(gap_y))
                    .rounded(p.r(8.))
                    .when(is_active, |el| el.bg(p.wash()))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(seek_to);
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(16.))
                            .bottom(px(16.))
                            .w(px(2.))
                            .rounded(p.r(2.))
                            .bg(if is_active {
                                p.accent2
                            } else {
                                rgba(0x00000000)
                            }),
                    )
                    .child(
                        div()
                            .flex()
                            .gap(px(12.))
                            .child(
                                div()
                                    .w(px(54.))
                                    .flex_shrink_0()
                                    .pt(px(7.))
                                    .text_size(px(9.5))
                                    .text_color(if is_active { p.accent2 } else { p.muted })
                                    .child(stamp.to_string()),
                            )
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_w_0()
                                    .child(
                                        div()
                                            .flex()
                                            .flex_wrap()
                                            .font_family(p.font())
                                            .text_size(px(en_size))
                                            .line_height(px(lh_en))
                                            .children(words.iter().enumerate().map(|(wi, w)| {
                                                let on = is_active && wi < lit;
                                                div()
                                                    .text_color(if is_active {
                                                        p.ink
                                                    } else {
                                                        p.muted
                                                    })
                                                    .opacity(if is_active && !on {
                                                        pending
                                                    } else {
                                                        1.
                                                    })
                                                    .child(format!("{} ", w.0))
                                            })),
                                    )
                                    .child(
                                        div()
                                            .mt(px(2.))
                                            .text_size(px(zh_size))
                                            .line_height(px(lh_zh))
                                            .text_color(if self.prefs.bilingual {
                                                p.muted
                                            } else {
                                                rgba(0x00000000)
                                            })
                                            .child(zh.to_string()),
                                    ),
                            ),
                    ),
            );
        }

        div()
            .flex()
            .flex_col()
            .w_full()
            // 底部控制条 56px + 呼吸空间，别让最后一句压在条子下面
            .pb(px(184.))
            .child(top)
            .child(div().w_full().flex().justify_center().child(column))
    }

    /// 播控台的播放页（真壳 `body.player-open` 那一屏）：
    /// 44 顶部条（← 主页 / 剧集 笔记 精听 / ⓘ 窗钮）→ 760 宽逐句稿 → 95 贴底 dock。
    /// 实测量测（1067×700）：顶部条 y62..106，正文列 x153.5..913.5、pt60，
    /// cue 为 `padding 16 0 16 26`、时间码 11px 在左 65 列、英文 16/30，dock 95（时间轴 40 + 主体 55）。
    pub fn reader_full(
        &mut self,
        p: &Palette,
        _window: &mut Window,
        cx: &mut Context<Self>,
    ) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let duration = ep.seconds.max(1) as f32;
        let cues: Vec<(String, f32, String, String, Vec<(String, f64, f64)>)> = self
            .cues()
            .iter()
            .map(|c| {
                (
                    clock(c.t as f32),
                    c.t as f32,
                    c.en.clone(),
                    c.zh.clone().unwrap_or_default(),
                    c.words.iter().map(|w| (w.text.clone(), w.s, w.e)).collect(),
                )
            })
            .collect();
        let active = cues
            .iter()
            .rposition(|(_, start, _, _, _)| *start <= self.library.elapsed);

        // ---- 顶部 44 条 ----
        let tab = |label: &'static str, on: bool| {
            div()
                .px(px(14.))
                .h(px(44.))
                .flex()
                .items_center()
                .text_size(px(12.5))
                .text_color(if on { p.ink } else { p.ink })
                .cursor_pointer()
                .child(label)
        };
        let winbtn = |id: &'static str, icon: &'static str, size: f32, w: f32| {
            div()
                .id(id)
                .w(px(w))
                .h_full()
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .hover(|s| s.bg(p.wash()))
                .child(icons::icon(icon, size, p.dim))
        };
        let top = div()
            .h(px(44.))
            .flex_none()
            .w_full()
            .flex()
            .items_center()
            .justify_between()
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex()
                    .items_center()
                    .h_full()
                    .child(
                        div()
                            .id("rdx-back")
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .px(px(22.))
                            .h_full()
                            .text_size(px(12.5))
                            .text_color(p.soft)
                            .cursor_pointer()
                            .hover(|s| s.text_color(p.ink))
                            .child(icons::icon("chevron_left", 13., p.soft))
                            .child("主页")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.page = Page::Home;
                                cx.notify();
                            })),
                    )
                    .child(
                        tab("剧集", false)
                            .id("rdx-tab-series")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::Chapters);
                                cx.notify();
                            })),
                    )
                    .child(tab("笔记", false).id("rdx-tab-notes").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.page = Page::Notes;
                            cx.notify();
                        },
                    )))
                    .child(tab("精听", false).id("rdx-tab-sharp").on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::Intensive);
                            cx.notify();
                        },
                    ))),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .h_full()
                    .gap(px(0.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(7.))
                            .px(px(12.))
                            .text_size(px(11.5))
                            .text_color(p.dim)
                            .child(div().size(px(5.)).rounded_full().bg(p.accent))
                            .child("精听刚才"),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(26.))
                            .mr(px(10.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.line)
                            .child(icons::icon("info", 12., p.dim)),
                    )
                    .child(winbtn("rdx-min", "win_min", 12., 44.))
                    .child(winbtn("rdx-max", "win_max", 11., 44.))
                    .child(
                        div()
                            .id("rdx-close")
                            .w(px(46.))
                            .h_full()
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .hover(|s| s.bg(rgba(0xc4503cff)))
                            .child(icons::icon("x", 12., p.dim))
                            .on_click(cx.listener(|_, _, _, cx| cx.quit())),
                    ),
            );
        // ---- 逐句稿 ----
        let mut column = div()
            .w(px(760.))
            .flex_none()
            .flex()
            .flex_col()
            .pt(px(68.))
            .pb(px(96.));
        for (i, (stamp, start, en, zh, tw)) in cues.iter().enumerate() {
            let is_active = Some(i) == active;
            let words: Vec<(String, f64, f64)> = if tw.is_empty() {
                en.split(' ').map(|w| (w.to_string(), 0., 0.)).collect()
            } else {
                tw.clone()
            };
            let timed = words.iter().any(|(_, _, e)| *e > 0.);
            let lit = if timed {
                words
                    .iter()
                    .take_while(|(_, _, e)| (*e as f32) <= self.library.elapsed)
                    .count()
            } else if is_active {
                words.len()
            } else {
                0
            };
            let seek_to = *start;
            column = column.child(
                div()
                    .id(format!("rdx-cue-{}", i))
                    .relative()
                    .flex()
                    .py(px(16.5))
                    .pl(px(26.))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(seek_to);
                        this.set_playing(true);
                        cx.notify();
                    }))
                    .child(
                        div()
                            .absolute()
                            .left(px(-8.))
                            .top(px(16.))
                            .bottom(px(16.))
                            .w(px(2.))
                            .bg(if is_active {
                                p.accent
                            } else {
                                rgba(0x00000000)
                            }),
                    )
                    .child(
                        div()
                            .w(px(65.))
                            .flex_none()
                            .pt(px(5.))
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(if is_active { p.soft } else { p.dim })
                            .child(stamp.to_string()),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .flex()
                                    .flex_wrap()
                                    .flex_1()
                                    .min_w_0()
                                    .font_family("Segoe UI")
                                    .text_size(px(16.))
                                    .children(words.iter().enumerate().map(|(wi, w)| {
                                        let spoken = is_active && wi < lit;
                                        let current = is_active && wi + 1 == lit;
                                        div()
                                            .py(px(3.))
                                            .text_color(if spoken { p.ink } else { p.soft })
                                            .when(current, |d| {
                                                d.bg(p.wash()).border_b_2().border_color(p.accent)
                                            })
                                            .child(format!("{} ", w.0))
                                    })),
                            )
                            .when(self.prefs.bilingual && !zh.is_empty(), |d| {
                                d.child(
                                    div()
                                        .mt(px(2.))
                                        .font_family("Microsoft YaHei")
                                        .text_size(px(14.))
                                        .line_height(px(24.))
                                        .text_color(if is_active { p.soft } else { p.dim })
                                        .child(zh.to_string()),
                                )
                            }),
                    ),
            );
        }

        // ---- 贴底 95 dock：时间轴 40 + 主体 55 ----
        let frac = (self.library.elapsed / duration).clamp(0., 1.);
        let ctrl = |id: &'static str, icon: &'static str, size: f32| {
            div()
                .id(id)
                .size(px(32.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(p.r(6.))
                .cursor_pointer()
                .hover(|s| s.bg(p.wash()))
                .child(icons::icon(icon, size, p.ink))
        };
        // 真壳 `.dockquickbtn`：11px / padding 0 8 / 1px 边 #212728（line2）
        // 真壳 `.dockquickbtn`：直角、line2 描边、mono 11；`.on`（aria-pressed）
        // 是 accent-ink 字 + 52% accent 描边 + 7% accent 底。
        let chip = |label: String, on: bool| {
            div()
                .h(px(30.))
                .px(px(8.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(px(0.))
                .border_1()
                .border_color(if on { p.accent.opacity(0.52) } else { p.line2 })
                .when(on, |d| d.bg(p.accent.opacity(0.07)))
                .text_size(px(11.))
                .font_family(MONO)
                .text_color(if on { p.accent } else { p.soft })
                .cursor_pointer()
                .hover(|s| s.border_color(p.accent_ink))
                .child(label)
        };
        let dock = div()
            .h(px(95.))
            .flex_none()
            .w_full()
            .flex()
            .flex_col()
            .bg(p.panel)
            .border_t_1()
            .border_color(p.line)
            .child(
                div()
                    .h(px(40.))
                    .flex_none()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .pl(px(24.))
                    .pr(px(48.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.soft)
                            .child(clock(self.library.elapsed)),
                    )
                    .child(
                        div()
                            .relative()
                            .flex_1()
                            .h(px(14.))
                            .flex()
                            .items_center()
                            .child(
                                div()
                                    .relative()
                                    .w_full()
                                    .h(px(2.))
                                    .rounded(px(1.))
                                    .bg(p.line2)
                                    .child(
                                        // 已播部分按百分比铺开（铺满轨道宽度的 frac）
                                        div()
                                            .absolute()
                                            .left(px(0.))
                                            .top(px(0.))
                                            .bottom(px(0.))
                                            .w(gpui::relative(frac))
                                            .rounded(px(1.))
                                            .bg(p.accent),
                                    ),
                            ),
                    )
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.dim)
                            .child(clock(duration)),
                    ),
            )
            .child(
                div()
                    .flex_1()
                    .min_h_0()
                    .flex()
                    .items_center()
                    .pl(px(24.))
                    .pr(px(48.))
                    .gap(px(14.))
                    .child(
                        div()
                            .size(px(46.))
                            .flex_none()
                            .rounded(p.r(6.))
                            .overflow_hidden()
                            .child(ui::cover(&ui::initial_of(&ep.show), 46., &ep.id, 6.)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .min_w_0()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(px(15.))
                                    .font_weight(gpui::FontWeight::SEMIBOLD)
                                    .text_color(p.ink)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child(ep.title.clone()),
                            )
                            .child(
                                div()
                                    .text_size(px(10.))
                                    .text_color(p.dim)
                                    .whitespace_nowrap()
                                    .overflow_hidden()
                                    .child({
                                        // 真壳这行是「节目 · #N · YYYY/MM/DD 词级」
                                        let num = ep
                                            .title
                                            .strip_prefix("Case ")
                                            .and_then(|rest| rest.split_once(':'))
                                            .map(|(n, _)| n.trim().to_string());
                                        let (y, m, d) = ep.stamp;
                                        let mut line = ui::tracked(&ep.show.to_uppercase());
                                        if let Some(n) = num {
                                            line.push_str(&format!(" · #{}", n));
                                        }
                                        line.push_str(&format!(" · {:04}/{:02}/{:02}", y, m, d));
                                        line.push_str(" 词级");
                                        line
                                    }),
                            ),
                    )
                    .child(div().flex_1())
                    .child(
                        // 真壳底部条顺序：‹ / −15″ / 播放 / +30″ / › / 分隔 / 逐词 / 1× / EN / 摘录 / ⋯
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(ctrl("rdx-prev", "chevron_left", 16.).on_click(cx.listener(
                                |this, _, _, cx| {
                                    this.prev_episode();
                                    cx.notify();
                                },
                            )))
                            .child(
                                div()
                                    .id("rdx-back15")
                                    .h(px(30.))
                                    .px(px(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .cursor_pointer()
                                    .hover(|s| s.text_color(p.ink))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.skip_by(-15.);
                                        cx.notify();
                                    }))
                                    .child("-15\u{2033}"),
                            ),
                    )
                    .child(
                        div()
                            .id("rdx-play")
                            .w(px(44.))
                            .h(px(44.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(7.))
                            .bg(p.accent)
                            .cursor_pointer()
                            .child(icons::icon(
                                if self.library.playing {
                                    "pause"
                                } else {
                                    "play"
                                },
                                16.,
                                p.bg,
                            ))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_play();
                                cx.notify();
                            })),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(3.))
                            .child(
                                div()
                                    .id("rdx-fwd30")
                                    .h(px(30.))
                                    .px(px(6.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .font_family(MONO)
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .cursor_pointer()
                                    .hover(|s| s.text_color(p.ink))
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.skip_by(30.);
                                        cx.notify();
                                    }))
                                    .child("+30\u{2033}"),
                            )
                            .child(ctrl("rdx-next", "chevron_right", 16.).on_click(cx.listener(
                                |this, _, _, cx| {
                                    this.next_episode();
                                    cx.notify();
                                },
                            ))),
                    )
                    .child(div().w(px(6.)))
                    .child(div().w(px(1.)).h(px(20.)).bg(p.line2))
                    .child(
                        chip(
                            if self.prefs.word_mode {
                                "逐词".into()
                            } else {
                                "逐句".into()
                            },
                            !self.prefs.word_mode,
                        )
                        .id("rdx-chip-word")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.word_mode = !this.prefs.word_mode;
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        chip(
                            format!(
                                "{}×",
                                if (self.prefs.speed - self.prefs.speed.round()).abs() < 0.01 {
                                    format!("{}", self.prefs.speed.round() as i32)
                                } else {
                                    format!("{}", self.prefs.speed)
                                }
                            ),
                            false,
                        )
                        .id("rdx-chip-speed")
                        .on_click(cx.listener(|this, _, _, cx| {
                            // 真壳 DOCK_RATES = [1, 1.25, 1.5, 1.75, 2, 0.75]，点一下顺延一格
                            const RATES: [f32; 6] = [1., 1.25, 1.5, 1.75, 2., 0.75];
                            let at = RATES
                                .iter()
                                .position(|r| (this.prefs.speed - r).abs() < 0.01);
                            this.prefs.speed =
                                RATES[(at.map(|i| i + 1).unwrap_or(0)) % RATES.len()];
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        chip(
                            if self.prefs.bilingual {
                                "双语".into()
                            } else if self.prefs.lang == "zh" {
                                "中文".into()
                            } else {
                                "EN".into()
                            },
                            self.prefs.bilingual,
                        )
                        .id("rdx-chip-lang")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.bilingual = !this.prefs.bilingual;
                            this.save();
                            cx.notify();
                        })),
                    )
                    .child(
                        // 真壳 `.btn.ghost.dst-dock`：12px / padding 0 14 / 边 #2b3132（line）
                        div()
                            .id("rdx-clip")
                            .h(px(30.))
                            .px(px(14.))
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .text_size(px(12.))
                            .text_color(p.soft)
                            .cursor_pointer()
                            .hover(|s| s.border_color(p.accent_ink))
                            .child(icons::icon(
                                "bookmark",
                                12.,
                                if self.bookmark_on() { p.accent } else { p.soft },
                            ))
                            .child(if self.bookmark_on() {
                                "已摘录"
                            } else {
                                "摘录"
                            })
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.toggle_bookmark_cue(cx);
                                cx.notify();
                            })),
                    )
                    .child(ctrl("rdx-more", "more", 16.).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::Tools);
                            cx.notify();
                        },
                    ))),
            );

        div()
            .flex()
            .flex_col()
            .flex_1()
            .min_w_0()
            .min_h_0()
            .bg(p.bg)
            .child(top)
            .child(
                div()
                    .id("rdx-scroll")
                    .flex_1()
                    .min_h_0()
                    .overflow_y_scroll()
                    .flex()
                    .flex_col()
                    .items_center()
                    .child(column),
            )
            .child(dock)
    }

    /// 阅读页底部固定控制条（进页面时压在内容上方，不参与滚动）。
    /// 原型 `.rd-bar`：margin 0 12 12 / h 60 / r 20 / 顶部 2.5px 进度线，
    /// 顺序固定为「时间 → ↺15 → ▶48 → ↺30 → 弹性空 → 收起」。
    pub fn reader_bar(&self, p: &Palette, left: f32, width: f32, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div();
        };
        let frac = (self.library.elapsed / ep.seconds.max(1) as f32).clamp(0., 1.);
        let round = |id: &'static str, size: f32, filled: bool, icon: &'static str, p: &Palette| {
            div()
                .id(id)
                .size(px(size))
                .rounded_full()
                .when(filled, |d| d.bg(p.ink))
                .when(!filled, |d| d.bg(p.ink.opacity(0.06)))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(icons::icon(
                    icon,
                    size * 0.45,
                    if filled { p.bg } else { p.ink },
                ))
        };
        // 真壳桌面底栏：图标 + 「-15″ / +30″」小字（不是纯图标圆钮）
        let skip = |id: &'static str, icon: &'static str, label: &'static str, p: &Palette| {
            div()
                .id(id)
                .flex()
                .items_center()
                .gap(px(4.))
                .h(px(34.))
                .px(px(8.))
                .rounded(p.r(6.))
                .cursor_pointer()
                .hover(|s| s.bg(p.ink.opacity(0.06)))
                .child(icons::icon(icon, 15., p.ink))
                .child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(label),
                )
        };
        div()
            .absolute()
            .bottom(px(12.))
            .left(px(left + 12.))
            .right(px(12.))
            .h(px(60.))
            .flex()
            .items_center()
            .gap(px(2.))
            .px(px(6.))
            .rounded(px(20.))
            .bg(p.panel)
            .border_1()
            .border_color(p.hair())
            .shadow(if p.sharp {
                Vec::new()
            } else {
                vec![BoxShadow::new(px(0.), px(6.), p.shadow().into()).blur_radius(px(22.))]
            })
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left_0()
                    .right_0()
                    .h(px(2.5))
                    .bg(p.line2)
                    .child(
                        div()
                            .h_full()
                            .w(px((width - left - 24.) * frac))
                            .bg(p.accent),
                    ),
            )
            .child(
                div()
                    .flex_none()
                    .px(px(8.))
                    .text_size(px(12.))
                    .text_color(p.soft)
                    .child(clock(self.library.elapsed)),
            )
            .child(
                skip("rb-back15", "back15", "-15\u{2033}", p).on_click(cx.listener(
                    |this, _, _, cx| {
                        this.skip_by(-15.);
                        cx.notify();
                    },
                )),
            )
            .child(
                round(
                    "rb-play",
                    48.,
                    true,
                    if self.library.playing {
                        "pause"
                    } else {
                        "play"
                    },
                    p,
                )
                .on_click(cx.listener(|this, _, _, cx| {
                    this.toggle_play();
                    cx.notify();
                })),
            )
            .child(
                skip("rb-fwd30", "fwd30", "+30\u{2033}", p).on_click(cx.listener(
                    |this, _, _, cx| {
                        this.skip_by(30.);
                        cx.notify();
                    },
                )),
            )
            .child(div().flex_1())
            .child(
                div()
                    .id("rb-collapse")
                    .size(px(34.))
                    .rounded_full()
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .hover(|s| s.bg(p.ink.opacity(0.06)))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.page = Page::Episode;
                        cx.notify();
                    }))
                    .child(icons::icon("chevron_down", 17., p.muted)),
            )
    }

    // —— 单集页 ——

    pub fn page_episode(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        if p.kind == crate::theme::Kind::Console {
            return self.page_episode_console(p, cx);
        }
        let Some(ep) = self.current_episode().cloned() else {
            return div().child("没有正在播放的单集");
        };
        let fav = self.library.favorites.contains(&ep.id);
        let got = self.library.downloaded.contains(&ep.id);
        let in_queue = self.library.queue.iter().any(|e| e.id == ep.id);

        let back = div()
            .id("ep-back")
            .flex()
            .items_center()
            .gap(px(6.))
            .cursor_pointer()
            .text_size(px(11.))
            .text_color(p.muted)
            .hover(|s| s.text_color(p.ink))
            .on_click(cx.listener(|this, _, _, cx| {
                this.go(Page::Library, cx);
            }))
            .child(icons::icon("chevron_left", 14., p.muted))
            .child("播客库");

        let ep_for_queue = ep.clone();

        let chips = div()
            .flex()
            .items_center()
            .flex_wrap()
            .gap(px(8.))
            .mt(px(14.))
            .child(
                ui::pill_button(p, "▶  播放", true)
                    .id("ep-play")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.player_open = true;
                        this.set_playing(true);
                        cx.notify();
                    })),
            )
            .child(
                ui::ghost_chip(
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
                    if !this.library.queue.iter().any(|e| e.id == ep_for_queue.id) {
                        this.library.queue.push(ep_for_queue.clone());
                    }
                    this.toast("已加入队列", cx);
                })),
            )
            .child(
                ui::ghost_chip(p, "star", if fav { "已收藏" } else { "收藏" })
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
                    ui::ghost_chip(p, "download", if got { "已下载" } else { "下载" })
                        .id("ep-dl")
                        .on_click(cx.listener({
                            let id = ep.id.clone();
                            move |this, _, _, cx| {
                                this.library.downloaded.insert(id.clone());
                                this.toast("已加入离线下载队列", cx);
                            }
                        })),
                ),
            )
            .child(
                self.gate(
                    self.module_on("exportShare"),
                    ui::ghost_chip(p, "share", "分享")
                        .id("ep-share")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.share_cue_card(cx);
                            cx.notify();
                        })),
                ),
            )
            .child(
                ui::ghost_chip(p, "list", "＋ 列表")
                    .id("ep-plist")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.sheet = Some(crate::app::Sheet::AddPlaylist);
                        this.ui.pl_name.clear();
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
                    .child(ui::cover(ui::initial_of(&ep.show), 196., &ep.slug, 4.)),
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
            let name = name;
            chapters = chapters.child(
                div()
                    .id(("echap", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(42.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        this.set_playing(true);
                        this.ui.player_open = true;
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
            .cues()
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
        for (i, (t, en, zh)) in cues.iter().enumerate() {
            transcript = transcript.child(
                div()
                    .flex()
                    .gap(px(12.))
                    .py(px(9.))
                    .px(px(8.))
                    .border_l_2()
                    .border_color(if i == 0 { p.accent } else { rgba(0x00000000) })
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
                                    .text_color(if self.prefs.bilingual {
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
                            .flex()
                            .items_center()
                            .gap(px(3.))
                            .pb(px(6.))
                            .text_size(px(10.5))
                            .text_color(p.accent2)
                            .cursor_pointer()
                            .hover(|s| s.text_color(p.ink))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.page = Page::Reader;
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

    /// 单集页（console）按真壳 `#/podcast/<slug>` 的 `.detail-hero` 骨架重画：
    /// 页头 78（eyebrow 11/800 accent、h1 26 衬线、副标 12.5）+ 右侧一颗 36 的 ghost，
    /// hero 卡 1068 宽 / pad 22 / 封面 150 / 元信息 11 mono / 标题 24 衬线 / 摘要 598 宽 /
    /// 操作条 36 —— 都在 1120 宽实测过。
    pub fn page_episode_console(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let Some(ep) = self.current_episode().cloned() else {
            return div().px(px(26.)).pt(px(26.)).child(
                div()
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child("找不到这一集"),
            );
        };
        let fav = self.library.favorites.contains(&ep.id);
        let got = self.library.downloaded.contains(&ep.id);
        let in_queue = self.library.queue.iter().any(|e| e.id == ep.id);
        let chapter_list = self.chapters();
        let chapter_n = chapter_list.len().max(1);

        let head = ui::page_head(
            p,
            "EPISODE",
            &ep.show,
            &format!("{} · {} · 词级双语", ep.date, duration_label(ep.seconds)),
            ui::pill_button(p, "‹ 播客库", false)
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
                ui::pill_button(p, "▶  播放", true)
                    .id("epc-play")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.player_open = true;
                        this.set_playing(true);
                        cx.notify();
                    })),
            )
            .child(
                ui::ghost_chip(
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
                        if !this.library.queue.iter().any(|x| x.id == e.id) {
                            this.library.queue.push(e.clone());
                        }
                        cx.notify();
                    }
                })),
            )
            .child(
                ui::ghost_chip(p, "star", if fav { "已收藏" } else { "收藏" })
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
                    ui::ghost_chip(p, "download", if got { "已下载" } else { "下载" })
                        .id("epc-dl")
                        .on_click(cx.listener({
                            let id = ep.id.clone();
                            move |this, _, _, cx| {
                                this.library.downloaded.insert(id.clone());
                                this.toast("已加入离线下载队列", cx);
                            }
                        })),
                ),
            );

        let hero = div()
            .w_full()
            .p(px(22.))
            .flex()
            .gap(px(20.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .child(
                div()
                    .flex_none()
                    .child(ui::cover(ui::initial_of(&ep.show), 150., &ep.slug, 0.)),
            )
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
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.set_elapsed(at);
                        this.set_playing(true);
                        this.ui.player_open = true;
                        cx.notify();
                    }))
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
            .cues()
            .iter()
            .take(6)
            .map(|c| (clock(c.t as f32), c.en.clone()))
            .collect();
        let mut transcript = div().flex().flex_col();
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

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(hero)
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
                                this.ui.page = Page::Reader;
                                cx.notify();
                            }))
                            .child("进入阅读")
                            .child(icons::icon("chevron_right", 11., p.accent2)),
                    ),
            )
            .child(transcript)
    }
}

fn trim_num(v: f32) -> String {
    let s = format!("{:.2}", v);
    let s = s.trim_end_matches('0').trim_end_matches('.').to_string();
    s
}
