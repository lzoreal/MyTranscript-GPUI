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
mod overlay;
mod p20panel;
mod reader_full;
mod reader_page;
mod reader_rails;
mod reader_top;
mod sheet;
mod sheet_arms_a;
mod sheet_arms_b;
mod studysheet;
mod typesheet;
mod vrows;
pub(crate) mod wallpaper;
mod wordpanel;
mod words;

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
}
