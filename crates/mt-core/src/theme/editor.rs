//! 结构化主题编辑：把表单字段映射回 `theme.json`，不改未展示的声明。
//!
//! 桌面与 Android 共用同一组字段路径；表单以原始 JSON 为底稿，只覆盖出现的路径，
//! `assets` / `recipes` / `layout.home_modules` 等未在表单展开的字段原样保留。

use serde_json::{Map, Value};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum EditKind {
    Text,
    Number,
    Bool,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ThemeEditField {
    pub path: &'static str,
    pub label: &'static str,
    pub placeholder: &'static str,
    pub kind: EditKind,
    pub default: &'static str,
}

const fn text(
    path: &'static str,
    label: &'static str,
    placeholder: &'static str,
) -> ThemeEditField {
    ThemeEditField {
        path,
        label,
        placeholder,
        kind: EditKind::Text,
        default: "",
    }
}

const fn text_default(
    path: &'static str,
    label: &'static str,
    placeholder: &'static str,
    default: &'static str,
) -> ThemeEditField {
    ThemeEditField {
        path,
        label,
        placeholder,
        kind: EditKind::Text,
        default,
    }
}

const fn number(
    path: &'static str,
    label: &'static str,
    placeholder: &'static str,
    default: &'static str,
) -> ThemeEditField {
    ThemeEditField {
        path,
        label,
        placeholder,
        kind: EditKind::Number,
        default,
    }
}

const fn boolean(path: &'static str, label: &'static str) -> ThemeEditField {
    ThemeEditField {
        path,
        label,
        placeholder: "1 / 0",
        kind: EditKind::Bool,
        default: "0",
    }
}

/// 可视化编辑器暴露的字段（按界面展示顺序）。
pub const THEME_EDIT_FIELDS: &[ThemeEditField] = &[
    text("name", "名称", "主题名称"),
    text("author", "作者", "作者"),
    text("light.bg", "亮 · 背景", "#f6f3ec"),
    text("light.panel", "亮 · 面板", "#ffffff"),
    text("light.ink", "亮 · 文字", "#1c1a16"),
    text("light.accent", "亮 · 强调", "#7a4b12"),
    text("dark.bg", "暗 · 背景", "#14120f"),
    text("dark.panel", "暗 · 面板", "#1d1a16"),
    text("dark.ink", "暗 · 文字", "#efe9dc"),
    text("dark.accent", "暗 · 强调", "#d8a35a"),
    number("style.radius", "圆角", "默认 10", ""),
    number("style.card_radius", "卡片圆角", "默认跟随圆角", ""),
    number("style.border_width", "边框宽", "默认 1", ""),
    number("style.shadow", "阴影", "默认 0", ""),
    number("style.blur", "全局模糊", "默认 0", ""),
    boolean("style.serif", "衬线正文"),
    boolean("style.sharp", "直角"),
    text("style.font_ui", "界面字体", "例如 Inter"),
    text("style.font_body", "正文字体", "例如 Noto Serif SC"),
    text("style.font_title", "标题字体", "例如 Noto Serif SC"),
    text("style.font_mono", "等宽字体", "例如 JetBrains Mono"),
    text_default("layout.shell", "外壳", "side / top", "side"),
    text_default(
        "layout.home",
        "首页",
        "ledger / editorial / shelf / console / spotlight / terminal / glass",
        "ledger",
    ),
    text_default(
        "layout.library",
        "资料库",
        "grid / list / console / spotlight / terminal / glass",
        "grid",
    ),
    text_default(
        "layout.player",
        "播放器",
        "dock / stage / split / minimal",
        "dock",
    ),
    text_default(
        "layout.transcript",
        "文字稿",
        "flow / split / focus / paper",
        "flow",
    ),
    text_default(
        "layout.settings",
        "设置",
        "sidebar / tabs / cards",
        "sidebar",
    ),
    text_default(
        "effects.background",
        "背景特效",
        "none / glow / scanlines / grain / ripple",
        "none",
    ),
    number("effects.intensity", "特效强度", "0..1", "0.5"),
    boolean("effects.cover_glow", "封面辉光"),
    text("background.light.asset", "亮色背景资源", "资源 id"),
    text_default(
        "background.light.fit",
        "亮色背景贴合",
        "cover / contain / stretch / tile",
        "cover",
    ),
    number("background.light.opacity", "亮色背景透明度", "0..1", ""),
    number("background.light.blur", "亮色背景模糊", "像素", ""),
    number("background.light.dim", "亮色背景暗化", "0..1", ""),
    text("background.dark.asset", "暗色背景资源", "资源 id"),
    text_default(
        "background.dark.fit",
        "暗色背景贴合",
        "cover / contain / stretch / tile",
        "cover",
    ),
    number("background.dark.opacity", "暗色背景透明度", "0..1", ""),
    number("background.dark.blur", "暗色背景模糊", "像素", ""),
    number("background.dark.dim", "暗色背景暗化", "0..1", ""),
    text("style.card_background.asset", "卡片材质资源", "资源 id"),
    number("style.card_background.slice", "卡片九宫格", "像素", ""),
    number(
        "style.card_background.opacity",
        "卡片材质透明度",
        "0..1",
        "",
    ),
    boolean("style.card_background.tile", "卡片中段平铺"),
];

/// 读取表单初始值（与 [`THEME_EDIT_FIELDS`] 一一对应）。
pub fn edit_values(base_json: &str) -> Vec<String> {
    let root: Value = serde_json::from_str(base_json).unwrap_or(Value::Null);
    THEME_EDIT_FIELDS
        .iter()
        .map(|f| read_path(&root, f.path).unwrap_or_else(|| f.default.to_string()))
        .collect()
}

fn read_path(root: &Value, path: &str) -> Option<String> {
    let mut cur = root;
    for part in path.split('.') {
        cur = cur.get(part)?;
    }
    match cur {
        Value::Null => None,
        Value::Bool(b) => Some(if *b { "1" } else { "0" }.to_string()),
        Value::Number(n) => {
            if let Some(i) = n.as_i64() {
                Some(i.to_string())
            } else if let Some(u) = n.as_u64() {
                Some(u.to_string())
            } else {
                n.as_f64().map(|f| {
                    if f.fract() == 0.0 {
                        format!("{}", f as i64)
                    } else {
                        format!("{f}")
                    }
                })
            }
        }
        Value::String(s) => Some(s.clone()),
        _ => None,
    }
}

/// 用表单值覆盖底稿 JSON；数值非法时返回错误，不产生半成品。
pub fn apply_edit(base_json: &str, edits: &[String]) -> Result<String, String> {
    let mut root: Value =
        serde_json::from_str(base_json).unwrap_or_else(|_| Value::Object(Map::new()));
    let Some(obj) = root.as_object_mut() else {
        return Err("主题内容不是 JSON 对象".into());
    };
    for (f, raw) in THEME_EDIT_FIELDS.iter().zip(edits.iter()) {
        let raw = raw.trim();
        match f.kind {
            EditKind::Text => {
                if f.path == "style.card_background.asset" {
                    set_card_asset(obj, raw);
                } else if let Some(rest) = f.path.strip_prefix("background.") {
                    set_background_text(obj, rest, raw);
                } else if raw.is_empty() && f.path == "name" {
                    // 名称必须保留，交校验报错而不是悄悄删掉。
                    set_path(obj, f.path, Value::String(String::new()));
                } else if raw.is_empty() {
                    remove_path(obj, f.path);
                } else {
                    set_path(obj, f.path, Value::String(raw.to_string()));
                }
            }
            EditKind::Number => {
                if !number_active(obj, f.path) {
                    continue;
                }
                if raw.is_empty() {
                    remove_path(obj, f.path);
                    continue;
                }
                let num: f64 = raw
                    .parse()
                    .map_err(|_| format!("{} 不是有效数字：{}", f.label, raw))?;
                if !num.is_finite() {
                    return Err(format!("{} 不是有效数字：{}", f.label, raw));
                }
                let value = serde_json::Number::from_f64(num)
                    .map(Value::Number)
                    .ok_or_else(|| format!("{} 不是有效数字：{}", f.label, raw))?;
                set_path(obj, f.path, value);
            }
            EditKind::Bool => {
                if f.path == "style.card_background.tile" && !card_asset_present(obj) {
                    continue;
                }
                let on = raw == "1" || raw.eq_ignore_ascii_case("true");
                set_path(obj, f.path, Value::Bool(on));
            }
        }
    }
    serde_json::to_string_pretty(&root).map_err(|e| e.to_string())
}

fn card_asset_present(obj: &Map<String, Value>) -> bool {
    obj.get("style")
        .and_then(|s| s.get("card_background"))
        .and_then(|c| c.get("asset"))
        .and_then(|a| a.as_str())
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false)
}

