//! 主题热加载：`theme apply` 把主题写进 `<state-dir>/themes/active.json`，
//! 这里在 tick 里盯文件指纹，变化后校验、写入主题库并切换激活。

use crate::app::*;
use mt_core::theme::{ThemeMode, ThemeSpec};
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use std::time::SystemTime;

#[derive(Clone, PartialEq, Eq)]
struct Fingerprint {
    path: PathBuf,
    modified: Option<SystemTime>,
    len: u64,
}

// state-ok: 仅保存上次读到的 active.json 文件指纹（修改时间/长度），用于检测外部 CLI 是否换了主题，不存业务状态
static SEEN: OnceLock<Mutex<Option<Fingerprint>>> = OnceLock::new();

impl AppState {
    pub(crate) fn themes_dir() -> PathBuf {
        if let Some(dir) = std::env::var_os("MYT_THEMES_DIR")
            && !dir.is_empty()
        {
            return PathBuf::from(dir);
        }
        crate::store::dir().join("themes")
    }

    /// 检查主题目录的 `active.json` 是否有变化；有则热应用并保存。
    /// 首次调用只记录初始指纹，不覆盖启动时用户已有的主题状态。
    pub(crate) fn poll_theme_hot(&mut self) -> bool {
        let dir = Self::themes_dir();
        let path = dir.join("active.json");
        let Ok(meta) = std::fs::metadata(&path) else {
            return false;
        };
        let fp = Fingerprint {
            path: path.clone(),
            modified: meta.modified().ok(),
            len: meta.len(),
        };
        let lock = SEEN.get_or_init(|| Mutex::new(None));
        {
            let mut seen = lock.lock().unwrap_or_else(|e| e.into_inner());
            match &*seen {
                None => {
                    *seen = Some(fp);
                    return false;
                }
                Some(prev) if *prev == fp => return false,
                _ => *seen = Some(fp),
            }
        }
        let Ok(text) = std::fs::read_to_string(&path) else {
            return false;
        };
        let Ok(spec) = ThemeSpec::parse(&text) else {
            crate::log_debug!("theme", "热加载：active.json 不是合法主题 JSON");
            return false;
        };
        if !spec.is_valid() {
            crate::log_debug!("theme", "热加载：active.json 校验失败");
            return false;
        }
        let mut mode = match std::fs::read_to_string(dir.join("active.meta.json"))
            .ok()
            .and_then(|t| serde_json::from_str::<serde_json::Value>(&t).ok())
            .and_then(|v| v.get("mode").and_then(|m| m.as_str()).map(str::to_string))
            .as_deref()
        {
            Some("dark") => ThemeMode::Dark,
            _ => ThemeMode::Light,
        };
        if mode == ThemeMode::Light && spec.light.is_none() && spec.dark.is_some() {
            mode = ThemeMode::Dark;
        }
        if mode == ThemeMode::Dark && spec.dark.is_none() && spec.light.is_some() {
            mode = ThemeMode::Light;
        }
        let id = spec.id.clone();
        let name = spec.name.clone();
        if let Err(e) = self.prefs.theme_library_mut().try_upsert(spec) {
            self.arm_toast(e, 2600);
            return false;
        }
        if !self.prefs.theme_library_mut().activate(&id, mode) {
            return false;
        }
        self.save();
        self.arm_toast(format!("已应用主题：{name}"), 2600);
        true
    }

    /// 主题包资源在本地磁盘上的位置（`theme apply` / 设置导入会把资源放到
    /// `<themes>/assets/<theme-id>/<path>`）。
    /// 主题资源目录：`<themes>/assets/<theme-id>/<path>`。
    pub(crate) fn theme_asset_dir(theme_id: &str) -> PathBuf {
        Self::themes_dir().join("assets").join(theme_id)
    }

    /// 删除主题时清掉它的本地资源目录。
    pub(crate) fn remove_theme_assets(theme_id: &str) {
        let dir = Self::theme_asset_dir(theme_id);
        if dir.exists()
            && let Err(e) = std::fs::remove_dir_all(&dir)
        {
            crate::log_debug!("theme", "清理主题资源 {} 失败：{e}", dir.display());
        }
    }

    pub(crate) fn theme_asset_file(&self, theme_id: &str, rel: &str) -> Option<PathBuf> {
        let path = Self::theme_asset_dir(theme_id).join(rel);
        if path.is_file() {
            return Some(path);
        }
        // 兼容直接把主题包目录作为 `MYT_THEMES_DIR` 的调试场景。
        let alt = Self::themes_dir().join(rel);
        alt.is_file().then_some(alt)
    }
}
