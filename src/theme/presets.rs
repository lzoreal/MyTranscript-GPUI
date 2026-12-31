//! 12 套内置主题的只读预设（6 套基础主题 + 6 套主题包）。
//!
//! `ThemeSpec`（声明式 `theme.json`）是唯一源数据：调色板由解析结果派生，
//! 同时保留旧 `Kind` / `Pack` 分派标记（`skeleton=None`、空字体、未显式圆角），
//! 保证内置主题像素不回归。

use std::sync::OnceLock;

use mt_core::theme::{ThemeMode, ThemeSpec};

use super::{Kind, Pack, Palette, Shell};

/// 内置主题预设（只读）：指向 6 套 `Kind` 与 6 套 `Pack`。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct BuiltinPreset {
    pub id: &'static str,
    pub name: &'static str,
    /// `base`（基础主题）或 `pack`（主题包）。
    pub group: &'static str,
    pub kind: Kind,
    pub pack: Pack,
}

impl BuiltinPreset {
    /// 该预设当前的渲染调色板（由内置 `ThemeSpec` 解析派生）。
    pub fn palette(self) -> Palette {
        if self.pack == Pack::None {
            kind_palette(self.kind)
        } else {
            apply_pack(kind_palette(self.kind), self.pack)
        }
    }

    /// 当前模式（内置主题固定亮/暗）。
    pub fn mode(self) -> ThemeMode {
        if self.palette().dark {
            ThemeMode::Dark
        } else {
            ThemeMode::Light
        }
    }

    /// 只读的 `ThemeSpec` 模板（源数据）。
    pub fn spec(self) -> ThemeSpec {
        preset_spec(self.id)
            .unwrap_or_else(|| panic!("内置主题缺少规格：{}", self.id))
            .clone()
    }
}

