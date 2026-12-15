//! 音源：HTTP Range 拉流与本地文件，都实现 symphonia 的 `MediaSource`。

use std::collections::VecDeque;
use std::sync::Condvar;

use super::*;

/// 首块小一点：开播前那次请求还得先绕完广告重定向链，块越大等得越久。
const FIRST: u64 = 262_144;
/// 单次 Range 请求的字节数。实测这类播客直链是「先绕 4–5 跳广告跟踪域、每跳都有秒级
/// 延迟」的结构，一次请求的固定开销远大于传输时间，所以后续预取块要开大：1MB ≈ 192kbps
/// 的 42s 音频，一次请求能撑住半分钟以上。
const CHUNK: u64 = 1_048_576;
/// 预取窗口上限：约 5 分钟 192kbps 音频，足够盖住一次慢请求。
const AHEAD: usize = 8 << 20;
/// 已消费这么多就回收缓冲前缀，别让内存一路涨到整集。
const KEEP: usize = 1 << 20;

/// 全局代理设置（设置页「CORS 代理 / 网络代理」那行写进来的）。
static PROXY: Mutex<Option<String>> = Mutex::new(None);

pub fn set_proxy(s: &str) {
    let v = s.trim();
    let next = if v.is_empty() {
        None
    } else {
        Some(v.to_string())
    };
    // 中毒只说明别的线程崩过，设置本身照写，不要把 UI 线程也带走
    match PROXY.lock() {
        Ok(mut slot) => *slot = next,
        Err(poisoned) => *poisoned.into_inner() = next,
    }
}

fn agent() -> ureq::Agent {
    let mut b = ureq::AgentBuilder::new()
        // 播客直链经常套「广告跟踪 → RSS 代理 → CDN」好几跳（实测有个订阅是 5 跳，
        // ureq 默认只跟 5 次，正好卡在最后一跳报 Too Many Redirects）
        .redirects(10)
        .timeout_connect(Duration::from_secs(15))
        // 1MB 的块在慢链路上要十几秒，读超时给宽一点；整次请求再兜个 45s
        .timeout_read(Duration::from_secs(30))
        .timeout(Duration::from_secs(45));
    if let Some(p) = PROXY.lock().map(|g| g.clone()).unwrap_or_default()
        && let Ok(px) = ureq::Proxy::new(&p)
    {
        b = b.proxy(px);
    }
    b.build()
}

/// 从 `Content-Range: bytes 0-1048575/72755350` 里取文件总长。
fn total_of(resp: &ureq::Response) -> Option<u64> {
    resp.header("Content-Range")
        .and_then(|v| v.rsplit('/').next().map(|s| s.to_string()))
        .and_then(|s| s.parse::<u64>().ok())
        .or_else(|| resp.header("Content-Length").and_then(|v| v.parse().ok()))
}

/// 从 `at` 起取一块（复用同一个 `Agent`：连接池 + 代理设置都省了重复握手）。
fn http_range(agent: &ureq::Agent, url: &str, at: u64, end: u64) -> io::Result<Vec<u8>> {
    let resp = agent
        .get(url)
        .set("Range", &format!("bytes={}-{}", at, end))
        .call()
        .map_err(|e| io::Error::other(e.to_string()))?;
    if resp.status() != 206 {
        return Err(io::Error::other(format!(
            "服务器不支持分段读取（HTTP {}）",
            resp.status()
        )));
    }
    let mut body = Vec::with_capacity((end - at + 1) as usize);
    resp.into_reader().read_to_end(&mut body)?;
    Ok(body)
}

/// 后台预取：把「顺序下载」从音频投喂线程里挪出来。
///
/// 为什么必须挪：以前 `read()` 在线程里同步发 Range 请求，网络一抖（DNS、重定向链、
/// CDN 抖动）整条投喂链就停住，缓冲一空就是可听的卡顿+爆音。现在投喂线程只读内存，
/// 网络由这条线程提前拉到 `AHEAD` 字节。
struct Prefetch {
    m: Mutex<PreBuf>,
    cv: Condvar,
    url: String,
    stop: AtomicBool,
}

