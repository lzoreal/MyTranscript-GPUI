//! 封面图：catalog.json 里每个节目自带 `artwork` 远端地址。
//! 这里在后台把图拉到 `%LOCALAPPDATA%\myt-gpui\art\<key>.img`，
//! UI 侧 `ui::cover(&self.rt.art, )` 按 slug 命中就画真图、命不中退回渐变首字母。
//!
//! 解码交给 gpui 的 `img(path)`（本地文件走 AssetLogger<ImageAssetLoader>），
//! 这里只负责「把字节落到磁盘 + 记住路径」。
//!
//! 内存表以前是 3 个模块级 `OnceLock<Mutex<..>>` + 全局原子版本号；现在统一收进
//! [`Art`] 实例，由 `Runtime.art` 持有，页面 / 迷你窗 / 后台线程各拿克隆句柄
//! （内部字段都是 `Arc`，克隆只是计数 +1）。

use std::collections::{HashMap, HashSet, VecDeque};
use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

/// 封面位图的默认解码边长（物理像素）。
const THUMB_SIDE: u32 = 320;
/// 电台页 44px 台标位图的解码边长（2× 屏下 88px 仍清晰）。
pub const STATION_LOGO_SIDE: u32 = 96;

/// 各内存位图缓存的字节预算：超出后按 LRU 淘汰最久未用的条目，避免长期运行内存单调上涨。
/// 320px 缩略图一张约 0.4MB（BGRA）。年度榜单「全部」一页最多 266 个不同节目，
/// 解码已经挪到后台池（`task::pool`），预算收紧到 64MB 后即便超出也只会后台重解，
/// 不会再把 UI 线程卡死；比原来 160MB 的上限省下近百 MB 峰值。
const DECODED_CACHE_BYTES: usize = 64 * 1024 * 1024;
const BLURRED_CACHE_BYTES: usize = 4 * 1024 * 1024;

struct LruEntry {
    img: Arc<gpui::RenderImage>,
    bytes: usize,
    stamp: u64,
}

/// 按字节预算淘汰的 LRU：`queue` 存 (stamp, key) 惰性删除，命中时刷新 stamp 并追加到队尾。
pub(crate) struct ByteLru {
    cap_bytes: usize,
    used_bytes: usize,
    clock: u64,
    map: HashMap<String, LruEntry>,
    queue: VecDeque<(u64, String)>,
}

impl ByteLru {
    fn new(cap_bytes: usize) -> Self {
        Self {
            cap_bytes,
            used_bytes: 0,
            clock: 0,
            map: HashMap::new(),
            queue: VecDeque::new(),
        }
    }

    fn bytes_of(img: &Arc<gpui::RenderImage>) -> usize {
        let size = img.size(0);
        let w = size.width.0.max(0) as usize;
        let h = size.height.0.max(0) as usize;
        w.saturating_mul(h).saturating_mul(4)
    }

    fn get(&mut self, key: &str) -> Option<Arc<gpui::RenderImage>> {
        let entry = self.map.get_mut(key)?;
        self.clock += 1;
        entry.stamp = self.clock;
        let img = entry.img.clone();
        self.queue.push_back((self.clock, key.to_string()));
        self.compact_queue();
        Some(img)
    }

    /// 惰性删除下 `queue` 会保留大量过期 stamp：只在容量超过活条目数 4 倍（且至少 64）时
    /// 重建一次。否则每次渲染命中都会 push 一条，重绘频繁的页面（播放中的首页/榜单）
    /// 会让队列只增不减，长期运行内存持续上涨。
    fn compact_queue(&mut self) {
        let limit = self.map.len().saturating_mul(4).saturating_add(64);
        if self.queue.len() <= limit {
            return;
        }
        let map = &self.map;
        self.queue
            .retain(|(stamp, key)| map.get(key).is_some_and(|e| e.stamp == *stamp));
    }

    fn put(&mut self, key: String, img: Arc<gpui::RenderImage>) {
        let bytes = Self::bytes_of(&img);
        if let Some(old) = self.map.remove(&key) {
            self.used_bytes -= old.bytes;
        }
        // 单张就超预算的图不缓存，避免插一张就把整个缓存清空。
        if bytes > self.cap_bytes {
            return;
        }
        self.clock += 1;
        let stamp = self.clock;
        self.map.insert(key.clone(), LruEntry { img, bytes, stamp });
        self.queue.push_back((stamp, key));
        self.used_bytes += bytes;
        while self.used_bytes > self.cap_bytes {
            let Some((old_stamp, old_key)) = self.queue.pop_front() else {
                break;
            };
            if self.map.get(&old_key).map(|e| e.stamp) == Some(old_stamp)
                && let Some(old) = self.map.remove(&old_key)
            {
                self.used_bytes -= old.bytes;
            }
        }
        self.compact_queue();
    }

