//! 智能规则列表与节目分组：纯逻辑，不碰 IO。
//!
//! 规则 = 一组筛选条件（节目集合、时长、发布时间、收听状态、收藏、已下载、
//! 有文字稿、关键词）+ 排序 + 上限。应用层拿规则去过滤单集目录、生成队列，
//! 或作为顺序播放播完后的「自动续播」来源。

use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};

use crate::models::Episode;

/// 收听状态筛选。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RuleStatus {
    #[default]
    Any,
    /// 只选没听过的（没有进度记录）
    Unplayed,
    /// 只选听了一半的
    InProgress,
    /// 只选听完的
    Played,
}

impl RuleStatus {
    pub const ALL: [RuleStatus; 4] = [
        RuleStatus::Any,
        RuleStatus::Unplayed,
        RuleStatus::InProgress,
        RuleStatus::Played,
    ];

    pub fn label(self) -> &'static str {
        match self {
            RuleStatus::Any => "不限状态",
            RuleStatus::Unplayed => "未听",
            RuleStatus::InProgress => "在听",
            RuleStatus::Played => "已听",
        }
    }

    pub fn next(self) -> RuleStatus {
        let i = Self::ALL.iter().position(|s| *s == self).unwrap_or(0);
        Self::ALL[(i + 1) % Self::ALL.len()]
    }
}

/// 规则命中后的排序。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RuleSort {
    #[default]
    Newest,
    Oldest,
    Shortest,
    Longest,
}

impl RuleSort {
    pub const ALL: [RuleSort; 4] = [
        RuleSort::Newest,
        RuleSort::Oldest,
        RuleSort::Shortest,
        RuleSort::Longest,
    ];

    pub fn label(self) -> &'static str {
        match self {
            RuleSort::Newest => "最新优先",
            RuleSort::Oldest => "最早优先",
            RuleSort::Shortest => "短集优先",
            RuleSort::Longest => "长集优先",
        }
    }

    pub fn next(self) -> RuleSort {
        let i = Self::ALL.iter().position(|s| *s == self).unwrap_or(0);
        Self::ALL[(i + 1) % Self::ALL.len()]
    }
}

/// 一条智能规则（落盘到 `Saved.rules`）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct SmartRule {
    #[serde(default)]
    pub id: u32,
    #[serde(default)]
    pub name: String,
    /// 限定节目（slug 白名单）；空 = 所有已订阅节目
    #[serde(default)]
    pub shows: Vec<String>,
    /// 最短时长（分钟）；0 = 不限
    #[serde(default)]
    pub min_min: u32,
    /// 最长时长（分钟）；0 = 不限
    #[serde(default)]
    pub max_min: u32,
    /// 只看最近 N 天发布的单集；0 = 不限
    #[serde(default)]
    pub days: u32,
    #[serde(default)]
    pub status: RuleStatus,
    #[serde(default)]
    pub fav_only: bool,
    #[serde(default)]
    pub downloaded_only: bool,
    #[serde(default)]
    pub transcript_only: bool,
    /// 标题/简介关键词（大小写不敏感，多个词空格分隔，全部命中）
    #[serde(default)]
    pub kw: String,
    #[serde(default)]
    pub sort: RuleSort,
    /// 命中上限；0 = 不限
    #[serde(default)]
    pub limit: u32,
    /// 顺序队列播完后，自动从这条规则取下一集续播
    #[serde(default)]
    pub auto_next: bool,
    /// 已排除的单集 id（应用后手动剔除）
    #[serde(default)]
    pub excluded: Vec<String>,
}

impl SmartRule {
    /// 新规则默认值：「最近未听」小队列模板。
    pub fn preset(id: u32, name: &str) -> Self {
        Self {
            id,
            name: name.to_string(),
            status: RuleStatus::Unplayed,
            sort: RuleSort::Newest,
            limit: 5,
            ..Self::default()
        }
    }

