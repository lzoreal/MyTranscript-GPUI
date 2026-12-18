//! 播放音效：3 段 EQ（RBJ biquad 级联）预设。
//!
//! 每个声道一条独立滤波器链（转置直接 II 型），在 `fill()` 里对**投递给声卡的输出 PCM**
//! 生效——和音量/淡入同一层，改预设立即生效、不吃预解码缓存。
//!
//! 预设（下标与 [`EQ_NAMES`] 一致，落盘 `ShowPref.eq`）：
//! 0 原声（旁路）/ 1 人声增强 / 2 低音增强 / 3 清晰高音 / 4 柔和护耳。

/// 预设名（设置页/节目页显示用）。
pub const EQ_NAMES: [&str; 5] = ["原声", "人声增强", "低音增强", "清晰高音", "柔和护耳"];

/// 单个二阶节（biquad），直接 II 转置型。
#[derive(Clone, Copy, Debug)]
pub struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    z1: f32,
    z2: f32,
}

impl Biquad {
    fn norm(b0: f32, b1: f32, b2: f32, a0: f32, a1: f32, a2: f32) -> Self {
        let g = if a0.abs() < 1e-12 { 1. } else { 1. / a0 };
        Self {
            b0: b0 * g,
            b1: b1 * g,
            b2: b2 * g,
            a1: a1 * g,
            a2: a2 * g,
            z1: 0.,
            z2: 0.,
        }
    }

    pub fn reset(&mut self) {
        self.z1 = 0.;
        self.z2 = 0.;
    }

    #[inline]
    pub fn process(&mut self, x: f32) -> f32 {
        let y = self.b0 * x + self.z1;
        self.z1 = self.b1 * x - self.a1 * y + self.z2;
        self.z2 = self.b2 * x - self.a2 * y;
        y
    }

    /// 峰值均衡（RBJ peaking）：`f0` 处增益 `gain_db`，带宽由 `q` 决定。
    pub fn peaking(rate: u32, f0: f32, gain_db: f32, q: f32) -> Self {
        let (w0, cos, alpha) = omega(rate, f0, q);
        let _ = w0;
        let a = 10f32.powf(gain_db / 40.);
        Self::norm(
            1. + alpha * a,
            -2. * cos,
            1. - alpha * a,
            1. + alpha / a,
            -2. * cos,
            1. - alpha / a,
        )
    }

    /// 低架（RBJ low shelf）。
    pub fn low_shelf(rate: u32, f0: f32, gain_db: f32, q: f32) -> Self {
        let (_, cos, alpha) = omega(rate, f0, q);
        let a = 10f32.powf(gain_db / 40.);
        let sq = a.sqrt();
        let two_sq_alpha = 2. * sq * alpha;
        Self::norm(
            a * ((a + 1.) - (a - 1.) * cos + two_sq_alpha),
            2. * a * ((a - 1.) - (a + 1.) * cos),
            a * ((a + 1.) - (a - 1.) * cos - two_sq_alpha),
            (a + 1.) + (a - 1.) * cos + two_sq_alpha,
            -2. * ((a - 1.) + (a + 1.) * cos),
            (a + 1.) + (a - 1.) * cos - two_sq_alpha,
        )
    }

    /// 高架（RBJ high shelf）。
    pub fn high_shelf(rate: u32, f0: f32, gain_db: f32, q: f32) -> Self {
        let (_, cos, alpha) = omega(rate, f0, q);
        let a = 10f32.powf(gain_db / 40.);
        let sq = a.sqrt();
        let two_sq_alpha = 2. * sq * alpha;
        Self::norm(
            a * ((a + 1.) + (a - 1.) * cos + two_sq_alpha),
            -2. * a * ((a - 1.) + (a + 1.) * cos),
            a * ((a + 1.) + (a - 1.) * cos - two_sq_alpha),
            (a + 1.) - (a - 1.) * cos + two_sq_alpha,
            2. * ((a - 1.) - (a + 1.) * cos),
            (a + 1.) - (a - 1.) * cos - two_sq_alpha,
        )
    }

