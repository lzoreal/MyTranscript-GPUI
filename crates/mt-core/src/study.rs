//! 生词本与间隔重复（SRS）：真壳「AI 学英语」插件 `study/engine.js` 的**纯逻辑**移植。
//!
//! 为什么放在 `mt-core`：状态机、调度公式、去重规则都是业务事实，必须能脱网脱窗单测；
//! 应用层只负责把它映射进存档、渲染成 UI。
//!
//! 与真壳逐条对齐的点：
//! - 词形归一 `clean`：只留 ASCII 字母与 `'`、`-`，去首尾符号，转小写；空串视为无效词。
//! - 三态 `learning / known / ignored`：`known`、`ignored` 不参与复习队列。
//! - 新词初值 `ease=2.5, interval=0, reps=0, lapses=0, due=now`，`status=learning`。
//! - 复习四档 `grade`：
//!   `0` 重来 → interval 归零、ease−0.2（下限 1.3）、lapses+1、10 分钟后到期；
//!   `1` 困难 → interval×1.2（至少 1 天）、ease−0.15；
//!   `2` 良好 → interval×ease；
//!   `3` 简单 → interval×ease×1.3（上次为 0 时取 2 天）、ease+0.15（上限 4）。
//!
//! `due` / `last_review` 都是**毫秒时间戳**（真壳用 `Date.now()`），由调用方传入「现在」，
//! 方便测试构造。

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

pub const STATUS_LEARNING: &str = "learning";
pub const STATUS_KNOWN: &str = "known";
pub const STATUS_IGNORED: &str = "ignored";

/// 一天多少毫秒（SRS 间隔单位）
const DAY_MS: u64 = 86_400_000;
/// 「重来」的复习间隔：10 分钟
const AGAIN_MS: u64 = 600_000;

/// 词形归一：真壳 `api.study.cleanWord`。
///
/// `"Hello," → "hello"`；`"don't" → "don't"`；全标点/数字返回 `None`（真壳返回空串）。
pub fn clean(raw: &str) -> Option<String> {
    let kept: String = raw
        .chars()
        .filter(|c| c.is_ascii_alphabetic() || *c == '\'' || *c == '-')
        .collect();
    let trimmed = kept.trim_matches(|c| c == '\'' || c == '-').to_lowercase();
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed)
    }
}

fn d_status() -> String {
    STATUS_LEARNING.to_string()
}

fn d_ease() -> f32 {
    2.5
}

/// 同根词（真壳 `sameRootWords: [{word, meaning}]`）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct RootWord {
    #[serde(default)]
    pub word: String,
    #[serde(default)]
    pub meaning: String,
}

/// 生词本一条。字段名与真壳 `studyVocab` 对齐（驼峰改蛇形），
/// 上下文四元组（`start/end/episode_id/show_slug/episode_title`）用来在生词本里回跳原句。
#[derive(Clone, Debug, Serialize, Deserialize, PartialEq)]
pub struct VocabItem {
    pub word: String,
    #[serde(default)]
    pub phonetic: String,
    #[serde(default)]
    pub meaning: String,
    #[serde(default)]
    pub example: String,
    #[serde(default)]
    pub example_zh: String,
    /// 来源标签（真壳 `source`：`本集` / `词卡` 等）
    #[serde(default)]
    pub source: String,
    /// 加入时间（毫秒）
    #[serde(default)]
    pub at: u64,
    #[serde(default = "d_status")]
    pub status: String,
    #[serde(default = "d_ease")]
    pub ease: f32,
    /// 当前间隔（天，可为小数；`0` 表示「还没排上」）
    #[serde(default)]
    pub interval: f32,
    #[serde(default)]
    pub reps: u32,
    #[serde(default)]
    pub lapses: u32,
    /// 下次到期（毫秒）
    #[serde(default)]
    pub due: u64,
    /// 最近一次复习（毫秒）
    #[serde(default)]
    pub last_review: u64,
    /// 原句起点（秒）
    #[serde(default)]
    pub start: f32,
    #[serde(default)]
    pub end: f32,
    #[serde(default)]
    pub episode_id: String,
    #[serde(default)]
    pub show_slug: String,
    #[serde(default)]
    pub episode_title: String,
    /// 词根拆解（真壳 `rootBreakdown`，如 `re- + port + -er`）
    #[serde(default)]
    pub root_breakdown: String,
    /// 词根字面意（真壳 `rootMeaning`）
    #[serde(default)]
    pub root_meaning: String,
    /// 同根词，最多 2 个
    #[serde(default)]
    pub same_root: Vec<RootWord>,
    /// 记忆钩子（真壳 `memoryHook`）
    #[serde(default)]
    pub memory_hook: String,
}

