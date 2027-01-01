//! 播放时钟：把「写进设备的帧」换算成「用户此刻听到的内容位置」。
//!
//! 位置口径的坑：waveOut 是「先写满缓冲再播」，所以「已写出的帧数」天然领先真实
//! 听感一整个缓冲深度（本例约 1s）。拿它当播放位置，词级高亮会整体提前，听起来
//! 就是「字幕比声音快半句」。
//!
//! 这里改成按**设备已播样本**（`waveOutGetPosition` 的 `TIME_SAMPLES`）反推：
//! 设备计数一帧播完才往前走，所以它是真实听感位置。驱动不给样本计数时退回
//! 「已写出 − 队列里还没播完的帧」，误差上限是一块缓冲。
//!
//! 另一个坑是倍速：重采样让「输出帧」与「内容帧」不再相等（1.5× 时每输出
//! 1 帧消耗 1.5 帧内容）。字幕时间轴跟的是内容，所以每块投递时记下当块倍速，
//! 按块换算回内容帧。

/// 一块投递给设备的数据在两条时间轴上的落点。
#[derive(Clone, Copy, Debug, Default)]
pub struct Block {
    /// 这块结束时的输出帧累计（设备时间轴）。
    out_end: u64,
    /// 这块结束时的内容帧累计（字幕时间轴）。
    content_end: u64,
    /// 这块的倍速：每输出 1 帧消耗多少内容帧。
    step: f64,
}

/// 设备 → 字幕时间轴的换算器；纯数据，可脱离声卡单测。
pub struct PlayClock {
    rate: u64,
    base_ms: u64,
    out: u64,
    content: u64,
    blocks: Vec<Block>,
    /// 设备计数基线（打开 / 拖动时的计数值）
    dev_base: u64,
}

impl PlayClock {
    pub fn new(rate: u32, slots: usize) -> Self {
        Self {
            rate: rate.max(1) as u64,
            base_ms: 0,
            out: 0,
            content: 0,
            blocks: vec![Block::default(); slots.max(1)],
            dev_base: 0,
        }
    }

    /// 换集 / 拖动：时间轴从 `base_ms` 重新起算，设备计数基线一并作废。
    pub fn reset(&mut self, base_ms: u64) {
        self.base_ms = base_ms;
        self.out = 0;
        self.content = 0;
        for b in &mut self.blocks {
            *b = Block::default();
        }
        self.dev_base = 0;
    }

    /// 记下设备计数的起点。有的驱动在 `waveOutReset` 之后不清零计数器，所以每换一次
    /// 时间轴都要在「刚 reset 完」的那一刻读一次当基线，否则位置会整体漂掉。
    pub fn bind_dev(&mut self, dev: Option<u64>) {
        self.dev_base = dev.unwrap_or(0);
    }

    /// 投递一块：`out_frames` 是写进设备的输出帧数，`step` 是这块的倍速。
    pub fn written(&mut self, slot: usize, out_frames: u64, step: f64) {
        let step = if step.is_finite() && step > 0.01 {
            step
        } else {
            1.
        };
        self.out += out_frames;
        self.content += (out_frames as f64 * step).round() as u64;
        let i = slot % self.blocks.len();
        self.blocks[i] = Block {
            out_end: self.out,
            content_end: self.content,
            step,
        };
    }

    /// 累计写出的输出帧数（= 旧口径的「位置」，只用来算欠载与日志）。
    pub fn out_frames(&self) -> u64 {
        self.out
    }

    /// 已播位置（毫秒，字幕时间轴）。
    ///
    /// `dev_samples` 是设备自打开/上次 reset 以来播出的样本数；`queued_frames`
    /// 是队列里还没播完的帧数（设备计数缺席时的退路）。
    pub fn played_ms(&mut self, dev_samples: Option<u64>, queued_frames: u64) -> u64 {
        let played = match dev_samples {
            // 设备计数一帧播完才往前走，是真实听感位置
            Some(d) => d.saturating_sub(self.dev_base).min(self.out),
            // 退路：已经写出的减去队列里还没播完的，误差上限一块缓冲
            None => self.out.saturating_sub(queued_frames),
        };
        let content = self.content_at(played);
        self.base_ms + content * 1000 / self.rate
    }

    /// 输出帧 → 内容帧：找到 `played` 落在的那一块，块内按倍速线性回推。
    fn content_at(&self, played: u64) -> u64 {
        let mut pick: Option<&Block> = None;
        for b in &self.blocks {
            if b.out_end >= played && pick.map(|p| b.out_end < p.out_end).unwrap_or(true) {
                pick = Some(b);
            }
        }
        match pick {
            Some(b) => {
                let back = (b.out_end - played) as f64 * b.step;
                b.content_end.saturating_sub(back.round() as u64)
            }
            None => self.content,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 1kHz 采样率让 1 帧 = 1ms，断言直接读毫秒。
    fn clock(slots: usize) -> PlayClock {
        PlayClock::new(1000, slots)
    }

    #[test]
    fn position_follows_played_not_written() {
        let mut c = clock(4);
        // 三块各 1000 帧（=1s）都写进设备，但只播完了第一块
        for slot in 0..3 {
            c.written(slot, 1000, 1.);
        }
        assert_eq!(c.out_frames(), 3000);
        // 旧口径会报 3000ms（领先听感 2s）；真口径应报 1000ms
        assert_eq!(c.played_ms(Some(1000), 2000), 1000);
    }

    #[test]
    fn falls_back_to_written_minus_queue() {
        let mut c = clock(4);
        c.written(0, 1000, 1.);
        c.written(1, 1000, 1.);
        // 设备计数拿不到：写完 2000、队列里还压着 1000
        assert_eq!(c.played_ms(None, 1000), 1000);
    }

    #[test]
    fn speed_scales_content_axis() {
        let mut c = clock(4);
        // 1.5×：输出 1000 帧 = 听掉 1500ms 内容
        c.written(0, 1000, 1.5);
        assert_eq!(c.played_ms(Some(1000), 0), 1500);
        // 只播到一半，内容位置也在一半
        assert_eq!(c.played_ms(Some(500), 0), 750);
    }

    #[test]
    fn seek_rebases_both_axes() {
        let mut c = clock(4);
        c.written(0, 1000, 1.);
        assert_eq!(c.played_ms(Some(1000), 0), 1000);
        c.reset(60_000);
        // 驱动不清零计数器（这里模拟已经播出 4500 帧）：新基线要按当前计数重钉
        c.bind_dev(Some(4500));
        c.written(0, 1000, 1.);
        assert_eq!(c.played_ms(Some(5000), 0), 60_500);
    }

    #[test]
    fn device_count_is_clamped_to_written() {
        let mut c = clock(4);
        c.written(0, 1000, 1.);
        // 驱动报了个离谱的数（换设备 / 计数器跳变）：位置不能跑到声音前面
        assert_eq!(c.played_ms(Some(999_999), 0), 1000);
    }

    #[test]
    fn played_inside_block_interpolates() {
        let mut c = clock(4);
        c.written(0, 1000, 1.);
        c.written(1, 1000, 1.);
        c.written(2, 1000, 1.);
        // 播到 1500：在第二块中间，内容位置 1500
        assert_eq!(c.played_ms(Some(1500), 0), 1500);
    }
}
