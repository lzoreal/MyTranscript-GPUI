//! `mt-core` 的**公开契约**集成测试：只走 `pub` 接口，不碰内部模块。
//!
//! 内联单测（`src/**/tests.rs`）能测私有函数，但重构内部模块时无人守公共面。
//! 这里钉三类对下游（`MyTranscript`、未来别的壳）有约束力的行为：
//! 1. 存档 `parse` 能读老档、能迁移、坏档给错误而不是 panic；
//! 2. `Saved` 的 JSON 形状（字段名 + 默认值）稳；
//! 3. 时间/格式化这类纯函数口径不变。

use mt_core::store::{Saved, parse};
use mt_core::{SCHEMA, clock, duration_label};

/// 一份"很久以前写的" v1 档：没有 `v`、没有后来加的字段，`listen_log` 还是四元组。
const V1_DOC: &str = r#"{
  "catalog_source": "https://example.com/catalog.json",
  "subscribed": ["office-ladies"],
  "progress": [["ep-1", 0.42]],
  "play_queue": ["ep-1"],
  "listen_log": [[1735689600000, 120, "office-ladies", "ep-1"]]
}"#;

#[test]
fn old_doc_migrates_and_keeps_its_data() {
    let s = parse(V1_DOC).expect("v1 档必须能读");
    assert_eq!(s.v, SCHEMA, "迁移后版本要抬到当前");
    assert_eq!(s.subscribed, vec!["office-ladies".to_string()]);
    assert_eq!(s.progress.len(), 1);
    assert_eq!(s.progress[0].id, "ep-1");
    assert!((s.progress[0].pos - 0.42).abs() < 1e-6);
    assert_eq!(s.listen_log.len(), 1, "v1 四元组不能被当坏档丢掉");
}

#[test]
fn current_doc_roundtrips() {
    let s = Saved {
        v: SCHEMA,
        ..Default::default()
    };
    let raw = serde_json::to_string(&s).expect("序列化");
    let back = parse(&raw).expect("当前档直读");
    assert_eq!(back.v, SCHEMA);
    assert_eq!(back.subscribed.len(), 0);
}

#[test]
fn empty_object_is_a_blank_doc_not_an_error() {
    let s = parse("{}").expect("全默认");
    assert_eq!(s.v, SCHEMA);
}

#[test]
fn broken_json_is_an_error() {
    assert!(parse("{ not json").is_err());
    assert!(parse("").is_err());
}

#[test]
fn json_field_names_are_stable() {
    // 契约：字段名就是落盘名，改它等于改档格式 → 必须升 SCHEMA。
    let raw = serde_json::to_string(&Saved::default()).expect("序列化");
    for key in ["\"v\"", "\"subscribed\"", "\"progress\"", "\"listen_log\""] {
        assert!(raw.contains(key), "缺字段 {key}: {raw}");
    }
}

#[test]
fn clock_and_duration_labels_match_shell() {
    // 真壳时间码：不足 1 小时补零成 mm:ss，超过就是 h:mm:ss
    assert_eq!(clock(0.), "00:00");
    assert_eq!(clock(75.), "01:15");
    assert_eq!(clock(3725.), "1:02:05");
    assert_eq!(duration_label(0), "—");
    assert_eq!(duration_label(90), "1 分钟");
    assert_eq!(duration_label(3600), "1 小时 00 分");
}
