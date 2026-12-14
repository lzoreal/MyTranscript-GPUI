use crate::app::*;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnimationExt, AnyElement, Context, Div, FontWeight, div, px, rgb, rgba};
impl AppState {
    pub(crate) fn nav_row(
        &self,
        p: &Palette,
        icon: &'static str,
        label: &'static str,
        page: Page,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let active = self.nav_active(&page);
        // `.nav button.active`：默认 accent 24% 洗底 + 左 2px accent 竖条；apple / spotify 各自覆盖
        let (act_bg, act_fg, act_ico) = match p.kind {
            crate::theme::Kind::Apple => (rgba(0xefe4f8ff), rgb(0x7d2bbd), rgb(0x7d2bbd)),
            crate::theme::Kind::Spotify => (rgb(0x1f1f1f), rgb(0xffffffff), p.accent),
            crate::theme::Kind::News => (p.ink.opacity(0.06), p.ink, p.accent_ink),
            _ => (p.accent.opacity(0.24), p.nav_in, p.accent_ink),
        };
        let radius = if p.sharp { px(0.) } else { px(6.) };
        let hover_v = crate::motion::hover_target(label);
        let act_v = if active { 1.0 } else { 0.0 };
        // 动效闭包必须 'static：颜色先拷成副本
        let wash = p.wash();
        let act_bg_owned = act_bg;
        div()
            .id(label)
            .relative()
            .flex()
            .items_center()
            .gap(px(12.))
            .h(px(30.))
            .mb(px(4.))
            .px(px(12.))
            .rounded(radius)
            .cursor_pointer()
            .text_size(px(12.5))
            .when(active, |el| {
                el.border_l_1()
                    .border_color(if p.kind == crate::theme::Kind::News {
                        p.accent2
                    } else {
                        p.accent
                    })
                    .pl(px(11.))
                    .text_color(act_fg)
            })
            .when(!active, |el| el.text_color(p.muted))
            // 悬停洗底：弹簧 0→1 渐变（`.hover()` 是瞬时样式，没有过渡）
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .rounded(radius)
                    .bg(wash.opacity(0.))
                    .with_spring(
                        crate::motion::eid("nav-hv", label),
                        crate::motion::spring(hover_v),
                        move |d, v| d.bg(wash.opacity(v)),
                    ),
            )
            // 当前页底色：换页时旧格 1→0、新格 0→1，两格交叉淡入淡出
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .rounded(radius)
                    .bg(act_bg_owned.opacity(0.))
                    .with_spring(
                        crate::motion::eid("nav-act", label),
                        crate::motion::spring(act_v),
                        move |d, v| d.bg(act_bg_owned.opacity(v)),
                    ),
            )
            .on_hover(cx.listener(move |_this, on: &bool, _, cx| {
                crate::motion::set_hovered(label, *on);
                cx.notify();
            }))
            // 按下反馈：GPUI 的 .active() 是即时样式（按下即深一档），作为点击确认
            .active(|s| s.bg(p.ink.opacity(0.04)))
            .child(icons::icon(
                icon,
                16.,
                if active { act_ico } else { p.muted },
            ))
            .child(label.to_string())
            .on_click(cx.listener(move |this, _, _, cx| {
                let target = page.clone();
                this.go(target, cx);
            }))
            .into_any_element()
    }
    pub(crate) fn sidebar(&self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let section = |title: &'static str| {
            div()
                .pt(px(10.))
                .pb(px(10.))
                .px(px(12.))
                .text_size(px(10.5))
                .text_color(p.muted)
                .child(title)
        };

        let brand = div()
            .flex()
            .items_center()
            .gap(px(12.))
            .px(px(10.))
            .pb(px(24.))
            .child(
                div()
                    .size(px(38.))
                    .rounded(p.r(8.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.ink)
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(icons::icon("panel", 19., p.ink)),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .text_size(px(19.))
                            .font_weight(FontWeight::BOLD)
                            .child("MyTranscript"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(ui::tracked("Listen · Read")),
                    ),
            );

        // 侧栏顺序与显隐：设置页「侧边栏」面板改 `sidebar_order` / `nav_hidden`，
        // 模块开关关掉的入口这里直接不画。
        let base = Self::nav_items();
        let mut ordered: Vec<(&'static str, &'static str, Page)> = Vec::new();
        for id in self.prefs.sidebar_order.iter() {
            if let Some(t) = base.iter().find(|(i, _, _)| i == id) {
                if !ordered.iter().any(|(x, _, _)| *x == t.0) {
                    ordered.push((t.0, t.1, t.2.clone()));
                }
            }
        }
        for t in base.iter() {
            if !ordered.iter().any(|(x, _, _)| *x == t.0) {
                ordered.push((t.0, t.1, t.2.clone()));
            }
        }
        // 官方侧栏分两组：工作台 = 首页…搜索（前 7 个），你的收听 = 收件箱…收听模式 + 设置。
        // （此前全塞在「工作台」里，收听模式在两组各出现一次，重复了。）
        const DESK: [&str; 7] = [
            "home", "library", "folder", "compass", "search", "download", "radio",
        ];
        let mut items = div().flex().flex_col();
        let mut items2 = div().flex().flex_col();
        for (icon, label, page) in ordered {
            if !self.module_on(icon) || self.prefs.nav_hidden.iter().any(|h| h == icon) {
                continue;
            }
            if DESK.contains(&icon) {
                items = items.child(self.nav_row(p, icon, label, page, cx));
            } else {
                items2 = items2.child(self.nav_row(p, icon, label, page, cx));
            }
        }

        let island = p.pack.island();
        use gpui::{linear_color_stop, linear_gradient};
        div()
            .flex()
            .flex_col()
            .w(px(if island { 196. } else { 220. }))
            .h_full()
            .flex_shrink_0()
            .when(island, |d| {
                d.relative()
                    .rounded(px(20.))
                    .border_1()
                    .border_color(p.line)
                    .bg(p.panel)
                    // 镜面高光：顶边一道 1px 亮线 + 左上斜向反光
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(18.))
                            .right(px(18.))
                            .h(px(1.))
                            .bg(rgba(0xffffff2e)),
                    )
                    .child(
                        div()
                            .absolute()
                            .top(px(0.))
                            .left(px(0.))
                            .right(px(0.))
                            .h(px(120.))
                            .rounded(px(20.))
                            .bg(linear_gradient(
                                160.,
                                linear_color_stop(rgba(0xffffff14), 0.),
                                linear_color_stop(rgba(0xffffff00), 1.),
                            )),
                    )
            })
            .when(!island, |d| {
                d.bg(p.panel).border_r_1().border_color(p.hair())
            })
            .px(px(if island { 10. } else { 14. }))
            .pt(px(22.))
            .pb(px(18.))
            .child(brand)
            .child(section("工作台"))
            .child(items)
            .child(
                div()
                    .mt(px(4.))
                    .pt(px(8.))
                    .border_t_1()
                    .border_color(p.hair())
                    .flex()
                    .flex_col()
                    .child(section("你的收听"))
                    .child(items2)
                    .child(self.nav_row(p, "settings", "设置", Page::Settings, cx)),
            )
            .child(div().flex_1())
            .child(
                div().mt(px(12.)).px(px(8.)).child(
                    div()
                        .id("add-rss")
                        .relative()
                        .w_full()
                        .py(px(9.))
                        .border_1()
                        .border_color(p.ink)
                        .flex()
                        .items_center()
                        .justify_center()
                        .gap(px(6.))
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(crate::motion::hover_color("add-rss", p.ink, p.bg))
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            "add-rss",
                            gpui::Hsla::from(p.ink),
                            px(0.),
                        ))
                        .child(icons::icon(
                            "plus",
                            13.,
                            gpui::Rgba::from(crate::motion::hover_color("add-rss", p.ink, p.bg)),
                        ))
                        .child("添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(Sheet::AddRss);
                            cx.notify();
                        })),
                ),
            )
    }
}
