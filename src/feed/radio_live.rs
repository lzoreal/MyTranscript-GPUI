//! 电台直播元数据：对齐 Android 的通用 EPG / 在播曲目 / 回听 / 歌词能力。
//!
//! COOL Radio 目录里的 `now_playing_config` / `epg_config` 是声明式 JSON 规则，这里在桌面端
//! 复用同一套语义（与 `android/.../RadioNowPlayingConfig.kt`、`RadioEpg.kt` 对等）；
//! 网络请求在后台线程执行，纯解析函数都有单测覆盖。

use super::Station;
use serde_json::Value;
use std::collections::HashMap;
use std::io::Read as _;
use std::sync::{Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioNowPlaying {
    pub station_id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover_url: String,
    pub source: String,
    pub fetched_at_ms: i64,
}

impl RadioNowPlaying {
    pub fn secondary(&self) -> String {
        let mut parts: Vec<String> = Vec::new();
        for p in [self.artist.trim(), self.album.trim()] {
            if !p.is_empty() && !parts.iter().any(|x: &String| x.eq_ignore_ascii_case(p)) {
                parts.push(p.to_string());
            }
        }
        parts.join(" · ")
    }
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioReplayProgram {
    pub title: String,
    pub start_sec: i64,
    pub end_sec: i64,
    pub desc: String,
    pub cover_url: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioReplayTrack {
    pub urls: Vec<String>,
    pub duration_sec: i64,
    pub title: String,
    pub subtitle: String,
    pub cover_url: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioLyricLine {
    pub time_ms: i64,
    pub text: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioLyrics {
    pub synced: bool,
    pub lines: Vec<RadioLyricLine>,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioProgram {
    pub start_min: i32,
    pub end_min: i32,
    pub title: String,
    pub presenter: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct RadioSchedule {
    pub station_id: String,
    pub zone_id: String,
    pub day: String,
    pub programs: Vec<RadioProgram>,
    pub fetched_at_ms: i64,
}

/// 直播电台的会话态（当前在播、节目单、回听、歌词、线路）；只驻内存，不落盘。
#[derive(Clone, Debug, Default)]
pub struct RadioLiveState {
    pub station_id: String,
    pub now: Option<RadioNowPlaying>,
    pub now_for: String,
    pub schedule: Option<RadioSchedule>,
    pub schedule_loading: bool,
    pub schedule_error: String,
    pub schedule_for: String,
    pub replay_title: String,
    pub replay: Option<RadioReplayTrack>,
    pub replay_seq: u64,
    pub replay_loading: bool,
    pub lyrics: Vec<RadioLyricLine>,
    pub lyrics_synced: bool,
    pub lyrics_for: String,
    pub lyrics_loading: bool,
    pub loading: bool,
    /// 下一次在播轮询 / 歌词重试的时间（毫秒时间戳）。
    pub next_poll_ms: i64,
    pub poll_for: String,
    /// 手动切线游标（0 表示尚未手动切过）。
    pub route_cursor: usize,
    /// 该台歌词时间补偿（毫秒），起播时从 `Station.lyrics_offset_ms` 带入。
    pub lyrics_offset_ms: i64,
}

pub fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

// ---------- 时区与时间 ----------

fn tz_of(name: &str, fallback: &str) -> jiff::tz::TimeZone {
    let raw = if name.trim().is_empty() {
        fallback
    } else {
        name.trim()
    };
    jiff::tz::TimeZone::get(raw).unwrap_or(jiff::tz::TimeZone::UTC)
}

fn ts_of(ms: i64) -> jiff::Timestamp {
    jiff::Timestamp::from_millisecond(ms).unwrap_or(jiff::Timestamp::UNIX_EPOCH)
}

fn zoned(ms: i64, tz: &jiff::tz::TimeZone) -> jiff::Zoned {
    ts_of(ms).to_zoned(tz.clone())
}

fn day_start_ms(z: &jiff::Zoned, tz: &jiff::tz::TimeZone) -> i64 {
    z.date()
        .to_zoned(tz.clone())
        .map(|d| d.timestamp().as_millisecond())
        .unwrap_or_else(|_| z.timestamp().as_millisecond())
}

fn fmt_date(ms: i64, tz: &jiff::tz::TimeZone, pat: &str) -> String {
    zoned(ms, tz).strftime(pat).to_string()
}

fn epoch_from_civil(y: i64, m: i64, d: i64, hh: i64, mm: i64, ss: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if m > 2 { m - 3 } else { m + 9 };
    let doy = (153 * mp + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    let days = era * 146_097 + doe - 719_468;
    days * 86_400 + hh * 3600 + mm * 60 + ss
}

fn epoch_number(raw: i64) -> Option<i64> {
    if raw <= 0 {
        None
    } else if raw >= 100_000_000_000 {
        Some(raw)
    } else if raw >= 100_000_000 {
        Some(raw * 1000)
    } else {
        None
    }
}

/// 解析 ISO / `YYYY-MM-DD HH:MM[:SS]` / 紧凑 `YYYYMMDDHHMMSS` / 数字时间为毫秒。
fn parse_time_ms(v: &Value, tz: &jiff::tz::TimeZone) -> Option<i64> {
    match v {
        Value::Number(n) => epoch_number(n.as_i64()?),
        Value::String(s) => parse_time_str(s, tz),
        _ => None,
    }
}

fn parse_time_str(raw: &str, tz: &jiff::tz::TimeZone) -> Option<i64> {
    let s = raw.trim().trim_matches('"');
    if s.is_empty() {
        return None;
    }
    if s.chars().all(|c| c.is_ascii_digit()) {
        return s.parse::<i64>().ok().and_then(epoch_number);
    }
    // RFC3339 / ISO 带 Z 或 ±HH:MM 偏移：独立解析，不依赖时区库。
    if s.contains('T') {
        if let Some(ms) = parse_iso_with_offset(s) {
            return Some(ms);
        }
        // 无偏移的 ISO 本地时间：按配置时区取当日偏移。
        let date = s.get(0..10)?;
        let time = s.get(11..)?;
        let (y, mo, d) = parse_date_parts(date)?;
        let (hh, mm, ss) = parse_hms(time)?;
        return local_epoch_ms(y, mo, d, hh, mm, ss, tz);
    }
    // `YYYY-MM-DD HH:MM[:SS]` 或 `YYYY/MM/DD ...`
    let mut it = s.split([' ', 'T']);
    let date = it.next()?;
    let time = it.next();
    let (y, mo, d) = parse_date_parts(date)?;
    let (hh, mm, ss) = time.and_then(parse_hms).unwrap_or((0, 0, 0));
    // 带显式秒但无时区的本地时间
    let _ = ss;
    // 紧凑 14 位
    let _ = (y, mo, d, hh, mm, ss);
    local_epoch_ms(y, mo, d, hh, mm, ss, tz)
}

fn parse_date_parts(raw: &str) -> Option<(i64, i64, i64)> {
    let s = raw.trim();
    let parts: Vec<&str> = s.split(['-', '/']).collect();
    if parts.len() != 3 {
        return None;
    }
    let y = parts[0].parse::<i64>().ok()?;
    let m = parts[1].parse::<i64>().ok()?;
    let d = parts[2].parse::<i64>().ok()?;
    if y < 1900 || !(1..=12).contains(&m) || !(1..=31).contains(&d) {
        return None;
    }
    Some((y, m, d))
}

fn parse_hms(raw: &str) -> Option<(i64, i64, i64)> {
    let s = raw.trim().trim_end_matches('Z');
    // 去掉小数秒
    let s = s.split('.').next().unwrap_or(s);
    let parts: Vec<&str> = s.split(':').collect();
    if parts.is_empty() || parts.len() > 3 {
        return None;
    }
    let hh = parts[0].parse::<i64>().ok()?;
    let mm = parts
        .get(1)
        .and_then(|p| p.parse::<i64>().ok())
        .unwrap_or(0);
    let ss = parts
        .get(2)
        .and_then(|p| p.parse::<i64>().ok())
        .unwrap_or(0);
    if !(0..=48).contains(&hh) || !(0..=59).contains(&mm) || !(0..=60).contains(&ss) {
        return None;
    }
    Some((hh, mm, ss))
}

fn parse_iso_with_offset(s: &str) -> Option<i64> {
    let (date, rest) = s.split_once('T')?;
    let (y, mo, d) = parse_date_parts(date)?;
    let mut tz_part = "";
    let mut time_part = rest;
    if let Some(stripped) = rest.strip_suffix('Z') {
        time_part = stripped;
    } else if let Some(pos) = rest.rfind(['+', '-']) {
        time_part = &rest[..pos];
        tz_part = &rest[pos..];
    }
    let (hh, mm, ss) = parse_hms(time_part)?;
    let mut offset = 0i64;
    if !tz_part.is_empty() {
        let sign = if tz_part.starts_with('-') { -1 } else { 1 };
        let body = tz_part[1..].replace(':', "");
        if body.len() < 4 {
            return None;
        }
        let oh = body[0..2].parse::<i64>().ok()?;
        let om = body[2..4].parse::<i64>().ok()?;
        offset = sign * (oh * 3600 + om * 60);
    }
    Some(epoch_from_civil(y, mo, d, hh, mm, ss) * 1000 - offset * 1000)
}

fn local_epoch_ms(
    y: i64,
    mo: i64,
    d: i64,
    hh: i64,
    mm: i64,
    ss: i64,
    tz: &jiff::tz::TimeZone,
) -> Option<i64> {
    let approx = epoch_from_civil(y, mo, d, hh, mm, ss);
    let offset = tz.to_offset(ts_of(approx * 1000)).seconds() as i64;
    Some((approx - offset) * 1000)
}

fn compact_time(raw: &str, tz: &jiff::tz::TimeZone) -> Option<i64> {
    let s = raw.trim();
    if s.len() != 14 && s.len() != 12 {
        return None;
    }
    if !s.chars().all(|c| c.is_ascii_digit()) {
        return None;
    }
    let y = s[0..4].parse::<i64>().ok()?;
    let mo = s[4..6].parse::<i64>().ok()?;
    let d = s[6..8].parse::<i64>().ok()?;
    let hh = s[8..10].parse::<i64>().ok()?;
    let mm = s[10..12].parse::<i64>().ok()?;
    let ss = if s.len() == 14 {
        s[12..14].parse::<i64>().ok()?
    } else {
        0
    };
    local_epoch_ms(y, mo, d, hh, mm, ss, tz)
}

// ---------- 网络 ----------

fn browser_headers(url: &str) -> Vec<(String, String)> {
    let mut h = vec![(
        "User-Agent".to_string(),
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
            .to_string(),
    )];
    if url.contains("cooltv.top") {
        h.push(("Referer".to_string(), "https://cooltv.top/".to_string()));
        h.push(("Origin".to_string(), "https://cooltv.top".to_string()));
    }
    h
}

fn http_request(
    method: &str,
    url: &str,
    headers: &[(String, String)],
    body: Option<&str>,
) -> Option<String> {
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(std::time::Duration::from_secs(8))
        .timeout(std::time::Duration::from_secs(14))
        .user_agent("MyTranscript-GPUI/0.1")
        .build();
    let mut all: Vec<(String, String)> = browser_headers(url);
    for (k, v) in headers {
        if !k.trim().is_empty()
            && !v.trim().is_empty()
            && !all.iter().any(|(a, _)| a.eq_ignore_ascii_case(k))
        {
            all.push((k.clone(), v.clone()));
        }
    }
    let build = |req: ureq::Request| {
        let mut r = req;
        for (k, v) in &all {
            r = r.set(k, v);
        }
        r
    };
    let resp = if method.eq_ignore_ascii_case("POST") {
        let req = build(agent.post(url));
        match body {
            Some(b) => req.send_string(b),
            None => req.send_string(""),
        }
    } else {
        build(agent.get(url)).call()
    };
    let resp = resp.ok()?;
    let mut text = String::new();
    resp.into_reader()
        .take(4 * 1024 * 1024)
        .read_to_string(&mut text)
        .ok()?;
    Some(text)
}

fn parse_json_lenient(raw: &str) -> Option<Value> {
    let s = raw.trim().trim_start_matches('\u{feff}');
    let start = s.find(['{', '['])?;
    let end = s.rfind(['}', ']'])?;
    if end <= start {
        return None;
    }
    serde_json::from_str(&s[start..=end]).ok()
}

fn resolve_path<'a>(root: &'a Value, path: &str) -> Option<&'a Value> {
    if path.trim().is_empty() {
        return Some(root);
    }
    let mut cur = root;
    for raw in path.split('.') {
        let part = raw.trim();
        if part.is_empty() {
            return None;
        }
        cur = match cur {
            Value::Object(map) => map.get(part)?,
            Value::Array(arr) => arr.get(part.parse::<usize>().ok()?)?,
            _ => return None,
        };
        if cur.is_null() {
            return None;
        }
    }
    Some(cur)
}

fn text_at(item: &Value, path: &str) -> String {
    if path.trim().is_empty() {
        return String::new();
    }
    // XML 扁平映射：item 是单层对象，路径取末段小写键。
    if let Value::Object(map) = item {
        let last = path
            .trim()
            .rsplit('.')
            .next()
            .unwrap_or(path)
            .to_lowercase();
        if let Some(v) = map.get(&last) {
            return scalar_text(v);
        }
    }
    resolve_path(item, path)
        .map(scalar_text)
        .unwrap_or_default()
}

fn value_at<'a>(item: &'a Value, path: &str) -> Option<&'a Value> {
    if path.trim().is_empty() {
        return None;
    }
    resolve_path(item, path)
}

fn scalar_text(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        Value::Number(n) => n.to_string(),
        Value::Bool(b) => b.to_string(),
        _ => String::new(),
    }
}

fn numeric_at(item: &Value, path: &str) -> Option<f64> {
    match value_at(item, path)? {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse::<f64>().ok(),
        _ => None,
    }
}

fn as_list(v: Option<&Value>) -> Vec<&Value> {
    match v {
        None | Some(Value::Null) => Vec::new(),
        Some(Value::Array(arr)) => arr.iter().collect(),
        Some(other) => vec![other],
    }
}

fn collect_by_key<'a>(node: &'a Value, key: &str, out: &mut Vec<&'a Value>) {
    match node {
        Value::Object(map) => {
            if map.get(key).is_some_and(|v| !v.is_null()) {
                out.push(node);
            }
            for (k, v) in map {
                if k != key {
                    collect_by_key(v, key, out);
                }
            }
        }
        Value::Array(arr) => {
            for v in arr {
                collect_by_key(v, key, out);
            }
        }
        _ => {}
    }
}

fn values_equal(a: Option<&Value>, e: Option<&Value>) -> bool {
    match (a, e) {
        (None, None) | (Some(Value::Null), _) | (_, Some(Value::Null)) => {
            matches!((a, e), (None, None))
                || matches!(
                    (a, e),
                    (Some(Value::Null), None)
                        | (None, Some(Value::Null))
                        | (Some(Value::Null), Some(Value::Null))
                )
        }
        (Some(Value::Number(x)), Some(Value::Number(y))) => x.as_f64() == y.as_f64(),
        (Some(x), Some(y)) => scalar_text(x) == scalar_text(y),
        _ => false,
    }
}

fn condition_matches(cond: &Value, target: &Value) -> bool {
    let path = cond
        .get("path")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let actual = if path.is_empty() {
        None
    } else {
        value_at(target, path)
    };
    if let Some(expected) = cond.get("equals") {
        return values_equal(actual, Some(expected));
    }
    if let Some(expected) = cond.get("not_equals") {
        return !values_equal(actual, Some(expected));
    }
    true
}

fn clean_text(raw: &str) -> String {
    static TAGS: OnceLock<regex::Regex> = OnceLock::new();
    let re = TAGS.get_or_init(|| regex::Regex::new(r"(?s)<[^>]+>").unwrap());
    let stripped = re.replace_all(raw, " ");
    decode_entities(&stripped)
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn decode_entities(s: &str) -> String {
    s.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
}

fn replace_tokens(tpl: &str, vars: &HashMap<String, String>, url_encode: bool) -> String {
    let mut out = tpl.to_string();
    for (k, v) in vars {
        let token = if k.starts_with('{') {
            k.clone()
        } else {
            format!("{{{k}}}")
        };
        let val = if url_encode { pct_encode(v) } else { v.clone() };
        out = out.replace(&token, &val);
    }
    out
}

pub fn pct_encode(raw: &str) -> String {
    let mut out = String::new();
    for b in raw.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char)
            }
            b' ' => out.push_str("%20"),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

fn parse_config(raw: &str) -> Option<Value> {
    let v: Value = serde_json::from_str(raw.trim()).ok()?;
    v.is_object().then_some(v)
}

fn headers_from(cfg: &Value) -> Vec<(String, String)> {
    cfg.get("headers")
        .and_then(Value::as_object)
        .map(|m| {
            m.iter()
                .filter_map(|(k, v)| {
                    let val = scalar_text(v);
                    (!k.trim().is_empty() && !val.trim().is_empty()).then_some((k.clone(), val))
                })
                .collect()
        })
        .unwrap_or_default()
}

// ---------- 在播元数据 ----------

pub fn now_playing_interval_secs(raw: &str) -> Option<u64> {
    let cfg = parse_config(raw)?;
    let sec = cfg
        .get("interval")
        .and_then(|v| {
            v.as_u64()
                .or_else(|| v.as_str().and_then(|s| s.parse().ok()))
        })
        .unwrap_or(0);
    (sec > 0).then(|| sec.clamp(15, 60))
}

fn np_vars(cfg: &Value, vars: &HashMap<String, String>, now: i64) -> HashMap<String, String> {
    let tz_name = cfg
        .get("time_zone")
        .and_then(Value::as_str)
        .unwrap_or("UTC");
    let tz = tz_of(tz_name, "UTC");
    let mut out: HashMap<String, String> = HashMap::new();
    for (k, v) in vars {
        let token = if k.starts_with('{') {
            k.clone()
        } else {
            format!("{{{k}}}")
        };
        out.insert(token, v.clone());
    }
    out.insert("{ts}".into(), now.to_string());
    out.insert("{date}".into(), fmt_date(now, &tz, "%Y-%m-%d"));
    let kst = tz_of("Asia/Seoul", "UTC");
    out.insert("{date_kst}".into(), fmt_date(now, &kst, "%Y%m%d"));
    out
}

fn build_np_request(
    cfg: &Value,
    vars: &HashMap<String, String>,
    now: i64,
) -> (String, String, Vec<(String, String)>, Option<String>) {
    let vars = np_vars(cfg, vars, now);
    let method = cfg
        .get("method")
        .and_then(Value::as_str)
        .unwrap_or("GET")
        .trim()
        .to_uppercase();
    let method = if method.is_empty() {
        "GET".to_string()
    } else {
        method
    };
    let url = replace_tokens(
        cfg.get("url").and_then(Value::as_str).unwrap_or("").trim(),
        &vars,
        true,
    );
    let headers = headers_from(cfg);
    let body = cfg
        .get("body")
        .and_then(Value::as_str)
        .filter(|b| !b.trim().is_empty())
        .map(|b| replace_tokens(b, &vars, false));
    (method, url, headers, body)
}

fn np_parse_prepared(
    prepare: &Value,
    raw: &str,
    now: i64,
) -> (HashMap<String, String>, Option<i64>) {
    let mut out = HashMap::new();
    let Some(root) = parse_json_lenient(raw) else {
        return (out, None);
    };
    let list_path = prepare
        .get("list")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let find_key = prepare
        .get("find_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let base = if list_path.is_empty() {
        Some(&root)
    } else {
        resolve_path(&root, list_path)
    };
    let mut found: Vec<&Value> = Vec::new();
    if !find_key.is_empty() {
        collect_by_key(&root, find_key, &mut found);
    }
    let items: Vec<&Value> = if !find_key.is_empty() {
        found
    } else {
        as_list(base)
    };
    let pick = prepare.get("pick");
    let chosen = match pick {
        Some(cond) => items.into_iter().find(|it| condition_matches(cond, it)),
        None => items.into_iter().next(),
    };
    let Some(chosen) = chosen else {
        return (out, None);
    };
    if let Some(ex) = prepare.get("extract").and_then(Value::as_object) {
        for (name, path) in ex {
            let val = text_at(chosen, path.as_str().unwrap_or(""));
            if !val.trim().is_empty() {
                out.insert(name.clone(), val);
            }
        }
    }
    let tz = tz_of(
        prepare
            .get("time_zone")
            .and_then(Value::as_str)
            .unwrap_or(""),
        "UTC",
    );
    let expire = prepare
        .get("expire_at")
        .and_then(Value::as_str)
        .map(|p| text_at(chosen, p))
        .and_then(|t| parse_time_str(&t, &tz));
    let _ = now;
    (out, expire)
}

type PrepareCache = OnceLock<Mutex<HashMap<String, (i64, HashMap<String, String>)>>>;
static PREPARE_CACHE: PrepareCache = OnceLock::new();

/// prepare 阶段请求：用 `prepare` 子对象自己的 url/method/body/headers。
fn prepare_request(
    prepare: &Value,
    now: i64,
) -> (String, String, Vec<(String, String)>, Option<String>) {
    let vars = HashMap::new();
    build_np_request(prepare, &vars, now)
}

fn prepare_vars(station: &Station, cfg: &Value, now: i64) -> HashMap<String, String> {
    let Some(prepare) = cfg.get("prepare").filter(|p| p.is_object()) else {
        return HashMap::new();
    };
    let key = format!("{}|{}", station.id, station.url);
    let cache = PREPARE_CACHE.get_or_init(|| Mutex::new(HashMap::new()));
    if let Ok(guard) = cache.lock()
        && let Some((until, vars)) = guard.get(&key)
        && *until > now
    {
        return vars.clone();
    }
    // prepare 有独立的 url/method/body/headers（如 ajmide 的 POST 节目单），不能拿主请求配置去拼
    let (method, url, headers, body) = prepare_request(prepare, now);
    let parsed = if url.is_empty() {
        (HashMap::new(), None)
    } else {
        match http_request(&method, &url, &headers, body.as_deref()) {
            Some(raw) => np_parse_prepared(prepare, &raw, now),
            None => (HashMap::new(), None),
        }
    };
    let ttl = prepare
        .get("ttl")
        .and_then(Value::as_i64)
        .unwrap_or(300)
        .max(30)
        * 1000;
    let until = parsed.1.unwrap_or(now + ttl).min(now + 30 * 60 * 1000);
    if let Ok(mut guard) = cache.lock() {
        guard.insert(key, (until, parsed.0.clone()));
    }
    parsed.0
}

/// 按 `now_playing_config` 拉取并解析在播曲目；纯解析函数可单测。
pub fn parse_now_playing(
    cfg: &Value,
    raw: &str,
    station_id: &str,
    now: i64,
    source: &str,
    vars: &HashMap<String, String>,
    request_url: &str,
) -> Option<RadioNowPlaying> {
    let tz = tz_of(
        cfg.get("time_zone").and_then(Value::as_str).unwrap_or(""),
        "UTC",
    );
    let format = cfg
        .get("format")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .to_lowercase();
    let root: Value = if format == "xml" {
        let mut map = serde_json::Map::new();
        for (k, v) in parse_xml_flat(raw) {
            map.insert(k, Value::String(v));
        }
        Value::Object(map)
    } else {
        parse_json_lenient(raw)?
    };
    let list_path = cfg.get("list").and_then(Value::as_str).unwrap_or("").trim();
    let find_key = cfg
        .get("find_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let mut found: Vec<&Value> = Vec::new();
    if !find_key.is_empty() {
        collect_by_key(&root, find_key, &mut found);
    }
    let mut items: Vec<&Value> = if !find_key.is_empty() {
        found
    } else if list_path.is_empty() {
        as_list(Some(&root))
    } else {
        as_list(resolve_path(&root, list_path))
    };
    if items.is_empty() {
        return None;
    }
    if let Some(when) = cfg.get("when").filter(|w| w.is_object())
        && let Some(path) = when.get("path").and_then(Value::as_str)
        && !path.is_empty()
        && resolve_path(&root, path).is_some()
    {
        if !condition_matches(when, &root) {
            return None;
        }
    } else if let Some(when) = cfg.get("when").filter(|w| w.is_object()) {
        items.retain(|it| condition_matches(when, it));
        if items.is_empty() {
            return None;
        }
    }
    if let Some(pick) = cfg.get("pick").filter(|p| p.is_object()) {
        let matched = items.into_iter().find(|it| condition_matches(pick, it))?;
        items = vec![matched];
    }
    let expire_after_end_ms = cfg
        .get("expire_after_end")
        .and_then(|v| v.as_i64())
        .map(|s| s.max(0) * 1000);
    let pick_window = cfg
        .get("pick_window")
        .and_then(Value::as_bool)
        .unwrap_or(false);
    let sort_desc_path = cfg
        .get("sort_desc")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let start_offset_path = cfg
        .get("start_offset")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let base_time_var = cfg
        .get("base_time_var")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let base_ms = if base_time_var.is_empty() {
        None
    } else {
        vars.get(base_time_var)
            .or_else(|| vars.get(&format!("{{{base_time_var}}}")))
            .and_then(|s| parse_time_str(s, &tz))
    };
    let mut ordered = items;
    if !sort_desc_path.is_empty() {
        ordered.sort_by(|a, b| {
            numeric_at(b, sort_desc_path)
                .unwrap_or(f64::NEG_INFINITY)
                .partial_cmp(&numeric_at(a, sort_desc_path).unwrap_or(f64::NEG_INFINITY))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
    }
    let chosen = if !start_offset_path.is_empty() && base_ms.is_some() {
        let base = base_ms.unwrap_or(0);
        ordered.into_iter().find(|it| {
            let Some(off) = numeric_at(it, start_offset_path) else {
                return false;
            };
            let off_ms = if off >= 1_000_000_000.0 {
                off as i64
            } else {
                (off * 1000.0) as i64
            };
            base + off_ms <= now
        })
    } else if pick_window {
        pick_window_item(cfg, &ordered, now, &tz)
    } else {
        ordered.into_iter().next()
    };
    let chosen = chosen?;
    let title_path = cfg
        .get("title")
        .and_then(Value::as_str)
        .unwrap_or("title")
        .trim();
    let artist_path = cfg
        .get("artist")
        .and_then(Value::as_str)
        .unwrap_or("artist")
        .trim();
    let title: String = clean_text(&text_at(chosen, title_path))
        .chars()
        .take(160)
        .collect();
    if title.trim().is_empty() {
        return None;
    }
    let artist: String = clean_text(&text_at(chosen, artist_path))
        .chars()
        .take(120)
        .collect();
    if let Some(grace) = expire_after_end_ms {
        let started = started_at_ms(cfg, chosen, &tz);
        let ends = ends_at_ms(cfg, chosen, started, &tz);
        if ends.is_some_and(|e| now > e + grace) {
            return None;
        }
    }
    let cover = extract_artwork(cfg, chosen, request_url);
    Some(RadioNowPlaying {
        station_id: station_id.to_string(),
        title,
        artist,
        album: String::new(),
        cover_url: cover,
        source: if source.trim().is_empty() {
            "电台实时元数据".to_string()
        } else {
            source.to_string()
        },
        fetched_at_ms: now,
    })
}

fn started_at_ms(cfg: &Value, item: &Value, tz: &jiff::tz::TimeZone) -> Option<i64> {
    let path = cfg
        .get("started_at")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let path = if path.is_empty() { "timestamp" } else { path };
    value_at(item, path).and_then(|v| parse_time_ms(v, tz))
}

fn ends_at_ms(
    cfg: &Value,
    item: &Value,
    started_ms: Option<i64>,
    tz: &jiff::tz::TimeZone,
) -> Option<i64> {
    let ends_path = cfg
        .get("ends_at")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    if !ends_path.is_empty()
        && let Some(v) = value_at(item, ends_path)
        && let Some(ms) = parse_time_ms(v, tz)
    {
        return Some(ms);
    }
    let duration_path = cfg
        .get("duration")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    if !duration_path.is_empty()
        && let Some(dur) = numeric_at(item, duration_path)
        && dur > 0.0
    {
        let dur_ms = if dur >= 100_000.0 {
            dur as i64
        } else {
            (dur * 1000.0) as i64
        };
        if let Some(s) = started_ms {
            return Some(s + dur_ms);
        }
    }
    None
}

fn pick_window_item<'a>(
    cfg: &Value,
    items: &[&'a Value],
    now: i64,
    tz: &jiff::tz::TimeZone,
) -> Option<&'a Value> {
    let mut with_time: Vec<(&'a Value, i64, i64)> = Vec::new();
    for it in items {
        let Some(started) = started_at_ms(cfg, it, tz) else {
            continue;
        };
        let ends = ends_at_ms(cfg, it, Some(started), tz).unwrap_or(i64::MAX);
        with_time.push((it, started, ends));
    }
    if with_time.is_empty() {
        return items.first().copied();
    }
    let expire = cfg
        .get("expire_after_end")
        .and_then(|v| v.as_i64())
        .unwrap_or(0)
        .max(0)
        * 1000;
    let active = with_time
        .iter()
        .filter(|(_, s, e)| *s <= now && now <= *e + expire)
        .max_by_key(|(_, s, _)| *s);
    if let Some((it, _, _)) = active {
        return Some(*it);
    }
    let relaxed = with_time
        .iter()
        .filter(|(_, s, e)| *s <= now && now <= *e + expire.max(60_000))
        .max_by_key(|(_, s, _)| *s);
    relaxed
        .or_else(|| {
            with_time
                .iter()
                .filter(|(_, s, _)| *s <= now)
                .max_by_key(|(_, s, _)| *s)
        })
        .map(|(it, _, _)| *it)
}

fn extract_artwork(cfg: &Value, item: &Value, request_url: &str) -> String {
    let Some(art) = cfg.get("artwork").filter(|a| !a.is_null()) else {
        return String::new();
    };
    let mut raw = match art {
        Value::String(p) => text_at(item, p.trim()),
        Value::Object(obj) => extract_artwork_object(obj, item),
        _ => String::new(),
    }
    .trim()
    .to_string();
    if raw.is_empty() {
        return String::new();
    }
    if raw.starts_with("//") {
        raw = format!("https:{raw}");
    }
    if raw.starts_with('/')
        && let Some(host) = request_url
            .split("://")
            .nth(1)
            .and_then(|r| r.split('/').next())
        && let Some(scheme) = request_url.split("://").next()
    {
        raw = format!("{scheme}://{host}{raw}");
    }
    raw = raw.replace(' ', "%20");
    if raw.starts_with("https://") {
        raw
    } else {
        String::new()
    }
}

fn extract_artwork_object(obj: &serde_json::Map<String, Value>, item: &Value) -> String {
    let path = obj.get("path").and_then(Value::as_str).unwrap_or("").trim();
    let mut url = if path.is_empty() {
        String::new()
    } else {
        text_at(item, path).trim().to_string()
    };
    if url.is_empty() {
        return String::new();
    }
    if let Some(arr) = obj.get("ignore").and_then(Value::as_array) {
        for token in arr.iter().filter_map(Value::as_str) {
            let token = token.trim();
            if !token.is_empty() && url.contains(token) {
                return String::new();
            }
        }
    }
    if let Some(rr) = obj.get("regex_replace") {
        let pattern = rr.get("pattern").and_then(Value::as_str).unwrap_or("");
        let replacement = rr.get("replacement").and_then(Value::as_str).unwrap_or("");
        if !pattern.is_empty()
            && let Ok(re) = regex::Regex::new(pattern)
        {
            url = re
                .replace_all(&url, |caps: &regex::Captures| {
                    expand_replacement(caps, replacement)
                })
                .to_string();
        }
    }
    if let Some(rep) = obj.get("replace").and_then(Value::as_object) {
        for (k, v) in rep {
            if !k.is_empty() {
                url = url.replace(k.as_str(), scalar_text(v).as_str());
            }
        }
    }
    if let Some(size) = obj.get("iheart_size").and_then(Value::as_i64)
        && size > 0
    {
        let re = regex::Regex::new(r"([?&](?:width|w)=)\d+").unwrap();
        if re.is_match(&url) {
            url = re
                .replace(&url, format!("${{1}}{size}").as_str())
                .to_string();
        } else if url.contains('?') {
            url = format!("{url}&width={size}");
        } else {
            url = format!("{url}?width={size}");
        }
    }
    if obj
        .get("upgrade_https")
        .and_then(Value::as_bool)
        .unwrap_or(false)
        && let Some(rest) = url.strip_prefix("http://")
    {
        url = format!("https://{rest}");
    }
    url
}

fn expand_replacement(caps: &regex::Captures, replacement: &str) -> String {
    let mut out = String::new();
    let chars: Vec<char> = replacement.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        if chars[i] == '$' && i + 1 < chars.len() && chars[i + 1].is_ascii_digit() {
            let mut j = i + 1;
            while j < chars.len() && chars[j].is_ascii_digit() {
                j += 1;
            }
            let digits: String = chars[i + 1..j].iter().collect();
            let num: usize = digits.parse().unwrap_or(0);
            if (1..caps.len()).contains(&num) {
                out.push_str(caps.get(num).map(|m| m.as_str()).unwrap_or(""));
                out.extend(&chars[i + 1 + digits.len()..j]);
            } else {
                out.extend(&chars[i..j]);
            }
            i = j;
        } else {
            out.push(chars[i]);
            i += 1;
        }
    }
    out
}

fn parse_xml_flat(raw: &str) -> HashMap<String, String> {
    static XML: OnceLock<regex::Regex> = OnceLock::new();
    let re = XML.get_or_init(|| {
        regex::Regex::new(r"(?is)<([A-Za-z_][\w:.-]*)(?:\s[^>]*)?>([^<]*)</([A-Za-z_][\w:.-]*)>")
            .unwrap()
    });
    let mut out = HashMap::new();
    for caps in re.captures_iter(raw) {
        if !caps[1].eq_ignore_ascii_case(&caps[3]) {
            continue;
        }
        let key = caps[1].to_lowercase();
        let val = clean_text(&decode_entities(&caps[2]));
        if !val.is_empty() {
            out.insert(key, val);
        }
    }
    out
}

/// 拉取电台当前在播曲目（声明式配置 + prepare 缓存）。
pub fn fetch_now_playing(station: &Station) -> Option<RadioNowPlaying> {
    let cfg = parse_config(&station.now_playing_config)?;
    let now = now_ms();
    let vars = prepare_vars(station, &cfg, now);
    let (method, url, headers, body) = build_np_request(&cfg, &vars, now);
    if url.is_empty() {
        return None;
    }
    let raw = http_request(&method, &url, &headers, body.as_deref())?;
    parse_now_playing(&cfg, &raw, &station.id, now, "电台实时元数据", &vars, &url)
}

// ---------- 回听 ----------

fn java_hash(s: &str) -> i32 {
    let mut h: i32 = 0;
    for u in s.encode_utf16() {
        h = h.wrapping_mul(31).wrapping_add(u as i32);
    }
    h
}

pub fn sid_of(station: &Station) -> String {
    let id = station.id.trim();
    let Some(bare) = id.strip_prefix("cooltv:") else {
        return id.to_string();
    };
    let suffix = format!("_{:x}", java_hash(&station.url) as u32);
    bare.strip_suffix(&suffix).unwrap_or(bare).to_string()
}

pub fn replay_url(station: &Station, start_sec: i64, end_sec: i64) -> Option<String> {
    let raw = station.replay_api.trim();
    if raw.is_empty() {
        return None;
    }
    let base = if raw.starts_with("http://") || raw.starts_with("https://") {
        raw.to_string()
    } else if raw.starts_with('/') {
        format!("https://cooltv.top{raw}")
    } else {
        format!("https://cooltv.top/{raw}")
    };
    let sid = pct_encode(&sid_of(station));
    let sep = if base.contains('?') { '&' } else { '?' };
    Some(format!("{base}{sep}sid={sid}&s={start_sec}&e={end_sec}"))
}

pub fn replay_day_url(station: &Station, day: &str) -> Option<String> {
    let raw = station.replay_api.trim();
    if raw.is_empty() {
        return None;
    }
    let base = if raw.starts_with("http://") || raw.starts_with("https://") {
        raw.to_string()
    } else if raw.starts_with('/') {
        format!("https://cooltv.top{raw}")
    } else {
        format!("https://cooltv.top/{raw}")
    };
    let prefix = base.trim_end_matches('/');
    Some(format!(
        "{prefix}/day?sid={}&d={day}",
        pct_encode(&sid_of(station))
    ))
}

pub fn parse_replay_track(raw: &str) -> Option<RadioReplayTrack> {
    let root = parse_json_lenient(raw)?;
    if !root.get("ok").and_then(Value::as_bool).unwrap_or(false) {
        return None;
    }
    let mut urls: Vec<String> = Vec::new();
    if let Some(arr) = root.get("urls").and_then(Value::as_array) {
        for v in arr {
            let u = v.as_str().unwrap_or("").trim();
            if u.starts_with("http://") || u.starts_with("https://") {
                urls.push(u.to_string());
            }
        }
    } else {
        for u in root
            .get("url")
            .and_then(Value::as_str)
            .unwrap_or("")
            .split(',')
        {
            let u = u.trim();
            if u.starts_with("http://") || u.starts_with("https://") {
                urls.push(u.to_string());
            }
        }
    }
    if urls.is_empty() {
        return None;
    }
    urls.dedup();
    Some(RadioReplayTrack {
        urls,
        duration_sec: root.get("dur").and_then(Value::as_i64).unwrap_or(0).max(0),
        title: root
            .get("title")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string(),
        subtitle: root
            .get("subtitle")
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string(),
        cover_url: String::new(),
    })
}

pub fn parse_replay_day_rows(raw: &str, tz: &jiff::tz::TimeZone) -> Vec<RadioReplayProgram> {
    let Some(root) = parse_json_lenient(raw) else {
        return Vec::new();
    };
    if !root.get("ok").and_then(Value::as_bool).unwrap_or(true) {
        return Vec::new();
    }
    let Some(rows) = root.get("rows").and_then(Value::as_array) else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for row in rows {
        let Some(arr) = row.as_array() else {
            continue;
        };
        let Some(start) = arr
            .first()
            .and_then(|v| parse_time_ms(v, tz))
            .map(|ms| ms / 1000)
        else {
            continue;
        };
        let Some(end) = arr
            .get(1)
            .and_then(|v| parse_time_ms(v, tz))
            .map(|ms| ms / 1000)
        else {
            continue;
        };
        if end <= start {
            continue;
        }
        let title = arr
            .get(2)
            .and_then(Value::as_str)
            .unwrap_or("")
            .trim()
            .to_string();
        let cover = arr
            .get(3)
            .and_then(Value::as_str)
            .filter(|s| !s.trim().is_empty())
            .or_else(|| arr.get(4).and_then(Value::as_str))
            .unwrap_or("")
            .trim()
            .to_string();
        out.push(RadioReplayProgram {
            title: if title.is_empty() {
                "未知节目".to_string()
            } else {
                title
            },
            start_sec: start,
            end_sec: end,
            desc: arr
                .get(5)
                .and_then(Value::as_str)
                .unwrap_or("")
                .trim()
                .to_string(),
            cover_url: if cover.starts_with("https://") {
                cover
            } else {
                String::new()
            },
        });
    }
    out.sort_by_key(|p| p.start_sec);
    out
}

pub fn fetch_replay(station: &Station, program: &RadioReplayProgram) -> Option<RadioReplayTrack> {
    let url = replay_url(station, program.start_sec, program.end_sec)?;
    let raw = http_request("GET", &url, &[], None)?;
    let mut track = parse_replay_track(&raw)?;
    track.title = program.title.clone();
    track.cover_url = program.cover_url.clone();
    Some(track)
}

// ---------- 歌词 ----------

pub fn lyrics_search_url(artist: &str, title: &str) -> Option<String> {
    let t = title.trim();
    if t.is_empty() {
        return None;
    }
    let a = artist.trim();
    let mut url = format!("https://lrclib.net/api/search?track_name={}", pct_encode(t));
    if !a.is_empty() {
        let cleaned = a
            .split(" · ")
            .next()
            .unwrap_or(a)
            .split(" - ")
            .next()
            .unwrap_or(a)
            .trim();
        url.push_str(&format!("&artist_name={}", pct_encode(cleaned)));
        url.push_str(&format!("&q={}", pct_encode(&format!("{a} {t}"))));
    } else {
        url.push_str(&format!("&q={}", pct_encode(t)));
    }
    Some(url)
}

pub fn parse_lrc(lrc: &str) -> Vec<RadioLyricLine> {
    static TIME: OnceLock<regex::Regex> = OnceLock::new();
    static OFFSET: OnceLock<regex::Regex> = OnceLock::new();
    let time_re = TIME
        .get_or_init(|| regex::Regex::new(r"\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]").unwrap());
    let offset_re = OFFSET.get_or_init(|| regex::Regex::new(r"\[offset:([+-]?\d+)]").unwrap());
    let offset_ms: i64 = offset_re
        .captures(lrc)
        .and_then(|c| c.get(1))
        .and_then(|m| m.as_str().parse::<i64>().ok())
        .unwrap_or(0);
    let mut out = Vec::new();
    for raw_line in lrc.lines() {
        let line = raw_line.trim();
        if line.is_empty() {
            continue;
        }
        let mut any = false;
        for caps in time_re.captures_iter(line) {
            any = true;
            let min: i64 = caps[1].parse().unwrap_or(0);
            let sec: i64 = caps[2].parse().unwrap_or(0);
            let frac_raw = caps.get(3).map(|m| m.as_str()).unwrap_or("");
            let frac: i64 = match frac_raw.len() {
                0 => 0,
                1 => frac_raw.parse::<i64>().unwrap_or(0) * 100,
                2 => frac_raw.parse::<i64>().unwrap_or(0) * 10,
                _ => frac_raw[..3].parse::<i64>().unwrap_or(0),
            };
            let ms = (min * 60_000 + sec * 1000 + frac - offset_ms).max(0);
            let text = time_re.replace_all(line, "").trim().to_string();
            if !text.is_empty() {
                out.push(RadioLyricLine { time_ms: ms, text });
            }
        }
        let _ = any;
    }
    out.sort_by_key(|l| l.time_ms);
    out
}

pub fn parse_lrclib(raw: &str) -> Option<RadioLyrics> {
    let arr: Vec<Value> = serde_json::from_str(raw.trim()).ok()?;
    let mut fallback: Option<RadioLyrics> = None;
    for item in &arr {
        if let Some(synced) = item
            .get("syncedLyrics")
            .and_then(Value::as_str)
            .map(str::trim)
            && !synced.is_empty()
        {
            let lines = parse_lrc(synced);
            if lines.len() >= 2 {
                return Some(RadioLyrics {
                    synced: true,
                    lines,
                });
            }
        }
        if fallback.is_none()
            && let Some(plain) = item
                .get("plainLyrics")
                .and_then(Value::as_str)
                .map(str::trim)
            && !plain.is_empty()
        {
            let lines: Vec<RadioLyricLine> = plain
                .lines()
                .map(str::trim)
                .filter(|l| !l.is_empty())
                .map(|l| RadioLyricLine {
                    time_ms: 0,
                    text: l.to_string(),
                })
                .collect();
            if !lines.is_empty() {
                fallback = Some(RadioLyrics {
                    synced: false,
                    lines,
                });
            }
        }
    }
    fallback
}

pub fn active_lyric_index(lines: &[RadioLyricLine], position_ms: i64) -> Option<usize> {
    if lines.is_empty() {
        return None;
    }
    let mut lo = 0usize;
    let mut hi = lines.len();
    while lo < hi {
        let mid = (lo + hi) / 2;
        if lines[mid].time_ms <= position_ms {
            lo = mid + 1;
        } else {
            hi = mid;
        }
    }
    lo.checked_sub(1)
}

pub fn fetch_lyrics(artist: &str, title: &str) -> Option<RadioLyrics> {
    let url = lyrics_search_url(artist, title)?;
    let headers = vec![
        (
            "User-Agent".to_string(),
            "MyTranscript-Desktop/0.1 (radio lyrics client)".to_string(),
        ),
        ("Accept".to_string(), "application/json".to_string()),
    ];
    let raw = http_request("GET", &url, &headers, None)?;
    parse_lrclib(&raw)
}

// ---------- 通用 EPG（声明式 podlove / BBC / 广播厂商模板） ----------

/// 节目单某天（`YYYY-MM-DD`）在本地时区的 0 点 Unix 秒。
pub fn day_start_secs(day: &str) -> Option<i64> {
    let (y, mo, d) = parse_date_parts(day)?;
    let tz = jiff::tz::TimeZone::system();
    Some(local_epoch_ms(y, mo, d, 0, 0, 0, &tz)? / 1000)
}

/// 当前在指定时区里的「当天分钟数」（0..1440）；时区无效时退回本地时区。
pub fn minutes_now_in(zone_id: &str, now: i64) -> i32 {
    let tz = if zone_id.trim().is_empty() {
        jiff::tz::TimeZone::system()
    } else {
        jiff::tz::TimeZone::get(zone_id.trim()).unwrap_or_else(|_| jiff::tz::TimeZone::system())
    };
    let offset = tz.to_offset(ts_of(now)).seconds() as i64;
    ((now / 1000 + offset).rem_euclid(86_400) / 60) as i32
}

pub fn epg_zone_id(raw: &str) -> Option<String> {
    let cfg = parse_config(raw)?;
    if cfg
        .get("url")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .is_empty()
    {
        return None;
    }
    Some(
        cfg.get("time_zone")
            .and_then(Value::as_str)
            .unwrap_or("Asia/Shanghai")
            .trim()
            .to_string(),
    )
}

fn build_epg_request(
    cfg: &Value,
    now: i64,
) -> (String, String, Vec<(String, String)>, Option<String>) {
    let tz_name = cfg
        .get("time_zone")
        .and_then(Value::as_str)
        .unwrap_or("Asia/Shanghai");
    let tz = tz_of(tz_name, "Asia/Shanghai");
    let now_z = zoned(now, &tz);
    let date = now_z.strftime("%Y-%m-%d").to_string();
    let next_date = now_z
        .date()
        .tomorrow()
        .map(|d| d.strftime("%Y-%m-%d").to_string())
        .unwrap_or_else(|_| date.clone());
    let ymd = now_z.strftime("%Y%m%d").to_string();
    let year = now_z.strftime("%Y").to_string();
    let month = now_z.strftime("%m").to_string();
    let day = now_z.strftime("%d").to_string();
    let wd = now_z.date().weekday();
    let weekday_num = wd.to_monday_one_offset().to_string();
    let weekday2 = match wd.to_monday_one_offset() {
        1 => "MONDAY",
        2 => "TUESDAY",
        3 => "WEDNESDAY",
        4 => "THURSDAY",
        5 => "FRIDAY",
        6 => "SATURDAY",
        _ => "SUNDAY",
    };
    let day_start = day_start_ms(&now_z, &tz);
    let day_end = day_start + 86_400_000;
    let mut vars = HashMap::new();
    vars.insert("{date}".into(), date);
    vars.insert("{next_date}".into(), next_date);
    vars.insert("{date_ymd}".into(), ymd);
    vars.insert("{year}".into(), year);
    vars.insert("{month}".into(), month);
    vars.insert("{day}".into(), day);
    vars.insert("{weekday_num}".into(), weekday_num);
    vars.insert("{weekday2}".into(), weekday2.to_string());
    vars.insert("{day_start_ms}".into(), day_start.to_string());
    vars.insert("{day_end_ms}".into(), day_end.to_string());
    vars.insert("{ts}".into(), now.to_string());
    let method = cfg
        .get("method")
        .and_then(Value::as_str)
        .unwrap_or("GET")
        .trim()
        .to_uppercase();
    let method = if method.is_empty() {
        "GET".to_string()
    } else {
        method
    };
    let url = replace_tokens(
        cfg.get("url").and_then(Value::as_str).unwrap_or("").trim(),
        &vars,
        true,
    );
    let headers = headers_from(cfg);
    let body = cfg
        .get("body")
        .and_then(Value::as_str)
        .filter(|b| !b.trim().is_empty())
        .map(|b| replace_tokens(b, &vars, false));
    (method, url, headers, body)
}

struct EpgItem {
    obj: Option<Value>,
    xml: Option<serde_json::Map<String, Value>>,
    parent_date: Option<String>,
}

impl EpgItem {
    fn value(&self, path: &str) -> Option<Value> {
        if path.trim().is_empty() {
            return None;
        }
        if let Some(o) = &self.obj {
            return value_at(o, path).cloned();
        }
        if let Some(x) = &self.xml {
            let last = path
                .trim()
                .rsplit('.')
                .next()
                .unwrap_or(path)
                .to_lowercase();
            return x.get(&last).cloned();
        }
        None
    }
    fn text(&self, path: &str) -> String {
        self.value(path)
            .map(|v| scalar_text(&v))
            .unwrap_or_default()
    }
}

fn epg_object_list(v: Option<&Value>) -> Vec<&Value> {
    match v {
        Some(Value::Array(arr)) => arr.iter().collect(),
        Some(Value::Object(_)) => v.into_iter().collect(),
        _ => Vec::new(),
    }
}

fn parse_epg_items(cfg: &Value, root: &Value, weekday_num: i32) -> Vec<EpgItem> {
    let list_path = cfg
        .get("list")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .replace("{weekday_num}", &weekday_num.to_string());
    let nested = cfg
        .get("nested_list")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let find_key = cfg
        .get("find_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let parent_date_path = cfg
        .get("parent_date")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let filter_key = cfg
        .get("filter_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let filter_value = cfg
        .get("filter_value")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let mut out = Vec::new();
    if !find_key.is_empty() && list_path.is_empty() && nested.is_empty() {
        let mut found = Vec::new();
        collect_by_key(root, find_key, &mut found);
        for o in found {
            if !filter_key.is_empty() && !filter_value.is_empty() {
                let actual = text_at(o, filter_key);
                if !actual.is_empty() && actual != filter_value {
                    continue;
                }
            }
            out.push(EpgItem {
                obj: Some(o.clone()),
                xml: None,
                parent_date: None,
            });
        }
        return out;
    }
    let base = if list_path.is_empty() {
        Some(root)
    } else {
        resolve_path(root, &list_path)
    };
    let parents = epg_object_list(base);
    if !nested.is_empty() {
        for parent in parents {
            if !filter_key.is_empty() && !filter_value.is_empty() {
                let actual = text_at(parent, filter_key);
                if !actual.is_empty() && actual != filter_value {
                    continue;
                }
            }
            let parent_date = (!parent_date_path.is_empty())
                .then(|| text_at(parent, parent_date_path))
                .filter(|s| !s.is_empty());
            for child in epg_object_list(resolve_path(parent, nested)) {
                out.push(EpgItem {
                    obj: Some(child.clone()),
                    xml: None,
                    parent_date: parent_date.clone(),
                });
            }
        }
    } else {
        for o in parents {
            out.push(EpgItem {
                obj: Some(o.clone()),
                xml: None,
                parent_date: None,
            });
        }
    }
    out
}

fn normalize_date(raw: &str) -> Option<String> {
    let s = raw.trim();
    if s.len() < 8 {
        return None;
    }
    let digits: String = s.chars().filter(|c| c.is_ascii_digit()).take(8).collect();
    if digits.len() < 8 {
        return None;
    }
    let y = digits[0..4].parse::<i32>().ok()?;
    let m = digits[4..6].parse::<i32>().ok()?;
    let d = digits[6..8].parse::<i32>().ok()?;
    if !(1900..=2200).contains(&y) || !(1..=12).contains(&m) || !(1..=31).contains(&d) {
        return None;
    }
    Some(format!("{y:04}-{m:02}-{d:02}"))
}

fn epg_parse_time_value(
    v: &Value,
    tz: &jiff::tz::TimeZone,
    target_date: &str,
) -> Option<(Option<i64>, Option<i32>)> {
    match v {
        Value::Number(n) => epoch_number(n.as_i64()?).map(|ms| (Some(ms), None)),
        Value::String(s) => {
            let raw = s.trim();
            if raw.is_empty() {
                return None;
            }
            if raw.chars().all(|c| c.is_ascii_digit()) {
                if let Some(ms) = compact_time(raw, tz) {
                    return Some((Some(ms), None));
                }
                if let Some(ms) = epoch_number(raw.parse::<i64>().ok()?) {
                    return Some((Some(ms), None));
                }
            }
            if let Some(ms) = parse_time_str(raw, tz) {
                return Some((Some(ms), None));
            }
            // 纯时间 `HH:MM` / `8:30 PM`
            if let Some(min) = parse_clock_minutes(raw) {
                return Some((None, Some(min)));
            }
            // 带日期和时间的字符串
            if let Some(pos) = raw.find(|c: char| c.is_ascii_digit()) {
                let rest = &raw[pos..];
                if let Some(ms) = parse_time_str(&rest.replacen(' ', "T", 1), tz) {
                    return Some((Some(ms), None));
                }
            }
            let _ = target_date;
            None
        }
        _ => None,
    }
}

#[allow(clippy::question_mark)]
fn parse_clock_minutes(raw: &str) -> Option<i32> {
    static CLOCK: OnceLock<regex::Regex> = OnceLock::new();
    static MER: OnceLock<regex::Regex> = OnceLock::new();
    let s = raw.trim().to_lowercase();
    let clock = CLOCK.get_or_init(|| {
        regex::Regex::new(r"(?i)^(\d{1,2}):(\d{2})(?::\d{2})?(?:\s*([ap])\.?m\.?)?$").unwrap()
    });
    let mer =
        MER.get_or_init(|| regex::Regex::new(r"(?i)^(\d{1,2})(?::(\d{2}))?\s*([ap])m$").unwrap());
    let (h, m, mer) = if let Some(c) = clock.captures(&s) {
        (
            c[1].parse::<i32>().ok()?,
            c[2].parse::<i32>().ok()?,
            c.get(3).map(|m| m.as_str().to_string()),
        )
    } else if let Some(c) = mer.captures(&s) {
        (
            c[1].parse::<i32>().ok()?,
            c.get(2)
                .and_then(|m| m.as_str().parse::<i32>().ok())
                .unwrap_or(0),
            c.get(3).map(|m| m.as_str().to_string()),
        )
    } else {
        return None;
    };
    let mut hh = h;
    if let Some(ap) = mer {
        if ap == "p" && hh < 12 {
            hh += 12;
        } else if ap == "a" && hh == 12 {
            hh = 0;
        }
    }
    Some(hh * 60 + m)
}

fn parse_slot_range(slot: &str) -> Option<(i32, i32)> {
    let parts: Vec<&str> = slot.split(['-', '–', '—', '~']).collect();
    if parts.len() != 2 {
        return None;
    }
    Some((
        parse_clock_minutes(parts[0])?,
        parse_clock_minutes(parts[1])?,
    ))
}

fn minutes_from_abs(abs_ms: i64, tz: &jiff::tz::TimeZone, target_date: &str) -> Option<i32> {
    let z = zoned(abs_ms, tz);
    let date = z.strftime("%Y-%m-%d").to_string();
    if date != target_date {
        if date.as_str() < target_date {
            return Some(-1);
        }
        return Some(1441);
    }
    let hh = z.hour() as i32;
    let mm = z.minute() as i32;
    Some(hh * 60 + mm)
}

/// 解析声明式 EPG 响应。支持 JSON 字段路径、嵌套列表、find_key、weekday_key、filter 与时间/时段。
pub fn parse_epg(raw_cfg: &str, raw: &str, now: i64, station_id: &str) -> Option<RadioSchedule> {
    let cfg = parse_config(raw_cfg)?;
    if cfg
        .get("url")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .is_empty()
    {
        return None;
    }
    let tz_name = cfg
        .get("time_zone")
        .and_then(Value::as_str)
        .unwrap_or("Asia/Shanghai");
    let tz = tz_of(tz_name, "Asia/Shanghai");
    let target_date = fmt_date(now, &tz, "%Y-%m-%d");
    let now_z = zoned(now, &tz);
    let weekday_num = now_z.date().weekday().to_monday_one_offset() as i32;
    let format = cfg
        .get("format")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim()
        .to_lowercase();
    let items: Vec<EpgItem> = if format == "xml" {
        let mut map = serde_json::Map::new();
        for (k, v) in parse_xml_flat(raw) {
            map.insert(k, Value::String(v));
        }
        // 重复标签丢进数组，保留逐条节目
        let mut items = Vec::new();
        let mut by_key: HashMap<String, Vec<Value>> = HashMap::new();
        for (k, v) in map {
            by_key.entry(k).or_default().push(v);
        }
        let max_len = by_key.values().map(Vec::len).max().unwrap_or(0);
        for i in 0..max_len {
            let mut obj = serde_json::Map::new();
            for (k, vals) in &by_key {
                if let Some(v) = vals.get(i) {
                    obj.insert(k.clone(), v.clone());
                }
            }
            items.push(EpgItem {
                obj: None,
                xml: Some(obj),
                parent_date: None,
            });
        }
        items
    } else {
        let root = parse_json_lenient(raw)?;
        parse_epg_items(&cfg, &root, weekday_num)
    };
    let date_path = cfg
        .get("date_path")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let weekday_key = cfg
        .get("weekday_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let filter_key = cfg
        .get("filter_key")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let filter_value = cfg
        .get("filter_value")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let title_path = cfg
        .get("title")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let subtitle_path = cfg
        .get("subtitle")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let start_path = cfg
        .get("start")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let stop_path = cfg.get("stop").and_then(Value::as_str).unwrap_or("").trim();
    let slot_path = cfg
        .get("time_slot")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let duration_path = cfg
        .get("duration")
        .and_then(Value::as_str)
        .unwrap_or("")
        .trim();
    let duration_unit = cfg
        .get("duration_unit")
        .and_then(Value::as_i64)
        .unwrap_or(0);
    let korean = ["", "월", "화", "수", "목", "금", "토", "일"];
    let mut drafts: Vec<RadioProgram> = Vec::new();
    for item in &items {
        if !filter_key.is_empty() && !filter_value.is_empty() {
            let actual = item.text(filter_key);
            if !actual.is_empty() && actual != filter_value {
                continue;
            }
        }
        if !weekday_key.is_empty() {
            let days = item.text(weekday_key);
            let ch = korean.get(weekday_num as usize).copied().unwrap_or("");
            if !days.is_empty() && !ch.is_empty() && !days.contains(ch) {
                continue;
            }
        }
        if !date_path.is_empty() {
            let raw_date = item.text(date_path);
            let raw_date = if raw_date.is_empty() {
                item.parent_date.clone().unwrap_or_default()
            } else {
                raw_date
            };
            if let Some(norm) = normalize_date(&raw_date)
                && norm != target_date
            {
                continue;
            }
        } else if let Some(pd) = &item.parent_date
            && let Some(norm) = normalize_date(pd)
            && norm != target_date
        {
            continue;
        }
        let title_raw = item.text(title_path);
        let title_raw = if title_raw.is_empty() {
            item.text("title")
        } else {
            title_raw
        };
        let title: String = clean_text(&title_raw).chars().take(100).collect();
        if title.trim().is_empty() {
            continue;
        }
        let presenter: String = clean_text(&item.text(subtitle_path))
            .chars()
            .take(80)
            .collect();
        let start_parsed = if !start_path.is_empty() {
            item.value(start_path)
                .and_then(|v| epg_parse_time_value(&v, &tz, &target_date))
        } else {
            None
        };
        let stop_parsed = if !stop_path.is_empty() {
            item.value(stop_path)
                .and_then(|v| epg_parse_time_value(&v, &tz, &target_date))
        } else {
            None
        };
        let duration_min = if !duration_path.is_empty() {
            let raw_d = item
                .text(duration_path)
                .parse::<f64>()
                .ok()
                .filter(|d| *d > 0.0);
            raw_d.map(|d| {
                let secs = if duration_unit > 0 {
                    d * duration_unit as f64
                } else {
                    d
                };
                ((secs / 60.0) + 1e-9).floor().max(1.0) as i32
            })
        } else {
            None
        };
        let mut start_min: Option<i32> = None;
        let mut end_min: Option<i32> = None;
        let mut missing_end = false;
        if let Some((s_abs, s_min)) = &start_parsed {
            let s_abs = *s_abs;
            let s_clock = *s_min;
            let stop_abs = stop_parsed.as_ref().and_then(|(a, _)| *a);
            let e_clock_opt = stop_parsed.as_ref().and_then(|(_, m)| *m);
            if s_abs.is_some() || stop_abs.is_some() {
                let s_abs = s_abs.or(stop_abs);
                let sm = s_abs.and_then(|a| minutes_from_abs(a, &tz, &target_date));
                let em = stop_abs
                    .and_then(|a| minutes_from_abs(a, &tz, &target_date))
                    .or_else(|| {
                        if let (Some(s), Some(d)) = (sm, duration_min) {
                            Some(s + d)
                        } else {
                            None
                        }
                    });
                if let (Some(s), Some(e)) = (sm, em) {
                    if e > 0 && s < 1440 {
                        let cs = s.max(0);
                        let ce = e.min(1440);
                        if ce > cs {
                            start_min = Some(cs);
                            end_min = Some(ce);
                        }
                    }
                } else if let Some(s) = sm
                    && (0..1440).contains(&s)
                {
                    start_min = Some(s);
                    missing_end = true;
                }
            } else if let Some(s) = s_clock {
                let e = e_clock_opt.or_else(|| duration_min.map(|d| s + d));
                if let Some(e) = e {
                    start_min = Some(s);
                    end_min = Some(if e <= s { e + 1440 } else { e });
                } else {
                    start_min = Some(s);
                    missing_end = true;
                }
            }
        } else if !slot_path.is_empty()
            && let Some((s, e)) = parse_slot_range(&item.text(slot_path))
        {
            start_min = Some(s);
            end_min = Some(if e <= s { e + 1440 } else { e });
        }
        let Some(s) = start_min else {
            continue;
        };
        if missing_end {
            drafts.push(RadioProgram {
                start_min: s,
                end_min: -1,
                title: title.trim().to_string(),
                presenter,
            });
        } else if let Some(e) = end_min {
            drafts.push(RadioProgram {
                start_min: s,
                end_min: e,
                title: title.trim().to_string(),
                presenter,
            });
        }
    }
    if drafts.is_empty() {
        return None;
    }
    drafts.sort_by(|a, b| a.start_min.cmp(&b.start_min).then(a.title.cmp(&b.title)));
    let mut filled = Vec::new();
    for i in 0..drafts.len() {
        let cur = &drafts[i];
        if cur.end_min > cur.start_min {
            filled.push(cur.clone());
        } else {
            let next_start = drafts[i + 1..]
                .iter()
                .find(|p| p.start_min > cur.start_min)
                .map(|p| p.start_min);
            let end = next_start.unwrap_or((cur.start_min + 60).min(1440));
            if end > cur.start_min {
                filled.push(RadioProgram {
                    end_min: end,
                    ..cur.clone()
                });
            }
        }
    }
    let mut programs: Vec<RadioProgram> = Vec::new();
    for p in filled {
        if p.title.trim().is_empty() || p.end_min <= p.start_min {
            continue;
        }
        if programs
            .iter()
            .any(|x| x.start_min == p.start_min && x.title == p.title)
        {
            continue;
        }
        programs.push(p);
    }
    programs.sort_by_key(|p| p.start_min);
    if programs.is_empty() {
        return None;
    }
    Some(RadioSchedule {
        station_id: station_id.to_string(),
        zone_id: tz_name.to_string(),
        day: target_date,
        programs,
        fetched_at_ms: now,
    })
}

pub fn fetch_epg(station: &Station, now: i64) -> Option<RadioSchedule> {
    let cfg = parse_config(&station.epg_config)?;
    let (method, url, headers, body) = build_epg_request(&cfg, now);
    if url.is_empty() {
        return None;
    }
    let raw = http_request(&method, &url, &headers, body.as_deref())?;
    parse_epg(&station.epg_config, &raw, now, &station.id)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn station() -> Station {
        Station {
            id: format!(
                "cooltv:bbc_radio_one_{:x}",
                java_hash("https://icecast.bbc.co.uk/radio1") as u32
            ),
            name: "BBC Radio 1".into(),
            url: "https://icecast.bbc.co.uk/radio1".into(),
            replay_api: "/api/replay".into(),
            ..Default::default()
        }
    }

    #[test]
    fn sid_restores_from_catalog_id() {
        assert_eq!(sid_of(&station()), "bbc_radio_one");
    }

    #[test]
    fn replay_urls_encode_sid_and_range() {
        let u = replay_url(&station(), 1_700_000_000, 1_700_003_600).unwrap();
        assert_eq!(
            u,
            "https://cooltv.top/api/replay?sid=bbc_radio_one&s=1700000000&e=1700003600"
        );
        let mut s = station();
        s.replay_api = "https://radio.example/api/replay".into();
        assert_eq!(
            replay_url(&s, 1, 2).unwrap(),
            "https://radio.example/api/replay?sid=bbc_radio_one&s=1&e=2"
        );
        s.replay_api.clear();
        assert!(replay_url(&s, 1, 2).is_none());
    }

    #[test]
    fn replay_track_accepts_array_and_rejects_bad_urls() {
        let t = parse_replay_track(r#"{"ok":true,"urls":["https://a.example/1.mp3","https://a.example/2.mp3"],"dur":3600}"#).unwrap();
        assert_eq!(t.urls.len(), 2);
        assert_eq!(t.duration_sec, 3600);
        assert!(parse_replay_track(r#"{"ok":false}"#).is_none());
        assert!(parse_replay_track(r#"{"ok":true,"urls":["javascript:alert(1)"]}"#).is_none());
    }

    #[test]
    fn replay_day_rows_parse_epoch() {
        let tz = tz_of("Asia/Shanghai", "UTC");
        let rows = parse_replay_day_rows(
            r#"{"ok":true,"rows":[[1700000000,1700003600,"Breakfast Show","https://i.example/a.jpg","","desc"]]}"#,
            &tz,
        );
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].title, "Breakfast Show");
        assert_eq!(rows[0].cover_url, "https://i.example/a.jpg");
        assert_eq!(rows[0].end_sec - rows[0].start_sec, 3600);
    }

    #[test]
    fn lrc_parses_offset_multi_tags_and_order() {
        let lrc = "[ar:Artist]\n[offset:-500]\n[00:12.50][00:42.50]Chorus\n[00:05.00]First line\n[00:20.00]\n";
        let lines = parse_lrc(lrc);
        assert_eq!(lines.len(), 3);
        assert_eq!(
            (lines[0].time_ms, lines[0].text.as_str()),
            (5500, "First line")
        );
        assert_eq!(
            (lines[1].time_ms, lines[1].text.as_str()),
            (13000, "Chorus")
        );
        assert_eq!(lines[2].time_ms, 43000);
    }

    #[test]
    fn active_line_uses_last_started() {
        let lines = vec![
            RadioLyricLine {
                time_ms: 1000,
                text: "a".into(),
            },
            RadioLyricLine {
                time_ms: 3000,
                text: "b".into(),
            },
            RadioLyricLine {
                time_ms: 6000,
                text: "c".into(),
            },
        ];
        assert_eq!(active_lyric_index(&lines, 999), None);
        assert_eq!(active_lyric_index(&lines, 1000), Some(0));
        assert_eq!(active_lyric_index(&lines, 5999), Some(1));
        assert_eq!(active_lyric_index(&lines, 9000), Some(2));
    }

    #[test]
    fn lrclib_prefers_synced_then_plain() {
        let raw =
            r#"[{"trackName":"x","syncedLyrics":"[00:01.00]A\n[00:02.00]B","plainLyrics":"A\nB"}]"#;
        let l = parse_lrclib(raw).unwrap();
        assert!(l.synced);
        assert_eq!(l.lines.len(), 2);
        let raw = r#"[{"trackName":"x","syncedLyrics":null,"plainLyrics":"line one\nline two"}]"#;
        let l = parse_lrclib(raw).unwrap();
        assert!(!l.synced);
        assert_eq!(l.lines.len(), 2);
    }

    #[test]
    fn now_playing_parses_declarative_json() {
        let cfg: Value = serde_json::from_str(
            r#"{"url":"https://api.example/now?_{ts}","title":"titles.primary","artist":"titles.secondary","artwork":{"path":"image_url","replace":{"{recipe}":"800x800"},"ignore":["bad"]}}"#,
        )
        .unwrap();
        let raw = r#"{"titles":{"primary":"Song A","secondary":"Artist B"},"image_url":"https://img.example/{recipe}.jpg"}"#;
        let np = parse_now_playing(
            &cfg,
            raw,
            "st1",
            1000,
            "",
            &HashMap::new(),
            "https://api.example/now",
        )
        .unwrap();
        assert_eq!(np.title, "Song A");
        assert_eq!(np.artist, "Artist B");
        assert_eq!(np.cover_url, "https://img.example/800x800.jpg");
    }

    #[test]
    fn now_playing_when_and_pick_conditions() {
        let cfg: Value = serde_json::from_str(
            r#"{"url":"u","list":"items","when":{"path":"items","equals":null},"title":"name","pick":{"path":"live","equals":true}}"#,
        )
        .unwrap();
        // when.path 解析到根上的 items 存在 → 用根比对 equals(null) 失败 → None
        let raw = r#"{"items":[{"name":"A","live":true},{"name":"B","live":false}]}"#;
        assert!(parse_now_playing(&cfg, raw, "s", 1, "", &HashMap::new(), "https://x").is_none());
        let raw = r#"{"items":[{"name":"A","live":true},{"name":"B","live":false}],"flag":1}"#;
        let cfg2: Value = serde_json::from_str(
            r#"{"url":"u","list":"items","pick":{"path":"live","equals":true},"title":"name"}"#,
        )
        .unwrap();
        let np = parse_now_playing(&cfg2, raw, "s", 1, "", &HashMap::new(), "https://x").unwrap();
        assert_eq!(np.title, "A");
    }

    #[test]
    fn epg_parses_bbc_like_json() {
        let cfg = r#"{"url":"https://rms.example/{date}","list":"data.0.data","title":"titles.primary","subtitle":"titles.secondary","start":"start","stop":"end","time_zone":"UTC"}"#;
        let raw = r#"{"data":[{"data":[{"titles":{"primary":"Breakfast","secondary":"Host"},"start":"2026-12-23T06:00:00Z","end":"2026-12-23T09:00:00Z"},{"titles":{"primary":"Morning","secondary":""},"start":"2026-12-23T09:00:00Z","end":"2026-12-23T12:00:00Z"}]}]}"#;
        let now = epoch_from_civil(2026, 12, 23, 7, 0, 0) * 1000;
        let sched = parse_epg(cfg, raw, now, "st").unwrap();
        assert_eq!(sched.day, "2026-12-23");
        assert_eq!(sched.programs.len(), 2);
        assert_eq!(sched.programs[0].title, "Breakfast");
        assert_eq!(sched.programs[0].start_min, 360);
        assert_eq!(sched.programs[0].end_min, 540);
    }

    #[test]
    fn time_parsers_cover_iso_naive_and_compact() {
        let tz = tz_of("UTC", "UTC");
        assert_eq!(
            parse_time_str("2026-12-23T08:00:00Z", &tz),
            Some(epoch_from_civil(2026, 12, 23, 8, 0, 0) * 1000)
        );
        assert_eq!(
            parse_time_str("2026-12-23 08:30", &tz),
            Some(epoch_from_civil(2026, 12, 23, 8, 30, 0) * 1000)
        );
        assert_eq!(
            compact_time("20261223083000", &tz),
            Some(epoch_from_civil(2026, 12, 23, 8, 30, 0) * 1000)
        );
        assert_eq!(parse_clock_minutes("8:30 PM"), Some(20 * 60 + 30));
    }

    #[test]
    fn prepare_request_uses_prepare_url_method_and_body() {
        let cfg: Value = serde_json::from_str(
            r#"{
              "prepare":{
                "url":"https://a.example/get_list.php","method":"POST","body":"frequencyId=1322",
                "headers":{"Content-Type":"application/x-www-form-urlencoded"},
                "list":"data.list","pick":{"path":"live","equals":1},
                "extract":{"phid":"phid","base_ts":"startTime"},"ttl":1800
              },
              "url":"https://a.example/get_music.php?phId={phid}","list":"data"
            }"#,
        )
        .unwrap();
        let prep = cfg.get("prepare").unwrap();
        let (method, url, headers, body) = prepare_request(prep, 1_798_000_000_000);
        assert_eq!(method, "POST");
        assert_eq!(url, "https://a.example/get_list.php");
        assert_eq!(body.as_deref(), Some("frequencyId=1322"));
        assert!(
            headers
                .iter()
                .any(|(k, v)| k == "Content-Type" && v.contains("urlencoded"))
        );
    }

    /// 真实上游冒烟：默认忽略（依赖公网）。运行：
    /// `cargo test --lib radio_live::tests::live_network_smoke -- --ignored --nocapture`
    #[test]
    #[ignore = "network smoke: hits live upstreams"]
    fn live_network_smoke() {
        let zj = crate::feed::station_by_id("cooltv:1322_f9facebd").expect("1322 seed");
        let cnr = crate::feed::station_by_id("cooltv:1144_a5d72e93").expect("1144 seed");
        println!("[seed] {} / {}", zj.name, cnr.name);

        let np = fetch_now_playing(&zj);
        println!("[now_playing 1322] {:?}", np);
        let np_cnr = fetch_now_playing(&cnr);
        println!("[now_playing 1144] {:?}", np_cnr);

        let now = now_ms();
        let sched = fetch_epg(&cnr, now);
        println!(
            "[epg 1144] {:?}",
            sched.as_ref().map(|s| (s.day.as_str(), s.programs.len()))
        );

        let mut track = None;
        for k in 1..=24i64 {
            let end = now / 1000 - (k - 1) * 600 - 120;
            let prog = RadioReplayProgram {
                title: "smoke".into(),
                start_sec: end - 600,
                end_sec: end,
                desc: String::new(),
                cover_url: String::new(),
            };
            if let Some(t) = fetch_replay(&zj, &prog) {
                track = Some(t);
                break;
            }
        }
        println!(
            "[replay 1322] {:?}",
            track.as_ref().map(|t| (t.urls.len(), t.duration_sec))
        );

        let ly = fetch_lyrics("Ed Sheeran", "Shape of You");
        println!(
            "[lyrics] {:?}",
            ly.as_ref().map(|l| (l.synced, l.lines.len()))
        );

        assert!(track.is_some(), "近期回听窗口应至少命中一段");
        assert!(
            ly.as_ref().map(|l| !l.lines.is_empty()).unwrap_or(false),
            "LRCLIB 应能返回歌词"
        );
        assert!(
            sched
                .as_ref()
                .map(|s| !s.programs.is_empty())
                .unwrap_or(false)
                || np_cnr.is_some()
                || np.is_some(),
            "至少一个上游元数据应有响应"
        );
    }
}
