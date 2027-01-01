//! 文字稿 JSON → 行模型（与 Android `TranscriptParser` 同口径，另兼容桌面 `segments[].start` 毫秒形）。
//!
//! 线上形状（Kotlin 侧 `TranscriptLine` 直接解析）：
//!
//! ```json
//! { "i": 0, "s": 1.2, "e": 5.4, "en": "Hello world.", "zh": "你好世界。",
//!   "w": [["Hello", 1.2, 1.8], ["world.", 1.8, 2.4]] }
//! ```
//!
//! 识别的输入形状：
//! - 顶层数组：`[{"t":1.5,"d":2.0,"en":"…","zh":"…"}]`
//! - `{"segments":[…]}`：Android 真实稿（`startTime/endTime` 秒 + `body` + `words[[text, startMs, durMs]]`），
//!   也兼容桌面稿（`start/end` 毫秒 + `text`）
//! - `{"lines":[…]} ` / `{"transcript":[…]} `：同顶层数组

use serde::{Deserialize, Serialize};
use serde_json::Value;

/// 词级时间戳；线上用三元组 `[text, startSec, endSec]`。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(from = "(String, f64, f64)", into = "(String, f64, f64)")]
pub struct WordTime {
    pub text: String,
    pub start: f64,
    pub end: f64,
}

impl From<(String, f64, f64)> for WordTime {
    fn from((text, start, end): (String, f64, f64)) -> Self {
        Self { text, start, end }
    }
}

impl From<WordTime> for (String, f64, f64) {
    fn from(w: WordTime) -> Self {
        (w.text, w.start, w.end)
    }
}

/// 一句文字稿（英文原文 + 中文译文 + 词级时间）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Line {
    #[serde(rename = "i")]
    pub index: usize,
    #[serde(rename = "s")]
    pub start: f64,
    #[serde(rename = "e")]
    pub end: f64,
    pub en: String,
    #[serde(default)]
    pub zh: String,
    #[serde(rename = "w", default)]
    pub words: Vec<WordTime>,
}

/// 解析文字稿 JSON；形状不认识时返回空表（与 Kotlin `parseLines` 一致），JSON 坏了才报错。
///
/// 解析分两层：
/// 1. `segments` 形状（真壳 / 远端稿 / 实验包）直接走共享内核 [`mt_core::transcript::parse`] ——
///    与桌面端同一份实现：零时长词簇均分、缺词时间按 Folia 口径补全、说话人推断都在那边；
/// 2. 移动端扩展的轻量形状（顶层数组 / `{"lines":[…]}` / `{"transcript":[…]}`）留在本文件，
///    只做基础解析。
pub fn parse_lines(raw: &str) -> Result<Vec<Line>, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err("empty transcript".into());
    }
    let v: Value = serde_json::from_str(trimmed).map_err(|e| format!("transcript JSON: {e}"))?;
    if let Some(doc) = mt_core::transcript::parse(trimmed) {
        return Ok(doc
            .cues
            .into_iter()
            .enumerate()
            .map(|(index, cue)| line_from_cue(index, cue))
            .collect());
    }
    match &v {
        Value::Array(items) => Ok(parse_simple_array(items)),
        Value::Object(root) => {
            let arr = root
                .get("lines")
                .and_then(Value::as_array)
                .or_else(|| root.get("transcript").and_then(Value::as_array));
            Ok(arr.map(|a| parse_simple_array(a)).unwrap_or_default())
        }
        _ => Ok(Vec::new()),
    }
}

/// 共享内核的 [`mt_core::transcript::Cue`] → 移动端线上行模型（`zh` 统一成空串，`end` 不小于 `start + 1s`）。
fn line_from_cue(index: usize, cue: mt_core::transcript::Cue) -> Line {
    let start = if cue.t.is_finite() { cue.t } else { 0.0 };
    let end = if cue.end.is_finite() && cue.end > start {
        cue.end
    } else {
        start + 1.0
    };
    Line {
        index,
        start,
        end,
        en: cue.en,
        zh: cue.zh.unwrap_or_default(),
        words: cue
            .words
            .into_iter()
            .map(|w| WordTime {
                text: w.text,
                start: w.s,
                end: w.e,
            })
            .collect(),
    }
}

