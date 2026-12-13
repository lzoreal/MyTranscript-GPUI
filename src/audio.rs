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

const CHUNK: u64 = 262_144;

/// 全局代理设置（设置页「CORS 代理 / 网络代理」那行写进来的）。
static PROXY: Mutex<Option<String>> = Mutex::new(None);

pub fn set_proxy(s: &str) {
    let v = s.trim();
    *PROXY.lock().unwrap() = if v.is_empty() {
        None
    } else {
        Some(v.to_string())
    };
}

fn agent() -> ureq::Agent {
    let mut b = ureq::AgentBuilder::new().timeout(Duration::from_secs(25));
    if let Some(p) = PROXY.lock().unwrap().clone() {
        if let Ok(px) = ureq::Proxy::new(&p) {
            b = b.proxy(px);
        }
    }
    b.build()
}

fn http_get(url: &str, range: Option<(u64, u64)>) -> io::Result<ureq::Response> {
    let req = agent().get(url);
    let req = match range {
        Some((a, b)) => req.set("Range", &format!("bytes={}-{}", a, b)),
        None => req,
    };
    req.call()
        .map_err(|e| io::Error::new(io::ErrorKind::Other, e.to_string()))
}

/// 以 HTTP Range 为后端的媒体源：读多少取多少，seek 只是改下一次请求的起点。
pub struct HttpSource {
    pub url: String,
    pub pos: u64,
    pub total: Option<u64>,
    buf: Vec<u8>,
    buf_at: u64,
    live: Option<Box<dyn Read + Send + Sync>>,
    pub seekable: bool,
}

impl HttpSource {
    pub fn open(url: &str, try_seek: bool) -> io::Result<Self> {
        let resp = http_get(url, if try_seek { Some((0, 0)) } else { None })?;
        let total = if try_seek {
            resp.header("Content-Range")
                .and_then(|v| v.rsplit('/').next().map(|s| s.to_string()))
                .and_then(|s| s.parse::<u64>().ok())
                .or_else(|| resp.header("Content-Length").and_then(|v| v.parse().ok()))
        } else {
            resp.header("Content-Length").and_then(|v| v.parse().ok())
        };
        let code = resp.status();
        let mut src = HttpSource {
            url: url.to_string(),
            pos: 0,
            total,
            buf: Vec::new(),
            buf_at: 0,
            live: None,
            seekable: try_seek && code == 206 && total.is_some(),
        };
        if !src.seekable {
            // 直播流/不支持 Range：保留连接顺序读
            src.live = Some(Box::new(resp.into_reader()));
        } else {
            // 预取第一块，省一次往返
            src.fill(0)?;
        }
        Ok(src)
    }

    fn fill(&mut self, at: u64) -> io::Result<()> {
        let end = at + CHUNK - 1;
        let resp = http_get(&self.url, Some((at, end)))?;
        if resp.status() != 206 {
            return Err(io::Error::new(
                io::ErrorKind::Other,
                format!("服务器不支持分段读取（HTTP {}）", resp.status()),
            ));
        }
        let mut body = Vec::new();
        resp.into_reader().read_to_end(&mut body)?;
        if body.is_empty() {
            return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "eof"));
        }
        self.buf = body;
        self.buf_at = at;
        Ok(())
    }
}

impl Read for HttpSource {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        if let Some(live) = self.live.as_mut() {
            let n = live.read(out)?;
            self.pos += n as u64;
            return Ok(n);
        }
        let end = self.buf_at + self.buf.len() as u64;
        if self.pos < self.buf_at || self.pos >= end {
            self.fill(self.pos)?;
        }
        let off = (self.pos - self.buf_at) as usize;
        let n = out.len().min(self.buf.len() - off);
        out[..n].copy_from_slice(&self.buf[off..off + n]);
        self.pos += n as u64;
        Ok(n)
    }
}

impl Seek for HttpSource {
    fn seek(&mut self, from: SeekFrom) -> io::Result<u64> {
        if !self.seekable {
            return Err(io::Error::new(io::ErrorKind::Other, "该流不支持拖动"));
        }
        let target = match from {
            SeekFrom::Start(v) => v as i64,
            SeekFrom::Current(v) => self.pos as i64 + v,
            SeekFrom::End(v) => self.total.unwrap_or(0) as i64 + v,
        };
        self.pos = target.max(0) as u64;
        Ok(self.pos)
    }
}

impl MediaSource for HttpSource {
    fn is_seekable(&self) -> bool {
        self.seekable
    }
    fn byte_len(&self) -> Option<u64> {
        self.total
    }
}

/// 本地文件音源：视频页要从同一个 mp4 里解音轨，真壳是 WebView 直接播，
/// gpui 这版没有 <video>，所以音轨走 symphonia 本地读、画面走 ffmpeg 抽帧。
pub struct FileSource {
    f: std::fs::File,
    len: u64,
}

impl FileSource {
    pub fn open(path: &std::path::Path) -> io::Result<Self> {
        let f = std::fs::File::open(path)?;
        let len = f.metadata()?.len();
        Ok(Self { f, len })
    }
}

