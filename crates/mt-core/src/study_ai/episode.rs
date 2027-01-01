//! 整集总结：累加器、广告区间合并、整集提示词与正文拼装。

use super::*;

/// 整集总结的累加器：真壳按块请求再合并（`ui.js:1154 merged`）。
///
/// 去重口径照抄：词按小写、短语按小写、难句按小写、要点/问题按原串、
/// 主题按「标题小写|取整起始秒」、广告按「取整起|取整止」。
#[derive(Clone, Debug, Default)]
pub struct EpisodeAcc {
    pub summary: Vec<String>,
    pub topics: Vec<Topic>,
    pub ads: Vec<Ad>,
    pub key_points: Vec<String>,
    pub vocabulary: Vec<VocabNote>,
    pub phrases: Vec<Phrase>,
    pub hard_sentences: Vec<HardSentence>,
    pub questions: Vec<String>,
}

impl EpisodeAcc {
    /// 从已缓存的整集结果恢复累积器（断点续做：已做完的块不再重算）。
    ///
    /// `summary` 在 `finish()` 里是空行连接的，这里按同一口径拆回段落，
    /// 续做后再 `finish()` 拼回去，结果与一次跑完逐字相同。
    pub fn restore(ep: &Episode) -> Self {
        Self {
            summary: if ep.summary.trim().is_empty() {
                Vec::new()
            } else {
                ep.summary.split("\n\n").map(|x| x.to_string()).collect()
            },
            topics: ep.topics.clone(),
            ads: ep.ads.clone(),
            key_points: ep.key_points.clone(),
            vocabulary: ep.vocabulary.clone(),
            phrases: ep.phrases.clone(),
            hard_sentences: ep.hard_sentences.clone(),
            questions: ep.questions.clone(),
        }
    }

    pub fn push(&mut self, part: Episode) {
        if !part.raw.is_empty() {
            self.summary.push(part.raw);
            return;
        }
        if !part.summary.is_empty() {
            self.summary.push(part.summary);
        }
        for t in part.topics {
            let Some(start) = t.start else { continue };
            if t.title.is_empty() {
                continue;
            }
            let k = format!("{}|{}", t.title.to_lowercase(), start.round() as i64);
            if self.topics.iter().any(|x| {
                x.start
                    .map(|s| format!("{}|{}", x.title.to_lowercase(), s.round() as i64) == k)
                    .unwrap_or(false)
            }) {
                continue;
            }
            self.topics.push(Topic {
                start: Some(start.round()),
                end: t.end.map(|e| e.round()),
                ..t
            });
        }
        for ad in part.ads {
            let (Some(start), Some(end)) = (ad.start, ad.end) else {
                continue;
            };
            if end <= start {
                continue;
            }
            let k = (start.round() as i64, end.round() as i64);
            if self.ads.iter().any(|x| {
                (
                    x.start.unwrap_or(-1.0).round() as i64,
                    x.end.unwrap_or(-1.0).round() as i64,
                ) == k
            }) {
                continue;
            }
            self.ads.push(Ad {
                start: Some(start),
                end: Some(end),
                label: ad.label,
            });
        }
        for p in part.key_points {
            if !p.is_empty() && !self.key_points.contains(&p) {
                self.key_points.push(p);
            }
        }
        for v in part.vocabulary {
            let k = v.word.to_lowercase();
            if !k.is_empty() && !self.vocabulary.iter().any(|x| x.word.to_lowercase() == k) {
                self.vocabulary.push(v);
            }
        }
        for p in part.phrases {
            let k = p.phrase.to_lowercase();
            if !k.is_empty() && !self.phrases.iter().any(|x| x.phrase.to_lowercase() == k) {
                self.phrases.push(p);
            }
        }
        for h in part.hard_sentences {
            let k = h.en.to_lowercase();
            if !k.is_empty() && !self.hard_sentences.iter().any(|x| x.en.to_lowercase() == k) {
                self.hard_sentences.push(h);
            }
        }
        for q in part.questions {
            if !q.is_empty() && !self.key_points.contains(&q) && !self.questions.contains(&q) {
                self.questions.push(q);
            }
        }
    }

