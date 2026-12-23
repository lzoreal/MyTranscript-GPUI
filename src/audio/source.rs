//! 音源：HTTP Range 拉流与本地文件，都实现 symphonia 的 `MediaSource`。

use std::collections::VecDeque;
use std::sync::Condvar;

use super::*;

/// 首块小一点：开播前那次请求还得先绕完广告重定向链，块越大等得越久。
/// 96KB ≈ 192kbps 的 4s 音频，够解码器起播、够探格式（实测 ID3 头 23KB），
/// 又不至于让「点了没声」多等几秒；后续靠一条长连接连续续上，不留空档。
const FIRST: u64 = 98_304;
/// 预取窗口上限：约 5 分钟 192kbps 音频，足够盖住一次慢请求。
const AHEAD: usize = 8 << 20;
/// 已消费这么多就回收缓冲前缀，别让内存一路涨到整集。
const KEEP: usize = 1 << 20;

/// 代理设置句柄：由 `Audio` 实例创建并共享给预取/UrlCache/FeedService/Art，
/// 不再使用模块级 `static PROXY`（测试可独立构造多套互不干扰的设置）。
pub type Proxy = Arc<Mutex<Option<String>>>;

pub fn new_proxy() -> Proxy {
    Arc::new(Mutex::new(None))
}

pub fn set_proxy(proxy: &Proxy, s: &str) {
    let v = s.trim();
    let next = if v.is_empty() {
        None
    } else {
        Some(v.to_string())
    };
    // 中毒只说明别的线程崩过，设置本身照写，不要把 UI 线程也带走
    match proxy.lock() {
        Ok(mut slot) => *slot = next,
        Err(poisoned) => *poisoned.into_inner() = next,
    }
}

/// 当前代理设置原文（空串 = 未设置；普通代理地址；或含 `{url}` 的 CORS 模板）。
pub fn proxy_setting(proxy: &Proxy) -> String {
    proxy
        .lock()
        .map(|g| g.clone())
        .unwrap_or_default()
        .unwrap_or_default()
}

/// 把「CORS 代理模板」（含 `{url}` 占位）里的目标地址做 percent-encode 并替换；
/// 不是模板时返回 `None`（调用方按直连/普通代理处理）。
pub fn cors_proxy_url(proxy: &str, target: &str) -> Option<String> {
    let proxy = proxy.trim();
    if !proxy.contains("{url}") || target.is_empty() {
        return None;
    }
    let mut enc = String::with_capacity(target.len() * 2);
    for b in target.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                enc.push(b as char);
            }
            _ => enc.push_str(&format!("%{b:02X}")),
        }
    }
    Some(proxy.replace("{url}", &enc))
}

fn agent(proxy: &Proxy) -> ureq::Agent {
    let mut b = ureq::AgentBuilder::new()
        // 播客直链经常套「广告跟踪 → RSS 代理 → CDN」好几跳（实测有个订阅是 5 跳，
        // ureq 默认只跟 5 次，正好卡在最后一跳报 Too Many Redirects）
        .redirects(10)
        .timeout_connect(Duration::from_secs(15))
        // 1MB 的块在慢链路上要十几秒，读超时给宽一点；整次请求再兜个 45s
        .timeout_read(Duration::from_secs(30))
        .timeout(Duration::from_secs(45));
    if let Some(p) = proxy.lock().map(|g| g.clone()).unwrap_or_default()
        && let Ok(px) = ureq::Proxy::new(&p)
    {
        b = b.proxy(px);
    }
    b.build()
}

/// 从 `Content-Range: bytes 0-1048575/72755350` 里取文件总长。
fn with_host_headers(req: ureq::Request, url: &str) -> ureq::Request {
    if url.contains("cooltv.top") {
        req.set(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
        )
        .set("Referer", "https://cooltv.top/")
        .set("Origin", "https://cooltv.top")
    } else {
        req
    }
}

fn total_of(resp: &ureq::Response) -> Option<u64> {
    resp.header("Content-Range")
        .and_then(|v| v.rsplit('/').next().map(|s| s.to_string()))
        .and_then(|s| s.parse::<u64>().ok())
        .or_else(|| resp.header("Content-Length").and_then(|v| v.parse().ok()))
}

/// 从一个原始地址到「重定向链终点」的映射缓存。
///
/// 为什么值得一张表：这些播客直链是 `pdst.fm → pscr.fm → prfx.byspotify → tracking.swap.fm
/// → castfire → cloudfront` 这样的多跳广告链，实测**每一跳都要 1–3 秒**，整条走完
/// 6–23 秒。用户点一集要干等十几秒才出声，暂停/继续、切回来听第二遍还得再走一遍。
/// 终点地址（cloudfront 签名 URL）本身能用很久，缓存起来直接从终点拉。
///
/// 签名 URL 会过期，所以每项带时间戳按 `TTL` 失效；命中过期/被拒（403）就清掉重走原链。
type WarmFirst = (String, Vec<u8>, Option<u64>, std::time::Instant);

