//! 个人电台混剪选段：封装 `mt_core::radio_edit::{pick,total_secs}`。

use mt_core::radio_edit::{RadioSeg, pick, total_secs};
use mt_core::store::Excerpt;
use nsh_core::prelude::*;

/// 输入摘录（字段对齐 `mt_core::store::Excerpt`，TS 字段为 camelCase）。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct ExcerptRow {
    pub id: String,
    pub show: String,
    pub show_name: String,
    pub ep: String,
    pub title: String,
    pub t: f64,
    pub end: f64,
    pub text: String,
    pub at: u64,
    pub clip: String,
}

/// 输出片段。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct RadioSegment {
    pub ep: String,
    pub show: String,
    pub title: String,
    pub t: f64,
    pub end: f64,
    pub text: String,
    pub at: u64,
}

impl From<&ExcerptRow> for Excerpt {
    fn from(row: &ExcerptRow) -> Self {
        Excerpt {
            id: row.id.clone(),
            show: row.show.clone(),
            show_name: row.show_name.clone(),
            ep: row.ep.clone(),
            title: row.title.clone(),
            t: row.t as f32,
            end: row.end as f32,
            text: row.text.clone(),
            at: row.at,
            clip: row.clip.clone(),
        }
    }
}

impl From<RadioSeg> for RadioSegment {
    fn from(seg: RadioSeg) -> Self {
        RadioSegment {
            ep: seg.ep,
            show: seg.show,
            title: seg.title,
            t: seg.t,
            end: seg.end,
            text: seg.text,
            at: seg.at,
        }
    }
}

impl From<&RadioSegment> for RadioSeg {
    fn from(seg: &RadioSegment) -> Self {
        RadioSeg {
            ep: seg.ep.clone(),
            show: seg.show.clone(),
            title: seg.title.clone(),
            t: seg.t,
            end: seg.end,
            text: seg.text.clone(),
            at: seg.at,
        }
    }
}

/// 个人电台选段。
#[module]
pub struct RadioEdit;

#[module]
impl RadioEdit {
    /// 选段：`window_days` 天内优先、单集最多 2 段，不足 3 段时按新到旧补齐；`n` 范围 1–12。
    pub fn pick(excerpts: Vec<ExcerptRow>, now_ms: u64, window_days: u32, n: u32) -> Vec<RadioSegment> {
        let list: Vec<Excerpt> = excerpts.iter().map(Excerpt::from).collect();
        pick(&list, now_ms, window_days, n as usize)
            .into_iter()
            .map(RadioSegment::from)
            .collect()
    }

    /// 片段总时长（秒）。
    pub fn total_secs(segs: Vec<RadioSegment>) -> f64 {
        let list: Vec<RadioSeg> = segs.iter().map(RadioSeg::from).collect();
        total_secs(&list)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DAY: u64 = 86_400_000;

    fn ex(ep: &str, t: f64, end: f64, text: &str, at: u64) -> ExcerptRow {
        ExcerptRow {
            id: String::new(),
            show: "s".into(),
            show_name: "Show".into(),
            ep: ep.into(),
            title: format!("Ep {ep}"),
            t,
            end,
            text: text.into(),
            at,
            clip: String::new(),
        }
    }

    #[test]
    fn picks_recent_and_reports_duration() {
        let now = 100 * DAY;
        let rows = vec![
            ex("a", 1., 31., "new a1", now - 1000),
            ex("a", 40., 70., "new a2", now - 2000),
            ex("a", 80., 110., "capped", now - 3000),
            ex("b", 5., 35., "new b1", now - 4000),
            ex("c", 5., 35., "old c1", now - 30 * DAY),
        ];
        let segs = RadioEdit::pick(rows, now, 1, 8);
        assert_eq!(segs.len(), 3);
        assert_eq!(segs.iter().filter(|s| s.ep == "a").count(), 2);
        let total = RadioEdit::total_secs(segs);
        assert!((total - 90.0).abs() < 1e-6);
    }
}
