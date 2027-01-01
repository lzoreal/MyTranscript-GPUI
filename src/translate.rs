//! 自动翻译：真壳 `host.core.invoke('tr_translate', …)` 的 GPUI 侧实现。
//!
//! 真壳（`07-routes-pages.js` 的 `trBatch/trText`）把 `{engine,target,endpoint,key,region,model}`
//! 交给 Rust 命令，返回与输入等长的译文数组；`TR_CACHE` 在页面内存里做逐句缓存。
//! 这里三个引擎都发真请求：
//! - `mymemory`：免 Key，GET `api.mymemory.translated.net/get?q=…&langpair=en|zh-CN`
//! - `google`：免 Key，GET `translate.googleapis.com/translate_a/single?client=gtx…`（国内常被墙，如实报错）
//! - `azure`：Key + Region，POST `{endpoint}/translate?api-version=3.0&to=…`
//! - `openai`：OpenAI 兼容 `{endpoint}/chat/completions`，一次请求翻一批（JSON 数组进、JSON 数组出）
//!
//! 译文缓存落 `store::dir()/translate-cache.json`（真壳是内存 Map，跨集不保留；这里落盘，
//! 因为 GPUI 每次开单集都要重新拉，网络往返代价太高）。清空入口在设置页。

use std::collections::BTreeMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

#[derive(Clone, Debug, Default)]
pub struct Config {
    pub engine: String,
    pub target: String,
    pub endpoint: String,
    pub key: String,
    pub region: String,
    pub model: String,
}

/// 译文缓存：以前是进程级全局表，现在由 Runtime 持有（rt.tr_cache），
/// 后台线程拿 clone() 出来的句柄（内部 Arc）读写。
/// 落盘文件仍是 store::dir()/translate-cache.json；单元测试可建内存版不碰磁盘。
#[derive(Clone)]
pub struct TranslateCache {
    map: Arc<Mutex<CacheInner>>,
    path: Option<PathBuf>,
    #[cfg(test)]
    writes: Arc<std::sync::atomic::AtomicUsize>,
}

struct CacheInner {
    map: BTreeMap<String, String>,
    bytes: usize,
    dirty: bool,
    version: u64,
}

const CACHE_MAX_ENTRIES: usize = 20_000;
const CACHE_MAX_BYTES: usize = 8 * 1024 * 1024;

impl TranslateCache {
    pub fn new(dir: PathBuf) -> Self {
        let path = dir.join("translate-cache.json");
        let mut m = BTreeMap::new();
        if let Ok(s) = std::fs::read_to_string(&path)
            && let Ok(v) = serde_json::from_str::<BTreeMap<String, String>>(&s)
        {
            m = v;
        }
        let bytes = m.iter().map(|(k, v)| k.len() + v.len()).sum();
        let mut inner = CacheInner {
            map: m,
            bytes,
            dirty: false,
            version: 0,
        };
        if trim_cache(&mut inner) {
            inner.dirty = true;
            inner.version = 1;
        }
        Self {
            map: Arc::new(Mutex::new(inner)),
            path: Some(path),
            #[cfg(test)]
            writes: Arc::new(std::sync::atomic::AtomicUsize::new(0)),
        }
    }

    /// 不落盘的纯内存缓存（单测用）。
    pub fn in_memory() -> Self {
        Self {
            map: Arc::new(Mutex::new(CacheInner {
                map: BTreeMap::new(),
                bytes: 0,
                dirty: false,
                version: 0,
            })),
            path: None,
            #[cfg(test)]
            writes: Arc::new(std::sync::atomic::AtomicUsize::new(0)),
        }
    }

    /// 把当前内存快照原子落盘：锁内只序列化，写盘在锁外，且只写脏数据。
    pub fn flush(&self) {
        let Some(path) = &self.path else { return };
        let (snapshot, version) = {
            let Ok(inner) = self.map.lock() else { return };
            if !inner.dirty {
                return;
            }
            let Ok(s) = serde_json::to_string(&inner.map) else {
                return;
            };
            (s, inner.version)
        };
        if crate::store::write_text_file(path, &snapshot).is_ok() {
            #[cfg(test)]
            self.writes
                .fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            if let Ok(mut inner) = self.map.lock()
                && inner.version == version
            {
                inner.dirty = false;
            }
        }
    }

    /// 句子缓存命中（真壳 TR_CACHE.get(text)）。
    pub fn cached(&self, text: &str) -> Option<String> {
        self.map.lock().ok().and_then(|m| m.map.get(text).cloned())
    }

