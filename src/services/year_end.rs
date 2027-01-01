//! 年度榜单远程快照同步：GitHub Pages 主源 → 本地缓存 + 进程内快照。
//!
//! 不阻塞启动：拉到合法且 `generatedAt` 与本地不一致的快照后立即替换进程内快照
//! （页面下一帧重绘），同时交给 `app::writer` 原子落盘；失败 / 离线时保留本地缓存，
//! 首次启动无缓存时页面显示空态等待同步完成。

use std::io::Read as _;
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use mt_core::year_end::Archive;

use crate::app::writer::Writer;

const MAX_BYTES: u64 = 2 * 1024 * 1024;
const SYNC_INTERVAL_SECS: u64 = 24 * 60 * 60;
const CHECK_FILE: &str = "year-end-sync-last-check";

/// 先读线上更新时间（`generatedAt`）：与本地不同就更新，不只是接受更新的版本。
fn is_different(remote: &str, current: &str) -> bool {
    !remote.is_empty() && remote != current
}

/// 起一条后台线程拉取远程快照。**调用方不要在 UI 线程先调用 `data::year_end()`**：
/// 榜单 JSON 解析约 30–40ms，放进后台线程按需解析，启动路径省掉这一整段。
pub(crate) fn spawn_sync(writer: Arc<Writer>) {
    if crate::probe::on("MYT_NO_YEAR_END_SYNC") || crate::probe::var("MYT_YEAR_END").is_some() {
        return;
    }
    let url = crate::probe::var("MYT_YEAR_END_URL")
        .filter(|u| !u.trim().is_empty())
        .unwrap_or_else(|| crate::data::YEAR_END_URL.to_string());
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return;
    }
    let spawned = std::thread::Builder::new()
        .name("year-end-sync".into())
        .spawn(move || {
            let dir = crate::store::dir();
            let check_path = dir.join(CHECK_FILE);
            let now = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .map(|d| d.as_secs())
                .unwrap_or(0);
            let last = std::fs::read_to_string(&check_path)
                .ok()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(0);
            if now.saturating_sub(last) < SYNC_INTERVAL_SECS {
                crate::log_debug!("year-end", "今日已检查过年度榜单，跳过");
                return;
            }
            let current_generated_at = crate::data::year_end().generated_at.clone();
            if sync_once(&url, &writer, &current_generated_at) {
                let _ = std::fs::create_dir_all(&dir);
                let _ = std::fs::write(&check_path, now.to_string());
            }
        });
    if spawned.is_err() {
        crate::log_debug!("year-end", "远程同步线程起不来，继续用本地快照");
    }
}

fn sync_once(url: &str, writer: &Arc<Writer>, current_generated_at: &str) -> bool {
    let resp = match ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(6))
        .timeout_read(Duration::from_secs(15))
        .user_agent("MyTranscript/0.1")
        .build()
        .get(url)
        .call()
    {
        Ok(r) if r.status() == 200 => r,
        Ok(r) => {
            crate::log_debug!("year-end", "远程快照 HTTP {}", r.status());
            return false;
        }
        Err(e) => {
            crate::log_debug!("year-end", "远程快照拉取失败：{e}");
            return false;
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
        crate::log_debug!("year-end", "远程快照读取失败或超过大小上限");
        return false;
    }
    let Ok(text) = String::from_utf8(bytes) else {
        crate::log_debug!("year-end", "远程快照不是 UTF-8");
        return false;
    };
    let Some(archive) = Archive::parse(&text) else {
        crate::log_debug!("year-end", "远程快照 schema 不兼容或损坏");
        return false;
    };
    if !is_different(&archive.generated_at, current_generated_at) {
        return true;
    }
    crate::data::publish_year_end(archive.clone());
    writer.push_year_end(&text);
    crate::log_debug!("year-end", "远程快照生效：{}", archive.generated_at);
    true
}

#[cfg(test)]
mod tests {
    use super::{is_different, sync_once};
    use crate::app::writer::Writer;
    use std::io::{Read as _, Write as _};
    use std::net::TcpListener;
    use std::time::Duration;

    #[test]
    fn only_changed_generated_at_replaces_current() {
        assert!(is_different("2026-12-25T00:00:00Z", "2026-12-24T00:00:00Z"));
        assert!(!is_different(
            "2026-12-24T00:00:00Z",
            "2026-12-24T00:00:00Z"
        ));
        assert!(is_different("2026-12-23T00:00:00Z", "2026-12-24T00:00:00Z"));
        assert!(is_different("2026-12-24T00:00:00Z", ""));
        assert!(!is_different("", "2026-12-24T00:00:00Z"));
    }

    #[test]
    fn changed_snapshot_is_fetched_and_cached_through_writer() {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let body =
            r#"{"schemaVersion":1,"generatedAt":"2026-12-25T00:00:00Z","lists":[],"shows":[]}"#;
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
            let resp = format!(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                body_owned.len(),
                body_owned
            );
            let _ = sock.write_all(resp.as_bytes());
        });
        let dir = std::env::temp_dir().join(format!(
            "myt-year-end-sync-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let writer = Writer::new(dir.clone());
        sync_once(
            &format!("http://{addr}/year-end-lists.json"),
            &writer,
            "2026-12-24T00:00:00Z",
        );
        server.join().unwrap();
        assert!(writer.flush(Duration::from_secs(5)));
        let got = std::fs::read_to_string(dir.join("year-end-lists.json")).unwrap();
        assert_eq!(got, body);
        let _ = std::fs::remove_dir_all(dir);
    }
}
