//! 存档形状与迁移的单测：直接用老档 JSON 断言，不需要写盘。

use super::*;

/// 给 `Saved` 新增字段时，用它**同时**验证 v1（无 `v`）与 v2 两代老档缺省，避免只测了单一版本：
/// `assert_old_docs_default("your_new_field", |s| s.your_new_field.is_empty());`
/// `tools/schema-audit.mjs` 会检查 `LEGACY_FIELDS` 之外的新字段在测试里出现这条调用（键名对齐）。
fn assert_old_docs_default(key: &str, is_default: impl Fn(&Saved) -> bool) {
    let v1 = parse(r#"{"favorites":["a"],"speed":1.75,"queue":["x"]}"#).expect("v1 老档必须能读");
    let v2 = parse(
        r#"{"v":2,"videos":[["p","n"]],"progress":[["ep",1.0]],"listen_log":[[1,2,"s","e"]]}"#,
    )
    .expect("v2 老档必须能读");
    assert!(is_default(&v1), "v1 老档缺 `{key}` 时应取默认值");
    assert!(is_default(&v2), "v2 老档缺 `{key}` 时应取默认值");
}

/// 夹具自检：助手对两代老档都生效（也作为新字段测试的写法示例）。
#[test]
fn old_doc_default_helper_covers_v1_and_v2() {
    assert_old_docs_default("off_modules", |s| s.off_modules.is_empty());
}

/// 老档没有主题库：默认空库、未启用自定义主题。
#[test]
fn old_docs_have_empty_theme_library() {
    assert_old_docs_default("theme_library", |s| {
        s.theme_library.themes.is_empty()
            && s.theme_library.active.is_empty()
            && s.theme_library.active_mode == crate::theme::ThemeMode::Light
    });
}

/// 老档没有无障碍显示选项：默认关闭高对比、墨水屏，字体缩放为 1.0。
#[test]
fn old_docs_have_default_accessibility_options() {
    assert_old_docs_default("high_contrast", |s| !s.high_contrast);
    assert_old_docs_default("eink", |s| !s.eink);
    assert_old_docs_default("font_scale", |s| (s.font_scale - 1.0).abs() < f32::EPSILON);
}

/// 主题库能随存档往返，并在合并另一台设备存档时按 id 取并集（不覆盖本地同名主题）。
#[test]
fn theme_library_roundtrips_and_merges_by_id() {
    let mut spec = crate::theme::ThemeSpec::new("paper", "纸张");
    spec.light = Some(crate::theme::ThemeTokens {
        bg: Some("#faf8f3".into()),
        panel: Some("#fffdf8".into()),
        ink: Some("#14130f".into()),
        accent: Some("#8a5a15".into()),
        ..Default::default()
    });
    let mut lib = crate::theme::ThemeLibrary::default();
    lib.upsert(spec);
    lib.activate("paper", crate::theme::ThemeMode::Dark);
    let s = Saved {
        theme_library: lib.clone(),
        ..Default::default()
    };
    let raw = serde_json::to_string(&s).unwrap();
    let back = parse(&raw).unwrap();
    assert_eq!(back.theme_library, lib);

    let mut local = Saved::default();
    let mut local_theme = crate::theme::ThemeSpec::new("local", "本地");
    local_theme.light = lib.themes[0].light.clone();
    local.theme_library.upsert(local_theme);
    let merged = merge_saved(&local, &s);
    assert!(merged.theme_library.get("local").is_some());
    assert!(merged.theme_library.get("paper").is_some());
    assert_eq!(
        merged.theme_library.active, "paper",
        "本地没有启用自定义主题时沿用另一台的启用项"
    );

    let mut local_active = local.clone();
    local_active.theme_library.active = "local".into();
    let merged = merge_saved(&local_active, &s);
    assert_eq!(
        merged.theme_library.active, "local",
        "本地已有启用主题时不覆盖"
    );
}

/// 老档没有 `subscribed_explicit`：默认 false，让恢复层继续沿用首启种子。
#[test]
fn old_docs_keep_subscription_flag_unset() {
    assert_old_docs_default("subscribed_explicit", |s| !s.subscribed_explicit);
    let s = parse(r#"{"v":4,"subscribed":[],"subscribed_explicit":true}"#).unwrap();
    assert!(s.subscribed_explicit, "显式退订全部必须能被读回来");
    assert!(s.subscribed.is_empty());
    let round = parse(&serde_json::to_string(&s).unwrap()).unwrap();
    assert!(round.subscribed_explicit);
    assert!(round.subscribed.is_empty());
}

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

/// 给 `Saved` 新增数组字段时，必须显式登记合并策略或排除表，避免像 `cue_favs` 那样被静默丢弃。
#[test]
fn merge_saved_covers_every_array_field() {
    // 数组型设置项：本地非默认时保留本机选择，本地默认时由导入补齐（走通用 default-fill 分支）。
    const PREF_ARRAY_KEYS: &[&str] = &["off_modules", "nav_hidden", "sidebar_order"];
    let v = serde_json::to_value(Saved::default()).unwrap();
    let obj = v.as_object().unwrap();
    for (k, dv) in obj {
        if !dv.is_array() {
            continue;
        }
        let handled = STRING_SETS.contains(&k.as_str())
            || ITEM_SETS.iter().any(|(name, _)| *name == k.as_str())
            || POSITION_KEYS.contains(&k.as_str())
            || EXCLUDED_SYNC_KEYS.contains(&k.as_str())
            || PREF_ARRAY_KEYS.contains(&k.as_str());
        assert!(
            handled,
            "Saved.{k} 是数组字段，但 merge_saved 未处理；请加入 STRING_SETS/ITEM_SETS/POSITION_KEYS 或 EXCLUDED_SYNC_KEYS"
        );
    }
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
    assert_eq!(s.listen_log[0].ep, "", "三元组老记录的集名应为空");
    assert_eq!(s.listen_log[0].show, "show-a");
    assert_eq!(s.listen_log[0].secs, 42);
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
        radio_label: "今日个人电台".into(),
        radio_segs: vec![crate::radio_edit::RadioSeg {
            ep: "ep1".into(),
            show: "示例节目".into(),
            title: "第 1 期".into(),
            t: 12.0,
            end: 16.0,
            text: "一句摘录".into(),
            at: 1,
        }],
        ..Default::default()
    };
    let raw = serde_json::to_string(&s).unwrap();
    let back = parse(&raw).unwrap();
    assert_eq!(back.v, SCHEMA);
    assert!((back.speed - 2.0).abs() < 1e-6);
    assert!(!back.bilingual);
    assert_eq!(back.queue, vec!["ep1".to_string()]);
    assert_eq!(back.radio_label, "今日个人电台");
    assert_eq!(back.radio_segs.len(), 1);
    assert_eq!(back.radio_segs[0].text, "一句摘录");
}

/// 未来版本存档必须拒绝解析，而不是迁移时静默丢掉新字段、再用当前版本覆盖写回。
#[test]
fn future_schema_version_is_rejected() {
    let raw = format!(
        r#"{{"v":{},"favorites":["a"],"future_field":{{"x":1}}}}"#,
        SCHEMA + 1
    );
    let err = parse(&raw).expect_err("高于当前版本的存档必须报错");
    assert!(err.to_string().contains("高于当前支持"), "{err}");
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

/// v2 档里的元组记录（`videos` / `video_pos` / `progress` / `cue_favs` / `listen_log`）
/// 必须搬进 v3 的具名结构体，一个字段都不能掉。
#[test]
fn v2_tuple_records_lift_into_named_fields() {
    let raw = r#"{
      "v": 2,
      "videos": [["D:\\a.mp4", "a.mp4"]],
      "video_pos": [["D:\\a.mp4", 42.5]],
      "progress": [["ep-1", 0.75]],
      "cue_favs": [["节目 A", "第 1 集", "hello world"]],
      "listen_log": [[1700000000000, 120, "show-a", "ep-9"]]
    }"#;
    let s = parse(raw).expect("v2 档必须能读");
    assert_eq!(s.v, SCHEMA);
    assert_eq!(s.videos[0].path, "D:\\a.mp4");
    assert_eq!(s.videos[0].name, "a.mp4");
    assert_eq!(s.video_pos[0].id, "D:\\a.mp4");
    assert!((s.video_pos[0].pos - 42.5).abs() < 1e-6);
    assert_eq!(s.progress[0].id, "ep-1");
    assert!((s.progress[0].pos - 0.75).abs() < 1e-6);
    assert_eq!(s.cue_favs[0].show, "节目 A");
    assert_eq!(s.cue_favs[0].ep, "第 1 集");
    assert_eq!(s.cue_favs[0].text, "hello world");
    assert_eq!(s.listen_log[0].at, 1700000000000);
    assert_eq!(s.listen_log[0].secs, 120);
    assert_eq!(s.listen_log[0].show, "show-a");
    assert_eq!(s.listen_log[0].ep, "ep-9");
}

/// 同一条表里混着新对象与老元组（半升级的档、或者手工改过的档）也要读得出来。
#[test]
fn mixed_object_and_tuple_records_both_read() {
    let raw = r#"{
      "v": 3,
      "listen_log": [
        {"at": 1700000000000, "secs": 60, "show": "s1", "ep": "e1"},
        [1700000001000, 30, "s2", "e2"]
      ],
      "progress": [{"id": "ep-a", "pos": 12.0}, ["ep-b", 34.0]]
    }"#;
    let s = parse(raw).expect("混合形状应能读");
    assert_eq!(s.listen_log.len(), 2);
    assert_eq!(s.listen_log[0].ep, "e1");
    assert_eq!(s.listen_log[1].ep, "e2");
    assert_eq!(s.progress.len(), 2);
    assert_eq!(s.progress[1].id, "ep-b");
    assert!((s.progress[1].pos - 34.0).abs() < 1e-6);
}

