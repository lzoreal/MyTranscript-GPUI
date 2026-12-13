//! RSS 解析与在线目录搜索。
//!
//! - `parse_feed()`：把 RSS/Atom 拉成 `CustomShow`（标题、封面、最近单集与音频地址）；
//! - `itunes_search()`：走 Apple Podcasts 的公开 Search API（`itunes.apple.com/search`），
//!   返回真实节目名、作者、feed 地址与封面，用来「在线搜索并添加」。

use mt_core::models::{CustomItem, CustomShow};

pub use mt_core::models::{Hit, Rank, Station};

fn unescape(s: &str) -> String {
    s.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
}

fn strip_tags(s: &str) -> String {
    let mut out = String::new();
    let mut depth = 0usize;
    for c in s.chars() {
        match c {
            '<' => depth += 1,
            '>' => depth = depth.saturating_sub(1),
            _ if depth == 0 => out.push(c),
            _ => {}
        }
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// 取第一个 `<tag>` 里的文本（顺手去 CDATA）。
fn tag_text(xml: &str, tag: &str) -> Option<String> {
    let open = format!("<{}", tag);
    let i = xml.find(&open)?;
    let rest = &xml[i..];
    let gt = rest.find('>')?;
    if rest[..gt].ends_with('/') {
        return None;
    }
    let body = &rest[gt + 1..];
    let close = format!("</{}>", tag);
    let j = body.find(&close)?;
    let raw = body[..j]
        .trim()
        .trim_start_matches("<![CDATA[")
        .trim_end_matches("]]>")
        .trim();
    Some(unescape(raw))
}

fn attr_in(seg: &str, tag: &str, attr: &str) -> Option<String> {
    let open = format!("<{}", tag);
    let i = seg.find(&open)?;
    let rest = &seg[i..];
    let gt = rest.find('>')?;
    let head = &rest[..gt];
    let key = format!("{}=\"", attr);
    if let Some(j) = head.find(&key) {
        let v = &head[j + key.len()..];
        return v.split('"').next().map(|s| unescape(s));
    }
    let key = format!("{}='", attr);
    if let Some(j) = head.find(&key) {
        let v = &head[j + key.len()..];
        return v.split('\'').next().map(|s| unescape(s));
    }
    None
}

/// `12:34` / `1:02:03` / `3723` → 秒。
fn duration_secs(s: &str) -> u32 {
    let s = s.trim();
    if s.is_empty() {
        return 0;
    }
    if let Ok(n) = s.parse::<f64>() {
        return n as u32;
    }
    let parts: Vec<u32> = s
        .split(':')
        .filter_map(|p| p.trim().parse::<u32>().ok())
        .collect();
    match parts.len() {
        3 => parts[0] * 3600 + parts[1] * 60 + parts[2],
        2 => parts[0] * 60 + parts[1],
        _ => 0,
    }
}

/// 最近一条大致的日期文案（保留 feed 原文，界面按官方显示 `11月16日` 之类）。
fn short_date(raw: &str) -> String {
    let raw = raw.trim();
    if raw.len() >= 10 && raw.as_bytes()[4] == b'-' {
        if let (Ok(m), Ok(d)) = (raw[5..7].parse::<u32>(), raw[8..10].parse::<u32>()) {
            return format!("{}月{}日", m, d);
        }
    }
    let parts: Vec<&str> = raw
        .split(|c: char| c == ' ' || c == ',')
        .filter(|p| !p.is_empty())
        .collect();
    let month = |t: &str| -> Option<u32> {
        match t.get(0..3)?.to_ascii_lowercase().as_str() {
            "jan" => Some(1),
            "feb" => Some(2),
            "mar" => Some(3),
            "apr" => Some(4),
            "may" => Some(5),
            "jun" => Some(6),
            "jul" => Some(7),
            "aug" => Some(8),
            "sep" => Some(9),
            "oct" => Some(10),
            "nov" => Some(11),
            "dec" => Some(12),
            _ => None,
        }
    };
    for i in 0..parts.len().saturating_sub(1) {
        if let (Ok(d), Some(m)) = (parts[i].parse::<u32>(), month(parts[i + 1])) {
            return format!("{}月{}日", m, d);
        }
    }
    String::new()
}

pub struct ParsedFeed {
    pub title: String,
    pub author: String,
    pub art: String,
    pub desc: String,
    pub items: Vec<CustomItem>,
}

/// 解析 RSS / Atom。够用即可：标题、封面、作者、最近 30 集（title/pubDate/enclosure/duration）。
pub fn parse_feed(xml: &str, feed_url: &str) -> ParsedFeed {
    let head_end = xml
        .find("<item")
        .or_else(|| xml.find("<entry"))
        .unwrap_or(xml.len());
    let head = &xml[..head_end];

    let mut title = tag_text(head, "title").unwrap_or_default();
    if title.is_empty() {
        title = feed_url
            .rsplit('/')
            .find(|s| !s.is_empty())
            .unwrap_or("新订阅")
            .to_string();
    }
    let author = tag_text(head, "itunes:author")
        .or_else(|| tag_text(head, "managingEditor"))
        .or_else(|| tag_text(head, "dc:creator"))
        .unwrap_or_default();
    let desc = tag_text(head, "description")
        .map(|d| strip_tags(&d))
        .unwrap_or_default();
    let art = crate::art::artwork_in_feed(head)
        .or_else(|| crate::art::artwork_in_feed(xml))
        .unwrap_or_default();

    let mut items = Vec::new();
    for chunk in xml
        .split("<item")
        .skip(1)
        .chain(xml.split("<entry").skip(1))
    {
        if items.len() >= 30 {
            break;
        }
        let seg = &chunk[..chunk.len().min(20000)];
        let it_title = tag_text(seg, "title").unwrap_or_else(|| "未命名单集".into());
        let date = short_date(
            &tag_text(seg, "pubDate")
                .or_else(|| tag_text(seg, "updated"))
                .or_else(|| tag_text(seg, "published"))
                .unwrap_or_default(),
        );
        let audio = attr_in(seg, "enclosure", "url")
            .filter(|u| u.starts_with("http"))
            .or_else(|| {
                let i = seg.find("<link")?;
                let rest = &seg[i..];
                let gt = rest.find('>')?;
                let head = &rest[..gt];
                if head.contains("audio") {
                    attr_in(rest, "link", "href")
                } else {
                    None
                }
            })
            .unwrap_or_default();
        let seconds = tag_text(seg, "itunes:duration")
            .map(|d| duration_secs(&d))
            .unwrap_or(0);
        let desc = tag_text(seg, "description")
            .or_else(|| tag_text(seg, "summary"))
            .map(|d| strip_tags(&d).chars().take(240).collect())
            .unwrap_or_default();
        items.push(CustomItem {
            title: strip_tags(&it_title),
            date,
            audio,
            seconds,
            desc,
        });
    }

    ParsedFeed {
        title: strip_tags(&title),
        author: strip_tags(&author),
        art,
        desc,
        items,
    }
}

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

/// 抓一个 feed 并解析（同步，调用点放在后台线程里）。
pub fn fetch_feed(feed_url: &str) -> Result<CustomShow, String> {
    if !feed_url.starts_with("http") {
        return Err("地址要以 http(s) 开头".into());
    }
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(std::time::Duration::from_secs(10))
        .timeout_read(std::time::Duration::from_secs(20))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    let resp = agent
        .get(feed_url)
        .call()
        .map_err(|e| format!("拉 feed 失败：{e}"))?;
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
                    return Err(format!("读 feed 失败：{e}"));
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

/// `https://itunes.apple.com/search?media=podcast&limit=12&term=…`
pub fn itunes_search(term: &str) -> Result<Vec<Hit>, String> {
    let term = term.trim();
    if term.is_empty() {
        return Err("先输入关键词".into());
    }
    let url = format!(
        "https://itunes.apple.com/search?media=podcast&entity=podcast&limit=12&term={}",
        urlencode(term)
    );
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(18))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    let resp = agent
        .get(&url)
        .call()
        .map_err(|e| format!("连不上目录：{e}"))?;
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

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"<rss version="2.0"><channel>
    <title>Test Show</title>
    <itunes:author>Someone</itunes:author>
    <itunes:image href="https://img.example/a.jpg"/>
    <item><title>Ep 1</title><pubDate>Wed, 30 Sep 2026 20:00:00 +0100</pubDate>
      <enclosure url="https://cdn.example/1.mp3" type="audio/mpeg"/>
      <itunes:duration>1:02:03</itunes:duration></item>
    <item><title>Ep 2</title><pubDate>2026-11-13T08:00:00Z</pubDate>
      <enclosure url="https://cdn.example/2.mp3"/>
      <itunes:duration>3723</itunes:duration></item>
    </channel></rss>"#;

    #[test]
    fn parses_feed_into_custom_show() {
        let parsed = parse_feed(SAMPLE, "https://x/feed.xml");
        assert_eq!(parsed.title, "Test Show");
        assert_eq!(parsed.art, "https://img.example/a.jpg");
        assert_eq!(parsed.items.len(), 2);
        assert_eq!(parsed.items[0].seconds, 3723);
        assert_eq!(parsed.items[0].date, "9月30日");
        assert_eq!(parsed.items[1].date, "11月13日");
        assert_eq!(parsed.items[1].audio, "https://cdn.example/2.mp3");
        let show = to_custom("https://x/feed.xml", parsed);
        assert!(show.slug().starts_with("u:"));
        assert_eq!(show.as_show().episodes, 2);
        assert_eq!(show.episodes().len(), 2);
    }
}

// —— Apple 榜单（发现页 排行榜） ——

/// 榜单缓存：`None` 表示还没拉过，`Some(vec![])` 表示拉过但失败/为空。
static TOP: std::sync::OnceLock<std::sync::Mutex<Option<Vec<Rank>>>> = std::sync::OnceLock::new();

fn top_slot() -> &'static std::sync::Mutex<Option<Vec<Rank>>> {
    TOP.get_or_init(|| std::sync::Mutex::new(None))
}

pub fn top_cached() -> Option<Vec<Rank>> {
    top_slot().lock().ok().and_then(|g| g.clone())
}

/// 官方「排行榜」用的是 Apple Marketing Tools 的公开 top 榜（无需 key）。
pub fn fetch_top(region: &str, genre: u32) -> Vec<Rank> {
    let mut url = format!(
        "https://rss.applemarketingtools.com/api/v2/{region}/podcasts/top/50/podcasts.json"
    );
    if genre > 0 {
        url = format!(
            "https://rss.applemarketingtools.com/api/v2/{region}/podcasts/top/50/genre={genre}/podcasts.json"
        );
    }
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(20))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    let Ok(resp) = agent.get(&url).call() else {
        return Vec::new();
    };
    let mut body = String::new();
    use std::io::Read as _;
    if resp
        .into_reader()
        .take(8 * 1024 * 1024)
        .read_to_string(&mut body)
        .is_err()
    {
        return Vec::new();
    }
    let Ok(v) = serde_json::from_str::<serde_json::Value>(&body) else {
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
        });
    }
    out
}

