//! 「精听四步」纯逻辑（与 Android `Intensive` 同口径，提示文案逐字对齐桌面 `src/player/intensive.rs`）：
//! 盲听 / 看稿 / 跟读 / 复述；步骤推进与进度 / 笔记持久化编解码。

use serde::{Deserialize, Serialize};
use serde_json::Value;

/// 四步名称。
pub const NAMES: [&str; 4] = ["盲听", "看稿", "跟读", "复述"];

/// 每一步的提示文案。
pub const HINTS: [&str; 4] = [
    "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
    "恢复文字：对着当前句看一遍生词和连读。",
    "当前句连播 3 遍，跟着音频开口。",
    "合上文字，用一句话复述；写下来就存进本集笔记。",
];

/// 四步都完成后的提示。
pub const DONE_HINT: &str = "这集四步都走完了。可以重来，或去下一集。";

/// 当前步骤里第一个未完成的下标；四步都完成返回 `None`。
pub fn next_step(steps: &[bool]) -> Option<usize> {
    (0..4).find(|&i| !steps.get(i).copied().unwrap_or(false))
}

/// 已完成步数（只数前四步）。
pub fn done_count(steps: &[bool]) -> usize {
    (0..4)
        .filter(|&i| steps.get(i).copied().unwrap_or(false))
        .count()
}

/// 当前提示文案。
pub fn hint(steps: &[bool]) -> &'static str {
    match next_step(steps) {
        Some(i) => HINTS[i],
        None => DONE_HINT,
    }
}

/// 标记第 `index` 步（0..=3）为完成，返回新的四步状态（越界下标忽略）。
pub fn mark_step(steps: &[bool], index: i64) -> Vec<bool> {
    let mut out: Vec<bool> = (0..4)
        .map(|i| steps.get(i).copied().unwrap_or(false))
        .collect();
    if (0..=3).contains(&index) {
        out[index as usize] = true;
    }
    out
}

/// 归一化成固定 4 项（缺省补 false）。
pub fn normalize_steps(steps: Option<&[bool]>) -> Vec<bool> {
    (0..4)
        .map(|i| steps.and_then(|s| s.get(i)).copied().unwrap_or(false))
        .collect()
}

/// 持久化一集的四步进度。
pub fn encode_progress(entries: &[(String, Vec<bool>)]) -> String {
    let mut map = serde_json::Map::new();
    for (id, steps) in entries {
        let arr: Vec<bool> = (0..4)
            .map(|i| steps.get(i).copied().unwrap_or(false))
            .collect();
        map.insert(id.clone(), Value::from(arr));
    }
    Value::Object(map).to_string()
}

fn opt_bool(v: Option<&Value>) -> bool {
    match v {
        Some(Value::Bool(b)) => *b,
        Some(Value::String(s)) if s.eq_ignore_ascii_case("true") => true,
        _ => false,
    }
}

/// 解析进度：只保留至少完成一步的集，按文件里的键顺序返回。
pub fn decode_progress(raw: &str) -> Vec<(String, Vec<bool>)> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(Value::Object(root)) = serde_json::from_str::<Value>(raw) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for (id, v) in &root {
        let Value::Array(arr) = v else { continue };
        let steps: Vec<bool> = (0..4).map(|i| opt_bool(arr.get(i))).collect();
        if steps.iter().any(|&b| b) {
            out.push((id.clone(), steps));
        }
    }
    out
}

/// 本集精听笔记（复述文本）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct NoteItem {
    pub episode_id: String,
    pub title: String,
    pub body: String,
    #[serde(default)]
    pub at: i64,
}

/// 编码笔记数组（字段顺序 episodeId, title, body, at）。
pub fn encode_notes(notes: &[NoteItem]) -> String {
    serde_json::to_string(notes).unwrap_or_else(|_| "[]".into())
}

fn value_text(v: Option<&Value>) -> String {
    match v {
        None | Some(Value::Null) => String::new(),
        Some(Value::String(s)) => s.clone(),
        Some(other) => other.to_string(),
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

/// 解析笔记数组：episodeId/body trim 后非空才保留；title 缺省「精听复述」。
pub fn decode_notes(raw: &str) -> Vec<NoteItem> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(raw) else {
        return Vec::new();
    };
    let mut out = Vec::with_capacity(arr.len());
    for item in &arr {
        let Value::Object(o) = item else { continue };
        let episode_id = value_text(o.get("episodeId")).trim().to_string();
        let body = value_text(o.get("body")).trim().to_string();
        if episode_id.is_empty() || body.is_empty() {
            continue;
        }
        let title = match o.get("title") {
            None | Some(Value::Null) => "精听复述".to_string(),
            _ => value_text(o.get("title")),
        };
        out.push(NoteItem {
            episode_id,
            title,
            body,
            at: value_i64(o.get("at"), 0),
        });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn steps_and_hints_match_desktop_copy() {
        let mut steps = normalize_steps(None);
        assert_eq!(steps, vec![false; 4]);
        assert_eq!(next_step(&steps), Some(0));
        assert_eq!(hint(&steps), HINTS[0]);
        steps = mark_step(&steps, 0);
        assert_eq!(done_count(&steps), 1);
        assert_eq!(hint(&steps), HINTS[1]);
        steps = mark_step(&steps, 2);
        assert_eq!(done_count(&steps), 2);
        assert_eq!(next_step(&steps), Some(1));
        steps = mark_step(&mark_step(&steps, 1), 3);
        assert_eq!(done_count(&steps), 4);
        assert_eq!(next_step(&steps), None);
        assert_eq!(hint(&steps), DONE_HINT);
        assert_eq!(
            mark_step(&[true, false, false, false], 9),
            vec![true, false, false, false]
        );
        assert_eq!(
            normalize_steps(Some(&[true])),
            vec![true, false, false, false]
        );
    }

    #[test]
    fn progress_and_notes_codecs_roundtrip() {
        let progress = vec![
            ("ep1".to_string(), vec![true, false, true, false]),
            ("ep2".to_string(), vec![false, true, false, false]),
        ];
        let encoded = encode_progress(&progress);
        assert_eq!(
            encoded,
            r#"{"ep1":[true,false,true,false],"ep2":[false,true,false,false]}"#
        );
        assert_eq!(decode_progress(&encoded), progress);
        assert!(decode_progress("bad").is_empty());
        let all_false = encode_progress(&[("none".into(), vec![false; 4])]);
        assert!(decode_progress(&all_false).is_empty());

        let notes = vec![
            NoteItem {
                episode_id: "ep1".into(),
                title: "精听复述".into(),
                body: "一句话复述".into(),
                at: 100,
            },
            NoteItem {
                episode_id: "ep2".into(),
                title: "精听复述".into(),
                body: "另一句".into(),
                at: 200,
            },
        ];
        assert_eq!(decode_notes(&encode_notes(&notes)), notes);
        let partial =
            decode_notes(r#"[{"episodeId":"ep","body":" ok "},{"episodeId":"ep","body":""}]"#);
        assert_eq!(partial.len(), 1);
        assert_eq!(partial[0].title, "精听复述");
        assert_eq!(partial[0].body, "ok");
        assert!(decode_notes("bad").is_empty());
    }
}