impl VocabItem {
    /// 新词初值（真壳 `studyAddVocab`）：`status=learning`、`ease=2.5`、`due=now`。
    pub fn new(word: impl Into<String>, now_ms: u64) -> Self {
        Self {
            word: word.into(),
            phonetic: String::new(),
            meaning: String::new(),
            example: String::new(),
            example_zh: String::new(),
            source: String::new(),
            at: now_ms,
            status: d_status(),
            ease: d_ease(),
            interval: 0.,
            reps: 0,
            lapses: 0,
            due: now_ms,
            last_review: 0,
            start: 0.,
            end: 0.,
            episode_id: String::new(),
            show_slug: String::new(),
            episode_title: String::new(),
            root_breakdown: String::new(),
            root_meaning: String::new(),
            same_root: Vec::new(),
            memory_hook: String::new(),
        }
    }

    /// 老档补齐：缺 status/ease/interval/reps/lapses/due 时按真壳的默认值补。
    fn normalize(&mut self) {
        if self.status.is_empty() {
            self.status = d_status();
        }
        if !self.ease.is_finite() || self.ease <= 0. {
            self.ease = d_ease();
        }
        if !self.interval.is_finite() || self.interval < 0. {
            self.interval = 0.;
        }
        if self.due == 0 {
            self.due = self.at;
        }
    }

    /// 复习四档（见模块注释）。`now_ms` 只影响 `due` / `last_review`，公式本身是纯的。
    pub fn grade(&mut self, grade: u8, now_ms: u64) {
        let ease = self.ease.max(1.3);
        let mut interval = self.interval.max(0.);
        match grade {
            0 => {
                interval = 0.;
                self.ease = (ease - 0.2).max(1.3);
                self.lapses += 1;
            }
            1 => {
                interval = if interval > 0. {
                    (interval * 1.2).round().max(1.)
                } else {
                    1.
                };
                self.ease = (ease - 0.15).max(1.3);
            }
            2 => {
                interval = if interval > 0. {
                    (interval * ease).round()
                } else {
                    1.
                };
            }
            _ => {
                interval = if interval > 0. {
                    (interval * ease * 1.3).round()
                } else {
                    2.
                };
                self.ease = (ease + 0.15).min(4.);
            }
        }
        self.interval = interval;
        self.reps += 1;
        self.last_review = now_ms;
        self.due = if interval > 0. {
            now_ms + (interval * DAY_MS as f32) as u64
        } else {
            now_ms + AGAIN_MS
        };
    }
}

/// 学习统计（真壳 `stats()`）：总数 / 已掌握 / 待复习 / 今天复习过
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Stats {
    pub total: usize,
    pub known: usize,
    pub due: usize,
    pub reviewed: usize,
}

/// 生词本 + 三态表。真壳分两个 localStorage key 存（`myt-study-vocab` / `myt-study-status`），
/// 这里合成一份存档，形状变化由 `store::migrate` 负责。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Study {
    #[serde(default)]
    pub vocab: Vec<VocabItem>,
    #[serde(default)]
    pub status: BTreeMap<String, String>,
}

