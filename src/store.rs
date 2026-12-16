//! 本地持久化（IO 边界）：`%LOCALAPPDATA%\myt-gpui\state.json`。
//!
//! 存档形状、版本号与迁移规则在 `mt-core::store`；这里只做：
//! - 决定路径；
//! - 原子写（tmp → 备份上一版 → rename）；
//! - 坏档隔离（改名 `state.json.bad-<ts>`，不静默丢数据）。

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

pub use mt_core::store::{
    BITE_MAX, BITE_SPAN, Bite, Bookmark, ContMode, CueFav, EXCERPT_MAX, Excerpt, LangMode,
    ListenEntry, NoteSaved, PlItemSaved, PlaylistSaved, PosItem, QueueOrder, SCHEMA, Saved,
    ShowPref, SkipLevel, StudyLang, ThemeKind, ThemePack, VideoItem, migrate, parse,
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
}
