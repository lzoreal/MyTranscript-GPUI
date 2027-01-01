use super::*;
use serde_json::Value;

fn minimal_spec() -> ThemeSpec {
    let mut spec = ThemeSpec::new("morning-paper", "晨间纸张");
    spec.light = Some(ThemeTokens {
        bg: Some("#f6f3ec".into()),
        panel: Some("#fffdf8".into()),
        ink: Some("#1c1a16".into()),
        accent: Some("#7a4b12".into()),
        ..Default::default()
    });
    spec
}

fn full_tokens() -> ThemeTokens {
    ThemeTokens {
        bg: Some("#f5f6fb".into()),
        panel: Some("#ffffff".into()),
        panel2: Some("#f8f9fd".into()),
        ink: Some("#17213b".into()),
        soft: Some("#4b5770".into()),
        muted: Some("#55617a".into()),
        dim: Some("#636f89".into()),
        bright: Some("#0d1730".into()),
        line: Some("#dfe4ef".into()),
        line2: Some("#e9edf5".into()),
        accent: Some("#6558ee".into()),
        accent2: Some("#887bff".into()),
        accent_ink: Some("#6558ee".into()),
        on_accent: Some("#ffffff".into()),
        track: Some("#dce1ec".into()),
        coverbg: Some("#e8ecf5".into()),
        nav: Some("#11172b".into()),
        nav2: Some("#1b2440".into()),
        nav_in: Some("#ffffff".into()),
        nav_muted: Some("#aab4d0".into()),
        nav_line: Some("#ffffff1f".into()),
    }
}

#[test]
fn hex_shapes_and_roundtrip() {
    assert_eq!(Color::parse("#abc").unwrap().to_hex(), "#aabbcc");
    assert_eq!(Color::parse("#112233").unwrap().rgba_u32(), 0x1122_33ff);
    assert_eq!(Color::parse("#11223344").unwrap().to_hex(), "#11223344");
    assert_eq!(Color::parse("#f5f6fb").unwrap().rgba_u32(), 0xf5f6_fbff);
    for bad in ["112233", "#12", "#1234567", "#gggggg", "#你好", ""] {
        assert!(Color::parse(bad).is_err(), "应当拒绝 {bad}");
    }
}

#[test]
fn contrast_and_best_on() {
    let ratio = Color::BLACK.contrast(Color::WHITE);
    assert!((ratio - 21.0).abs() < 1e-6);
    assert_eq!(Color::parse("#ffe066").unwrap().best_on(), Color::BLACK);
    assert_eq!(Color::parse("#1b1b3a").unwrap().best_on(), Color::WHITE);
}

#[test]
fn minimal_theme_derives_every_token() {
    let spec = minimal_spec();
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    let t = &resolved.tokens;
    assert!(!resolved.dark);
    assert_eq!(t.bg.to_hex(), "#f6f3ec");
    // 派生文字层级：soft 靠近 ink，dim 更靠近 bg
    assert!(t.soft.contrast(t.bg) > t.muted.contrast(t.bg));
    assert!(t.muted.contrast(t.bg) > t.dim.contrast(t.bg));
    assert_eq!(t.accent_ink, t.accent);
    assert_eq!(t.accent2, t.accent);
    assert_eq!(t.bright, t.ink);
    assert_eq!(t.on_accent, t.accent.best_on());
    assert_eq!(t.nav, t.panel);
    assert_eq!(t.nav2, t.panel2);
    assert_eq!(t.nav_in, t.ink);
    assert_eq!(t.nav_muted, t.muted);
    assert_eq!(t.nav_line, t.line);
    assert_eq!(t.coverbg, t.panel2);
    assert_eq!(resolved.style.font_ui, "Segoe UI");
    assert_eq!(resolved.style.font_body, "Segoe UI");
    assert_eq!(resolved.style.font_mono, "Consolas");
    assert_eq!(resolved.style.border_width, 1.0);
    assert_eq!(resolved.layout.shell, Shell::Side);
}

#[test]
fn missing_dark_warns_and_falls_back() {
    let spec = minimal_spec();
    let issues = spec.validate();
    assert!(
        issues
            .iter()
            .any(|i| !i.is_error() && i.field == "dark" && i.severity == Severity::Warning)
    );
    let resolved = spec.resolve(ThemeMode::Dark).unwrap();
    assert_eq!(resolved.mode, ThemeMode::Light);
    assert!(!resolved.dark);
    assert_eq!(resolved.tokens.bg.to_hex(), "#f6f3ec");
}

#[test]
fn dark_only_falls_back_for_light() {
    let mut spec = ThemeSpec::new("night", "夜航");
    spec.dark = Some(ThemeTokens {
        bg: Some("#0b1020".into()),
        panel: Some("#121a30".into()),
        ink: Some("#eef2ff".into()),
        accent: Some("#8fe3ff".into()),
        ..Default::default()
    });
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(resolved.mode, ThemeMode::Dark);
    assert!(resolved.dark);
    assert_eq!(resolved.tokens.on_accent, Color::BLACK);
}

#[test]
fn both_modes_missing_is_error() {
    let spec = ThemeSpec::new("empty", "空主题");
    let issues = spec.validate();
    assert!(issues.iter().any(|i| i.is_error() && i.field == "light"));
    assert!(spec.resolve(ThemeMode::Light).is_err());
}

#[test]
fn invalid_color_reports_field_path() {
    let mut spec = minimal_spec();
    spec.light.as_mut().unwrap().bg = Some("blue".into());
    let err = spec.resolve(ThemeMode::Light).unwrap_err();
    assert!(err.issues.iter().any(|i| i.field == "light.bg"));
    assert!(
        spec.validate()
            .iter()
            .any(|i| i.field == "light.bg" && i.is_error())
    );
}

#[test]
fn missing_required_color_is_reported() {
    let mut spec = ThemeSpec::new("sparse", "缺色");
    spec.light = Some(ThemeTokens {
        bg: Some("#ffffff".into()),
        ink: Some("#111111".into()),
        ..Default::default()
    });
    let err = spec.resolve(ThemeMode::Light).unwrap_err();
    let fields: Vec<&str> = err.issues.iter().map(|i| i.field.as_str()).collect();
    assert!(fields.contains(&"light.panel"));
    assert!(fields.contains(&"light.accent"));
}