/// v3 写出去必须是**对象**形状：字段名是契约，人肉改档时不用数字典。
#[test]
fn v3_writes_named_objects() {
    let s = Saved {
        listen_log: vec![ListenEntry {
            at: 1,
            secs: 2,
            show: "s".into(),
            ep: "e".into(),
        }],
        progress: vec![PosItem {
            id: "ep".into(),
            pos: 3.5,
        }],
        videos: vec![VideoItem {
            path: "p".into(),
            name: "n".into(),
        }],
        cue_favs: vec![CueFav {
            show: "s".into(),
            ep: "e".into(),
            text: "t".into(),
        }],
        ..Default::default()
    };
    let v = serde_json::to_value(&s).expect("序列化");
    assert!(
        v["listen_log"][0].get("ep").is_some(),
        "listen_log 应是对象"
    );
    assert!(v["progress"][0].get("id").is_some(), "progress 应是对象");
    assert!(v["videos"][0].get("path").is_some(), "videos 应是对象");
    assert!(v["cue_favs"][0].get("text").is_some(), "cue_favs 应是对象");
    assert_eq!(v["v"], SCHEMA);
}

/// 缺少 `v` 的最老档按 v1 处理，不能因 `Saved.v` 默认值而绕过 v4 迁移。
#[test]
fn missing_version_still_runs_v4_migration() {
    let raw = r#"{"off_modules":["compass","folder"]}"#;
    let s = parse(raw).expect("无 v 老档应能迁移");
    assert_eq!(s.off_modules, vec!["discover", "local"]);
    assert_eq!(s.v, SCHEMA);
}

