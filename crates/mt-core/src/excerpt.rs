//! 摘录（真壳 `builtin-plugins/distill/main.js`）的纯算法：
//! 「当前句前后各一句」的取窗、压空白、句下标定位。
//!
//! 真壳原文（`capture()`）：
//! ```js
//! const window_ = cues.slice(Math.max(0, idx - 1), idx + 2);
//! const text = window_.map(c => String(c.text || '')).join(' ').replace(/\s+/g, ' ').trim();
//! const t = Number(window_[0].start) || st.time;
//! const end = Number(window_[window_.length - 1].end) || st.time;
//! ```
//! `cueIndexAt(cues, time, hint)`：`hint` 是整数且落在范围内就直接用，否则线性扫到
//! 最后一个 `start <= time + 0.05` 的句。

/// 一条句子的最小信息：起点、终点、原文。
#[derive(Clone, Debug, PartialEq)]
pub struct CueRef<'a> {
    pub t: f32,
    pub end: f32,
    pub en: &'a str,
}

/// 当前时间落在哪一句（真壳 `cueIndexAt`）。`hint` 命中就直接认。
pub fn cue_index_at(cues: &[CueRef<'_>], time: f32, hint: Option<usize>) -> Option<usize> {
    if let Some(h) = hint {
        if h < cues.len() {
            return Some(h);
        }
    }
    let mut idx = None;
    for (i, c) in cues.iter().enumerate() {
        if c.t <= time + 0.05 {
            idx = Some(i);
        } else {
            break;
        }
    }
    idx
}

/// 取窗：`idx` 前后各一句拼成一段，空白压成一个空格。
/// 返回 `(text, start, end)`；越界返回 `None`。
pub fn window(cues: &[CueRef<'_>], idx: usize) -> Option<(String, f32, f32)> {
    if idx >= cues.len() {
        return None;
    }
    let lo = idx.saturating_sub(1);
    let hi = (idx + 2).min(cues.len());
    let slice = &cues[lo..hi];
    let mut text = String::new();
    for (i, c) in slice.iter().enumerate() {
        if i > 0 {
            text.push(' ');
        }
        text.push_str(c.en);
    }
    let text = text.split_whitespace().collect::<Vec<_>>().join(" ");
    Some((text, slice[0].t, slice[slice.len() - 1].end))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn cues(v: &[(f32, f32, &'static str)]) -> Vec<CueRef<'static>> {
        v.iter()
            .map(|(t, end, en)| CueRef {
                t: *t,
                end: *end,
                en,
            })
            .collect()
    }

    #[test]
    fn picks_prev_and_next() {
        let c = cues(&[
            (0., 2., "one"),
            (2.1, 4., "two"),
            (4.1, 6., "three"),
            (6.1, 8., "four"),
        ]);
        let (text, start, end) = window(&c, 1).unwrap();
        assert_eq!(text, "one two three");
        assert_eq!((start, end), (0., 6.));
    }

    #[test]
    fn clamps_at_edges() {
        let c = cues(&[(0., 2., "one"), (2.1, 4., "two"), (4.1, 6., "three")]);
        assert_eq!(window(&c, 0).unwrap().0, "one two");
        assert_eq!(window(&c, 2).unwrap().0, "two three");
        assert!(window(&c, 3).is_none());
    }

    #[test]
    fn squashes_whitespace() {
        let c = cues(&[(0., 2., "  hello \n\n world "), (2.1, 4., "x")]);
        assert_eq!(window(&c, 0).unwrap().0, "hello world x");
    }

    #[test]
    fn index_follows_time_and_hint() {
        let c = cues(&[(0., 2., "a"), (2.1, 4., "b"), (4.1, 6., "c")]);
        assert_eq!(cue_index_at(&c, 0., None), Some(0));
        assert_eq!(cue_index_at(&c, 2.14, None), Some(1));
        assert_eq!(cue_index_at(&c, 9., None), Some(2));
        // hint 命中就认，不看时间（真壳同款）
        assert_eq!(cue_index_at(&c, 0., Some(2)), Some(2));
        // hint 越界退回按时间找
        assert_eq!(cue_index_at(&c, 2.2, Some(9)), Some(1));
    }
}
