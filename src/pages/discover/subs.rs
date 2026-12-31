//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

impl AppState {
    pub(in crate::pages) fn page_subs_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let (cues, words) = self
            .rt
            .doc()
            .as_ref()
            .map(|d| {
                (
                    d.cues.len(),
                    d.cues.iter().map(|c| c.words.len()).sum::<usize>(),
                )
            })
            .unwrap_or((0, 0));
        let ep = self.current_episode().cloned();
        let lang = if self.prefs.bilingual() {
            "中英双语"
        } else {
            "英文"
        };
        let highlight = if self.prefs.word_mode() {
            "逐词"
        } else {
            "逐句"
        };

        let live_on = self.rt.live_on();
        let caption_on = self.rt.caption().on;
        let caption_err = self.rt.caption().error.clone();
        let multi_open = self.ui.subs_more_open();
        let pick_open = self.ui.subs_pick_open();
        let menu_btn = |label: &str| {
            let key = format!("subs-menu-{label}");
            let base = div()
                .id(key.clone())
                .relative()
                .w_full()
                .px(px(10.))
                .py(px(8.))
                .rounded(p.r(6.))
                .text_size(crate::ui::fs(12.))
                .text_color(p.ink)
                .cursor_pointer()
                .child(self.rt.motion().hover_wash(
                    key.clone(),
                    gpui::Hsla::from(p.wash()),
                    p.r(6.),
                ))
                .child(label.to_string());
            self.rt.motion().hover_fade(
                key,
                crate::theme::tokens::clear(),
                crate::theme::tokens::clear(),
                p.ink,
                p.accent_ink,
            )(base)
        };
        let more_list = div()
            .absolute()
            .top(px(38.))
            .right(px(0.))
            .w(px(210.))
            .p(px(6.))
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line)
            .bg(p.overlay_bg())
            .shadow(vec![
                gpui::BoxShadow::new(px(0.), px(12.), p.shadow().into()).blur_radius(px(28.)),
            ])
            .flex()
            .flex_col()
            .gap(px(2.))
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .child(
                menu_btn("精听刚才 15 秒")
                    .tooltip(ui::tip(
                        "截取当前播放点前 15 秒音频，用本机模型做一遍即时精听，不写回文字稿",
                    ))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.subs_more_open_mut() = false;
                        this.clip_now_click(15, cx);
                    })),
            )
            .child(
                menu_btn("导出当前字幕")
                    .tooltip(ui::tip("把当前文字稿导出为同目录下的 .txt 字幕文件"))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.subs_more_open_mut() = false;
                        this.export_subtitle("txt", cx);
                    })),
            )
            .when(crate::wasapi::available(), |d| {
                d.child(
                    menu_btn(if caption_on {
                        "停止桌面字幕"
                    } else {
                        "开始桌面字幕"
                    })
                    .tooltip(ui::tip(
                        "采集系统/应用声音，在桌面底部悬浮实时英文字幕（仅 Windows）",
                    ))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.subs_more_open_mut() = false;
                        this.caption_toggle(cx);
                    })),
                )
                .child(
                    menu_btn("选择应用")
                        .tooltip(ui::tip("选择只采集哪个应用的声音；不选则混录整个系统输出"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.subs_more_open_mut() = false;
                            *this.ui.subs_pick_open_mut() = !this.ui.subs_pick_open();
                            this.caption_refresh_apps(cx);
                        })),
                )
            });

        let actions = div()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(8.))
            .child(
                ui::pill_button(self.rt.motion(), p, "打开播放器", true)
                    .id("subs-player")
                    .on_click(cx.listener(|this, _, _, cx| {
                        if this.current_episode().is_none() {
                            this.toast("先在播放器里打开一集。", cx);
                            return;
                        }
                        *this.ui.page_mut() = Page::Reader;
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "字幕与阅读设置", false)
                    .id("subs-settings")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.page_mut() = Page::Settings;
                        *this.ui.set_sec_mut() = crate::settings::sec_index("reader");
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(
                    self.rt.motion(),
                    p,
                    if self.prefs.bilingual() {
                        "切换为纯英文"
                    } else {
                        "切换为中英双语"
                    },
                    false,
                )
                .id("subs-lang")
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                    this.save();
                    let on = this.prefs.bilingual();
                    this.toast(
                        if on {
                            "已切换为中英双语字幕"
                        } else {
                            "已切换为纯英文字幕"
                        },
                        cx,
                    );
                    cx.notify();
                })),
            )
            .child(
                ui::pill_button(
                    self.rt.motion(),
                    p,
                    if live_on {
                        "停止实时识别"
                    } else {
                        "开启实时识别"
                    },
                    false,
                )
                .id("subs-live")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.live_toggle(cx);
                })),
            )
            .child(
                div()
                    .relative()
                    .child(
                        ui::pill_button(self.rt.motion(), p, "更多", false)
                            .id("subs-more")
                            .child(icons::icon("chevron_down", 10., p.muted))
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.subs_more_open_mut() = !this.ui.subs_more_open();
                                cx.notify();
                            })),
                    )
                    .when(multi_open, |d| {
                        d.child(gpui::deferred(more_list).with_priority(1))
                    }),
            );

        let caption_line = if crate::wasapi::available() {
            let mut line = format!("桌面字幕：{}", if caption_on { "采集中" } else { "未开始" });
            if !caption_err.is_empty() {
                line.push_str(" · ");
                line.push_str(&caption_err);
            }
            line
        } else {
            "当前壳没有桌面字幕能力（仅桌面端可用）。".to_string()
        };
        let apps = self.rt.caption_apps().to_vec();
        let picker = if pick_open && crate::wasapi::available() {
            div()
                .mt(px(12.))
                .p(px(12.))
                .rounded(p.r(8.))
                .border_1()
                .border_color(p.line)
                .bg(p.panel)
                .flex()
                .flex_col()
                .gap(px(4.))
                .child(
                    div()
                        .px(px(8.))
                        .py(px(6.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child("选择要采集音频的应用"),
                )
                .child(
                    self.rt.motion().hover_fade(
                        "subs-pick-all",
                        crate::theme::tokens::clear(),
                        crate::theme::tokens::clear(),
                        p.ink,
                        p.accent_ink,
                    )(
                        div()
                            .id("subs-pick-all")
                            .relative()
                            .px(px(8.))
                            .py(px(7.))
                            .rounded(p.r(6.))
                            .text_size(crate::ui::fs(12.5))
                            .text_color(p.ink)
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                "subs-pick-all",
                                gpui::Hsla::from(p.wash()),
                                p.r(6.),
                            ))
                            .child("整个系统混音（默认输出）"),
                    )
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.rt.caption_pid_mut() = None;
                        this.caption_start(None, cx);
                    })),
                )
                .when(apps.is_empty(), |d| {
                    d.child(
                        div()
                            .px(px(8.))
                            .py(px(6.))
                            .text_size(crate::ui::fs(11.5))
                            .text_color(p.muted)
                            .child("没有发现正在播放音频的应用；可先用整个系统。"),
                    )
                })
                .children(apps.into_iter().map(|app| {
                    let pid = app.pid;
                    let key = format!("subs-pick-{}", app.pid);
                    let base = div()
                        .id(key.clone())
                        .relative()
                        .px(px(8.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(8.))
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            key.clone(),
                            gpui::Hsla::from(p.wash()),
                            p.r(6.),
                        ))
                        .child(
                            div()
                                .text_size(crate::ui::fs(12.5))
                                .text_color(p.ink)
                                .child(app.name.clone()),
                        )
                        .child(
                            div()
                                .font_family("Consolas")
                                .text_size(crate::ui::fs(10.5))
                                .text_color(p.muted)
                                .child(format!(
                                    "{} · {}",
                                    app.pid,
                                    if app.active { "播放中" } else { "空闲" }
                                )),
                        );
                    self.rt.motion().hover_fade(
                        key,
                        crate::theme::tokens::clear(),
                        crate::theme::tokens::clear(),
                        p.ink,
                        p.ink,
                    )(base)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.rt.caption_pid_mut() = Some(pid);
                        this.caption_start(Some(pid), cx);
                    }))
                }))
        } else {
            div()
        };

        let live_line = if live_on {
            let pct = (self.rt.live_progress().clamp(0., 1.) * 100.) as u32;
            format!("实时识别：运行中（缓冲 {pct}%）")
        } else {
            "实时识别：未开启".to_string()
        };
        let mut inner = div().w_full().max_w(px(760.)).flex().flex_col();
        // AES-01：海报墙「去容器」——字幕中心正文不留底/描边/圆角/内距，直接落在暗房底上。
        if !p.pack.poster() {
            inner = inner
                .px(px(22.))
                .py(px(20.))
                .rounded(p.r(14.))
                .border_1()
                .border_color(p.line)
                .bg(p.panel2);
        }
        let inner = inner
            .child(
                div()
                    .mb(px(8.))
                    .font_family("Consolas")
                    .text_size(crate::ui::fs(10.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .line_height(crate::ui::fs(14.))
                    .text_color(p.accent)
                    .child(ui::tracked("SUBTITLES PLUGIN")),
            )
            .child(
                div()
                    .mb(px(8.))
                    .text_size(crate::ui::fs(20.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .line_height(crate::ui::fs(26.))
                    .text_color(p.bright)
                    .child("字幕已由插件接管"),
            )
            .child(
                div()
                    .mb(px(6.))
                    .flex()
                    .flex_col()
                    .gap(px(3.))
                    .child(
                        div()
                            .text_size(crate::ui::fs(12.5))
                            .line_height(crate::ui::fs(20.))
                            .text_color(p.muted)
                            .child(format!("当前文字稿：{cues} 句 · {highlight}高亮 · {lang}")),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.5))
                            .line_height(crate::ui::fs(18.))
                            .text_color(p.dim)
                            .child(format!("{words} 个词级时间点 · {live_line}")),
                    ),
            )
            .child(
                div()
                    .mb(px(16.))
                    .text_size(crate::ui::fs(12.5))
                    .line_height(crate::ui::fs(21.))
                    .text_color(p.ink)
                    .child(match ep {
                        Some(e) => format!("{} · {}", e.show, short(&e.title, 80)),
                        None => "还没有在播的单集".to_string(),
                    }),
            )
            .child(actions)
            .child(picker)
            .child(
                div()
                    .mt(px(16.))
                    .text_size(crate::ui::fs(12.5))
                    .line_height(crate::ui::fs(21.))
                    .text_color(if caption_err.is_empty() {
                        p.ink
                    } else {
                        gpui::Rgba {
                            r: 0.79,
                            g: 0.39,
                            b: 0.39,
                            a: 1.,
                        }
                    })
                    .child(caption_line),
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
            .pb(px(46.))
            .child(ui::page_head(p, "PLUGIN", "字幕中心", "", div()))
            .child({
                // 真壳 `#pluginPageBody` 本身就是 `.card.card-pad`，内部再放插件自己的 `.subsx-card`。
                let host = if p.pack.poster() {
                    div().w_full().flex().flex_col()
                } else {
                    crate::pages::common::card_shell(p, "", "").w_full()
                };
                host.child(inner)
            })
    }
}