#[test]
fn id_name_and_schema_validation() {
    for bad in ["", ".hidden", "a..b", "-dash", "中文", &"a".repeat(65)] {
        let mut spec = minimal_spec();
        spec.id = bad.into();
        assert!(
            spec.validate()
                .iter()
                .any(|i| i.field == "id" && i.is_error()),
            "应当拒绝 id {bad:?}"
        );
    }
    for ok in ["a", "morning-paper", "x_1.2"] {
        let mut spec = minimal_spec();
        spec.id = ok.into();
        assert!(spec.is_valid(), "应当接受 id {ok:?}: {:?}", spec.validate());
    }

    let mut spec = minimal_spec();
    spec.name = "   ".into();
    assert!(
        spec.validate()
            .iter()
            .any(|i| i.field == "name" && i.is_error())
    );
    spec.name = "x".repeat(81);
    assert!(
        spec.validate()
            .iter()
            .any(|i| i.field == "name" && i.is_error())
    );

    let mut spec = minimal_spec();
    assert_eq!(spec.schema, 2, "新建主题默认写当前 schema 版本");
    assert!(schema_supported(1) && schema_supported(2) && !schema_supported(3));
    spec.schema = 1;
    assert!(spec.is_valid(), "schema 1 必须继续向后兼容");
    spec.schema = 2;
    assert!(spec.is_valid());
    spec.schema = 3;
    let err = spec.resolve(ThemeMode::Light).unwrap_err();
    assert!(err.issues.iter().any(|i| i.field == "schema"));

    let mut v1_with_v2 = minimal_spec();
    v1_with_v2.schema = 1;
    v1_with_v2.player_style = Some(PlayerStyleSpec::default());
    let issues = v1_with_v2.validate();
    assert!(
        issues
            .iter()
            .any(|i| i.field == "player_style" && i.is_error()),
        "{issues:?}"
    );
    v1_with_v2.player_style = None;
    v1_with_v2.lyric_style = Some(LyricStyleSpec::default());
    let issues = v1_with_v2.validate();
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style" && i.is_error()),
        "{issues:?}"
    );
}

#[test]
fn style_ranges_and_fonts() {
    let mut spec = minimal_spec();
    spec.style.radius = Some(0.0);
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert!(resolved.style.sharp);
    assert_eq!(resolved.style.radius, Some(0.0));

    let mut spec = minimal_spec();
    spec.style.serif = Some(true);
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(resolved.style.font_body, "Georgia");
    assert_eq!(resolved.style.font_title, "Georgia");

    let mut spec = minimal_spec();
    spec.style.border_width = Some(9.0);
    spec.style.blur = Some(-1.0);
    spec.style.font_ui = Some("  ".into());
    spec.style.font_body = Some("A\u{0007}B".into());
    let issues = spec.validate();
    for field in [
        "style.border_width",
        "style.blur",
        "style.font_ui",
        "style.font_body",
    ] {
        assert!(
            issues.iter().any(|i| i.field == field && i.is_error()),
            "缺少 {field} 错误: {issues:?}"
        );
    }
    assert!(spec.resolve(ThemeMode::Light).is_err());
}

#[test]
fn contrast_warnings_do_not_block_resolution() {
    let mut spec = minimal_spec();
    spec.light = Some(ThemeTokens {
        bg: Some("#808080".into()),
        panel: Some("#808080".into()),
        ink: Some("#8a8a8a".into()),
        accent: Some("#828282".into()),
        ..Default::default()
    });
    let issues = spec.validate();
    assert!(
        issues
            .iter()
            .any(|i| !i.is_error() && i.field == "light.ink")
    );
    assert!(spec.resolve(ThemeMode::Light).is_ok());
}

#[test]
fn unknown_fields_are_rejected() {
    let text = r##"{
        "id": "x",
        "name": "X",
        "light": { "bg": "#fff", "panel": "#fff", "ink": "#000", "accent": "#f00", "glow": "#fff" }
    }"##;
    let err = ThemeSpec::parse(text).unwrap_err();
    assert!(err.to_string().contains("glow"));

    let text = r##"{"id":"x","name":"X","light":{"bg":"#fff","panel":"#fff","ink":"#000","accent":"#f00"},"extra":1}"##;
    assert!(ThemeSpec::parse(text).is_err());
}

#[test]
fn legacy_css_parses_and_overlays() {
    let css = ":root{\n  --accent:#8fb3ff;\n  --surface-1:#141821;\n  --bg: not-a-color;\n  --nav: #102030;\n}";
    let pairs = parse_legacy_css(css);
    assert_eq!(
        pairs,
        vec![
            ("accent".to_string(), "#8fb3ff".to_string()),
            ("bg".to_string(), "not-a-color".to_string()),
            ("nav".to_string(), "#102030".to_string()),
        ]
    );

    let mut tokens = full_tokens();
    let n = tokens.overlay_legacy_css(css);
    assert_eq!(n, 2);
    assert_eq!(tokens.accent.as_deref(), Some("#8fb3ff"));
    assert_eq!(tokens.nav.as_deref(), Some("#102030"));
    assert_eq!(tokens.bg.as_deref(), Some("#f5f6fb"));

    let spec = ThemeSpec::from_legacy("legacy-1", "旧主题", full_tokens(), full_tokens(), css);
    let light = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(light.tokens.accent_ink, light.tokens.accent);
    assert_eq!(light.tokens.accent.to_hex(), "#8fb3ff");
    let dark = spec.resolve(ThemeMode::Dark).unwrap();
    assert_eq!(dark.tokens.nav.to_hex(), "#102030");
}

