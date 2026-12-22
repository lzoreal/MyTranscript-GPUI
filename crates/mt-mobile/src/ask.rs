//! 「本集问答」本地检索纯逻辑（与 Android `EpisodeAsk` 同口径）：检索原话打分、
//! 上下文挑取、提示词拼装、时间点解析、引用拆分与高亮区间。不依赖平台库。

use serde::{Deserialize, Serialize};

/// 一条问答检索输入：起止秒、原文、中文译文（可空）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AskCue {
    pub start: f64,
    pub end: f64,
    pub text: String,
    #[serde(default)]
    pub zh: String,
}

/// 一条问答检索命中；`score` 越大越靠前，同分按时间升序。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AskHit {
    pub index: usize,
    pub start: f64,
    pub end: f64,
    pub text: String,
    pub zh: String,
    pub score: i32,
}

/// 送给模型的原话段数上限（本地检索面板取前 6 条命中展示）。
pub const ASK_TOP: usize = 8;
/// 面板命中行展示上限（对齐真壳 ask_search 的 take(6)）。
pub const HIT_ROWS: usize = 6;
/// 真壳 `ASK_SYSTEM`（逐字，含换行）。
pub const ASK_SYSTEM: &str = "你是播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面标出来源时间点，格式必须是 [m:ss] 或 [h:mm:ss]。\n3. 片段里没有相关信息时，直接回答「这集里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。";

pub fn has_cjk(text: &str) -> bool {
    mt_core::ask::has_cjk(text)
}

/// 真壳 `queryTerms`：返回（整句、词表），词表已去重且保序。
pub fn query_terms(query: &str) -> (String, Vec<String>) {
    mt_core::ask::query_terms(query)
}

fn as_core_cues(cues: &[AskCue]) -> Vec<(f64, f64, String, String)> {
    cues.iter()
        .map(|c| (c.start, c.end, c.text.clone(), c.zh.clone()))
        .collect()
}

fn from_core_hit(h: mt_core::ask::Hit) -> AskHit {
    AskHit {
        index: h.index,
        start: h.start,
        end: h.end,
        text: h.text,
        zh: h.zh,
        score: h.score,
    }
}

fn as_core_hits(hits: &[AskHit]) -> Vec<mt_core::ask::Hit> {
    hits.iter()
        .map(|h| mt_core::ask::Hit {
            index: h.index,
            start: h.start,
            end: h.end,
            text: h.text.clone(),
            zh: h.zh.clone(),
            score: h.score,
        })
        .collect()
}

pub fn search(cues: &[AskCue], query: &str) -> Vec<AskHit> {
    mt_core::ask::search(&as_core_cues(cues), query)
        .into_iter()
        .map(from_core_hit)
        .collect()
}

pub fn pick_context(cues: &[AskCue], query: &str, limit: usize) -> Vec<AskHit> {
    mt_core::ask::pick_context(&as_core_cues(cues), query, limit)
        .into_iter()
        .map(from_core_hit)
        .collect()
}

pub fn build_prompt(question: &str, hits: &[AskHit]) -> String {
    mt_core::ask::build_prompt(question, &as_core_hits(hits))
}

pub fn clock_label(sec: f64) -> String {
    mt_core::ask::clock_label(sec)
}

pub fn parse_clock(text: &str) -> Option<f64> {
    mt_core::ask::parse_clock(text)
}

pub fn split_citations(answer: &str) -> Vec<(String, Option<f64>)> {
    mt_core::ask::split_citations(answer)
}

pub fn highlight_ranges(text: &str, query: &str) -> Vec<(usize, usize)> {
    let (_, terms) = query_terms(query);
    if terms.is_empty() || text.is_empty() {
        return Vec::new();
    }
    let low: Vec<u16> = text.to_lowercase().encode_utf16().collect();
    let text_len = text.encode_utf16().count();
    let mut out: Vec<(usize, usize)> = Vec::new();
    for t in &terms {
        if t.is_empty() {
            continue;
        }
        let needle: Vec<u16> = t.encode_utf16().collect();
        if needle.len() > low.len() {
            continue;
        }
        let mut from = 0usize;
        while from < low.len() {
            let Some(rel) = find_units(&low[from..], &needle) else {
                break;
            };
            let pos = from + rel;
            let end = pos + needle.len();
            if end <= text_len {
                out.push((pos, end));
            }
            from = (pos + 1).max(end);
        }
    }
    out.sort_by_key(|r| r.0);
    out
}

fn find_units(hay: &[u16], needle: &[u16]) -> Option<usize> {
    if needle.is_empty() || needle.len() > hay.len() {
        return None;
    }
    (0..=hay.len() - needle.len()).find(|&i| hay[i..i + needle.len()] == *needle)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn english_terms_ignore_short_and_punctuation() {
        let (phrase, terms) = query_terms("  What is  AI, really? ");
        assert_eq!(phrase, "what is ai, really?");
        assert_eq!(terms, vec!["what", "is", "ai", "really"]);
    }

    #[test]
    fn chinese_terms_strip_noise_and_expand_chunks() {
        let (cleaned, terms) = query_terms("这集里提到的播客主是谁");
        assert!(!cleaned.contains("这集"));
        assert!(terms.iter().any(|t| t == "播客主"));
        let mut dedup = terms.clone();
        dedup.dedup();
        assert_eq!(dedup.len(), terms.len());
    }

    #[test]
    fn search_scores_and_orders() {
        let cues = vec![
            AskCue {
                start: 30.0,
                end: 35.0,
                text: "The guest talks about coffee.".into(),
                zh: "嘉宾聊到了咖啡。".into(),
            },
            AskCue {
                start: 10.0,
                end: 12.0,
                text: "We love coffee, coffee everywhere.".into(),
                zh: "".into(),
            },
        ];
        let hits = search(&cues, "coffee");
        assert_eq!(hits.len(), 2);
        assert_eq!(hits[0].index, 1);
        // 单个词表项只按「是否命中」计分，不按出现次数；同分按时间升序
        assert_eq!(hits[0].score, hits[1].score);
        let ctx = pick_context(&cues, "coffee", 1);
        assert_eq!(ctx.len(), 1);
        assert!(ctx[0].text.starts_with("We love coffee"));
    }

    #[test]
    fn clocks_and_citations() {
        assert_eq!(clock_label(0.0), "0:00");
        assert_eq!(clock_label(75.9), "1:15");
        assert_eq!(clock_label(3725.0), "1:02:05");
        assert_eq!(parse_clock("1:15"), Some(75.0));
        assert_eq!(parse_clock("1:02:05"), Some(3725.0));
        assert_eq!(parse_clock("1:02:03:04"), None);
        let parts = split_citations("答案是 [1:15]，另见 [0:05] 结束");
        assert_eq!(
            parts,
            vec![
                ("答案是 ".to_string(), None),
                ("1:15".to_string(), Some(75.0)),
                ("，另见 ".to_string(), None),
                ("0:05".to_string(), Some(5.0)),
                (" 结束".to_string(), None),
            ]
        );
    }

    #[test]
    fn highlight_ranges_are_utf16_and_sorted() {
        let r = highlight_ranges("Coffee and COFFEE", "coffee");
        assert_eq!(r, vec![(0, 6), (11, 17)]);
        assert!(highlight_ranges("", "coffee").is_empty());
    }
}