pub struct UrlCache {
    m: Mutex<std::collections::HashMap<String, (String, std::time::Instant)>>,
    /// 预热好的「原地址 → 重定向终点 + 首块字节 + 总长」：下一集起播不用再等重定向和首包。
    first: Mutex<std::collections::HashMap<String, WarmFirst>>,
    path: std::path::PathBuf,
    proxy: Proxy,
}

/// 预热过的首块能用 20 分钟（签名 URL 通常至少 2 小时有效）。
const FIRST_TTL: Duration = Duration::from_secs(20 * 60);
const FIRST_CAP: usize = 16;

/// 签名直链的有效期给 2 小时：太长会在签名过期后白等一次超时，太短又失去意义。
const TTL: Duration = Duration::from_secs(2 * 60 * 60);

impl UrlCache {
    /// 从存档目录读回上次的映射（坏档/没权限就当空表，绝不挡住播放）。
    pub fn load(proxy: Proxy) -> Self {
        let path = crate::store::dir().join("cache").join("urls.json");
        let mut m = std::collections::HashMap::new();
        if let Ok(text) = std::fs::read_to_string(&path)
            && let Ok(v) = serde_json::from_str::<serde_json::Value>(&text)
            && let Some(obj) = v.as_object()
        {
            let now = std::time::Instant::now();
            for (k, val) in obj {
                let Some(to) = val.get("to").and_then(|s| s.as_str()) else {
                    continue;
                };
                let age = val.get("age").and_then(|n| n.as_u64()).unwrap_or(u64::MAX);
                let age = Duration::from_secs(age);
                if age >= TTL {
                    continue;
                }
                // 读回来时把已过的时间扣掉：重启之后 TTL 仍然是从首次解析起算
                if let Some(at) = now.checked_sub(age) {
                    m.insert(k.clone(), (to.to_string(), at));
                }
            }
        }
        Self {
            m: Mutex::new(m),
            first: Mutex::new(std::collections::HashMap::new()),
            path,
            proxy,
        }
    }

    /// 预热时先看有没有现成的；有就跳过网络。
    pub fn has_first(&self, url: &str) -> bool {
        let Ok(g) = self.first.lock() else {
            return false;
        };
        matches!(g.get(url), Some((_, _, _, at)) if at.elapsed() < FIRST_TTL)
    }

    pub fn get_first(&self, url: &str) -> Option<(String, Vec<u8>, Option<u64>)> {
        let mut g = self.first.lock().ok()?;
        match g.get(url) {
            Some((to, bytes, total, at)) if at.elapsed() < FIRST_TTL => {
                Some((to.clone(), bytes.clone(), *total))
            }
            Some(_) => {
                g.remove(url);
                None
            }
            None => None,
        }
    }

    pub fn put_first(&self, url: &str, to: &str, bytes: Vec<u8>, total: Option<u64>) {
        let Ok(mut g) = self.first.lock() else {
            return;
        };
        g.insert(
            url.to_string(),
            (to.to_string(), bytes, total, std::time::Instant::now()),
        );
        while g.len() > FIRST_CAP {
            let oldest = g
                .iter()
                .min_by_key(|(_, (_, _, _, at))| *at)
                .map(|(k, _)| k.clone());
            match oldest {
                Some(k) => {
                    g.remove(&k);
                }
                None => break,
            }
        }
    }

    /// 后台预热：只拉首块（带 Range），拿到终点地址与总长写进缓存。
    pub fn warm(self: &Arc<Self>, url: &str) {
        if url.is_empty() || !url.contains("://") || self.has_first(url) {
            return;
        }
        let cache = self.clone();
        let url = url.to_string();
        let proxy = self.proxy.clone();
        crate::task::spawn("audio-warm", move || {
            let agent = agent(&proxy);
            let range = format!("bytes=0-{}", FIRST - 1);
            let Ok(resp) = with_host_headers(agent.get(&url), &url)
                .set("Range", &range)
                .call()
            else {
                return;
            };
            if resp.status() != 206 {
                return;
            }
            let total = total_of(&resp);
            let effective = resp.get_url().to_string();
            let mut first = Vec::with_capacity(FIRST as usize);
            let mut rd = resp.into_reader().take(FIRST);
            if rd.read_to_end(&mut first).is_ok() && !first.is_empty() {
                cache.put_first(&url, &effective, first, total);
                cache.put(&url, &effective);
                crate::log_debug!("audio", "预热完成：{}", short_url(&url));
            }
        });
    }

