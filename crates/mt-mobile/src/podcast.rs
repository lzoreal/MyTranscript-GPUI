//! 纯逻辑播客 RSS 2.0 解析（与 Android `PodcastRss` 同口径）：
//! 频道 / 单集、音频与视频 enclosure、`podcast:transcript`、`podcast:chapters`（JSON 指针）与
//! `psc:chapter`（内联章节）、`podcast:person` / `podcast:alternateEnclosure`、HTML 去标签、
//! 实体解码、RFC 1123 / ISO 时间解析、相对日期文案、SHA-1 稳定哈希、URL host 提取。
//!
//! 不联网、不碰文件、不引平台库；正则写法与 Kotlin 侧逐条对齐（`\s` 用 ASCII 空白类）。

use regex::Regex;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::sync::OnceLock;

/// 频道信息（对应 Android `RssFeed`）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RssFeed {
    pub title: String,
    pub description: String,
    pub link: String,
    pub image_url: String,
    pub items: Vec<RssItem>,
}

/// 单集（对应 Android `RssItem`）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RssItem {
    pub guid: String,
    pub title: String,
    pub pub_date_millis: Option<i64>,
    pub duration_sec: i64,
    pub audio_url: Option<String>,
    pub video_url: Option<String>,
    pub video_mime: Option<String>,
    pub description: String,
    pub link: String,
    pub transcript_url: Option<String>,
    pub chapters: Vec<ChapterOut>,
    pub chapters_url: Option<String>,
    pub image_url: String,
    pub persons: Vec<PersonOut>,
    pub alternates: Vec<AlternateOut>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ChapterOut {
    pub start_sec: i64,
    pub title: String,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct PersonOut {
    pub name: String,
    pub role: String,
    pub group: String,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct AlternateOut {
    pub video: bool,
    pub title: String,
    pub kind: String,
    pub bytes: i64,
    pub uri: String,
}

// Kotlin `\s` 是 ASCII 空白（未开 UNICODE_CHARACTER_CLASS），在 Rust regex 里显式写出。
const WS: &str = r"[ \t\n\x0B\f\r]";
const WS_PLUS: &str = r"[ \t\n\x0B\f\r]+";

fn re_item() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<item(?:\s[^>]*)?>(.*?)</item>").unwrap())
}
fn re_enclosure() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<enclosure\b([^>]*?)/?>").unwrap())
}
fn re_transcript_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<podcast:transcript\b([^>]*?)/?>").unwrap())
}
fn re_chapters_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<podcast:chapters\b([^>]*?)/?>").unwrap())
}
fn re_inline_chapter() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<(?:psc|podcast):chapter\b([^>]*?)/?>").unwrap())
}
fn re_attr_url() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)\burl\s*=\s*(?:"([^"]*)"|'([^']*)')"#).unwrap())
}
fn re_attr_type() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)\btype\s*=\s*(?:"([^"]*)"|'([^']*)')"#).unwrap())
}
fn re_attr_start() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)\bstart(?:Time)?\s*=\s*(?:"([^"]*)"|'([^']*)')"#).unwrap())
}
fn re_attr_title() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r#"(?i)\btitle\s*=\s*(?:"([^"]*)"|'([^']*)')"#).unwrap())
}
fn re_person_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?is)<podcast:person\b([^>]*?)/>|<podcast:person\b([^>]*)>(.*?)</podcast:person>",
        )
        .unwrap()
    })
}
fn re_alternate_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"(?is)<podcast:alternateEnclosure\b([^>]*?)/>|<podcast:alternateEnclosure\b([^>]*)>(.*?)</podcast:alternateEnclosure>",
        )
        .unwrap()
    })
}
fn re_podcast_source() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<podcast:source\b([^>]*?)/?>").unwrap())
}
fn re_itunes_image_href() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r#"(?is)<itunes:image\b[^>]*?\bhref\s*=\s*(?:"([^"]*)"|'([^']*)')"#).unwrap()
    })
}
fn re_image_url() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?is)<image\b[^>]*>.*?<url>(.*?)</url>").unwrap())
}
fn re_br() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)<br\s*/?>").unwrap())
}
fn re_p_close() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)</p\s*>").unwrap())
}
fn re_li() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)<li\b[^>]*>").unwrap())
}
fn re_tag() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?s)<[^>]+>").unwrap())
}
fn re_punct_cap() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"([.!?])([A-Z])").unwrap())
}
fn re_ws_punct() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(&format!(r"{WS_PLUS}([.,!?;:])")).unwrap())
}
fn re_ws_plus() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(WS_PLUS).unwrap())
}
fn re_hex_entity() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"&#x([0-9a-fA-F]+);").unwrap())
}
fn re_dec_entity() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"&#(\d+);").unwrap())
}
fn re_digits() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(\d+)").unwrap())
}

fn tag_regex(tag: &str) -> Regex {
    let escaped = regex::escape(tag);
    Regex::new(&format!(r"(?is)<{escaped}(?:{WS}[^>]*)?>(.*?)</{escaped}>")).unwrap()
}

fn attr_named_regex(name: &str) -> Regex {
    Regex::new(&format!(
        r#"(?i)\b{}\s*=\s*(?:"([^"]*)"|'([^']*)')"#,
        regex::escape(name)
    ))
    .unwrap()
}

fn attr(source: &str, regex: &Regex) -> Option<String> {
    let m = regex.captures(source)?;
    let raw = m.get(1).or_else(|| m.get(2))?.as_str().to_string();
    Some(decode_entities(&raw))
}

fn attr_value(attrs: &str, name: &str) -> Option<String> {
    attr(attrs, &attr_named_regex(name))
}