    /// 只更新内存并标脏；由批量翻译结束时统一 [`flush`](Self::flush) 一次。
    pub fn put(&self, text: &str, zh: &str) {
        if text.trim().is_empty() || zh.trim().is_empty() {
            return;
        }
        if let Ok(mut inner) = self.map.lock() {
            let key = text.to_string();
            let val = zh.to_string();
            if let Some(old) = inner.map.insert(key.clone(), val.clone()) {
                inner.bytes = inner.bytes.saturating_sub(old.len());
            } else {
                inner.bytes = inner.bytes.saturating_add(key.len());
            }
            inner.bytes = inner.bytes.saturating_add(val.len());
            trim_cache(&mut inner);
            inner.dirty = true;
            inner.version = inner.version.wrapping_add(1);
        }
    }

    pub fn len(&self) -> usize {
        self.map.lock().map(|m| m.map.len()).unwrap_or(0)
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }

    pub fn clear(&self) {
        if let Ok(mut inner) = self.map.lock() {
            inner.map.clear();
            inner.bytes = 0;
            inner.dirty = true;
            inner.version = inner.version.wrapping_add(1);
        }
        self.flush();
    }
}

/// 按条数与 UTF-8 字节数做硬上限；超限时从头淘汰，保证缓存文件不会无限膨胀。
fn trim_cache(inner: &mut CacheInner) -> bool {
    let mut removed = false;
    while inner.map.len() > CACHE_MAX_ENTRIES || inner.bytes > CACHE_MAX_BYTES {
        let Some((k, v)) = inner.map.pop_first() else {
            break;
        };
        inner.bytes = inner.bytes.saturating_sub(k.len() + v.len());
        removed = true;
    }
    removed
}

/// 目标语言的 BCP-47 码（设置里给的是中文名，真壳存 `zh-CN` 这类码）。
pub fn target_code(label: &str) -> &'static str {
    match label {
        "繁體中文" => "zh-TW",
        "English" => "en",
        "日本語" => "ja",
        "한국어" => "ko",
        _ => "zh-CN",
    }
}

fn percent(s: &str) -> String {
    let mut out = String::with_capacity(s.len() * 3);
    for b in s.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(*b as char)
            }
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

fn checked_base(raw: &str, default: &str) -> crate::error::AppResult<String> {
    let base = if raw.trim().is_empty() {
        default.to_string()
    } else {
        raw.trim().trim_end_matches('/').to_string()
    };
    mt_core::llm::validate_endpoint(&base).map_err(|e| e.to_string())?;
    Ok(base)
}

