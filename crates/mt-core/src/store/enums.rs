//! 存档里原本用「魔法整数 / 魔法字符串」表达的枚举。
//!
//! 这些值来自老版本 `state.json`（`u8` 数字或 `String` 文案），直接改成 Rust 枚举时
//! 必须保持**线格式不变**，否则老档会被当成坏档隔离。所以每个类型都手写 serde：
//! - 数字枚举沿用 `u8`，越界值按旧代码的 `clamp/min` 规则落到边界档；
//! - 字符串枚举沿用原串，未知值回落默认（与旧的 `match _ =>` 一致）。
//!
//! 新字段不要再在 `Saved`/`Prefs` 里用 `u8` 或裸 `String` 存枚举。

use serde::{Deserialize, Deserializer, Serialize, Serializer};

/// 跳过级别：1 只跳广告；2 加自我推广；3 再加寒暄跑题。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum SkipLevel {
    Ads,
    #[default]
    AdsPromo,
    All,
}

impl SkipLevel {
    pub fn as_u8(self) -> u8 {
        match self {
            Self::Ads => 1,
            Self::AdsPromo => 2,
            Self::All => 3,
        }
    }

    pub fn from_u8(v: u8) -> Self {
        match v {
            0 | 1 => Self::Ads,
            2 => Self::AdsPromo,
            _ => Self::All,
        }
    }
}

impl Serialize for SkipLevel {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_u8(self.as_u8())
    }
}

impl<'de> Deserialize<'de> for SkipLevel {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_u8(u8::deserialize(d)?))
    }
}

/// 播完行为：停 / 连续 / 同节目。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum ContMode {
    Stop,
    #[default]
    Continuous,
    SameShow,
}

impl ContMode {
    pub const ALL: [Self; 3] = [Self::Stop, Self::Continuous, Self::SameShow];

    pub fn index(self) -> usize {
        match self {
            Self::Stop => 0,
            Self::Continuous => 1,
            Self::SameShow => 2,
        }
    }

    pub fn from_index(i: usize) -> Self {
        Self::ALL.get(i).copied().unwrap_or(Self::Continuous)
    }

    pub fn as_u8(self) -> u8 {
        self.index() as u8
    }

    pub fn from_u8(v: u8) -> Self {
        Self::from_index(v.min(2) as usize)
    }
}

impl Serialize for ContMode {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_u8(self.as_u8())
    }
}

impl<'de> Deserialize<'de> for ContMode {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_u8(u8::deserialize(d)?))
    }
}

/// 讲解语言：简体中文 / 繁體中文 / English（官方 `state.studyTarget`）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum StudyLang {
    #[default]
    ZhHans,
    ZhHant,
    English,
}

impl StudyLang {
    pub const ALL: [Self; 3] = [Self::ZhHans, Self::ZhHant, Self::English];

    pub fn index(self) -> usize {
        match self {
            Self::ZhHans => 0,
            Self::ZhHant => 1,
            Self::English => 2,
        }
    }

    pub fn from_index(i: usize) -> Self {
        Self::ALL.get(i).copied().unwrap_or(Self::ZhHans)
    }

    pub fn as_u8(self) -> u8 {
        self.index() as u8
    }

    pub fn from_u8(v: u8) -> Self {
        Self::from_index(v.min(2) as usize)
    }

    /// 轮转下一档（设置面点击切换）。
    pub fn next(self) -> Self {
        Self::from_index((self.index() + 1) % Self::ALL.len())
    }

    /// 设置页显示的选项名。
    pub fn label(self) -> &'static str {
        match self {
            Self::ZhHans => "简体中文",
            Self::ZhHant => "繁體中文",
            Self::English => "English",
        }
    }
}

impl Serialize for StudyLang {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_u8(self.as_u8())
    }
}

impl<'de> Deserialize<'de> for StudyLang {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_u8(u8::deserialize(d)?))
    }
}

/// 文字稿默认语言：English / 中文 / 双语。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum LangMode {
    En,
    Zh,
    #[default]
    Both,
}

impl LangMode {
    pub const ALL: [Self; 3] = [Self::En, Self::Zh, Self::Both];

    pub fn id(self) -> &'static str {
        match self {
            Self::En => "en",
            Self::Zh => "zh",
            Self::Both => "both",
        }
    }

    pub fn from_id(s: &str) -> Self {
        match s {
            "en" => Self::En,
            "zh" => Self::Zh,
            _ => Self::Both,
        }
    }

    /// 标签（字幕语言分段用）。
    pub fn label(self) -> &'static str {
        match self {
            Self::En => "EN",
            Self::Zh => "中文",
            Self::Both => "双语",
        }
    }
}

impl Serialize for LangMode {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(self.id())
    }
}

impl<'de> Deserialize<'de> for LangMode {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_id(&String::deserialize(d)?))
    }
}

/// 队列顺序：顺序 / 优先未听 / 随机。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum QueueOrder {
    #[default]
    Sequential,
    Unplayed,
    Shuffle,
}

impl QueueOrder {
    pub fn id(self) -> &'static str {
        match self {
            Self::Sequential => "sequential",
            Self::Unplayed => "unplayed",
            Self::Shuffle => "shuffle",
        }
    }

    pub fn from_id(s: &str) -> Self {
        match s {
            "unplayed" => Self::Unplayed,
            "shuffle" => Self::Shuffle,
            _ => Self::Sequential,
        }
    }
}