/// 正在拉榜单（UI 用来区分「加载中」和「拉完了但空」）。
static TOP_LOADING: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
/// 已经拉过的分类（0 = 总榜），用来判断 chip 切换后要不要重拉。
static TOP_GENRE: std::sync::atomic::AtomicU32 = std::sync::atomic::AtomicU32::new(u32::MAX);

pub fn top_loading() -> bool {
    TOP_LOADING.load(std::sync::atomic::Ordering::Relaxed)
}

/// 首次进发现页 / 换分类时后台拉一次（失败也记成空，不要每次重试）。
pub fn ensure_top(genre: u32) {
    let done =
        top_cached().is_some() && TOP_GENRE.load(std::sync::atomic::Ordering::Relaxed) == genre;
    if done || top_loading() {
        return;
    }
    if TOP_LOADING
        .compare_exchange(
            false,
            true,
            std::sync::atomic::Ordering::SeqCst,
            std::sync::atomic::Ordering::SeqCst,
        )
        .is_err()
    {
        return;
    }
    TOP_GENRE.store(genre, std::sync::atomic::Ordering::Relaxed);
    if let Ok(mut g) = top_slot().lock() {
        *g = None; // 换分类时先清空，UI 回到「正在读取」
    }
    std::thread::spawn(move || {
        let rows = fetch_top("cn", genre);
        for r in rows.iter().take(6) {
            if !r.art.is_empty() {
                let _ = crate::art::fetch_one(&r.name, &r.art);
            }
        }
        if let Ok(mut g) = top_slot().lock() {
            *g = Some(rows);
        }
        TOP_LOADING.store(false, std::sync::atomic::Ordering::Relaxed);
        crate::art::bump();
    });
}
/// 「刷新」：清掉缓存强制重拉（分类 0 = 总榜）。
pub fn force_top(genre: u32) {
    if let Ok(mut g) = top_slot().lock() {
        *g = None;
    }
    TOP_GENRE.store(u32::MAX, std::sync::atomic::Ordering::Relaxed);
    ensure_top(genre);
}

