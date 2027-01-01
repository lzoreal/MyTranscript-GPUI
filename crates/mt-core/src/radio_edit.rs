//! 每日 / 每周「个人电台」混剪选段：从摘录本里按时间窗挑近期摘录（同一单集最多 2 段），
//! 不足时用更早的摘录补齐；返回按时间倒序的片段列表，供队列页卡片展示与逐段跳播。

use crate::store::Excerpt;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;

/// 今日 / 本周电台默认段数。
pub const RADIO_DAY_N: usize = 8;
pub const RADIO_WEEK_N: usize = 10;

/// 电台里的一段（对应一条摘录，`t..end` 是单集内的时间窗）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct RadioSeg {
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub t: f64,
    #[serde(default)]
    pub end: f64,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub at: u64,
}

/// 选段：`window_days` 天内的摘录优先，单集最多 2 段；不足 3 段时用全部历史按新到旧补齐。
pub fn pick(excerpts: &[Excerpt], now_ms: u64, window_days: u32, n: usize) -> Vec<RadioSeg> {
    let n = n.clamp(1, 12);
    let window_ms = window_days as u64 * 86_400_000;
    let mut out: Vec<RadioSeg> = Vec::new();
    let mut per_ep: HashMap<String, usize> = HashMap::new();
    let push = |e: &Excerpt, out: &mut Vec<RadioSeg>, per: &mut HashMap<String, usize>| {
        if out.len() >= n {
            return;
        }
        let text = e.text.trim();
        if text.is_empty() {
            return;
        }
        if out
            .iter()
            .any(|s| s.ep == e.ep && (s.t - e.t as f64).abs() < 0.01)
        {
            return;
        }
        let c = per.entry(e.ep.clone()).or_insert(0);
        if *c >= 2 {
            return;
        }
        *c += 1;
        out.push(RadioSeg {
            ep: e.ep.clone(),
            show: if e.show_name.trim().is_empty() {
                e.show.clone()
            } else {
                e.show_name.clone()
            },
            title: e.title.clone(),
            t: e.t as f64,
            end: (e.end as f64).max(e.t as f64 + 1.0),
            text: text.to_string(),
            at: e.at,
        });
    };
    let mut recent: Vec<&Excerpt> = excerpts
        .iter()
        .filter(|e| e.at > 0 && now_ms.saturating_sub(e.at) <= window_ms)
        .collect();
    recent.sort_by_key(|e| std::cmp::Reverse(e.at));
    for e in &recent {
        push(e, &mut out, &mut per_ep);
    }
    if out.len() < 3 {
        let mut all: Vec<&Excerpt> = excerpts.iter().collect();
        all.sort_by_key(|e| std::cmp::Reverse(e.at));
        for e in all {
            push(e, &mut out, &mut per_ep);
        }
    }
    out.sort_by_key(|s| std::cmp::Reverse(s.at));
    out.truncate(n);
    out
}

/// 片段总时长（秒）。
pub fn total_secs(segs: &[RadioSeg]) -> f64 {
    segs.iter().map(|s| (s.end - s.t).max(0.0)).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ex(ep: &str, t: f32, end: f32, text: &str, at: u64) -> Excerpt {
        Excerpt {
            ep: ep.into(),
            show: "s".into(),
            show_name: "Show".into(),
            title: format!("Ep {ep}"),
            t,
            end,
            text: text.into(),
            at,
            ..Default::default()
        }
    }

    const DAY: u64 = 86_400_000;

    #[test]
    fn prefers_recent_window_and_caps_per_episode() {
        let now = 100 * DAY;
        let list = vec![
            ex("a", 1., 31., "new a1", now - 1000),
            ex("a", 40., 70., "new a2", now - 2000),
            ex("a", 80., 110., "new a3 capped", now - 3000),
            ex("b", 5., 35., "new b1", now - 4000),
            ex("c", 5., 35., "old c1", now - 30 * DAY),
            ex("d", 0., 0., "  ", now - 500),
        ];
        let segs = pick(&list, now, 1, 8);
        assert_eq!(segs.len(), 3);
        assert_eq!(segs[0].text, "new a1");
        assert_eq!(segs.iter().filter(|s| s.ep == "a").count(), 2);
        assert!(segs.iter().all(|s| s.ep != "d"));
        assert!((total_secs(&segs) - 90.0).abs() < 1e-6);
    }

    #[test]
    fn pads_with_older_when_too_few_recent() {
        let now = 100 * DAY;
        let list = vec![
            ex("a", 0., 20., "recent", now - DAY / 2),
            ex("b", 0., 20., "older", now - 20 * DAY),
            ex("c", 0., 20., "oldest", now - 40 * DAY),
        ];
        let segs = pick(&list, now, 1, 8);
        assert_eq!(segs.len(), 3);
        let texts: Vec<&str> = segs.iter().map(|s| s.text.as_str()).collect();
        assert!(texts.contains(&"recent") && texts.contains(&"older") && texts.contains(&"oldest"));
    }

    #[test]
    fn empty_input_gives_empty_plan() {
        assert!(pick(&[], 123, 7, 10).is_empty());
    }
}
