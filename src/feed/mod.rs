//! RSS 解析与在线目录搜索。
//!
//! - `parse_feed()`：把 RSS/Atom 拉成 `CustomShow`（标题、封面、最近单集与音频地址）；
//! - `itunes_search()`：走 Apple Podcasts 的公开 Search API（`itunes.apple.com/search`），
//!   返回真实节目名、作者、feed 地址与封面，用来「在线搜索并添加」。
//!
//! 解析、在线抓取/榜单与电台目录分别位于本文件、`network.rs`、`radio.rs`。

use mt_core::models::CustomItem;

pub use mt_core::models::{Hit, Rank, Station};

mod network;
mod radio;
mod radio_live;

pub use network::*;
pub use radio::*;
pub use radio_live::*;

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
        return v.split('"').next().map(unescape);
    }
    let key = format!("{}='", attr);
    if let Some(j) = head.find(&key) {
        let v = &head[j + key.len()..];
        return v.split('\'').next().map(unescape);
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
    if raw.len() >= 10
        && raw.is_ascii()
        && raw.as_bytes()[4] == b'-'
        && let (Ok(m), Ok(d)) = (raw[5..7].parse::<u32>(), raw[8..10].parse::<u32>())
    {
        return format!("{}月{}日", m, d);
    }
    let parts: Vec<&str> = raw.split([' ', ',']).filter(|p| !p.is_empty()).collect();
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

/// 解析 RSS / Atom。`limit` 为 `Some(n)` 时只取最近 n 集（自建订阅落盘要控制体积），
/// `None` 解析全部 `<item>`（节目页「加载全部单集」用）。
pub fn parse_feed(xml: &str, feed_url: &str) -> ParsedFeed {
    parse_feed_impl(xml, feed_url, Some(30))
}

/// 全量解析（真壳 `parseFeed` 不截断：99% Invisible 842 集 / The Daily 数千集都要能加载）。
pub fn parse_feed_all(xml: &str, feed_url: &str) -> ParsedFeed {
    parse_feed_impl(xml, feed_url, None)
}

fn parse_feed_impl(xml: &str, feed_url: &str, limit: Option<usize>) -> ParsedFeed {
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
        if limit.is_some_and(|lim| items.len() >= lim) {
            break;
        }
        let seg = mt_core::text::clip_utf8(chunk, 20000);
        let it_title = tag_text(seg, "title").unwrap_or_else(|| "未命名单集".into());
        let raw_date = tag_text(seg, "pubDate")
            .or_else(|| tag_text(seg, "updated"))
            .or_else(|| tag_text(seg, "published"))
            .unwrap_or_default();
        let date = short_date(&raw_date);
        let stamp = mt_core::catalog::stamp_of(&raw_date);
        let guid = tag_text(seg, "guid").unwrap_or_default();
        let enc_url = attr_in(seg, "enclosure", "url").filter(|u| u.starts_with("http"));
        let link_audio = || -> Option<String> {
            let i = seg.find("<link")?;
            let rest = &seg[i..];
            let gt = rest.find('>')?;
            let head = &rest[..gt];
            if head.contains("audio") {
                attr_in(rest, "link", "href")
            } else {
                None
            }
        };
        let enc_type = attr_in(seg, "enclosure", "type").unwrap_or_default();
        let media_url = attr_in(seg, "media:content", "url").filter(|u| u.starts_with("http"));
        let media_type = attr_in(seg, "media:content", "type").unwrap_or_default();
        let is_video_ext = |u: &str| {
            let lower = u.split('?').next().unwrap_or(u).to_ascii_lowercase();
            [".mp4", ".m4v", ".webm", ".mov", ".mkv"]
                .iter()
                .any(|e| lower.ends_with(e))
        };
        let is_video = enc_type.to_ascii_lowercase().starts_with("video/")
            || media_type.to_ascii_lowercase().starts_with("video/")
            || enc_url.as_deref().is_some_and(is_video_ext)
            || media_url.as_deref().is_some_and(is_video_ext);
        let video_url = if is_video {
            enc_url
                .clone()
                .or_else(|| media_url.clone())
                .unwrap_or_default()
        } else {
            String::new()
        };
        let audio = enc_url
            .or_else(|| media_url.clone().filter(|_| is_video))
            .or_else(link_audio)
            .unwrap_or_default();
        let seconds = tag_text(seg, "itunes:duration")
            .map(|d| duration_secs(&d))
            .unwrap_or(0);
        let desc = tag_text(seg, "description")
            .or_else(|| tag_text(seg, "summary"))
            .map(|d| strip_tags(&d))
            .unwrap_or_default();
        // Podcasting 2.0 文档写 `url`，但 Podigee 等真实托管方普遍写 `href`；两种都收。
        let chapters_url = attr_in(seg, "podcast:chapters", "url")
            .or_else(|| attr_in(seg, "podcast:chapters", "href"))
            .unwrap_or_default();
        let inline_chapters = parse_psc_chapters(seg);
        let chapters = if inline_chapters.is_empty() {
            parse_podlove_chapters(seg)
        } else {
            inline_chapters
        };
        let transcript_url = transcript_url_in(seg);
        let persons = parse_persons_xml(seg);
        let alternates = parse_alternates_xml(seg);
        items.push(CustomItem {
            guid,
            title: strip_tags(&it_title),
            date,
            stamp,
            audio,
            video_url,
            seconds,
            desc,
            transcript_url,
            persons,
            alternates,
            chapters,
            chapters_url,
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

fn attr_in_head(head: &str, attr: &str) -> Option<String> {
    for q in ['"', '\''] {
        let key = format!("{}={}", attr, q);
        if let Some(j) = head.find(&key) {
            let v = &head[j + key.len()..];
            return v.split(q).next().map(unescape);
        }
    }
    None
}

/// 一集里可能挂多条 `<podcast:transcript>`（json / vtt / srt…）；优先 JSON，与真壳
/// `pickTranscript` 一致，其次第一条带 url 的。
fn transcript_url_in(seg: &str) -> String {
    let mut rest = seg;
    let mut first = String::new();
    while let Some(i) = rest.find("<podcast:transcript") {
        let tag = &rest[i..];
        let Some(end) = tag.find('>') else {
            break;
        };
        let head = &tag[..end];
        let url = attr_in_head(head, "url").unwrap_or_default();
        let typ = attr_in_head(head, "type").unwrap_or_default();
        if !url.is_empty() {
            if typ.to_ascii_lowercase().contains("json") {
                return url;
            }
            if first.is_empty() {
                first = url;
            }
        }
        rest = &tag[end + 1..];
    }
    first
}

/// `<podcast:person role="host" group="cast">Name</podcast:person>`（也兼容空心标签）。
fn parse_persons_xml(seg: &str) -> Vec<mt_core::models::Person> {
    let mut out = Vec::new();
    let mut rest = seg;
    while let Some(i) = rest.find("<podcast:person") {
        let tag = &rest[i..];
        let Some(end) = tag.find('>') else {
            break;
        };
        let head = &tag[..end];
        let self_closing = head.trim_end().ends_with('/');
        let role = attr_in_head(head, "role").unwrap_or_default();
        let group = attr_in_head(head, "group").unwrap_or_default();
        let mut name = attr_in_head(head, "name").unwrap_or_default();
        let mut consumed = end + 1;
        if !self_closing {
            let after = &tag[end + 1..];
            if let Some(close) = after.find("</podcast:person>") {
                if name.is_empty() {
                    name = unescape(&strip_tags(&after[..close]));
                }
                consumed = end + 1 + close + "</podcast:person>".len();
            }
        }
        if !name.trim().is_empty() {
            out.push(mt_core::models::Person {
                name: name.trim().to_string(),
                role,
                group,
            });
        }
        rest = &tag[consumed.min(tag.len())..];
        if rest.is_empty() {
            break;
        }
    }
    out
}

/// `<podcast:alternateEnclosure type=... title=... length=...><podcast:source uri="..."/></...>`。
fn parse_alternates_xml(seg: &str) -> Vec<mt_core::models::Alternate> {
    let mut out = Vec::new();
    let mut rest = seg;
    while let Some(i) = rest.find("<podcast:alternateEnclosure") {
        let tag = &rest[i..];
        let Some(end) = tag.find('>') else {
            break;
        };
        let head = &tag[..end];
        let typ = attr_in_head(head, "type").unwrap_or_default();
        let title = attr_in_head(head, "title")
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| typ.clone());
        let bytes = attr_in_head(head, "length")
            .and_then(|v| v.trim().parse::<u64>().ok())
            .unwrap_or(0);
        let self_closing = head.trim_end().ends_with('/');
        let mut consumed = end + 1;
        if !self_closing {
            let after = &tag[end + 1..];
            if let Some(close) = after.find("</podcast:alternateEnclosure>") {
                let body = &after[..close];
                if let Some(uri) =
                    attr_in(body, "podcast:source", "uri").filter(|u| !u.trim().is_empty())
                {
                    out.push(mt_core::models::Alternate {
                        video: typ.to_ascii_lowercase().contains("video"),
                        title,
                        kind: typ,
                        bytes,
                        uri,
                    });
                }
                consumed = end + 1 + close + "</podcast:alternateEnclosure>".len();
            }
        }
        rest = &tag[consumed.min(tag.len())..];
        if rest.is_empty() {
            break;
        }
    }
    out
}

/// 内联 Podlove Simple Chapters（`psc:chapter` / `podcast:chapter`），与移动端同口径：
/// 只保留带 start 与 title 的章节，按开始时间排序并按 `start|title` 去重。
fn parse_psc_chapters(seg: &str) -> Vec<mt_core::models::Chapter> {
    let lower = seg.to_ascii_lowercase();
    let mut out = Vec::new();
    for prefix in ["<psc:chapter", "<podcast:chapter"] {
        let mut rest = 0usize;
        while let Some(off) = lower[rest..].find(prefix) {
            let tag_start = rest + off;
            let Some(gt) = seg[tag_start..].find('>') else {
                break;
            };
            let head = &seg[tag_start..tag_start + gt];
            rest = tag_start + gt + 1;
            let start = attr_in_head(head, "start")
                .or_else(|| attr_in_head(head, "startTime"))
                .and_then(|raw| chapter_start_secs(&raw));
            let Some(start) = start.filter(|s| *s >= 0.0) else {
                continue;
            };
            let title = attr_in_head(head, "title").unwrap_or_default();
            let title = unescape(&strip_tags(title.trim()));
            if title.trim().is_empty() {
                continue;
            }
            out.push(mt_core::models::Chapter {
                start,
                title: title.trim().to_string(),
                img: None,
            });
        }
    }
    out.sort_by(|a, b| {
        a.start
            .partial_cmp(&b.start)
            .unwrap_or(std::cmp::Ordering::Equal)
            .then_with(|| a.title.to_lowercase().cmp(&b.title.to_lowercase()))
    });
    let mut seen = std::collections::HashSet::new();
    out.retain(|c| seen.insert(format!("{:.3}|{}", c.start, c.title.to_lowercase())));
    out
}

fn chapter_start_secs(raw: &str) -> Option<f32> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    if let Ok(n) = s.parse::<f32>() {
        return Some(n);
    }
    let parts: Vec<f32> = s
        .split(':')
        .map(|p| p.trim().parse::<f32>().ok())
        .collect::<Option<Vec<_>>>()?;
    match parts.len() {
        3 => Some(parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]),
        2 => Some(parts[0] * 60.0 + parts[1]),
        _ => None,
    }
}

/// 解析 feed 内嵌的 `<podlove:chapters>` JSON（Podcasting 2.0 真实章节）。
fn parse_podlove_chapters(seg: &str) -> Vec<mt_core::models::Chapter> {
    let Some(i) = seg.find("<podlove:chapters") else {
        return Vec::new();
    };
    let rest = &seg[i..];
    let Some(gt) = rest.find('>') else {
        return Vec::new();
    };
    let body = &rest[gt + 1..];
    let end = body.find("</podlove:chapters").unwrap_or(body.len());
    let json = body[..end]
        .trim()
        .trim_start_matches("<![CDATA[")
        .trim_end_matches("]]>")
        .trim();
    if json.is_empty() {
        return Vec::new();
    }
    serde_json::from_str::<Vec<mt_core::models::Chapter>>(json).unwrap_or_default()
}

#[cfg(test)]
mod tests {
    use super::network::parse_legacy_top;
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
    fn parses_legacy_itunes_top_with_collection_id() {
        let body = r#"{"feed":{"entry":[{"im:name":{"label":"声动早咖啡"},"im:artist":{"label":"声动活泼"},"category":{"attributes":{"label":"创业"}},"id":{"attributes":{"im:id":"1573189055"}},"im:image":[{"label":"https://img/60.png"},{"label":"https://img/170.png"}]}]}}"#;
        let rows = parse_legacy_top(body);
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].1, "1573189055");
        assert_eq!(rows[0].0.name, "声动早咖啡");
        assert_eq!(rows[0].0.artist, "声动活泼");
        assert_eq!(rows[0].0.genre, "创业");
        assert_eq!(rows[0].0.art, "https://img/170.png");
    }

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

    #[test]
    fn parse_feed_all_keeps_every_item_and_podcast20_fields() {
        let mut xml = String::from(r#"<rss version="2.0"><channel><title>Long Show</title>"#);
        for i in 0..42 {
            xml.push_str(&format!(
                r#"<item><title>Ep {i}</title>
                <guid isPermaLink="false">guid-{i}</guid>
                <pubDate>Mon, 09 Nov 2026 08:00:00 +0000</pubDate>
                <enclosure url="https://cdn.example/{i}.mp3" type="audio/mpeg"/>
                <itunes:duration>60</itunes:duration>
                <podcast:transcript url="https://cdn.example/{i}.json" type="application/json"/>
                <podcast:person role="host" group="cast">Host {i}</podcast:person>
                <podcast:alternateEnclosure type="audio/mpeg" title="Alt">
                  <podcast:source uri="https://alt.example/{i}.mp3"/>
                </podcast:alternateEnclosure></item>"#
            ));
        }
        xml.push_str("</channel></rss>");
        assert_eq!(parse_feed(&xml, "https://x/f.xml").items.len(), 30);
        let all = parse_feed_all(&xml, "https://x/f.xml");
        assert_eq!(all.items.len(), 42);
        assert_eq!(all.items[0].guid, "guid-0");
        assert_eq!(all.items[0].transcript_url, "https://cdn.example/0.json");
        assert_eq!(all.items[0].persons.len(), 1);
        assert_eq!(all.items[0].persons[0].name, "Host 0");
        assert_eq!(all.items[0].alternates.len(), 1);
        assert_eq!(all.items[0].alternates[0].title, "Alt");
        assert_eq!(all.items[0].stamp, (2026, 11, 9));
        let eps = to_custom("https://x/f.xml", all).episodes();
        assert_eq!(eps.len(), 42);
    }

    #[test]
    fn detects_video_enclosure_and_media_content() {
        let xml = r#"<rss><channel><title>V</title>
        <item><title>Enclosure</title>
          <enclosure url="https://cdn.example/v.mp4" type="video/mp4"/></item>
        <item><title>Media</title>
          <media:content url="https://cdn.example/m.webm" type="video/webm"/></item>
        <item><title>Audio</title>
          <enclosure url="https://cdn.example/a.mp3" type="audio/mpeg"/></item>
        </channel></rss>"#;
        let p = parse_feed(xml, "https://x/feed.xml");
        assert_eq!(p.items[0].video_url, "https://cdn.example/v.mp4");
        assert_eq!(p.items[0].audio, "https://cdn.example/v.mp4");
        assert_eq!(p.items[1].video_url, "https://cdn.example/m.webm");
        assert_eq!(p.items[1].audio, "https://cdn.example/m.webm");
        assert!(p.items[2].video_url.is_empty());
        let eps = to_custom("https://x/feed.xml", p).episodes();
        assert_eq!(eps[0].video_url, "https://cdn.example/v.mp4");
    }

    #[test]
    fn golden_rss_fixture_matches_shared_contract() {
        // 与 crates/mt-mobile/src/podcast.rs、Android PodcastRssTest 共用同一份 golden，
        // 任一端改字段/解析优先级都会被这条契约测试挡住。
        let xml = include_str!("../../assets/rss/golden_feed.xml");
        let expected: serde_json::Value =
            serde_json::from_str(include_str!("../../assets/rss/golden_expected.json")).unwrap();
        let parsed = parse_feed_all(xml, "https://example.com/feed.xml");
        assert_eq!(parsed.title, expected["title"].as_str().unwrap());
        assert_eq!(parsed.desc, expected["description"].as_str().unwrap());
        assert_eq!(parsed.art, expected["imageUrl"].as_str().unwrap());

        let exp_items = expected["items"].as_array().unwrap();
        assert_eq!(parsed.items.len(), exp_items.len());
        for (i, (item, exp)) in parsed.items.iter().zip(exp_items).enumerate() {
            assert_eq!(item.guid, exp["guid"].as_str().unwrap(), "guid #{i}");
            assert_eq!(item.title, exp["title"].as_str().unwrap(), "title #{i}");
            assert_eq!(item.date, exp["dateLabel"].as_str().unwrap(), "date #{i}");
            assert_eq!(
                item.stamp,
                (
                    exp["stamp"][0].as_i64().unwrap() as i32,
                    exp["stamp"][1].as_u64().unwrap() as u32,
                    exp["stamp"][2].as_u64().unwrap() as u32,
                ),
                "stamp #{i}"
            );
            assert_eq!(
                item.seconds as u64,
                exp["durationSec"].as_u64().unwrap(),
                "duration #{i}"
            );
            let optional = |v: &str| {
                if v.is_empty() {
                    serde_json::Value::Null
                } else {
                    serde_json::Value::String(v.to_string())
                }
            };
            assert_eq!(optional(&item.audio), exp["audioUrl"], "audioUrl #{i}");
            assert_eq!(optional(&item.video_url), exp["videoUrl"], "videoUrl #{i}");
            assert_eq!(
                item.desc,
                exp["description"].as_str().unwrap(),
                "description #{i}"
            );
            assert_eq!(
                optional(&item.transcript_url),
                exp["transcriptUrl"],
                "transcriptUrl #{i}"
            );
            assert_eq!(
                optional(&item.chapters_url),
                exp["chaptersUrl"],
                "chaptersUrl #{i}"
            );
            let chapters: Vec<serde_json::Value> = item
                .chapters
                .iter()
                .map(|c| serde_json::json!({"startSec": c.start as i64, "title": c.title}))
                .collect();
            assert_eq!(
                serde_json::Value::Array(chapters),
                exp["chapters"],
                "chapters #{i}"
            );
            let persons: Vec<serde_json::Value> = item
                .persons
                .iter()
                .map(|p| serde_json::json!({"name": p.name, "role": p.role, "group": p.group}))
                .collect();
            assert_eq!(
                serde_json::Value::Array(persons),
                exp["persons"],
                "persons #{i}"
            );
            let alternates: Vec<serde_json::Value> = item
                .alternates
                .iter()
                .map(|a| {
                    serde_json::json!({
                        "video": a.video,
                        "title": a.title,
                        "kind": a.kind,
                        "bytes": a.bytes,
                        "uri": a.uri,
                    })
                })
                .collect();
            assert_eq!(
                serde_json::Value::Array(alternates),
                exp["alternates"],
                "alternates #{i}"
            );
        }
    }

    #[test]
    fn long_multibyte_item_clips_on_char_boundary() {
        let mut xml = String::from(
            "<rss><channel><title>中文节目</title><item><title>长文单集</title><enclosure url=\"https://cdn.example/a.mp3\"/><description>",
        );
        // 8000 个汉字 = 24000 字节，20000 字节处正好落在汉字中间。
        xml.push_str(&"汉".repeat(8000));
        xml.push_str("</description></item></channel></rss>");
        let p = parse_feed(&xml, "https://x/feed.xml");
        assert_eq!(p.items.len(), 1);
        assert_eq!(p.items[0].date, "");
        assert_eq!(p.items[0].audio, "https://cdn.example/a.mp3");
    }
}
