//! 设计令牌：逐个对应 `site/player.css` 里的 6 个官方主题。
//!
//! 主题不只是配色：报纸（news）/影集（plate）/播控台（console）把圆角压到 0、
//! 标题换成衬线（news、plate），播控台还把侧栏搬成 62px 的横向顶栏。
//! 页面只认语义键，换主题时渲染树不变。

use gpui::{Pixels, Rgba, px, rgb, rgba};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Kind {
    Prototype,
    Apple,
    Spotify,
    News,
    Plate,
    Console,
}

/// 外壳形态：左侧栏，或播控台的顶部横栏。
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Shell {
    Side,
    Top,
}

impl Kind {
    pub const ALL: [Kind; 6] = [
        Kind::Prototype,
        Kind::Apple,
        Kind::Spotify,
        Kind::News,
        Kind::Plate,
        Kind::Console,
    ];

    pub fn id(self) -> &'static str {
        match self {
            Kind::Prototype => "prototype",
            Kind::Apple => "apple",
            Kind::Spotify => "spotify",
            Kind::News => "news",
            Kind::Plate => "plate",
            Kind::Console => "console",
        }
    }

    pub fn from_id(s: &str) -> Kind {
        match s {
            "apple" => Kind::Apple,
            "spotify" => Kind::Spotify,
            "news" => Kind::News,
            "plate" => Kind::Plate,
            "console" => Kind::Console,
            _ => Kind::Prototype,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Kind::Prototype => "原型",
            Kind::Apple => "苹果播客",
            Kind::Spotify => "Spotify",
            Kind::News => "报纸",
            Kind::Plate => "影集",
            Kind::Console => "播控台",
        }
    }

    pub fn toggle(self) -> Kind {
        let i = Kind::ALL.iter().position(|k| *k == self).unwrap_or(0);
        Kind::ALL[(i + 1) % Kind::ALL.len()]
    }

    pub fn palette(self) -> Palette {
        match self {
            // --bg:#f5f6fb  --accent:#6558ee
            Kind::Prototype => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0xf5f6fb),
                panel: rgb(0xffffff),
                panel2: rgb(0xf8f9fd),
                ink: rgb(0x17213b),
                soft: rgb(0x4b5770),
                muted: rgb(0x55617a),
                dim: rgb(0x636f89),
                bright: rgb(0x0d1730),
                line: rgb(0xdfe4ef),
                line2: rgb(0xe9edf5),
                accent: rgb(0x6558ee),
                accent2: rgb(0x887bff),
                accent_ink: rgb(0x6558ee),
                on_accent: rgb(0xffffff),
                track: rgb(0xdce1ec),
                coverbg: rgb(0xe8ecf5),
                nav: rgb(0x11172b),
                nav2: rgb(0x1b2440),
                nav_in: rgb(0xffffff),
                nav_muted: rgb(0xaab4d0),
                nav_line: rgba(0xffffff1f),
                dark: false,
                serif: true,
                sharp: false,
                shell: Shell::Side,
            },
            // --bg:#f5f5f7  --accent:#7d2bbd
            Kind::Apple => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0xf5f5f7),
                panel: rgb(0xffffff),
                panel2: rgb(0xfbfbfd),
                ink: rgb(0x1d1d1f),
                soft: rgb(0x3a3a3c),
                muted: rgb(0x5f5f64),
                dim: rgb(0x6e6e73),
                bright: rgb(0x000000),
                line: rgb(0xd2d2d7),
                line2: rgb(0xe8e8ed),
                accent: rgb(0x7d2bbd),
                accent2: rgb(0x9b4bd6),
                accent_ink: rgb(0x7d2bbd),
                on_accent: rgb(0xffffff),
                track: rgb(0xe5e5ea),
                coverbg: rgb(0xececf0),
                nav: rgb(0xffffff),
                nav2: rgb(0xf5f5f7),
                nav_in: rgb(0x1d1d1f),
                nav_muted: rgb(0x6e6e73),
                nav_line: rgba(0x0000001a),
                dark: false,
                serif: false,
                sharp: false,
                shell: Shell::Side,
            },
            // --bg:#121212  --accent:#1db954
            Kind::Spotify => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0x121212),
                panel: rgb(0x181818),
                panel2: rgb(0x1f1f1f),
                ink: rgb(0xffffff),
                soft: rgb(0xe8e8e8),
                muted: rgb(0xb3b3b3),
                dim: rgb(0xa7a7a7),
                bright: rgb(0xffffff),
                line: rgb(0x2a2a2a),
                line2: rgb(0x1f1f1f),
                accent: rgb(0x1db954),
                accent2: rgb(0x1ed760),
                accent_ink: rgb(0x1db954),
                on_accent: rgb(0x000000),
                track: rgb(0x2a2a2a),
                coverbg: rgb(0x282828),
                nav: rgb(0x000000),
                nav2: rgb(0x0a0a0a),
                nav_in: rgb(0xffffff),
                nav_muted: rgb(0xb3b3b3),
                nav_line: rgba(0xffffff14),
                dark: true,
                serif: false,
                sharp: false,
                shell: Shell::Side,
            },
            // --bg:#faf8f3  --accent:#8a5a15  圆角 0 + 衬线
            Kind::News => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0xfaf8f3),
                panel: rgb(0xfffdf8),
                panel2: rgb(0xf6f2e9),
                ink: rgb(0x14130f),
                soft: rgb(0x4a473d),
                muted: rgb(0x6f6a5e),
                dim: rgb(0x746f65),
                bright: rgb(0x000000),
                line: rgb(0xd9d3c6),
                line2: rgb(0xe8e2d5),
                accent: rgb(0x8a5a15),
                accent2: rgb(0xa8402a),
                accent_ink: rgb(0x8a5a15),
                on_accent: rgb(0xfffdf8),
                track: rgb(0xe2dcd0),
                coverbg: rgb(0xece7da),
                nav: rgb(0xfffdf8),
                nav2: rgb(0xf6f2e9),
                nav_in: rgb(0x14130f),
                nav_muted: rgb(0x6f6a5e),
                nav_line: rgba(0x14130f1f),
                dark: false,
                serif: true,
                sharp: true,
                shell: Shell::Side,
            },
            // --bg:#15140f  --accent:#c8b98f  圆角 0 + 衬线
            Kind::Plate => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0x15140f),
                panel: rgb(0x1b1a14),
                panel2: rgb(0x201e17),
                ink: rgb(0xece7da),
                soft: rgb(0xd8d1bd),
                muted: rgb(0xa89f8b),
                dim: rgb(0x8d866f),
                bright: rgb(0xfbf6e6),
                line: rgb(0x3a3728),
                line2: rgb(0x26241b),
                accent: rgb(0xc8b98f),
                accent2: rgb(0xe8d6a8),
                accent_ink: rgb(0xc8b98f),
                on_accent: rgb(0x15140f),
                track: rgb(0x322f25),
                coverbg: rgb(0x1f1e16),
                nav: rgb(0x12110d),
                nav2: rgb(0x171610),
                nav_in: rgb(0xece7da),
                nav_muted: rgb(0xa89f8b),
                nav_line: rgba(0xc8b98f24),
                dark: true,
                serif: true,
                sharp: true,
                shell: Shell::Side,
            },
            // --bg:#0f1112  --accent:#d8a33c  侧栏搬成 62px 顶栏
            Kind::Console => Palette {
                kind: self,
                pack: Pack::None,
                bg: rgb(0x0f1112),
                panel: rgb(0x161a1b),
                panel2: rgb(0x1b2122),
                ink: rgb(0xe9e7df),
                soft: rgb(0xcfccc2),
                muted: rgb(0x9aa2a1),
                dim: rgb(0x7c8584),
                bright: rgb(0xfbf9f2),
                line: rgb(0x2b3132),
                line2: rgb(0x212728),
                accent: rgb(0xd8a33c),
                accent2: rgb(0xc4503c),
                accent_ink: rgb(0xd8a33c),
                on_accent: rgb(0x0f1112),
                track: rgb(0x2b3132),
                coverbg: rgb(0x101415),
                nav: rgb(0x121617),
                nav2: rgb(0x121617),
                nav_in: rgb(0xe9e7df),
                nav_muted: rgb(0x9aa2a1),
                nav_line: rgb(0x2b3132),
                dark: true,
                serif: true,
                sharp: true,
                shell: Shell::Top,
            },
        }
    }
}

