//! 设计令牌：逐个对应 `site/player.css` 里的 6 个官方主题。
//!
//! 主题不只是配色：报纸（news）/影集（plate）/播控台（console）把圆角压到 0、
//! 标题换成衬线（news、plate），播控台还把侧栏搬成 62px 的横向顶栏。
//! 页面只认语义键，换主题时渲染树不变。

use gpui::{Pixels, Rgba, px, rgb, rgba};

mod css;
mod impls;
mod layer;
mod pack;
mod pair;
mod presets;
pub mod raster;
pub mod tokens;

pub(crate) use css::css_color;
pub use impls::gradient_for;
pub(crate) use layer::{backdrop_layer, card_material_layer};
pub use pack::Pack;
pub use pair::Pair as ThemePair;
pub use presets::{BuiltinPreset, builtin_presets, is_builtin_preset_id};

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
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Shell {
    Side,
    Top,
}

impl From<mt_core::store::ThemeKind> for Kind {
    fn from(k: mt_core::store::ThemeKind) -> Self {
        Kind::from_id(k.id())
    }
}

impl From<Kind> for mt_core::store::ThemeKind {
    fn from(k: Kind) -> Self {
        mt_core::store::ThemeKind::from_id(k.id())
    }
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

    /// 主题卡缩略图配色：真壳 `.swatch[data-theme=…]` 的 `--sw-bg` / `--sw-accent`
    /// （`site/player.css`），**不是** `palette()` 的近似值——有的主题带纹理，两者并不相等。
    pub fn swatch(self) -> (u32, u32) {
        match self {
            Kind::Prototype => (0xf5f6fb, 0x6558ee),
            Kind::Apple => (0xffffff, 0x7d2bbd),
            Kind::Spotify => (0x121212, 0x1db954),
            Kind::News => (0xfaf8f3, 0x8a5a15),
            Kind::Plate => (0x15140f, 0xc8b98f),
            Kind::Console => (0x0f1112, 0xd8a33c),
        }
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
                ..Palette::base()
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
                ..Palette::base()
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
                ..Palette::base()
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
                ..Palette::base()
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
                ..Palette::base()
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
                ..Palette::base()
            },
        }
    }
}
/// 当前自定义主题声明的页面骨架组合（内置主题为 `None`，沿用旧的按 `Kind`/`Pack` 分派）。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Skeleton {
    pub home: mt_core::theme::HomeArchetype,
    pub library: mt_core::theme::LibraryArchetype,
    pub player: mt_core::theme::PlayerArchetype,
    pub transcript: mt_core::theme::TranscriptArchetype,
    pub settings: mt_core::theme::SettingsArchetype,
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
    /// 自定义主题解析出的非颜色样式；内置主题用 `base()` 的缺省值保持原样。
    pub radius: Option<f32>,
    pub card_radius: Option<f32>,
    pub border_width: f32,
    pub shadow_strength: f32,
    pub blur: f32,
    /// 字体角色：内置主题留空字符串，回退旧的按 `Kind`/`Pack` 硬编码逻辑。
    pub font_ui: &'static str,
    pub font_body: &'static str,
    pub font_mono: &'static str,
    pub font_title: &'static str,
    pub skeleton: Option<Skeleton>,
    /// 自定义主题的组件 Recipe 表（按插槽名覆盖表面/边框/圆角/间距/字体）。
    pub recipes: &'static mt_core::theme::ThemeRecipes,
    /// 自定义主题的卡片 9-Slice 材质（已解析成本地文件路径）。
    pub card_backdrop: Option<CardBackdrop>,
}

/// 解析后的卡片材质：本地资源路径 + 九宫格参数。
#[derive(Clone, Copy, Debug)]
pub struct CardBackdrop {
    pub path: &'static str,
    pub slice: f32,
    pub tile: bool,
    pub opacity: f32,
}

/// 空 Recipe 表：内置主题与未声明 Recipe 的主题共用。
static EMPTY_RECIPES: mt_core::theme::ThemeRecipes = std::collections::BTreeMap::new();

fn intern_recipes(recipes: &mt_core::theme::ThemeRecipes) -> &'static mt_core::theme::ThemeRecipes {
    if recipes.is_empty() {
        return &EMPTY_RECIPES;
    }
    use std::collections::HashMap;
    use std::sync::{Mutex, OnceLock};
    // state-ok: Recipe 驻留表只把解析结果映射到进程内静态引用，不存业务状态
    static CACHE: OnceLock<Mutex<HashMap<String, &'static mt_core::theme::ThemeRecipes>>> =
        OnceLock::new();
    let key = serde_json::to_string(recipes).unwrap_or_default();
    let cache = CACHE.get_or_init(|| Mutex::new(HashMap::new()));
    let mut map = cache.lock().unwrap_or_else(|e| e.into_inner());
    if let Some(found) = map.get(&key) {
        return found;
    }
    let leaked: &'static mt_core::theme::ThemeRecipes = Box::leak(Box::new(recipes.clone()));
    map.insert(key, leaked);
    leaked
}

