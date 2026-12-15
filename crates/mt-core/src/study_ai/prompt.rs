//! 提示词：当前句 / 问答两屏的 system + user 模板，逐字对齐真壳。

use super::*;
/// 当前句分析的 system 提示词：字段清单与约束逐条对齐真壳 1077。
pub fn current_system(lang: &str) -> String {
    format!(
        "You are an English-learning coach for Chinese learners. Explain the target sentence accurately and \
concisely in {lang}. Return ONLY a JSON object, no markdown fences, with keys: \
translation (string), literal (string, word-for-word if useful), explanation (string), \
grammar (array of {{point, detail}}), vocabulary (array of {{word, phonetic, meaning, example, exampleZh, \
rootBreakdown, rootMeaning, sameRootWords, memoryHook}}), \
phrases (array of {{phrase, kind, meaning, example, exampleZh}}), \
paraphrase (string). For vocabulary, add root analysis only when the word is morphologically transparent: \
rootBreakdown = prefix + root + suffix with hyphens and Chinese gloss; rootMeaning = literal meaning; \
sameRootWords = array of up to 2 real English words {{word, meaning}} sharing the same root; memoryHook = one \
short Chinese memory sentence. \
For phrases: identify the slang, idioms, phrasal verbs and fixed collocations that actually appear in the target \
sentence. kind must be exactly one of \"slang\", \"idiom\", \"phrasal verb\", \"collocation\"; phrase must be \
copied verbatim from the target; meaning and exampleZh must be in {lang}; give a natural example that uses the \
phrase. Do not list single words that are already in vocabulary; at most 3 phrases. \
Never invent roots or etymology; leave these fields empty when unsure. Keep vocabulary to at most 6 useful items. \
Do not invent facts about the episode."
    )
}

/// 当前句分析的 user 消息：真壳传的是 `{target, previous, next, show, episode}`。
pub fn current_user(target: &str, previous: &str, next: &str, show: &str, episode: &str) -> String {
    serde_json::json!({
        "target": target,
        "previous": previous,
        "next": next,
        "show": show,
        "episode": episode,
    })
    .to_string()
}

/// 问答用的文字稿上下文（真壳 `studyAskContext`）。
pub struct AskContext {
    /// 是否整篇都塞进去了（真壳 `full: true`）
    pub full: bool,
    /// 文字稿总行数
    pub count: usize,
    /// 已拼好的 `#行号 [mm:ss] 句子` 文本
    pub text: String,
}

/// 整篇 ≤ 12000 字且 ≤ 360 行才全塞；否则按问题里的词给每 16 行一段打分，取前 8 段。
pub fn ask_context(cues: &[(f64, String)], question: &str) -> AskContext {
    let line_of = |i: usize| {
        let (t, text) = &cues[i];
        format!("#{i} [{}] {}", crate::clock(*t as f32), text)
    };
    let total_chars: usize = cues.iter().map(|(_, t)| t.chars().count()).sum();
    if total_chars <= 12000 || cues.len() <= 360 {
        let text = (0..cues.len()).map(line_of).collect::<Vec<_>>().join("\n");
        return AskContext {
            full: true,
            count: cues.len(),
            text,
        };
    }
    // 英文词 + 中文双字切片（真壳同一套口径）
    let stop = [
        "the", "and", "for", "that", "this", "with", "what", "how", "why", "does", "did", "was",
        "are", "you", "they",
    ];
    let mut terms: Vec<String> = Vec::new();
    let lower: String = question
        .to_lowercase()
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric()
                || c == '\''
                || c == '-'
                || c == ' '
                || ('\u{3400}'..='\u{9fff}').contains(&c)
            {
                c
            } else {
                ' '
            }
        })
        .collect();
    for w in lower.split_whitespace() {
        if w.chars().count() > 1 && !stop.contains(&w) {
            terms.push(w.to_string());
        }
    }
    // 中文按 2 字滑窗，临时把汉字当独立段
    for w in question.chars().collect::<Vec<_>>().chunk_by(|a, b| {
        let zh = |c: char| ('\u{3400}'..='\u{9fff}').contains(&c);
        zh(*a) && zh(*b)
    }) {
        if w.len() >= 2 {
            for i in 0..w.len() - 1 {
                terms.push(format!("{}{}", w[i], w[i + 1]));
            }
        }
    }
    let size = 16;
    let parts: Vec<(usize, usize)> = (0..cues.len())
        .step_by(size)
        .map(|from| (from, (from + size).min(cues.len())))
        .collect();
    let mut scored: Vec<(usize, usize, usize)> = parts
        .iter()
        .map(|&(from, to)| {
            let mut score = 0usize;
            for cue in &cues[from..to] {
                let text = cue.1.to_lowercase();
                for term in &terms {
                    if !term.is_empty() && text.contains(term.as_str()) {
                        score += 1;
                    }
                }
            }
            (score, from, to)
        })
        .collect();
    scored.sort_by(|a, b| b.0.cmp(&a.0).then(a.1.cmp(&b.1)));
    let mut picked: Vec<(usize, usize)> = scored.iter().take(8).map(|x| (x.1, x.2)).collect();
    picked.sort_by_key(|x| x.0);
    let text = picked
        .iter()
        .map(|&(from, to)| (from..to).map(line_of).collect::<Vec<_>>().join("\n"))
        .collect::<Vec<_>>()
        .join("\n…\n");
    AskContext {
        full: false,
        count: cues.len(),
        text,
    }
}

/// 问答的 system 提示词（真壳 1506）。
pub fn ask_system(lang: &str) -> String {
    format!(
        "You answer questions about one podcast episode for a Chinese-speaking learner. \
Use ONLY the transcript lines provided. Lines are prefixed \"#<line number> [mm:ss]\". \
Return ONLY a JSON object, no markdown fences: {{\"answer\": string in {lang}, \
\"cites\": array of 1-4 integer line numbers you actually relied on}}. \
Every factual claim must be supported by a cited line. Never invent facts, names, numbers or timestamps. \
If the transcript does not contain the answer, say so plainly in {lang} and return \"cites\": []. \
Be direct and specific; at most 200 words unless the user asks for detail. Do not add a bibliography."
    )
}

/// 问答的 user 消息（真壳 1513）。
pub fn ask_user(
    show: &str,
    episode: &str,
    question: &str,
    ctx: &AskContext,
    history: &[(String, String)],
) -> String {
    let history: Vec<Value> = history
        .iter()
        .map(|(role, text)| {
            let role = if role == "user" { "user" } else { "assistant" };
            let text: String = text.chars().take(300).collect();
            serde_json::json!({"role": role, "text": text})
        })
        .collect();
    serde_json::json!({
        "show": show,
        "episode": episode,
        "question": question,
        "transcript": ctx.text,
        "full_transcript": ctx.full,
        "total_lines": ctx.count,
        "previous_turns": history,
    })
    .to_string()
}

/// 问答建议（真壳 1428）：三条固定问题 + 当前句相关一条。
pub fn ask_suggestions(current: &str) -> Vec<String> {
    let mut items = vec![
        "这集的核心观点是什么？".to_string(),
        "有哪些值得记下来的方法或例子？".to_string(),
        "主持人和嘉宾在哪些地方意见不同？".to_string(),
    ];
    let cur: String = current.trim().chars().take(22).collect();
    if !cur.is_empty() {
        items.push(format!("「{cur}」在上下文里是什么意思？"));
    }
    items
}