fn parse_simple_array(items: &[Value]) -> Vec<Line> {
    let mut lines = Vec::with_capacity(items.len());
    for obj in items {
        if !obj.is_object() {
            continue;
        }
        let start = opt_double(obj, "t", opt_double(obj, "startTime", 0.0));
        let dur = opt_double(obj, "d", 1.0);
        let dur = if dur > 0.0 { dur } else { 1.0 };
        let mut en = opt_string(obj, "en");
        if en.trim().is_empty() {
            en = opt_string(obj, "text");
        }
        let zh = opt_string(obj, "zh");
        lines.push(Line {
            index: lines.len(),
            start,
            end: start + dur,
            words: build_words(&en, start, start + dur, &[]),
            en,
            zh,
        });
    }
    lines
}

/// 词级时间：词数对得上就用真实时间，否则在句内按词数均分（跨度下限 0.2 秒）。
fn build_words(en: &str, start: f64, end: f64, timings: &[(f64, f64)]) -> Vec<WordTime> {
    let tokens: Vec<&str> = en.split_whitespace().collect();
    if tokens.is_empty() {
        return Vec::new();
    }
    if timings.len() == tokens.len() {
        return tokens
            .iter()
            .zip(timings)
            .map(|(t, &(s, e))| WordTime {
                text: (*t).to_string(),
                start: s,
                end: e,
            })
            .collect();
    }
    let span = (end - start).max(0.2);
    let each = span / tokens.len() as f64;
    tokens
        .iter()
        .enumerate()
        .map(|(i, t)| WordTime {
            text: (*t).to_string(),
            start: start + each * i as f64,
            end: start + each * (i + 1) as f64,
        })
        .collect()
}

/// 原型里的 13 句双语示例；网络不可用或示例单集时仍能阅读。
pub fn sample_lines() -> Vec<Line> {
    const ROWS: [(&str, &str, f64); 13] = [
        (
            "So the scene that everyone remembers is the one we cut.",
            "所以所有人记得的那场戏，其实是我们删掉的。",
            6.0,
        ),
        (
            "We had it in the table read and it played fine.",
            "围读的时候它在，演得也还行。",
            6.0,
        ),
        (
            "But it made the ending land in the wrong place.",
            "但它让结尾落在了错的位置上。",
            7.0,
        ),
        (
            "You can still find the footage if you look hard enough.",
            "你要是真去找，素材还是能找到。",
            6.0,
        ),
        (
            "And people ask us about it more than anything else in the episode.",
            "而这一集里，被问得最多的就是它。",
            7.0,
        ),
        (
            "The truth is nobody planned to cut it.",
            "事实是没人打算删它。",
            6.0,
        ),
        (
            "It just stopped being the scene the show needed.",
            "它只是不再是这部剧需要的那场戏了。",
            7.0,
        ),
        (
            "That is how most of these decisions get made.",
            "大多数这种决定都是这么做的。",
            6.0,
        ),
        (
            "Not in a room with a whiteboard, but in the edit.",
            "不是在会议室的白板上，而是在剪辑台前。",
            7.0,
        ),
        (
            "We shot seventeen takes of the wedding.",
            "婚礼那场我们拍了十七条。",
            6.0,
        ),
        (
            "Take four is the one that made it in, and it was an accident.",
            "进正片的是第四条，而那是个意外。",
            7.0,
        ),
        (
            "Somebody dropped a glass and nobody stopped.",
            "有人打碎了一个杯子，没人喊停。",
            6.0,
        ),
        (
            "That is the version you have watched a hundred times.",
            "你看过一百遍的就是那一版。",
            7.0,
        ),
    ];
    let mut t = 0.0;
    ROWS.iter()
        .enumerate()
        .map(|(index, &(en, zh, d))| {
            let start = t;
            let end = t + d;
            t = end;
            Line {
                index,
                start,
                end,
                en: en.to_string(),
                zh: zh.to_string(),
                words: build_words(en, start, end, &[]),
            }
        })
        .collect()
}

// ---- org.json 口径的小工具：optDouble / optLong / optString 对 null、字符串数字都能读 ----

fn json_double(v: &Value) -> Option<f64> {
    match v {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse::<f64>().ok(),
        _ => None,
    }
}

fn opt_double(obj: &Value, key: &str, fallback: f64) -> f64 {
    obj.get(key).and_then(json_double).unwrap_or(fallback)
}

