//! 保音高变速：WSOLA（Waveform Similarity Overlap-Add）。
//!
//! 做法：把输入 PCM 切成 40ms 的帧（Hann 窗），合成帧距固定 20ms（重叠相加），
//! 分析帧距 = 20ms × 倍速；每帧在目标位置 ±10ms 内搜一个与「上一帧的自然延续」
//! 最相似的起点，再按 50% 重叠加回输出。输出长度随倍速伸缩，而音高（基频）不变。
//!
//! 只做「流式」：输入来自 [`Session::pending`](super) 的解码缓存，每次消费多少由
//! 本模块自己从 `pending` 头部 drain（保留最后一帧起点之后的内容供下一次搜索）。

/// 帧长：40ms。
const WIN_SECS: f64 = 0.040;
/// 搜索半径：±10ms（= 帧长的 1/4）。
const SEARCH_SECS: f64 = 0.010;

pub struct Wsola {
    window: usize,
    hop: usize,
    search: usize,
    channels: usize,
    rate: u32,
    /// Hann 窗（长度 window）。
    hann: Vec<f32>,
    /// 重叠相加缓冲：长度 window × channels（交错 f32）。
    acc: Vec<f32>,
    /// 已合成待输出的 PCM（交错 i16）。
    ready: Vec<i16>,
    /// 上一帧在 `pending` 里的起点（帧索引，相对当前 pending[0]）。
    prev_start: usize,
    primed: bool,
    /// 流结束收尾时，`acc` 里还剩多少帧要吐出去。
    tail_left: usize,
    /// 收尾已经吐完：之后 `produce` 直接返回空，不再从残留的 `pending` 重新起帧。
    done: bool,
}

impl Wsola {
    pub fn new() -> Self {
        Self {
            window: 0,
            hop: 0,
            search: 0,
            channels: 0,
            rate: 0,
            hann: Vec::new(),
            acc: Vec::new(),
            ready: Vec::new(),
            prev_start: 0,
            primed: false,
            tail_left: 0,
            done: false,
        }
    }

    /// 是否正处在 WSOLA 流中（有未吐完的重叠状态）。
    pub fn is_active(&self) -> bool {
        self.primed || !self.ready.is_empty()
    }

    /// 当前合成帧距（帧数）：从 WSOLA 切回线性重采样时用它跳过重复段。
    pub fn hop(&self) -> usize {
        self.hop
    }

    pub fn reset(&mut self) {
        self.acc.fill(0.);
        self.ready.clear();
        self.prev_start = 0;
        self.primed = false;
        self.tail_left = 0;
        self.done = false;
    }

    fn ensure(&mut self, rate: u32, ch: usize) {
        if self.rate == rate && self.channels == ch && self.window > 0 {
            return;
        }
        let w = ((rate as f64 * WIN_SECS).round() as usize).max(16);
        let hs = (w / 2).max(8);
        let s = ((rate as f64 * SEARCH_SECS).round() as usize).max(4);
        self.window = w;
        self.hop = hs;
        self.search = s;
        self.rate = rate;
        self.channels = ch;
        self.hann = (0..w)
            .map(|n| 0.5 * (1. - (std::f64::consts::TAU * n as f64 / w as f64).cos()) as f32)
            .collect();
        self.acc = vec![0.; w * ch];
        self.reset();
    }

    fn mono(pending: &[i16], ch: usize, frame: usize) -> f32 {
        let base = frame * ch;
        let mut sum = 0.;
        for c in 0..ch {
            sum += pending[base + c] as f32;
        }
        sum / ch as f32
    }

