//! 广告区间（真壳 `builtin-plugins/adscan/main.js`）：**纯文本启发式**，不碰音频指纹。
//!
//! 真壳用 13 条正则扫字幕里的赞助句式，命中后按「间隔 ≤ 8 秒」合并成区间，
//! 再丢掉「时长 < 6 秒且不是强句式」的段，最多留 5 段，最后两侧各外扩 1 秒。
//! 这里不引 regex 依赖（mt-core 只允许 std/serde），逐条用字符串判断等价实现。

use serde::{Deserialize, Serialize};

/// 一段疑似广告。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct AdRange {
    pub start: f32,
    pub end: f32,
    /// 命中的那句原文（前 42 个字符 + 省略号）或 AI 给的理由
    pub why: String,
    /// 强句式（sponsored by / brought to you by / 本节目由…赞助 / this episode is sponsored）
    #[serde(default)]
    pub strong: bool,
    /// 来自 AI 语义识别（非纯文本启发式）
    #[serde(default)]
    pub ai: bool,
    /// 区间类别：`ad` 广告 / `promo` 自我推广（订阅、周边、巡演）/ `filler` 寒暄跑题；空按 `ad` 算
    #[serde(default)]
    pub tag: String,
}

pub const TAG_AD: &str = "ad";
pub const TAG_PROMO: &str = "promo";
pub const TAG_FILLER: &str = "filler";

impl AdRange {
    /// 归一化后的类别（兼容旧存档里没有 tag 的区间，一律当广告）。
    pub fn tag_name(&self) -> &str {
        if self.tag.is_empty() {
            TAG_AD
        } else {
            &self.tag
        }
    }
}

/// 跳过级别是否允许自动跳过这一类区间（真壳 `skipWanted` 的档位口径）。
pub fn skip_allowed(level: crate::store::SkipLevel, tag: &str) -> bool {
    match level {
        crate::store::SkipLevel::Ads => tag == TAG_AD,
        crate::store::SkipLevel::AdsPromo => tag == TAG_AD || tag == TAG_PROMO,
        crate::store::SkipLevel::All => tag == TAG_AD || tag == TAG_PROMO || tag == TAG_FILLER,
    }
}

/// 自我推广：订阅 / 周边 / 巡演 / 会员 / 评价等（真壳跳过级别 2）。
pub fn promo_hit(text: &str) -> bool {
    let low = text.to_lowercase();
    for k in [
        "subscribe",
        "patreon",
        "merch",
        "tour dates",
        "on tour",
        "live show",
        "get tickets",
        "newsletter",
        "leave a review",
        "leave us a review",
        "rate us",
        "follow us",
        "support the show",
        "become a member",
        "bonus episode",
    ] {
        if low.contains(k) {
            return true;
        }
    }
    for k in [
        "订阅",
        "关注我们",
        "周边",
        "巡演",
        "打赏",
        "加入会员",
        "转发",
        "点赞",
        "好评",
        "听友群",
    ] {
        if text.contains(k) {
            return true;
        }
    }
    false
}

/// 寒暄跑题：开场客套、题外话、扯远了等（真壳跳过级别 3，高误判档，只收窄口径短语）。
pub fn filler_hit(text: &str) -> bool {
    let low = text.to_lowercase();
    for k in [
        "how are you doing",
        "how's everyone",
        "before we get started",
        "before we dive in",
        "before we jump in",
        "quick aside",
        "off topic",
        "going off on a tangent",
        "where was i",
        "as i was saying",
        "welcome back to the show",
        "thanks for listening",
    ] {
        if low.contains(k) {
            return true;
        }
    }
    for k in ["欢迎回来", "题外话", "扯远了", "说回正题", "寒暄"] {
        if text.contains(k) {
            return true;
        }
    }
    false
}