    #[cfg(test)]
    fn len(&self) -> usize {
        self.map.len()
    }

    #[cfg(test)]
    fn contains(&self, key: &str) -> bool {
        self.map.contains_key(key)
    }
}

/// 封面缓存：路径表 + 已解码位图 + 正在后台压缩的 key + 版本号。
#[derive(Clone)]
pub struct Art {
    map: Arc<Mutex<HashMap<String, PathBuf>>>,
    /// 已解码的封面（`gpui::RenderImage` 是 BGRA，交给 `img()` 直接画）。
    decoded: Arc<Mutex<ByteLru>>,
    /// 壁纸模式底图用的模糊小图（48px + 高斯模糊，铺满整屏当 blur(36px) 封面底）。
    blurred: Arc<Mutex<ByteLru>>,
    /// 正在后台压缩的 key，避免同一个文件反复排队。
    shrinking: Arc<Mutex<HashSet<String>>>,
    /// 已经压缩过的 key：压完仍 >320px（例如解码失败的坏文件）也不再排队。
    shrunk: Arc<Mutex<HashSet<String>>>,
    /// 已尝试过远端抓取的 key（电台台标等），避免每帧重复排队。
    attempted: Arc<Mutex<HashSet<String>>>,
    /// 已排队后台解码的 key（解码完成才移除），避免同一张图每帧重复入队。
    decoding: Arc<Mutex<HashSet<String>>>,
    /// 解码失败过的 key：坏图不再每帧重试（否则 `decoding` 一摘下就无限重排）。
    failed: Arc<Mutex<HashSet<String>>>,
    version: Arc<AtomicUsize>,
    /// 与 `Audio` 共享的代理设置句柄（Apple 目录镜像兜底走 CORS 模板）。
    proxy: crate::audio::Proxy,
}

impl Default for Art {
    fn default() -> Self {
        Self::new()
    }
}

impl Art {
    pub fn new() -> Self {
        Self::with_proxy(crate::audio::new_proxy())
    }

    pub fn with_proxy(proxy: crate::audio::Proxy) -> Self {
        Self {
            map: Arc::new(Mutex::new(HashMap::new())),
            decoded: Arc::new(Mutex::new(ByteLru::new(DECODED_CACHE_BYTES))),
            blurred: Arc::new(Mutex::new(ByteLru::new(BLURRED_CACHE_BYTES))),
            shrinking: Arc::new(Mutex::new(HashSet::new())),
            shrunk: Arc::new(Mutex::new(HashSet::new())),
            attempted: Arc::new(Mutex::new(HashSet::new())),
            decoding: Arc::new(Mutex::new(HashSet::new())),
            failed: Arc::new(Mutex::new(HashSet::new())),
            version: Arc::new(AtomicUsize::new(0)),
            proxy,
        }
    }

    /// 是否已经压过一次（进程内）。只看文件大小会把「压完仍 >200KB 的 320px PNG」
    /// 当成原图，每次渲染都重压并 bump version，造成永久重绘循环。
    fn is_shrunk(&self, key: &str) -> bool {
        self.shrunk.lock().map(|s| s.contains(key)).unwrap_or(true)
    }

    fn mark_shrunk(&self, key: &str) {
        if let Ok(mut s) = self.shrunk.lock() {
            s.insert(key.to_string());
        }
    }

    /// 宽高已 ≤320 的图（PNG 或 JPEG 文件头直读）不需要再压。
    /// 以前只认 PNG 头且加了「文件 >200KB」门槛：320px 的噪点 PNG 重启后会反复重压，
    /// 而 126KB 的 1400×1400 JPEG 会在每次冷启动时被当作小图在 UI 线程整张解码。
    fn should_shrink(&self, key: &str, path: &std::path::Path) -> bool {
        if self.is_shrunk(key) {
            return false;
        }
        !image_within_320(path)
    }

