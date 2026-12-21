//! 全屏壁纸模式（真壳 `#wallpaper` + `body.wallpaper-mode`）。
//!
//! 与主题包无关：这是盖在整棵树上的一层全屏字幕屏，含模糊封面底、压暗遮罩、
//! NOW PLAYING 题签与标题、大字当前句逐词高亮、上下 N 行侧句、右下「暂停 / 样式 / 退出」
//! 与样式面板（字号 / 行数 / 对齐 / 背景 / 标题，持久化在 `wallpaper.json`，对应真壳
//! localStorage `myt-wallpaper-style`）。监控美学主题包按真壳 `--wp-layout: log` 走终端日志版式。
//!
//! 对齐真壳 `src/player-js/01-theme-reader-shell.js` 600–1140 行与
//! `site/player.css` 1964 行起 + 各主题包 CSS 的壁纸规则。

use gpui::prelude::*;
use gpui::{
    AnyElement, BoxShadow, Context, Div, FontWeight, MouseButton, ObjectFit, Rgba, Window, div,
    img, linear_color_stop, linear_gradient, px, relative, rgba,
};

use crate::app::AppState;
use crate::player::words;
use crate::theme::{Kind, Pack, Palette};
use crate::transcript::{self, Cue, Word};

// ---------------------------------------------------------------------------
// 样式偏好：`myt-wallpaper-style` → `%LOCALAPPDATA%\myt-gpui\wallpaper.json`
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpSize {
    S,
    M,
    L,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpAlign {
    Left,
    Center,
    Right,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpShade {
    Cover,
    Deep,
    Plain,
}

#[derive(Clone, Debug, PartialEq)]
pub struct WpStyle {
    pub size: WpSize,
    pub lines: u8,
    pub align: WpAlign,
    pub shade: WpShade,
    pub title: bool,
}

impl Default for WpStyle {
    fn default() -> Self {
        Self {
            size: WpSize::M,
            lines: 7,
            align: WpAlign::Left,
            shade: WpShade::Cover,
            title: true,
        }
    }
}

impl WpStyle {
    fn path() -> std::path::PathBuf {
        crate::store::dir().join("wallpaper.json")
    }

    /// 容错读档（与真壳 `try{JSON.parse(localStorage…)}` 同口径：坏字段各自回默认）。
    pub fn load() -> Self {
        let mut s = Self::default();
        let Ok(raw) = std::fs::read_to_string(Self::path()) else {
            return s;
        };
        let Ok(v) = serde_json::from_str::<serde_json::Value>(&raw) else {
            return s;
        };
        match v.get("size").and_then(|x| x.as_str()) {
            Some("s") => s.size = WpSize::S,
            Some("l") => s.size = WpSize::L,
            _ => {}
        }
        if let Some(n) = v.get("lines").and_then(|x| x.as_u64())
            && matches!(n, 3 | 5 | 7)
        {
            s.lines = n as u8;
        }
        match v.get("align").and_then(|x| x.as_str()) {
            Some("center") => s.align = WpAlign::Center,
            Some("right") => s.align = WpAlign::Right,
            _ => {}
        }
        match v.get("shade").and_then(|x| x.as_str()) {
            Some("deep") => s.shade = WpShade::Deep,
            Some("plain") => s.shade = WpShade::Plain,
            _ => {}
        }
        if let Some(b) = v.get("title").and_then(|x| x.as_bool()) {
            s.title = b;
        }
        s
    }

    pub fn save(&self) {
        let title = if self.title { "on" } else { "off" };
        let (size, align, shade) = (
            match self.size {
                WpSize::S => "s",
                WpSize::M => "m",
                WpSize::L => "l",
            },
            match self.align {
                WpAlign::Left => "left",
                WpAlign::Center => "center",
                WpAlign::Right => "right",
            },
            match self.shade {
                WpShade::Cover => "cover",
                WpShade::Deep => "deep",
                WpShade::Plain => "plain",
            },
        );
        let body = format!(
            "{{\"size\":\"{size}\",\"lines\":{},\"align\":\"{align}\",\"shade\":\"{shade}\",\"title\":\"{title}\"}}",
            self.lines
        );
        let _ = std::fs::write(Self::path(), body);
    }

    /// 真壳 `setWallpaperStyle(key, val)`。
    pub fn set(&mut self, key: &str, val: &str) -> bool {
        match key {
            "size" => match val {
                "s" => self.size = WpSize::S,
                "m" => self.size = WpSize::M,
                "l" => self.size = WpSize::L,
                _ => return false,
            },
            "lines" => match val {
                "3" => self.lines = 3,
                "5" => self.lines = 5,
                "7" => self.lines = 7,
                _ => return false,
            },
            "align" => match val {
                "left" => self.align = WpAlign::Left,
                "center" => self.align = WpAlign::Center,
                "right" => self.align = WpAlign::Right,
                _ => return false,
            },
            "shade" => match val {
                "cover" => self.shade = WpShade::Cover,
                "deep" => self.shade = WpShade::Deep,
                "plain" => self.shade = WpShade::Plain,
                _ => return false,
            },
            "title" => match val {
                "on" => self.title = true,
                "off" => self.title = false,
                _ => return false,
            },
            _ => return false,
        }
        true
    }
}

// ---------------------------------------------------------------------------
// 每套主题 / 主题包的壁纸外观（对应真壳 `html[data-theme] .wallpaper …` 覆盖）
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq)]
enum Arr {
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
enum BarKind {
    Rule,
    Number,
    Prompt,
    None,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Dot {
    None,
    Circle,
    Square,
    Red,
}

struct Look {
    bg: Rgba,
    grad: Option<(f32, Rgba, Rgba)>,
    fg: Rgba,
    kicker: Rgba,
    title: Rgba,
    side: Rgba,
    side_past_op: f32,
    side_future_op: f32,
    zh: Rgba,
    accent: Rgba,
    on_accent: Rgba,
    pending: f32,
    word_past: Rgba,
    word_active: Rgba,
    word_solid: Option<Rgba>,
    band: Rgba,
    mono: bool,
    serif: bool,
    arr: Arr,
    forced_center: bool,
    bar: BarKind,
    hide_side: bool,
    log: bool,
    bg_opacity: f32,
    bg_clear: bool,
    plain_keep_grad: bool,
    shade_top: Option<(f32, Rgba, Rgba, Rgba)>,
    shade_bottom: Option<(Rgba, Rgba)>,
    panel_light: bool,
    poster_wall: bool,
    /// MinimalMaxi 的壁纸排版：题签绝对左上、正文从 12vh 起、标题压左下，
    /// 当前句前是 12px 红方块而不是竖线（真壳 minimal-maxi.css 210–226 行）。
    maxi_wall: bool,
    tui: bool,
    kicker_dot: Dot,
    kicker_box: bool,
    kicker_rule: bool,
    kicker_prefix: &'static str,
    lines_plate: bool,
    active_frame: bool,
    title_size: (f32, f32, f32),
    title_upper: bool,
    title_rule: bool,
    act_s: (f32, f32, f32),
    act_m: (f32, f32, f32),
    act_l: (f32, f32, f32),
    side_s: (f32, f32, f32),
    side_m: (f32, f32, f32),
    side_l: (f32, f32, f32),
}

impl Look {
    fn of(kind: Kind, pack: Pack) -> Self {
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

    fn act_size(&self, s: WpSize, vw: f32) -> f32 {
        let (lo, f, hi) = match s {
            WpSize::S => self.act_s,
            WpSize::M => self.act_m,
            WpSize::L => self.act_l,
        };
        (vw * f).clamp(lo, hi)
    }

    fn side_size(&self, s: WpSize, vw: f32) -> f32 {
        let (lo, f, hi) = match s {
            WpSize::S => self.side_s,
            WpSize::M => self.side_m,
            WpSize::L => self.side_l,
        };
        (vw * f).clamp(lo, hi)
    }
}

fn with_a(c: Rgba, a: f32) -> Rgba {
    Rgba {
        r: c.r,
        g: c.g,
        b: c.b,
        a: (c.a * a).clamp(0., 1.),
    }
}

fn mix(a: Rgba, b: Rgba, t: f32) -> Rgba {
    let t = t.clamp(0., 1.);
    Rgba {
        r: a.r + (b.r - a.r) * t,
        g: a.g + (b.g - a.g) * t,
        b: a.b + (b.b - a.b) * t,
        a: a.a + (b.a - a.a) * t,
    }
}

fn clamp_v(lo: f32, frac: f32, hi: f32, total: f32) -> f32 {
    (total * frac).clamp(lo, hi)
}

// ---------------------------------------------------------------------------
// AppState：开关 / 样式面板动作
// ---------------------------------------------------------------------------

impl AppState {
    /// 真壳 `setWallpaper(on)`：进入前要求有字幕稿（`subtitlePluginOn()`），
    /// 收起浮层，再盖上全屏壁纸层。
    pub(crate) fn wallpaper_toggle(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        if self.ui.wallpaper_open() {
            self.wallpaper_exit(window, cx);
            return;
        }
        // 真壳 setWallpaper 只要求字幕插件开启（subtitlePluginOn）；没有稿也允许进，
        // 壁纸里显示占位文案。实时识别时更不能因为没有原文字稿被挡在门外。
        if !self.module_on("transcript") {
            self.toast("没有可显示的字幕。", cx);
            return;
        }
        *self.ui.sheet_mut() = None;
        *self.ui.player_open_mut() = false;
        *self.ui.wp_style_open_mut() = false;
        // 真壳 setWallpaper(true) 会先 setImmersive(false)，再切全屏（requestFullscreen）
        *self.ui.immersive_mut() = false;
        if self.ui.study().open {
            self.study_close(cx);
        }
        *self.ui.wallpaper_open_mut() = true;
        if !window.is_fullscreen() {
            window.toggle_fullscreen();
            *self.ui.wp_fs_mut() = true;
        } else {
            *self.ui.wp_fs_mut() = false;
        }
        cx.notify();
    }

    pub(crate) fn wallpaper_exit(&mut self, window: &mut Window, cx: &mut Context<Self>) {
        *self.ui.wallpaper_open_mut() = false;
        *self.ui.wp_style_open_mut() = false;
        // 只还回自己开的系统全屏（用户本来就是全屏时不越权退出）
        let owned = *self.ui.wp_fs_mut();
        *self.ui.wp_fs_mut() = false;
        if owned && window.is_fullscreen() {
            window.toggle_fullscreen();
        }
        cx.notify();
    }

