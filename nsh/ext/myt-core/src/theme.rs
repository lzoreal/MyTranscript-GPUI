//! theme.json 校验：复用 `mt_core::theme::ThemeSpec::parse` 与 `validate`，
//! 返回错误 / 警告文本供 TS 侧的 validateThemeSpec 使用。

use mt_core::theme::ThemeSpec;
use nsh_core::prelude::*;

/// 校验结果：`errors` 非空即不合法；`warnings` 只用于提示。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct ThemeValidation {
    pub ok: bool,
    pub errors: Vec<String>,
    pub warnings: Vec<String>,
}

fn issue_text(issue: &mt_core::theme::Issue) -> String {
    if issue.field.is_empty() {
        issue.message.clone()
    } else {
        format!("{}: {}", issue.field, issue.message)
    }
}

fn id_len_ok(id: &str) -> bool {
    let bytes = id.as_bytes();
    (2..=64).contains(&bytes.len())
        && (bytes[0].is_ascii_alphanumeric())
        && bytes[1..]
            .iter()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'-'))
}

/// 主题规格校验（schema v1 / v2）。
#[module]
pub struct Theme;

#[module]
impl Theme {
    /// 解析并校验一份 theme.json 文本；结构反序列化失败时落到 `errors`。
    pub fn validate(spec_json: String) -> ThemeValidation {
        match ThemeSpec::parse(&spec_json) {
            Err(err) => ThemeValidation {
                ok: false,
                errors: vec![format!("主题结构非法：{err}")],
                warnings: Vec::new(),
            },
            Ok(spec) => {
                let issues = spec.validate();
                let mut errors = Vec::new();
                let mut warnings = Vec::new();
                for issue in &issues {
                    if issue.is_error() {
                        errors.push(issue_text(issue));
                    } else {
                        warnings.push(issue_text(issue));
                    }
                }
                // TS 侧主题规格的 id 口径是 2–64 位；`mt-core` 允许单字符，这里补齐以保持两端一致。
                if !id_len_ok(&spec.id) && !errors.iter().any(|e| e.starts_with("id:")) {
                    errors.push("id: id 需为 2–64 位字母数字 . _ -".into());
                }
                ThemeValidation {
                    ok: errors.is_empty(),
                    errors,
                    warnings,
                }
            }
        }
    }

    /// 解析并输出规范化的 theme.json（默认值已补齐）；非法返回 null。
    pub fn normalize(spec_json: String) -> Option<String> {
        let spec = ThemeSpec::parse(&spec_json).ok()?;
        spec.is_valid().then(|| spec.to_json())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const VALID: &str = r##"{
        "schema": 2,
        "id": "user-aurora",
        "name": "极光测试",
        "readonly": false,
        "light": { "bg": "#f2f7fb", "panel": "#ffffff", "ink": "#10202c", "accent": "#0b6e99" },
        "dark": { "bg": "#0b1620", "panel": "#12242f", "ink": "#eaf4fb", "accent": "#4cc9f0" },
        "player_style": { "archetype": "vinyl", "cover": "circle", "controls": ["prev", "play", "next"], "progress": "line" },
        "lyric_style": { "layout": "scroll", "align": "center", "highlight": "line", "effect": "none" }
    }"##;

    #[test]
    fn accepts_v2_theme_and_rejects_bad_payload() {
        let ok = Theme::validate(VALID.into());
        assert!(ok.ok, "{:?}", ok.errors);
        assert!(ok.errors.is_empty());

        let bad = Theme::validate(
            r##"{"schema":2,"id":"x","name":"","light":{"bg":"oops","panel":"#fff","ink":"#000","accent":"#00f"}}"##.into(),
        );
        assert!(!bad.ok);
        assert!(bad.errors.iter().any(|e| e.contains("id")));
        assert!(bad.errors.iter().any(|e| e.contains("name")));
        assert!(bad.errors.iter().any(|e| e.contains("light.bg")));

        let not_json = Theme::validate("not json".into());
        assert!(!not_json.ok);
        assert!(not_json.errors[0].starts_with("主题结构非法"));
    }

    #[test]
    fn normalize_roundtrips_valid_theme() {
        let normalized = Theme::normalize(VALID.into()).expect("valid theme normalizes");
        let again = Theme::validate(normalized);
        assert!(again.ok, "{:?}", again.errors);
        assert!(Theme::normalize(r#"{"schema":2,"id":"bad"}"#.into()).is_none());
    }
}
