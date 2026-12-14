//! 本地持久化（IO 边界）：`%LOCALAPPDATA%\myt-gpui\state.json`。
//!
//! 存档形状、版本号与迁移规则在 `mt-core::store`；这里只做：
//! - 决定路径；
//! - 原子写（tmp → 备份上一版 → rename）；
//! - 坏档隔离（改名 `state.json.bad-<ts>`，不静默丢数据）。

use std::fs;
use std::path::PathBuf;

pub use mt_core::store::{
    Bookmark, NoteSaved, PlItemSaved, PlaylistSaved, SCHEMA, Saved, migrate, parse,
};

pub fn dir() -> PathBuf {
    let base = std::env::var("LOCALAPPDATA")
        .map(PathBuf::from)
        .unwrap_or_else(|_| std::env::temp_dir());
    let d = base.join("myt-gpui");
    let _ = fs::create_dir_all(&d);
    d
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

pub fn save(v: &Saved) -> crate::error::AppResult<()> {
    let raw = serde_json::to_string_pretty(v)?;
    let p = path();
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
