//! 音频解码/波形/采样（nshm `MediaAudio`）：用 symphonia 解码本地或内存里的音频，
//! 计算与原桌面端 `audiograph.rs` 同口径的 RMS 包络、峰值与静音区间，并转成
//! 16 kHz 单声道 16-bit WAV 供 ASR 使用（失败时若本机有 ffmpeg 则回退转码）。

use std::io::{Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

use nsh_core::prelude::*;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::errors::Error as SymError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

use crate::media_probe;
use crate::media_util::{self, MediaFailure};

/// 默认波形格宽（毫秒），与真壳 `sampleMs` / 原 `audiograph::STEP` 同量级。
pub const DEFAULT_BUCKET_MS: u32 = 50;
/// 静音判定阈值：-45 dBFS。
pub const SILENT_RMS: f32 = 0.0056;
/// 超过 1.2 秒的静音才算可跳过静音区间。
pub const SILENT_MIN_SECS: f32 = 1.2;
/// ASR 目标采样率。
pub const TARGET_RATE: u32 = 16_000;
/// base64 输入上限（约 320 MB 原始字节）。
const MAX_BASE64_CHARS: usize = 430 * 1024 * 1024;
/// 本地文件读取上限。
const MAX_FILE_BYTES: usize = 320 * 1024 * 1024;

#[derive(Debug, Clone, Default, JsObject)]
/// 一段静音区间（秒）。
pub struct AudioSilence {
    pub start: f64,
    pub end: f64,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 音频分析结果：波形包络 + 静音区间 + 响度参考。
pub struct AudioGraphResult {
    pub ok: bool,
    pub error_code: String,
    pub error: String,
    pub format: String,
    pub sample_rate: u32,
    pub channels: u32,
    pub bucket_ms: u32,
    pub duration_secs: f64,
    /// 每 `bucket_ms` 一格的 RMS（0..1，按帧均方再开方，与原桌面端 ABI 一致）。
    pub peaks: Vec<f64>,
    /// 单帧 RMS 的最大值（响度峰值参考）。
    pub peak: f64,
    /// 各格 RMS 的均值（响度均衡用）。
    pub rms_mean: f64,
    pub silences: Vec<AudioSilence>,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 16 kHz 单声道 WAV 转换结果。
pub struct WavResult {
    pub ok: bool,
    pub error_code: String,
    pub error: String,
    /// base64 编码的完整 WAV（仅 `to_wav16k_base64`/内存输入返回）。
    pub base64: String,
    /// 输出文件路径（文件输入或指定输出路径时）。
    pub output_path: String,
    pub sample_rate: u32,
    pub channels: u32,
    pub samples: u64,
    pub duration_secs: f64,
    pub peak: f64,
    /// 是否走了 ffmpeg 回退转码。
    pub used_ffmpeg: bool,
}

#[derive(Debug, Clone)]
pub struct DecodedSummary {
    pub format: String,
    pub sample_rate: u32,
    pub channels: u32,
    pub peaks: Vec<f32>,
    pub peak: f32,
    pub rms_mean: f32,
    pub silences: Vec<(f32, f32)>,
    pub duration_secs: f64,
}

fn media_hint(ext: &str) -> Hint {
    let mut hint = Hint::new();
    if !ext.trim().is_empty() {
        hint.with_extension(ext.trim());
    }
    hint
}

fn map_open_error(e: SymError) -> MediaFailure {
    match e {
        SymError::Unsupported(_) => {
            MediaFailure::new("unsupported_format", format!("认不出媒体格式：{e}"))
        }
        SymError::IoError(io) => MediaFailure::new("decode_failed", format!("读取媒体失败：{io}")),
        other => MediaFailure::new("decode_failed", format!("探测媒体失败：{other}")),
    }
}

/// 从RMS 包络算静音区间：阈值 `SILENT_RMS`，最短 `SILENT_MIN_SECS`。
pub fn silences_from_rms(rms: &[f32], step_secs: f64) -> Vec<(f32, f32)> {
    let step = step_secs.max(0.001) as f32;
    let mut out = Vec::new();
    let mut run: Option<usize> = None;
    for (i, v) in rms.iter().enumerate() {
        if *v < SILENT_RMS {
            run.get_or_insert(i);
        } else if let Some(a) = run.take() {
            let a_sec = a as f32 * step;
            let b_sec = i as f32 * step;
            if b_sec - a_sec >= SILENT_MIN_SECS {
                out.push((a_sec, b_sec));
            }
        }
    }
    if let Some(a) = run {
        let a_sec = a as f32 * step;
        let b_sec = rms.len() as f32 * step;
        if b_sec - a_sec >= SILENT_MIN_SECS {
            out.push((a_sec, b_sec));
        }
    }
    out
}

/// 解码音频字节并计算音频图。
pub fn analyze_bytes(
    bytes: Vec<u8>,
    hint_ext: &str,
    bucket_ms: u32,
) -> Result<DecodedSummary, MediaFailure> {
    let format = media_probe::detect_format_name(&bytes);
    let bucket_ms = bucket_ms.clamp(10, 2000);
    let mss = MediaSourceStream::new(Box::new(std::io::Cursor::new(bytes)), Default::default());
    let probed = symphonia::default::get_probe()
        .format(
            &media_hint(hint_ext),
            mss,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(map_open_error)?;
    let mut format_reader = probed.format;
    let tracks = format_reader.tracks();
    let track = tracks
        .iter()
        .find(|t| t.codec_params.sample_rate.is_some() || t.codec_params.channels.is_some())
        .or_else(|| format_reader.default_track())
        .ok_or_else(|| MediaFailure::new("decode_failed", "音频里没有可分析的轨道"))?;
    let track_id = track.id;
    let codec_params = track.codec_params.clone();
    let mut rate = codec_params.sample_rate.unwrap_or(44_100).max(1);
    let mut channels = codec_params
        .channels
        .map(|c| c.count())
        .unwrap_or(1)
        .max(1);
    let mut decoder = symphonia::default::get_codecs()
        .make(&codec_params, &DecoderOptions::default())
        .map_err(|e| match e {
            SymError::Unsupported(_) => {
                MediaFailure::new("unsupported_codec", format!("没有可用的音频解码器：{e}"))
            }
            other => MediaFailure::new("decode_failed", format!("解码器初始化失败：{other}")),
        })?;
    let mut bucket_frames = ((rate as f64 * bucket_ms as f64 / 1000.0).round() as usize).max(1);
    let mut peaks: Vec<f32> = Vec::new();
    let mut acc = 0f64;
    let mut n = 0usize;
    let mut peak = 0f32;
    let mut sbuf: Option<SampleBuffer<f32>> = None;
    let mut sbuf_cap: u64 = 0;
    let mut total_frames = 0u64;
    let mut configured = false;

    loop {
        let packet = match format_reader.next_packet() {
            Ok(p) => p,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(SymError::ResetRequired) => break,
            Err(e) => {
                if matches!(e, SymError::IoError(ref io) if io.kind() == std::io::ErrorKind::UnexpectedEof) {
                    break;
                }
                return Err(MediaFailure::new("decode_failed", format!("读音频包失败：{e}")));
            }
        };
        if packet.track_id() != track_id {
            continue;
        }
        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(SymError::DecodeError(_)) => continue,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(e) => return Err(MediaFailure::new("decode_failed", format!("音频解码失败：{e}"))),
        };
        let spec = *decoded.spec();
        if !configured {
            rate = spec.rate.max(1);
            channels = spec.channels.count().max(1);
            bucket_frames = ((rate as f64 * bucket_ms as f64 / 1000.0).round() as usize).max(1);
            configured = true;
        }
        if sbuf.is_none() || decoded.capacity() as u64 > sbuf_cap {
            sbuf_cap = decoded.capacity() as u64;
            sbuf = Some(SampleBuffer::<f32>::new(sbuf_cap.max(1), spec));
        }
        let buf = sbuf.as_mut().unwrap();
        buf.copy_interleaved_ref(decoded);
        let samples = buf.samples();
        let nch = channels.max(1);
        for frame in samples.chunks(nch) {
            let mut s = 0f32;
            for v in frame {
                s += v * v;
            }
            let frame_rms = (s / nch as f32).sqrt();
            peak = peak.max(frame_rms);
            acc += (frame_rms * frame_rms) as f64;
            n += 1;
            total_frames += 1;
            if n >= bucket_frames {
                peaks.push((acc / n as f64).sqrt() as f32);
                acc = 0.0;
                n = 0;
            }
        }
    }
    if n > 0 {
        peaks.push((acc / n as f64).sqrt() as f32);
    }
    if peaks.is_empty() {
        return Err(MediaFailure::new("decode_failed", "没有解出任何音频采样"));
    }
    let rms_mean = if peaks.is_empty() {
        0.0
    } else {
        peaks.iter().sum::<f32>() / peaks.len() as f32
    };
    let step = bucket_ms as f64 / 1000.0;
    let silences = silences_from_rms(&peaks, step);
    Ok(DecodedSummary {
        format,
        sample_rate: rate,
        channels: channels as u32,
        peaks,
        peak,
        rms_mean,
        silences,
        duration_secs: total_frames as f64 / rate as f64,
    })
}


fn summary_to_result(s: DecodedSummary, bucket_ms: u32) -> AudioGraphResult {
    AudioGraphResult {
        ok: true,
        error_code: String::new(),
        error: String::new(),
        format: s.format,
        sample_rate: s.sample_rate,
        channels: s.channels,
        bucket_ms,
        duration_secs: s.duration_secs,
        peaks: s.peaks.into_iter().map(|v| v as f64).collect(),
        peak: s.peak as f64,
        rms_mean: s.rms_mean as f64,
        silences: s
            .silences
            .into_iter()
            .map(|(start, end)| AudioSilence {
                start: start as f64,
                end: end as f64,
            })
            .collect(),
    }
}

fn audio_fail(f: MediaFailure, bucket_ms: u32) -> AudioGraphResult {
    AudioGraphResult {
        ok: false,
        error_code: f.code,
        error: f.message,
        bucket_ms,
        ..Default::default()
    }
}

fn wav_fail(f: MediaFailure) -> WavResult {
    WavResult {
        ok: false,
        error_code: f.code,
        error: f.message,
        sample_rate: TARGET_RATE,
        channels: 1,
        ..Default::default()
    }
}

// ───────────────────────────── 16k 单声道 WAV 转换 ─────────────────────────────

struct LinearResampler {
    step: f64,
    next_pos: f64,
    prev: f32,
    index: u64,
    started: bool,
    bypass: bool,
}

impl LinearResampler {
    fn new(in_rate: u32, out_rate: u32) -> Self {
        let bypass = in_rate == out_rate;
        Self {
            step: in_rate as f64 / out_rate.max(1) as f64,
            next_pos: 0.0,
            prev: 0.0,
            index: 0,
            started: false,
            bypass,
        }
    }

    fn push(&mut self, x: f32, emit: &mut dyn FnMut(i16)) {
        if self.bypass {
            emit(to_i16(x));
            return;
        }
        if !self.started {
            self.started = true;
            self.prev = x;
            self.index = 0;
            emit(to_i16(x));
            self.next_pos = self.step;
            return;
        }
        self.index += 1;
        let n = self.index as f64;
        while self.next_pos <= n + 1e-9 {
            let frac = (self.next_pos - (n - 1.0)).clamp(0.0, 1.0) as f32;
            let y = self.prev + (x - self.prev) * frac;
            emit(to_i16(y));
            self.next_pos += self.step;
        }
        self.prev = x;
    }
}

fn to_i16(v: f32) -> i16 {
    (v.clamp(-1.0, 1.0) * 32767.0).round() as i16
}

fn wav_header(data_len: u32) -> [u8; 44] {
    let mut h = [0u8; 44];
    h[0..4].copy_from_slice(b"RIFF");
    h[4..8].copy_from_slice(&(36u32.saturating_add(data_len)).to_le_bytes());
    h[8..12].copy_from_slice(b"WAVE");
    h[12..16].copy_from_slice(b"fmt ");
    h[16..20].copy_from_slice(&16u32.to_le_bytes());
    h[20..22].copy_from_slice(&1u16.to_le_bytes());
    h[22..24].copy_from_slice(&1u16.to_le_bytes());
    h[24..28].copy_from_slice(&TARGET_RATE.to_le_bytes());
    h[28..32].copy_from_slice(&(TARGET_RATE * 2).to_le_bytes());
    h[32..34].copy_from_slice(&2u16.to_le_bytes());
    h[34..36].copy_from_slice(&16u16.to_le_bytes());
    h[36..40].copy_from_slice(b"data");
    h[40..44].copy_from_slice(&data_len.to_le_bytes());
    h
}

/// 解码任意支持的音频/视频容器里的音轨为 16 kHz 单声道 16-bit PCM。
fn decode_mono_16k(
    bytes: Vec<u8>,
    hint_ext: &str,
    cancel: &dyn Fn() -> bool,
    mut emit: impl FnMut(i16),
) -> Result<(u64, f32), MediaFailure> {
    let mss = MediaSourceStream::new(Box::new(std::io::Cursor::new(bytes)), Default::default());
    let probed = symphonia::default::get_probe()
        .format(
            &media_hint(hint_ext),
            mss,
            &FormatOptions::default(),
            &MetadataOptions::default(),
        )
        .map_err(map_open_error)?;
    let mut reader = probed.format;
    let tracks = reader.tracks();
    let track = tracks
        .iter()
        .find(|t| t.codec_params.sample_rate.is_some() || t.codec_params.channels.is_some())
        .or_else(|| reader.default_track())
        .ok_or_else(|| MediaFailure::new("decode_failed", "音频里没有可转换的轨道"))?;
    let track_id = track.id;
    let codec_params = track.codec_params.clone();
    let mut decoder = symphonia::default::get_codecs()
        .make(&codec_params, &DecoderOptions::default())
        .map_err(|e| match e {
            SymError::Unsupported(_) => {
                MediaFailure::new("unsupported_codec", format!("没有可用的音频解码器：{e}"))
            }
            other => MediaFailure::new("decode_failed", format!("解码器初始化失败：{other}")),
        })?;
    let mut resampler: Option<LinearResampler> = None;
    let mut sbuf: Option<SampleBuffer<f32>> = None;
    let mut sbuf_cap = 0u64;
    let mut samples = 0u64;
    let mut peak = 0f32;

    let mut emit_sample = |s: i16| {
        samples += 1;
        let f = s as f32 / 32767.0;
        if f.abs() > peak {
            peak = f.abs();
        }
        emit(s);
    };

    loop {
        if cancel() {
            return Err(MediaFailure::new("cancelled", "已取消转写"));
        }
        let packet = match reader.next_packet() {
            Ok(p) => p,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(SymError::ResetRequired) => break,
            Err(_) => break,
        };
        if packet.track_id() != track_id {
            continue;
        }
        let decoded = match decoder.decode(&packet) {
            Ok(d) => d,
            Err(SymError::DecodeError(_)) => continue,
            Err(SymError::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
            Err(e) => return Err(MediaFailure::new("decode_failed", format!("音频解码失败：{e}"))),
        };
        let spec = *decoded.spec();
        let nch = spec.channels.count().max(1);
        if resampler.is_none() {
            resampler = Some(LinearResampler::new(spec.rate.max(1), TARGET_RATE));
        }
        if sbuf.is_none() || decoded.capacity() as u64 > sbuf_cap {
            sbuf_cap = decoded.capacity() as u64;
            sbuf = Some(SampleBuffer::<f32>::new(sbuf_cap.max(1), spec));
        }
        let buf = sbuf.as_mut().unwrap();
        buf.copy_interleaved_ref(decoded);
        let rs = resampler.as_mut().unwrap();
        for frame in buf.samples().chunks(nch) {
            let mono = frame.iter().copied().sum::<f32>() / nch as f32;
            rs.push(mono, &mut emit_sample);
        }
    }
    if samples == 0 {
        return Err(MediaFailure::new("decode_failed", "没有解码出可用的音频采样"));
    }
    Ok((samples, peak))
}

fn wav_stats_from_file(path: &Path) -> WavResult {
    let bytes = std::fs::read(path).unwrap_or_default();
    let data_len = bytes.len().saturating_sub(44);
    let samples = (data_len / 2) as u64;
    let mut peak = 0f32;
    for ch in bytes.get(44..).unwrap_or(&[]).chunks_exact(2) {
        let v = i16::from_le_bytes([ch[0], ch[1]]) as f32 / 32767.0;
        if v.abs() > peak {
            peak = v.abs();
        }
    }
    WavResult {
        ok: true,
        sample_rate: TARGET_RATE,
        channels: 1,
        samples,
        duration_secs: samples as f64 / TARGET_RATE as f64,
        peak: peak as f64,
        output_path: path.to_string_lossy().to_string(),
        ..Default::default()
    }
}

fn ffmpeg_fallback_file(input: &Path, output: &Path) -> Result<(), MediaFailure> {
    let ff = crate::media_video::find_ffmpeg()
        .ok_or_else(|| MediaFailure::new("ffmpeg_unavailable", "本机没有 ffmpeg，无法回退转码"))?;
    if let Some(parent) = output.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let mut cmd = media_util::hidden_command(ff);
    cmd.arg("-y")
        .arg("-v")
        .arg("error")
        .arg("-i")
        .arg(input)
        .arg("-vn")
        .arg("-ac")
        .arg("1")
        .arg("-ar")
        .arg(TARGET_RATE.to_string())
        .arg("-c:a")
        .arg("pcm_s16le")
        .arg(output)
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::null());
    let status = cmd
        .status()
        .map_err(|e| MediaFailure::new("decode_failed", format!("启动 ffmpeg 失败：{e}")))?;
    if !status.success() || !output.is_file() {
        return Err(MediaFailure::new("decode_failed", "ffmpeg 转码音轨失败"));
    }
    Ok(())
}

/// 把内存音频转为 16k 单声道 WAV 文件（私有 helper，供 ASR 作业使用）。
pub fn convert_bytes_to_wav16k_file(
    bytes: Vec<u8>,
    hint_ext: &str,
    output: &Path,
    cancel: &dyn Fn() -> bool,
) -> Result<WavResult, MediaFailure> {
    let mut file = std::fs::File::create(output)
        .map_err(|e| MediaFailure::io(format!("无法创建 WAV：{e}")))?;
    file.write_all(&[0u8; 44])
        .map_err(|e| MediaFailure::io(format!("写入 WAV 头失败：{e}")))?;
    let mut data_bytes: u64 = 0;
    let mut write_err: Option<MediaFailure> = None;
    let res = decode_mono_16k(bytes, hint_ext, cancel, |s| {
        if write_err.is_some() {
            return;
        }
        if let Err(e) = file.write_all(&s.to_le_bytes()) {
            write_err = Some(MediaFailure::io(format!("写入 WAV 失败：{e}")));
        }
        data_bytes += 2;
    });
    let (samples, peak) = match res {
        Ok(v) => v,
        Err(e) => {
            drop(file);
            let _ = std::fs::remove_file(output);
            return Err(e);
        }
    };
    if let Some(e) = write_err {
        drop(file);
        let _ = std::fs::remove_file(output);
        return Err(e);
    }
    let header = wav_header(data_bytes.min(u32::MAX as u64) as u32);
    file.seek(SeekFrom::Start(0))
        .and_then(|_| file.write_all(&header))
        .and_then(|_| file.flush())
        .map_err(|e| MediaFailure::io(format!("回填 WAV 头失败：{e}")))?;
    Ok(WavResult {
        ok: true,
        sample_rate: TARGET_RATE,
        channels: 1,
        samples,
        duration_secs: samples as f64 / TARGET_RATE as f64,
        peak: peak as f64,
        output_path: output.to_string_lossy().to_string(),
        ..Default::default()
    })
}

/// 把内存音频转为 16k 单声道 WAV 字节（base64 接口用；失败时回退 ffmpeg）。
fn convert_bytes_to_wav16k_vec(bytes: Vec<u8>, hint_ext: &str) -> Result<(Vec<u8>, WavResult), MediaFailure> {
    let mut wav = vec![0u8; 44];
    let mut data_bytes: u64 = 0;
    let res = decode_mono_16k(bytes.clone(), hint_ext, &|| false, |s| {
        wav.extend_from_slice(&s.to_le_bytes());
        data_bytes += 2;
    });
    match res {
        Ok((samples, peak)) => {
            let header = wav_header(data_bytes.min(u32::MAX as u64) as u32);
            wav[0..44].copy_from_slice(&header);
            let result = WavResult {
                ok: true,
                sample_rate: TARGET_RATE,
                channels: 1,
                samples,
                duration_secs: samples as f64 / TARGET_RATE as f64,
                peak: peak as f64,
                ..Default::default()
            };
            Ok((wav, result))
        }
        Err(first_err) => {
            if crate::media_video::find_ffmpeg().is_none() {
                return Err(first_err);
            }
            let dir = media_util::temp_media_dir(&["wav"])?;
            let stamp = media_util::unique_stamp();
            let ext = if hint_ext.trim().is_empty() { "bin" } else { hint_ext.trim() };
            let input = dir.join(format!("in-{stamp}.{ext}"));
            let output = dir.join(format!("out-{stamp}.wav"));
            std::fs::write(&input, &bytes)
                .map_err(|e| MediaFailure::io(format!("写临时音频失败：{e}")))?;
            let conv = ffmpeg_fallback_file(&input, &output);
            let _ = std::fs::remove_file(&input);
            match conv {
                Ok(()) => {
                    let wav_bytes = std::fs::read(&output)
                        .map_err(|e| MediaFailure::io(format!("读取转码结果失败：{e}")))?;
                    let _ = std::fs::remove_file(&output);
                    let samples = wav_bytes.len().saturating_sub(44) as u64 / 2;
                    let _ = &first_err;
                    let mut peak = 0f32;
                    for ch in wav_bytes.get(44..).unwrap_or(&[]).chunks_exact(2) {
                        let v = i16::from_le_bytes([ch[0], ch[1]]) as f32 / 32767.0;
                        if v.abs() > peak {
                            peak = v.abs();
                        }
                    }
                    Ok((
                        wav_bytes,
                        WavResult {
                            ok: true,
                            sample_rate: TARGET_RATE,
                            channels: 1,
                            samples,
                            duration_secs: samples as f64 / TARGET_RATE as f64,
                            peak: peak as f64,
                            used_ffmpeg: true,
                            ..Default::default()
                        },
                    ))
                }
                Err(_) => {
                    let _ = std::fs::remove_file(&output);
                    Err(first_err)
                }
            }
        }
    }
}

/// 解码文件并写 16k WAV；symphonia 解不了时尝试 ffmpeg 回退。
pub fn convert_file_to_wav16k(
    input: &Path,
    output: Option<&Path>,
    cancel: &dyn Fn() -> bool,
) -> Result<WavResult, MediaFailure> {
    let hint = media_util::file_ext(&input.to_string_lossy());
    let out_path: PathBuf = match output {
        Some(p) => p.to_path_buf(),
        None => {
            let dir = media_util::temp_media_dir(&["wav"])?;
            dir.join(format!("out-{}.wav", media_util::unique_stamp()))
        }
    };
    let bytes = media_util::read_file_limited(input, MAX_FILE_BYTES)?;
    match convert_bytes_to_wav16k_file(bytes, &hint, &out_path, cancel) {
        Ok(r) => Ok(r),
        Err(first) if first.code == "cancelled" => Err(first),
        Err(first) => {
            if crate::media_video::find_ffmpeg().is_none() {
                return Err(first);
            }
            let tmp = out_path.with_extension(format!("ffmpeg-{}.wav", media_util::unique_stamp()));
            let res = ffmpeg_fallback_file(input, &tmp);
            match res {
                Ok(()) => {
                    let _ = std::fs::remove_file(&out_path);
                    std::fs::rename(&tmp, &out_path)
                        .map_err(|e| MediaFailure::io(format!("写入 WAV 失败：{e}")))?;
                    let mut stats = wav_stats_from_file(&out_path);
                    stats.used_ffmpeg = true;
                    Ok(stats)
                }
                Err(_) => {
                    let _ = std::fs::remove_file(&tmp);
                    Err(first)
                }
            }
        }
    }
}

/// `MediaAudio` nshm 模块：音频图/波形分析 + 16k WAV 采样转换。
#[module]
pub struct MediaAudio;

#[module]
impl MediaAudio {
    /// 分析 base64 音频字节：返回波形 RMS 包络、峰值、均值与静音区间。
    pub fn analyze_base64(base64: String, bucket_ms: u32) -> AudioGraphResult {
        let bucket = if bucket_ms == 0 { DEFAULT_BUCKET_MS } else { bucket_ms };
        if base64.len() > MAX_BASE64_CHARS {
            return audio_fail(MediaFailure::new("input_too_large", "音频数据过大"), bucket);
        }
        let bytes = match media_util::decode_base64(&base64) {
            Ok(b) => b,
            Err(e) => return audio_fail(MediaFailure::invalid(e), bucket),
        };
        if bytes.is_empty() {
            return audio_fail(MediaFailure::invalid("音频数据为空"), bucket);
        }
        match analyze_bytes(bytes, "", bucket) {
            Ok(s) => summary_to_result(s, bucket),
            Err(f) => audio_fail(f, bucket),
        }
    }

    /// 分析本地音频/视频文件（读取整个文件，上限 320 MB）。
    pub fn analyze_file(path: String, bucket_ms: u32) -> AudioGraphResult {
        let bucket = if bucket_ms == 0 { DEFAULT_BUCKET_MS } else { bucket_ms };
        let p = Path::new(&path);
        let bytes = match media_util::read_file_limited(p, MAX_FILE_BYTES) {
            Ok(b) => b,
            Err(f) => return audio_fail(f, bucket),
        };
        let hint = media_util::file_ext(&path);
        match analyze_bytes(bytes, &hint, bucket) {
            Ok(s) => summary_to_result(s, bucket),
            Err(f) => audio_fail(f, bucket),
        }
    }

    /// 把 base64 音频转成 16 kHz 单声道 16-bit WAV（返回 base64）。
    pub fn to_wav16k_base64(base64: String, name_hint: String) -> WavResult {
        if base64.len() > MAX_BASE64_CHARS {
            return wav_fail(MediaFailure::new("input_too_large", "音频数据过大"));
        }
        let bytes = match media_util::decode_base64(&base64) {
            Ok(b) => b,
            Err(e) => return wav_fail(MediaFailure::invalid(e)),
        };
        if bytes.is_empty() {
            return wav_fail(MediaFailure::invalid("音频数据为空"));
        }
        let hint = media_util::file_ext(&name_hint);
        match convert_bytes_to_wav16k_vec(bytes, &hint) {
            Ok((wav, mut result)) => {
                result.base64 = media_util::encode_base64(&wav);
                result
            }
            Err(f) => wav_fail(f),
        }
    }

    /// 把本地音频/视频文件转成 16 kHz 单声道 WAV 文件；`output_path` 为空时写临时文件。
    pub fn to_wav16k_file(input_path: String, output_path: String) -> WavResult {
        let out = if output_path.trim().is_empty() {
            None
        } else {
            Some(PathBuf::from(output_path.trim()))
        };
        match convert_file_to_wav16k(Path::new(&input_path), out.as_deref(), &|| false) {
            Ok(r) => r,
            Err(f) => wav_fail(f),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn wav_bytes(rate: u32, channels: u16, secs: f32, tone_hz: f32) -> Vec<u8> {
        let frames = (rate as f32 * secs) as usize;
        let mut pcm: Vec<i16> = Vec::with_capacity(frames * channels as usize);
        for i in 0..frames {
            let t = i as f32 / rate as f32;
            let v = if tone_hz > 0.0 {
                (0.4 * (2.0 * std::f32::consts::PI * tone_hz * t).sin() * 32767.0) as i16
            } else {
                0
            };
            for _ in 0..channels {
                pcm.push(v);
            }
        }
        let data_len = (pcm.len() * 2) as u32;
        let block = channels * 2;
        let mut wav = Vec::new();
        wav.extend(b"RIFF");
        wav.extend(&(36 + data_len).to_le_bytes());
        wav.extend(b"WAVEfmt ");
        wav.extend(&16u32.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&channels.to_le_bytes());
        wav.extend(&rate.to_le_bytes());
        wav.extend(&(rate * block as u32).to_le_bytes());
        wav.extend(&block.to_le_bytes());
        wav.extend(&16u16.to_le_bytes());
        wav.extend(b"data");
        wav.extend(&data_len.to_le_bytes());
        for s in &pcm {
            wav.extend(&s.to_le_bytes());
        }
        wav
    }

    #[test]
    fn silences_need_min_length() {
        let mut rms = vec![0.2f32; 20];
        rms.extend(std::iter::repeat_n(0.0, 30));
        rms.extend(std::iter::repeat_n(0.2, 20));
        rms.extend(std::iter::repeat_n(0.0, 16));
        let s = silences_from_rms(&rms, 0.05);
        assert_eq!(s.len(), 1);
        assert!((s[0].0 - 1.0).abs() < 0.06);
        assert!((s[0].1 - 2.5).abs() < 0.06);
    }

    #[test]
    fn analyzes_wav_with_silent_gap() {
        let rate = 16_000u32;
        let mut bytes = Vec::new();
        // 拼三段单声道 WAV：1s 有声 + 2s 静音 + 1s 有声（按 PCM 自行拼）
        let frames = rate as usize * 4;
        let mut pcm: Vec<i16> = Vec::with_capacity(frames);
        for i in 0..frames {
            let sec = i / rate as usize;
            if sec == 1 || sec == 2 {
                pcm.push(0);
            } else {
                let t = i as f32 / rate as f32;
                pcm.push((0.4 * (2.0 * std::f32::consts::PI * 440.0 * t).sin() * 32767.0) as i16);
            }
        }
        let data_len = (pcm.len() * 2) as u32;
        bytes.extend(b"RIFF");
        bytes.extend(&(36 + data_len).to_le_bytes());
        bytes.extend(b"WAVEfmt ");
        bytes.extend(&16u32.to_le_bytes());
        bytes.extend(&1u16.to_le_bytes());
        bytes.extend(&1u16.to_le_bytes());
        bytes.extend(&rate.to_le_bytes());
        bytes.extend(&(rate * 2).to_le_bytes());
        bytes.extend(&2u16.to_le_bytes());
        bytes.extend(&16u16.to_le_bytes());
        bytes.extend(b"data");
        bytes.extend(&data_len.to_le_bytes());
        for s in &pcm {
            bytes.extend(&s.to_le_bytes());
        }
        let s = analyze_bytes(bytes, "wav", 50).expect("analyze wav");
        assert_eq!(s.sample_rate, 16000);
        assert_eq!(s.channels, 1);
        assert!((s.duration_secs - 4.0).abs() < 0.05);
        assert_eq!(s.peaks.len(), 80);
        assert!(s.peak > 0.2);
        assert_eq!(s.silences.len(), 1);
        assert!((s.silences[0].0 - 1.0).abs() < 0.2);
        assert!((s.silences[0].1 - 3.0).abs() < 0.25);
    }

    #[test]
    fn downsamples_stereo_44100_to_16k_mono_wav() {
        let input = wav_bytes(44_100, 2, 0.2, 440.0);
        let (wav, r) = convert_bytes_to_wav16k_vec(input, "wav").expect("convert");
        assert!(r.ok);
        assert_eq!(r.sample_rate, 16000);
        assert_eq!(r.channels, 1);
        assert!((r.samples as i64 - 3200).abs() <= 4, "samples={}", r.samples);
        assert_eq!(&wav[0..4], b"RIFF");
        assert_eq!(&wav[8..12], b"WAVE");
        let rate = u32::from_le_bytes(wav[24..28].try_into().unwrap());
        let ch = u16::from_le_bytes(wav[22..24].try_into().unwrap());
        assert_eq!((rate, ch), (16000, 1));
        assert!(r.peak > 0.2);
    }

    #[test]
    fn invalid_audio_is_rejected() {
        let r = analyze_bytes(b"not audio at all".to_vec(), "bin", 50);
        assert!(r.is_err());
        let bad = MediaAudio::analyze_base64("!!!!".into(), 50);
        assert!(!bad.ok);
        assert_eq!(bad.error_code, "invalid_input");
        let empty = MediaAudio::analyze_base64(String::new(), 50);
        assert!(!empty.ok);
        assert_eq!(empty.error_code, "invalid_input");
    }
}