#[test]
fn json_schema_covers_every_field() {
    let schema = json_schema();
    assert_eq!(
        schema["properties"]["schema"]["enum"],
        serde_json::json!([1, 2])
    );
    assert_eq!(
        schema["$id"],
        "https://mytranscript.local/schemas/theme-v2.json"
    );
    assert_eq!(
        schema["$defs"]["tokens"]["properties"]
            .as_object()
            .unwrap()
            .len(),
        COLOR_FIELDS.len()
    );
    assert_eq!(
        schema["$defs"]["tokens"]["required"],
        serde_json::json!(REQUIRED_FIELDS)
    );

    let mut spec = ThemeSpec::new("full", "完整");
    spec.author = "tester".into();
    spec.readonly = true;
    spec.light = Some(full_tokens());
    spec.dark = Some(full_tokens());
    spec.style = ThemeStyle {
        radius: Some(12.0),
        card_radius: Some(16.0),
        border_width: Some(1.0),
        shadow: Some(1.0),
        blur: Some(8.0),
        serif: Some(true),
        sharp: Some(false),
        font_ui: Some("Segoe UI".into()),
        font_body: Some("Georgia".into()),
        font_mono: Some("Consolas".into()),
        font_title: Some("Georgia".into()),
        card_background: Some(NineSlice {
            asset: "card".into(),
            slice: 16.0,
            tile: false,
            opacity: 1.0,
        }),
    };
    spec.assets = vec![
        ThemeAsset {
            id: "card".into(),
            kind: AssetKind::Image,
            path: "cards/card.png".into(),
            sha256: None,
            bytes: Some(1024),
        },
        ThemeAsset {
            id: "body-font".into(),
            kind: AssetKind::Font,
            path: "fonts/body.ttf".into(),
            sha256: Some("a".repeat(64)),
            bytes: None,
        },
    ];
    spec.background = ThemeBackground {
        light: Some(BackgroundLayer {
            asset: "card".into(),
            fit: BackgroundFit::Cover,
            opacity: 1.0,
            blur: 4.0,
            dim: 0.2,
        }),
        dark: None,
    };
    spec.effects = ThemeEffects {
        background: EffectKind::Glow,
        intensity: 0.6,
        cover_glow: true,
    };
    let mut recipes = ThemeRecipes::new();
    recipes.insert(
        "card".into(),
        Recipe {
            surface: Some(SurfaceRole::Panel),
            border: Some(SurfaceRole::Panel2),
            text: Some(SurfaceRole::Accent2),
            radius: Some(12.0),
            border_width: Some(1.0),
            shadow: Some(0.5),
            blur: Some(4.0),
            padding: Some(12.0),
            font: Some(FontRole::Body),
        },
    );
    spec.recipes = recipes;
    spec.player_style = Some(PlayerStyleSpec {
        archetype: PlayerStyleArchetype::Vinyl,
        cover: PlayerCoverStyle::Disc,
        controls: vec![
            PlayerControl::Prev,
            PlayerControl::Play,
            PlayerControl::Next,
        ],
        progress: PlayerProgressStyle::Waveform,
        palette: PlayerPaletteMode::Cover,
        background: PlayerBackgroundMode::Asset,
        background_asset: Some("card".into()),
    });
    spec.lyric_style = Some(LyricStyleSpec {
        layout: LyricLayout::Focus,
        align: LyricAlign::Center,
        font_asset: Some("body-font".into()),
        highlight: LyricHighlight::WordSweep,
        effect: LyricEffect::Snow,
        effect_intensity: 0.6,
        sizes: LyricSizes {
            current: 1.2,
            other: 1.0,
        },
    });
    let doc = serde_json::to_value(&spec).unwrap();
    let root_keys: Vec<&String> = doc.as_object().unwrap().keys().collect();
    let schema_root: Vec<&String> = schema["properties"].as_object().unwrap().keys().collect();
    assert_eq!(sorted(root_keys), sorted(schema_root));
    // 扩展字段的枚举值都在 schema 里
    for (prop, values) in [
        (
            "asset.kind",
            AssetKind::ALL.iter().map(|v| v.key()).collect::<Vec<_>>(),
        ),
        (
            "background_layer.fit",
            BackgroundFit::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "effects.background",
            EffectKind::ALL.iter().map(|v| v.key()).collect::<Vec<_>>(),
        ),
    ] {
        let wire = match prop {
            "asset.kind" => schema["$defs"]["asset"]["properties"]["kind"]["enum"].clone(),
            "background_layer.fit" => {
                schema["$defs"]["background_layer"]["properties"]["fit"]["enum"].clone()
            }
            _ => schema["$defs"]["effects"]["properties"]["background"]["enum"].clone(),
        };
        assert_eq!(wire, serde_json::json!(values), "schema 枚举不一致：{prop}");
    }
    assert_eq!(
        schema["$defs"]["recipe"]["properties"]["surface"]["enum"],
        serde_json::json!(SurfaceRole::ALL.iter().map(|v| v.key()).collect::<Vec<_>>())
    );
    assert_eq!(
        schema["$defs"]["recipe"]["properties"]["font"]["enum"],
        serde_json::json!(FontRole::ALL.iter().map(|v| v.key()).collect::<Vec<_>>())
    );
    assert_eq!(
        schema["properties"]["recipes"]["propertyNames"]["enum"],
        serde_json::json!(RECIPE_SLOTS)
    );
    for part in ["light", "dark"] {
        let keys: Vec<&String> = doc[part].as_object().unwrap().keys().collect();
        assert_eq!(
            sorted(keys),
            sorted(
                schema["$defs"]["tokens"]["properties"]
                    .as_object()
                    .unwrap()
                    .keys()
                    .collect()
            )
        );
    }
    let style_keys: Vec<&String> = doc["style"].as_object().unwrap().keys().collect();
    assert_eq!(
        sorted(style_keys),
        sorted(
            schema["$defs"]["style"]["properties"]
                .as_object()
                .unwrap()
                .keys()
                .collect()
        )
    );
    let layout_keys: Vec<&String> = doc["layout"].as_object().unwrap().keys().collect();
    assert_eq!(
        sorted(layout_keys),
        sorted(
            schema["$defs"]["layout"]["properties"]
                .as_object()
                .unwrap()
                .keys()
                .collect()
        )
    );
    // Shell 的 serde 形态必须都在 schema 枚举里
    for shell in [Shell::Side, Shell::Top] {
        let wire = serde_json::to_value(shell).unwrap();
        let allowed = schema["$defs"]["layout"]["properties"]["shell"]["enum"]
            .as_array()
            .unwrap();
        assert!(allowed.contains(&wire), "schema 缺少 shell {wire}");
    }
    for (prop, values) in [
        (
            "home",
            HomeArchetype::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "library",
            LibraryArchetype::ALL.iter().map(|v| v.key()).collect(),
        ),
        (
            "player",
            PlayerArchetype::ALL.iter().map(|v| v.key()).collect(),
        ),
        (
            "transcript",
            TranscriptArchetype::ALL.iter().map(|v| v.key()).collect(),
        ),
        (
            "settings",
            SettingsArchetype::ALL.iter().map(|v| v.key()).collect(),
        ),
    ] {
        let allowed = schema["$defs"]["layout"]["properties"][prop]["enum"]
            .as_array()
            .unwrap();
        assert_eq!(allowed.len(), values.len(), "schema {prop} 枚举数量不符");
        for v in values {
            assert!(allowed.iter().any(|x| x == v), "schema {prop} 缺少 {v}");
        }
    }
    for (prop, values) in [
        (
            "archetype",
            PlayerStyleArchetype::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "cover",
            PlayerCoverStyle::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "progress",
            PlayerProgressStyle::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "palette",
            PlayerPaletteMode::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "background",
            PlayerBackgroundMode::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
    ] {
        assert_eq!(
            schema["$defs"]["player_style"]["properties"][prop]["enum"],
            serde_json::json!(values),
            "player_style.{prop} 枚举不一致"
        );
    }
    assert_eq!(
        schema["$defs"]["player_style"]["properties"]["controls"]["items"]["enum"],
        serde_json::json!(
            PlayerControl::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>()
        )
    );
    for (prop, values) in [
        (
            "layout",
            LyricLayout::ALL.iter().map(|v| v.key()).collect::<Vec<_>>(),
        ),
        (
            "align",
            LyricAlign::ALL.iter().map(|v| v.key()).collect::<Vec<_>>(),
        ),
        (
            "highlight",
            LyricHighlight::ALL
                .iter()
                .map(|v| v.key())
                .collect::<Vec<_>>(),
        ),
        (
            "effect",
            LyricEffect::ALL.iter().map(|v| v.key()).collect::<Vec<_>>(),
        ),
    ] {
        assert_eq!(
            schema["$defs"]["lyric_style"]["properties"][prop]["enum"],
            serde_json::json!(values),
            "lyric_style.{prop} 枚举不一致"
        );
    }
    for part in ["player_style", "lyric_style"] {
        let serde_keys: Vec<&String> = doc[part].as_object().unwrap().keys().collect();
        let schema_keys: Vec<&String> = schema["$defs"][part]["properties"]
            .as_object()
            .unwrap()
            .keys()
            .collect();
        assert_eq!(
            sorted(serde_keys),
            sorted(schema_keys),
            "{part} 字段与 schema 不一致"
        );
    }
}

#[test]
fn schema_v2_player_and_lyric_styles_parse_resolve_and_keep_v1_unchanged() {
    let v2 = r##"{
        "schema": 2,
        "id": "cover-player",
        "name": "封面播放器",
        "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
        "assets": [
            { "id": "bg", "kind": "image", "path": "bg.png" },
            { "id": "lyric-font", "kind": "font", "path": "fonts/lyric.ttf" }
        ],
        "player_style": {
            "archetype": "vinyl",
            "cover": "disc",
            "controls": ["prev", "play", "next", "like"],
            "progress": "waveform",
            "palette": "cover",
            "background": "asset",
            "background_asset": "bg"
        },
        "lyric_style": {
            "layout": "focus",
            "align": "center",
            "font_asset": "lyric-font",
            "highlight": "word_sweep",
            "effect": "snow",
            "effect_intensity": 0.6,
            "sizes": { "current": 1.2, "other": 0.95 }
        }
    }"##;
    let spec = ThemeSpec::parse(v2).unwrap();
    assert!(spec.is_valid(), "{:?}", spec.validate());
    let player = spec.player_style.as_ref().unwrap();
    assert_eq!(player.archetype, PlayerStyleArchetype::Vinyl);
    assert_eq!(player.cover, PlayerCoverStyle::Disc);
    assert_eq!(player.controls.len(), 4);
    assert_eq!(player.progress, PlayerProgressStyle::Waveform);
    assert_eq!(player.palette, PlayerPaletteMode::Cover);
    assert_eq!(player.background, PlayerBackgroundMode::Asset);
    assert_eq!(player.background_asset.as_deref(), Some("bg"));
    let lyric = spec.lyric_style.as_ref().unwrap();
    assert_eq!(lyric.layout, LyricLayout::Focus);
    assert_eq!(lyric.font_asset.as_deref(), Some("lyric-font"));
    assert_eq!(lyric.highlight, LyricHighlight::WordSweep);
    assert_eq!(lyric.effect, LyricEffect::Snow);
    assert_eq!(lyric.sizes.other, 0.95);

    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(resolved.player_style.as_ref(), spec.player_style.as_ref());
    assert_eq!(resolved.lyric_style.as_ref(), spec.lyric_style.as_ref());
    let doc = serde_json::to_value(&resolved).unwrap();
    assert_eq!(doc["player_style"]["archetype"], "vinyl");
    assert_eq!(doc["lyric_style"]["highlight"], "word_sweep");
    assert_eq!(
        doc["lyric_style"]["sizes"]["current"].as_f64().unwrap() as f32,
        1.2
    );

    // 往返：序列化再解析保留 v2 字段。
    let roundtrip = ThemeSpec::parse(&spec.to_json()).unwrap();
    assert_eq!(roundtrip.player_style, spec.player_style);
    assert_eq!(roundtrip.lyric_style, spec.lyric_style);

    // schema 1 主题解析结果不得凭空出现 v2 字段，保持旧端/旧基线 JSON 形状。
    let v1 = minimal_spec();
    assert_eq!(v1.schema, 2);
    let mut v1_spec = ThemeSpec::parse(
        r##"{
            "schema": 1, "id": "old", "name": "Old",
            "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" }
        }"##,
    )
    .unwrap();
    v1_spec.schema = 1;
    let resolved = v1_spec.resolve(ThemeMode::Light).unwrap();
    let doc = serde_json::to_value(&resolved).unwrap();
    assert!(doc.get("player_style").is_none());
    assert!(doc.get("lyric_style").is_none());
    assert!(v1_spec.is_valid());
}

