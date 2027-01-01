//! 外链 URL 与下载边界：所有 feed / 章节 / 音频下载入口共用同一套校验。

/// 单个音频/下载文件的硬上限（4 GB）；content-length 与流式读取都按它拦截。
pub const MAX_DOWNLOAD_BYTES: u64 = 4 * 1024 * 1024 * 1024;

/// 校验 http(s) URL：拒绝 `httpx://`、缺主机名、空白/控制字符等。
/// feed / 播客音频历史上有大量 http 源，因此这里保留 http 与 https 两种协议。
pub fn validate_url(url: &str) -> Result<(), String> {
    let s = url.trim();
    if s.is_empty() {
        return Err("地址要以 http(s) 开头".into());
    }
    if s.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return Err("地址不能包含空白或控制字符".into());
    }
    let lower = s.to_ascii_lowercase();
    let rest = if let Some(r) = lower.strip_prefix("https://") {
        r
    } else if let Some(r) = lower.strip_prefix("http://") {
        r
    } else {
        return Err("地址要以 http(s) 开头".into());
    };
    let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
    let hostport = authority.rsplit('@').next().unwrap_or("");
    let host = if let Some(v6) = hostport.strip_prefix('[') {
        v6.split(']').next().unwrap_or("")
    } else {
        hostport.split(':').next().unwrap_or("")
    };
    if host.is_empty() {
        return Err("地址缺少主机名".into());
    }
    Ok(())
}

/// 音频扩展名白名单：只取 URL path 的最后一段扩展名，只允许已知音频格式，
/// 其余一律回退 mp3，避免把查询串里的怪后缀带进本地文件名。
pub fn audio_ext(url: &str) -> &'static str {
    let path = url.split(['?', '#']).next().unwrap_or(url).to_lowercase();
    let ext = path.rsplit('.').next().unwrap_or("");
    match ext {
        "mp3" => "mp3",
        "m4a" => "m4a",
        "m4b" => "m4b",
        "aac" => "aac",
        "wav" => "wav",
        "ogg" => "ogg",
        "oga" => "oga",
        "opus" => "opus",
        "flac" => "flac",
        "webm" => "webm",
        _ => "mp3",
    }
}

/// 读取 Content-Length（缺失返回 0），超过上限直接报错。
pub fn checked_content_length(resp: &ureq::Response, max: u64, what: &str) -> Result<u64, String> {
    let total = resp
        .header("content-length")
        .and_then(|v| v.trim().parse::<u64>().ok())
        .unwrap_or(0);
    if total > max {
        return Err(too_large_error(what, max));
    }
    Ok(total)
}

pub fn too_large_error(what: &str, max: u64) -> String {
    let gb = max / (1024 * 1024 * 1024);
    if gb > 0 {
        format!("{what}超过下载大小上限（{gb} GB）")
    } else {
        format!("{what}超过下载大小上限")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validate_url_accepts_http_and_https_and_rejects_bad_shapes() {
        assert!(validate_url("https://example.com/feed.xml").is_ok());
        assert!(validate_url("http://example.com/a.mp3?x=1").is_ok());
        assert!(validate_url("http://localhost:8080/feed").is_ok());
        assert!(validate_url("https://[::1]:8443/x").is_ok());
        for bad in [
            "",
            "httpx://example.com/a",
            "file:///tmp/a.mp3",
            "https:///no-host",
            "https://",
            "http://:8080/a",
            "https://exa mple.com/a",
            "https://example.com/a\nb",
        ] {
            assert!(validate_url(bad).is_err(), "should reject {bad:?}");
        }
    }

    #[test]
    fn audio_extension_is_whitelisted() {
        assert_eq!(audio_ext("https://x/a.MP3?token=1"), "mp3");
        assert_eq!(audio_ext("https://x/a.m4a"), "m4a");
        assert_eq!(audio_ext("https://x/a.exe"), "mp3");
        assert_eq!(audio_ext("https://x/no-ext"), "mp3");
        assert_eq!(audio_ext("https://x/a.flac?x=.mp3"), "flac");
    }
}