fn one(cfg: &Config, text: &str) -> crate::error::AppResult<String> {
    let target = target_code(&cfg.target);
    match cfg.engine.as_str() {
        "google" => {
            let url = format!(
                "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl={}&dt=t&q={}",
                target,
                percent(text)
            );
            let body = ureq::get(&url)
                .timeout(std::time::Duration::from_secs(12))
                .call()
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            let mut out = String::new();
            if let Some(segs) = v.get(0).and_then(|a| a.as_array()) {
                for seg in segs {
                    if let Some(s) = seg.get(0).and_then(|x| x.as_str()) {
                        out.push_str(s);
                    }
                }
            }
            if out.is_empty() {
                return Err("Google 返回空译文".into());
            }
            Ok(out)
        }
        "microsoft" | "azure" => {
            let base = checked_base(
                &cfg.endpoint,
                "https://api.cognitive.microsofttranslator.com",
            )?;
            let url = format!("{base}/translate?api-version=3.0&to={target}");
            let payload = serde_json::json!([{ "Text": text }]);
            let mut req = ureq::post(&url)
                .timeout(std::time::Duration::from_secs(15))
                .set("Content-Type", "application/json")
                .set("Ocp-Apim-Subscription-Key", cfg.key.trim());
            if !cfg.region.trim().is_empty() {
                req = req.set("Ocp-Apim-Subscription-Region", cfg.region.trim());
            }
            let body = req
                .send_string(&payload.to_string())
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            let out = v
                .get(0)
                .and_then(|x| x.get("translations"))
                .and_then(|t| t.get(0))
                .and_then(|t| t.get("text"))
                .and_then(|t| t.as_str())
                .ok_or_else(|| format!("Azure 返回没有译文：{body}"))?;
            Ok(out.to_string())
        }
        "openai" => {
            let base = cfg.endpoint.trim().trim_end_matches('/').to_string();
            if base.is_empty() {
                return Err("还没填 AI 接口地址".into());
            }
            mt_core::llm::validate_endpoint(&base).map_err(|e| e.to_string())?;
            let url = if base.ends_with("/chat/completions") {
                base
            } else {
                format!("{base}/chat/completions")
            };
            let model = if cfg.model.trim().is_empty() {
                "gpt-4o-mini"
            } else {
                cfg.model.trim()
            };
            let sys = format!(
                "你是字幕翻译器。把用户给的 JSON 字符串数组逐条翻译成{}，保持顺序与条数，\
                 不要解释、不要加引号以外的任何字符，只输出 JSON 字符串数组。",
                cfg.target
            );
            let payload = serde_json::json!({
                "model": model,
                "temperature": 0,
                "messages": [
                    { "role": "system", "content": sys },
                    { "role": "user", "content": serde_json::to_string(&vec![text]).unwrap_or_default() }
                ]
            });
            let body = ureq::post(&url)
                .timeout(std::time::Duration::from_secs(40))
                .set("Content-Type", "application/json")
                .set("Authorization", &format!("Bearer {}", cfg.key.trim()))
                .send_string(&payload.to_string())
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            let content = v
                .get("choices")
                .and_then(|c| c.get(0))
                .and_then(|c| c.get("message"))
                .and_then(|m| m.get("content"))
                .and_then(|m| m.as_str())
                .ok_or_else(|| {
                    v.get("error")
                        .and_then(|e| e.get("message"))
                        .and_then(|m| m.as_str())
                        .map(|m| m.to_string())
                        .unwrap_or_else(|| body.chars().take(120).collect())
                })?;
            let arr = extract_array(content);
            arr.into_iter()
                .next()
                .ok_or_else(|| crate::error::AppError::ai("模型没有按 JSON 数组返回"))
        }
        "deepl" => {
            let key = cfg.key.trim();
            if key.is_empty() {
                return Err("DeepL 需要 API Key".into());
            }
            let default_base = if key.ends_with(":fx") {
                "https://api-free.deepl.com"
            } else {
                "https://api.deepl.com"
            };
            let base = checked_base(&cfg.endpoint, default_base)?;
            let url = format!("{base}/v2/translate");
            let lang = match target {
                "zh-TW" => "ZH-HANT",
                "en" => "EN",
                "ja" => "JA",
                _ => "ZH-HANS",
            };
            let body = ureq::post(&url)
                .timeout(std::time::Duration::from_secs(15))
                .set("Authorization", &format!("DeepL-Auth-Key {key}"))
                .send_form(&[("text", text), ("target_lang", lang)])
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            let out = v
                .get("translations")
                .and_then(|t| t.get(0))
                .and_then(|t| t.get("text"))
                .and_then(|t| t.as_str())
                .ok_or_else(|| format!("DeepL 返回没有译文：{body}"))?;
            Ok(out.to_string())
        }
        "libre" => {
            let base = checked_base(&cfg.endpoint, "https://libretranslate.com")?;
            let url = if base.ends_with("/translate") {
                base
            } else {
                format!("{base}/translate")
            };
            let lang = match target {
                "zh-CN" => "zh",
                "zh-TW" => "zt",
                other => other,
            };
            let mut payload = serde_json::json!({
                "q": text,
                "source": "auto",
                "target": lang,
                "format": "text",
            });
            if !cfg.key.trim().is_empty() {
                payload["api_key"] = serde_json::Value::String(cfg.key.trim().to_string());
            }
            let body = ureq::post(&url)
                .timeout(std::time::Duration::from_secs(20))
                .set("Content-Type", "application/json")
                .send_string(&payload.to_string())
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            let out = v
                .get("translatedText")
                .and_then(|x| x.as_str())
                .ok_or_else(|| format!("LibreTranslate 返回没有译文：{body}"))?;
            Ok(out.to_string())
        }
        // 默认 mymemory：免 Key，国内直连可用（实测 200）
        _ => {
            let lang = if target == "en" { "zh-CN" } else { target };
            let url = format!(
                "https://api.mymemory.translated.net/get?q={}&langpair=en|{}",
                percent(text),
                lang
            );
            let body = ureq::get(&url)
                .timeout(std::time::Duration::from_secs(15))
                .call()
                .map_err(|e| e.to_string())?
                .into_string()
                .map_err(|e| e.to_string())?;
            let v: serde_json::Value =
                serde_json::from_str(&body).map_err(|e| format!("返回不是 JSON：{e}"))?;
            if let Some(q) = v
                .get("responseData")
                .and_then(|d| d.get("quotaFinished"))
                .and_then(|q| q.as_bool())
                && q
            {
                return Err("MyMemory 今日免费额度用完".into());
            }
            let out = v
                .get("responseData")
                .and_then(|d| d.get("translatedText"))
                .and_then(|t| t.as_str())
                .ok_or_else(|| {
                    format!(
                        "MyMemory 返回没有译文：{}",
                        body.chars().take(120).collect::<String>()
                    )
                })?;
            Ok(out.to_string())
        }
    }
}

