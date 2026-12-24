//! 目录加载（IO 边界）：从哪读、读不到怎么回退。
//!
//! **模型、解析、格式化都在 `mt-core`**，这里只保留文件系统与路径候选。
//! 页面需要的 `Episode` / `Catalog` / `clock` 等仍可从 `crate::data::*` 取到（re-export），
//! 新代码建议直接 `use mt_core::...`，让依赖方向显式化。

use std::fs;
use std::path::Path;

pub use mt_core::catalog::{
    Catalog, LIB_ORDER, clock, demo, duration_label, parse_catalog, relative_day, seconds_of,
    short_date, stamp_of,
};
pub use mt_core::models::{Chapter, CustomItem, CustomShow, DlFile, Episode, Show};

/// 线上站点根（`catalog.json` 与 `feed.xml` 都在这里，已实测 200）。
pub const SITE: &str = "https://lzoreal.github.io/MyTranscript/";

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
}