impl Serialize for QueueOrder {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(self.id())
    }
}

impl<'de> Deserialize<'de> for QueueOrder {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_id(&String::deserialize(d)?))
    }
}

/// 六套基础主题（`theme::Kind` 的落盘形态）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum ThemeKind {
    #[default]
    Prototype,
    Apple,
    Spotify,
    News,
    Plate,
    Console,
}

impl ThemeKind {
    pub const ALL: [Self; 6] = [
        Self::Prototype,
        Self::Apple,
        Self::Spotify,
        Self::News,
        Self::Plate,
        Self::Console,
    ];

    pub fn id(self) -> &'static str {
        match self {
            Self::Prototype => "prototype",
            Self::Apple => "apple",
            Self::Spotify => "spotify",
            Self::News => "news",
            Self::Plate => "plate",
            Self::Console => "console",
        }
    }

    pub fn from_id(s: &str) -> Self {
        match s {
            "apple" => Self::Apple,
            "spotify" => Self::Spotify,
            "news" => Self::News,
            "plate" => Self::Plate,
            "console" => Self::Console,
            _ => Self::Prototype,
        }
    }
}

impl Serialize for ThemeKind {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(self.id())
    }
}

impl<'de> Deserialize<'de> for ThemeKind {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_id(&String::deserialize(d)?))
    }
}

/// 主题包（`theme::Pack` 的落盘形态）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash)]
pub enum ThemePack {
    #[default]
    None,
    MinimalMaxi,
    MonoTech,
    Surveillance,
    FoliaPoster,
}

impl ThemePack {
    pub fn id(self) -> &'static str {
        match self {
            Self::None => "",
            Self::MinimalMaxi => "minimal-maxi",
            Self::MonoTech => "mono-tech",
            Self::Surveillance => "surveillance",
            Self::FoliaPoster => "folia-poster",
        }
    }

    /// 已下线的 `liquid-glass` / `glass2` 会落到 `None`（基础主题），旧存档自动回退。
    pub fn from_id(s: &str) -> Self {
        match s.trim_start_matches("ct-pack-") {
            "minimal-maxi" => Self::MinimalMaxi,
            "mono-tech" => Self::MonoTech,
            "surveillance" => Self::Surveillance,
            "folia-poster" => Self::FoliaPoster,
            _ => Self::None,
        }
    }
}

impl Serialize for ThemePack {
    fn serialize<S: Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(self.id())
    }
}

impl<'de> Deserialize<'de> for ThemePack {
    fn deserialize<D: Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
        Ok(Self::from_id(&String::deserialize(d)?))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numeric_enums_clamp_like_old_code() {
        assert_eq!(SkipLevel::from_u8(0), SkipLevel::Ads);
        assert_eq!(SkipLevel::from_u8(1), SkipLevel::Ads);
        assert_eq!(SkipLevel::from_u8(2), SkipLevel::AdsPromo);
        assert_eq!(SkipLevel::from_u8(9), SkipLevel::All);
        assert_eq!(ContMode::from_u8(9), ContMode::SameShow);
        assert_eq!(StudyLang::from_u8(9), StudyLang::English);
        assert_eq!(StudyLang::ZhHans.next(), StudyLang::ZhHant);
        assert_eq!(StudyLang::English.next(), StudyLang::ZhHans);
    }

    #[test]
    fn string_enums_roundtrip() {
        for k in ThemeKind::ALL {
            assert_eq!(ThemeKind::from_id(k.id()), k);
        }
        assert_eq!(ThemeKind::from_id("unknown"), ThemeKind::Prototype);
        assert_eq!(
            ThemePack::from_id("ct-pack-folia-poster"),
            ThemePack::FoliaPoster
        );
        // 已下线的玻璃主题包回退到基础主题，不让旧存档报错。
        assert_eq!(ThemePack::from_id("ct-pack-liquid-glass"), ThemePack::None);
        assert_eq!(ThemePack::from_id("glass2"), ThemePack::None);
        assert_eq!(ThemePack::from_id(""), ThemePack::None);
        assert_eq!(LangMode::from_id("zh"), LangMode::Zh);
        assert_eq!(LangMode::from_id("nope"), LangMode::Both);
        assert_eq!(QueueOrder::from_id("shuffle"), QueueOrder::Shuffle);
        assert_eq!(QueueOrder::from_id("nope"), QueueOrder::Sequential);
    }

    #[test]
    fn wire_shape_stays_legacy() {
        assert_eq!(serde_json::to_string(&SkipLevel::All).unwrap(), "3");
        assert_eq!(
            serde_json::from_str::<SkipLevel>("2").unwrap(),
            SkipLevel::AdsPromo
        );
        assert_eq!(
            serde_json::to_string(&QueueOrder::Shuffle).unwrap(),
            "\"shuffle\""
        );
        assert_eq!(
            serde_json::from_str::<ThemeKind>("\"console\"").unwrap(),
            ThemeKind::Console
        );
        assert_eq!(
            serde_json::from_str::<ThemePack>("\"\"").unwrap(),
            ThemePack::None
        );
    }
}