    pub(crate) fn wallpaper_set(&mut self, key: &str, val: &str, cx: &mut Context<Self>) {
        if self.ui.wp_style_mut().set(key, val) {
            self.ui.wp_style().save();
            *self.ui.wp_style_open_mut() = true;
            cx.notify();
        }
    }

    pub(crate) fn wallpaper_reset(&mut self, cx: &mut Context<Self>) {
        *self.ui.wp_style_mut() = WpStyle::default();
        self.ui.wp_style().save();
        cx.notify();
    }

    // -----------------------------------------------------------------------
    // 渲染
    // -----------------------------------------------------------------------

    pub(crate) fn wallpaper_layer(
        &mut self,
        _p: &Palette,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) -> AnyElement {
        let vw = window.viewport_size().width.as_f32();
        let vh = window.viewport_size().height.as_f32();
        let look = Look::of(self.prefs.kind(), self.prefs.pack());
        let style = self.ui.wp_style().clone();
        let t = self.library.elapsed();
        let playing = self.library.playing();

        let ep = self.current_episode().cloned();
        let duration = ep.as_ref().map(|e| e.seconds.max(1) as f32).unwrap_or(1.);
        let show = ep
            .as_ref()
            .map(|e| e.show.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| "MyTranscript".to_string());
        let title = ep
            .as_ref()
            .map(|e| e.title.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| show.clone());
        let slug = ep.as_ref().map(|e| e.slug.clone()).unwrap_or_default();

        // 实时识别进行中：壁纸显示本次实时识别出的行（最新一行高亮），
        // 而不是原文字稿；还没有任何行时显示「实时识别中…」/错误原因。
        let live_on = self.rt.live_on();
        let live_empty_text = if live_on {
            if self.rt.live_err() {
                self.rt.live_text().to_string()
            } else {
                "实时识别中…".to_string()
            }
        } else {
            "这一集没有可显示的字幕。".to_string()
        };
        let live_cues: Vec<Cue> = if live_on {
            let lines = self.rt.live_lines();
            lines
                .iter()
                .enumerate()
                .map(|(i, l)| {
                    let start = l.at as f64;
                    let end = lines
                        .get(i + 1)
                        .map(|n| n.at as f64)
                        .filter(|e| *e > start)
                        .unwrap_or(start + 5.0);
                    Cue {
                        t: start,
                        end,
                        en: l.text.clone(),
                        zh: None,
                        words: transcript::build_timed_words(&l.text, start, end),
                        speaker: None,
                    }
                })
                .collect()
        } else {
            Vec::new()
        };

        // 当前句：与逐句稿同一口径（读完后 0.35s 余量内算当前句）；
        // 壁纸另有 `wpCueIndex` 兜底——读完最后一句后停在最后一句，不留空屏。
        // 实时识别没有句级时间轴，始终以最后一行作为当前行。
        let (total, ci) = if live_on {
            let n = live_cues.len();
            (n, n.saturating_sub(1))
        } else {
            let cues = self.cues_ref();
            let n = cues.len();
            let active = cues.iter().rposition(|c| c.t as f32 <= t).filter(|&i| {
                let c = &cues[i];
                let next = cues.get(i + 1).map(|c| c.t as f32);
                t <= words::speech_end(&c.words, c.t as f32, next, duration) + 0.35
            });
            let ci = active
                .or_else(|| cues.iter().rposition(|c| c.t as f32 <= t))
                .unwrap_or(0);
            (n, ci)
        };

        // 只克隆当前要画的那几句（≤ 48 行日志 / ≤ 7 行歌词），整集 900 句不碰
        let (win_cues, win_from): (Vec<Cue>, usize) = if live_on {
            if live_cues.is_empty() {
                (Vec::new(), 0)
            } else if look.log {
                let max = 48usize;
                let from = ci.saturating_sub(max);
                (live_cues[from..=ci].to_vec(), from)
            } else {
                let w = style.lines.max(3) as usize;
                let start = if total > w {
                    ci.saturating_sub(w / 2).min(total - w)
                } else {
                    0
                };
                let end = (start + w).min(total);
                (live_cues[start..end].to_vec(), start)
            }
        } else {
            let cues = self.cues_ref();
            if cues.is_empty() {
                (Vec::new(), 0)
            } else if look.log {
                let max = 48usize;
                let from = ci.saturating_sub(max);
                (cues[from..=ci].to_vec(), from)
            } else {
                let w = style.lines.max(3) as usize;
                let start = if total > w {
                    ci.saturating_sub(w / 2).min(total - w)
                } else {
                    0
                };
                let end = (start + w).min(total);
                (cues[start..end].to_vec(), start)
            }
        };

        // —— 1. 底色 / 模糊封面 / 阴影遮罩 ——
        let mut layer = div()
            .id("wallpaper")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .text_color(look.fg)
            .font_family(if look.mono {
                "Consolas"
            } else if look.serif {
                "Georgia"
            } else {
                "Segoe UI"
            })
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| {
                    // 真壳 document click：点空白收样式面板
                    if this.ui.wp_style_open() {
                        *this.ui.wp_style_open_mut() = false;
                        cx.notify();
                    }
                }),
            );
        layer = match look.grad {
            Some((angle, a, b)) => layer.bg(linear_gradient(
                angle,
                linear_color_stop(a, 0.),
                linear_color_stop(b, 1.),
            )),
            None => layer.bg(look.bg),
        };

        // 封面底图：`cover` 模糊；`deep` 更暗；`plain` 不画；主题包按各自不透明度叠在上面
        if style.shade != WpShade::Plain && !slug.is_empty() {
            let pic = if look.bg_clear {
                self.rt.art().bitmap(&slug)
            } else {
                self.rt.art().blurred(&slug)
            };
            if let Some(pic) = pic {
                let op = match style.shade {
                    WpShade::Cover => look.bg_opacity,
                    WpShade::Deep => look.bg_opacity * 0.62,
                    WpShade::Plain => 0.,
                };
                let inset = vw.max(vh) * 0.07 * 0.5;
                layer = layer.child(
                    div()
                        .absolute()
                        .left(px(-inset))
                        .top(px(-inset))
                        .w(relative(1.14))
                        .h(relative(1.14))
                        .opacity(op)
                        .child(img(pic).object_fit(ObjectFit::Cover).size_full()),
                );
            }
        }

        // 遮罩：主题各自的压暗层；deep/plain 按真壳收口覆盖
        match style.shade {
            WpShade::Plain => {
                // 液态玻璃的「无封面」模式保留主题海军蓝渐变，不再盖一层近黑实底。
                if !look.plain_keep_grad {
                    layer = layer.child(div().absolute().top_0().left_0().size_full().bg(
                        if (look.panel_light && !matches!(look.arr, Arr::Footer))
                            || (look.arr == Arr::Footer && look.bg.r > 0.5)
                        {
                            crate::theme::tokens::black_solid()
                        } else {
                            look.bg
                        },
                    ));
                }
            }
            WpShade::Deep => {
                layer = layer.child(div().absolute().top_0().left_0().size_full().bg(
                    linear_gradient(
                        90.,
                        linear_color_stop(crate::theme::tokens::black_80(), 0.),
                        linear_color_stop(crate::theme::tokens::fixed_rgba_000000e0(), 1.),
                    ),
                ));
            }
            WpShade::Cover => {
                if look.tui {
                    // mono-tech `.wp-shade`：深色横向渐隐 + 64px 荧光绿细网格，
                    // 把模糊封面压成终端底色上的暗纹。
                    layer = layer.child(div().absolute().top_0().left_0().size_full().bg(
                        linear_gradient(
                            90.,
                            linear_color_stop(crate::theme::tokens::fixed_rgba_08090af2(), 0.),
                            linear_color_stop(crate::theme::tokens::fixed_rgba_0b0c0edb(), 0.52),
                        ),
                    ));
                    let mut gx = 0.;
                    while gx < vw {
                        layer = layer.child(
                            div()
                                .absolute()
                                .left(px(gx))
                                .top_0()
                                .w(px(1.))
                                .h_full()
                                .bg(crate::theme::tokens::fixed_rgba_c6ff3d0b()),
                        );
                        gx += 64.;
                    }
                    let mut gy = 0.;
                    while gy < vh {
                        layer = layer.child(
                            div()
                                .absolute()
                                .top(px(gy))
                                .left_0()
                                .h(px(1.))
                                .w_full()
                                .bg(crate::theme::tokens::fixed_rgba_c6ff3d0b()),
                        );
                        gy += 64.;
                    }
                }
                if let Some((angle, a, _b, c)) = look.shade_top {
                    layer = layer.child(div().absolute().top_0().left_0().size_full().bg(
                        linear_gradient(angle, linear_color_stop(a, 0.), linear_color_stop(c, 1.)),
                    ));
                }
                if let Some((solid, clear)) = look.shade_bottom {
                    layer = layer.child(div().absolute().top_0().left_0().size_full().bg(
                        linear_gradient(
                            0.,
                            linear_color_stop(solid, 0.),
                            linear_color_stop(clear, 0.42),
                        ),
                    ));
                }
            }
        }

        // 海报墙壁纸：深墨墙面 + 细网格 + 旧海报残片 + 右上红灯 + 内嵌细框
        if look.poster_wall {
            let mut wall = div().absolute().top_0().left_0().size_full();
            let mut x = 0.;
            while x < vw {
                wall = wall.child(
                    div()
                        .absolute()
                        .left(px(x))
                        .top_0()
                        .w(px(1.))
                        .h_full()
                        .bg(crate::theme::tokens::white_04()),
                );
                x += 88.;
            }
            let mut y = 0.;
            while y < vh {
                wall = wall.child(
                    div()
                        .absolute()
                        .top(px(y))
                        .left_0()
                        .h(px(1.))
                        .w_full()
                        .bg(crate::theme::tokens::fixed_rgba_00000033()),
                );
                y += 116.;
            }
            // 墙上三张旧海报残片（对应 CSS background-position/size 的百分比口径）
            for (w_p, h_p, x_p, y_p, a) in [
                (0.21, 0.31, 0.80, 0.06, 0xefe4cf21u32),
                (0.13, 0.17, 0.66, 0.46, 0xefe4cf1a),
                (0.15, 0.13, 0.22, 0.78, 0xefe4cf14),
            ] {
                let w = vw * w_p;
                let h = vh * h_p;
                wall = wall.child(
                    div()
                        .absolute()
                        .left(px((vw - w) * x_p))
                        .top(px((vh - h) * y_p))
                        .w(px(w))
                        .h(px(h))
                        .bg(rgba(a)),
                );
            }
            let dia = vw * 0.17;
            wall = wall.child(
                div()
                    .absolute()
                    .left(px(vw * 0.88 - dia / 2.))
                    .top(px(vh * 0.13 - dia / 2.))
                    .size(px(dia))
                    .rounded_full()
                    .bg(crate::theme::tokens::fixed_rgba_e14a343f()),
            );
            // 顶部暖光 + 四角压暗 + 26px 内嵌展框
            wall = wall.child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(linear_gradient(
                        -90.,
                        linear_color_stop(crate::theme::tokens::fixed_rgba_ffd89c29(), 0.),
                        linear_color_stop(crate::theme::tokens::fixed_rgba_ffd89c00(), 0.58),
                    )),
            );
            wall = wall.child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(linear_gradient(
                        90.,
                        linear_color_stop(crate::theme::tokens::clear(), 0.55),
                        linear_color_stop(crate::theme::tokens::fixed_rgba_0000006b(), 1.),
                    )),
            );
            wall = wall.child(
                div()
                    .absolute()
                    .top(px(26.))
                    .left(px(26.))
                    .right(px(26.))
                    .bottom(px(26.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_efe4ca33()),
            );
            layer = layer.child(wall);
        }

