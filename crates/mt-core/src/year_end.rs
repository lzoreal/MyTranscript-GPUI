//! 年度榜单档案（纯数据模型 / 解析 / 筛选）。
//!
//! 数据快照由 `scripts/build-year-end-lists.py` 生成，落在 `data/year-end-lists.json`。
//! 这里不做网络与文件 IO：只负责 schema 校验、兼容读取与筛选。
//! 新增字段必须先给 `#[serde(default)]`；语义变更时升 [`SCHEMA_VERSION`]。

use std::collections::{HashMap, HashSet};

use serde::{Deserialize, Serialize};

/// 当前客户端能读懂的运行时 schema 版本。
/// 读取时只接受 `1..=SCHEMA_VERSION`；更高版本由更新后的客户端处理，旧客户端回退到内置快照。
pub const SCHEMA_VERSION: u32 = 1;

fn default_schema() -> u32 {
    SCHEMA_VERSION
}

fn default_subject() -> String {
    "show".to_string()
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Archive {
    #[serde(default = "default_schema")]
    pub schema_version: u32,
    #[serde(default)]
    pub generated_at: String,
    #[serde(default)]
    pub lists: Vec<YearList>,
    #[serde(default)]
    pub shows: Vec<ArchiveShow>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct YearList {
    #[serde(default)]
    pub id: String,
    /// 发布媒体 / 机构（如 TIME、小宇宙、豆瓣）。
    #[serde(default)]
    pub outlet: String,
    #[serde(default)]
    pub year: i32,
    /// 原榜标题。
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub language: String,
    /// 榜单对象：`show`（默认）/ `episode` / `channel`。
    #[serde(default = "default_subject")]
    pub subject: String,
    /// `ranked` / `unranked` / `alphabetical`
    #[serde(default)]
    pub kind: String,
    /// `editorial` / `industry_award` / `platform_chart` / `audience_choice` / `genre_selection` / `audience_metric`
    #[serde(default)]
    pub source_type: String,
    /// `complete` / `partial`
    #[serde(default)]
    pub completeness: String,
    #[serde(default)]
    pub coverage: Coverage,
    #[serde(default)]
    pub note: String,
    #[serde(default)]
    pub sections: Vec<ListSection>,
}

#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Coverage {
    #[serde(default)]
    pub collected: u32,
    #[serde(default)]
    pub total: u32,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ListSection {
    /// 稳定分区键（`overall` 或原文小标题）。
    #[serde(default)]
    pub name: String,
    /// 面向展示的分区标题；`overall` 为空。
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub ranked: bool,
    #[serde(default)]
    pub entries: Vec<Entry>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    /// 原榜名次；不排名 / 字母序 / 未编号分榜为 `None`。
    #[serde(default)]
    pub rank: Option<u32>,
    /// 原榜上的写法（可能带副标题或季数）。
    #[serde(default)]
    pub name: String,
    /// 非节目对象的补充说明：单集所属节目、频道所属机构等。
    #[serde(default)]
    pub subtitle: String,
    /// 对应 `shows[].id`；单集 / 频道对象为空。
    #[serde(default)]
    pub show_id: String,
    /// 作品型条目：`episode` / `live_recording` / `guest` / `soundtrack`；普通节目条目为空。
    #[serde(default)]
    pub entry_type: String,
}

impl Entry {
    pub fn is_piece(&self) -> bool {
        !self.entry_type.is_empty() && self.entry_type != "show"
    }

    pub fn entry_type_label(&self) -> &'static str {
        entry_type_label(&self.entry_type)
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ArchiveShow {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub language: String,
    #[serde(default)]
    pub aliases: Vec<String>,
    #[serde(default)]
    pub feed_url: Option<String>,
    #[serde(default)]
    pub artwork: Option<String>,
    #[serde(default)]
    pub author: Option<String>,
    #[serde(default)]
    pub genre: Option<String>,
    #[serde(default)]
    pub episode_count: u32,
    #[serde(default)]
    pub apple_id: Option<u64>,
    #[serde(default)]
    pub apple_name: Option<String>,
    #[serde(default)]
    pub apple_url: Option<String>,
    /// `apple` 表示解析到 Apple 目录 / feed；其余按只读处理。
    #[serde(default)]
    pub resolution: String,
    #[serde(default)]
    pub resolution_note: String,
    /// `available` / `private` / `platform_only` / `feed_missing` / `feed_broken` / `unresolved` / `non_show` / `discontinued`
    #[serde(default)]
    pub feed_status: String,
    #[serde(default)]
    pub feed_status_note: String,
}

impl ArchiveShow {
    pub fn has_http_feed(&self) -> bool {
        self.feed_url
            .as_deref()
            .is_some_and(|u| u.starts_with("http://") || u.starts_with("https://"))
    }

    /// 旧快照没有 `feedStatus`：有 http feed 视为 available，否则 unresolved。
    pub fn effective_feed_status(&self) -> &str {
        if self.feed_status.is_empty() {
            if self.has_http_feed() {
                "available"
            } else {
                "unresolved"
            }
        } else {
            self.feed_status.as_str()
        }
    }

    pub fn feed_status_label(&self) -> &'static str {
        feed_status_label(self.effective_feed_status())
    }
}

impl Archive {
    /// 解析运行时快照；schema 版本高于当前客户端时拒绝，交给内置快照兜底。
    pub fn parse(text: &str) -> Option<Self> {
        let value: serde_json::Value = serde_json::from_str(text).ok()?;
        let version = value
            .get("schemaVersion")
            .and_then(serde_json::Value::as_u64)
            .unwrap_or(SCHEMA_VERSION as u64);
        if version == 0 || version > SCHEMA_VERSION as u64 {
            return None;
        }
        let mut archive: Archive = serde_json::from_value(value).ok()?;
        archive.schema_version = version as u32;
        Some(archive)
    }

    pub fn show_map(&self) -> HashMap<&str, &ArchiveShow> {
        self.shows.iter().map(|s| (s.id.as_str(), s)).collect()
    }

    /// 去重后的年份，从新到旧。
    pub fn years(&self) -> Vec<i32> {
        let mut seen = HashSet::new();
        let mut years: Vec<i32> = self
            .lists
            .iter()
            .map(|l| l.year)
            .filter(|y| seen.insert(*y))
            .collect();
        years.sort_unstable_by(|a, b| b.cmp(a));
        years
    }

    /// 按榜单出现顺序去重后的来源名称。
    pub fn outlets(&self) -> Vec<String> {
        let mut seen = HashSet::new();
        self.lists
            .iter()
            .filter(|l| seen.insert(l.outlet.clone()))
            .map(|l| l.outlet.clone())
            .collect()
    }

    pub fn entry_count(&self) -> usize {
        self.lists.iter().map(list_entry_count).sum()
    }

    pub fn unresolved_shows(&self) -> usize {
        self.shows.iter().filter(|s| !is_subscribable(s)).count()
    }
}

impl YearList {
    pub fn entry_count(&self) -> usize {
        self.sections.iter().map(|s| s.entries.len()).sum()
    }

    /// 榜单右侧的覆盖口径：完整原榜只报条数；不完整 / 部分收录补出 `已收录/原榜`。
    pub fn coverage_text(&self) -> String {
        let n = self.entry_count();
        if self.completeness == "partial"
            || self.coverage.total > self.coverage.collected && self.coverage.total > 0
        {
            let total = if self.coverage.total > 0 {
                self.coverage.total
            } else {
                n as u32
            };
            format!("{} / {} 条", self.coverage.collected, total)
        } else {
            format!("{n} 条")
        }
    }

    pub fn kind_label(&self) -> &'static str {
        kind_label(&self.kind)
    }

    pub fn language_label(&self) -> &'static str {
        language_label(&self.language)
    }

    pub fn source_type_label(&self) -> &'static str {
        source_type_label(&self.source_type)
    }

    pub fn subject_label(&self) -> &'static str {
        subject_label(&self.subject)
    }

    pub fn is_show_list(&self) -> bool {
        self.subject.is_empty() || self.subject == "show"
    }
}

