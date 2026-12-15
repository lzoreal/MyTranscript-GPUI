//! 在线检索的全局槽位：一次只跑一个搜索，结果给 UI 轮询。

use super::*;

static SEARCH: std::sync::OnceLock<std::sync::Mutex<Option<Vec<Rank>>>> =
    std::sync::OnceLock::new();
static SEARCH_TERM: std::sync::OnceLock<std::sync::Mutex<String>> = std::sync::OnceLock::new();
static SEARCH_BUSY: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

fn search_slot() -> &'static std::sync::Mutex<Option<Vec<Rank>>> {
    SEARCH.get_or_init(|| std::sync::Mutex::new(None))
}

pub fn search_cached() -> Option<Vec<Rank>> {
    search_slot().lock().ok().and_then(|g| g.clone())
}

pub fn search_busy() -> bool {
    SEARCH_BUSY.load(std::sync::atomic::Ordering::Relaxed)
}

pub fn search_term() -> String {
    SEARCH_TERM
        .get_or_init(|| std::sync::Mutex::new(String::new()))
        .lock()
        .map(|s| s.clone())
        .unwrap_or_default()
}

/// 发起一次检索（后台线程；同一个词重复点不会重复发）。
pub fn run_search(term: &str) {
    let term = term.trim().to_string();
    if term.is_empty() {
        return;
    }
    if SEARCH_BUSY.swap(true, std::sync::atomic::Ordering::SeqCst) {
        return;
    }
    if let Ok(mut s) = SEARCH_TERM
        .get_or_init(|| std::sync::Mutex::new(String::new()))
        .lock()
    {
        *s = term.clone();
    }
    if let Ok(mut g) = search_slot().lock() {
        *g = None;
    }
    crate::task::spawn("feed-search", move || {
        let mut rows: Vec<Rank> = match itunes_search(&term) {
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
        if rows.is_empty() {
            rows = Vec::new();
        }
        if let Ok(mut g) = search_slot().lock() {
            *g = Some(rows);
        }
        SEARCH_BUSY.store(false, std::sync::atomic::Ordering::Relaxed);
        crate::art::bump();
    });
}