        // —— 2. 题签 / 标题 / 字幕正文 ——
        let kicker_code = code_of(&title);
        let mut kicker_text = show.to_uppercase();
        if let Some(code) = kicker_code {
            kicker_text.push_str(" · ");
            kicker_text.push_str(&code);
        }
        kicker_text.push_str(if live_on {
            " · 实时识别"
        } else {
            " · 双语逐词"
        });

        let show_title = style.title && !look.log;
        let title_size = clamp_v(look.title_size.0, look.title_size.1, look.title_size.2, vw);

        let kicker_el = |text: String| {
            let mut k = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .text_size(px(if look.log { 11. } else { 12. }))
                .font_weight(FontWeight::BOLD)
                .text_color(look.kicker);
            if look.mono || look.serif {
                k = k.font_family(if look.mono { "Consolas" } else { "Georgia" });
            }
            if look.kicker_dot != Dot::None {
                let dot = div()
                    .flex_none()
                    .w(px(if look.poster_wall { 9. } else { 7. }))
                    .h(px(if look.poster_wall { 9. } else { 7. }));
                let dot = match look.kicker_dot {
                    Dot::Circle => dot.rounded_full().bg(look.kicker),
                    Dot::Square => dot.rounded(px(2.)).bg(look.accent),
                    Dot::Red => dot
                        .rounded_full()
                        .bg(crate::theme::tokens::fixed_rgba_ff3b30ff()),
                    Dot::None => dot,
                };
                k = k.child(dot);
            }
            if !look.kicker_prefix.is_empty() {
                k = k.child(
                    div()
                        .text_color(look.kicker)
                        .opacity(0.6)
                        .child(look.kicker_prefix.to_string()),
                );
            }
            k = k.child(crate::ui::tracked(&text));
            if look.kicker_box {
                k = k
                    .px(px(14.))
                    .py(px(7.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_8cffbe4d())
                    .bg(crate::theme::tokens::fixed_rgba_040c08b8());
            }
            if look.kicker_rule {
                k = k
                    .w(px((vw * 0.52).min(760.)))
                    .pb(px(10.))
                    .border_b_2()
                    .border_color(crate::theme::tokens::fixed_rgba_17140f8c());
            }
            k
        };

        let title_el = |text: &str| {
            let mut d = div()
                .text_size(px(title_size))
                .line_height(px(title_size * 1.14))
                .font_weight(FontWeight::BOLD)
                .text_color(look.title);
            if look.mono {
                d = d.font_family("Consolas");
            } else if look.serif {
                d = d.font_family("Georgia");
            }
            let shown = if look.title_upper {
                text.to_uppercase()
            } else {
                text.to_string()
            };
            if look.tui {
                // 真壳 mono-tech `.wp-title::before`：荧光绿 "$ " 提示符。
                d = d
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        div()
                            .text_size(px(title_size * 0.74))
                            .text_color(look.accent)
                            .child("$"),
                    )
                    .child(shown);
            } else if look.poster_wall {
                d = d
                    .child(
                        div()
                            .w(px(vw * 0.09))
                            .h(px(6.))
                            .mb(px(clamp_v(10., 0.014, 18., vh)))
                            .bg(crate::theme::tokens::fixed_rgba_e14a34ff()),
                    )
                    .child(shown);
            } else {
                d = d.child(shown);
            }
            if look.title_rule {
                d = d.child(
                    div()
                        .mt(px(16.))
                        .w(px((vw * 0.62).min(980.)))
                        .h(px(1.))
                        .bg(crate::theme::tokens::fixed_rgba_17140f66()),
                );
            }
            d
        };

        let align = if style.align == WpAlign::Right {
            WpAlign::Right
        } else if look.forced_center || style.align == WpAlign::Center {
            WpAlign::Center
        } else {
            WpAlign::Left
        };
        let mut act_fs = look.act_size(style.size, vw);
        if look.maxi_wall {
            // 真壳这句是 `font:700 var(--wp-active-size)/1.12` 不缩，但真实逐句稿偶尔
            // 一句 30+ 词，1440×900 下会压到底部标题；仅在将要溢出时按行数估算收一档。
            if let Some(cue) = win_cues.get(ci.saturating_sub(win_from)) {
                let avail_w = (vw * 0.78).min(1200.) - clamp_v(22., 0.022, 40., vw);
                // 正文从 12vh 起，下方要让出 9vh 的标题位与标题自身行高。
                let avail_h = vh - vh * 0.12 - vh * 0.09 - title_size * 1.5 - 22.;
                let chars = cue.en.trim().chars().count() as f32;
                let zh_chars = cue
                    .zh
                    .as_deref()
                    .map(|z| z.trim().chars().count() as f32)
                    .unwrap_or(0.);
                let zfs = clamp_v(15., 0.0135, 25., vw);
                let mut fs = act_fs;
                for _ in 0..4 {
                    let cpl = (avail_w / (fs * 0.58)).max(1.);
                    let lines = (chars / cpl).ceil().max(1.);
                    let zh_lines = if zh_chars > 0. {
                        (zh_chars / (avail_w / (zfs * 1.02)).max(1.)).ceil().max(1.)
                    } else {
                        0.
                    };
                    let total_h = lines * fs * 1.12
                        + if zh_chars > 0. {
                            clamp_v(16., 0.024, 30., vh) + zh_lines * zfs * 1.5
                        } else {
                            0.
                        };
                    if total_h <= avail_h {
                        break;
                    }
                    fs = (fs * avail_h / total_h).max(38.);
                }
                act_fs = fs;
            }
        }
        let side_fs = look.side_size(style.size, vw);
        let text_align = match align {
            WpAlign::Center => gpui::TextAlign::Center,
            WpAlign::Right => gpui::TextAlign::Right,
            WpAlign::Left => gpui::TextAlign::Left,
        };

