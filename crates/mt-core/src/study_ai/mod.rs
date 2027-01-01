//! AI 学英语的**数据形状 + 提示词 + 宽松解析**（纯逻辑）。
//!
//! 模型返回的 JSON 不能信：字段可能缺、类型可能错、外面还可能裹围栏或开场白。
//! 这里把「读成什么」定死，解析一律容错——缺字段就是空、坏整条就退回 `raw`
//! 让界面把原文摊出来，绝不 panic、绝不整屏白。
//!
//! 提示词逐字对齐真壳 `study/ui.js`：当前句 1077、整集 1130、问答 1483。
//!
//! 分层（每层一个文件，都在这里重导出，外部只见 `mt_core::study_ai::*`）：
//! - [`model`]：结构体，字段名与真壳一致；
//! - [`parse`]：模型文本 → 结构体，全程容错；
//! - [`prompt`]：当前句 / 问答的 system + user 模板；
//! - [`episode`]：整集分段与合并、章节 / 金句、术语与正文匹配。

use serde::{Deserialize, Serialize};
use serde_json::Value;

mod chapter;
mod episode;
mod model;
mod parse;
mod prompt;
mod term;
#[cfg(test)]
mod tests;

pub use chapter::*;
pub use episode::*;
pub use model::*;
pub use parse::*;
pub use prompt::*;
pub use term::*;

/// 整集总结固定切几块（真壳 `STUDY_SUMMARY_CHUNKS = 3`）。
pub const EPISODE_CHUNKS: usize = 3;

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