impl ListSection {
    /// 分区展示标题：`overall` 没有标题，其余保留原文小标题。
    pub fn display_title(&self) -> Option<&str> {
        if self.name == "overall" || self.title.trim().is_empty() {
            None
        } else {
            Some(self.title.as_str())
        }
    }
}

/// 筛选条件；`None` 表示不限。
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct ArchiveFilter<'a> {
    pub year: Option<i32>,
    pub outlet: Option<&'a str>,
    pub language: Option<&'a str>,
    pub source_type: Option<&'a str>,
}

impl ArchiveFilter<'_> {
    pub fn matches(&self, list: &YearList) -> bool {
        self.year.is_none_or(|y| list.year == y)
            && self.outlet.is_none_or(|o| list.outlet == o)
            && self.language.is_none_or(|l| list.language == l)
            && self.source_type.is_none_or(|s| list.source_type == s)
    }
}

/// 保持快照顺序（年份降序、同年按来源顺序）返回命中的原榜。
pub fn filter_lists<'a>(archive: &'a Archive, filter: &ArchiveFilter<'_>) -> Vec<&'a YearList> {
    archive.lists.iter().filter(|l| filter.matches(l)).collect()
}

/// 只有 status 为 available（旧数据缺省时有 http feed）的节目才允许订阅；其余保留只读。
pub fn is_subscribable(show: &ArchiveShow) -> bool {
    show.has_http_feed() && show.effective_feed_status() == "available"
}