    fn get(&self, url: &str) -> Option<String> {
        let mut g = self.m.lock().ok()?;
        match g.get(url) {
            Some((to, at)) if at.elapsed() < TTL => Some(to.clone()),
            Some(_) => {
                g.remove(url);
                None
            }
            None => None,
        }
    }

    fn put(&self, from: &str, to: &str) {
        if from == to || to.is_empty() {
            return;
        }
        let Ok(mut g) = self.m.lock() else { return };
        g.insert(
            from.to_string(),
            (to.to_string(), std::time::Instant::now()),
        );
        // 落盘给下次启动用；写成「原始地址 → 终点 + 已存秒数」的扁平表
        let mut obj = serde_json::Map::new();
        for (k, (v, at)) in g.iter() {
            obj.insert(
                k.clone(),
                serde_json::json!({ "to": v, "age": at.elapsed().as_secs() }),
            );
        }
        if let Some(dir) = self.path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        if let Ok(text) = serde_json::to_string(&serde_json::Value::Object(obj)) {
            let _ = std::fs::write(&self.path, text);
        }
    }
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
    proxy: Proxy,
}

/// 同一个预取源最多同时保留几条拉流线程：一次 seek 换代只会把旧线程标记为过期，
/// 它可能还卡在阻塞读里；不限并发时连续拖动会一路新建线程/连接。
const MAX_FETCH: usize = 2;

struct PreBuf {
    /// `data` 第一个字节在文件里的绝对偏移
    start: u64,
    data: VecDeque<u8>,
    eof: bool,
    err: Option<String>,
    /// 每 seek 一次 +1：拉流线程发现换代就丢掉手头这块、从新起点重来
    epoch: u64,
    /// 正在为哪些代跑着拉流线程（长度不超过 `MAX_FETCH`）
    running: Vec<u64>,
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

    /// 控制器：为「最新一代」支一条拉流线程，但并发线程数封顶 `MAX_FETCH`。
    ///
    /// 以前每次 seek 换代都无条件新开线程，旧的阻塞读最长要挂 30–45s；连续拖动会攒出
    /// 一串线程和连接。现在最多同时两条：最新一代优先拿空位，旧线程退出后立刻补位。
    fn pump(self: Arc<Self>) {
        loop {
            if self.stop.load(Ordering::Relaxed) {
                return;
            }
            let spawn = {
                let mut m = self.lock();
                let cur = m.epoch;
                let need = !m.running.contains(&cur)
                    && m.running.len() < MAX_FETCH
                    && !m.eof
                    && m.err.is_none();
                if need {
                    m.running.push(cur);
                    Some(cur)
                } else {
                    None
                }
            };
            if let Some(era) = spawn {
                let me = self.clone();
                let ok = crate::task::spawn("audio-fetch", move || {
                    me.fetch(era);
                    let mut m = me.lock();
                    m.running.retain(|&x| x != era);
                    me.cv.notify_all();
                });
                if !ok {
                    let mut m = self.lock();
                    m.running.retain(|&x| x != era);
                    if m.err.is_none() {
                        m.err = Some("起后台拉流线程失败".into());
                    }
                    drop(m);
                    self.cv.notify_all();
                }
            }
            // 等「消费了 / 换代了 / 某条拉流线程退出了」；300ms 兜底
            let m = self.lock();
            let _ = self.cv.wait_timeout(m, Duration::from_millis(300));
        }
    }

