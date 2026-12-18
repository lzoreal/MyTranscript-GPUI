//! 音频图分析：真壳在 WebView 里用 WebAudio `AnalyserNode` 取波形（`ensureAudioGraph`），
//! 拿来做「跳过静音」和「响度均衡」。GPUI 没有 WebAudio，这里直接解码 PCM 自算：
//! 每 50ms 一格的 RMS 包络 + 静音区间（真壳阈值 1.2s）+ 响度增益建议。
//!
//! 真壳限制「仅本地/离线音频可分析」是浏览器跨域限制；本机由 Rust 自己取字节，
//! 远端地址也能下载后分析，行为对用户是超集而不是占位。

use std::io::Read;
use std::path::{Path, PathBuf};

use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

/// 一格 50ms，与真壳 `sampleMs` 同量级。
pub const STEP: f32 = 0.05;
/// 静音判定：-45 dBFS。
pub const SILENT_RMS: f32 = 0.0056;
/// 超过 1.2s 的静音才跳（真壳文案写死的数）。
pub const SILENT_MIN: f32 = 1.2;

#[derive(Clone, Debug, Default)]
pub struct Graph {
    /// 每 50ms 的 RMS（0~1）
    pub rms: Vec<f32>,
    /// 静音区间 `(start, end)`，秒
    pub silences: Vec<(f32, f32)>,
    /// 整段 RMS 均值（响度均衡用）
    pub mean: f32,
    /// 峰值（峰值归一参考）
    pub peak: f32,
}

impl Graph {
    pub fn len_secs(&self) -> f32 {
        self.rms.len() as f32 * STEP
    }

    pub fn rms_at(&self, secs: f32) -> f32 {
        let i = (secs / STEP).max(0.) as usize;
        self.rms.get(i).copied().unwrap_or(0.)
    }

    /// 当前秒若落在静音区间里，返回区间末尾（跳过用）。
    pub fn silence_end(&self, secs: f32) -> Option<f32> {
        self.silences
            .iter()
            .find(|(a, b)| secs >= *a && secs < *b)
            .map(|(_, b)| *b)
    }

    /// 响度均衡增益：把均值拉到 -18 dBFS 附近，最多压 12dB、最多抬 6dB。
    pub fn gain_at(&self, secs: f32) -> f32 {
        let r = self.rms_at(secs).max(1e-4);
        let target = 0.125; // -18 dBFS
        (target / r).powf(0.6).clamp(0.25, 2.0)
    }

    pub fn from_rms(rms: Vec<f32>, peak: f32) -> Self {
        let mean = if rms.is_empty() {
            0.
        } else {
            rms.iter().sum::<f32>() / rms.len() as f32
        };
        let mut silences = Vec::new();
        let mut run: Option<usize> = None;
        for (i, v) in rms.iter().enumerate() {
            if *v < SILENT_RMS {
                run.get_or_insert(i);
            } else if let Some(a) = run.take() {
                let a_sec = a as f32 * STEP;
                let b_sec = i as f32 * STEP;
                if b_sec - a_sec >= SILENT_MIN {
                    silences.push((a_sec, b_sec));
                }
            }
        }
        if let Some(a) = run {
            let a_sec = a as f32 * STEP;
            let b_sec = rms.len() as f32 * STEP;
            if b_sec - a_sec >= SILENT_MIN {
                silences.push((a_sec, b_sec));
            }
        }
        Graph {
            rms,
            silences,
            mean,
            peak,
        }
    }
}

