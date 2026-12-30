use crate::app::*;
use crate::theme::Palette;
use gpui::{Div, div, px};
/// 校验主题声明的资源 `bytes` / `sha256`；未声明或通过返回 None。
fn theme_asset_problem(
    asset: &mt_core::theme::ThemeAsset,
    src: &std::path::Path,
) -> Option<String> {
    if let Some(expected) = asset.bytes {
        let actual = std::fs::metadata(src).map(|m| m.len()).unwrap_or(u64::MAX);
        if actual != expected {
            return Some(format!(
                "{} 大小不符（期望 {expected} 字节，实际 {actual} 字节）",
                asset.id
            ));
        }
    }
    if let Some(expected) = &asset.sha256 {
        use sha2::{Digest, Sha256};
        use std::io::Read as _;
        let mut file = match std::fs::File::open(src) {
            Ok(f) => f,
            Err(e) => return Some(format!("{} 读取失败：{e}", asset.id)),
        };
        let mut hasher = Sha256::new();
        let mut buf = [0u8; 64 * 1024];
        loop {
            match file.read(&mut buf) {
                Ok(0) => break,
                Ok(n) => hasher.update(&buf[..n]),
                Err(e) => return Some(format!("{} 读取失败：{e}", asset.id)),
            }
        }
        let out = hasher.finalize();
        let actual: String = out.iter().map(|b| format!("{b:02x}")).collect();
        if !actual.eq_ignore_ascii_case(expected.trim()) {
            return Some(format!("{} sha256 不匹配", asset.id));
        }
    }
    None
}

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
        if kind.is_some() || pack.is_some() {
            self.prefs.theme_library_mut().deactivate();
        }
        *self.ui.theme_pop_open_mut() = false;
        self.poster_top_hide(cx);
        self.save();
        cx.notify();
    }

    /// 工具抽屉「外观与主题」：真壳 `#themeBtn` 是在最近浅色/深色之间切换，不是跳设置页。
    pub(crate) fn toggle_light_dark(&mut self, cx: &mut Context<Self>) {
        use mt_core::theme::ThemeMode;
        let cur_dark = self.palette().dark;
        let cur_mode = if cur_dark { ThemeMode::Dark } else { ThemeMode::Light };
        let next_mode = if cur_dark { ThemeMode::Light } else { ThemeMode::Dark };
        let cur_ref = if let Some(active) = self.prefs.theme_library().active_spec() {
            format!("theme:{}", active.id)
        } else {
            crate::theme::ThemePair::builtin_ref((self.prefs.kind(), self.prefs.pack()))
        };
        let next_ref = self.prefs.theme_library().pair_ref(next_mode).to_string();
        self.prefs
            .theme_library_mut()
            .set_pair_ref(cur_mode, &cur_ref);
        if let Some(id) = next_ref.strip_prefix("theme:") {
            if self.prefs.theme_library_mut().activate(id, next_mode) {
                self.save();
                cx.notify();
                return;
            }
        }
        if let Some((k, pk)) = crate::theme::ThemePair::parse_builtin(&next_ref) {
            *self.prefs.kind_mut() = k;
            *self.prefs.pack_mut() = pk;
            self.prefs.theme_library_mut().deactivate();
            self.save();
            cx.notify();
            return;
        }
        // 没有有效配对时退回旧的内置主题对逻辑，并把结果同步写进主题库。
        let cur = (self.prefs.kind(), self.prefs.pack());
        let mut pair = *self.ui.theme_pair();
        if cur_dark {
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
        self.prefs.theme_library_mut().set_pair_ref(
            ThemeMode::Light,
            &crate::theme::ThemePair::builtin_ref(pair.light),
        );
        self.prefs.theme_library_mut().set_pair_ref(
            ThemeMode::Dark,
            &crate::theme::ThemePair::builtin_ref(pair.dark),
        );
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
            *self.ui.quote_seq_mut() += 1;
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
    pub(crate) fn glass_backdrop(&self, p: &Palette, vw: f32, vh: f32) -> Div {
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
        // GPUI 0.3 没有径向渐变：用 n 层同心椭圆叠出 CSS `radial-gradient` 的线性 alpha 衰减。
        // 每层 alpha 不能简单取 a/n（那样中心最多只能叠到 ~63% 不透明，且颜色被整体冲淡）；
        // 按 1 - Π(1-α_i) = a·(覆盖层数/n) 反解，第 i 层（由外向内 i=n→1）α_i = a/(n-a·(n-i))：
        // 中心完整达到 a，半径处严格线性回落到 0，外层色相/明度都与真壳 CSS 一致。
        let radial = |color: gpui::Rgba, rx: f32, ry: f32, cx: f32, cy: f32| -> Div {
            let n = 64usize;
            let mut layer = div().absolute().top_0().left_0().size_full();
            for i in (1..=n).rev() {
                let t = i as f32 / n as f32;
                let a = color.a / (n as f32 - color.a * (n - i) as f32);
                layer = layer.child(
                    div()
                        .absolute()
                        .left(px(cx - rx * t))
                        .top(px(cy - ry * t))
                        .w(px(rx * t * 2.))
                        .h(px(ry * t * 2.))
                        .rounded_full()
                        .bg(gpui::Rgba { a, ..color }),
                );
            }
            layer
        };
        if p.pack == crate::theme::Pack::LiquidGlass {
            // 真壳 liquid-glass.css 42–50：三团 radial 的尺寸是渐变半径（38vw/34vw/30vw），
            // 分别在 62%/64%/66% 处落到透明；乘以 vw/vh 后与 CSS 精确一致。
            // 旧实现把半径拉到 820/780/760 且 alpha 放大 1.4–1.6 倍，整页被叠成发灰的蓝绿。
            return div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .overflow_hidden()
                .bg(linear_gradient(
                    170.,
                    linear_color_stop(crate::theme::tokens::fixed_rgb_070d1a(), 0.),
                    linear_color_stop(crate::theme::tokens::fixed_rgb_04060d(), 1.),
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_2f7bff6b(),
                    vw * 0.38 * 0.62,
                    vw * 0.38 * 0.62,
                    vw * 0.12,
                    vh * 0.10,
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_a35cff5c(),
                    vw * 0.34 * 0.64,
                    vw * 0.34 * 0.64,
                    vw * 0.88,
                    vh * 0.06,
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_17d6c438(),
                    vw * 0.30 * 0.66,
                    vw * 0.30 * 0.66,
                    vw * 0.62,
                    vh * 1.0,
                ));
        }
        if p.pack == crate::theme::Pack::Glass2 {
            // 真壳 `.app { background: var(--bg) }` 盖住 body 渐变，所以 18 个常规页
            // 实拍是均匀 #e9eef7（见 1440-glass2-home.png 各采样点）；只有 `body.player-open`
            // 时 `.app { display:none }` 露出 body 的三团 radial（1440-glass2-player.png
            // 中间阅读列左蓝/右粉/底青，两侧系列与笔记栏仍是不透明 --bg）。
            if self.ui.page() != Page::Reader {
                return div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .overflow_hidden()
                    .bg(p.bg);
            }
            // 真壳 glass2.css body：
            //   radial 720×520 @8% 4%  #bcd4ff → transparent 62%
            //   radial 760×540 @92% 8% #ffc9e0 → transparent 62%
            //   radial 820×600 @50% 110% #bff2e4 → transparent 66%
            //   linear 160deg #eef3fb → #e6ecf7 55% → #e9eef8
            return div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .overflow_hidden()
                .bg(linear_gradient(
                    160.,
                    linear_color_stop(crate::theme::tokens::fixed_rgb_eef3fb(), 0.),
                    linear_color_stop(crate::theme::tokens::fixed_rgb_e9eef8(), 1.),
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_bcd4ffff(),
                    720. * 0.62,
                    520. * 0.62,
                    vw * 0.08,
                    vh * 0.04,
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_ffc9e0ff(),
                    760. * 0.62,
                    540. * 0.62,
                    vw * 0.92,
                    vh * 0.08,
                ))
                .child(radial(
                    crate::theme::tokens::fixed_rgba_bff2e4ff(),
                    820. * 0.66,
                    600. * 0.66,
                    vw * 0.50,
                    vh * 1.10,
                ));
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
        let line = crate::theme::tokens::fixed_rgba_ffffff0d();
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
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000003d(), 0.),
                        linear_color_stop(crate::theme::tokens::clear(), 1.),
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
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000003d(), 0.),
                        linear_color_stop(crate::theme::tokens::clear(), 1.),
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
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000003d(), 0.),
                        linear_color_stop(crate::theme::tokens::clear(), 1.),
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
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000003d(), 0.),
                        linear_color_stop(crate::theme::tokens::clear(), 1.),
                    )),
            )
    }

    /// 当前自定义主题声明的首页模块顺序；未启用自定义主题时返回默认全集。
    pub(crate) fn home_modules_effective(&self) -> Vec<mt_core::theme::HomeModule> {
        self.current_theme_spec()
            .map(|s| s.layout.home_modules)
            .filter(|v| !v.is_empty())
            .unwrap_or_else(|| mt_core::theme::HomeModule::ALL.to_vec())
    }

    /// 当前自定义主题声明的资料库模块顺序；未启用自定义主题时返回默认全集。
    pub(crate) fn library_modules_effective(&self) -> Vec<mt_core::theme::LibraryModule> {
        self.current_theme_spec()
            .map(|s| s.layout.library_modules)
            .filter(|v| !v.is_empty())
            .unwrap_or_else(|| mt_core::theme::LibraryModule::ALL.to_vec())
    }

    /// 自定义主题的页面背景图（按当前亮/暗模式取 `background.light/dark`）。
    pub(crate) fn theme_backdrop(&self, p: &Palette) -> Option<Div> {
        if self.prefs.eink() {
            return None;
        }
        let spec = self.current_theme_spec()?;
        let layer = spec.background.for_mode(p.dark)?;
        let asset = spec.assets.iter().find(|a| a.id == layer.asset)?;
        let path = self.theme_asset_file(&spec.id, &asset.path)?;
        Some(crate::theme::backdrop_layer(
            &path.to_string_lossy(),
            layer.fit,
            layer.blur,
            layer.opacity,
            layer.dim,
        ))
    }

    /// 自定义主题的装饰特效层（低动效/强度 0 时自动隐身）。
    /// 当前主题是否启用了需要 tick 推进的装饰特效（关闭动效时返回 false）。
    pub(crate) fn theme_fx_active(&self) -> bool {
        if self.prefs.eink() {
            return false;
        }
        let Some(spec) = self.current_theme_spec() else {
            return false;
        };
        let fx = &spec.effects;
        fx.intensity > 0.0
            && (fx.background != mt_core::theme::EffectKind::None || fx.cover_glow)
            && !crate::motion::reduced_motion()
    }

    pub(crate) fn theme_effects_layer(&self, p: &Palette, vw: f32, vh: f32) -> Option<Div> {
        if self.prefs.eink() {
            return None;
        }
        let spec = self.current_theme_spec()?;
        let fx = &spec.effects;
        let kind = match fx.background {
            mt_core::theme::EffectKind::None if fx.cover_glow => mt_core::theme::EffectKind::Glow,
            mt_core::theme::EffectKind::None => return None,
            kind => kind,
        };
        let k = fx.intensity.clamp(0.0, 1.0);
        if k <= 0.0 || crate::motion::reduced_motion() {
            return None;
        }
        let phase = self.ui.fx_phase() as f32;
        use mt_core::theme::EffectKind;
        match kind {
            EffectKind::None => None,
            EffectKind::Glow => {
                use gpui::{linear_color_stop, linear_gradient};
                // 呼吸：30fps 下约 3.2 秒一个周期。
                let breath = 0.75 + 0.25 * (phase * 0.065).sin();
                let line = gpui::Rgba {
                    a: 0.22 * k * breath,
                    ..p.accent
                };
                let clear = gpui::Rgba { a: 0.0, ..p.accent };
                Some(
                    div()
                        .absolute()
                        .top_0()
                        .left_0()
                        .size_full()
                        .overflow_hidden()
                        .child(
                            div()
                                .absolute()
                                .top_0()
                                .right_0()
                                .w(px(vw * 0.56))
                                .h(px(vh * 0.56))
                                .bg(linear_gradient(
                                    135.,
                                    linear_color_stop(line, 0.),
                                    linear_color_stop(clear, 0.85),
                                )),
                        )
                        .child(
                            div()
                                .absolute()
                                .bottom_0()
                                .left_0()
                                .w(px(vw * 0.48))
                                .h(px(vh * 0.48))
                                .bg(linear_gradient(
                                    315.,
                                    linear_color_stop(line, 0.),
                                    linear_color_stop(clear, 0.85),
                                )),
                        ),
                )
            }
            EffectKind::Scanlines => {
                let line = gpui::Rgba {
                    a: (0.04 + 0.08 * k).min(0.24),
                    ..p.ink
                };
                let mut scan = div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .flex()
                    .flex_col();
                for _ in 0..260 {
                    scan = scan.child(div().h(px(1.)).w_full().flex_none().bg(line));
                    scan = scan.child(div().h(px(2.)).w_full().flex_none());
                }
                Some(
                    div()
                        .absolute()
                        .top_0()
                        .left_0()
                        .size_full()
                        .overflow_hidden()
                        .child(scan),
                )
            }
            EffectKind::Grain => {
                let dot = gpui::Rgba {
                    a: 0.06 + 0.10 * k,
                    ..p.ink
                };
                let mut layer = div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .overflow_hidden();
                // 每 3 帧换一次种子，既像胶片颗粒又不会每帧闪得刺眼。
                let mut seed: u32 =
                    0x9e37_79b9 ^ ((phase as u32 / 3).wrapping_mul(0x9e37_79b9));
                let mut next = || {
                    seed ^= seed << 13;
                    seed ^= seed >> 17;
                    seed ^= seed << 5;
                    (seed >> 8) as f32 / 16_777_216.0
                };
                let count = (90.0 + 160.0 * k) as usize;
                for _ in 0..count {
                    let x = next() * vw;
                    let y = next() * vh;
                    let size = 1.0 + next() * 1.5;
                    layer = layer.child(
                        div()
                            .absolute()
                            .left(px(x))
                            .top(px(y))
                            .size(px(size))
                            .bg(dot),
                    );
                }
                Some(layer)
            }
            EffectKind::Ripple => {
                let mut layer = div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .overflow_hidden();
                // 向外扩散的波纹环（30fps 下约 2 秒循环）。
                for i in 0..5 {
                    let t = ((phase * 0.016) + i as f32 / 5.0) % 1.0;
                    let r = vw.min(vh) * (0.06 + 0.30 * t);
                    let ring = gpui::Rgba {
                        a: (1.0 - t) * 0.22 * k,
                        ..p.accent
                    };
                    layer = layer.child(
                        div()
                            .absolute()
                            .left(px(vw * 0.72 - r))
                            .top(px(vh * 0.55 - r))
                            .size(px(r * 2.0))
                            .rounded_full()
                            .border(px(1.0))
                            .border_color(ring),
                    );
                }
                // 底部动态波形底纹：条高按正弦 + 相位起伏。
                let bars = 64usize;
                let mut wave = div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom_0()
                    .h(px(vh * 0.22))
                    .flex()
                    .items_end()
                    .justify_between()
                    .overflow_hidden();
                for i in 0..bars {
                    let x = i as f32 / bars as f32 * std::f32::consts::TAU;
                    let amp = 0.35
                        + 0.35 * (x * 2.0 + phase * 0.11).sin()
                        + 0.20 * (x * 5.0 - phase * 0.07).sin();
                    let h = (vh * 0.22) * (amp.clamp(0.0, 1.0)) * 0.7 + 2.0;
                    let bar = gpui::Rgba {
                        a: 0.10 + 0.16 * k,
                        ..p.accent
                    };
                    wave = wave.child(
                        div()
                            .w(px((vw / bars as f32) * 0.55))
                            .h(px(h))
                            .bg(bar)
                            .rounded_t(px(2.0)),
                    );
                }
                layer = layer.child(wave);
                Some(layer)
            }
        }
    }

    /// 从主题包目录（`theme.json` 同级的 `assets/` 或平铺资源）把声明的资源装进
    /// 本地主题资源目录；缺任何一个文件都明确报错且不写一半。
    pub(crate) fn import_theme_assets(
        &mut self,
        spec: &mt_core::theme::ThemeSpec,
        bundle_dir: &std::path::Path,
    ) -> Result<(), String> {
        if spec.assets.is_empty() {
            return Ok(());
        }
        let mut sources = Vec::new();
        let mut missing = Vec::new();
        let mut invalid = Vec::new();
        for asset in &spec.assets {
            let found = [
                bundle_dir.join("assets").join(&asset.path),
                bundle_dir.join(&asset.path),
            ]
            .into_iter()
            .find(|p| p.is_file());
            match found {
                Some(src) => {
                    if let Some(problem) = theme_asset_problem(asset, &src) {
                        invalid.push(problem);
                    } else {
                        sources.push((asset, src));
                    }
                }
                None => missing.push(format!("{} ({})", asset.id, asset.path)),
            }
        }
        if !missing.is_empty() {
            return Err(format!("缺少资源：{}", missing.join(", ")));
        }
        if !invalid.is_empty() {
            return Err(format!("资源校验失败：{}", invalid.join("; ")));
        }
        // 覆盖安装前清掉旧版本资源，避免残留文件与新主题混用。
        let _ = std::fs::remove_dir_all(Self::theme_asset_dir(&spec.id));
        for (asset, src) in sources {
            let dst = Self::theme_asset_dir(&spec.id).join(&asset.path);
            crate::store::copy_theme_asset(&src, &dst)
                .map_err(|e| format!("复制资源 {} 失败：{e}", asset.id))?;
        }
        Ok(())
    }

    /// 把当前主题声明的资源从本地主题目录复制到导出包目录。
    pub(crate) fn export_theme_assets(
        &self,
        spec: &mt_core::theme::ThemeSpec,
        bundle_dir: &std::path::Path,
    ) -> Result<(), String> {
        let mut missing = Vec::new();
        for asset in &spec.assets {
            let src = Self::theme_asset_dir(&spec.id).join(&asset.path);
            if !src.is_file() {
                missing.push(format!("{} ({})", asset.id, asset.path));
            }
        }
        if !missing.is_empty() {
            return Err(format!("缺少资源：{}", missing.join(", ")));
        }
        for asset in &spec.assets {
            let src = Self::theme_asset_dir(&spec.id).join(&asset.path);
            let dst = bundle_dir.join("assets").join(&asset.path);
            crate::store::copy_theme_asset(&src, &dst)
                .map_err(|e| format!("复制资源 {} 失败：{e}", asset.id))?;
        }
        Ok(())
    }

    /// 统计主题资源目录里的文件数与总字节数。
    pub(crate) fn theme_asset_stats(theme_id: &str) -> (usize, u64) {
        let dir = Self::theme_asset_dir(theme_id);
        let mut count = 0usize;
        let mut bytes = 0u64;
        fn walk(dir: &std::path::Path, count: &mut usize, bytes: &mut u64) {
            let Ok(rd) = std::fs::read_dir(dir) else {
                return;
            };
            for entry in rd.flatten() {
                let path = entry.path();
                if path.is_dir() {
                    walk(&path, count, bytes);
                } else if let Ok(meta) = entry.metadata()
                    && meta.is_file()
                {
                    *count += 1;
                    *bytes += meta.len();
                }
            }
        }
        walk(&dir, &mut count, &mut bytes);
        (count, bytes)
    }

    /// 清理主题资源目录里未被 theme.json 声明的残留文件，返回删除数量。
    pub(crate) fn cleanup_theme_assets(theme_id: &str, declared: &[String]) -> usize {
        let dir = Self::theme_asset_dir(theme_id);
        let declared: std::collections::HashSet<&str> =
            declared.iter().map(String::as_str).collect();
        let mut removed = 0usize;
        fn walk(dir: &std::path::Path, root: &std::path::Path, declared: &std::collections::HashSet<&str>, removed: &mut usize) {
            let Ok(rd) = std::fs::read_dir(dir) else {
                return;
            };
            for entry in rd.flatten() {
                let path = entry.path();
                if path.is_dir() {
                    walk(&path, root, declared, removed);
                } else if let Ok(rel) = path.strip_prefix(root) {
                    let rel = rel.to_string_lossy().replace('\\', "/");
                    if !declared.contains(rel.as_str()) && std::fs::remove_file(&path).is_ok() {
                        *removed += 1;
                    }
                }
            }
        }
        walk(&dir, &dir, &declared, &mut removed);
        removed
    }

    /// 资源中心：删掉主题库里未被引用的已声明图片资源，并清理各主题目录里未声明的残留文件。
    /// 只读主题的声明不改；返回（移除的声明数，删除的文件数）。
    pub(crate) fn cleanup_theme_resources(&mut self) -> (usize, usize) {
        let lib = self.prefs.theme_library().clone();
        let mut by_theme: std::collections::HashMap<String, Vec<String>> =
            std::collections::HashMap::new();
        for usage in lib.unused_declared_assets() {
            by_theme
                .entry(usage.theme_id)
                .or_default()
                .push(usage.asset.path);
        }
        let mut removed_declared = 0usize;
        let mut removed_files = 0usize;
        for (theme_id, paths) in by_theme {
            if lib.is_readonly(&theme_id) {
                continue;
            }
            let Some(spec) = lib.get(&theme_id).cloned() else {
                continue;
            };
            let mut next = spec;
            next.assets.retain(|a| !paths.contains(&a.path));
            if self.prefs.theme_library_mut().try_upsert(next).is_ok() {
                for rel in &paths {
                    let file = Self::theme_asset_dir(&theme_id).join(rel);
                    if file.is_file() && std::fs::remove_file(&file).is_ok() {
                        removed_files += 1;
                    }
                    removed_declared += 1;
                }
            }
        }
        for spec in &self.prefs.theme_library().themes {
            let declared: Vec<String> = spec.assets.iter().map(|a| a.path.clone()).collect();
            removed_files += Self::cleanup_theme_assets(&spec.id, &declared);
        }
        (removed_declared, removed_files)
    }

    /// 把主题库全部主题（含资源与预览）打包成单文件归档文本；提供密码时加密。
    pub(crate) fn export_library_archive(
        &self,
        password: Option<&str>,
        mark_readonly: bool,
    ) -> Result<(String, usize), String> {
        let lib = self.prefs.theme_library();
        if lib.themes.is_empty() {
            return Err("主题库为空".into());
        }
        let mut entries = Vec::new();
        for original in &lib.themes {
            let mut spec = original.clone();
            if mark_readonly {
                spec.readonly = true;
            }
            let mut files = std::collections::BTreeMap::new();
            for asset in &spec.assets {
                let path = Self::theme_asset_dir(&spec.id).join(&asset.path);
                let bytes = std::fs::read(&path)
                    .map_err(|e| format!("读取资源 {} 失败：{e}", asset.id))?;
                files.insert(asset.path.clone(), bytes);
            }
            let preview = crate::theme::raster::package_preview_png(&spec, &|rel| {
                let p = Self::theme_asset_dir(&spec.id).join(rel);
                p.is_file().then_some(p)
            })
            .ok()
            .flatten();
            entries.push(mt_core::theme::ThemeArchiveEntry::new(spec, files, preview));
        }
        let active = (!lib.active.is_empty()).then(|| lib.active.clone());
        let archive = mt_core::theme::ThemeArchive::new(entries, active);
        let text = mt_core::theme::write_archive_text(&archive, password)
            .map_err(|e| e.to_string())?;
        Ok((text, archive.themes.len()))
    }

    /// 从单文件归档（可选加密）导入一个或多个主题，返回（主题数，归档指定的启用主题）。
    pub(crate) fn import_library_archive(
        &mut self,
        text: &str,
        password: Option<&str>,
    ) -> Result<(usize, Option<String>), String> {
        let archive = mt_core::theme::read_archive_text(text, password)
            .map_err(|e| e.to_string())?;
        if let Some(first) = archive.validate_all().into_iter().find(|i| i.is_error()) {
            return Err(format!("主题归档校验失败：{}", first.message));
        }
        for entry in &archive.themes {
            if self.prefs.theme_library().is_readonly(&entry.spec.id) {
                return Err(format!(
                    "主题「{}」为作者只读，不能覆盖",
                    entry.spec.id
                ));
            }
        }
        let mut prepared = Vec::new();
        for entry in &archive.themes {
            let mut files = Vec::new();
            for asset in &entry.spec.assets {
                let bytes = entry
                    .asset_bytes(&asset.path)
                    .map_err(|e| e.to_string())?
                    .ok_or_else(|| format!("归档缺少资源 {}", asset.path))?;
                files.push((asset.path.clone(), bytes));
            }
            prepared.push((entry.spec.clone(), files));
        }
        for (spec, files) in &prepared {
            let dir = Self::theme_asset_dir(&spec.id);
            if dir.exists() {
                let _ = std::fs::remove_dir_all(&dir);
            }
            for (rel, bytes) in files {
                let dst = dir.join(rel);
                if let Some(parent) = dst.parent() {
                    std::fs::create_dir_all(parent)
                        .map_err(|e| format!("创建资源目录失败：{e}"))?;
                }
                std::fs::write(&dst, bytes)
                    .map_err(|e| format!("写入资源 {rel} 失败：{e}"))?;
            }
            self.prefs
                .theme_library_mut()
                .try_upsert(spec.clone())?;
        }
        let active = archive
            .active
            .filter(|id| self.prefs.theme_library().get(id).is_some());
        if let Some(id) = &active {
            let mode = if self.palette().dark {
                mt_core::theme::ThemeMode::Dark
            } else {
                mt_core::theme::ThemeMode::Light
            };
            let _ = self.prefs.theme_library_mut().activate(id, mode);
        }
        Ok((prepared.len(), active))
    }

    /// 把当前自定义主题声明的字体资源注册进 GPUI 文本系统（每个文件只加载一次）。
    pub(crate) fn ensure_theme_fonts(&self, cx: &mut Context<Self>) {
        use std::borrow::Cow;
        use std::sync::{Mutex, OnceLock};
        // state-ok: 已加载字体文件指纹表，只记录进程内注册过的字体资源路径，不存业务状态
        static LOADED: OnceLock<Mutex<std::collections::HashSet<String>>> = OnceLock::new();
        let Some(spec) = self.current_theme_spec() else {
            return;
        };
        let mut pending = Vec::new();
        for asset in spec
            .assets
            .iter()
            .filter(|a| a.kind == mt_core::theme::AssetKind::Font)
        {
            let path = Self::theme_asset_dir(&spec.id).join(&asset.path);
            let Ok(meta) = std::fs::metadata(&path) else {
                continue;
            };
            let key = format!("{}|{}", path.display(), meta.len());
            let cache = LOADED.get_or_init(|| Mutex::new(std::collections::HashSet::new()));
            let seen = cache.lock().unwrap_or_else(|e| e.into_inner());
            if !seen.contains(&key) {
                pending.push((key, path));
            }
        }
        if pending.is_empty() {
            return;
        }
        let mut fonts: Vec<Cow<'static, [u8]>> = Vec::new();
        let mut loaded = Vec::new();
        for (key, path) in pending {
            match std::fs::read(&path) {
                Ok(bytes) => {
                    fonts.push(Cow::Owned(bytes));
                    loaded.push(key);
                }
                Err(e) => {
                    crate::log_debug!("theme", "读取字体 {} 失败：{e}", path.display());
                }
            }
        }
        if !fonts.is_empty() {
            if let Err(e) = cx.text_system().add_fonts(fonts) {
                crate::log_debug!("theme", "注册字体失败：{e}");
            } else {
                let cache = LOADED.get_or_init(|| Mutex::new(std::collections::HashSet::new()));
                let mut set = cache.lock().unwrap_or_else(|e| e.into_inner());
                for key in loaded {
                    set.insert(key);
                }
                cx.refresh_windows();
            }
        }
    }

    /// 当前生效的自定义主题 id：节目页绑定的主题优先，其次主题库激活项。
    pub(crate) fn current_theme_id(&self) -> Option<String> {
        let lib = self.prefs.theme_library();
        if self.ui.page() == Page::Show
            && let Some(id) = lib.binding_for_show(self.library.show_slug())
            && lib.get(id).is_some()
        {
            return Some(id.to_string());
        }
        lib.active_spec().map(|s| s.id.clone())
    }

    /// 当前生效主题的 spec（已应用混搭）。
    pub(crate) fn current_theme_spec(&self) -> Option<mt_core::theme::ThemeSpec> {
        let id = self.current_theme_id()?;
        self.prefs.theme_library().effective_spec(&id)
    }

    /// 当前应使用的亮/暗模式：配置了定时/每日随机时以本地时间计算，否则用主题库 active_mode。
    pub(crate) fn current_theme_mode(&self) -> mt_core::theme::ThemeMode {
        let lib = self.prefs.theme_library();
        if let Some(schedule) = &lib.schedule {
            let now = jiff::Timestamp::now();
            let z = now.to_zoned(jiff::tz::TimeZone::system());
            if schedule.random {
                let seed = z
                    .strftime("%Y%m%d")
                    .to_string()
                    .parse::<u64>()
                    .unwrap_or(0);
                return schedule.mode_for_day(seed);
            }
            let minutes = (z.hour() as u16) * 60 + z.minute() as u16;
            return schedule.mode_at(minutes);
        }
        lib.active_mode
    }

    pub fn palette(&self) -> Palette {
        let a11y = self.prefs.accessibility();
        // 启用了自定义主题库里的主题（或节目绑定主题）：直接用 mt-core 解析结果，
        // 不再叠内置主题包或旧 CSS。
        if let Some(id) = self.current_theme_id()
            && let Some(spec) = self.prefs.theme_library().effective_spec(&id)
            && let Ok(resolved) = spec.resolve_with_accessibility(self.current_theme_mode(), a11y)
        {
            let mut p = Palette::from_resolved(&resolved);
            if let Some(bg) = &resolved.card_background
                && let Some(asset) = resolved.assets.iter().find(|a| a.id == bg.asset)
                && let Some(path) = self.theme_asset_file(&id, &asset.path)
            {
                p = p.with_card_backdrop(&path.to_string_lossy(), bg.slice, bg.tile, bg.opacity);
            }
            return p;
        }
        let mut p = self.prefs.kind().palette().with_pack(self.prefs.pack());
        // 旧版单槽自定义 CSS 覆盖（兼容路径；可迁成正式主题）。
        p.apply_css(self.prefs.css_override());
        if !a11y.is_default_visual() {
            p = p.with_accessibility(a11y);
        }
        p
    }
}

