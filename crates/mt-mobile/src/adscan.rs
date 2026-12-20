//! 广告 / 推广 / 寒暄区间：直接桥接桌面端与移动端共用的 [`mt_core::adscan`]，
//! 这里只做 JSON 友好的入参类型，算法一行不重复。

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
