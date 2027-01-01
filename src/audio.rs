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
mod eq;
mod source;
mod stretch;
mod wave;

pub use clock::PlayClock;
pub use engine::*;
pub use eq::EQ_NAMES;
pub use source::*;
pub use wave::bucket_secs as wave_bucket_secs;

use engine::sys;

/// 交给声卡的队列深度与单块大小：4×16KB ≈ 372ms 的可播储备。
///
/// 抗网络抖动主要靠 `PCM_AHEAD_SECS` 预先解码在内存里的 PCM（3.6s），而不是把声卡队列
/// 塞满 3.7s：设备队列浅，暂停时才能在已排队音频后面接一段 200ms 淡出再停（Folia
/// `playbackFade` 的同思路），否则暂停要等几秒或只能硬切爆音。
const NBUF: usize = 4;
const BUFSZ: usize = 16_384;
/// 内存里预解码的 PCM 时长（内容时间轴，按 1× 计）。
const PCM_AHEAD_SECS: f32 = 3.6;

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
    /// 预解码的原速 PCM（内容时间轴，交错 i16）与下一个输出帧在里面的分数帧位置。
    pending: Vec<i16>,
    phase: f64,
    /// 保音高变速（WSOLA）状态；1× 或关闭保音高时由线性重采样路径接管。
    wsola: stretch::Wsola,
    /// 输出端 3 段 EQ（按声道独立滤波链）。
    eq: eq::Eq,
    /// 波形峰值采集（每 50ms 一格），随解码进度增长。
    wave: wave::WaveBuf,
    /// 上次发布波形后又新落了几格（攒够 ≈1 秒再换 Arc）。
    wave_new: u32,
    /// 当前解码段的起点（毫秒）与该段累计已解码帧数：给实时识别抽头标内容时间。
    base_ms: u64,
    decoded_frames: u64,
    finished: bool,
    seekable: bool,
    packets: u64,
    /// 欠载次数（设备队列空了但没播完）：卡顿的量化指标
    gaps: u64,
    /// 上一轮是否处于「设备无货」状态，用来把一次连续静音算成一次欠载
    starved: bool,
    /// 起播/seek/恢复后的线性淡入（Folia `playbackFade` 思路）：剩余/总输出帧数。
    fade_left: usize,
    fade_total: usize,
    /// 暂停淡出：已收到暂停请求，正在把队列播完并提交最后 200ms 渐弱后停设备。
    pausing: bool,
    /// 淡出期间还允许提交给设备的输出帧数。
    pause_limit_frames: usize,
    pause_ramp_left: usize,
    pause_ramp_total: usize,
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
        proxy: &Proxy,
    ) -> crate::error::AppResult<Self> {
        let is_local = !url.contains("://");
        let (src, seekable): (Box<dyn MediaSource>, bool) = if is_local {
            let p = std::path::Path::new(url);
            let fs = FileSource::open(p).map_err(|e| format!("打不开媒体文件：{}", e))?;
            (Box::new(fs), true)
        } else {
            let hs = HttpSource::open(url, true, cache, proxy)
                .map_err(|e| format!("打不开音频：{}", e))?;
            let seekable = hs.seekable;
            (Box::new(hs), seekable)
        };
        let mss = MediaSourceStream::new(src, Default::default());
        let mut hint = Hint::new();
        // HLS 由 ffmpeg 统一转成连续 MP3 流，提示按 mp3 探格式而不是 .m3u8
        let ext = if is_hls_url(url) {
            "mp3".to_string()
        } else {
            url.rsplit('.').next().unwrap_or("mp3").to_lowercase()
        };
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
            phase: 0.,
            wsola: stretch::Wsola::new(),
            eq: eq::Eq::new(),
            wave: wave::WaveBuf::new(rate, channels),
            wave_new: 0,
            base_ms: 0,
            decoded_frames: 0,
            finished: false,
            seekable,
            packets: 0,
            gaps: 0,
            starved: false,
            fade_left: 0,
            fade_total: 0,
            pausing: false,
            pause_limit_frames: 0,
            pause_ramp_left: 0,
            pause_ramp_total: 0,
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

    fn is_pausing(&self) -> bool {
        self.pausing
    }

    /// 设备队列是否已全部播完（所有头回到 WHDR_DONE）。
    fn queue_empty(&self) -> bool {
        self.hdrs.iter().all(|h| h.dw_flags & sys::WHDR_DONE != 0)
    }

    /// 预解码还差多少输出帧能凑够 200ms 淡出（不够就淡出到现有结尾）。
    fn begin_pause_fade(&mut self, step: f64) {
        if self.pausing {
            return;
        }
        self.pausing = true;
        let ch = self.channels.max(1);
        let backlog = (self.pending.len() / ch).saturating_sub(self.phase as usize);
        let avail = (backlog as f64 / step.clamp(0.1, 8.)) as usize;
        let want = ((self.rate as f32) * FADE_SECS).round().max(1.) as usize;
        let frames = want.min(avail);
        self.pause_limit_frames = frames;
        self.pause_ramp_left = frames;
        self.pause_ramp_total = frames.max(1);
        // 淡入还没走完就该往下走：取消淡入 ramp，避免「先升后降」抵销
        self.fade_left = 0;
    }

    /// 淡出块已全部提交并播完：此刻才真正把设备停在 0 电平上。
    fn finish_pause(&mut self) {
        self.pause();
        self.pausing = false;
        self.pause_limit_frames = 0;
        self.pause_ramp_left = 0;
        self.pause_ramp_total = 0;
    }

    /// 淡出还没播完就收到恢复：继续播（已排队的渐弱块会很快放完，下一块按淡入接回）。
    fn cancel_pause(&mut self) {
        self.pausing = false;
        self.pause_limit_frames = 0;
        self.pause_ramp_left = 0;
        self.pause_ramp_total = 0;
        self.begin_fade();
    }

    fn resume_with_fade(&mut self) {
        self.resume();
        self.begin_fade();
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
        self.wsola.reset();
        self.eq.reset();
        self.base_ms = base;
        self.decoded_frames = 0;
        // 波形按内容帧位置写回对应格（向后 seek 覆盖，向前 seek 留空）
        self.wave.seek(base.saturating_mul(self.rate as u64) / 1000);
        self.wave_new = 0;
        self.finished = false;
        self.starved = false;
        self.pausing = false;
        self.pause_limit_frames = 0;
        self.pause_ramp_left = 0;
        self.pause_ramp_total = 0;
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

    /// 预解码缓存里还没被重采样消费掉的内容帧数。
    fn backlog_frames(&self) -> usize {
        let ch = self.channels.max(1);
        (self.pending.len() / ch).saturating_sub(self.phase as usize)
    }

    /// 开 tap 之前已预解码在 `pending` 里的音频，按内容时间原地灌进抽头。
    fn seed_tap(&mut self, shared: &Shared) {
        let ch = self.channels.max(1);
        let frames = self.pending.len() / ch;
        let skip = (self.phase as usize).min(frames);
        if skip >= frames {
            return;
        }
        let left = frames - skip;
        let end_ms = self.base_ms as f64 + self.decoded_frames as f64 * 1000.0 / self.rate as f64;
        let at_ms = (end_ms - left as f64 * 1000.0 / self.rate as f64).max(0.);
        let raw = self.pending[skip * ch..].to_vec();
        shared.tap_push(&raw, ch, self.rate, at_ms);
    }

    /// 解码一包并追加到 PCM 预解码缓存；顺带把原始采样送给实时字幕的 tap。
    /// 返回 false 表示流已经到结尾。
    fn append_decoded(&mut self, shared: &Shared) -> bool {
        match self.next_samples() {
            Some(raw) => {
                let frames = raw.len() / self.channels.max(1);
                let at_ms =
                    self.base_ms as f64 + self.decoded_frames as f64 * 1000.0 / self.rate as f64;
                self.decoded_frames += frames as u64;
                if shared.tap_on.load(Ordering::Relaxed) {
                    shared.tap_push(&raw, self.channels, self.rate, at_ms);
                }
                // 波形：按 50ms 一格攒峰值，攒够 20 格（≈1s）发一次新快照
                let n = self.wave.push(&raw);
                if n > 0 {
                    self.wave_new += n;
                    if self.wave_new >= 20 {
                        self.wave.flush_current();
                        self.wave_new = 0;
                        shared.publish_wave(self.wave.peaks.clone());
                    }
                }
                self.pending.extend_from_slice(&raw);
                true
            }
            None => {
                self.finished = true;
                // 流尾：把最后半格也吐出来
                self.wave.flush_current();
                shared.publish_wave(self.wave.peaks.clone());
                false
            }
        }
    }

    /// 把内存里的预解码 PCM 保持在 `PCM_AHEAD_SECS` 的储备（抗网络抖动靠它，不靠塞满声卡队列）。
    /// 实时识别开启且设置了提前量时，目标储备扩到「提前量 + 正常缓冲」，
    /// 但每次调用最多多解 2 秒，避免开播/拖动瞬间把音频线程堵住。
    fn decode_ahead(&mut self, shared: &Shared) {
        let mut secs = PCM_AHEAD_SECS;
        if shared.tap_on.load(Ordering::Relaxed) {
            let lead = shared.tap_lead_ms.load(Ordering::Relaxed) as f32 / 1000.;
            if lead > 0. {
                secs = secs.max(lead.clamp(0., 600.) + PCM_AHEAD_SECS);
            }
        }
        let target = (self.rate as f64 * secs as f64) as usize;
        let budget_frames = if secs > PCM_AHEAD_SECS + 0.1 {
            (self.rate as usize * 2).max(1) as u64
        } else {
            u64::MAX
        };
        let start_frames = self.decoded_frames;
        while self.backlog_frames() < target && !self.finished {
            if !self.append_decoded(shared) {
                break;
            }
            if self.decoded_frames.saturating_sub(start_frames) >= budget_frames {
                break;
            }
        }
    }

    /// 用线性插值把 PCM 缓存重采样出最多 `want_frames` 个输出帧（step = 倍速，1× 也走同一路径）。
    /// 倍速 ≠ 1 且开启「保音高」时改走 WSOLA（[`Self::produce_stretch`]）。
    fn produce_frames(&mut self, shared: &Shared, want_frames: usize, step: f64) -> Vec<i16> {
        let ch = self.channels.max(1);
        if shared.preserve.load(Ordering::Relaxed) && (step - 1.0).abs() > 0.005 {
            return self.produce_stretch(shared, want_frames, step);
        }
        // 从 WSOLA 切回线性：pending[0] 是上一合成帧的起点，而输出已经走到其后 hop 帧处，
        // 跳过这段重叠即可无缝接回。
        if self.wsola.is_active() {
            let skip = self.wsola.hop();
            self.wsola.reset();
            self.phase = skip as f64;
        }
        let mut out: Vec<i16> = Vec::with_capacity(want_frames * ch);
        while out.len() / ch < want_frames {
            loop {
                let n_frames = self.pending.len() / ch;
                if (self.phase as usize) + 1 < n_frames {
                    break;
                }
                if self.finished {
                    break;
                }
                if !self.append_decoded(shared) {
                    break;
                }
            }
            let n_frames = self.pending.len() / ch;
            if (self.phase as usize) + 1 >= n_frames {
                break;
            }
            let i = self.phase as usize;
            let frac = (self.phase - i as f64) as f32;
            for c in 0..ch {
                let a = self.pending[i * ch + c] as f32;
                let b = self.pending[(i + 1) * ch + c] as f32;
                out.push((a + (b - a) * frac) as i16);
            }
            self.phase += step;
        }
        // 消费过的前缀攒到一定量再整体搬走，避免逐帧 drain 的 O(n²) 拷贝
        let consumed = self.phase as usize;
        if consumed > 64 {
            let n_frames = self.pending.len() / ch;
            let cut = (consumed - 1).min(n_frames);
            if cut > 0 {
                self.pending.drain(..cut * ch);
                self.phase -= cut as f64;
            }
        }
        out
    }

    /// 保音高变速：WSOLA 流式产出；输入不够就继续解码，到流末尾把窗尾吐完。
    fn produce_stretch(&mut self, shared: &Shared, want_frames: usize, step: f64) -> Vec<i16> {
        let ch = self.channels.max(1);
        // 从线性路径切进 WSOLA：线性相位已消费的前缀先丢掉，WSOLA 从当前听到的位置起算
        if !self.wsola.is_active() && self.phase >= 1.0 {
            let skip = self.phase as usize;
            let n_frames = self.pending.len() / ch;
            let cut = skip.min(n_frames);
            self.pending.drain(..cut * ch);
            self.phase = 0.;
        }
        let mut out: Vec<i16> = Vec::with_capacity(want_frames * ch);
        loop {
            self.decode_ahead(shared);
            let finished = self.finished;
            let need = want_frames.saturating_sub(out.len() / ch);
            if need == 0 {
                break;
            }
            let got = self
                .wsola
                .produce(&mut self.pending, ch, self.rate, step, finished, need);
            let empty = got.is_empty();
            out.extend(got);
            if out.len() / ch >= want_frames {
                break;
            }
            if empty {
                if finished {
                    break;
                }
                // 再来一包（正常 decode_ahead 已补够；这里兜住极小包）
                if !self.append_decoded(shared) {
                    break;
                }
            }
        }
        out
    }

    fn fill(&mut self, shared: &Shared) {
        let gain = shared.volume.load(Ordering::Relaxed) as f32 / 1000.;
        let step = shared.speed.load(Ordering::Relaxed) as f64 / 1000.;
        if !self.pausing {
            self.decode_ahead(shared);
        }
        let ch = self.channels.max(1);
        loop {
            if self.pausing && self.pause_limit_frames == 0 {
                return;
            }
            let Some(slot) = self.free_slot() else { return };
            let max_frames = BUFSZ / 2 / ch;
            let want = if self.pausing {
                max_frames.min(self.pause_limit_frames)
            } else {
                max_frames
            };
            if want == 0 {
                return;
            }
            let mut v = self.produce_frames(shared, want, step);
            if v.is_empty() {
                return;
            }
            // 音效预设（3 段 EQ）：和音量/淡入同一层，改预设下一块立即生效
            let preset = shared.eq.load(Ordering::Relaxed);
            if preset != self.eq.preset() {
                self.eq.configure(preset, self.rate, ch);
            }
            if !self.eq.is_bypass() {
                self.eq.process(&mut v);
            }
            let frames = v.len() / ch;
            // 音量与淡入/淡出都做在「真正投递声卡」这一刻：改音量立即生效，
            // 4s 预解码缓存不会被旧的增益烘死。
            for f in 0..frames {
                let fade = if self.fade_left > 0 {
                    let t = 1. - self.fade_left as f32 / self.fade_total.max(1) as f32;
                    self.fade_left -= 1;
                    t.clamp(0., 1.)
                } else {
                    1.
                };
                let pause = if self.pausing && self.pause_ramp_total > 0 {
                    let m = self.pause_ramp_left as f32 / self.pause_ramp_total.max(1) as f32;
                    self.pause_ramp_left = self.pause_ramp_left.saturating_sub(1);
                    m.clamp(0., 1.)
                } else {
                    1.
                };
                let g = gain * fade * pause;
                if (g - 1.).abs() > 0.0005 {
                    for c in 0..ch {
                        let i = f * ch + c;
                        if let Some(s) = v.get_mut(i) {
                            *s = (*s as f32 * g) as i16;
                        }
                    }
                }
            }
            if self.pausing {
                self.pause_limit_frames = self.pause_limit_frames.saturating_sub(frames);
            }
            // SAFETY: v 是 i16 的连续数组，按字节重解释成 v.len()*2 字节的 &[u8]；
            // 这段切片只在本次拷入设备缓冲时使用，期间 v 不会被改动。
            let src = unsafe { std::slice::from_raw_parts(v.as_ptr() as *const u8, v.len() * 2) };
            self.bufs[slot][..v.len() * 2].copy_from_slice(src);
            self.hdrs[slot].dw_buffer_length = (v.len() * 2) as u32;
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
            self.clock.written(slot, frames as u64, step);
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
    use super::{Audio, clamp_seek};
    use std::sync::atomic::Ordering;

    /// 生成一段 2 秒 440Hz 立体声 WAV，供真实输出线程的启停/淡出验证。
    fn write_test_wav(path: &std::path::Path) {
        let rate = 44_100u32;
        // 8 秒素材：足够覆盖「起播 → 暂停淡出 → 恢复 → seek → 倍速暂停」整条链路
        let frames = rate * 8;
        let data_len = frames * 4;
        let mut buf = Vec::with_capacity(44 + data_len as usize);
        buf.extend_from_slice(b"RIFF");
        buf.extend_from_slice(&(36 + data_len).to_le_bytes());
        buf.extend_from_slice(b"WAVEfmt ");
        buf.extend_from_slice(&16u32.to_le_bytes());
        buf.extend_from_slice(&1u16.to_le_bytes());
        buf.extend_from_slice(&2u16.to_le_bytes());
        buf.extend_from_slice(&rate.to_le_bytes());
        buf.extend_from_slice(&(rate * 4).to_le_bytes());
        buf.extend_from_slice(&4u16.to_le_bytes());
        buf.extend_from_slice(&16u16.to_le_bytes());
        buf.extend_from_slice(b"data");
        buf.extend_from_slice(&data_len.to_le_bytes());
        for i in 0..frames {
            let t = i as f32 / rate as f32;
            let s = (t * 440. * std::f32::consts::TAU).sin() * 0.25;
            let v = (s * i16::MAX as f32) as i16;
            buf.extend_from_slice(&v.to_le_bytes());
            buf.extend_from_slice(&v.to_le_bytes());
        }
        std::fs::write(path, buf).unwrap();
    }

    #[test]
    fn pause_fades_out_then_resumes_and_seeks() {
        let dir = std::env::temp_dir();
        let path = dir.join(format!("myt-audio-fade-{}.wav", std::process::id()));
        write_test_wav(&path);
        let url = path.to_string_lossy().to_string();
        let a = Audio::new();
        a.play(&url, "fade-test", 8000);
        // 等待起播（无声卡环境会报错 → 跳过真实设备断言）
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(2);
        while a.shared.loading.load(Ordering::Relaxed) && std::time::Instant::now() < deadline {
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        if a.shared.err.lock().map(|e| e.is_some()).unwrap_or(true) {
            let _ = std::fs::remove_file(&path);
            eprintln!("跳过：本机无可用音频输出设备");
            return;
        }
        std::thread::sleep(std::time::Duration::from_millis(250));
        let p1 = a.shared.pos_ms.load(Ordering::Relaxed);
        assert!(p1 > 50, "起播后进度应前进，实际 {p1}ms");

        // 暂停：Folia 式 200ms 淡出 + 队列播完再停，应在 1s 内进入 paused
        a.pause();
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(1);
        while !a.shared.paused.load(Ordering::Relaxed) && std::time::Instant::now() < deadline {
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        assert!(
            a.shared.paused.load(Ordering::Relaxed),
            "暂停淡出后应进入 paused"
        );
        let p2 = a.shared.pos_ms.load(Ordering::Relaxed);
        assert!(p2 >= p1, "暂停期间进度不应倒退");

        // 恢复：淡入并继续前进
        a.resume();
        std::thread::sleep(std::time::Duration::from_millis(300));
        assert!(
            !a.shared.paused.load(Ordering::Relaxed),
            "恢复后应回到播放态"
        );
        let p3 = a.shared.pos_ms.load(Ordering::Relaxed);
        assert!(p3 > p2, "恢复后进度应继续前进：{p2} → {p3}");

        // seek 后继续播（清 pending、重置相位）
        a.seek(1200);
        std::thread::sleep(std::time::Duration::from_millis(300));
        let p4 = a.shared.pos_ms.load(Ordering::Relaxed);
        assert!(p4 >= 1150, "seek 到 1200ms 后位置应贴近目标，实际 {p4}");

        // 倍速 + 暂停淡出也走同一管线
        a.set_speed(1.5);
        std::thread::sleep(std::time::Duration::from_millis(150));
        a.pause();
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(1);
        while !a.shared.paused.load(Ordering::Relaxed) && std::time::Instant::now() < deadline {
            std::thread::sleep(std::time::Duration::from_millis(10));
        }
        assert!(
            a.shared.paused.load(Ordering::Relaxed),
            "倍速下暂停也应能淡出停住"
        );
        a.stop();
        let _ = std::fs::remove_file(&path);
    }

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
