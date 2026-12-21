//! 播放器覆盖层、底部浮层、单集页。
use crate::app::AppState;
use crate::theme::Palette;
use gpui::prelude::*;
mod adspanel;
mod askpanel;
mod chapters;
mod drawer_episodes;
mod drawer_tools;
mod episode;
mod episode_console;
mod intensive;
mod live;
mod mindmap;
mod overlay;
mod overview;
mod p20panel;
mod reader_full;
mod reader_page;
mod reader_rails;
mod reader_top;
mod sheet;
mod sheet_arms_a;
mod sheet_arms_b;
mod speakers;
mod studysheet;
mod typesheet;
mod vrows;
pub(crate) mod wallpaper;
mod wordpanel;
mod words;

/// 浮岛主题（Glass2 / LiquidGlass）真壳 `.card` 材质：圆角 + 玻璃描边 + 斜向渐变底。
/// 用于单集页自定义插件卡（广告区间 / 本集问答 / AI 概览 / 简介）与阅读页卡片，
/// 保证保留功能与真壳卡片同一套视觉语言；其它主题原样返回。
pub(super) fn island_glass(p: &Palette, d: gpui::Div) -> gpui::Div {
    match p.pack {
        crate::theme::Pack::Glass2 => d
            .rounded(gpui::px(22.))
            .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
            .bg(gpui::linear_gradient(
                160.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff8f(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff42(), 1.),
            )),
        crate::theme::Pack::LiquidGlass => d
            .rounded(gpui::px(26.))
            .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
            .bg(gpui::linear_gradient(
                155.,
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
            )),
        _ => d,
    }
}

impl AppState {
    /// 没有文字稿时的占位（对照真壳 `NO TRANSCRIPT` / 正在加载字幕… 空态）：
    /// 拉稿中 / 这一集本身没有字幕稿 / 「文字稿」模块被关掉 三种文案分开。
    pub(crate) fn doc_placeholder(&self, ep: &crate::data::Episode, p: &Palette) -> gpui::Div {
        use gpui::{div, px};
        let (title, note) = if !self.module_on("transcript") {
            ("NO TRANSCRIPT", "文字稿模块已在设置里关闭")
        } else if ep.transcript_url.is_empty() {
            ("NO TRANSCRIPT", "这一集还没有文字稿")
        } else if self.rt.doc_fetch().as_deref() == Some(ep.id.as_str()) {
            ("NO TRANSCRIPT", "正在加载字幕…")
        } else {
            ("NO TRANSCRIPT", "字幕稿不可用")
        };
        div()
            .w_full()
            .flex()
            .flex_col()
            .items_center()
            .py(px(56.))
            .gap(px(10.))
            .child(
                div()
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(crate::ui::tracked(title)),
            )
            .child(
                div()
                    .w_full()
                    .max_w(px(420.))
                    .px(px(20.))
                    .py(px(34.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(10.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    .text_size(px(13.))
                    .text_color(p.muted)
                    .child(note),
            )
    }

    /// 阅读页/播放器没有当前单集时的空态：说明原因并给可点的目的地，
    /// 不再在页面左上角留一行裸文字。
    pub(crate) fn reader_empty_state(
        &self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> gpui::Div {
        use crate::app::Page;
        use gpui::{FontWeight, div, px};
        let btn = |id: &'static str, label: &'static str, primary: bool| {
            let bg = if primary {
                p.accent
            } else {
                crate::theme::tokens::fixed_rgba_ffffff12()
            };
            let fg = if primary {
                crate::theme::tokens::fixed_rgb_140b0a()
            } else {
                p.ink
            };
            div()
                .id(id)
                .px(px(18.))
                .py(px(9.))
                .rounded_full()
                .bg(bg)
                .border_1()
                .border_color(if primary {
                    crate::theme::tokens::clear()
                } else {
                    crate::theme::tokens::fixed_rgba_ffffff26()
                })
                .cursor_pointer()
                .text_size(px(12.))
                .font_weight(FontWeight::BOLD)
                .text_color(fg)
                .hover(|d| d.opacity(0.86))
                .child(label)
        };
        div()
            .size_full()
            .min_h(px(420.))
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(12.))
            .bg(p.bg)
            .child(
                div()
                    .size(px(54.))
                    .rounded_full()
                    .bg(crate::theme::tokens::fixed_rgba_ffffff0d())
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff1c())
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(crate::icons::icon("waves", 22., p.accent)),
            )
            .child(
                div()
                    .text_size(px(17.))
                    .font_weight(FontWeight::EXTRA_BOLD)
                    .text_color(p.ink)
                    .child("还没有在播的单集"),
            )
            .child(
                div()
                    .max_w(px(340.))
                    .text_center()
                    .text_size(px(12.))
                    .line_height(px(19.))
                    .text_color(p.muted)
                    .child("从播客库或发现页挑一集开始播放，阅读页会自动打开这一集的文字稿。"),
            )
            .child(
                div()
                    .mt(px(4.))
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        btn("reader-empty-lib", "去播客库", true)
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx))),
                    )
                    .child(
                        btn("reader-empty-home", "回首页", false)
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Home, cx))),
                    ),
            )
    }
}