/// 解码一个本地文件，算音频图。
pub fn analyze_file(path: &Path) -> crate::error::AppResult<Graph> {
    let f = std::fs::File::open(path).map_err(|e| format!("打开音频失败：{e}"))?;
    let mss = MediaSourceStream::new(Box::new(f), Default::default());
    let mut hint = Hint::new();
    if let Some(ext) = path.extension().and_then(|e| e.to_str()) {
        hint.with_extension(ext);
    }
    let probed = symphonia::default::get_probe()
        .format(
            &hint,
            mss,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(|e| format!("认不出音频格式：{e}"))?;
    let mut format = probed.format;
    let track = format
        .default_track()
        .ok_or_else(|| "音频里没有可分析的轨道".to_string())?;
    let track_id = track.id;
    let rate = track.codec_params.sample_rate.unwrap_or(44_100);
    let mut decoder = symphonia::default::get_codecs()
        .make(&track.codec_params, &DecoderOptions::default())
        .map_err(|e| format!("解码器初始化失败：{e}"))?;

    let per = (rate as f32 * STEP).round().max(1.) as usize;
    let mut rms: Vec<f32> = Vec::new();
    let mut acc = 0f64;
    let mut n = 0usize;
    let mut peak = 0f32;
    let mut sbuf: Option<SampleBuffer<f32>> = None;

    loop {
        let packet = match format.next_packet() {
            Ok(p) => p,
            Err(symphonia::core::errors::Error::IoError(e))
                if e.kind() == std::io::ErrorKind::UnexpectedEof =>
            {
                break;
            }
            Err(symphonia::core::errors::Error::ResetRequired) => break,
            Err(e) => return Err(format!("读音频失败：{e}").into()),
        };
        if packet.track_id() != track_id {
            continue;
        }
        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(symphonia::core::errors::Error::DecodeError(_)) => continue,
            Err(e) => return Err(format!("解码失败：{e}").into()),
        };
        let nch = decoded.spec().channels.count();
        if sbuf.is_none() {
            sbuf = Some(SampleBuffer::<f32>::new(
                decoded.capacity() as u64,
                *decoded.spec(),
            ));
        }
        let buf = sbuf.as_mut().unwrap();
        buf.copy_interleaved_ref(decoded);
        for frame in buf.samples().chunks(nch.max(1)) {
            let mut s = 0f32;
            for v in frame {
                s += v * v;
            }
            let m = (s / nch.max(1) as f32).sqrt();
            peak = peak.max(m);
            acc += (m * m) as f64;
            n += 1;
            if n >= per {
                rms.push((acc / n as f64).sqrt() as f32);
                acc = 0.;
                n = 0;
            }
        }
    }
    if n > 0 {
        rms.push((acc / n as f64).sqrt() as f32);
    }
    if rms.is_empty() {
        return Err("没解出任何采样".into());
    }
    Ok(Graph::from_rms(rms, peak))
}

/// 取远端音频到磁盘再分析（复用 ASR 的下载目录与命名）。
pub fn analyze_url(url: &str, id: &str) -> crate::error::AppResult<Graph> {
    let p = crate::asr::fetch_audio(url, id)?;
    analyze_file(&p)
}

pub fn cache_path(id: &str) -> PathBuf {
    let safe: String = id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { '_' })
        .collect();
    crate::store::dir()
        .join("graph")
        .join(format!("{safe}.json"))
}

pub fn load_cached(id: &str) -> Option<Graph> {
    let raw = std::fs::read_to_string(cache_path(id)).ok()?;
    let v: serde_json::Value = serde_json::from_str(&raw).ok()?;
    let rms: Vec<f32> = v
        .get("rms")?
        .as_array()?
        .iter()
        .map(|x| x.as_f64().unwrap_or(0.) as f32)
        .collect();
    let silences: Vec<(f32, f32)> = v
        .get("silences")?
        .as_array()?
        .iter()
        .filter_map(|p| {
            let a = p.get(0)?.as_f64()? as f32;
            let b = p.get(1)?.as_f64()? as f32;
            Some((a, b))
        })
        .collect();
    let mean = v.get("mean").and_then(|x| x.as_f64()).unwrap_or(0.) as f32;
    let peak = v.get("peak").and_then(|x| x.as_f64()).unwrap_or(0.) as f32;
    Some(Graph {
        rms,
        silences,
        mean,
        peak,
    })
}

pub fn store_cached(id: &str, g: &Graph) {
    let p = cache_path(id);
    if let Some(dir) = p.parent() {
        let _ = std::fs::create_dir_all(dir);
    }
    // RMS 数组很长，落盘时保留 3 位小数，够跳静音与增益用
    let rms: Vec<f32> = g.rms.iter().map(|v| (v * 1000.).round() / 1000.).collect();
    let v = serde_json::json!({
        "rms": rms,
        "silences": g.silences,
        "mean": g.mean,
        "peak": g.peak,
    });
    let _ = std::fs::write(p, v.to_string());
}