fn contains_ignore_case(haystack: &str, needle: &str) -> bool {
    haystack.to_lowercase().contains(&needle.to_lowercase())
}

fn is_blank(s: &str) -> bool {
    s.chars().all(char::is_whitespace)
}

fn tag_value(block: &str, tag: &str) -> Option<String> {
    let re = tag_regex(tag);
    let caps = re.captures(block)?;
    let raw = caps.get(1)?.as_str();
    let mut text = raw.trim();
    if text.starts_with("<![CDATA[") && text.ends_with("]]>") && text.len() >= 12 {
        text = text[9..text.len() - 3].trim();
    }
    Some(decode_entities(text))
}

/// HTML / CDATA 去标签，空白压成一个空格。
pub fn strip_html(value: &str) -> String {
    if is_blank(value) {
        return String::new();
    }
    let mut text = re_br().replace_all(value, " ").into_owned();
    text = re_p_close().replace_all(&text, " ").into_owned();
    text = re_li().replace_all(&text, " · ").into_owned();
    text = re_tag().replace_all(&text, " ").into_owned();
    text = decode_entities(&text);
    text = re_punct_cap().replace_all(&text, "${1} ${2}").into_owned();
    text = re_ws_punct().replace_all(&text, "${1}").into_owned();
    text = re_ws_plus().replace_all(&text, " ").into_owned();
    text.trim().to_string()
}

fn push_codepoint(out: &mut String, code: i64) {
    if (0..=0x10_FFFF).contains(&code)
        && let Some(c) = char::from_u32(code as u32)
    {
        out.push(c);
    }
}

/// 解码数字实体与常见命名实体（顺序与 Kotlin 侧一致，含链式替换）。
pub fn decode_entities(value: &str) -> String {
    if !value.contains('&') {
        return value.to_string();
    }
    let mut text = value.to_string();
    // 十六进制实体
    let mut out = String::with_capacity(text.len());
    let mut last = 0usize;
    for m in re_hex_entity().captures_iter(&text) {
        let whole = m.get(0).unwrap();
        out.push_str(&text[last..whole.start()]);
        if let Ok(code) = i64::from_str_radix(m.get(1).unwrap().as_str(), 16) {
            push_codepoint(&mut out, code);
        }
        last = whole.end();
    }
    out.push_str(&text[last..]);
    text = out;
    // 十进制实体
    let mut out = String::with_capacity(text.len());
    let mut last = 0usize;
    for m in re_dec_entity().captures_iter(&text) {
        let whole = m.get(0).unwrap();
        out.push_str(&text[last..whole.start()]);
        if let Ok(code) = m.get(1).unwrap().as_str().parse::<i32>() {
            push_codepoint(&mut out, i64::from(code));
        }
        last = whole.end();
    }
    out.push_str(&text[last..]);
    text = out;
    const NAMED: [(&str, &str); 15] = [
        ("&nbsp;", " "),
        ("&amp;", "&"),
        ("&quot;", "\""),
        ("&apos;", "'"),
        ("&#39;", "'"),
        ("&lt;", "<"),
        ("&gt;", ">"),
        ("&hellip;", "…"),
        ("&mdash;", "—"),
        ("&ndash;", "–"),
        ("&rsquo;", "’"),
        ("&lsquo;", "‘"),
        ("&ldquo;", "“"),
        ("&rdquo;", "”"),
        ("&copy;", "©"),
    ];
    for (entity, replacement) in NAMED {
        if text.contains(entity) {
            text = text.replace(entity, replacement);
        }
    }
    text
}

/// 把 `HH:MM:SS` / `MM:SS` / 纯秒数时间码解析成秒。
pub fn parse_timecode(raw: &str) -> Option<f64> {
    let text = raw.trim();
    if text.is_empty() {
        return None;
    }
    let parts: Vec<&str> = text.split(':').collect();
    let parse = |s: &str| s.trim().parse::<f64>().ok();
    let value = match parts.len() {
        1 => parse(parts[0]),
        2 => Some(parse(parts[0])? * 60.0 + parse(parts[1])?),
        3 => Some(parse(parts[0])? * 3600.0 + parse(parts[1])? * 60.0 + parse(parts[2])?),
        _ => None,
    };
    value.filter(|v| v.is_finite())
}

/// 单集时长（`itunes:duration` 可能是时间码或纯秒数）；取不到返回 0。
pub fn parse_duration_seconds(raw: &str) -> i64 {
    let text = raw.trim();
    if text.is_empty() {
        return 0;
    }
    if let Some(tc) = parse_timecode(text)
        && tc.is_finite()
        && tc > 0.0
    {
        return tc as i64;
    }
    re_digits()
        .captures(text)
        .and_then(|m| m.get(1)?.as_str().parse::<i32>().ok())
        .map(i64::from)
        .unwrap_or(0)
}

fn days_from_civil(y: i64, m: u32, d: u32) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if m > 2 {
        i64::from(m) - 3
    } else {
        i64::from(m) + 9
    };
    let doy = (153 * mp + 2) / 5 + i64::from(d) - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

fn civil_from_days(z: i64) -> (i64, u32, u32) {
    let z = z + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    (y, m as u32, d as u32)
}

