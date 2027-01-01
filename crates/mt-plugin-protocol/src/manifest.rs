//! 插件清单、版本兼容窗口与旧版声明式音源清单迁移。

use crate::permission::Permission;
use crate::ui::{HOST_SLOTS, PluginUiSpec, is_known_slot, valid_overlay_name};
use mt_core::audio_plugins::{AudioPluginDoc, AudioSourceSpec, parse_plugin_doc, validate_spec};
use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const CURRENT_HOST_API_MAJOR: u32 = 1;
pub const MAX_MANIFEST_BYTES: usize = 64 * 1024;
pub const MAX_MANIFEST_VERSION: u32 = 1;
pub const MAX_TRIGGERS: usize = 16;
pub const MIN_INTERVAL_TRIGGER_SECONDS: u64 = 30;

/// 插件后台/生命周期触发声明。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum TriggerKind {
    Startup,
    Interval,
    Event,
}

/// 插件清单中的一条触发规则。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PluginTrigger {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: TriggerKind,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub interval_seconds: Option<u64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub event: Option<String>,
}

/// 插件运行方式：声明式 JSON 或 QuickJS 脚本。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum RuntimeKind {
    #[default]
    Declarative,
    QuickJs,
}

fn default_manifest_version() -> u32 {
    MAX_MANIFEST_VERSION
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct Compatibility {
    #[serde(default)]
    pub min_host_version: Option<String>,
    /// 以洛雪（LX Music）自定义源脚本方式加载 `entry`：运行时注入 `globalThis.lx` 兼容层。
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub lx: bool,
    /// 以 MusicFree 插件（CommonJS `module.exports`）方式加载 `entry`：运行时提供
    /// `require` 替身并把 `search/getMediaSource/getLyric` 映射为 `sources.*`。
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub musicfree: bool,
}

/// 旧版声明式清单解析后可能没有这些字段；新清单必须显式给出。
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PluginManifest {
    #[serde(default = "default_manifest_version")]
    pub manifest_version: u32,
    pub id: String,
    pub name: String,
    pub version: String,
    pub api_version: String,
    #[serde(default)]
    pub runtime: RuntimeKind,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub entry: Option<String>,
    #[serde(default)]
    pub permissions: Vec<Permission>,
    #[serde(default)]
    pub compatibility: Compatibility,
    #[serde(default)]
    pub ui: PluginUiSpec,
    /// 插件向宿主提供的通用能力角色（如 `media.home`），每个角色对应 `<role>.<method>` 方法命名空间。
    #[serde(default)]
    pub provides: Vec<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub audio_source: Option<AudioSourceSpec>,
    /// 后台 / 生命周期触发规则；非空时必须声明 background 权限。
    #[serde(default)]
    pub triggers: Vec<PluginTrigger>,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub description: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ApiCompatibility {
    Supported,
    Deprecated { plugin_major: u32, host_major: u32 },
    Unsupported { reason: String },
}

/// 宿主支持当前大版本与上一大版本；返回兼容状态供 UI / 日志展示。
pub fn api_compatibility(api_version: &str, host_major: u32) -> ApiCompatibility {
    let plugin_major = match parse_api_major(api_version) {
        Ok(m) => m,
        Err(reason) => return ApiCompatibility::Unsupported { reason },
    };
    if plugin_major < 1 {
        return ApiCompatibility::Unsupported {
            reason: format!("apiVersion 大版本必须从 1 开始：{api_version}"),
        };
    }
    if host_major < plugin_major {
        return ApiCompatibility::Unsupported {
            reason: format!("插件需要 apiVersion {plugin_major}，当前宿主只支持到 {host_major}"),
        };
    }
    match host_major - plugin_major {
        0 => ApiCompatibility::Supported,
        1 => ApiCompatibility::Deprecated {
            plugin_major,
            host_major,
        },
        _ => ApiCompatibility::Unsupported {
            reason: format!(
                "插件 apiVersion {plugin_major} 超出宿主兼容窗口（当前 {host_major}，仅支持当前与上一大版本）"
            ),
        },
    }
}

fn parse_api_major(api_version: &str) -> Result<u32, String> {
    let text = api_version.trim();
    if text.is_empty() || text.len() > 20 {
        return Err("apiVersion 长度需为 1–20 个字符".into());
    }
    let head = text.split('.').next().unwrap_or("");
    if head.is_empty() || !head.chars().all(|c| c.is_ascii_digit()) {
        return Err(format!(
            "apiVersion 必须是数字大版本或 semver：{api_version}"
        ));
    }
    head.parse::<u32>()
        .map_err(|_| format!("apiVersion 大版本无效：{api_version}"))
}

impl PluginManifest {
    /// 校验新格式清单。`host_api_major` 用于兼容窗口检查。
    pub fn validate(&self, host_api_major: u32) -> Result<ApiCompatibility, String> {
        if self.manifest_version != MAX_MANIFEST_VERSION {
            return Err(format!(
                "不支持的 manifestVersion：{}（当前只支持 {MAX_MANIFEST_VERSION}）",
                self.manifest_version
            ));
        }
        if !mt_core::audio_plugins::valid_plugin_id(&self.id) {
            return Err("插件 id 需为 2–40 位小写字母、数字、点、横线或下划线".into());
        }
        let name_len = self.name.trim().chars().count();
        if name_len == 0 || name_len > 40 {
            return Err("插件名称需为 1–40 个字符".into());
        }
        let ver_len = self.version.trim().chars().count();
        if ver_len == 0 || ver_len > 20 {
            return Err("插件版本需为 1–20 个字符".into());
        }
        let compat = api_compatibility(&self.api_version, host_api_major);
        if let ApiCompatibility::Unsupported { reason } = &compat {
            return Err(reason.clone());
        }
        if let Some(min) = &self.compatibility.min_host_version {
            let trimmed = min.trim();
            if trimmed.is_empty() || trimmed.len() > 20 {
                return Err("compatibility.minHostVersion 需为 1–20 个字符".into());
            }
        }
        let mut seen = std::collections::HashSet::new();
        for p in &self.permissions {
            if !seen.insert(*p) {
                return Err(format!("权限重复声明：{p}"));
            }
        }
        match self.runtime {
            RuntimeKind::Declarative => {
                if self.entry.as_deref().is_some_and(|s| !s.trim().is_empty()) {
                    return Err("runtime=declarative 的插件不能声明 entry".into());
                }
                let Some(spec) = &self.audio_source else {
                    return Err("runtime=declarative 的插件必须声明 audioSource".into());
                };
                let caps: Vec<String> = self
                    .permissions
                    .iter()
                    .map(|p| p.as_str().to_string())
                    .collect();
                validate_spec(spec, &caps)?;
            }
            RuntimeKind::QuickJs => {
                if self.audio_source.is_some() {
                    return Err("runtime=quickjs 的插件不能同时声明 audioSource".into());
                }
                let Some(entry) = self.entry.as_deref() else {
                    return Err("runtime=quickjs 的插件必须声明 entry".into());
                };
                validate_entry_path(entry)?;
            }
        }
        if self.compatibility.lx && self.compatibility.musicfree {
            return Err("compatibility.lx 与 compatibility.musicfree 不能同时启用".into());
        }
        if self.compatibility.lx || self.compatibility.musicfree {
            let label = if self.compatibility.lx {
                "lx"
            } else {
                "musicfree"
            };
            if self.runtime != RuntimeKind::QuickJs {
                return Err(format!("compatibility.{label} 仅支持 runtime=quickjs"));
            }
            if !self.permissions.contains(&Permission::NetworkHttp) {
                return Err(format!("compatibility.{label} 需要申请 network.http 权限"));
            }
            if !self
                .permissions
                .iter()
                .any(|p| matches!(p, Permission::AudioMusic | Permission::AudioAudiobook))
            {
                return Err(format!(
                    "compatibility.{label} 需要申请 audio.music 或 audio.audiobook 权限"
                ));
            }
        }
        if !self.provides.is_empty() {
            if self.runtime != RuntimeKind::QuickJs {
                return Err("声明 provides 仅支持 runtime=quickjs".into());
            }
            let mut seen_roles = std::collections::HashSet::new();
            for role in &self.provides {
                if !valid_provider_role(role) {
                    return Err(format!(
                        "provides 角色无效：{role}（格式如 media.home，每段为小写字母、数字、横线或下划线）"
                    ));
                }
                if !seen_roles.insert(role.as_str()) {
                    return Err(format!("provides 角色重复声明：{role}"));
                }
            }
        }
        if !self.triggers.is_empty() && !self.permissions.contains(&Permission::Background) {
            return Err("声明 triggers 的插件必须申请 background 权限".into());
        }
        if self.triggers.len() > MAX_TRIGGERS {
            return Err(format!("插件 triggers 不能超过 {MAX_TRIGGERS} 条"));
        }
        if self.ui.slots.len() > HOST_SLOTS.len() {
            return Err(format!("插件 ui.slots 不能超过 {} 条", HOST_SLOTS.len()));
        }
        let mut seen_slots = std::collections::HashSet::new();
        for slot in &self.ui.slots {
            if !is_known_slot(slot) {
                return Err(format!(
                    "未知宿主插槽：{slot}（可选：{}）",
                    HOST_SLOTS.join("、")
                ));
            }
            if !seen_slots.insert(slot.as_str()) {
                return Err(format!("插件 ui.slots 重复声明：{slot}"));
            }
        }
        if !self.ui.slots.is_empty() && !self.permissions.contains(&Permission::UiSlots) {
            return Err("声明 ui.slots 的插件必须申请 ui.slots 权限".into());
        }
        if self.ui.overlays.len() > 4 {
            return Err("插件 ui.overlays 不能超过 4 条".into());
        }
        let mut seen_overlays = std::collections::HashSet::new();
        for overlay in &self.ui.overlays {
            if !valid_overlay_name(overlay) {
                return Err(format!(
                    "浮层标识无效：{overlay}（需为 1–40 位小写字母、数字、点、横线或下划线）"
                ));
            }
            if !seen_overlays.insert(overlay.as_str()) {
                return Err(format!("插件 ui.overlays 重复声明：{overlay}"));
            }
        }
        if !self.ui.overlays.is_empty() && !self.permissions.contains(&Permission::UiOverlay) {
            return Err("声明 ui.overlays 的插件必须申请 ui.overlay 权限".into());
        }
        let mut trigger_ids = std::collections::HashSet::new();
        for trigger in &self.triggers {
            let id_len = trigger.id.chars().count();
            if id_len == 0 || id_len > 40 {
                return Err("trigger id 需为 1–40 个字符".into());
            }
            if !trigger
                .id
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || matches!(c, '_' | '-' | '.'))
            {
                return Err(format!("trigger id 包含非法字符：{}", trigger.id));
            }
            if !trigger_ids.insert(trigger.id.as_str()) {
                return Err(format!("trigger id 重复：{}", trigger.id));
            }
            match trigger.kind {
                TriggerKind::Startup => {
                    if trigger.interval_seconds.is_some() || trigger.event.is_some() {
                        return Err(format!(
                            "startup trigger `{}` 不能声明 intervalSeconds/event",
                            trigger.id
                        ));
                    }
                }
                TriggerKind::Interval => {
                    let Some(secs) = trigger.interval_seconds else {
                        return Err(format!(
                            "interval trigger `{}` 缺少 intervalSeconds",
                            trigger.id
                        ));
                    };
                    if secs < MIN_INTERVAL_TRIGGER_SECONDS {
                        return Err(format!(
                            "interval trigger `{}` 的 intervalSeconds 不能小于 {MIN_INTERVAL_TRIGGER_SECONDS} 秒",
                            trigger.id
                        ));
                    }
                    if secs > 7 * 24 * 3600 {
                        return Err(format!(
                            "interval trigger `{}` 的 intervalSeconds 过大",
                            trigger.id
                        ));
                    }
                    if trigger.event.is_some() {
                        return Err(format!("interval trigger `{}` 不能声明 event", trigger.id));
                    }
                }
                TriggerKind::Event => {
                    let Some(event) = trigger.event.as_deref() else {
                        return Err(format!("event trigger `{}` 缺少 event", trigger.id));
                    };
                    let event = event.trim();
                    if event.is_empty() || event.len() > 120 {
                        return Err(format!(
                            "event trigger `{}` 的 event 需为 1–120 字节",
                            trigger.id
                        ));
                    }
                    if trigger.interval_seconds.is_some() {
                        return Err(format!(
                            "event trigger `{}` 不能声明 intervalSeconds",
                            trigger.id
                        ));
                    }
                }
            }
        }
        Ok(compat)
    }
}

fn valid_provider_role(role: &str) -> bool {
    if role.is_empty() || role.len() > 64 || !role.contains('.') {
        return false;
    }
    role.split('.').all(|segment| {
        !segment.is_empty()
            && segment.len() <= 24
            && segment
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
    })
}

fn validate_entry_path(entry: &str) -> Result<(), String> {
    if entry.len() > 120 || entry.trim().is_empty() {
        return Err("插件 entry 需为 1–120 个字符".into());
    }
    if entry.contains('\\') || entry.starts_with('/') {
        return Err("插件 entry 必须是包内相对路径，且不能包含反斜杠".into());
    }
    let parts: Vec<&str> = entry.split('/').collect();
    if parts.len() > 4 {
        return Err("插件 entry 路径过深".into());
    }
    for part in &parts {
        if part.is_empty() || *part == "." || *part == ".." {
            return Err("插件 entry 不能包含空段、. 或 ..".into());
        }
        if !part
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '_' | '-' | '.'))
        {
            return Err("插件 entry 路径包含非法字符".into());
        }
    }
    let Some(last) = parts.last() else {
        return Err("插件 entry 不能为空".into());
    };
    if !last.ends_with(".js") && !last.ends_with(".mjs") {
        return Err("runtime=quickjs 的插件 entry 必须是 .js 或 .mjs 文件".into());
    }
    Ok(())
}