    /// 二阶高通（RBJ highpass，切掉低频轰鸣/喷麦）。
    pub fn high_pass(rate: u32, f0: f32, q: f32) -> Self {
        let (_, cos, alpha) = omega(rate, f0, q);
        Self::norm(
            (1. + cos) / 2.,
            -(1. + cos),
            (1. + cos) / 2.,
            1. + alpha,
            -2. * cos,
            1. - alpha,
        )
    }
}

fn omega(rate: u32, f0: f32, q: f32) -> (f32, f32, f32) {
    let rate = rate.max(8_000) as f32;
    let f0 = f0.clamp(10., rate * 0.45);
    let w0 = std::f32::consts::TAU * f0 / rate;
    let cos = w0.cos();
    let alpha = w0.sin() / (2. * q.max(0.05));
    (w0, cos, alpha)
}

/// 按预设编号构造滤波器链。
pub fn chain_for(preset: u8, rate: u32) -> Vec<Biquad> {
    match preset {
        // 人声增强：切掉 75Hz 以下轰鸣 + 2.8kHz 临场感 +4dB + 7.5kHz 空气感 +1.5dB
        1 => vec![
            Biquad::high_pass(rate, 75., 0.707),
            Biquad::peaking(rate, 2_800., 4.0, 0.9),
            Biquad::high_shelf(rate, 7_500., 1.5, 0.707),
        ],
        // 低音增强：35Hz 以下不碰 + 130Hz 低架 +4dB + 3kHz 略补清晰度
        2 => vec![
            Biquad::high_pass(rate, 35., 0.707),
            Biquad::low_shelf(rate, 130., 4.0, 0.707),
            Biquad::peaking(rate, 3_000., 1.0, 1.0),
        ],
        // 清晰高音：3.2kHz +3dB + 8kHz 高架 +4dB
        3 => vec![
            Biquad::high_pass(rate, 60., 0.707),
            Biquad::peaking(rate, 3_200., 3.0, 1.0),
            Biquad::high_shelf(rate, 8_000., 4.0, 0.707),
        ],
        // 柔和护耳：2.9kHz 齿音/刺耳段 -3.5dB + 8kHz 高架 -1.5dB + 切 85Hz 以下
        4 => vec![
            Biquad::high_pass(rate, 85., 0.707),
            Biquad::peaking(rate, 2_900., -3.5, 1.1),
            Biquad::high_shelf(rate, 8_000., -1.5, 0.707),
        ],
        _ => vec![],
    }
}

/// 多声道 EQ：每个声道一条独立链。
pub struct Eq {
    preset: u32,
    channels: usize,
    chains: Vec<Vec<Biquad>>,
}

impl Eq {
    pub fn new() -> Self {
        Self {
            preset: 0,
            channels: 0,
            chains: Vec::new(),
        }
    }

    pub fn preset(&self) -> u32 {
        self.preset
    }

    /// 预设为 0 或没有滤波器时旁路。
    pub fn is_bypass(&self) -> bool {
        self.preset == 0 || self.chains.iter().all(|c| c.is_empty())
    }

    pub fn configure(&mut self, preset: u32, rate: u32, channels: usize) {
        let ch = channels.max(1);
        self.preset = preset;
        self.channels = ch;
        let proto = chain_for(preset as u8, rate);
        self.chains = (0..ch).map(|_| proto.clone()).collect();
    }

    pub fn reset(&mut self) {
        for c in &mut self.chains {
            for b in c {
                b.reset();
            }
        }
    }