fn is_leap(y: i64) -> bool {
    (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
}

fn days_in_month(y: i64, m: u32) -> u32 {
    match m {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap(y) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

fn month_from_name(name: &str) -> Option<u32> {
    const MONTHS: [&str; 12] = [
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    ];
    MONTHS.iter().position(|m| *m == name).map(|i| i as u32 + 1)
}

fn parse_iso_instant(s: &str) -> Option<i64> {
    let body = s.strip_suffix('Z')?;
    let (date, time) = body.split_once('T')?;
    let dparts: Vec<&str> = date.split('-').collect();
    if dparts.len() != 3 || dparts[0].len() != 4 || dparts[1].len() != 2 || dparts[2].len() != 2 {
        return None;
    }
    let y: i64 = dparts[0].parse().ok()?;
    let m: u32 = dparts[1].parse().ok()?;
    let d: u32 = dparts[2].parse().ok()?;
    if !(1..=12).contains(&m) || d == 0 || d > days_in_month(y, m) {
        return None;
    }
    let (hms, frac) = match time.split_once('.') {
        Some((a, b)) => (a, Some(b)),
        None => (time, None),
    };
    let tparts: Vec<&str> = hms.split(':').collect();
    if tparts.len() != 3 || tparts.iter().any(|p| p.len() != 2) {
        return None;
    }
    let hh: i64 = tparts[0].parse().ok()?;
    let mm: i64 = tparts[1].parse().ok()?;
    let ss: i64 = tparts[2].parse().ok()?;
    if !(0..=23).contains(&hh) || !(0..=59).contains(&mm) || !(0..=60).contains(&ss) {
        return None;
    }
    let mut millis = 0i64;
    if let Some(f) = frac {
        if f.is_empty() || f.len() > 9 || !f.chars().all(|c| c.is_ascii_digit()) {
            return None;
        }
        let mut digits = f.to_string();
        while digits.len() < 3 {
            digits.push('0');
        }
        millis = digits[..3].parse().ok()?;
    }
    let days = days_from_civil(y, m, d);
    Some((days * 86_400 + hh * 3600 + mm * 60 + ss) * 1000 + millis)
}

fn parse_rfc1123_cleaned(s: &str) -> Option<i64> {
    let tokens: Vec<&str> = s.split(' ').filter(|t| !t.is_empty()).collect();
    if tokens.len() != 6 {
        return None;
    }
    // 星期缩写：EEE,（Java 的 DateTimeFormatter 会交叉校验星期与日期是否一致）
    let wd = tokens[0].strip_suffix(',')?;
    const WEEKDAYS: [&str; 7] = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
    let wd_idx = WEEKDAYS.iter().position(|w| *w == wd)?;
    if tokens[1].len() != 2 {
        return None;
    }
    let d: u32 = tokens[1].parse().ok()?;
    let m = month_from_name(tokens[2])?;
    if tokens[3].len() != 4 {
        return None;
    }
    let y: i64 = tokens[3].parse().ok()?;
    if d == 0 || d > days_in_month(y, m) {
        return None;
    }
    let tparts: Vec<&str> = tokens[4].split(':').collect();
    if tparts.len() != 3 || tparts.iter().any(|p| p.len() != 2) {
        return None;
    }
    let hh: i64 = tparts[0].parse().ok()?;
    let mm: i64 = tparts[1].parse().ok()?;
    let ss: i64 = tparts[2].parse().ok()?;
    // Java 的 SMART 解析允许 24:00:00，等价于次日 0 点（hh * 3600 已包含）。
    if !(hh == 24 && mm == 0 && ss == 0)
        && (!(0..=23).contains(&hh) || !(0..=59).contains(&mm) || !(0..=59).contains(&ss))
    {
        return None;
    }
    let off = tokens[5].as_bytes();
    if off.len() != 5
        || (off[0] != b'+' && off[0] != b'-')
        || !off[1..].iter().all(u8::is_ascii_digit)
    {
        return None;
    }
    let oh: i64 = tokens[5][1..3].parse().ok()?;
    let om: i64 = tokens[5][3..5].parse().ok()?;
    if oh > 18 || om > 59 || (oh == 18 && om != 0) {
        return None;
    }
    let sign = if off[0] == b'-' { -1 } else { 1 };
    let offset = sign * (oh * 3600 + om * 60);
    let days = days_from_civil(y, m, d);
    if (days + 3).rem_euclid(7) as usize != wd_idx {
        return None;
    }
    let secs = days * 86_400 + hh * 3600 + mm * 60 + ss - offset;
    Some(secs * 1000)
}

/// 播客 pubDate 常见 RFC 1123（GMT / +0000 / PST 等）与 ISO Instant；统一成毫秒时间戳。
pub fn parse_date_millis(raw: &str) -> Option<i64> {
    let trimmed = raw.trim();
    let cleaned = re_ws_plus().replace_all(trimmed, " ").into_owned();
    if cleaned.is_empty() {
        return None;
    }
    const ZONES: [(&str, &str); 10] = [
        ("PST", "-0800"),
        ("PDT", "-0700"),
        ("MST", "-0700"),
        ("MDT", "-0600"),
        ("CST", "-0600"),
        ("CDT", "-0500"),
        ("EST", "-0500"),
        ("EDT", "-0400"),
        ("UTC", "+0000"),
        ("GMT", "+0000"),
    ];
    let mut normalized = cleaned.clone();
    for (name, offset) in ZONES {
        if normalized.ends_with(&format!(" {name}")) {
            let keep = normalized.len() - name.len();
            normalized = format!("{}{}", &normalized[..keep], offset);
            break;
        }
    }
    parse_rfc1123_cleaned(&normalized).or_else(|| parse_iso_instant(&cleaned))
}

/// 相对日期标签：`刚刚` / `N 小时前` / `昨天` / `N 天前` / `N 周前` / `M月d日`。
/// `offset_secs` 是目标时区在 `epoch_millis` 时刻的 UTC 偏移秒数（由调用方按系统时区传入）。
pub fn relative_date_label(epoch_millis: i64, now_millis: i64, offset_secs: i32) -> String {
    let diff = now_millis - epoch_millis;
    let format_date = || {
        let local_secs = epoch_millis.div_euclid(1000) + i64::from(offset_secs);
        let days = local_secs.div_euclid(86_400);
        let (_, m, d) = civil_from_days(days);
        format!("{m}月{d}日")
    };
    if diff < 0 {
        return format_date();
    }
    let minutes = diff / 60_000;
    let hours = diff / 3_600_000;
    let days = diff / 86_400_000;
    if minutes < 60 {
        "刚刚".to_string()
    } else if hours < 24 {
        format!("{hours} 小时前")
    } else if days == 1 {
        "昨天".to_string()
    } else if days < 7 {
        format!("{days} 天前")
    } else if days < 30 {
        format!("{} 周前", days / 7)
    } else {
        format_date()
    }
}

/// SHA-1（FIPS 180-4），返回 40 位小写十六进制。
fn sha1_hex(data: &[u8]) -> String {
    let mut h: [u32; 5] = [
        0x6745_2301,
        0xEFCD_AB89,
        0x98BA_DCFE,
        0x1032_5476,
        0xC3D2_E1F0,
    ];
    let bit_len = (data.len() as u64).wrapping_mul(8);
    let mut msg = data.to_vec();
    msg.push(0x80);
    while msg.len() % 64 != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_be_bytes());
    for ci in 0..msg.len() / 64 {
        let chunk = &msg[ci * 64..ci * 64 + 64];
        let mut w = [0u32; 80];
        for i in 0..16 {
            let word = &chunk[i * 4..i * 4 + 4];
            w[i] = u32::from_be_bytes([word[0], word[1], word[2], word[3]]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let (mut a, mut b, mut c, mut d, mut e) = (h[0], h[1], h[2], h[3], h[4]);
        for (i, &wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | ((!b) & d), 0x5A82_7999u32),
                20..=39 => (b ^ c ^ d, 0x6ED9_EBA1),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1B_BCDC),
                _ => (b ^ c ^ d, 0xCA62_C1D6),
            };
            let temp = a
                .rotate_left(5)
                .wrapping_add(f)
                .wrapping_add(e)
                .wrapping_add(k)
                .wrapping_add(wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = temp;
        }
        h[0] = h[0].wrapping_add(a);
        h[1] = h[1].wrapping_add(b);
        h[2] = h[2].wrapping_add(c);
        h[3] = h[3].wrapping_add(d);
        h[4] = h[4].wrapping_add(e);
    }
    let mut hex = String::with_capacity(40);
    for word in h {
        hex.push_str(&format!("{word:08x}"));
    }
    hex
}

/// SHA-1 前 `length` 位十六进制（长度夹在 4..=40）。
pub fn stable_hash(value: &str, length: i64) -> String {
    let hex = sha1_hex(value.as_bytes());
    let n = length.clamp(4, hex.len() as i64) as usize;
    hex[..n].to_string()
}

/// 取 URL 的 host（去掉 `www.`）；解析不了时原样返回。
pub fn host_of(url: &str) -> String {
    let raw = url.trim();
    let fallback = || url.to_string();
    if raw.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return fallback();
    }
    let Some(se) = raw.find(':') else {
        return fallback();
    };
    let scheme = &raw[..se];
    if scheme.is_empty()
        || !scheme.as_bytes()[0].is_ascii_alphabetic()
        || !scheme
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'))
    {
        return fallback();
    }
    let Some(rest) = raw[se + 1..].strip_prefix("//") else {
        return fallback();
    };
    let end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let authority = &rest[..end];
    let hostport = match authority.rfind('@') {
        Some(i) => &authority[i + 1..],
        None => authority,
    };
    let host: &str = if let Some(stripped) = hostport.strip_prefix('[') {
        let Some(close) = stripped.find(']') else {
            return fallback();
        };
        let after = &stripped[close + 1..];
        if !after.is_empty()
            && !(after.starts_with(':') && after[1..].chars().all(|c| c.is_ascii_digit()))
        {
            return fallback();
        }
        &hostport[..close + 2]
    } else {
        match hostport.rfind(':') {
            Some(i) => {
                let port = &hostport[i + 1..];
                if port.chars().all(|c| c.is_ascii_digit()) {
                    &hostport[..i]
                } else {
                    return fallback();
                }
            }
            None => hostport,
        }
    };
    if host.is_empty()
        || !host
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '[' | ']' | ':'))
    {
        return fallback();
    }
    let trimmed = host.strip_prefix("www.").unwrap_or(host);
    if is_blank(trimmed) {
        fallback()
    } else {
        trimmed.to_string()
    }
}

