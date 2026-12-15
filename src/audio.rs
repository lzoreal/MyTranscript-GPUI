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

mod engine;
mod source;

pub use engine::*;
pub use source::*;

use engine::sys;

const NBUF: usize = 4;
const BUFSZ: usize = 32_768;

struct Session {
    reader: Box<dyn symphonia::core::formats::FormatReader>,
    decoder: Box<dyn symphonia::core::codecs::Decoder>,
    track: u32,
    rate: u32,
    channels: usize,
    len_ms: u64,
    written_frames: u64,
    out: *mut std::ffi::c_void,
    bufs: Vec<Vec<u8>>,
    hdrs: Vec<sys::WaveHdr>,
    cursor: usize,
    pending: Vec<i16>,
    finished: bool,
    seekable: bool,
    packets: u64,
    /// 重采样的分数相位（输入帧坐标），跨包连续，避免变速时爆音。
    phase: f64,
}

impl Session {
    fn open(url: &str, fallback_ms: u64) -> Result<Self, String> {
        let is_local = !url.contains("://");
        let (src, seekable): (Box<dyn MediaSource>, bool) = if is_local {
            let p = std::path::Path::new(url);
            let fs = FileSource::open(p).map_err(|e| format!("打不开媒体文件：{}", e))?;
            (Box::new(fs), true)
        } else {
            let hs = HttpSource::open(url, true).map_err(|e| format!("打不开音频：{}", e))?;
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
            return Err(format!("声卡打不开（waveOut 错误 {}）", rc));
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
        Ok(Session {
            reader,
            decoder,
            track: track_id,
            rate,
            channels,
            len_ms,
            written_frames: 0,
            out: handle,
            bufs,
            hdrs,
            cursor: 0,
            pending: Vec::new(),
            finished: false,
            seekable,
            packets: 0,
            phase: 0.,
        })
    }

    fn ms_to_frames(&self, ms: u64) -> u64 {
        ms * self.rate as u64 / 1000
    }

    fn position_ms(&self) -> u64 {
        self.written_frames * 1000 / self.rate as u64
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

    fn seek(&mut self, ms: u64) {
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
        let secs = ms / 1000;
        let frac = (ms % 1000) as f64 / 1000.;
        let _ = self.reader.seek(
            SeekMode::Accurate,
            SeekTo::Time {
                time: Time {
                    seconds: secs,
                    frac,
                },
                track_id: Some(self.track),
            },
        );
        self.decoder.reset();
        self.pending.clear();
        self.phase = 0.;
        self.finished = false;
        self.written_frames = self.ms_to_frames(ms);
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
        loop {
            let Some(slot) = self.free_slot() else { return };
            // 先把 pending 填满一块
            while self.pending.len() < BUFSZ / 2 && !self.finished {
                match self.next_samples() {
                    Some(raw) => {
                        let mut v = if (step - 1.).abs() > 0.001 {
                            self.resample(&raw, step)
                        } else {
                            self.phase = 0.;
                            raw
                        };
                        if (gain - 1.).abs() > 0.001 {
                            for s in v.iter_mut() {
                                *s = (*s as f32 * gain) as i16;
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
            let n = self.pending.len().min(BUFSZ / 2);
            let chunk: Vec<i16> = self.pending.drain(..n).collect();
            // SAFETY: 把 &[i16] 按字节重解释：元素是 16bit PCM，字节长度恰为 len*2；
            // 得到的 &[u8] 只用于下面这次 copy_from_slice，chunk 在此之前不会被释放。
            let bytes: &[u8] =
                unsafe { std::slice::from_raw_parts(chunk.as_ptr() as *const u8, chunk.len() * 2) };
            self.bufs[slot][..bytes.len()].copy_from_slice(bytes);
            self.hdrs[slot].dw_buffer_length = bytes.len() as u32;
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
            self.written_frames += (n / self.channels) as u64;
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