/// 把主题里的字体名驻留成 `&'static str`（`Palette` 是 `Copy`，渲染层要 `'static` 字体名；
/// 每个不同名字只泄漏一次，字体名数量很少）。
fn intern_font(name: &str) -> &'static str {
    use std::collections::HashSet;
    use std::sync::{Mutex, OnceLock};
    // state-ok: 主题字体名驻留表只把字体名映射到进程内已驻留的静态串，不存业务状态
    static CACHE: OnceLock<Mutex<HashSet<&'static str>>> = OnceLock::new();
    let trimmed = name.trim();
    if trimmed.is_empty() {
        return "";
    }
    let cache = CACHE.get_or_init(|| Mutex::new(HashSet::new()));
    let mut set = cache.lock().unwrap_or_else(|e| e.into_inner());
    if let Some(found) = set.get(trimmed) {
        return found;
    }
    let leaked: &'static str = Box::leak(trimmed.to_string().into_boxed_str());
    set.insert(leaked);
    leaked
}

impl Palette {
    /// 内置主题的新增字段缺省值（配合结构体更新语法 `..Palette::base()` 保持旧像素不变）。
    pub fn base() -> Palette {
        Palette {
            kind: Kind::Prototype,
            pack: Pack::None,
            bg: rgba(0),
            panel: rgba(0),
            panel2: rgba(0),
            ink: rgba(0),
            soft: rgba(0),
            muted: rgba(0),
            dim: rgba(0),
            bright: rgba(0),
            line: rgba(0),
            line2: rgba(0),
            accent: rgba(0),
            accent2: rgba(0),
            accent_ink: rgba(0),
            on_accent: rgba(0),
            track: rgba(0),
            coverbg: rgba(0),
            nav: rgba(0),
            nav2: rgba(0),
            nav_in: rgba(0),
            nav_muted: rgba(0),
            nav_line: rgba(0),
            dark: false,
            serif: false,
            sharp: false,
            shell: Shell::Side,
            radius: None,
            card_radius: None,
            border_width: 1.,
            shadow_strength: 1.,
            blur: 0.,
            font_ui: "",
            font_body: "",
            font_mono: "",
            font_title: "",
            skeleton: None,
            recipes: &EMPTY_RECIPES,
            card_backdrop: None,
        }
    }

    /// 挂上解析好的卡片 9-Slice 材质（资源路径来自本地主题资源目录）。
    pub fn with_card_backdrop(mut self, path: &str, slice: f32, tile: bool, opacity: f32) -> Self {
        self.card_backdrop = Some(CardBackdrop {
            path: intern_font(path),
            slice,
            tile,
            opacity: opacity.clamp(0., 1.),
        });
        self
    }

    /// 把解析后的颜色令牌写回当前调色板（保留内置主题的版式/字体/装饰标记）。
    pub fn apply_resolved_tokens(&mut self, t: &mt_core::theme::ResolvedTokens) {
        let c = |v: mt_core::theme::Color| rgba(v.rgba_u32());
        self.bg = c(t.bg);
        self.panel = c(t.panel);
        self.panel2 = c(t.panel2);
        self.ink = c(t.ink);
        self.soft = c(t.soft);
        self.muted = c(t.muted);
        self.dim = c(t.dim);
        self.bright = c(t.bright);
        self.line = c(t.line);
        self.line2 = c(t.line2);
        self.accent = c(t.accent);
        self.accent2 = c(t.accent2);
        self.accent_ink = c(t.accent_ink);
        self.on_accent = c(t.on_accent);
        self.track = c(t.track);
        self.coverbg = c(t.coverbg);
        self.nav = c(t.nav);
        self.nav2 = c(t.nav2);
        self.nav_in = c(t.nav_in);
        self.nav_muted = c(t.nav_muted);
        self.nav_line = c(t.nav_line);
    }

    /// 把用户级无障碍选项（高对比 / E-Ink）套到任意调色板上；默认关闭时原样返回。
    pub fn with_accessibility(mut self, options: mt_core::theme::AccessibilityOptions) -> Palette {
        let options = options.normalized();
        if options.is_default_visual() {
            return self;
        }
        let spec = self.to_theme_spec("a11y", "a11y");
        let mode = if self.dark {
            mt_core::theme::ThemeMode::Dark
        } else {
            mt_core::theme::ThemeMode::Light
        };
        let Ok(resolved) = spec.resolve_with_accessibility(mode, options) else {
            return self;
        };
        self.apply_resolved_tokens(&resolved.tokens);
        if options.eink {
            self.shadow_strength = 0.;
            self.blur = 0.;
            self.card_backdrop = None;
        }
        self
    }

