//! AI 学英语的 LLM 通道（纯逻辑）。
//!
//! 逐条对齐真壳 `apps/windows/src-tauri/src/translate.rs`：
//! `llm_chat` / `llm_models` 的**协议部分**都在这里——服务商表、URL 拼装、
//! 请求体、响应与模型列表解析。真正的网络 IO 在 `src/ai.rs`，本模块只有
//! `std + serde_json`，可脱网单测。

use std::fmt;

/// 领域层 LLM 协议错误：只携带文案（UI 会直接展示/拼 toast），
/// 不引第三方错误库；壳层在 src/ai.rs 里映射成自己的 AppError::Ai。
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct LlmError(String);

impl LlmError {
    pub fn msg(m: impl Into<String>) -> Self {
        Self(m.into())
    }
}

impl fmt::Display for LlmError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for LlmError {}

impl From<String> for LlmError {
    fn from(s: String) -> Self {
        Self(s)
    }
}

impl From<&str> for LlmError {
    fn from(s: &str) -> Self {
        Self(s.to_string())
    }
}

use serde_json::{Value, json};

/// 三种线上协议。同一协议下换服务商只变端点与默认模型。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Protocol {
    /// `POST {base}/chat/completions`，`Authorization: Bearer`。
    OpenAi,
    /// `POST {base}/v1/messages`，`x-api-key` + `anthropic-version`。
    Claude,
    /// `POST {base}/models/{model}:generateContent`，`x-goog-api-key`。
    Gemini,
}

/// 一家服务商：默认端点与默认模型照真壳 `study/engine.js:8-15`。
#[derive(Clone, Copy, Debug)]
pub struct Provider {
    pub id: &'static str,
    pub label: &'static str,
    pub endpoint: &'static str,
    pub model: &'static str,
    pub proto: Protocol,
}

pub const PROVIDERS: [Provider; 7] = [
    Provider {
        id: "openai",
        label: "OpenAI",
        endpoint: "https://api.openai.com/v1",
        model: "gpt-4o-mini",
        proto: Protocol::OpenAi,
    },
    Provider {
        id: "claude",
        label: "Claude",
        endpoint: "https://api.anthropic.com/v1/messages",
        model: "claude-3-5-sonnet-latest",
        proto: Protocol::Claude,
    },
    Provider {
        id: "gemini",
        label: "Gemini",
        endpoint: "https://generativelanguage.googleapis.com/v1beta",
        model: "gemini-3.5-flash-lite",
        proto: Protocol::Gemini,
    },
    Provider {
        id: "deepseek",
        label: "DeepSeek",
        endpoint: "https://api.deepseek.com/v1",
        model: "deepseek-chat",
        proto: Protocol::OpenAi,
    },
    Provider {
        id: "kimi",
        label: "Kimi",
        endpoint: "https://api.moonshot.cn/v1",
        model: "kimi-k2-0905-preview",
        proto: Protocol::OpenAi,
    },
    Provider {
        id: "glm",
        label: "GLM",
        endpoint: "https://open.bigmodel.cn/api/paas/v4",
        model: "glm-4-plus",
        proto: Protocol::OpenAi,
    },
    Provider {
        id: "custom",
        label: "自定义",
        endpoint: "",
        model: "",
        proto: Protocol::OpenAi,
    },
];

/// 别名与真壳 `llm_chat` 的 `match` 一致：`anthropic`→claude、`google`→gemini、
/// `openai-compatible`→custom。空串按 openai 处理（真壳也是这个默认）。
pub fn provider(id: &str) -> Option<&'static Provider> {
    let id = id.trim().to_ascii_lowercase();
    let id = match id.as_str() {
        "" => "openai",
        "anthropic" => "claude",
        "google" => "gemini",
        "openai-compatible" => "custom",
        other => other,
    };
    PROVIDERS.iter().find(|p| p.id == id)
}

