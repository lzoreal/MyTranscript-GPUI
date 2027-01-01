//! 跨集问答（「问库」）的纯逻辑：跨节目检索原话、拼装带节目名的提示词、
//! 解析 `[节目名 m:ss]` 引用。
//!
//! 打分规则与 `ask`（单集问答）完全一致，只是把同一查询跑在多个单集的文字稿上，
//! 再把命中按分数聚合排序。提示词要求模型用 `[节目名 m:ss]` 标注来源，
//! 应用层据此跳到对应单集的时间点。

use crate::ask::{self, ASK_TOP};

/// 语料里的一集（调用方从本地文字稿缓存装载）。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct CorpusEp {
    pub id: String,
    pub show: String,
    pub title: String,
    /// (start, end, 原文, 中文译文)
    pub cues: Vec<(f64, f64, String, String)>,
}

/// 跨集命中。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct LibHit {
    pub ep: String,
    pub show: String,
    pub title: String,
    pub index: usize,
    pub start: f64,
    pub end: f64,
    pub text: String,
    pub zh: String,
    pub score: i32,
}

/// 跨集问答系统提示词。
pub const LIB_SYSTEM: &str = "你是跨节目播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面必须标出来源，格式必须是 [节目名 m:ss] 或 [节目名 h:mm:ss]，节目名照抄片段标签，例如 [硬地骇客 12:30]。\n3. 片段里没有相关信息时，直接回答「这些节目里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。";

/// 在一组单集上检索，返回按分数降序的跨集命中（同分按语料顺序、时间升序）。
pub fn search_library(eps: &[CorpusEp], query: &str, top: usize) -> Vec<LibHit> {
    let mut out: Vec<LibHit> = Vec::new();
    for ep in eps {
        let hits = ask::search(&ep.cues, query);
        for h in hits.into_iter().take(3) {
            out.push(LibHit {
                ep: ep.id.clone(),
                show: ep.show.clone(),
                title: ep.title.clone(),
                index: h.index,
                start: h.start,
                end: h.end,
                text: h.text,
                zh: h.zh,
                score: h.score,
            });
        }
    }
    out.sort_by(|a, b| b.score.cmp(&a.score).then(a.start.total_cmp(&b.start)));
    if top > 0 {
        out.truncate(top);
    }
    out
}

/// 取前 `limit` 条跨集命中，并把每段正文拼上「下一句」，压空白。
pub fn pick_library_context(eps: &[CorpusEp], query: &str, limit: usize) -> Vec<LibHit> {
    let mut hits = search_library(eps, query, limit);
    for h in &mut hits {
        let next = eps
            .iter()
            .find(|e| e.id == h.ep)
            .and_then(|e| e.cues.get(h.index + 1))
            .map(|c| c.2.clone())
            .unwrap_or_default();
        let joined = [h.text.clone(), next]
            .into_iter()
            .filter(|s| !s.is_empty())
            .collect::<Vec<_>>()
            .join(" ");
        h.text = joined.split_whitespace().collect::<Vec<_>>().join(" ");
    }
    hits
}

/// 拼跨集问答提示词：每段用 `[节目名 m:ss]` 开头，模型会照抄这个标签。
pub fn build_library_prompt(question: &str, hits: &[LibHit]) -> String {
    let body = hits
        .iter()
        .map(|h| {
            format!(
                "[{} {}] {}",
                citation_name(&h.show, &h.title),
                ask::clock_label(h.start),
                h.text
            )
        })
        .collect::<Vec<_>>()
        .join("\n");
    format!("<片段>\n{body}\n</片段>\n\n问题：{question}")
}

/// 引用里节目名的写法：优先节目名；空节目名时退回落标题。
pub fn citation_name<'a>(show: &'a str, title: &'a str) -> &'a str {
    let s = show.trim();
    if s.is_empty() { title.trim() } else { s }
}

