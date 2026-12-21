use mt_core::models::{CustomShow, Hit, Rank};

use super::{ParsedFeed, parse_feed, parse_feed_all};
/// 把解析结果拼成可落盘的 `CustomShow`。
pub fn to_custom(feed_url: &str, parsed: ParsedFeed) -> CustomShow {
    CustomShow {
        name: parsed.title,
        feed: feed_url.to_string(),
        art: parsed.art,
        author: parsed.author,
        items: parsed.items,
    }
}

/// 拉 feed / 目录：先直连；失败且设置里写了含 `{url}` 的 CORS 代理模板时，改走代理重试一次。
fn feed_get(
    url: &str,
    timeout_read_secs: u64,
    err_prefix: &str,
    proxy: &str,
) -> Result<ureq::Response, String> {
    let make = |u: &str| -> Result<ureq::Response, String> {
        ureq::AgentBuilder::new()
            .redirects(10)
            .timeout_connect(std::time::Duration::from_secs(10))
            .timeout_read(std::time::Duration::from_secs(timeout_read_secs))
            .user_agent("MyTranscript-GPUI/0.1")
            .build()
            .get(u)
            .call()
            .map_err(|e| e.to_string())
    };
    match make(url) {
        Ok(r) => Ok(r),
        Err(first) => {
            if let Some(mapped) = crate::audio::cors_proxy_url(proxy, url) {
                make(&mapped)
                    .map_err(|e| format!("{err_prefix}：直连（{first}），CORS 代理（{e}）"))
            } else {
                Err(format!("{err_prefix}：{first}"))
            }
        }
    }
}

/// 抓一个 feed 并解析（同步，调用点放在后台线程里）。
pub fn fetch_feed(feed_url: &str, proxy: &str) -> crate::error::AppResult<CustomShow> {
    crate::net::validate_url(feed_url)?;
    let resp = feed_get(feed_url, 20, "拉 feed 失败", proxy)?;
    // 大台的 feed 能到 20MB（The Daily 实测 20,866,547 字节），整份读完要半分钟以上。
    // 只读头部一段就够解析最近几十集，读满 cap 就停。
    const CAP: usize = 4 * 1024 * 1024;
    let mut bytes: Vec<u8> = Vec::with_capacity(256 * 1024);
    {
        use std::io::Read as _;
        let mut reader = resp.into_reader();
        let mut buf = [0u8; 64 * 1024];
        loop {
            if bytes.len() >= CAP {
                break;
            }
            let want = buf.len().min(CAP - bytes.len());
            match reader.read(&mut buf[..want]) {
                Ok(0) => break,
                Ok(n) => bytes.extend_from_slice(&buf[..n]),
                Err(e) => {
                    // 已经读到能解析的一段就先解析，别为了尾部字节整条失败
                    if bytes.len() > 64 * 1024 {
                        break;
                    }
                    return Err(format!("读 feed 失败：{e}").into());
                }
            }
        }
    }
    let xml = String::from_utf8_lossy(&bytes).to_string();
    if !xml.contains("<rss") && !xml.contains("<feed") {
        return Err("这个地址不是 RSS：返回里没有 <rss>/<feed>".into());
    }
    let parsed = parse_feed(&xml, feed_url);
    Ok(to_custom(feed_url, parsed))
}

/// 节目页「加载全部单集」：按真壳 `ensureShowFeed(force)` 读完整 feed（不截断 item）。
/// 99% Invisible 约 3.7MB / 842 集；The Daily 约 21MB，上限提到 24MB 且读超时放宽到 40s。
pub fn fetch_feed_all(feed_url: &str, proxy: &str) -> crate::error::AppResult<CustomShow> {
    crate::net::validate_url(feed_url)?;
    let resp = feed_get(feed_url, 40, "拉 feed 失败", proxy)?;
    const CAP: usize = 24 * 1024 * 1024;
    let mut bytes: Vec<u8> = Vec::with_capacity(512 * 1024);
    {
        use std::io::Read as _;
        let mut reader = resp.into_reader();
        let mut buf = [0u8; 64 * 1024];
        loop {
            if bytes.len() >= CAP {
                break;
            }
            let want = buf.len().min(CAP - bytes.len());
            match reader.read(&mut buf[..want]) {
                Ok(0) => break,
                Ok(n) => bytes.extend_from_slice(&buf[..n]),
                Err(e) => {
                    if bytes.len() > 64 * 1024 {
                        break;
                    }
                    return Err(format!("读 feed 失败：{e}").into());
                }
            }
        }
    }
    let xml = String::from_utf8_lossy(&bytes).to_string();
    if !xml.contains("<rss") && !xml.contains("<feed") {
        return Err("这个地址不是 RSS：返回里没有 <rss>/<feed>".into());
    }
    let parsed = parse_feed_all(&xml, feed_url);
    Ok(to_custom(feed_url, parsed))
}

