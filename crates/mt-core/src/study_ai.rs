//! AI 学英语的**数据形状 + 提示词 + 宽松解析**（纯逻辑）。
//!
//! 模型返回的 JSON 不能信：字段可能缺、类型可能错、外面还可能裹围栏或开场白。
//! 这里把「读成什么」定死，解析一律容错——缺字段就是空，坏整条就退回 `raw`
//! 让界面把原文摊出来，绝不 panic、绝不整屏白。
//!
//! 提示词逐字对齐真壳 `study/ui.js`：当前句 1077、整集 1130、问答 1483。

use serde::{Deserialize, Serialize};

/// 整集总结固定切几块（真壳 `STUDY_SUMMARY_CHUNKS = 3`）。
pub const EPISODE_CHUNKS: usize = 3;

use serde_json::Value;

/// 目标语言：真壳设置里的 `target`，决定提示词要求模型用哪种语言解释。
pub fn lang_name(target: &str) -> &'static str {
    match target {
        "zh-TW" => "Traditional Chinese",
        "en" => "English",
        _ => "Simplified Chinese",
    }
}

fn s(v: &Value, key: &str) -> String {
    match v.get(key) {
        Some(Value::String(t)) => t.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        Some(Value::Bool(b)) => b.to_string(),
        _ => String::new(),
    }
}

fn arr<'a>(v: &'a Value, key: &str) -> &'a [Value] {
    v.get(key)
        .and_then(Value::as_array)
        .map(Vec::as_slice)
        .unwrap_or(&[])
}

/// 同根词：真壳接受 `[{word, meaning}]`，也容忍 `["word"]`。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct SameRoot {
    pub word: String,
    pub meaning: String,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct VocabNote {
    pub word: String,
    pub phonetic: String,
    pub meaning: String,
    pub example: String,
    pub example_zh: String,
    pub root_breakdown: String,
    pub root_meaning: String,
    pub same_root: Vec<SameRoot>,
    pub memory_hook: String,
}

impl VocabNote {
    /// 词根四条全空就不渲染 `study-root` 块（真壳 `studyRootHTML` 的早退）。
    pub fn has_root(&self) -> bool {
        !(self.root_breakdown.is_empty()
            && self.root_meaning.is_empty()
            && self.same_root.is_empty()
            && self.memory_hook.is_empty())
    }

    fn from(v: &Value) -> Option<Self> {
        let word = s(v, "word");
        if word.is_empty() {
            return None;
        }
        let same_root = arr(v, "sameRootWords")
            .iter()
            .filter_map(|x| {
                let w = if let Some(t) = x.as_str() {
                    t.trim().to_string()
                } else {
                    s(x, "word")
                };
                if w.is_empty() {
                    return None;
                }
                Some(SameRoot {
                    word: w,
                    meaning: s(x, "meaning"),
                })
            })
            .take(2)
            .collect();
        Some(Self {
            word,
            phonetic: s(v, "phonetic"),
            meaning: s(v, "meaning"),
            example: s(v, "example"),
            example_zh: s(v, "exampleZh"),
            root_breakdown: s(v, "rootBreakdown"),
            root_meaning: s(v, "rootMeaning"),
            same_root,
            memory_hook: s(v, "memoryHook"),
        })
    }
}

/// 俚语/习语/短语动词/固定搭配。`kind` 归一成四类之一，其它一律空。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Phrase {
    pub phrase: String,
    /// `slang` / `idiom` / `phrasal verb` / `collocation`，识别不出来就是空串。
    pub kind: String,
    pub meaning: String,
    pub example: String,
    pub example_zh: String,
}

impl Phrase {
    fn from(v: &Value) -> Option<Self> {
        let phrase = {
            let p = s(v, "phrase");
            if p.is_empty() { s(v, "word") } else { p }
        };
        if phrase.is_empty() {
            return None;
        }
        Some(Self {
            phrase,
            kind: kind_of(&s(v, "kind")),
            meaning: s(v, "meaning"),
            example: s(v, "example"),
            example_zh: s(v, "exampleZh"),
        })
    }
}

/// 真壳 `studyKindKey`：小写、空格换连字符，然后落到四类。
pub fn kind_of(raw: &str) -> String {
    let k = raw.trim().to_lowercase().replace([' ', '_'], "-");
    match k.as_str() {
        "slang" | "idiom" | "phrasal-verb" | "collocation" => k,
        _ => String::new(),
    }
}

/// 中文标签（真壳 `studyKindLabel`）。
pub fn kind_label(kind: &str) -> &'static str {
    match kind {
        "slang" => "俚语",
        "idiom" => "习语",
        "phrasal-verb" => "短语动词",
        "collocation" => "固定搭配",
        _ => "",
    }
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Grammar {
    pub point: String,
    pub detail: String,
}