    /// 某一代的拉流线程：一条**开放式 Range 连接**边下边塞，换代/停止就让位。
    ///
    /// 为什么不是「一块一个请求」：实测这台机器到该 CDN 单块 1MB 要 7–13 秒，其中
    /// 每块都要重新握手 + 1–2 秒 TTFB；按 42s 一块算，一次 TTFB 就够把 3.7s 的
    /// 设备缓冲播空 —— 听感就是「开播几秒后必卡一下」。改成 `bytes=N-` 一条长连接
    /// 连续读，吞吐就是这条连接的真实速度，缓冲满了就不读（TCP 背压），不浪费流量。
    fn fetch(&self, era: u64) {
        // 一条线程一个 Agent：连接池、代理设置都在这里复用
        let agent = agent(&self.proxy);
        loop {
            if self.stop.load(Ordering::Relaxed) {
                return;
            }
            {
                let m = self.lock();
                if m.epoch != era {
                    return;
                }
                if m.eof || m.err.is_some() {
                    return;
                }
            }
            let at = self.end();
            let t0 = std::time::Instant::now();
            let resp = with_host_headers(agent.get(&self.url), &self.url)
                .set("Range", &format!("bytes={at}-"))
                .call();
            let resp = match resp {
                Ok(r) if r.status() == 206 => r,
                Ok(r) => {
                    let mut m = self.lock();
                    if m.epoch == era {
                        m.err = Some(format!("服务器不支持分段读取（HTTP {}）", r.status()));
                        self.cv.notify_all();
                    }
                    return;
                }
                Err(e) => {
                    let mut m = self.lock();
                    if m.epoch == era {
                        m.err = Some(e.to_string());
                        self.cv.notify_all();
                    }
                    return;
                }
            };
            crate::log_debug!(
                "audio",
                "取流从 {at}B 起（TTFB {}ms）",
                t0.elapsed().as_millis()
            );
            // 边下边塞：缓冲满就停下等消费（不读 = 不发新请求，靠 TCP 背压）
            let mut rd = resp.into_reader();
            let mut buf = vec![0u8; 16 * 1024];
            loop {
                if self.stop.load(Ordering::Relaxed) {
                    return;
                }
                // 等腾出空间
                loop {
                    let m = self.lock();
                    if m.epoch != era {
                        return;
                    }
                    if m.data.len() < AHEAD {
                        break;
                    }
                    let _ = self.cv.wait_timeout(m, Duration::from_millis(200));
                }
                let n = match rd.read(&mut buf) {
                    Ok(0) => {
                        let mut m = self.lock();
                        if m.epoch == era {
                            m.eof = true;
                            self.cv.notify_all();
                        }
                        return;
                    }
                    Ok(n) => n,
                    Err(e) => {
                        // 连接断了（超时/重置）：这一代重开一条，从已缓冲的尾部接上
                        crate::log_warn!("audio", "拉流中断（{e}），重连一次");
                        break;
                    }
                };
                let mut m = self.lock();
                if m.epoch != era {
                    return;
                }
                m.data.extend(buf[..n].iter().copied());
                self.cv.notify_all();
            }
        }
    }
}

/// HLS（m3u8）直播流地址判断：只看路径/查询里的扩展名，避免把普通直链误判。
pub fn is_hls_url(url: &str) -> bool {
    let low = url.to_ascii_lowercase();
    let path = low.split(['?', '#']).next().unwrap_or("");
    path.ends_with(".m3u8") || low.contains(".m3u8?") || low.contains("format=m3u8")
}

/// 让本机 ffmpeg 把 HLS 直播解成一条连续的 MP3 流交给 symphonia。
/// symphonia 0.5 不带 MPEG-TS 解复用，桌面端视频/裁剪本来就依赖同一个 ffmpeg；
/// 这里复用同一条「显式平台能力」，没有 ffmpeg 时给出可读错误而不是静默失败。
struct FfmpegLive {
    child: std::process::Child,
    out: std::process::ChildStdout,
}

impl Read for FfmpegLive {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        self.out.read(buf)
    }
}