    /// 原图多是 3000×3000（36MB 解码 / 一张要 60–100ms），库页一次几十张会把首帧拖死。
    /// 这里把重活挪到后台：先返回 None（这一帧画渐变首字母），后台缩到 320px 存成 PNG，
    /// 完成后 `version += 1` 让 shell 重绘一帧把真图换上去。
    fn shrink_in_background(&self, key: &str, path: PathBuf) {
        let mut set = match self.shrinking.lock() {
            Ok(s) => s,
            Err(_) => return,
        };
        if !set.insert(key.to_string()) {
            return;
        }
        drop(set);
        let key = key.to_string();
        let this = self.clone();
        let key_bg = key.clone();
        let ok = crate::task::pool().submit(move || {
            let key = key_bg.clone();
            if let Ok(bytes) = std::fs::read(&path)
                && let Ok(img) = image::load_from_memory(&bytes)
            {
                // 只缩 320 封面：以前这里还会顺带预烘 720px hero（每张 2MB raw 落盘 + 模糊），
                // 但全仓没有任何 `Art::hero` 调用，纯属白耗 CPU/磁盘。
                let img = if img.width() > 320 || img.height() > 320 {
                    img.resize(320, 320, image::imageops::FilterType::Triangle)
                } else {
                    img
                };
                if img.save_with_format(&path, image::ImageFormat::Png).is_ok() {
                    this.version.fetch_add(1, Ordering::Relaxed);
                }
            }
            this.mark_shrunk(&key_bg);
            if let Ok(mut s) = this.shrinking.lock() {
                s.remove(&key);
            }
        });
        if !ok && let Ok(mut s) = self.shrinking.lock() {
            s.remove(&key);
        }
    }

    fn is_failed(&self, key: &str) -> bool {
        self.failed.lock().map(|s| s.contains(key)).unwrap_or(false)
    }

    fn mark_failed(&self, key: &str) {
        if let Ok(mut s) = self.failed.lock() {
            s.insert(key.to_string());
        }
    }

    /// 把 key 标成「已排队解码」；已经在队里返回 false。
    fn mark_decoding(&self, key: &str) -> bool {
        self.decoding
            .lock()
            .map(|mut s| s.insert(key.to_string()))
            .unwrap_or(false)
    }

    fn unmark_decoding(&self, key: &str) {
        if let Ok(mut s) = self.decoding.lock() {
            s.remove(key);
        }
    }

    /// 真正的读盘 + 解码 + 缩到 `side`（≤320）+ BGRA 转换（只在后台池里跑，绝不上 UI 线程）。
    /// 解码结果进 `cache_key` 对应的 LRU 条目并 bump 版本，shell 下一帧就会用真图换掉占位。
    fn decode_file(
        &self,
        cache_key: &str,
        key: &str,
        path: &std::path::Path,
        side: u32,
    ) -> Option<Arc<gpui::RenderImage>> {
        let bytes = std::fs::read(path).ok()?;
        let t0 = std::time::Instant::now();
        let img = image::load_from_memory(&bytes).ok()?;
        // 原图多是 3000×3000（一张 36MB），UI 最大只画 300px，先缩到 side 再转 BGRA，
        // 否则几十张封面会把内存直接顶到 GB 级（实测 954MB 时黑屏）。
        let img = if img.width() > side || img.height() > side {
            img.resize(side, side, image::imageops::FilterType::Triangle)
        } else {
            img
        };
        let rgba = img.to_rgba8();
        let (w, h) = rgba.dimensions();
        let mut buf = rgba.into_raw();
        // RGBA → BGRA（gpui 的 `RenderImage` 注释写的是 BGRA）
        for px in buf.as_chunks_mut::<4>().0 {
            px.swap(0, 2);
        }
        let buffer = image::RgbaImage::from_raw(w, h, buf)?;
        let render = Arc::new(gpui::RenderImage::new(vec![image::Frame::new(buffer)]));
        crate::log_debug!(
            "art",
            "decode {key} {}KB {}x{} {:.1}ms",
            bytes.len() / 1024,
            w,
            h,
            t0.elapsed().as_secs_f64() * 1000.
        );
        if let Ok(mut m) = self.decoded.lock() {
            m.put(cache_key.to_string(), render.clone());
        }
        self.version.fetch_add(1, Ordering::Relaxed);
        Some(render)
    }

    /// 取封面位图（320px，封面/大图用）：命中缓存直接返回；未命中时交给后台池解码并返回 `None`
    /// （这一帧画生成封面占位，解完 bump 版本重绘换成真图）。
    ///
    /// 以前是 UI 线程同步读盘解码：冷启动首帧实测被 3 张 JPEG 封面卡掉 370ms；
    /// gpui 默认 `AssetSource` 是空的，不能靠 `img(path)` 走资源加载，只能自己解码，
    /// 那就必须把解码从渲染路径上挪走。
    pub fn bitmap(&self, key: &str) -> Option<Arc<gpui::RenderImage>> {
        self.bitmap_at(key, THUMB_SIDE)
    }

