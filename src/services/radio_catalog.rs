//! 完整电台目录在线同步：GitHub Pages 轻量更新时间 → 完整目录 → 本地缓存 + 进程内目录。
//!
//! App 不再打包 `assets/radio/catalog_seed.json`。首次启动（无本地缓存）或线上
//! `generatedAt` 与本地不一致时下载整份目录（约 19MB），落盘后立即替换进程内目录；
//! 版本一致时只读几 KB 的版本文件，不下载完整目录。

use std::io::Read as _;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

const MAX_BYTES: u64 = 32 * 1024 * 1024;
const MAX_DELTA_BYTES: u64 = 8 * 1024 * 1024;
const MAX_VERSION_BYTES: u64 = 8 * 1024;
static SYNC_RUNNING: AtomicBool = AtomicBool::new(false);

fn delta_url_for(full_url: &str, file: &str) -> Option<String> {
    let file = file.trim();
    if file.is_empty() {
        return None;
    }
    if file.starts_with("https://") || file.starts_with("http://") {
        return Some(file.to_string());
    }
    let prefix = full_url.rsplit_once('/').map(|(p, _)| p)?;
    Some(format!("{prefix}/{}", file.trim_start_matches('/')))
}

/// 从本地完整目录 + 版本文件的 deltas 链增量推到远端版本；任何一步失败返回 None。
fn patch_from_deltas(
    agent: &ureq::Agent,
    url: &str,
    dir: &Path,
    current: &str,
    remote_at: &str,
    version_raw: &str,
) -> Option<String> {
    let doc = crate::feed::parse_radio_version_doc(version_raw)?;
    if !doc.generated_at.eq(remote_at) || doc.deltas.is_empty() {
        return None;
    }
    let mut base = std::fs::read_to_string(dir.join("radio-catalog-full.json")).ok()?;
    if base.trim().is_empty() {
        return None;
    }
    let mut by_from = std::collections::HashMap::new();
    for edge in &doc.deltas {
        by_from.entry(edge.from.trim().to_string()).or_insert(edge);
    }
    let mut at = current.trim().to_string();
    let mut steps = 0usize;
    while at != remote_at {
        steps += 1;
        if steps > 32 {
            return None;
        }
        let edge = by_from.get(&at)?;
        let to = edge.to.trim();
        if to.is_empty() || to == at {
            return None;
        }
        let delta_url = delta_url_for(url, &edge.file)?;
        let raw = fetch_text(agent, &delta_url, MAX_DELTA_BYTES).ok()?;
        base = crate::feed::apply_radio_delta(&base, &raw, &at, to)?;
        at = to.to_string();
    }
    Some(base)
}

fn is_different(remote: &str, current: &str) -> bool {
    !remote.is_empty() && remote != current
}

fn version_url_for(full_url: &str) -> Option<String> {
    full_url
        .strip_suffix("radio-catalog-full.json")
        .map(|prefix| format!("{prefix}radio-catalog-full-version.json"))
}

fn fetch_text(agent: &ureq::Agent, url: &str, limit: u64) -> Result<String, String> {
    let resp = agent.get(url).call().map_err(|e| e.to_string())?;
    if resp.status() != 200 {
        return Err(format!("HTTP {}", resp.status()));
    }
    let mut bytes = Vec::with_capacity(if limit > 1024 * 1024 {
        2 * 1024 * 1024
    } else {
        1024
    });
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

/// 进入电台页时后台检查一次更新时间；首次无缓存拉完整目录，之后优先沿增量链更新。
pub(crate) fn spawn_sync() {
    if crate::probe::on("MYT_NO_RADIO_UPDATE_SYNC") || crate::probe::var("MYT_RADIO_SEED").is_some()
    {
        return;
    }
    if SYNC_RUNNING.swap(true, Ordering::AcqRel) {
        return;
    }
    let url = crate::probe::var("MYT_RADIO_FULL_URL")
        .filter(|u| !u.trim().is_empty())
        .unwrap_or_else(|| crate::data::RADIO_FULL_URL.to_string());
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        SYNC_RUNNING.store(false, Ordering::Release);
        return;
    }
    let dir = crate::store::dir();
    let spawned = std::thread::Builder::new()
        .name("radio-catalog-sync".into())
        .spawn(move || {
            sync_once(&url, &dir, true);
            SYNC_RUNNING.store(false, Ordering::Release);
        });
    if spawned.is_err() {
        SYNC_RUNNING.store(false, Ordering::Release);
        crate::log_debug!("radio", "完整目录同步线程起不来，继续用本地缓存");
    }
}

