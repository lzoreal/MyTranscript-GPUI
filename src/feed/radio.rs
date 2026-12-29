//! 电台目录：App 不内置种子，首次启动/版本变化时从 GitHub Pages 拉取完整目录并缓存；
//! 在线 radio-browser 仅作无缓存时的兜底。

use super::*;
use serde::{Deserialize, Serialize};
use std::io::Read as _;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock, RwLock};

// —— 电台（radio-browser 公开目录） ——

/// radio-browser 的公开镜像里 `nl1 / at1` 已下线（DNS 都解析不到），
/// 只剩 de1 / de2 / all；主用 de2，失败再顺延。
const RADIO_HOSTS: [&str; 3] = [
    "https://de2.api.radio-browser.info",
    "https://de1.api.radio-browser.info",
    "https://all.api.radio-browser.info",
];
const RADIO_BASE: &str = "https://de2.api.radio-browser.info/json/stations";

/// 桌面端单次从共享目录取回的候选行数（UI 再按 `radio_show` 分批渲染，避免一次铺几千张卡）。
const SHARED_PAGE_LIMIT: usize = 480;

/// 电台页分类 Tab（与 Android 端保持同一套一级分类；桌面额外保留「我的电台」）。
pub const RADIO_TABS: [(&str, &str); 12] = [
    ("all", "全部"),
    ("fav", "收藏"),
    ("news", "新闻"),
    ("music", "音乐"),
    ("talk", "谈话"),
    ("sports", "体育"),
    ("culture", "文化"),
    ("lifestyle", "生活"),
    ("religion", "宗教"),
    ("entertainment", "娱乐"),
    ("kids", "少儿"),
    ("mine", "我的电台"),
];
/// 隐藏的搜索结果 Tab（不占分类 chips）。
pub const RADIO_TAB_SEARCH: u8 = 255;
/// 「我的电台」Tab 下标。
pub const RADIO_TAB_MINE: u8 = 11;

/// 共享目录本地分类过滤 URL（伪 scheme，`fetch_radio_url` 负责解析）。
pub fn radio_category_url(category: &str) -> String {
    format!("cat:{}", category.trim())
}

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

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
struct SharedSeedRow {
    #[serde(default, alias = "id")]
    stationuuid: String,
    #[serde(default)]
    name: String,
    #[serde(default)]
    url_resolved: String,
    #[serde(default)]
    country: String,
    #[serde(default)]
    city: String,
    #[serde(default)]
    tags: String,
    #[serde(default)]
    source_tags: String,
    #[serde(default)]
    categories: Vec<String>,
    #[serde(default)]
    subcategories: Vec<String>,
    #[serde(default)]
    bitrate: u32,
    #[serde(default)]
    favicon: String,
    #[serde(default)]
    homepage: String,
    #[serde(default)]
    codec: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    alt_urls: Option<Vec<String>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    epg_config: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    now_playing_config: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    meta_type: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    lyrics_offset_ms: Option<i64>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    hq: Option<bool>,
}

