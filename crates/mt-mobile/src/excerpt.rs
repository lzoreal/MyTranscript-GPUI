//! 摘录本纯算法（与 Android `Excerpts` 同口径，上游对齐桌面 `mt_core::excerpt` / 真壳 distill）：
//! 「当前句前后各一句」取窗、空白压缩、句下标定位、上限 500、JSON 编解码。

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::transcript::Line;

/// 摘录本上限。
pub const EXCERPT_MAX: usize = 500;

/// 摘录本一条（对齐真壳 distill 的 cards[] 字段，并带 Android 需要的 episodeId / showName）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Excerpt {
    pub id: String,
    pub episode_id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub show_name: String,
    pub start: f64,
    pub end: f64,
    pub text: String,
    #[serde(default)]
    pub at: i64,
    #[serde(default)]
    pub clip: String,
}

/// 取窗结果：前后各一句拼成的正文与起止秒。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Window {
    pub text: String,
    pub start: f64,
    pub end: f64,
}

/// 当前时间落在哪一句：整数 `hint` 命中就直接认，否则扫到最后一个 `start <= time + 0.05` 的句。
pub fn cue_index_at(lines: &[Line], time_sec: f64, hint: Option<i64>) -> Option<usize> {
    if let Some(h) = hint
        && h >= 0
        && (h as usize) < lines.len()
    {
        return Some(h as usize);
    }
    let mut idx = None;
    for (i, line) in lines.iter().enumerate() {
        if line.start <= time_sec + 0.05 {
            idx = Some(i);
        } else {
            break;
        }
    }
    idx
}

/// Kotlin `String.trim()`（去掉 <= U+0020 的控制/空白字符）。
fn java_trim(s: &str) -> &str {
    s.trim_matches(|c: char| c <= ' ')
}

/// 折叠 ASCII 空白（`\s+` → 单个空格），与 Kotlin `replace(Regex("\\s+"), " ")` 对齐。
fn collapse_ws(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut in_ws = false;
    for c in java_trim(s).chars() {
        if matches!(c, ' ' | '\t' | '\n' | '\u{0b}' | '\u{0c}' | '\r') {
            if !in_ws {
                out.push(' ');
                in_ws = true;
            }
        } else {
            in_ws = false;
            out.push(c);
        }
    }
    out
}

/// 取窗：`idx` 前后各一句拼成一段，空白压成一个空格；越界返回 `None`。
pub fn window(lines: &[Line], idx: i64) -> Option<Window> {
    if idx < 0 || (idx as usize) >= lines.len() {
        return None;
    }
    let idx = idx as usize;
    let lo = idx.saturating_sub(1);
    let hi = (idx + 2).min(lines.len());
    let slice = &lines[lo..hi];
    let joined = slice
        .iter()
        .map(|l| l.en.as_str())
        .collect::<Vec<_>>()
        .join(" ");
    let text = collapse_ws(&joined);
    Some(Window {
        text,
        start: slice[0].start,
        end: slice[slice.len() - 1].end,
    })
}

/// 句尾：词级时间戳给不出就退到下一句起点，再不行按 +4 秒估。
pub fn cue_end(lines: &[Line], idx: i64) -> f64 {
    if idx < 0 || (idx as usize) >= lines.len() {
        return 0.0;
    }
    let idx = idx as usize;
    let line = &lines[idx];
    if let Some(w) = line.words.last()
        && w.end > line.start
    {
        return w.end;
    }
    if let Some(next) = lines.get(idx + 1) {
        return next.start;
    }
    line.start + 4.0
}

/// 新的在最前，上限 `max`（至少 1）条。
pub fn append(items: &[Excerpt], item: Excerpt, max: i64) -> Vec<Excerpt> {
    let cap = max.max(1) as usize;
    let mut out = Vec::with_capacity((items.len() + 1).min(cap));
    out.push(item);
    out.extend(items.iter().cloned());
    out.truncate(cap);
    out
}

fn base36(n: i64) -> String {
    if n == 0 {
        return "0".into();
    }
    const DIGITS: &[u8; 36] = b"0123456789abcdefghijklmnopqrstuvwxyz";
    let mut v = n;
    let mut out: Vec<u8> = Vec::new();
    while v > 0 {
        out.push(DIGITS[(v % 36) as usize]);
        v /= 36;
    }
    out.reverse();
    String::from_utf8(out).unwrap_or_default()
}

