use crate::app::*;
use crate::theme::Palette;
use gpui::{Div, div, px};
impl AppState {
    /// 顶栏主题弹层里直接选一套主题（真壳 `setTheme`：基础主题写 kind，主题包写 pack）。
    pub(crate) fn apply_theme_choice(
        &mut self,
        kind: Option<crate::theme::Kind>,
        pack: Option<crate::theme::Pack>,
        cx: &mut Context<Self>,
    ) {
        if let Some(k) = kind {
            *self.prefs.kind_mut() = k;
            *self.prefs.pack_mut() = crate::theme::Pack::None;
        }
        if let Some(pk) = pack {
            *self.prefs.pack_mut() = pk;
        }
        *self.ui.theme_pop_open_mut() = false;
        self.poster_top_hide(cx);
        self.save();
        cx.notify();
    }

    /// 工具抽屉「外观与主题」：真壳 `#themeBtn` 是在最近浅色/深色之间切换，不是跳设置页。
    pub(crate) fn toggle_light_dark(&mut self, cx: &mut Context<Self>) {
        let cur = (self.prefs.kind(), self.prefs.pack());
        let dark = self.palette().dark;
        let mut pair = *self.ui.theme_pair();
        if dark {
            pair.dark = cur;
            let next = pair.light;
            *self.prefs.kind_mut() = next.0;
            *self.prefs.pack_mut() = next.1;
        } else {
            pair.light = cur;
            let next = pair.dark;
            *self.prefs.kind_mut() = next.0;
            *self.prefs.pack_mut() = next.1;
        }
        *self.ui.theme_pair_mut() = pair;
        pair.save();
        self.save();
        cx.notify();
    }

    /// 沉浸阅读（真壳 `setImmersive`）：藏底部 dock 与阅读顶栏动作，左下角浮封面；
    /// 进入时收掉其它浮层并回到阅读页，退出就还原。
    pub(crate) fn set_immersive(&mut self, on: bool, cx: &mut Context<Self>) {
        *self.ui.immersive_mut() = on;
        if on {
            *self.ui.sheet_mut() = None;
            *self.ui.sel_menu_mut() = None;
            *self.ui.word_mut() = None;
            *self.ui.quote_card_mut() = None;
            *self.ui.excerpt_clear_ask_mut() = false;
            *self.ui.player_open_mut() = false;
            if self.ui.study().open {
                self.study_close(cx);
            }
            if self.ui.page() != Page::Reader {
                *self.ui.page_mut() = Page::Reader;
            }
        }
        cx.notify();
    }

    /// 睡眠 tile 文案（真壳 `syncDockSleep`）：本集 / 剩余分钟 `N′` / 睡眠。
    pub(crate) fn sleep_tile_label(&self) -> String {
        if self.prefs.sleep_chapter() {
            return "本章".to_string();
        }
        if self.prefs.sleep_episode() {
            return "本集".to_string();
        }
        if let Some(until) = self.rt.sleep_until() {
            let rem = until
                .saturating_duration_since(std::time::Instant::now())
                .as_secs_f64()
                / 60.;
            return format!("{}′", (rem.ceil() as u64).max(1));
        }
        "睡眠".to_string()
    }

    /// 玻璃包的底：一层斜向冷光 + 两团很淡的辉光，让面板的半透明有东西可透。
    pub(crate) fn glass_backdrop(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        let (a, b): (gpui::Rgba, gpui::Rgba) = match p.pack {
            crate::theme::Pack::LiquidGlass => (
                crate::theme::tokens::glass_glow_a(),
                crate::theme::tokens::glass_glow_b(),
            ),
            _ => (
                crate::theme::tokens::glass_alt_a(),
                crate::theme::tokens::glass_alt_b(),
            ),
        };
        let glow = |color: gpui::Rgba, size: f32, x: f32, y: f32| {
            div()
                .absolute()
                .left(px(x))
                .top(px(y))
                .size(px(size))
                .rounded_full()
                .bg(linear_gradient(
                    150.,
                    linear_color_stop(color, 0.),
                    linear_color_stop(crate::theme::tokens::clear(), 0.92),
                ))
        };
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .bg(linear_gradient(
                155.,
                linear_color_stop(a, 0.),
                linear_color_stop(crate::theme::tokens::clear(), 1.),
            ))
            .child(glow(a, 1400., -420., -700.))
            .child(glow(b, 1200., 1150., 380.))
    }

    /// 监控美学的全屏叠层：严格对齐真壳 `surveillance.css` 的 `body::before`：
    /// 3px 周期的 1px 白色 5% 扫描线 + 四周暗角（中心清晰、边缘压黑）。
    /// 真壳普通页面没有四角机位框/OSD/边缘色散/玻壳，那些只属于 `.wallpaper` CRT。
    pub(crate) fn crt_layer(&self, _p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        let line = gpui::rgba(0xffffff0d);
        let mut scan = div()
            .absolute()
            .top_0()
            .left_0()
            .right_0()
            .flex()
            .flex_col();
        for _ in 0..340 {
            scan = scan.child(div().h(px(1.)).w_full().flex_none().bg(line));
            scan = scan.child(div().h(px(2.)).w_full().flex_none());
        }
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .child(scan)
            // 暗角近似（真壳 radial-gradient 中心 52% 透明、外沿 55% 黑）：
            // 四条边各贴一层向内衰减的黑色渐变，四角叠加更暗。
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .h(px(190.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(gpui::rgba(0x0000008c), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .bottom_0()
                    .left_0()
                    .right_0()
                    .h(px(210.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(gpui::rgba(0x0000008c), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .bottom_0()
                    .w(px(230.))
                    .bg(linear_gradient(
                        90.,
                        linear_color_stop(gpui::rgba(0x0000008c), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(230.))
                    .bg(linear_gradient(
                        270.,
                        linear_color_stop(gpui::rgba(0x0000008c), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
    }

    pub fn palette(&self) -> Palette {
        let mut p = self.prefs.kind().palette().with_pack(self.prefs.pack());
        // 自定义主题 CSS 里的 `--变量: #hex` 覆盖到色板上（官方也靠 CSS 变量换肤）
        p.apply_css(self.prefs.css_override());
        p
    }
}