    /// 指定解码边长（物理像素）的位图，`side` 夹在 32..=320。
    /// 电台页 44px 的台标用 `bitmap_at(key, 96)`：48 张 320px 位图约 20MB RGBA，
    /// 降到 96px 只占 1.8MB，GPU 纹理也同比缩小；小尺寸用独立缓存键，不挤占封面缓存。
    pub fn bitmap_at(&self, key: &str, side: u32) -> Option<Arc<gpui::RenderImage>> {
        let side = side.clamp(32, THUMB_SIDE);
        let cache_key = if side >= THUMB_SIDE {
            key.to_string()
        } else {
            format!("{key}@{side}")
        };
        if let Ok(mut m) = self.decoded.lock()
            && let Some(img) = m.get(&cache_key)
        {
            return Some(img.clone());
        }
        if self.is_failed(key) {
            return None;
        }
        let path = self.path_of(key)?;
        // 大图先甩给后台缩，这一帧不画（避免 3000px 原图反复进解码）
        if self.should_shrink(key, &path) {
            self.shrink_in_background(key, path);
            return None;
        }
        if !self.mark_decoding(&cache_key) {
            return None;
        }
        let this = self.clone();
        let ck = cache_key.clone();
        let k = key.to_string();
        let ok = crate::task::pool().submit(move || {
            let got = this.decode_file(&ck, &k, &path, side);
            if got.is_none() {
                this.mark_failed(&k);
            }
            this.unmark_decoding(&ck);
        });
        if !ok {
            self.unmark_decoding(&cache_key);
        }
        None
    }

    /// 壁纸底图：从已落盘的封面同步生成一张 48px 高斯模糊小图并缓存。
    /// GPUI 没有 CSS `filter: blur()`，模糊只能落在像素上；小图拉大到 114% 整屏，
    /// 视觉上等价于真壳 `.wp-bg{filter:blur(36px)}`，且每张封面只算一次（48px 模糊 <1ms）。
    pub fn blurred(&self, key: &str) -> Option<Arc<gpui::RenderImage>> {
        let ck = format!("blur:{key}");
        if let Ok(mut m) = self.blurred.lock()
            && let Some(img) = m.get(&ck)
        {
            return Some(img.clone());
        }
        let path = self.path_of(key)?;
        if self.should_shrink(key, &path) {
            self.shrink_in_background(key, path);
            return None;
        }
        let bytes = std::fs::read(path).ok()?;
        let img = image::load_from_memory(&bytes).ok()?;
        let small = img
            .resize(48, 48, image::imageops::FilterType::Triangle)
            .to_rgba8();
        let mut buf = image::imageops::blur(&small, 5.0).into_raw();
        for px in buf.as_chunks_mut::<4>().0 {
            px.swap(0, 2);
        }
        let buffer = image::RgbaImage::from_raw(48, 48, buf)?;
        let render = Arc::new(gpui::RenderImage::new(vec![image::Frame::new(buffer)]));
        if let Ok(mut m) = self.blurred.lock() {
            m.put(ck, render.clone());
        }
        Some(render)
    }

    pub fn version(&self) -> usize {
        self.version.load(Ordering::Relaxed)
    }

    /// 外部（榜单/搜索结果）拿到新图后手动戳一下，让 shell 重绘。
    pub fn bump(&self) {
        self.version.fetch_add(1, Ordering::Relaxed);
    }

    /// 已落盘的封面（slug 或 `key_of(url)`）。
    pub fn path_of(&self, key: &str) -> Option<PathBuf> {
        self.map
            .lock()
            .ok()
            .and_then(|m| m.get(key).cloned())
            .filter(|p| p.exists())
    }

    fn remember(&self, key: &str, path: PathBuf) {
        if let Ok(mut m) = self.map.lock()
            && m.insert(key.to_string(), path).is_none()
        {
            self.version.fetch_add(1, Ordering::Relaxed);
        }
    }

    /// 启动时把已缓存的图登记进内存表（同步、只 stat 文件，很快）。
    pub fn hydrate(&self, items: &[(String, String)]) {
        let d = dir();
        for (key, _url) in items {
            let p = d.join(format!("{}.img", key_of(key)));
            if p.exists() {
                self.remember(key, p);
            }
        }
    }

    fn store(&self, key: &str, buf: &[u8]) -> bool {
        let p = dir().join(format!("{}.img", key_of(key)));
        if std::fs::write(&p, buf).is_ok() {
            self.remember(key, p);
            true
        } else {
            false
        }
    }