impl Drop for FfmpegLive {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

/// 拼出把 HLS 地址转成流式 MP3 的 ffmpeg 参数（纯函数便于单测）。
fn hls_ffmpeg_args(url: &str) -> Vec<String> {
    let mut args: Vec<String> = vec![
        "-hide_banner",
        "-loglevel",
        "error",
        "-nostdin",
        "-reconnect",
        "1",
        "-reconnect_streamed",
        "1",
        "-reconnect_delay_max",
        "5",
        "-user_agent",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
    ]
    .into_iter()
    .map(String::from)
    .collect();
    if url.contains("cooltv.top") {
        args.push("-referer".into());
        args.push("https://cooltv.top/".into());
    }
    args.extend(
        [
            "-i", url, "-vn", "-sn", "-dn", "-ac", "2", "-ar", "44100", "-f", "mp3", "-b:a",
            "192k", "pipe:1",
        ]
        .into_iter()
        .map(String::from),
    );
    args
}

fn spawn_hls_live(url: &str) -> io::Result<Box<dyn Read + Send + Sync>> {
    let ff = crate::video::ffmpeg_path().ok_or_else(|| {
        io::Error::new(io::ErrorKind::NotFound, "播放 HLS 电台需要本机安装 ffmpeg")
    })?;
    let mut cmd = std::process::Command::new(ff);
    cmd.args(hls_ffmpeg_args(url))
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::null());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        // 不弹 ffmpeg 控制台窗口（和 video.rs 的抽帧进程一致）
        cmd.creation_flags(0x0800_0000);
    }
    let mut child = cmd.spawn()?;
    let out = child
        .stdout
        .take()
        .ok_or_else(|| io::Error::other("ffmpeg 没有输出管道"))?;
    Ok(Box::new(FfmpegLive { child, out }))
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
    /// 用预热缓存里的首块直接建源：下一集起播省掉重定向链和首次 Range 请求。
    fn from_warm(effective: String, first: Vec<u8>, total: Option<u64>, proxy: Proxy) -> Self {
        let total = total.filter(|t| *t > 0);
        let seekable = total.is_some();
        let got = first.len() as u64;
        let pre = Arc::new(Prefetch {
            m: Mutex::new(PreBuf {
                start: 0,
                data: VecDeque::from(first),
                eof: total.is_some_and(|t| got >= t),
                err: None,
                epoch: 0,
                running: Vec::new(),
            }),
            cv: Condvar::new(),
            url: effective,
            stop: AtomicBool::new(false),
            proxy,
        });
        let pump = pre.clone();
        crate::task::spawn("audio-prefetch", move || pump.pump());
        HttpSource {
            url: String::new(),
            pos: 0,
            total,
            live: None,
            pre: Some(pre),
            seekable,
        }
    }

    pub fn open(
        url: &str,
        try_seek: bool,
        cache: Option<&UrlCache>,
        proxy: &Proxy,
    ) -> io::Result<Self> {
        let proxy = proxy.clone();
        if is_hls_url(url) {
            crate::log_debug!("audio", "HLS 直播：{}", short_url(url));
            let live = spawn_hls_live(url)?;
            return Ok(HttpSource {
                url: url.to_string(),
                pos: 0,
                total: None,
                live: Some(live),
                pre: None,
                seekable: false,
            });
        }
        if try_seek
            && let Some((effective, first, total)) = cache.and_then(|c| c.get_first(url))
            && !first.is_empty()
        {
            crate::log_debug!("audio", "命中预热首块：{}", short_url(url));
            let mut src = Self::from_warm(effective, first, total, proxy);
            src.url = url.to_string();
            return Ok(src);
        }
        // 一次请求同时干三件事：试 Range、拿总长、拿首块。
        // 以前先发 `bytes=0-0` 再发首块，等于把这串广告重定向域走两遍（实测单趟 6–14s）。
        let agent = agent(&proxy);
        let range = format!("bytes=0-{}", FIRST - 1);
        let fetch = |u: &str| {
            let req = if try_seek {
                agent.get(u).set("Range", &range)
            } else {
                agent.get(u)
            };
            with_host_headers(req, u)
                .call()
                .map_err(|e| io::Error::other(e.to_string()))
        };
        // 上次已经绕到过终点就直接打终点：这几跳广告域实测每跳 1–3 秒，跳过就是几秒的起播
        let cached = cache.and_then(|c| c.get(url));
        let mut used_cache = false;
        let resp = match cached.as_deref().map(fetch) {
            Some(Ok(r)) if r.status() == 206 => {
                used_cache = true;
                r
            }
            // 签名过期 / 被拒：丢掉这条缓存，重走原链
            _ => fetch(url)?,
        };
        let code = resp.status();
        // 重定向链的终点：后续 Range 请求直接打它，省掉每块几秒的跳转开销
        let effective = resp.get_url().to_string();
        if !used_cache && let Some(c) = cache {
            c.put(url, &effective);
        }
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
        let mut first = Vec::with_capacity(FIRST as usize);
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
                running: Vec::new(),
            }),
            cv: Condvar::new(),
            url: effective,
            stop: AtomicBool::new(false),
            proxy,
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
    /// 保音高变速（WSOLA）：true 时倍速不变调，false 回到线性重采样
    pub preserve: AtomicBool,
    /// 音效预设编号（`audio::EQ_NAMES` 下标；0 = 原声）
    pub eq: AtomicU32,
    /// 随解码增长的波形峰值（每 50ms 一格，0..1）：UI 直接拿这个 Arc 画波形进度条
    pub wave: Mutex<std::sync::Arc<Vec<f32>>>,
    /// 波形版本号：换新 Arc 时 +1，UI 只在变化时重取（也用于换集后让旧波形失效）
    pub wave_gen: AtomicU64,
    pub err: Mutex<Option<String>>,
    pub title: Mutex<Option<String>>,
    /// 实时识别采样开关与 16k 单声道缓冲。
    pub tap_on: AtomicBool,
    /// 实时字幕提前量（毫秒）：实时识别开启时，解码线程预解码到播放头之后这么多秒。
    pub tap_lead_ms: AtomicU64,
    pub tap: Mutex<TapBuf>,
    /// 当前音频实际使用第几条线路（0-based）与可用线路总数；普通单集播放时 0 / 1。
    pub route_index: AtomicU32,
    pub route_total: AtomicU32,
}

/// 实时识别采样率：16k 单声道 16bit 是 whisper 的输入规格。
pub const TAP_RATE: u32 = 16_000;

/// 解码 PCM 抽头：只在实时识别开启时写入，别的路径完全无感。
#[derive(Default)]
pub struct TapBuf {
    rate: u32,
    acc: u32,
    pub buf: Vec<i16>,
    /// `buf[0]` 对应的正片内容时间（毫秒）；空缓冲时为 None。
    head_ms: Option<f64>,
    /// 内容时间轴代际：seek/重开时 +1，识别线程据此丢掉旧缓冲。
    axis: u64,
}

