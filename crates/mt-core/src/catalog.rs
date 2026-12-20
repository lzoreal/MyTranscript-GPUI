//! 目录解析与纯格式化：catalog.json / RSS 日期 / 时长显示。
//!
//! `parse_catalog()` 只吃 `serde_json::Value`，不碰文件系统；
//! 读哪个路径、读不到怎么回退由应用层的 `data::load()` 负责。

use std::sync::Arc;

use serde_json::Value;

use crate::models::{Alternate, Episode, Person, Show};

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Catalog {
    /// 渲染层每帧都要拿一份节目表；用 `Arc<[Show]>` 让 clone 变 O(1)。
    /// 只有 `merge` 真正新增节目时才重建一次切片。
    pub shows: Arc<[Show]>,
    pub episodes: Vec<Episode>,
    pub source: String,
}

impl Catalog {
    pub fn show(&self, slug: &str) -> Option<&Show> {
        self.shows.iter().find(|s| s.slug == slug)
    }

    pub fn of_show(&self, slug: &str) -> Vec<&Episode> {
        self.episodes.iter().filter(|e| e.slug == slug).collect()
    }

    /// 并进另一份目录（站内没有、但真壳订阅里有的节目）。
    /// 同 slug / 同 id 只保留先到的那份。
    pub fn merge(&mut self, extra: Catalog) {
        let add: Vec<Show> = extra
            .shows
            .iter()
            .filter(|s| !self.shows.iter().any(|x| x.slug == s.slug))
            .cloned()
            .collect();
        if !add.is_empty() {
            let mut merged = self.shows.to_vec();
            merged.extend(add);
            self.shows = merged.into();
        }
        for e in extra.episodes {
            if !self.episodes.iter().any(|x| x.id == e.id) {
                self.episodes.push(e);
            }
        }
        self.episodes.sort_by_key(|e| std::cmp::Reverse(e.stamp));
    }
}

/// 播客库卡片顺序：对齐真壳「我的播客」里已订阅列表的插入顺序
/// （真壳那份是 localStorage 里用户自己订阅的顺序，不是字母序）。
pub const LIB_ORDER: &[&str] = &[
    "how-we-made-your-mother",
    "crime-junkie",
    "office-ladies",
    "casefile-true-crime",
    "smartless",
    "99%-invisible",
    "the-rest-is-history",
    "algorithms-data-structures-programs",
    "programming-throwdown",
    "hidden-brain",
    "speaking-of-psychology",
    "the-psychology-of-your-20s",
    "the-aspiring-psychologist-podcast",
    "the-taproot-podcast",
    "the-daily",
];

/// 一集的 `podcast:person` 列表。字段名两种写法都认：`persons` / `person`。
fn parse_persons(e: &Value) -> Vec<Person> {
    let mut out = Vec::new();
    for key in ["persons", "person"] {
        if let Some(arr) = e.get(key).and_then(|x| x.as_array()) {
            for p in arr {
                let name = p
                    .get("name")
                    .and_then(|x| x.as_str())
                    .unwrap_or("")
                    .trim()
                    .to_string();
                if name.is_empty() {
                    continue;
                }
                out.push(Person {
                    name,
                    role: p
                        .get("role")
                        .and_then(|x| x.as_str())
                        .unwrap_or("")
                        .trim()
                        .to_string(),
                    group: p
                        .get("group")
                        .and_then(|x| x.as_str())
                        .unwrap_or("")
                        .trim()
                        .to_string(),
                });
            }
            if !out.is_empty() {
                break;
            }
        }
    }
    out
}

/// 一集的 `podcast:alternateEnclosure`。字段名两种写法都认。
fn parse_alternates(e: &Value) -> Vec<Alternate> {
    let mut out = Vec::new();
    for key in ["alternates", "alternateEnclosure", "alternate_enclosure"] {
        if let Some(arr) = e.get(key).and_then(|x| x.as_array()) {
            for a in arr {
                let kind = a
                    .get("type")
                    .and_then(|x| x.as_str())
                    .unwrap_or("")
                    .to_string();
                let uri = a
                    .get("uri")
                    .and_then(|x| x.as_str())
                    .or_else(|| a.get("url").and_then(|x| x.as_str()))
                    .unwrap_or("")
                    .to_string();
                let title = a
                    .get("title")
                    .and_then(|x| x.as_str())
                    .unwrap_or("")
                    .to_string();
                if uri.is_empty() && title.is_empty() {
                    continue;
                }
                out.push(Alternate {
                    video: kind.to_lowercase().contains("video"),
                    title,
                    kind,
                    bytes: a
                        .get("length")
                        .and_then(|x| x.as_u64())
                        .or_else(|| {
                            a.get("length")
                                .and_then(|x| x.as_str())
                                .and_then(|s| s.parse().ok())
                        })
                        .unwrap_or(0),
                    uri,
                });
            }
            if !out.is_empty() {
                break;
            }
        }
    }
    out
}