    /// 在 `pending[base - radius ..= base + radius]` 里找与「自然延续」最相似的起点。
    fn best_start(&self, pending: &[i16], ch: usize, base: usize, radius: usize) -> usize {
        let w = self.window;
        let hs = self.hop;
        let s = radius;
        let n_in = pending.len() / ch;
        let lo = base.saturating_sub(s);
        let hi = (base + s).min(n_in.saturating_sub(w));
        if lo > hi {
            return base;
        }
        // 自然延续：上一帧的尾部（即「不拉伸时下一帧头部会读到的内容」）
        let ref_start = self.prev_start + hs;
        let len = w.saturating_sub(hs);
        if ref_start + len > n_in {
            return base.min(n_in.saturating_sub(w));
        }
        let mut best = lo;
        let mut best_score = f32::NEG_INFINITY;
        for cand in lo..=hi {
            let mut score = 0f32;
            let mut i = 0;
            while i < len {
                let r = Self::mono(pending, ch, ref_start + i);
                let c = Self::mono(pending, ch, cand + i);
                score += r * c;
                // 隔点采样：相关性够用，计算量减半
                i += 2;
            }
            if score > best_score {
                best_score = score;
                best = cand;
            }
        }
        best
    }

    fn emit_head(&mut self, out: &mut Vec<i16>, ch: usize, frames: usize) {
        let _ = ch;
        out.extend(
            self.acc
                .iter()
                .take(frames * ch)
                .map(|x| x.clamp(i16::MIN as f32, i16::MAX as f32).round() as i16),
        );
        self.acc.copy_within(frames * ch.., 0);
        let n = self.acc.len();
        self.acc[n - frames * ch..].fill(0.);
    }

    /// 从 `pending` 产最多 `want_frames` 个输出帧（交错 i16）。
    /// `finished = true` 表示输入已经到流末尾：缓冲不够一帧时会把窗尾吐完并结束。
    /// 消费掉的前缀由本函数直接从 `pending` 头部 drain。
    pub fn produce(
        &mut self,
        pending: &mut Vec<i16>,
        ch: usize,
        rate: u32,
        step: f64,
        finished: bool,
        want_frames: usize,
    ) -> Vec<i16> {
        self.ensure(rate, ch);
        let ch = self.channels;
        let w = self.window;
        let hs = self.hop;
        let mut out: Vec<i16> = Vec::with_capacity(want_frames * ch);
        let ha = ((hs as f64) * step).round().max(1.0) as usize;

        while out.len() / ch < want_frames {
            if self.done {
                break;
            }
            // 1) 先吐 ready 里已经合成好的
            if !self.ready.is_empty() {
                let have = self.ready.len() / ch;
                let need = want_frames - out.len() / ch;
                let take = have.min(need);
                out.extend(self.ready.drain(..take * ch));
                continue;
            }
            // 2) 收尾：流已结束，把 acc 里剩下的窗尾按 hop 吐出去
            if self.tail_left > 0 {
                let need = want_frames - out.len() / ch;
                let take = hs.min(self.tail_left).min(need);
                self.emit_head(&mut out, ch, take);
                self.tail_left -= take;
                if self.tail_left == 0 {
                    self.primed = false;
                    self.done = true;
                }
                continue;
            }
            let n_in = pending.len() / ch;
            // 搜索半径：不超过 ±10ms，并且必须小于 |ha - hs|——
            // 否则会搜到「和上一帧尾巴完全重合」的那个候选（相关性 = 1 的退化解，
            // 结果这一帧原地重播 20ms，变速失效）。步长越接近 1× 半径越小。
            let radius = self.search.min(ha.abs_diff(hs).saturating_sub(1).max(2));
            // 3) 定下一帧的输入起点
            let start = if !self.primed {
                if n_in < w {
                    if finished {
                        self.done = true;
                    }
                    break;
                }
                0
            } else {
                let base = self.prev_start + ha;
                if base + radius + w > n_in {
                    if finished {
                        self.tail_left = w.saturating_sub(hs);
                    }
                    break;
                }
                self.best_start(pending, ch, base, radius)
            };
            if !self.primed {
                self.acc.fill(0.);
                self.primed = true;
            }
            // 4) 加窗叠进 acc
            for n in 0..w {
                let wgt = self.hann[n];
                let src = (start + n) * ch;
                let dst = n * ch;
                for c in 0..ch {
                    self.acc[dst + c] += wgt * pending[src + c] as f32;
                }
            }
            self.prev_start = start;
            // 5) 吐出前 hop 帧进 ready，acc 左移补零
            for i in 0..hs * ch {
                self.ready
                    .push((self.acc[i].clamp(i16::MIN as f32, i16::MAX as f32)).round() as i16);
            }
            self.acc.copy_within(hs * ch.., 0);
            let len = self.acc.len();
            self.acc[len - hs * ch..].fill(0.);
            // 6) 本帧起点之前的输入以后再也用不到（下一帧最早也只能退到 prev_start）
            if self.prev_start > 0 {
                pending.drain(..self.prev_start * ch);
                self.prev_start = 0;
            }
        }
        out
    }
}