#[test]
fn schema_v2_local_style_validation_reports_field_paths() {
    let base = r##"{
        "schema": 2, "id": "styles", "name": "Styles",
        "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
        "assets": [
            { "id": "bg", "kind": "image", "path": "bg.png" },
            { "id": "lyric-font", "kind": "font", "path": "fonts/lyric.ttf" }
        ],
        "player_style": {},
        "lyric_style": {}
    }"##;
    let spec = ThemeSpec::parse(base).unwrap();
    assert!(spec.is_valid(), "空对象按默认值通过：{:?}", spec.validate());
    let player = spec.player_style.as_ref().unwrap();
    assert_eq!(
        player.controls,
        vec![
            PlayerControl::Prev,
            PlayerControl::Play,
            PlayerControl::Next
        ]
    );
    assert_eq!(player.archetype, PlayerStyleArchetype::Cover);

    let bad_player = r##"{
        "schema": 2, "id": "bad-player", "name": "Bad",
        "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
        "assets": [{ "id": "lyric-font", "kind": "font", "path": "fonts/lyric.ttf" }],
        "player_style": {
            "controls": ["prev", "prev", "next"],
            "background": "asset",
            "background_asset": "lyric-font"
        }
    }"##;
    let issues = ThemeSpec::parse(bad_player).unwrap().validate();
    assert!(
        issues
            .iter()
            .any(|i| i.field == "player_style.controls" && i.message.contains("重复")),
        "{issues:?}"
    );
    assert!(
        issues
            .iter()
            .any(|i| i.field == "player_style.controls" && i.message.contains("play")),
        "{issues:?}"
    );
    assert!(
        issues
            .iter()
            .any(|i| i.field == "player_style.background_asset" && i.message.contains("图片资源")),
        "{issues:?}"
    );

    let bad_lyric = r##"{
        "schema": 2, "id": "bad-lyric", "name": "Bad",
        "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
        "assets": [{ "id": "bg", "kind": "image", "path": "bg.png" }],
        "lyric_style": {
            "font_asset": "bg",
            "effect": "snow",
            "effect_intensity": 0,
            "sizes": { "current": 3.0, "other": 0.1 }
        }
    }"##;
    let check = ThemeSpec::parse(bad_lyric).unwrap();
    let issues = check.validate();
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style.font_asset" && i.message.contains("字体资源")),
        "{issues:?}"
    );
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style.effect_intensity" && !i.is_error()),
        "{issues:?}"
    );
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style.sizes.current" && i.is_error()),
        "{issues:?}"
    );
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style.sizes.other" && i.is_error()),
        "{issues:?}"
    );

    let bad_range = r##"{
        "schema": 2, "id": "bad-range", "name": "Bad",
        "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
        "lyric_style": { "effect_intensity": 2.0 }
    }"##;
    let issues = ThemeSpec::parse(bad_range).unwrap().validate();
    assert!(
        issues
            .iter()
            .any(|i| i.field == "lyric_style.effect_intensity" && i.is_error()),
        "{issues:?}"
    );

    // 未知字段/未知枚举值被 serde 拒绝。
    assert!(ThemeSpec::parse(
        r##"{"schema":2,"id":"x","name":"X","light":{"bg":"#fff","panel":"#fff","ink":"#000","accent":"#00f"},"player_style":{"unknown":1}}"##
    ).is_err());
    assert!(ThemeSpec::parse(
        r##"{"schema":2,"id":"x","name":"X","light":{"bg":"#fff","panel":"#fff","ink":"#000","accent":"#00f"},"player_style":{"archetype":"hologram"}}"##
    ).is_err());
    assert!(ThemeSpec::parse(
        r##"{"schema":2,"id":"x","name":"X","light":{"bg":"#fff","panel":"#fff","ink":"#000","accent":"#00f"},"lyric_style":{"highlight":"slide"}}"##
    ).is_err());
}

