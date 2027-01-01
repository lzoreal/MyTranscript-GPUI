//! 词级高亮的时间口径。
//!
//! 真壳有两套同源的实现：桌面逐句稿 `12-subtitle.js::paintWords`、壁纸歌词
//! `01-theme-reader-shell.js::wallpaperWordPaint`。两者的判据一致，但我们一开始三条全抄错了，
//! 表现出来就是「下划线永远停在最后一个词、没有逐词动画」：
//!
//! 1. **当前词 = 最后一个「起点已过」的词**（看词的 `s`）。我们原先用 `e` 做 `take_while`，
//!    而词表第三个值其实是**时长**（`[text, start_ms, dur_ms]`），解析成 `e` 后数值全落在句首附近，
//!    于是所有词立刻算「已读」，下划线直接跳到最后；
//! 2. **三态**：当前词之前的算已读（满亮），之后的算未读（`--pending-op`），当前词本身高亮；
//! 3. **换词带过渡**：真壳 `transition: color/opacity var(--motion-fast) linear`（160ms），
//!    不是硬切。GPUI 没有 CSS transition，这里把过渡算成 0..1 的整数帧系数，渲染时插值颜色。
//!
//! 没有词级时间的稿子（演示字幕、老稿）真壳整句点亮；这里给一条更细的兜底：
//! 按句内进度把词均匀点亮，至少让「逐词」这件事在缺数据时也成立。

use crate::transcript::Word;

/// 真壳 `--motion-fast`：160ms。
pub const FADE: f64 = 0.16;

/// 一句话的词级视图：给定「现在」和句内进度，回答「读到第几个词、每个词亮到几成」。
///
/// 直接借 `transcript::Word`（稿子自己的类型）：阅读页每帧过一万个词，
/// 中间插一层 `(String, f64, f64)` 就等于每帧复制一万个字符串。
pub struct Words<'a> {
    words: &'a [Word],
    t: f32,
    /// 句内进度 0..1（句首到下一句句首）。只在缺词级时间时兜底用。
    frac: f32,
    /// 减弱动效：不做 160ms 渐亮/逐词扫过，当前词直接满亮。
    reduced: bool,
}

impl<'a> Words<'a> {
    pub fn new(words: &'a [Word], t: f32, frac: f32) -> Self {
        Self {
            words,
            t,
            frac: frac.clamp(0., 1.),
            reduced: false,
        }
    }

    /// 渲染层把当前「减弱动效」开关传进来；逻辑本身保持纯函数，不读全局状态。
    pub fn with_reduced(mut self, reduced: bool) -> Self {
        self.reduced = reduced;
        self
    }

    /// 这份稿子有没有真的词级时间（`e > 0`）。
    pub fn timed(&self) -> bool {
        self.words.iter().any(|w| w.e > 0.)
    }

    /// 当前正在读的词：最后一个 `s <= t` 的词；一个都还没到 → `None`。
    pub fn index(&self) -> Option<usize> {
        if self.words.is_empty() {
            return None;
        }
        if self.timed() {
            let now = self.t as f64;
            return self.words.iter().rposition(|w| w.s <= now);
        }
        // 无词级时间：句内进度落在第几个词上
        let n = self.words.len();
        let pos = (self.frac * n as f32) as usize;
        Some(pos.min(n - 1))
    }

    /// 第 `i` 个词的点亮程度 0..1。
    ///
    /// - 有词级时间：从它的起点开始 160ms 线性到 1（对齐真壳的 `transition .16s linear`）；
    /// - 没词级时间：句内进度扫过第 `i` 个词时 0→1，形成连续的逐词推进。
    pub fn level(&self, i: usize) -> f32 {
        if self.reduced {
            // 不播 160ms 渐亮，也不做逐词扫过：当前词及之前直接满亮，之后全暗。
            return if self.index().is_some_and(|cur| i <= cur) {
                1.
            } else {
                0.
            };
        }
        if self.timed() {
            let s = self.words.get(i).map(|w| w.s).unwrap_or(0.);
            (((self.t as f64) - s) / FADE).clamp(0., 1.) as f32
        } else {
            let n = self.words.len() as f32;
            ((self.frac * n) - i as f32).clamp(0., 1.)
        }
    }
}

/// 点击某一句时该跳到媒体哪个位置（Folia `resolveLyricSeekMediaTime`）：
/// 歌词时钟现在比媒体时钟早/晚多少，就用同样的差值把歌词时间换回媒体时间。
/// 目标超过媒体时长返回 `None`（不跳，避免立刻播完切集）；小于 0 夹到 0。
pub fn seek_target_for_line(
    line_t: f64,
    media_now: f64,
    lyric_now: f64,
    duration: f64,
) -> Option<f64> {
    let target = line_t - (lyric_now - media_now);
    if !target.is_finite() {
        return None;
    }
    if duration.is_finite() && duration > 0. && target >= duration {
        return None;
    }
    Some(target.max(0.))
}

