use crate::app::*;
use crate::icons;
use crate::theme::{Palette, Shell};
use crate::ui::{self};
use gpui::{AnimationExt, Context, Div, FontWeight, Window, div, px, rgb, rgba};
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
                    .child(icons::icon("panel", 14., p.accent_ink)),
            )
            .child(
                div()
                    .font_family("Consolas")
                    .text_size(px(11.))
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
            if self.module_on(t.0) && !self.prefs.nav_hidden.iter().any(|h| h == t.0) {
                shown.push(t);
            }
        }
        // 官方 console 条带末尾只有 CH14 设置（真壳没有「字幕中心」这条路由）
        shown.push(("gear", "设置", Page::Settings));
        // 真壳顶栏「设置」后面还有一条插件页「字幕中心」
        shown.push(("text", "字幕中心", Page::Subs));
        for (i, (icon, label, page)) in shown.into_iter().enumerate() {
            // 真壳 body.player-open 时通道条在、但没有高亮格（播放页不是导航项）
            let active = self.nav_active(&page) && self.ui.page != Page::Reader;
            let is_current = self.ui.page == page;
            let hover_v = crate::motion::hover_target(label);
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
                .on_hover(cx.listener(move |_this, on: &bool, _, cx| {
                    crate::motion::set_hovered(label, *on);
                    cx.notify();
                }))
                .when(!compact, |el| {
                    el.child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(if is_current {
                                p.on_accent.opacity(0.6)
                            } else {
                                p.dim
                            })
                            .child(format!("CH {:02}", i + 1)),
                    )
                })
                .child(div().text_size(px(11.)).child(label))
                .on_click(cx.listener(move |this, _, _, cx| {
                    let target = page.clone();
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
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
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
                            .text_size(px(11.))
                            .text_color(crate::motion::hover_color(
                                "cnav-rss",
                                p.muted,
                                p.on_accent,
                            ))
                            .cursor_pointer()
                            .child(crate::motion::hover_wash(
                                "cnav-rss",
                                gpui::Hsla::from(p.accent),
                                px(0.),
                            ))
                            .child("＋ 添加 RSS")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.sheet = Some(Sheet::AddRss);
                                cx.notify();
                            })),
                    )
                    .when(!compact, |el| {
                        el.child(crate::motion::hover_fade(
                            "cnav-theme",
                            p.line2,
                            p.accent_ink,
                            p.muted,
                            p.accent_ink,
                        )(
                            div()
                                .id("cnav-theme")
                                .size(px(26.))
                                .border_1()
                                .border_color(p.line2)
                                .flex()
                                .items_center()
                                .justify_center()
                                .cursor_pointer()
                                .child(icons::icon(
                                    if p.dark { "sun" } else { "moon" },
                                    13.,
                                    gpui::Rgba::from(crate::motion::hover_color(
                                        "cnav-theme",
                                        p.muted,
                                        p.accent_ink,
                                    )),
                                ))
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.cycle_theme();
                                    cx.notify();
                                })),
                        ))
                    })
                    .when(!compact, |el| {
                        el.child(
                            div()
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .text_color(p.dim)
                                .child(ui::tracked(if p.pack == crate::theme::Pack::None {
                                    p.kind.label()
                                } else {
                                    p.pack.label()
                                })),
                        )
                    }),
            )
    }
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