    /// 后台补拉缺失的封面：`(key 显示用, 远端 url, 节目名)`。
    pub fn fetch_missing(&self, items: Vec<(String, String, String)>) {
        let mut pending = VecDeque::new();
        let mut keys: Vec<String> = Vec::new();
        for (k, u, name) in items {
            if u.is_empty() || self.path_of(&k).is_some() {
                continue;
            }
            let fresh = self
                .attempted
                .lock()
                .map(|mut s| s.insert(k.clone()))
                .unwrap_or(false);
            if fresh {
                keys.push(k.clone());
                pending.push_back((k, u, name));
            }
        }
        if pending.is_empty() {
            return;
        }
        let mut started = 0usize;
        // 每个待拉封面作为独立任务丢进网络池（4 条固定线程限流）：慢图床（25s 超时）不会堵住
        // 后面的任务，也不会因为缺失封面很多而起几百条线程。按显示顺序入队，首屏优先出图。
        for (key, url, name) in pending {
            let this = self.clone();
            if crate::task::net_pool().submit(move || {
                this.prefetch_cover(&key, &url, &name);
            }) {
                started += 1;
            }
        }
        if started == 0
            && let Ok(mut s) = self.attempted.lock()
        {
            for key in &keys {
                s.remove(key);
            }
        }
    }

    /// 抓单张缺失封面：先原图床（短超时），不通再按节目名走 Apple 目录镜像。
    fn prefetch_cover(&self, key: &str, url: &str, name: &str) {
        if self.path_of(key).is_some() {
            return;
        }
        // 原图床只等 8 秒（实测 buzzsprout / podbean 在本机是「挂住」而不是秒失败）
        let quick = ureq::AgentBuilder::new()
            .timeout_connect(std::time::Duration::from_secs(5))
            .timeout_read(std::time::Duration::from_secs(8))
            .user_agent("MyTranscript-GPUI/0.1")
            .build();
        if let Some(buf) = download(&quick, url) {
            self.store(key, &buf);
            return;
        }
        // 原图床不通：按节目名换 Apple 目录里的同款封面（mzstatic 可直连）
        let proxy = crate::audio::proxy_setting(&self.proxy);
        let agent = ureq::AgentBuilder::new()
            .timeout(std::time::Duration::from_secs(20))
            .user_agent("MyTranscript-GPUI/0.1")
            .build();
        if let Some(buf) = mirror_by_name(&agent, name, &proxy) {
            self.store(key, &buf);
        }
    }

    /// 磁盘上已有的缓存文件（不看内存表）。`remember` 只在内存里登记过，
    /// 而远端图（电台台标等）不在启动 hydrate 名单里：不查磁盘的话每次冷启动都会
    /// 把已经落盘的台标重新下载一遍，再重压、再解码，白烧十几秒 CPU。
    fn disk_path(&self, key: &str) -> Option<PathBuf> {
        let p = dir().join(format!("{}.img", key_of(key)));
        p.exists().then_some(p)
    }

    /// 幂等的远端图抓取：同一 key 每个进程只排队一次，成功后自动 bump 让外壳重绘。
    /// 磁盘上已有缓存时直接登记进内存表并返回，不发请求。
    pub fn ensure_remote(&self, key: &str, url: &str) {
        if url.is_empty() || self.path_of(key).is_some() {
            return;
        }
        if let Some(p) = self.disk_path(key) {
            self.remember(key, p);
            return;
        }
        let mut set = match self.attempted.lock() {
            Ok(s) => s,
            Err(_) => return,
        };
        if !set.insert(key.to_string()) {
            return;
        }
        drop(set);
        let this = self.clone();
        let key = key.to_string();
        let url = url.to_string();
        let key_bg = key.clone();
        let ok = crate::task::net_pool().submit(move || {
            this.fetch_one(&key_bg, &url);
        });
        if !ok && let Ok(mut s) = self.attempted.lock() {
            s.remove(&key);
        }
    }

    /// 给「在线搜索结果 / 手填 RSS」用：先把图下载到本地，成功后注册到 key。
    /// 同步执行（调用点放后台线程里），返回是否成功。
    pub fn fetch_one(&self, key: &str, url: &str) -> bool {
        if url.is_empty() {
            return false;
        }
        if self.path_of(key).is_some() {
            return true;
        }
        if let Some(p) = self.disk_path(key) {
            self.remember(key, p);
            return true;
        }
        let agent = ureq::AgentBuilder::new()
            .timeout(std::time::Duration::from_secs(25))
            .user_agent("MyTranscript-GPUI/0.1")
            .build();
        // cooltv 图床校验 Referer/UA；与电台页面里封面请求保持一致
        let req = if url.contains("cooltv.top") {
            agent
                .get(url)
                .set(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
                )
                .set("Referer", "https://cooltv.top/")
                .set("Accept", "image/*,*/*;q=0.8")
        } else {
            agent.get(url)
        };
        let Ok(resp) = req.call() else {
            return false;
        };
        let mut buf = Vec::new();
        use std::io::Read as _;
        if resp
            .into_reader()
            .take(24 * 1024 * 1024)
            .read_to_end(&mut buf)
            .is_err()
        {
            return false;
        }
        if buf.len() < 512 {
            return false;
        }
        let p = dir().join(format!("{}.img", key_of(key)));
        if std::fs::write(&p, &buf).is_err() {
            return false;
        }
        self.remember(key, p);
        true
    }
}