/// 随包主题包（`ct-pack-*`）。和 6 套基础主题不是一回事：包里带整段 CSS，
/// 动的是外壳形状、纹理和字体，配色只是其中一部分。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Pack {
    None,
    LiquidGlass,
    Glass2,
    MinimalMaxi,
    MonoTech,
    Surveillance,
    FoliaPoster,
}

impl Pack {
    /// 桌面端可用的六个包（青瓷 / 玻璃唱片 / 封面染色是 `mobileOnly`，这里不收）。
    pub const ALL: [Pack; 7] = [
        Pack::None,
        Pack::LiquidGlass,
        Pack::Glass2,
        Pack::MinimalMaxi,
        Pack::MonoTech,
        Pack::Surveillance,
        Pack::FoliaPoster,
    ];
    pub const PACKS: [Pack; 6] = [
        Pack::LiquidGlass,
        Pack::Glass2,
        Pack::MinimalMaxi,
        Pack::MonoTech,
        Pack::Surveillance,
        Pack::FoliaPoster,
    ];

    pub fn id(self) -> &'static str {
        match self {
            Pack::None => "",
            Pack::LiquidGlass => "liquid-glass",
            Pack::Glass2 => "glass2",
            Pack::MinimalMaxi => "minimal-maxi",
            Pack::MonoTech => "mono-tech",
            Pack::Surveillance => "surveillance",
            Pack::FoliaPoster => "folia-poster",
        }
    }

    pub fn from_id(s: &str) -> Pack {
        match s.trim_start_matches("ct-pack-") {
            "liquid-glass" => Pack::LiquidGlass,
            "glass2" => Pack::Glass2,
            "minimal-maxi" => Pack::MinimalMaxi,
            "mono-tech" => Pack::MonoTech,
            "surveillance" => Pack::Surveillance,
            "folia-poster" => Pack::FoliaPoster,
            _ => Pack::None,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Pack::None => "基础",
            Pack::LiquidGlass => "液态玻璃",
            Pack::Glass2 => "玻璃拟态 2.0",
            Pack::MinimalMaxi => "极简放大",
            Pack::MonoTech => "技术单色",
            Pack::Surveillance => "监控美学",
            Pack::FoliaPoster => "海报墙",
        }
    }

    /// 侧栏是否浮成小岛（液态玻璃 / 玻璃拟态 2.0 的浮岛侧栏）。
    pub fn island(self) -> bool {
        matches!(self, Pack::LiquidGlass | Pack::Glass2)
    }

    /// CRT 纹理（扫描线 / 荫罩格栅 / 刷新带 / 四角机位框）。
    pub fn crt(self) -> bool {
        matches!(self, Pack::Surveillance)
    }

    pub fn poster(self) -> bool {
        matches!(self, Pack::FoliaPoster)
    }

    /// 全站等宽（技术单色 / 监控美学）。
    pub fn mono(self) -> bool {
        matches!(self, Pack::MonoTech | Pack::Surveillance)
    }
}