/// 命中标记：真壳 `PATTERNS.find(...)` 只关心「有没有命中」，不区分哪条。
pub fn hit(text: &str) -> bool {
    let low = text.to_lowercase();
    // 1 sponsored by / 2 brought to you by / 7 this episode is sponsored / 8 advertisement / 9 we'll be right back
    if low.contains("sponsored by")
        || low.contains("brought to you by")
        || low.contains("this episode is sponsored")
        || low.contains("advertisement")
        || low.contains("we'll be right back")
        || low.contains("we’ll be right back")
    {
        return true;
    }
    // 3 support for this (podcast|episode) (comes|is provided)
    if low.contains("support for this")
        && (low.contains("podcast") || low.contains("episode"))
        && (low.contains("comes") || low.contains("is provided"))
    {
        return true;
    }
    // 4 our (sponsor|partners?) (is|are)
    for key in ["our sponsor", "our partner"] {
        if let Some(i) = low.find(key) {
            let rest = &low[i + key.len()..];
            if rest.starts_with(" is")
                || rest.starts_with(" are")
                || rest.starts_with("s is")
                || rest.starts_with("s are")
            {
                return true;
            }
        }
    }
    // 5 use (the )?(promo )?code
    if let Some(ci) = low.find("code")
        && low[..ci].contains("use ")
    {
        return true;
    }
    // 6 promo code
    if low.contains("promo code") {
        return true;
    }
    // 10 本节目由…（20 字内）赞助 / 支持
    if let Some(i) = text.find("本节目由") {
        let tail: String = text[i + "本节目由".len()..].chars().take(20).collect();
        if tail.contains("赞助") || tail.contains("支持") {
            return true;
        }
    }
    // 11 （感谢|由）…（16 字内）赞助 / 冠名
    for key in ["感谢", "由"] {
        let mut from = 0;
        while let Some(i) = text[from..].find(key) {
            let at = from + i + key.len();
            let tail: String = text[at..].chars().take(16).collect();
            if tail.contains("赞助") || tail.contains("冠名") {
                return true;
            }
            from = at;
        }
    }
    // 12 优惠码 / 折扣码 / 专属链接；13 广告时间 / 广告之后
    text.contains("优惠码")
        || text.contains("折扣码")
        || text.contains("专属链接")
        || text.contains("广告时间")
        || text.contains("广告之后")
}

/// 强句式（决定「短段也保留」）。
pub fn strong(text: &str) -> bool {
    let low = text.to_lowercase();
    if low.contains("sponsored by")
        || low.contains("brought to you by")
        || low.contains("this episode is sponsored")
    {
        return true;
    }
    if let Some(i) = text.find("本节目由") {
        let tail: String = text[i + "本节目由".len()..].chars().take(20).collect();
        return tail.contains("赞助") || tail.contains("支持");
    }
    false
}

fn why(text: &str) -> String {
    let head: String = text.chars().take(42).collect();
    if text.chars().count() > 42 {
        format!("{head}…")
    } else {
        head
    }
}

/// 扫一遍字幕找出疑似广告/推广/寒暄区间（`cues` 为 `(start, end, text)`）。
pub fn analyze(cues: &[(f32, f32, &str)]) -> Vec<AdRange> {
    let mut hits: Vec<AdRange> = Vec::new();
    for (start, end, text) in cues {
        // 一句只归一个类别：广告 > 自我推广 > 寒暄
        let tag = if hit(text) {
            TAG_AD
        } else if promo_hit(text) {
            TAG_PROMO
        } else if filler_hit(text) {
            TAG_FILLER
        } else {
            continue;
        };
        hits.push(AdRange {
            start: *start,
            end: *end,
            why: why(text),
            strong: strong(text),
            ai: false,
            tag: tag.to_string(),
        });
    }
    // 同类且间隔 ≤ 8 秒的合成一段
    let mut merged: Vec<AdRange> = Vec::new();
    for h in hits {
        match merged.last_mut() {
            Some(last) if last.tag == h.tag && h.start - last.end <= 8. => {
                last.end = last.end.max(h.end);
                last.strong = last.strong || h.strong;
            }
            _ => merged.push(h),
        }
    }
    // 广告最多留 5 段，推广/寒暄各自最多 4 段；短段只有强句式广告才留
    let mut out: Vec<AdRange> = Vec::new();
    for tag in [TAG_AD, TAG_PROMO, TAG_FILLER] {
        let cap = if tag == TAG_AD { 5 } else { 4 };
        let kept: Vec<AdRange> = merged
            .iter()
            .filter(|r| r.tag == tag)
            .filter(|r| (r.end - r.start) >= 6. || (tag == TAG_AD && r.strong))
            .take(cap)
            .cloned()
            .collect();
        out.extend(kept);
    }
    out.sort_by(|a, b| a.start.total_cmp(&b.start).then(a.end.total_cmp(&b.end)));
    out.into_iter()
        .map(|r| AdRange {
            start: (r.start - 1.).max(0.),
            end: r.end + 1.,
            why: r.why,
            strong: r.strong,
            ai: false,
            tag: r.tag,
        })
        .collect()
}

