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
    top_genre: Arc<AtomicU32>,
    radio: Arc<Mutex<Option<Vec<Station>>>>,
    radio_loading: Arc<AtomicBool>,
    search: Arc<Mutex<Option<Vec<Rank>>>>,
    search_term: Arc<Mutex<String>>,
    search_busy: Arc<AtomicBool>,
}

impl Default for FeedService {
    fn default() -> Self {
        Self::new()
    }
}

impl FeedService {
    pub fn new() -> Self {
        Self {
            top: Arc::new(Mutex::new(None)),
            top_loading: Arc::new(AtomicBool::new(false)),
            top_genre: Arc::new(AtomicU32::new(u32::MAX)),
            radio: Arc::new(Mutex::new(None)),
            radio_loading: Arc::new(AtomicBool::new(false)),
            search: Arc::new(Mutex::new(None)),
            search_term: Arc::new(Mutex::new(String::new())),
            search_busy: Arc::new(AtomicBool::new(false)),
        }
    }

    // —— 榜单（发现页 排行榜） ——

    pub fn top_cached(&self) -> Option<Vec<Rank>> {
        self.top.lock().ok().and_then(|g| g.clone())
    }

    pub fn top_loading(&self) -> bool {
        self.top_loading.load(Ordering::Relaxed)
    }

    /// 首次进发现页 / 换分类时后台拉一次（失败也记成空，不要每次重试）。
    pub fn ensure_top(&self, genre: u32) {
        let done = self.top_cached().is_some() && self.top_genre.load(Ordering::Relaxed) == genre;
        if done || self.top_loading() {
            return;
        }
        if self
            .top_loading
            .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
            .is_err()
        {
            return;
        }
        self.top_genre.store(genre, Ordering::Relaxed);
        if let Ok(mut g) = self.top.lock() {
            *g = None; // 换分类时先清空，UI 回到「正在读取」
        }
        let me = self.clone();
        crate::task::spawn("feed-rank", move || {
            let rows = feed::fetch_top("cn", genre);
            crate::log_debug!("feed", "榜单 cn/{genre} -> {} 条", rows.len());
            for r in rows.iter().take(6) {
                if !r.art.is_empty() {
                    let _ = crate::art::fetch_one(&r.name, &r.art);
                }
            }
            if let Ok(mut g) = me.top.lock() {
                *g = Some(rows);
            }
            me.top_loading.store(false, Ordering::Relaxed);
            crate::art::bump();
        });
    }

    /// 「刷新」：清掉缓存强制重拉（分类 0 = 总榜）。
    pub fn force_top(&self, genre: u32) {
        if let Ok(mut g) = self.top.lock() {
            *g = None;
        }
        self.top_genre.store(u32::MAX, Ordering::Relaxed);
        self.ensure_top(genre);
    }

    // —— 电台（radio-browser 公开目录） ——

    pub fn radio_cached(&self) -> Option<Vec<Station>> {
        self.radio.lock().ok().and_then(|g| g.clone())
    }

    pub fn radio_loading(&self) -> bool {
        self.radio_loading.load(Ordering::Relaxed)
    }

    pub fn ensure_radio(&self) {
        if self.radio_cached().is_some() || self.radio_loading() {
            return;
        }
        if self
            .radio_loading
            .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
            .is_err()
        {
            return;
        }
        let me = self.clone();
        crate::task::spawn("feed-radio", move || {
            let rows = feed::fetch_radio();
            crate::log_debug!("feed", "电台 -> {} 条", rows.len());
            if let Ok(mut g) = me.radio.lock() {
                *g = Some(rows);
            }
            me.radio_loading.store(false, Ordering::Relaxed);
            crate::art::bump();
        });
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
        crate::task::spawn("feed-search", move || {
            let rows: Vec<Rank> = match feed::itunes_search(&term) {
                Ok(hits) => hits
                    .into_iter()
                    .map(|h| Rank {
                        name: h.name,
                        artist: h.author,
                        genre: String::new(),
                        art: h.art,
                        feed: h.feed,
                    })
                    .collect(),
                Err(_) => Vec::new(),
            };
            for r in rows.iter().take(8) {
                if !r.art.is_empty() {
                    let _ = crate::art::fetch_one(&r.name, &r.art);
                }
            }
            crate::log_debug!("feed", "搜索「{term}」-> {} 条", rows.len());
            if let Ok(mut g) = me.search.lock() {
                *g = Some(rows);
            }
            me.search_busy.store(false, Ordering::Relaxed);
            crate::art::bump();
        });
    }
}
