//! 阅读页的行高表：已量到的用实测值，还没量到的用中位数估。
//!
//! 虚拟化要靠「每一行的真实高度」才能算出滚动行程和上下占位，但行高只有被摆出来
//! 才量得到（GPUI 的 `bounds_for_item` 来自 prepaint）。原先的判定是「全部行都量到
//! 才启用虚拟化」，结果是永远卡在首帧：只要有一行没量到（正文列首帧还没有几何、
//! 或者一次只量到视口那一段），判定就一直失败，每帧全量渲染 900 多句。
//!
//! 改成：量到一部分就先用中位数补剩下的，进视口的行再逐帧用实测值校正。
//! 滚动行程与像素在几帧内收敛到与全量渲染一致，而一开始就只摆视口。

/// 一行都没量到时估的默认行高（两行英文 + 时间码，接近实测 40~90 的中间值）。
const FALLBACK: f32 = 64.;

/// 行高还没量到（首帧 / 刚换窗口宽度）时先摆多少句。
/// 一屏正文大约 12–14 句，24 句足够填满视口并给中位数估值提供样本；
/// 绝不能退回全量：1093 句 × 上万词摆一次 = 构树 30–70ms，且 GPUI 元素树/heap
/// 峰值会瞬间多出 ~170MB（阅读页私有内存 120MB → 310MB，之后不还给系统）。
pub const INITIAL_ROWS: usize = 24;

pub struct Rows<'a> {
    rows: &'a [f32],
    med: f32,
    measured: usize,
}

impl<'a> Rows<'a> {
    pub fn new(rows: &'a [f32]) -> Self {
        let mut hits: Vec<f32> = rows.iter().copied().filter(|h| *h > 1.).collect();
        let measured = hits.len();
        if !hits.is_empty() {
            hits.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
            // 取上中位数：句子有长有短，宁可估高一点，别让占位比真行矮（会串行）
            return Self {
                rows,
                med: hits[hits.len() / 2],
                measured,
            };
        }
        Self {
            rows,
            med: FALLBACK,
            measured: 0,
        }
    }

    /// 量到多少行真实高度（够几行才敢用中位数估）。
    pub fn measured(&self) -> usize {
        self.measured
    }

    /// 能不能开始虚拟化：至少量到几行，估值才靠谱。
    pub fn usable(&self) -> bool {
        self.measured >= 4
    }

    /// 第 `i` 行的高度：有实测用实测，否则用中位数。
    pub fn get(&self, i: usize) -> f32 {
        match self.rows.get(i) {
            Some(h) if *h > 1. => *h,
            _ => self.med,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_rows_fall_back_to_default() {
        let r = Rows::new(&[]);
        assert_eq!(r.measured(), 0);
        assert!(!r.usable());
        assert_eq!(r.get(3), FALLBACK);
    }

    #[test]
    fn measured_rows_are_used_verbatim() {
        let rows = [40., 80., 0., 0.];
        let r = Rows::new(&rows);
        assert_eq!(r.measured(), 2);
        assert_eq!(r.get(0), 40.);
        assert_eq!(r.get(1), 80.);
        // 没量到的两行用中位数（上中位数 = 80）
        assert_eq!(r.get(2), 80.);
        assert_eq!(r.get(3), 80.);
    }

    #[test]
    fn usable_needs_a_few_measurements() {
        assert!(!Rows::new(&[40., 0., 0.]).usable());
        assert!(Rows::new(&[40., 50., 60., 70.]).usable());
    }

    #[test]
    fn zero_and_nan_like_placeholders_do_not_shrink_estimates() {
        // 0 和 1 以下的都算「没量到」，别把占位撑成负增长
        let rows = [0., 0.5, 52.];
        let r = Rows::new(&rows);
        assert_eq!(r.measured(), 1);
        assert_eq!(r.get(0), 52.);
        assert_eq!(r.get(1), 52.);
    }
}