    /// 对交错 PCM 原地处理（先滤波再硬限幅，防止 +4dB 爆音回绕）。
    pub fn process(&mut self, pcm: &mut [i16]) {
        if self.is_bypass() || self.chains.len() != self.channels {
            return;
        }
        let ch = self.channels;
        for frame in pcm.chunks_exact_mut(ch) {
            for (c, s) in frame.iter_mut().enumerate() {
                let mut x = *s as f32;
                for b in &mut self.chains[c] {
                    x = b.process(x);
                }
                *s = x.clamp(i16::MIN as f32, i16::MAX as f32).round() as i16;
            }
        }
    }
}

impl Default for Eq {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 喂 `hz` 正弦，等到稳态后量输出 RMS / 输入 RMS（增益倍数）。
    fn gain_db(bq: &mut Biquad, rate: u32, hz: f32) -> f32 {
        let n = rate as usize / 2;
        let mut in_sq = 0f64;
        let mut out_sq = 0f64;
        for i in 0..n {
            let x = (std::f32::consts::TAU * hz * i as f32 / rate as f32).sin();
            let y = bq.process(x);
            // 跳过前 1/4 秒的过渡
            if i > (rate as usize / 4) {
                in_sq += (x * x) as f64;
                out_sq += (y * y) as f64;
            }
        }
        10. * ((out_sq / in_sq).max(1e-12)).log10() as f32
    }

    #[test]
    fn peaking_boosts_by_gain_at_center() {
        let mut bq = Biquad::peaking(44_100, 1_000., 6.0, 1.0);
        let g = gain_db(&mut bq, 44_100, 1_000.);
        assert!((g - 6.0).abs() < 0.6, "1kHz 处应≈+6dB，实际 {g:.2}");
    }

    #[test]
    fn highpass_kills_lows_and_passes_highs() {
        let mut low = Biquad::high_pass(44_100, 100., 0.707);
        let g_low = gain_db(&mut low, 44_100, 30.);
        assert!(g_low < -12., "30Hz 应被切掉，实际 {g_low:.1}dB");
        let mut hi = Biquad::high_pass(44_100, 100., 0.707);
        let g_hi = gain_db(&mut hi, 44_100, 2_000.);
        assert!(g_hi.abs() < 0.5, "2kHz 应直通，实际 {g_hi:.2}dB");
    }

    #[test]
    fn low_shelf_boosts_bass_only() {
        let mut lo = Biquad::low_shelf(44_100, 200., 6.0, 0.707);
        let g_bass = gain_db(&mut lo, 44_100, 50.);
        assert!((g_bass - 6.0).abs() < 1.0, "50Hz 应≈+6dB，实际 {g_bass:.2}");
        let mut hi = Biquad::low_shelf(44_100, 200., 6.0, 0.707);
        let g_hi = gain_db(&mut hi, 44_100, 5_000.);
        assert!(g_hi.abs() < 0.5, "5kHz 应不受影响，实际 {g_hi:.2}");
    }

    #[test]
    fn chain_presets_shape_and_bypass() {
        assert!(chain_for(0, 44_100).is_empty());
        assert_eq!(chain_for(1, 44_100).len(), 3);
        let mut eq = Eq::new();
        eq.configure(1, 44_100, 2);
        assert!(!eq.is_bypass());
        // -6dBFS 的 3kHz 正弦经过人声增强后应更响（+presence），且不爆音回绕
        let mut pcm: Vec<i16> = (0..4_410)
            .flat_map(|i| {
                let s = (std::f32::consts::TAU * 3_000. * i as f32 / 44_100.).sin() * 0.5;
                let v = (s * i16::MAX as f32) as i16;
                [v, v]
            })
            .collect();
        eq.process(&mut pcm);
        let peak = pcm[2_000..].iter().map(|&s| s.abs()).max().unwrap();
        assert!(peak > 0 && peak < i16::MAX, "输出有界：{peak}");
        eq.configure(0, 44_100, 2);
        assert!(eq.is_bypass());
        // 旁路不改样本
        let mut raw = vec![100i16, -200, 300, -400];
        let copy = raw.clone();
        eq.process(&mut raw);
        assert_eq!(raw, copy);
    }
}
