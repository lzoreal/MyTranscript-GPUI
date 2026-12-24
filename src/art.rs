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

/// 封面补拉的固定并发上限：避免整页几十上百个缺失封面同时起线程把网络/CPU 打满。
const ART_PREFETCH_WORKERS: usize = 6;

/// 各内存位图缓存的字节预算：超出后按 LRU 淘汰最久未用的条目，避免长期运行内存单调上涨。
/// 320px 缩略图一张约 0.4MB（BGRA）；年度榜单「全部」一页最多 266 个不同节目（约 109MB），
/// 预算低于这个数时会在同一帧里把前面的图挤掉、下一帧再全部重新解码，UI 线程直接卡死。
const DECODED_CACHE_BYTES: usize = 160 * 1024 * 1024;
const HERO_CACHE_BYTES: usize = 96 * 1024 * 1024;
const BLURRED_CACHE_BYTES: usize = 8 * 1024 * 1024;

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
        Some(img)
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
    /// 节目详情 hero 用图（720×720；真壳 CSS blur(2.5px) saturate(1.08) brightness(.88)）。
    hero: Arc<Mutex<ByteLru>>,
    /// 已经为 hero 尝试过后台原图下载的 key（成功失败都只试一次）。
    hero_attempted: Arc<Mutex<HashSet<String>>>,
    /// 正在后台压缩的 key，避免同一个文件反复排队。
    shrinking: Arc<Mutex<HashSet<String>>>,
    /// 已经压缩过的 key：320px PNG 仍可能 >200KB，只看文件大小会无限重压 + 重绘。
    shrunk: Arc<Mutex<HashSet<String>>>,
    /// 已尝试过远端抓取的 key（电台台标等），避免每帧重复排队。
    attempted: Arc<Mutex<HashSet<String>>>,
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
            hero: Arc::new(Mutex::new(ByteLru::new(HERO_CACHE_BYTES))),
            hero_attempted: Arc::new(Mutex::new(HashSet::new())),
            shrinking: Arc::new(Mutex::new(HashSet::new())),
            shrunk: Arc::new(Mutex::new(HashSet::new())),
            attempted: Arc::new(Mutex::new(HashSet::new())),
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

    /// 文件 >200KB 才视为可能未压缩的原图；已压过的 key 不再重复排队。
    fn should_shrink(&self, key: &str, path: &std::path::Path) -> bool {
        std::fs::metadata(path).map(|m| m.len()).unwrap_or(0) > 200_000 && !self.is_shrunk(key)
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
        let ok = crate::task::spawn("art-fetch", move || {
            let key = key_bg.clone();
            if let Ok(bytes) = std::fs::read(&path)
                && let Ok(img) = image::load_from_memory(&bytes)
            {
                // 在把原图覆盖成 320px 之前，先留一份 720px 的节目 hero 纹理
                // （真壳 blur(2.5px)+saturate(1.08)+brightness(.88)，只有 3.7MB 级原图
                // 还没被缩掉时才能生成清晰版本）。
                let hp = hero_path(&key);
                if !hp.exists() {
                    let hero_buf = hero_bytes(&img);
                    if std::fs::write(&hp, &hero_buf).is_ok()
                        && let Some(render) = hero_render(hero_buf)
                        && let Ok(mut h) = this.hero.lock()
                    {
                        h.put(key.clone(), render);
                    }
                }
                let img = if img.width() > 320 || img.height() > 320 {
                    img.resize(320, 320, image::imageops::FilterType::Triangle)
                } else {
                    img
                };
                let _ = img.save_with_format(&path, image::ImageFormat::Png);
                this.version.fetch_add(1, Ordering::Relaxed);
            }
            // 压完的 320px PNG 仍可能 >200KB：记下来，下次直接同步解码，别再反复排队 + bump。
            this.mark_shrunk(&key_bg);
            if let Ok(mut s) = this.shrinking.lock() {
                s.remove(&key);
            }
        });
        if !ok && let Ok(mut s) = self.shrinking.lock() {
            s.remove(&key);
        }
    }

    /// 取封面位图：命中缓存直接返回，否则读盘解码一次并记住。
    /// gpui 默认 `AssetSource` 是空的（`impl AssetSource for ()` 永远返回 None），
    /// 所以不能靠 `img(path)` 走资源加载，只能自己解码成 `RenderImage`。
    pub fn bitmap(&self, key: &str) -> Option<Arc<gpui::RenderImage>> {
        if let Ok(mut m) = self.decoded.lock()
            && let Some(img) = m.get(key)
        {
            return Some(img.clone());
        }
        let path = self.path_of(key)?;
        // 大图先甩给后台缩，这一帧不画（避免 UI 线程卡在 3000px 解码上）
        if self.should_shrink(key, &path) {
            self.shrink_in_background(key, path);
            return None;
        }
        let bytes = std::fs::read(path).ok()?;
        let img = image::load_from_memory(&bytes).ok()?;
        // 原图多是 3000×3000（一张 36MB），UI 最大只画 300px，先缩到 320 再解码成 BGRA，
        // 否则几十张封面会把内存直接顶到 GB 级（实测 954MB 时黑屏）。
        let img = if img.width() > 320 || img.height() > 320 {
            img.resize(320, 320, image::imageops::FilterType::Triangle)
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
        let frame = image::Frame::new(buffer);
        let render = Arc::new(gpui::RenderImage::new(vec![frame]));
        if let Ok(mut m) = self.decoded.lock() {
            m.put(key.to_string(), render.clone());
        }
        Some(render)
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

    /// 节目详情页全幅 hero 纹理：与真壳 `#page-podcast .show-hero .pod-art img`
    /// 的 `filter: blur(2.5px) saturate(1.08) brightness(0.88)` 等价（720×720 预烘）。
    /// 有本地 720 纹理直接读；没有就先从 320 封面兜底生成（不落盘），同时由
    /// [`ensure_hero`] 在后台拉原图生成清晰版并 bump 重绘。
    pub fn hero(&self, key: &str) -> Option<Arc<gpui::RenderImage>> {
        if let Ok(mut m) = self.hero.lock()
            && let Some(img) = m.get(key)
        {
            return Some(img.clone());
        }
        let hp = hero_path(key);
        if let Ok(bytes) = std::fs::read(&hp)
            && let Some(render) = hero_render(bytes)
        {
            if let Ok(mut m) = self.hero.lock() {
                m.put(key.to_string(), render.clone());
            }
            return Some(render);
        }
        let path = self.path_of(key)?;
        if self.should_shrink(key, &path) {
            self.shrink_in_background(key, path);
            return None;
        }
        let bytes = std::fs::read(path).ok()?;
        let img = image::load_from_memory(&bytes).ok()?;
        let render = hero_render(hero_bytes(&img))?;
        if let Ok(mut m) = self.hero.lock() {
            m.put(key.to_string(), render.clone());
        }
        Some(render)
    }

    /// 后台把真实原图拉回来生成 720 hero（现有缓存可能只剩 320 小图）。
    pub fn ensure_hero(&self, key: &str, url: &str) {
        if url.is_empty() || hero_path(key).exists() {
            return;
        }
        let mut set = match self.hero_attempted.lock() {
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
        let ok = crate::task::spawn("art-hero", move || {
            let key = key_bg;
            if hero_path(&key).exists() {
                return;
            }
            let agent = ureq::AgentBuilder::new()
                .timeout_connect(std::time::Duration::from_secs(5))
                .timeout_read(std::time::Duration::from_secs(18))
                .user_agent("MyTranscript-GPUI/0.1")
                .build();
            let Some(buf) = download(&agent, &url) else {
                return;
            };
            let Ok(img) = image::load_from_memory(&buf) else {
                return;
            };
            let bytes = hero_bytes(&img);
            let hp = hero_path(&key);
            if std::fs::write(&hp, &bytes).is_ok()
                && let Some(render) = hero_render(bytes)
            {
                if let Ok(mut m) = this.hero.lock() {
                    m.put(key, render);
                }
                this.version.fetch_add(1, Ordering::Relaxed);
            }
        });
        if !ok && let Ok(mut s) = self.hero_attempted.lock() {
            s.remove(&key);
        }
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
        let total = pending.len();
        let worker_count = total.min(ART_PREFETCH_WORKERS);
        let queue = Arc::new(Mutex::new(pending));
        let mut started = 0usize;
        // 固定 6 个 worker 从共享队列取任务：慢图床（25s 超时）仍不会堵住后面的任务，
        // 也不会因为缺失封面很多而无限起线程。按显示顺序取队头，首屏优先出图。
        for _ in 0..worker_count {
            let this = self.clone();
            let queue = queue.clone();
            let spawned = crate::task::spawn("art-prefetch", move || {
                loop {
                    let job = match queue.lock() {
                        Ok(mut q) => q.pop_front(),
                        Err(_) => None,
                    };
                    let Some((key, url, name)) = job else {
                        break;
                    };
                    this.prefetch_cover(&key, &url, &name);
                }
            });
            if spawned {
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

    /// 幂等的远端图抓取：同一 key 每个进程只排队一次，成功后自动 bump 让外壳重绘。
    pub fn ensure_remote(&self, key: &str, url: &str) {
        if url.is_empty() || self.path_of(key).is_some() {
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
        let ok = crate::task::spawn("art-remote", move || {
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

const HERO_W: u32 = 720;
const HERO_H: u32 = 720;
const HERO_BYTES: usize = (HERO_W * HERO_H * 4) as usize;

fn hero_path(key: &str) -> PathBuf {
    // v2：旧缓存是按 2.5px 强模糊预烘的，节目页 hero 放大后会糊成一团色块；
    // 换路径让旧缓存自动失效，重新从原图生成更清晰的低模糊 hero。
    dir().join(format!("hero2-{}.raw", key_of(key)))
}

/// 预烘真壳 hero 滤镜：低模糊 / saturate(1.08) / brightness(.88)。
/// 720 纹理铺到 ~960 逻辑宽，sigma 降到 1.0px，保留封面轮廓与人物五官，
/// 不再为了「背景感」把人像糊成巨大色块。
fn hero_bytes(img: &image::DynamicImage) -> Vec<u8> {
    let rgba = img
        .resize_exact(HERO_W, HERO_H, image::imageops::FilterType::Triangle)
        .to_rgba8();
    let blurred = image::imageops::blur(&rgba, 1.0);
    let mut buf = blurred.into_raw();
    for px in buf.as_chunks_mut::<4>().0 {
        let r = px[0] as f32;
        let g = px[1] as f32;
        let b = px[2] as f32;
        let l = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        let adj = |c: f32| (((l + (c - l) * 1.08) * 0.88).clamp(0., 255.)) as u8;
        let (nr, ng, nb) = (adj(r), adj(g), adj(b));
        // RenderImage 要 BGRA
        px[0] = nb;
        px[1] = ng;
        px[2] = nr;
    }
    buf
}

fn hero_render(buf: Vec<u8>) -> Option<Arc<gpui::RenderImage>> {
    if buf.len() != HERO_BYTES {
        return None;
    }
    let buffer = image::RgbaImage::from_raw(HERO_W, HERO_H, buf)?;
    Some(Arc::new(gpui::RenderImage::new(vec![image::Frame::new(
        buffer,
    )])))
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
        let path = std::env::temp_dir().join(format!(
            "myt-art-shrink-test-{}.bin",
            std::process::id()
        ));
        std::fs::write(&path, vec![0u8; 200_001]).unwrap();
        let art = Art::new();
        assert!(art.should_shrink("k", &path));
        art.mark_shrunk("k");
        assert!(!art.should_shrink("k", &path));
        let _ = std::fs::remove_file(&path);
    }
}
