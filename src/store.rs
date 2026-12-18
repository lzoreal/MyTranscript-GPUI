//! 本地持久化（IO 边界）：`%LOCALAPPDATA%\myt-gpui\state.json`。
//!
//! 存档形状、版本号与迁移规则在 `mt-core::store`；这里只做：
//! - 决定路径；
//! - 原子写（tmp → 备份上一版 → rename）；
//! - 坏档隔离（改名 `state.json.bad-<ts>`，不静默丢数据）。

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

pub use mt_core::rules::{
    RuleCtx, RuleSort, RuleStatus, ShowGroup, SmartRule, apply_rule, group_filter,
};
pub use mt_core::store::{
    AdEdit, BITE_MAX, BITE_SPAN, Bite, Bookmark, ContMode, CueFav, EXCERPT_MAX, Excerpt, InboxItem,
    LangMode, ListenEntry, NoteSaved, PlItemSaved, PlaylistSaved, PosItem, QueueOrder, SCHEMA,
    Saved, ShowPref, SkipLevel, StudyLang, ThemeKind, ThemePack, VideoItem, migrate, parse,
};
pub use mt_core::study::{STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING, Stats, Study, VocabItem};

/// 存档目录。`MYT_STATE_DIR` 可把它整体指到别处 —— 自动化验收要验「点了真的落盘」，
/// 不能拿用户自己的存档当靶子（配合 `MYT_WRITE=1` 才允许在注入模式下写档）。
///
/// 路径在进程内只解析一次（首次调用），之后所有 `store::dir()` 都是纯内存读，
/// 不在每个渲染/IO 调用里反复读环境变量与 `create_dir_all`。
pub fn dir() -> PathBuf {
    static DIR: OnceLock<PathBuf> = OnceLock::new();
    DIR.get_or_init(|| {
        let p = if let Some(d) = crate::probe::var_os("MYT_STATE_DIR") {
            PathBuf::from(d)
        } else {
            std::env::var("LOCALAPPDATA")
                .map(PathBuf::from)
                .unwrap_or_else(|_| std::env::temp_dir())
                .join("myt-gpui")
        };
        let _ = fs::create_dir_all(&p);
        p
    })
    .clone()
}

pub fn path() -> PathBuf {
    dir().join("state.json")
}

pub fn load() -> Option<Saved> {
    load_from(&path())
}

/// 读档：先按版本迁移，再反序列化。
/// 解析失败**不静默丢掉用户数据**，而是把原文件改名成 `state.json.bad-<时间戳>` 留证。
pub fn load_from(p: &std::path::Path) -> Option<Saved> {
    let raw = fs::read_to_string(p).ok()?;
    match parse(&raw) {
        Ok(v) => Some(v),
        Err(e) => {
            let stamp = std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_secs())
                .unwrap_or(0);
            let bad = p.with_extension(format!("json.bad-{stamp}"));
            let _ = fs::write(&bad, &raw);
            crate::log_warn!(
                "store",
                "state.json 解析失败（{e}），原档保留在 {}",
                bad.display()
            );
            None
        }
    }
}

/// 学习缓存 + 问答线程：`study-cache.json`（与 `state.json` 分离，见 `mt-core::study_store`）。
pub fn study_path() -> PathBuf {
    dir().join("study-cache.json")
}

/// 读学习缓存。解析失败按坏档处理（留 `.bad-<ts>`），返回空档 —— 缓存丢了只等于重算一次。
pub fn study_load() -> mt_core::study_store::StudyStore {
    let p = study_path();
    let Ok(raw) = fs::read_to_string(&p) else {
        return mt_core::study_store::StudyStore::default();
    };
    match mt_core::study_store::StudyStore::parse(&raw) {
        Ok(v) => v,
        Err(e) => {
            let stamp = now_stamp();
            let bad = p.with_extension(format!("json.bad-{stamp}"));
            let _ = fs::write(&bad, &raw);
            crate::log_warn!(
                "store",
                "study-cache.json 解析失败（{e}），原文保留在 {}",
                bad.display()
            );
            mt_core::study_store::StudyStore::default()
        }
    }
}

pub fn study_save(v: &mt_core::study_store::StudyStore) -> crate::error::AppResult<()> {
    study_save_at(&dir(), v)
}

/// 显式指定目录写学习缓存（写线程 / 单测用，不依赖全局路径）。
pub fn study_save_at(
    dir: &Path,
    v: &mt_core::study_store::StudyStore,
) -> crate::error::AppResult<()> {
    let _ = fs::create_dir_all(dir);
    let p = dir.join("study-cache.json");
    let tmp = p.with_extension("json.tmp");
    fs::write(&tmp, v.to_json())?;
    fs::rename(&tmp, p)?;
    Ok(())
}

fn now_stamp() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

/// 节目页按需加载的完整 feed 本地缓存有效期（对齐真壳 IndexedDB XML 缓存的 6h）。
pub const SHOW_FEED_TTL: u64 = 6 * 3600;

#[derive(serde::Serialize, serde::Deserialize)]
struct ShowFeedFile {
    slug: String,
    fetched_at: u64,
    episodes: Vec<mt_core::models::Episode>,
}

