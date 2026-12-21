//! 壁纸模式的主题/主题包外观表与纯计算（从 `wallpaper.rs` 抽离）。
//!
//! `Look::of(kind, pack)` 把真实主题与主题包映射为壁纸排版、配色、字号和装饰开关；
//! 不依赖 `AppState` 或 GPUI 视图构建，便于独立验证与复用。

use gpui::Rgba;

use crate::services::wallpaper::WpSize;
use crate::theme::{Kind, Pack};

// ---------------------------------------------------------------------------
// 每套主题 / 主题包的壁纸外观（对应真壳 `html[data-theme] .wallpaper …` 覆盖）
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum Arr {
    /// 左题签 + 居中字幕（默认 / 液态玻璃 / 播控台）
    TopLeft,
    /// 居中舞台（苹果 / 报纸 / 播控台）
    Center,
    /// 原型：左栏图签题名 + 右栏带竖线字幕
    Prototype,
    /// 影集：左栏图签/衬线标题 + 右栏底部字幕
    Plate,
    /// 展签 / 海报：题签左上、正文上方、标题压底
    Footer,
    /// Spotify：左上标题，字幕压到底部标题栏上方
    Spotify,
    /// 玻璃拟态 2.0：题签/竖排标题留左，字幕推到右侧
    RightPane,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum BarKind {
    Rule,
    Number,
    Prompt,
    None,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum Dot {
    None,
    Circle,
    Square,
    Red,
}

pub(super) struct Look {
    pub(super) bg: Rgba,
    pub(super) grad: Option<(f32, Rgba, Rgba)>,
    pub(super) fg: Rgba,
    pub(super) kicker: Rgba,
    pub(super) title: Rgba,
    pub(super) side: Rgba,
    pub(super) side_past_op: f32,
    pub(super) side_future_op: f32,
    pub(super) zh: Rgba,
    pub(super) accent: Rgba,
    pub(super) on_accent: Rgba,
    pub(super) pending: f32,
    pub(super) word_past: Rgba,
    pub(super) word_active: Rgba,
    pub(super) word_solid: Option<Rgba>,
    pub(super) band: Rgba,
    pub(super) mono: bool,
    pub(super) serif: bool,
    pub(super) arr: Arr,
    pub(super) forced_center: bool,
    pub(super) bar: BarKind,
    pub(super) hide_side: bool,
    pub(super) log: bool,
    pub(super) bg_opacity: f32,
    pub(super) bg_clear: bool,
    pub(super) plain_keep_grad: bool,
    pub(super) shade_top: Option<(f32, Rgba, Rgba, Rgba)>,
    pub(super) shade_bottom: Option<(Rgba, Rgba)>,
    pub(super) panel_light: bool,
    pub(super) poster_wall: bool,
    /// MinimalMaxi 的壁纸排版：题签绝对左上、正文从 12vh 起、标题压左下，
    /// 当前句前是 12px 红方块而不是竖线（真壳 minimal-maxi.css 210–226 行）。
    pub(super) maxi_wall: bool,
    pub(super) tui: bool,
    pub(super) kicker_dot: Dot,
    pub(super) kicker_box: bool,
    pub(super) kicker_rule: bool,
    pub(super) kicker_prefix: &'static str,
    pub(super) lines_plate: bool,
    pub(super) active_frame: bool,
    pub(super) title_size: (f32, f32, f32),
    pub(super) title_upper: bool,
    pub(super) title_rule: bool,
    pub(super) act_s: (f32, f32, f32),
    pub(super) act_m: (f32, f32, f32),
    pub(super) act_l: (f32, f32, f32),
    pub(super) side_s: (f32, f32, f32),
    pub(super) side_m: (f32, f32, f32),
    pub(super) side_l: (f32, f32, f32),
}

impl Look {
    pub(super) fn of(kind: Kind, pack: Pack) -> Self {
        let mut l = Self {
            bg: crate::theme::tokens::fixed_rgba_0d0906ff(),
            grad: Some((
                160.,
                crate::theme::tokens::fixed_rgba_3a2517ff(),
                crate::theme::tokens::fixed_rgba_0d0906ff(),
            )),
            fg: crate::theme::tokens::fixed_rgba_fff8ecff(),
            kicker: crate::theme::tokens::fixed_rgba_d7f27aff(),
            title: crate::theme::tokens::fixed_rgba_f8f0e4ff(),
            side: crate::theme::tokens::fixed_rgba_fff5e8d1(),
            side_past_op: 0.92,
            side_future_op: 0.3,
            zh: crate::theme::tokens::fixed_rgba_f4e8d79e(),
            accent: crate::theme::tokens::fixed_rgba_d7f27aff(),
            on_accent: crate::theme::tokens::fixed_rgba_0a0a0aff(),
            pending: 0.42,
            word_past: crate::theme::tokens::fixed_rgba_fff8ecff(),
            word_active: crate::theme::tokens::white_solid(),
            word_solid: None,
            band: crate::theme::tokens::fixed_rgba_d7f27a57(),
            mono: false,
            serif: false,
            arr: Arr::TopLeft,
            forced_center: false,
            bar: BarKind::Rule,
            hide_side: false,
            log: false,
            bg_opacity: 0.94,
            bg_clear: false,
            plain_keep_grad: false,
            shade_top: Some((
                90.,
                crate::theme::tokens::fixed_rgba_120b06f0(),
                crate::theme::tokens::fixed_rgba_2214098f(),
                crate::theme::tokens::fixed_rgba_100a06db(),
            )),
            shade_bottom: Some((
                crate::theme::tokens::fixed_rgba_080503c7(),
                crate::theme::tokens::fixed_rgba_08050300(),
            )),
            panel_light: false,
            poster_wall: false,
            maxi_wall: false,
            tui: false,
            kicker_dot: Dot::None,
            kicker_box: false,
            kicker_rule: false,
            kicker_prefix: "",
            lines_plate: false,
            active_frame: false,
            title_size: (24., 0.0245, 44.),
            title_upper: false,
            title_rule: false,
            act_s: (24., 0.026, 46.),
            act_m: (30., 0.037, 76.),
            act_l: (34., 0.046, 92.),
            side_s: (12., 0.012, 22.),
            side_m: (14., 0.0145, 28.),
            side_l: (16., 0.017, 32.),
        };
        // 先按 6 套基础主题
        match kind {
            Kind::Prototype => {
                l.bg = crate::theme::tokens::fixed_rgba_f3f4f9ff();
                l.grad = None;
                l.fg = crate::theme::tokens::fixed_rgba_151824ff();
                l.kicker = crate::theme::tokens::fixed_rgba_6558eeff();
                l.title = crate::theme::tokens::fixed_rgba_151824ff();
                l.side = crate::theme::tokens::fixed_rgba_4d5262ff();
                l.side_past_op = 0.42;
                l.side_future_op = 0.42;
                l.zh = crate::theme::tokens::fixed_rgba_6a6f80ff();
                l.accent = crate::theme::tokens::fixed_rgba_6558eeff();
                l.on_accent = crate::theme::tokens::white_solid();
                l.pending = 0.62;
                l.word_past = crate::theme::tokens::fixed_rgba_151824ff();
                l.word_active = crate::theme::tokens::white_solid();
                l.band = crate::theme::tokens::fixed_rgba_6558eeff();
                l.arr = Arr::Prototype;
                l.bar = BarKind::Number;
                l.bg_opacity = 0.14;
                l.shade_top = None;
                l.shade_bottom = None;
                l.panel_light = false;
                l.title_size = (24., 0.022, 40.);
                l.act_s = (20., 0.0235, 38.);
                l.act_m = (28., 0.03, 50.);
                l.act_l = (32., 0.04, 62.);
                l.side_s = (10., 0.009, 13.);
                l.side_m = (12., 0.0103, 17.);
                l.side_l = (14., 0.013, 21.);
            }
            Kind::Apple => {
                l.bg = crate::theme::tokens::fixed_rgba_f5f5f7ff();
                l.grad = Some((
                    180.,
                    crate::theme::tokens::white_solid(),
                    crate::theme::tokens::fixed_rgba_e6e6ecff(),
                ));
                l.fg = crate::theme::tokens::fixed_rgba_1d1d1fff();
                l.kicker = crate::theme::tokens::fixed_rgba_7d2bbdff();
                l.title = crate::theme::tokens::fixed_rgba_1d1d1fff();
                l.side = crate::theme::tokens::fixed_rgba_1d1d1f94();
                l.side_past_op = 0.46;
                l.side_future_op = 0.46;
                l.zh = crate::theme::tokens::fixed_rgba_1d1d1f8f();
                l.accent = crate::theme::tokens::fixed_rgba_7d2bbdff();
                l.on_accent = crate::theme::tokens::white_solid();
                l.pending = 0.62;
                l.word_past = crate::theme::tokens::fixed_rgba_1d1d1fff();
                l.word_active = crate::theme::tokens::black_solid();
                l.band = crate::theme::tokens::fixed_rgba_7d2bbd33();
                l.arr = Arr::Center;
                l.forced_center = true;
                l.bar = BarKind::None;
                l.bg_opacity = 0.2;
                l.shade_top = None;
                l.shade_bottom = None;
                l.title_size = (24., 0.021, 38.);
                l.act_s = (20., 0.022, 36.);
                l.act_m = (26., 0.0265, 44.);
                l.act_l = (30., 0.0375, 58.);
                l.side_s = (9., 0.0082, 12.);
                l.side_m = (11., 0.0092, 15.);
                l.side_l = (13., 0.0115, 18.);
            }
            Kind::Spotify => {
                l.bg = crate::theme::tokens::black_solid();
                l.grad = None;
                l.fg = crate::theme::tokens::white_solid();
                l.kicker = crate::theme::tokens::fixed_rgba_1ed760ff();
                l.title = crate::theme::tokens::white_solid();
                l.side = crate::theme::tokens::fixed_rgba_ffffff9e();
                l.side_past_op = 0.46;
                l.side_future_op = 0.46;
                l.zh = crate::theme::tokens::fixed_rgba_ffffff94();
                l.accent = crate::theme::tokens::fixed_rgba_1ed760ff();
                l.on_accent = crate::theme::tokens::black_solid();
                l.pending = 0.55;
                l.word_past = crate::theme::tokens::white_solid();
                l.word_active = crate::theme::tokens::white_solid();
                l.band = crate::theme::tokens::fixed_rgba_1ed7608c();
                l.arr = Arr::Spotify;
                l.bar = BarKind::None;
                l.bg_opacity = 0.5;
                l.shade_top = None;
                l.shade_bottom = Some((
                    crate::theme::tokens::black_solid(),
                    crate::theme::tokens::clear(),
                ));
                l.kicker_dot = Dot::Circle;
                l.title_size = (26., 0.031, 58.);
                l.act_s = (21., 0.0235, 40.);
                l.act_m = (26., 0.0295, 52.);
                l.act_l = (32., 0.04, 64.);
                l.side_s = (10., 0.009, 14.);
                l.side_m = (12., 0.0105, 18.);
                l.side_l = (14., 0.0135, 22.);
            }
            Kind::News => {
                l.bg = crate::theme::tokens::fixed_rgba_f2eee3ff();
                l.grad = None;
                l.fg = crate::theme::tokens::fixed_rgba_17140fff();
                l.kicker = crate::theme::tokens::fixed_rgba_5a5244ff();
                l.title = crate::theme::tokens::fixed_rgba_17140fff();
                l.side = crate::theme::tokens::fixed_rgba_6b635485();
                l.side_past_op = 0.52;
                l.side_future_op = 0.52;
                l.zh = crate::theme::tokens::fixed_rgba_5a5244ff();
                l.accent = crate::theme::tokens::fixed_rgba_a24f2aff();
                l.on_accent = crate::theme::tokens::white_solid();
                l.pending = 0.62;
                l.word_past = crate::theme::tokens::fixed_rgba_17140fff();
                l.word_active = crate::theme::tokens::fixed_rgba_17140fff();
                l.band = crate::theme::tokens::fixed_rgba_a24f2a29();
                l.arr = Arr::Center;
                l.forced_center = true;
                l.bar = BarKind::None;
                l.serif = true;
                l.bg_opacity = 0.15;
                l.shade_top = None;
                l.shade_bottom = None;
                l.kicker_rule = true;
                l.title_rule = true;
                l.title_size = (26., 0.026, 48.);
                l.act_s = (19., 0.0195, 33.);
                l.act_m = (24., 0.024, 42.);
                l.act_l = (28., 0.034, 54.);
                l.side_s = (9., 0.008, 13.);
                l.side_m = (11., 0.0098, 16.);
                l.side_l = (13., 0.0125, 20.);
            }
            Kind::Plate => {
                l.bg = crate::theme::tokens::fixed_rgba_0b0b0cff();
                l.grad = None;
                l.fg = crate::theme::tokens::white_solid();
                l.kicker = crate::theme::tokens::fixed_rgba_ffffffa3();
                l.title = crate::theme::tokens::fixed_rgba_f2eee5ff();
                l.side = crate::theme::tokens::fixed_rgba_ffffffbd();
                l.side_past_op = 0.56;
                l.side_future_op = 0.56;
                l.zh = crate::theme::tokens::fixed_rgba_ffffffa8();
                l.accent = crate::theme::tokens::white_solid();
                l.word_past = crate::theme::tokens::white_solid();
                l.word_active = crate::theme::tokens::white_solid();
                l.band = crate::theme::tokens::fixed_rgba_ffffff47();
                l.arr = Arr::Plate;
                l.bar = BarKind::None;
                l.bg_opacity = 1.0;
                l.bg_clear = true;
                l.shade_top = Some((
                    180.,
                    crate::theme::tokens::fixed_rgba_0000008c(),
                    crate::theme::tokens::clear(),
                    crate::theme::tokens::clear(),
                ));
                l.shade_bottom = Some((
                    crate::theme::tokens::fixed_rgba_000000f0(),
                    crate::theme::tokens::clear(),
                ));
                l.serif = true;
                l.title_size = (18., 0.0155, 28.);
                l.act_s = (21., 0.021, 36.);
                l.act_m = (26., 0.0275, 48.);
                l.act_l = (31., 0.0385, 60.);
                l.side_s = (10., 0.0082, 13.);
                l.side_m = (12., 0.01, 17.);
                l.side_l = (14., 0.013, 21.);
            }
            Kind::Console => {
                l.bg = crate::theme::tokens::fixed_rgba_080b0dff();
                l.grad = None;
                l.fg = crate::theme::tokens::fixed_rgba_f2fff7ff();
                l.kicker = crate::theme::tokens::fixed_rgba_8dffb9ff();
                l.title = crate::theme::tokens::fixed_rgba_e2fff0ff();
                l.side = crate::theme::tokens::fixed_rgba_d6e7deff();
                l.side_past_op = 0.56;
                l.side_future_op = 0.56;
                l.zh = crate::theme::tokens::fixed_rgba_c4e8d4b3();
                l.accent = crate::theme::tokens::fixed_rgba_78ffaaff();
                l.on_accent = crate::theme::tokens::fixed_rgba_06120aff();
                l.pending = 0.55;
                l.word_past = crate::theme::tokens::fixed_rgba_eafff2ff();
                l.word_active = crate::theme::tokens::white_solid();
                l.band = crate::theme::tokens::fixed_rgba_78ffaa6b();
                l.arr = Arr::Center;
                l.forced_center = true;
                l.bar = BarKind::None;
                l.mono = true;
                l.bg_opacity = 0.5;
                l.shade_top = Some((
                    180.,
                    crate::theme::tokens::fixed_rgba_060a0cf0(),
                    crate::theme::tokens::fixed_rgba_060a0cdb(),
                    crate::theme::tokens::fixed_rgba_060a0cdb(),
                ));
                l.shade_bottom = None;
                l.kicker_box = true;
                l.lines_plate = true;
                l.title_upper = true;
                l.title_size = (22., 0.022, 40.);
                l.act_s = (19., 0.02, 34.);
                l.act_m = (24., 0.0265, 44.);
                l.act_l = (28., 0.034, 56.);
                l.side_s = (9., 0.008, 12.);
                l.side_m = (11., 0.0095, 15.);
                l.side_l = (13., 0.012, 19.);
            }
        }
        // 主题包覆盖（真壳 `themes/*.css` 里 `html[data-theme] .wallpaper …`）：
        // 每个包都是一套独立版面，先把基础主题留下的版式/装饰字段清回默认，再套包自己的。
        if pack != Pack::None {
            l.bg = crate::theme::tokens::fixed_rgba_0d0906ff();
            l.grad = Some((
                160.,
                crate::theme::tokens::fixed_rgba_3a2517ff(),
                crate::theme::tokens::fixed_rgba_0d0906ff(),
            ));
            l.fg = crate::theme::tokens::fixed_rgba_fff8ecff();
            l.kicker = crate::theme::tokens::fixed_rgba_d7f27aff();
            l.title = crate::theme::tokens::fixed_rgba_f8f0e4ff();
            l.side = crate::theme::tokens::fixed_rgba_fff5e8d1();
            l.side_past_op = 0.92;
            l.side_future_op = 0.3;
            l.zh = crate::theme::tokens::fixed_rgba_f4e8d79e();
            l.accent = crate::theme::tokens::fixed_rgba_d7f27aff();
            l.on_accent = crate::theme::tokens::fixed_rgba_0a0a0aff();
            l.pending = 0.42;
            l.word_past = crate::theme::tokens::fixed_rgba_fff8ecff();
            l.word_active = crate::theme::tokens::white_solid();
            l.word_solid = None;
            l.band = crate::theme::tokens::fixed_rgba_d7f27a57();
            l.mono = false;
            l.serif = false;
            l.arr = Arr::TopLeft;
            l.forced_center = false;
            l.bar = BarKind::Rule;
            l.hide_side = false;
            l.log = false;
            l.bg_opacity = 0.94;
            l.bg_clear = false;
            l.shade_top = Some((
                90.,
                crate::theme::tokens::fixed_rgba_120b06f0(),
                crate::theme::tokens::fixed_rgba_2214098f(),
                crate::theme::tokens::fixed_rgba_100a06db(),
            ));
            l.shade_bottom = Some((
                crate::theme::tokens::fixed_rgba_080503c7(),
                crate::theme::tokens::fixed_rgba_08050300(),
            ));
            l.panel_light = false;
            l.kicker_dot = Dot::None;
            l.kicker_box = false;
            l.kicker_rule = false;
            l.kicker_prefix = "";
            l.lines_plate = false;
            l.active_frame = false;
            l.title_size = (24., 0.0245, 44.);
            l.title_upper = false;
            l.title_rule = false;
            l.act_s = (24., 0.026, 46.);
            l.act_m = (30., 0.037, 76.);
            l.act_l = (34., 0.046, 92.);
            l.side_s = (12., 0.012, 22.);
            l.side_m = (14., 0.0145, 28.);
            l.side_l = (16., 0.017, 32.);
        }
        match pack {
            Pack::None => {}
            Pack::LiquidGlass => {
                // 不再用近实黑的 shade_top 盖住整幅；只保留底部压暗保证歌词可读，让海军蓝渐变透出来。
                l.shade_top = None;
                l.shade_bottom = Some((
                    crate::theme::tokens::fixed_rgba_040711a8(),
                    crate::theme::tokens::fixed_rgba_04071100(),
                ));
                l.bg = crate::theme::tokens::fixed_rgba_03060dff();
                l.grad = Some((
                    160.,
                    crate::theme::tokens::fixed_rgba_122a55ff(),
                    crate::theme::tokens::fixed_rgba_040812ff(),
                ));
                l.fg = crate::theme::tokens::white_solid();
                l.kicker = crate::theme::tokens::fixed_rgba_8fe3ffeb();
                l.title = crate::theme::tokens::fixed_rgba_eef4ffff();
                l.side = crate::theme::tokens::fixed_rgba_dce9ffc7();
                l.side_past_op = 0.72;
                l.side_future_op = 0.4;
                l.accent = crate::theme::tokens::fixed_rgba_9fe8ffff();
                l.word_past = crate::theme::tokens::white_solid();
                l.word_active = crate::theme::tokens::fixed_rgba_fffffff5();
                l.band = crate::theme::tokens::fixed_rgba_8fe3ff8c();
                l.kicker_dot = Dot::Circle;
                l.arr = Arr::Center;
                l.forced_center = true;
                l.bar = BarKind::None;
                // 模糊封面只留 44% 作为色晕，让海军蓝渐变透出来（原 88% 把底光全压成纯黑）。
                l.bg_opacity = 0.44;
                l.plain_keep_grad = true;
                l.zh = crate::theme::tokens::fixed_rgba_c7d6f0b8();
                l.active_frame = true;
                l.title_size = (22., 0.0195, 36.);
            }
            Pack::Glass2 => {
                l.bg = crate::theme::tokens::fixed_rgba_eef2faff();
                l.grad = Some((
                    150.,
                    crate::theme::tokens::fixed_rgba_eef2faff(),
                    crate::theme::tokens::fixed_rgba_f4eef7ff(),
                ));
                l.fg = crate::theme::tokens::fixed_rgba_16223aff();
                l.kicker = crate::theme::tokens::fixed_rgba_3356ffff();
                l.title = crate::theme::tokens::fixed_rgba_16223aff();
                l.side = crate::theme::tokens::fixed_rgba_16223aad();
                l.side_past_op = 0.72;
                l.side_future_op = 0.4;
                l.zh = crate::theme::tokens::fixed_rgba_16223a99();
                l.accent = crate::theme::tokens::fixed_rgba_4d6bffff();
                l.on_accent = crate::theme::tokens::white_solid();
                l.word_past = crate::theme::tokens::fixed_rgba_16223aff();
                l.word_active = crate::theme::tokens::fixed_rgba_20305cff();
                l.band = crate::theme::tokens::fixed_rgba_4d6bff57();
                l.arr = Arr::RightPane;
                l.bar = BarKind::Rule;
                l.bg_opacity = 0.26;
                l.shade_top = None;
                l.shade_bottom = None;
                l.panel_light = true;
                l.kicker_dot = Dot::Square;
                l.title_size = (18., 0.016, 28.);
                l.act_m = (28., 0.032, 64.);
            }
            Pack::MinimalMaxi => {
                l.bg = crate::theme::tokens::fixed_rgba_fafaf7ff();
                l.grad = None;
                l.fg = crate::theme::tokens::fixed_rgba_0b0b0cff();
                l.kicker = crate::theme::tokens::fixed_rgba_e10d00ff();
                l.title = crate::theme::tokens::fixed_rgba_0b0b0cff();
                l.side = crate::theme::tokens::fixed_rgba_0b0b0c9e();
                l.zh = crate::theme::tokens::fixed_rgba_0b0b0c8c();
                l.accent = crate::theme::tokens::fixed_rgba_e10d00ff();
                l.on_accent = crate::theme::tokens::white_solid();
                l.word_past = crate::theme::tokens::fixed_rgba_0b0b0cff();
                l.word_active = crate::theme::tokens::fixed_rgba_0b0b0cff();
                l.band = crate::theme::tokens::fixed_rgba_e10d0057();
                l.arr = Arr::Footer;
                l.bar = BarKind::Rule;
                l.hide_side = true;
                l.bg_opacity = 0.12;
                l.shade_top = None;
                l.shade_bottom = None;
                l.panel_light = true;
                l.maxi_wall = true;
                l.kicker_dot = Dot::Square;
                l.title_size = (15., 0.0115, 22.);
                l.act_s = (26., 0.029, 54.);
                l.act_m = (38., 0.054, 104.);
                l.act_l = (38., 0.054, 108.);
            }
            Pack::MonoTech => {
                l.bg = crate::theme::tokens::fixed_rgba_08090aff();
                l.grad = None;
                l.fg = crate::theme::tokens::fixed_rgba_f2f2f2ff();
                l.bg = crate::theme::tokens::fixed_rgba_08090aff();
                l.grad = None;
                l.tui = true;
                l.kicker = crate::theme::tokens::fixed_rgba_c6ff3dff();
                l.title = crate::theme::tokens::fixed_rgba_f2f2f2ff();
                l.side = crate::theme::tokens::fixed_rgba_9a9a9ad9();
                l.side_past_op = 0.72;
                l.side_future_op = 0.4;
                l.zh = crate::theme::tokens::fixed_rgba_9a9a9acc();
                l.accent = crate::theme::tokens::fixed_rgba_c6ff3dff();
                l.on_accent = crate::theme::tokens::fixed_rgba_0a0b0cff();
                l.pending = 0.42;
                l.word_past = crate::theme::tokens::fixed_rgba_e8e8e8ff();
                l.word_active = crate::theme::tokens::fixed_rgba_0a0b0cff();
                l.word_solid = Some(crate::theme::tokens::fixed_rgba_c6ff3dff());
                l.band = crate::theme::tokens::fixed_rgba_c6ff3dff();
                l.mono = true;
                l.arr = Arr::TopLeft;
                l.bar = BarKind::Prompt;
                l.bg_opacity = 0.7;
                l.shade_top = None;
                l.shade_bottom = None;
                l.kicker_prefix = "# ";
                l.title_upper = true;
                l.title_size = (22., 0.022, 40.);
            }
            Pack::Surveillance => {
                l.bg = crate::theme::tokens::fixed_rgba_060a08ff();
                l.grad = Some((
                    160.,
                    crate::theme::tokens::fixed_rgba_0b1210ff(),
                    crate::theme::tokens::fixed_rgba_020403ff(),
                ));
                l.fg = crate::theme::tokens::fixed_rgba_f2fff7ff();
                l.kicker = crate::theme::tokens::fixed_rgba_9dffc4ff();
                l.title = crate::theme::tokens::fixed_rgba_e2fff0ff();
                l.side = crate::theme::tokens::fixed_rgba_cdecdebf();
                l.side_past_op = 0.68;
                l.side_future_op = 0.4;
                l.zh = crate::theme::tokens::fixed_rgba_c4e8d4c2();
                l.accent = crate::theme::tokens::fixed_rgba_ff3b30ff();
                l.on_accent = crate::theme::tokens::fixed_rgba_04120aff();
                l.pending = 0.55;
                l.word_past = crate::theme::tokens::fixed_rgba_eafff2ff();
                l.word_active = crate::theme::tokens::white_solid();
                l.band = crate::theme::tokens::fixed_rgba_78ffaa8c();
                l.mono = true;
                l.arr = Arr::TopLeft;
                l.bar = BarKind::None;
                l.log = true;
                l.shade_top = Some((
                    90.,
                    crate::theme::tokens::fixed_rgba_030705eb(),
                    crate::theme::tokens::fixed_rgba_050b088c(),
                    crate::theme::tokens::fixed_rgba_020504f0(),
                ));
                l.shade_bottom = None;
                l.bg_opacity = 0.45;
                l.kicker_dot = Dot::Red;
                l.kicker_prefix = "";
                l.title_upper = true;
                l.title_size = (22., 0.022, 40.);
                l.act_s = (24., 0.026, 46.);
                l.act_m = (30., 0.037, 76.);
                l.act_l = (34., 0.046, 92.);
                l.side_s = (12., 0.012, 22.);
                l.side_m = (14., 0.0145, 28.);
                l.side_l = (16., 0.017, 32.);
            }
            Pack::FoliaPoster => {
                // 深墨墙面 + 米色印刷海报（纸面由当前句块自带）
                l.bg = crate::theme::tokens::fixed_rgba_120f0bff();
                l.grad = Some((
                    180.,
                    crate::theme::tokens::fixed_rgba_17120dff(),
                    crate::theme::tokens::fixed_rgba_0c0a07ff(),
                ));
                l.fg = crate::theme::tokens::fixed_rgba_17110bff();
                l.kicker = crate::theme::tokens::fixed_rgba_e14a34ff();
                l.title = crate::theme::tokens::fixed_rgba_f1e6d0ff();
                l.side = crate::theme::tokens::fixed_rgba_efe4cf80();
                l.side_past_op = 0.56;
                l.side_future_op = 0.34;
                l.zh = crate::theme::tokens::fixed_rgba_17110ba0();
                l.accent = crate::theme::tokens::fixed_rgba_e14a34ff();
                l.on_accent = crate::theme::tokens::fixed_rgba_fff6e6ff();
                l.word_past = crate::theme::tokens::fixed_rgba_17110bff();
                l.word_active = crate::theme::tokens::fixed_rgba_17110bff();
                l.band = crate::theme::tokens::fixed_rgba_e14a348c();
                l.arr = Arr::Footer;
                l.bar = BarKind::None;
                l.bg_opacity = 0.0;
                l.shade_top = None;
                l.shade_bottom = None;
                l.panel_light = false;
                l.poster_wall = true;
                l.kicker_dot = Dot::Square;
                l.title_upper = true;
                l.title_size = (26., 0.032, 60.);
                l.pending = 1.0;
                l.act_m = (24., 0.026, 44.);
                l.act_s = (20., 0.022, 38.);
                l.act_l = (28., 0.032, 54.);
                l.side_m = (14., 0.014, 24.);
            }
        }
        l
    }

    pub(super) fn act_size(&self, s: WpSize, vw: f32) -> f32 {
        let (lo, f, hi) = match s {
            WpSize::S => self.act_s,
            WpSize::M => self.act_m,
            WpSize::L => self.act_l,
        };
        (vw * f).clamp(lo, hi)
    }

    pub(super) fn side_size(&self, s: WpSize, vw: f32) -> f32 {
        let (lo, f, hi) = match s {
            WpSize::S => self.side_s,
            WpSize::M => self.side_m,
            WpSize::L => self.side_l,
        };
        (vw * f).clamp(lo, hi)
    }
}

pub(super) fn with_a(c: Rgba, a: f32) -> Rgba {
    Rgba {
        r: c.r,
        g: c.g,
        b: c.b,
        a: (c.a * a).clamp(0., 1.),
    }
}

pub(super) fn mix(a: Rgba, b: Rgba, t: f32) -> Rgba {
    let t = t.clamp(0., 1.);
    Rgba {
        r: a.r + (b.r - a.r) * t,
        g: a.g + (b.g - a.g) * t,
        b: a.b + (b.b - a.b) * t,
        a: a.a + (b.a - a.a) * t,
    }
}

pub(super) fn clamp_v(lo: f32, frac: f32, hi: f32, total: f32) -> f32 {
    (total * frac).clamp(lo, hi)
}