/// `https://itunes.apple.com/search?media=podcast&limit=12&term=…`
pub fn itunes_search(term: &str, proxy: &str) -> crate::error::AppResult<Vec<Hit>> {
    let term = term.trim();
    if term.is_empty() {
        return Err("先输入关键词".into());
    }
    let url = format!(
        "https://itunes.apple.com/search?media=podcast&entity=podcast&limit=12&term={}",
        urlencode(term)
    );
    let resp = feed_get(&url, 18, "连不上目录", proxy)?;
    let mut body = String::new();
    use std::io::Read as _;
    resp.into_reader()
        .take(4 * 1024 * 1024)
        .read_to_string(&mut body)
        .map_err(|e| format!("读结果失败：{e}"))?;
    let v: serde_json::Value =
        serde_json::from_str(&body).map_err(|e| format!("结果不是 JSON：{e}"))?;
    let arr = v
        .get("results")
        .and_then(|r| r.as_array())
        .ok_or_else(|| "结果里没有 results".to_string())?;
    let mut out = Vec::new();
    for r in arr {
        let name = r
            .get("collectionName")
            .or_else(|| r.get("trackName"))
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string();
        let feed = r
            .get("feedUrl")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string();
        if name.is_empty() || feed.is_empty() {
            continue;
        }
        out.push(Hit {
            name,
            author: r
                .get("artistName")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            feed,
            art: r
                .get("artworkUrl600")
                .or_else(|| r.get("artworkUrl100"))
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            count: r.get("trackCount").and_then(|x| x.as_u64()).unwrap_or(0) as u32,
        });
    }
    Ok(out)
}

