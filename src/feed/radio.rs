//! 电台目录：radio-browser 的公开 JSON 接口（免 key）。

use super::*;
use std::io::Read as _;

// —— 电台（radio-browser 公开目录） ——

/// radio-browser 的公开镜像里 `nl1 / at1` 已下线（DNS 都解析不到），
/// 只剩 de1 / de2 / all；主用 de2，失败再顺延。
const RADIO_HOSTS: [&str; 3] = [
    "https://de2.api.radio-browser.info",
    "https://de1.api.radio-browser.info",
    "https://all.api.radio-browser.info",
];
const RADIO_BASE: &str = "https://de2.api.radio-browser.info/json/stations";

fn radio_alt_urls(url: &str) -> Vec<String> {
    let Some(path) = url.strip_prefix(RADIO_BASE) else {
        return vec![url.to_string()];
    };
    let mut out = vec![url.to_string()];
    for host in RADIO_HOSTS.iter().skip(1) {
        out.push(format!("{host}/json/stations{path}"));
    }
    out
}

/// 精选（topclick 24）
pub fn radio_top_url() -> String {
    format!("{RADIO_BASE}/topclick/24")
}

/// 本地（按国家代码，如 CN）
/// 不用 `/search?countrycode=…&order=clickcount&reverse=true&hidebroken=true`：
/// 这个组合在 radio-browser 上要 15s+ 甚至超时；专用 `bycountrycodeexact` + 简化排序
/// 实测 2–3s 返回。`hidebroken` 留给解析阶段过滤无 url 的台（下面本来就会跳过）。
pub fn radio_country_url(code: &str) -> String {
    format!("{RADIO_BASE}/bycountrycodeexact/{code}?limit=24&order=clickcount&reverse=true")
}

/// 分类（按 tag）
pub fn radio_tag_url(tag: &str) -> String {
    format!("{RADIO_BASE}/bytag/{tag}?limit=24&order=clickcount&reverse=true")
}

/// 名字检索（percent-encode，UTF-8 逐字节）
pub fn radio_search_url(q: &str) -> String {
    let mut enc = String::new();
    for b in q.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                enc.push(b as char)
            }
            b' ' => enc.push('+'),
            _ => enc.push_str(&format!("%{b:02X}")),
        }
    }
    format!("{RADIO_BASE}/search?name={enc}&limit=24")
}

/// 真壳「精选」列表同样来自网络；这里用 radio-browser 的 topclick 榜（公开、免 key）。
pub fn fetch_radio() -> Vec<Station> {
    fetch_radio_url(&radio_top_url())
}

/// 任意 radio-browser 列表地址 → Station 列表（同步）。
pub fn fetch_radio_url(url: &str) -> Vec<Station> {
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(7))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    for candidate in radio_alt_urls(url) {
        let Ok(resp) = agent.get(&candidate).call() else {
            continue;
        };
        let mut body = String::new();
        if resp
            .into_reader()
            .take(8 * 1024 * 1024)
            .read_to_string(&mut body)
            .is_err()
        {
            continue;
        }
        let rows = parse_radio_body(&body);
        if !rows.is_empty() {
            return rows;
        }
    }
    Vec::new()
}

fn parse_radio_body(body: &str) -> Vec<Station> {
    let Ok(v) = serde_json::from_str::<serde_json::Value>(body) else {
        return Vec::new();
    };
    let Some(arr) = v.as_array() else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for r in arr {
        let name = r
            .get("name")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        let url = r
            .get("url_resolved")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string();
        if name.is_empty() || url.is_empty() {
            continue;
        }
        let tags = r.get("tags").and_then(|x| x.as_str()).unwrap_or("");
        let tags: Vec<&str> = tags
            .split(',')
            .filter(|t| !t.trim().is_empty())
            .take(2)
            .collect();
        out.push(Station {
            name,
            country: r
                .get("country")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            tags: tags.join(" · "),
            bitrate: r.get("bitrate").and_then(|x| x.as_u64()).unwrap_or(0) as u32,
            url,
            favicon: r
                .get("favicon")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .trim()
                .to_string(),
        });
        if out.len() >= 24 {
            break;
        }
    }
    out
}

// ---------------- 全网搜索（Apple Podcasts 目录） ----------------
// 真壳「发现 › 在线搜索」是去 Apple 目录检索并可直接订阅；这里同一套：
// itunes_search() 拿结果 → 后台把封面落到本地 → UI 读缓存渲染 + 订阅走 subscribe_feed。