/// 旧版单槽 css_override 自动迁成主题库里的正式主题（迁完清空 css_override）。
/// 返回迁出的主题 id；没有可迁内容或当前已激活自定义主题时返回 None。
fn migrate_legacy_css_into(
    lib: &mut mt_core::theme::ThemeLibrary,
    p: &Palette,
    css: &str,
) -> Option<String> {
    if css.trim().is_empty() || lib.active_spec().is_some() {
        return None;
    }
    let mut tokens = p.to_theme_tokens();
    if tokens.overlay_legacy_css(css) == 0 {
        return None;
    }
    let id = lib.unique_id("legacy-css");
    let mut spec =
        mt_core::theme::ThemeSpec::from_legacy(&id, "旧版自定义", tokens.clone(), tokens, "");
    let base_spec = p.to_theme_spec(&id, "旧版自定义");
    spec.style = base_spec.style;
    spec.layout = base_spec.layout;
    spec.author = "MyTranscript".into();
    if spec.validate().iter().any(|i| i.is_error()) {
        return None;
    }
    let mode = if p.dark {
        mt_core::theme::ThemeMode::Dark
    } else {
        mt_core::theme::ThemeMode::Light
    };
    lib.upsert(spec);
    lib.activate(&id, mode);
    Some(id)
}

