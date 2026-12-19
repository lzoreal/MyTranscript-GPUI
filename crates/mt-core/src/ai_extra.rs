//! AI 补齐的通用能力（纯逻辑）：生词释义、广告区间、把 AI 章节换算成时间轴。
//!
//! 本模块只拼提示词、解析模型返回、做合并/校验，不碰网络与文件；
//! 调用方在 `src/app/*` / `src/word.rs` 里发起请求并落缓存。
//! 所有解析都按「宁可漏、不误杀」和「先剥 JSON 再校验范围」的口径做，避免模型
//! 多说一句话或编一个越界时间就把整集时间轴弄乱。

use serde::{Deserialize, Serialize};

use crate::adscan::{AdRange, merge_ad_ranges};

/// AI 查词的一条义项。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct AiWordSense {
    #[serde(default)]
    pub pos: String,
    #[serde(default)]
    pub defs: Vec<String>,
}

/// AI 查词结果（与 `src/word.rs::Entry` 字段一一对应）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct AiWord {
    #[serde(default)]
    pub phonetic: String,
    #[serde(default)]
    pub senses: Vec<AiWordSense>,
    #[serde(default)]
    pub example: String,
    #[serde(default)]
    pub example_zh: String,
}

/// 生词释义的系统提示词。`lang` 用 `study_ai::lang_name` 的中文/英文名。
pub fn word_system(lang: &str) -> String {
    format!(
        "You are a concise bilingual learner dictionary for an English podcast learner. \
Explain ONE English word in {lang}. Return ONLY a JSON object, no markdown fences: \
{{\"phonetic\": string (IPA without slashes, may be empty), \
\"senses\": [{{\"pos\": short lowercase part of speech such as noun/verb/adj, \
\"defs\": [string in {lang}, max 2 short definitions per sense]}}], \
\"example\": one short natural English example sentence (may reuse the given context), \
\"example_zh\": that example translated into {lang}}}. \
Give 1-3 senses ordered by how the word is used in the provided context; merge near duplicates. \
Definitions must be accurate and tailored to the context, not copied from a full dictionary."
    )
}

/// 生词请求的 user 串：词 + 所在句子（可为空）。
pub fn word_user(word: &str, context: &str) -> String {
    if context.trim().is_empty() {
        format!("Word: {word}")
    } else {
        format!("Word: {word}\nContext sentence: {}", context.trim())
    }
}

fn clean_pos(s: &str) -> String {
    let t = s.trim().trim_end_matches('.').to_lowercase();
    // 模型有时写 "noun (n)" / "v."；只留短标签，空或过长就丢掉
    let head = t.split(['(', '/', ' ']).next().unwrap_or("").trim();
    if head.chars().count() <= 16 {
        head.to_string()
    } else {
        String::new()
    }
}

/// 解析 AI 查词结果。兼容 `senses` 与 `meanings` 两种形状；释义为空判失败。
pub fn parse_word(text: &str) -> Option<AiWord> {
    let raw = crate::llm::extract_json(text)?;
    let v: serde_json::Value = serde_json::from_str(&raw).ok()?;
    let ai = v.get("ai").and_then(|x| x.as_bool()).unwrap_or(true);
    if !ai {
        return None;
    }
    let phonetic = v
        .get("phonetic")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .trim_matches('/')
        .to_string();
    let senses_v = v
        .get("senses")
        .or_else(|| v.get("meanings"))
        .and_then(|x| x.as_array());
    let mut senses = Vec::new();
    if let Some(arr) = senses_v {
        for item in arr.iter().take(4) {
            let pos = clean_pos(
                item.get("pos")
                    .or_else(|| item.get("partOfSpeech"))
                    .and_then(|x| x.as_str())
                    .unwrap_or(""),
            );
            let mut defs = Vec::new();
            if let Some(d) = item.get("defs").or_else(|| item.get("definitions"))
                && let Some(arr) = d.as_array()
            {
                for x in arr.iter().take(2) {
                    if let Some(s) = x.as_str() {
                        let t = s.trim();
                        if !t.is_empty() {
                            defs.push(t.to_string());
                        }
                    } else if let Some(s) = x.get("definition").and_then(|x| x.as_str()) {
                        let t = s.trim();
                        if !t.is_empty() {
                            defs.push(t.to_string());
                        }
                    }
                }
            }
            if !defs.is_empty() && senses.len() < 4 {
                senses.push(AiWordSense { pos, defs });
            }
        }
    }
    if senses.is_empty() {
        return None;
    }
    let example = v
        .get("example")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    let example_zh = v
        .get("example_zh")
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    Some(AiWord {
        phonetic,
        senses,
        example,
        example_zh,
    })
}

