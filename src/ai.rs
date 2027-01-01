//! AI 学英语的 LLM 通道（服务层）：协议拼装在 [`mt_core::llm`]，这里只做 HTTP。
//!
//! 一次调用一把钥匙：没有全局缓存、没有后台单例，方便在验收里直接换端点。
//! 调用方负责放到后台线程（见 `app::ai`），本模块的函数都是阻塞的。

use crate::error::{AppError, AppResult};
use mt_core::llm::{self, Provider};
use std::time::Duration;

/// 一次对话的四件套，直接映射真壳 `TrConfig` 的前四项。
#[derive(Clone, Debug, Default)]
pub struct LlmConfig {
    pub provider: String,
    pub endpoint: String,
    pub key: String,
    pub model: String,
}

impl LlmConfig {
    /// 服务商解析：别名与默认值都在 `mt_core::llm::provider`。
    pub fn provider(&self) -> AppResult<&'static Provider> {
        llm::provider(&self.provider)
            .ok_or_else(|| AppError::ai(format!("未知 AI 服务商：{}", self.provider.trim())))
    }

    /// 模型名：留空就落到服务商默认（真壳首次进入时也是默认值）。
    pub fn model_or_default(&self, p: &Provider) -> String {
        let m = self.model.trim();
        if m.is_empty() {
            p.model.to_string()
        } else {
            m.to_string()
        }
    }

    /// 能不能发请求：只差 key 与地址，缺什么说什么。
    pub fn check(&self) -> AppResult<()> {
        if self.key.trim().is_empty() {
            return Err(AppError::ai("AI 学英语需要 API Key"));
        }
        let p = self.provider()?;
        if self.endpoint.trim().is_empty() && self.provider.trim() == "custom" {
            return Err(AppError::ai("请先填写 AI 接口地址"));
        }
        let base = if self.endpoint.trim().is_empty() {
            p.endpoint
        } else {
            self.endpoint.trim()
        };
        llm::validate_endpoint(base).map_err(|e| AppError::ai(e.to_string()))?;
        Ok(())
    }
}

/// 把 ureq 的失败翻成 `AppError::ai`：HTTP 状态码与响应体前 200 字都要留下。
fn http_err(what: &str, e: ureq::Error) -> AppError {
    match e {
        ureq::Error::Status(code, resp) => {
            let body = resp.into_string().unwrap_or_default();
            AppError::ai(format!("{what}返回 HTTP {code}：{}", llm::snippet(&body)))
        }
        other => AppError::ai(format!("{what}请求失败：{other}")),
    }
}

fn read_body(resp: ureq::Response, what: &str) -> AppResult<String> {
    resp.into_string()
        .map_err(|e| AppError::ai(format!("{what}读取响应失败：{e}")))
}

/// `POST /chat/completions`（或 Claude/Gemini 的等价物），返回助手纯文本。
pub fn chat(cfg: &LlmConfig, system: &str, user: &str) -> AppResult<String> {
    cfg.check()?;
    let p = cfg.provider()?;
    let model = cfg.model_or_default(p);
    let url = llm::chat_url(p, &cfg.endpoint, &model).map_err(|e| AppError::ai(e.to_string()))?;
    let body = llm::chat_body(p, &model, system, user);
    let text = serde_json::to_string(&body)?;
    let mut req = ureq::post(&url)
        .timeout(Duration::from_secs(120))
        .set("content-type", "application/json");
    for (k, v) in llm::auth_headers(p, cfg.key.trim()) {
        req = req.set(k, &v);
    }
    let resp = req.send_string(&text).map_err(|e| http_err("AI 服务", e))?;
    let raw = read_body(resp, "AI 服务")?;
    llm::parse_chat(p, &raw).map_err(|e| AppError::ai(e.to_string()))
}

/// `GET /models`：拿来给设置面的模型下拉兜底（真壳「拉模型列表」）。
pub fn models(cfg: &LlmConfig) -> AppResult<Vec<(String, String)>> {
    if cfg.key.trim().is_empty() {
        return Err(AppError::ai("获取模型列表需要 API Key"));
    }
    let p = cfg.provider()?;
    let url = llm::models_url(p, &cfg.endpoint).map_err(|e| AppError::ai(e.to_string()))?;
    let mut req = ureq::get(&url).timeout(Duration::from_secs(20));
    for (k, v) in llm::auth_headers(p, cfg.key.trim()) {
        req = req.set(k, &v);
    }
    let resp = req.call().map_err(|e| http_err("模型列表", e))?;
    let raw = read_body(resp, "模型列表")?;
    llm::parse_models(p, &raw).map_err(|e| AppError::ai(e.to_string()))
}

/// 真壳 `studyTestConnection`：一句 `OK?`，成功文案带回复前 40 字。
pub fn test_connection(cfg: &LlmConfig) -> AppResult<String> {
    let reply = chat(
        cfg,
        "You are a connection tester. Reply with exactly OK.",
        "OK?",
    )?;
    let head: String = reply.trim().chars().take(40).collect();
    Ok(format!("连接正常：{head}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn provider_errors_are_classified_as_ai() {
        let cfg = LlmConfig {
            provider: "nope".into(),
            ..Default::default()
        };
        let e = cfg.provider().unwrap_err();
        assert_eq!(e.kind(), "ai");
        assert!(e.to_string().contains("nope"));
    }

    #[test]
    fn missing_key_is_reported_before_network() {
        let cfg = LlmConfig {
            provider: "openai".into(),
            ..Default::default()
        };
        assert!(cfg.check().unwrap_err().to_string().contains("API Key"));
    }

    #[test]
    fn custom_provider_needs_endpoint() {
        let cfg = LlmConfig {
            provider: "custom".into(),
            key: "k".into(),
            ..Default::default()
        };
        assert!(cfg.check().unwrap_err().to_string().contains("接口地址"));
    }

    #[test]
    fn plain_http_remote_endpoint_is_rejected_before_network() {
        let cfg = LlmConfig {
            provider: "custom".into(),
            key: "k".into(),
            endpoint: "http://api.example.com/v1".into(),
            ..Default::default()
        };
        assert!(cfg.check().unwrap_err().to_string().contains("https://"));
    }

    #[test]
    fn loopback_http_endpoint_is_allowed() {
        for endpoint in [
            "http://127.0.0.1:11434/v1",
            "http://localhost:8080/v1",
            "http://[::1]:8080/v1",
        ] {
            let cfg = LlmConfig {
                provider: "custom".into(),
                key: "k".into(),
                endpoint: endpoint.into(),
                ..Default::default()
            };
            assert!(cfg.check().is_ok(), "{endpoint}");
        }
    }

    #[test]
    fn empty_model_falls_back_to_provider_default() {
        let cfg = LlmConfig {
            provider: "deepseek".into(),
            ..Default::default()
        };
        let p = cfg.provider().unwrap();
        assert_eq!(cfg.model_or_default(p), "deepseek-chat");
    }
}