impl Default for Wsola {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 生成 `secs` 秒 440Hz 正弦（立体声，交错）。
    fn tone(rate: u32, secs: f64, hz: f64) -> Vec<i16> {
        let frames = (rate as f64 * secs) as usize;
        let mut v = Vec::with_capacity(frames * 2);
        for i in 0..frames {
            let t = i as f64 / rate as f64;
            let s = ((t * hz * std::f64::consts::TAU).sin() * 0.4 * i16::MAX as f64) as i16;
            v.push(s);
            v.push(s);
        }
        v
    }

    /// 过零率估主频（只看左声道，跳过前 100ms 的起窗）。
    fn dominant_hz(pcm: &[i16], rate: u32) -> f64 {
        let left: Vec<f64> = pcm
            .iter()
            .step_by(2)
            .skip(rate as usize / 10)
            .map(|&s| s as f64)
            .collect();
        let mut crossings = 0usize;
        for i in 1..left.len() {
            if (left[i - 1] <= 0.) != (left[i] <= 0.) {
                crossings += 1;
            }
        }
        let secs = left.len() as f64 / rate as f64;
        crossings as f64 / 2.0 / secs
    }

    fn run(step: f64, secs: f64) -> (Vec<i16>, usize) {
        let rate = 44_100u32;
        let src = tone(rate, secs, 440.);
        let total_in = src.len() / 2;
        let mut src_pos = 0usize;
        let mut pending: Vec<i16> = Vec::new();
        let mut ws = Wsola::new();
        let mut out = Vec::new();
        let chunk = 2048 * 2;
        loop {
            // 模拟解码线程：每次最多追加 2048 帧新输入
            if src_pos < src.len() {
                let end = (src_pos + chunk).min(src.len());
                pending.extend_from_slice(&src[src_pos..end]);
                src_pos = end;
            }
            let finished = src_pos >= src.len();
            let got = ws.produce(&mut pending, 2, rate, step, finished, 4096);
            let empty = got.is_empty();
            out.extend(got);
            if finished && empty && !ws.is_active() {
                break;
            }
        }
        (out, total_in)
    }

    #[test]
    fn faster_keeps_pitch_and_shrinks_length() {
        let (out, total_in) = run(1.5, 3.0);
        let frames = out.len() / 2;
        let expect = (total_in as f64 / 1.5) as usize;
        let ratio = frames as f64 / expect as f64;
        assert!(
            (0.9..1.1).contains(&ratio),
            "长度应≈输入/1.5：{frames} vs {expect}"
        );
        let hz = dominant_hz(&out, 44_100);
        assert!(
            (hz - 440.).abs() < 30.,
            "音高应保持在 440Hz 附近，实际 {hz:.1}"
        );
    }

    #[test]
    fn slower_keeps_pitch_and_grows_length() {
        let (out, total_in) = run(0.75, 3.0);
        let frames = out.len() / 2;
        let expect = (total_in as f64 / 0.75) as usize;
        let ratio = frames as f64 / expect as f64;
        assert!(
            (0.9..1.1).contains(&ratio),
            "长度应≈输入/0.75：{frames} vs {expect}"
        );
        let hz = dominant_hz(&out, 44_100);
        assert!(
            (hz - 440.).abs() < 30.,
            "音高应保持在 440Hz 附近，实际 {hz:.1}"
        );
    }

    #[test]
    fn double_speed_stays_440() {
        let (out, _) = run(2.0, 3.0);
        let hz = dominant_hz(&out, 44_100);
        assert!(
            (hz - 440.).abs() < 35.,
            "音高应保持在 440Hz 附近，实际 {hz:.1}"
        );
    }
}