        // 正文区
        if look.log {
            // —— 终端日志版式（监控美学） ——
            let lfs = clamp_v(13., 0.0102, 19., vw);
            let lh = lfs * 1.4;
            let zfs = clamp_v(12., 0.0086, 16., vw);
            let pad_t = clamp_v(24., 0.04, 46., vh);
            let pad_x = clamp_v(20., 0.034, 64., vw);
            let pad_b = clamp_v(66., 0.09, 110., vh);
            let avail = (vh - pad_t - pad_b - 34.).max(80.);
            let row_h = lh + 2.;
            let active_extra = zfs * 1.45 + 5.;
            let max_rows = (((avail - active_extra) / row_h).floor() as usize).clamp(2, 48);
            let skip = win_cues.len().saturating_sub(max_rows);
            let mut col = div().flex().flex_col().w_full().overflow_hidden();
            for (j, cue) in win_cues.iter().enumerate().skip(skip) {
                let active = win_from + j == ci;
                let txt = cue.en.trim();
                if txt.is_empty() {
                    continue;
                }
                let mut line = div()
                    .flex()
                    .flex_row()
                    .items_start()
                    .gap(px(14.))
                    .w_full()
                    .mb(px(2.))
                    .font_family("Consolas")
                    .text_size(px(lfs))
                    .line_height(px(lh));
                let stamp_color = if active {
                    crate::theme::tokens::fixed_rgba_beffd7a1()
                } else {
                    crate::theme::tokens::fixed_rgba_78d2a05c()
                };
                line = line.child(
                    div()
                        .flex_none()
                        .text_color(stamp_color)
                        .child(stamp(cue.t)),
                );
                let mut bodycol = div().flex().flex_col().flex_1().min_w_0();
                if active && live_on {
                    // 实时识别行没有词级时间轴：整行高亮 + REC 光标
                    bodycol = bodycol.child(
                        div()
                            .flex()
                            .w_full()
                            .gap(px(4.))
                            .font_family("Consolas")
                            .text_size(px(lfs))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(crate::theme::tokens::fixed_rgba_f4fff9ff())
                            .child(div().child(txt.to_string()))
                            .child(
                                div()
                                    .text_color(crate::theme::tokens::fixed_rgba_ff3b30ff())
                                    .child("▌"),
                            ),
                    );
                } else if active {
                    let frac = frac_of(t, cue, duration);
                    let words = synth_words(cue);
                    let ws = words::Words::new(&words, t, frac);
                    let idx = ws.index();
                    let mut row = div()
                        .flex()
                        .flex_wrap()
                        .w_full()
                        .gap(px(lfs * 0.28))
                        .font_family("Consolas")
                        .text_size(px(lfs))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(crate::theme::tokens::fixed_rgba_f4fff9ff());
                    for (wi, w) in words.iter().enumerate() {
                        let st = word_state(Some(wi), idx);
                        let level = if st == WState::Active {
                            ws.level(wi)
                        } else {
                            1.
                        };
                        let c = match st {
                            WState::Past => crate::theme::tokens::fixed_rgba_eafff2ff(),
                            WState::Pending => {
                                with_a(crate::theme::tokens::fixed_rgba_eafff2ff(), 0.30)
                            }
                            WState::Active => mix(
                                crate::theme::tokens::fixed_rgba_eafff2ff(),
                                crate::theme::tokens::white_solid(),
                                level,
                            ),
                        };
                        if st == WState::Active {
                            // 监控美学日志版 active 词底色带
                            let under = with_a(crate::theme::tokens::fixed_rgba_78ffaa8c(), level);
                            row = row.child(
                                div()
                                    .relative()
                                    .child(
                                        div()
                                            .absolute()
                                            .left_0()
                                            .right_0()
                                            .bottom(px(lfs * 0.08))
                                            .h(px(lfs * 0.26))
                                            .bg(under),
                                    )
                                    .child(div().relative().text_color(c).child(w.text.clone())),
                            );
                            continue;
                        }
                        row = row.child(div().text_color(c).child(w.text.clone()));
                    }
                    // 行尾方块光标（真壳 `.wp-line.active .wp-en::after`，监控主题为 REC 红）
                    row = row.child(
                        div()
                            .text_color(crate::theme::tokens::fixed_rgba_ff3b30ff())
                            .child("▌"),
                    );
                    bodycol = bodycol.child(row);
                    if let Some(zh) = cue.zh.as_deref().map(str::trim).filter(|z| !z.is_empty()) {
                        bodycol = bodycol.child(
                            div()
                                .mt(px(3.))
                                .font_family("Consolas")
                                .text_size(px(zfs))
                                .line_height(px(zfs * 1.45))
                                .text_color(crate::theme::tokens::fixed_rgba_b0eccc70())
                                .child(zh.to_string()),
                        );
                    }
                } else {
                    bodycol = bodycol.child(
                        div()
                            .font_family("Consolas")
                            .text_color(crate::theme::tokens::fixed_rgba_9eecbe85())
                            .child(txt.to_string()),
                    );
                }
                line = line.child(bodycol);
                col = col.child(line);
            }
            if win_cues.is_empty() {
                col = col.child(
                    div()
                        .font_family("Consolas")
                        .text_size(px(lfs))
                        .text_color(crate::theme::tokens::fixed_rgba_f4fff9ff())
                        .child(live_empty_text.clone()),
                );
            }
            let body = div()
                .flex()
                .flex_col()
                .flex_1()
                .min_h_0()
                .w_full()
                .justify_end()
                .child(col);
            // 日志版式整体 padding 不同
            let content = div()
                .relative()
                .flex()
                .flex_col()
                .size_full()
                .pt(px(pad_t))
                .pb(px(pad_b))
                .pl(px(pad_x))
                .pr(px(pad_x))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_h_0()
                        .w_full()
                        .child(kicker_el(kicker_text))
                        .child(
                            div()
                                .mt(px(12.))
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_h_0()
                                .child(body),
                        ),
                );
            layer = layer.child(content);
        } else {
            let mut lines =
                div()
                    .flex()
                    .flex_col()
                    .w_full()
                    .justify_center()
                    .gap(px(if look.maxi_wall {
                        0.
                    } else {
                        clamp_v(4., 0.0075, 11., vh)
                    }));
            if look.lines_plate {
                lines = lines
                    .py(px(clamp_v(10., 0.014, 18., vh)))
                    .px(px(clamp_v(16., 0.02, 28., vw)))
                    .border_t_1()
                    .border_b_1()
                    .border_color(crate::theme::tokens::fixed_rgba_8cffbe3d())
                    .bg(crate::theme::tokens::fixed_rgba_0208058a());
            }
            let win_len = win_cues.len();
            for (j, cue) in win_cues.iter().enumerate() {
                let idx_global = win_from + j;
                let active = idx_global == ci;
                if look.poster_wall && !active {
                    continue;
                }
                let is_past = idx_global < ci;
                let txt = cue.en.trim();
                if txt.is_empty() {
                    continue;
                }
                let ordinal = j + 1;
                if active {
                    let frac = frac_of(t, cue, duration);
                    let words = synth_words(cue);
                    let ws = words::Words::new(&words, t, frac);
                    let widx = ws.index();
                    let pl = match look.bar {
                        BarKind::Number | BarKind::Prompt => 46.,
                        BarKind::None => 0.,
                        BarKind::Rule => {
                            if align == WpAlign::Left {
                                if look.maxi_wall {
                                    clamp_v(22., 0.022, 40., vw)
                                } else {
                                    clamp_v(16., 0.017, 30., vw)
                                }
                            } else {
                                0.
                            }
                        }
                    };
                    let mut block = div()
                        .relative()
                        .w_full()
                        .flex()
                        .flex_col()
                        .when(look.poster_wall, |d| {
                            d.px(px(clamp_v(18., 0.020, 30., vw)))
                                .pt(px(clamp_v(14., 0.014, 22., vh)))
                                .pb(px(clamp_v(12., 0.012, 20., vh)))
                                .pl(px(clamp_v(34., 0.030, 52., vw)))
                        })
                        .when(!look.poster_wall, |d| {
                            d.py(px(if look.maxi_wall {
                                0.
                            } else {
                                clamp_v(6., 0.010, 16., vh)
                            }))
                            .pl(px(pl))
                        })
                        .text_align(text_align)
                        .when(align == WpAlign::Center, |d| d.items_center());
                    if look.poster_wall {
                        // 第二张衬纸（CSS ::after：右下略斜露出一条旧纸边）
                        block = block
                            .child(
                                div()
                                    .absolute()
                                    .top(px(-7.))
                                    .right(px(-30.))
                                    .bottom(px(-12.))
                                    .left(px(-14.))
                                    .bg(linear_gradient(
                                        176.,
                                        linear_color_stop(
                                            crate::theme::tokens::fixed_rgba_cfbf9fff(),
                                            0.,
                                        ),
                                        linear_color_stop(
                                            crate::theme::tokens::fixed_rgba_b3a184ff(),
                                            1.,
                                        ),
                                    ))
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_17151c57())
                                    .shadow(vec![
                                        BoxShadow::new(
                                            px(0.),
                                            px(18.),
                                            crate::theme::tokens::fixed_rgba_000000a6().into(),
                                        )
                                        .blur_radius(px(46.)),
                                    ]),
                            )
                            // 前纸（CSS ::before：米色旧纸 + 内嵌 7px 白细框 + 投影）
                            .child(
                                div()
                                    .absolute()
                                    .top(px(-20.))
                                    .right(px(-22.))
                                    .bottom(px(-16.))
                                    .left(px(-26.))
                                    .bg(linear_gradient(
                                        178.,
                                        linear_color_stop(
                                            crate::theme::tokens::fixed_rgba_f6ecd4ff(),
                                            0.,
                                        ),
                                        linear_color_stop(
                                            crate::theme::tokens::fixed_rgba_e7d8b9ff(),
                                            1.,
                                        ),
                                    ))
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_17151c75())
                                    .shadow(vec![
                                        BoxShadow::new(
                                            px(0.),
                                            px(26.),
                                            crate::theme::tokens::fixed_rgba_000000c7().into(),
                                        )
                                        .blur_radius(px(58.)),
                                    ])
                                    .child(
                                        div()
                                            .absolute()
                                            .top(px(7.))
                                            .left(px(7.))
                                            .right(px(7.))
                                            .bottom(px(7.))
                                            .border_1()
                                            .border_color(
                                                crate::theme::tokens::fixed_rgba_ffffff6b(),
                                            ),
                                    ),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .left(px(clamp_v(8., 0.008, 14., vw)))
                                    .top(px(clamp_v(2., 0.003, 6., vh)))
                                    .font_family("Georgia")
                                    .text_size(px(clamp_v(26., 0.024, 42., vw)))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(crate::theme::tokens::fixed_rgba_e14a34eb())
                                    .child("\u{201c}"),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .right(px(-24.))
                                    .top(px(-34.))
                                    .px(px(10.))
                                    .pt(px(5.))
                                    .pb(px(4.))
                                    .bg(crate::theme::tokens::fixed_rgba_e14a34ff())
                                    .font_family("Consolas")
                                    .text_size(px(9.5))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(crate::theme::tokens::fixed_rgba_fff6e6ff())
                                    .child(crate::ui::tracked("POSTER WALL")),
                            );
                    }
                    if look.active_frame {
                        block = block
                            .py(px(clamp_v(12., 0.018, 24., vh)))
                            .px(px(clamp_v(10., 0.010, 18., vw)))
                            .border_t_1()
                            .border_b_1()
                            .border_color(crate::theme::tokens::fixed_rgba_9fe8ff42());
                    }
                    if look.lines_plate {
                        block = block.rounded(px(0.));
                    }
                    if align != WpAlign::Center && align != WpAlign::Right {
                        match look.bar {
                            BarKind::Rule => {
                                if look.maxi_wall {
                                    // 真壳 `.wp-cue.active::before`：12px 红方块停在句子上方 1.35em。
                                    block = block.child(
                                        div()
                                            .absolute()
                                            .left(px(0.))
                                            .top(px(-act_fs * 1.35))
                                            .size(px(12.))
                                            .bg(look.accent),
                                    );
                                } else {
                                    block = block.child(
                                        div()
                                            .absolute()
                                            .left(px(0.))
                                            .top(px(8.))
                                            .bottom(px(8.))
                                            .w(px(4.))
                                            .rounded(px(8.))
                                            .bg(look.accent),
                                    );
                                }
                            }
                            BarKind::Number => {
                                block = block.child(
                                    div()
                                        .absolute()
                                        .left(px(0.))
                                        .top(px(4.))
                                        .font_family("Consolas")
                                        .text_size(px(11.))
                                        .text_color(with_a(look.accent, 0.62))
                                        .child(format!("{ordinal:02}")),
                                );
                            }
                            BarKind::Prompt => {
                                block = block.child(
                                    div()
                                        .absolute()
                                        .left(px(0.))
                                        .top(px(0.))
                                        .font_family("Consolas")
                                        .text_size(px(clamp_v(18., 0.016, 28., vw)))
                                        .font_weight(FontWeight::BOLD)
                                        .text_color(look.accent)
                                        .child(">"),
                                );
                                if look.tui {
                                    block = block.child(
                                        div()
                                            .absolute()
                                            .left(px(22.))
                                            .top(px(8.))
                                            .font_family("Consolas")
                                            .text_size(px(11.))
                                            .text_color(crate::theme::tokens::fixed_rgba_c6ff3d8c())
                                            .child(format!("{ordinal:02}")),
                                    );
                                }
                            }
                            BarKind::None => {}
                        }
                    }
                    // 当前句：逐词三态（已读 / 当前带底带 / 未读降不透明）；
                    // 实时识别只有整行文本，整行粗体高亮，不做逐词推进。
                    if live_on {
                        block = block.child(
                            div()
                                .w_full()
                                .text_size(px(act_fs))
                                .line_height(px(act_fs * 1.12))
                                .font_weight(FontWeight::BOLD)
                                .text_color(look.fg)
                                .text_align(text_align)
                                .child(txt.to_string()),
                        );
                    } else {
                        let mut wrow = div()
                            .flex()
                            .flex_wrap()
                            .w_full()
                            // 词间距用 margin-right：真壳只有字间空格，没有行间额外 gap，
                            // 否则折行时 flex row-gap 会把 1.12 行高撑成 1.36。
                            .text_size(px(act_fs))
                            .line_height(px(act_fs * 1.12))
                            .font_weight(FontWeight::BOLD)
                            .text_color(look.fg)
                            .text_align(text_align)
                            .when(align == WpAlign::Center, |d| d.justify_center())
                            .when(align == WpAlign::Right, |d| d.justify_end());
                        for (wi, w) in words.iter().enumerate() {
                            let st = word_state(Some(wi), widx);
                            let level = if st == WState::Active {
                                ws.level(wi)
                            } else {
                                1.
                            };
                            wrow = wrow.child(
                                wp_word(w, st, level, act_fs, &look, false).mr(px(act_fs * 0.24)),
                            );
                        }
                        if look.tui {
                            // 真壳 mono-tech 当前句尾部：荧光绿块光标 █。
                            wrow = wrow.child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(act_fs * 0.82))
                                    .text_color(look.accent)
                                    .child("█"),
                            );
                        }
                        block = block.child(wrow);
                    }
                    if let Some(zh) = cue.zh.as_deref().map(str::trim).filter(|z| !z.is_empty()) {
                        block = block.child(
                            div()
                                .mt(px(if look.maxi_wall {
                                    clamp_v(16., 0.024, 30., vh)
                                } else {
                                    clamp_v(8., 0.012, 20., vh)
                                }))
                                .text_size(px(clamp_v(15., 0.0135, 25., vw)))
                                .line_height(px(clamp_v(15., 0.0135, 25., vw) * 1.5))
                                .text_color(look.zh)
                                .text_align(text_align)
                                .when(align == WpAlign::Center, |d| d.text_center())
                                .child(zh.to_string()),
                        );
                    }
                    lines = lines.child(block);
                } else if !look.hide_side {
                    let past = if is_past {
                        look.side_past_op
                    } else {
                        look.side_future_op
                    };
                    let pl = match look.bar {
                        BarKind::Number | BarKind::Prompt => 46.,
                        BarKind::None => 0.,
                        BarKind::Rule => {
                            if align == WpAlign::Left {
                                clamp_v(16., 0.017, 30., vw)
                            } else {
                                0.
                            }
                        }
                    };
                    let mut cue_el = div()
                        .relative()
                        .w_full()
                        .pl(px(pl))
                        .text_size(px(side_fs))
                        .line_height(px(side_fs * 1.36))
                        .text_color(look.side)
                        .text_align(text_align)
                        .opacity(past);
                    if align == WpAlign::Center {
                        cue_el = cue_el.text_center();
                    }
                    if matches!(look.bar, BarKind::Number) && align == WpAlign::Left {
                        cue_el = cue_el.child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .top(px(2.))
                                .font_family("Consolas")
                                .text_size(px(10.5))
                                .text_color(with_a(look.accent, 0.62))
                                .child(format!("{ordinal:02}")),
                        );
                    }
                    if matches!(look.bar, BarKind::Prompt) && align == WpAlign::Left {
                        cue_el = cue_el.child(
                            div()
                                .absolute()
                                .left(px(22.))
                                .top(px(2.))
                                .font_family("Consolas")
                                .text_size(px(11.))
                                .text_color(with_a(look.accent, 0.3))
                                .child(format!("{ordinal:02}")),
                        );
                    }
                    cue_el = cue_el.child(div().w_full().line_clamp(2).child(txt.to_string()));
                    lines = lines.child(cue_el);
                }
            }
            if win_len == 0 || win_cues.iter().all(|c| c.en.trim().is_empty()) {
                lines = lines.child(
                    div()
                        .text_size(px(act_fs))
                        .font_weight(FontWeight::BOLD)
                        .text_color(look.fg)
                        .child(live_empty_text.clone()),
                );
            }

            let pad_t = match look.arr {
                Arr::Prototype => clamp_v(34., 0.07, 80., vh),
                Arr::Plate => clamp_v(34., 0.07, 80., vh),
                Arr::Footer => clamp_v(34., 0.08, 80., vh),
                Arr::RightPane => clamp_v(34., 0.10, 90., vh),
                _ => clamp_v(34., 0.06, 72., vh),
            };
            let pad_b = match look.arr {
                Arr::Spotify => clamp_v(84., 0.13, 150., vh),
                Arr::Plate => clamp_v(84., 0.11, 126., vh),
                _ => clamp_v(84., 0.11, 126., vh),
            };

            let content = match look.arr {
                Arr::Prototype => {
                    // 左栏图签+题名，右栏带发丝竖线的字幕
                    let left = div()
                        .flex()
                        .flex_col()
                        .w(relative(0.36))
                        .flex_none()
                        .pt(px(pad_t))
                        .pl(px(clamp_v(24., 0.046, 88., vw)))
                        .child(kicker_el(kicker_text.clone()))
                        .when(show_title, |d| {
                            d.child(
                                div()
                                    .mt(px(18.))
                                    .max_w(px(vw * 0.24))
                                    .child(title_el(&title)),
                            )
                        });
                    let right = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .items_center()
                        .border_l_1()
                        .border_color(crate::theme::tokens::fixed_rgba_6558ee33())
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .pl(px(vw * 0.04))
                        .pr(px(clamp_v(24., 0.046, 88., vw)))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_h_0()
                                .w_full()
                                .justify_center()
                                .child(lines),
                        );
                    div()
                        .relative()
                        .flex()
                        .flex_row()
                        .size_full()
                        .child(left)
                        .child(right)
                }
                Arr::Plate => {
                    let left = div()
                        .flex()
                        .flex_col()
                        .w(relative(0.40))
                        .flex_none()
                        .h_full()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .pl(px(clamp_v(24., 0.046, 88., vw)))
                        .justify_between()
                        .child(kicker_el(kicker_text.clone()))
                        .when(show_title, |d| d.child(title_el(&title)));
                    let right = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .h_full()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .pr(px(clamp_v(24., 0.046, 88., vw)))
                        .pl(px(vw * 0.03))
                        .justify_end()
                        .child(lines);
                    div()
                        .relative()
                        .flex()
                        .flex_row()
                        .items_end()
                        .size_full()
                        .child(left)
                        .child(right)
                }
                Arr::Footer => {
                    // 极简放大：题签/标题绝对定位，正文从 12vh 起按 78vw（≤1200）宽排，
                    // 不能走通用 Footer 的 48vw 居中，否则 5.4vw 大字会断 7 行、上下裁切。
                    if look.maxi_wall {
                        let pad_t = vh * 0.12;
                        let pad_x = vw * 0.06;
                        div()
                            .relative()
                            .flex()
                            .flex_col()
                            .size_full()
                            // 真壳 `.wallpaper::before`：17vw 的 “№”水印压在右上，5% 墨色。
                            .child(
                                div()
                                    .absolute()
                                    .right(px(vw * 0.04))
                                    .top(px(vh * 0.09))
                                    .font_family("Georgia")
                                    .font_weight(FontWeight::BOLD)
                                    .text_size(px(vw * 0.17))
                                    .line_height(px(vw * 0.17 * 0.82))
                                    .text_color(crate::theme::tokens::fixed_rgba_0b0b0c0d())
                                    .child("№"),
                            )
                            .child(
                                div()
                                    .absolute()
                                    .left(px(pad_x))
                                    .top(px(vh * 0.07))
                                    .child(kicker_el(kicker_text.clone())),
                            )
                            .when(show_title, |d| {
                                d.child(
                                    div()
                                        .absolute()
                                        .left(px(pad_x))
                                        .bottom(px(vh * 0.09))
                                        .max_w(px(vw * 0.52))
                                        .child(title_el(&title)),
                                )
                            })
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .w(px((vw * 0.78).min(1200.)))
                                    .pt(px(pad_t))
                                    .pl(px(pad_x))
                                    .child(lines),
                            )
                            // 真壳 `.wallpaper::after`：26px 内嵌 1px 墨线展框。
                            .child(
                                div()
                                    .absolute()
                                    .top(px(26.))
                                    .left(px(26.))
                                    .right(px(26.))
                                    .bottom(px(26.))
                                    .border_1()
                                    .border_color(crate::theme::tokens::fixed_rgba_0b0b0c1f()),
                            )
                    } else if look.poster_wall {
                        let top = div()
                            .relative()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h_0()
                            .w_full()
                            .pt(px(clamp_v(36., 0.09, 96., vh)))
                            .px(px(clamp_v(24., 0.07, 120., vw)))
                            .child(kicker_el(kicker_text.clone()))
                            .when(show_title, |d| {
                                d.child(
                                    div()
                                        .mt(px(clamp_v(10., 0.015, 20., vh)))
                                        .max_w(px(vw * 0.62))
                                        .child(title_el(&title)),
                                )
                            })
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .w(px(vw * 0.52))
                                    .max_w(px(vw * 0.52 - 56.))
                                    .mt(px(clamp_v(30., 0.15, 150., vh)))
                                    .child(lines),
                            );
                        div().relative().flex().flex_col().size_full().child(top)
                    } else {
                        let mut top = div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h_0()
                            .w_full()
                            .pt(px(pad_t))
                            .px(px(clamp_v(24., 0.06, 88., vw)))
                            .child(kicker_el(kicker_text.clone()))
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_h_0()
                                    .w(px((vw * 0.48).min(820.)))
                                    .justify_center()
                                    .mt(px(clamp_v(10., 0.05, 60., vh)))
                                    .child(lines),
                            )
                            .when(show_title, |d| {
                                d.child(
                                    div()
                                        .pb(px(clamp_v(48., 0.09, 110., vh)))
                                        .max_w(px(vw * 0.68))
                                        .child(title_el(&title)),
                                )
                            });
                        if !show_title {
                            top = top.pb(px(pad_b));
                        }
                        div().relative().flex().flex_col().size_full().child(top)
                    }
                }
                Arr::RightPane => {
                    // 玻璃拟态 2.0：题签/标题在左，字幕推到右侧
                    let left = div()
                        .absolute()
                        .left(px(vw * 0.06))
                        .top(px(clamp_v(34., 0.08, 80., vh)))
                        .flex()
                        .flex_col()
                        .gap(px(16.))
                        .child(kicker_el(kicker_text.clone()))
                        .when(show_title, |d| d.child(title_el(&title)));
                    let right = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .h_full()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .pl(px(vw * 0.38))
                        .pr(px(vw * 0.05))
                        .justify_center()
                        .child(lines);
                    div()
                        .relative()
                        .size_full()
                        .child(left)
                        .child(div().flex().flex_row().size_full().child(right))
                }
                Arr::Spotify => {
                    let top = div()
                        .flex()
                        .flex_col()
                        .flex_none()
                        .child(kicker_el(kicker_text.clone()))
                        .when(show_title, |d| {
                            d.child(div().mt(px(10.)).child(title_el(&title)))
                        });
                    let body_row = div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_h_0()
                        .justify_end()
                        .pb(px(vh * 0.06))
                        .child(lines);
                    div()
                        .relative()
                        .flex()
                        .flex_col()
                        .size_full()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .px(px(vw * 0.07))
                        .child(top)
                        .child(body_row)
                }
                Arr::Center => {
                    let mut content = div()
                        .relative()
                        .flex()
                        .flex_col()
                        .size_full()
                        .items_center()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .px(px(clamp_v(24., 0.046, 88., vw)))
                        .child(kicker_el(kicker_text.clone()));
                    if show_title {
                        content = content.child(
                            div()
                                .mt(px(14.))
                                .max_w(px((vw * 0.72).min(980.)))
                                .child(title_el(&title)),
                        );
                    }
                    let inner_w = match look.lines_plate {
                        true => (vw * 0.84).min(1100.),
                        false => (vw * 0.84).min(1080.),
                    };
                    content = content.child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h_0()
                            .w(px(inner_w))
                            .mt(px(clamp_v(16., 0.026, 38., vh)))
                            .items_center()
                            .justify_center()
                            .child(lines),
                    );
                    content
                }
                _ => {
                    // TopLeft：左上题签+标题，字幕区整体居中
                    let mut content = div()
                        .relative()
                        .flex()
                        .flex_col()
                        .size_full()
                        .pt(px(pad_t))
                        .pb(px(pad_b))
                        .px(px(clamp_v(24., 0.046, 88., vw)))
                        .child(kicker_el(kicker_text.clone()));
                    if show_title {
                        content = content.child(div().mt(px(9.)).child(title_el(&title)));
                    }
                    let body_w = match look.mono || look.log {
                        true => (vw * 0.84).min(crate::layout::REF_W),
                        false => vw,
                    };
                    content = content.child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_h_0()
                            .w(px(body_w))
                            .mt(px(clamp_v(16., 0.026, 38., vh)))
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_h_0()
                                    .w_full()
                                    .justify_center()
                                    .child(lines),
                            ),
                    );
                    content
                }
            };
            layer = layer.child(content);
        }

        // —— 2.5 监控美学 CRT 机壳叠层：扫描线 + 暗角 + 四角取景框 + CAM 01 OSD ——
        if self.prefs.pack() == Pack::Surveillance {
            let mut scan = div()
                .absolute()
                .top_0()
                .left_0()
                .right_0()
                .flex()
                .flex_col();
            let line = crate::theme::tokens::fixed_rgba_00000073();
            for _ in 0..((vh / 3.).ceil() as usize + 2) {
                scan = scan.child(div().h(px(1.)).w_full().flex_none().bg(line));
                scan = scan.child(div().h(px(2.)).w_full().flex_none());
            }
            let bracket = |top: bool, left: bool| {
                let b = div()
                    .absolute()
                    .w(px(44.))
                    .h(px(44.))
                    .border_color(crate::theme::tokens::fixed_rgba_96ffc84d());
                let b = if top {
                    b.top(px(14.)).border_t_2()
                } else {
                    b.bottom(px(14.)).border_b_2()
                };
                if left {
                    b.left(px(14.)).border_l_2()
                } else {
                    b.right(px(14.)).border_r_2()
                }
            };
            let phase = if playing { (t / 9.0) % 1.0 } else { 0.36 };
            let band_h = (vh * 0.2).max(90.);
            let crt =
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .overflow_hidden()
                    .child(scan)
                    // 刷新亮带（crt-roll 9s）：上下两半渐变，中段最亮、边缘无硬线
                    .child(
                        div()
                            .absolute()
                            .left_0()
                            .right_0()
                            .top(px(-band_h + phase * (vh + band_h)))
                            .h(px(band_h))
                            .child(div().h(px(band_h / 2.)).w_full().bg(linear_gradient(
                                180.,
                                linear_color_stop(crate::theme::tokens::fixed_rgba_a0ffcd00(), 0.),
                                linear_color_stop(crate::theme::tokens::fixed_rgba_a0ffcd0e(), 1.),
                            )))
                            .child(div().h(px(band_h / 2.)).w_full().bg(linear_gradient(
                                180.,
                                linear_color_stop(crate::theme::tokens::fixed_rgba_a0ffcd0e(), 0.),
                                linear_color_stop(crate::theme::tokens::fixed_rgba_a0ffcd00(), 1.),
                            ))),
                    )
                    // 四周暗角（近似真壳 .wp-shade 的深绿暗角）
                    .child(div().absolute().top_0().left_0().right_0().h(px(150.)).bg(
                        linear_gradient(
                            180.,
                            linear_color_stop(crate::theme::tokens::black_72(), 0.),
                            linear_color_stop(crate::theme::tokens::clear(), 1.),
                        ),
                    ))
                    .child(
                        div()
                            .absolute()
                            .bottom_0()
                            .left_0()
                            .right_0()
                            .h(px(170.))
                            .bg(linear_gradient(
                                0.,
                                linear_color_stop(crate::theme::tokens::black_72(), 0.),
                                linear_color_stop(crate::theme::tokens::clear(), 1.),
                            )),
                    )
                    .child(div().absolute().top_0().left_0().bottom_0().w(px(150.)).bg(
                        linear_gradient(
                            90.,
                            linear_color_stop(crate::theme::tokens::fixed_rgba_00000080(), 0.),
                            linear_color_stop(crate::theme::tokens::clear(), 1.),
                        ),
                    ))
                    .child(
                        div()
                            .absolute()
                            .top_0()
                            .right_0()
                            .bottom_0()
                            .w(px(150.))
                            .bg(linear_gradient(
                                270.,
                                linear_color_stop(crate::theme::tokens::fixed_rgba_00000080(), 0.),
                                linear_color_stop(crate::theme::tokens::clear(), 1.),
                            )),
                    )
                    .child(bracket(true, true))
                    .child(bracket(true, false))
                    .child(bracket(false, true))
                    .child(bracket(false, false))
                    // 机位 OSD：左下 CAM 01 · 1080i
                    .child(
                        div()
                            .absolute()
                            .left(px(30.))
                            .bottom(px(24.))
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .text_color(crate::theme::tokens::fixed_rgba_a0ffcd6b())
                            .child("CAM 01 · 1080i"),
                    );
            layer = layer.child(crt);
        }

        // —— 3. 右下控件：暂停/播放 · 样式 · 退出 ——
        let (btn_bg, btn_border, btn_text, btn_radius) = btn_colors(&look, style.shade);
        let panel_colors = panel_colors(&look, style.shade);
        let bottom = clamp_v(20., 0.04, 42., vh);
        let right = clamp_v(20., 0.04, 54., vw);

        let play_btn = div()
            .id("wp-play")
            .h(px(42.))
            .px(px(15.))
            .rounded(btn_radius)
            .border_1()
            .border_color(btn_border)
            .bg(btn_bg)
            .flex()
            .items_center()
            .gap(px(8.))
            .cursor_pointer()
            .text_size(px(12.))
            .font_weight(FontWeight::SEMIBOLD)
            .when(look.mono, |d| d.font_family("Consolas"))
            .text_color(btn_text)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                this.toggle_play();
                cx.notify();
            }))
            .child(crate::icons::icon(
                if playing { "pause" } else { "play" },
                14.,
                btn_text,
            ))
            .child(if playing { "暂停" } else { "播放" });
        let style_btn = div()
            .id("wp-style")
            .h(px(42.))
            .px(px(15.))
            .rounded(btn_radius)
            .border_1()
            .border_color(btn_border)
            .bg(btn_bg)
            .flex()
            .items_center()
            .gap(px(8.))
            .cursor_pointer()
            .text_size(px(12.))
            .font_weight(FontWeight::SEMIBOLD)
            .when(look.mono, |d| d.font_family("Consolas"))
            .text_color(btn_text)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                let open = !this.ui.wp_style_open();
                *this.ui.wp_style_open_mut() = open;
                cx.stop_propagation();
                cx.notify();
            }))
            .child(crate::icons::icon("sliders", 14., btn_text))
            .child("样式");
        let exit_btn = div()
            .id("wp-exit")
            .h(px(42.))
            .px(px(15.))
            .rounded(btn_radius)
            .border_1()
            .border_color(btn_border)
            .bg(btn_bg)
            .flex()
            .items_center()
            .gap(px(8.))
            .cursor_pointer()
            .text_size(px(12.))
            .font_weight(FontWeight::SEMIBOLD)
            .when(look.mono, |d| d.font_family("Consolas"))
            .text_color(btn_text)
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, window, cx| this.wallpaper_exit(window, cx)))
            .child(crate::icons::icon("x", 14., btn_text))
            .child("退出");

        let controls = div()
            .id("wp-controls")
            .absolute()
            .right(px(right))
            .bottom(px(bottom))
            .flex()
            .flex_row()
            .items_center()
            .gap(px(10.))
            .opacity(if look.log { 0.42 } else { 0.72 })
            .child(play_btn)
            .child(style_btn)
            .child(exit_btn);
        layer = layer.child(controls);

        // mono-tech 终端窗口框：1px 荧光绿 20% 内框 + 左下会话题签。
        if look.tui {
            layer = layer.child(
                div()
                    .absolute()
                    .top(px(16.))
                    .left(px(16.))
                    .right(px(16.))
                    .bottom(px(16.))
                    .border_1()
                    .border_color(crate::theme::tokens::fixed_rgba_c6ff3d33())
                    .flex()
                    .items_end()
                    .pb(px(10.))
                    .pl(px(12.))
                    .child(
                        div()
                            .font_family("Consolas")
                            .text_size(px(10.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(crate::theme::tokens::fixed_rgba_c6ff3d80())
                            .child(crate::ui::tracked("[ NOW_PLAYING · SESSION 001 ]")),
                    ),
            );
        }

        // —— 4. 样式面板（`#wpStylePanel`） ——
        if self.ui.wp_style_open() {
            let seg = |key: &'static str,
                       cur: &str,
                       opts: &[(&'static str, &'static str)],
                       cx: &mut Context<Self>| {
                let mut g = div()
                    .flex()
                    .flex_row()
                    .gap(px(2.))
                    .p(px(2.))
                    .rounded(panel_colors.seg_radius)
                    .border_1()
                    .border_color(panel_colors.seg_border)
                    .bg(panel_colors.seg_bg);
                let (seg_radius, seg_text, on_bg, on_text) = (
                    panel_colors.seg_radius,
                    panel_colors.seg_text,
                    panel_colors.on_bg,
                    panel_colors.on_text,
                );
                for (val, label) in opts {
                    let on = *val == cur;
                    let val = *val;
                    g = g.child(
                        div()
                            .id(format!("wp-seg-{key}-{val}"))
                            .min_w(px(34.))
                            .h(px(25.))
                            .px(px(8.))
                            .rounded(seg_radius)
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .text_size(px(11.))
                            .when(on, |d| {
                                d.bg(on_bg)
                                    .text_color(on_text)
                                    .font_weight(FontWeight::BOLD)
                            })
                            .when(!on, |d| {
                                d.text_color(seg_text).font_weight(FontWeight::SEMIBOLD)
                            })
                            .on_mouse_down(
                                MouseButton::Left,
                                cx.listener(|_, _, _, cx| cx.stop_propagation()),
                            )
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.wallpaper_set(key, val, cx);
                            }))
                            .child(*label),
                    );
                }
                g
            };
            let row = |label: &'static str, ctrl: Div| {
                div()
                    .flex()
                    .flex_row()
                    .items_center()
                    .justify_between()
                    .gap(px(14.))
                    .py(px(7.))
                    .px(px(2.))
                    .child(
                        div()
                            .text_size(px(11.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(panel_colors.row_label)
                            .child(label),
                    )
                    .child(ctrl)
            };
            let size_cur = match style.size {
                WpSize::S => "s",
                WpSize::M => "m",
                WpSize::L => "l",
            };
            let lines_cur = style.lines.to_string();
            let align_cur = match style.align {
                WpAlign::Left => "left",
                WpAlign::Center => "center",
                WpAlign::Right => "right",
            };
            let shade_cur = match style.shade {
                WpShade::Cover => "cover",
                WpShade::Deep => "deep",
                WpShade::Plain => "plain",
            };
            let title_cur = if style.title { "on" } else { "off" };

            let head = div()
                .flex()
                .flex_row()
                .items_center()
                .justify_between()
                .px(px(2.))
                .pb(px(10.))
                .mb(px(4.))
                .border_b_1()
                .border_color(panel_colors.head_line)
                .child(
                    div()
                        .text_size(px(11.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(panel_colors.head)
                        .child(crate::ui::tracked("歌词样式")),
                )
                .child(
                    div()
                        .id("wp-style-reset")
                        .px(px(2.))
                        .py(px(4.))
                        .cursor_pointer()
                        .text_size(px(11.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(look.accent)
                        .on_mouse_down(
                            MouseButton::Left,
                            cx.listener(|_, _, _, cx| cx.stop_propagation()),
                        )
                        .on_click(cx.listener(|this, _, _, cx| this.wallpaper_reset(cx)))
                        .child("恢复默认"),
                );

            let panel = div()
                .id("wp-style-panel")
                .absolute()
                .right(px(right))
                .bottom(px(bottom + 54.))
                .w(px(286.))
                .p(px(14.))
                .rounded(panel_colors.radius)
                .border_1()
                .border_color(panel_colors.border)
                .bg(panel_colors.bg)
                .text_color(panel_colors.text)
                .shadow(vec![
                    BoxShadow::new(
                        px(0.),
                        px(24.),
                        crate::theme::tokens::fixed_rgba_000000eb().into(),
                    )
                    .blur_radius(px(70.)),
                ])
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|_, _, _, cx| cx.stop_propagation()),
                )
                .child(head)
                .child(row(
                    "字号",
                    seg(
                        "size",
                        size_cur,
                        &[("s", "小"), ("m", "中"), ("l", "大")],
                        cx,
                    ),
                ))
                .child(row(
                    "行数",
                    seg(
                        "lines",
                        &lines_cur,
                        &[("3", "3"), ("5", "5"), ("7", "7")],
                        cx,
                    ),
                ))
                .child(row(
                    "对齐",
                    seg(
                        "align",
                        align_cur,
                        &[("left", "左"), ("center", "居中"), ("right", "右")],
                        cx,
                    ),
                ))
                .child(row(
                    "背景",
                    seg(
                        "shade",
                        shade_cur,
                        &[("cover", "封面"), ("deep", "深色"), ("plain", "纯黑")],
                        cx,
                    ),
                ))
                .child(row(
                    "标题",
                    seg("title", title_cur, &[("on", "显示"), ("off", "隐藏")], cx),
                ));
            layer = layer.child(panel);
        }

        layer.into_any_element()
    }
}

