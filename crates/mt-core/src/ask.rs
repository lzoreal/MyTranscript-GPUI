//! 「本集问答」（真壳 `builtin-plugins/ask/main.js`）的纯逻辑：
//! 检索原话的打分规则、上下文挑取、提示词拼装、时间点解析。
//!
//! 与真壳逐条对齐（**不引 regex**，本项目只依赖 std + serde）：
//! - 英文：`phrase` = 折叠空白的小写整句；`terms` = 按空白与常见标点切词，长度 > 1。
//! - 中文：先去标点与「这集/提过/哪些…」这类空词，再按「的是在有和与及跟、」切块；
//!   任一块长度 ≥ 4 时把该块的 2/3/4 字子串都当 term（真壳 `queryTerms` 的同款展开）。
//! - 打分：命中整句 +100；每个 term +12；全部 term 都命中再 +12；
//!   再按命中比例给 0..6 的补分（`min(6, floor(matched / max(1, len) * 6))`）。
//! - 排序：分数降序，同分按出现顺序（时间升序）。

/// 真壳 `ASK_TOP`：送给模型的原话段数上限。
pub const ASK_TOP: usize = 8;

/// 真壳 `ASK_SYSTEM`（逐字，含换行）。
pub const ASK_SYSTEM: &str = "你是播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面标出来源时间点，格式必须是 [m:ss] 或 [h:mm:ss]。\n3. 片段里没有相关信息时，直接回答「这集里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。";

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Hit {
    pub index: usize,
    pub start: f64,
    pub end: f64,
    pub text: String,
    pub zh: String,
    pub score: i32,
}

pub fn has_cjk(text: &str) -> bool {
    text.chars().any(|c| ('\u{4e00}'..='\u{9fff}').contains(&c))
}

fn is_ascii_punct(c: char) -> bool {
    matches!(
        c,
        ' ' | '\t'
            | '\n'
            | ','
            | '.'
            | ';'
            | ':'
            | '!'
            | '?'
            | '、'
            | '，'
            | '。'
            | '；'
            | '：'
            | '！'
            | '？'
    )
}