    /// 一句话条件描述（队列页规则卡片副标题）。
    pub fn summary(&self) -> String {
        let mut out: Vec<String> = Vec::new();
        if self.shows.is_empty() {
            out.push("全部节目".into());
        } else {
            out.push(format!("{} 个节目", self.shows.len()));
        }
        if self.min_min > 0 || self.max_min > 0 {
            match (self.min_min, self.max_min) {
                (0, mx) => out.push(format!("≤{mx} 分钟")),
                (mn, 0) => out.push(format!("≥{mn} 分钟")),
                (mn, mx) => out.push(format!("{mn}–{mx} 分钟")),
            }
        }
        if self.days > 0 {
            out.push(format!("近 {} 天", self.days));
        }
        if self.status != RuleStatus::Any {
            out.push(self.status.label().into());
        }
        if self.fav_only {
            out.push("收藏".into());
        }
        if self.downloaded_only {
            out.push("已下载".into());
        }
        if self.transcript_only {
            out.push("有文字稿".into());
        }
        let kw = self.kw.trim();
        if !kw.is_empty() {
            out.push(format!("含“{}”", kw));
        }
        out.push(self.sort.label().into());
        if self.limit > 0 {
            out.push(format!("最多 {} 集", self.limit));
        }
        if self.auto_next {
            out.push("自动续播".into());
        }
        out.join(" · ")
    }

    /// 调「时间范围」：不限 → 7 天 → 30 天 → 90 天 → 不限
    pub fn cycle_days(&mut self) {
        self.days = match self.days {
            0 => 7,
            d if d < 30 => 30,
            d if d < 90 => 90,
            _ => 0,
        };
    }

    /// 调「时长档」：不限 → 20 分钟内 → 20–60 分钟 → 60 分钟以上 → 不限
    pub fn cycle_len(&mut self) {
        let (mn, mx) = (self.min_min, self.max_min);
        let next = match (mn, mx) {
            (0, 0) => (0, 20),
            (0, _) => (20, 60),
            (_, 60) if mn <= 20 => (60, 0),
            _ => (0, 0),
        };
        self.min_min = next.0;
        self.max_min = next.1;
    }
}

/// 节目分组（用户自建的播客库集合）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct ShowGroup {
    #[serde(default)]
    pub id: u32,
    #[serde(default)]
    pub name: String,
    /// 节目 slug 集合
    #[serde(default)]
    pub shows: Vec<String>,
}

/// 规则过滤所需的外部状态视图（应用层从 Library 拼）。
pub struct RuleCtx<'a> {
    /// 今天（年, 月, 日；UTC+8）
    pub today: (i32, u32, u32),
    /// 单集收听进度（秒）；无记录 = 没听过
    pub progress: &'a HashMap<String, f32>,
    pub favorites: &'a HashSet<String>,
    pub downloaded: &'a HashSet<String>,
    pub indexed: &'a HashSet<String>,
    /// 只考虑这些节目的单集（空 = 不过滤）
    pub subscribed_shows: &'a HashSet<String>,
}

