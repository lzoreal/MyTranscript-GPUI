//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn page_subs_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let (cues, words) = self
            .rt
            .doc
            .as_ref()
            .map(|d| {
                (
                    d.cues.len(),
                    d.cues.iter().map(|c| c.words.len()).sum::<usize>(),
                )
            })
            .unwrap_or((0, 0));
        let ep = self.current_episode().cloned();
        let lang = if self.prefs.bilingual {
            "中英双语"
        } else {
            "英文"
        };
        let highlight = if self.prefs.word_mode {
            "逐词"
        } else {
            "逐句"
        };
        let desk = if self.ui.player_open {
            "播放中"
        } else {
            "未开始"
        };

        let btn = |label: &'static str, primary: bool| {
            div()
                .id(format!("subs-{}", label))
                .relative()
                .h(px(34.))
                .px(px(14.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(crate::motion::hover_color(
                    format!("subs-{label}"),
                    if primary { p.accent } else { p.line },
                    p.accent,
                ))
                .flex()
                .items_center()
                .text_size(px(11.5))
                .text_color(if primary { p.accent_ink } else { p.ink })
                .cursor_pointer()
                .child(label)
                .child(crate::motion::hover_probe(
                    format!("subs-{label}"),
                    format!("subs-{label}"),
                ))
        };

        let actions = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .mt(px(16.))
            .child(
                btn("打开播放器", true).on_click(cx.listener(|this, _, _, cx| {
                    this.ui.player_open = true;
                    cx.notify();
                })),
            )
            .child(
                btn("字幕与阅读设置", false).on_click(cx.listener(|this, _, _, cx| {
                    this.ui.page = Page::Settings;
                    this.ui.set_sec = 7;
                    cx.notify();
                })),
            )
            .child(
                btn("切换双语/英文", false).on_click(cx.listener(|this, _, _, cx| {
                    this.prefs.bilingual = !this.prefs.bilingual;
                    this.save();
                    cx.notify();
                })),
            )
            .child(
                btn("开启实时识别", false).on_click(cx.listener(|this, _, _, cx| {
                    this.toast(
                        "实时识别要本机模型：设置 › 模型管理 里选好模型后由播放器接管",
                        cx,
                    );
                })),
            )
            .child(btn("更多", false).on_click(cx.listener(|this, _, _, cx| {
                this.ui.sheet = Some(crate::app::Sheet::Tools);
                cx.notify();
            })));

        let card = div()
            .mt(px(20.))
            .w_full()
            .max_w(px(780.))
            .p(px(22.))
            .rounded(p.r(12.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .flex()
            .flex_col()
            .child(
                div()
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(ui::tracked("SUBTITLES PLUGIN")),
            )
            .child(
                div()
                    .mt(px(10.))
                    .text_size(px(19.))
                    .font_weight(FontWeight::BOLD)
                    .text_color(p.bright)
                    .child("字幕已由插件接管"),
            )
            .child(
                div()
                    .mt(px(8.))
                    .text_size(px(11.5))
                    .text_color(p.soft)
                    .child(format!(
                        "{cues} 句 · {words} 个词级时间点 · 高亮模式 {highlight} · 语言 {lang}"
                    )),
            )
            .child(
                div()
                    .mt(px(6.))
                    .text_size(px(11.5))
                    .text_color(p.ink)
                    .child(match ep {
                        Some(e) => format!("{} · {}", e.show, short(&e.title, 80)),
                        None => "还没有在播的单集".to_string(),
                    }),
            )
            .child(actions)
            .child(
                div()
                    .mt(px(12.))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(format!("桌面字幕：{desk}")),
            )
            .child(
                div()
                    .mt(px(22.))
                    .pt(px(14.))
                    .border_t_1()
                    .border_color(p.line2)
                    .text_size(px(10.5))
                    .text_color(p.dim)
                    .child("插件停用后，播放器不再加载文字稿、不再显示任何字幕或学习入口，只保留音频和节目信息。"),
            );

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(Self::con_head(
                p,
                "PLUGIN",
                "字幕中心",
                "字幕插件 · 播放器与桌面字幕统一入口",
                div(),
            ))
            .child(card)
    }

}