impl MediaSource for FileSource {
    fn is_seekable(&self) -> bool {
        true
    }
    fn byte_len(&self) -> Option<u64> {
        Some(self.len)
    }
}

impl Read for FileSource {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        self.f.read(out)
    }
}

impl Seek for FileSource {
    fn seek(&mut self, from: SeekFrom) -> io::Result<u64> {
        self.f.seek(from)
    }
}

pub struct Shared {
    pub pos_ms: AtomicU64,
    pub len_ms: AtomicU64,
    pub playing: AtomicBool,
    pub paused: AtomicBool,
    pub loading: AtomicBool,
    pub volume: AtomicU32,
    /// 播放倍速，千分比（1000 = 1×）。
    pub speed: AtomicU32,
    pub err: Mutex<Option<String>>,
    pub title: Mutex<Option<String>>,
}

impl Shared {
    pub fn pos(&self) -> f64 {
        self.pos_ms.load(Ordering::Relaxed) as f64 / 1000.
    }
    pub fn len(&self) -> f64 {
        self.len_ms.load(Ordering::Relaxed) as f64 / 1000.
    }
    pub fn is_playing(&self) -> bool {
        self.playing.load(Ordering::Relaxed)
    }
    pub fn take_error(&self) -> Option<String> {
        self.err.lock().ok().and_then(|mut g| g.take())
    }
}

enum Cmd {
    Play {
        url: String,
        title: String,
        fallback_ms: u64,
    },
    Pause,
    Resume,
    Seek(u64),
    Stop,
    Volume(u32),
}

#[derive(Clone)]
pub struct Audio {
    pub shared: Arc<Shared>,
    tx: mpsc::Sender<Cmd>,
}

impl Audio {
    pub fn new() -> Self {
        let shared = Arc::new(Shared {
            pos_ms: AtomicU64::new(0),
            len_ms: AtomicU64::new(0),
            playing: AtomicBool::new(false),
            paused: AtomicBool::new(false),
            loading: AtomicBool::new(false),
            volume: AtomicU32::new(800),
            speed: AtomicU32::new(1000),
            err: Mutex::new(None),
            title: Mutex::new(None),
        });
        let (tx, rx) = mpsc::channel::<Cmd>();
        let s = shared.clone();
        thread::spawn(move || run(s, rx));
        Self { shared, tx }
    }

    pub fn play(&self, url: &str, title: &str, fallback_ms: u64) {
        self.shared.loading.store(true, Ordering::Relaxed);
        let _ = self.tx.send(Cmd::Play {
            url: url.to_string(),
            title: title.to_string(),
            fallback_ms,
        });
    }
    pub fn pause(&self) {
        let _ = self.tx.send(Cmd::Pause);
    }
    pub fn resume(&self) {
        let _ = self.tx.send(Cmd::Resume);
    }
    pub fn seek(&self, ms: u64) {
        let _ = self.tx.send(Cmd::Seek(ms));
    }
    pub fn stop(&self) {
        let _ = self.tx.send(Cmd::Stop);
    }
    /// 变速：解码线程按千分比做线性重采样，位置随输出帧走，所以进度也是真倍速。
    pub fn set_speed(&self, v: f32) {
        let pm = (v.clamp(0.5, 3.) * 1000.) as u32;
        self.shared.speed.store(pm, Ordering::Relaxed);
    }
    pub fn set_volume(&self, v: f32) {
        let _ = self.tx.send(Cmd::Volume((v.clamp(0., 1.) * 1000.) as u32));
    }
}

fn run(shared: Arc<Shared>, rx: mpsc::Receiver<Cmd>) {
    let mut cur: Option<Session> = None;
    loop {
        // 先消化命令
        while let Ok(cmd) = rx.try_recv() {
            match cmd {
                Cmd::Play {
                    url,
                    title,
                    fallback_ms,
                } => {
                    *shared.title.lock().unwrap() = Some(title);
                    shared.pos_ms.store(0, Ordering::Relaxed);
                    shared.len_ms.store(fallback_ms, Ordering::Relaxed);
                    shared.paused.store(false, Ordering::Relaxed);
                    shared.playing.store(false, Ordering::Relaxed);
                    drop(cur.take());
                    match Session::open(&url, fallback_ms) {
                        Ok(sess) => {
                            shared.len_ms.store(
                                if sess.len_ms > 0 {
                                    sess.len_ms
                                } else {
                                    fallback_ms
                                },
                                Ordering::Relaxed,
                            );
                            shared.playing.store(true, Ordering::Relaxed);
                            shared.loading.store(false, Ordering::Relaxed);
                            cur = Some(sess);
                        }
                        Err(e) => {
                            shared.loading.store(false, Ordering::Relaxed);
                            *shared.err.lock().unwrap() = Some(e);
                        }
                    }
                }
                Cmd::Pause => {
                    if let Some(s) = cur.as_mut() {
                        s.pause();
                        shared.paused.store(true, Ordering::Relaxed);
                    }
                }
                Cmd::Resume => {
                    if let Some(s) = cur.as_mut() {
                        s.resume();
                        shared.paused.store(false, Ordering::Relaxed);
                    }
                }
                Cmd::Seek(ms) => {
                    if let Some(s) = cur.as_mut() {
                        s.seek(ms);
                    }
                }
                Cmd::Stop => {
                    drop(cur.take());
                    shared.playing.store(false, Ordering::Relaxed);
                    shared.paused.store(false, Ordering::Relaxed);
                }
                Cmd::Volume(v) => {
                    shared.volume.store(v, Ordering::Relaxed);
                }
            }
        }

        if let Some(s) = cur.as_mut() {
            if !s.finished {
                s.fill(&shared);
                shared.pos_ms.store(s.position_ms(), Ordering::Relaxed);
            } else if s.ended() {
                shared.playing.store(false, Ordering::Relaxed);
                shared
                    .pos_ms
                    .store(shared.len_ms.load(Ordering::Relaxed), Ordering::Relaxed);
            }
        }
        thread::sleep(Duration::from_millis(15));
    }
}