fn show_feed_key(slug: &str) -> String {
    use std::hash::{Hash, Hasher};
    let mut h = std::collections::hash_map::DefaultHasher::new();
    slug.hash(&mut h);
    format!("{:016x}", h.finish())
}

/// 完整 feed 缓存文件：完整单集 JSON 单独存放，不把几百集塞进 `state.json`。
pub fn show_feed_save(slug: &str, eps: &[mt_core::models::Episode]) -> crate::error::AppResult<()> {
    show_feed_save_at(&dir(), slug, eps, now_stamp())
}

pub fn show_feed_save_at(
    dir: &Path,
    slug: &str,
    eps: &[mt_core::models::Episode],
    now: u64,
) -> crate::error::AppResult<()> {
    let sub = dir.join("show-feeds");
    let _ = fs::create_dir_all(&sub);
    let p = sub.join(format!("{}.json", show_feed_key(slug)));
    let tmp = p.with_extension("json.tmp");
    let doc = ShowFeedFile {
        slug: slug.to_string(),
        fetched_at: now,
        episodes: eps.to_vec(),
    };
    fs::write(&tmp, serde_json::to_string(&doc)?)?;
    fs::rename(&tmp, p)?;
    Ok(())
}

/// 启动时加载仍在有效期内的完整 feed 缓存；过期条目忽略（下次点按钮再拉）。
pub fn show_feeds_load_fresh() -> std::collections::HashMap<String, Vec<mt_core::models::Episode>> {
    show_feeds_load_at(&dir(), now_stamp())
}

pub fn show_feeds_load_at(
    dir: &Path,
    now: u64,
) -> std::collections::HashMap<String, Vec<mt_core::models::Episode>> {
    let mut out = std::collections::HashMap::new();
    let Ok(rd) = fs::read_dir(dir.join("show-feeds")) else {
        return out;
    };
    for entry in rd.flatten() {
        let p = entry.path();
        if p.extension().and_then(|e| e.to_str()) != Some("json") {
            continue;
        }
        let Ok(raw) = fs::read_to_string(&p) else {
            continue;
        };
        let Ok(doc) = serde_json::from_str::<ShowFeedFile>(&raw) else {
            crate::log_debug!("store", "show-feeds 缓存解析失败，忽略：{}", p.display());
            continue;
        };
        if now >= doc.fetched_at && now - doc.fetched_at <= SHOW_FEED_TTL && !doc.slug.is_empty() {
            out.insert(doc.slug, doc.episodes);
        }
    }
    out
}

pub fn save(v: &Saved) -> crate::error::AppResult<()> {
    save_at(&dir(), v)
}

/// 显式指定目录原子写档（写线程 / 单测用，不依赖全局路径）。
pub fn save_at(dir: &Path, v: &Saved) -> crate::error::AppResult<()> {
    let _ = fs::create_dir_all(dir);
    let raw = serde_json::to_string_pretty(v)?;
    let p = dir.join("state.json");
    let tmp = p.with_extension("json.tmp");
    fs::write(&tmp, raw)?;
    // 覆盖前留一份上一版，坏档也能回退
    if p.exists() {
        fs::copy(&p, p.with_extension("json.bak"))?;
    }
    fs::rename(&tmp, p)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 坏档：返回 None，并把原文留成 .bad-<ts>，而不是直接覆盖丢掉。
    #[test]
    fn broken_doc_is_quarantined() {
        let dir = std::env::temp_dir().join(format!("myt-store-test-{}", std::process::id()));
        let _ = fs::create_dir_all(&dir);
        let p = dir.join("state.json");
        fs::write(&p, "{ 这不是 json ").unwrap();
        assert!(load_from(&p).is_none());
        let kept: Vec<_> = fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| {
                e.file_name()
                    .to_string_lossy()
                    .starts_with("state.json.bad-")
            })
            .collect();
        assert_eq!(kept.len(), 1, "坏档必须留一份原文");
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn show_feed_cache_roundtrip_and_expires() {
        let dir = std::env::temp_dir().join(format!("myt-feedcache-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let ep = mt_core::models::Episode {
            id: "g1".into(),
            show: "Show".into(),
            slug: "99%-invisible".into(),
            title: "Ep".into(),
            date: "11月9日".into(),
            stamp: (2026, 11, 9),
            seconds: 120,
            desc: String::new(),
            audio_url: "https://cdn.example/a.mp3".into(),
            transcript_url: String::new(),
            persons: Vec::new(),
            video_url: String::new(),
            alternates: Vec::new(),
            chapters: Vec::new(),
            chapters_url: String::new(),
        };
        let t0 = 1_700_000_000u64;
        show_feed_save_at(&dir, "99%-invisible", std::slice::from_ref(&ep), t0).unwrap();
        let fresh = show_feeds_load_at(&dir, t0 + 60);
        assert_eq!(fresh.get("99%-invisible").map(|v| v.len()), Some(1));
        assert_eq!(fresh["99%-invisible"][0].audio_url, ep.audio_url);
        // 超过 6h 有效期：不再命中，下次进节目页会重新提供「加载全部单集」
        let stale = show_feeds_load_at(&dir, t0 + SHOW_FEED_TTL + 1);
        assert!(stale.is_empty());
        let _ = fs::remove_dir_all(&dir);
    }
}