/// 识别线程一次取走的抽头数据：PCM、首采样内容时间（秒）与时间轴代际。
pub struct TapTake {
    pub pcm: Vec<i16>,
    pub start_s: f32,
    pub axis: u64,
}

impl Shared {
    /// 发布一份新的波形快照（解码线程每秒左右调一次）：换 Arc + 版本号 +1。
    pub fn publish_wave(&self, peaks: Vec<f32>) {
        if let Ok(mut g) = self.wave.lock() {
            *g = std::sync::Arc::new(peaks);
            self.wave_gen.fetch_add(1, Ordering::Relaxed);
        }
    }
    /// 换集/停播：波形清空并让版本号前进（UI 立即掉回平进度条）。
    pub fn wave_clear(&self) {
        if let Ok(mut g) = self.wave.lock() {
            if !g.is_empty() {
                *g = std::sync::Arc::new(Vec::new());
            }
            self.wave_gen.fetch_add(1, Ordering::Relaxed);
        }
    }
    /// 当前波形快照（每 50ms 一格 RMS，0..1）。
    pub fn wave_now(&self) -> std::sync::Arc<Vec<f32>> {
        self.wave.lock().map(|g| g.clone()).unwrap_or_default()
    }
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

    /// 开/关采样。开启时清空旧缓冲（换集/重新开启不混入上一段）。
    pub fn tap_enable(&self, on: bool) {
        self.tap_on.store(on, Ordering::Relaxed);
        if on {
            self.tap_reset();
        }
    }

    /// 内容时间轴跳转（拖动/换集/重开）：清空抽头并把代际 +1。
    pub fn tap_reset(&self) {
        if let Ok(mut t) = self.tap.lock() {
            t.rate = 0;
            t.acc = 0;
            t.buf.clear();
            t.head_ms = None;
            t.axis = t.axis.wrapping_add(1);
        }
    }

    /// 实时字幕提前量（秒）：0 表示只跟随播放（不额外预解码）。
    pub fn tap_lead(&self, secs: u32) {
        self.tap_lead_ms
            .store(secs.min(600) as u64 * 1000, Ordering::Relaxed);
    }

    /// 当前生效的实时字幕提前量（秒），供识别线程动态跟随设置改动。
    pub fn tap_lead_secs(&self) -> u32 {
        (self.tap_lead_ms.load(Ordering::Relaxed) / 1000) as u32
    }

    /// 解码线程调用：源采样率/声道 → 16k 单声道 PCM。
    /// `at_ms` 是 `samples[0]` 在正片内容时间轴上的毫秒位置。
    pub fn tap_push(&self, samples: &[i16], channels: usize, rate: u32, at_ms: f64) {
        if rate == 0 {
            return;
        }
        let Ok(mut t) = self.tap.lock() else {
            return;
        };
        if t.rate != rate {
            t.rate = rate;
            t.acc = 0;
        }
        if t.buf.is_empty() {
            t.head_ms = Some(at_ms);
        }
        let ch = channels.max(1);
        for frame in samples.chunks_exact(ch) {
            t.acc = t.acc.saturating_add(TAP_RATE);
            if t.acc >= rate {
                t.acc %= rate;
                let mut sum: i32 = 0;
                for &s in frame {
                    sum += s as i32;
                }
                t.buf.push((sum / ch as i32) as i16);
            }
        }
        // 提前量最大 600 秒；给识别线程留 20 秒余量，超出才丢最旧
        const CAP: usize = TAP_RATE as usize * 620;
        if t.buf.len() > CAP {
            let cut = t.buf.len() - CAP;
            t.buf.drain(..cut);
            if let Some(h) = t.head_ms.as_mut() {
                *h += cut as f64 * 1000.0 / TAP_RATE as f64;
            }
        }
    }

    /// 后台识别线程取走当前缓冲（取后清空，持续累加下一段）。
    pub fn tap_take_data(&self) -> TapTake {
        self.tap
            .lock()
            .map(|mut t| {
                let pcm = std::mem::take(&mut t.buf);
                let start_s = (t.head_ms.unwrap_or(0.) / 1000.) as f32;
                t.head_ms = None;
                TapTake {
                    pcm,
                    start_s,
                    axis: t.axis,
                }
            })
            .unwrap_or(TapTake {
                pcm: Vec::new(),
                start_s: 0.,
                axis: 0,
            })
    }
}

