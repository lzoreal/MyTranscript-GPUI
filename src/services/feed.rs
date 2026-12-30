//! 在线目录（榜单 / 电台 / 搜索）的缓存与后台拉取。
//!
//! 之前这些状态是 `feed.rs` 里的 `static OnceLock<Mutex<..>>` + 全局原子位，
//! 每个页面都能改、谁都在重置，调试时根本说不清谁把 `top` 清空了。
//! 现在统一收进 `FeedService`：一个实例跟着 `AppState` 走（`rt.feed`），
//! 网络与解析仍留在 `crate::feed`（纯函数、不持状态）。

use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Arc, Mutex};

use crate::feed::{self, Rank, Station};

/// 发现页的榜单 / 电台 / 搜索三份缓存 + 各自的「正在拉」标志。
#[derive(Clone)]
pub struct FeedService {
    top: Arc<Mutex<Option<Vec<Rank>>>>,
    top_loading: Arc<AtomicBool>,
    top_region: Arc<Mutex<String>>,
    top_genre: Arc<AtomicU32>,
    top_gen: Arc<AtomicU32>,
    top_unresolved: Arc<AtomicU32>,
    top_updated: Arc<Mutex<String>>,
    radio: Arc<Mutex<Option<Vec<Station>>>>,
    radio_loading: Arc<AtomicBool>,
    radio_req: Arc<Mutex<String>>,
    radio_key: Arc<Mutex<String>>,
    radio_err: Arc<Mutex<String>>,
    radio_gen: Arc<AtomicU32>,
    /// 电台缓存内容版本：只有它变了，电台页才需要把 `FeedService` 的目录行拷进 `Library`。
    /// 以前页面每帧无条件 clear + clone 370 条台站（稳态构树 13ms/帧），真正变化的只有拉取完成那一次。
    radio_ver: Arc<AtomicU32>,
    search: Arc<Mutex<Option<Vec<Rank>>>>,
    search_term: Arc<Mutex<String>>,
    search_busy: Arc<AtomicBool>,
    /// 封面缓存句柄（后台线程靠它补拉封面 / 戳版本）。
    art: crate::art::Art,
    /// 与 `Audio` 共享的代理设置句柄（CORS 模板 / 普通代理）。
    proxy: crate::audio::Proxy,
}

impl FeedService {
    pub fn new(art: crate::art::Art, proxy: crate::audio::Proxy) -> Self {
        Self {
            top: Arc::new(Mutex::new(None)),
            top_loading: Arc::new(AtomicBool::new(false)),
            top_region: Arc::new(Mutex::new("cn".into())),
            top_genre: Arc::new(AtomicU32::new(u32::MAX)),
            top_gen: Arc::new(AtomicU32::new(0)),
            top_unresolved: Arc::new(AtomicU32::new(0)),
            top_updated: Arc::new(Mutex::new(String::new())),
            radio: Arc::new(Mutex::new(None)),
            radio_loading: Arc::new(AtomicBool::new(false)),
            radio_req: Arc::new(Mutex::new(String::new())),
            radio_key: Arc::new(Mutex::new(String::new())),
            radio_err: Arc::new(Mutex::new(String::new())),
            radio_gen: Arc::new(AtomicU32::new(0)),
            radio_ver: Arc::new(AtomicU32::new(0)),
            search: Arc::new(Mutex::new(None)),
            search_term: Arc::new(Mutex::new(String::new())),
            search_busy: Arc::new(AtomicBool::new(false)),
            art,
            proxy,
        }
    }

    // —— 榜单（发现页 排行榜） ——

    pub fn top_cached(&self) -> Option<Vec<Rank>> {
        self.top.lock().ok().and_then(|g| g.clone())
    }

    pub fn top_loading(&self) -> bool {
        self.top_loading.load(Ordering::Relaxed)
    }

    pub fn top_unresolved(&self) -> u32 {
        self.top_unresolved.load(Ordering::Relaxed)
    }

    pub fn top_updated(&self) -> String {
        self.top_updated
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default()
    }

    /// 首次进发现页 / 换分类 / 换地区时后台拉一次（失败也记成空，不要每次重试）。
    pub fn ensure_top(&self, genre: u32) {
        self.ensure_top_in("cn", genre);
    }

