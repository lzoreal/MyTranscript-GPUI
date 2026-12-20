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

const ZH_NOISE: &[&str] = &[
    "这集",
    "这期",
    "本期",
    "节目里",
    "节目",
    "里面",
    "文中",
    "播客里",
    "播客中",
    "提过",
    "提到",
    "说过",
    "讲到",
    "聊过",
    "谈到",
    "讲过",
    "问一下",
    "想问",
    "是谁",
    "是什么",
    "为什么",
    "怎么样",
    "怎么",
    "哪些",
    "哪个",
    "多少",
    "是否",
    "有没有",
    "吗",
    "呢",
];
const ZH_DROPS: &[&str] = &["啊", "呀", "吧", "了"];
const ASCII_PUNCT: &[char] = &[
    ' ', '\t', '\n', ',', '.', ';', ':', '!', '?', '、', '，', '。', '；', '：', '！', '？',
];
const ZH_SKIP: &[char] = &[
    ' ', '\t', '\n', ',', '.', '、', '，', '。', ';', '；', ':', '：', '!', '?', '！', '？', '"',
    '\'', '“', '”', '‘', '’', '(', ')', '（', '）', '《', '》',
];
const ZH_SPLIT: &[char] = &['的', '是', '在', '有', '和', '与', '及', '跟', '、'];

pub fn has_cjk(text: &str) -> bool {
    text.chars().any(|c| ('\u{4e00}'..='\u{9fff}').contains(&c))
}

/// 真壳 `queryTerms`：返回（整句、词表），词表已去重且保序。
pub fn query_terms(query: &str) -> (String, Vec<String>) {
    let base = query.trim().to_lowercase();
    if !has_cjk(&base) {
        let phrase = base
            .split_whitespace()
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" ");
        let mut terms: Vec<String> = Vec::new();
        let mut cur = String::new();
        for c in base.chars() {
            if ASCII_PUNCT.contains(&c) {
                if cur.chars().count() > 1 {
                    terms.push(std::mem::take(&mut cur));
                } else {
                    cur.clear();
                }
            } else {
                cur.push(c);
            }
        }
        if cur.chars().count() > 1 {
            terms.push(cur);
        }
        return (phrase, terms);
    }
    let filtered: String = base
        .chars()
        .filter(|c| !ZH_SKIP.contains(c))
        .collect::<String>();
    let mut cleaned = filtered;
    for d in ZH_NOISE {
        cleaned = cleaned.replace(d, "");
    }
    for d in ZH_DROPS {
        cleaned = cleaned.replace(d, "");
    }
    let mut chunks: Vec<String> = Vec::new();
    let mut cur = String::new();
    for c in cleaned.chars() {
        if ZH_SPLIT.contains(&c) {
            if !cur.is_empty() {
                chunks.push(std::mem::take(&mut cur));
            }
        } else {
            cur.push(c);
        }
    }
    if !cur.is_empty() {
        chunks.push(cur);
    }
    let mut terms: Vec<String> = chunks.clone();
    for chunk in &chunks {
        let chars: Vec<char> = chunk.chars().collect();
        let len = chars.len();
        if len >= 4 {
            for n in 2..=4.min(len) {
                for i in 0..=(len - n) {
                    terms.push(chars[i..i + n].iter().collect());
                }
            }
        }
    }
    let mut seen: Vec<String> = Vec::new();
    for t in terms {
        if !t.is_empty() && !seen.contains(&t) {
            seen.push(t);
        }
    }
    (cleaned, seen)
}