/// 从模型输出里抠出第一个 JSON 字符串数组（模型常打包 ```json 围栏）。
fn extract_array(s: &str) -> Vec<String> {
    let start = s.find('[');
    let end = s.rfind(']');
    if let (Some(a), Some(b)) = (start, end)
        && b > a
        && let Ok(v) = serde_json::from_str::<Vec<String>>(&s[a..=b])
    {
        return v;
    }
    Vec::new()
}

/// 批量翻译（与输入等长）。命中缓存的不发请求。
pub fn translate_batch(
    cfg: &Config,
    texts: &[String],
    cache: &TranslateCache,
) -> crate::error::AppResult<Vec<String>> {
    translate_batch_inner(cfg, texts, cache, true)
}

/// 逐条翻译但单条失败时继续后面的条目并返回等长数组（空串表示失败），
/// 整批结束只落盘一次缓存（后台预翻译用）。
pub(crate) fn translate_batch_all(
    cfg: &Config,
    texts: &[String],
    cache: &TranslateCache,
) -> Vec<String> {
    translate_batch_inner(cfg, texts, cache, false)
        .unwrap_or_else(|_| vec![String::new(); texts.len()])
}

fn translate_batch_inner(
    cfg: &Config,
    texts: &[String],
    cache: &TranslateCache,
    abort_on_first_error: bool,
) -> crate::error::AppResult<Vec<String>> {
    if cfg.engine == "openai" && cfg.key.trim().is_empty() {
        return Err("OpenAI 兼容接口需要 API Key".into());
    }
    if (cfg.engine == "microsoft" || cfg.engine == "azure") && cfg.key.trim().is_empty() {
        return Err("微软翻译需要 API Key".into());
    }
    if cfg.engine == "deepl" && cfg.key.trim().is_empty() {
        return Err("DeepL 需要 API Key".into());
    }
    let mut out = Vec::with_capacity(texts.len());
    for (i, t) in texts.iter().enumerate() {
        if let Some(hit) = cache.cached(t) {
            out.push(hit);
            continue;
        }
        match one(cfg, t) {
            Ok(zh) => {
                cache.put(t, &zh);
                out.push(zh);
            }
            Err(e) => {
                // 已经有部分译文时保留它们：调用方按条写入，缺的下一轮再补
                if abort_on_first_error && i == 0 {
                    cache.flush();
                    return Err(e);
                }
                out.push(String::new());
            }
        }
        if !matches!(
            cfg.engine.as_str(),
            "openai" | "microsoft" | "azure" | "deepl"
        ) {
            // 免费接口有速率限制（MyMemory 约 5 req/s），批量时压一下
            std::thread::sleep(std::time::Duration::from_millis(120));
        }
    }
    cache.flush();
    Ok(out)
}

