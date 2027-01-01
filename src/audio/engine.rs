//! 播放引擎：命令通道、waveOut 输出线程与单场解码会话。

use super::*;

enum Cmd {
    Play {
        url: String,
        /// 备选音源：本地文件解不开（如离线下载的 m4a 损坏/编码不支持）时改播远程流。
        alt: Option<String>,
        /// 电台多线路：按顺序依次尝试；普通单集为空。
        routes: Vec<String>,
        title: String,
        fallback_ms: u64,
    },
    Pause,
    Resume,
    Seek(u64),
    /// 实时识别开启时把当前预解码缓冲灌进抽头（补上开 tap 前已解码的那几秒）
    TapSeed,
    Stop,
    Volume(u32),
}

#[derive(Clone)]
pub struct Audio {
    pub shared: Arc<Shared>,
    tx: mpsc::Sender<Cmd>,
    cache: Arc<UrlCache>,
    proxy: Proxy,
}

impl Audio {
    pub fn new() -> Self {
        Self::with_proxy(new_proxy())
    }

    /// 用调用方共享的代理句柄构造（`Runtime` 让 Audio / Art / FeedService 共用同一份设置）。
    pub fn with_proxy(proxy: Proxy) -> Self {
        let shared = Arc::new(Shared {
            pos_ms: AtomicU64::new(0),
            len_ms: AtomicU64::new(0),
            playing: AtomicBool::new(false),
            paused: AtomicBool::new(false),
            loading: AtomicBool::new(false),
            volume: AtomicU32::new(800),
            speed: AtomicU32::new(1000),
            preserve: AtomicBool::new(true),
            eq: AtomicU32::new(0),
            wave: Mutex::new(Arc::new(Vec::new())),
            wave_gen: AtomicU64::new(0),
            err: Mutex::new(None),
            title: Mutex::new(None),
            tap_on: AtomicBool::new(false),
            tap_lead_ms: AtomicU64::new(0),
            tap: Mutex::new(TapBuf::default()),
            route_index: AtomicU32::new(0),
            route_total: AtomicU32::new(1),
        });
        let (tx, rx) = mpsc::channel::<Cmd>();
        let s = shared.clone();
        let cache = Arc::new(UrlCache::load(proxy.clone()));
        let run_cache = cache.clone();
        let run_proxy = proxy.clone();
        crate::task::spawn("audio-run", move || run(s, rx, run_cache, run_proxy));
        Self {
            shared,
            tx,
            cache,
            proxy,
        }
    }

    /// 设置页「网络代理 / CORS 模板」改动后立即生效（只改本实例，不再动模块级静态量）。
    pub fn set_proxy(&self, s: &str) {
        source::set_proxy(&self.proxy, s);
    }

    /// 当前代理设置原文，供 feed/封面等其它网络调用读取。
    pub fn proxy_setting(&self) -> String {
        source::proxy_setting(&self.proxy)
    }

    /// 免费预热几集音频：后台解析重定向并把首块拉进缓存，切过去时直接出声。
    pub fn prefetch_urls(&self, urls: &[String]) {
        let list: Vec<String> = urls.iter().filter(|u| u.contains("://")).cloned().collect();
        if list.is_empty() {
            return;
        }
        for u in &list {
            if !self.cache.has_first(u) {
                self.cache.warm(u);
            }
        }
    }