// ---------------------------------------------------------------------------
// 小组件
// ---------------------------------------------------------------------------

#[derive(Clone, Copy, PartialEq, Eq)]
enum WState {
    Past,
    Active,
    Pending,
}

fn word_state(i: Option<usize>, idx: Option<usize>) -> WState {
    match (i, idx) {
        (Some(i), Some(k)) if i == k => WState::Active,
        (Some(i), Some(k)) if i < k => WState::Past,
        _ => WState::Pending,
    }
}

fn wp_word(w: &Word, st: WState, level: f32, fs: f32, look: &Look, log: bool) -> Div {
    let color = match st {
        WState::Past => look.word_past,
        WState::Pending => with_a(look.fg, look.pending),
        WState::Active => mix(look.word_past, look.word_active, level),
    };
    let mut d = div().relative();
    if st == WState::Active {
        if let Some(solid) = look.word_solid {
            d = d.px(px(fs * 0.14)).bg(with_a(solid, level)).text_color(mix(
                look.word_past,
                look.on_accent,
                level,
            ));
            return d.child(w.text.clone());
        }
        if !log {
            // 下划高亮带：真壳 background-image 的色带；原型主题是 14%→92% 的整块高亮
            // （白字必须坐在紫底上），其余主题只压一条下划线色带。
            let (h, bottom) = if look.arr == Arr::Prototype {
                (fs * 0.86, fs * 0.07)
            } else if look.poster_wall {
                (fs * 0.44, fs * 0.0)
            } else {
                (fs * 0.28, fs * 0.08)
            };
            let band = if look.poster_wall {
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom(px(bottom))
                    .h(px(h))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(
                            with_a(crate::theme::tokens::fixed_rgba_e14a348c(), level),
                            0.,
                        ),
                        linear_color_stop(
                            with_a(crate::theme::tokens::fixed_rgba_e14a3442(), level),
                            1.,
                        ),
                    ))
            } else {
                div()
                    .absolute()
                    .left_0()
                    .right_0()
                    .bottom(px(bottom))
                    .h(px(h))
                    .when(look.maxi_wall, |b| {
                        b.rounded(px(0.)).bottom(px(fs * 0.06)).h(px(fs * 0.30))
                    })
                    .when(!look.maxi_wall, |b| b.rounded(px(2.)))
                    .bg(with_a(look.band, level))
            };
            d = d.child(band);
        }
        return d.child(div().relative().text_color(color).child(w.text.clone()));
    }
    d.text_color(color).child(w.text.clone())
}