/// 广告识别的系统提示词。
pub fn ads_system(lang: &str) -> String {
    format!(
        "You scan a podcast transcript for advertisement/sponsor breaks. \
The transcript lines are prefixed \"[mm:ss] \". \
Find sponsor reads, host-read ads, brand promotions, promo/discount codes, app/product pitches, \
and clearly promotional partner segments, including soft host-read ads that never say the word \"sponsored\". \
Do NOT mark: the show introducing itself, subscription/patron asks unless they are a paid sponsor segment, \
topic mentions of companies without a pitch, or news/interview content. Be conservative: if unsure, skip. \
Return ONLY a JSON object, no markdown fences: \
{{\"ads\":[{{\"start\":\"mm:ss\",\"end\":\"mm:ss\",\"why\": string in {lang} <= 24 characters}}]}}. \
Use the transcript timestamps, chronological, non-overlapping, each segment at least 4 seconds. \
If there are none, return {{\"ads\":[]}}."
    )
}

/// 广告识别的 user 串：总时长 + 带时间戳的逐句文本。
pub fn ads_user(duration: f32, lines: &[(f32, String)]) -> String {
    let mut out = format!(
        "Episode duration: {}\nTranscript:\n",
        crate::clock(duration.max(0.))
    );
    for (t, text) in lines {
        let ts = t;
        let text = text.trim();
        if text.is_empty() {
            continue;
        }
        out.push_str(&format!("[{}] {}\n", crate::clock(*ts), text));
    }
    out
}

fn parse_time(v: &serde_json::Value) -> Option<f32> {
    if let Some(n) = v.as_f64() {
        return if n >= 0. { Some(n as f32) } else { None };
    }
    let s = v.as_str()?.trim();
    if s.is_empty() {
        return None;
    }
    // 纯数字秒（可带 s 后缀）
    let t = s.trim_end_matches('s').trim();
    if let Ok(n) = t.parse::<f64>() {
        return if n >= 0. { Some(n as f32) } else { None };
    }
    // mm:ss / hh:mm:ss
    let mut parts = Vec::new();
    for p in s.split(':') {
        parts.push(p.trim().parse::<f64>().ok()?);
    }
    if parts.is_empty() || parts.len() > 3 || parts.iter().any(|x| *x < 0.) {
        return None;
    }
    let secs = match parts.as_slice() {
        [m, s] => m * 60. + s,
        [h, m, s] => h * 3600. + m * 60. + s,
        [s] => *s,
        _ => return None,
    };
    Some(secs as f32)
}

/// 解析 AI 广告区间：校验 JSON、时间格式、范围与时长，排序并做重叠合并。
/// 合法的空列表返回 `Ok(vec![])`；JSON 缺失或形状不对返回 `Err`，UI 才能区分
/// 「模型说没有广告」和「模型答坏了」。
pub fn parse_ads(text: &str, duration: f32) -> Result<Vec<AdRange>, String> {
    let raw =
        crate::llm::extract_json(text).ok_or_else(|| "模型没有返回广告区间 JSON。".to_string())?;
    let v: serde_json::Value =
        serde_json::from_str(&raw).map_err(|e| format!("广告区间 JSON 解析失败：{e}"))?;
    let arr = v
        .get("ads")
        .or_else(|| v.get("ranges"))
        .and_then(|x| x.as_array())
        .ok_or_else(|| "模型返回缺少 ads 数组。".to_string())?;
    let cap = if duration.is_finite() && duration > 0. {
        duration
    } else {
        f32::MAX
    };
    let mut out: Vec<AdRange> = Vec::new();
    for item in arr {
        let (Some(s), Some(e)) = (
            item.get("start").and_then(parse_time),
            item.get("end").and_then(parse_time),
        ) else {
            continue;
        };
        let start = s.clamp(0., cap);
        let end = e.clamp(0., cap);
        if end - start < 4. || end <= start {
            continue;
        }
        let why = item
            .get("why")
            .or_else(|| item.get("reason"))
            .or_else(|| item.get("label"))
            .and_then(|x| x.as_str())
            .unwrap_or("AI 识别为广告口播")
            .trim();
        let why: String = if why.is_empty() {
            "AI 识别为广告口播".to_string()
        } else {
            why.chars().take(42).collect()
        };
        out.push(AdRange {
            start,
            end,
            why,
            strong: false,
            ai: true,
            tag: "ad".into(),
        });
    }
    // 把模型给的区间先自己合并重叠，再与启发式结果去重合并
    let mut merged: Vec<AdRange> = Vec::new();
    out.sort_by(|a, b| a.start.total_cmp(&b.start).then(a.end.total_cmp(&b.end)));
    for r in out {
        if let Some(last) = merged.last_mut()
            && r.start <= last.end + 0.5
        {
            last.end = last.end.max(r.end);
            continue;
        }
        merged.push(r);
    }
    Ok(merge_ad_ranges(Vec::new(), merged)
        .into_iter()
        .take(8)
        .collect())
}