fn current_version(path: &Path) -> String {
    std::fs::read_to_string(path)
        .ok()
        .and_then(|raw| crate::feed::parse_radio_version(&raw))
        .unwrap_or_default()
}

fn sync_once(url: &str, dir: &Path, apply: bool) {
    let version_path = dir.join("radio-catalog-full-version.json");
    let current = current_version(&version_path);
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(6))
        .timeout_read(Duration::from_secs(30))
        .user_agent("MyTranscript/0.1")
        .build();

    let mut remote_version_raw: Option<String> = None;
    let mut remote_at = String::new();
    if let Some(version_url) = version_url_for(url) {
        match fetch_text(&agent, &version_url, MAX_VERSION_BYTES) {
            Ok(raw) => {
                remote_at = crate::feed::parse_radio_version(&raw).unwrap_or_default();
                if !remote_at.is_empty() && !is_different(&remote_at, &current) {
                    crate::log_debug!("radio", "完整目录已是最新：{remote_at}");
                    return;
                }
                if remote_at.is_empty() {
                    crate::log_debug!("radio", "完整目录更新时间无法解析，忽略");
                    return;
                }
                remote_version_raw = Some(raw);
            }
            Err(e) => {
                // 无版本文件（旧部署）时：本地也没有缓存才尝试完整下载，否则不反复拉 19MB。
                if !current.is_empty() {
                    crate::log_debug!("radio", "完整目录更新时间不可用（{e}），保留本地缓存");
                    return;
                }
                crate::log_debug!("radio", "完整目录更新时间不可用（{e}），首次启动直接下载");
            }
        }
    }

    // 首次全量下载后，本地已有完整目录且远端给出 from→to 链时优先应用增量补丁（每段几百 KB）。
    let mut patched: Option<String> = None;
    if !current.is_empty()
        && let Some(raw) = remote_version_raw.as_deref()
    {
        if let Some(full) = patch_from_deltas(&agent, url, dir, &current, &remote_at, raw) {
            crate::log_debug!("radio", "完整目录增量链已应用：{current} -> {remote_at}");
            patched = Some(full);
        } else {
            crate::log_debug!("radio", "增量链不可用或校验失败，回退整份目录");
        }
    }

    let text = match patched {
        Some(t) => t,
        None => match fetch_text(&agent, url, MAX_BYTES) {
            Ok(t) => t,
            Err(e) => {
                crate::log_debug!("radio", "完整目录拉取失败：{e}");
                return;
            }
        },
    };
    let count = if apply {
        let n = crate::feed::publish_radio_catalog(&text);
        if n == 0 {
            crate::log_debug!("radio", "完整目录解析失败或为空");
            return;
        }
        n
    } else {
        // 测试模式：仅校验非空数组。
        if text.trim() == "[]" { 0 } else { 1 }
    };
    if count == 0 {
        return;
    }
    match crate::store::radio_catalog_full_save_at(dir, &text) {
        Ok(()) => {}
        Err(e) => {
            crate::log_debug!("radio", "完整目录写缓存失败：{e}");
            return;
        }
    }
    if let Some(raw) = remote_version_raw {
        let _ = crate::store::radio_catalog_full_version_save_at(dir, &raw);
        crate::log_debug!("radio", "完整目录已更新：{count} 台，版本 {remote_at}");
    } else {
        crate::log_debug!("radio", "完整目录已更新：{count} 台");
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
                        let status = if body.is_empty() {
                            "404 Not Found"
                        } else {
                            "200 OK"
                        };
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

    fn temp_dir(tag: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "myt-radio-sync-{tag}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn only_different_generated_at_replaces_current() {
        assert!(is_different("2026-12-29T00:00:00Z", ""));
        assert!(is_different("2026-12-29T00:00:00Z", "2026-12-28T00:00:00Z"));
        assert!(is_different("2026-12-28T00:00:00Z", "2026-12-29T00:00:00Z"));
        assert!(!is_different(
            "2026-12-29T00:00:00Z",
            "2026-12-29T00:00:00Z"
        ));
        assert!(!is_different("", "2026-12-29T00:00:00Z"));
    }

    #[test]
    fn derives_version_url_from_full_url() {
        assert_eq!(
            version_url_for("https://example.com/data/radio-catalog-full.json").as_deref(),
            Some("https://example.com/data/radio-catalog-full-version.json")
        );
        assert_eq!(version_url_for("https://example.com/other.json"), None);
    }

    #[test]
    fn full_catalog_is_fetched_and_cached_from_http_source() {
        let version =
            r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","file":"radio-catalog-full.json"}"#;
        let body = r#"[{"stationuuid":"b","name":"B","url_resolved":"https://b.example/stream","favicon":"https://b.example/icon.png"}]"#;
        let (base, server) = spawn_server(
            vec![
                ("/radio-catalog-full-version.json", version),
                ("/radio-catalog-full.json", body),
            ],
            2,
        );
        let dir = temp_dir("fetch");
        sync_once(&format!("{base}/radio-catalog-full.json"), &dir, false);
        let paths = server.join().unwrap();
        assert!(
            paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full-version.json"))
        );
        assert!(
            paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full.json"))
        );
        assert_eq!(
            std::fs::read_to_string(dir.join("radio-catalog-full.json")).unwrap(),
            body
        );
        let v = crate::feed::parse_radio_version(
            &std::fs::read_to_string(dir.join("radio-catalog-full-version.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(v, "2026-12-29T00:00:00Z");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn same_version_skips_full_catalog_download() {
        let version =
            r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","file":"radio-catalog-full.json"}"#;
        let (base, server) = spawn_server(vec![("/radio-catalog-full-version.json", version)], 2);
        let dir = temp_dir("skip");
        let original =
            r#"[{"stationuuid":"a","name":"A","url_resolved":"https://a.example/stream"}]"#;
        std::fs::write(dir.join("radio-catalog-full.json"), original).unwrap();
        std::fs::write(dir.join("radio-catalog-full-version.json"), version).unwrap();
        sync_once(&format!("{base}/radio-catalog-full.json"), &dir, false);
        let paths = server.join().unwrap();
        assert!(
            paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full-version.json"))
        );
        assert!(
            !paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full.json"))
        );
        assert_eq!(
            std::fs::read_to_string(dir.join("radio-catalog-full.json")).unwrap(),
            original
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn delta_chain_is_applied_instead_of_downloading_full_catalog() {
        let version = r#"{"schema":1,"generatedAt":"2026-12-31T00:00:00Z","file":"radio-catalog-full.json","deltas":[{"from":"2026-12-29T00:00:00Z","to":"2026-12-31T00:00:00Z","file":"radio-catalog-delta-old__new.json"}]}"#;
        let delta = r#"{"schema":1,"from":"2026-12-29T00:00:00Z","to":"2026-12-31T00:00:00Z","stations":[{"stationuuid":"a","name":"A New","url_resolved":"https://a.example/stream","categories":["music"]},{"stationuuid":"c","name":"C","url_resolved":"https://c.example/stream"}],"removed":["b"]}"#;
        let (base, server) = spawn_server(
            vec![
                ("/radio-catalog-full-version.json", version),
                ("/radio-catalog-delta-old__new.json", delta),
            ],
            2,
        );
        let dir = temp_dir("delta");
        let original = r#"[{"stationuuid":"a","name":"A","url_resolved":"https://a.example/stream"},{"stationuuid":"b","name":"B","url_resolved":"https://b.example/stream"}]"#;
        let old_version =
            r#"{"schema":1,"generatedAt":"2026-12-29T00:00:00Z","file":"radio-catalog-full.json"}"#;
        std::fs::write(dir.join("radio-catalog-full.json"), original).unwrap();
        std::fs::write(dir.join("radio-catalog-full-version.json"), old_version).unwrap();
        sync_once(&format!("{base}/radio-catalog-full.json"), &dir, false);
        let paths = server.join().unwrap();
        assert!(
            paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full-version.json"))
        );
        assert!(
            paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-delta-old__new.json"))
        );
        assert!(
            !paths
                .iter()
                .any(|p| p.ends_with("/radio-catalog-full.json"))
        );
        let updated = std::fs::read_to_string(dir.join("radio-catalog-full.json")).unwrap();
        let rows: Vec<serde_json::Value> = serde_json::from_str(&updated).unwrap();
        assert_eq!(rows.len(), 2);
        assert!(
            rows.iter()
                .any(|r| r["stationuuid"] == "a" && r["name"] == "A New")
        );
        assert!(rows.iter().any(|r| r["stationuuid"] == "c"));
        assert!(!rows.iter().any(|r| r["stationuuid"] == "b"));
        let v = crate::feed::parse_radio_version(
            &std::fs::read_to_string(dir.join("radio-catalog-full-version.json")).unwrap(),
        )
        .unwrap();
        assert_eq!(v, "2026-12-31T00:00:00Z");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
