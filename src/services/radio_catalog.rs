//! 电台目录在线补全同步：GitHub Pages 稀疏增量 → 本地缓存 → 下次启动合并。

use std::io::Read as _;
use std::path::{Path, PathBuf};
use std::time::Duration;

const MAX_BYTES: u64 = 1024 * 1024;

fn is_newer(remote: &str, current: &str) -> bool {
    !remote.is_empty() && (current.is_empty() || remote > current)
}

/// 启动后后台拉取一次补全包；失败/离线静默忽略，不阻塞首屏。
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
    let resp = match ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(5))
        .timeout_read(Duration::from_secs(8))
        .user_agent("MyTranscript/0.1")
        .build()
        .get(url)
        .call()
    {
        Ok(r) if r.status() == 200 => r,
        Ok(r) => {
            crate::log_debug!("radio", "在线补全 HTTP {}", r.status());
            return;
        }
        Err(e) => {
            crate::log_debug!("radio", "在线补全拉取失败：{e}");
            return;
        }
    };
    let mut bytes = Vec::with_capacity(64 * 1024);
    if resp
        .into_reader()
        .take(MAX_BYTES + 1)
        .read_to_end(&mut bytes)
        .is_err()
        || bytes.len() as u64 > MAX_BYTES
    {
        crate::log_debug!("radio", "在线补全读取失败或超过大小上限");
        return;
    }
    let Ok(text) = String::from_utf8(bytes) else {
        crate::log_debug!("radio", "在线补全不是 UTF-8");
        return;
    };
    let Some(doc) = crate::feed::parse_radio_update(&text) else {
        crate::log_debug!("radio", "在线补全 schema 不兼容或损坏");
        return;
    };
    if !is_newer(&doc.generated_at, &current) {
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
    use super::{is_newer, sync_once};
    use std::io::{Read as _, Write as _};
    use std::net::TcpListener;
    use std::time::Duration;

    #[test]
    fn only_newer_generated_at_replaces_current() {
        assert!(is_newer("2026-12-29T00:00:00Z", ""));
        assert!(is_newer("2026-12-29T00:00:00Z", "2026-12-28T00:00:00Z"));
        assert!(!is_newer("2026-12-28T00:00:00Z", "2026-12-29T00:00:00Z"));
        assert!(!is_newer("2026-12-29T00:00:00Z", "2026-12-29T00:00:00Z"));
        assert!(!is_newer("", "2026-12-29T00:00:00Z"));
    }

    #[test]
    fn update_is_fetched_and_cached_from_http_source() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let body = r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","stations":[{"stationuuid":"b","favicon":"https://b.example/icon.png"}]}"#;
        let body_owned = body.to_string();
        let server = std::thread::spawn(move || {
            let (mut sock, _) = listener.accept().unwrap();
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
            let reply = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                body_owned.len(),
                body_owned
            );
            let _ = sock.write_all(reply.as_bytes());
            let _ = sock.flush();
        });
        let dir = std::env::temp_dir().join(format!("myt-radio-sync-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("radio-catalog-update.json");
        sync_once(&format!("http://{addr}/radio-catalog-update.json"), &path);
        server.join().unwrap();
        let raw = std::fs::read_to_string(&path).unwrap();
        let doc = crate::feed::parse_radio_update(&raw).unwrap();
        assert_eq!(doc.stations.len(), 1);
        assert_eq!(doc.stations[0].favicon, "https://b.example/icon.png");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