/// 中文要剥掉的「空词」（真壳三条 `replace` 的原样清单）。
fn strip_zh_noise(s: &str) -> String {
    const DROP: [&str; 30] = [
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
    let mut out = s.to_string();
    for d in DROP {
        out = out.replace(d, "");
    }
    for d in ["啊", "呀", "吧", "了"] {
        out = out.replace(d, "");
    }
    out
}

/// 真壳 `queryTerms`：返回（整句、词表），词表已去重且保序。
pub fn query_terms(query: &str) -> (String, Vec<String>) {
    let base = query.trim().to_lowercase();
    if !has_cjk(&base) {
        let phrase = base.split_whitespace().collect::<Vec<_>>().join(" ");
        let mut terms: Vec<String> = Vec::new();
        let mut cur = String::new();
        for c in base.chars() {
            if is_ascii_punct(c) {
                if cur.chars().count() > 1 {
                    terms.push(cur.clone());
                }
                cur.clear();
            } else {
                cur.push(c);
            }
        }
        if cur.chars().count() > 1 {
            terms.push(cur);
        }
        return (phrase, terms);
    }
    let cleaned: String = base
        .chars()
        .filter(|c| {
            !matches!(
                c,
                ' ' | '\t'
                    | '\n'
                    | ','
                    | '.'
                    | '、'
                    | '，'
                    | '。'
                    | ';'
                    | '；'
                    | ':'
                    | '：'
                    | '!'
                    | '?'
                    | '！'
                    | '？'
                    | '"'
                    | '\''
                    | '“'
                    | '”'
                    | '‘'
                    | '’'
                    | '('
                    | ')'
                    | '（'
                    | '）'
                    | '《'
                    | '》'
            )
        })
        .collect();
    let cleaned = strip_zh_noise(&cleaned);
    let mut chunks: Vec<String> = Vec::new();
    let mut cur = String::new();
    for c in cleaned.chars() {
        if matches!(
            c,
            '的' | '是' | '在' | '有' | '和' | '与' | '及' | '跟' | '、'
        ) {
            if !cur.is_empty() {
                chunks.push(cur.clone());
                cur.clear();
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
        if chars.len() >= 4 {
            for n in 2..=4.min(chars.len()) {
                for i in 0..=(chars.len() - n) {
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

/// 真壳 `search`：`cues` 是 (start, end, text, zh)。
pub fn search(cues: &[(f64, f64, String, String)], query: &str) -> Vec<Hit> {
    let (phrase, terms) = query_terms(query);
    let mut out: Vec<Hit> = Vec::new();
    for (index, (start, end, text, zh)) in cues.iter().enumerate() {
        let low = text.to_lowercase();
        let low_zh = zh.to_lowercase();
        let mut score = 0i32;
        if !phrase.is_empty() && (low.contains(&phrase) || low_zh.contains(&phrase)) {
            score += 100;
        }
        let mut matched = 0i32;
        for t in &terms {
            if low.contains(t) || low_zh.contains(t) {
                matched += 1;
            }
        }
        if !terms.is_empty() {
            score += matched * 12;
            if matched as usize == terms.len() {
                score += 12;
            }
            score += (6.0_f64).min(((matched as f64) / (terms.len().max(1) as f64) * 6.0).floor())
                as i32;
        }
        if score > 0 {
            out.push(Hit {
                index,
                start: *start,
                end: *end,
                text: text.clone(),
                zh: zh.clone(),
                score,
            });
        }
    }
    out.sort_by(|a, b| {
        b.score.cmp(&a.score).then(
            a.start
                .partial_cmp(&b.start)
                .unwrap_or(std::cmp::Ordering::Equal),
        )
    });
    out
}

/// 真壳 `pickContext`：取前 `limit` 条命中，正文拼上「下一句」，压空白。
pub fn pick_context(cues: &[(f64, f64, String, String)], query: &str, limit: usize) -> Vec<Hit> {
    let hits = search(cues, query);
    hits.into_iter()
        .take(limit)
        .map(|mut h| {
            let next = cues
                .get(h.index + 1)
                .map(|c| c.2.clone())
                .unwrap_or_default();
            let joined = [h.text.clone(), next]
                .into_iter()
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(" ");
            h.text = joined.split_whitespace().collect::<Vec<_>>().join(" ");
            h
        })
        .collect()
}

/// 真壳 `buildPrompt`。
pub fn build_prompt(question: &str, hits: &[Hit]) -> String {
    let body = hits
        .iter()
        .map(|h| format!("[{}] {}", clock_label(h.start), h.text))
        .collect::<Vec<_>>()
        .join("\n");
    format!("<片段>\n{body}\n</片段>\n\n问题：{question}")
}

/// 真壳 `fmtClock`：有小时就是 `h:mm:ss`，否则 `m:ss`。
pub fn clock_label(sec: f64) -> String {
    let total = sec.max(0.).floor() as i64;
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
    let parts: Vec<f64> = text
        .split(':')
        .map(|p| p.trim().parse::<f64>().ok())
        .collect::<Option<Vec<_>>>()?;
    match parts.len() {
        3 => Some(parts[0] * 3600. + parts[1] * 60. + parts[2]),
        2 => Some(parts[0] * 60. + parts[1]),
        _ => None,
    }
}

/// 回答正文里的 `[m:ss]` / `[h:mm:ss]` 片段清单：返回 (纯文本段, 时间点) 交替序列。
/// 用于把引用渲成可点的按钮（真壳 `renderAnswer` 的正则替换）。
pub fn split_citations(answer: &str) -> Vec<(String, Option<f64>)> {
    let chars: Vec<char> = answer.chars().collect();
    let mut out: Vec<(String, Option<f64>)> = Vec::new();
    let mut buf = String::new();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '[' {
            // 往后找 ']'，中间只允许数字与冒号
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
            if j < chars.len() && chars[j] == ']' && parse_clock(&inner).is_some() {
                if !buf.is_empty() {
                    out.push((std::mem::take(&mut buf), None));
                }
                out.push((inner.clone(), parse_clock(&inner)));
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

#[cfg(test)]
mod tests {
    use super::*;

    fn cues() -> Vec<(f64, f64, String, String)> {
        vec![
            (0., 4., "Welcome back to the show.".into(), "".into()),
            (
                4.,
                9.,
                "This episode is sponsored by Acme Audio.".into(),
                "".into(),
            ),
            (
                9.,
                14.,
                "Use the promo code OFFICE for twenty percent off.".into(),
                "".into(),
            ),
            (
                22.,
                28.,
                "So Angela, walk us through the seating chart again.".into(),
                "".into(),
            ),
            (
                28.,
                34.,
                "Well, I had everyone arranged by how much they like me.".into(),
                "".into(),
            ),
        ]
    }

    #[test]
    fn english_terms_skip_short_words() {
        let (phrase, terms) = query_terms("Who said the seating chart?");
        assert_eq!(phrase, "who said the seating chart?");
        assert!(terms.contains(&"seating".to_string()));
        assert!(terms.contains(&"chart".to_string()));
        // 单字母/两字母以外的短词被丢掉
        assert!(!terms.contains(&"a".to_string()));
    }

    #[test]
    fn zh_terms_strip_filler_and_expand_ngrams() {
        let (phrase, terms) = query_terms("这集提过哪些车？");
        assert_eq!(phrase, "车");
        assert!(terms.contains(&"车".to_string()));
        // 长块要展开 2/3/4 字子串
        let (_, t2) = query_terms("座位表怎么排的");
        assert!(t2.iter().any(|t| t.chars().count() >= 2));
    }

    #[test]
    fn search_ranks_phrase_hits_first() {
        let hits = search(&cues(), "seating chart");
        assert_eq!(hits[0].start, 22.);
        assert!(hits[0].score >= 100);
    }

    #[test]
    fn search_returns_empty_when_nothing_matches() {
        assert!(search(&cues(), "quantum chromodynamics").is_empty());
    }

    #[test]
    fn pick_context_joins_next_cue_and_respects_limit() {
        let hits = pick_context(&cues(), "the", 2);
        assert!(hits.len() <= 2);
        assert!(hits[0].text.contains(" "));
    }

    #[test]
    fn build_prompt_wraps_hits_in_fragment_tags() {
        let hits = pick_context(&cues(), "seating", 1);
        let p = build_prompt("他们说了什么？", &hits);
        assert!(p.starts_with("<片段>\n"));
        assert!(p.contains("</片段>\n\n问题：他们说了什么？"));
        assert!(p.contains("[0:22]"));
    }

    #[test]
    fn clock_label_and_parse_roundtrip() {
        assert_eq!(clock_label(22.), "0:22");
        assert_eq!(clock_label(3661.), "1:01:01");
        assert_eq!(parse_clock("0:22"), Some(22.));
        assert_eq!(parse_clock("1:01:01"), Some(3661.));
        assert_eq!(parse_clock("abc"), None);
    }

    #[test]
    fn split_citations_marks_time_points() {
        let parts = split_citations("因为预算 [0:22]，另见 [1:02:03]。");
        assert_eq!(parts[0], ("因为预算 ".to_string(), None));
        assert_eq!(parts[1], ("0:22".to_string(), Some(22.)));
        assert_eq!(parts[2], ("，另见 ".to_string(), None));
        assert_eq!(parts[3], ("1:02:03".to_string(), Some(3723.)));
    }
}