pub fn feed_status_label(status: &str) -> &'static str {
    match status {
        "available" => "订阅",
        "private" => "私有源",
        "platform_only" => "平台限定",
        "feed_missing" => "待查找",
        "feed_broken" => "源失效",
        "unresolved" => "待匹配",
        "non_show" => "作品条目",
        "discontinued" => "已停止更新",
        _ => "待匹配",
    }
}

pub fn entry_type_label(entry_type: &str) -> &'static str {
    match entry_type {
        "episode" => "单集作品",
        "live_recording" => "现场录音",
        "guest" => "嘉宾作品",
        "soundtrack" => "原创配乐",
        "" | "show" => "",
        _ => "其他作品",
    }
}

pub fn list_entry_count(list: &YearList) -> usize {
    list.entry_count()
}

pub fn kind_label(kind: &str) -> &'static str {
    match kind {
        "ranked" => "排名",
        "alphabetical" => "字母序",
        "unranked" => "不排名",
        _ => "原榜",
    }
}

pub fn language_label(lang: &str) -> &'static str {
    match lang {
        "zh" => "中文",
        "en" => "英文",
        "" => "未标注",
        _ => "其他",
    }
}

pub fn source_type_label(source_type: &str) -> &'static str {
    match source_type {
        "editorial" | "" => "媒体评选",
        "industry_award" => "行业奖项",
        "platform_chart" => "平台榜单",
        "audience_choice" => "听众选择",
        "genre_selection" => "类型精选",
        "audience_metric" => "受众数据",
        _ => "其他",
    }
}

pub fn subject_label(subject: &str) -> &'static str {
    match subject {
        "episode" => "单集",
        "channel" => "频道",
        _ => "节目",
    }
}

