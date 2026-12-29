//! 主题库：多主题对象 + 当前启用的自定义主题与模式。

use serde::{Deserialize, Serialize};

use super::{Issue, ResolvedTheme, ThemeError, ThemeMode, ThemeSpec};

/// 自定义主题持久化容器（存进 `Saved.theme_library`）。
///
/// `active` 为空表示回到内置 `Kind` / `Pack`；非空时必须是 `themes` 里的某个 id。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeLibrary {
    #[serde(default)]
    pub themes: Vec<ThemeSpec>,
    #[serde(default)]
    pub active: String,
    #[serde(default)]
    pub active_mode: ThemeMode,
    /// 亮色快切记忆：内置引用 `kind|pack` 或自定义主题 `theme:<id>`。
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub light_pair: String,
    /// 暗色快切记忆（同上）。
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub dark_pair: String,
}

impl ThemeLibrary {
    pub fn get(&self, id: &str) -> Option<&ThemeSpec> {
        self.themes.iter().find(|t| t.id == id)
    }

    pub fn get_mut(&mut self, id: &str) -> Option<&mut ThemeSpec> {
        self.themes.iter_mut().find(|t| t.id == id)
    }

    pub fn active_spec(&self) -> Option<&ThemeSpec> {
        if self.active.is_empty() {
            None
        } else {
            self.get(&self.active)
        }
    }

    /// 新增，或按 `id` 覆盖已有主题；同名不同 id 允许共存。
    pub fn upsert(&mut self, spec: ThemeSpec) {
        if let Some(slot) = self.themes.iter_mut().find(|t| t.id == spec.id) {
            *slot = spec;
        } else {
            self.themes.push(spec);
        }
    }

    /// 删除主题；删掉的是当前启用项时回到内置主题。
    pub fn remove(&mut self, id: &str) -> bool {
        let before = self.themes.len();
        self.themes.retain(|t| t.id != id);
        if self.active == id {
            self.active.clear();
            self.active_mode = ThemeMode::Light;
        }
        self.clear_pair_theme(id);
        self.themes.len() != before
    }

    /// 启用一个已存在的自定义主题；不存在时返回 false。
    pub fn activate(&mut self, id: &str, mode: ThemeMode) -> bool {
        if self.get(id).is_none() {
            return false;
        }
        self.active = id.to_string();
        self.active_mode = mode;
        true
    }

    pub fn deactivate(&mut self) {
        self.active.clear();
        self.active_mode = ThemeMode::Light;
    }

    /// 读取指定模式的亮暗配对引用；空串表示未记录。
    pub fn pair_ref(&self, mode: ThemeMode) -> &str {
        match mode {
            ThemeMode::Light => &self.light_pair,
            ThemeMode::Dark => &self.dark_pair,
        }
    }

    pub fn set_pair_ref(&mut self, mode: ThemeMode, value: &str) {
        let slot = match mode {
            ThemeMode::Light => &mut self.light_pair,
            ThemeMode::Dark => &mut self.dark_pair,
        };
        *slot = value.trim().to_string();
    }

    /// 删除主题时清掉指向它的配对引用。
    pub fn clear_pair_theme(&mut self, id: &str) {
        let target = format!("theme:{id}");
        if self.light_pair == target {
            self.light_pair.clear();
        }
        if self.dark_pair == target {
            self.dark_pair.clear();
        }
    }

    /// 生成不与现有主题冲突的 id：`base`、`base-2`、`base-3`…
    /// `base` 只取 ASCII 字母数字（小写）与 `-`，其余字符折叠成 `-`。
    pub fn unique_id(&self, base: &str) -> String {
        let mut stem = String::new();
        let mut last_dash = false;
        for ch in base.trim().chars() {
            let lower = ch.to_ascii_lowercase();
            if lower.is_ascii_alphanumeric() {
                stem.push(lower);
                last_dash = false;
            } else if !last_dash && !stem.is_empty() {
                stem.push('-');
                last_dash = true;
            }
        }
        while stem.ends_with('-') {
            stem.pop();
        }
        if stem.is_empty() {
            stem.push_str("theme");
        }
        stem.truncate(56);
        if self.get(&stem).is_none() {
            return stem;
        }
        for n in 2..100_000u32 {
            let candidate = format!("{stem}-{n}");
            if self.get(&candidate).is_none() {
                return candidate;
            }
        }
        format!("{stem}-{}", self.themes.len() + 1)
    }

    /// 解析当前启用的自定义主题（按 `active_mode` 选亮/暗）。
    pub fn active_resolved(&self) -> Option<Result<ResolvedTheme, ThemeError>> {
        let spec = self.active_spec()?;
        Some(spec.resolve(self.active_mode))
    }

    /// 批量校验库里所有主题；问题字段带主题 id 前缀。
    pub fn validate_all(&self) -> Vec<Issue> {
        let mut out = Vec::new();
        for spec in &self.themes {
            for mut issue in spec.validate() {
                issue.field = format!("{}:{}", spec.id, issue.field);
                out.push(issue);
            }
        }
        if !self.active.is_empty() && self.get(&self.active).is_none() {
            out.push(Issue::error(
                "active",
                format!("启用中的主题不存在：{}", self.active),
            ));
        }
        out
    }
}