/// 一句的语音结束时刻：有词级时间用最后一个词的终点，否则退回下一句起点（末句用整集时长）。
///
/// 真壳 `locateCue` 用它判「当前句是否已经读完」：`t > speechEnd + 0.35` 就不再算当前句。
/// 少这一条，播到稿子末尾之后最后一句会一直亮着，下划线也就永远停在那儿。
pub fn speech_end(words: &[Word], start: f32, next_start: Option<f32>, dur: f32) -> f32 {
    if let Some(w) = words.iter().rev().find(|w| w.e > 0.) {
        return w.e as f32;
    }
    next_start.unwrap_or({
        // 末句没有下一句：给它整集时长的余量，别把尾句当成无限长
        if dur > start { dur } else { start + 30. }
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn w(text: &str, s: f64, e: f64) -> Word {
        Word {
            text: text.to_string(),
            s,
            e,
        }
    }

    /// 词表第三值是时长：`[t, s, dur]` 抬成 `(t, s, s+dur)` 之后，当前词必须跟着时间走。
    #[test]
    fn active_word_follows_start_time() {
        let words = vec![
            w("It's", 0., 0.4),
            w("June", 0.4, 0.7),
            w("1979,", 0.7, 1.38),
        ];
        assert_eq!(Words::new(&words, 0.0, 0.).index(), Some(0));
        assert_eq!(Words::new(&words, 0.39, 0.).index(), Some(0));
        assert_eq!(Words::new(&words, 0.4, 0.).index(), Some(1));
        assert_eq!(Words::new(&words, 1.0, 0.).index(), Some(2));
    }

    /// 起点还没到（提前量、回退）不能算当前词。
    #[test]
    fn before_first_word_has_no_active() {
        let words = vec![w("Hello", 1.5, 2.0)];
        assert_eq!(Words::new(&words, 0.2, 0.).index(), None);
        assert_eq!(Words::new(&words, 1.5, 0.).index(), Some(0));
    }

    /// 换词后的 160ms 内是渐亮，不是硬切。
    #[test]
    fn level_ramps_over_fade() {
        let words = vec![w("a", 1.0, 1.2), w("b", 1.2, 1.4)];
        let ws = Words::new(&words, 1.08, 0.);
        assert!((ws.level(0) - 0.5).abs() < 0.01, "8/16 帧应到一半");
        assert_eq!(ws.level(1), 0.);
        let ws = Words::new(&words, 1.4, 0.);
        assert_eq!(ws.level(0), 1.);
        assert_eq!(ws.level(1), 1.);
    }

    /// 没有词级时间：按句内进度均匀推进，仍然逐词。
    #[test]
    fn untimed_doc_still_sweeps_word_by_word() {
        let words = vec![
            w("a", 0., 0.),
            w("b", 0., 0.),
            w("c", 0., 0.),
            w("d", 0., 0.),
        ];
        assert_eq!(Words::new(&words, 0., 0.1).index(), Some(0));
        assert_eq!(Words::new(&words, 0., 0.6).index(), Some(2));
        assert_eq!(Words::new(&words, 0., 1.0).index(), Some(3));
        let ws = Words::new(&words, 0., 0.35);
        assert!(ws.level(0) > 0.9, "扫过的词要满亮");
        assert!(ws.level(1) < 0.6, "没扫到的词还没亮透");
    }

    /// 减弱动效：取消 160ms 渐亮与逐词扫过，当前词及之前直接满亮，之后全暗。
    #[test]
    fn reduced_motion_snaps_word_levels_without_fade() {
        let words = vec![w("a", 1.0, 1.2), w("b", 1.2, 1.4)];
        let ws = Words::new(&words, 1.08, 0.).with_reduced(true);
        assert_eq!(ws.level(0), 1.);
        assert_eq!(ws.level(1), 0.);
        let ws = Words::new(&words, 1.4, 0.).with_reduced(true);
        assert_eq!(ws.level(0), 1.);
        assert_eq!(ws.level(1), 1.);
        // 无词级时间：当前词直接满亮，后续未读词仍为 0
        let untimed = vec![
            w("a", 0., 0.),
            w("b", 0., 0.),
            w("c", 0., 0.),
            w("d", 0., 0.),
        ];
        let ws = Words::new(&untimed, 0., 0.35).with_reduced(true);
        assert_eq!(ws.level(0), 1.);
        assert_eq!(ws.level(1), 1.);
        assert_eq!(ws.level(2), 0.);
    }

    #[test]
    fn seek_target_accounts_for_clock_lead() {
        // 歌词时钟领先媒体 0.5s（预览/手动偏移）→ 点 10s 那句要跳到媒体 9.5s
        let got = seek_target_for_line(10., 20., 20.5, 100.).unwrap();
        assert!((got - 9.5).abs() < 1e-9);
        // 没有偏移时就是行起点
        assert_eq!(seek_target_for_line(10., 20., 20., 100.), Some(10.));
        // 行首早于 0 夹到 0
        assert_eq!(seek_target_for_line(0.2, 20., 20.5, 100.), Some(0.));
        // 目标越过时长不跳
        assert_eq!(seek_target_for_line(100., 20., 20., 100.), None);
        assert_eq!(seek_target_for_line(90., 20., 20., 0.), Some(90.));
    }

    /// 一句读完就该熄灯（真壳 `locateCue` 的 +0.35 余量），别让最后一句永远亮着。
    #[test]
    fn speech_end_uses_last_word_then_next_cue() {
        let words = vec![w("a", 10., 10.4), w("b", 10.4, 11.0)];
        assert!((speech_end(&words, 10., Some(12.), 99.) - 11.0).abs() < 0.001);
        let none: Vec<Word> = Vec::new();
        assert_eq!(speech_end(&none, 10., Some(12.), 99.), 12.);
        assert_eq!(speech_end(&none, 10., None, 99.), 99.);
    }
}
