//! 目录加载（IO 边界）：从哪读、读不到怎么回退。
//!
//! **模型、解析、格式化都在 `mt-core`**，这里只保留文件系统与路径候选。
//! 页面需要的 `Episode` / `Catalog` / `clock` 等仍可从 `crate::data::*` 取到（re-export），
//! 新代码建议直接 `use mt_core::...`，让依赖方向显式化。

use std::fs;
use std::path::Path;
use std::sync::OnceLock;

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

/// 内置兜底：离线 / 远程版本过新 / 文件缺失时仍能展示完整档案。
const YEAR_END_EMBEDDED: &str = include_str!("../data/year-end-lists.json");

/// 首次调用加载年度榜单：环境变量 / 远程缓存 / 本地文件 / 内置快照中 `generatedAt` 最新的一份。
pub fn year_end() -> &'static YearEndArchive {
    static ARCHIVE: OnceLock<YearEndArchive> = OnceLock::new();
    ARCHIVE.get_or_init(load_year_end)
}

pub fn load_year_end() -> YearEndArchive {
    if let Some(env) = crate::probe::var("MYT_YEAR_END")
        && !env.is_empty()
        && let Ok(text) = fs::read_to_string(&env)
        && let Some(v) = YearEndArchive::parse(&text)
    {
        return v;
    }
    let manifest = Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("data")
        .join("year-end-lists.json");
    let candidates = [
        crate::store::year_end_path(),
        Path::new("data/year-end-lists.json").to_path_buf(),
        manifest,
    ];
    let mut best: Option<YearEndArchive> = None;
    let mut consider = |text: &str| {
        let Some(a) = YearEndArchive::parse(text) else {
            return;
        };
        let newer = best
            .as_ref()
            .is_none_or(|b| a.generated_at > b.generated_at);
        if newer {
            best = Some(a);
        }
    };
    for path in candidates.iter().filter(|p| p.exists()) {
        if let Ok(text) = fs::read_to_string(path) {
            consider(&text);
        }
    }
    consider(YEAR_END_EMBEDDED);
    best.expect("内置年度榜单快照必须可解析")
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
    fn bundled_year_end_is_always_available() {
        let a = super::year_end();
        assert_eq!(a.schema_version, mt_core::year_end::SCHEMA_VERSION);
        assert_eq!(a.lists.len(), 143);
        assert_eq!(a.shows.len(), 1419);
        assert_eq!(a.entry_count(), 2776);
        assert_eq!(a.years().first().copied(), Some(2026));
    }
}
