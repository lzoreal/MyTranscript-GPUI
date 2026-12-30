//! 主题库：多主题对象 + 当前启用的自定义主题与模式。

use serde::{Deserialize, Serialize};

use super::{AssetKind, Issue, ResolvedTheme, ThemeAsset, ThemeError, ThemeMode, ThemeSpec};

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
    /// 按节目绑定主题：`(show_slug, theme_id)`。
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub bindings: Vec<(String, String)>,
    /// 混搭：以 base 的布局/资源/形状为骨架，取 overlay 的亮暗颜色令牌与字体。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mix: Option<ThemeMix>,
    /// 亮暗定时切换（本地时间 HH:MM）或每日随机。
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub schedule: Option<ThemeSchedule>,
}

/// 两套主题混搭配置。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeMix {
    pub base: String,
    pub overlay: String,
}

/// 亮暗定时 / 每日随机切换配置。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ThemeSchedule {
    /// 切到亮色的本地时间 `HH:MM`。
    pub light_at: String,
    /// 切到暗色的本地时间 `HH:MM`。
    pub dark_at: String,
    /// 为 true 时忽略时间，按日期种子每日在亮/暗之间确定性随机。
    #[serde(default)]
    pub random: bool,
}

impl ThemeSchedule {
    pub fn parse_minutes(raw: &str) -> Option<u16> {
        let (h, m) = raw.trim().split_once(':')?;
        let h: u16 = h.parse().ok()?;
        let m: u16 = m.parse().ok()?;
        if h < 24 && m < 60 {
            Some(h * 60 + m)
        } else {
            None
        }
    }

    pub fn validate(&self) -> Option<String> {
        if Self::parse_minutes(&self.light_at).is_none() {
            return Some(format!("light_at 不是 HH:MM：{}", self.light_at));
        }
        if Self::parse_minutes(&self.dark_at).is_none() {
            return Some(format!("dark_at 不是 HH:MM：{}", self.dark_at));
        }
        None
    }

    /// 给定本地分钟数返回应使用的模式；时间相同视为始终亮色。
    pub fn mode_at(&self, minutes: u16) -> ThemeMode {
        let (Some(light), Some(dark)) = (
            Self::parse_minutes(&self.light_at),
            Self::parse_minutes(&self.dark_at),
        ) else {
            return ThemeMode::Light;
        };
        if self.random {
            return ThemeMode::Light;
        }
        let m = minutes % 1440;
        let is_dark = if light == dark {
            false
        } else if light < dark {
            m >= dark || m < light
        } else {
            m >= dark && m < light
        };
        if is_dark {
            ThemeMode::Dark
        } else {
            ThemeMode::Light
        }
    }

