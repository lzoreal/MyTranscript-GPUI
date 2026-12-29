//! 电台目录在线补全同步：GitHub Pages 轻量更新时间 → 稀疏增量 → 本地缓存 → 下次启动合并。

use std::io::Read as _;
use std::path::Path;
use std::time::Duration;

const MAX_BYTES: u64 = 1024 * 1024;
const MAX_VERSION_BYTES: u64 = 8 * 1024;

fn is_different(remote: &str, current: &str) -> bool {
    !remote.is_empty() && remote != current
}

fn version_url_for(update_url: &str) -> Option<String> {
    update_url
        .strip_suffix("radio-catalog-update.json")
        .map(|prefix| format!("{prefix}radio-catalog-version.json"))
}

fn fetch_text(agent: &ureq::Agent, url: &str, limit: u64) -> Result<String, String> {
    let resp = agent.get(url).call().map_err(|e| e.to_string())?;
    if resp.status() != 200 {
        return Err(format!("HTTP {}", resp.status()));
    }
    let mut bytes = Vec::with_capacity(1024);
    if resp
        .into_reader()
        .take(limit + 1)
        .read_to_end(&mut bytes)
        .is_err()
        || bytes.len() as u64 > limit
    {
        return Err("读取失败或超过大小上限".into());
    }
    String::from_utf8(bytes).map_err(|_| "不是 UTF-8".into())
}

/// 启动后后台检查一次更新时间；远端与本地不一致才拉完整补全包，失败/离线静默忽略。
pub(crate) fn spawn_sync() {
    if crate::probe::on("MYT_NO_RADIO_UPDATE_SYNC") || crate::probe::var("MYT_RADIO_UPDATE").is_some() {
        return;
    }
    let url = crate::probe::var("MYT_RADIO_UPDATE_URL")
        .filter(|u| !u.trim().is_empty())
        .unwrap_or_else(|| crate::data::RADIO_UPDATE_URL.to_string());
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return;
    }
    let path = crate::store::radio_catalog_path();
    let spawned = std::thread::Builder::new()
        .name("radio-catalog-sync".into())
        .spawn(move || sync_once(&url, &path));
    if spawned.is_err() {
        crate::log_debug!("radio", "在线补全同步线程起不来，继续用本地种子");
    }
}

fn sync_once(url: &str, path: &Path) {
    let current = std::fs::read_to_string(path)
        .ok()
        .and_then(|raw| crate::feed::parse_radio_update(&raw))
        .map(|d| d.generated_at)
        .unwrap_or_default();
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(8))
        .user_agent("MyTranscript/0.1")
        .build();

    // 先读轻量更新时间：与本地一致则不解压、不下载完整增量包。
    if let Some(version_url) = version_url_for(url) {
        match fetch_text(&agent, &version_url, MAX_VERSION_BYTES)
            .ok()
            .and_then(|raw| crate::feed::parse_radio_version(&raw))
        {
            Some(remote_at) if !is_different(&remote_at, &current) => {
                crate::log_debug!("radio", "在线补全已是最新：{remote_at}");
                return;
            }
            Some(_) => {}
            None => crate::log_debug!("radio", "在线补全更新时间不可用，回退完整检查"),
        }
    }

    let text = match fetch_text(&agent, url, MAX_BYTES) {
        Ok(t) => t,
        Err(e) => {
            crate::log_debug!("radio", "在线补全拉取失败：{e}");
            return;
        }
    };
    let Some(doc) = crate::feed::parse_radio_update(&text) else {
        crate::log_debug!("radio", "在线补全 schema 不兼容或损坏");
        return;
    };
    if !is_different(&doc.generated_at, &current) {
        return;
    }
    let Some(dir) = path.parent() else {
        return;
    };
    match crate::store::radio_catalog_save_at(dir, &text) {
        Ok(()) => crate::log_debug!("radio", "在线补全已缓存：{} 条，{}", doc.stations.len(), doc.generated_at),
        Err(e) => crate::log_debug!("radio", "在线补全写缓存失败：{e}"),
    }
}

#[cfg(test)]
mod tests {
    use super::{is_different, sync_once, version_url_for};
    use std::io::{Read as _, Write as _};
    use std::net::TcpListener;
    use std::time::{Duration, Instant};

