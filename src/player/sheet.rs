//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{AnimationExt, AnyElement, BoxShadow, Context, Div, MouseButton, div, px};
impl AppState {
    pub fn sheet_overlay(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(kind) = self.ui.sheet() else {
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
        let (title, tail) = self.sheet_title(kind);
        let body = self.sheet_body(kind, p, cx);
        self.sheet_frame(title, &tail, body, p, cx)
    }
    pub(crate) fn sheet_title(&self, kind: Sheet) -> (&'static str, String) {
        match kind {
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
            Sheet::ExportSub => ("导出字幕", String::new()),
            Sheet::Downloads => ("下载管理", "离线可用".to_string()),
            Sheet::AddRss => ("添加 RSS", "订阅源 URL".to_string()),
            Sheet::AddPlaylist => (
                "加入播放列表",
                format!("{} 个列表", self.library.playlists().len()),
            ),
            Sheet::NoteShow => ("关联节目", "只列已订阅".to_string()),
            Sheet::RadioQ => ("搜索电台", "radio-browser · 目录检索".to_string()),
            Sheet::AddStation => ("添加直播流", "自建电台".to_string()),
            Sheet::Type => ("阅读排版", String::new()),
            Sheet::Builtin => {
                let n = self.library.catalog().shows.len();
                let on = self
                    .library
                    .catalog()
                    .shows
                    .iter()
                    .filter(|s| self.library.subscribed().contains(&s.slug))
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
                    .intensive()
                    .get(&k)
                    .map(|v| v.iter().filter(|b| **b).count())
                    .unwrap_or(0);
                ("精听四步", format!("{n}/4"))
            }
            Sheet::Tools => ("更多", "播放工具".to_string()),
        }
    }
    pub(crate) fn sheet_body(&mut self, kind: Sheet, p: &Palette, cx: &mut Context<Self>) -> Div {
        let body = div()
            .flex()
            .flex_col()
            .gap(px(6.))
            .mt(px(10.))
            .min_h(px(120.));
        match kind {
            Sheet::AddPlaylist => self.sheet_arm_add_playlist(body, p, cx),
            Sheet::Chapters => self.sheet_arm_chapters(body, p, cx),
            Sheet::Queue => self.sheet_arm_queue(body, p, cx),
            Sheet::Type => self.sheet_arm_type(body, p, cx),
            Sheet::Speed => self.sheet_arm_speed(body, p, cx),
            Sheet::ExportSub => self.sheet_arm_export_sub(body, p, cx),
            Sheet::Downloads => self.sheet_arm_downloads(body, p, cx),
            Sheet::AddRss => self.sheet_arm_add_rss(body, p, cx),
            Sheet::Builtin => self.sheet_arm_builtin(body, p, cx),
            Sheet::RadioQ => self.sheet_arm_radio_q(body, p, cx),
            Sheet::AddStation => self.sheet_arm_add_station(body, p, cx),
            Sheet::NoteShow => self.sheet_arm_note_show(body, p, cx),
            Sheet::Intensive => self.sheet_arm_intensive(body, p, cx),
            Sheet::Tools => self.sheet_arm_tools(body, p, cx),
        }
    }
    /// 真壳 `.modal-card`：width min(600px,100%) / padding 20 / radius 8（播控台覆盖成 0）。
    pub(crate) fn sheet_frame(
        &self,
        title: &str,
        tail: &str,
        body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> AnyElement {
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
                        self.rt
                            .motion()
                            .hover_fade("sheet-x", p.line, p.ink, p.muted, p.muted)(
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
                                .child(icons::icon("x", 12., p.muted)),
                        )
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = None;
                            cx.notify();
                        })),
                    ),
            )
            .child(body);

        // 浮层入场：面板淡入 + 上浮 14px，背景同时淡入。
        // id 里带 sheet_gen：同一浮层开着时不会反复播；换浮层才会重来一次。
        let panel = panel.on_mouse_down(MouseButton::Left, cx.listener(|_this, _, _, _cx| {}));
        let panel = panel.with_animation(
            ("sheet-panel", self.ui.sheet_gen()),
            gpui::Animation::new(std::time::Duration::from_millis(200))
                .with_easing(gpui::ease_out_quint()),
            |el, t| el.opacity(t).relative().top(px(14.0 * (1.0 - t))),
        );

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
            .bg(crate::theme::tokens::black_40())
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    *this.ui.sheet_mut() = None;
                    cx.notify();
                }),
            )
            .child(panel)
            .with_animation(
                ("sheet-backdrop", self.ui.sheet_gen()),
                gpui::Animation::new(std::time::Duration::from_millis(160)),
                |el, t| el.opacity(t),
            )
            .into_any_element()
    }
}