/// 公历日期 → 自 1970-01-01 起的天数（Howard Hinnant 算法）。
pub fn days_from_civil(y: i32, m: u32, d: u32) -> i64 {
    let y = y as i64 - if m <= 2 { 1 } else { 0 };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let mp = if m > 2 { m as i64 - 3 } else { m as i64 + 9 };
    let doy = (153 * mp + 2) / 5 + d as i64 - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

/// 判断一集是否被规则命中（不含排除表与排序/上限）。
pub fn rule_matches(rule: &SmartRule, ep: &Episode, ctx: &RuleCtx) -> bool {
    if !rule.shows.is_empty() && !rule.shows.iter().any(|s| s == &ep.slug) {
        return false;
    }
    if !rule.shows.is_empty() || rule.days > 0 {
        // 只对已订阅节目生效（没有订阅表时不过滤）
        if !ctx.subscribed_shows.is_empty() && !ctx.subscribed_shows.contains(&ep.slug) {
            return false;
        }
    }
    let mins = ep.seconds / 60;
    if rule.min_min > 0 && mins < rule.min_min {
        return false;
    }
    if rule.max_min > 0 && mins > rule.max_min {
        return false;
    }
    if rule.days > 0 {
        let (y, m, d) = ep.stamp;
        if y <= 0 {
            return false;
        }
        let ep_day = days_from_civil(y, m, d);
        let today = days_from_civil(ctx.today.0, ctx.today.1, ctx.today.2);
        let age = today - ep_day;
        if age > rule.days as i64 {
            return false;
        }
    }
    let prog = ctx.progress.get(&ep.id).copied().unwrap_or(0.);
    let played = ep.seconds > 0 && prog >= ep.seconds as f32 * 0.92;
    match rule.status {
        RuleStatus::Any => {}
        RuleStatus::Unplayed => {
            if prog > 0.5 {
                return false;
            }
        }
        RuleStatus::InProgress => {
            if prog <= 0.5 || played {
                return false;
            }
        }
        RuleStatus::Played => {
            if !played {
                return false;
            }
        }
    }
    if rule.fav_only && !ctx.favorites.contains(&ep.id) {
        return false;
    }
    if rule.downloaded_only && !ctx.downloaded.contains(&ep.id) {
        return false;
    }
    if rule.transcript_only && !ctx.indexed.contains(&ep.id) {
        return false;
    }
    let kw = rule.kw.trim().to_lowercase();
    if !kw.is_empty() {
        let hay = format!("{} {}", ep.title, ep.desc).to_lowercase();
        if !kw.split_whitespace().all(|w| hay.contains(w)) {
            return false;
        }
    }
    !rule.excluded.iter().any(|x| x == &ep.id)
}

/// 应用规则：过滤 → 排序 → 截断上限，返回命中的单集 id（顺序即播放顺序）。
pub fn apply_rule(rule: &SmartRule, eps: &[Episode], ctx: &RuleCtx) -> Vec<String> {
    let mut hit: Vec<&Episode> = eps.iter().filter(|e| rule_matches(rule, e, ctx)).collect();
    match rule.sort {
        RuleSort::Newest => hit.sort_by_key(|e| std::cmp::Reverse(e.stamp)),
        RuleSort::Oldest => hit.sort_by_key(|e| e.stamp),
        RuleSort::Shortest => hit.sort_by_key(|e| e.seconds),
        RuleSort::Longest => hit.sort_by_key(|e| std::cmp::Reverse(e.seconds)),
    }
    if rule.limit > 0 {
        hit.truncate(rule.limit as usize);
    }
    hit.into_iter().map(|e| e.id.clone()).collect()
}

/// 同一节目的下一集：沿单集列表顺序（通常新→旧）在当前集之后找同节目、且
/// 带音频的单集。用于顺序队列播完后的「同节目连播」兜底；找不到返回 `None`。
pub fn next_in_same_show<'a>(episodes: &'a [Episode], current_id: &str) -> Option<&'a Episode> {
    let start = episodes.iter().position(|e| e.id == current_id)?;
    let slug = episodes[start].slug.as_str();
    episodes[start + 1..]
        .iter()
        .find(|e| e.slug == slug && !e.audio_url.is_empty())
}