pub fn parse_catalog(v: &Value, path: &str) -> Option<Catalog> {
    let arr = v.get("shows")?.as_array()?;
    let mut shows = Vec::new();
    let mut episodes = Vec::new();
    for s in arr {
        let slug = s.get("slug")?.as_str()?.to_string();
        let name = clean_name(s.get("name")?.as_str()?);
        let desc = s
            .get("description")
            .and_then(|d| d.as_str())
            .unwrap_or("")
            .to_string();
        let categories: Vec<String> = s
            .get("categories")
            .and_then(|c| c.as_array())
            .map(|a| {
                a.iter()
                    .filter_map(|x| x.as_str().map(|s| s.to_string()))
                    .collect()
            })
            .unwrap_or_default();
        let episode_count = s.get("episode_count").and_then(|n| n.as_u64()).unwrap_or(0) as u32;
        let transcripts = s
            .get("transcript_count")
            .and_then(|n| n.as_u64())
            .unwrap_or(0) as u32;
        if let Some(list) = s.get("latest").and_then(|l| l.as_array()) {
            for e in list {
                let title = e
                    .get("title")
                    .and_then(|t| t.as_str())
                    .unwrap_or("未命名单集")
                    .to_string();
                let id = e
                    .get("id")
                    .and_then(|i| i.as_str())
                    .map(|s| s.to_string())
                    .unwrap_or_else(|| format!("{}-{}", slug, episodes.len()));
                // catalog 的 `directUrl` 只在能去掉跳转链时非空（14 档内置节目里 11 档是空串），
                // 真壳播放链路是 `directAudioUrl(ep.url) || ep.url`；这里直接落回 `url`，
                // 否则这些节目加载出来的单集 `audio_url` 为空，点播放只会变模拟进度不出声。
                let audio_url = e
                    .get("directUrl")
                    .and_then(|u| u.as_str())
                    .filter(|u| !u.trim().is_empty())
                    .or_else(|| e.get("url").and_then(|u| u.as_str()))
                    .unwrap_or("")
                    .to_string();
                let video_url = e
                    .get("videoUrl")
                    .or_else(|| e.get("video_url"))
                    .and_then(|u| u.as_str())
                    .unwrap_or("")
                    .to_string();
                let transcript_url = e
                    .get("transcript")
                    .and_then(|t| t.get("url"))
                    .and_then(|u| u.as_str())
                    .unwrap_or("")
                    .to_string();
                episodes.push(Episode {
                    id,
                    show: name.clone(),
                    slug: slug.clone(),
                    title,
                    date: short_date(e.get("date").and_then(|d| d.as_str()).unwrap_or("")),
                    stamp: stamp_of(e.get("date").and_then(|d| d.as_str()).unwrap_or("")),
                    seconds: e.get("duration").map(seconds_of).unwrap_or(0),
                    desc: e
                        .get("description")
                        .and_then(|d| d.as_str())
                        .unwrap_or("")
                        .to_string(),
                    audio_url,
                    transcript_url,
                    persons: parse_persons(e),
                    video_url,
                    alternates: parse_alternates(e),
                    chapters: Vec::new(),
                    chapters_url: String::new(),
                });
            }
        }
        let feed = s
            .get("feed")
            .and_then(|f| f.as_str())
            .unwrap_or("")
            .to_string();
        let art = s
            .get("artwork")
            .and_then(|a| a.as_str())
            .unwrap_or("")
            .to_string();
        shows.push(Show {
            slug,
            name,
            feed,
            desc,
            categories,
            episodes: episode_count,
            transcripts,
            art,
        });
    }
    episodes.sort_by_key(|e| std::cmp::Reverse(e.stamp));
    Some(Catalog {
        shows: shows.into(),
        episodes,
        source: path.to_string(),
    })
}

