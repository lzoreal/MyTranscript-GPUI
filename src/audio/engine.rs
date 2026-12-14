//! 播放引擎：命令通道、waveOut 输出线程与单场解码会话。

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

use super::*;
use super::source::{HttpSource, FileSource};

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

pub(crate) mod sys {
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