// ---------------- waveOut ----------------

mod sys {
    use std::ffi::c_void;

    #[repr(C)]
    #[derive(Clone, Copy, Default)]
    pub struct WaveFormatEx {
        pub w_format_tag: u16,
        pub n_channels: u16,
        pub n_samples_per_sec: u32,
        pub n_avg_bytes_per_sec: u32,
        pub n_block_align: u16,
        pub w_bits_per_sample: u16,
        pub cb_size: u16,
    }

    #[repr(C)]
    #[derive(Clone, Copy)]
    pub struct WaveHdr {
        pub lp_data: *mut u8,
        pub dw_buffer_length: u32,
        pub dw_bytes_recorded: u32,
        pub dw_user: usize,
        pub dw_flags: u32,
        pub dw_loops: u32,
        pub lp_next: *mut WaveHdr,
        pub reserved: usize,
    }

    impl Default for WaveHdr {
        fn default() -> Self {
            WaveHdr {
                lp_data: std::ptr::null_mut(),
                dw_buffer_length: 0,
                dw_bytes_recorded: 0,
                dw_user: 0,
                dw_flags: 0,
                dw_loops: 0,
                lp_next: std::ptr::null_mut(),
                reserved: 0,
            }
        }
    }

    pub const WHDR_DONE: u32 = 0x0000_0001;
    pub const WAVE_MAPPER: usize = 0xFFFF_FFFF;
    pub const WAVE_FORMAT_PCM: u16 = 1;

    #[link(name = "winmm")]
    unsafe extern "system" {
        pub fn waveOutOpen(
            handle: *mut *mut c_void,
            device: usize,
            fmt: *const WaveFormatEx,
            callback: usize,
            instance: usize,
            flags: u32,
        ) -> u32;
        pub fn waveOutPrepareHeader(handle: *mut c_void, hdr: *mut WaveHdr, size: u32) -> u32;
        pub fn waveOutWrite(handle: *mut c_void, hdr: *mut WaveHdr, size: u32) -> u32;
        pub fn waveOutReset(handle: *mut c_void) -> u32;
        pub fn waveOutPause(handle: *mut c_void) -> u32;
        pub fn waveOutRestart(handle: *mut c_void) -> u32;
        pub fn waveOutClose(handle: *mut c_void) -> u32;
    }
}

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
        let mut fmt = sys::WaveFormatEx {
            w_format_tag: sys::WAVE_FORMAT_PCM,
            n_channels: channels as u16,
            n_samples_per_sec: rate,
            n_avg_bytes_per_sec: rate * channels as u32 * 2,
            n_block_align: (channels * 2) as u16,
            w_bits_per_sample: 16,
            cb_size: 0,
        };
        let mut handle: *mut std::ffi::c_void = std::ptr::null_mut();
        let rc = unsafe { sys::waveOutOpen(&mut handle, sys::WAVE_MAPPER, &mut fmt, 0, 0, 0) };
        if rc != 0 {
            return Err(format!("声卡打不开（waveOut 错误 {}）", rc));
        }
        let mut bufs: Vec<Vec<u8>> = (0..NBUF).map(|_| vec![0u8; BUFSZ]).collect();
        let mut hdrs = vec![sys::WaveHdr::default(); NBUF];
        for i in 0..NBUF {
            hdrs[i].lp_data = bufs[i].as_mut_ptr();
            hdrs[i].dw_buffer_length = BUFSZ as u32;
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
        unsafe {
            sys::waveOutPause(self.out);
        }
    }
    fn resume(&self) {
        unsafe {
            sys::waveOutRestart(self.out);
        }
    }

    fn seek(&mut self, ms: u64) {
        if !self.seekable {
            return;
        }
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
        let _ = self.decoder.reset();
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
            let bytes: &[u8] =
                unsafe { std::slice::from_raw_parts(chunk.as_ptr() as *const u8, chunk.len() * 2) };
            self.bufs[slot][..bytes.len()].copy_from_slice(bytes);
            self.hdrs[slot].dw_buffer_length = bytes.len() as u32;
            self.hdrs[slot].dw_flags &= !sys::WHDR_DONE;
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
        unsafe {
            sys::waveOutReset(self.out);
            sys::waveOutClose(self.out);
        }
    }
}