/// 把旧版声明式 JSON 音源清单升级为统一插件清单。
pub fn migrate_legacy_manifest(raw: &str) -> Result<PluginManifest, String> {
    if raw.len() > MAX_MANIFEST_BYTES {
        return Err("插件清单超过 64 KB".into());
    }
    let old: AudioPluginDoc = parse_plugin_doc(raw)?;
    let Some(audio_source) = old.audio_source else {
        return Err("旧版插件清单缺少 audioSource".into());
    };
    let mut permissions = Vec::new();
    for cap in &old.capabilities {
        let mapped = match cap.as_str() {
            "network.fetch" => Permission::NetworkHttp,
            "audio.music" => Permission::AudioMusic,
            "audio.audiobook" => Permission::AudioAudiobook,
            "ui.page" => Permission::UiSlots,
            "library.read" => Permission::LibraryRead,
            "transcript.read" => Permission::TranscriptRead,
            "player.read" => Permission::PlayerRead,
            "notes.read" => Permission::NotesRead,
            other => return Err(format!("旧版插件清单包含未知能力：{other}")),
        };
        if !permissions.contains(&mapped) {
            permissions.push(mapped);
        }
    }
    let manifest = PluginManifest {
        manifest_version: MAX_MANIFEST_VERSION,
        id: old.id,
        name: old.name,
        version: old.version,
        api_version: CURRENT_HOST_API_MAJOR.to_string(),
        runtime: RuntimeKind::Declarative,
        entry: None,
        permissions,
        compatibility: Compatibility::default(),
        ui: PluginUiSpec::default(),
        provides: Vec::new(),
        audio_source: Some(audio_source),
        triggers: Vec::new(),
        author: old.author,
        description: old.description,
    };
    manifest.validate(CURRENT_HOST_API_MAJOR)?;
    Ok(manifest)
}