fn synth_words(cue: &Cue) -> Vec<Word> {
    if cue.words.is_empty() {
        cue.en
            .split_whitespace()
            .map(|t| Word {
                text: t.to_string(),
                s: 0.,
                e: 0.,
            })
            .collect()
    } else {
        cue.words.clone()
    }
}

fn frac_of(t: f32, cue: &Cue, duration: f32) -> f32 {
    // 句内进度只用于无词级时间稿的兜底：句首到下一句（或整集末）的线性占比
    let start = cue.t as f32;
    let _ = duration;
    let next = (start + 8.).max(start + 1.);
    ((t - start) / (next - start).max(1.)).clamp(0., 1.)
}

fn stamp(sec: f64) -> String {
    let s = sec.max(0.) as u32;
    format!("{:02}:{:02}", s / 60, s % 60)
}

fn code_of(title: &str) -> Option<String> {
    // 真壳 `title.match(/\bS\d+\s*E\d+\b/i)`。直接在原文上做 ASCII 大小写不敏感匹配，
    // 不用 to_uppercase() 的字节下标去切原串（某些 Unicode 字符大写后会变长）。
    let bytes = title.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i].eq_ignore_ascii_case(&b'S') && (i == 0 || !bytes[i - 1].is_ascii_alphanumeric())
        {
            let mut j = i + 1;
            while j < bytes.len() && bytes[j].is_ascii_digit() {
                j += 1;
            }
            if j > i + 1 {
                let mut k = j;
                while k < bytes.len() && bytes[k] == b' ' {
                    k += 1;
                }
                if k < bytes.len() && bytes[k].eq_ignore_ascii_case(&b'E') {
                    let mut m = k + 1;
                    while m < bytes.len() && bytes[m].is_ascii_digit() {
                        m += 1;
                    }
                    if m > k + 1 {
                        let end_ok = m == bytes.len() || !bytes[m].is_ascii_alphanumeric();
                        if end_ok {
                            return Some(title[i..m].to_uppercase());
                        }
                    }
                }
            }
        }
        i += 1;
    }
    None
}