/// 当前句分析结果。`raw` 非空表示模型没给合法 JSON，界面只摊原文。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Current {
    pub translation: String,
    pub literal: String,
    pub explanation: String,
    pub paraphrase: String,
    pub grammar: Vec<Grammar>,
    pub vocabulary: Vec<VocabNote>,
    pub phrases: Vec<Phrase>,
    pub raw: String,
}

impl Current {
    pub fn is_empty(&self) -> bool {
        self.raw.is_empty()
            && self.translation.is_empty()
            && self.explanation.is_empty()
            && self.vocabulary.is_empty()
            && self.phrases.is_empty()
    }
}

/// 主题时间戳 / 广告区间。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Topic {
    pub title: String,
    /// 秒。模型可能给 `"1:23"`、`"01:02:03"`、`83`、`"83"`，也可能给不出。
    pub start: Option<f64>,
    pub end: Option<f64>,
    pub summary: String,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Ad {
    pub start: Option<f64>,
    pub end: Option<f64>,
    pub label: String,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct HardSentence {
    pub en: String,
    pub zh: String,
    pub why: String,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Episode {
    pub summary: String,
    pub topics: Vec<Topic>,
    pub ads: Vec<Ad>,
    pub key_points: Vec<String>,
    pub vocabulary: Vec<VocabNote>,
    pub phrases: Vec<Phrase>,
    pub hard_sentences: Vec<HardSentence>,
    pub questions: Vec<String>,
    pub raw: String,
}

/// 问答：`cites` 是文字稿行号（1 基），真壳要求 1–4 条。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Answer {
    pub answer: String,
    pub cites: Vec<u32>,
    pub raw: String,
}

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
            if c.is_ascii_alphanumeric() || c == '\'' || c == '-' || c == ' ' {
                c
            } else if ('\u{3400}'..='\u{9fff}').contains(&c) {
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
            for i in from..to {
                let text = cues[i].1.to_lowercase();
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

/// 整集总结的累加器：真壳按块请求再合并（`ui.js:1154 merged`）。
///
/// 去重口径照抄：词按小写、短语按小写、难句按小写、要点/问题按原串、
/// 主题按「标题小写|取整起始秒」、广告按「取整起|取整止」。
#[derive(Clone, Debug, Default)]
pub struct EpisodeAcc {
    pub summary: Vec<String>,
    pub topics: Vec<Topic>,
    pub ads: Vec<Ad>,
    pub key_points: Vec<String>,
    pub vocabulary: Vec<VocabNote>,
    pub phrases: Vec<Phrase>,
    pub hard_sentences: Vec<HardSentence>,
    pub questions: Vec<String>,
}

impl EpisodeAcc {
    /// 从已缓存的整集结果恢复累积器（断点续做：已做完的块不再重算）。
    ///
    /// `summary` 在 `finish()` 里是空行连接的，这里按同一口径拆回段落，
    /// 续做后再 `finish()` 拼回去，结果与一次跑完逐字相同。
    pub fn restore(ep: &Episode) -> Self {
        Self {
            summary: if ep.summary.trim().is_empty() {
                Vec::new()
            } else {
                ep.summary.split("\n\n").map(|x| x.to_string()).collect()
            },
            topics: ep.topics.clone(),
            ads: ep.ads.clone(),
            key_points: ep.key_points.clone(),
            vocabulary: ep.vocabulary.clone(),
            phrases: ep.phrases.clone(),
            hard_sentences: ep.hard_sentences.clone(),
            questions: ep.questions.clone(),
        }
    }

    pub fn push(&mut self, part: Episode) {
        if !part.raw.is_empty() {
            self.summary.push(part.raw);
            return;
        }
        if !part.summary.is_empty() {
            self.summary.push(part.summary);
        }
        for t in part.topics {
            let Some(start) = t.start else { continue };
            if t.title.is_empty() {
                continue;
            }
            let k = format!("{}|{}", t.title.to_lowercase(), start.round() as i64);
            if self.topics.iter().any(|x| {
                x.start
                    .map(|s| format!("{}|{}", x.title.to_lowercase(), s.round() as i64) == k)
                    .unwrap_or(false)
            }) {
                continue;
            }
            self.topics.push(Topic {
                start: Some(start.round()),
                end: t.end.map(|e| e.round()),
                ..t
            });
        }
        for ad in part.ads {
            let (Some(start), Some(end)) = (ad.start, ad.end) else {
                continue;
            };
            if end <= start {
                continue;
            }
            let k = (start.round() as i64, end.round() as i64);
            if self.ads.iter().any(|x| {
                (
                    x.start.unwrap_or(-1.0).round() as i64,
                    x.end.unwrap_or(-1.0).round() as i64,
                ) == k
            }) {
                continue;
            }
            self.ads.push(Ad {
                start: Some(start),
                end: Some(end),
                label: ad.label,
            });
        }
        for p in part.key_points {
            if !p.is_empty() && !self.key_points.contains(&p) {
                self.key_points.push(p);
            }
        }
        for v in part.vocabulary {
            let k = v.word.to_lowercase();
            if !k.is_empty() && !self.vocabulary.iter().any(|x| x.word.to_lowercase() == k) {
                self.vocabulary.push(v);
            }
        }
        for p in part.phrases {
            let k = p.phrase.to_lowercase();
            if !k.is_empty() && !self.phrases.iter().any(|x| x.phrase.to_lowercase() == k) {
                self.phrases.push(p);
            }
        }
        for h in part.hard_sentences {
            let k = h.en.to_lowercase();
            if !k.is_empty() && !self.hard_sentences.iter().any(|x| x.en.to_lowercase() == k) {
                self.hard_sentences.push(h);
            }
        }
        for q in part.questions {
            if !q.is_empty() && !self.key_points.contains(&q) && !self.questions.contains(&q) {
                self.questions.push(q);
            }
        }
    }

    /// 收尾：摘要用空行连接，主题/广告按时间升序，各类截断（真壳 1255-1263）。
    pub fn finish(self) -> Episode {
        let mut topics = self.topics;
        topics.sort_by(|a, b| {
            a.start
                .unwrap_or(0.0)
                .partial_cmp(&b.start.unwrap_or(0.0))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        topics.truncate(24);
        let mut ads = self.ads;
        ads.sort_by(|a, b| {
            a.start
                .unwrap_or(0.0)
                .partial_cmp(&b.start.unwrap_or(0.0))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        let ads = merge_ad_ranges(ads);
        Episode {
            summary: self.summary.join("\n\n"),
            topics,
            ads: ads.into_iter().take(24).collect(),
            key_points: self.key_points,
            vocabulary: self.vocabulary.into_iter().take(30).collect(),
            phrases: self.phrases.into_iter().take(30).collect(),
            hard_sentences: self.hard_sentences.into_iter().take(20).collect(),
            questions: self.questions,
            raw: String::new(),
        }
    }
}

/// 相邻/重叠广告区间合并（真壳 `mergeAdRanges`：间隔 ≤ 3 秒视为一段）。
pub fn merge_ad_ranges(mut ads: Vec<Ad>) -> Vec<Ad> {
    ads.retain(|a| a.start.is_some() && a.end.is_some());
    ads.sort_by(|a, b| {
        a.start
            .unwrap_or(0.0)
            .partial_cmp(&b.start.unwrap_or(0.0))
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    let mut out: Vec<Ad> = Vec::new();
    for ad in ads {
        let (s, e) = (ad.start.unwrap_or(0.0), ad.end.unwrap_or(0.0));
        match out.last_mut() {
            Some(prev) if s <= prev.end.unwrap_or(0.0) + 3.0 => {
                if e > prev.end.unwrap_or(0.0) {
                    prev.end = Some(e);
                }
                if prev.label.is_empty() {
                    prev.label = ad.label;
                }
            }
            _ => out.push(ad),
        }
    }
    out
}

/// 整集总结的 system 提示词（真壳 1130-1149）。
pub fn episode_system(lang: &str) -> String {
    format!(
        "You are a podcast editor summarizing a transcript chunk for a Chinese-speaking listener. \
Return ONLY a JSON object, no markdown fences, with keys: summary (string in {lang}), \
topics (array of {{title, start, end, summary}}), ads (array of {{start, end, label}}), keyPoints (array of strings), \
vocabulary (array of {{word, phonetic, meaning, example, exampleZh, rootBreakdown, rootMeaning, sameRootWords, memoryHook}}), \
phrases (array of {{phrase, kind, meaning, example, exampleZh}}), \
hardSentences (array of {{en, zh, why}}), questions (array of strings). \
For topics: title and summary must be in {lang}; start/end must be copied from the [mm:ss] timestamps \
in the transcript, in \"mm:ss\" format; create 2-8 chronological topics covering the chunk, with no overlap. \
For ads: identify only explicit sponsor reads, host-read advertisements, ad breaks, or promo/discount endorsements; \
start/end must be copied from the [mm:ss] timestamps in the transcript, in \"mm:ss\" format; label must be a short \
{lang} description such as \"赞助口播\" or \"优惠码推广\"; return [] when there is no ad. \
Do not mark ordinary brand mentions outside an ad segment. \
For vocabulary root fields: use rootBreakdown (prefix + root + suffix with hyphens and Chinese gloss), rootMeaning (literal meaning), \
sameRootWords (up to 2 real English words {{word, meaning}} sharing the root), memoryHook (one short Chinese memory sentence). \
Never invent roots or etymology; leave those fields empty when unsure. \
For phrases: identify slang, idioms, phrasal verbs and fixed collocations that actually appear in this transcript chunk. \
kind must be exactly one of \"slang\", \"idiom\", \"phrasal verb\", \"collocation\"; phrase must be copied verbatim from the chunk; \
meaning and exampleZh must be in {lang}; do not duplicate single words already in vocabulary; at most 6 phrases. \
Write a faithful content summary; keyPoints should be substantive claims, examples or takeaways, not lesson meta. \
Keep vocabulary to at most 8 items."
    )
}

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

/// 整集总结的纯文本形态（真壳 `studyEpisodeText`，`ui.js` 的「复制总结」）。
///
/// 版式逐行照抄：`# 标题` / `## 内容摘要` / `## 广告点`（`MM:SS–MM:SS label`）/
/// `## 主题时间戳`（`[MM:SS] 标题 — 摘要`）/ `## 重点`。字段名兼容两套写法
/// （真壳驼峰 `keyPoints` 与我们早期蛇形 `key_points`），旧缓存也能复制出来。
pub fn episode_text(data: &serde_json::Value, title: &str) -> String {
    let text_of = |v: Option<&serde_json::Value>| -> String {
        match v {
            Some(serde_json::Value::String(s)) => s.trim().to_string(),
            Some(serde_json::Value::Null) | None => String::new(),
            Some(other) => other.to_string().trim().to_string(),
        }
    };
    let arr = |camel: &str, snake: &str| -> Vec<serde_json::Value> {
        data.get(camel)
            .or_else(|| data.get(snake))
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default()
    };
    let head = if title.trim().is_empty() {
        "当前单集"
    } else {
        title.trim()
    };
    let mut lines: Vec<String> = vec![format!("# {head}")];
    let summary = text_of(data.get("summary"));
    lines.push(String::new());
    lines.push("## 内容摘要".to_string());
    if !summary.is_empty() {
        lines.push(summary);
    }
    let ads = arr("ads", "ads");
    if !ads.is_empty() {
        lines.push(String::new());
        lines.push("## 广告点".to_string());
        for ad in ads {
            let start = ad.get("start").and_then(|v| v.as_f64()).unwrap_or(0.);
            let end = ad.get("end").and_then(|v| v.as_f64()).unwrap_or(0.);
            let label = ad
                .get("label")
                .and_then(|v| v.as_str())
                .map(|s| s.trim())
                .filter(|s| !s.is_empty())
                .unwrap_or("广告");
            lines.push(format!(
                "- {}–{} {}",
                crate::clock(start as f32),
                crate::clock(end as f32),
                label
            ));
        }
    }
    let topics = arr("topics", "topics");
    if !topics.is_empty() {
        lines.push(String::new());
        lines.push("## 主题时间戳".to_string());
        for topic in topics {
            // 与真壳 `studyClockSeconds` 同一套换算（数字秒 / `MM:SS` / `H:MM:SS`）
            let when = clock_seconds(topic.get("start").unwrap_or(&serde_json::Value::Null))
                .map(|s| crate::clock(s as f32));
            let name = topic
                .get("title")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let desc = text_of(topic.get("summary"));
            let mut line = String::from("- ");
            if let Some(w) = when.as_deref() {
                line.push_str(&format!("[{w}] "));
            }
            line.push_str(&name);
            if !desc.is_empty() {
                line.push_str(" — ");
                line.push_str(&desc);
            }
            lines.push(line);
        }
    }
    let points = arr("keyPoints", "key_points");
    if !points.is_empty() {
        lines.push(String::new());
        lines.push("## 重点".to_string());
        for point in points {
            let p = match &point {
                serde_json::Value::String(s) => s.trim().to_string(),
                other => other.to_string().trim().to_string(),
            };
            lines.push(format!("- {p}"));
        }
    }
    // 真壳最后 `.join('\n').trim()`：尾部空行不留
    lines.join("\n").trim_end().to_string()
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn episode_text_matches_shell_layout() {
        // 真壳 `studyEpisodeText` 的版式：五段 + 时间码行；驼峰与蛇形字段都要能读
        let v: Value = serde_json::json!({
            "summary": "  这一集聊了办公室里的派对委员会。 ",
            "ads": [
                { "start": 12.0, "end": 47.0, "label": "赞助口播" },
                { "start": 61.0, "end": 75.0 }
            ],
            "topics": [
                { "start": 0.0, "title": "开场", "summary": "互相介绍" },
                { "start": "12:30", "title": "派对筹备" }
            ],
            "keyPoints": ["三个方法", "两个例子"]
        });
        let text = episode_text(&v, "The Party Planning Committee");
        let want = "\
# The Party Planning Committee

## 内容摘要
这一集聊了办公室里的派对委员会。

## 广告点
- 00:12–00:47 赞助口播
- 01:01–01:15 广告

## 主题时间戳
- [00:00] 开场 — 互相介绍
- [12:30] 派对筹备

## 重点
- 三个方法
- 两个例子";
        assert_eq!(text, want);

        // 蛇形老档（我们早期的 hard_sentences/key_points）也能读
        let old: Value = serde_json::json!({ "summary": "s", "key_points": ["p"] });
        assert!(episode_text(&old, "").contains("## 重点\n- p"));
        assert!(episode_text(&old, "").starts_with("# 当前单集"));

        // 空数据只留骨架，不 panic
        assert_eq!(
            episode_text(&serde_json::json!({}), "T"),
            "# T\n\n## 内容摘要"
        );
    }

    #[test]
    fn current_parses_full_payload() {
        let raw = r#"{"translation":"我是安吉拉","literal":"我是 安吉拉","explanation":"自我介绍",
        "grammar":[{"point":"be 动词","detail":"I am 缩写"}],
        "vocabulary":[{"word":"Angela","phonetic":"ˈændʒələ","meaning":"人名",
          "example":"I am Angela.","exampleZh":"我是安吉拉。","rootBreakdown":"","rootMeaning":"",
          "sameRootWords":[{"word":"angel","meaning":"天使"}],"memoryHook":"天使名"}],
        "phrases":[{"phrase":"I'm","kind":"collocation","meaning":"我是","example":"I'm here.","exampleZh":"我在这。"}],
        "paraphrase":"我叫安吉拉"}"#;
        let c = parse_current(raw);
        assert_eq!(c.translation, "我是安吉拉");
        assert_eq!(c.grammar.len(), 1);
        assert_eq!(c.vocabulary.len(), 1);
        assert_eq!(c.vocabulary[0].same_root[0].word, "angel");
        assert_eq!(c.phrases[0].kind, "collocation");
        assert_eq!(c.paraphrase, "我叫安吉拉");
        assert!(c.raw.is_empty());
        assert!(!c.is_empty());
    }

    #[test]
    fn current_falls_back_to_raw_on_bad_json() {
        let c = parse_current("抱歉，我只能给你一段话。");
        assert_eq!(c.raw, "抱歉，我只能给你一段话。");
        assert!(c.translation.is_empty());
        assert!(!c.is_empty());
    }

    #[test]
    fn fenced_json_and_chatter_are_tolerated() {
        let c = parse_current("好的：\n```json\n{\"translation\":\"你好\"}\n```");
        assert_eq!(c.translation, "你好");
    }

    #[test]
    fn vocab_without_word_is_dropped_and_caps_apply() {
        let mut items = String::from("[{\"meaning\":\"无词\"}");
        for i in 0..9 {
            items.push_str(&format!(",{{\"word\":\"w{i}\"}}"));
        }
        items.push(']');
        let raw = format!(
            "{{\"vocabulary\":{items},\"phrases\":[{{\"phrase\":\"a\"}},{{\"phrase\":\"b\"}},{{\"phrase\":\"c\"}},{{\"phrase\":\"d\"}}]}}"
        );
        let c = parse_current(&raw);
        assert_eq!(c.vocabulary.len(), 6, "真壳限 6 个词");
        assert_eq!(c.phrases.len(), 3, "真壳限 3 条短语");
        assert_eq!(c.vocabulary[0].word, "w0");
    }

    #[test]
    fn kind_is_normalized_to_four_buckets() {
        assert_eq!(kind_of("Phrasal Verb"), "phrasal-verb");
        assert_eq!(kind_of("collocation"), "collocation");
        assert_eq!(kind_of("我不知道"), "");
        assert_eq!(kind_label("idiom"), "习语");
        assert_eq!(kind_label(""), "");
    }

    #[test]
    fn clock_accepts_numbers_and_colons() {
        assert_eq!(clock_seconds(&serde_json::json!(83)), Some(83.0));
        assert_eq!(clock_seconds(&serde_json::json!("1:23")), Some(83.0));
        assert_eq!(
            clock_seconds(&serde_json::json!("[01:02:03]")),
            Some(3723.0)
        );
        assert_eq!(clock_seconds(&serde_json::json!("随便")), None);
        assert_eq!(clock_seconds(&serde_json::json!(-5)), Some(0.0));
    }

    #[test]
    fn episode_parses_topics_ads_and_hard_sentences() {
        let raw = r#"{"summary":"讲了读书",
        "topics":[{"title":"开场","start":"0:10","end":"2:00","summary":"寒暄"},{"time":"3:00","topic":"读书"}],
        "ads":[{"start":"10:00","end":"10:30","label":"赞助商"}],
        "keyPoints":["要点一",""],
        "hardSentences":[{"en":"It is what it is.","zh":"就这样","why":"习语"}],
        "questions":["为什么读书？"]}"#;
        let e = parse_episode(raw);
        assert_eq!(e.summary, "讲了读书");
        assert_eq!(e.topics.len(), 2);
        assert_eq!(e.topics[0].start, Some(10.0));
        assert_eq!(e.topics[1].title, "读书");
        assert_eq!(e.topics[1].start, Some(180.0));
        assert_eq!(e.ads[0].end, Some(630.0));
        assert_eq!(e.key_points, vec!["要点一".to_string()]);
        assert_eq!(e.hard_sentences[0].why, "习语");
        assert_eq!(e.questions.len(), 1);
    }

    #[test]
    fn answer_keeps_one_to_four_cites() {
        let a = parse_answer(r#"{"answer":"因为他说了","cites":[9,2,"7",2,0]}"#);
        assert_eq!(a.answer, "因为他说了");
        assert_eq!(a.cites, vec![2, 7, 9]);
        let none = parse_answer("没有 JSON");
        assert!(none.answer.is_empty());
        assert_eq!(none.raw, "没有 JSON");
    }

    #[test]
    fn prompts_name_every_required_key() {
        let sys = current_system(lang_name("zh-CN"));
        for k in [
            "translation",
            "literal",
            "explanation",
            "grammar",
            "vocabulary",
            "phrases",
            "paraphrase",
            "Simplified Chinese",
        ] {
            assert!(sys.contains(k), "提示词漏了 {k}");
        }
        let u = current_user("t", "p", "n", "show", "ep");
        let v: Value = serde_json::from_str(&u).unwrap();
        assert_eq!(v["target"], "t");
        assert_eq!(v["previous"], "p");
    }

    #[test]
    fn ask_context_sends_whole_short_transcript() {
        let cues: Vec<(f64, String)> = (0..5)
            .map(|i| (i as f64 * 10.0, format!("line {i}")))
            .collect();
        let ctx = ask_context(&cues, "随便问问");
        assert!(ctx.full);
        assert_eq!(ctx.count, 5);
        assert!(ctx.text.starts_with("#0 [00:00] line 0"));
        assert!(ctx.text.contains("#4 [00:40] line 4"));
    }

    #[test]
    fn ask_context_picks_matching_chunks_when_long() {
        // 真壳是 `字符≤12000 || 行≤360` 才整篇：要两边都超才会分块
        let cues: Vec<(f64, String)> = (0..400)
            .map(|i| {
                if i == 200 {
                    (
                        i as f64,
                        "unique topic about sourdough starter and how it rises".to_string(),
                    )
                } else {
                    (
                        i as f64,
                        format!("filler line number {i} that pads the transcript out"),
                    )
                }
            })
            .collect();
        let ctx = ask_context(&cues, "What is sourdough?");
        assert!(!ctx.full);
        assert_eq!(ctx.count, 400);
        assert!(ctx.text.contains("sourdough"), "{}", &ctx.text[..200]);
        // 命中段必在，且 8 段按行号还原顺序（真壳先按分排序再 sort by from）
        assert!(
            ctx.text
                .contains("#200 [03:20] unique topic about sourdough"),
            "{}",
            &ctx.text[..80]
        );
        assert!(ctx.text.contains("\n…\n"));
    }

    #[test]
    fn ask_suggestions_adds_current_sentence() {
        let s = ask_suggestions("I am Angela Kinsey from The Office.");
        assert_eq!(s.len(), 4);
        assert!(s[3].starts_with("「I am Angela Kinsey"));
        assert!(s[3].ends_with("」在上下文里是什么意思？"));
        assert_eq!(ask_suggestions("  ").len(), 3);
    }

    #[test]
    fn ask_prompt_forbids_invention() {
        let sys = ask_system("Simplified Chinese");
        assert!(sys.contains("#<line number> [mm:ss]"));
        assert!(sys.contains("cites"));
        assert!(sys.contains("Never invent"));
    }

    #[test]
    fn episode_acc_dedupes_and_sorts() {
        let a = parse_episode(
            r#"{"summary":"第一块","topics":[{"title":"开场","start":"1:00","end":"2:00"}],
            "keyPoints":["要点A"],"vocabulary":[{"word":"Apple"}],"phrases":[{"phrase":"kind of"}],
            "hardSentences":[{"en":"So to speak."}],"questions":["问1"]}"#,
        );
        let b = parse_episode(
            r#"{"summary":"第二块","topics":[{"title":"开场","start":"1:00"},{"title":"中段","start":"0:20"}],
            "keyPoints":["要点A","要点B"],"vocabulary":[{"word":"apple"},{"word":"pear"}],
            "phrases":[{"phrase":"Kind Of"}],"hardSentences":[{"en":"so to speak."}],"questions":["问2"]}"#,
        );
        let mut acc = EpisodeAcc::default();
        acc.push(a);
        acc.push(b);
        let ep = acc.finish();
        assert_eq!(ep.summary, "第一块\n\n第二块");
        assert_eq!(ep.topics.len(), 2, "重复主题按 标题|起始秒 去掉");
        assert_eq!(ep.topics[0].title, "中段", "按时间升序");
        assert_eq!(ep.key_points, vec!["要点A", "要点B"]);
        assert_eq!(ep.vocabulary.len(), 2, "词按小写去重");
        assert_eq!(ep.phrases.len(), 1);
        assert_eq!(ep.hard_sentences.len(), 1);
        assert_eq!(ep.questions, vec!["问1", "问2"]);
    }

    #[test]
    fn question_that_repeats_a_key_point_is_dropped() {
        let mut acc = EpisodeAcc::default();
        acc.push(parse_episode(
            r#"{"keyPoints":["同一个说法"],"questions":["同一个说法","另一个"]}"#,
        ));
        assert_eq!(acc.finish().questions, vec!["另一个"]);
    }

    #[test]
    fn episode_acc_keeps_raw_as_summary() {
        let mut acc = EpisodeAcc::default();
        acc.push(parse_episode("模型不肯给 JSON"));
        let ep = acc.finish();
        assert_eq!(ep.summary, "模型不肯给 JSON");
    }

    #[test]
    fn ad_ranges_merge_within_three_seconds() {
        let ads = vec![
            Ad {
                start: Some(10.0),
                end: Some(20.0),
                label: "赞助口播".into(),
            },
            Ad {
                start: Some(22.0),
                end: Some(30.0),
                label: String::new(),
            },
            Ad {
                start: Some(60.0),
                end: Some(70.0),
                label: "优惠码".into(),
            },
            Ad {
                start: Some(30.0),
                end: Some(20.0),
                label: "反的".into(),
            },
        ];
        let out = merge_ad_ranges(ads);
        assert_eq!(out.len(), 2);
        assert_eq!(out[0].start, Some(10.0));
        assert_eq!(out[0].end, Some(30.0));
        assert_eq!(out[0].label, "赞助口播");
    }

    #[test]
    fn split_chunks_covers_every_line_once() {
        let lines: Vec<String> = (0..10).map(|i| format!("L{i}")).collect();
        let chunks = split_chunks(&lines, 3);
        assert_eq!(chunks.len(), 3);
        let joined: Vec<&str> = chunks.iter().flat_map(|c| c.lines()).collect();
        assert_eq!(joined.len(), 10);
        assert_eq!(joined[0], "L0");
        assert_eq!(joined[9], "L9");
        assert!(split_chunks(&[], 3).is_empty());
        // 行数少于块数时按行数分
        assert_eq!(split_chunks(&lines[..2], 3).len(), 2);
    }
    #[test]
    fn chapter_chunks_and_parse() {
        let lines: Vec<String> = (0..20)
            .map(|i| format!("#{i} [0{}:{:02}] L{i}", i / 60, i % 60))
            .collect();
        assert_eq!(chunk_count(0), 1);
        assert_eq!(chunk_count(6000), 1);
        assert_eq!(chunk_count(14001), 3);
        let spans = chunk_spans(20, 3);
        assert_eq!(spans, vec![(0, 7), (7, 14), (14, 20)]);
        // 行号越界（block 1 只认 5..=16）→ 丢掉；标题空的丢掉
        let raw = r#"{"chapters":[{"cue":7,"title":"开场","summary":"报名字"},{"cue":19,"title":"越界"},{"cue":8,"title":""}]}"#;
        let got = parse_chapters(raw, 7, 14, 20);
        assert_eq!(got.len(), 1);
        assert_eq!(got[0].ci, 7);
        assert_eq!(got[0].title, "开场");
        assert_eq!(got[0].summary, "报名字");
    }

    #[test]
    fn quote_parse_and_merge() {
        let raw = r#"{"quotes":[{"cue":3,"reason":"金句"},{"cue":3,"reason":"重复"},{"cue":99,"reason":"越界"}]}"#;
        let got = parse_quotes(raw, 1, 6, 10);
        assert_eq!(got.len(), 1);
        assert_eq!(got[0].reason, "金句");
        let merged = merge_quotes(
            vec![
                Quote {
                    ci: 5,
                    reason: "b".into(),
                },
                Quote {
                    ci: 2,
                    reason: "a".into(),
                },
                Quote {
                    ci: 5,
                    reason: "dup".into(),
                },
            ],
            8,
        );
        assert_eq!(merged.len(), 2);
        assert_eq!(merged[0].ci, 2);
        assert_eq!(merged[1].reason, "b");
        assert_eq!(merge_chapters(Vec::new(), 18).len(), 0);
    }

    #[test]
    fn terms_and_text_marks() {
        let data = serde_json::json!({
            "vocabulary": [
                { "word": "bff", "kind": "" },
                { "word": "  ", "kind": "slang" }
            ],
            "phrases": [
                { "phrase": "best friends", "kind": "collocation" },
                { "phrase": "and I'm", "kind": "固定搭配" }
            ]
        });
        let t = terms_of_data(&data);
        assert_eq!(t.len(), 3);
        assert_eq!(t[0].0, "bff");
        assert_eq!(kind_class(&t[1].1), Some("collocation"));
        // 中文 kind（真壳模型偶尔回中文）也算「有 kind」→ phrase 兜底
        assert_eq!(kind_class(&t[2].1), Some("phrase"));
        assert_eq!(kind_class(""), None);
        assert_eq!(kind_class("Phrasal Verb"), Some("phrasal"));

        let mut map = std::collections::HashMap::new();
        // 表内 key 用 `clean`（与宿主 `cleanWord` 同口径：空格会被删掉）
        for (t, k) in terms_of_data(&data) {
            if let Some(key) = crate::study::clean(&t) {
                map.insert(key, k);
            }
        }
        assert_eq!(
            map.get("bestfriends").map(|s| s.as_str()),
            Some("collocation")
        );
        // 撇号是保留字符（真壳 `cleanWord` 只删字母/撇号/连字符以外的），所以
        // 「and I'm」的 key 是 `andi'm` —— 空格没了，撇号还在
        assert_eq!(map.get("andi'm").map(|s| s.as_str()), Some("固定搭配"));
        assert_eq!(map.get("bff").map(|s| s.as_str()), Some(""));
        let words: Vec<String> = ["we", "were", "best", "friends"]
            .iter()
            .map(|s| s.to_string())
            .collect();
        let hits = match_terms(&words, &map);
        // 前两个词不命中；后两个被「best friends」（key `bestfriends`）整段标上
        assert!(hits[0].is_none() && hits[1].is_none());
        assert_eq!(hits[2].as_ref().unwrap().0, "bestfriends");
        assert_eq!(hits[3].as_ref().unwrap().1, "collocation");
        // 空表：全是 None，不 panic
        assert!(
            match_terms(&words, &std::collections::HashMap::new())
                .iter()
                .all(|h| h.is_none())
        );
    }

    #[test]
    fn marks_on_real_sentence() {
        let mut map = std::collections::HashMap::new();
        for (w, k) in [
            ("Office", "slang"),
            ("together", "idiom"),
            ("were", "phrasal verb"),
            ("best friends", "collocation"),
            ("We were", "固定搭配"),
        ] {
            map.insert(crate::study::clean(w).unwrap(), k.to_string());
        }
        let words: Vec<String> = [
            "We",
            "were",
            "on",
            "The",
            "Office",
            "together,",
            "and",
            "we're",
            "best",
            "friends.",
        ]
        .iter()
        .map(|s| s.to_string())
        .collect();
        let hits = match_terms(&words, &map);
        let got: Vec<String> = hits
            .iter()
            .enumerate()
            .map(|(i, h)| match h {
                Some((k, kind)) => format!("{}:{}|{}", i, k, kind),
                None => format!("{}:-", i),
            })
            .collect();
        println!("{}", got.join(" "));
        assert!(hits[6].is_none(), "and 不该命中");
        assert!(hits[7].is_none(), "we're 不该命中");
    }
}