#[cfg(test)]
mod tap_tests {
    use super::{
        MAX_FETCH, PreBuf, Prefetch, Shared, TAP_RATE, cors_proxy_url, new_proxy, proxy_setting,
        set_proxy,
    };
    use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64};

    fn shared() -> Shared {
        Shared {
            pos_ms: AtomicU64::new(0),
            len_ms: AtomicU64::new(0),
            playing: AtomicBool::new(false),
            paused: AtomicBool::new(false),
            loading: AtomicBool::new(false),
            volume: AtomicU32::new(1000),
            speed: AtomicU32::new(1000),
            preserve: AtomicBool::new(true),
            eq: AtomicU32::new(0),
            wave: std::sync::Mutex::new(std::sync::Arc::new(Vec::new())),
            wave_gen: AtomicU64::new(0),
            err: std::sync::Mutex::new(None),
            title: std::sync::Mutex::new(None),
            tap_on: AtomicBool::new(false),
            tap_lead_ms: AtomicU64::new(0),
            tap: std::sync::Mutex::new(super::TapBuf::default()),
            route_index: AtomicU32::new(0),
            route_total: AtomicU32::new(1),
        }
    }

    #[test]
    fn tap_carries_content_time_and_generation() {
        let s = shared();
        s.tap_enable(true);
        // 16k 源：一秒采样 = 16000 个 i16 帧，内容时间从 12.5s 起
        let one_sec = vec![100i16; TAP_RATE as usize];
        s.tap_push(&one_sec, 1, TAP_RATE, 12_500.);
        let d = s.tap_take_data();
        assert_eq!(d.pcm.len(), TAP_RATE as usize);
        assert!((d.start_s - 12.5).abs() < 1e-3);
        // 连续第二段：清空后重新起头，时间由推送方给出
        s.tap_push(&one_sec, 1, TAP_RATE, 13_500.);
        let d2 = s.tap_take_data();
        assert!((d2.start_s - 13.5).abs() < 1e-3);
        assert_eq!(d2.axis, d.axis);
        // seek 重置：缓冲清空且代际 +1
        s.tap_reset();
        let d3 = s.tap_take_data();
        assert!(d3.pcm.is_empty());
        assert_ne!(d3.axis, d2.axis);
        // 提前量写入限幅
        s.tap_lead(9999);
        assert_eq!(
            s.tap_lead_ms.load(std::sync::atomic::Ordering::Relaxed),
            600_000
        );
        // 识别线程动态读取当前提前量（运行中改设置立即生效）
        assert_eq!(s.tap_lead_secs(), 600);
        s.tap_lead(45);
        assert_eq!(s.tap_lead_secs(), 45);
        s.tap_lead(0);
        assert_eq!(s.tap_lead_secs(), 0);
    }

    /// 连续 seek 换代时拉流线程数必须封顶，且旧线程退出后能补上最新一代。
    #[test]
    fn prefetch_bounds_workers_across_rapid_seeks() {
        use std::io::{Read, Write};
        use std::net::TcpListener;
        use std::sync::Arc;
        use std::sync::atomic::Ordering;

        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let srv_stop = Arc::new(AtomicBool::new(false));
        let srv_stop2 = srv_stop.clone();
        let srv = std::thread::spawn(move || {
            listener.set_nonblocking(true).ok();
            let mut handlers = Vec::new();
            while !srv_stop2.load(Ordering::Relaxed) {
                match listener.accept() {
                    Ok((mut s, _)) => {
                        handlers.push(std::thread::spawn(move || {
                            let mut buf = [0u8; 1024];
                            let _ = s.set_read_timeout(Some(std::time::Duration::from_millis(200)));
                            let _ = s.read(&mut buf);
                            std::thread::sleep(std::time::Duration::from_millis(400));
                            let head = "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-1023/2048\r\nContent-Length: 1024\r\nConnection: close\r\n\r\n";
                            let _ = s.write_all(head.as_bytes());
                            let _ = s.write_all(&vec![0u8; 1024]);
                        }));
                    }
                    Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        std::thread::sleep(std::time::Duration::from_millis(5));
                    }
                    Err(_) => break,
                }
            }
            for h in handlers {
                let _ = h.join();
            }
        });

        let pre = Arc::new(Prefetch {
            m: std::sync::Mutex::new(PreBuf {
                start: 0,
                data: std::collections::VecDeque::new(),
                eof: false,
                err: None,
                epoch: 0,
                running: Vec::new(),
            }),
            cv: std::sync::Condvar::new(),
            url: format!("http://{addr}/a.mp3"),
            stop: AtomicBool::new(false),
            proxy: new_proxy(),
        });
        let p = pre.clone();
        crate::task::spawn("audio-prefetch-test", move || p.pump());

        let mut peak = 0usize;
        for _ in 0..20 {
            {
                let mut m = pre.lock();
                m.epoch += 1;
                pre.cv.notify_all();
            }
            std::thread::sleep(std::time::Duration::from_millis(10));
            peak = peak.max(pre.lock().running.len());
        }
        assert!(
            peak <= MAX_FETCH,
            "rapid seeks spawned {peak} concurrent fetch workers (cap {MAX_FETCH})"
        );

        // 停泵后，已经在飞的旧请求最多 400ms 返回并退出，不会长期占线程表。
        pre.stop.store(true, Ordering::Relaxed);
        pre.cv.notify_all();
        std::thread::sleep(std::time::Duration::from_millis(900));
        assert!(
            pre.lock().running.is_empty(),
            "fetch workers should exit after response returns"
        );
        srv_stop.store(true, Ordering::Relaxed);
        let _ = srv.join();
    }

    /// 代理设置挂在实例句柄上：两个独立句柄互不影响，不再是模块级静态量。
    #[test]
    fn proxy_handle_is_per_instance() {
        let a = new_proxy();
        let b = new_proxy();
        set_proxy(&a, " http://127.0.0.1:7890 ");
        assert_eq!(proxy_setting(&a), "http://127.0.0.1:7890");
        assert_eq!(proxy_setting(&b), "");
        set_proxy(&a, "  ");
        assert_eq!(proxy_setting(&a), "");
    }

    #[test]
    fn cors_proxy_template_encodes_target() {
        let got = cors_proxy_url(
            "https://proxy.example/?url={url}",
            "https://a.example/feed.xml?x=1&y=中文",
        )
        .unwrap();
        assert_eq!(
            got,
            "https://proxy.example/?url=https%3A%2F%2Fa.example%2Ffeed.xml%3Fx%3D1%26y%3D%E4%B8%AD%E6%96%87"
        );
        // 普通 HTTP 代理（没有 {url} 占位）不当作 CORS 模板
        assert!(cors_proxy_url("http://127.0.0.1:7890", "https://a.example/feed.xml").is_none());
        assert!(cors_proxy_url("", "https://a.example/feed.xml").is_none());
    }
}

