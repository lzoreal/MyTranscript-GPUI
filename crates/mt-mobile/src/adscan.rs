//! 广告 / 推广 / 寒暄区间：直接桥接桌面端与移动端共用的 [`mt_core::adscan`]，
//! 这里只做 JSON 友好的入参类型，算法一行不重复。

/// 旧数据里没有 tag 的区间一律按广告算。
const TAG_AD: &str = "ad";

use mt_core::adscan::{AdRange, analyze, apply_ad_edits, merge_ad_ranges};
use serde::{Deserialize, Serialize};

/// 一段字幕句（起止秒 + 原文），对应 Android `AdCue`。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct AdCue {
    pub start: f32,
    pub end: f32,
    pub text: String,
}

/// 扫一遍字幕找疑似区间（沿用 `mt-core` 规则：13 条句式、间隔 ≤8s 合并、最多 5 段广告等）。
pub fn analyze_cues(cues: &[AdCue]) -> Vec<AdRange> {
    let triples: Vec<(f32, f32, &str)> = cues
        .iter()
        .map(|c| (c.start, c.end, c.text.as_str()))
        .collect();
    analyze(&triples)
}

/// 合并启发式区间与 AI 区间。
pub fn merge(base: Vec<AdRange>, ai: Vec<AdRange>) -> Vec<AdRange> {
    merge_ad_ranges(base, ai)
}

/// 应用手动修正（隐藏 + 手动添加）。
pub fn edit(auto: Vec<AdRange>, hidden: &[(f32, f32)], added: &[AdRange]) -> Vec<AdRange> {
    apply_ad_edits(auto, hidden, added)
}

/// 单集的手动修正：`added` 手动标记的区间，`hidden` 被忽略的自动区间起止（对应 Android `AdEdit`）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct AdEdit {
    #[serde(default)]
    pub added: Vec<AdRange>,
    #[serde(default)]
    pub hidden: Vec<(f32, f32)>,
}

impl AdEdit {
    pub fn is_empty(&self) -> bool {
        self.added.is_empty() && self.hidden.is_empty()
    }
}

/// 编码后的 `added` 项（与 Android `AdScan.encodeEdits` 一致：不写 `ai` 字段）。
#[derive(Serialize)]
struct AddedOut<'a> {
    start: f32,
    end: f32,
    why: &'a str,
    strong: bool,
    tag: &'a str,
}

fn value_text(v: Option<&serde_json::Value>) -> String {
    match v {
        None | Some(serde_json::Value::Null) => String::new(),
        Some(serde_json::Value::String(s)) => s.clone(),
        Some(other) => other.to_string(),
    }
}

fn value_text_or(v: Option<&serde_json::Value>, fallback: &str) -> String {
    match v {
        None | Some(serde_json::Value::Null) => fallback.to_string(),
        Some(other) => value_text(Some(other)),
    }
}

fn value_bool(v: Option<&serde_json::Value>, fallback: bool) -> bool {
    match v {
        Some(serde_json::Value::Bool(b)) => *b,
        Some(serde_json::Value::String(s)) if s.eq_ignore_ascii_case("true") => true,
        Some(serde_json::Value::String(s)) if s.eq_ignore_ascii_case("false") => false,
        _ => fallback,
    }
}

fn value_f64(v: Option<&serde_json::Value>) -> f64 {
    match v {
        Some(serde_json::Value::Number(n)) => n.as_f64().unwrap_or(f64::NAN),
        Some(serde_json::Value::String(s)) => s.trim().parse::<f64>().unwrap_or(f64::NAN),
        _ => f64::NAN,
    }
}

/// 按单集 id 编码手动修正（跳过空修正，保持插入顺序）。
pub fn encode_edits(edits: &[(String, AdEdit)]) -> String {
    let mut root = serde_json::Map::new();
    for (episode_id, edit) in edits {
        if edit.is_empty() {
            continue;
        }
        let mut obj = serde_json::Map::new();
        let added: Vec<AddedOut<'_>> = edit
            .added
            .iter()
            .map(|r| AddedOut {
                start: r.start,
                end: r.end,
                why: r.why.as_str(),
                strong: r.strong,
                tag: r.tag.as_str(),
            })
            .collect();
        obj.insert(
            "added".into(),
            serde_json::to_value(added).unwrap_or(serde_json::Value::Array(Vec::new())),
        );
        obj.insert(
            "hidden".into(),
            serde_json::to_value(&edit.hidden).unwrap_or(serde_json::Value::Array(Vec::new())),
        );
        root.insert(episode_id.clone(), serde_json::Value::Object(obj));
    }
    serde_json::Value::Object(root).to_string()
}