fn dir() -> PathBuf {
    let d = crate::store::dir().join("art");
    let _ = std::fs::create_dir_all(&d);
    d
}

/// 只读文件头判断图是不是已经 ≤320px：PNG 读 IHDR（24 字节），JPEG 扫到 SOF 段。
/// 其它格式 / 读不到尺寸一律返回 false（交给后台重压成 320 PNG，压完再返回 true）。
fn image_within_320(path: &std::path::Path) -> bool {
    use std::io::Read as _;
    let Ok(mut f) = std::fs::File::open(path) else {
        return false;
    };
    // JPEG 的 SOF 可能排在 EXIF 缩略图之后，读前 256KB 足够覆盖常见封面。
    let mut buf = vec![0u8; 256 * 1024];
    let Ok(n) = f.read(&mut buf) else {
        return false;
    };
    let buf = &buf[..n];
    if buf.len() >= 24 && &buf[..8] == b"\x89PNG\r\n\x1a\n" && &buf[12..16] == b"IHDR" {
        let w = u32::from_be_bytes([buf[16], buf[17], buf[18], buf[19]]);
        let h = u32::from_be_bytes([buf[20], buf[21], buf[22], buf[23]]);
        return w > 0 && h > 0 && w <= 320 && h <= 320;
    }
    jpeg_dimensions(buf).is_some_and(|(w, h)| w > 0 && h > 0 && w <= 320 && h <= 320)
}

/// 从 JPEG 字节流里读 (width, height)：按段扫描直到 SOFn（0xC0–0xCF 去掉 C4/C8/CC）。
fn jpeg_dimensions(buf: &[u8]) -> Option<(u32, u32)> {
    if buf.len() < 4 || buf[0] != 0xFF || buf[1] != 0xD8 {
        return None;
    }
    let mut i = 2usize;
    while i + 4 <= buf.len() {
        if buf[i] != 0xFF {
            i += 1;
            continue;
        }
        let marker = buf[i + 1];
        if marker == 0xFF {
            i += 1;
            continue;
        }
        // 无长度字段的标记：RST0–7、SOI、EOI、TEM
        if marker == 0x01 || (0xD0..=0xD9).contains(&marker) {
            i += 2;
            continue;
        }
        if marker == 0xDA || marker == 0xD9 {
            return None; // 进 SOS 了还没见到 SOF
        }
        let len = u16::from_be_bytes([buf[i + 2], buf[i + 3]]) as usize;
        if len < 2 {
            return None;
        }
        let is_sof = (0xC0..=0xCF).contains(&marker) && !matches!(marker, 0xC4 | 0xC8 | 0xCC);
        if is_sof {
            if i + 9 > buf.len() {
                return None;
            }
            let h = u16::from_be_bytes([buf[i + 5], buf[i + 6]]) as u32;
            let w = u16::from_be_bytes([buf[i + 7], buf[i + 8]]) as u32;
            return Some((w, h));
        }
        i += 2 + len;
    }
    None
}

/// 远端地址 / 名字 → 稳定的文件名（避免中文与 `?` 之类进路径）。
pub fn key_of(url_or_name: &str) -> String {
    mt_core::hash::hash_key(url_or_name)
}

fn download(agent: &ureq::Agent, url: &str) -> Option<Vec<u8>> {
    let req = if url.contains("cooltv.top") {
        agent
            .get(url)
            .set(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
            )
            .set("Referer", "https://cooltv.top/")
            .set("Accept", "image/*,*/*;q=0.8")
    } else {
        agent.get(url)
    };
    let resp = req.call().ok()?;
    let mut buf = Vec::new();
    use std::io::Read as _;
    resp.into_reader()
        .take(24 * 1024 * 1024)
        .read_to_end(&mut buf)
        .ok()?;
    if buf.len() < 512 {
        return None; // 空响应 / 错误页
    }
    Some(buf)
}

fn norm(s: &str) -> String {
    s.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(|c| c.to_lowercase())
        .collect()
}

/// 原图床在本机连不上时（实测 `storage.buzzsprout.com` / `pbcdn1.podbean.com` 全天超时），
/// 按节目名去 Apple 目录找同名节目的 artwork（mzstatic 可直连），找到就缓存到同一个 key。
fn mirror_by_name(agent: &ureq::Agent, name: &str, proxy: &str) -> Option<Vec<u8>> {
    let want = norm(name);
    if want.is_empty() {
        return None;
    }
    let hits = crate::feed::itunes_search(name, proxy).ok()?;
    // 先找名字完全一致的，再退一步找互相包含的（Apple 那边常带副标题）
    let pick = hits.iter().find(|h| norm(&h.name) == want).or_else(|| {
        hits.iter()
            .find(|h| norm(&h.name).contains(&want) || want.contains(&norm(&h.name)))
    })?;
    if pick.art.is_empty() {
        return None;
    }
    download(agent, &pick.art)
}

