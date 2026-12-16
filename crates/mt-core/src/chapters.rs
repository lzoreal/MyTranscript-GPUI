//! 远程章节 JSON 解析（Podcasting 2.0 `podcast:chapters` URL）。
//!
//! 支持三种真实世界形状：
//! - Podcast Index / 简版：`[{"startTime":12,"title":"..."}]`
//! - 对象包裹：`{"chapters":[{"startTime":12,"title":"..."}]}`
//! - Podlove JSON：`{"version":"1.2.0","chapters":[{"start":"00:00:12.000","title":"..."}]}`
//!
//! 纯解析，不碰网络/文件（IO 在 `src/feed.rs` + `src/app/chapters.rs`）。

use crate::models::Chapter;

fn parse_time(v: &serde_json::Value) -> Option<f32> {
    if let Some(n) = v.as_f64() {
        return Some((n.max(0.0)) as f32);
    }
    let s = v.as_str()?.trim();
    if s.is_empty() {
        return None;
    }
    if let Ok(n) = s.parse::<f64>() {
        return Some((n.max(0.0)) as f32);
    }
    let parts: Vec<&str> = s.split(':').collect();
    if parts.len() > 3 {
        return None;
    }
    let mut total = 0.0f64;
    for p in parts {
        let n = p.trim().parse::<f64>().ok()?;
        if n < 0.0 {
            return None;
        }
        total = total * 60.0 + n;
    }
    Some(total as f32)
}

/// 把远程章节 JSON 解析成 `Chapter` 列表（过滤空标题/不可解析起点，按起点稳定排序）。
pub fn parse_chapters_json(raw: &str) -> Vec<Chapter> {
    let Ok(root) = serde_json::from_str::<serde_json::Value>(raw) else {
        return Vec::new();
    };
    let arr = if let Some(a) = root.as_array() {
        a
    } else if let Some(a) = root.get("chapters").and_then(|v| v.as_array()) {
        a
    } else {
        return Vec::new();
    };
    let mut out: Vec<Chapter> = Vec::new();
    for item in arr {
        let Some(obj) = item.as_object() else {
            continue;
        };
        let title = obj
            .get("title")
            .or_else(|| obj.get("name"))
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if title.is_empty() {
            continue;
        }
        let start_v = obj
            .get("startTime")
            .or_else(|| obj.get("start"))
            .or_else(|| obj.get("time"));
        let Some(start) = start_v.and_then(parse_time) else {
            continue;
        };
        out.push(Chapter { start, title });
    }
    out.sort_by(|a, b| {
        a.start
            .partial_cmp(&b.start)
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_podcast_index_array() {
        let v = parse_chapters_json(
            r#"[{"startTime":0,"title":"Intro"},{"startTime":65.5,"title":"News"}]"#,
        );
        assert_eq!(v.len(), 2);
        assert_eq!(v[0].title, "Intro");
        assert!((v[1].start - 65.5).abs() < 0.01);
    }

    #[test]
    fn parses_podlove_clock_strings() {
        let raw = r#"{"version":"1.2.0","chapters":[
            {"start":"00:01:02.500","title":"第二段"},
            {"start":"00:00:00","title":"开场"},
            {"start":"bad","title":"坏时间"},
            {"start":"00:02:00","title":"  "}
        ]}"#;
        let v = parse_chapters_json(raw);
        assert_eq!(v.len(), 2);
        assert_eq!(v[0].title, "开场");
        assert!(v[1].start > 62.4 && v[1].start < 62.6);
    }

    #[test]
    fn rejects_empty_or_garbage() {
        assert!(parse_chapters_json("not json").is_empty());
        assert!(parse_chapters_json(r#"{"chapters":[]}"#).is_empty());
        assert!(parse_chapters_json(r#"[{"start":5,"title":""}]"#).is_empty());
    }
}