impl AppState {
    /// 启动恢复时把旧 `theme_pair.json` 迁入主题库亮暗配对，并移除旧文件。
    pub(crate) fn migrate_theme_pair(&mut self) {
        if !self.prefs.theme_library().light_pair.is_empty()
            || !self.prefs.theme_library().dark_pair.is_empty()
        {
            return;
        }
        let Some((light, dark)) = crate::theme::ThemePair::load_encoded() else {
            return;
        };
        self.prefs
            .theme_library_mut()
            .set_pair_ref(mt_core::theme::ThemeMode::Light, &light);
        self.prefs
            .theme_library_mut()
            .set_pair_ref(mt_core::theme::ThemeMode::Dark, &dark);
        crate::theme::ThemePair::remove_legacy_file();
        self.save();
    }

    /// 启动恢复时把旧 css_override 自动迁移进主题库并清空旧字段。
    pub(crate) fn migrate_legacy_css(&mut self) {
        let css = self.prefs.css_override().clone();
        if css.trim().is_empty() {
            return;
        }
        let p = self.prefs.kind().palette().with_pack(self.prefs.pack());
        let migrated = migrate_legacy_css_into(self.prefs.theme_library_mut(), &p, &css);
        if migrated.is_some() {
            self.prefs.css_override_mut().clear();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_core::theme::{ThemeLibrary, ThemeMode};

    #[test]
    fn legacy_css_migrates_once_into_library() {
        let mut lib = ThemeLibrary::default();
        let p = crate::theme::Kind::Prototype.palette();
        let id =
            migrate_legacy_css_into(&mut lib, &p, "--accent: #112233;\n--bg: #fafafa;").unwrap();
        assert_eq!(id, "legacy-css");
        assert_eq!(lib.active, id);
        assert_eq!(lib.active_mode, ThemeMode::Light);
        let spec = lib.active_spec().unwrap();
        let resolved = spec.resolve(ThemeMode::Light).unwrap();
        assert_eq!(resolved.tokens.accent.to_hex(), "#112233");
        assert_eq!(resolved.tokens.bg.to_hex(), "#fafafa");
        // 已有激活主题时不再迁移
        let mut css2 = ThemeLibrary::default();
        assert!(migrate_legacy_css_into(&mut css2, &p, "").is_none());
        assert!(migrate_legacy_css_into(&mut lib, &p, "--accent:#445566;").is_none());
        assert_eq!(lib.themes.len(), 1);
        // 暗色内置主题迁到暗色模式
        let mut lib3 = ThemeLibrary::default();
        let dark = crate::theme::Kind::Console.palette();
        let id3 = migrate_legacy_css_into(&mut lib3, &dark, "--accent: #ff0033;").unwrap();
        assert_eq!(id3, "legacy-css");
        assert_eq!(lib3.active_mode, ThemeMode::Dark);
        let r = lib3
            .active_spec()
            .unwrap()
            .resolve(ThemeMode::Dark)
            .unwrap();
        assert!(r.dark);
        assert_eq!(r.tokens.accent.to_hex(), "#ff0033");
    }

    #[test]
    fn invalid_legacy_css_is_not_migrated() {
        let mut lib = ThemeLibrary::default();
        let p = crate::theme::Kind::Prototype.palette();
        assert!(migrate_legacy_css_into(&mut lib, &p, "--accent: not-a-color;").is_none());
        assert!(lib.themes.is_empty());
        assert!(lib.active.is_empty());
    }

    #[test]
    fn theme_pair_migration_and_custom_refs() {
        let mut lib = ThemeLibrary::default();
        assert_eq!(lib.pair_ref(mt_core::theme::ThemeMode::Light), "");
        lib.set_pair_ref(mt_core::theme::ThemeMode::Light, "news|glass2");
        lib.set_pair_ref(mt_core::theme::ThemeMode::Dark, "theme:night");
        assert_eq!(
            crate::theme::ThemePair::parse_builtin(lib.pair_ref(mt_core::theme::ThemeMode::Light)),
            Some((crate::theme::Kind::News, crate::theme::Pack::Glass2))
        );
        let mut spec = mt_core::theme::ThemeSpec::new("night", "Night");
        spec.light = Some(mt_core::theme::ThemeTokens::default());
        lib.upsert(spec);
        lib.remove("night");
        assert_eq!(lib.pair_ref(mt_core::theme::ThemeMode::Dark), "");
        assert_eq!(lib.pair_ref(mt_core::theme::ThemeMode::Light), "news|glass2");
    }
}