fn urlencode(s: &str) -> String {
    let mut out = String::new();
    for b in s.as_bytes() {
        match *b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(*b as char)
            }
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

/// 一次榜单拉取的结果：条目 + 没解析出订阅地址的条数（真壳在状态行提示）。
#[derive(Clone, Default)]
pub struct RankFeed {
    pub rows: Vec<Rank>,
    pub unresolved: usize,
}

/// 用 Apple 旧版 RSS 榜单（响应约 0.4s）+ 一次批量 lookup 补全作者/分类/集数/feed。
/// 新 Marketing Tools 接口在本网络下要 2s+ 且已不接受 genre 路径，作为回退保留。
pub fn fetch_top(region: &str, genre: u32, proxy: &str) -> RankFeed {
    let legacy = if genre > 0 {
        format!("https://itunes.apple.com/{region}/rss/toppodcasts/limit=50/genre={genre}/json")
    } else {
        format!("https://itunes.apple.com/{region}/rss/toppodcasts/limit=50/json")
    };
    if let Some(body) = http_json(&legacy, 8, proxy) {
        let parsed = parse_legacy_top(&body);
        if !parsed.is_empty() {
            let resolved = enrich_lookup(parsed, region, 8, proxy);
            let unresolved = resolved
                .iter()
                .filter(|r| !r.feed.starts_with("http"))
                .count();
            return RankFeed {
                rows: resolved,
                unresolved,
            };
        }
    }
    let mut url = format!(
        "https://rss.applemarketingtools.com/api/v2/{region}/podcasts/top/50/podcasts.json"
    );
    if genre > 0 {
        url = format!(
            "https://rss.applemarketingtools.com/api/v2/{region}/podcasts/top/50/genre={genre}/podcasts.json"
        );
    }
    let rows = http_json(&url, 20, proxy)
        .map(|b| parse_marketing_top(&b))
        .unwrap_or_default();
    let unresolved = rows.iter().filter(|r| !r.feed.starts_with("http")).count();
    RankFeed { rows, unresolved }
}

/// 榜单 / lookup 的 JSON 请求：直连失败时按设置里的 CORS 代理模板重试一次。
fn http_json(url: &str, timeout_secs: u64, proxy: &str) -> Option<String> {
    let resp = feed_get(url, timeout_secs, "读榜单失败", proxy).ok()?;
    let mut body = String::new();
    use std::io::Read as _;
    resp.into_reader()
        .take(8 * 1024 * 1024)
        .read_to_string(&mut body)
        .ok()?;
    Some(body)
}

/// 解析旧版 iTunes 榜单 JSON（`feed.entry[]`），同时带出 Apple collection id。
pub(super) fn parse_legacy_top(body: &str) -> Vec<(Rank, String)> {
    let Ok(v) = serde_json::from_str::<serde_json::Value>(body) else {
        return Vec::new();
    };
    let arr = match v.get("feed").and_then(|f| f.get("entry")) {
        Some(serde_json::Value::Array(a)) => a.clone(),
        Some(serde_json::Value::Object(o)) => vec![serde_json::Value::Object(o.clone())],
        _ => Vec::new(),
    };
    let mut out = Vec::new();
    for entry in arr {
        let label = |ptr: &[&str]| -> String {
            let mut cur = &entry;
            for key in ptr {
                match cur.get(*key) {
                    Some(v) => cur = v,
                    None => return String::new(),
                }
            }
            cur.as_str().unwrap_or("").to_string()
        };
        let name = label(&["im:name", "label"]);
        if name.is_empty() {
            continue;
        }
        let id = label(&["id", "attributes", "im:id"]);
        let mut art = String::new();
        if let Some(imgs) = entry.get("im:image").and_then(|x| x.as_array()) {
            for im in imgs {
                if let Some(l) = im.get("label").and_then(|x| x.as_str()) {
                    art = l.to_string();
                }
            }
        }
        out.push((
            Rank {
                name,
                artist: label(&["im:artist", "label"]),
                genre: label(&["category", "attributes", "label"]),
                art,
                feed: String::new(),
                count: 0,
            },
            id,
        ));
    }
    out
}

fn parse_marketing_top(body: &str) -> Vec<Rank> {
    let Ok(v) = serde_json::from_str::<serde_json::Value>(body) else {
        return Vec::new();
    };
    let arr = v
        .get("feed")
        .and_then(|f| f.get("results"))
        .and_then(|r| r.as_array())
        .cloned()
        .unwrap_or_default();
    let mut out = Vec::new();
    for r in arr {
        let name = r
            .get("name")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string();
        if name.is_empty() {
            continue;
        }
        out.push(Rank {
            name,
            artist: r
                .get("artistName")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            genre: r
                .get("genres")
                .and_then(|g| g.as_array())
                .and_then(|g| g.first())
                .and_then(|g| g.get("name"))
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            art: r
                .get("artworkUrl100")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            feed: String::new(),
            count: 0,
        });
    }
    out
}

/// 用 `lookup?id=a,b,c&entity=podcast` 一次批量补齐 feedUrl / trackCount / 600 封面。
fn enrich_lookup(
    parsed: Vec<(Rank, String)>,
    region: &str,
    timeout_secs: u64,
    proxy: &str,
) -> Vec<Rank> {
    let ids: Vec<String> = parsed
        .iter()
        .map(|(_, id)| id.clone())
        .filter(|id| !id.is_empty())
        .collect();
    let mut by_id: std::collections::HashMap<String, serde_json::Value> =
        std::collections::HashMap::new();
    if !ids.is_empty()
        && let Some(body) = http_json(
            &format!(
                "https://itunes.apple.com/lookup?id={}&entity=podcast&country={region}",
                ids.join(",")
            ),
            timeout_secs,
            proxy,
        )
        && let Ok(v) = serde_json::from_str::<serde_json::Value>(&body)
        && let Some(arr) = v.get("results").and_then(|r| r.as_array())
    {
        for item in arr {
            if let Some(id) = item.get("collectionId").and_then(|x| x.as_u64()) {
                by_id.insert(id.to_string(), item.clone());
            }
        }
    }
    parsed
        .into_iter()
        .map(|(mut r, id)| {
            if let Some(v) = by_id.get(&id) {
                let s = |k: &str| v.get(k).and_then(|x| x.as_str()).unwrap_or("").to_string();
                let feed = s("feedUrl");
                if feed.starts_with("http") {
                    r.feed = feed;
                }
                r.count = v.get("trackCount").and_then(|x| x.as_u64()).unwrap_or(0) as u32;
                let artist = s("artistName");
                if !artist.is_empty() {
                    r.artist = artist;
                }
                if r.genre.is_empty() {
                    r.genre = zh_genre(&s("primaryGenreName"));
                }
                let art = s("artworkUrl600");
                if !art.is_empty() {
                    r.art = art;
                }
            }
            r
        })
        .collect()
}

fn zh_genre(en: &str) -> String {
    match en {
        "Technology" => "科技",
        "Business" => "商业",
        "Entrepreneurship" => "创业",
        "Comedy" => "喜剧",
        "News" => "新闻",
        "Society & Culture" => "社会与文化",
        "Science" => "科学",
        "Health & Fitness" => "健康",
        "History" => "历史",
        "True Crime" => "真实犯罪",
        "Arts" => "艺术",
        "Music" => "音乐",
        "Education" => "教育",
        "Kids & Family" => "儿童与家庭",
        "Leisure" => "休闲",
        "Sports" => "体育",
        "TV & Film" => "影视",
        "Fiction" => "小说",
        _ => en,
    }
    .to_string()
}
