//! 音源：HTTP Range 拉流与本地文件，都实现 symphonia 的 `MediaSource`。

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