fn set_card_asset(obj: &mut Map<String, Value>, asset: &str) {
    if asset.is_empty() {
        if let Some(style) = obj.get_mut("style").and_then(|s| s.as_object_mut()) {
            style.remove("card_background");
        }
        return;
    }
    set_path(
        obj,
        "style.card_background.asset",
        Value::String(asset.to_string()),
    );
}

fn set_background_text(obj: &mut Map<String, Value>, rest: &str, value: &str) {
    let Some((mode, field)) = rest.split_once('.') else {
        return;
    };
    if field == "asset" {
        if value.is_empty() {
            if let Some(bg) = obj.get_mut("background").and_then(|b| b.as_object_mut()) {
                bg.remove(mode);
            }
        } else {
            set_path(
                obj,
                &format!("background.{mode}.asset"),
                Value::String(value.to_string()),
            );
        }
        return;
    }
    let has_asset = obj
        .get("background")
        .and_then(|b| b.get(mode))
        .and_then(|m| m.get("asset"))
        .and_then(|a| a.as_str())
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false);
    if !has_asset {
        return;
    }
    let path = format!("background.{mode}.{field}");
    if value.is_empty() {
        remove_path(obj, &path);
    } else {
        set_path(obj, &path, Value::String(value.to_string()));
    }
}

