//! 目录加载（IO 边界）：从哪读、读不到怎么回退。
//!
//! **模型、解析、格式化都在 `mt-core`**，这里只保留文件系统与路径候选。
//! 页面需要的 `Episode` / `Catalog` / `clock` 等仍可从 `crate::data::*` 取到（re-export），
//! 新代码建议直接 `use mt_core::...`，让依赖方向显式化。

use std::fs;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock, RwLock};

pub use mt_core::catalog::{
    Catalog, LIB_ORDER, clock, demo, duration_label, parse_catalog, relative_day, seconds_of,
    short_date, stamp_of,
};
pub use mt_core::models::{Chapter, CustomItem, CustomShow, DlFile, Episode, Show};
pub use mt_core::year_end::Archive as YearEndArchive;

/// 线上站点根（`catalog.json` 与 `feed.xml` 都在这里，已实测 200）。
pub const SITE: &str = "https://lzoreal.github.io/MyTranscript/";

/// 年度榜单快照的 GitHub Pages 主源（独立仓库，不并入旧站 `MyTranscript`）。
pub const YEAR_END_URL: &str =
    "https://lzoreal.github.io/MyTranscript-GPUI/data/year-end-lists.json";

/// 电台目录字段补全的稀疏增量包（GitHub Pages 自动更新）。
pub const RADIO_UPDATE_URL: &str =
    "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-update.json";
/// 轻量更新时间文件：先读它，和本地 `generatedAt` 不一致才下载完整增量包。
pub const RADIO_UPDATE_VERSION_URL: &str =
    "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-version.json";
/// 完整电台目录（App 不再内置种子；首次启动或版本变化时下载并落本地缓存）。
pub const RADIO_FULL_URL: &str =
    "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full.json";
pub const RADIO_FULL_VERSION_URL: &str =
    "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full-version.json";

static YEAR_END: OnceLock<RwLock<Option<Arc<YearEndArchive>>>> = OnceLock::new();
static YEAR_END_UPDATED: AtomicBool = AtomicBool::new(false);

fn year_end_slot() -> &'static RwLock<Option<Arc<YearEndArchive>>> {
    YEAR_END.get_or_init(|| RwLock::new(None))
}

/// 年度榜单不进包：只读本地缓存（首次启动由后台同步线程拉取线上快照）。
pub fn year_end() -> Arc<YearEndArchive> {
    if let Some(a) = year_end_slot()
        .read()
        .ok()
        .and_then(|g| g.as_ref().cloned())
    {
        return a;
    }
    let loaded = Arc::new(load_year_end());
    if let Ok(mut g) = year_end_slot().write() {
        if let Some(existing) = g.as_ref() {
            return existing.clone();
        }
        *g = Some(loaded.clone());
    }
    loaded
}

/// 后台同步拉到新快照后立即替换进程内快照，页面下一帧即可读到新内容。
pub fn publish_year_end(archive: YearEndArchive) {
    if let Ok(mut g) = year_end_slot().write() {
        *g = Some(Arc::new(archive));
        YEAR_END_UPDATED.store(true, Ordering::Release);
    }
}

/// 供 tick 检查：年度榜单是否刚被替换（替换后触发一次重绘）。
pub fn take_year_end_updated() -> bool {
    YEAR_END_UPDATED.swap(false, Ordering::AcqRel)
}

pub fn load_year_end() -> YearEndArchive {
    if let Some(env) = crate::probe::var("MYT_YEAR_END")
        && !env.is_empty()
        && let Ok(text) = fs::read_to_string(&env)
        && let Some(v) = YearEndArchive::parse(&text)
    {
        return v;
    }
    let cached = crate::store::year_end_path();
    if cached.exists()
        && let Ok(text) = fs::read_to_string(&cached)
        && let Some(v) = YearEndArchive::parse(&text)
    {
        return v;
    }
    YearEndArchive::default()
}

pub fn load() -> Catalog {
    let candidates = [
        crate::probe::var("MYT_CATALOG").unwrap_or_default(),
        "D:/MyTranscript/site/catalog.json".to_string(),
        "../MyTranscript/site/catalog.json".to_string(),
        "site/catalog.json".to_string(),
    ];
    for path in candidates.iter().filter(|p| !p.is_empty()) {
        if !Path::new(path).exists() {
            continue;
        }
        if let Ok(text) = fs::read_to_string(path)
            && let Ok(v) = serde_json::from_str::<serde_json::Value>(&text)
            && let Some(cat) = parse_catalog(&v, path)
        {
            return merge_extra(cat);
        }
    }
    merge_extra(demo())
}

/// 站内 catalog 里没有、但真壳订阅里有的节目（例如 Crime Junkie），
/// 由 `scripts/fetch-extra.mjs` 抓 RSS 写成 `data/extra-shows.json`，这里并进目录。
fn merge_extra(mut cat: Catalog) -> Catalog {
    let paths = [
        crate::probe::var("MYT_EXTRA").unwrap_or_default(),
        "data/extra-shows.json".to_string(),
        Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("data")
            .join("extra-shows.json")
            .to_string_lossy()
            .into_owned(),
    ];
    for path in paths.iter().filter(|p| !p.is_empty()) {
        if !Path::new(path).exists() {
            continue;
        }
        let Ok(text) = fs::read_to_string(path) else {
            continue;
        };
        let Ok(v) = serde_json::from_str::<serde_json::Value>(&text) else {
            continue;
        };
        let Some(extra) = parse_catalog(&v, path) else {
            continue;
        };
        cat.merge(extra);
        break;
    }
    cat
}

#[cfg(test)]
mod tests {
    #[test]
    fn demo_is_never_empty() {
        let c = super::demo();
        assert!(!c.shows.is_empty());
        assert!(!c.episodes.is_empty());
    }

    #[test]
    fn year_end_without_cache_is_empty_not_bundled() {
        let a = mt_core::year_end::Archive::default();
        assert!(a.lists.is_empty());
        assert!(a.shows.is_empty());
        assert!(a.generated_at.is_empty());
    }
}
