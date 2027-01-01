//! 文字稿内查找（与 Android `TranscriptSearch` 同口径）：
//! 英文原文与中文译文都查，大小写不敏感，按出现顺序返回，命中不重叠。
//!
//! 区间单位是 **UTF-16 code unit**（Kotlin/Compose `String` 下标），闭区间 `[start, end]`，
//! 这样 Android 侧 `AnnotatedString` 高亮不需要再做下标换算。

use std::collections::HashMap;

use serde::{Deserialize, Serialize};

use crate::transcript::Line;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Field {
    En,
    Zh,
}

/// 一处命中；线上键名尽量短（`l` 行号 / `f` 字段 / `s` 起 / `e` 止，含两端）。
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Hit {
    #[serde(rename = "l")]
    pub line_index: usize,
    #[serde(rename = "f")]
    pub field: Field,
    #[serde(rename = "s")]
    pub start: usize,
    #[serde(rename = "e")]
    pub end: usize,
}

/// 在整份文字稿里找 `query`；空查询或没有命中返回空表。
pub fn find(lines: &[Line], query: &str) -> Vec<Hit> {
    let Some(needle) = needle_units(query) else {
        return Vec::new();
    };
    let mut hits = Vec::new();
    for (line_index, line) in lines.iter().enumerate() {
        collect(&line.en, &needle, line_index, Field::En, &mut hits);
        collect(&line.zh, &needle, line_index, Field::Zh, &mut hits);
    }
    hits
}

/// 把查询词规整成折叠后的 UTF-16 码元；空查询 / 纯空白返回 `None`。
fn needle_units(query: &str) -> Option<Vec<u16>> {
    let raw = query.trim();
    if raw.is_empty() {
        return None;
    }
    let needle = fold_units(raw);
    if needle.is_empty() {
        None
    } else {
        Some(needle)
    }
}

fn collect(text: &str, needle: &[u16], line_index: usize, field: Field, out: &mut Vec<Hit>) {
    if text.is_empty() {
        return;
    }
    collect_units(&fold_units(text), needle, line_index, field, out);
}

fn collect_units(hay: &[u16], needle: &[u16], line_index: usize, field: Field, out: &mut Vec<Hit>) {
    if hay.is_empty() || needle.len() > hay.len() {
        return;
    }
    let last_start = hay.len() - needle.len();
    let mut from = 0usize;
    while from <= last_start {
        let Some(at) = (from..=last_start).find(|&i| hay[i..i + needle.len()] == *needle) else {
            break;
        };
        out.push(Hit {
            line_index,
            field,
            start: at,
            end: at + needle.len() - 1,
        });
        from = at + needle.len();
    }
}

/// 会话里的一行：打开时就把英文 / 中文折叠成小写 UTF-16 码元，之后的每次查询只做子串扫描。
#[derive(Clone, Debug)]
pub struct FoldedLine {
    en: Vec<u16>,
    zh: Vec<u16>,
}

impl FoldedLine {
    pub fn new(line: &Line) -> Self {
        Self {
            en: fold_units(&line.en),
            zh: fold_units(&line.zh),
        }
    }

    fn find(&self, line_index: usize, needle: &[u16], out: &mut Vec<Hit>) {
        collect_units(&self.en, needle, line_index, Field::En, out);
        collect_units(&self.zh, needle, line_index, Field::Zh, out);
    }
}

/// 查找会话表：调用方（JNI 桥）持有并串行访问。
///
/// `open` 接收整份文字稿并解析、折叠一次，之后同一个句柄上的查询不再重复序列化 / 解析 / 折叠；
/// 句柄从 1 递增，永不复用，`close` 后旧句柄返回 `None`。这里只是普通结构体，
/// 不做任何全局状态，方便宿主单测独立构造。
#[derive(Default)]
pub struct Sessions {
    next: u64,
    docs: HashMap<u64, Vec<FoldedLine>>,
}

impl Sessions {
    pub fn new() -> Self {
        Self::default()
    }

    /// 打开一份文字稿，返回句柄（非 0）。
    pub fn open(&mut self, lines: &[Line]) -> u64 {
        self.next = self.next.wrapping_add(1);
        if self.next == 0 {
            self.next = 1;
        }
        let handle = self.next;
        let doc = lines.iter().map(FoldedLine::new).collect();
        if let Some(old) = self.docs.insert(handle, doc) {
            drop(old);
        }
        handle
    }

    /// 关闭句柄；句柄不存在返回 `false`。
    pub fn close(&mut self, handle: u64) -> bool {
        self.docs.remove(&handle).is_some()
    }

    /// 在指定句柄的稿子里查找；句柄不存在 / 已关闭返回 `None`，空查询返回空表。
    pub fn find(&self, handle: u64, query: &str) -> Option<Vec<Hit>> {
        let doc = self.docs.get(&handle)?;
        let Some(needle) = needle_units(query) else {
            return Some(Vec::new());
        };
        let mut hits = Vec::new();
        for (line_index, line) in doc.iter().enumerate() {
            line.find(line_index, &needle, &mut hits);
        }
        Some(hits)
    }

    /// 当前打开的会话数。
    pub fn len(&self) -> usize {
        self.docs.len()
    }

    pub fn is_empty(&self) -> bool {
        self.docs.is_empty()
    }
}

/// UTF-16 code unit 序列，逐码元转小写（Java `String.indexOf(ignoreCase=true)` 的近似等价）。
fn fold_units(s: &str) -> Vec<u16> {
    s.encode_utf16().map(fold_unit).collect()
}