/// 设置页「测试」用：翻一条固定句子，返回耗时与译文。
pub fn probe(cfg: &Config, cache: &TranslateCache) -> crate::error::AppResult<String> {
    let t0 = std::time::Instant::now();
    let out = translate_batch(
        cfg,
        &["Good morning, and welcome to the show.".to_string()],
        cache,
    )?;
    let zh = out.into_iter().next().unwrap_or_default();
    if zh.trim().is_empty() {
        return Err("接口通，但没有返回译文".into());
    }
    Ok(format!("{}（{} ms）", zh, t0.elapsed().as_millis()))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 真网络：手工跑 `cargo test --lib tr_live -- --ignored --nocapture`
    #[test]
    #[ignore]
    #[allow(clippy::print_stdout)] // 手工跑 `--ignored --nocapture`，stdout 就是这个测试的产物
    fn tr_live_mymemory() {
        let cfg = Config {
            engine: "mymemory".into(),
            target: "简体中文".into(),
            ..Default::default()
        };
        let out = translate_batch(
            &cfg,
            &["Good morning, and welcome to the show.".into()],
            &TranslateCache::in_memory(),
        )
        .expect("mymemory 请求失败");
        println!("mymemory => {:?}", out);
        assert!(!out[0].trim().is_empty());
    }

    #[test]
    fn target_codes() {
        assert_eq!(target_code("简体中文"), "zh-CN");
        assert_eq!(target_code("繁體中文"), "zh-TW");
        assert_eq!(target_code("English"), "en");
    }

    #[test]
    fn extract_json_array_from_fence() {
        let v = extract_array("```json\n[\"你好\", \"世界\"]\n```");
        assert_eq!(v, vec!["你好".to_string(), "世界".to_string()]);
    }

    #[test]
    fn endpoint_scheme_requires_https_or_loopback() {
        assert!(checked_base("https://api.openai.com/v1", "").is_ok());
        assert!(checked_base("http://localhost:11434/v1", "").is_ok());
        assert!(checked_base("http://127.0.0.1:8080/v1", "").is_ok());
        assert!(checked_base("http://api.example.com/v1", "").is_err());
        assert!(checked_base("", "https://api.deepl.com").is_ok());
    }

    fn temp_cache_dir(tag: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "myt-tr-cache-{tag}-{}-{:?}",
            std::process::id(),
            std::thread::current().id()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn cache_put_is_dirty_until_flush_and_flush_is_idempotent() {
        let dir = temp_cache_dir("dirty");
        let path = dir.join("translate-cache.json");
        let cache = TranslateCache::new(dir.clone());
        cache.put("a", "甲");
        cache.put("b", "乙");
        assert!(!path.exists(), "put 不应逐句落盘");
        cache.flush();
        assert!(path.exists());
        assert_eq!(cache.writes.load(std::sync::atomic::Ordering::Relaxed), 1);
        cache.flush();
        assert_eq!(
            cache.writes.load(std::sync::atomic::Ordering::Relaxed),
            1,
            "没有新改动时不应重复写盘"
        );
        assert!(
            !std::fs::read_dir(&dir)
                .unwrap()
                .flatten()
                .any(|e| e.file_name().to_string_lossy().ends_with(".tmp")),
            "原子写后不应残留临时文件"
        );
        let loaded = TranslateCache::new(dir.clone());
        assert_eq!(loaded.cached("a").as_deref(), Some("甲"));
        assert_eq!(loaded.cached("b").as_deref(), Some("乙"));
        loaded.clear();
        assert!(TranslateCache::new(dir.clone()).is_empty());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn batch_translation_flushes_cache_once_for_all_sentences() {
        use std::io::{Read, Write};
        let dir = temp_cache_dir("batch");
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = std::thread::spawn(move || {
            for _ in 0..2 {
                let (mut stream, _) = listener.accept().unwrap();
                // 必须读到完整请求（头部 + Content-Length 正文）再回包：
                // 只 read 一次可能只拿到头部，服务器随即 close 会让客户端写正文撞 10053/10054。
                let mut req = Vec::new();
                let mut buf = [0u8; 4096];
                loop {
                    let n = stream.read(&mut buf).unwrap_or(0);
                    if n == 0 {
                        break;
                    }
                    req.extend_from_slice(&buf[..n]);
                    if let Some(pos) = req.windows(4).position(|w| w == b"\r\n\r\n") {
                        let head = String::from_utf8_lossy(&req[..pos]);
                        let want: usize = head
                            .lines()
                            .find_map(|l| {
                                let (k, v) = l.split_once(':')?;
                                if k.eq_ignore_ascii_case("content-length") {
                                    v.trim().parse().ok()
                                } else {
                                    None
                                }
                            })
                            .unwrap_or(0);
                        if req.len() >= pos + 4 + want {
                            break;
                        }
                    }
                }
                let body = r#"{"choices":[{"message":{"content":"[\"译文\"]"}}]}"#;
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = stream.write_all(resp.as_bytes());
                let _ = stream.flush();
            }
        });
        let cfg = Config {
            engine: "openai".into(),
            target: "简体中文".into(),
            endpoint: format!("http://127.0.0.1:{}/v1", addr.port()),
            key: "k".into(),
            ..Default::default()
        };
        let cache = TranslateCache::new(dir.clone());
        let out = translate_batch(&cfg, &["first".into(), "second".into()], &cache).unwrap();
        srv.join().unwrap();
        assert_eq!(out, vec!["译文".to_string(), "译文".to_string()]);
        assert_eq!(cache.writes.load(std::sync::atomic::Ordering::Relaxed), 1);
        assert_eq!(cache.len(), 2);
        let loaded = TranslateCache::new(dir.clone());
        assert_eq!(loaded.cached("second").as_deref(), Some("译文"));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn cache_trim_bounds_entries() {
        let cache = TranslateCache::in_memory();
        for i in 0..CACHE_MAX_ENTRIES + 25 {
            cache.put(&format!("k{i}"), "值");
        }
        assert_eq!(cache.len(), CACHE_MAX_ENTRIES);
    }
}
