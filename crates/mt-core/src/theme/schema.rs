//! 主题 JSON Schema（draft 2020-12）生成：给编辑器与 agent 做补全/校验。

use serde_json::{Value, json};

use super::tokens::{COLOR_FIELDS, REQUIRED_FIELDS};
use super::{
    AssetKind, BackgroundFit, EffectKind, FontRole, HomeArchetype, LibraryArchetype,
    LyricAlign, LyricEffect, LyricHighlight, LyricLayout, MIN_SCHEMA,
    PlayerArchetype, PlayerBackgroundMode, PlayerControl, PlayerCoverStyle, PlayerPaletteMode,
    PlayerProgressStyle, PlayerStyleArchetype, RECIPE_SLOTS, SCHEMA, SettingsArchetype,
    SurfaceRole, TranscriptArchetype,
};

fn color_field() -> Value {
    json!({ "$ref": "#/$defs/color" })
}

fn font_field() -> Value {
    json!({ "type": "string", "minLength": 1, "maxLength": 80 })
}

/// 生成当前版本（兼容 v1 的 v2）的 JSON Schema 文档。
pub fn json_schema() -> Value {
    let mut token_props = serde_json::Map::new();
    for field in COLOR_FIELDS {
        token_props.insert(field.to_string(), color_field());
    }

    // 与 [`Shell`] 的 serde 形态保持一致（新增骨架时同步扩这里，测试会逐项核对）。
    let shell_values = ["side", "top"];
    let home_values: Vec<&str> = HomeArchetype::ALL.iter().map(|v| v.key()).collect();
    let library_values: Vec<&str> = LibraryArchetype::ALL.iter().map(|v| v.key()).collect();
    let player_values: Vec<&str> = PlayerArchetype::ALL.iter().map(|v| v.key()).collect();
    let transcript_values: Vec<&str> = TranscriptArchetype::ALL.iter().map(|v| v.key()).collect();
    let settings_values: Vec<&str> = SettingsArchetype::ALL.iter().map(|v| v.key()).collect();
    let home_modules = ["hero", "search", "continue", "latest", "shows", "picks"];
    let library_modules = ["search", "tabs", "groups", "shows", "episodes"];
    let asset_kinds: Vec<&str> = AssetKind::ALL.iter().map(|v| v.key()).collect();
    let background_fits: Vec<&str> = BackgroundFit::ALL.iter().map(|v| v.key()).collect();
    let effect_kinds: Vec<&str> = EffectKind::ALL.iter().map(|v| v.key()).collect();
    let surface_roles: Vec<&str> = SurfaceRole::ALL.iter().map(|v| v.key()).collect();
    let font_roles: Vec<&str> = FontRole::ALL.iter().map(|v| v.key()).collect();
    let schemas = [MIN_SCHEMA, SCHEMA];
    let player_archetypes: Vec<&str> = PlayerStyleArchetype::ALL.iter().map(|v| v.key()).collect();
    let player_covers: Vec<&str> = PlayerCoverStyle::ALL.iter().map(|v| v.key()).collect();
    let player_controls: Vec<&str> = PlayerControl::ALL.iter().map(|v| v.key()).collect();
    let player_progress: Vec<&str> = PlayerProgressStyle::ALL.iter().map(|v| v.key()).collect();
    let player_palettes: Vec<&str> = PlayerPaletteMode::ALL.iter().map(|v| v.key()).collect();
    let player_backgrounds: Vec<&str> = PlayerBackgroundMode::ALL.iter().map(|v| v.key()).collect();
    let lyric_layouts: Vec<&str> = LyricLayout::ALL.iter().map(|v| v.key()).collect();
    let lyric_aligns: Vec<&str> = LyricAlign::ALL.iter().map(|v| v.key()).collect();
    let lyric_highlights: Vec<&str> = LyricHighlight::ALL.iter().map(|v| v.key()).collect();
    let lyric_effects: Vec<&str> = LyricEffect::ALL.iter().map(|v| v.key()).collect();

    json!({
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "$id": "https://mytranscript.local/schemas/theme-v2.json",
        "title": "MyTranscript Theme",
        "description": "Declarative theme spec: tokens, style and shell archetype.",
        "type": "object",
        "additionalProperties": false,
        "required": ["id", "name"],
        "properties": {
            "schema": { "type": "integer", "enum": schemas },
            "id": {
                "type": "string",
                "minLength": 1,
                "maxLength": 64,
                "pattern": "^[A-Za-z0-9][A-Za-z0-9_.-]*$"
            },
            "name": { "type": "string", "minLength": 1, "maxLength": 80 },
            "author": { "type": "string", "maxLength": 80 },
            "readonly": { "type": "boolean" },
            "light": { "$ref": "#/$defs/tokens" },
            "dark": { "$ref": "#/$defs/tokens" },
            "style": { "$ref": "#/$defs/style" },
            "layout": { "$ref": "#/$defs/layout" },
            "assets": {
                "type": "array",
                "items": { "$ref": "#/$defs/asset" }
            },
            "background": { "$ref": "#/$defs/background" },
            "effects": { "$ref": "#/$defs/effects" },
            "recipes": {
                "type": "object",
                "propertyNames": { "enum": RECIPE_SLOTS },
                "additionalProperties": { "$ref": "#/$defs/recipe" }
            },
            "player_style": { "$ref": "#/$defs/player_style" },
            "lyric_style": { "$ref": "#/$defs/lyric_style" }
        },
        "$defs": {
            "color": {
                "type": "string",
                "pattern": "^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"
            },
            "tokens": {
                "type": "object",
                "additionalProperties": false,
                "required": REQUIRED_FIELDS,
                "properties": Value::Object(token_props),
                "description": "Sparse color tokens. Required: bg, panel, ink, accent; the rest are derived when omitted."
            },
            "style": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "radius": { "type": "number", "minimum": 0, "maximum": 48 },
                    "card_radius": { "type": "number", "minimum": 0, "maximum": 48 },
                    "border_width": { "type": "number", "minimum": 0, "maximum": 4 },
                    "shadow": { "type": "number", "minimum": 0, "maximum": 4 },
                    "blur": { "type": "number", "minimum": 0, "maximum": 40 },
                    "serif": { "type": "boolean" },
                    "sharp": { "type": "boolean" },
                    "font_ui": font_field(),
                    "font_body": font_field(),
                    "font_mono": font_field(),
                    "font_title": font_field(),
                    "card_background": { "$ref": "#/$defs/nine_slice" }
                }
            },
            "layout": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "shell": { "type": "string", "enum": shell_values },
                    "home": { "type": "string", "enum": home_values },
                    "library": { "type": "string", "enum": library_values },
                    "player": { "type": "string", "enum": player_values },
                    "transcript": { "type": "string", "enum": transcript_values },
                    "settings": { "type": "string", "enum": settings_values },
                    "home_modules": {
                        "type": "array",
                        "minItems": 1,
                        "uniqueItems": true,
                        "items": { "type": "string", "enum": home_modules }
                    },
                    "library_modules": {
                        "type": "array",
                        "minItems": 1,
                        "uniqueItems": true,
                        "items": { "type": "string", "enum": library_modules }
                    }
                }
            },
            "asset": {
                "type": "object",
                "additionalProperties": false,
                "required": ["id", "path"],
                "properties": {
                    "id": { "type": "string", "minLength": 1, "maxLength": 64 },
                    "kind": { "type": "string", "enum": asset_kinds },
                    "path": { "type": "string", "minLength": 1, "maxLength": 200 },
                    "sha256": { "type": "string", "pattern": "^[0-9a-fA-F]{64}$" },
                    "bytes": { "type": "integer", "minimum": 0, "maximum": 536870912 }
                }
            },
            "background_layer": {
                "type": "object",
                "additionalProperties": false,
                "required": ["asset"],
                "properties": {
                    "asset": { "type": "string", "minLength": 1 },
                    "fit": { "type": "string", "enum": background_fits },
                    "opacity": { "type": "number", "minimum": 0, "maximum": 1 },
                    "blur": { "type": "number", "minimum": 0, "maximum": 40 },
                    "dim": { "type": "number", "minimum": 0, "maximum": 1 }
                }
            },
            "background": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "light": { "$ref": "#/$defs/background_layer" },
                    "dark": { "$ref": "#/$defs/background_layer" }
                }
            },
            "nine_slice": {
                "type": "object",
                "additionalProperties": false,
                "required": ["asset", "slice"],
                "properties": {
                    "asset": { "type": "string", "minLength": 1 },
                    "slice": { "type": "number", "minimum": 1, "maximum": 128 },
                    "tile": { "type": "boolean" },
                    "opacity": { "type": "number", "minimum": 0, "maximum": 1 }
                }
            },
            "effects": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "background": { "type": "string", "enum": effect_kinds },
                    "intensity": { "type": "number", "minimum": 0, "maximum": 1 },
                    "cover_glow": { "type": "boolean" }
                }
            },
            "recipe": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "surface": { "type": "string", "enum": surface_roles },
                    "border": { "type": "string", "enum": surface_roles },
                    "text": { "type": "string", "enum": surface_roles },
                    "radius": { "type": "number", "minimum": 0, "maximum": 48 },
                    "border_width": { "type": "number", "minimum": 0, "maximum": 4 },
                    "shadow": { "type": "number", "minimum": 0, "maximum": 4 },
                    "blur": { "type": "number", "minimum": 0, "maximum": 40 },
                    "padding": { "type": "number", "minimum": 0, "maximum": 64 },
                    "font": { "type": "string", "enum": font_roles }
                }
            },
            "player_style": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "archetype": { "type": "string", "enum": player_archetypes },
                    "cover": { "type": "string", "enum": player_covers },
                    "controls": {
                        "type": "array",
                        "minItems": 1,
                        "uniqueItems": true,
                        "contains": { "const": "play" },
                        "items": { "type": "string", "enum": player_controls }
                    },
                    "progress": { "type": "string", "enum": player_progress },
                    "palette": { "type": "string", "enum": player_palettes },
                    "background": { "type": "string", "enum": player_backgrounds },
                    "background_asset": { "type": "string", "minLength": 1, "maxLength": 64 }
                }
            },
            "lyric_style": {
                "type": "object",
                "additionalProperties": false,
                "properties": {
                    "layout": { "type": "string", "enum": lyric_layouts },
                    "align": { "type": "string", "enum": lyric_aligns },
                    "font_asset": { "type": "string", "minLength": 1, "maxLength": 64 },
                    "highlight": { "type": "string", "enum": lyric_highlights },
                    "effect": { "type": "string", "enum": lyric_effects },
                    "effect_intensity": { "type": "number", "minimum": 0, "maximum": 1 },
                    "sizes": {
                        "type": "object",
                        "additionalProperties": false,
                        "properties": {
                            "current": { "type": "number", "minimum": 0.5, "maximum": 2.5 },
                            "other": { "type": "number", "minimum": 0.5, "maximum": 2.5 }
                        }
                    }
                }
            }
        }
    })
}