#[test]
fn layout_archetypes_and_modules_roundtrip_and_validate() {
    let mut spec = minimal_spec();
    spec.layout.home = HomeArchetype::Editorial;
    spec.layout.library = LibraryArchetype::List;
    spec.layout.player = PlayerArchetype::Stage;
    spec.layout.transcript = TranscriptArchetype::Focus;
    spec.layout.settings = SettingsArchetype::Tabs;
    spec.layout.home_modules = vec![HomeModule::Hero, HomeModule::Continue, HomeModule::Latest];
    spec.layout.library_modules = vec![LibraryModule::Search, LibraryModule::Shows];
    assert!(spec.is_valid(), "{:?}", spec.validate());
    let text = spec.to_json();
    let back = ThemeSpec::parse(&text).unwrap();
    assert_eq!(back.layout, spec.layout);
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(resolved.layout.player, PlayerArchetype::Stage);
    assert_eq!(resolved.layout.home_modules.len(), 3);

    // 未知枚举值拒绝
    let bad = text.replace("\"stage\"", "\"bogus\"");
    assert!(ThemeSpec::parse(&bad).is_err());

    // 重复模块与空模块报错
    spec.layout.home_modules = vec![HomeModule::Hero, HomeModule::Hero];
    assert!(
        spec.validate()
            .iter()
            .any(|i| i.field == "layout.home_modules" && i.is_error())
    );
    spec.layout.home_modules = vec![];
    assert!(
        spec.validate()
            .iter()
            .any(|i| i.field == "layout.home_modules" && i.is_error())
    );

    // 省略字段时使用全量默认顺序
    let plain = ThemeSpec::parse(r##"{"id":"x","name":"X","light":{"bg":"#fff","panel":"#fff","ink":"#000","accent":"#f00"}}"##).unwrap();
    assert_eq!(plain.layout.home_modules, HomeModule::ALL);
    assert_eq!(plain.layout.library_modules, LibraryModule::ALL);
    assert_eq!(plain.layout.home, HomeArchetype::Ledger);
    assert_eq!(plain.layout.settings, SettingsArchetype::Sidebar);
}

#[test]
fn resolved_theme_serializes_colors_as_hex() {
    let value = serde_json::to_value(minimal_spec().resolve(ThemeMode::Light).unwrap()).unwrap();
    assert_eq!(value["tokens"]["bg"], "#f6f3ec");
    assert_eq!(value["tokens"]["on_accent"], "#ffffff");
    assert_eq!(value["dark"], false);
    assert_eq!(value["style"]["font_ui"], "Segoe UI");
    assert_eq!(value["layout"]["shell"], "side");
}

#[test]
fn spec_roundtrips_through_json() {
    let mut spec = minimal_spec();
    spec.dark = Some(ThemeTokens {
        bg: Some("#0b1020".into()),
        panel: Some("#121a30".into()),
        ink: Some("#eef2ff".into()),
        accent: Some("#8fe3ff".into()),
        ..Default::default()
    });
    spec.style.serif = Some(true);
    spec.layout.shell = Shell::Top;
    let text = spec.to_json();
    let back = ThemeSpec::parse(&text).unwrap();
    assert_eq!(back.id, spec.id);
    assert_eq!(back.dark, spec.dark);
    assert_eq!(back.style.serif, Some(true));
    assert_eq!(back.layout.shell, Shell::Top);
    let value: Value = serde_json::from_str(&text).unwrap();
    assert_eq!(value["light"]["bg"], "#f6f3ec");
}

fn sorted(mut v: Vec<&String>) -> Vec<&String> {
    v.sort();
    v
}

#[test]
fn color_from_rgba_u32_is_inverse() {
    for v in [0x0000_00ff, 0xf5f6_fbff, 0xffffff1f, 0x1234_5678] {
        assert_eq!(Color::from_rgba_u32(v).rgba_u32(), v);
    }
}

#[test]
fn library_crud_id_generation_and_activation() {
    let mut lib = ThemeLibrary::default();
    let id = lib.unique_id("晨间 纸张!");
    assert_eq!(id, "theme");
    let mut a = minimal_spec();
    a.id = "morning-paper".into();
    lib.upsert(a.clone());
    assert_eq!(lib.unique_id("Morning Paper"), "morning-paper-2");
    assert_eq!(lib.unique_id("!!!"), "theme");

    assert!(lib.activate("morning-paper", ThemeMode::Dark));
    assert!(!lib.activate("missing", ThemeMode::Light));
    assert_eq!(lib.active_spec().unwrap().id, "morning-paper");
    let resolved = lib.active_resolved().unwrap().unwrap();
    assert_eq!(resolved.mode, ThemeMode::Light, "只有 light 时回退到 light");

    // 覆盖同 id 不增加数量
    let mut b = a.clone();
    b.name = "改名".into();
    lib.upsert(b);
    assert_eq!(lib.themes.len(), 1);
    assert_eq!(lib.get("morning-paper").unwrap().name, "改名");

    assert!(lib.remove("morning-paper"));
    assert!(lib.active.is_empty());
    assert!(lib.active_resolved().is_none());
    assert!(lib.validate_all().iter().all(|i| !i.is_error()));
}

#[test]
fn library_validate_all_and_serde_roundtrip() {
    let mut lib = ThemeLibrary::default();
    let mut a = minimal_spec();
    a.light.as_mut().unwrap().bg = Some("nope".into());
    lib.upsert(a);
    lib.active = "ghost".into();
    let issues = lib.validate_all();
    assert!(issues.iter().any(|i| i.field == "morning-paper:light.bg"));
    assert!(issues.iter().any(|i| i.field == "active"));

    let mut good = ThemeLibrary::default();
    let mut spec = minimal_spec();
    spec.id = "paper".into();
    good.upsert(spec);
    good.activate("paper", ThemeMode::Dark);
    let text = serde_json::to_string(&good).unwrap();
    let back: ThemeLibrary = serde_json::from_str(&text).unwrap();
    assert_eq!(back, good);
}
fn extras_spec() -> ThemeSpec {
    let mut spec = minimal_spec();
    spec.assets = vec![
        ThemeAsset {
            id: "hero-bg".into(),
            kind: AssetKind::Image,
            path: "backgrounds/hero.jpg".into(),
            sha256: None,
            bytes: None,
        },
        ThemeAsset {
            id: "font-body".into(),
            kind: AssetKind::Font,
            path: "fonts/body.ttf".into(),
            sha256: None,
            bytes: None,
        },
    ];
    spec.background = ThemeBackground {
        light: Some(BackgroundLayer {
            asset: "hero-bg".into(),
            fit: BackgroundFit::Cover,
            opacity: 0.9,
            blur: 2.0,
            dim: 0.1,
        }),
        dark: None,
    };
    spec.style.card_background = Some(NineSlice {
        asset: "hero-bg".into(),
        slice: 24.0,
        tile: true,
        opacity: 0.8,
    });
    spec.effects = ThemeEffects {
        background: EffectKind::Ripple,
        intensity: 0.4,
        cover_glow: true,
    };
    spec.recipes.insert(
        "card".into(),
        Recipe {
            surface: Some(SurfaceRole::Panel),
            radius: Some(14.0),
            border_width: Some(1.5),
            shadow: Some(0.5),
            blur: Some(6.0),
            padding: Some(10.0),
            border: Some(SurfaceRole::Panel2),
            text: Some(SurfaceRole::Accent),
            font: Some(FontRole::Body),
        },
    );
    spec
}

#[test]
fn extras_validate_resolve_and_roundtrip() {
    let spec = extras_spec();
    assert!(
        !spec.validate().iter().any(Issue::is_error),
        "{:?}",
        spec.validate()
    );
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert_eq!(resolved.assets.len(), 2);
    assert_eq!(resolved.background.light.as_ref().unwrap().asset, "hero-bg");
    assert_eq!(resolved.card_background.as_ref().unwrap().slice, 24.0);
    assert_eq!(resolved.effects.background, EffectKind::Ripple);
    assert_eq!(resolved.recipes.get("card").unwrap().padding, Some(10.0));
    let json = spec.to_json();
    let back = ThemeSpec::parse(&json).unwrap();
    assert_eq!(back.assets, spec.assets);
    assert_eq!(back.background, spec.background);
    assert_eq!(back.style.card_background, spec.style.card_background);
    assert_eq!(back.effects, spec.effects);
    assert_eq!(back.recipes, spec.recipes);
    // 缺省时序列化不写出空扩展字段，旧主题 JSON 保持精简
    let plain = minimal_spec().to_json();
    let plain_v: Value = serde_json::from_str(&plain).unwrap();
    let plain_obj = plain_v.as_object().unwrap();
    assert!(!plain_obj.contains_key("assets"));
    assert!(!plain_obj.contains_key("background"));
    assert!(!plain_obj.contains_key("recipes"));
    assert!(
        !plain_v["style"]
            .as_object()
            .unwrap()
            .contains_key("card_background")
    );
    assert!(plain_obj.contains_key("effects"));
}

#[test]
fn extras_reject_bad_refs_paths_and_recipes() {
    let mut spec = extras_spec();
    spec.assets[0].path = "../escape.png".into();
    spec.assets[1].id = "hero-bg".into(); // 重复 id
    spec.background.dark = Some(BackgroundLayer {
        asset: "font-body".into(), // 字体不能当背景图
        fit: BackgroundFit::Tile,
        opacity: 1.5,
        blur: -1.0,
        dim: 2.0,
    });
    spec.style.card_background.as_mut().unwrap().slice = 0.0;
    spec.style.card_background.as_mut().unwrap().asset = "missing".into();
    spec.effects.intensity = 3.0;
    spec.recipes.insert(
        "unknown-slot".into(),
        Recipe {
            radius: Some(200.0),
            ..Default::default()
        },
    );
    let issues = spec.validate();
    let errors: Vec<&Issue> = issues.iter().filter(|i| i.is_error()).collect();
    let fields: Vec<&str> = errors.iter().map(|i| i.field.as_str()).collect();
    assert!(fields.contains(&"assets[0].path"));
    assert!(fields.iter().any(|f| f.ends_with(".id")));
    assert!(fields.contains(&"background.dark.asset"));
    assert!(fields.contains(&"background.dark.opacity"));
    assert!(fields.contains(&"background.dark.blur"));
    assert!(fields.contains(&"background.dark.dim"));
    assert!(fields.contains(&"style.card_background.asset"));
    assert!(fields.contains(&"style.card_background.slice"));
    assert!(fields.contains(&"effects.intensity"));
    assert!(fields.contains(&"recipes.unknown-slot"));
    assert!(fields.contains(&"recipes.unknown-slot.radius"));
}

#[test]
fn asset_path_and_hash_rules() {
    let mut spec = extras_spec();
    spec.assets[0].path = "/abs/hero.png".into();
    spec.assets[0].sha256 = Some("xyz".into());
    spec.assets[1].path = "fonts\\\\bad.ttf".into();
    let issues = spec.validate();
    let fields: Vec<&str> = issues
        .iter()
        .filter(|i| i.is_error())
        .map(|i| i.field.as_str())
        .collect();
    assert!(fields.contains(&"assets[0].path"));
    assert!(fields.contains(&"assets[0].sha256"));
    assert!(fields.contains(&"assets[1].path"));
}

#[test]
fn fix_contrast_clears_all_contrast_warnings() {
    let mut spec = ThemeSpec::new("low-contrast", "Low");
    let light = ThemeTokens {
        bg: Some("#ffffff".into()),
        panel: Some("#ffffff".into()),
        ink: Some("#d0d0d0".into()),
        muted: Some("#e0e0e0".into()),
        accent: Some("#f0f0f0".into()),
        on_accent: Some("#ffffff".into()),
        ..Default::default()
    };
    spec.light = Some(light);
    let before = spec.validate();
    assert!(before.iter().any(|i| i.message.contains("对比度")));
    let fixes = spec.fix_contrast();
    assert!(fixes.iter().any(|f| f.field == "ink"));
    let after = spec.validate();
    assert!(!after.iter().any(|i| i.message.contains("对比度")));
    let resolved = spec.resolve(ThemeMode::Light).unwrap();
    assert!(resolved.tokens.ink.contrast(resolved.tokens.bg) >= 4.5);
    assert!(resolved.tokens.accent.contrast(resolved.tokens.bg) >= 3.0);
    assert!(resolved.tokens.on_accent.contrast(resolved.tokens.accent) >= 3.0);
    // 已达标主题不产生修改
    assert!(spec.fix_contrast().is_empty());
}

#[test]
fn library_bindings_mix_and_schedule() {
    let mut lib = ThemeLibrary::default();
    let mut a = ThemeSpec::new("base", "Base");
    let ta = ThemeTokens {
        bg: Some("#fafafa".into()),
        panel: Some("#ffffff".into()),
        ink: Some("#111111".into()),
        accent: Some("#112233".into()),
        ..Default::default()
    };
    a.light = Some(ta);
    let mut b = ThemeSpec::new("overlay", "Overlay");
    let tb = ThemeTokens {
        bg: Some("#101010".into()),
        panel: Some("#202020".into()),
        ink: Some("#f0f0f0".into()),
        accent: Some("#ff8800".into()),
        ..Default::default()
    };
    b.light = Some(tb);
    lib.upsert(a);
    lib.upsert(b);
    // 节目绑定
    assert!(lib.bind_show("show-1", "base"));
    assert_eq!(lib.binding_for_show("show-1"), Some("base"));
    assert_eq!(lib.spec_for_show("show-1").unwrap().id, "base");
    assert!(!lib.bind_show("show-1", "missing"));
    assert!(lib.bind_show("show-1", ""));
    assert!(lib.binding_for_show("show-1").is_none());
    // 混搭：overlay 提供颜色令牌，base 保留其余
    assert!(lib.set_mix("base", "overlay"));
    let mixed = lib.mixed_spec("base").unwrap();
    assert_eq!(mixed.light.unwrap().accent.as_deref(), Some("#ff8800"));
    let resolved = lib.resolved_for("base", ThemeMode::Light).unwrap().unwrap();
    assert_eq!(resolved.tokens.accent.to_hex(), "#ff8800");
    assert!(!lib.set_mix("base", "missing"));
    // 删除主题会清理绑定与混搭
    lib.bind_show("show-2", "overlay");
    lib.remove("overlay");
    assert!(lib.mix.is_none());
    assert!(lib.bindings.is_empty());
    // 定时 / 每日随机
    let sched = ThemeSchedule {
        light_at: "07:00".into(),
        dark_at: "19:00".into(),
        random: false,
    };
    assert!(sched.validate().is_none());
    assert_eq!(sched.mode_at(6 * 60), ThemeMode::Dark);
    assert_eq!(sched.mode_at(7 * 60), ThemeMode::Light);
    assert_eq!(sched.mode_at(19 * 60), ThemeMode::Dark);
    assert_eq!(sched.mode_at(23 * 60), ThemeMode::Dark);
    let overnight = ThemeSchedule {
        light_at: "22:00".into(),
        dark_at: "06:00".into(),
        random: false,
    };
    assert_eq!(overnight.mode_at(23 * 60), ThemeMode::Light);
    assert_eq!(overnight.mode_at(12 * 60), ThemeMode::Dark);
    assert_eq!(overnight.mode_at(2 * 60), ThemeMode::Light);
    let random = ThemeSchedule {
        light_at: "07:00".into(),
        dark_at: "19:00".into(),
        random: true,
    };
    let d1 = random.mode_for_day(20261230);
    assert_eq!(d1, random.mode_for_day(20261230));
    let bad = ThemeSchedule {
        light_at: "25:00".into(),
        dark_at: "19:00".into(),
        random: false,
    };
    assert!(bad.validate().is_some());
    assert!(lib.set_schedule(bad).is_err());
    assert!(lib.set_schedule(sched).is_ok());
    assert!(lib.validate_all().iter().all(|i| !i.is_error()));
}

#[test]
fn readonly_theme_rejects_overwrite_edit_and_remove() {
    let mut lib = ThemeLibrary::default();
    let mut a = minimal_spec();
    a.id = "locked".into();
    a.readonly = true;
    assert!(lib.upsert(a.clone()));
    assert!(lib.is_readonly("locked"));
    assert!(lib.get_mut("locked").is_none());
    let mut changed = a.clone();
    changed.name = "改名".into();
    assert!(lib.try_upsert(changed.clone()).is_err());
    assert!(!lib.remove("locked"));
    assert_eq!(lib.get("locked").unwrap().name, a.name);
    assert_eq!(lib.themes.len(), 1);

    // 只读主题可以激活与导出，非只读同 id 可正常覆盖与删除。
    assert!(lib.activate("locked", ThemeMode::Light));
    let mut b = minimal_spec();
    b.id = "free".into();
    assert!(lib.upsert(b.clone()));
    let mut b2 = b.clone();
    b2.name = "自由 2".into();
    assert!(lib.upsert(b2));
    assert_eq!(lib.get("free").unwrap().name, "自由 2");
    assert!(lib.remove("free"));
    assert!(!b.readonly);
}

#[test]
fn accessibility_high_contrast_eink_and_font_scale() {
    let mut spec = minimal_spec();
    spec.light = Some(full_tokens());
    spec.background = ThemeBackground {
        light: Some(BackgroundLayer {
            asset: "hero".into(),
            fit: BackgroundFit::Cover,
            opacity: 1.0,
            blur: 4.0,
            dim: 0.0,
        }),
        dark: None,
    };
    spec.style.card_background = Some(NineSlice {
        asset: "hero".into(),
        slice: 16.0,
        tile: false,
        opacity: 1.0,
    });
    spec.assets = vec![ThemeAsset {
        id: "hero".into(),
        kind: AssetKind::Image,
        path: "hero.png".into(),
        sha256: None,
        bytes: None,
    }];
    spec.effects = ThemeEffects {
        background: EffectKind::Glow,
        intensity: 0.7,
        cover_glow: true,
    };

    let base = spec.resolve(ThemeMode::Light).unwrap();
    let unchanged = spec
        .resolve_with_accessibility(ThemeMode::Light, AccessibilityOptions::default())
        .unwrap();
    assert_eq!(base, unchanged);

    let hc = spec
        .resolve_with_accessibility(
            ThemeMode::Light,
            AccessibilityOptions {
                high_contrast: true,
                ..Default::default()
            },
        )
        .unwrap();
    let t = &hc.tokens;
    assert!(t.ink.contrast(t.bg) >= 7.0);
    assert!(t.muted.contrast(t.bg) >= 4.5);
    assert!(t.accent.contrast(t.bg) >= 4.5);
    assert!(t.on_accent.contrast(t.accent) >= 4.5);
    assert!(t.nav_in.contrast(t.nav) >= 7.0);
    // 高对比不改结构/资源。
    assert!(hc.background.light.is_some());
    assert_eq!(hc.effects.background, EffectKind::Glow);

    let ink = spec
        .resolve_with_accessibility(
            ThemeMode::Light,
            AccessibilityOptions {
                eink: true,
                ..Default::default()
            },
        )
        .unwrap();
    let t = &ink.tokens;
    for c in [
        t.bg,
        t.panel,
        t.panel2,
        t.ink,
        t.soft,
        t.muted,
        t.dim,
        t.bright,
        t.line,
        t.line2,
        t.accent,
        t.accent2,
        t.accent_ink,
        t.on_accent,
        t.track,
        t.coverbg,
        t.nav,
        t.nav2,
        t.nav_in,
        t.nav_muted,
        t.nav_line,
    ] {
        assert_eq!((c.r, c.g, c.b), (c.r, c.r, c.r));
    }
    assert!(t.ink.contrast(t.bg) >= 7.0);
    assert!(ink.background.light.is_none());
    assert!(ink.card_background.is_none());
    assert_eq!(ink.effects.background, EffectKind::None);
    assert!(!ink.effects.cover_glow);
    assert_eq!(ink.style.shadow, 0.0);
    assert_eq!(ink.style.blur, 0.0);

    assert_eq!(clamp_font_scale(f32::NAN), 1.0);
    assert_eq!(clamp_font_scale(5.0), FONT_SCALE_MAX);
    assert_eq!(clamp_font_scale(0.1), FONT_SCALE_MIN);
    assert!((scale_px(10.0, 1.25) - 12.5).abs() < 1e-6);
}

#[test]
fn resource_inventory_reports_used_and_unused_declared_assets() {
    let mut lib = ThemeLibrary::default();
    let mut spec = extras_spec();
    spec.assets.push(ThemeAsset {
        id: "unused".into(),
        kind: AssetKind::Image,
        path: "unused.png".into(),
        sha256: None,
        bytes: None,
    });
    lib.upsert(spec.clone());
    let inv = lib.asset_inventory();
    assert_eq!(inv.len(), 3);
    assert_eq!(inv.iter().filter(|u| u.used).count(), 2);
    let unused = lib.unused_declared_assets();
    assert_eq!(unused.len(), 1);
    assert_eq!(unused[0].theme_id, spec.id);
    assert_eq!(unused[0].asset.id, "unused");
}