/// 校验接口地址协议：只允许 HTTPS；本机回环地址（Ollama 等）允许 HTTP。
/// 防止用户误填 `http://` 远程地址时把 API Key 明文发上公网。
pub fn validate_endpoint(url: &str) -> Result<(), LlmError> {
    let s = url.trim();
    if s.is_empty() {
        return Err("请先填写接口地址".into());
    }
    if s.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return Err("接口地址不能包含空白或控制字符".into());
    }
    let lower = s.to_ascii_lowercase();
    if let Some(rest) = lower.strip_prefix("https://") {
        let host = rest.split(['/', '?', '#']).next().unwrap_or("");
        if !host.is_empty() && !host.starts_with(':') {
            return Ok(());
        }
    } else if let Some(rest) = lower.strip_prefix("http://") {
        for host in ["127.0.0.1", "localhost", "[::1]"] {
            if let Some(after) = rest.strip_prefix(host)
                && (after.is_empty()
                    || after.starts_with(':')
                    || after.starts_with('/')
                    || after.starts_with('?')
                    || after.starts_with('#'))
            {
                return Ok(());
            }
        }
    }
    Err("接口地址只允许 https://，或本机 http://localhost / http://127.0.0.1 / http://[::1]".into())
}

/// 服务商没填端点就用默认；填了就按协议补全路径。
pub fn chat_url(p: &Provider, endpoint: &str, model: &str) -> Result<String, LlmError> {
    let raw = endpoint.trim();
    let base = if raw.is_empty() { p.endpoint } else { raw };
    let base = base.trim_end_matches('/');
    if base.is_empty() {
        return Err("请先填写 AI 接口地址".into());
    }
    validate_endpoint(base)?;
    Ok(match p.proto {
        Protocol::OpenAi => {
            if base.ends_with("/chat/completions") {
                base.to_string()
            } else {
                format!("{base}/chat/completions")
            }
        }
        Protocol::Claude => {
            if base.ends_with("/messages") {
                base.to_string()
            } else if base.ends_with("/v1") {
                format!("{base}/messages")
            } else {
                format!("{base}/v1/messages")
            }
        }
        Protocol::Gemini => {
            if base.contains(":generateContent") {
                base.to_string()
            } else if base.contains("{model}") {
                base.replace("{model}", model)
            } else if base.contains("/models/") {
                format!("{base}:generateContent")
            } else if base.ends_with("/models") {
                format!("{base}/{model}:generateContent")
            } else {
                format!("{base}/models/{model}:generateContent")
            }
        }
    })
}

/// 模型列表地址：真壳 `models_url` / `claude_models_url` / `gemini_models_url`。
pub fn models_url(p: &Provider, endpoint: &str) -> Result<String, LlmError> {
    let raw = endpoint.trim();
    let base = if raw.is_empty() { p.endpoint } else { raw };
    let mut base = base.trim_end_matches('/').to_string();
    if base.is_empty() {
        return Err("请先填写 AI 接口地址".into());
    }
    validate_endpoint(&base)?;
    Ok(match p.proto {
        Protocol::OpenAi => {
            if base.ends_with("/chat/completions") {
                base.truncate(base.len() - "/chat/completions".len());
            }
            if base.ends_with("/models") {
                base
            } else {
                format!("{base}/models")
            }
        }
        Protocol::Claude => {
            if base.ends_with("/models") {
                base
            } else if base.ends_with("/messages") {
                base.truncate(base.len() - "/messages".len());
                format!("{base}/models")
            } else if base.ends_with("/v1") {
                format!("{base}/models")
            } else {
                format!("{base}/v1/models")
            }
        }
        Protocol::Gemini => {
            if let Some(pos) = base.find(":generateContent") {
                base.truncate(pos);
            }
            if let Some(pos) = base.find("/models/") {
                base.truncate(pos + "/models".len());
            }
            if base.ends_with("/models") {
                base
            } else {
                format!("{base}/models")
            }
        }
    })
}

/// 认证头：OpenAI 系走 `Bearer`，Claude 走 `x-api-key`，Gemini 走 `x-goog-api-key`。
pub fn auth_headers(p: &Provider, key: &str) -> Vec<(&'static str, String)> {
    match p.proto {
        Protocol::OpenAi => vec![("authorization", format!("Bearer {key}"))],
        Protocol::Claude => vec![
            ("x-api-key", key.to_string()),
            ("anthropic-version", "2023-06-01".to_string()),
        ],
        Protocol::Gemini => vec![("x-goog-api-key", key.to_string())],
    }
}

/// 请求体：`temperature 0.3`，Claude/Gemini 的 token 上限 4096（真壳同值）。
pub fn chat_body(p: &Provider, model: &str, system: &str, user: &str) -> Value {
    match p.proto {
        Protocol::OpenAi => json!({
            "model": model,
            "temperature": 0.3,
            "messages": [
                {"role": "system", "content": system},
                {"role": "user", "content": user}
            ]
        }),
        Protocol::Claude => json!({
            "model": model,
            "max_tokens": 4096,
            "temperature": 0.3,
            "system": system,
            "messages": [{"role": "user", "content": user}]
        }),
        Protocol::Gemini => json!({
            "systemInstruction": {"parts": [{"text": system}]},
            "contents": [{"role": "user", "parts": [{"text": user}]}],
            "generationConfig": {"temperature": 0.3, "maxOutputTokens": 4096}
        }),
    }
}

