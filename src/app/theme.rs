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

    /// 玻璃包的底：斜向冷光 + 径向辉光，让面板的半透明有东西可透。
    /// LiquidGlass 对齐真壳 `body` + `body::before` 的三团 radial：
    /// 左上蓝（rgb(56,132,255)）、右上紫（rgb(168,96,255)）、底部青（rgb(24,214,196)）。
    /// GPUI 0.3 只有线性渐变，用 64 层同心圆叠加近似径向衰减（每层仅增 A/64 alpha，无硬边/色带）。
    pub(crate) fn glass_backdrop(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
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
        if p.pack == crate::theme::Pack::LiquidGlass {
            let radial = |color: gpui::Rgba, radius: f32, cx: f32, cy: f32| {
                let n = 64;
                let mut layer = div().absolute().top_0().left_0().size_full();
                for i in (1..=n).rev() {
                    let r = radius * (i as f32 / n as f32);
                    layer = layer.child(
                        div()
                            .absolute()
                            .left(px(cx - r))
                            .top(px(cy - r))
                            .size(px(r * 2.))
                            .rounded_full()
                            .bg(gpui::Rgba {
                                a: color.a / n as f32,
                                ..color
                            }),
                    );
                }
                layer
            };
            return div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .overflow_hidden()
                .bg(linear_gradient(
                    170.,
                    linear_color_stop(gpui::rgb(0x070d1a), 0.),
                    linear_color_stop(gpui::rgb(0x04060d), 1.),
                ))
                .child(radial(gpui::rgba(0x3c7cff94), 820., 160., 0.))
                .child(radial(gpui::rgba(0xa860ff80), 780., 1270., 40.))
                .child(radial(gpui::rgba(0x18d6c459), 760., 900., 900.));
        }
        if p.pack == crate::theme::Pack::Glass2 {
            // 真壳 glass2 body：蓝/粉/薄荷三团径向光 + 160° 浅底（#eef3fb→#e6ecf7→#e9eef8）。
            let radial = |color: gpui::Rgba, radius: f32, cx: f32, cy: f32| {
                let n = 64;
                let mut layer = div().absolute().top_0().left_0().size_full();
                for i in (1..=n).rev() {
                    let r = radius * (i as f32 / n as f32);
                    layer = layer.child(
                        div()
                            .absolute()
                            .left(px(cx - r))
                            .top(px(cy - r))
                            .size(px(r * 2.))
                            .rounded_full()
                            .bg(gpui::Rgba {
                                a: color.a / n as f32,
                                ..color
                            }),
                    );
                }
                layer
            };
            return div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .overflow_hidden()
                .bg(linear_gradient(
                    160.,
                    linear_color_stop(gpui::rgb(0xeef3fb), 0.),
                    linear_color_stop(gpui::rgb(0xe6ecf7), 1.),
                ))
                .child(radial(gpui::rgba(0xbcd4ffff), 620., 110., 30.))
                .child(radial(gpui::rgba(0xffc9e0ff), 650., 1330., 70.))
                .child(radial(gpui::rgba(0xbff2e4ff), 680., 720., 1010.));
        }
        let (a, b): (gpui::Rgba, gpui::Rgba) = (
            crate::theme::tokens::glass_alt_a(),
            crate::theme::tokens::glass_alt_b(),
        );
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
                    .h(px(110.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(gpui::rgba(0x0000003d), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .bottom_0()
                    .left_0()
                    .right_0()
                    .h(px(120.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(gpui::rgba(0x0000003d), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .bottom_0()
                    .w(px(120.))
                    .bg(linear_gradient(
                        90.,
                        linear_color_stop(gpui::rgba(0x0000003d), 0.),
                        linear_color_stop(gpui::rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(120.))
                    .bg(linear_gradient(
                        270.,
                        linear_color_stop(gpui::rgba(0x0000003d), 0.),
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