    /// 把 mt-core 解析出的自定义主题映射成渲染层调色板：
    /// 颜色逐项来自解析令牌，外壳/衬线/直角来自解析后的样式，不再叠任何主题包装饰。
    pub fn from_resolved(r: &mt_core::theme::ResolvedTheme) -> Palette {
        let c = |v: mt_core::theme::Color| rgba(v.rgba_u32());
        let t = &r.tokens;
        Palette {
            kind: Kind::Prototype,
            pack: Pack::None,
            bg: c(t.bg),
            panel: c(t.panel),
            panel2: c(t.panel2),
            ink: c(t.ink),
            soft: c(t.soft),
            muted: c(t.muted),
            dim: c(t.dim),
            bright: c(t.bright),
            line: c(t.line),
            line2: c(t.line2),
            accent: c(t.accent),
            accent2: c(t.accent2),
            accent_ink: c(t.accent_ink),
            on_accent: c(t.on_accent),
            track: c(t.track),
            coverbg: c(t.coverbg),
            nav: c(t.nav),
            nav2: c(t.nav2),
            nav_in: c(t.nav_in),
            nav_muted: c(t.nav_muted),
            nav_line: c(t.nav_line),
            dark: r.dark,
            serif: r.style.serif,
            sharp: r.style.sharp,
            shell: match r.layout.shell {
                mt_core::theme::Shell::Side => Shell::Side,
                mt_core::theme::Shell::Top => Shell::Top,
            },
            radius: r.style.radius,
            card_radius: r.style.card_radius,
            border_width: r.style.border_width,
            shadow_strength: r.style.shadow,
            blur: r.style.blur,
            font_ui: intern_font(&r.style.font_ui),
            font_body: intern_font(&r.style.font_body),
            font_mono: intern_font(&r.style.font_mono),
            font_title: intern_font(&r.style.font_title),
            skeleton: Some(Skeleton {
                home: r.layout.home,
                library: r.layout.library,
                player: r.layout.player,
                transcript: r.layout.transcript,
                settings: r.layout.settings,
            }),
            recipes: intern_recipes(&r.recipes),
            card_backdrop: None,
        }
    }

    /// 瞬时状态色：正在读取 / 直播中 / 查找命中 / 静音 / 错误 / AI 处理中。
    /// 海报墙包里紫色不再当第二强调色（`accent2` 已是中性暖灰），只在状态位出现；
    /// 其它主题沿用 `accent2`，像素不变。
    pub fn status(&self) -> Rgba {
        if self.pack.poster() {
            return rgb(0x6a48ff);
        }
        self.accent2
    }
    /// 模态浮层背后的压暗层（scrim）。
    /// `base` 是真壳该组件的强度（`.modal-backdrop` 40%、金句卡 58%、确认框 80%），
    /// 其它主题原样沿用；海报墙包按「层级靠压暗」统一成 80%，
    /// 让所有模态浮层在同一套暗房语言里分层。锚定式 popover（章节、更多工具）不铺 scrim。
    pub fn overlay_scrim(&self, base: Rgba) -> Rgba {
        if self.pack.poster() {
            return rgba(0x000000cc);
        }
        base
    }

    /// 浮层（弹窗 / popover / toast / 下拉菜单）的实体表面。
    /// Folia、液态玻璃这类主题的 `panel` 是 4%～5% 玻璃洗底，只能用于页面内卡片；
    /// 浮在其它文字上方时必须给不透明或接近不透明的底色，否则背后内容会透出来。
    /// Glass2 内页功能卡（广告/问答/概览/导图）：白玻璃略实底，替代通用暖白浮层底。
    pub fn card_overlay_bg(&self) -> Rgba {
        if self.pack == Pack::Glass2 {
            return rgba(0xffffffe0);
        }
        if self.pack == Pack::LiquidGlass {
            // 液态玻璃功能卡（广告/问答/概览/导图）：深海军蓝玻璃，避免通用暖褐浮层底。
            return rgba(0x112033eb);
        }
        self.overlay_bg()
    }

    pub fn overlay_bg(&self) -> Rgba {
        // 真壳 Folia `.modal-card{background:#141417}`：浮层用中性深色，与页面 #070708 同色相。
        if self.pack.poster() {
            return rgb(0x141417);
        }
        if self.pack == Pack::LiquidGlass {
            // 真壳液态玻璃浮层/阅读底栏：深海军蓝玻璃，而不是通用暖褐浮层底。
            return rgba(0x0c1528ff);
        }
        if self.panel.a >= 0.9 {
            self.panel
        } else if self.dark {
            rgb(0x171411)
        } else {
            rgb(0xfbfaf7)
        }
    }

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
                // 官方 --accent2:#ff9ec7 只作装饰粉，直接拿来当文字色在浅底上对比度仅 1.6；
                // 这里压深一档保留粉色语义（对 #e9eef7 对比度约 5.1），阅读页题签/学习面板标题才看得清。
                p.accent2 = rgb(0xb02e78);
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
                p.sharp = true;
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
                // 真壳监控美学全站直角：`--r` 为 0，卡片/输入框/按钮/开关全都切齐边。
                p.sharp = true;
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
                p.accent2 = rgb(0x8f8b84);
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