fn btn_colors(look: &Look, shade: WpShade) -> (Rgba, Rgba, Rgba, gpui::Pixels) {
    let mut bg = crate::theme::tokens::fixed_rgba_140c0785();
    let mut border = crate::theme::tokens::white_18();
    let mut text = crate::theme::tokens::fixed_rgba_f4eadcff();
    let mut radius = px(999.);
    match look.arr {
        Arr::Prototype => {
            if !look.panel_light {
                bg = crate::theme::tokens::fixed_rgba_ffffffc7();
                border = crate::theme::tokens::fixed_rgba_6558ee3d();
                text = crate::theme::tokens::fixed_rgba_2a2940ff();
                radius = px(2.);
            }
        }
        Arr::Plate => {
            bg = crate::theme::tokens::fixed_rgba_0000008a();
            border = crate::theme::tokens::fixed_rgba_ffffff3d();
            text = crate::theme::tokens::white_solid();
            radius = px(2.);
        }
        _ => {}
    }
    if look.tui {
        // 真壳 mono-tech `.wpbtn`：方角暗底 + 荧光绿 hover。
        bg = crate::theme::tokens::fixed_rgba_0e1012ff();
        border = crate::theme::tokens::fixed_rgba_2a2c2eff();
        text = crate::theme::tokens::fixed_rgba_e8e8e8ff();
        radius = px(0.);
    }
    if look.panel_light {
        // 玻璃拟态 / 极简放大 / 海报墙（浅底包）
        match look.arr {
            Arr::RightPane => {
                bg = crate::theme::tokens::fixed_rgba_ffffffd6();
                border = crate::theme::tokens::fixed_rgba_16223a1f();
                text = crate::theme::tokens::fixed_rgba_16223aff();
                radius = px(999.);
            }
            Arr::Footer if look.bg.r > 0.5 => {
                bg = crate::theme::tokens::fixed_rgba_ffffffc7();
                border = crate::theme::tokens::fixed_rgba_17151c4d();
                text = crate::theme::tokens::fixed_rgba_17151cff();
                radius = if look.band.r > 0.9 && look.band.g < 0.4 {
                    px(3.)
                } else {
                    px(0.)
                };
            }
            Arr::Footer => {}
            _ => {}
        }
    }
    if look.serif && look.arr == Arr::Center {
        // 报纸：浅纸底 + 深字
        bg = crate::theme::tokens::fixed_rgba_fffaf0d1();
        border = crate::theme::tokens::fixed_rgba_211d1638();
        text = crate::theme::tokens::fixed_rgba_382f24ff();
        radius = px(2.);
    }
    if matches!(look.arr, Arr::Center) && look.mono {
        // 播控台
        bg = crate::theme::tokens::fixed_rgba_050e0ab8();
        border = crate::theme::tokens::fixed_rgba_8cffbe4d();
        text = crate::theme::tokens::fixed_rgba_d6ffe6ff();
        radius = px(0.);
    }
    if matches!(look.arr, Arr::Center) && !look.mono && !look.serif && look.kicker.r < 0.7 {
        // 苹果：白色圆角胶囊
        bg = crate::theme::tokens::fixed_rgba_ffffffb8();
        border = crate::theme::tokens::fixed_rgba_00000017();
        text = crate::theme::tokens::fixed_rgba_1d1d1fff();
        radius = px(999.);
    }
    if look.kicker.r < 0.2 && look.kicker.g > 0.7 {
        // Spotify
        bg = crate::theme::tokens::white_08();
        border = crate::theme::tokens::white_18();
        text = crate::theme::tokens::white_solid();
        radius = px(999.);
    }
    if look.log {
        bg = crate::theme::tokens::fixed_rgba_050c09b8();
        border = crate::theme::tokens::fixed_rgba_8cffbe42();
        text = crate::theme::tokens::fixed_rgba_d6ffe6ff();
        radius = px(0.);
    }
    if shade == WpShade::Plain && look.panel_light && look.arr == Arr::Footer {
        bg = crate::theme::tokens::fixed_rgba_141416b8();
        border = crate::theme::tokens::fixed_rgba_fafaf747();
        text = crate::theme::tokens::fixed_rgba_fafaf7ff();
    }
    (bg, border, text, radius)
}