impl Study {
    /// 读档后跑一次：补默认值，并把 vocab 里的 status 回填进三态表（真壳构造时同款）。
    pub fn normalize(&mut self) {
        let mut pairs: Vec<(String, String)> = Vec::new();
        for item in self.vocab.iter_mut() {
            item.normalize();
            if let Some(key) = clean(&item.word) {
                pairs.push((key, item.status.clone()));
            }
        }
        for (k, v) in pairs {
            self.status.entry(k).or_insert(v);
        }
    }

    /// 三态查询：查不到返回 `None`（真壳返回空串）。
    pub fn status_of(&self, raw: &str) -> Option<&str> {
        clean(raw).and_then(|k| self.status.get(&k).map(|s| s.as_str()))
    }

    /// 标状态（真壳 `markWord`）：`None` = 清掉这条三态；生词本里同词同步 `status`。
    pub fn mark(&mut self, raw: &str, next: Option<&str>) {
        let Some(key) = clean(raw) else { return };
        match next {
            Some(s) => {
                self.status.insert(key.clone(), s.to_string());
            }
            None => {
                self.status.remove(&key);
            }
        }
        let fallback = next.unwrap_or(STATUS_LEARNING).to_string();
        for item in self.vocab.iter_mut() {
            if clean(&item.word).as_deref() == Some(key.as_str()) {
                item.status = fallback.clone();
            }
        }
    }

    /// 加入生词本（真壳 `studyAddVocab`）：同词（忽略大小写）已存在则**不动**，返回 `false`；
    /// 新词插到队首并标成 `learning`，返回 `true`。
    pub fn add(&mut self, mut item: VocabItem) -> bool {
        let Some(key) = clean(&item.word) else {
            return false;
        };
        if self
            .vocab
            .iter()
            .any(|v| clean(&v.word).as_deref() == Some(key.as_str()))
        {
            return false;
        }
        item.status = d_status();
        item.normalize();
        let word = item.word.clone();
        self.vocab.insert(0, item);
        self.mark(&word, Some(STATUS_LEARNING));
        true
    }

    /// 该词是否已在生词本里（真壳 `inVocab`）
    pub fn in_vocab(&self, raw: &str) -> bool {
        clean(raw)
            .map(|k| {
                self.vocab
                    .iter()
                    .any(|v| clean(&v.word).as_deref() == Some(k.as_str()))
            })
            .unwrap_or(false)
    }

    /// 到期队列（真壳 `dueItems`）：三态不是 known/ignored，且 `due <= now`，按 `due` 升序。
    pub fn due_items(&self, now_ms: u64) -> Vec<&VocabItem> {
        let mut out: Vec<&VocabItem> = self
            .vocab
            .iter()
            .filter(|v| v.status != STATUS_KNOWN && v.status != STATUS_IGNORED && v.due <= now_ms)
            .collect();
        out.sort_by_key(|v| v.due);
        out
    }

    /// 复习一条：按词找 item、跑 `grade`、再把三态与 item 状态对齐。
    pub fn review(&mut self, raw: &str, grade: u8, now_ms: u64) -> bool {
        let Some(key) = clean(raw) else { return false };
        let Some(item) = self
            .vocab
            .iter_mut()
            .find(|v| clean(&v.word).as_deref() == Some(key.as_str()))
        else {
            return false;
        };
        item.grade(grade, now_ms);
        true
    }

    pub fn stats(&self, now_ms: u64) -> Stats {
        let midnight = now_ms - now_ms % DAY_MS;
        Stats {
            total: self.vocab.len(),
            known: self
                .vocab
                .iter()
                .filter(|v| v.status == STATUS_KNOWN)
                .count(),
            due: self.due_items(now_ms).len(),
            reviewed: self
                .vocab
                .iter()
                .filter(|v| v.last_review >= midnight && v.last_review > 0)
                .count(),
        }
    }