fn image_from(block: &str) -> Option<String> {
    let m = re_itunes_image_href().captures(block)?;
    let raw = m.get(1).or_else(|| m.get(2))?.as_str();
    Some(raw.to_string())
}

/// 解析 RSS 2.0 频道与单集；`max_items` 至少按 1 处理。
pub fn parse_feed(xml: &str, max_items: i64) -> Result<RssFeed, String> {
    if is_blank(xml) {
        return Err("RSS 内容为空".into());
    }
    let first = re_item().captures(xml);
    let head = match &first {
        Some(m) => &xml[..m.get(0).unwrap().start()],
        None => xml,
    };
    let channel_title = tag_value(head, "title")
        .unwrap_or_default()
        .trim()
        .to_string();
    let desc_raw = tag_value(head, "description")
        .or_else(|| tag_value(head, "itunes:summary"))
        .or_else(|| tag_value(head, "content:encoded"))
        .unwrap_or_default();
    let channel_description = strip_html(&desc_raw);
    let channel_link = tag_value(head, "link")
        .unwrap_or_default()
        .trim()
        .to_string();
    let channel_image = image_from(head)
        .or_else(|| {
            re_image_url()
                .captures(head)
                .and_then(|m| m.get(1).map(|g| g.as_str().to_string()))
        })
        .unwrap_or_default();
    let image = decode_entities(channel_image.trim());

    let mut items: Vec<RssItem> = Vec::new();
    let cap = max_items.max(1) as usize;
    for caps in re_item().captures_iter(xml) {
        if items.len() >= cap {
            break;
        }
        let block = caps.get(1).map(|g| g.as_str()).unwrap_or("");
        if let Some(item) = parse_item(block, &image) {
            items.push(item);
        }
    }
    Ok(RssFeed {
        title: channel_title,
        description: channel_description,
        link: channel_link,
        image_url: image,
        items,
    })
}

