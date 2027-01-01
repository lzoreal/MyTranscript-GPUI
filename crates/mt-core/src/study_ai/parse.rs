//! 解析：模型文本（可能裹围栏、带开场白）→ 结构体，一律容错。

use super::*;
/// 秒解析：`studyClockSeconds` 的 Rust 版。
pub fn clock_seconds(v: &Value) -> Option<f64> {
    match v {
        Value::Number(n) => n.as_f64().map(|x| x.max(0.0)),
        Value::String(t) => {
            let t = t.trim().trim_matches(['[', ']'].as_slice());
            if t.is_empty() {
                return None;
            }
            let mut total = 0.0;
            let parts: Vec<&str> = t.split(':').collect();
            if parts.len() > 3 {
                return None;
            }
            for p in &parts {
                let n: f64 = p.trim().parse().ok()?;
                if n < 0.0 {
                    return None;
                }
                total = total * 60.0 + n;
            }
            Some(total)
        }
        _ => None,
    }
}

fn clock(v: &Value, key: &str) -> Option<f64> {
    // 真壳依次试 start / time / timestamp（topic）与 start / from（ad）
    let keys: [&str; 3] = match key {
        "start" => ["start", "time", "timestamp"],
        _ => ["end", "to", "duration"],
    };
    keys.iter().find_map(|k| v.get(*k).and_then(clock_seconds))
}

/// 剥围栏 + 取最外层花括号，失败就 `None`（调用方退 `raw`）。
pub fn parse_object(text: &str) -> Option<Value> {
    let t = text.trim();
    let t = if let Some(rest) = t.strip_prefix("```") {
        let rest = rest.trim_start_matches("json").trim_start_matches("JSON");
        let rest = rest.trim_start_matches('\n');
        match rest.rfind("```") {
            Some(i) => &rest[..i],
            None => rest,
        }
    } else {
        t
    };
    let t = t.trim();
    let a = t.find('{')?;
    let b = t.rfind('}')?;
    if b <= a {
        return None;
    }
    serde_json::from_str(&t[a..=b]).ok()
}

pub fn parse_current(text: &str) -> Current {
    let Some(v) = parse_object(text) else {
        return Current {
            raw: text.trim().to_string(),
            ..Default::default()
        };
    };
    if v.get("raw").is_some() {
        return Current {
            raw: s(&v, "raw"),
            ..Default::default()
        };
    }
    Current {
        translation: s(&v, "translation"),
        literal: s(&v, "literal"),
        explanation: s(&v, "explanation"),
        paraphrase: s(&v, "paraphrase"),
        grammar: arr(&v, "grammar")
            .iter()
            .map(|g| Grammar {
                point: s(g, "point"),
                detail: s(g, "detail"),
            })
            .filter(|g| !g.point.is_empty() || !g.detail.is_empty())
            .collect(),
        vocabulary: arr(&v, "vocabulary")
            .iter()
            .filter_map(VocabNote::from)
            .take(6)
            .collect(),
        phrases: arr(&v, "phrases")
            .iter()
            .filter_map(Phrase::from)
            .take(3)
            .collect(),
        raw: String::new(),
    }
}

pub fn parse_episode(text: &str) -> Episode {
    let Some(v) = parse_object(text) else {
        return Episode {
            raw: text.trim().to_string(),
            ..Default::default()
        };
    };
    Episode {
        summary: s(&v, "summary"),
        topics: arr(&v, "topics")
            .iter()
            .map(|t| Topic {
                title: {
                    let a = s(t, "title");
                    if a.is_empty() { s(t, "topic") } else { a }
                },
                start: clock(t, "start"),
                end: clock(t, "end"),
                summary: s(t, "summary"),
            })
            .filter(|t| !t.title.is_empty() || t.start.is_some())
            .collect(),
        ads: arr(&v, "ads")
            .iter()
            .map(|a| Ad {
                start: clock(a, "start"),
                end: clock(a, "end"),
                label: s(a, "label"),
            })
            .filter(|a| a.start.is_some() || a.end.is_some() || !a.label.is_empty())
            .collect(),
        key_points: arr(&v, "keyPoints")
            .iter()
            .filter_map(|x| x.as_str().map(str::trim).filter(|s| !s.is_empty()))
            .map(str::to_string)
            .collect(),
        vocabulary: arr(&v, "vocabulary")
            .iter()
            .filter_map(VocabNote::from)
            .collect(),
        phrases: arr(&v, "phrases").iter().filter_map(Phrase::from).collect(),
        hard_sentences: arr(&v, "hardSentences")
            .iter()
            .map(|h| HardSentence {
                en: s(h, "en"),
                zh: s(h, "zh"),
                why: s(h, "why"),
            })
            .filter(|h| !h.en.is_empty())
            .collect(),
        questions: arr(&v, "questions")
            .iter()
            .filter_map(|x| x.as_str().map(str::trim).filter(|s| !s.is_empty()))
            .map(str::to_string)
            .collect(),
        raw: String::new(),
    }
}

pub fn parse_answer(text: &str) -> Answer {
    let Some(v) = parse_object(text) else {
        return Answer {
            raw: text.trim().to_string(),
            ..Default::default()
        };
    };
    let answer = s(&v, "answer");
    if answer.is_empty() {
        return Answer {
            raw: text.trim().to_string(),
            ..Default::default()
        };
    }
    let mut cites: Vec<u32> = arr(&v, "cites")
        .iter()
        .filter_map(|x| {
            let n = match x {
                Value::Number(n) => n.as_f64(),
                Value::String(t) => t.trim().parse().ok(),
                _ => None,
            }?;
            if n.is_finite() && n > 0.0 {
                Some(n as u32)
            } else {
                None
            }
        })
        .collect();
    cites.sort_unstable();
    cites.dedup();
    cites.truncate(4);
    Answer {
        answer,
        cites,
        raw: String::new(),
    }
}