    /// 面板用：三态标签 → 中文（真壳 `wordStatusHTML` 的三个按钮）
    pub fn status_label(status: &str) -> &'static str {
        match status {
            STATUS_KNOWN => "已掌握",
            STATUS_IGNORED => "已忽略",
            _ => "学习中",
        }
    }

    /// 本集覆盖（真壳 `studyCoverage`）：本集出现过的词里有多少个已标「已掌握」。
    /// 词表由调用方给（cues 的逐词结果），这里只做集合运算。
    pub fn coverage<'a, I>(&self, words: I) -> Coverage
    where
        I: IntoIterator<Item = &'a str>,
    {
        let mut total = 0usize;
        let mut known = 0usize;
        let mut seen: Vec<String> = Vec::new();
        for raw in words {
            let Some(key) = clean(raw) else { continue };
            if seen.iter().any(|s| s == &key) {
                continue;
            }
            total += 1;
            if self.status.get(&key).map(|s| s.as_str()) == Some(STATUS_KNOWN) {
                known += 1;
            }
            seen.push(key);
        }
        Coverage { total, known }
    }

    /// 下一条会到期的词（真壳 `studyRenderReview` 里「今天清空了」用）。
    pub fn next_due(&self) -> Option<&VocabItem> {
        self.vocab
            .iter()
            .filter(|v| v.status != STATUS_KNOWN && v.status != STATUS_IGNORED && v.due > 0)
            .min_by_key(|v| v.due)
    }
}

/// 本集覆盖统计。`pct` 是四舍五入的百分比（真壳 `Math.round(known/total*100)`）。
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Coverage {
    pub total: usize,
    pub known: usize,
}

impl Coverage {
    pub fn pct(&self) -> u32 {
        if self.total == 0 {
            0
        } else {
            ((self.known as f64 / self.total as f64) * 100.).round() as u32
        }
    }
}

/// 到期时间的口语标签（真壳 `studyDueLabel`）：
/// 已过期/不可解析 → 「现在」/「未排期」，否则 N 分钟后 / N 小时后 / N 天后。
pub fn due_label(due: u64, now: u64) -> String {
    if due == 0 {
        return "未排期".to_string();
    }
    let diff = due as i64 - now as i64;
    if diff <= 0 {
        return "现在".to_string();
    }
    let mins = (diff as f64 / 60_000.).round() as i64;
    if mins < 60 {
        return format!("{mins} 分钟后");
    }
    let hours = (mins as f64 / 60.).round() as i64;
    if hours < 36 {
        return format!("{hours} 小时后");
    }
    format!("{} 天后", (hours as f64 / 24.).round() as i64)
}