/// 合并启发式区间与 AI 语义区间：按起点排序，重叠或间隔 ≤1 秒的并成一段。
/// 合并后理由优先保留启发式命中的原句（更可核对），没有才用 AI 给的理由；
/// 只要合并体里含 AI 段就记 `ai = true`。
pub fn merge_ad_ranges(mut base: Vec<AdRange>, ai: Vec<AdRange>) -> Vec<AdRange> {
    base.extend(ai);
    base.sort_by(|a, b| {
        a.start
            .total_cmp(&b.start)
            .then(a.end.total_cmp(&b.end))
            .then(a.tag_name().cmp(b.tag_name()))
    });
    let mut out: Vec<AdRange> = Vec::new();
    for r in base {
        if let Some(last) = out.last_mut()
            && r.start <= last.end + 1.0
            && last.tag_name() == r.tag_name()
        {
            let keep_why = if last.ai && !r.ai {
                r.why.clone()
            } else {
                last.why.clone()
            };
            last.start = last.start.min(r.start);
            last.end = last.end.max(r.end);
            last.strong = last.strong || r.strong;
            last.ai = last.ai || r.ai;
            last.why = keep_why;
            continue;
        }
        out.push(r);
    }
    out
}

/// 应用手动修正：先滤掉 `hidden`（起止各留 1s / 1.5s 容差，自动结果每次重算起点可能差零点几秒），
/// 再并入 `added`，最后按起点排序合并重叠。纯函数，方便单测。
pub fn apply_ad_edits(
    auto: Vec<AdRange>,
    hidden: &[(f32, f32)],
    added: &[AdRange],
) -> Vec<AdRange> {
    let mut base: Vec<AdRange> = auto
        .into_iter()
        .filter(|r| {
            !hidden
                .iter()
                .any(|(s, e)| (r.start - *s).abs() <= 1.0 && (r.end - *e).abs() <= 1.5)
        })
        .collect();
    base.extend(added.iter().cloned());
    merge_ad_ranges(base, Vec::new())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn spots_sponsor_sentences() {
        assert!(hit("This episode is sponsored by Squarespace."));
        assert!(hit("Brought to you by BetterHelp."));
        assert!(hit("本节目由某某品牌赞助播出。"));
        assert!(hit("使用优惠码 OFFICE 立减。"));
        assert!(hit("广告时间，马上回来。"));
        assert!(!hit(
            "We were on The Office together, and we're best friends."
        ));
    }

    #[test]
    fn strong_ones_kept_even_if_short() {
        assert!(strong("Sponsored by Acme."));
        assert!(!strong("Our sponsors are here."));
    }

    #[test]
    fn merges_nearby_and_pads_one_second() {
        // 三句命中且间隔 ≤8 → 合成一段；外扩 1 秒
        let cues = [
            (10., 12., "This episode is sponsored by Acme."),
            (13., 15., "Use the promo code SAVE."),
            (16., 20., "We'll be right back."),
        ];
        let r = analyze(&cues);
        assert_eq!(r.len(), 1);
        assert_eq!(r[0].start, 9.);
        assert_eq!(r[0].end, 21.);
        assert!(r[0].strong);
        assert!(r[0].why.ends_with('.'));
    }

    #[test]
    fn drops_short_weak_and_caps_five() {
        // 弱句式且只有 2 秒 → 丢掉
        let short = [(5., 7., "Our sponsor is Acme.")];
        assert!(analyze(&short).is_empty());
        // 6 段互不相邻 → 只留前 5 段
        let mut cues = Vec::new();
        for i in 0..6 {
            let s = i as f32 * 100.;
            cues.push((s, s + 10., "This episode is sponsored by Acme."));
        }
        assert_eq!(analyze(&cues).len(), 5);
    }

    #[test]
    fn why_is_truncated_at_42_chars() {
        let long = "This episode is sponsored by Acme and also by a very long list of other partners indeed.";
        let cues = [(0., 10., long)];
        let r = analyze(&cues);
        assert_eq!(r[0].why.chars().count(), 43); // 42 + 省略号
        assert!(r[0].why.ends_with('…'));
    }

    #[test]
    fn merge_ad_ranges_prefers_heuristic_text_and_unions_overlap() {
        let h = analyze(&[
            (10., 14., "This episode is sponsored by Acme."),
            (15., 18., "Use promo code SAVE."),
        ]);
        let ai = vec![AdRange {
            start: 8.,
            end: 25.,
            why: "主持人软广".into(),
            strong: false,
            ai: true,
            tag: "ad".into(),
        }];
        let merged = merge_ad_ranges(h, ai);
        assert_eq!(merged.len(), 1);
        assert_eq!(merged[0].start, 8.);
        assert_eq!(merged[0].end, 25.);
        assert!(merged[0].ai);
        assert!(merged[0].why.contains("sponsored by"), "{}", merged[0].why);
        // 不重叠的 AI 段保留
        let sep = merge_ad_ranges(
            analyze(&[(10., 20., "This episode is sponsored by Acme.")]),
            vec![AdRange {
                start: 100.,
                end: 120.,
                why: "品牌口播".into(),
                strong: false,
                ai: true,
                tag: "ad".into(),
            }],
        );
        assert_eq!(sep.len(), 2);
        assert!(sep[1].ai);
    }

    #[test]
    fn manual_edits_hide_and_add() {
        let auto = vec![
            AdRange {
                start: 10.,
                end: 25.,
                why: "a".into(),
                strong: true,
                ai: false,
                tag: "ad".into(),
            },
            AdRange {
                start: 300.,
                end: 330.,
                why: "b".into(),
                strong: false,
                ai: true,
                tag: "ad".into(),
            },
        ];
        let added = vec![AdRange {
            start: 120.,
            end: 150.,
            why: "手动标记".into(),
            strong: true,
            ai: false,
            tag: "ad".into(),
        }];
        // 忽略第一段（自动重算后起点差 0.6s 也要认出来）
        let out = apply_ad_edits(auto.clone(), &[(10.6, 25.4)], &added);
        assert_eq!(out.len(), 2, "{out:?}");
        assert_eq!(out[0].start, 120.);
        assert_eq!(out[0].why, "手动标记");
        assert_eq!(out[1].start, 300.);
        // 不隐藏时三段都在，且按起点排好序
        let all = apply_ad_edits(auto, &[], &added);
        assert_eq!(
            all.iter().map(|r| r.start).collect::<Vec<_>>(),
            vec![10., 120., 300.]
        );
        // 手动段与自动段相邻 ≤1s 时合并
        let near = vec![AdRange {
            start: 26.,
            end: 40.,
            why: "手动标记".into(),
            strong: true,
            ai: false,
            tag: "ad".into(),
        }];
        let merged = apply_ad_edits(
            vec![AdRange {
                start: 10.,
                end: 25.,
                why: "a".into(),
                strong: true,
                ai: false,
                tag: "ad".into(),
            }],
            &[],
            &near,
        );
        assert_eq!(merged.len(), 1);
        assert_eq!((merged[0].start, merged[0].end), (10., 40.));
    }

    #[test]
    fn promo_and_filler_ranges_are_tagged_and_gated_by_level() {
        use crate::store::SkipLevel;
        let cues = [
            (0., 10., "This episode is sponsored by Acme."),
            (20., 30., "Please subscribe and check our tour dates."),
            (40., 50., "How are you doing? Quick aside, off topic."),
        ];
        let rs = analyze(&cues);
        assert_eq!(rs.len(), 3, "{rs:?}");
        assert_eq!(rs[0].tag_name(), TAG_AD);
        assert_eq!(rs[1].tag_name(), TAG_PROMO);
        assert_eq!(rs[2].tag_name(), TAG_FILLER);
        assert!(skip_allowed(SkipLevel::Ads, TAG_AD));
        assert!(!skip_allowed(SkipLevel::Ads, TAG_PROMO));
        assert!(skip_allowed(SkipLevel::AdsPromo, TAG_PROMO));
        assert!(!skip_allowed(SkipLevel::AdsPromo, TAG_FILLER));
        assert!(skip_allowed(SkipLevel::All, TAG_FILLER));
    }
}
