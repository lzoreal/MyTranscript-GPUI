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
        let desk = if self.ui.player_open() {
            "播放中"
        } else {
            "未开始"
        };

        let actions = div()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(8.))
            .child(
                ui::pill_button(self.rt.motion(), p, "打开播放器", true)
                    .id("subs-player")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.player_open_mut() = true;
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "字幕与阅读设置", false)
                    .id("subs-settings")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.page_mut() = Page::Settings;
                        *this.ui.set_sec_mut() = 7;
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "切换双语/英文", false)
                    .id("subs-lang")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.prefs.bilingual_mut() = !this.prefs.bilingual();
                        this.save();
                        cx.notify();
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "开启实时识别", false)
                    .id("subs-live")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.toast(
                            "实时识别要本机模型：设置 › 模型管理 里选好模型后由播放器接管",
                            cx,
                        );
                    })),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "更多", false)
                    .id("subs-more")
                    .child(icons::icon("chevron_down", 10., p.muted))
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(crate::app::Sheet::Tools);
                        cx.notify();
                    })),
            );

        let inner = div()
            .w_full()
            .max_w(px(760.))
            .px(px(22.))
            .py(px(20.))
            .rounded(p.r(14.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel2)
            .flex()
            .flex_col()
            .child(
                div()
                    .mb(px(8.))
                    .font_family("Consolas")
                    .text_size(px(10.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .line_height(px(14.))
                    .text_color(p.accent)
                    .child(ui::tracked("SUBTITLES PLUGIN")),
            )
            .child(
                div()
                    .mb(px(8.))
                    .text_size(px(20.))
                    .font_weight(FontWeight::SEMIBOLD)
                    .line_height(px(26.))
                    .text_color(p.bright)
                    .child("字幕已由插件接管"),
            )
            .child(
                div()
                    .mb(px(6.))
                    .text_size(px(12.5))
                    .line_height(px(21.))
                    .text_color(p.muted)
                    .child(format!(
                        "{cues} 句 · {words} 个词级时间点 · 高亮模式 {highlight} · 语言 {lang}"
                    )),
            )
            .child(
                div()
                    .mb(px(16.))
                    .text_size(px(12.5))
                    .line_height(px(21.))
                    .text_color(p.ink)
                    .child(match ep {
                        Some(e) => format!("{} · {}", e.show, short(&e.title, 80)),
                        None => "还没有在播的单集".to_string(),
                    }),
            )
            .child(actions)
            .child(
                div()
                    .mb(px(16.))
                    .text_size(px(12.5))
                    .line_height(px(21.))
                    .text_color(p.ink)
                    .child(format!("桌面字幕：{desk}")),
            )
            .child(
                div()
                    .pt(px(12.))
                    .border_t_1()
                    .border_color(p.line)
                    .text_size(px(11.5))
                    .line_height(px(19.5))
                    .text_color(p.muted)
                    .child("插件停用后，播放器不再加载文字稿、不再显示任何字幕或学习入口，只保留音频和节目信息。"),
            );

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(ui::page_head(
                p,
                "PLUGIN",
                "字幕中心",
                "字幕插件 · 播放器与桌面字幕统一入口",
                div(),
            ))
            .child(
                div()
                    .w_full()
                    .p(px(18.))
                    .border_1()
                    .border_color(p.line)
                    .rounded(p.r(13.))
                    .bg(p.panel)
                    .flex()
                    .flex_col()
                    .child(inner),
            )
    }
}