struct PreBuf {
    /// `data` 第一个字节在文件里的绝对偏移
    start: u64,
    data: VecDeque<u8>,
    eof: bool,
    err: Option<String>,
    /// 每 seek 一次 +1：拉流线程发现换代就丢掉手头这块、从新起点重来
    epoch: u64,
}

impl Prefetch {
    fn lock(&self) -> std::sync::MutexGuard<'_, PreBuf> {
        match self.m.lock() {
            Ok(g) => g,
            // 拉流线程崩过只影响它自己那点进度，缓冲照用
            Err(poisoned) => poisoned.into_inner(),
        }
    }

    fn end(&self) -> u64 {
        let m = self.lock();
        m.start + m.data.len() as u64
    }

    /// 拉流线程主体。`next` 由缓冲尾部推出来，所以 seek 之后自然接上。
    fn pump(self: Arc<Self>) {
        // 一条线程一个 Agent：连接池、代理设置都在这里复用
        let agent = agent();
        let mut epoch = self.lock().epoch;
        loop {
            if self.stop.load(Ordering::Relaxed) {
                return;
            }
            let (cur_epoch, room) = {
                let m = self.lock();
                (m.epoch, m.data.len() < AHEAD)
            };
            if cur_epoch != epoch {
                epoch = cur_epoch;
                continue;
            }
            if !room {
                // 缓冲满了：等消费（read 里回收后会 notify）
                let m = self.lock();
                let _ = self.cv.wait_timeout(m, Duration::from_millis(300));
                continue;
            }
            let at = self.end();
            match http_range(&agent, &self.url, at, at + CHUNK - 1) {
                Ok(body) => {
                    let short = body.len() < CHUNK as usize;
                    let mut m = self.lock();
                    if m.epoch != epoch {
                        // 期间用户拖了进度：这块是旧位置的，丢掉
                        continue;
                    }
                    if body.is_empty() {
                        m.eof = true;
                        self.cv.notify_all();
                        return;
                    }
                    m.data.extend(body);
                    if short {
                        m.eof = true;
                    }
                    self.cv.notify_all();
                    if short {
                        return;
                    }
                }
                Err(e) => {
                    let mut m = self.lock();
                    if m.epoch != epoch {
                        continue;
                    }
                    m.err = Some(e.to_string());
                    self.cv.notify_all();
                    return;
                }
            }
        }
    }
}

/// 以 HTTP Range 为后端的媒体源：读多少取多少，seek 只是改预取的起点。
pub struct HttpSource {
    pub url: String,
    pub pos: u64,
    pub total: Option<u64>,
    live: Option<Box<dyn Read + Send + Sync>>,
    pre: Option<Arc<Prefetch>>,
    pub seekable: bool,
}

impl HttpSource {
    pub fn open(url: &str, try_seek: bool) -> io::Result<Self> {
        // 一次请求同时干三件事：试 Range、拿总长、拿首块。
        // 以前先发 `bytes=0-0` 再发首块，等于把这串广告重定向域走两遍（实测单趟 6–14s）。
        let agent = agent();
        let req = if try_seek {
            agent
                .get(url)
                .set("Range", &format!("bytes=0-{}", FIRST - 1))
        } else {
            agent.get(url)
        };
        let resp = req.call().map_err(|e| io::Error::other(e.to_string()))?;
        let code = resp.status();
        // 重定向链的终点：后续 Range 请求直接打它，省掉每块几秒的跳转开销
        let effective = resp.get_url().to_string();
        let total = total_of(&resp);
        let mut src = HttpSource {
            url: url.to_string(),
            pos: 0,
            total,
            live: None,
            pre: None,
            seekable: try_seek && code == 206 && total.is_some(),
        };
        if !src.seekable {
            // 直播流/不支持 Range：保留连接顺序读
            src.live = Some(Box::new(resp.into_reader()));
            return Ok(src);
        }
        let mut first = Vec::with_capacity(CHUNK as usize);
        resp.into_reader().read_to_end(&mut first)?;
        if first.is_empty() {
            return Err(io::Error::new(io::ErrorKind::UnexpectedEof, "eof"));
        }
        crate::log_debug!(
            "audio",
            "拉流：{} → {}，总长 {:?}，首块 {}B",
            short_url(url),
            short_url(&effective),
            total,
            first.len()
        );
        let pre = Arc::new(Prefetch {
            m: Mutex::new(PreBuf {
                start: 0,
                data: VecDeque::from(first),
                eof: false,
                err: None,
                epoch: 0,
            }),
            cv: Condvar::new(),
            url: effective,
            stop: AtomicBool::new(false),
        });
        let pump = pre.clone();
        crate::task::spawn("audio-prefetch", move || pump.pump());
        src.pre = Some(pre);
        Ok(src)
    }
}