fn parse_item(block: &str, channel_image: &str) -> Option<RssItem> {
    let raw_title = tag_value(block, "title")
        .or_else(|| tag_value(block, "itunes:title"))
        .unwrap_or_default();
    let stripped_title = strip_html(&raw_title);
    let title = if is_blank(&stripped_title) {
        "未命名单集".to_string()
    } else {
        stripped_title
    };
    let guid = tag_value(block, "guid")
        .filter(|s| !is_blank(s))
        .or_else(|| tag_value(block, "link").filter(|s| !is_blank(s)))
        .unwrap_or_else(|| title.clone());
    let pub_raw = tag_value(block, "pubDate")
        .or_else(|| tag_value(block, "published"))
        .or_else(|| tag_value(block, "updated"));
    let pub_millis = pub_raw.as_deref().and_then(parse_date_millis);
    let duration_raw = tag_value(block, "itunes:duration")
        .or_else(|| tag_value(block, "podcast:duration"))
        .unwrap_or_default();
    let duration = parse_duration_seconds(&duration_raw);

    let mut audio_url: Option<String> = None;
    let mut video_url: Option<String> = None;
    let mut video_mime: Option<String> = None;
    for caps in re_enclosure().captures_iter(block) {
        let attrs = caps.get(1).map(|g| g.as_str()).unwrap_or("");
        let Some(url) = attr(attrs, re_attr_url())
            .filter(|u| u.starts_with("http://") || u.starts_with("https://"))
        else {
            continue;
        };
        let mime = attr(attrs, re_attr_type())
            .unwrap_or_default()
            .to_lowercase();
        let no_q = url.split('?').next().unwrap_or("");
        let path = no_q.split('#').next().unwrap_or("").to_lowercase();
        const AUDIO_EXT: [&str; 7] = [".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".flac"];
        const VIDEO_EXT: [&str; 6] = [".mp4", ".m4v", ".mov", ".webm", ".m3u8", ".ts"];
        if mime.starts_with("audio/")
            || mime == "application/ogg"
            || AUDIO_EXT.iter().any(|e| path.ends_with(e))
        {
            if audio_url.is_none() {
                audio_url = Some(url);
            }
        } else if (mime.starts_with("video/") || VIDEO_EXT.iter().any(|e| path.ends_with(e)))
            && video_url.is_none()
        {
            video_url = Some(url);
            video_mime = if is_blank(&mime) {
                None
            } else {
                Some(mime.clone())
            };
        }
    }

    let raw_description = tag_value(block, "description")
        .or_else(|| tag_value(block, "itunes:summary"))
        .or_else(|| tag_value(block, "content:encoded"))
        .unwrap_or_default();

    let mut transcripts: Vec<(String, String)> = Vec::new();
    for caps in re_transcript_tag().captures_iter(block) {
        let attrs = caps.get(1).map(|g| g.as_str()).unwrap_or("");
        let Some(url) = attr(attrs, re_attr_url()).filter(|u| u.starts_with("http")) else {
            continue;
        };
        let mime = attr(attrs, re_attr_type())
            .unwrap_or_default()
            .to_lowercase();
        transcripts.push((url, mime));
    }
    let transcript_url = transcripts
        .iter()
        .find(|(_, m)| m.contains("json"))
        .map(|(u, _)| u.clone())
        .or_else(|| {
            transcripts
                .iter()
                .find(|(_, m)| is_blank(m) || m.starts_with("text/") || m.contains("json"))
                .map(|(u, _)| u.clone())
        });

    let chapters_url = re_chapters_tag()
        .captures(block)
        .and_then(|m| attr(m.get(1).map(|g| g.as_str()).unwrap_or(""), re_attr_url()))
        .filter(|u| u.starts_with("http"));
    let inline_chapters = parse_inline_chapters(block);
    let item_image = image_from(block)
        .map(|raw| decode_entities(&raw))
        .map(|s| s.trim().to_string())
        .unwrap_or_default();
    let image_url = if is_blank(&item_image) {
        channel_image.to_string()
    } else {
        item_image
    };

    Some(RssItem {
        guid,
        title,
        pub_date_millis: pub_millis,
        duration_sec: duration,
        audio_url: audio_url.clone().or(video_url.clone()),
        video_url,
        video_mime,
        description: strip_html(&raw_description),
        link: tag_value(block, "link")
            .unwrap_or_default()
            .trim()
            .to_string(),
        transcript_url,
        chapters: inline_chapters,
        chapters_url,
        image_url,
        persons: parse_persons(block),
        alternates: parse_alternates(block),
    })
}

/// `<podcast:person role="host" group="cast" name="...">`：自闭合与成对标签都认，成对且无 name 属性时取标签内文本。
pub fn parse_persons(block: &str) -> Vec<PersonOut> {
    if !contains_ignore_case(block, "podcast:person") {
        return Vec::new();
    }
    let mut out = Vec::new();
    for caps in re_person_tag().captures_iter(block) {
        let self_closing = caps.get(1).is_some();
        let attrs = if self_closing {
            caps.get(1).map(|g| g.as_str()).unwrap_or("")
        } else {
            caps.get(2).map(|g| g.as_str()).unwrap_or("")
        };
        let body = if self_closing {
            None
        } else {
            caps.get(3).map(|g| g.as_str())
        };
        let mut name = attr_value(attrs, "name")
            .unwrap_or_default()
            .trim()
            .to_string();
        if name.is_empty()
            && let Some(b) = body
        {
            name = decode_entities(&strip_html(b)).trim().to_string();
        }
        if !name.is_empty() {
            out.push(PersonOut {
                name,
                role: attr_value(attrs, "role")
                    .unwrap_or_default()
                    .trim()
                    .to_string(),
                group: attr_value(attrs, "group")
                    .unwrap_or_default()
                    .trim()
                    .to_string(),
            });
        }
    }
    out
}

/// `<podcast:alternateEnclosure type title length><podcast:source uri="..."/></...>`：没有 source uri 的丢弃。
pub fn parse_alternates(block: &str) -> Vec<AlternateOut> {
    if !contains_ignore_case(block, "podcast:alternateEnclosure") {
        return Vec::new();
    }
    let mut out = Vec::new();
    for caps in re_alternate_tag().captures_iter(block) {
        let self_closing = caps.get(1).is_some();
        let attrs = if self_closing {
            caps.get(1).map(|g| g.as_str()).unwrap_or("")
        } else {
            caps.get(2).map(|g| g.as_str()).unwrap_or("")
        };
        let body = if self_closing {
            None
        } else {
            caps.get(3).map(|g| g.as_str())
        };
        let Some(body) = body else { continue };
        let Some(src) = re_podcast_source().captures(body) else {
            continue;
        };
        let uri = attr_value(src.get(1).map(|g| g.as_str()).unwrap_or(""), "uri")
            .unwrap_or_default()
            .trim()
            .to_string();
        if uri.is_empty() {
            continue;
        }
        let typ = attr_value(attrs, "type")
            .unwrap_or_default()
            .trim()
            .to_string();
        let mut title = attr_value(attrs, "title")
            .unwrap_or_default()
            .trim()
            .to_string();
        if title.is_empty() {
            title = typ.clone();
        }
        let bytes = attr_value(attrs, "length")
            .map(|s| s.trim().to_string())
            .and_then(|s| s.parse::<i64>().ok())
            .unwrap_or(0);
        out.push(AlternateOut {
            video: typ.to_lowercase().contains("video"),
            title,
            kind: typ,
            bytes,
            uri,
        });
    }
    out
}

fn parse_start_value(v: &Value) -> Option<f64> {
    match v {
        Value::Null => None,
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse::<f64>().ok().or_else(|| parse_timecode(s)),
        _ => None,
    }
}

fn kotlin_lower(s: &str) -> String {
    s.to_lowercase()
}

fn normalize_chapters(chapters: Vec<ChapterOut>) -> Vec<ChapterOut> {
    let mut sorted = chapters;
    sorted.sort_by(|a, b| {
        a.start_sec
            .cmp(&b.start_sec)
            .then_with(|| a.title.encode_utf16().cmp(b.title.encode_utf16()))
    });
    let mut seen = std::collections::HashSet::new();
    sorted
        .into_iter()
        .filter(|c| seen.insert(format!("{}|{}", c.start_sec, kotlin_lower(&c.title))))
        .collect()
}

/// Podcast Namespace JSON Chapters（version 1.x）：`chapters[].startTime` 为秒，兼容 HH:MM:SS 字符串。
pub fn parse_chapters_json(raw: &str) -> Vec<ChapterOut> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Vec::new();
    }
    let parsed: Option<Value> = serde_json::from_str(trimmed).ok();
    let Some(root) = parsed else {
        return Vec::new();
    };
    let arr = if trimmed.starts_with('[') {
        match root {
            Value::Array(a) => a,
            _ => return Vec::new(),
        }
    } else {
        match root {
            Value::Object(o) => match o.get("chapters") {
                Some(Value::Array(a)) => a.clone(),
                _ => Vec::new(),
            },
            _ => return Vec::new(),
        }
    };
    let mut result = Vec::with_capacity(arr.len());
    for item in &arr {
        let Value::Object(obj) = item else { continue };
        let title_raw = match obj.get("title") {
            Some(v) => value_to_kotlin_string(v),
            None => String::new(),
        };
        let title = if is_blank(&title_raw) {
            match obj.get("name") {
                Some(v) => value_to_kotlin_string(v),
                None => String::new(),
            }
        } else {
            title_raw
        };
        let title = title.trim().to_string();
        if title.is_empty() {
            continue;
        }
        let start_val: Option<&Value> = if obj.contains_key("startTime") {
            obj.get("startTime")
        } else if obj.contains_key("start") {
            obj.get("start")
        } else {
            obj.get("time")
        };
        let Some(start) = start_val.and_then(parse_start_value) else {
            continue;
        };
        if start >= 0.0 {
            result.push(ChapterOut {
                start_sec: start as i64,
                title,
            });
        }
    }
    normalize_chapters(result)
}

