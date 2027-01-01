use crate::app::*;
use crate::icons;
use crate::theme::Palette;
use crate::ui;
use gpui::{AnimationExt, Context, Div, div, px};
impl AppState {
    /// 播控台（console）把侧栏搬成 62px 横向顶栏：品牌 + CH 编号的页签 + 右侧操作。
    pub(crate) fn console_strip(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> Div {
        // 真站 `@media (max-width:1100px)`：通道条只留单行标签，CH 号整块收掉
        let compact = vw <= 1260.;
        // 无系统标题栏后总得有一处能抓窗：品牌块（MYTRANSCRIPT）当拖拽把手，
        // 点击不触发任何路由，按住拖就投原生 WM_NCLBUTTONDOWN/HTCAPTION。
        let brand = div()
            .id("strip-brand")
            .flex()
            .items_center()
            .gap(px(8.))
            .pr(px(4.))
            .cursor_pointer()
            .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                crate::winchrome::begin_drag();
            })
            .mr(px(if compact { 10. } else { 18. }))
            .child(
                div()
                    .size(px(26.))
                    .rounded(px(0.))
                    .border_1()
                    .border_color(p.line)
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("brand", 14., p.accent_ink)),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .font_weight(gpui::FontWeight::SEMIBOLD)
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.ink)
                    .child(ui::tracked("MYTRANSCRIPT")),
            );

        let mut nav = div().flex().items_stretch().h_full();
        let mut shown: Vec<(&'static str, &'static str, Page)> = Vec::new();
        for t in Self::nav_items().into_iter() {
            // 真壳 console 条带里没有「收藏」（它只在侧栏那套外壳里）
            if t.1 == "收藏" || t.1 == "字幕中心" {
                continue;
            }
            if self.module_on(t.0) && !self.prefs.nav_hidden().iter().any(|h| h == t.0) {
                shown.push(t);
            }
        }
        // 官方 console 条带末尾只有 CH14 设置（真壳没有「字幕中心」这条路由）
        shown.push(("gear", "设置", Page::Settings));
        // 真壳顶栏「设置」后面还有一条插件页「字幕中心」
        shown.push(("text", "字幕中心", Page::Subs));
        for (i, (icon, label, page)) in shown.into_iter().enumerate() {
            // 真壳 body.player-open 时通道条在、但没有高亮格（播放页不是导航项）
            let active = self.nav_active(&page) && self.ui.page() != Page::Reader;
            let is_current = self.ui.page() == page;
            let hover_v = self.rt.motion().hover_target(label);
            let act_v = if active { 1.0 } else { 0.0 };
            // 动效闭包必须 'static：颜色先拷成副本（Hsla 是 Copy）
            let wash = p.wash();
            let accent = p.accent;
            // 窄屏：40 宽、单行、无 CH 号；宽屏：74 宽、两行（CH 号 + 标签）
            let cell = div()
                .id(("cnav", i))
                .relative()
                .h_full()
                .when(compact, |el| {
                    el.flex().items_center().justify_center().px(px(8.))
                })
                .when(!compact, |el| {
                    el.flex()
                        .flex_col()
                        .justify_center()
                        .gap(px(5.))
                        .px(px(12.))
                        .w(px(74.))
                })
                .border_l_1()
                .border_color(p.line2)
                .cursor_pointer()
                .text_color(if active { p.on_accent } else { p.muted })
                // 悬停洗底（渐变），同时保留 active 时的 accent 实底（下面一层）
                .child(
                    div()
                        .absolute()
                        .top_0()
                        .left_0()
                        .right_0()
                        .bottom_0()
                        .bg(wash.opacity(0.))
                        .with_spring(
                            crate::motion::eid("cnav-hv", label),
                            crate::motion::spring(hover_v),
                            move |d, v| d.bg(wash.opacity(v)),
                        ),
                )
                .child(
                    div()
                        .absolute()
                        .top_0()
                        .left_0()
                        .right_0()
                        .bottom_0()
                        .bg(accent.opacity(0.))
                        .with_spring(
                            crate::motion::eid("cnav-act", label),
                            crate::motion::spring(act_v),
                            move |d, v| d.bg(accent.opacity(v)),
                        ),
                )
                .on_hover(cx.listener(move |this, on: &bool, _, cx| {
                    this.rt.motion().set_hovered(label, *on);
                    cx.notify();
                }))
                .when(!compact, |el| {
                    el.child(
                        div()
                            .font_family("Consolas")
                            .text_size(crate::ui::fs(10.))
                            .text_color(if is_current {
                                p.on_accent.opacity(0.6)
                            } else {
                                p.dim
                            })
                            .child(format!("CH {:02}", i + 1)),
                    )
                })
                .child(div().text_size(crate::ui::fs(11.)).child(label))
                .on_click(cx.listener(move |this, _, _, cx| {
                    let target = page;
                    this.go(target, cx);
                }));
            nav = nav.child(cell);
            let _ = icon;
        }

        div()
            .flex()
            .items_stretch()
            .h(px(62.))
            .flex_shrink_0()
            .px(px(18.))
            .bg(p.nav)
            .border_b_1()
            .border_color(p.line)
            .child(brand)
            .child(nav)
            .child(div().flex_1())
            .child(
                div().flex().items_center().gap(px(10.)).child(
                    div()
                        .id("cnav-rss")
                        .relative()
                        .h(px(24.))
                        .px(px(10.))
                        .border_1()
                        .border_color(p.line)
                        .flex()
                        .items_center()
                        .font_family("Consolas")
                        .text_size(crate::ui::fs(11.))
                        .text_color(
                            self.rt
                                .motion()
                                .hover_color("cnav-rss", p.muted, p.on_accent),
                        )
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            "cnav-rss",
                            gpui::Hsla::from(p.accent),
                            px(0.),
                        ))
                        .child("＋ 添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
            )
    }

    /// 自定义主题 `layout.shell = top` 的顶栏：品牌 + 横向页面标签（无侧栏）。
    pub(crate) fn top_nav(&self, p: &Palette, vw: f32, cx: &mut Context<Self>) -> Div {
        let compact = vw < 1080.;
        let mut nav = div().flex().items_center().gap(px(2.)).min_w(px(0.));
        for (icon, label, page) in Self::nav_items() {
            if !self.module_on(icon) || self.prefs.nav_hidden().iter().any(|h| h == icon) {
                continue;
            }
            let active = self.nav_active(&page) && self.ui.page() != Page::Reader;
            let col = if active { p.accent_ink } else { p.muted };
            let key = format!("tnav-{}", icon);
            nav = nav.child(
                div()
                    .id(("topnav", page as usize))
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(5.))
                    .h(px(32.))
                    .px(px(if compact { 7. } else { 10. }))
                    .rounded(p.r(8.))
                    .when(active, |d| d.bg(p.accent.opacity(0.16)))
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_wash(key, gpui::Hsla::from(p.wash()), p.r(8.)),
                    )
                    .child(icons::icon(icon, 13., col))
                    .when(!compact, |d| {
                        d.child(
                            div()
                                .font_family(p.font())
                                .text_size(crate::ui::fs(11.5))
                                .text_color(col)
                                .child(label),
                        )
                    })
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.go(page, cx);
                    })),
            );
        }
        div()
            .w_full()
            .h(px(54.))
            .flex()
            .items_center()
            .gap(px(8.))
            .px(px(14.))
            .flex_shrink_0()
            .bg(p.nav)
            .border_b_1()
            .border_color(p.nav_line)
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(7.))
                    .flex_none()
                    .mr(px(6.))
                    .child(icons::icon("brand", 15., p.accent_ink))
                    .child(
                        div()
                            .font_family(p.font_mono())
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.nav_in)
                            .child(ui::tracked("MYTRANSCRIPT")),
                    ),
            )
            .child(nav)
            .child(div().flex_1())
    }
}
