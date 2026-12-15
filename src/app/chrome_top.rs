//! 应用顶栏（`topbar`）：品牌 / 页签 / 搜索 / 窗口按钮。
//!
//! 与 [`super::chrome_bar`] 的分工：那边是 console 主题那条 62px 横向播控台，
//! 这边是常规主题的 44 顶栏；两者都通过 `impl AppState` 挂在同一个外壳上。

use crate::app::*;
use crate::icons;
use crate::theme::{Palette, Shell};
use gpui::{Context, Div, FontWeight, Window, div, px, rgb, rgba};

impl AppState {
    pub(crate) fn topbar(&self, p: &Palette, _window: &mut Window, cx: &mut Context<Self>) -> Div {
        let title = match self.ui.page {
            Page::Home => "首页",
            Page::Library => "播客库",
            Page::Show => "节目",
            Page::LocalFiles => "本地文件",
            Page::Downloads => "下载管理",
            Page::Discover => "发现",
            Page::Radio => "电台",
            Page::Search => "搜索",
            Page::Queue => "播放队列",
            Page::History => "收听历史",
            Page::Inbox => "收件箱",
            Page::Stats => "统计与回顾",
            Page::Favorites => "收藏",
            Page::Bookmarks => "书签",
            Page::Video => "视频播放",
            Page::Notes => "笔记",
            Page::Modes => "收听模式",
            Page::Subs => "字幕中心",
            Page::Excerpts => "摘录本",
            Page::Bites => "片段库",
            Page::Settings => "设置",
            Page::Episode => "单集",
            Page::Reader => "阅读",
        };

        let icon_button = |id: &'static str, icon: &'static str| {
            div()
                .id(id)
                .relative()
                .size(px(28.))
                .rounded_full()
                .border_1()
                .border_color(crate::motion::hover_color(id, p.line, p.ink))
                .flex()
                .items_center()
                .justify_center()
                .cursor_pointer()
                .child(crate::motion::hover_wash(
                    id,
                    gpui::Hsla::from(p.wash()),
                    px(999.),
                ))
                .child(icons::icon(icon, 14., p.muted))
        };

        let console = p.shell == Shell::Top;
        // 官方 `html[data-theme="console"] .topbar{height:44px;border-bottom:1px solid var(--line2);
        // background:var(--bg);padding:0 22px}`：左边只一个面包屑词，右边是「搜索我的播客、单集…」
        // 的输入条 + ⓘ / 滑杆两颗方按钮（没有头像）。
        if console {
            let th_label: &'static str = if p.pack == crate::theme::Pack::None {
                p.kind.label()
            } else {
                p.pack.label()
            };
            let th_initial: String = th_label.chars().next().unwrap_or('·').to_string();
            return div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(44.))
                .px(px(22.))
                .border_b_1()
                .border_color(p.line2)
                .bg(p.bg)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .on_mouse_down(gpui::MouseButton::Left, |_, _, _| {
                            crate::winchrome::begin_drag();
                        })
                        .child(
                            div()
                                .font_family(p.font())
                                .text_size(px(11.))
                                .text_color(p.ink)
                                .child(title),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        // 真壳除首页外，顶栏右侧都有一条 392×32 的搜索条（首页没有）
                        .when(self.ui.page != Page::Home, |d| {
                            d.child(
                                div()
                                    .id("tb-console-search")
                                    .relative()
                                    .w(px(392.))
                                    .h(px(32.))
                                    .mr(px(6.))
                                    .rounded(p.r(8.))
                                    .border_1()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .px(px(10.))
                                    .cursor_pointer()
                                    .border_color(crate::motion::hover_color(
                                        "tb-console-search",
                                        p.line,
                                        p.dim,
                                    ))
                                    .child(icons::icon("search", 12., p.muted))
                                    .child(crate::motion::hover_probe(
                                        "tb-console-search",
                                        "tb-console-search",
                                    ))
                                    .child(
                                        div()
                                            .text_size(px(11.5))
                                            .text_color(p.dim)
                                            .child("搜索我的播客、单集…"),
                                    )
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.ui.page = Page::Search;
                                        cx.notify();
                                    })),
                            )
                        })
                        .child(
                            div()
                                .id("tb-console-info")
                                .relative()
                                .size(px(26.))
                                .rounded_full()
                                .border_1()
                                .border_color(p.line)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(crate::motion::hover_wash(
                                    "tb-console-info",
                                    gpui::Hsla::from(p.wash()),
                                    px(999.),
                                ))
                                .child(icons::icon("info", 13., p.muted))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.toast("本地目录 · 无账号 · 数据留在本机", cx)
                                })),
                        )
                        .child(
                            div()
                                .id("tb-console-pill")
                                .relative()
                                .flex()
                                .items_center()
                                .gap(px(6.))
                                .h(px(26.))
                                .px(px(8.))
                                .border_1()
                                .border_color(crate::motion::hover_color(
                                    "tb-console-pill",
                                    p.line,
                                    p.accent_ink,
                                ))
                                .cursor_pointer()
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .text_color(p.accent_ink)
                                        .child(th_initial.clone()),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.dim)
                                        .child(short(th_label, 6)),
                                )
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.cycle_theme();
                                    cx.notify();
                                }))
                                .child(crate::motion::hover_probe(
                                    "tb-console-pill",
                                    "tb-console-pill",
                                )),
                        )
                        .child(div().w(px(1.)).h(px(18.)).bg(p.line2))
                        .child(
                            div()
                                .id("tb-win-min")
                                .relative()
                                .w(px(34.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(crate::motion::hover_wash(
                                    "tb-win-min",
                                    gpui::Hsla::from(p.wash()),
                                    px(0.),
                                ))
                                .child(icons::icon("win_min", 12., p.dim))
                                .on_click(cx.listener(|_, _, window, _| window.minimize_window())),
                        )
                        .child(
                            div()
                                .id("tb-win-max")
                                .relative()
                                .w(px(34.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(crate::motion::hover_wash(
                                    "tb-win-max",
                                    gpui::Hsla::from(p.wash()),
                                    px(0.),
                                ))
                                .child(icons::icon("win_max", 11., p.dim))
                                .on_click(cx.listener(|_, _, window, _| {
                                    window.toggle_fullscreen();
                                })),
                        )
                        .child(
                            div()
                                .id("tb-win-close")
                                .relative()
                                .w(px(40.))
                                .h_full()
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(crate::motion::hover_wash(
                                    "tb-win-close",
                                    gpui::Hsla::from(rgb(0xc4503c)),
                                    px(0.),
                                ))
                                .child(icons::icon("x", 12., p.dim))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    // 关窗前把写档队列排空（最多 1.5s）；没写完也照退，
                                    // 内存态已经是最新的，最坏是这一轮丢一份非关键存档。
                                    this.flush_store();
                                    cx.quit()
                                })),
                        ),
                );
        }
        div()
            .flex()
            .items_center()
            .justify_between()
            .h(px(if console {
                44.
            } else if p.pack.island() {
                54.
            } else {
                70.
            }))
            .px(px(if console { 22. } else { 28. }))
            .when(p.pack.island(), |d| {
                d.relative()
                    .mx(px(12.))
                    .mt(px(12.))
                    .rounded(px(18.))
                    .border_1()
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(20.))
                            .right(px(20.))
                            .h(px(1.))
                            .bg(rgba(0xffffff2b)),
                    )
            })
            .when(!p.pack.island(), |d| d.border_b_1())
            .border_color(match p.kind {
                // news `.topbar` 是 1px ink；plate/console 用 line2；其余 line
                crate::theme::Kind::News => p.ink,
                crate::theme::Kind::Plate | crate::theme::Kind::Console => p.line2,
                _ => p.line,
            })
            .bg(p.bg)
            .child(
                div()
                    .id("tb-panel")
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .cursor_pointer()
                    .on_mouse_down(gpui::MouseButton::Left, |_, _window, _| {
                        crate::winchrome::begin_drag();
                    })
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sidebar = !this.prefs.sidebar;
                        cx.notify();
                    }))
                    .child(icons::icon("panel", 17., p.muted))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(7.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .font_weight(FontWeight::MEDIUM)
                                    .child(title),
                            )
                            .child(div().text_size(px(10.5)).text_color(p.muted).child(format!(
                                "· {}",
                                if self.prefs.pack == crate::theme::Pack::None {
                                    self.prefs.kind.label()
                                } else {
                                    self.prefs.pack.label()
                                }
                            ))),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        div()
                            .id("tb-search")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.go(Page::Search, cx);
                            }))
                            .child(icon_button("tb-search-i", "search")),
                    )
                    .child(
                        div()
                            .id("tb-theme")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.cycle_theme();
                                cx.notify();
                            }))
                            .child(icon_button(
                                "tb-theme-i",
                                if p.dark { "sun" } else { "moon" },
                            )),
                    )
                    .child(
                        div()
                            .size(px(28.))
                            .rounded_full()
                            .bg(p.ink)
                            .text_color(p.bg)
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(px(11.))
                            .font_weight(FontWeight::BOLD)
                            .child("M"),
                    ),
            )
    }
}