/// 响应正文过长的截断：报错信息里只带前 200 字，避免把整页 HTML 砸进 toast。
pub fn snippet(raw: &str) -> String {
    let t = raw.trim();
    if t.chars().count() <= 200 {
        return t.to_string();
    }
    let cut: String = t.chars().take(200).collect();
    format!("{cut}…")
}

/// 从响应里取助手文本。三种协议的形状各写一支。
pub fn parse_chat(p: &Provider, raw: &str) -> Result<String, LlmError> {
    let parsed: Value =
        serde_json::from_str(raw).map_err(|_| format!("AI 服务响应不是 JSON：{}", snippet(raw)))?;
    match p.proto {
        Protocol::OpenAi => {
            let msg = &parsed["choices"][0]["message"]["content"];
            if let Some(text) = msg.as_str() {
                return Ok(text.to_string());
            }
            if let Some(parts) = msg.as_array() {
                let joined: String = parts
                    .iter()
                    .filter_map(|part| part["text"].as_str())
                    .collect();
                if !joined.is_empty() {
                    return Ok(joined);
                }
            }
            Err(format!(
                "AI 服务响应缺少 choices[0].message.content：{}",
                snippet(raw)
            )
            .into())
        }
        Protocol::Claude => {
            let joined: String = parsed["content"]
                .as_array()
                .map(|parts| {
                    parts
                        .iter()
                        .filter_map(|part| part["text"].as_str())
                        .collect()
                })
                .unwrap_or_default();
            if joined.is_empty() {
                return Err(format!("Claude 响应缺少 content 文本：{}", snippet(raw)).into());
            }
            Ok(joined)
        }
        Protocol::Gemini => {
            let joined: String = parsed["candidates"][0]["content"]["parts"]
                .as_array()
                .map(|parts| {
                    parts
                        .iter()
                        .filter_map(|part| part["text"].as_str())
                        .collect()
                })
                .unwrap_or_default();
            if joined.is_empty() {
                let reason = parsed["promptFeedback"]["blockReason"]
                    .as_str()
                    .unwrap_or("");
                let tag = if reason.is_empty() {
                    String::new()
                } else {
                    format!("（{reason}）")
                };
                return Err(format!("Gemini 没有返回文本{tag}：{}", snippet(raw)).into());
            }
            Ok(joined)
        }
    }
}

/// 模型列表：返回 `(id, 显示名)`，按 id 排序，空列表视为错误（真壳同）。
pub fn parse_models(p: &Provider, raw: &str) -> Result<Vec<(String, String)>, LlmError> {
    let parsed: Value = serde_json::from_str(raw)
        .map_err(|_| format!("模型列表响应不是 JSON：{}", snippet(raw)))?;
    let mut out: Vec<(String, String)> = Vec::new();
    if p.proto == Protocol::Gemini {
        let arr = parsed["models"]
            .as_array()
            .ok_or_else(|| format!("模型列表响应缺少 models 数组：{}", snippet(raw)))?;
        for item in arr {
            let Some(name) = item["name"].as_str().map(str::trim) else {
                continue;
            };
            let id = name.strip_prefix("models/").unwrap_or(name);
            if id.is_empty() {
                continue;
            }
            if let Some(methods) = item["supportedGenerationMethods"].as_array()
                && !methods
                    .iter()
                    .any(|m| m.as_str() == Some("generateContent"))
            {
                continue;
            }
            let title = item["displayName"].as_str().unwrap_or(id);
            out.push((id.to_string(), title.to_string()));
        }
        out.sort_by(|a, b| a.0.cmp(&b.0));
        if out.is_empty() {
            return Err(LlmError::msg(format!(
                "Gemini 没有返回可用的 generateContent 模型：{}",
                snippet(raw)
            )));
        }
        return Ok(out);
    }
    let arr = parsed["data"]
        .as_array()
        .ok_or_else(|| format!("模型列表响应缺少 data 数组：{}", snippet(raw)))?;
    for item in arr {
        let Some(id) = item["id"].as_str().map(str::trim) else {
            continue;
        };
        if id.is_empty() {
            continue;
        }
        let name = item["display_name"]
            .as_str()
            .or_else(|| item["name"].as_str())
            .unwrap_or(id);
        out.push((id.to_string(), name.to_string()));
    }
    out.sort_by(|a, b| a.0.cmp(&b.0));
    if out.is_empty() {
        return Err(format!("服务商没有返回可用模型：{}", snippet(raw)).into());
    }
    Ok(out)
}