/// GitHub Pages 下发的稀疏补全条目：只需 `stationuuid` 与要补的字段。
#[derive(Debug, Clone, Default, Deserialize)]
pub struct RadioOverride {
    #[serde(default, alias = "id")]
    pub stationuuid: String,
    #[serde(default)]
    pub favicon: String,
    #[serde(default)]
    pub homepage: String,
    #[serde(default)]
    pub country: String,
    #[serde(default)]
    pub city: String,
    #[serde(default)]
    pub codec: String,
    #[serde(default)]
    pub bitrate: u32,
    #[serde(default)]
    pub alt_urls: Vec<String>,
    #[serde(default)]
    pub epg_config: String,
    #[serde(default)]
    pub now_playing_config: String,
    #[serde(default)]
    pub meta_type: String,
    #[serde(default)]
    pub lyrics_offset_ms: i64,
    #[serde(default)]
    pub hq: bool,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RadioUpdateDoc {
    #[serde(default)]
    pub schema: u32,
    #[serde(default, rename = "generatedAt")]
    pub generated_at: String,
    #[serde(default)]
    pub stations: Vec<RadioOverride>,
}

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
pub struct RadioDeltaRef {
    #[serde(default)]
    pub from: String,
    #[serde(default)]
    pub to: String,
    #[serde(default)]
    pub file: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct RadioVersionDoc {
    #[serde(default)]
    pub schema: u32,
    #[serde(default, rename = "generatedAt")]
    pub generated_at: String,
    #[serde(default)]
    pub deltas: Vec<RadioDeltaRef>,
}

/// 解析完整版本文件（含可选的 from→to 增量链）。
pub fn parse_radio_version_doc(raw: &str) -> Option<RadioVersionDoc> {
    let mut doc = serde_json::from_str::<RadioVersionDoc>(raw).ok()?;
    let at = doc.generated_at.trim();
    if doc.schema != 1 || at.is_empty() {
        return None;
    }
    doc.generated_at = at.to_string();
    doc.deltas.retain(|d| {
        !d.from.trim().is_empty() && !d.to.trim().is_empty() && !d.file.trim().is_empty()
    });
    Some(doc)
}

/// 解析轻量更新时间文件；只接受 schema=1 且带非空 `generatedAt`。
pub fn parse_radio_version(raw: &str) -> Option<String> {
    parse_radio_version_doc(raw).map(|doc| doc.generated_at)
}

#[derive(Debug, Clone, Default, Deserialize)]
struct RadioDeltaDoc {
    #[serde(default)]
    schema: u32,
    #[serde(default)]
    from: String,
    #[serde(default)]
    to: String,
    #[serde(default)]
    stations: Vec<SharedSeedRow>,
    #[serde(default)]
    removed: Vec<String>,
}

/// 把一份完整目录增量包应用到本地完整目录 JSON 上，返回新的完整目录 JSON。
/// 任一步版本校验不通过返回 None，由调用方回退整份下载。
pub fn apply_radio_delta(
    base_full: &str,
    delta_raw: &str,
    expected_from: &str,
    expected_to: &str,
) -> Option<String> {
    let mut doc = serde_json::from_str::<RadioDeltaDoc>(delta_raw).ok()?;
    if doc.schema != 1
        || doc.from.trim() != expected_from
        || doc.to.trim() != expected_to
    {
        return None;
    }
    let mut rows = serde_json::from_str::<Vec<SharedSeedRow>>(base_full).ok()?;
    let mut index: std::collections::HashMap<String, usize> =
        std::collections::HashMap::with_capacity(rows.len());
    for (i, row) in rows.iter().enumerate() {
        let id = row.stationuuid.trim();
        if !id.is_empty() {
            index.entry(id.to_string()).or_insert(i);
        }
    }
    for row in doc.stations.drain(..) {
        let id = row.stationuuid.trim().to_string();
        if id.is_empty() {
            continue;
        }
        if let Some(&i) = index.get(&id) {
            rows[i] = row;
        } else {
            index.insert(id, rows.len());
            rows.push(row);
        }
    }
    if !doc.removed.is_empty() {
        let removed: std::collections::HashSet<String> = doc
            .removed
            .into_iter()
            .map(|id| id.trim().to_string())
            .filter(|id| !id.is_empty())
            .collect();
        if !removed.is_empty() {
            rows.retain(|row| !removed.contains(row.stationuuid.trim()));
        }
    }
    serde_json::to_string(&rows).ok()
}

/// 解析并校验在线补全增量（只接受 schema=1 且至少有一条补全）。
pub fn parse_radio_update(raw: &str) -> Option<RadioUpdateDoc> {
    let doc = serde_json::from_str::<RadioUpdateDoc>(raw).ok()?;
    if doc.schema != 1 {
        return None;
    }
    let valid = doc.stations.iter().filter(|s| !s.stationuuid.trim().is_empty()).count();
    if valid == 0 {
        return None;
    }
    Some(doc)
}

fn apply_seed_overrides(rows: &mut [SharedSeedRow], overrides: &[RadioOverride]) {
    use std::collections::HashMap;
    let mut by_id: HashMap<&str, &RadioOverride> = HashMap::with_capacity(overrides.len());
    for o in overrides {
        let id = o.stationuuid.trim();
        if !id.is_empty() {
            by_id.entry(id).or_insert(o);
        }
    }
    for row in rows {
        let Some(o) = by_id.get(row.stationuuid.trim()) else {
            continue;
        };
        // 与 Android 一致：只补空缺，不覆盖内置种子已有的非空值。
        if row.favicon.trim().is_empty() && !o.favicon.trim().is_empty() {
            row.favicon = o.favicon.clone();
        }
        if row.homepage.trim().is_empty() && !o.homepage.trim().is_empty() {
            row.homepage = o.homepage.clone();
        }
        if row.country.trim().is_empty() && !o.country.trim().is_empty() {
            row.country = o.country.clone();
        }
        if row.city.trim().is_empty() && !o.city.trim().is_empty() {
            row.city = o.city.clone();
        }
        if row.codec.trim().is_empty() && !o.codec.trim().is_empty() {
            row.codec = o.codec.clone();
        }
        if row.bitrate == 0 && o.bitrate > 0 {
            row.bitrate = o.bitrate;
        }
        if row.alt_urls.as_ref().is_none_or(Vec::is_empty) && !o.alt_urls.is_empty() {
            row.alt_urls = Some(o.alt_urls.clone());
        }
        if row.epg_config.as_deref().unwrap_or("").trim().is_empty()
            && !o.epg_config.trim().is_empty()
        {
            row.epg_config = Some(o.epg_config.clone());
        }
        if row.now_playing_config.as_deref().unwrap_or("").trim().is_empty()
            && !o.now_playing_config.trim().is_empty()
        {
            row.now_playing_config = Some(o.now_playing_config.clone());
        }
        if row.meta_type.as_deref().unwrap_or("").trim().is_empty()
            && !o.meta_type.trim().is_empty()
        {
            row.meta_type = Some(o.meta_type.clone());
        }
        if row.lyrics_offset_ms.unwrap_or(0) == 0 && o.lyrics_offset_ms > 0 {
            row.lyrics_offset_ms = Some(o.lyrics_offset_ms);
        }
        if !row.hq.unwrap_or(false) && o.hq {
            row.hq = Some(true);
        }
    }
}

/// 共享种子中的一行：`station` 用于 UI，其余键保留完整分类/来源标签供本地过滤。
struct SeedStation {
    station: Station,
    name_key: String,
    country_key: String,
    tags_key: String,
    categories: Vec<String>,
    subcategories: Vec<String>,
}

static SHARED_SEED: OnceLock<RwLock<Arc<Vec<SeedStation>>>> = OnceLock::new();
static SHARED_SEED_UPDATED: AtomicBool = AtomicBool::new(false);

fn seed_slot() -> &'static RwLock<Arc<Vec<SeedStation>>> {
    SHARED_SEED.get_or_init(|| RwLock::new(Arc::new(Vec::new())))
}

fn load_local_seed() -> Vec<SeedStation> {
    let path = crate::probe::var("MYT_RADIO_SEED")
        .filter(|p| !p.trim().is_empty())
        .map(PathBuf::from)
        .unwrap_or_else(crate::store::radio_catalog_full_path);
    let Ok(text) = std::fs::read_to_string(path) else {
        return Vec::new();
    };
    parse_seed_entries(&text)
}

fn shared_seed() -> Arc<Vec<SeedStation>> {
    if let Ok(g) = seed_slot().read()
        && !g.is_empty()
    {
        return g.clone();
    }
    let loaded = Arc::new(load_local_seed());
    if let Ok(mut g) = seed_slot().write() {
        if !g.is_empty() {
            return g.clone();
        }
        *g = loaded.clone();
        return loaded;
    }
    loaded
}

/// 后台同步下载完整目录后替换进程内种子并通知 tick 重绘；返回可用电台数。
pub fn publish_radio_catalog(raw: &str) -> usize {
    let entries = parse_seed_entries(raw);
    if entries.is_empty() {
        return 0;
    }
    let n = entries.len();
    if let Ok(mut g) = seed_slot().write() {
        *g = Arc::new(entries);
        SHARED_SEED_UPDATED.store(true, Ordering::Release);
    }
    n
}

pub fn take_radio_catalog_updated() -> bool {
    SHARED_SEED_UPDATED.swap(false, Ordering::AcqRel)
}

fn parse_seed_entries(body: &str) -> Vec<SeedStation> {
    parse_seed_entries_with_overrides(body, &[])
}

fn parse_seed_entries_with_overrides(body: &str, overrides: &[RadioOverride]) -> Vec<SeedStation> {
    let Ok(mut rows) = serde_json::from_str::<Vec<SharedSeedRow>>(body) else {
        return Vec::new();
    };
    if !overrides.is_empty() {
        apply_seed_overrides(&mut rows, overrides);
    }
    let mut out = Vec::with_capacity(rows.len());
    for row in rows {
        let name = row.name.trim().to_string();
        let url = row.url_resolved.trim().to_string();
        if name.is_empty() || url.is_empty() {
            continue;
        }
        let raw_tags = format!(
            "{} {} {} {}",
            row.source_tags,
            row.categories.join(" "),
            row.subcategories.join(" "),
            row.tags
        )
        .to_lowercase();
        let tags = if row.tags.contains(',') {
            row.tags
                .split(',')
                .map(str::trim)
                .filter(|t| !t.is_empty())
                .take(4)
                .collect::<Vec<_>>()
                .join(" · ")
        } else {
            row.tags.trim().to_string()
        };
        out.push(SeedStation {
            station: Station {
                id: row.stationuuid.trim().to_string(),
                name: name.clone(),
                country: row.country.trim().to_string(),
                city: row.city.trim().to_string(),
                tags,
                bitrate: row.bitrate,
                url,
                favicon: row.favicon.trim().to_string(),
                homepage: row.homepage.trim().to_string(),
                codec: row.codec.trim().to_string(),
                alt_urls: row.alt_urls.unwrap_or_default(),
                epg_config: row.epg_config.unwrap_or_default(),
                now_playing_config: row.now_playing_config.unwrap_or_default(),
                meta_type: row.meta_type.unwrap_or_default(),
                lyrics_offset_ms: row.lyrics_offset_ms.unwrap_or(0),
                hq: row.hq.unwrap_or(false),
            },
            name_key: name.to_lowercase(),
            country_key: row.country.trim().to_lowercase(),
            tags_key: raw_tags,
            categories: row.categories,
            subcategories: row.subcategories,
        });
    }
    out
}

#[derive(Debug, PartialEq)]
enum SeedFilter {
    Top,
    Country(String),
    Tag(String),
    Search(String),
    Category(String),
}

fn pct_decode(raw: &str) -> String {
    let bytes = raw.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b'%' if i + 2 < bytes.len() => {
                if let (Some(hi), Some(lo)) = (
                    (bytes[i + 1] as char).to_digit(16),
                    (bytes[i + 2] as char).to_digit(16),
                ) {
                    out.push((hi * 16 + lo) as u8);
                    i += 3;
                } else {
                    out.push(bytes[i]);
                    i += 1;
                }
            }
            b => {
                out.push(b);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).to_string()
}

fn seed_filter(url: &str) -> SeedFilter {
    if let Some(cat) = url.strip_prefix("cat:") {
        return SeedFilter::Category(cat.trim().to_lowercase());
    }
    if let Some(rest) = url.split("bycountrycodeexact/").nth(1) {
        let code = rest
            .split(['?', '/', '&'])
            .next()
            .unwrap_or("")
            .trim()
            .to_uppercase();
        return SeedFilter::Country(code);
    }
    if let Some(rest) = url.split("bytag/").nth(1) {
        let tag = rest.split(['?', '/', '&']).next().unwrap_or("");
        return SeedFilter::Tag(pct_decode(tag).trim().to_lowercase());
    }
    if let Some(rest) = url.split("/search?").nth(1) {
        for pair in rest.split('&') {
            if let Some(v) = pair.strip_prefix("name=") {
                return SeedFilter::Search(pct_decode(v).trim().to_lowercase());
            }
        }
    }
    SeedFilter::Top
}

fn country_matches(code: &str, country_key: &str) -> bool {
    let c = country_key.trim();
    match code {
        "CN" => c.contains("china") || c.contains("中国"),
        "US" => c.contains("united states") || c == "usa" || c.contains("美国"),
        "GB" => c.contains("united kingdom") || c.contains("英国"),
        "DE" => c.contains("germany") || c.contains("德国"),
        "FR" => c.contains("france") || c.contains("法国"),
        "JP" => c.contains("japan") || c.contains("日本"),
        "KR" => c.contains("korea") || c.contains("韩国"),
        "TW" => c.contains("taiwan") || c.contains("台湾") || c.contains("台灣"),
        "HK" => c.contains("hong kong") || c.contains("香港"),
        other => c == other.to_lowercase(),
    }
}

fn filter_seed_entries(entries: &[SeedStation], url: &str, limit: usize) -> Vec<Station> {
    let filter = seed_filter(url);
    entries
        .iter()
        .filter(|e| match &filter {
            SeedFilter::Top => true,
            SeedFilter::Country(code) => country_matches(code, &e.country_key),
            SeedFilter::Tag(tag) => {
                !tag.is_empty()
                    && (e.categories.iter().any(|c| c.eq_ignore_ascii_case(tag))
                        || e.subcategories.iter().any(|s| s.eq_ignore_ascii_case(tag))
                        || e.tags_key.contains(tag.as_str())
                        || e.name_key.contains(tag.as_str()))
            }
            SeedFilter::Search(q) => {
                q.is_empty()
                    || e.name_key.contains(q.as_str())
                    || e.country_key.contains(q.as_str())
                    || e.tags_key.contains(q.as_str())
            }
            SeedFilter::Category(cat) => {
                !cat.is_empty()
                    && (e.categories.iter().any(|c| c.eq_ignore_ascii_case(cat))
                        || e.subcategories.iter().any(|s| s.eq_ignore_ascii_case(cat)))
            }
        })
        .take(limit)
        .map(|e| e.station.clone())
        .collect()
}

/// 任意目录地址 → Station 列表（同步）。
/// 优先读取仓库根共享种子（桌面/Android 同一份 37,000+ 电台目录）；仅当种子文件缺失时才走 radio-browser 在线兜底。
/// 按 catalog id（`stationuuid`，如 `cooltv:bbc_radio_one_76961830`）从共享种子取一个台。
pub fn station_by_id(id: &str) -> Option<Station> {
    shared_seed()
        .iter()
        .find(|e| e.station.id == id)
        .map(|e| e.station.clone())
}

pub fn fetch_radio_url(url: &str) -> Vec<Station> {
    if shared_seed().is_empty() {
        if let Some(cat) = url.strip_prefix("cat:") {
            return fetch_radio_online(&radio_tag_url(cat.trim()));
        }
        return fetch_radio_online(url);
    }
    filter_seed_entries(&shared_seed(), url, SHARED_PAGE_LIMIT)
}

fn fetch_radio_online(url: &str) -> Vec<Station> {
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
            id: r
                .get("stationuuid")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            name,
            country: r
                .get("country")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .to_string(),
            city: r
                .get("state")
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
            homepage: r
                .get("homepage")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .trim()
                .to_string(),
            codec: r
                .get("codec")
                .and_then(|x| x.as_str())
                .unwrap_or("")
                .trim()
                .to_string(),
            ..Default::default()
        });
        if out.len() >= 24 {
            break;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"[
      {"stationuuid":"a","name":"Flaix 93.8","url_resolved":"https://a.example/flaix","tags":"音乐 · 流行 · 热歌","source_tags":"Hits, Pop, Catalan","categories":["music"],"subcategories":["pop","hits"],"country":"Andorra","bitrate":128,"favicon":"https://a.example/logo.png"},
      {"stationuuid":"b","name":"中国之声","url_resolved":"http://b.example/cnr","tags":"新闻 · 谈话","source_tags":"news, talk, 新闻","categories":["news","talk"],"subcategories":["news","talk"],"country":"中国","bitrate":64,"favicon":""},
      {"stationuuid":"c","name":"Jazz FM","url_resolved":"https://c.example/jazz","tags":"音乐 · 爵士","source_tags":"music, jazz","categories":["music"],"subcategories":["jazz"],"country":"United Kingdom","bitrate":192,"favicon":""}
    ]"#;

    #[test]
    fn parses_shared_seed_rows_and_keeps_raw_filter_fields() {
        let entries = parse_seed_entries(SAMPLE);
        assert_eq!(entries.len(), 3);
        let flaix = &entries[0].station;
        assert_eq!(flaix.name, "Flaix 93.8");
        assert_eq!(flaix.url, "https://a.example/flaix");
        assert_eq!(flaix.country, "Andorra");
        assert_eq!(flaix.tags, "音乐 · 流行 · 热歌");
        assert_eq!(flaix.bitrate, 128);
        assert_eq!(flaix.favicon, "https://a.example/logo.png");
        assert_eq!(entries[0].categories, vec!["music"]);
        assert_eq!(entries[0].subcategories, vec!["pop", "hits"]);
        assert!(entries[0].tags_key.contains("catalan"));
        assert_eq!(entries[1].station.url, "http://b.example/cnr");
    }

    #[test]
    fn hosted_radio_update_fills_only_missing_fields() {
        let raw = r#"{
          "schema": 1,
          "generatedAt": "2026-12-29T00:00:00Z",
          "stations": [
            {"stationuuid":"a","favicon":"https://override.example/logo.png","bitrate":320,"homepage":"https://a.example/home"},
            {"stationuuid":"b","favicon":"https://b.example/icon.png","homepage":"https://b.example","codec":"AAC","bitrate":128,"city":"北京"}
          ]
        }"#;
        let doc = parse_radio_update(raw).expect("valid update doc");
        let entries = parse_seed_entries_with_overrides(SAMPLE, &doc.stations);
        let a = &entries[0].station;
        // 种子已有 favicon/bitrate 不能被覆盖，只要空字段 homepage 被补齐。
        assert_eq!(a.favicon, "https://a.example/logo.png");
        assert_eq!(a.bitrate, 128);
        assert_eq!(a.homepage, "https://a.example/home");
        let b = &entries[1].station;
        assert_eq!(b.favicon, "https://b.example/icon.png");
        assert_eq!(b.homepage, "https://b.example");
        assert_eq!(b.codec, "AAC");
        assert_eq!(b.bitrate, 64);
        assert_eq!(b.city, "北京");
    }

    #[test]
    fn radio_update_rejects_wrong_schema_or_empty_stations() {
        assert!(parse_radio_update(r#"{"schema":2,"stations":[{"stationuuid":"a","favicon":"https://a/x.ico"}]}"#).is_none());
        assert!(parse_radio_update(r#"{"schema":1,"stations":[]}"#).is_none());
        assert!(parse_radio_update(r#"{"schema":1,"stations":[{"favicon":"https://a/x.ico"}]}"#).is_none());
        assert!(parse_radio_update("not json").is_none());
    }

    #[test]
    fn filters_seed_by_country_tag_and_search() {
        let entries = parse_seed_entries(SAMPLE);
        let top = filter_seed_entries(&entries, &radio_top_url(), 48);
        assert_eq!(top.len(), 3);

        let cn = filter_seed_entries(&entries, &radio_country_url("CN"), 48);
        assert_eq!(cn.len(), 1);
        assert_eq!(cn[0].name, "中国之声");

        let jazz = filter_seed_entries(&entries, &radio_tag_url("jazz"), 48);
        assert_eq!(jazz.len(), 1);
        assert_eq!(jazz[0].name, "Jazz FM");
        let pop = filter_seed_entries(&entries, &radio_tag_url("pop"), 48);
        assert_eq!(pop.len(), 1);
        assert_eq!(pop[0].name, "Flaix 93.8");

        let q = filter_seed_entries(&entries, &radio_search_url("deutschland"), 48);
        assert!(q.is_empty());
        let q = filter_seed_entries(&entries, &radio_search_url("laix"), 48);
        assert_eq!(q.len(), 1);
        let q_cn = filter_seed_entries(&entries, &radio_search_url("中国"), 48);
        assert_eq!(q_cn.len(), 1);
        let q_tag = filter_seed_entries(&entries, &radio_search_url("jazz"), 48);
        assert_eq!(q_tag.len(), 1);
        let q_cn_tag = filter_seed_entries(&entries, &radio_search_url("爵士"), 48);
        assert_eq!(q_cn_tag.len(), 1);
        assert_eq!(q_cn_tag[0].name, "Jazz FM");

        let music = filter_seed_entries(&entries, &radio_category_url("music"), 48);
        assert_eq!(music.len(), 2);
        let news = filter_seed_entries(&entries, &radio_category_url("news"), 48);
        assert_eq!(news.len(), 1);
        assert_eq!(news[0].name, "中国之声");
        let sub = filter_seed_entries(&entries, &radio_category_url("jazz"), 48);
        assert_eq!(sub.len(), 1);
        assert_eq!(sub[0].name, "Jazz FM");
        let none = filter_seed_entries(&entries, &radio_category_url("religion"), 48);
        assert!(none.is_empty());
        assert_eq!(RADIO_TABS.len(), 12);
        assert_eq!(RADIO_TABS[RADIO_TAB_MINE as usize].0, "mine");
    }

    #[test]
    fn shared_seed_is_available_to_desktop_and_covers_multi_source_catalog() {
        let body = std::fs::read_to_string(concat!(
            env!("CARGO_MANIFEST_DIR"),
            "/assets/radio/catalog_seed.json"
        ))
        .unwrap();
        let entries = parse_seed_entries(&body);
        assert!(
            entries.len() >= 36_000,
            "shared radio seed len={}",
            entries.len()
        );
        let top = filter_seed_entries(&entries, &radio_top_url(), 48);
        assert_eq!(top.len(), 48);
        let cn = filter_seed_entries(&entries, &radio_country_url("CN"), 48);
        assert!(!cn.is_empty());
        assert!(
            cn.iter()
                .all(|s| s.country.contains("China") || s.country.contains("中国"))
        );
        let news = filter_seed_entries(&entries, &radio_tag_url("news"), 48);
        assert!(!news.is_empty());
        let jazz = filter_seed_entries(&entries, &radio_tag_url("jazz"), 48);
        assert!(!jazz.is_empty());
        let sports = filter_seed_entries(&entries, &radio_tag_url("sports"), 48);
        assert!(!sports.is_empty());
        let classical = filter_seed_entries(&entries, &radio_tag_url("classical"), 48);
        assert!(!classical.is_empty());
        let culture = filter_seed_entries(&entries, &radio_tag_url("culture"), 48);
        assert!(!culture.is_empty());
        let music = filter_seed_entries(&entries, &radio_tag_url("music"), 48);
        assert_eq!(music.len(), 48);
        let kids = filter_seed_entries(&entries, &radio_tag_url("kids"), 48);
        assert!(!kids.is_empty());
        let chinese = filter_seed_entries(&entries, &radio_tag_url("chinese"), 48);
        assert!(!chinese.is_empty());
        let search = filter_seed_entries(&entries, &radio_search_url("BBC"), 48);
        assert!(!search.is_empty());
        assert!(search.iter().any(|s| s.name.to_lowercase().contains("bbc")));
        let search_cn = filter_seed_entries(&entries, &radio_search_url("爵士"), 48);
        assert!(!search_cn.is_empty());
        assert!(entries.iter().all(|e| !e.categories.is_empty()));
        assert!(entries.iter().all(|e| !e.subcategories.is_empty()));
        assert!(entries.iter().all(|e| !e.station.tags.is_empty()));
        assert!(
            entries
                .iter()
                .any(|e| e.categories.iter().any(|c| c == "news"))
        );
        assert!(
            entries
                .iter()
                .any(|e| e.subcategories.iter().any(|s| s == "jazz"))
        );
        assert!(entries.iter().any(|e| e.station.url.starts_with("http://")));
        assert!(
            entries
                .iter()
                .any(|e| e.station.url.starts_with("https://"))
        );
    }
}

// ---------------- 全网搜索（Apple Podcasts 目录） ----------------
// 真壳「发现 › 在线搜索」是去 Apple 目录检索并可直接订阅；这里同一套：
// itunes_search() 拿结果 → 后台把封面落到本地 → UI 读缓存渲染 + 订阅走 subscribe_feed。