/// 日志里只留 host + 末段，把几百字符的签名串省掉。
fn short_url(u: &str) -> String {
    let host = u.split("://").nth(1).unwrap_or(u);
    let host = host.split('/').next().unwrap_or(host);
    let tail = u.rsplit('/').next().unwrap_or("");
    format!("{host}/…{}", tail.chars().take(24).collect::<String>())
}

impl Read for HttpSource {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        if let Some(live) = self.live.as_mut() {
            let n = live.read(out)?;
            self.pos += n as u64;
            return Ok(n);
        }
        let Some(pre) = self.pre.clone() else {
            return Ok(0);
        };
        loop {
            let mut m = pre.lock();
            let lo = m.start;
            let hi = m.start + m.data.len() as u64;
            if self.pos < lo {
                // 位置落后于缓冲（不该发生）：直接换代重取，别读错字节
                m.data.clear();
                m.start = self.pos;
                m.eof = false;
                m.err = None;
                m.epoch += 1;
                pre.cv.notify_all();
                continue;
            }
            if self.pos < hi {
                let off = (self.pos - lo) as usize;
                let (a, b) = m.data.as_slices();
                let n = out.len().min(hi as usize - self.pos as usize);
                if off < a.len() {
                    let k = n.min(a.len() - off);
                    out[..k].copy_from_slice(&a[off..off + k]);
                    if k < n {
                        out[k..n].copy_from_slice(&b[..n - k]);
                    }
                } else {
                    let o = off - a.len();
                    out[..n].copy_from_slice(&b[o..o + n]);
                }
                self.pos += n as u64;
                // 回收已经听过的前缀，给预取腾地方
                if self.pos - m.start >= KEEP as u64 {
                    let drop_n = (self.pos - m.start) as usize;
                    m.data.drain(..drop_n);
                    m.start = self.pos;
                    pre.cv.notify_all();
                }
                return Ok(n);
            }
            if let Some(e) = m.err.clone() {
                return Err(io::Error::other(e));
            }
            if m.eof {
                return Ok(0);
            }
            // 没货：等预取线程（超时再看一眼停止标志）
            let _ = pre.cv.wait_timeout(m, Duration::from_millis(200));
            if pre.stop.load(Ordering::Relaxed) {
                return Err(io::Error::new(io::ErrorKind::Interrupted, "已停止"));
            }
        }
    }
}

impl Seek for HttpSource {
    fn seek(&mut self, from: SeekFrom) -> io::Result<u64> {
        if !self.seekable {
            return Err(io::Error::other("该流不支持拖动"));
        }
        let target = match from {
            SeekFrom::Start(v) => v as i64,
            SeekFrom::Current(v) => self.pos as i64 + v,
            SeekFrom::End(v) => self.total.unwrap_or(0) as i64 + v,
        };
        self.pos = target.max(0) as u64;
        if let Some(pre) = self.pre.clone() {
            let mut m = pre.lock();
            m.data.clear();
            m.start = self.pos;
            m.eof = false;
            m.err = None;
            m.epoch += 1;
            pre.cv.notify_all();
        }
        Ok(self.pos)
    }
}

impl Drop for HttpSource {
    fn drop(&mut self) {
        if let Some(pre) = self.pre.take() {
            pre.stop.store(true, Ordering::Relaxed);
            pre.cv.notify_all();
        }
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
