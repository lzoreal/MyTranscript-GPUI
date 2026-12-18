//! 波形峰值采集：把解码出来的原速 PCM 按 50ms 一格算 RMS（0..1）。
//!
//! 随播放进度「长出来」——听过/预解码过的段落有波形，没听过的段落留空。
//! seek 后按内容帧位置写回同一个桶（同一段重听会覆盖同一格，不产生错位）。

/// 一格多少毫秒（与 `audiograph::STEP` 同量级）。
pub const BUCKET_MS: u32 = 50;

/// 一格多少秒（UI 波形进度条按这个换算时间→格子）。
pub const fn bucket_secs() -> f32 {
    BUCKET_MS as f32 / 1000.
}

pub struct WaveBuf {
    rate: u32,
    ch: usize,
    /// 每 50ms 一格 RMS（0..1）
    pub peaks: Vec<f32>,
    /// 下一帧写入位置（内容帧坐标）
    pos: u64,
    /// 当前桶累计平方和与帧数
    acc: f64,
    n: u32,
    /// 正在累计的桶号；`None` = 还没对齐过
    cur: Option<u64>,
}

impl WaveBuf {
    pub fn new(rate: u32, ch: usize) -> Self {
        Self {
            rate: rate.max(1),
            ch: ch.max(1),
            peaks: Vec::new(),
            pos: 0,
            acc: 0.,
            n: 0,
            cur: None,
        }
    }

    /// 每桶的帧数。
    fn bucket_len(&self) -> u64 {
        ((self.rate as u64 * BUCKET_MS as u64 + 500) / 1000).max(1)
    }

    /// seek 到内容帧 `frame`：丢掉半截桶，后续采样写回对应格。
    pub fn seek(&mut self, frame: u64) {
        // 先落盘当前半截桶，避免刚听过的尾巴在拖动后丢失
        self.flush_current();
        self.pos = frame;
        self.acc = 0.;
        self.n = 0;
        self.cur = None;
    }

    fn flush(&mut self, bucket: u64) {
        if self.n == 0 {
            return;
        }
        let v = ((self.acc / self.n as f64).sqrt() as f32).clamp(0., 1.);
        let i = bucket as usize;
        if self.peaks.len() <= i {
            self.peaks.resize(i + 1, 0.);
        }
        self.peaks[i] = v;
        self.acc = 0.;
        self.n = 0;
    }

    /// 喂一批交错 i16 采样；返回这次落盘（flush）了多少格。
    pub fn push(&mut self, raw: &[i16]) -> u32 {
        let bl = self.bucket_len();
        let ch = self.ch;
        let mut flushed = 0u32;
        for frame in raw.chunks_exact(ch) {
            let bucket = self.pos / bl;
            if self.cur != Some(bucket) {
                if let Some(prev) = self.cur {
                    if prev + 1 == bucket && self.n > 0 {
                        self.flush(prev);
                        flushed += 1;
                    } else {
                        // 跳桶（seek 前进 / 跳过大段）：残桶丢弃
                        self.acc = 0.;
                        self.n = 0;
                    }
                }
                self.cur = Some(bucket);
            }
            let mut s = 0f32;
            for v in frame {
                let f = *v as f32 / 32768.;
                s += f * f;
            }
            self.acc += (s / ch as f32) as f64;
            self.n += 1;
            self.pos += 1;
        }
        flushed
    }

    /// 把还在累计的半截桶也落盘（暂停/流尾/发布前调）。
    pub fn flush_current(&mut self) -> bool {
        if let Some(b) = self.cur
            && self.n > 0
        {
            self.flush(b);
            return true;
        }
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn buckets_follow_content_and_seek_overwrites() {
        let rate = 1000; // 每桶 50 帧
        let mut w = WaveBuf::new(rate, 1);
        // 前 50 帧满幅方波，接下来 50 帧静音，再接下来 50 帧半幅
        let mut raw: Vec<i16> = vec![16384; 50];
        raw.extend(std::iter::repeat_n(0i16, 50));
        raw.extend(std::iter::repeat_n(8192i16, 50));
        let flushed = w.push(&raw);
        // 满 2 桶，第 3 桶还在累计（没有下一帧触发换桶，由 flush_current 落盘）
        assert_eq!(flushed, 2);
        assert!(
            (w.peaks[0] - 0.5).abs() < 0.01,
            "满幅方波 RMS=0.5：{}",
            w.peaks[0]
        );
        assert!(w.peaks[1] < 0.001);
        assert!(w.flush_current());
        assert!(
            (w.peaks[2] - 0.25).abs() < 0.01,
            "半幅 RMS=0.25：{}",
            w.peaks[2]
        );
        assert_eq!(w.peaks.len(), 3);
        // seek 回 0.1s（第 2 格）：重听只有 0.25 幅 → 覆盖第 2 格
        w.seek(100);
        let quiet: Vec<i16> = vec![4096; 100]; // 0.125 幅方波 × 2 桶
        w.push(&quiet);
        w.flush_current();
        assert!(
            (w.peaks[2] - 0.125).abs() < 0.01,
            "第 2 格被覆盖：{}",
            w.peaks[2]
        );
        assert!((w.peaks[0] - 0.5).abs() < 0.01, "第 0 格不变");
    }

    #[test]
    fn forward_seek_leaves_gap_blank() {
        let mut w = WaveBuf::new(1000, 2);
        w.push(&[10000i16; 100]); // 50 帧立体声 = 1 桶
        w.seek(500); // 跳到第 10 桶
        w.push(&[8000i16; 100]);
        w.flush_current();
        assert!((w.peaks[0] - 10000. / 32768.).abs() < 0.01);
        assert!(
            w.peaks[1..=9].iter().all(|&v| v == 0.),
            "中间没听过的格子保持空"
        );
        assert!((w.peaks[10] - 8000. / 32768.).abs() < 0.01);
    }
}
