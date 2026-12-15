//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, BoxShadow, MouseButton, div, px};
impl AppState {
    /// 真壳「更多」抽屉：右上角 386 宽，播放 / 视图 / 学习与 AI / 声音与识别 四段双列。
    pub(crate) fn tools_drawer(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> AnyElement {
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
                    ("study", "AI 学英语"),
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

        let mut panel = div().flex().flex_col().gap(px(4.)).flex_shrink_0().child(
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
                        .relative()
                        .size(px(22.))
                        .rounded_full()
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            "tools-x",
                            gpui::Hsla::from(p.wash()),
                            px(999.),
                        ))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = None;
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
                        .relative()
                        .w(px(171.))
                        .h(px(35.))
                        .px(px(10.))
                        .rounded(p.r(8.))
                        .border_1()
                        .border_color(self.rt.motion().hover_color(
                            format!("tool-{label}"),
                            p.line,
                            p.muted,
                        ))
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .text_size(px(11.5))
                        .text_color(p.ink)
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            format!("tool-{label}"),
                            gpui::Hsla::from(p.wash()),
                            p.r(8.),
                        ))
                        .child(icons::icon(ico, 13., p.muted))
                        .child(*label)
                        // down 也停在自己的节点上：只靠面板根 stop 时，click 的落点会被算到
                        // 面板那一层，tile 的 on_click 收不到（第一版就栽在这）
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|_, _, _, cx| cx.stop_propagation()),
                        )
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
                cx.listener(|this, _ev: &gpui::MouseDownEvent, _, cx| {
                    *this.ui.sheet_mut() = None;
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
                    .on_mouse_down(
                        MouseButton::Left,
                        cx.listener(|_, _ev: &gpui::MouseDownEvent, _, cx| {
                            cx.stop_propagation();
                        }),
                    ),
            )
            .into_any_element()
    }

    pub(crate) fn tools_action(&mut self, label: &'static str, cx: &mut gpui::Context<Self>) {
        match label {
            "剧集信息" => {
                *self.ui.sheet_mut() = None;
                *self.ui.page_mut() = crate::app::Page::Episode;
            }
            "全部单集" => *self.ui.sheet_mut() = Some(Sheet::Queue),
            "本集章节" => *self.ui.sheet_mut() = Some(Sheet::Chapters),
            "睡眠" => {
                *self.ui.sheet_mut() = None;
                self.sleep_cycle(cx);
            }
            "沉浸阅读" => {
                *self.ui.sheet_mut() = None;
                *self.ui.player_open_mut() = false;
                *self.ui.page_mut() = crate::app::Page::Reader;
            }
            "阅读排版" => {
                *self.ui.sheet_mut() = Some(Sheet::Type);
            }
            "外观与主题" => {
                *self.ui.sheet_mut() = None;
                *self.ui.page_mut() = crate::app::Page::Settings;
                *self.ui.set_sec_mut() = 8;
            }
            "壁纸模式" => {
                // 真壳 `#wallpaperBtn`：全屏壁纸模式（只留字幕、暂停和退出），与主题包无关
                *self.ui.sheet_mut() = None;
                self.wallpaper_toggle(cx);
                return;
            }
            "悬浮窗" => {
                // 真壳 `#floatBtn` → `invoke('open_mini')`：344×132 置顶迷你窗
                *self.ui.sheet_mut() = None;
                self.toggle_float(cx);
            }
            "导出字幕" => {
                *self.ui.sheet_mut() = None;
                self.share_action(1, cx);
                return;
            }
            "AI 学英语" => {
                // 真壳 `#studyBtn` → `openStudySheet()`：先收抽屉，再开 430 宽浮层
                *self.ui.sheet_mut() = None;
                self.study_open(None, cx);
            }
            "分享当前句" => {
                *self.ui.sheet_mut() = None;
                self.share_cue_card(cx);
            }
            "收藏句子" => {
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
            "音量上限" => {
                *self.ui.sheet_mut() = None;
                *self.ui.page_mut() = crate::app::Page::Settings;
                *self.ui.set_sec_mut() = 0;
            }
            "实时识别" | "自动翻译" => {
                *self.ui.sheet_mut() = None;
                *self.ui.page_mut() = crate::app::Page::Settings;
                *self.ui.set_sec_mut() = 1;
            }
            _ => {}
        }
        cx.notify();
    }
}