/// 节目分组的应用：给定分组与全部已订阅节目 slug，返回组内节目 slug（保持原顺序）；
/// `None` 表示不过滤。
pub fn group_filter(group: Option<&ShowGroup>, slugs: &[String]) -> Vec<String> {
    match group {
        None => slugs.to_vec(),
        Some(g) => slugs
            .iter()
            .filter(|s| g.shows.iter().any(|x| x == *s))
            .cloned()
            .collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ep(id: &str, slug: &str, secs: u32, stamp: (i32, u32, u32)) -> Episode {
        Episode {
            id: id.into(),
            show: slug.into(),
            slug: slug.into(),
            title: format!("标题 {id}"),
            date: String::new(),
            stamp,
            seconds: secs,
            desc: if id == "kw" {
                "聊 Rust 与播客".into()
            } else {
                String::new()
            },
            audio_url: String::new(),
            transcript_url: String::new(),
            persons: vec![],
            video_url: String::new(),
            alternates: vec![],
            chapters: vec![],
            chapters_url: String::new(),
        }
    }

    struct Fixture {
        eps: Vec<Episode>,
        progress: HashMap<String, f32>,
        favs: HashSet<String>,
        dl: HashSet<String>,
        idx: HashSet<String>,
        subs: HashSet<String>,
    }

    impl Fixture {
        fn new() -> Self {
            Self {
                eps: vec![
                    ep("a", "s1", 600, (2026, 12, 18)),
                    ep("b", "s1", 1800, (2026, 12, 10)),
                    ep("c", "s2", 3600, (2026, 11, 1)),
                    ep("kw", "s2", 1200, (2026, 12, 19)),
                    ep("old", "s2", 900, (2025, 1, 1)),
                ],
                progress: HashMap::new(),
                favs: HashSet::new(),
                dl: HashSet::new(),
                idx: HashSet::new(),
                subs: ["s1", "s2"].iter().map(|s| s.to_string()).collect(),
            }
        }
        fn ctx(&self) -> RuleCtx<'_> {
            RuleCtx {
                today: (2026, 12, 19),
                progress: &self.progress,
                favorites: &self.favs,
                downloaded: &self.dl,
                indexed: &self.idx,
                subscribed_shows: &self.subs,
            }
        }
    }

    #[test]
    fn filters_by_show_duration_days_status_and_limit() {
        let f = Fixture::new();
        let mut r = SmartRule::preset(1, "最近未听");
        let hit = apply_rule(&r, &f.eps, &f.ctx());
        assert_eq!(hit, vec!["kw", "a", "b", "c", "old"]);
        // 限 2 集
        r.limit = 2;
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["kw", "a"]);
        // 只听 s1
        r.limit = 0;
        r.shows = vec!["s1".into()];
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["a", "b"]);
        // 时长 20–60 分钟
        r.shows.clear();
        r.cycle_len();
        r.cycle_len();
        assert_eq!((r.min_min, r.max_min), (20, 60));
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["kw", "b", "c"]);
        // 关键词
        r.min_min = 0;
        r.max_min = 0;
        r.kw = "rust".into();
        let got_kw = apply_rule(&r, &f.eps, &f.ctx());
        assert_eq!(got_kw, vec!["kw"], "got {got_kw:?}");
        // 最近 7 天（12-19 往前 7 天 = 12-12）
        r.kw.clear();
        r.sort = RuleSort::Shortest;
        r.cycle_days();
        assert_eq!(r.days, 7);
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["a", "kw"]);
        // 30 天
        r.cycle_days();
        assert_eq!(r.days, 30);
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["a", "kw", "b"]);
    }

    #[test]
    fn status_marks_and_exclusions() {
        let mut f = Fixture::new();
        f.progress.insert("a".into(), 600.);
        f.progress.insert("b".into(), 300.);
        let mut r = SmartRule::preset(2, "状态");
        r.status = RuleStatus::Unplayed;
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["kw", "c", "old"]);
        r.status = RuleStatus::InProgress;
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["b"]);
        r.status = RuleStatus::Played;
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["a"]);
        // 排除 + 收藏/下载/文字稿
        r.status = RuleStatus::Any;
        r.excluded = vec!["kw".into()];
        r.fav_only = true;
        f.favs.insert("b".into());
        f.favs.insert("kw".into());
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["b"]);
        r.fav_only = false;
        r.transcript_only = true;
        f.idx.insert("a".into());
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["a"]);
        r.transcript_only = false;
        r.downloaded_only = true;
        f.dl.insert("c".into());
        assert_eq!(apply_rule(&r, &f.eps, &f.ctx()), vec!["c"]);
    }

    #[test]
    fn next_in_same_show_follows_list_order_and_skips_unplayable() {
        let mut a = ep("a", "s1", 600, (2026, 12, 18));
        let b = ep("b", "s2", 600, (2026, 12, 17));
        let mut c = ep("c", "s1", 600, (2026, 12, 16));
        let mut d = ep("d", "s1", 600, (2026, 12, 15));
        a.audio_url = "https://cdn.example/a.mp3".into();
        c.audio_url.clear(); // 没音频的跳过，别切过去又静音停住
        d.audio_url = "https://cdn.example/d.mp3".into();
        let eps = vec![a, b.clone(), c, d];

        assert_eq!(
            next_in_same_show(&eps, "a").map(|e| e.id.as_str()),
            Some("d")
        );
        // 别的节目只有自己一集：没有下一集
        assert!(next_in_same_show(&eps, "b").is_none());
        // 从中间那集继续往后找同节目可播单集
        assert_eq!(
            next_in_same_show(&eps, "c").map(|e| e.id.as_str()),
            Some("d")
        );
        // 最后一集、以及不在列表里的单集
        assert!(next_in_same_show(&eps, "d").is_none());
        assert!(next_in_same_show(&eps, "missing").is_none());
    }

    #[test]
    fn summary_and_group_filter() {
        let mut r = SmartRule::preset(1, "x");
        r.auto_next = true;
        let s = r.summary();
        assert!(s.contains("未听") && s.contains("最新优先") && s.contains("最多 5 集"));
        assert!(s.contains("自动续播"));
        let slugs = vec!["a".to_string(), "b".to_string(), "c".to_string()];
        let g = ShowGroup {
            id: 1,
            name: "精选".into(),
            shows: vec!["c".into(), "a".into()],
        };
        assert_eq!(group_filter(None, &slugs), slugs);
        assert_eq!(group_filter(Some(&g), &slugs), vec!["a", "c"]);
    }
}