fn unescape(s: &str) -> String {
    s.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#38;", "&")
        .replace("&apos;", "'")
}

/// 在原始字符串里按 ASCII 大小写不敏感地找标签，返回的索引始终与原文一致。
fn find_ascii_ci(haystack: &str, needle: &str) -> Option<usize> {
    let hb = haystack.as_bytes();
    let nb = needle.as_bytes();
    if nb.is_empty() || nb.len() > hb.len() {
        return None;
    }
    (0..=hb.len() - nb.len()).find(|&i| {
        hb[i..i + nb.len()]
            .iter()
            .zip(nb)
            .all(|(a, b)| a.eq_ignore_ascii_case(b))
    })
}

/// 从 feed XML 里捞 `<itunes:image href>` / `<image><url>`，给手填 RSS 用。
pub fn artwork_in_feed(xml: &str) -> Option<String> {
    for pat in ["itunes:image href=\"", "itunes:image href='"] {
        if let Some(rest) = xml.split(pat).nth(1) {
            let q = if pat.ends_with('"') { '"' } else { '\'' };
            if let Some(url) = rest.split(q).next() {
                let url = unescape(url);
                if url.starts_with("http") {
                    return Some(url);
                }
            }
        }
    }
    for (open, _close) in [
        ("<image>", "</image>"),
        ("<itunes:image", "</itunes:image>"),
    ] {
        if let Some(i) = find_ascii_ci(xml, open) {
            let seg = &xml[i..];
            let seg = mt_core::text::clip_utf8(seg, 1200);
            for tag in ["<url>", "<url><![CDATA["] {
                if let Some(j) = seg.find(tag) {
                    let rest = &seg[j + tag.len()..];
                    let end = rest
                        .find("</url>")
                        .or_else(|| rest.find("]]>"))
                        .unwrap_or(rest.len());
                    let url = unescape(rest[..end].trim());
                    if url.starts_with("http") {
                        return Some(url);
                    }
                }
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn artwork_in_feed_clips_long_unicode_and_matches_ascii_case() {
        // 1200 字节处落在汉字中间，旧实现会 panic。
        let xml = format!("<image>{}", "汉".repeat(500));
        assert_eq!(artwork_in_feed(&xml), None);
        assert_eq!(
            artwork_in_feed("<IMAGE><url>https://img.example/a.jpg</url></IMAGE>").as_deref(),
            Some("https://img.example/a.jpg")
        );
        // 小写化会改变字节长度的字符不能把标签下标带偏。
        assert_eq!(
            artwork_in_feed("İ<image><url>https://img.example/b.jpg</url></image>").as_deref(),
            Some("https://img.example/b.jpg")
        );
    }

    fn test_render(w: u32, h: u32) -> Arc<gpui::RenderImage> {
        let buffer = image::RgbaImage::from_raw(w, h, vec![0u8; (w * h * 4) as usize]).unwrap();
        Arc::new(gpui::RenderImage::new(vec![image::Frame::new(buffer)]))
    }

    #[test]
    fn byte_lru_evicts_least_recently_used_and_respects_budget() {
        let one = ByteLru::bytes_of(&test_render(4, 4));
        assert_eq!(one, 4 * 4 * 4);
        let mut cache = ByteLru::new(one * 2);
        cache.put("a".into(), test_render(4, 4));
        cache.put("b".into(), test_render(4, 4));
        // 访问 a 让它变成最近使用，b 成为最老
        assert!(cache.get("a").is_some());
        cache.put("c".into(), test_render(4, 4));
        assert!(cache.contains("a"));
        assert!(!cache.contains("b"));
        assert!(cache.contains("c"));
        assert_eq!(cache.len(), 2);
        assert_eq!(cache.used_bytes, one * 2);
    }

    #[test]
    fn byte_lru_skips_oversize_and_replaces_same_key_without_double_count() {
        let mut cache = ByteLru::new(128);
        cache.put("small".into(), test_render(4, 4));
        // 单张就超过预算：不缓存，也不清空已有内容
        cache.put("big".into(), test_render(8, 8));
        assert!(cache.contains("small"));
        assert!(!cache.contains("big"));
        assert_eq!(cache.used_bytes, 64);

        // 同 key 覆盖：字节预算不重复累计
        cache.put("small".into(), test_render(4, 8));
        assert_eq!(cache.used_bytes, 128);
        assert_eq!(cache.len(), 1);
    }

    #[test]
    fn shrunk_key_is_not_queued_again_even_if_file_stays_large() {
        // 320px PNG 仍可能 >200KB：压过一次后再看文件大小会无限重压 + 重绘。
        let path =
            std::env::temp_dir().join(format!("myt-art-shrink-test-{}.bin", std::process::id()));
        std::fs::write(&path, vec![0u8; 200_001]).unwrap();
        let art = Art::new();
        assert!(art.should_shrink("k", &path));
        art.mark_shrunk("k");
        assert!(!art.should_shrink("k", &path));
        let _ = std::fs::remove_file(&path);
    }

    #[test]
    fn byte_lru_queue_is_compacted_on_repeated_hits() {
        let one = ByteLru::bytes_of(&test_render(4, 4));
        let mut cache = ByteLru::new(one * 2);
        cache.put("a".into(), test_render(4, 4));
        cache.put("b".into(), test_render(4, 4));
        // 同一批 key 反复命中（重绘中的列表页）：旧实现 queue 只增不减。
        for _ in 0..10_000 {
            assert!(cache.get("a").is_some());
            assert!(cache.get("b").is_some());
        }
        assert!(
            cache.queue.len() <= cache.map.len() * 4 + 64 + 2,
            "queue grew to {}",
            cache.queue.len()
        );
        // 压缩后 LRU 语义不变：a 最近用过，再插入 c 应淘汰 b。
        assert!(cache.get("a").is_some());
        cache.put("c".into(), test_render(4, 4));
        assert!(cache.contains("a"));
        assert!(cache.contains("c"));
        assert!(!cache.contains("b"));
        assert_eq!(cache.used_bytes, one * 2);
    }

    #[test]
    fn jpeg_header_dimensions_are_read_without_decoding_pixels() {
        // 最小 JPEG 头：SOI + APP0(len 4 + 2 pad) + SOF0(8x6, len 11) + EOI
        let mut j = vec![0xFF, 0xD8];
        j.extend_from_slice(&[0xFF, 0xE0, 0x00, 0x04, 0x00, 0x00]);
        j.extend_from_slice(&[
            0xFF, 0xC0, 0x00, 0x0B, 0x08, 0x00, 0x06, 0x00, 0x08, 0x01, 0x01, 0x11, 0x00,
        ]);
        j.extend_from_slice(&[0xFF, 0xD9]);
        assert_eq!(jpeg_dimensions(&j), Some((8, 6)));
        // 1400×1400 的 JPEG 超过 320 → 要交后台压
        let mut big = vec![0xFF, 0xD8];
        big.extend_from_slice(&[
            0xFF, 0xC2, 0x00, 0x11, 0x08, 0x05, 0x78, 0x05, 0x78, 0x03, 0x01, 0x22, 0x00, 0x02,
            0x11, 0x01, 0x03, 0x11, 0x01,
        ]);
        assert_eq!(jpeg_dimensions(&big), Some((1400, 1400)));
        assert_eq!(jpeg_dimensions(b"not a jpeg"), None);
    }

    #[test]
    fn already_320_png_is_not_shrunk_again_even_if_file_is_large() {
        // 进程重启后 shrunk 集合为空：宽高 ≤320 的 PNG 即使 >200KB 也不该再排队重压。
        let path = std::env::temp_dir().join(format!(
            "myt-art-shrink-320-test-{}.png",
            std::process::id()
        ));
        let img = image::RgbaImage::from_pixel(320, 320, image::Rgba([12, 34, 56, 255]));
        img.save_with_format(&path, image::ImageFormat::Png)
            .unwrap();
        let mut f = std::fs::OpenOptions::new()
            .append(true)
            .open(&path)
            .unwrap();
        use std::io::Write as _;
        f.write_all(&vec![0u8; 210_000]).unwrap();
        drop(f);
        let art = Art::new();
        assert!(
            !art.should_shrink("fresh-process-key", &path),
            "320px PNG >200KB must not be queued for re-shrink"
        );
        // 400px 的大图仍应排队压缩。
        let big = std::env::temp_dir().join(format!(
            "myt-art-shrink-400-test-{}.png",
            std::process::id()
        ));
        image::RgbaImage::from_pixel(400, 400, image::Rgba([1, 2, 3, 255]))
            .save_with_format(&big, image::ImageFormat::Png)
            .unwrap();
        let mut f = std::fs::OpenOptions::new().append(true).open(&big).unwrap();
        f.write_all(&vec![0u8; 210_000]).unwrap();
        drop(f);
        assert!(art.should_shrink("fresh-process-big", &big));
        let _ = std::fs::remove_file(&path);
        let _ = std::fs::remove_file(&big);
    }
}
