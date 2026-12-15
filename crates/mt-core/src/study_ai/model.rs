//! 学英语的数据形状：字段名与真壳 `studyCache` / API 返回一一对应。

use super::*;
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

    pub(super) fn from(v: &Value) -> Option<Self> {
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
    pub(super) fn from(v: &Value) -> Option<Self> {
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