    fn spawn_server(
        responses: Vec<(&'static str, &'static str)>,
        expected: usize,
    ) -> (String, std::thread::JoinHandle<Vec<String>>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        listener.set_nonblocking(true).unwrap();
        let addr = listener.local_addr().unwrap();
        let handle = std::thread::spawn(move || {
            let mut paths = Vec::new();
            let started = Instant::now();
            loop {
                match listener.accept() {
                    Ok((mut sock, _)) => {
                        sock.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
                        let mut req = Vec::new();
                        let mut buf = [0u8; 512];
                        while !req.windows(4).any(|w| w == b"\r\n\r\n") {
                            let n = sock.read(&mut buf).unwrap_or(0);
                            if n == 0 {
                                break;
                            }
                            req.extend_from_slice(&buf[..n]);
                        }
                        let line = String::from_utf8_lossy(&req);
                        let path = line
                            .lines()
                            .next()
                            .and_then(|l| l.split_whitespace().nth(1))
                            .unwrap_or("")
                            .to_string();
                        paths.push(path.clone());
                        let body = responses
                            .iter()
                            .find(|(suffix, _)| path.ends_with(suffix))
                            .map(|(_, b)| *b)
                            .unwrap_or("");
                        let status = if body.is_empty() { "404 Not Found" } else { "200 OK" };
                        let reply = format!(
                            "HTTP/1.1 {status}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                            body.len()
                        );
                        let _ = sock.write_all(reply.as_bytes());
                        let _ = sock.flush();
                        if paths.len() >= expected {
                            break;
                        }
                    }
                    Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                        if paths.len() >= expected
                            || (!paths.is_empty() && started.elapsed() > Duration::from_millis(900))
                        {
                            break;
                        }
                        std::thread::sleep(Duration::from_millis(10));
                    }
                    Err(_) => break,
                }
            }
            paths
        });
        (format!("http://{addr}"), handle)
    }

    #[test]
    fn only_different_generated_at_replaces_current() {
        assert!(is_different("2026-12-29T00:00:00Z", ""));
        assert!(is_different("2026-12-29T00:00:00Z", "2026-12-28T00:00:00Z"));
        assert!(is_different("2026-12-28T00:00:00Z", "2026-12-29T00:00:00Z"));
        assert!(!is_different("2026-12-29T00:00:00Z", "2026-12-29T00:00:00Z"));
        assert!(!is_different("", "2026-12-29T00:00:00Z"));
    }

    #[test]
    fn derives_version_url_from_update_url() {
        assert_eq!(
            version_url_for("https://example.com/data/radio-catalog-update.json").as_deref(),
            Some("https://example.com/data/radio-catalog-version.json")
        );
        assert_eq!(version_url_for("https://example.com/other.json"), None);
    }

    #[test]
    fn update_is_fetched_and_cached_from_http_source() {
        let version = r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","file":"radio-catalog-update.json"}"#;
        let body = r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","stations":[{"stationuuid":"b","favicon":"https://b.example/icon.png"}]}"#;
        let (base, server) = spawn_server(
            vec![("/radio-catalog-version.json", version), ("/radio-catalog-update.json", body)],
            2,
        );
        let dir = std::env::temp_dir().join(format!("myt-radio-sync-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("radio-catalog-update.json");
        sync_once(&format!("{base}/radio-catalog-update.json"), &path);
        let paths = server.join().unwrap();
        assert!(paths.iter().any(|p| p.ends_with("/radio-catalog-version.json")));
        assert!(paths.iter().any(|p| p.ends_with("/radio-catalog-update.json")));
        let raw = std::fs::read_to_string(&path).unwrap();
        let doc = crate::feed::parse_radio_update(&raw).unwrap();
        assert_eq!(doc.stations.len(), 1);
        assert_eq!(doc.stations[0].favicon, "https://b.example/icon.png");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn same_version_skips_full_update_download() {
        let version = r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","file":"radio-catalog-update.json"}"#;
        let (base, server) = spawn_server(vec![("/radio-catalog-version.json", version)], 2);
        let dir = std::env::temp_dir().join(format!("myt-radio-sync-skip-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("radio-catalog-update.json");
        let original = r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","stations":[{"stationuuid":"a","favicon":"https://a.example/icon.png"}]}"#;
        std::fs::write(&path, original).unwrap();
        sync_once(&format!("{base}/radio-catalog-update.json"), &path);
        let paths = server.join().unwrap();
        assert!(paths.iter().any(|p| p.ends_with("/radio-catalog-version.json")));
        assert!(!paths.iter().any(|p| p.ends_with("/radio-catalog-update.json")));
        assert_eq!(std::fs::read_to_string(&path).unwrap(), original);
        let _ = std::fs::remove_dir_all(&dir);
    }
}