// —— 电台（radio-browser 公开目录） ——

static RADIO: std::sync::OnceLock<std::sync::Mutex<Option<Vec<Station>>>> =
    std::sync::OnceLock::new();
static RADIO_LOADING: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

fn radio_slot() -> &'static std::sync::Mutex<Option<Vec<Station>>> {
    RADIO.get_or_init(|| std::sync::Mutex::new(None))
}

pub fn radio_cached() -> Option<Vec<Station>> {
    radio_slot().lock().ok().and_then(|g| g.clone())
}

pub fn radio_loading() -> bool {
    RADIO_LOADING.load(std::sync::atomic::Ordering::Relaxed)
}

const RADIO_BASE: &str = "https://de1.api.radio-browser.info/json/stations";

/// 精选（topclick 24）
pub fn radio_top_url() -> String {
    format!("{RADIO_BASE}/topclick/24")
}

/// 本地（按国家代码，如 CN）
pub fn radio_country_url(code: &str) -> String {
    format!(
        "{RADIO_BASE}/search?countrycode={code}&limit=24&hidebroken=true&order=clickcount&reverse=true"
    )
}

/// 分类（按 tag）
pub fn radio_tag_url(tag: &str) -> String {
    format!("{RADIO_BASE}/search?tag={tag}&limit=24&hidebroken=true&order=clickcount&reverse=true")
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
    format!("{RADIO_BASE}/search?name={enc}&limit=24&hidebroken=true&order=clickcount&reverse=true")
}