    /// 每日随机：按日期种子（如 YYYYMMDD）确定性选亮/暗。
    pub fn mode_for_day(&self, day_seed: u64) -> ThemeMode {
        if !self.random {
            return ThemeMode::Light;
        }
        let mut x = day_seed.wrapping_add(0x9e37_79b9_7f4a_7c15);
        x = (x ^ (x >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
        x = (x ^ (x >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
        x ^= x >> 31;
        if x & 1 == 0 {
            ThemeMode::Light
        } else {
            ThemeMode::Dark
        }
    }
}

/// 资源中心条目：主题声明的一项资源及其是否被背景/卡片材质引用。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct ThemeAssetUsage {
    pub theme_id: String,
    pub asset: ThemeAsset,
    /// 字体由主题字体字段加载，视为已引用；图片须被背景或卡片材质引用。
    pub used: bool,
}

impl ThemeLibrary {
    /// 资源中心：列出主题库全部声明资源及引用状态（按主题、资源 id 排序）。
    pub fn asset_inventory(&self) -> Vec<ThemeAssetUsage> {
        let mut out = Vec::new();
        for spec in &self.themes {
            for asset in &spec.assets {
                let referenced = spec
                    .background
                    .light
                    .as_ref()
                    .is_some_and(|l| l.asset == asset.id)
                    || spec
                        .background
                        .dark
                        .as_ref()
                        .is_some_and(|l| l.asset == asset.id)
                    || spec
                        .style
                        .card_background
                        .as_ref()
                        .is_some_and(|c| c.asset == asset.id);
                let used = asset.kind == AssetKind::Font || referenced;
                out.push(ThemeAssetUsage {
                    theme_id: spec.id.clone(),
                    asset: asset.clone(),
                    used,
                });
            }
        }
        out.sort_by(|a, b| {
            a.theme_id
                .encode_utf16()
                .cmp(b.theme_id.encode_utf16())
                .then_with(|| a.asset.id.encode_utf16().cmp(b.asset.id.encode_utf16()))
        });
        out
    }

    /// 已声明但未被背景/卡片材质使用的图片资源。
    pub fn unused_declared_assets(&self) -> Vec<ThemeAssetUsage> {
        self.asset_inventory()
            .into_iter()
            .filter(|u| !u.used)
            .collect()
    }

    pub fn get(&self, id: &str) -> Option<&ThemeSpec> {
        self.themes.iter().find(|t| t.id == id)
    }

    /// 可变访问；作者只读主题不开放可变引用（返回 None）。
    pub fn get_mut(&mut self, id: &str) -> Option<&mut ThemeSpec> {
        self.themes.iter_mut().find(|t| t.id == id && !t.readonly)
    }

    pub fn is_readonly(&self, id: &str) -> bool {
        self.get(id).is_some_and(|t| t.readonly)
    }

    pub fn active_spec(&self) -> Option<&ThemeSpec> {
        if self.active.is_empty() {
            None
        } else {
            self.get(&self.active)
        }
    }

    /// 新增，或按 `id` 覆盖已有主题；同名不同 id 允许共存。
    /// 已有同 id 作者只读主题时拒绝覆盖，返回是否写入。
    pub fn upsert(&mut self, spec: ThemeSpec) -> bool {
        self.try_upsert(spec).is_ok()
    }

    /// 与 [`Self::upsert`] 相同，但拒绝覆盖只读主题时返回错误原因。
    pub fn try_upsert(&mut self, spec: ThemeSpec) -> Result<(), String> {
        if let Some(slot) = self.themes.iter_mut().find(|t| t.id == spec.id) {
            if slot.readonly {
                return Err(format!("主题「{}」为作者只读，不能覆盖", spec.id));
            }
            *slot = spec;
        } else {
            self.themes.push(spec);
        }
        Ok(())
    }

    /// 删除主题；作者只读主题拒绝删除；删掉的是当前启用项时回到内置主题。
    pub fn remove(&mut self, id: &str) -> bool {
        if self.is_readonly(id) {
            return false;
        }
        let before = self.themes.len();
        self.themes.retain(|t| t.id != id);
        if self.active == id {
            self.active.clear();
            self.active_mode = ThemeMode::Light;
        }
        self.clear_pair_theme(id);
        self.bindings.retain(|(_, theme)| theme != id);
        if self
            .mix
            .as_ref()
            .is_some_and(|m| m.base == id || m.overlay == id)
        {
            self.mix = None;
        }
        self.themes.len() != before
    }

    /// 把节目绑定到某个自定义主题；`theme_id` 为空表示解除绑定。
    pub fn bind_show(&mut self, show_id: &str, theme_id: &str) -> bool {
        let show = show_id.trim();
        if show.is_empty() {
            return false;
        }
        let theme = theme_id.trim();
        if theme.is_empty() {
            self.bindings.retain(|(s, _)| s != show);
            return true;
        }
        if self.get(theme).is_none() {
            return false;
        }
        if let Some(slot) = self.bindings.iter_mut().find(|(s, _)| s == show) {
            slot.1 = theme.to_string();
        } else {
            self.bindings.push((show.to_string(), theme.to_string()));
        }
        true
    }

    pub fn binding_for_show(&self, show_id: &str) -> Option<&str> {
        self.bindings
            .iter()
            .find(|(s, _)| s == show_id)
            .map(|(_, t)| t.as_str())
    }

    /// 节目绑定的主题（不存在时返回 None）。
    pub fn spec_for_show(&self, show_id: &str) -> Option<&ThemeSpec> {
        self.binding_for_show(show_id).and_then(|id| self.get(id))
    }

    pub fn set_mix(&mut self, base: &str, overlay: &str) -> bool {
        if self.get(base).is_none() || self.get(overlay).is_none() {
            return false;
        }
        self.mix = Some(ThemeMix {
            base: base.to_string(),
            overlay: overlay.to_string(),
        });
        true
    }

    pub fn clear_mix(&mut self) {
        self.mix = None;
    }

    pub fn set_schedule(&mut self, schedule: ThemeSchedule) -> Result<(), String> {
        if let Some(err) = schedule.validate() {
            return Err(err);
        }
        self.schedule = Some(schedule);
        Ok(())
    }

    pub fn clear_schedule(&mut self) {
        self.schedule = None;
    }

    /// 把 base 与 overlay 混搭成一套主题：overlay 提供亮暗颜色令牌与字体，其余取 base。
    pub fn mixed_spec(&self, base_id: &str) -> Option<ThemeSpec> {
        let base = self.get(base_id)?;
        let mix = self.mix.as_ref().filter(|m| m.base == base_id)?;
        let overlay = self.get(&mix.overlay)?;
        let mut out = base.clone();
        out.light = overlay.light.clone();
        out.dark = overlay.dark.clone();
        for (dst, src) in [
            (&mut out.style.font_ui, &overlay.style.font_ui),
            (&mut out.style.font_body, &overlay.style.font_body),
            (&mut out.style.font_title, &overlay.style.font_title),
            (&mut out.style.font_mono, &overlay.style.font_mono),
        ] {
            if src.is_some() {
                *dst = src.clone();
            }
        }
        Some(out)
    }

    /// 指定主题在混搭配置下的有效 spec（未混搭时就是原 spec）。
    pub fn effective_spec(&self, id: &str) -> Option<ThemeSpec> {
        if let Some(mixed) = self.mixed_spec(id) {
            return Some(mixed);
        }
        self.get(id).cloned()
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

    /// 解析当前启用的自定义主题（按 `active_mode` 选亮/暗，应用混搭）。
    pub fn active_resolved(&self) -> Option<Result<ResolvedTheme, ThemeError>> {
        let spec = self.effective_spec(&self.active)?;
        Some(spec.resolve(self.active_mode))
    }

    /// 解析指定主题/模式（应用混搭）。
    pub fn resolved_for(
        &self,
        id: &str,
        mode: ThemeMode,
    ) -> Option<Result<ResolvedTheme, ThemeError>> {
        let spec = self.effective_spec(id)?;
        Some(spec.resolve(mode))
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
        for (show, theme) in &self.bindings {
            if show.trim().is_empty() {
                out.push(Issue::error("bindings", "节目绑定缺少节目 id"));
            }
            if self.get(theme).is_none() {
                out.push(Issue::error(
                    format!("bindings.{show}"),
                    format!("绑定的主题不存在：{theme}"),
                ));
            }
        }
        if let Some(mix) = &self.mix {
            if self.get(&mix.base).is_none() {
                out.push(Issue::error(
                    "mix.base",
                    format!("混搭基础主题不存在：{}", mix.base),
                ));
            }
            if self.get(&mix.overlay).is_none() {
                out.push(Issue::error(
                    "mix.overlay",
                    format!("混搭叠加主题不存在：{}", mix.overlay),
                ));
            }
        }
        if let Some(schedule) = &self.schedule
            && let Some(err) = schedule.validate()
        {
            out.push(Issue::error("schedule", err));
        }
        out
    }
}