/// 解析手动修正（字段缺失 / 非法 / 空修正跳过，保持文件里的键顺序）。
pub fn decode_edits(raw: &str) -> Vec<(String, AdEdit)> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let Ok(serde_json::Value::Object(root)) = serde_json::from_str::<serde_json::Value>(raw) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for (episode_id, v) in &root {
        let serde_json::Value::Object(obj) = v else {
            continue;
        };
        let mut added = Vec::new();
        if let Some(serde_json::Value::Array(added_arr)) = obj.get("added") {
            for item in added_arr {
                let serde_json::Value::Object(r) = item else {
                    continue;
                };
                let start = value_f64(r.get("start"));
                let end = value_f64(r.get("end"));
                if start.is_nan() || end.is_nan() || end <= start {
                    continue;
                }
                let tag = value_text_or(r.get("tag"), TAG_AD);
                added.push(AdRange {
                    start: start as f32,
                    end: end as f32,
                    why: value_text_or(r.get("why"), "手动标记"),
                    strong: value_bool(r.get("strong"), true),
                    ai: value_bool(r.get("ai"), false),
                    tag: if tag.trim().is_empty() {
                        TAG_AD.to_string()
                    } else {
                        tag
                    },
                });
            }
        }
        let mut hidden = Vec::new();
        if let Some(serde_json::Value::Array(hidden_arr)) = obj.get("hidden") {
            for item in hidden_arr {
                let serde_json::Value::Array(pair) = item else {
                    continue;
                };
                let s = value_f64(pair.first());
                let e = value_f64(pair.get(1));
                if s.is_nan() || e.is_nan() {
                    continue;
                }
                hidden.push((s as f32, e as f32));
            }
        }
        let edit = AdEdit { added, hidden };
        if !edit.is_empty() {
            out.push((episode_id.clone(), edit));
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn cue(start: f32, end: f32, text: &str) -> AdCue {
        AdCue {
            start,
            end,
            text: text.to_string(),
        }
    }

    #[test]
    fn spots_sponsored_block_and_pads_one_second() {
        let cues = vec![
            cue(10.0, 12.0, "Welcome back to the show."),
            cue(12.5, 16.0, "This episode is sponsored by Squarespace."),
            cue(16.5, 20.0, "Go to squarespace dot com for a free trial."),
            cue(30.0, 34.0, "Back to our conversation about editing."),
        ];
        let ranges = analyze_cues(&cues);
        assert_eq!(ranges.len(), 1);
        assert_eq!(ranges[0].tag, mt_core::adscan::TAG_AD);
        assert!(ranges[0].strong);
        // 命中句 12.5–16.0s，两侧各外扩 1 秒 → 11.5–17.0s（第二条没命中赞助句式，不扩段）
        assert!((ranges[0].start - 11.5).abs() < 1e-4);
        assert!((ranges[0].end - 17.0).abs() < 1e-4);
    }

    #[test]
    fn edits_hide_and_add_ranges() {
        let auto = vec![AdRange {
            start: 10.0,
            end: 20.0,
            why: "auto".into(),
            strong: true,
            ai: false,
            tag: "ad".into(),
        }];
        let added = vec![AdRange {
            start: 50.0,
            end: 56.0,
            why: "手动标记".into(),
            strong: true,
            ai: false,
            tag: "promo".into(),
        }];
        let out = edit(auto.clone(), &[(10.0, 20.0)], &added);
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].start, 50.0);
        assert_eq!(out[0].tag, "promo");
        // hidden 容差之外不隐藏
        assert_eq!(edit(auto, &[(12.0, 20.0)], &[]).len(), 1);
    }

    #[test]
    fn ai_and_base_overlap_merge_keeping_heuristic_why() {
        let base = vec![AdRange {
            start: 10.0,
            end: 20.0,
            why: "heuristic".into(),
            strong: true,
            ai: false,
            tag: "ad".into(),
        }];
        let ai = vec![AdRange {
            start: 19.5,
            end: 26.0,
            why: "ai reason".into(),
            strong: false,
            ai: true,
            tag: "ad".into(),
        }];
        let out = merge(base, ai);
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].why, "heuristic");
        assert!(out[0].ai);
        assert_eq!(out[0].start, 10.0);
        assert_eq!(out[0].end, 26.0);
    }
}