/// 把 AI 章节（cue 下标）换算成时间轴 `(秒, 标题)`，过滤越界/重复并保持时间升序。
/// 这是主章节浮层复用「学英语 → 整集 → 章节」缓存的唯一换算入口。
pub fn chapters_to_times(
    chapters: &[crate::study_ai::Chapter],
    cue_times: &[f32],
) -> Vec<(f32, String)> {
    let mut out: Vec<(f32, String)> = Vec::new();
    for c in chapters {
        let Some(&t) = cue_times.get(c.ci) else {
            continue;
        };
        let title = c.title.trim();
        let title = if title.is_empty() {
            "未命名章节"
        } else {
            title
        };
        if out.iter().any(|(at, _)| (at - t).abs() < 0.05) {
            continue;
        }
        out.push((t, title.to_string()));
    }
    out.sort_by(|a, b| a.0.total_cmp(&b.0));
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn word_parse_accepts_fences_and_meanings_alias() {
        let raw = "```json\n{\"phonetic\":\"/ˈhæŋ/\",\"meanings\":[{\"partOfSpeech\":\"verb.\",\"definitions\":[{\"definition\":\"to suspend\"},{\"definition\":\"to hang out\"}]}],\"example\":\"Hang on.\",\"example_zh\":\"稍等。\"}\n```";
        let w = parse_word(raw).expect("能解析");
        assert_eq!(w.phonetic, "ˈhæŋ");
        assert_eq!(w.senses[0].pos, "verb");
        assert_eq!(w.senses[0].defs.len(), 2);
        assert_eq!(w.example, "Hang on.");
        assert_eq!(w.example_zh, "稍等。");
    }

    #[test]
    fn word_parse_rejects_empty_or_garbage() {
        assert!(parse_word("{}").is_none());
        assert!(parse_word("没有 JSON").is_none());
        assert!(parse_word("{\"senses\":[]}").is_none());
    }

    #[test]
    fn ads_parse_times_and_filters_bad_ranges() {
        let raw = r#"{"ads":[
            {"start":"01:05","end":"02:10","why":"主机口播赞助"},
            {"start":200,"end":203,"why":"太短"},
            {"start":"bad","end":"03:00","why":"坏时间"},
            {"start":"05:00","end":"04:00","why":"倒挂"},
            {"start":"10:00","end":"11:15","why":"优惠码"}
        ]}"#;
        let list = parse_ads(raw, 1200.).expect("能解析");
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].start, 65.);
        assert_eq!(list[0].end, 130.);
        assert!(list[0].ai && !list[0].strong);
        assert_eq!(list[1].start, 600.);
    }

    #[test]
    fn ads_parse_empty_is_ok_and_garbage_is_err() {
        assert_eq!(parse_ads(r#"{"ads":[]}"#, 100.).unwrap(), Vec::new());
        assert!(parse_ads("我不会返回 JSON", 100.).is_err());
        assert!(parse_ads("{}", 100.).is_err());
    }

    #[test]
    fn chapters_map_cue_index_to_time_and_dedup() {
        use crate::study_ai::Chapter;
        let chs = vec![
            Chapter {
                ci: 2,
                title: "开场".into(),
                summary: String::new(),
            },
            Chapter {
                ci: 9,
                title: "越界".into(),
                summary: String::new(),
            },
            Chapter {
                ci: 2,
                title: "重复".into(),
                summary: String::new(),
            },
            Chapter {
                ci: 1,
                title: "".into(),
                summary: String::new(),
            },
        ];
        let times = vec![0., 12., 40., 80.];
        let out = chapters_to_times(&chs, &times);
        assert_eq!(
            out,
            vec![(12., "未命名章节".to_string()), (40., "开场".to_string())]
        );
    }
}