#[derive(Clone, Copy)]
pub struct Palette {
    pub kind: Kind,
    pub pack: Pack,
    pub bg: Rgba,
    pub panel: Rgba,
    pub panel2: Rgba,
    pub ink: Rgba,
    pub soft: Rgba,
    pub muted: Rgba,
    pub dim: Rgba,
    pub bright: Rgba,
    pub line: Rgba,
    pub line2: Rgba,
    pub accent: Rgba,
    pub accent2: Rgba,
    /// 强调色当文字用（浅色主题里 accent 本身可读）
    pub accent_ink: Rgba,
    pub on_accent: Rgba,
    pub track: Rgba,
    pub coverbg: Rgba,
    pub nav: Rgba,
    pub nav2: Rgba,
    pub nav_in: Rgba,
    pub nav_muted: Rgba,
    pub nav_line: Rgba,
    pub dark: bool,
    pub serif: bool,
    pub sharp: bool,
    pub shell: Shell,
}

/// 只认 CSS 变量式的换肤：`--accent: #7c5cff;`
fn css_color(v: &str) -> Option<gpui::Rgba> {
    let v = v.trim().trim_end_matches(';').trim();
    let hex = v.strip_prefix('#')?;
    let h = |s: &str| u8::from_str_radix(s, 16).ok();
    match hex.len() {
        3 => {
            let r = h(&hex[0..1].repeat(2))?;
            let g = h(&hex[1..2].repeat(2))?;
            let b = h(&hex[2..3].repeat(2))?;
            Some(rgba(u32::from_be_bytes([r, g, b, 0xff])))
        }
        6 => {
            let r = h(&hex[0..2])?;
            let g = h(&hex[2..4])?;
            let b = h(&hex[4..6])?;
            Some(rgba(u32::from_be_bytes([r, g, b, 0xff])))
        }
        8 => {
            let r = h(&hex[0..2])?;
            let g = h(&hex[2..4])?;
            let b = h(&hex[4..6])?;
            let a = h(&hex[6..8])?;
            Some(rgba(u32::from_be_bytes([r, g, b, a])))
        }
        _ => None,
    }
}