struct PanelColors {
    bg: Rgba,
    border: Rgba,
    text: Rgba,
    head: Rgba,
    head_line: Rgba,
    row_label: Rgba,
    seg_bg: Rgba,
    seg_border: Rgba,
    seg_text: Rgba,
    on_bg: Rgba,
    on_text: Rgba,
    radius: gpui::Pixels,
    seg_radius: gpui::Pixels,
}

fn panel_colors(look: &Look, shade: WpShade) -> PanelColors {
    let mut pc = PanelColors {
        bg: crate::theme::tokens::fixed_rgba_0c0c0feb(),
        border: crate::theme::tokens::fixed_rgba_ffffff1f(),
        text: crate::theme::tokens::fixed_rgba_f7f4eeff(),
        head: crate::theme::tokens::fixed_rgba_f7f4ee8a(),
        head_line: crate::theme::tokens::fixed_rgba_ffffff12(),
        row_label: crate::theme::tokens::fixed_rgba_f7f4eea8(),
        seg_bg: crate::theme::tokens::fixed_rgba_ffffff0b(),
        seg_border: crate::theme::tokens::fixed_rgba_ffffff0e(),
        seg_text: crate::theme::tokens::fixed_rgba_f7f4ee85(),
        on_bg: look.accent,
        on_text: crate::theme::tokens::fixed_rgba_0a0a0aff(),
        radius: px(16.),
        seg_radius: px(999.),
    };
    if look.tui {
        // 真壳 mono-tech `.wp-style`：方角终端面板 + 荧光绿选中段。
        pc.bg = crate::theme::tokens::fixed_rgba_0b0c0dff();
        pc.border = crate::theme::tokens::fixed_rgba_2a2c2eff();
        pc.text = crate::theme::tokens::fixed_rgba_e8e8e8ff();
        pc.head = crate::theme::tokens::fixed_rgba_9a9a9aff();
        pc.head_line = crate::theme::tokens::fixed_rgba_232628ff();
        pc.row_label = crate::theme::tokens::fixed_rgba_b8b8b8ff();
        pc.seg_bg = crate::theme::tokens::fixed_rgba_0e1012ff();
        pc.seg_border = crate::theme::tokens::fixed_rgba_232628ff();
        pc.seg_text = crate::theme::tokens::fixed_rgba_9a9a9aff();
        pc.on_bg = crate::theme::tokens::fixed_rgba_c6ff3dff();
        pc.on_text = crate::theme::tokens::fixed_rgba_0a0b0cff();
        pc.radius = px(0.);
        pc.seg_radius = px(0.);
    }
    if look.panel_light {
        if look.arr == Arr::Footer {
            pc.bg = crate::theme::tokens::fixed_rgba_faf4e6ff();
            pc.border = crate::theme::tokens::fixed_rgba_17151c4d();
            pc.text = crate::theme::tokens::fixed_rgba_17151cff();
            pc.head = crate::theme::tokens::fixed_rgba_17151c8c();
            pc.head_line = crate::theme::tokens::fixed_rgba_17151c29();
            pc.row_label = crate::theme::tokens::fixed_rgba_17151cb3();
            pc.seg_bg = crate::theme::tokens::fixed_rgba_17151c0d();
            pc.seg_border = crate::theme::tokens::fixed_rgba_17151c2e();
            pc.seg_text = crate::theme::tokens::fixed_rgba_17151c94();
            pc.on_bg = look.accent;
            pc.on_text = crate::theme::tokens::fixed_rgba_fff8ecff();
            pc.radius = px(6.);
            pc.seg_radius = px(4.);
        } else {
            pc.bg = crate::theme::tokens::fixed_rgba_ffffffd9();
            pc.border = crate::theme::tokens::fixed_rgba_ffffffe6();
            pc.text = crate::theme::tokens::fixed_rgba_16223aff();
            pc.head = crate::theme::tokens::fixed_rgba_16223a8c();
            pc.head_line = crate::theme::tokens::fixed_rgba_16223a1f();
            pc.row_label = crate::theme::tokens::fixed_rgba_16223ab3();
            pc.seg_bg = crate::theme::tokens::fixed_rgba_16223a0d();
            pc.seg_border = crate::theme::tokens::fixed_rgba_16223a1f();
            pc.seg_text = crate::theme::tokens::fixed_rgba_16223a8c();
            pc.on_bg = crate::theme::tokens::fixed_rgba_3356ffff();
            pc.on_text = crate::theme::tokens::white_solid();
            pc.radius = px(20.);
            pc.seg_radius = px(999.);
        }
    } else if look.log || look.mono || look.arr == Arr::Center && look.mono {
        pc.radius = px(0.);
        pc.seg_radius = px(0.);
        pc.bg = crate::theme::tokens::fixed_rgba_040c08f0();
        pc.border = crate::theme::tokens::fixed_rgba_8cffbe42();
        pc.text = crate::theme::tokens::fixed_rgba_d6ffe6ff();
        pc.head = crate::theme::tokens::fixed_rgba_c6f0d899();
        pc.head_line = crate::theme::tokens::fixed_rgba_8cffbe29();
        pc.row_label = crate::theme::tokens::fixed_rgba_c6f0d8b8();
        pc.seg_bg = crate::theme::tokens::fixed_rgba_8cffbe0f();
        pc.seg_border = crate::theme::tokens::fixed_rgba_8cffbe33();
        pc.seg_text = crate::theme::tokens::fixed_rgba_c6f0d899();
        pc.on_bg = crate::theme::tokens::fixed_rgba_8dffb9ff();
        pc.on_text = crate::theme::tokens::fixed_rgba_04120aff();
    }
    if shade == WpShade::Plain && look.panel_light && look.arr == Arr::Footer {
        pc.bg = crate::theme::tokens::fixed_rgba_121214eb();
        pc.border = crate::theme::tokens::fixed_rgba_fafaf733();
        pc.text = crate::theme::tokens::fixed_rgba_fafaf7ff();
        pc.head = crate::theme::tokens::fixed_rgba_fafaf78c();
        pc.head_line = crate::theme::tokens::fixed_rgba_fafaf724();
        pc.row_label = crate::theme::tokens::fixed_rgba_fafaf7b3();
        pc.seg_bg = crate::theme::tokens::fixed_rgba_fafaf70a();
        pc.seg_border = crate::theme::tokens::fixed_rgba_fafaf724();
        pc.seg_text = crate::theme::tokens::fixed_rgba_fafaf799();
        pc.on_bg = look.accent;
        pc.on_text = crate::theme::tokens::fixed_rgba_0b0b0cff();
    }
    pc
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn style_round_trips_allowed_values() {
        let mut s = WpStyle::default();
        assert!(s.set("size", "l"));
        assert_eq!(s.size, WpSize::L);
        assert!(s.set("lines", "5"));
        assert_eq!(s.lines, 5);
        assert!(s.set("align", "center"));
        assert_eq!(s.align, WpAlign::Center);
        assert!(s.set("shade", "deep"));
        assert_eq!(s.shade, WpShade::Deep);
        assert!(s.set("title", "off"));
        assert!(!s.title);
        assert!(!s.set("lines", "9"));
        assert!(!s.set("bogus", "x"));
        assert!(!s.set("size", "xl"));
    }

    #[test]
    fn episode_code_and_stamp_match_shell() {
        assert_eq!(
            code_of("How We Made S02E14 Part 2").as_deref(),
            Some("S02E14")
        );
        assert_eq!(code_of("S2 E3: Pilot").as_deref(), Some("S2 E3"));
        assert_eq!(code_of("Episode 12").as_deref(), None);
        assert_eq!(code_of("İstanbul s2e3 特辑").as_deref(), Some("S2E3"));
        assert_eq!(code_of("中文标题 s2 e3").as_deref(), Some("S2 E3"));
        assert_eq!(stamp(0.), "00:00");
        assert_eq!(stamp(61.9), "01:01");
    }
}
