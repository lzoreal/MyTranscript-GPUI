//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use gpui::{AnimationExt, AnyElement, BoxShadow, Context, Div, MouseButton, div, px};
impl AppState {
    pub fn sheet_overlay(&mut self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> AnyElement {
        let cur = self.ui.sheet();
        let closing = self.ui.sheet_closing();
        if cur.is_none() && closing.is_none() {
            return div().into_any_element();
        }
        let ghost = closing.map(|(kind, cg)| self.sheet_ghost_layer(kind, cg, p, vw, cx));
        match (cur, ghost) {
            (Some(kind), Some(g)) => div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .child(g)
                .child(self.sheet_render(kind, p, vw, cx))
                .into_any_element(),
            (Some(kind), None) => self.sheet_render(kind, p, vw, cx),
            (None, Some(g)) => div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .child(g)
                // 退场残影只负责看，不接收鼠标/滚轮：盖一层无 handler 的 occlude 拦截命中。
                .child(
                    div()
                        .id("sheet-ghost-block")
                        .absolute()
                        .top_0()
                        .left_0()
                        .size_full()
                        .occlude(),
                )
                .into_any_element(),
            (None, None) => div().into_any_element(),
        }
    }
    pub(crate) fn sheet_render(
        &mut self,
        kind: Sheet,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        match kind {
            Sheet::Tools => self.tools_drawer(p, vw, cx),
            Sheet::Chapters => self.chapters_popover(p, cx),
            Sheet::Queue => self.episodes_drawer(p, cx),
            Sheet::Type => self.typesheet(p, cx),
            _ => {
                let (title, tail) = self.sheet_title(kind);
                let body = self.sheet_body(kind, p, cx);
                self.sheet_frame(kind, title, &tail, body, p, cx)
            }
        }
    }
    /// 真壳关闭浮层时的退出过渡：面板淡出 + 沿入场方向退回（`anim-sheet` 180ms / `anim-drawer` 240ms）。
    /// 内部渲染跳过该浮层自己的入场动画，只让外层包装做反向残影动画。
    fn sheet_ghost_layer(
        &mut self,
        kind: Sheet,
        cg: u64,
        p: &Palette,
        vw: f32,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        *self.ui.sheet_ghost_mut() = true;
        let inner = self.sheet_render(kind, p, vw, cx);
        *self.ui.sheet_ghost_mut() = false;
        let dur = crate::app::sheet_close_ms(kind);
        let drawer = kind == Sheet::Queue;
        let dist = match kind {
            Sheet::Queue => 375.36,
            Sheet::Chapters => 6.0,
            _ => 8.0,
        };
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .child(inner)
            .with_animation(
                ("sheet-closing", cg),
                gpui::Animation::new(crate::motion::anim_dur(dur)).with_easing(|d| d * d),
                move |el, t| {
                    let el = if drawer {
                        el.left(px(dist * t))
                    } else {
                        el.top(px(dist * t))
                    };
                    el.opacity(1.0 - t)
                },
            )
            .into_any_element()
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
            Sheet::Queue => ("播放队列", String::new()),
            Sheet::Speed => ("倍速", String::new()),
            Sheet::ExportSub => ("导出字幕", String::new()),
            Sheet::Downloads => ("下载管理", String::new()),
            Sheet::AddRss => ("添加 RSS", String::new()),
            Sheet::AddPlaylist => (
                "加入播放列表",
                format!("{} 个列表", self.library.playlists().len()),
            ),
            Sheet::NoteShow => ("关联节目", String::new()),
            Sheet::RadioQ => ("搜索电台", String::new()),
            Sheet::AddStation => ("添加直播流", String::new()),
            Sheet::StationDetail => {
                let d = self.ui.radio_detail();
                let name = self
                    .find_station("", &d.url)
                    .map(|s| s.name)
                    .unwrap_or_default();
                ("电台", name)
            }
            // 节目名在 hero 里已经是大标题，浮层头不再重复。
            Sheet::PodcastDetail => ("播客详情", String::new()),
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
            Sheet::Tools => ("更多", String::new()),
            Sheet::Sleep => {
                let label = self.sleep_tile_label();
                (
                    "睡眠定时",
                    if label == "睡眠" {
                        String::new()
                    } else {
                        label
                    },
                )
            }
        }
    }
    pub(crate) fn sheet_body(&mut self, kind: Sheet, p: &Palette, cx: &mut Context<Self>) -> Div {
        let detail = kind == Sheet::PodcastDetail;
        let body = div()
            .flex()
            .flex_col()
            .gap(px(if detail { 0. } else { 6. }))
            .mt(px(if detail { 0. } else { 10. }))
            .min_h(px(if detail { 0. } else { 120. }));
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
            Sheet::StationDetail => self.sheet_arm_station_detail(body, p, cx),
            Sheet::PodcastDetail => self.sheet_arm_podcast_detail(body, p, cx),
            Sheet::NoteShow => self.sheet_arm_note_show(body, p, cx),
            Sheet::Tools => self.sheet_arm_tools(body, p, cx),
            Sheet::Sleep => self.sheet_arm_sleep(body, p, cx),
        }
    }
    /// 真壳 `.modal-card`：width min(600px,100%) / padding 20 / radius 8（播控台覆盖成 0）。
    /// 播客详情例外：加宽到 640、面板不带内边距，让 hero 底色铺满整张卡。
    pub(crate) fn sheet_frame(
        &self,
        kind: Sheet,
        title: &str,
        tail: &str,
        body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let detail = kind == Sheet::PodcastDetail;
        let mut shadows = vec![
            BoxShadow::new(px(0.), px(18.), p.shadow().into()).blur_radius(px(48.)),
        ];
        if detail && p.dark {
            // 详情浮层：在常规投影下再垫一层主题强调色的极淡辉光，把暗红 hero 从背景里托起来。
            shadows.push(
                BoxShadow::new(px(0.), px(10.), p.accent.opacity(0.16).into())
                    .blur_radius(px(42.)),
            );
        }
        let panel = div()
            .w(px(if detail { 640. } else { 600. }))
            .when(detail, |d| d.overflow_hidden())
            .when(!detail, |d| d.p(px(20.)))
            .rounded(p.r(8.))
            .bg(p.overlay_bg())
            .border_1()
            .border_color(p.hair())
            .shadow(shadows)
            .flex()
            .flex_col()
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .when(detail, |d| d.px(px(22.)).py(px(14.)))
                    .child(
                        div()
                            .flex()
                            .gap(px(8.))
                            .when(detail, |d| d.items_center())
                            .when(!detail, |d| d.items_end())
                            // 详情浮层标题前加一枚主题强调色小方块，对应监控美学的 REC 标识。
                            .when(detail && p.dark, |d| {
                                d.child(div().size(px(6.)).rounded(px(1.)).bg(p.accent))
                            })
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
                                .size(px(32.))
                                .rounded_full()
                                .border_1()
                                .border_color(p.line)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(icons::icon("x", 12., p.muted)),
                        )
                        .tooltip(crate::ui::tip("关闭浮层（Esc）"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = None;
                            cx.notify();
                        })),
                    ),
            )
            .child(body);

        // 浮层入场：面板淡入 + 上浮 14px，背景同时淡入。
        // id 里带 sheet_gen：同一浮层开着时不会反复播；换浮层才会重来一次。
        let ghost = self.ui.sheet_ghost();
        let panel = panel.on_mouse_down(
            MouseButton::Left,
            cx.listener(|_this, _, _, cx| {
                cx.stop_propagation();
            }),
        );
        let panel = panel.with_animation(
            ("sheet-panel", self.ui.sheet_gen()),
            gpui::Animation::new(crate::motion::anim_dur(if ghost { 1 } else { 200 }))
                .with_easing(gpui::ease_out_quint()),
            move |el, t| {
                if ghost {
                    el.opacity(1.0)
                } else {
                    el.opacity(t).relative().top(px(14.0 * (1.0 - t)))
                }
            },
        );

        let ghost_bd = ghost;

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
            .bg(p.overlay_scrim(crate::theme::tokens::black_40()))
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
                gpui::Animation::new(crate::motion::anim_dur(if ghost_bd { 1 } else { 160 })),
                move |el, t| {
                    if ghost_bd {
                        el.opacity(1.0)
                    } else {
                        el.opacity(t)
                    }
                },
            )
            .into_any_element()
    }
}
