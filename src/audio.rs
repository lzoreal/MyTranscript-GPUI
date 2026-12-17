//! 真实音频播放：HTTP Range 取流 → symphonia 解码 → waveOut 输出。
//!
//! 支持按需拉流（首包 256KB 就能出声）、拖动进度（重新 seek）、音量（解码时乘增益）。
//! 播放状态放在 `Shared` 里，UI 每秒 tick 读一次即可，不阻塞渲染线程。

use std::io::{self, Read, Seek, SeekFrom};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, mpsc};
use std::thread;
use std::time::Duration;

use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::errors::Error as SymError;
use symphonia::core::formats::FormatOptions;
use symphonia::core::formats::SeekMode;
use symphonia::core::formats::SeekTo;
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;
use symphonia::core::units::Time;

mod clock;
mod engine;
mod source;

pub use clock::PlayClock;
pub use engine::*;
pub use source::*;

use engine::sys;

/// 缓冲块数与单块字节数。20×32KB ≈ 3.7s 的可播储备。
///
/// 为什么从 6 块（1.1s）加到 20：1.1s 只够盖住「一次很短的抖动」，播客 CDN 一次请求
/// 慢下来（DNS、边缘回源）就当场欠载听得出破音。加深到 3.7s 之后本地/远程实测
/// `gaps` 都是 0；暂停和拖动不受影响（`waveOutPause` 立即生效，`waveOutReset` 立即清队）。
const NBUF: usize = 20;
const BUFSZ: usize = 32_768;

struct Session {
    reader: Box<dyn symphonia::core::formats::FormatReader>,
    decoder: Box<dyn symphonia::core::codecs::Decoder>,
    track: u32,
    rate: u32,
    channels: usize,
    len_ms: u64,
    /// 播放位置换算：设备已播样本 → 字幕时间轴
    clock: PlayClock,
    out: *mut std::ffi::c_void,
    bufs: Vec<Vec<u8>>,
    hdrs: Vec<sys::WaveHdr>,
    cursor: usize,
    pending: Vec<i16>,
    finished: bool,
    seekable: bool,
    packets: u64,
    /// 欠载次数（设备队列空了但没播完）：卡顿的量化指标
    gaps: u64,
    /// 上一轮是否处于「设备无货」状态，用来把一次连续静音算成一次欠载
    starved: bool,
    /// 重采样的分数相位（输入帧坐标），跨包连续，避免变速时爆音。
    phase: f64,
    /// 起播/seek 后的线性淡入（Folia `playbackFade` 思路）：剩余/总帧数。
    fade_left: usize,
    fade_total: usize,
}

/// 淡入时长 200ms（Folia `PLAYBACK_FADE_SECONDS`）。
const FADE_SECS: f32 = 0.2;

/// 目标位置夹到媒体真实长度之内。
///
/// `ep.seconds` 来自目录（RSS 里写的），和手上这个文件/流的真实长度不一定一致：
/// 离线文件可能被裁过、m4a 可能比目录标注短。越界 seek 会失败，失败之后
/// symphonia 的 reader 停在 EOF —— 整条流就永久没声音了。所以宁可在末尾前 200ms 落。
pub fn clamp_seek(ms: u64, len_ms: u64) -> u64 {
    if len_ms > 0 {
        ms.min(len_ms.saturating_sub(200))
    } else {
        ms
    }
}