/// 简易 WAV（16bit PCM）读取，只给测试和「没有 symphonia 编解码器」时兜底。
pub fn analyze_wav(path: &Path) -> crate::error::AppResult<Graph> {
    let mut f = std::fs::File::open(path).map_err(|e| e.to_string())?;
    let mut bytes = Vec::new();
    f.read_to_end(&mut bytes).map_err(|e| e.to_string())?;
    if bytes.len() < 44 || &bytes[0..4] != b"RIFF" {
        return Err("不是 WAV".into());
    }
    let mut rate = 44_100usize;
    let mut ch = 1usize;
    let mut bits = 16usize;
    let mut data_at = 44usize;
    let mut i = 12usize;
    while i + 8 <= bytes.len() {
        let id = &bytes[i..i + 4];
        let size =
            u32::from_le_bytes([bytes[i + 4], bytes[i + 5], bytes[i + 6], bytes[i + 7]]) as usize;
        if id == b"fmt " {
            ch = u16::from_le_bytes([bytes[i + 10], bytes[i + 11]]) as usize;
            rate = u32::from_le_bytes([bytes[i + 12], bytes[i + 13], bytes[i + 14], bytes[i + 15]])
                as usize;
            bits = u16::from_le_bytes([bytes[i + 22], bytes[i + 23]]) as usize;
        } else if id == b"data" {
            data_at = i + 8;
            break;
        }
        i += 8 + size + (size & 1);
    }
    if bits != 16 {
        return Err("只支持 16bit PCM".into());
    }
    let per = (rate as f32 * STEP).round().max(1.) as usize;
    let mut rms = Vec::new();
    let mut acc = 0f64;
    let mut n = 0usize;
    let mut peak = 0f32;
    let mut j = data_at;
    while j + 2 * ch <= bytes.len() {
        let mut s = 0f32;
        for c in 0..ch {
            let v = i16::from_le_bytes([bytes[j + c * 2], bytes[j + c * 2 + 1]]) as f32 / 32768.;
            s += v * v;
        }
        let m = (s / ch as f32).sqrt();
        peak = peak.max(m);
        acc += (m * m) as f64;
        n += 1;
        if n >= per {
            rms.push((acc / n as f64).sqrt() as f32);
            acc = 0.;
            n = 0;
        }
        j += 2 * ch;
    }
    if n > 0 {
        rms.push((acc / n as f64).sqrt() as f32);
    }
    if rms.is_empty() {
        return Err("没解出任何采样".into());
    }
    Ok(Graph::from_rms(rms, peak))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn silences_need_1_2s() {
        // 1s 有声 + 1.5s 静音 + 1s 有声 + 0.8s 静音
        let mut rms = vec![0.2f32; 20];
        rms.extend(std::iter::repeat_n(0.0, 30));
        rms.extend(std::iter::repeat_n(0.2, 20));
        rms.extend(std::iter::repeat_n(0.0, 16));
        let g = Graph::from_rms(rms, 0.3);
        assert_eq!(g.silences.len(), 1);
        let (a, b) = g.silences[0];
        assert!((a - 1.0).abs() < 0.06, "a={a}");
        assert!((b - 2.5).abs() < 0.06, "b={b}");
        assert_eq!(g.silence_end(1.4), Some(b));
        assert_eq!(g.silence_end(0.4), None);
    }

    #[test]
    fn wav_analysis_finds_gap() {
        // 现场造：1s 440Hz + 2s 静音 + 1s 440Hz（16bit / 16k / 单声道）
        let rate = 16_000usize;
        let mut pcm: Vec<i16> = Vec::new();
        for phase in 0..4 {
            let n = rate;
            for i in 0..n {
                if phase == 1 || phase == 2 {
                    pcm.push(0);
                } else {
                    let t = i as f32 / rate as f32;
                    pcm.push((0.4 * (2. * std::f32::consts::PI * 440. * t).sin() * 32767.) as i16);
                }
            }
        }
        let mut wav = Vec::new();
        let data_len = (pcm.len() * 2) as u32;
        wav.extend(b"RIFF");
        wav.extend(&(36 + data_len).to_le_bytes());
        wav.extend(b"WAVEfmt ");
        wav.extend(&16u32.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&(rate as u32).to_le_bytes());
        wav.extend(&((rate * 2) as u32).to_le_bytes());
        wav.extend(&2u16.to_le_bytes());
        wav.extend(&16u16.to_le_bytes());
        wav.extend(b"data");
        wav.extend(&data_len.to_le_bytes());
        for s in &pcm {
            wav.extend(&s.to_le_bytes());
        }
        let path = std::env::temp_dir().join("myt-graph-test.wav");
        std::fs::write(&path, &wav).unwrap();

        let g = analyze_file(&path).expect("decode wav");
        let mn = g.rms.iter().cloned().fold(9f32, f32::min);
        let mx = g.rms.iter().cloned().fold(0f32, f32::max);
        assert!(
            !g.silences.is_empty(),
            "silences={:?} len={} rms_min={} rms_max={} n={}",
            g.silences,
            g.len_secs(),
            mn,
            mx,
            g.rms.len()
        );
        let (a, b) = g.silences[0];
        assert!((a - 1.0).abs() < 0.2, "a={a}");
        assert!((b - 3.0).abs() < 0.25, "b={b}");

        let g2 = analyze_wav(&path).expect("fallback wav");
        assert!(!g2.silences.is_empty());
        assert!((g2.len_secs() - 4.0).abs() < 0.2);
        let _ = std::fs::remove_file(path);
    }

    #[test]
    fn gain_moves_toward_target() {
        let quiet = Graph::from_rms(vec![0.02; 100], 0.02);
        let loud = Graph::from_rms(vec![0.5; 100], 0.5);
        assert!(quiet.gain_at(1.) > 1.0);
        assert!(loud.gain_at(1.) < 1.0);
        assert!(quiet.gain_at(1.) <= 2.0 && loud.gain_at(1.) >= 0.25);
    }
}
