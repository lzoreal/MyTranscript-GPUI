//! 声明式插件清单校验与插槽选台：口径对齐 `nsh/src/plugins.ts` 与
//! `docs/plugin-platform-design.md` 的 declarative / quickjs 子集。

use nsh_core::prelude::*;
use serde_json::Value;

/// 清单校验结果。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct ManifestCheck {
    pub ok: bool,
    pub errors: Vec<String>,
}

/// 插槽配置（TS 的 `DeclarativeSlotConfig`）。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct SlotConfig {
    pub slot: String,
    pub title: String,
    pub categories: Option<Vec<String>>,
    pub subcategories: Option<Vec<String>>,
    pub limit: Option<f64>,
}

/// 选台只需要电台的少量字段（TS 的 `RadioStation` 可直接传入）。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct SlotStationRow {
    pub id: String,
    pub name: String,
    pub categories: Vec<String>,
    pub subcategories: Vec<String>,
}

/// 插件清单与声明式插槽。
#[module]
pub struct Plugin;

const HOST_API_VERSION: &str = "1";
const SLOTS: [&str; 2] = ["home.picks", "home.headlines"];

fn is_valid_id(id: &str) -> bool {
    let bytes = id.as_bytes();
    if bytes.len() < 2 || bytes.len() > 64 {
        return false;
    }
    let first = bytes[0];
    if !(first.is_ascii_lowercase() || first.is_ascii_digit()) {
        return false;
    }
    bytes[1..]
        .iter()
        .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || matches!(b, b'.' | b'_' | b'-'))
}

fn is_valid_version(version: &str) -> bool {
    // ^\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.-]+)?$
    let core_and_suffix = match version.find(['-', '+']) {
        Some(index) => (&version[..index], Some(&version[index + 1..])),
        None => (version, None),
    };
    let mut parts = core_and_suffix.0.split('.');
    for _ in 0..3 {
        match parts.next() {
            Some(part) if !part.is_empty() && part.bytes().all(|b| b.is_ascii_digit()) => {}
            _ => return false,
        }
    }
    if parts.next().is_some() {
        return false;
    }
    match core_and_suffix.1 {
        Some(suffix) => {
            !suffix.is_empty()
                && suffix
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-'))
        }
        None => true,
    }
}

fn string_list(value: Option<&Value>) -> Result<(), ()> {
    match value {
        None => Ok(()),
        Some(Value::Array(items)) if items.iter().all(Value::is_string) => Ok(()),
        Some(_) => Err(()),
    }
}

/// 模拟 JS 模板字符串里的 `${String(value)}`，只覆盖错误消息会用到的基本类型。
fn js_string(value: Option<&Value>) -> String {
    match value {
        None => "undefined".into(),
        Some(Value::Null) => "null".into(),
        Some(Value::String(s)) => s.clone(),
        Some(Value::Bool(b)) => b.to_string(),
        Some(Value::Number(n)) => n.to_string(),
        Some(Value::Array(items)) => items
            .iter()
            .map(|item| match item {
                Value::String(s) => s.clone(),
                _ => js_string(Some(item)),
            })
            .collect::<Vec<_>>()
            .join(","),
        Some(Value::Object(_)) => "[object Object]".into(),
    }
}

impl Plugin {
    fn validate_value(raw: &Value) -> Vec<String> {
        let mut errors = Vec::new();
        let Value::Object(m) = raw else {
            return vec!["清单必须是 JSON 对象".into()];
        };
        let field = |key: &str| m.get(key);
        if field("manifestVersion").and_then(Value::as_f64) != Some(1.0) {
            errors.push("manifestVersion 必须是 1".into());
        }
        match field("id") {
            Some(Value::String(id)) if is_valid_id(id) => {}
            _ => errors.push("id 格式非法".into()),
        }
        match field("name") {
            Some(Value::String(name)) if !name.trim().is_empty() => {}
            _ => errors.push("name 不能为空".into()),
        }
        match field("version") {
            Some(Value::String(version)) if is_valid_version(version) => {}
            _ => errors.push("version 需为语义化版本".into()),
        }
        if field("apiVersion").and_then(Value::as_str) != Some(HOST_API_VERSION) {
            errors.push(format!("apiVersion 需为 {HOST_API_VERSION}"));
        }
        let runtime = field("runtime").and_then(Value::as_str);
        if !matches!(runtime, Some("declarative") | Some("quickjs")) {
            errors.push("runtime 只能是 declarative 或 quickjs".into());
        }
        if string_list(field("permissions")).is_err() {
            errors.push("permissions 必须是字符串数组".into());
        }
        if runtime == Some("quickjs") {
            let entry_ok = matches!(field("entry"), Some(Value::String(entry)) if entry.ends_with(".mjs"));
            if !entry_ok {
                errors.push("quickjs 插件需要 .mjs 入口".into());
            }
        }
        if runtime == Some("declarative") {
            match field("declarative") {
                None | Some(Value::Null) => {
                    errors.push("declarative 插件需要 declarative 配置".into());
                }
                Some(Value::Object(d)) => {
                    let slot_ok = matches!(d.get("slot"), Some(Value::String(s)) if SLOTS.contains(&s.as_str()));
                    if !slot_ok {
                        errors.push(format!("不支持的插槽 {}", js_string(d.get("slot"))));
                    }
                    let title_ok = matches!(d.get("title"), Some(Value::String(t)) if !t.trim().is_empty());
                    if !title_ok {
                        errors.push("declarative.title 不能为空".into());
                    }
                    if let Some(limit) = d.get("limit") {
                        let ok = limit.as_f64().map(|n| (1.0..=12.0).contains(&n)).unwrap_or(false);
                        if !ok {
                            errors.push("declarative.limit 超出 1..12".into());
                        }
                    }
                    if string_list(d.get("categories")).is_err() {
                        errors.push("declarative.categories 必须是字符串数组".into());
                    }
                    if string_list(d.get("subcategories")).is_err() {
                        errors.push("declarative.subcategories 必须是字符串数组".into());
                    }
                }
                Some(Value::Array(_)) => {
                    // JS 里数组通过 typeof object，随后的字段读取全是 undefined。
                    errors.push("不支持的插槽 undefined".into());
                    errors.push("declarative.title 不能为空".into());
                }
                Some(_) => {
                    errors.push("declarative 插件需要 declarative 配置".into());
                }
            }
        }
        errors
    }