/// 原榜里排名的展示文本；不排名 / 字母序返回占位符。
pub fn rank_label(entry: &Entry, section: &ListSection, list: &YearList) -> String {
    if let Some(r) = entry.rank {
        return r.to_string();
    }
    if list.kind == "alphabetical" {
        return "·".to_string();
    }
    if section.ranked {
        return "–".to_string();
    }
    "·".to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"{
      "schemaVersion": 1,
      "generatedAt": "2026-12-24T00:00:00Z",
      "lists": [
        {"id":"a","outlet":"小宇宙","year":2025,"title":"2025 小宇宙年度播客","url":"https://example.com/a","language":"zh","kind":"unranked","sourceType":"audience_choice","completeness":"complete","coverage":{"collected":2,"total":2},"note":"","sections":[{"name":"年度新播客","title":"年度新播客","ranked":false,"entries":[{"rank":null,"name":"节目甲","showId":"s1"},{"rank":null,"name":"节目乙","showId":"s2"}]}]},
        {"id":"b","outlet":"TIME","year":2024,"title":"The 10 Best Podcasts of 2024","url":"https://example.com/b","language":"en","kind":"ranked","sourceType":"editorial","completeness":"complete","coverage":{"collected":1,"total":1},"note":"","sections":[{"name":"overall","title":"","ranked":true,"entries":[{"rank":1,"name":"Show A","showId":"s3"}]}]},
        {"id":"c","outlet":"BBC","year":2025,"title":"Partial","url":"","language":"en","kind":"unranked","completeness":"partial","coverage":{"collected":3,"total":10},"note":"仅收录公开摘要","sections":[{"name":"overall","title":"","ranked":false,"entries":[{"rank":null,"name":"Show B","showId":"s4"}]}]}
      ],
      "shows": [
        {"id":"s1","name":"节目甲","language":"zh","aliases":[],"feedUrl":"https://example.com/s1.xml","artwork":null,"author":"主播","genre":"文化","episodeCount":12,"appleId":1,"appleName":"节目甲","appleUrl":null,"resolution":"apple","resolutionNote":"exact"},
        {"id":"s2","name":"节目乙","language":"zh","aliases":[],"feedUrl":null,"artwork":null,"author":null,"genre":null,"episodeCount":0,"appleId":null,"appleName":null,"appleUrl":null,"resolution":"unresolved","resolutionNote":""},
        {"id":"s3","name":"Show A","language":"en"},
        {"id":"s4","name":"Show B","language":"en","feedUrl":"http://example.com/s4.xml"}
      ]
    }"#;

    #[test]
    fn parses_snapshot_and_tolerates_missing_optional_fields() {
        let a = Archive::parse(SAMPLE).expect("sample must parse");
        assert_eq!(a.schema_version, 1);
        assert_eq!(a.lists.len(), 3);
        assert_eq!(a.shows.len(), 4);
        // 旧快照没有 subject / subtitle 字段，按节目与空串兼容读取。
        assert!(
            a.lists
                .iter()
                .all(|l| l.subject == "show" && l.is_show_list())
        );
        assert!(a.lists[1].sections[0].entries[0].subtitle.is_empty());
        // s3 只有必填/默认字段，仍应被读取，缺省为不可订阅。
        let s3 = a.shows.iter().find(|s| s.id == "s3").unwrap();
        assert_eq!(s3.name, "Show A");
        assert!(!is_subscribable(s3));
        assert!(is_subscribable(
            a.shows.iter().find(|s| s.id == "s1").unwrap()
        ));
        assert_eq!(a.years(), vec![2025, 2024]);
        assert_eq!(a.outlets(), vec!["小宇宙", "TIME", "BBC"]);
        assert_eq!(a.entry_count(), 4);

        let m = a.show_map();
        assert_eq!(m.get("s2").map(|s| s.name.as_str()), Some("节目乙"));
    }

    #[test]
    fn rejects_newer_schema_and_zero_version() {
        assert!(Archive::parse(r#"{"schemaVersion":2,"lists":[],"shows":[]}"#).is_none());
        assert!(Archive::parse(r#"{"schemaVersion":0,"lists":[],"shows":[]}"#).is_none());
        // 缺省 schemaVersion 按当前版本兼容读取。
        let a = Archive::parse(r#"{"lists":[],"shows":[]}"#).unwrap();
        assert_eq!(a.schema_version, SCHEMA_VERSION);
    }

    #[test]
    fn filters_by_year_outlet_and_language_in_snapshot_order() {
        let a = Archive::parse(SAMPLE).unwrap();
        let all = filter_lists(&a, &ArchiveFilter::default());
        assert_eq!(
            all.iter().map(|l| l.id.as_str()).collect::<Vec<_>>(),
            vec!["a", "b", "c"]
        );
        let zh = filter_lists(
            &a,
            &ArchiveFilter {
                language: Some("zh"),
                ..Default::default()
            },
        );
        assert_eq!(zh.len(), 1);
        assert_eq!(zh[0].id, "a");
        let y25 = filter_lists(
            &a,
            &ArchiveFilter {
                year: Some(2025),
                language: Some("en"),
                ..Default::default()
            },
        );
        assert_eq!(
            y25.iter().map(|l| l.id.as_str()).collect::<Vec<_>>(),
            vec!["c"]
        );
        let time = filter_lists(
            &a,
            &ArchiveFilter {
                outlet: Some("TIME"),
                ..Default::default()
            },
        );
        assert_eq!(time.len(), 1);
        assert_eq!(time[0].title, "The 10 Best Podcasts of 2024");
        let audience = filter_lists(
            &a,
            &ArchiveFilter {
                source_type: Some("audience_choice"),
                ..Default::default()
            },
        );
        assert_eq!(
            audience.iter().map(|l| l.id.as_str()).collect::<Vec<_>>(),
            vec!["a"]
        );
        let editorial = filter_lists(
            &a,
            &ArchiveFilter {
                source_type: Some("editorial"),
                ..Default::default()
            },
        );
        assert_eq!(
            editorial.iter().map(|l| l.id.as_str()).collect::<Vec<_>>(),
            vec!["b"]
        );
        // 缺 sourceType 的旧快照按 editorial 展示，空串也可用于筛选。
        assert_eq!(a.lists[2].source_type_label(), "媒体评选");
        let legacy = filter_lists(
            &a,
            &ArchiveFilter {
                source_type: Some(""),
                ..Default::default()
            },
        );
        assert_eq!(
            legacy.iter().map(|l| l.id.as_str()).collect::<Vec<_>>(),
            vec!["c"]
        );
    }

    #[test]
    fn labels_and_coverage_follow_original_list_shape() {
        let a = Archive::parse(SAMPLE).unwrap();
        let bbc = &a.lists[2];
        assert_eq!(bbc.kind_label(), "不排名");
        assert_eq!(bbc.language_label(), "英文");
        assert_eq!(bbc.source_type_label(), "媒体评选");
        assert_eq!(a.lists[0].source_type_label(), "听众选择");
        assert_eq!(source_type_label("platform_chart"), "平台榜单");
        assert_eq!(source_type_label("industry_award"), "行业奖项");
        assert_eq!(source_type_label("genre_selection"), "类型精选");
        assert_eq!(source_type_label("audience_metric"), "受众数据");
        assert_eq!(source_type_label("unknown"), "其他");
        assert_eq!(bbc.coverage_text(), "3 / 10 条");
        assert_eq!(a.lists[1].coverage_text(), "1 条");
        assert_eq!(a.lists[0].sections[0].display_title(), Some("年度新播客"));
        assert_eq!(a.lists[1].sections[0].display_title(), None);
        let e = &a.lists[1].sections[0].entries[0];
        assert_eq!(rank_label(e, &a.lists[1].sections[0], &a.lists[1]), "1");
        let e2 = &a.lists[0].sections[0].entries[0];
        assert_eq!(rank_label(e2, &a.lists[0].sections[0], &a.lists[0]), "·");
    }

    #[test]
    fn feed_status_and_piece_type_are_backward_compatible() {
        let a = Archive::parse(SAMPLE).unwrap();
        let s1 = a.shows.iter().find(|s| s.id == "s1").unwrap();
        assert_eq!(s1.effective_feed_status(), "available");
        assert_eq!(s1.feed_status_label(), "订阅");
        let s2 = a.shows.iter().find(|s| s.id == "s2").unwrap();
        assert_eq!(s2.effective_feed_status(), "unresolved");
        assert_eq!(s2.feed_status_label(), "待匹配");
        // 有 URL 但状态非 available（如 feed_broken）仍不可订阅。
        let broken: ArchiveShow = serde_json::from_str(
            r#"{"id":"b1","name":"Broken","feedUrl":"https://example.com/broken.xml","feedStatus":"feed_broken","feedStatusNote":"HTTP 403"}"#,
        )
        .unwrap();
        assert!(!is_subscribable(&broken));
        assert_eq!(broken.feed_status_label(), "源失效");
        let unavailable: ArchiveShow = serde_json::from_str(
            r#"{"id":"p1","name":"Private","feedStatus":"private"}"#,
        )
        .unwrap();
        assert_eq!(unavailable.feed_status_label(), "私有源");
        assert_eq!(feed_status_label("platform_only"), "平台限定");
        assert_eq!(feed_status_label("feed_missing"), "待查找");
        assert_eq!(feed_status_label("discontinued"), "已停止更新");
        assert_eq!(feed_status_label("unknown"), "待匹配");
        // 旧条目没有 entryType：不是作品型条目。
        let plain: Entry = serde_json::from_str(r#"{"name":"Show A"}"#).unwrap();
        assert!(!plain.is_piece());
        assert_eq!(plain.entry_type_label(), "");
        let piece: Entry =
            serde_json::from_str(r#"{"name":"Episode","entryType":"episode"}"#).unwrap();
        assert!(piece.is_piece());
        assert_eq!(piece.entry_type_label(), "单集作品");
        assert_eq!(entry_type_label("live_recording"), "现场录音");
        assert_eq!(entry_type_label("guest"), "嘉宾作品");
        assert_eq!(entry_type_label("soundtrack"), "原创配乐");
        assert_eq!(entry_type_label("other"), "其他作品");
        assert!(ArchiveShow::default().feed_status.is_empty());
    }

    #[test]
    fn real_snapshot_is_valid_and_respects_invariants() {
        let text = include_str!("../../../data/year-end-lists.json");
        let a = Archive::parse(text).expect("bundled year-end snapshot must parse");
        assert_eq!(a.lists.len(), 143);
        assert_eq!(a.shows.len(), 1419);
        assert_eq!(a.entry_count(), 2776);
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "editorial")
                .count(),
            66
        );
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "platform_chart")
                .count(),
            33
        );
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "audience_choice")
                .count(),
            4
        );
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "industry_award")
                .count(),
            23
        );
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "genre_selection")
                .count(),
            10
        );
        assert_eq!(
            a.lists
                .iter()
                .filter(|l| l.source_type == "audience_metric")
                .count(),
            7
        );
        assert!(
            a.lists
                .iter()
                .all(|l| !l.source_type.is_empty() && l.source_type_label() != "其他"),
            "每份榜单都要有已知 sourceType"
        );
        let ids: HashSet<&str> = a.shows.iter().map(|s| s.id.as_str()).collect();
        for list in &a.lists {
            for sec in &list.sections {
                for e in &sec.entries {
                    if list.is_show_list() {
                        // 奖项/作品型条目（如 Webby Individual Episode）没有对应节目档案时保持只读，不伪造 showId。
                        if !e.show_id.is_empty() {
                            assert!(
                                ids.contains(e.show_id.as_str()),
                                "dangling showId {} in {}",
                                e.show_id,
                                list.id
                            );
                        }
                    } else {
                        assert!(
                            e.show_id.is_empty(),
                            "non-show entry should not point at a show: {} / {}",
                            list.id,
                            e.name
                        );
                    }
                }
            }
        }
        assert_eq!(a.lists.iter().filter(|l| l.subject == "episode").count(), 4);
        assert_eq!(a.lists.iter().filter(|l| l.subject == "channel").count(), 3);
        assert_eq!(subject_label("show"), "节目");
        assert_eq!(subject_label("episode"), "单集");
        assert_eq!(subject_label("channel"), "频道");
        assert!(
            a.lists
                .iter()
                .filter(|l| !l.is_show_list())
                .all(|l| l.subject_label() == subject_label(&l.subject))
        );
        assert!(a.unresolved_shows() > 0, "无订阅源的节目要保留只读");
        assert_eq!(
            a.shows.iter().filter(|s| is_subscribable(s)).count() + a.unresolved_shows(),
            a.shows.len()
        );
        assert_eq!(a.shows.iter().filter(|s| is_subscribable(s)).count(), 1363);
        assert_eq!(
            a.shows
                .iter()
                .filter(|s| s.feed_status == "feed_broken" && !is_subscribable(s))
                .count(),
            4
        );
        assert_eq!(
            a.shows
                .iter()
                .filter(|s| s.feed_status == "platform_only")
                .count(),
            24
        );
        assert_eq!(
            a.shows
                .iter()
                .filter(|s| s.feed_status == "private")
                .count(),
            13
        );
        assert_eq!(
            a.shows
                .iter()
                .filter(|s| s.feed_status == "feed_missing")
                .count(),
            15
        );
        assert!(
            a.shows
                .iter()
                .all(|s| !s.feed_status.is_empty() && s.feed_status_label() != "待匹配"
                    || s.feed_status == "unresolved")
        );
        let webby = a.lists.iter().find(|l| l.id == "webby-2026").unwrap();
        let pieces: Vec<&Entry> = webby
            .sections
            .iter()
            .flat_map(|sec| sec.entries.iter())
            .filter(|e| e.is_piece())
            .collect();
        assert_eq!(pieces.len(), 17, "Webby 作品型条目都要标 entryType");
        assert!(pieces.iter().all(|e| e.show_id.is_empty()));
        assert_eq!(
            pieces.iter().filter(|e| e.entry_type == "episode").count(),
            14
        );
        assert_eq!(
            pieces
                .iter()
                .filter(|e| e.entry_type == "live_recording")
                .count(),
            1
        );
        assert_eq!(
            pieces.iter().filter(|e| e.entry_type == "guest").count(),
            1
        );
        assert_eq!(
            pieces.iter().filter(|e| e.entry_type == "soundtrack").count(),
            1
        );
    }
}