#[cfg(test)]
mod hls_tests {
    use super::{hls_ffmpeg_args, is_hls_url};
    use symphonia::core::codecs::DecoderOptions;
    use symphonia::core::formats::FormatOptions;
    use symphonia::core::io::MediaSourceStream;
    use symphonia::core::meta::MetadataOptions;
    use symphonia::core::probe::Hint;

    /// 真实网络 HLS 冒烟（默认忽略，手动 --ignored 跑）：ffmpeg 解流 → symphonia 探到 MP3 → 解出 PCM。
    #[test]
    #[ignore]
    fn hls_live_probes_and_decodes() {
        let url = "https://as-hls-ww-live.akamaized.net/pool_01505109/live/ww/bbc_radio_one/bbc_radio_one.isml/bbc_radio_one-audio=320000.m3u8";
        let proxy = super::new_proxy();
        let hs = super::HttpSource::open(url, true, None, &proxy).expect("open hls");
        assert!(!hs.seekable);
        let mss = MediaSourceStream::new(Box::new(hs), Default::default());
        let mut hint = Hint::new();
        hint.with_extension("mp3");
        let probed = symphonia::default::get_probe()
            .format(
                &hint,
                mss,
                &FormatOptions::default(),
                &MetadataOptions::default(),
            )
            .expect("probe mp3 stream");
        let mut reader = probed.format;
        let track = reader.default_track().expect("track").clone();
        let mut decoder = symphonia::default::get_codecs()
            .make(&track.codec_params, &DecoderOptions::default())
            .expect("decoder");
        let pkt = reader.next_packet().expect("first packet");
        let decoded = decoder.decode(&pkt).expect("decode first packet");
        assert!(decoded.frames() > 0);
    }

    #[test]
    fn hls_urls_are_detected() {
        assert!(is_hls_url("https://a.example/live/radio.m3u8"));
        assert!(is_hls_url("https://a.example/live/radio.M3U8?token=1"));
        assert!(is_hls_url("https://a.example/play?format=m3u8"));
        assert!(!is_hls_url("https://a.example/live/radio.mp3"));
        assert!(!is_hls_url("https://a.example/live/radio.aac?x=m3u8fake"));
    }

    #[test]
    fn hls_ffmpeg_args_pipe_mp3_and_cooltv_referer() {
        let args = hls_ffmpeg_args("https://cooltv.top/live/a.m3u8");
        assert!(args.iter().any(|a| a == "-i"));
        assert!(args.iter().any(|a| a == "pipe:1"));
        assert!(args.iter().any(|a| a == "mp3"));
        assert!(args.iter().any(|a| a == "-referer"));
        assert!(args.iter().any(|a| a == "https://cooltv.top/"));
        let plain = hls_ffmpeg_args("https://a.example/live/a.m3u8");
        assert!(!plain.iter().any(|a| a == "-referer"));
    }
}