/// 读不到 catalog.json 时的内置演示数据：界面永远不是空的。
pub fn demo() -> Catalog {
    let seeds: [(&str, &str, &str); 6] = [
        ("99-invisible", "99% Invisible", "设计与被忽略的日常"),
        ("hidden-brain", "Hidden Brain", "行为与心理"),
        ("casefile", "Casefile True Crime", "真实犯罪"),
        (
            "programming-throwdown",
            "Programming Throwdown",
            "工程与语言",
        ),
        ("the-daily", "The Daily", "每日新闻"),
        ("office-ladies", "Office Ladies", "剧集重看"),
    ];
    let mut shows = Vec::new();
    let mut episodes = Vec::new();
    for (i, (slug, name, desc)) in seeds.iter().enumerate() {
        shows.push(Show {
            slug: slug.to_string(),
            name: name.to_string(),
            feed: format!("{}/feed.xml", slug),
            desc: desc.to_string(),
            categories: vec!["Society".into(), "Design".into()],
            episodes: 120 + i as u32 * 37,
            transcripts: 118 + i as u32 * 37,
            art: String::new(),
        });
        for j in 0..4 {
            episodes.push(Episode {
                id: format!("{}-{}", slug, j),
                show: name.to_string(),
                slug: slug.to_string(),
                title: format!("第 {} 集 · 一个关于 {} 的样本标题", 120 - j, name),
                date: format!("12月{}日", 11 - j),
                stamp: (2026, 12, 11 - j),
                seconds: 2400 + j * 300,
                desc: "演示数据：没有读到 catalog.json 时使用，界面保持可浏览。".into(),
                audio_url: String::new(),
                transcript_url: String::new(),
                persons: Vec::new(),
                video_url: String::new(),
                alternates: Vec::new(),
                chapters: Vec::new(),
                chapters_url: String::new(),
            });
        }
    }
    Catalog {
        shows: shows.into(),
        episodes,
        source: "demo".into(),
    }
}

// —— 日期与时长（真壳的显示口径）——

fn clean_name(raw: &str) -> String {
    raw.replace(" - Transcripts", "")
        .replace(" (Unofficial)", "")
        .trim()
        .to_string()
}

pub fn short_date(raw: &str) -> String {
    // 支持 ISO（2026-11-13T08:00:00Z）与 RSS（Wed, 30 Sep 2026 20:00:00 +0100）
    if raw.len() >= 10
        && raw.is_ascii()
        && raw.as_bytes()[4] == b'-'
        && let (Ok(m), Ok(d)) = (raw[5..7].parse::<u32>(), raw[8..10].parse::<u32>())
    {
        return format!("{}月{}日", m, d);
    }
    let parts: Vec<&str> = raw.split([' ', ',']).filter(|p| !p.is_empty()).collect();
    for i in 0..parts.len().saturating_sub(2) {
        if let (Ok(d), Some(m)) = (parts[i].parse::<u32>(), month_of(parts[i + 1])) {
            return format!("{}月{}日", m, d);
        }
    }
    raw.to_string()
}

