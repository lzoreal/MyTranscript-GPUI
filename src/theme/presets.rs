//! 12 套内置主题的只读预设（6 套基础主题 + 6 套主题包）。
//!
//! 内置主题的渲染仍走 `Kind` / `Pack` 旧路径，像素不变；这里把它们的当前外观
//! 产出成 `ThemeSpec`，供导出、审计、预览与 agent 当作参考模板，不可原地编辑。

use super::{Kind, Pack, Palette};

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
    /// 该预设当前的渲染调色板（与内置主题实际使用的完全相同）。
    pub fn palette(self) -> Palette {
        let base = self.kind.palette();
        if self.pack == Pack::None {
            base
        } else {
            base.with_pack(self.pack)
        }
    }

    /// 当前模式（内置主题固定亮/暗）。
    pub fn mode(self) -> mt_core::theme::ThemeMode {
        if self.palette().dark {
            mt_core::theme::ThemeMode::Dark
        } else {
            mt_core::theme::ThemeMode::Light
        }
    }

    /// 生成只读的 `ThemeSpec` 模板（只填当前模式槽与当前样式/外壳）。
    pub fn spec(self) -> mt_core::theme::ThemeSpec {
        let p = self.palette();
        let mut spec = p.to_theme_spec(self.id, self.name);
        spec.author = "MyTranscript".into();
        spec
    }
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
    use mt_core::theme::ThemeMode;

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
        for p in &presets {
            assert!(is_builtin_preset_id(p.id));
            let spec = p.spec();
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
        use mt_core::theme::Color;
        for p in builtin_presets() {
            let palette = p.palette();
            let resolved = p.spec().resolve(p.mode()).unwrap();
            let tokens = palette.to_theme_tokens();
            let parse = |v: &Option<String>| Color::parse(v.as_deref().unwrap()).unwrap();
            assert_eq!(parse(&tokens.bg), resolved.tokens.bg, "{} bg 不一致", p.id);
            assert_eq!(
                parse(&tokens.panel),
                resolved.tokens.panel,
                "{} panel 不一致",
                p.id
            );
            assert_eq!(
                parse(&tokens.ink),
                resolved.tokens.ink,
                "{} ink 不一致",
                p.id
            );
            assert_eq!(
                parse(&tokens.accent),
                resolved.tokens.accent,
                "{} accent 不一致",
                p.id
            );
            assert_eq!(
                parse(&tokens.nav),
                resolved.tokens.nav,
                "{} nav 不一致",
                p.id
            );
            assert_eq!(
                parse(&tokens.on_accent),
                resolved.tokens.on_accent,
                "{} on_accent 不一致",
                p.id
            );
            assert_eq!(resolved.dark, palette.dark, "{} 明暗标记不一致", p.id);
            assert_eq!(resolved.style.serif, palette.serif, "{} serif 不一致", p.id);
            assert_eq!(resolved.style.sharp, palette.sharp, "{} sharp 不一致", p.id);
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
        }
    }
}