fn value_to_kotlin_string(v: &Value) -> String {
    match v {
        Value::Null => String::new(),
        Value::String(s) => s.clone(),
        other => other.to_string(),
    }
}

/// 内联 Podlove Simple Chapters（`psc:chapter start="00:12:30" title="..."`）。
pub fn parse_inline_chapters(block: &str) -> Vec<ChapterOut> {
    if !contains_ignore_case(block, "chapter") {
        return Vec::new();
    }
    let mut result = Vec::new();
    for caps in re_inline_chapter().captures_iter(block) {
        let attrs = caps.get(1).map(|g| g.as_str()).unwrap_or("");
        let title_raw = attr(attrs, re_attr_title())
            .map(|s| s.trim().to_string())
            .unwrap_or_default();
        if title_raw.is_empty() {
            continue;
        }
        let Some(start_raw) = attr(attrs, re_attr_start()) else {
            continue;
        };
        let Some(start) = parse_timecode(&start_raw) else {
            continue;
        };
        if start >= 0.0 {
            result.push(ChapterOut {
                start_sec: start as i64,
                title: strip_html(&title_raw),
            });
        }
    }
    normalize_chapters(result)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_timecodes_durations_and_dates() {
        assert_eq!(parse_timecode("01:02:03"), Some(3723.0));
        assert!((parse_timecode("1:30.5").unwrap() - 90.5).abs() < 0.001);
        assert_eq!(parse_timecode("75"), Some(75.0));
        assert_eq!(parse_timecode("abc"), None);
        assert_eq!(parse_duration_seconds("01:00:00"), 3600);
        assert_eq!(parse_duration_seconds("3:05"), 185);
        assert_eq!(parse_duration_seconds("480"), 480);
        assert_eq!(parse_duration_seconds(""), 0);
        let gmt = parse_date_millis("Fri, 02 Jan 2026 10:30:00 GMT");
        let pst = parse_date_millis("Fri, 02 Jan 2026 02:30:00 PST");
        assert!(gmt.is_some());
        assert_eq!(gmt, pst);
        assert_eq!(
            parse_date_millis("2026-01-02T10:30:00Z"),
            parse_date_millis("Fri, 02 Jan 2026 10:30:00 +0000")
        );
        assert_eq!(parse_date_millis("not a date"), None);
    }

    #[test]
    fn hashes_and_hosts() {
        assert_eq!(stable_hash("abc", 12), "a9993e364706");
        assert_eq!(stable_hash("abc", 2), "a999");
        assert_eq!(
            host_of("https://www.example.com:8443/feed.xml"),
            "example.com"
        );
        assert_eq!(host_of("not a url"), "not a url");
    }

    #[test]
    fn strip_html_and_entities() {
        assert_eq!(
            strip_html("Hello<br/>world &amp; friends"),
            "Hello world & friends"
        );
        assert_eq!(strip_html("<p>A</p><p>B</p>"), "A B");
        assert_eq!(strip_html("one.Two"), "one. Two");
        assert_eq!(decode_entities("&amp;lt;"), "<");
        assert_eq!(decode_entities("&#65;&#x42;&hellip;"), "AB…");
    }

    #[test]
    fn relative_labels() {
        let now = 1_767_340_800_000i64;
        assert_eq!(
            relative_date_label(now - 10 * 60_000, now, 8 * 3600),
            "刚刚"
        );
        assert_eq!(
            relative_date_label(now - 3 * 3_600_000, now, 8 * 3600),
            "3 小时前"
        );
        assert_eq!(
            relative_date_label(now - 30 * 3_600_000, now, 8 * 3600),
            "昨天"
        );
        assert_eq!(
            relative_date_label(now - 3 * 86_400_000, now, 8 * 3600),
            "3 天前"
        );
        assert_eq!(
            relative_date_label(now - 15 * 86_400_000, now, 8 * 3600),
            "2 周前"
        );
        assert_eq!(
            relative_date_label(now + 86_400_000, now, 8 * 3600),
            "1月3日"
        );
    }

    #[test]
    fn parses_chapters_and_inline_chapters() {
        let raw = r#"{"version":"1.2.0","chapters":[{"startTime":90.5,"title":"Second"},{"startTime":"00:00:10","title":"First"},{"startTime":"00:05:00","title":"Third"},{"startTime":90.5,"title":"Second"},{"title":"Missing Start"}]}"#;
        let ch = parse_chapters_json(raw);
        let titles: Vec<&str> = ch.iter().map(|c| c.title.as_str()).collect();
        assert_eq!(titles, vec!["First", "Second", "Third"]);
        let starts: Vec<i64> = ch.iter().map(|c| c.start_sec).collect();
        assert_eq!(starts, vec![10, 90, 300]);
        let arr =
            parse_chapters_json(r#"[{"start": 5, "name": "A"}, {"start": "1:00", "title": "B"}]"#);
        assert_eq!(
            arr.iter().map(|c| c.start_sec).collect::<Vec<_>>(),
            vec![5, 60]
        );
        assert!(parse_chapters_json("not json").is_empty());

        let block = r#"<psc:chapter start="00:02:00" title="Later" /><psc:chapter start="00:00:05" title="Start" /><psc:chapter start="00:02:00" title="Later" />"#;
        let inline = parse_inline_chapters(block);
        assert_eq!(
            inline.iter().map(|c| c.title.as_str()).collect::<Vec<_>>(),
            vec!["Start", "Later"]
        );
        assert_eq!(
            inline.iter().map(|c| c.start_sec).collect::<Vec<_>>(),
            vec![5, 120]
        );
        assert!(parse_inline_chapters("<description>no chapters</description>").is_empty());
    }

    #[test]
    fn parses_feed_persons_and_alternates() {
        let xml = r#"<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0" xmlns:psc="http://podlove.org/simple-chapters">
  <channel>
    <title>Test &amp; Show</title>
    <link>https://example.com/</link>
    <description><![CDATA[<p>A show about <b>tests</b>.</p>]]></description>
    <itunes:image href="https://example.com/cover.jpg" />
    <item>
      <title>Episode One &amp; More</title>
      <guid isPermaLink="false">42492acb</guid>
      <pubDate>Fri, 02 Jan 2026 10:30:00 GMT</pubDate>
      <itunes:duration>01:02:03</itunes:duration>
      <description><![CDATA[Hello<br/>world &amp; friends]]></description>
      <enclosure url="https://cdn.example.com/ep1.mp3?token=1" type="audio/mpeg" length="12345" />
      <podcast:transcript url="https://example.com/ep1.vtt" type="text/vtt" />
      <podcast:transcript url="https://example.com/ep1.json" type="application/json" />
      <podcast:chapters url="https://example.com/ep1/chapters.json" type="application/json+chapters" />
      <psc:chapter start="00:00:00" title="Intro" />
      <psc:chapter start="00:12:30" title="Deep Dive" />
      <podcast:person role="host" group="cast" name="Alice" />
      <podcast:person role="guest" group="cast">Bob &amp; Co</podcast:person>
      <podcast:alternateEnclosure type="video/mp4" title="HD Video" length="10485760"><podcast:source uri="https://cdn.example.com/v.mp4" /></podcast:alternateEnclosure>
    </item>
    <item>
      <title>Episode Two</title>
      <guid>ep-2</guid>
      <enclosure url="https://cdn.example.com/ep2_hd.mp4" type="video/mp4" length="99999" />
      <itunes:duration>42:10</itunes:duration>
    </item>
    <item><title>No Enclosure</title><guid>ep-3</guid></item>
  </channel>
</rss>"#;
        let feed = parse_feed(xml, 300).unwrap();
        assert_eq!(feed.title, "Test & Show");
        assert_eq!(feed.image_url, "https://example.com/cover.jpg");
        assert_eq!(feed.description, "A show about tests.");
        assert_eq!(feed.link, "https://example.com/");
        assert_eq!(feed.items.len(), 3);
        let first = &feed.items[0];
        assert_eq!(first.guid, "42492acb");
        assert_eq!(first.title, "Episode One & More");
        assert_eq!(first.duration_sec, 3723);
        assert_eq!(
            first.audio_url.as_deref(),
            Some("https://cdn.example.com/ep1.mp3?token=1")
        );
        assert_eq!(first.video_url, None);
        assert_eq!(
            first.transcript_url.as_deref(),
            Some("https://example.com/ep1.json")
        );
        assert_eq!(
            first.chapters_url.as_deref(),
            Some("https://example.com/ep1/chapters.json")
        );
        assert_eq!(
            first
                .chapters
                .iter()
                .map(|c| c.title.as_str())
                .collect::<Vec<_>>(),
            vec!["Intro", "Deep Dive"]
        );
        assert_eq!(
            first
                .chapters
                .iter()
                .map(|c| c.start_sec)
                .collect::<Vec<_>>(),
            vec![0, 750]
        );
        assert_eq!(first.description, "Hello world & friends");
        assert!(first.pub_date_millis.is_some());
        assert_eq!(first.persons.len(), 2);
        assert_eq!(first.persons[0].name, "Alice");
        assert_eq!(first.persons[1].name, "Bob & Co");
        assert_eq!(first.alternates.len(), 1);
        assert!(first.alternates[0].video);
        assert_eq!(first.alternates[0].bytes, 10485760);
        let second = &feed.items[1];
        assert_eq!(
            second.video_url.as_deref(),
            Some("https://cdn.example.com/ep2_hd.mp4")
        );
        assert_eq!(second.video_mime.as_deref(), Some("video/mp4"));
        assert_eq!(
            second.audio_url.as_deref(),
            Some("https://cdn.example.com/ep2_hd.mp4")
        );
        assert_eq!(second.duration_sec, 2530);
        let third = &feed.items[2];
        assert_eq!(third.audio_url, None);
        assert_eq!(third.video_url, None);
        assert!(third.chapters.is_empty());
    }

    #[test]
    fn golden_rss_fixture_matches_shared_contract() {
        // 与桌面 src/feed.rs、Android PodcastRssTest 共用 assets/rss/golden_*，
        // 防止三端 RSS 字段、时长、日期、章节或嘉宾口径漂移。
        let xml = include_str!("../../../assets/rss/golden_feed.xml");
        let expected: Value =
            serde_json::from_str(include_str!("../../../assets/rss/golden_expected.json")).unwrap();
        let feed = parse_feed(xml, 300).unwrap();
        let actual = serde_json::to_value(&feed).unwrap();
        assert_eq!(actual["title"], expected["title"]);
        assert_eq!(actual["description"], expected["description"]);
        assert_eq!(actual["imageUrl"], expected["imageUrl"]);
        let got_items = actual["items"].as_array().unwrap();
        let exp_items = expected["items"].as_array().unwrap();
        assert_eq!(got_items.len(), exp_items.len());
        let keys = [
            "guid",
            "title",
            "pubDateMillis",
            "durationSec",
            "audioUrl",
            "videoUrl",
            "description",
            "transcriptUrl",
            "chaptersUrl",
            "chapters",
            "persons",
            "alternates",
        ];
        for (i, (got, exp)) in got_items.iter().zip(exp_items).enumerate() {
            for key in keys {
                assert_eq!(got[key], exp[key], "item #{i} field {key}");
            }
        }
    }
}
