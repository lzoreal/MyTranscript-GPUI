//! 学习卡片挑句（与 Android `StudyCards.pick` 同口径）：
//! 从真实文字稿里均匀取 N 句，只取中英文都完整的行。

use crate::transcript::Line;

/// 最多挑 `count` 句；行数不足就全给，没有可用行或 `count == 0` 返回空。
pub fn pick(lines: &[Line], count: usize) -> Vec<Line> {
    if count == 0 {
        return Vec::new();
    }
    let usable: Vec<&Line> = lines
        .iter()
        .filter(|l| !l.en.trim().is_empty() && !l.zh.trim().is_empty())
        .collect();
    if usable.is_empty() {
        return Vec::new();
    }
    if usable.len() <= count {
        return usable.into_iter().cloned().collect();
    }
    let mut out: Vec<Line> = Vec::with_capacity(count);
    let last = usable.len() - 1;
    let step = last as f64 / count.saturating_sub(1).max(1) as f64;
    for i in 0..count {
        let idx = if i == count - 1 {
            last
        } else {
            ((i as f64 * step).round() as isize).clamp(0, last as isize) as usize
        };
        let candidate = usable[idx];
        if out.iter().all(|o| o.index != candidate.index) {
            out.push(candidate.clone());
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn line(index: usize, en: String, zh: String) -> Line {
        Line {
            index,
            start: index as f64 * 10.0,
            end: index as f64 * 10.0 + 9.0,
            en,
            zh,
            words: Vec::new(),
        }
    }

    fn full(index: usize) -> Line {
        line(index, format!("Sentence {index}"), format!("句子 {index}"))
    }

    #[test]
    fn picks_four_spread_cards_from_many_lines() {
        let lines: Vec<Line> = (0..40).map(full).collect();
        let cards = pick(&lines, 4);
        assert_eq!(cards.len(), 4);
        assert_eq!(cards.first().unwrap().index, 0);
        assert_eq!(cards.last().unwrap().index, 39);
        let mut ids: Vec<usize> = cards.iter().map(|c| c.index).collect();
        ids.dedup();
        assert_eq!(ids.len(), 4);
        assert!(
            cards
                .iter()
                .all(|c| !c.en.trim().is_empty() && !c.zh.trim().is_empty())
        );
    }

    #[test]
    fn skips_lines_missing_translations() {
        let lines = vec![
            line(0, "Only English".into(), String::new()),
            full(1),
            line(2, String::new(), "只有中文".into()),
            full(3),
            full(4),
        ];
        let cards = pick(&lines, 4);
        assert_eq!(
            cards.iter().map(|c| c.index).collect::<Vec<_>>(),
            vec![1, 3, 4]
        );
    }

    #[test]
    fn returns_empty_when_nothing_usable_or_count_zero() {
        let lines: Vec<Line> = (0..10).map(full).collect();
        assert!(pick(&lines, 0).is_empty());
        assert!(pick(&[line(0, "x".into(), String::new())], 4).is_empty());
        assert!(pick(&[], 4).is_empty());
    }

    #[test]
    fn fewer_lines_than_requested_returns_all() {
        let lines: Vec<Line> = (0..2).map(full).collect();
        assert_eq!(
            pick(&lines, 4).iter().map(|c| c.index).collect::<Vec<_>>(),
            vec![0, 1]
        );
    }
}