impl Palette {
    /// 自定义主题 CSS：把 `--变量: #hex` 覆盖到色板上，返回命中的变量数。
    /// 支持 bg/panel/panel2/ink/soft/muted/dim/line/line2/accent/accent2/track/nav。
    pub fn apply_css(&mut self, css: &str) -> usize {
        let mut n = 0;
        for line in css.lines() {
            let line = line.trim();
            let Some(rest) = line.strip_prefix("--") else {
                continue;
            };
            let Some((name, value)) = rest.split_once(':') else {
                continue;
            };
            let Some(c) = css_color(value) else { continue };
            match name.trim() {
                "bg" => self.bg = c,
                "panel" => self.panel = c,
                "panel2" => self.panel2 = c,
                "ink" => self.ink = c,
                "soft" => self.soft = c,
                "muted" => self.muted = c,
                "dim" => self.dim = c,
                "line" => self.line = c,
                "line2" => self.line2 = c,
                "accent" => {
                    self.accent = c;
                    self.accent_ink = c;
                }
                "accent2" => self.accent2 = c,
                "track" => self.track = c,
                "nav" => self.nav = c,
                _ => continue,
            }
            n += 1;
        }
        n
    }

    /// 在基础主题之上叠一个主题包。包只覆盖它自己声明的键，其余沿用底座。
    pub fn with_pack(self, pack: Pack) -> Palette {
        let mut p = self;
        p.pack = pack;
        if pack == Pack::None {
            return p;
        }
        // 包一律是侧栏外壳，且不再沿用底座的布局/直角/衬线标记：
        // 底座的 Console 版式会把首页换成三栏播控台，包不该继承这个。
        p.shell = Shell::Side;
        p.kind = Kind::Prototype;
        p.sharp = false;
        p.serif = false;
        match pack {
            Pack::None => {}
            // --bg:#060a13 --accent:#8fe3ff，面板是 5.5% 白
            Pack::LiquidGlass => {
                p.bg = rgb(0x060a13);
                p.panel = rgba(0xffffff0e);
                p.panel2 = rgba(0xffffff16);
                p.ink = rgb(0xeef4ff);
                p.soft = rgb(0xc9d8ef);
                p.muted = rgb(0xa7b7d4);
                p.dim = rgb(0x7788a8);
                p.bright = rgb(0xffffff);
                p.line = rgba(0xffffff21);
                p.line2 = rgba(0xffffff12);
                p.accent = rgb(0x8fe3ff);
                p.accent2 = rgb(0xc9b4ff);
                p.accent_ink = rgb(0x8fe3ff);
                p.on_accent = rgb(0x04121a);
                p.track = rgba(0xffffff1f);
                p.coverbg = rgb(0x0d1424);
                p.nav = rgba(0xffffff0a);
                p.nav2 = rgba(0xffffff12);
                p.nav_in = rgb(0xeaf4ff);
                p.nav_muted = rgb(0xa9bdd9);
                p.nav_line = rgba(0xffffff1f);
                p.dark = true;
            }
            // --bg:#e9eef7 --accent:#3356ff，面板是 45% 白
            Pack::Glass2 => {
                p.bg = rgb(0xe9eef7);
                p.panel = rgba(0xffffff73);
                p.panel2 = rgba(0xffffff9e);
                p.ink = rgb(0x16223a);
                p.soft = rgb(0x37475f);
                p.muted = rgb(0x5b6a85);
                p.dim = rgb(0x5c6b87);
                p.bright = rgb(0x0b1220);
                p.line = rgba(0xffffffb8);
                p.line2 = rgba(0x16223a14);
                p.accent = rgb(0x3356ff);
                p.accent2 = rgb(0xff9ec7);
                p.accent_ink = rgb(0x3356ff);
                p.on_accent = rgb(0xffffff);
                p.track = rgba(0x16223a1a);
                p.coverbg = rgba(0xffffff99);
                p.nav = rgba(0xffffff8c);
                p.nav2 = rgba(0xffffffb8);
                p.nav_in = rgb(0x16223a);
                p.nav_muted = rgb(0x5b6a85);
                p.nav_line = rgba(0xffffffbf);
                p.dark = false;
            }
            // --bg:#fafaf7 --accent:#e10d00，黑字红点
            Pack::MinimalMaxi => {
                p.bg = rgb(0xfafaf7);
                p.panel = rgb(0xffffff);
                p.panel2 = rgb(0xfafaf7);
                p.ink = rgb(0x0b0b0c);
                p.soft = rgb(0x26262b);
                p.muted = rgb(0x5f5f66);
                p.dim = rgb(0x717179);
                p.bright = rgb(0x000000);
                p.line = rgb(0xdeddd6);
                p.line2 = rgb(0xeceae2);
                p.accent = rgb(0xe10d00);
                p.accent2 = rgb(0x0b0b0c);
                p.accent_ink = rgb(0xe10d00);
                p.on_accent = rgb(0xffffff);
                p.track = rgb(0xeceae2);
                p.coverbg = rgb(0xefeee9);
                p.nav = rgb(0xfafaf7);
                p.nav2 = rgb(0xf1f0ea);
                p.nav_in = rgb(0x0b0b0c);
                p.nav_muted = rgb(0x5f5f66);
                p.nav_line = rgb(0xdeddd6);
                p.dark = false;
            }
            // --bg:#08090a --accent:#c6ff3d，等宽 + 荧光绿
            Pack::MonoTech => {
                p.bg = rgb(0x08090a);
                p.panel = rgb(0x0e1012);
                p.panel2 = rgb(0x121416);
                p.ink = rgb(0xe8e8e8);
                p.soft = rgb(0xc8c8c8);
                p.muted = rgb(0x9a9a9a);
                p.dim = rgb(0x7e7e7e);
                p.bright = rgb(0xffffff);
                p.line = rgb(0x2a2c2e);
                p.line2 = rgb(0x1c1e20);
                p.accent = rgb(0xc6ff3d);
                p.accent2 = rgb(0x8fa8c8);
                p.accent_ink = rgb(0xc6ff3d);
                p.on_accent = rgb(0x0a0b0c);
                p.track = rgb(0x1d2023);
                p.coverbg = rgb(0x15181b);
                p.nav = rgb(0x0b0d0e);
                p.nav2 = rgb(0x121416);
                p.nav_in = rgb(0xe8e8e8);
                p.nav_muted = rgb(0x9a9a9a);
                p.nav_line = rgb(0x2a2c2e);
                p.dark = true;
            }
            // --bg:#0a0d0c --accent:#ff3b30，机房绿灰 + REC 红
            Pack::Surveillance => {
                p.bg = rgb(0x0a0d0c);
                p.panel = rgb(0x101513);
                p.panel2 = rgb(0x131a16);
                p.ink = rgb(0xd5ddd8);
                p.soft = rgb(0xb6c1bb);
                p.muted = rgb(0x8d9a93);
                p.dim = rgb(0x73837c);
                p.bright = rgb(0xf2f6f3);
                p.line = rgb(0x29332e);
                p.line2 = rgb(0x1b2420);
                p.accent = rgb(0xff3b30);
                p.accent2 = rgb(0x9fb3a8);
                p.accent_ink = rgb(0xff3b30);
                p.on_accent = rgb(0x0b0b0c);
                p.track = rgb(0x1f2723);
                p.coverbg = rgb(0x141a17);
                p.nav = rgb(0x0b100e);
                p.nav2 = rgb(0x111815);
                p.nav_in = rgb(0xd5ddd8);
                p.nav_muted = rgb(0x8d9a93);
                p.nav_line = rgb(0x29332e);
                p.dark = true;
            }
            // --bg:#070708 --accent:#fd5c47 纸白 + 丝印红
            Pack::FoliaPoster => {
                p.bg = rgb(0x070708);
                p.panel = rgba(0xffffff0b);
                p.panel2 = rgba(0xffffff12);
                p.ink = rgb(0xf7f4ee);
                p.soft = rgb(0xe6e0d6);
                p.muted = rgba(0xf7f4ee9e);
                p.dim = rgba(0xf7f4ee61);
                p.bright = rgb(0xffffff);
                p.line = rgba(0xffffff1a);
                p.line2 = rgba(0xffffff0e);
                p.accent = rgb(0xfd5c47);
                p.accent2 = rgb(0x6a48ff);
                p.accent_ink = rgb(0xfd5c47);
                p.on_accent = rgb(0x0b0b0c);
                p.track = rgba(0xffffff14);
                p.coverbg = rgb(0x101014);
                p.nav = rgba(0x00000000);
                p.nav2 = rgba(0xffffff0a);
                p.nav_in = rgb(0xf7f4ee);
                p.nav_muted = rgba(0xf7f4ee8a);
                p.nav_line = rgba(0xffffff14);
                p.dark = true;
            }
        }
        p
    }
}