fn month_of(token: &str) -> Option<u32> {
    match token.get(0..3)?.to_ascii_lowercase().as_str() {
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
}

/// 把日期统一成可排序的 (年, 月, 日)。
pub fn stamp_of(raw: &str) -> (i32, u32, u32) {
    if raw.len() >= 10
        && raw.is_ascii()
        && raw.as_bytes()[4] == b'-'
        && let (Ok(y), Ok(m), Ok(d)) = (
            raw[0..4].parse::<i32>(),
            raw[5..7].parse::<u32>(),
            raw[8..10].parse::<u32>(),
        )
    {
        return (y, m, d);
    }
    let parts: Vec<&str> = raw.split([' ', ',']).filter(|p| !p.is_empty()).collect();
    for i in 0..parts.len().saturating_sub(2) {
        if let (Ok(d), Some(m)) = (parts[i].parse::<u32>(), month_of(parts[i + 1])) {
            let y = parts[i + 2].parse::<i32>().unwrap_or(0);
            return (y, m, d);
        }
    }
    (0, 0, 0)
}

pub fn seconds_of(v: &Value) -> u32 {
    match v {
        Value::Number(n) => n.as_u64().unwrap_or(0) as u32,
        Value::String(s) => {
            let parts: Vec<u32> = s
                .split(':')
                .filter_map(|p| p.trim().parse::<u32>().ok())
                .collect();
            match parts.len() {
                3 => parts[0] * 3600 + parts[1] * 60 + parts[2],
                2 => parts[0] * 60 + parts[1],
                _ => s.parse::<u32>().unwrap_or(0),
            }
        }
        _ => 0,
    }
}

pub fn duration_label(seconds: u32) -> String {
    if seconds == 0 {
        return "—".into();
    }
    let m = seconds / 60;
    if m >= 60 {
        format!("{} 小时 {:02} 分", m / 60, m % 60)
    } else {
        format!("{} 分钟", m.max(1))
    }
}

pub fn clock(seconds: f32) -> String {
    let s = seconds.max(0.) as u32;
    // 真壳时间码：不足 1 小时是 00:42:28 的 mm:ss，超过就是 h:mm:ss
    if s >= 3600 {
        format!("{}:{:02}:{:02}", s / 3600, (s % 3600) / 60, s % 60)
    } else {
        format!("{:02}:{:02}", s / 60, s % 60)
    }
}

pub fn relative_day(date: &str) -> String {
    if date.is_empty() {
        "—".into()
    } else {
        date.to_string()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn iso_and_rss_dates_parse_the_same() {
        assert_eq!(short_date("2026-11-13T08:00:00Z"), "11月13日");
        assert_eq!(short_date("Wed, 30 Sep 2026 20:00:00 +0100"), "9月30日");
        assert_eq!(stamp_of("2026-11-13T08:00:00Z"), (2026, 11, 13));
        assert_eq!(stamp_of("Wed, 30 Sep 2026 20:00:00 +0100"), (2026, 9, 30));
        assert_eq!(stamp_of("nonsense"), (0, 0, 0));
    }

    #[test]
    fn malformed_non_ascii_dates_do_not_panic() {
        assert_eq!(short_date("二〇二六年十一月"), "二〇二六年十一月");
        assert_eq!(stamp_of("二〇二六年十一月"), (0, 0, 0));
        assert_eq!(stamp_of("2026年11月"), (0, 0, 0));
    }

    #[test]
    fn duration_accepts_number_and_colon_forms() {
        assert_eq!(seconds_of(&serde_json::json!(3723)), 3723);
        assert_eq!(seconds_of(&serde_json::json!("12:34")), 754);
        assert_eq!(seconds_of(&serde_json::json!("1:02:03")), 3723);
    }

    #[test]
    fn clock_and_duration_labels() {
        assert_eq!(clock(42.4), "00:42");
        assert_eq!(clock(3723.0), "1:02:03");
        assert_eq!(duration_label(0), "—");
        assert_eq!(duration_label(59), "1 分钟");
        assert_eq!(duration_label(3723), "1 小时 02 分");
    }

    #[test]
    fn catalog_parses_and_sorts_desc() {
        let v = serde_json::json!({
            "shows": [{
                "slug": "s1", "name": "S1 - Transcripts",
                "feed": "f", "artwork": "a",
                "latest": [
                    {"id": "e1", "title": "old", "date": "2026-01-01"},
                    {"id": "e2", "title": "new", "date": "2026-12-01"}
                ]
            }]
        });
        let cat = parse_catalog(&v, "test").expect("应能解析");
        assert_eq!(cat.shows[0].name, "S1");
        assert_eq!(cat.episodes[0].id, "e2", "按日期倒序");
        assert_eq!(cat.of_show("s1").len(), 2);
    }

    #[test]
    fn merge_drops_duplicates() {
        let mut a = demo();
        let n = a.episodes.len();
        a.merge(a.clone());
        assert_eq!(a.episodes.len(), n);
    }
    #[test]
    fn episode_description_is_not_truncated() {
        let body = "x".repeat(496);
        let v: Value = serde_json::from_str(&format!(
            r#"{{"shows":[{{"slug":"s","name":"S","feed":"https://e/x","description":"d","categories":[],"latest":[{{"id":"e1","title":"T","date":"Sun, 15 Nov 2026 11:00:00 +0000","duration":"00:42:28","description":"{}"}}]}}]}}"#,
            body
        ))
        .unwrap();
        let c = parse_catalog(&v, "mem").expect("catalog parses");
        assert_eq!(c.episodes[0].desc.chars().count(), 496);
    }
}
