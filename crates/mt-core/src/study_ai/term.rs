//! 术语与正文匹配：生词 / 短语在摘要里高亮用。

use super::*;

// ———————————————— 正文标记（真壳 `vocab-mark` / `study-kind-*`） ————————————————

/// 一份分析结果里的「词/短语 → kind」。
///
/// 对齐真壳 `studyTranscriptMarkData`：当前句看 `data.vocabulary` / `data.phrases`，
/// 整集看同一层（真壳把整集结果扁平存在 `data` 里）。词条没有 kind 就是空串。
pub fn terms_of_data(data: &Value) -> Vec<(String, String)> {
    let mut out = Vec::new();
    if let Some(list) = data.get("vocabulary").and_then(|v| v.as_array()) {
        for it in list {
            if let Some(w) = it.get("word").and_then(|v| v.as_str()) {
                let k = it.get("kind").and_then(|v| v.as_str()).unwrap_or("");
                if !w.trim().is_empty() {
                    out.push((w.to_string(), k.to_string()));
                }
            }
        }
    }
    if let Some(list) = data.get("phrases").and_then(|v| v.as_array()) {
        for it in list {
            if let Some(w) = it.get("phrase").and_then(|v| v.as_str()) {
                let k = it.get("kind").and_then(|v| v.as_str()).unwrap_or("");
                if !w.trim().is_empty() {
                    out.push((w.to_string(), k.to_string()));
                }
            }
        }
    }
    out
}

/// kind → 真壳的 class 后缀（`study-kind-<x>`）。
/// 真壳认 `slang` / `idiom` / `phrasal verb` / `collocation`，其余非空一律当 `phrase`。
pub fn kind_class(kind: &str) -> Option<&'static str> {
    let k = kind.trim().to_ascii_lowercase();
    match k.as_str() {
        "" => None,
        "slang" => Some("slang"),
        "idiom" => Some("idiom"),
        "phrasal" | "phrasal verb" | "phrasal-verb" => Some("phrasal"),
        "collocation" => Some("collocation"),
        _ => Some("phrase"),
    }
}

/// 一串词里连续 1–6 个拼起来命中术语表的那些，返回每个词命中的 (表内 key, kind)。
///
/// 与真壳 `studyApplyWordMarks` 同口径：key 是 `clean`（宿主 `cleanWord`：
/// 只留字母/撇号/连字符、去首尾、小写）——**空格会被删掉**，所以短语
/// 「best friends」的 key 是 `bestfriends`，拼接时同样不加分隔。
/// 两遍：先逐个单词记号，再让短语（≥2 词）整段覆盖。
pub fn match_terms(
    words: &[String],
    terms: &std::collections::HashMap<String, String>,
) -> Vec<Option<(String, String)>> {
    let mut hits: Vec<Option<(String, String)>> = vec![None; words.len()];
    if terms.is_empty() {
        return hits;
    }
    let low: Vec<String> = words
        .iter()
        .map(|w| crate::study::clean(w).unwrap_or_default())
        .collect();
    for (i, w) in low.iter().enumerate() {
        if w.is_empty() {
            continue;
        }
        if let Some(kind) = terms.get(w) {
            hits[i] = Some((w.clone(), kind.clone()));
        }
    }
    for i in 0..words.len() {
        if low[i].is_empty() {
            continue;
        }
        let mut joined = low[i].clone();
        for len in 2..=6usize {
            if i + len > words.len() {
                break;
            }
            if low[i + len - 1].is_empty() {
                break;
            }
            joined.push_str(&low[i + len - 1]);
            // 真壳 `phraseItem` 只认含空白的短语；单词命中在上一步
            if let Some(kind) = terms.get(&joined) {
                for slot in hits.iter_mut().take(i + len).skip(i) {
                    *slot = Some((joined.clone(), kind.clone()));
                }
            }
        }
    }
    hits
}