fn number_active(obj: &Map<String, Value>, path: &str) -> bool {
    if path.starts_with("style.card_background.") {
        return card_asset_present(obj);
    }
    if let Some(rest) = path.strip_prefix("background.") {
        let Some((mode, _)) = rest.split_once('.') else {
            return true;
        };
        return obj
            .get("background")
            .and_then(|b| b.get(mode))
            .and_then(|m| m.get("asset"))
            .and_then(|a| a.as_str())
            .map(|s| !s.trim().is_empty())
            .unwrap_or(false);
    }
    true
}

fn set_path(obj: &mut Map<String, Value>, path: &str, value: Value) {
    let parts: Vec<&str> = path.split('.').collect();
    let (last, parents) = parts.split_last().unwrap();
    let mut cur = obj;
    for part in parents {
        let next = cur
            .entry((*part).to_string())
            .or_insert_with(|| Value::Object(Map::new()));
        if !next.is_object() {
            *next = Value::Object(Map::new());
        }
        cur = next.as_object_mut().unwrap();
    }
    cur.insert((*last).to_string(), value);
}

fn remove_path(obj: &mut Map<String, Value>, path: &str) {
    let parts: Vec<&str> = path.split('.').collect();
    remove_at(obj, &parts);
}

fn remove_at(obj: &mut Map<String, Value>, parts: &[&str]) -> bool {
    let Some((head, tail)) = parts.split_first() else {
        return false;
    };
    if tail.is_empty() {
        obj.remove(*head);
        return true;
    }
    let Some(child) = obj.get_mut(*head).and_then(|v| v.as_object_mut()) else {
        return false;
    };
    if remove_at(child, tail) && child.is_empty() {
        obj.remove(*head);
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    const BASE: &str = r##"{
      "schema": 1,
      "id": "paper",
      "name": "Paper",
      "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
      "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
      "assets": [{ "id": "bg", "kind": "image", "path": "bg.png" }],
      "recipes": { "card": { "surface": "panel", "radius": 14 } }
    }"##;

    fn values(base: &str) -> Vec<String> {
        edit_values(base)
    }

    fn set(v: &mut [String], path: &str, value: &str) {
        let i = THEME_EDIT_FIELDS
            .iter()
            .position(|f| f.path == path)
            .unwrap();
        v[i] = value.to_string();
    }

    #[test]
    fn edit_preserves_unexposed_declarations() {
        let mut v = values(BASE);
        set(&mut v, "name", "Paper 2");
        set(&mut v, "light.accent", "#aa5500");
        set(&mut v, "style.radius", "12");
        set(&mut v, "layout.home", "editorial");
        set(&mut v, "effects.background", "grain");
        set(&mut v, "effects.intensity", "0.7");
        set(&mut v, "effects.cover_glow", "1");
        set(&mut v, "background.light.asset", "bg");
        set(&mut v, "background.light.fit", "tile");
        set(&mut v, "style.card_background.asset", "bg");
        set(&mut v, "style.card_background.slice", "16");
        set(&mut v, "style.card_background.tile", "1");
        let out = apply_edit(BASE, &v).unwrap();
        let spec = crate::theme::ThemeSpec::parse(&out).unwrap();
        assert!(spec.validate().iter().all(|i| !i.is_error()));
        let root = serde_json::from_str::<Value>(&out).unwrap();
        assert_eq!(root["name"], "Paper 2");
        assert_eq!(root["light"]["accent"], "#aa5500");
        assert_eq!(root["style"]["radius"], 12.0);
        assert_eq!(root["layout"]["home"], "editorial");
        assert_eq!(root["background"]["light"]["fit"], "tile");
        assert_eq!(root["style"]["card_background"]["tile"], true);
        assert_eq!(root["assets"].as_array().unwrap().len(), 1);
        assert_eq!(root["recipes"]["card"]["radius"], 14);
    }

    #[test]
    fn empty_optional_fields_remove_keys_and_bad_numbers_fail() {
        let mut v = values(BASE);
        set(&mut v, "author", "me");
        set(&mut v, "style.serif", "1");
        set(&mut v, "background.light.asset", "bg");
        set(&mut v, "background.light.fit", "contain");
        let out = apply_edit(BASE, &v).unwrap();
        let root = serde_json::from_str::<Value>(&out).unwrap();
        assert_eq!(root["author"], "me");
        assert_eq!(root["style"]["serif"], true);

        let mut clear = v.clone();
        set(&mut clear, "background.light.asset", "");
        set(&mut clear, "style.card_background.asset", "");
        set(&mut clear, "style.card_background.tile", "1");
        let out = apply_edit(BASE, &clear).unwrap();
        let root = serde_json::from_str::<Value>(&out).unwrap();
        assert!(root["background"]["light"].is_null());
        assert!(root["style"]["card_background"].is_null());

        set(&mut clear, "style.radius", "not-a-number");
        assert!(apply_edit(BASE, &clear).is_err());
    }
}