/// 导入统一入口：优先按新清单解析；没有 `runtime` / `apiVersion` 的旧 JSON 走迁移。
pub fn parse_manifest(
    raw: &str,
    host_api_major: u32,
) -> Result<(PluginManifest, ApiCompatibility), String> {
    if raw.len() > MAX_MANIFEST_BYTES {
        return Err("插件清单超过 64 KB".into());
    }
    let value: Value = serde_json::from_str(raw.trim_start_matches('\u{feff}'))
        .map_err(|e| format!("插件清单不是有效的 JSON：{e}"))?;
    let is_new = value.get("runtime").is_some() || value.get("apiVersion").is_some();
    if !is_new {
        let manifest = migrate_legacy_manifest(raw)?;
        let compat = api_compatibility(&manifest.api_version, host_api_major).compat_ok()?;
        return Ok((manifest, compat));
    }
    let manifest: PluginManifest =
        serde_json::from_value(value).map_err(|e| format!("插件清单字段无效：{e}"))?;
    let compat = manifest.validate(host_api_major)?;
    Ok((manifest, compat))
}

impl ApiCompatibility {
    pub fn is_deprecated(&self) -> bool {
        matches!(self, ApiCompatibility::Deprecated { .. })
    }
}

// `api_compatibility` 返回 Unsupported 时给 parse_manifest 的调用者转成错误。
trait IntoCompatResult {
    fn compat_ok(self) -> Result<ApiCompatibility, String>;
}

