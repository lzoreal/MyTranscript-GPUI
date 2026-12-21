//! 跨端可移植快照（P1-2）：Android 备份/导入/WebDAV 同步与桌面共用的稳定 JSON 契约。
//!
//! 字段名固定为 snake_case；`prefs` 保留完整同步偏好对象，由各端按自身强类型模型消费。
//! `schema_version` 缺失视为 v0（Android SyncSnapshot v1 旧档），迁移后统一为 v1。

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub const PORTABLE_SCHEMA_VERSION: u32 = 1;

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PortableSnapshot {
    pub schema_version: u32,
    pub exported_at: i64,
    pub progress: BTreeMap<String, i64>,
    pub subscriptions: Vec<String>,
    pub favorites: Vec<String>,
    pub prefs: serde_json::Value,
}

#[derive(Debug, Deserialize)]
struct RawSnapshot {
    #[serde(default)]
    schema_version: Option<u32>,
    #[serde(default)]
    exported_at: Option<i64>,
    #[serde(default)]
    progress: BTreeMap<String, i64>,
    #[serde(default)]
    subscriptions: Vec<String>,
    #[serde(default)]
    favorites: Vec<String>,
    #[serde(default)]
    prefs: Option<serde_json::Value>,
    // 兼容 Android v1 根级偏好字段
    #[serde(flatten)]
    extra: BTreeMap<String, serde_json::Value>,
}

/// 解析并迁移到当前 schema；非法 JSON / 超前版本返回可读错误。
pub fn decode(raw: &str) -> Result<PortableSnapshot, String> {
    let parsed: RawSnapshot = serde_json::from_str(raw).map_err(|e| format!("invalid snapshot json: {e}"))?;
    migrate(parsed)
}

pub fn encode(snapshot: &PortableSnapshot) -> Result<String, String> {
    serde_json::to_string(snapshot).map_err(|e| format!("encode snapshot: {e}"))
}

fn migrate(raw: RawSnapshot) -> Result<PortableSnapshot, String> {
    let version = raw.schema_version.unwrap_or(0);
    if version > PORTABLE_SCHEMA_VERSION {
        return Err(format!("unsupported snapshot schema_version: {version}"));
    }
    let mut prefs = raw.prefs.unwrap_or_else(|| serde_json::json!({}));
    if !prefs.is_object() {
        prefs = serde_json::json!({});
    }
    // v0：Android 独立 SyncSnapshot 没有 prefs 外层（或字段散落根级）——收拢进 prefs，
    // 并保证关键偏好键存在（缺省值与客户端一致），后续版本迁移追加在此链上。
    if version == 0 {
        if let Some(obj) = prefs.as_object_mut() {
            if obj.is_empty() {
                for (k, v) in raw.extra {
                    obj.insert(k, v);
                }
            }
        }
    }
    if let Some(obj) = prefs.as_object_mut() {
        obj.entry("intensiveCollapsed").or_insert(serde_json::Value::Bool(false));
        obj.entry("skipLevel").or_insert(serde_json::json!("ads"));
        obj.entry("wallpaper").or_insert(serde_json::json!("tint"));
    }
    Ok(PortableSnapshot {
        schema_version: PORTABLE_SCHEMA_VERSION,
        exported_at: raw.exported_at.unwrap_or(0),
        progress: raw.progress,
        subscriptions: raw.subscriptions,
        favorites: raw.favorites,
        prefs,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const GOLDEN: &str = include_str!("../tests/fixtures/portable-snapshot-v1.json");

    #[test]
    fn decodes_golden_fixture() {
        let snap = decode(GOLDEN).expect("golden");
        assert_eq!(snap.schema_version, 1);
        assert_eq!(snap.exported_at, 1766188800000);
        assert_eq!(snap.progress.get("ep-001"), Some(&180000));
        assert_eq!(snap.subscriptions, vec!["show-a", "show-b"]);
        assert_eq!(snap.prefs["speed"], 1.25);
    }

    #[test]
    fn round_trip_encode_is_stable() {
        let snap = decode(GOLDEN).unwrap();
        let encoded = encode(&snap).unwrap();
        assert_eq!(decode(&encoded).unwrap(), snap);
    }

    #[test]
    fn migrates_v0_root_level_prefs() {
        let legacy = r#"{"version":1,"exportedAt":10,"progress":{"ep":5},"subscriptions":["s"],"favorites":[],"prefs":{"speed":1.5}}"#;
        let snap = decode(legacy).unwrap();
        assert_eq!(snap.schema_version, 1);
        assert_eq!(snap.prefs["speed"], 1.5);
        assert_eq!(snap.prefs["skipLevel"], "ads");
    }

    #[test]
    fn rejects_future_schema() {
        let future = r#"{"schema_version":99,"exported_at":0,"progress":{},"subscriptions":[],"favorites":[],"prefs":{}}"#;
        assert!(decode(future).is_err());
    }
}