/// 从模型回复里抠 JSON：真壳 `studyParseJson` 的口径——先剥 ``` 围栏，
/// 再取第一个 `{`/`[` 到最后一个配对字符，容忍模型多说一句开场白。
pub fn extract_json(text: &str) -> Option<String> {
    let t = text.trim();
    let t = if let Some(rest) = t.strip_prefix("```") {
        let rest = rest.trim_start_matches("json").trim_start_matches("JSON");
        let rest = rest.trim_start_matches('\n');
        match rest.rfind("```") {
            Some(i) => &rest[..i],
            None => rest,
        }
    } else {
        t
    };
    let t = t.trim();
    let starts = t.find(['{', '['])?;
    let end_brace = t.rfind('}');
    let end_bracket = t.rfind(']');
    let end = match (end_brace, end_bracket) {
        (Some(a), Some(b)) => a.max(b),
        (Some(a), None) => a,
        (None, Some(b)) => b,
        (None, None) => return None,
    };
    if end < starts {
        return None;
    }
    Some(t[starts..=end].to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn p(id: &str) -> &'static Provider {
        provider(id).expect("known provider")
    }

    #[test]
    fn aliases_resolve_like_the_shell() {
        assert_eq!(p("anthropic").id, "claude");
        assert_eq!(p("google").id, "gemini");
        assert_eq!(p("openai-compatible").id, "custom");
        assert_eq!(p("").id, "openai");
        assert_eq!(p(" deepseek ").id, "deepseek");
        assert!(provider("nope").is_none());
    }

    #[test]
    fn chat_url_follows_each_protocol() {
        let openai = p("openai");
        assert_eq!(
            chat_url(openai, "", "gpt-4o-mini").unwrap(),
            "https://api.openai.com/v1/chat/completions"
        );
        assert_eq!(
            chat_url(openai, "http://127.0.0.1:9/v1/chat/completions", "m").unwrap(),
            "http://127.0.0.1:9/v1/chat/completions"
        );
        let claude = p("claude");
        assert_eq!(
            chat_url(claude, "https://api.anthropic.com/v1", "c").unwrap(),
            "https://api.anthropic.com/v1/messages"
        );
        let gemini = p("gemini");
        assert_eq!(
            chat_url(gemini, "https://g/v1beta", "gemini-2.5-flash").unwrap(),
            "https://g/v1beta/models/gemini-2.5-flash:generateContent"
        );
        // 真壳先判 `:generateContent`，用户自己填全了就原样用
        assert_eq!(
            chat_url(
                gemini,
                "https://g/v1beta/models/{model}:generateContent",
                "x"
            )
            .unwrap(),
            "https://g/v1beta/models/{model}:generateContent"
        );
        // `{model}` 分支只做替换，不补 `:generateContent`（真壳原样）
        assert_eq!(
            chat_url(gemini, "https://g/v1beta/models/{model}", "x").unwrap(),
            "https://g/v1beta/models/x"
        );
        assert_eq!(
            chat_url(gemini, "https://g/v1beta/models/m1", "x").unwrap(),
            "https://g/v1beta/models/m1:generateContent"
        );
    }

    #[test]
    fn models_url_strips_chat_completions() {
        assert_eq!(
            models_url(p("openai"), "https://api.openai.com/v1/chat/completions").unwrap(),
            "https://api.openai.com/v1/models"
        );
        assert_eq!(
            models_url(p("claude"), "https://api.anthropic.com/v1/messages").unwrap(),
            "https://api.anthropic.com/v1/models"
        );
        assert_eq!(
            models_url(p("gemini"), "https://g/v1beta/models/x:generateContent").unwrap(),
            "https://g/v1beta/models"
        );
    }

    #[test]
    fn endpoint_scheme_requires_https_or_loopback() {
        assert!(validate_endpoint("https://api.example.com/v1").is_ok());
        assert!(validate_endpoint("http://127.0.0.1:11434/v1").is_ok());
        assert!(validate_endpoint("http://localhost:8080/v1").is_ok());
        assert!(validate_endpoint("http://[::1]:8080/v1").is_ok());
        for bad in [
            "http://api.example.com/v1",
            "http://localhost.evil.com/v1",
            "http://127.0.0.1.evil/v1",
            "ftp://example.com",
            "https://",
            "",
        ] {
            assert!(validate_endpoint(bad).is_err(), "should reject {bad}");
        }
        assert!(chat_url(p("openai"), "http://api.example.com/v1", "m").is_err());
        assert!(chat_url(p("openai"), "http://localhost:11434/v1", "m").is_ok());
        assert!(models_url(p("openai"), "http://api.example.com/v1").is_err());
    }

    #[test]
    fn auth_headers_match_protocol() {
        assert_eq!(
            auth_headers(p("deepseek"), "k")[0],
            ("authorization", "Bearer k".to_string())
        );
        assert_eq!(auth_headers(p("claude"), "k")[1].0, "anthropic-version");
        assert_eq!(auth_headers(p("gemini"), "k")[0].0, "x-goog-api-key");
    }

    #[test]
    fn chat_body_keeps_system_and_temperature() {
        let b = chat_body(p("openai"), "m", "sys", "usr");
        assert_eq!(b["temperature"], 0.3);
        assert_eq!(b["messages"][0]["role"], "system");
        let c = chat_body(p("claude"), "m", "sys", "usr");
        assert_eq!(c["max_tokens"], 4096);
        assert_eq!(c["system"], "sys");
        let g = chat_body(p("gemini"), "m", "sys", "usr");
        assert_eq!(g["systemInstruction"]["parts"][0]["text"], "sys");
        assert_eq!(g["generationConfig"]["maxOutputTokens"], 4096);
    }

    #[test]
    fn parse_chat_reads_all_three_shapes() {
        let o = r#"{"choices":[{"message":{"content":"hello"}}]}"#;
        assert_eq!(parse_chat(p("openai"), o).unwrap(), "hello");
        let oa = r#"{"choices":[{"message":{"content":[{"text":"a"},{"text":"b"}]}}]}"#;
        assert_eq!(parse_chat(p("openai"), oa).unwrap(), "ab");
        let c = r#"{"content":[{"type":"text","text":"hi"},{"type":"text","text":"!"}]}"#;
        assert_eq!(parse_chat(p("claude"), c).unwrap(), "hi!");
        let g = r#"{"candidates":[{"content":{"parts":[{"text":"yo"}]}}]}"#;
        assert_eq!(parse_chat(p("gemini"), g).unwrap(), "yo");
        let blocked = r#"{"candidates":[],"promptFeedback":{"blockReason":"SAFETY"}}"#;
        let err = parse_chat(p("gemini"), blocked).unwrap_err();
        assert!(err.to_string().contains("SAFETY"), "{err}");
        assert!(parse_chat(p("openai"), "<html>502</html>").is_err());
    }

    #[test]
    fn parse_models_sorts_and_filters() {
        let o = r#"{"data":[{"id":"b"},{"id":"a","display_name":"A"},{"id":""}]}"#;
        let list = parse_models(p("openai"), o).unwrap();
        assert_eq!(
            list,
            vec![("a".into(), "A".into()), ("b".into(), "b".into())]
        );
        let g = r#"{"models":[{"name":"models/x","displayName":"X","supportedGenerationMethods":["generateContent"]},{"name":"models/y","supportedGenerationMethods":["embedContent"]}]}"#;
        let list = parse_models(p("gemini"), g).unwrap();
        assert_eq!(list, vec![("x".into(), "X".into())]);
        let bad =
            r#"{"models":[{"name":"models/y","supportedGenerationMethods":["embedContent"]}]}"#;
        assert!(parse_models(p("gemini"), bad).is_err());
    }

    #[test]
    fn extract_json_survives_fences_and_chatter() {
        assert_eq!(
            extract_json("```json\n{\"a\":1}\n```").unwrap(),
            "{\"a\":1}"
        );
        assert_eq!(
            extract_json("好的，如下：{\"a\":[1,2]} 完毕").unwrap(),
            "{\"a\":[1,2]}"
        );
        assert_eq!(extract_json("[1,2,3]").unwrap(), "[1,2,3]");
        assert!(extract_json("没有 JSON").is_none());
    }

    #[test]
    fn snippet_caps_long_bodies_by_chars() {
        let long = "汉".repeat(500);
        let s = snippet(&long);
        assert_eq!(s.chars().count(), 201);
        assert!(s.ends_with('…'));
    }
}
