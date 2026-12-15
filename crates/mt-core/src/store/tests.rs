//! 存档形状与迁移的单测：直接用老档 JSON 断言，不需要写盘。

use super::*;
/// 裁片段窗口：正常位置往前 20 秒起 60 秒；靠尾部时整体前移，至少 5 秒。
#[test]
fn bite_window_matches_shell() {
    assert_eq!(bite_window(100., 3600.), (80, 140));
    assert_eq!(bite_window(5., 3600.), (0, 60), "开头不能为负");
    // 尾部：end 夹到 duration-1，start 前移一整个窗口
    let (s, e) = bite_window(3595., 3600.);
    assert_eq!(e, 3599);
    assert_eq!(s, 3539);
    // 很短的集：至少留 5 秒
    let (s2, e2) = bite_window(0., 10.);
    assert_eq!(e2, 9);
    assert_eq!(s2, 0);
}

/// 老档（v1，无 `subtitles_on`、无 `v`）要能完整读出来，且其余字段不能被默认值吃掉。
#[test]
fn v1_doc_upgrades_without_losing_fields() {
    let raw = r#"{"favorites":["a","b"],"speed":1.75,"queue":["x"],"listen_log":[[1700000000000,42,"show-a"]]}"#;
    let s = parse(raw).expect("老档必须能解析");
    assert_eq!(s.v, SCHEMA);
    assert_eq!(s.favorites, vec!["a", "b"]);
    assert!((s.speed - 1.75).abs() < 1e-6);
    assert!(s.subtitles_on, "缺字段应补 true，而不是整档失败");
    assert_eq!(s.listen_log.len(), 1);
    assert_eq!(s.listen_log[0].3, "", "三元组老记录的集名应为空");
}

/// 未知字段不能被写坏：反序列化忽略，但迁移后版本号必须是当前版本。
#[test]
fn unknown_fields_are_tolerated() {
    let raw = r#"{"v":1,"whatever_new":123,"word_mode":false}"#;
    let s = parse(raw).expect("未知字段不该阻塞读档");
    assert!(!s.word_mode);
    assert_eq!(s.v, SCHEMA);
}

/// 新档存进去再读出来，字段与版本都不能漂。
#[test]
fn roundtrip_keeps_version_and_values() {
    let s = Saved {
        speed: 2.0,
        bilingual: false,
        queue: vec!["ep1".into()],
        ..Default::default()
    };
    let raw = serde_json::to_string(&s).unwrap();
    let back = parse(&raw).unwrap();
    assert_eq!(back.v, SCHEMA);
    assert!((back.speed - 2.0).abs() < 1e-6);
    assert!(!back.bilingual);
    assert_eq!(back.queue, vec!["ep1".to_string()]);
}

/// 当前版本走快速路径：`v == SCHEMA` 时不建 `Value` 树。
/// 这里没法直接断言"没建树"，就钉行为两端：当前档原样读出、老档仍然迁移。
#[test]
fn parse_fast_path_keeps_current_schema() {
    let cur = Saved {
        v: SCHEMA,
        ..Default::default()
    };
    let raw = serde_json::to_string(&cur).expect("序列化当前档");
    let back = parse(&raw).expect("当前档应直读");
    assert_eq!(back.v, SCHEMA);
    // v1（无 v 字段）仍要走迁移路径，且迁移后版本被抬到 SCHEMA
    let old = parse(r#"{"catalog_source":"x","subscribed":["a"]}"#).expect("老档应迁移");
    assert_eq!(old.v, SCHEMA);
    assert_eq!(old.subscribed, vec!["a".to_string()]);
}
