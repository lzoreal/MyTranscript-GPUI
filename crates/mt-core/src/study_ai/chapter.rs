//! 章节 / 金句：分段、提示词、宽松解析与合并。

use super::*;

/// 分块：把已格式化的行按 `chunks` 块均分（真壳 1121-1127）。
pub fn split_chunks(lines: &[String], chunks: usize) -> Vec<String> {
    if lines.is_empty() {
        return Vec::new();
    }
    let parts = chunks.max(1).min(lines.len());
    let per = lines.len().div_ceil(parts);
    let mut out = Vec::new();
    for i in 0..parts {
        let from = i * per;
        if from >= lines.len() {
            break;
        }
        let to = (from + per).min(lines.len());
        out.push(lines[from..to].join("\n"));
    }
    out
}

// ——————————————————— 章节 / 金句（真壳 `ui.js:1564` / `:1644`） ————————————————————

/// 一章：`ci` 是句下标（正文/起点都从 cues 取，所以这里不存 start）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Chapter {
    pub ci: usize,
    pub title: String,
    pub summary: String,
}

/// 一句金句：正文取 `cues[ci]`，这里只存模型给的理由。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Quote {
    pub ci: usize,
    pub reason: String,
}

/// 按字数算块数（真壳 `max(1, min(3, ceil(len / 7000)))`）。
pub fn chunk_count(total_len: usize) -> usize {
    if total_len == 0 {
        return 1;
    }
    ((total_len + 6999) / 7000).clamp(1, 3)
}

/// 把 `lines` 行切成 `chunks` 段，返回每段半开区间 `[from, to)`（真壳 `per = ceil(lines/chunks)`）。
pub fn chunk_spans(lines: usize, chunks: usize) -> Vec<(usize, usize)> {
    if lines == 0 {
        return Vec::new();
    }
    let n = chunks.max(1);
    let per = lines.div_ceil(n);
    let mut out = Vec::new();
    let mut from = 0;
    while from < lines {
        let to = (from + per).min(lines);
        out.push((from, to));
        from = to;
    }
    out
}

/// 章节的系统提示词（逐字照抄真壳）。
pub fn chapters_system(lang: &str) -> String {
    format!(
        "You build a chapter list for one podcast episode. \
Transcript lines are prefixed \"#<line number> [mm:ss]\". \
Return ONLY a JSON object, no markdown fences: {{\"chapters\":[{{\"cue\": integer line number, \
\"title\": string in {lang}, \"summary\": string in {lang}}}]}}. \
Each chapter must start at a natural topic boundary, never inside a sentence. \
Only use line numbers that literally appear in the given lines. Produce 2-6 chronological chapters for this chunk. \
Titles must be <= 18 characters, summaries <= 40 characters. Never invent content that is not in the transcript."
    )
}

/// 金句的系统提示词（逐字照抄真壳）。
pub fn quotes_system(lang: &str) -> String {
    format!(
        "You pick memorable quotes from one podcast episode for study cards. \
Transcript lines are prefixed \"#<line number> [mm:ss]\". \
Return ONLY a JSON object, no markdown fences: {{\"quotes\":[{{\"cue\": integer line number, \
\"reason\": string in {lang}}}]}}. \
Pick 2-3 lines per chunk that are self-contained, insightful, vivid or useful. \
Only use line numbers that literally appear in the given lines. Reason must be <= 24 characters. \
Never invent content that is not in the transcript."
    )
}

/// 块的 user 串（真壳两者同一格式）。
pub fn chapter_user(
    index: usize,
    chunks: usize,
    from: usize,
    to: usize,
    lines: &[String],
) -> String {
    let body = lines.get(from..to).unwrap_or(&[]).join("\n");
    format!(
        "Chunk {} of {} (lines #{} to #{}):\n{}",
        index + 1,
        chunks,
        from,
        to.saturating_sub(1),
        body
    )
}

/// 解析一章：行号必须落在本块 ±2 内、标题非空、同块去重（真壳 1600 的口径）。
pub fn parse_chapters(text: &str, from: usize, to: usize, cue_len: usize) -> Vec<Chapter> {
    let Some(v) = parse_object(text) else {
        return Vec::new();
    };
    let lo = from.saturating_sub(2);
    let hi = (to + 2).min(cue_len);
    let mut out: Vec<Chapter> = Vec::new();
    for item in v
        .get("chapters")
        .and_then(|x| x.as_array())
        .cloned()
        .unwrap_or_default()
    {
        let Some(ci) = item
            .get("cue")
            .or_else(|| item.get("line"))
            .or_else(|| item.get("index"))
            .and_then(|x| x.as_u64())
        else {
            continue;
        };
        let ci = ci as usize;
        if ci < lo || ci >= hi || out.iter().any(|c| c.ci == ci) {
            continue;
        }
        let title = item
            .get("title")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if title.is_empty() {
            continue;
        }
        let summary = item
            .get("summary")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        out.push(Chapter { ci, title, summary });
    }
    out.sort_by_key(|c| c.ci);
    out
}

/// 解析金句：行号必须落在本块 ±2 内、同块去重（理由允许为空）。
pub fn parse_quotes(text: &str, from: usize, to: usize, cue_len: usize) -> Vec<Quote> {
    let Some(v) = parse_object(text) else {
        return Vec::new();
    };
    let lo = from.saturating_sub(2);
    let hi = (to + 2).min(cue_len);
    let mut out: Vec<Quote> = Vec::new();
    for item in v
        .get("quotes")
        .and_then(|x| x.as_array())
        .cloned()
        .unwrap_or_default()
    {
        let Some(ci) = item
            .get("cue")
            .or_else(|| item.get("line"))
            .or_else(|| item.get("index"))
            .and_then(|x| x.as_u64())
        else {
            continue;
        };
        let ci = ci as usize;
        if ci < lo || ci >= hi || out.iter().any(|q| q.ci == ci) {
            continue;
        }
        let reason = item
            .get("reason")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        out.push(Quote { ci, reason });
    }
    out.sort_by_key(|q| q.ci);
    out
}

/// 合并多块结果并按时间升序截断（真壳：章节 18、金句 8）。
pub fn merge_chapters(mut parts: Vec<Chapter>, max: usize) -> Vec<Chapter> {
    parts.sort_by_key(|c| c.ci);
    parts.dedup_by_key(|c| c.ci);
    parts.truncate(max);
    parts
}

pub fn merge_quotes(mut parts: Vec<Quote>, max: usize) -> Vec<Quote> {
    parts.sort_by_key(|q| q.ci);
    parts.dedup_by_key(|q| q.ci);
    parts.truncate(max);
    parts
}