/// 本机摘录 id：`dst-<base36 时间戳>-<4 位十六进制>`。
pub fn new_id(now_ms: i64, nonce: i64) -> String {
    format!("dst-{}-{:04x}", base36(now_ms), nonce & 0xffff)
}

/// 编码为摘录数组 JSON（字段顺序 id, episodeId, title, showName, start, end, text, at, clip）。
pub fn encode(items: &[Excerpt]) -> String {
    serde_json::to_string(items).unwrap_or_else(|_| "[]".into())
}

fn value_text(v: Option<&Value>) -> String {
    match v {
        None | Some(Value::Null) => String::new(),
        Some(Value::String(s)) => s.clone(),
        Some(other) => other.to_string(),
    }
}

fn value_f64(v: Option<&Value>, fallback: f64) -> f64 {
    match v {
        Some(Value::Number(n)) => n.as_f64().unwrap_or(fallback),
        Some(Value::String(s)) => s.trim().parse::<f64>().unwrap_or(fallback),
        _ => fallback,
    }
}

fn value_i64(v: Option<&Value>, fallback: i64) -> i64 {
    match v {
        Some(Value::Number(n)) => n
            .as_i64()
            .or_else(|| n.as_f64().map(|f| f as i64))
            .unwrap_or(fallback),
        Some(Value::String(s)) => s.trim().parse::<i64>().unwrap_or(fallback),
        _ => fallback,
    }
}

/// 解析摘录数组 JSON（字段缺失 / 为空 / 时间 NaN 的项跳过，最多取 500 条）。
pub fn decode(raw: &str) -> Vec<Excerpt> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(raw) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(arr.len());
    for item in &arr {
        let Value::Object(o) = item else { continue };
        let id = value_text(o.get("id")).trim().to_string();
        let mut episode_id = value_text(o.get("episodeId"));
        if episode_id.trim().is_empty() {
            episode_id = value_text(o.get("ep"));
        }
        let episode_id = episode_id.trim().to_string();
        let text = value_text(o.get("text"));
        if id.is_empty() || episode_id.is_empty() || text.is_empty() {
            continue;
        }
        let start = value_f64(o.get("start"), 0.0);
        let end = value_f64(o.get("end"), start);
        if start.is_nan() || end.is_nan() {
            continue;
        }
        let mut show_name = value_text(o.get("showName"));
        if show_name.trim().is_empty() {
            show_name = value_text(o.get("show"));
        }
        out.push(Excerpt {
            id,
            episode_id,
            title: value_text(o.get("title")),
            show_name,
            start,
            end,
            text,
            at: value_i64(o.get("at"), 0),
            clip: value_text(o.get("clip")),
        });
    }
    out.truncate(EXCERPT_MAX);
    out
}