impl IntoCompatResult for ApiCompatibility {
    fn compat_ok(self) -> Result<ApiCompatibility, String> {
        match self {
            ApiCompatibility::Unsupported { reason } => Err(reason),
            other => Ok(other),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn quickjs_manifest(entry: &str) -> PluginManifest {
        PluginManifest {
            manifest_version: 1,
            id: "com.example.radio".into(),
            name: "示例电台".into(),
            version: "1.0.0".into(),
            api_version: "1".into(),
            runtime: RuntimeKind::QuickJs,
            entry: Some(entry.into()),
            permissions: vec![Permission::NetworkHttp, Permission::AudioMusic],
            compatibility: Compatibility::default(),
            ui: PluginUiSpec::default(),
            provides: Vec::new(),
            audio_source: None,
            triggers: Vec::new(),
            author: "test".into(),
            description: String::new(),
        }
    }

    #[test]
    fn quickjs_manifest_validates_entry() {
        assert!(quickjs_manifest("main.mjs").validate(1).is_ok());
        assert!(quickjs_manifest("src/main.js").validate(1).is_ok());
        assert!(quickjs_manifest("../escape.mjs").validate(1).is_err());
        assert!(quickjs_manifest("main.txt").validate(1).is_err());
        assert!(quickjs_manifest("C:/main.mjs").validate(1).is_err());
    }

    #[test]
    fn api_window_supports_current_and_previous_major() {
        assert_eq!(api_compatibility("1", 1), ApiCompatibility::Supported);
        assert_eq!(
            api_compatibility("1", 2),
            ApiCompatibility::Deprecated {
                plugin_major: 1,
                host_major: 2
            }
        );
        assert!(matches!(
            api_compatibility("1", 3),
            ApiCompatibility::Unsupported { .. }
        ));
        assert!(matches!(
            api_compatibility("2", 1),
            ApiCompatibility::Unsupported { .. }
        ));
        assert!(matches!(
            api_compatibility("abc", 1),
            ApiCompatibility::Unsupported { .. }
        ));
    }

    #[test]
    fn provides_roles_require_quickjs_and_valid_unique_names() {
        let mut manifest = quickjs_manifest("main.mjs");
        manifest.provides = vec!["media.home".into()];
        assert!(manifest.validate(1).is_ok());
        let json = serde_json::to_string(&manifest).unwrap();
        assert!(json.contains("\"provides\":[\"media.home\"]"));
        assert!(!json.contains("\"music\""));

        manifest.provides = vec!["Media.Home".into()];
        assert!(
            manifest
                .validate(1)
                .unwrap_err()
                .contains("provides 角色无效")
        );
        manifest.provides = vec!["media".into()];
        assert!(
            manifest
                .validate(1)
                .unwrap_err()
                .contains("provides 角色无效")
        );
        manifest.provides = vec!["media.home".into(), "media.home".into()];
        assert!(manifest.validate(1).unwrap_err().contains("重复"));

        let mut declarative = quickjs_manifest("main.mjs");
        declarative.runtime = RuntimeKind::Declarative;
        declarative.entry = None;
        declarative.provides = vec!["media.home".into()];
        declarative.audio_source = Some(
            serde_json::from_str(
                r#"{"media":"music","search":{"url":"https://example.com","items":"items","map":{"id":"id","title":"title","stream":"stream"}}}"#,
            )
            .unwrap(),
        );
        let err = declarative.validate(1).unwrap_err();
        assert!(err.contains("runtime=quickjs"), "{err}");
    }

    #[test]
    fn lx_compat_requires_quickjs_network_and_audio_permissions() {
        let mut manifest = quickjs_manifest("main.js");
        manifest.compatibility.lx = true;
        assert!(manifest.validate(1).is_ok());
        manifest
            .permissions
            .retain(|p| *p != Permission::NetworkHttp);
        assert!(manifest.validate(1).unwrap_err().contains("network.http"));
        manifest.permissions.push(Permission::NetworkHttp);
        manifest
            .permissions
            .retain(|p| !matches!(p, Permission::AudioMusic | Permission::AudioAudiobook));
        assert!(manifest.validate(1).unwrap_err().contains("audio.music"));
    }

    #[test]
    fn musicfree_compat_requires_quickjs_network_audio_and_excludes_lx() {
        let mut manifest = quickjs_manifest("main.js");
        manifest.compatibility.musicfree = true;
        assert!(manifest.validate(1).is_ok());
        manifest.compatibility.lx = true;
        assert!(manifest.validate(1).unwrap_err().contains("不能同时启用"));
        manifest.compatibility.lx = false;
        manifest
            .permissions
            .retain(|p| *p != Permission::NetworkHttp);
        assert!(manifest.validate(1).unwrap_err().contains("network.http"));
    }

    #[test]
    fn ui_slots_and_overlays_require_known_names_and_permissions() {
        let mut manifest = quickjs_manifest("main.js");
        manifest.ui.slots = vec!["player.footer".into()];
        assert!(manifest.validate(1).unwrap_err().contains("ui.slots 权限"));
        manifest.permissions.push(Permission::UiSlots);
        assert!(manifest.validate(1).is_ok());
        manifest.ui.slots = vec!["unknown.slot".into()];
        assert!(manifest.validate(1).unwrap_err().contains("未知宿主插槽"));
        manifest.ui.slots = vec!["player.footer".into(), "player.footer".into()];
        assert!(manifest.validate(1).unwrap_err().contains("重复"));
        manifest.ui.slots.clear();
        manifest.ui.overlays = vec!["now-playing-banner".into()];
        assert!(
            manifest
                .validate(1)
                .unwrap_err()
                .contains("ui.overlay 权限")
        );
        manifest.permissions.push(Permission::UiOverlay);
        assert!(manifest.validate(1).is_ok());
        manifest.ui.overlays = vec!["Bad Name".into()];
        assert!(manifest.validate(1).unwrap_err().contains("浮层标识无效"));
    }

    #[test]
    fn triggers_require_background_permission_and_valid_shapes() {
        let mut manifest = quickjs_manifest("main.mjs");
        manifest.triggers = vec![PluginTrigger {
            id: "boot".into(),
            kind: TriggerKind::Startup,
            interval_seconds: None,
            event: None,
        }];
        assert!(manifest.validate(1).unwrap_err().contains("background"));

        manifest.permissions.push(Permission::Background);
        assert!(manifest.validate(1).is_ok());

        manifest.triggers = vec![PluginTrigger {
            id: "too-fast".into(),
            kind: TriggerKind::Interval,
            interval_seconds: Some(5),
            event: None,
        }];
        assert!(
            manifest
                .validate(1)
                .unwrap_err()
                .contains("intervalSeconds")
        );

        manifest.triggers = vec![
            PluginTrigger {
                id: "dup".into(),
                kind: TriggerKind::Startup,
                interval_seconds: None,
                event: None,
            },
            PluginTrigger {
                id: "dup".into(),
                kind: TriggerKind::Event,
                interval_seconds: None,
                event: Some("episode.started".into()),
            },
        ];
        assert!(manifest.validate(1).unwrap_err().contains("重复"));
    }

    #[test]
    fn declarative_manifest_requires_matching_media_permission() {
        let raw = r#"{
          "id":"com.example.audio",
          "name":"示例音源",
          "version":"1.0.0",
          "capabilities":["network.fetch","audio.music"],
          "audioSource":{"media":"music","search":{"url":"https://example.com/search?q={query}","items":"items","map":{"id":"id","title":"title"}}}
        }"#;
        let (manifest, _) = parse_manifest(raw, 1).unwrap();
        assert_eq!(manifest.runtime, RuntimeKind::Declarative);
        assert!(manifest.permissions.contains(&Permission::NetworkHttp));
        assert!(manifest.permissions.contains(&Permission::AudioMusic));

        let bad = r#"{
          "id":"com.example.audio",
          "name":"示例音源",
          "version":"1.0.0",
          "capabilities":["audio.music"],
          "audioSource":{"media":"audiobook","search":{"url":"https://example.com/search?q={query}","items":"items","map":{"id":"id","title":"title"}}}
        }"#;
        assert!(parse_manifest(bad, 1).is_err());
    }

    #[test]
    fn new_manifest_round_trips() {
        let m = quickjs_manifest("main.mjs");
        let raw = serde_json::to_string(&m).unwrap();
        let (parsed, compat) = parse_manifest(&raw, 1).unwrap();
        assert_eq!(parsed, m);
        assert_eq!(compat, ApiCompatibility::Supported);
    }
}