fn opt_string(obj: &Value, key: &str) -> String {
    match obj.get(key) {
        None | Some(Value::Null) => String::new(),
        Some(Value::String(s)) => s.clone(),
        Some(other) => other.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_simple_array_format() {
        let raw = r#"[{"t":1.5,"d":2.0,"en":"Hello world.","zh":"你好世界。"},{"startTime":3.5,"text":"Second line."}]"#;
        let lines = parse_lines(raw).unwrap();
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].index, 0);
        assert_eq!(lines[0].en, "Hello world.");
        assert_eq!(lines[0].zh, "你好世界。");
        assert_eq!(lines[0].words.len(), 2);
        assert!((lines[0].words[0].start - 1.5).abs() < 1e-6);
        assert!((lines[0].words[0].end - lines[0].words[0].start - 1.0).abs() < 1e-6);
        assert!((lines[0].words[1].end - 3.5).abs() < 1e-6);
        assert_eq!(lines[1].en, "Second line.");
        assert!((lines[1].start - 3.5).abs() < 1e-6);
        assert_eq!(lines[1].zh, "");
    }

    #[test]
    fn parses_lines_array_and_rejects_unknown_shape() {
        let from_lines = parse_lines(r#"{"lines":[{"t":0,"d":1,"en":"one","zh":"一"}]}"#).unwrap();
        assert_eq!(from_lines.len(), 1);
        assert!(parse_lines(r#"{"segments":[]}"#).unwrap().is_empty());
        // transcript 别名同口径
        let alias = parse_lines(r#"{"transcript":[{"t":0,"d":1,"en":"hi","zh":"嗨"}]}"#).unwrap();
        assert_eq!(alias.len(), 1);
    }

    #[test]
    fn parses_segments_with_body_and_words() {
        let raw = r#"{
            "segments": [
                {"startTime": 1.25, "endTime": 4.5, "body": "Hello brave world.\n你好世界。",
                 "words": [["Hello", 1250, 400], ["brave", 1650, 500], ["world.", 2150, 600]]},
                {"start": 5000, "end": 7000, "text": "Only English here."},
                {"start": 8000, "startTime": 9.0, "text": "times are weird"}
            ]
        }"#;
        let lines = parse_lines(raw).unwrap();
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0].en, "Hello brave world.");
        assert_eq!(lines[0].zh, "你好世界。");
        assert!((lines[0].start - 1.25).abs() < 1e-9);
        assert!((lines[0].end - 4.5).abs() < 1e-9);
        assert_eq!(lines[0].words.len(), 3);
        assert!((lines[0].words[1].start - 1.65).abs() < 1e-9);
        assert!((lines[0].words[1].end - 2.15).abs() < 1e-9);
        // start/end 毫秒形（桌面稿）：5.0 → 7.0 秒；没有词时间时按共享内核的 Folia 加权口径补全
        assert_eq!(lines[1].en, "Only English here.");
        assert!((lines[1].start - 5.0).abs() < 1e-9);
        assert!((lines[1].end - 7.0).abs() < 1e-9);
        assert_eq!(lines[1].words.len(), 3);
        assert!((lines[1].words[0].start - 5.0).abs() < 1e-9);
        assert!(lines[1].words.windows(2).all(|p| p[0].start < p[1].start));
        assert!(lines[1].words[2].end <= 7.0 + 1e-9);
        // 两种时间字段同时出现时 `start`（毫秒）优先于 `startTime`（秒）——桌面共享内核口径
        assert!((lines[2].start - 8.0).abs() < 1e-9);
    }

    #[test]
    fn bad_json_is_an_error_not_a_panic() {
        assert!(parse_lines("{not json").is_err());
        assert!(parse_lines("   ").is_err());
    }

    #[test]
    fn sample_transcript_is_usable_and_bilingual() {
        let lines = sample_lines();
        assert_eq!(lines.len(), 13);
        assert!(
            lines
                .iter()
                .all(|l| !l.en.trim().is_empty() && !l.zh.trim().is_empty() && !l.words.is_empty())
        );
        assert!(lines.windows(2).all(|p| p[1].start >= p[0].end));
        for (i, l) in lines.iter().enumerate() {
            assert_eq!(l.index, i);
        }
    }

    #[test]
    fn line_wire_roundtrip() {
        let lines = sample_lines();
        let json = serde_json::to_string(&lines).unwrap();
        assert!(json.contains(r#""i":0"#));
        assert!(json.contains(r#""w":[["So","#));
        let back: Vec<Line> = serde_json::from_str(&json).unwrap();
        assert_eq!(back, lines);
    }
}