/// 回答里的引用片段：`[节目名 m:ss]` → `Some((节目名, 秒))`，纯 `[m:ss]` → `Some(("", 秒))`。
/// 非引用方括号（如 `[1]`、`[注]`）按普通文本保留。
pub fn split_library_citations(answer: &str) -> Vec<(String, Option<(String, f64)>)> {
    let chars: Vec<char> = answer.chars().collect();
    let mut out: Vec<(String, Option<(String, f64)>)> = Vec::new();
    let mut buf = String::new();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '[' {
            let mut j = i + 1;
            let mut inner = String::new();
            while j < chars.len() && chars[j] != ']' && chars[j] != '\n' {
                inner.push(chars[j]);
                j += 1;
            }
            if j < chars.len() && chars[j] == ']' {
                let trimmed = inner.trim();
                let (name, clock) = match trimmed.rsplit_once(' ') {
                    Some((n, c)) => (n.trim().to_string(), c.trim()),
                    None => (String::new(), trimmed),
                };
                if let Some(at) = ask::parse_clock(clock) {
                    if !buf.is_empty() {
                        out.push((std::mem::take(&mut buf), None));
                    }
                    out.push((inner.clone(), Some((name, at))));
                    i = j + 1;
                    continue;
                }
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

/// 跨集问答用的上下文条数上限（沿用单集问答的 8 段）。
pub const LIB_TOP: usize = ASK_TOP;

#[cfg(test)]
mod tests {
    use super::*;

    fn ep(id: &str, show: &str, lines: &[&str]) -> CorpusEp {
        CorpusEp {
            id: id.into(),
            show: show.into(),
            title: format!("{show} 的一集"),
            cues: lines
                .iter()
                .enumerate()
                .map(|(i, s)| {
                    (
                        i as f64 * 10.,
                        i as f64 * 10. + 9.,
                        s.to_string(),
                        String::new(),
                    )
                })
                .collect(),
        }
    }

    #[test]
    fn searches_across_episodes_and_ranks_by_score() {
        let eps = vec![
            ep(
                "a",
                "节目甲",
                &["聊聊 Rust 的所有权", "无关内容", "Rust 编译速度"],
            ),
            ep("b", "节目乙", &["完全无关", "也提到 rust 一点点"]),
            ep("c", "节目丙", &["没有关键词"]),
        ];
        let hits = search_library(&eps, "Rust", 10);
        assert_eq!(hits.len(), 3);
        assert_eq!(hits[0].show, "节目甲");
        assert_eq!(hits[0].start, 0.);
        // 同分按时间升序：乙 10s 排在甲的第二段 20s 前面
        assert_eq!(hits[1].show, "节目乙");
        assert_eq!(hits[2].show, "节目甲");
        assert_eq!(hits[2].start, 20.);
        let top2 = search_library(&eps, "Rust", 2);
        assert_eq!(top2.len(), 2);
        assert!(search_library(&eps, "zzzznohit", 5).is_empty());
    }

    #[test]
    fn context_joins_next_sentence_and_prompt_labels_show() {
        let eps = vec![ep("a", "节目甲", &["第一句讲 Rust", "下一句补充说明"])];
        let hits = pick_library_context(&eps, "Rust", 4);
        assert_eq!(hits.len(), 1);
        assert!(hits[0].text.contains("下一句补充说明"));
        let prompt = build_library_prompt("怎么讲 Rust？", &hits);
        assert!(prompt.contains("[节目甲 0:00]"));
        assert!(prompt.contains("问题：怎么讲 Rust？"));
        assert!(LIB_SYSTEM.contains("[节目名 m:ss]"));
    }

    #[test]
    fn splits_show_citations_and_plain_clock() {
        let parts = split_library_citations(
            "他提到所有权很关键 [节目甲 12:30]，另一个节目也聊过 [节目乙 1:02:03]，同一集 [0:45]。",
        );
        let cites: Vec<_> = parts.iter().filter_map(|(_, c)| c.clone()).collect();
        assert_eq!(
            cites,
            vec![
                ("节目甲".to_string(), 750.),
                ("节目乙".to_string(), 3723.),
                ("".to_string(), 45.),
            ]
        );
        // 普通方括号不当引用
        let plain = split_library_citations("参考 [1] 与 [注]");
        assert!(plain.iter().all(|(_, c)| c.is_none()));
        assert!(
            plain
                .iter()
                .map(|(t, _)| t.as_str())
                .collect::<String>()
                .contains("[1]")
        );
    }
}