    pub fn ensure_top_in(&self, region: &str, genre: u32) {
        let same_key = self.top_genre.load(Ordering::Relaxed) == genre
            && self
                .top_region
                .lock()
                .map(|r| r.as_str() == region)
                .unwrap_or(false);
        let loaded = self.top_cached().is_some();
        if same_key && (loaded || self.top_loading()) {
            return;
        }
        let serial = self.top_gen.fetch_add(1, Ordering::SeqCst) + 1;
        if let Ok(mut r) = self.top_region.lock() {
            *r = region.to_string();
        }
        self.top_genre.store(genre, Ordering::Relaxed);
        if let Ok(mut g) = self.top.lock() {
            *g = None; // 换分类/地区时先清空，UI 回到「正在读取」
        }
        self.top_unresolved.store(0, Ordering::Relaxed);
        if let Ok(mut u) = self.top_updated.lock() {
            u.clear();
        }
        self.top_loading.store(true, Ordering::SeqCst);
        self.art.bump();
        let me = self.clone();
        let region = region.to_string();
        let px = crate::audio::proxy_setting(&self.proxy);
        let ok = crate::task::net_pool().submit(move || {
            let got = feed::fetch_top(&region, genre, &px);
            if me.top_gen.load(Ordering::SeqCst) != serial {
                return;
            }
            let rows = got.rows;
            crate::log_debug!("feed", "榜单 {region}/{genre} -> {} 条", rows.len());
            let art_jobs: Vec<(String, String)> = rows
                .iter()
                .take(12)
                .filter(|r| !r.art.is_empty())
                .map(|r| (r.name.clone(), r.art.clone()))
                .collect();
            if let Ok(mut g) = me.top.lock() {
                *g = Some(rows);
            }
            me.top_unresolved
                .store(got.unresolved as u32, Ordering::Relaxed);
            let secs = std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_secs() as i64)
                .unwrap_or(0)
                + 8 * 3600;
            let hhmm = format!("{:02}:{:02}", (secs % 86400) / 3600, (secs % 3600) / 60);
            if let Ok(mut u) = me.top_updated.lock() {
                *u = hhmm;
            }
            me.top_loading.store(false, Ordering::SeqCst);
            me.art.bump();
            // 封面下载不阻塞榜单出现：先发布条目，再在另一条后台任务里补封面。
            let art_me = me;
            crate::task::net_pool().submit(move || {
                for (name, url) in art_jobs {
                    let _ = art_me.art.fetch_one(&name, &url);
                }
                art_me.art.bump();
            });
        });
        if !ok {
            self.top_loading.store(false, Ordering::SeqCst);
            self.art.bump();
        }
    }

    pub fn force_top_in(&self, region: &str, genre: u32) {
        if let Ok(mut g) = self.top.lock() {
            *g = None;
        }
        self.top_genre.store(u32::MAX, Ordering::Relaxed);
        self.ensure_top_in(region, genre);
    }

    // —— 电台（radio-browser 公开目录） ——

    pub fn radio_cached(&self) -> Option<Vec<Station>> {
        self.radio.lock().ok().and_then(|g| g.clone())
    }

    /// 只检查电台目录是否已缓存，避免每帧 clone 整个目录（37k 台）。
    pub fn radio_has_cache(&self) -> bool {
        self.radio.lock().map(|g| g.is_some()).unwrap_or(false)
    }

    pub fn radio_loading(&self) -> bool {
        self.radio_loading.load(Ordering::Relaxed)
    }

    pub fn radio_key(&self) -> String {
        self.radio_key.lock().map(|k| k.clone()).unwrap_or_default()
    }

    pub fn radio_err(&self) -> String {
        self.radio_err.lock().map(|e| e.clone()).unwrap_or_default()
    }

    /// 电台缓存内容版本（变化即意味着 `radio_cached()` 的结果可能不同）。
    pub fn radio_ver(&self) -> u32 {
        self.radio_ver.load(Ordering::SeqCst)
    }

    pub fn ensure_radio_key(&self, key: &str, url: &str) {
        if key.is_empty() || url.is_empty() {
            return;
        }
        let req = self.radio_req.lock().map(|k| k.clone()).unwrap_or_default();
        if req == key {
            let loaded = self.radio_has_cache()
                && self.radio_key() == key
                && self.radio_err().is_empty();
            if self.radio_loading() || loaded || !self.radio_err().is_empty() {
                return;
            }
        }
        self.start_radio(key, url);
    }

    /// 截图 / 自动化预拉：把同步拉到的目录直接灌进缓存，页面无需再拉一遍。
    pub fn seed_radio(&self, key: &str, rows: Vec<Station>) {
        if key.is_empty() {
            return;
        }
        self.radio_gen.fetch_add(1, Ordering::SeqCst);
        self.radio_loading.store(false, Ordering::SeqCst);
        if let Ok(mut err) = self.radio_err.lock() {
            err.clear();
        }
        if let Ok(mut req) = self.radio_req.lock() {
            *req = key.to_string();
        }
        if rows.is_empty() {
            if let Ok(mut g) = self.radio.lock() {
                *g = None;
            }
            if let Ok(mut e) = self.radio_err.lock() {
                *e = "电台目录暂时取不回来，可能是网络或服务限制，请稍后重试。".into();
            }
        } else {
            if let Ok(mut k) = self.radio_key.lock() {
                *k = key.to_string();
            }
            if let Ok(mut g) = self.radio.lock() {
                *g = Some(rows);
            }
        }
        self.radio_ver.fetch_add(1, Ordering::SeqCst);
        self.art.bump();
    }

    /// 点「刷新 / 重试」：无视错误与缓存强制重拉。
    pub fn force_radio_key(&self, key: &str, url: &str) {
        if !key.is_empty() && !url.is_empty() {
            self.start_radio(key, url);
        }
    }

    fn start_radio(&self, key: &str, url: &str) {
        let serial = self.radio_gen.fetch_add(1, Ordering::SeqCst) + 1;
        if let Ok(mut req) = self.radio_req.lock() {
            *req = key.to_string();
        }
        if let Ok(mut err) = self.radio_err.lock() {
            err.clear();
        }
        if let Ok(mut g) = self.radio.lock() {
            *g = None;
        }
        self.radio_loading.store(true, Ordering::SeqCst);
        self.radio_ver.fetch_add(1, Ordering::SeqCst);
        self.art.bump();
        let me = self.clone();
        let key = key.to_string();
        let url = url.to_string();
        // 目录拉取是阻塞网络任务 → 网络池（不再单起一条线程）。
        let ok = crate::task::net_pool().submit(move || {
            let rows = feed::fetch_radio_url(&url);
            if me.radio_gen.load(Ordering::SeqCst) != serial {
                return;
            }
            crate::log_debug!("feed", "电台 {key} -> {} 条", rows.len());
            if rows.is_empty() {
                if let Ok(mut e) = me.radio_err.lock() {
                    *e = "电台目录暂时取不回来，可能是网络或服务限制，请稍后重试。".into();
                }
            } else {
                if let Ok(mut g) = me.radio.lock() {
                    *g = Some(rows);
                }
                if let Ok(mut k) = me.radio_key.lock() {
                    *k = key;
                }
            }
            me.radio_loading.store(false, Ordering::SeqCst);
            me.radio_ver.fetch_add(1, Ordering::SeqCst);
            me.art.bump();
        });
        if !ok {
            self.radio_loading.store(false, Ordering::SeqCst);
            if let Ok(mut e) = self.radio_err.lock() {
                *e = "起后台线程失败，请重试".into();
            }
            self.radio_ver.fetch_add(1, Ordering::SeqCst);
            self.art.bump();
        }
    }

    // —— 全网搜索（Apple Podcasts 目录） ——

    pub fn search_cached(&self) -> Option<Vec<Rank>> {
        self.search.lock().ok().and_then(|g| g.clone())
    }

    pub fn search_busy(&self) -> bool {
        self.search_busy.load(Ordering::Relaxed)
    }

    pub fn search_term(&self) -> String {
        self.search_term
            .lock()
            .map(|s| s.clone())
            .unwrap_or_default()
    }

    /// 发起一次检索（后台线程；同一个词重复点不会重复发）。
    pub fn run_search(&self, term: &str) {
        let term = term.trim().to_string();
        if term.is_empty() {
            return;
        }
        if self.search_busy.swap(true, Ordering::SeqCst) {
            return;
        }
        if let Ok(mut s) = self.search_term.lock() {
            *s = term.clone();
        }
        if let Ok(mut g) = self.search.lock() {
            *g = None;
        }
        let me = self.clone();
        let px = crate::audio::proxy_setting(&self.proxy);
        let ok = crate::task::net_pool().submit(move || {
            let rows: Vec<Rank> = match feed::itunes_search(&term, &px) {
                Ok(hits) => hits
                    .into_iter()
                    .map(|h| Rank {
                        name: h.name,
                        artist: h.author,
                        genre: String::new(),
                        art: h.art,
                        feed: h.feed,
                        count: h.count,
                    })
                    .collect(),
                Err(_) => Vec::new(),
            };
            for r in rows.iter().take(8) {
                if !r.art.is_empty() {
                    let _ = me.art.fetch_one(&r.name, &r.art);
                }
            }
            crate::log_debug!("feed", "搜索「{term}」-> {} 条", rows.len());
            if let Ok(mut g) = me.search.lock() {
                *g = Some(rows);
            }
            me.search_busy.store(false, Ordering::Relaxed);
            me.art.bump();
        });
        if !ok {
            self.search_busy.store(false, Ordering::SeqCst);
            self.art.bump();
        }
    }
}
