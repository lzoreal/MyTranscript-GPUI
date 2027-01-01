//! 主题 schema 门面：Android 与桌面共用 `mt_core::theme` 的 schema / 校验 / 解析。
//!
//! 这里只做 JSON 与领域模型之间的薄适配，不重复实现任何主题规则；纯 Kotlin 回退
//! （`com.myt.cover.theme.schema.ThemeSchemaKotlin`）按同一套语义实现，`RustSelfCheck` 做一致性自检。

use mt_core::theme::{Issue, ResolvedTheme, ThemeMode, ThemeSpec};
use serde::Serialize;
use serde_json::Value;

/// 校验结果（JNI `nativeThemeCheck` 信封里的 `check` 字段）。
#[derive(Clone, Debug, Serialize)]
pub struct ThemeCheck {
    pub id: String,
    pub name: String,
    /// 没有任何 `error` 级问题（警告不阻断导入/解析）。
    pub ok: bool,
    pub issues: Vec<Issue>,
}

/// schema v1 的 JSON Schema 文档。
pub fn schema() -> Value {
    mt_core::theme::json_schema()
}

/// 解析 `light` / `dark` 模式参数；与 Kotlin `ThemeMode.key` 同名。
pub fn parse_mode(mode: &str) -> Result<ThemeMode, String> {
    match mode {
        "light" => Ok(ThemeMode::Light),
        "dark" => Ok(ThemeMode::Dark),
        other => Err(format!("未知模式：{other}（可用 light / dark）")),
    }
}

/// 解析并校验一份 `theme.json`；JSON 结构错误也会收进 `issues`，不会 panic。
pub fn check(spec_json: &str) -> ThemeCheck {
    match ThemeSpec::parse(spec_json) {
        Ok(spec) => {
            let issues = spec.validate();
            let ok = !issues.iter().any(Issue::is_error);
            ThemeCheck {
                id: spec.id,
                name: spec.name,
                ok,
                issues,
            }
        }
        Err(e) => ThemeCheck {
            id: String::new(),
            name: String::new(),
            ok: false,
            issues: e.issues,
        },
    }
}

/// 按指定模式解析成渲染层可直接消费的完整主题；校验有 error 时返回问题列表。
pub fn resolve(spec_json: &str, mode: &str) -> Result<ResolvedTheme, Vec<Issue>> {
    let mode = parse_mode(mode).map_err(|message| vec![Issue::error("mode", message)])?;
    let spec = ThemeSpec::parse(spec_json).map_err(|e| e.issues)?;
    spec.resolve(mode).map_err(|e| e.issues)
}

#[cfg(test)]
mod tests {
    use super::*;

    const MINIMAL: &str = r##"{
        "schema": 1,
        "id": "morning-paper",
        "name": "晨间纸张",
        "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" }
    }"##;

    #[test]
    fn schema_is_shared_with_desktop() {
        let schema = schema();
        assert_eq!(
            schema["$id"],
            "https://mytranscript.local/schemas/theme-v2.json"
        );
        assert_eq!(
            schema["properties"]["schema"]["enum"],
            serde_json::json!([1, 2])
        );
        assert!(schema["properties"]["player_style"].is_object());
        assert!(schema["properties"]["lyric_style"].is_object());
        assert_eq!(schema["required"][0], "id");
        assert!(schema["$defs"]["tokens"]["required"].is_array());
    }

    #[test]
    fn check_accepts_minimal_theme_and_reports_missing_mode_warning() {
        let check = check(MINIMAL);
        assert!(check.ok, "{:?}", check.issues);
        assert_eq!(check.id, "morning-paper");
        assert_eq!(check.name, "晨间纸张");
        assert!(
            check
                .issues
                .iter()
                .any(|i| i.field == "dark" && !i.is_error())
        );
    }

    #[test]
    fn check_reports_errors_without_panicking() {
        let malformed = check("{ not json");
        assert!(!malformed.ok);
        assert!(!malformed.issues.is_empty());

        let bad = MINIMAL.replace("#f6f3ec", "f6f3ec");
        let bad_check = check(&bad);
        assert!(!bad_check.ok);
        assert!(
            bad_check
                .issues
                .iter()
                .any(|i| i.field == "light.bg" && i.is_error())
        );
    }

    #[test]
    fn resolve_falls_back_to_the_only_mode_and_matches_desktop_derivation() {
        let resolved = resolve(MINIMAL, "dark").expect("resolve");
        assert_eq!(resolved.mode, ThemeMode::Light);
        assert!(!resolved.dark);
        assert_eq!(resolved.tokens.bg.to_hex(), "#f6f3ec");
        // 与 mt-core 同一套派生规则（不是移动端另算一份）。
        let spec = ThemeSpec::parse(MINIMAL).unwrap();
        assert_eq!(resolved, spec.resolve(ThemeMode::Dark).unwrap());
    }

    #[test]
    fn resolve_rejects_unknown_mode_and_invalid_theme() {
        let mode_err = resolve(MINIMAL, "sepia").unwrap_err();
        assert_eq!(mode_err[0].field, "mode");

        let bad = MINIMAL.replace("\"name\": \"晨间纸张\"", "\"name\": \"\"");
        let err = resolve(&bad, "light").unwrap_err();
        assert!(err.iter().any(|i| i.field == "name"));
    }
}