/// 12 套内置主题的声明式规格源数据（顺序：6 套基础主题 + 6 套主题包）。
const PRESET_SPECS: [&str; 12] = [
    r##"{
  "schema": 1,
  "id": "builtin-prototype",
  "name": "纸感",
  "author": "MyTranscript",
  "light": {
    "bg": "#f5f6fb",
    "panel": "#ffffff",
    "panel2": "#f8f9fd",
    "ink": "#17213b",
    "soft": "#4b5770",
    "muted": "#55617a",
    "dim": "#636f89",
    "bright": "#0d1730",
    "line": "#dfe4ef",
    "line2": "#e9edf5",
    "accent": "#6558ee",
    "accent2": "#887bff",
    "accent_ink": "#6558ee",
    "on_accent": "#ffffff",
    "track": "#dce1ec",
    "coverbg": "#e8ecf5",
    "nav": "#11172b",
    "nav2": "#1b2440",
    "nav_in": "#ffffff",
    "nav_muted": "#aab4d0",
    "nav_line": "#ffffff1f"
  },
  "style": {
    "serif": true,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-apple",
  "name": "苹果播客",
  "author": "MyTranscript",
  "light": {
    "bg": "#f5f5f7",
    "panel": "#ffffff",
    "panel2": "#fbfbfd",
    "ink": "#1d1d1f",
    "soft": "#3a3a3c",
    "muted": "#5f5f64",
    "dim": "#6e6e73",
    "bright": "#000000",
    "line": "#d2d2d7",
    "line2": "#e8e8ed",
    "accent": "#7d2bbd",
    "accent2": "#9b4bd6",
    "accent_ink": "#7d2bbd",
    "on_accent": "#ffffff",
    "track": "#e5e5ea",
    "coverbg": "#ececf0",
    "nav": "#ffffff",
    "nav2": "#f5f5f7",
    "nav_in": "#1d1d1f",
    "nav_muted": "#6e6e73",
    "nav_line": "#0000001a"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-spotify",
  "name": "Spotify",
  "author": "MyTranscript",
  "dark": {
    "bg": "#121212",
    "panel": "#181818",
    "panel2": "#1f1f1f",
    "ink": "#ffffff",
    "soft": "#e8e8e8",
    "muted": "#b3b3b3",
    "dim": "#a7a7a7",
    "bright": "#ffffff",
    "line": "#2a2a2a",
    "line2": "#1f1f1f",
    "accent": "#1db954",
    "accent2": "#1ed760",
    "accent_ink": "#1db954",
    "on_accent": "#000000",
    "track": "#2a2a2a",
    "coverbg": "#282828",
    "nav": "#000000",
    "nav2": "#0a0a0a",
    "nav_in": "#ffffff",
    "nav_muted": "#b3b3b3",
    "nav_line": "#ffffff14"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-news",
  "name": "报纸",
  "author": "MyTranscript",
  "light": {
    "bg": "#faf8f3",
    "panel": "#fffdf8",
    "panel2": "#f6f2e9",
    "ink": "#14130f",
    "soft": "#4a473d",
    "muted": "#6f6a5e",
    "dim": "#746f65",
    "bright": "#000000",
    "line": "#d9d3c6",
    "line2": "#e8e2d5",
    "accent": "#8a5a15",
    "accent2": "#a8402a",
    "accent_ink": "#8a5a15",
    "on_accent": "#fffdf8",
    "track": "#e2dcd0",
    "coverbg": "#ece7da",
    "nav": "#fffdf8",
    "nav2": "#f6f2e9",
    "nav_in": "#14130f",
    "nav_muted": "#6f6a5e",
    "nav_line": "#14130f1f"
  },
  "style": {
    "serif": true,
    "sharp": true
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-plate",
  "name": "影集",
  "author": "MyTranscript",
  "dark": {
    "bg": "#15140f",
    "panel": "#1b1a14",
    "panel2": "#201e17",
    "ink": "#ece7da",
    "soft": "#d8d1bd",
    "muted": "#a89f8b",
    "dim": "#8d866f",
    "bright": "#fbf6e6",
    "line": "#3a3728",
    "line2": "#26241b",
    "accent": "#c8b98f",
    "accent2": "#e8d6a8",
    "accent_ink": "#c8b98f",
    "on_accent": "#15140f",
    "track": "#322f25",
    "coverbg": "#1f1e16",
    "nav": "#12110d",
    "nav2": "#171610",
    "nav_in": "#ece7da",
    "nav_muted": "#a89f8b",
    "nav_line": "#c8b98f24"
  },
  "style": {
    "serif": true,
    "sharp": true
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-console",
  "name": "播控台",
  "author": "MyTranscript",
  "dark": {
    "bg": "#0f1112",
    "panel": "#161a1b",
    "panel2": "#1b2122",
    "ink": "#e9e7df",
    "soft": "#cfccc2",
    "muted": "#9aa2a1",
    "dim": "#7c8584",
    "bright": "#fbf9f2",
    "line": "#2b3132",
    "line2": "#212728",
    "accent": "#d8a33c",
    "accent2": "#c4503c",
    "accent_ink": "#d8a33c",
    "on_accent": "#0f1112",
    "track": "#2b3132",
    "coverbg": "#101415",
    "nav": "#121617",
    "nav2": "#121617",
    "nav_in": "#e9e7df",
    "nav_muted": "#9aa2a1",
    "nav_line": "#2b3132"
  },
  "style": {
    "serif": true,
    "sharp": true
  },
  "layout": {
    "shell": "top",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-liquid-glass",
  "name": "液态玻璃",
  "author": "MyTranscript",
  "dark": {
    "bg": "#060a13",
    "panel": "#ffffff0e",
    "panel2": "#ffffff16",
    "ink": "#eef4ff",
    "soft": "#c9d8ef",
    "muted": "#a7b7d4",
    "dim": "#7788a8",
    "bright": "#ffffff",
    "line": "#ffffff21",
    "line2": "#ffffff12",
    "accent": "#8fe3ff",
    "accent2": "#c9b4ff",
    "accent_ink": "#8fe3ff",
    "on_accent": "#04121a",
    "track": "#ffffff1f",
    "coverbg": "#0d1424",
    "nav": "#ffffff0a",
    "nav2": "#ffffff12",
    "nav_in": "#eaf4ff",
    "nav_muted": "#a9bdd9",
    "nav_line": "#ffffff1f"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-glass2",
  "name": "玻璃拟态 2.0",
  "author": "MyTranscript",
  "light": {
    "bg": "#e9eef7",
    "panel": "#ffffff73",
    "panel2": "#ffffff9e",
    "ink": "#16223a",
    "soft": "#37475f",
    "muted": "#5b6a85",
    "dim": "#5c6b87",
    "bright": "#0b1220",
    "line": "#ffffffb8",
    "line2": "#16223a14",
    "accent": "#3356ff",
    "accent2": "#b02e78",
    "accent_ink": "#3356ff",
    "on_accent": "#ffffff",
    "track": "#16223a1a",
    "coverbg": "#ffffff99",
    "nav": "#ffffff8c",
    "nav2": "#ffffffb8",
    "nav_in": "#16223a",
    "nav_muted": "#5b6a85",
    "nav_line": "#ffffffbf"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-minimal-maxi",
  "name": "极简放大",
  "author": "MyTranscript",
  "light": {
    "bg": "#fafaf7",
    "panel": "#ffffff",
    "panel2": "#fafaf7",
    "ink": "#0b0b0c",
    "soft": "#26262b",
    "muted": "#5f5f66",
    "dim": "#717179",
    "bright": "#000000",
    "line": "#deddd6",
    "line2": "#eceae2",
    "accent": "#e10d00",
    "accent2": "#0b0b0c",
    "accent_ink": "#e10d00",
    "on_accent": "#ffffff",
    "track": "#eceae2",
    "coverbg": "#efeee9",
    "nav": "#fafaf7",
    "nav2": "#f1f0ea",
    "nav_in": "#0b0b0c",
    "nav_muted": "#5f5f66",
    "nav_line": "#deddd6"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-mono-tech",
  "name": "技术单色",
  "author": "MyTranscript",
  "dark": {
    "bg": "#08090a",
    "panel": "#0e1012",
    "panel2": "#121416",
    "ink": "#e8e8e8",
    "soft": "#c8c8c8",
    "muted": "#9a9a9a",
    "dim": "#7e7e7e",
    "bright": "#ffffff",
    "line": "#2a2c2e",
    "line2": "#1c1e20",
    "accent": "#c6ff3d",
    "accent2": "#8fa8c8",
    "accent_ink": "#c6ff3d",
    "on_accent": "#0a0b0c",
    "track": "#1d2023",
    "coverbg": "#15181b",
    "nav": "#0b0d0e",
    "nav2": "#121416",
    "nav_in": "#e8e8e8",
    "nav_muted": "#9a9a9a",
    "nav_line": "#2a2c2e"
  },
  "style": {
    "serif": false,
    "sharp": true
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-surveillance",
  "name": "监控美学",
  "author": "MyTranscript",
  "dark": {
    "bg": "#0a0d0c",
    "panel": "#101513",
    "panel2": "#131a16",
    "ink": "#d5ddd8",
    "soft": "#b6c1bb",
    "muted": "#8d9a93",
    "dim": "#73837c",
    "bright": "#f2f6f3",
    "line": "#29332e",
    "line2": "#1b2420",
    "accent": "#ff3b30",
    "accent2": "#9fb3a8",
    "accent_ink": "#ff3b30",
    "on_accent": "#0b0b0c",
    "track": "#1f2723",
    "coverbg": "#141a17",
    "nav": "#0b100e",
    "nav2": "#111815",
    "nav_in": "#d5ddd8",
    "nav_muted": "#8d9a93",
    "nav_line": "#29332e"
  },
  "style": {
    "serif": false,
    "sharp": true
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
    r##"{
  "schema": 1,
  "id": "builtin-pack-folia-poster",
  "name": "海报墙",
  "author": "MyTranscript",
  "dark": {
    "bg": "#070708",
    "panel": "#ffffff0b",
    "panel2": "#ffffff12",
    "ink": "#f7f4ee",
    "soft": "#e6e0d6",
    "muted": "#f7f4ee9e",
    "dim": "#f7f4ee61",
    "bright": "#ffffff",
    "line": "#ffffff1a",
    "line2": "#ffffff0e",
    "accent": "#fd5c47",
    "accent2": "#8f8b84",
    "accent_ink": "#fd5c47",
    "on_accent": "#0b0b0c",
    "track": "#ffffff14",
    "coverbg": "#101014",
    "nav": "#00000000",
    "nav2": "#ffffff0a",
    "nav_in": "#f7f4ee",
    "nav_muted": "#f7f4ee8a",
    "nav_line": "#ffffff14"
  },
  "style": {
    "serif": false,
    "sharp": false
  },
  "layout": {
    "shell": "side",
    "home": "ledger",
    "library": "grid",
    "player": "dock",
    "transcript": "flow",
    "settings": "sidebar",
    "home_modules": [
      "hero",
      "search",
      "continue",
      "latest",
      "shows",
      "picks"
    ],
    "library_modules": [
      "search",
      "tabs",
      "groups",
      "shows",
      "episodes"
    ]
  },
  "effects": {
    "background": "none",
    "intensity": 0.5,
    "cover_glow": false
  }
}"##,
];

fn parsed_specs() -> &'static [ThemeSpec] {
    static SPECS: OnceLock<Vec<ThemeSpec>> = OnceLock::new();
    SPECS.get_or_init(|| {
        PRESET_SPECS
            .iter()
            .map(|raw| ThemeSpec::parse(raw).expect("内置主题规格必须合法"))
            .collect()
    })
}

fn preset_spec(id: &str) -> Option<&'static ThemeSpec> {
    parsed_specs().iter().find(|spec| spec.id == id)
}

/// 从 `ThemeSpec` 解析结果派生旧渲染路径的调色板。
fn palette_from_spec(spec: &ThemeSpec, kind: Kind, pack: Pack) -> Palette {
    let mode = if spec.light.is_some() {
        ThemeMode::Light
    } else {
        ThemeMode::Dark
    };
    let resolved = spec.resolve(mode).expect("内置主题规格必须可解析");
    let mut p = Palette::base();
    p.kind = kind;
    p.pack = pack;
    p.apply_resolved_tokens(&resolved.tokens);
    p.dark = resolved.dark;
    p.serif = resolved.style.serif;
    p.sharp = resolved.style.sharp;
    p.shell = match resolved.layout.shell {
        mt_core::theme::Shell::Side => Shell::Side,
        mt_core::theme::Shell::Top => Shell::Top,
    };
    p
}

fn kind_palettes() -> &'static [Palette] {
    static CACHE: OnceLock<Vec<Palette>> = OnceLock::new();
    CACHE.get_or_init(|| {
        parsed_specs()
            .iter()
            .take(Kind::ALL.len())
            .zip(Kind::ALL)
            .map(|(spec, kind)| palette_from_spec(spec, kind, Pack::None))
            .collect()
    })
}

pub(super) fn kind_palette(kind: Kind) -> Palette {
    let idx = Kind::ALL.iter().position(|k| *k == kind).unwrap_or(0);
    kind_palettes()[idx]
}

fn pack_palettes() -> &'static [Palette] {
    static CACHE: OnceLock<Vec<Palette>> = OnceLock::new();
    CACHE.get_or_init(|| {
        parsed_specs()
            .iter()
            .skip(Kind::ALL.len())
            .zip(Pack::PACKS)
            .map(|(spec, pack)| palette_from_spec(spec, Kind::Prototype, pack))
            .collect()
    })
}

/// 在基础主题之上叠一个主题包：只覆盖包声明的颜色与形态标记，其余沿用底座。
pub(super) fn apply_pack(mut base: Palette, pack: Pack) -> Palette {
    if pack == Pack::None {
        base.pack = Pack::None;
        return base;
    }
    let Some(idx) = Pack::PACKS.iter().position(|p| *p == pack) else {
        return base;
    };
    let q = pack_palettes()[idx];
    base.pack = pack;
    base.kind = Kind::Prototype;
    base.shell = q.shell;
    base.sharp = q.sharp;
    base.serif = q.serif;
    base.dark = q.dark;
    base.bg = q.bg;
    base.panel = q.panel;
    base.panel2 = q.panel2;
    base.ink = q.ink;
    base.soft = q.soft;
    base.muted = q.muted;
    base.dim = q.dim;
    base.bright = q.bright;
    base.line = q.line;
    base.line2 = q.line2;
    base.accent = q.accent;
    base.accent2 = q.accent2;
    base.accent_ink = q.accent_ink;
    base.on_accent = q.on_accent;
    base.track = q.track;
    base.coverbg = q.coverbg;
    base.nav = q.nav;
    base.nav2 = q.nav2;
    base.nav_in = q.nav_in;
    base.nav_muted = q.nav_muted;
    base.nav_line = q.nav_line;
    base
}

/// 12 套内置主题：6 套 `Kind` 基础主题 + 6 套 `Pack` 主题包（叠在 Prototype 上）。
pub fn builtin_presets() -> Vec<BuiltinPreset> {
    let mut out = Vec::with_capacity(12);
    for kind in Kind::ALL {
        out.push(BuiltinPreset {
            id: match kind {
                Kind::Prototype => "builtin-prototype",
                Kind::Apple => "builtin-apple",
                Kind::Spotify => "builtin-spotify",
                Kind::News => "builtin-news",
                Kind::Plate => "builtin-plate",
                Kind::Console => "builtin-console",
            },
            name: kind.label(),
            group: "base",
            kind,
            pack: Pack::None,
        });
    }
    for pack in Pack::PACKS {
        out.push(BuiltinPreset {
            id: match pack {
                Pack::LiquidGlass => "builtin-pack-liquid-glass",
                Pack::Glass2 => "builtin-pack-glass2",
                Pack::MinimalMaxi => "builtin-pack-minimal-maxi",
                Pack::MonoTech => "builtin-pack-mono-tech",
                Pack::Surveillance => "builtin-pack-surveillance",
                Pack::FoliaPoster => "builtin-pack-folia-poster",
                Pack::None => continue,
            },
            name: pack.label(),
            group: "pack",
            kind: Kind::Prototype,
            pack,
        });
    }
    out
}

/// 是否为只读内置预设 id。
pub fn is_builtin_preset_id(id: &str) -> bool {
    builtin_presets().iter().any(|p| p.id == id)
}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_core::theme::Color;

    fn hex_color(p: &Palette) -> mt_core::theme::ResolvedTokens {
        let spec = p.to_theme_spec("check", "check");
        let mode = if p.dark {
            ThemeMode::Dark
        } else {
            ThemeMode::Light
        };
        spec.resolve(mode).unwrap().tokens
    }

    #[test]
    fn twelve_unique_presets_validate_and_resolve() {
        let presets = builtin_presets();
        assert_eq!(presets.len(), 12);
        let mut ids: Vec<&str> = presets.iter().map(|p| p.id).collect();
        ids.sort_unstable();
        ids.dedup();
        assert_eq!(ids.len(), 12);
        assert_eq!(presets.iter().filter(|p| p.group == "base").count(), 6);
        assert_eq!(presets.iter().filter(|p| p.group == "pack").count(), 6);
        assert_eq!(parsed_specs().len(), 12);
        for p in &presets {
            assert!(is_builtin_preset_id(p.id));
            let spec = p.spec();
            assert_eq!(spec.id, p.id);
            assert_eq!(spec.name, p.name);
            assert_eq!(spec.author, "MyTranscript");
            let errors: Vec<_> = spec
                .validate()
                .into_iter()
                .filter(|i| i.is_error())
                .collect();
            assert!(errors.is_empty(), "{} 校验失败：{errors:?}", p.id);
            let resolved = spec.resolve(p.mode()).expect("当前模式应可解析");
            assert_eq!(resolved.id, p.id);
            assert_eq!(resolved.name, p.name);
            assert_eq!(resolved.dark, p.mode() == ThemeMode::Dark);
        }
    }

    #[test]
    fn preset_tokens_match_builtin_palette_exactly() {
        let parse = |v: &Option<String>| Color::parse(v.as_deref().unwrap()).unwrap();
        for p in builtin_presets() {
            let palette = p.palette();
            let resolved = p.spec().resolve(p.mode()).unwrap();
            let tokens = palette.to_theme_tokens();
            let r = &resolved.tokens;
            for (field, got, want) in [
                ("bg", parse(&tokens.bg), r.bg),
                ("panel", parse(&tokens.panel), r.panel),
                ("panel2", parse(&tokens.panel2), r.panel2),
                ("ink", parse(&tokens.ink), r.ink),
                ("soft", parse(&tokens.soft), r.soft),
                ("muted", parse(&tokens.muted), r.muted),
                ("dim", parse(&tokens.dim), r.dim),
                ("bright", parse(&tokens.bright), r.bright),
                ("line", parse(&tokens.line), r.line),
                ("line2", parse(&tokens.line2), r.line2),
                ("accent", parse(&tokens.accent), r.accent),
                ("accent2", parse(&tokens.accent2), r.accent2),
                ("accent_ink", parse(&tokens.accent_ink), r.accent_ink),
                ("on_accent", parse(&tokens.on_accent), r.on_accent),
                ("track", parse(&tokens.track), r.track),
                ("coverbg", parse(&tokens.coverbg), r.coverbg),
                ("nav", parse(&tokens.nav), r.nav),
                ("nav2", parse(&tokens.nav2), r.nav2),
                ("nav_in", parse(&tokens.nav_in), r.nav_in),
                ("nav_muted", parse(&tokens.nav_muted), r.nav_muted),
                ("nav_line", parse(&tokens.nav_line), r.nav_line),
            ] {
                assert_eq!(got, want, "{} {field} 不一致", p.id);
            }
            assert_eq!(resolved.dark, palette.dark, "{} 明暗标记不一致", p.id);
            assert_eq!(resolved.style.serif, palette.serif, "{} serif 不一致", p.id);
            assert_eq!(resolved.style.sharp, palette.sharp, "{} sharp 不一致", p.id);
            let round = hex_color(&palette);
            assert_eq!(
                round, resolved.tokens,
                "{} 经由 Palette 往返后颜色漂移",
                p.id
            );
        }
    }

    #[test]
    fn builtin_palettes_keep_legacy_pack_path() {
        // 内置主题仍带 kind/pack 且 skeleton=None，走旧渲染路径；自定义主题才走骨架分派。
        for p in builtin_presets() {
            let palette = p.palette();
            assert_eq!(palette.kind, p.kind);
            assert_eq!(palette.pack, p.pack);
            assert!(palette.skeleton.is_none());
            assert!(palette.font_ui.is_empty());
            assert!(palette.font_body.is_empty());
            assert!(palette.font_mono.is_empty());
            assert!(palette.font_title.is_empty());
            assert!(palette.radius.is_none());
            assert!(palette.card_radius.is_none());
            assert!(palette.recipes.is_empty());
            assert!(palette.card_backdrop.is_none());
            assert_eq!(palette.border_width, 1.);
            assert_eq!(palette.shadow_strength, 1.);
            assert_eq!(palette.blur, 0.);
        }
        // 包叠在任意底座上只覆盖包声明的颜色与形态标记。
        let custom = Kind::News.palette().with_pack(Pack::LiquidGlass);
        let q = Kind::Prototype.palette().with_pack(Pack::LiquidGlass);
        assert_eq!(custom.kind, Kind::Prototype);
        assert_eq!(custom.pack, Pack::LiquidGlass);
        assert_eq!(custom.dark, q.dark);
        assert_eq!(custom.serif, q.serif);
        assert_eq!(custom.sharp, q.sharp);
        assert_eq!(custom.shell, q.shell);
        assert_eq!(hex_color(&custom), hex_color(&q));
        let same = custom.with_pack(Pack::None);
        assert_eq!(same.pack, Pack::None);
        assert_eq!(hex_color(&same), hex_color(&custom));
    }
}