    fn pick_ids(config: &SlotConfig, stations: &[SlotStationRow]) -> Vec<String> {
        let limit = config.limit.unwrap_or(4.0);
        let cats = config.categories.clone().unwrap_or_default();
        let subs = config.subcategories.clone().unwrap_or_default();
        let cat_ok = |s: &SlotStationRow| cats.is_empty() || cats.iter().any(|c| s.categories.contains(c));
        let sub_ok = |s: &SlotStationRow| subs.is_empty() || subs.iter().any(|c| s.subcategories.contains(c));
        let matched: Vec<&SlotStationRow> = stations.iter().filter(|s| cat_ok(s) && sub_ok(s)).collect();
        let pool: Vec<&SlotStationRow> = if (matched.len() as f64) >= limit {
            matched
        } else {
            stations.iter().filter(|s| cat_ok(s)).collect()
        };
        let mut seen: Vec<&str> = Vec::new();
        let mut out = Vec::new();
        for s in pool {
            if seen.contains(&s.name.as_str()) {
                continue;
            }
            seen.push(&s.name);
            out.push(s.id.clone());
            if (out.len() as f64) >= limit {
                break;
            }
        }
        out
    }
}

#[module]
impl Plugin {
    /// 校验插件清单 JSON 文本的字段、版本、运行时与声明式配置。
    pub fn validate_manifest(manifest_json: String) -> ManifestCheck {
        let value: Value = match serde_json::from_str(&manifest_json) {
            Ok(value) => value,
            Err(_) => {
                return ManifestCheck {
                    ok: false,
                    errors: vec!["清单必须是 JSON 对象".into()],
                };
            }
        };
        let errors = Plugin::validate_value(&value);
        ManifestCheck {
            ok: errors.is_empty(),
            errors,
        }
    }

    /// 声明式插槽选台：按分类/子分类过滤，数量不足时放宽子分类，同名电台只保留第一条。
    pub fn pick_station_ids(config: SlotConfig, stations: Vec<SlotStationRow>) -> Vec<String> {
        Plugin::pick_ids(&config, &stations)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn validates_declarative_and_quickjs_manifests() {
        let ok = json!({
            "manifestVersion": 1,
            "id": "myt.deep-night-radio",
            "name": "深夜爵士",
            "version": "1.0.0",
            "apiVersion": "1",
            "runtime": "declarative",
            "permissions": ["player.control"],
            "declarative": { "slot": "home.picks", "title": "深夜爵士", "categories": ["music"], "limit": 4 }
        });
        let res = Plugin::validate_manifest(ok.to_string());
        assert!(res.ok, "{:?}", res.errors);

        let bad = json!({
            "manifestVersion": 2,
            "id": "Bad ID",
            "name": " ",
            "version": "1.0",
            "apiVersion": "2",
            "runtime": "declarative",
            "permissions": [1],
            "declarative": { "slot": "home.nope", "title": "", "limit": 99, "categories": "music" }
        });
        let res = Plugin::validate_manifest(bad.to_string());
        assert!(!res.ok);
        for expected in [
            "manifestVersion 必须是 1",
            "id 格式非法",
            "name 不能为空",
            "version 需为语义化版本",
            "apiVersion 需为 1",
            "permissions 必须是字符串数组",
            "不支持的插槽 home.nope",
            "declarative.title 不能为空",
            "declarative.limit 超出 1..12",
            "declarative.categories 必须是字符串数组",
        ] {
            assert!(res.errors.iter().any(|e| e == expected), "missing {expected}: {:?}", res.errors);
        }

        let quickjs = json!({ "manifestVersion": 1, "id": "music-home", "name": "音乐", "version": "0.9.0", "apiVersion": "1", "runtime": "quickjs", "entry": "main.js" });
        let res = Plugin::validate_manifest(quickjs.to_string());
        assert_eq!(res.errors, vec!["quickjs 插件需要 .mjs 入口"]);
    }

    #[test]
    fn picks_slots_with_fallback_and_dedupe() {
        let stations = vec![
            SlotStationRow { id: "1".into(), name: "A".into(), categories: vec!["music".into()], subcategories: vec!["jazz".into()] },
            SlotStationRow { id: "2".into(), name: "B".into(), categories: vec!["music".into()], subcategories: vec!["rock".into()] },
            SlotStationRow { id: "3".into(), name: "A".into(), categories: vec!["music".into()], subcategories: vec!["rock".into()] },
            SlotStationRow { id: "4".into(), name: "C".into(), categories: vec!["news".into()], subcategories: vec!["world-news".into()] },
        ];
        let cfg = SlotConfig {
            slot: "home.picks".into(),
            title: "t".into(),
            categories: Some(vec!["music".into()]),
            subcategories: Some(vec!["jazz".into()]),
            limit: Some(2.0),
        };
        // Only one matched subcategory -> relax subcategories, dedupe by name.
        assert_eq!(Plugin::pick_station_ids(cfg, stations), vec!["1".to_string(), "2".to_string()]);
    }
}