impl Session {
    fn open(
        url: &str,
        fallback_ms: u64,
        cache: Option<&UrlCache>,
    ) -> crate::error::AppResult<Self> {
        let is_local = !url.contains("://");
        let (src, seekable): (Box<dyn MediaSource>, bool) = if is_local {
            let p = std::path::Path::new(url);
            let fs = FileSource::open(p).map_err(|e| format!("打不开媒体文件：{}", e))?;
            (Box::new(fs), true)
        } else {
            let hs =
                HttpSource::open(url, true, cache).map_err(|e| format!("打不开音频：{}", e))?;
            let seekable = hs.seekable;
            (Box::new(hs), seekable)
        };
        let mss = MediaSourceStream::new(src, Default::default());
        let mut hint = Hint::new();
        let ext = url.rsplit('.').next().unwrap_or("mp3").to_lowercase();
        hint.with_extension(&ext);
        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions {
                    enable_gapless: true,
                    ..Default::default()
                },
                &MetadataOptions::default(),
            )
            .map_err(|e| format!("无法识别音频格式：{}", e))?;
        let reader = probed.format;
        let track = reader
            .default_track()
            .ok_or_else(|| "音频里没有可播的轨道".to_string())?;
        let track_id = track.id;
        let params = track.codec_params.clone();
        let rate = params.sample_rate.unwrap_or(44_100);
        let channels = params.channels.map(|c| c.count()).unwrap_or(2);
        let mut decoder = symphonia::default::get_codecs()
            .make(&params, &DecoderOptions::default())
            .map_err(|e| format!("解码器初始化失败：{}", e))?;
        let len_ms = params
            .n_frames
            .map(|n| n * 1000 / rate as u64)
            .unwrap_or(fallback_ms);