    pub fn play(&self, url: &str, title: &str, fallback_ms: u64) {
        self.play_alt(url, None, title, fallback_ms);
    }
    /// 带备选音源的起播：`url` 打不开/解不了码时自动改开 `alt`（本地离线文件 → 远程流）。
    pub fn play_alt(&self, url: &str, alt: Option<&str>, title: &str, fallback_ms: u64) {
        self.shared.loading.store(true, Ordering::Relaxed);
        // 换集/重播：旧波形立即作废，新 Session 解码多少画多少
        self.shared.wave_clear();
        let mut routes: Vec<String> = Vec::new();
        if let Some(a) = alt.filter(|a| !a.is_empty() && *a != url) {
            routes.push(a.to_string());
        }
        self.shared.route_index.store(0, Ordering::Relaxed);
        self.shared
            .route_total
            .store(if routes.is_empty() { 1 } else { 2 }, Ordering::Relaxed);
        let _ = self.tx.send(Cmd::Play {
            url: url.to_string(),
            alt: alt.map(str::to_string),
            routes,
            title: title.to_string(),
            fallback_ms,
        });
    }
    /// 电台多线路起播：按 `urls` 顺序尝试，任何一条打不开就自动切下一条。
    pub fn play_routes(&self, urls: &[String], title: &str, fallback_ms: u64) {
        let list: Vec<String> = urls
            .iter()
            .map(|u| u.trim().to_string())
            .filter(|u| u.starts_with("http://") || u.starts_with("https://"))
            .collect();
        let Some(first) = list.first() else {
            return;
        };
        self.shared.loading.store(true, Ordering::Relaxed);
        self.shared.wave_clear();
        self.shared.route_index.store(0, Ordering::Relaxed);
        self.shared
            .route_total
            .store(list.len() as u32, Ordering::Relaxed);
        let _ = self.tx.send(Cmd::Play {
            url: first.clone(),
            alt: None,
            routes: list[1..].to_vec(),
            title: title.to_string(),
            fallback_ms,
        });
    }
    pub fn route_index(&self) -> u32 {
        self.shared.route_index.load(Ordering::Relaxed)
    }
    pub fn route_total(&self) -> u32 {
        self.shared.route_total.load(Ordering::Relaxed)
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
    /// 变速：保音高开启（默认）走 WSOLA 不变调；关闭时按千分比做线性重采样（音调跟着变）。
    /// 位置随输出帧走，所以进度也是真倍速。
    pub fn set_speed(&self, v: f32) {
        let pm = (v.clamp(0.5, 3.) * 1000.) as u32;
        self.shared.speed.store(pm, Ordering::Relaxed);
    }
    /// 开/关保音高变速（默认开）。
    pub fn set_preserve_pitch(&self, on: bool) {
        self.shared.preserve.store(on, Ordering::Relaxed);
    }
    /// 音效预设（`audio::EQ_NAMES` 下标；0 = 原声）。
    pub fn set_eq(&self, preset: u8) {
        self.shared.eq.store(preset as u32, Ordering::Relaxed);
    }
    pub fn set_volume(&self, v: f32) {
        let _ = self.tx.send(Cmd::Volume((v.clamp(0., 1.) * 1000.) as u32));
    }
    /// 实时识别：开/关解码 PCM 采样。
    pub fn live_tap(&self, on: bool) {
        if !on {
            self.shared.tap_lead(0);
        }
        self.shared.tap_enable(on);
        if on {
            // 让音频线程把已预解码在 pending 里的那几秒也灌进抽头，避免开头漏一截
            let _ = self.tx.send(Cmd::TapSeed);
        }
    }
    /// 实时字幕提前量（秒）：让解码线程预解码到播放头之后这么多秒。
    pub fn live_lead(&self, secs: u32) {
        self.shared.tap_lead(secs);
    }
    /// 当前生效的实时字幕提前量（秒），供实时识别线程动态跟随设置改动。
    pub fn live_lead_secs(&self) -> u32 {
        self.shared.tap_lead_secs()
    }
    /// 当前播放位置 / 总长度（毫秒）。
    pub fn pos_ms(&self) -> u64 {
        self.shared.pos_ms.load(Ordering::Relaxed)
    }
    pub fn len_ms(&self) -> u64 {
        self.shared.len_ms.load(Ordering::Relaxed)
    }
    /// 取走一段 16k 单声道 PCM 缓冲及其内容时间。
    pub fn live_take(&self) -> TapTake {
        self.shared.tap_take_data()
    }
    /// 当前波形快照（每 50ms 一格 RMS，0..1；随解码进度增长）。
    pub fn wave(&self) -> Arc<Vec<f32>> {
        self.shared.wave_now()
    }
    /// 波形版本号（每次换新快照 +1）。
    pub fn wave_gen(&self) -> u64 {
        self.shared.wave_gen.load(Ordering::Relaxed)
    }
}

impl Default for Audio {
    fn default() -> Self {
        Self::new()
    }
}

fn run(shared: Arc<Shared>, rx: mpsc::Receiver<Cmd>, cache: Arc<UrlCache>, proxy: Proxy) {
    let mut cur: Option<Session> = None;
    // 起播墙钟：跟 `pos` 对齐就能看出「报的位置比听到的快多少」
    let mut wall_from: Option<std::time::Instant> = None;
    let mut last_stat = std::time::Instant::now();
    loop {
        // 先消化命令。整批取出来再处理：连续拖动会灌进一串 Seek，每个都 reset 设备+
        // 换代重拉是纯浪费（还会在几秒里打出十几条 HTTP），只执行最后一个。
        let mut batch: Vec<Cmd> = Vec::new();
        while let Ok(cmd) = rx.try_recv() {
            batch.push(cmd);
        }
        for i in 0..batch.len() {
            // 后面紧跟的还是 Seek：这一条直接被后面的覆盖，跳过
            if matches!(batch[i], Cmd::Seek(_))
                && i + 1 < batch.len()
                && matches!(batch[i + 1], Cmd::Seek(_))
            {
                continue;
            }
            match &batch[i] {
                Cmd::Play {
                    url,
                    alt,
                    routes,
                    title,
                    fallback_ms,
                } => {
                    if let Ok(mut slot) = shared.title.lock() {
                        *slot = Some(title.clone());
                    }
                    shared.pos_ms.store(0, Ordering::Relaxed);
                    shared.len_ms.store(*fallback_ms, Ordering::Relaxed);
                    shared.paused.store(false, Ordering::Relaxed);
                    shared.playing.store(false, Ordering::Relaxed);
                    drop(cur.take());
                    wall_from = None;
                    // 候选列表：主线路 → 备用线路 → 旧式 alt；去重后逐一尝试，任何一条失败就切下一条。
                    let mut candidates: Vec<&str> = vec![url.as_str()];
                    for r in routes.iter() {
                        if !candidates.contains(&r.as_str()) && !r.trim().is_empty() {
                            candidates.push(r.as_str());
                        }
                    }
                    if let Some(a) = alt.as_deref().filter(|a| !a.is_empty())
                        && !candidates.contains(&a)
                    {
                        candidates.push(a);
                    }
                    shared
                        .route_total
                        .store(candidates.len() as u32, Ordering::Relaxed);
                    let mut opened: Result<Session, String> = Err("no source".to_string());
                    let mut used_index = 0usize;
                    for (idx, candidate) in candidates.iter().enumerate() {
                        match Session::open(candidate, *fallback_ms, Some(&cache), &proxy) {
                            Ok(s) => {
                                opened = Ok(s);
                                used_index = idx;
                                break;
                            }
                            Err(e) => {
                                let msg = e.to_string();
                                if idx + 1 < candidates.len() {
                                    crate::log_debug!(
                                        "audio",
                                        "线路 {} 打不开（{}），改用下一条",
                                        idx + 1,
                                        msg
                                    );
                                }
                                opened = Err(msg);
                            }
                        }
                    }
                    shared
                        .route_index
                        .store(used_index as u32, Ordering::Relaxed);
                    if used_index > 0 {
                        crate::log_debug!(
                            "audio",
                            "已切换到备用线路 {}/{}",
                            used_index + 1,
                            candidates.len()
                        );
                    }
                    match opened {
                        Ok(sess) => {
                            if let Ok(mut slot) = shared.err.lock() {
                                *slot = None;
                            }
                            shared.len_ms.store(
                                if sess.len_ms > 0 {
                                    sess.len_ms
                                } else {
                                    *fallback_ms
                                },
                                Ordering::Relaxed,
                            );
                            shared.playing.store(true, Ordering::Relaxed);
                            shared.loading.store(false, Ordering::Relaxed);
                            cur = Some(sess);
                            if let Some(s) = cur.as_mut()
                                && shared.tap_on.load(Ordering::Relaxed)
                            {
                                s.seed_tap(&shared);
                            }
                            wall_from = Some(std::time::Instant::now());
                        }
                        Err(e) => {
                            shared.loading.store(false, Ordering::Relaxed);
                            if let Ok(mut slot) = shared.err.lock() {
                                *slot = Some(e.to_string());
                            }
                        }
                    }
                }
                Cmd::Pause => {
                    if let Some(s) = cur.as_mut()
                        && !shared.paused.load(Ordering::Relaxed)
                        && !s.is_pausing()
                    {
                        // 不立刻硬停：先把已排队的 4 个小块播完，再接 200ms 渐弱块，
                        // 全部播完那刻才 waveOutPause（见 `finish_pause`）。
                        let step = shared.speed.load(Ordering::Relaxed) as f64 / 1000.;
                        s.begin_pause_fade(step);
                    }
                }
                Cmd::Resume => {
                    if let Some(s) = cur.as_mut() {
                        if s.is_pausing() {
                            // 淡出还没走完就恢复：别停了，取消暂停并淡入接回
                            s.cancel_pause();
                        } else {
                            s.resume_with_fade();
                        }
                        shared.paused.store(false, Ordering::Relaxed);
                        wall_from = Some(std::time::Instant::now());
                    }
                }
                Cmd::Seek(ms) => {
                    if let Some(s) = cur.as_mut() {
                        // 先报位置再真跳：`s.seek` 里 symphonia 要等新一段流到位（慢网
                        // 1–3s），这几秒如果还报旧位置，进度条会先钉住再猛地跳一下。
                        shared.pos_ms.store(*ms, Ordering::Relaxed);
                        let paused = shared.paused.load(Ordering::Relaxed);
                        s.seek(*ms, paused);
                        if shared.tap_on.load(Ordering::Relaxed) {
                            shared.tap_reset();
                        }
                        wall_from = Some(std::time::Instant::now());
                    }
                }
                Cmd::TapSeed => {
                    if shared.tap_on.load(Ordering::Relaxed)
                        && let Some(s) = cur.as_mut()
                    {
                        s.seed_tap(&shared);
                    }
                }
                Cmd::Stop => {
                    drop(cur.take());
                    shared.playing.store(false, Ordering::Relaxed);
                    shared.paused.store(false, Ordering::Relaxed);
                    wall_from = None;
                }
                Cmd::Volume(v) => {
                    shared.volume.store(*v, Ordering::Relaxed);
                }
            }
        }

        if let Some(s) = cur.as_mut() {
            // 注意：解码到 EOF（finished）≠ 播完。预解码缓存里还有最多 3.6s 的 PCM
            // 要靠 fill 继续投递，位置也要继续按设备样本推进，直到队列真正播空。
            let user_paused = shared.paused.load(Ordering::Relaxed);
            if !user_paused || s.is_pausing() {
                s.fill(&shared);
            }
            // 淡出块也播完了：此刻队列为空、波形已在 0 处收尾，再暂停设备
            if s.is_pausing() && s.queue_empty() {
                s.finish_pause();
                shared.paused.store(true, Ordering::Relaxed);
                wall_from = None;
                crate::log_debug!("audio", "暂停完成（淡出 {}ms）", 200);
            }
            let paused = shared.paused.load(Ordering::Relaxed) || s.is_pausing();
            if !s.finished {
                s.note_underrun(paused);
            }
            // 真实听感位置（设备已播样本），不是「已写出」的字节数
            shared.pos_ms.store(s.position_ms(), Ordering::Relaxed);
            if s.ended() {
                shared.playing.store(false, Ordering::Relaxed);
                shared
                    .pos_ms
                    .store(shared.len_ms.load(Ordering::Relaxed), Ordering::Relaxed);
            }
        }
        // 每 2 秒一行统计，`MYT_LOG=debug` 才打；卡顿/不同步都靠这行定位
        if crate::log::enabled(crate::log::Level::Debug)
            && last_stat.elapsed() >= Duration::from_secs(2)
        {
            last_stat = std::time::Instant::now();
            if let Some(s) = cur.as_mut() {
                let wall = wall_from
                    .map(|t| t.elapsed().as_millis() as u64)
                    .unwrap_or(0);
                let paused = shared.paused.load(Ordering::Relaxed);
                crate::log_debug!("audio", "{}", s.stats_line(wall, paused));
            }
        }
        // 5ms 一轮：块只有 186ms，轮询稀了会在「空槽刚出现」和「投喂」之间白等
        thread::sleep(Duration::from_millis(5));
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
    /// MMTIME.wType：已播样本数 / 字节数（驱动只报字节时按块对齐换算）
    pub const TIME_SAMPLES: u32 = 0x0002;
    pub const TIME_BYTES: u32 = 0x0004;

    /// Windows `MMTIME`（最小版）：返回前 w_type 填请求格式，返回后填实际格式，
    /// 值放 `val[0]`。`val` 用两个 u32 保持 union 的 8 字节/4 对齐，整体 12 字节，
    /// 与 windmm 期望的 sizeof(MMTIME) 一致。
    #[repr(C)]
    #[derive(Clone, Copy, Default)]
    pub struct MmTime {
        pub w_type: u32,
        pub val: [u32; 2],
    }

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
        pub fn waveOutGetPosition(handle: *mut c_void, time: *mut MmTime, size: u32) -> u32;
    }
}
