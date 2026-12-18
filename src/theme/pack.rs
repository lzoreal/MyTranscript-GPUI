//! 主题包（`theme-pack`）：决定圆角、字体、播放器形态。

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

impl From<mt_core::store::ThemePack> for Pack {
    fn from(p: mt_core::store::ThemePack) -> Self {
        Pack::from_id(p.id())
    }
}

impl From<Pack> for mt_core::store::ThemePack {
    fn from(p: Pack) -> Self {
        mt_core::store::ThemePack::from_id(p.id())
    }
}

impl Pack {
    /// 主题包缩略图配色：真壳自定义包骨架里的内联三色（底 / 主 / 次）。
    pub fn swatch(self) -> (u32, u32, u32) {
        match self {
            Pack::None => (0x0f1112, 0xd8a33c, 0x8fa8c8),
            Pack::LiquidGlass => (0x060a13, 0x8fe3ff, 0xc9b4ff),
            Pack::Glass2 => (0xe9eef7, 0x3356ff, 0xff9ec7),
            Pack::MinimalMaxi => (0xfafaf7, 0xe10d00, 0x0b0b0c),
            Pack::MonoTech => (0x08090a, 0xc6ff3d, 0x8fa8c8),
            Pack::Surveillance => (0x0a0d0c, 0xff3b30, 0x9fb3a8),
            Pack::FoliaPoster => (0x070708, 0xfd5c47, 0x8f8b84),
        }
    }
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