        // waveOut：按文件本身的采样率/声道输出 16bit PCM
        let fmt = sys::WaveFormatEx {
            w_format_tag: sys::WAVE_FORMAT_PCM,
            n_channels: channels as u16,
            n_samples_per_sec: rate,
            n_avg_bytes_per_sec: rate * channels as u32 * 2,
            n_block_align: (channels * 2) as u16,
            w_bits_per_sample: 16,
            cb_size: 0,
        };
        let mut handle: *mut std::ffi::c_void = std::ptr::null_mut();
        // SAFETY: fmt 是本作用域完整初始化的 WaveFormatEx（采样率/声道/位宽都来自实际解码器）；
        // handle 是栈上输出位；回调参数传 0 表示不要回调；WAVE_MAPPER 不需要事先枚举设备。
        let rc = unsafe { sys::waveOutOpen(&mut handle, sys::WAVE_MAPPER, &fmt, 0, 0, 0) };
        if rc != 0 {
            return Err(format!("声卡打不开（waveOut 错误 {}）", rc).into());
        }
        let mut bufs: Vec<Vec<u8>> = (0..NBUF).map(|_| vec![0u8; BUFSZ]).collect();
        let mut hdrs = vec![sys::WaveHdr::default(); NBUF];
        for i in 0..NBUF {
            hdrs[i].lp_data = bufs[i].as_mut_ptr();
            hdrs[i].dw_buffer_length = BUFSZ as u32;
            // SAFETY: hdrs[i].lp_data 指向 bufs[i]（Session 持有到 Drop，Vec 不扩容、不搬移），
            // 长度如实填 BUFSZ；headers 与 buffers 生命周期一致，prepare 只在 open 之后调一次。
            unsafe {
                sys::waveOutPrepareHeader(
                    handle,
                    &mut hdrs[i],
                    std::mem::size_of::<sys::WaveHdr>() as u32,
                );
                hdrs[i].dw_flags |= sys::WHDR_DONE;
            }
        }
        let _ = &mut decoder;
        let mut sess = Session {
            reader,
            decoder,
            track: track_id,
            rate,
            channels,
            len_ms,
            clock: PlayClock::new(rate, NBUF),
            out: handle,
            bufs,
            hdrs,
            cursor: 0,
            pending: Vec::new(),
            finished: false,
            seekable,
            packets: 0,
            gaps: 0,
            starved: false,
            phase: 0.,
            fade_left: 0,
            fade_total: 0,
        };
        sess.begin_fade();
        // 设备计数基线必须在「还没开始播」时钉住，否则位置会整块漂移
        sess.clock.bind_dev(sess.dev_samples());
        Ok(sess)
    }

    /// 从 0 线性淡入到当前增益，避免起播/跳转的第一个采样爆音。
    fn begin_fade(&mut self) {
        self.fade_total = ((self.rate as f32) * FADE_SECS).max(1.) as usize;
        self.fade_left = self.fade_total;
    }

    fn bytes_per_frame(&self) -> u64 {
        (self.channels * 2) as u64
    }

    /// 队列里还没播完的帧数：这些字节还在设备手里，不能算「已播」。
    fn queued_frames(&self) -> u64 {
        self.hdrs
            .iter()
            .filter(|h| h.dw_flags & sys::WHDR_DONE == 0)
            .map(|h| h.dw_buffer_length as u64 / self.bytes_per_frame())
            .sum()
    }

    /// 设备自打开/上次 reset 以来播出的样本数。驱动只报字节时按块对齐换算。
    fn dev_samples(&self) -> Option<u64> {
        let mut t = sys::MmTime {
            w_type: sys::TIME_SAMPLES,
            val: [0; 2],
        };
        // SAFETY: t 是本作用域的 MMTIME（12 字节），size 如实传入；self.out 在 Session
        // 生命周期内一直是 waveOutOpen 返回的有效句柄，该调用只读设备播放位置。
        let rc = unsafe {
            sys::waveOutGetPosition(self.out, &mut t, std::mem::size_of::<sys::MmTime>() as u32)
        };
        if rc != 0 {
            return None;
        }
        match t.w_type {
            sys::TIME_SAMPLES => Some(t.val[0] as u64),
            sys::TIME_BYTES => Some(t.val[0] as u64 / self.bytes_per_frame()),
            _ => None,
        }
    }

    /// 真实听感位置（毫秒）：设备播到哪算到哪，不再用「已写出」冒充。
    fn position_ms(&mut self) -> u64 {
        let dev = self.dev_samples();
        let queued = self.queued_frames();
        self.clock.played_ms(dev, queued)
    }

    /// 设备队列空了但还没播完 = 一次欠载（听感上的卡顿/断续）。
    fn note_underrun(&mut self, paused: bool) {
        let starving = !paused
            && !self.finished
            && self.clock.out_frames() > 0
            && self.hdrs.iter().all(|h| h.dw_flags & sys::WHDR_DONE != 0);
        if starving && !self.starved {
            self.gaps += 1;
            crate::log_warn!("audio", "欠载第 {} 次（设备队列已空）", self.gaps);
        }
        self.starved = starving;
    }

    /// 一行调试统计：位置 ↔ 写出 ↔ 墙钟 三者对得上才说明口径没跑偏。
    fn stats_line(&mut self, wall_ms: u64, paused: bool) -> String {
        let pos = self.position_ms();
        let written = self.clock.out_frames() * 1000 / self.rate as u64;
        format!(
            "pos={pos}ms wall={wall_ms}ms lead={}ms written={written}ms queued={}ms packets={} gaps={}{}",
            pos as i64 - wall_ms as i64,
            self.queued_frames() * 1000 / self.rate as u64,
            self.packets,
            self.gaps,
            if paused { " PAUSED" } else { "" },
        )
    }

    fn pause(&self) {
        // SAFETY: self.out 是 waveOutOpen 成功返回的设备句柄，只在 Drop 里 close 一次；
        // 这两个 API 只影响该设备句柄的状态。
        unsafe {
            sys::waveOutPause(self.out);
        }
    }
    fn resume(&self) {
        // SAFETY: 同 pause——句柄在整个 Session 生命周期内有效。
        unsafe {
            sys::waveOutRestart(self.out);
        }
    }

    /// 拖动进度。`keep_paused` 是「暂停状态下拖动」：`waveOutReset` 会把设备从暂停态
    /// 放回可播状态，所以 reset 之后必须补一次 pause，否则松手那一刻声音自己响起来。
    fn seek(&mut self, ms: u64, keep_paused: bool) {
        if !self.seekable {
            return;
        }
        // SAFETY: 句柄有效（见 pause）。reset 会立刻把缓冲区全部标记为 WHDR_DONE，
        // 所以紧接着把 headers 的 DONE 位与缓冲区长度重置成待投递状态。
        unsafe {
            sys::waveOutReset(self.out);
        }
        for h in self.hdrs.iter_mut() {
            h.dw_flags |= sys::WHDR_DONE;
            h.dw_buffer_length = BUFSZ as u32;
        }
        // 别拖到媒体真实长度之外（见 `clamp_seek`）
        let ms = clamp_seek(ms, self.len_ms);
        let secs = ms / 1000;
        let frac = (ms % 1000) as f64 / 1000.;
        let t0 = std::time::Instant::now();
        let mut base = ms;
        let mut got = self.reader.seek(
            SeekMode::Accurate,
            SeekTo::Time {
                time: Time {
                    seconds: secs,
                    frac,
                },
                track_id: Some(self.track),
            },
        );
        if got.is_err() {
            // 定位失败不能就这么放着：退回从头播，总比一声不响强
            crate::log_warn!("audio", "定位到 {ms}ms 失败，退回从头播");
            base = 0;
            got = self.reader.seek(
                SeekMode::Accurate,
                SeekTo::Time {
                    time: Time {
                        seconds: 0,
                        frac: 0.,
                    },
                    track_id: Some(self.track),
                },
            );
        }
        crate::log_debug!(
            "audio",
            "seek → {ms}ms：reset+定位 {}ms，symphonia {:?}",
            t0.elapsed().as_millis(),
            got.is_ok()
        );
        self.decoder.reset();
        self.pending.clear();
        self.phase = 0.;
        self.finished = false;
        self.starved = false;
        self.begin_fade();
        self.clock.reset(base);
        // reset 之后立刻重钉设备基线（有的驱动不清零计数器）
        self.clock.bind_dev(self.dev_samples());
        // 暂停中拖动：reset 让设备离开暂停态，这里补回去
        if keep_paused {
            self.pause();
        }
    }

    fn ended(&mut self) -> bool {
        self.finished && self.hdrs.iter().all(|h| h.dw_flags & sys::WHDR_DONE != 0)
    }

    fn free_slot(&self) -> Option<usize> {
        (0..NBUF)
            .map(|i| (self.cursor + i) % NBUF)
            .find(|&i| self.hdrs[i].dw_flags & sys::WHDR_DONE != 0)
    }

    /// 线性插值重采样：step = 倍速。返回的仍是交错 i16。
    fn resample(&mut self, v: &[i16], step: f64) -> Vec<i16> {
        let ch = self.channels.max(1);
        let n = v.len() / ch;
        if n < 2 {
            return Vec::new();
        }
        let mut out: Vec<i16> = Vec::with_capacity(((n as f64 / step) as usize + 2) * ch);
        let mut p = self.phase;
        while (p as usize) + 1 < n {
            let i = p as usize;
            let frac = (p - i as f64) as f32;
            for c in 0..ch {
                let a = v[i * ch + c] as f32;
                let b = v[(i + 1) * ch + c] as f32;
                out.push((a + (b - a) * frac) as i16);
            }
            p += step;
        }
        self.phase = p - n as f64;
        out
    }

    fn fill(&mut self, shared: &Shared) {
        let gain = shared.volume.load(Ordering::Relaxed) as f32 / 1000.;
        let step = shared.speed.load(Ordering::Relaxed) as f64 / 1000.;
        let resample = (step - 1.).abs() > 0.001;
        loop {
            let Some(slot) = self.free_slot() else { return };
            // 先把 pending 填满一块
            while self.pending.len() < BUFSZ / 2 && !self.finished {
                match self.next_samples() {
                    Some(raw) => {
                        if shared.tap_on.load(Ordering::Relaxed) {
                            shared.tap_push(&raw, self.channels, self.rate);
                        }
                        let mut v = if resample {
                            self.resample(&raw, step)
                        } else {
                            self.phase = 0.;
                            raw
                        };
                        let ch = self.channels.max(1);
                        let frames = v.len() / ch;
                        if self.fade_left > 0 || (gain - 1.).abs() > 0.001 {
                            for f in 0..frames {
                                let ramp = if self.fade_left > 0 {
                                    let t =
                                        1. - self.fade_left as f32 / self.fade_total.max(1) as f32;
                                    self.fade_left -= 1;
                                    t.clamp(0., 1.)
                                } else {
                                    1.
                                };
                                let g = gain * ramp;
                                if (g - 1.).abs() > 0.001 {
                                    for c in 0..ch {
                                        let i = f * ch + c;
                                        if let Some(s) = v.get_mut(i) {
                                            *s = (*s as f32 * g) as i16;
                                        }
                                    }
                                }
                            }
                        }
                        self.pending.extend_from_slice(&v);
                    }
                    None => self.finished = true,
                }
            }
            if self.pending.is_empty() {
                return;
            }
            // 按整帧切块（多声道时 BUFSZ/2 未必是声道数的整数倍）
            let n = (self.pending.len().min(BUFSZ / 2)) / self.channels * self.channels;
            // 直接从 pending 拷进设备缓冲，别再 drain 出一个临时 Vec（每块一次分配）
            // SAFETY: pending 是 i16 的连续数组，按字节重解释成 n*2 字节的 &[u8]；
            // 这段切片只在本次拷入设备缓冲时使用，pending 期间不会被改动。
            let src =
                unsafe { std::slice::from_raw_parts(self.pending.as_ptr() as *const u8, n * 2) };
            self.bufs[slot][..n * 2].copy_from_slice(src);
            self.pending.drain(..n);
            self.hdrs[slot].dw_buffer_length = (n * 2) as u32;
            self.hdrs[slot].dw_flags &= !sys::WHDR_DONE;
            // SAFETY: header 与它指向的 bufs[slot] 都归 Session 所有（活到 Drop），
            // 长度刚按实际写入字节数更新，且该 header 一定是 prepare 过的空闲槽（free_slot）。
            unsafe {
                sys::waveOutWrite(
                    self.out,
                    &mut self.hdrs[slot],
                    std::mem::size_of::<sys::WaveHdr>() as u32,
                );
            }
            self.cursor = (slot + 1) % NBUF;
            self.clock.written(
                slot,
                (n / self.channels) as u64,
                if resample { step } else { 1. },
            );
            if self.finished && self.pending.is_empty() {
                return;
            }
        }
    }

    fn next_samples(&mut self) -> Option<Vec<i16>> {
        loop {
            let packet = match self.reader.next_packet() {
                Ok(p) => p,
                Err(SymError::IoError(e)) if e.kind() == io::ErrorKind::UnexpectedEof => {
                    return None;
                }
                Err(SymError::ResetRequired) => return None,
                Err(_) => return None,
            };
            self.packets += 1;
            if packet.track_id() != self.track {
                continue;
            }
            let decoded = match self.decoder.decode(&packet) {
                Ok(d) => d,
                Err(SymError::DecodeError(_)) => continue,
                Err(_) => return None,
            };
            let spec = *decoded.spec();
            let mut sbuf = SampleBuffer::<i16>::new(decoded.capacity() as u64, spec);
            sbuf.copy_interleaved_ref(decoded);
            let src_ch = spec.channels.count();
            let samples = sbuf.samples();
            if src_ch == self.channels {
                return Some(samples.to_vec());
            }
            // 声道数不匹配时做简单映射
            let frames = samples.len() / src_ch.max(1);
            let mut out = Vec::with_capacity(frames * self.channels);
            for f in 0..frames {
                for c in 0..self.channels {
                    out.push(samples[f * src_ch + c.min(src_ch - 1)]);
                }
            }
            return Some(out);
        }
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        // SAFETY: 这是句柄唯一的 close 位置；Session 一旦 drop 就不会再被其他方法访问
        // （所有方法都取 &self/&mut self），所以 close 之后不存在 use-after-close。
        unsafe {
            sys::waveOutReset(self.out);
            sys::waveOutClose(self.out);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::clamp_seek;

    #[test]
    fn seek_stays_inside_media() {
        // 目录说 2994s、文件只有 348s：拖到 30% 不能真的去 898s（越界 seek 会失败）
        assert_eq!(clamp_seek(898_200, 348_520), 348_320);
        assert_eq!(clamp_seek(10_000, 348_520), 10_000);
    }

    #[test]
    fn unknown_length_keeps_target() {
        // 长度未知（直播流/无 n_frames）时不做夹取，交给解码器
        assert_eq!(clamp_seek(898_200, 0), 898_200);
    }
}