/// 真壳 `search`：整句命中 +100、每个 term +12、全命中再 +12、覆盖补分 0..6。
pub fn search(cues: &[AskCue], query: &str) -> Vec<AskHit> {
    let (phrase, terms) = query_terms(query);
    let mut out: Vec<AskHit> = Vec::new();
    for (index, cue) in cues.iter().enumerate() {
        let low = cue.text.to_lowercase();
        let low_zh = cue.zh.to_lowercase();
        let mut score = 0i32;
        if !phrase.is_empty() && (low.contains(&phrase) || low_zh.contains(&phrase)) {
            score += 100;
        }
        let mut matched = 0usize;
        for t in &terms {
            if low.contains(t) || low_zh.contains(t) {
                matched += 1;
            }
        }
        if !terms.is_empty() {
            score += (matched * 12) as i32;
            if matched == terms.len() {
                score += 12;
            }
            let cover = (matched as f64 / terms.len() as f64 * 6.0).floor() as i32;
            score += cover.min(6);
        }
        if score > 0 {
            out.push(AskHit {
                index,
                start: cue.start,
                end: cue.end,
                text: cue.text.clone(),
                zh: cue.zh.clone(),
                score,
            });
        }
    }
    out.sort_by(|a, b| {
        b.score.cmp(&a.score).then_with(|| {
            a.start
                .partial_cmp(&b.start)
                .unwrap_or(std::cmp::Ordering::Equal)
        })
    });
    out
}

/// 真壳 `pickContext`：取前 `limit` 条命中，正文拼上「下一句」，空白压成一个空格。
pub fn pick_context(cues: &[AskCue], query: &str, limit: usize) -> Vec<AskHit> {
    search(cues, query)
        .into_iter()
        .take(limit)
        .map(|mut hit| {
            let next = cues
                .get(hit.index + 1)
                .map(|c| c.text.as_str())
                .unwrap_or("");
            let joined = [hit.text.as_str(), next]
                .into_iter()
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(" ");
            let collapsed = joined.split_whitespace().collect::<Vec<_>>().join(" ");
            hit.text = collapsed;
            hit
        })
        .collect()
}

/// 真壳 `buildPrompt`。
pub fn build_prompt(question: &str, hits: &[AskHit]) -> String {
    let body = hits
        .iter()
        .map(|h| format!("[{}] {}", clock_label(h.start), h.text))
        .collect::<Vec<_>>()
        .join("\n");
    format!("<片段>\n{body}\n</片段>\n\n问题：{question}")
}

/// 真壳 `fmtClock`：有小时就是 `h:mm:ss`，否则 `m:ss`。
pub fn clock_label(sec: f64) -> String {
    let total = sec.max(0.0).floor() as i64;
    let h = total / 3600;
    let m = (total % 3600) / 60;
    let s = total % 60;
    if h > 0 {
        format!("{h}:{m:02}:{s:02}")
    } else {
        format!("{m}:{s:02}")
    }
}

/// 真壳 `parseClock`：`m:ss` 或 `h:mm:ss` → 秒。
pub fn parse_clock(text: &str) -> Option<f64> {
    let mut parts: Vec<f64> = Vec::new();
    for p in text.split(':') {
        parts.push(p.trim().parse::<f64>().ok()?);
    }
    match parts.len() {
        3 => Some(parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]),
        2 => Some(parts[0] * 60.0 + parts[1]),
        _ => None,
    }
}

/// 回答正文里的 `[m:ss]` / `[h:mm:ss]` 片段清单：返回 (纯文本段, 时间点) 交替序列。
pub fn split_citations(answer: &str) -> Vec<(String, Option<f64>)> {
    let chars: Vec<char> = answer.chars().collect();
    let mut out: Vec<(String, Option<f64>)> = Vec::new();
    let mut buf = String::new();
    let mut i = 0usize;
    while i < chars.len() {
        if chars[i] == '[' {
            let mut j = i + 1;
            let mut inner = String::new();
            while j < chars.len() && chars[j] != ']' {
                let c = chars[j];
                if c.is_ascii_digit() || c == ':' {
                    inner.push(c);
                    j += 1;
                } else {
                    break;
                }
            }
            if j < chars.len()
                && chars[j] == ']'
                && let Some(at) = parse_clock(&inner)
            {
                if !buf.is_empty() {
                    out.push((std::mem::take(&mut buf), None));
                }
                out.push((inner, Some(at)));
                i = j + 1;
                continue;
            }
        }
        buf.push(chars[i]);
        i += 1;
    }
    if !buf.is_empty() {
        out.push((buf, None));
    }
    out
}

/// 命中行里按当前词表做大小写不敏感匹配的高亮区间（可重叠，按起点排序；UTF-16 半开区间 `[start, end)`）。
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