fn fold_unit(u: u16) -> u16 {
    if u < 0x80 {
        let b = u as u8;
        return if b.is_ascii_uppercase() {
            (b + 32) as u16
        } else {
            u
        };
    }
    match char::from_u32(u as u32) {
        Some(c) => {
            let mut lower = c.to_lowercase();
            match (lower.next(), lower.next()) {
                (Some(l), None) => l as u16,
                _ => u,
            }
        }
        None => u,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::transcript::Line;

    fn line(index: usize, en: &str, zh: &str) -> Line {
        Line {
            index,
            start: index as f64 * 4.0,
            end: index as f64 * 4.0 + 3.0,
            en: en.to_string(),
            zh: zh.to_string(),
            words: Vec::new(),
        }
    }

    fn ranges(hits: &[Hit], field: Field) -> Vec<(usize, usize)> {
        hits.iter()
            .filter(|h| h.field == field)
            .map(|h| (h.start, h.end))
            .collect()
    }

    #[test]
    fn finds_case_insensitive_english_matches_in_order() {
        let lines = [
            line(0, "Hello world, hello again.", ""),
            line(1, "Nothing here.", ""),
            line(2, "HELLO from the other line.", ""),
        ];
        let hits = find(&lines, "hello");
        assert_eq!(hits.len(), 3);
        assert!(hits.iter().all(|h| h.field == Field::En));
        assert_eq!(
            hits.iter().map(|h| h.line_index).collect::<Vec<_>>(),
            vec![0, 0, 2]
        );
        assert_eq!((hits[0].start, hits[0].end), (0, 4));
        assert_eq!((hits[1].start, hits[1].end), (13, 17));
        assert_eq!((hits[2].start, hits[2].end), (0, 4));
    }

    #[test]
    fn finds_chinese_substring_in_translation() {
        let lines = [
            line(0, "Hello", "你好，世界。你好！"),
            line(1, "Bye", "再见"),
        ];
        let hits = find(&lines, "你好");
        assert_eq!(hits.len(), 2);
        assert!(
            hits.iter()
                .all(|h| h.field == Field::Zh && h.line_index == 0)
        );
        assert_eq!((hits[0].start, hits[0].end), (0, 1));
        assert_eq!((hits[1].start, hits[1].end), (6, 7));
    }

    #[test]
    fn blank_query_or_no_match_returns_empty() {
        let lines = [line(0, "Hello world.", "")];
        assert!(find(&lines, "").is_empty());
        assert!(find(&lines, "   ").is_empty());
        assert!(find(&lines, "missing").is_empty());
    }

    #[test]
    fn matches_are_non_overlapping_and_split_by_field() {
        let lines = [line(0, "aaaa", "aaaaa"), line(1, "aa", "无")];
        let hits = find(&lines, "aa");
        assert_eq!(hits.len(), 5);
        assert_eq!(ranges(&hits, Field::En), vec![(0, 1), (2, 3), (0, 1)]);
        assert_eq!(ranges(&hits, Field::Zh), vec![(0, 1), (2, 3)]);
    }

    #[test]
    fn offsets_are_utf16_code_units() {
        // 😀 在 UTF-16 里占 2 个码元，Kotlin 的 String.indexOf 从第 3 个下标开始算
        let lines = [line(0, "😀 hi 😀", "")];
        let hits = find(&lines, "hi");
        assert_eq!(hits.len(), 1);
        assert_eq!((hits[0].start, hits[0].end), (3, 4));
    }

    #[test]
    fn hit_wire_shape() {
        let lines = [line(0, "hello", "")];
        let hits = find(&lines, "he");
        let json = serde_json::to_string(&hits).unwrap();
        assert_eq!(json, r#"[{"l":0,"f":"en","s":0,"e":1}]"#);
    }

    #[test]
    fn sessions_match_stateless_find() {
        let lines = [
            line(0, "Hello world, hello again.", "你好，世界。你好！"),
            line(1, "😀 hi 😀", "无"),
            line(2, "HELLO from the other line.", "hello"),
        ];
        let mut sessions = Sessions::new();
        let handle = sessions.open(&lines);
        assert_ne!(handle, 0);
        assert_eq!(sessions.len(), 1);
        for q in ["hello", "HELLO", "你好", "hi", "  ", "", "missing"] {
            assert_eq!(
                sessions.find(handle, q),
                Some(find(&lines, q)),
                "query {q:?}"
            );
        }
    }

    #[test]
    fn handles_are_unique_and_close_invalidates() {
        let lines = [line(0, "alpha beta", "甲乙"), line(1, "beta", "乙")];
        let mut sessions = Sessions::new();
        let a = sessions.open(&lines);
        let b = sessions.open(&lines);
        assert_ne!(a, b);
        assert_eq!(sessions.len(), 2);
        assert_eq!(sessions.find(a, "beta"), Some(find(&lines, "beta")));
        assert!(sessions.close(a));
        assert!(!sessions.close(a));
        assert_eq!(sessions.find(a, "beta"), None);
        assert!(sessions.find(0, "beta").is_none());
        // 关闭一个句柄不影响另一个
        assert_eq!(sessions.find(b, "beta"), Some(find(&lines, "beta")));
        assert_eq!(sessions.len(), 1);
    }

    #[test]
    fn empty_doc_session_returns_no_hits() {
        let lines: [Line; 0] = [];
        let mut sessions = Sessions::new();
        let h = sessions.open(&lines);
        assert_eq!(sessions.find(h, "x"), Some(Vec::new()));
        assert!(sessions.find(h, "").unwrap().is_empty());
    }
}