impl Palette {
    /// 圆角：报纸 / 影集 / 播控台一律直角。
    pub fn r(&self, v: f32) -> Pixels {
        px(if self.sharp { 0. } else { v })
    }

    /// 标题字体：报纸 / 影集用衬线，其余主题跟着系统无衬线（对应各主题覆盖 --serif）。
    pub fn font(&self) -> &'static str {
        if self.pack == Pack::Surveillance {
            return "Bahnschrift";
        }
        if self.pack.mono() {
            return "Consolas";
        }
        if self.serif { "Georgia" } else { "Segoe UI" }
    }

    /// 悬浮/按压用的浅洗色。
    pub fn wash(&self) -> Rgba {
        if self.dark {
            rgba(0xffffff0a)
        } else {
            rgba(0x14130f0a)
        }
    }

    pub fn wash_strong(&self) -> Rgba {
        if self.dark {
            rgba(0xffffff14)
        } else {
            rgba(0x14130f14)
        }
    }

    pub fn hair(&self) -> Rgba {
        self.line
    }

    pub fn shadow(&self) -> Rgba {
        if self.dark {
            rgba(0x000000a6)
        } else {
            rgba(0x14130f2e)
        }
    }

    pub fn shade(&self) -> Rgba {
        if self.dark {
            rgba(0x00000066)
        } else {
            rgba(0x14130f14)
        }
    }
}

/// 生成封面用的八组渐变（照原版「渐变 + 首字母」的兜底封面配色）。
pub const COVER_GRADIENTS: [(u32, u32); 8] = [
    (0x2f4f4a, 0x0f2a26),
    (0x4a2f4a, 0x1b1220),
    (0x8a5a15, 0x3b2a12),
    (0x2b3a5c, 0x121a2c),
    (0x6b2f2f, 0x2a1212),
    (0x3f4a2f, 0x1a1f12),
    (0x53306b, 0x1e1226),
    (0x7a4a2a, 0x2e1a0f),
];

/// 稳定的封面配色下标（对 slug 做 FNV-1a，避免每次渲染跳色）。
pub fn gradient_for(seed: &str) -> (u32, u32) {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in seed.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    COVER_GRADIENTS[(h % COVER_GRADIENTS.len() as u64) as usize]
}