/// 毫秒时间戳 → 本地日期（UTC）的年月日。导出 CSV 的文件名要用 `YYYY-MM-DD`（真壳同名）。
/// 用 Howard Hinnant 的 civil_from_days，省一个依赖，也方便单测。
pub fn ymd(ms: u64) -> (i64, u32, u32) {
    let days = (ms / DAY_MS) as i64;
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097; // [0, 146096]
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365; // [0, 399]
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100); // [0, 365]
    let mp = (5 * doy + 2) / 153; // [0, 11]
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32; // [1, 31]
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32; // [1, 12]
    (if m <= 2 { y + 1 } else { y }, m, d)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clean_keeps_letters_and_inner_marks() {
        assert_eq!(clean("Hello,").as_deref(), Some("hello"));
        assert_eq!(clean("don't").as_deref(), Some("don't"));
        assert_eq!(clean("—well-known!").as_deref(), Some("well-known"));
        assert_eq!(clean("  'quoted' ").as_deref(), Some("quoted"));
        assert_eq!(clean("123 !!"), None);
    }

    #[test]
    fn add_is_deduped_case_insensitively() {
        let mut st = Study::default();
        let mut a = VocabItem::new("Hello", 1000);
        a.phonetic = "/h/".into();
        assert!(st.add(a));
        assert!(!st.add(VocabItem::new("hello", 2000)), "同词不能进两次");
        assert!(st.in_vocab("HELLO"));
        assert_eq!(st.vocab.len(), 1);
        assert_eq!(st.status_of("hello"), Some(STATUS_LEARNING));
        // 新词插到队首
        assert!(st.add(VocabItem::new("world", 3000)));
        assert_eq!(st.vocab[0].word, "world");
    }

    #[test]
    fn grade_follows_official_srs_rules() {
        let now = 1_700_000_000_000u64;
        // 新词「重来」：interval 归零、ease−0.2、lapses+1、10 分钟后到期
        let mut it = VocabItem::new("x", now);
        it.grade(0, now);
        assert_eq!(it.interval, 0.);
        assert!((it.ease - 2.3).abs() < 1e-6);
        assert_eq!(it.lapses, 1);
        assert_eq!(it.due, now + AGAIN_MS);
        assert_eq!(it.reps, 1);

        // 「困难」：从 0 升到 1 天，ease 再 −0.15
        it.grade(1, now);
        assert_eq!(it.interval, 1.);
        assert!((it.ease - 2.15).abs() < 1e-6);
        assert_eq!(it.due, now + DAY_MS);

        // 「良好」：1 × 2.15 ≈ 2 天
        let ease = it.ease;
        it.grade(2, now);
        assert_eq!(it.interval, (1. * ease).round());

        // 「简单」：再乘 ease×1.3，ease 上限 4
        let ease2 = it.ease;
        let before = it.interval;
        it.grade(3, now);
        assert_eq!(it.interval, (before * ease2 * 1.3).round());
        assert!(it.ease <= 4.);
    }

    #[test]
    fn due_queue_skips_known_and_ignored() {
        let now = 1_700_000_000_000u64;
        let mut st = Study::default();
        st.add(VocabItem::new("a", now));
        st.add(VocabItem::new("b", now));
        st.add(VocabItem::new("c", now));
        st.mark("b", Some(STATUS_KNOWN));
        st.mark("c", Some(STATUS_IGNORED));
        let due = st.due_items(now);
        assert_eq!(due.len(), 1);
        assert_eq!(due[0].word, "a", "只有 learning 且到期的词进复习队列");
        assert_eq!(st.stats(now).total, 3);
        assert_eq!(st.stats(now).known, 1);
    }

    #[test]
    fn legacy_items_get_defaults() {
        // 老档：只有 word/meaning，没有 SRS 字段
        let raw = r#"{"vocab":[{"word":"Hello","meaning":"你好"}],"status":{}}"#;
        let mut st: Study = serde_json::from_str(raw).unwrap();
        st.normalize();
        let it = &st.vocab[0];
        assert_eq!(it.status, STATUS_LEARNING);
        assert!((it.ease - 2.5).abs() < 1e-6);
        assert_eq!(it.interval, 0.);
        assert_eq!(it.reps, 0);
        assert_eq!(st.status_of("hello"), Some(STATUS_LEARNING), "三态要回填");
    }

    #[test]
    fn due_label_matches_shell_wording() {
        let now = 1_700_000_000_000u64;
        assert_eq!(due_label(0, now), "未排期");
        assert_eq!(due_label(now - 1, now), "现在");
        assert_eq!(due_label(now + 600_000, now), "10 分钟后");
        assert_eq!(due_label(now + 90 * 60_000, now), "2 小时后");
        assert_eq!(due_label(now + 40 * 3_600_000, now), "2 天后");
    }

    #[test]
    fn ymd_matches_known_dates() {
        assert_eq!(ymd(0), (1970, 1, 1));
        assert_eq!(ymd(1_700_000_000_000), (2023, 11, 14));
        assert_eq!(ymd(1_766_000_000_000), (2025, 12, 17));
    }

    #[test]
    fn coverage_counts_distinct_known_words() {
        let now = 1_700_000_000_000u64;
        let mut st = Study::default();
        st.add(VocabItem::new("office", now));
        st.mark("office", Some(STATUS_KNOWN));
        let cov = st.coverage(["The", "Office", "office", "is", "big", "!"]);
        assert_eq!(cov.total, 4, "去重 + drop 掉非字母");
        assert_eq!(cov.known, 1);
        assert_eq!(cov.pct(), 25);
        assert_eq!(Study::default().coverage(Vec::<&str>::new()).pct(), 0);
    }
}