/// v3 → v4：旧版图标名模块 id 折成真壳语义 id 并去重，同时补订阅自动化字段默认值。
#[test]
fn v3_off_modules_migrate_to_shell_ids() {
    let raw = r#"{"v":3,"off_modules":["compass","folder","list","chart","star","note","modes",
        "compass","discover","liveAsr"]}"#;
    let s = parse(raw).expect("v3 档应能迁移");
    assert_eq!(
        s.off_modules,
        vec![
            "discover",
            "local",
            "queue",
            "stats",
            "favorites",
            "notes",
            "listening",
            "liveAsr"
        ]
    );
    assert!(!s.auto_download);
    assert_eq!(s.auto_download_count, 1);
    assert!(s.auto_keep_favorites);
    assert_eq!(s.auto_cap_mb, 2048);
    assert!(s.auto_notify);
    assert_eq!(s.v, SCHEMA);
}

/// 节目级偏好：旧档没有 `show_prefs` 时补空表；异常值按真壳范围归一化。
#[test]
fn show_prefs_default_and_normalize() {
    let s = parse(r#"{"v":4,"favorites":[]}"#).expect("旧档没有 show_prefs 也要能读");
    assert!(s.show_prefs.is_empty());
    let mut m = std::collections::HashMap::new();
    m.insert(
        "the-daily".to_string(),
        ShowPref {
            speed: f32::NAN,
            auto_download: false,
            notify: true,
            skip_intro: 9999,
            skip_outro: 12,
            eq: 99,
        }
        .normalized(),
    );
    assert_eq!(m["the-daily"].speed, 0.0);
    assert!(!m["the-daily"].auto_download);
    assert_eq!(m["the-daily"].skip_intro, 600);
    assert_eq!(m["the-daily"].skip_outro, 12);
    assert_eq!(
        m["the-daily"].eq,
        super::EQ_PRESET_MAX,
        "越界音效预设夹回上限"
    );
    // 老档里的 show_prefs 条目没有 eq 字段：缺省为原声 0
    let old = parse(r#"{"v":4,"show_prefs":{"s":{"speed":1.25,"skip_intro":10}}}"#)
        .expect("旧 ShowPref 也要能读");
    assert_eq!(old.show_prefs["s"].eq, 0);
    assert_eq!(old.show_prefs["s"].speed, 1.25);
    let low = ShowPref {
        speed: 0.1,
        ..ShowPref::default()
    }
    .normalized();
    assert_eq!(low.speed, 0.5);
    let high = ShowPref {
        speed: 9.0,
        ..ShowPref::default()
    }
    .normalized();
    assert_eq!(high.speed, 3.0);
    let d = ShowPref::default();
    assert_eq!((d.speed, d.auto_download, d.notify), (0.0, true, true));
}

#[test]
fn merge_saved_unions_data_and_keeps_local_preferences() {
    let mut local = Saved {
        favorites: vec!["a".into()],
        subscribed: vec!["s1".into()],
        progress: vec![PosItem {
            id: "ep1".into(),
            pos: 10.,
        }],
        ai_key: "local-key".into(),
        speed: 1.5,
        ..Saved::default()
    };
    local.notes.push(NoteSaved {
        title: "本地".into(),
        body: "b".into(),
        ..Default::default()
    });
    let mut incoming = Saved {
        favorites: vec!["b".into(), "a".into()],
        subscribed: vec!["s2".into()],
        progress: vec![
            PosItem {
                id: "ep1".into(),
                pos: 42.,
            },
            PosItem {
                id: "ep2".into(),
                pos: 5.,
            },
        ],
        ai_key: "remote-key".into(),
        speed: 2.0,
        theme_name: "glass2".into(),
        ..Saved::default()
    };
    incoming.notes.push(NoteSaved {
        title: "远端".into(),
        body: "c".into(),
        ..Default::default()
    });
    local.cue_favs.push(CueFav {
        show: "show".into(),
        ep: "ep1".into(),
        text: "local line".into(),
    });
    incoming.cue_favs.push(CueFav {
        show: "show".into(),
        ep: "ep1".into(),
        text: "local line".into(),
    });
    incoming.cue_favs.push(CueFav {
        show: "show".into(),
        ep: "ep2".into(),
        text: "remote line".into(),
    });
    let merged = merge_saved(&local, &incoming);
    assert_eq!(merged.favorites, vec!["a".to_string(), "b".to_string()]);
    assert_eq!(merged.subscribed, vec!["s1".to_string(), "s2".to_string()]);
    assert_eq!(
        merged.progress.iter().find(|p| p.id == "ep1").unwrap().pos,
        42.
    );
    assert!(merged.progress.iter().any(|p| p.id == "ep2"));
    assert_eq!(merged.notes.len(), 2);
    assert_eq!(merged.cue_favs.len(), 2, "句子收藏也要并集合并");
    assert!(merged.cue_favs.iter().any(|c| c.ep == "ep2"));
    assert_eq!(merged.ai_key, "local-key", "密钥不能被同步覆盖");
    assert_eq!(merged.speed, 1.5, "本地改过的设置保留");
    assert_eq!(merged.theme_name, "glass2", "本地默认值可由导入补齐");
}