/// 导出文件形状：`{"version":1,"exportedAt":…,"cards":[…]}`。
pub fn export_json(items: &[Excerpt], exported_at: i64) -> String {
    let mut root = serde_json::Map::new();
    root.insert("version".into(), Value::from(1));
    root.insert("exportedAt".into(), Value::from(exported_at));
    let cards = serde_json::to_value(items).unwrap_or(Value::Array(Vec::new()));
    root.insert("cards".into(), cards);
    Value::Object(root).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::transcript::WordTime;

    fn line(index: usize, start: f64, end: f64, en: &str) -> Line {
        Line {
            index,
            start,
            end,
            en: en.into(),
            zh: String::new(),
            words: Vec::new(),
        }
    }

    #[test]
    fn cue_index_honours_hint_and_falls_back() {
        let lines = vec![
            line(0, 0.0, 4.0, "a"),
            line(1, 5.0, 9.0, "b"),
            line(2, 10.0, 14.0, "c"),
        ];
        assert_eq!(cue_index_at(&lines, -0.04, None), Some(0));
        assert_eq!(cue_index_at(&lines, -1.0, None), None);
        assert_eq!(cue_index_at(&lines, 6.0, None), Some(1));
        assert_eq!(cue_index_at(&lines, 99.0, None), Some(2));
        assert_eq!(cue_index_at(&lines, 0.0, Some(1)), Some(1));
        assert_eq!(cue_index_at(&lines, 6.0, Some(9)), Some(1));
        assert_eq!(cue_index_at(&lines, 12.0, Some(-1)), Some(2));
    }

    #[test]
    fn window_joins_neighbours_and_collapses_whitespace() {
        let lines = vec![
            line(0, 0.0, 4.0, "First sentence."),
            line(1, 5.0, 9.0, "Second sentence."),
            line(2, 10.0, 14.0, "Third sentence."),
        ];
        let w = window(&lines, 1).unwrap();
        assert_eq!(w.text, "First sentence. Second sentence. Third sentence.");
        assert_eq!((w.start, w.end), (0.0, 14.0));
        assert_eq!(
            window(&lines, 0).unwrap().text,
            "First sentence. Second sentence."
        );
        assert!(window(&lines, 3).is_none());
        assert!(window(&lines, -1).is_none());
        let messy = vec![line(0, 0.0, 1.0, "  a   b\n c  ")];
        assert_eq!(window(&messy, 0).unwrap().text, "a b c");
    }

    #[test]
    fn cue_end_prefers_word_tail_then_next_start_then_four_seconds() {
        let mut first = line(0, 0.0, 4.0, "Hello world");
        first.words = vec![
            WordTime {
                text: "Hello".into(),
                start: 0.0,
                end: 0.5,
            },
            WordTime {
                text: "world".into(),
                start: 0.5,
                end: 1.25,
            },
        ];
        let lines = vec![first, line(1, 5.0, 9.0, "Next")];
        assert_eq!(cue_end(&lines, 0), 1.25);
        assert_eq!(cue_end(&lines, 1), 9.0);
        assert_eq!(cue_end(&lines, 2), 0.0);
        let mut no_adv = line(0, 2.0, 4.0, "Hi");
        no_adv.words = vec![WordTime {
            text: "Hi".into(),
            start: 2.0,
            end: 2.0,
        }];
        let lines2 = vec![no_adv, line(1, 5.0, 9.0, "Next")];
        assert_eq!(cue_end(&lines2, 0), 5.0);
        let solo = vec![line(0, 2.0, 4.0, "Hi")];
        assert_eq!(cue_end(&solo, 0), 6.0);
    }

    #[test]
    fn append_caps_newest_first() {
        let ex = |id: &str| Excerpt {
            id: id.into(),
            episode_id: "ep".into(),
            title: String::new(),
            show_name: String::new(),
            start: 0.0,
            end: 1.0,
            text: "t".into(),
            at: 0,
            clip: String::new(),
        };
        let items: Vec<Excerpt> = (1..=3).map(|i| ex(&format!("old{i}"))).collect();
        let out = append(&items, ex("new"), 3);
        let ids: Vec<&str> = out.iter().map(|e| e.id.as_str()).collect();
        assert_eq!(ids, vec!["new", "old1", "old2"]);
        let full: Vec<Excerpt> = (1..=EXCERPT_MAX).map(|i| ex(&format!("e{i}"))).collect();
        let capped = append(&full, ex("fresh"), EXCERPT_MAX as i64);
        assert_eq!(capped.len(), EXCERPT_MAX);
        assert_eq!(capped[0].id, "fresh");
    }

    #[test]
    fn new_id_has_expected_shape() {
        let id = new_id(1_700_000_000_000, 0xABCD);
        assert!(id.starts_with("dst-"));
        assert!(id.ends_with("-abcd"));
        assert_eq!(new_id(0, 1), "dst-0-0001");
    }

    #[test]
    fn encode_decode_roundtrip_and_aliases() {
        let items = vec![Excerpt {
            id: "dst-1-0001".into(),
            episode_id: "ep1".into(),
            title: "Title".into(),
            show_name: "Show".into(),
            start: 5.0,
            end: 9.0,
            text: "hello".into(),
            at: 1_700_000_000_000,
            clip: String::new(),
        }];
        assert_eq!(decode(&encode(&items)), items);
        assert!(decode("not json").is_empty());
        assert!(decode("  ").is_empty());
        let partial = r#"[{"id":"a","ep":"ep","text":"ok"},{"id":"b","episodeId":"ep"},{"id":"","episodeId":"ep","text":"x"}]"#;
        let got = decode(partial);
        assert_eq!(got.len(), 1);
        assert_eq!(got[0].id, "a");
        assert_eq!(got[0].episode_id, "ep");
        assert_eq!(got[0].end, 0.0);
        let export: Value = serde_json::from_str(&export_json(&items, 123456)).unwrap();
        assert_eq!(export["version"], 1);
        assert_eq!(export["exportedAt"], 123456);
        assert_eq!(export["cards"][0]["text"], "hello");
    }
}