    /// 收尾：摘要用空行连接，主题/广告按时间升序，各类截断（真壳 1255-1263）。
    pub fn finish(self) -> Episode {
        let mut topics = self.topics;
        topics.sort_by(|a, b| {
            a.start
                .unwrap_or(0.0)
                .partial_cmp(&b.start.unwrap_or(0.0))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        topics.truncate(24);
        let mut ads = self.ads;
        ads.sort_by(|a, b| {
            a.start
                .unwrap_or(0.0)
                .partial_cmp(&b.start.unwrap_or(0.0))
                .unwrap_or(std::cmp::Ordering::Equal)
        });
        let ads = merge_ad_ranges(ads);
        Episode {
            summary: self.summary.join("\n\n"),
            topics,
            ads: ads.into_iter().take(24).collect(),
            key_points: self.key_points,
            vocabulary: self.vocabulary.into_iter().take(30).collect(),
            phrases: self.phrases.into_iter().take(30).collect(),
            hard_sentences: self.hard_sentences.into_iter().take(20).collect(),
            questions: self.questions,
            raw: String::new(),
        }
    }
}

/// 相邻/重叠广告区间合并（真壳 `mergeAdRanges`：间隔 ≤ 3 秒视为一段）。
pub fn merge_ad_ranges(mut ads: Vec<Ad>) -> Vec<Ad> {
    ads.retain(|a| a.start.is_some() && a.end.is_some());
    ads.sort_by(|a, b| {
        a.start
            .unwrap_or(0.0)
            .partial_cmp(&b.start.unwrap_or(0.0))
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    let mut out: Vec<Ad> = Vec::new();
    for ad in ads {
        let (s, e) = (ad.start.unwrap_or(0.0), ad.end.unwrap_or(0.0));
        match out.last_mut() {
            Some(prev) if s <= prev.end.unwrap_or(0.0) + 3.0 => {
                if e > prev.end.unwrap_or(0.0) {
                    prev.end = Some(e);
                }
                if prev.label.is_empty() {
                    prev.label = ad.label;
                }
            }
            _ => out.push(ad),
        }
    }
    out
}

/// 整集总结的 system 提示词（真壳 1130-1149）。
pub fn episode_system(lang: &str) -> String {
    format!(
        "You are a podcast editor summarizing a transcript chunk for a Chinese-speaking listener. \
Return ONLY a JSON object, no markdown fences, with keys: summary (string in {lang}), \
topics (array of {{title, start, end, summary}}), ads (array of {{start, end, label}}), keyPoints (array of strings), \
vocabulary (array of {{word, phonetic, meaning, example, exampleZh, rootBreakdown, rootMeaning, sameRootWords, memoryHook}}), \
phrases (array of {{phrase, kind, meaning, example, exampleZh}}), \
hardSentences (array of {{en, zh, why}}), questions (array of strings). \
For topics: title and summary must be in {lang}; start/end must be copied from the [mm:ss] timestamps \
in the transcript, in \"mm:ss\" format; create 2-8 chronological topics covering the chunk, with no overlap. \
For ads: identify only explicit sponsor reads, host-read advertisements, ad breaks, or promo/discount endorsements; \
start/end must be copied from the [mm:ss] timestamps in the transcript, in \"mm:ss\" format; label must be a short \
{lang} description such as \"赞助口播\" or \"优惠码推广\"; return [] when there is no ad. \
Do not mark ordinary brand mentions outside an ad segment. \
For vocabulary root fields: use rootBreakdown (prefix + root + suffix with hyphens and Chinese gloss), rootMeaning (literal meaning), \
sameRootWords (up to 2 real English words {{word, meaning}} sharing the root), memoryHook (one short Chinese memory sentence). \
Never invent roots or etymology; leave those fields empty when unsure. \
For phrases: identify slang, idioms, phrasal verbs and fixed collocations that actually appear in this transcript chunk. \
kind must be exactly one of \"slang\", \"idiom\", \"phrasal verb\", \"collocation\"; phrase must be copied verbatim from the chunk; \
meaning and exampleZh must be in {lang}; do not duplicate single words already in vocabulary; at most 6 phrases. \
Write a faithful content summary; keyPoints should be substantive claims, examples or takeaways, not lesson meta. \
Keep vocabulary to at most 8 items."
    )
}

/// 整集总结的纯文本形态（真壳 `studyEpisodeText`，`ui.js` 的「复制总结」）。
///
/// 版式逐行照抄：`# 标题` / `## 内容摘要` / `## 广告点`（`MM:SS–MM:SS label`）/
/// `## 主题时间戳`（`[MM:SS] 标题 — 摘要`）/ `## 重点`。字段名兼容两套写法
/// （真壳驼峰 `keyPoints` 与我们早期蛇形 `key_points`），旧缓存也能复制出来。
pub fn episode_text(data: &serde_json::Value, title: &str) -> String {
    let text_of = |v: Option<&serde_json::Value>| -> String {
        match v {
            Some(serde_json::Value::String(s)) => s.trim().to_string(),
            Some(serde_json::Value::Null) | None => String::new(),
            Some(other) => other.to_string().trim().to_string(),
        }
    };
    let arr = |camel: &str, snake: &str| -> Vec<serde_json::Value> {
        data.get(camel)
            .or_else(|| data.get(snake))
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default()
    };
    let head = if title.trim().is_empty() {
        "当前单集"
    } else {
        title.trim()
    };
    let mut lines: Vec<String> = vec![format!("# {head}")];
    let summary = text_of(data.get("summary"));
    lines.push(String::new());
    lines.push("## 内容摘要".to_string());
    if !summary.is_empty() {
        lines.push(summary);
    }
    let ads = arr("ads", "ads");
    if !ads.is_empty() {
        lines.push(String::new());
        lines.push("## 广告点".to_string());
        for ad in ads {
            let start = ad.get("start").and_then(|v| v.as_f64()).unwrap_or(0.);
            let end = ad.get("end").and_then(|v| v.as_f64()).unwrap_or(0.);
            let label = ad
                .get("label")
                .and_then(|v| v.as_str())
                .map(|s| s.trim())
                .filter(|s| !s.is_empty())
                .unwrap_or("广告");
            lines.push(format!(
                "- {}–{} {}",
                crate::clock(start as f32),
                crate::clock(end as f32),
                label
            ));
        }
    }
    let topics = arr("topics", "topics");
    if !topics.is_empty() {
        lines.push(String::new());
        lines.push("## 主题时间戳".to_string());
        for topic in topics {
            // 与真壳 `studyClockSeconds` 同一套换算（数字秒 / `MM:SS` / `H:MM:SS`）
            let when = clock_seconds(topic.get("start").unwrap_or(&serde_json::Value::Null))
                .map(|s| crate::clock(s as f32));
            let name = topic
                .get("title")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
            let desc = text_of(topic.get("summary"));
            let mut line = String::from("- ");
            if let Some(w) = when.as_deref() {
                line.push_str(&format!("[{w}] "));
            }
            line.push_str(&name);
            if !desc.is_empty() {
                line.push_str(" — ");
                line.push_str(&desc);
            }
            lines.push(line);
        }
    }
    let points = arr("keyPoints", "key_points");
    if !points.is_empty() {
        lines.push(String::new());
        lines.push("## 重点".to_string());
        for point in points {
            let p = match &point {
                serde_json::Value::String(s) => s.trim().to_string(),
                other => other.to_string().trim().to_string(),
            };
            lines.push(format!("- {p}"));
        }
    }
    // 真壳最后 `.join('\n').trim()`：尾部空行不留
    lines.join("\n").trim_end().to_string()
}