/// 真壳「精选」列表同样来自网络；这里用 radio-browser 的 topclick 榜（公开、免 key）。
pub fn fetch_radio() -> Vec<Station> {
    fetch_radio_url(&radio_top_url())
}

/// 任意 radio-browser 列表地址 → Station 列表（同步）。
pub fn fetch_radio_url(url: &str) -> Vec<Station> {
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(12))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    let Ok(resp) = agent.get(url).call() else {
        return Vec::new();
    };
    let mut body = String::new();
    use std::io::Read as _;
    if resp
        .into_reader()
        .take(8 * 1024 * 1024)
        .read_to_string(&mut body)
        .is_err()
    {
        return Vec::new();
    }
    let Ok(v) = serde_json::from_str::<serde_json::Value>(&body) else {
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
        });
        if out.len() >= 24 {
            break;
        }
    }
    out
}

pub fn ensure_radio() {
    if radio_cached().is_some() || radio_loading() {
        return;
    }
    if RADIO_LOADING
        .compare_exchange(
            false,
            true,
            std::sync::atomic::Ordering::SeqCst,
            std::sync::atomic::Ordering::SeqCst,
        )
        .is_err()
    {
        return;
    }
    std::thread::spawn(move || {
        let rows = fetch_radio();
        if let Ok(mut g) = radio_slot().lock() {
            *g = Some(rows);
        }
        RADIO_LOADING.store(false, std::sync::atomic::Ordering::Relaxed);
        crate::art::bump();
    });
}

// ---------------- 全网搜索（Apple Podcasts 目录） ----------------
// 真壳「发现 › 在线搜索」是去 Apple 目录检索并可直接订阅；这里同一套：
// itunes_search() 拿结果 → 后台把封面落到本地 → UI 读缓存渲染 + 订阅走 subscribe_feed。

static SEARCH: std::sync::OnceLock<std::sync::Mutex<Option<Vec<Rank>>>> =
    std::sync::OnceLock::new();
static SEARCH_TERM: std::sync::OnceLock<std::sync::Mutex<String>> = std::sync::OnceLock::new();
static SEARCH_BUSY: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

fn search_slot() -> &'static std::sync::Mutex<Option<Vec<Rank>>> {
    SEARCH.get_or_init(|| std::sync::Mutex::new(None))
}

pub fn search_cached() -> Option<Vec<Rank>> {
    search_slot().lock().ok().and_then(|g| g.clone())
}

pub fn search_busy() -> bool {
    SEARCH_BUSY.load(std::sync::atomic::Ordering::Relaxed)
}

pub fn search_term() -> String {
    SEARCH_TERM
        .get_or_init(|| std::sync::Mutex::new(String::new()))
        .lock()
        .map(|s| s.clone())
        .unwrap_or_default()
}

/// 发起一次检索（后台线程；同一个词重复点不会重复发）。
pub fn run_search(term: &str) {
    let term = term.trim().to_string();
    if term.is_empty() {
        return;
    }
    if SEARCH_BUSY.swap(true, std::sync::atomic::Ordering::SeqCst) {
        return;
    }
    if let Ok(mut s) = SEARCH_TERM
        .get_or_init(|| std::sync::Mutex::new(String::new()))
        .lock()
    {
        *s = term.clone();
    }
    if let Ok(mut g) = search_slot().lock() {
        *g = None;
    }
    std::thread::spawn(move || {
        let mut rows: Vec<Rank> = match itunes_search(&term) {
            Ok(hits) => hits
                .into_iter()
                .map(|h| Rank {
                    name: h.name,
                    artist: h.author,
                    genre: String::new(),
                    art: h.art,
                    feed: h.feed,
                })
                .collect(),
            Err(_) => Vec::new(),
        };
        for r in rows.iter().take(8) {
            if !r.art.is_empty() {
                let _ = crate::art::fetch_one(&r.name, &r.art);
            }
        }
        if rows.is_empty() {
            rows = Vec::new();
        }
        if let Ok(mut g) = search_slot().lock() {
            *g = Some(rows);
        }
        SEARCH_BUSY.store(false, std::sync::atomic::Ordering::Relaxed);
        crate::art::bump();
    });
}
