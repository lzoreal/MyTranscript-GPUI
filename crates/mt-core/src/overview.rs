//! 单集 AI 概览卡：一句话总结 + 带时间戳的要点 + 提及（书 / 工具 / 人物 / 作品）。
//!
//! 纯逻辑：提示词构造、模型 JSON 解析、以及不依赖模型的本地「提及」启发式提取
//! （书名号《》、行内代码、URL 域名）。UI 和缓存都在 `src/app/overview.rs`。

use serde::{Deserialize, Serialize};

/// 概览里的一条要点（`at` 为秒，来自文字稿的真实时间戳）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct OvPoint {
    #[serde(default)]
    pub at: f64,
    #[serde(default)]
    pub text: String,
}

/// 节目里提到的一个实体；`kind` 是中文类别（书 / 工具 / 人物 / 作品 / 链接 / 其他）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Mention {
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub name: String,
}

/// 一集的概览结果。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Overview {
    #[serde(default)]
    pub one_line: String,
    #[serde(default)]
    pub points: Vec<OvPoint>,
    #[serde(default)]
    pub mentions: Vec<Mention>,
}

/// 概览的系统提示词。`lang` 为中文/English。
pub fn overview_system(lang: &str) -> String {
    format!(
        "你是资深播客编辑。请用{lang}根据节目名、单集标题、简介和逐句文字稿，给出一张单集概览卡。\n\
只输出一个 JSON 对象，不要任何解释或 Markdown 围栏，格式如下：\n\
{{\"one_line\":\"一句话概括整集（60 字以内）\",\"points\":[{{\"at\":\"mm:ss\",\"text\":\"要点（40 字以内）\"}}],\"mentions\":[{{\"kind\":\"书|工具|人物|作品|其他\",\"name\":\"名称\"}}]}}\n\
要求：\n\
1. one_line 必须具体，点出这一集的独特观点或故事，不要写“本期节目讨论了……”。\n\
2. points 给 3 到 5 条，按时间升序，at 必须是文字稿中真实出现的时间戳（mm:ss 或 h:mm:ss）。\n\
3. mentions 只列节目中明确提到的书名、工具/产品、人物、作品；没有就给空数组。"
    )
}

/// 把文字稿均匀抽样到 `limit` 行以内（保留头尾与真实时间戳）。
pub fn sample_lines(lines: &[(f64, String)], limit: usize) -> Vec<(f64, String)> {
    let clean: Vec<(f64, String)> = lines
        .iter()
        .filter_map(|(t, s)| {
            let s = s.trim();
            if s.is_empty() {
                None
            } else {
                Some((*t, s.to_string()))
            }
        })
        .collect();
    if clean.len() <= limit || limit == 0 {
        return clean;
    }
    let n = clean.len();
    let mut out = Vec::with_capacity(limit);
    for i in 0..limit {
        let idx = i * (n - 1) / (limit - 1).max(1);
        out.push(clean[idx].clone());
    }
    out
}

/// 概览请求的 user 串：节目信息 + `[mm:ss] 文本` 行。
pub fn overview_user(
    show: &str,
    title: &str,
    desc: &str,
    lines: &[(f64, String)],
    duration: f32,
) -> String {
    let mut s = String::new();
    s.push_str(&format!("节目：{}\n单集：{}\n", show.trim(), title.trim()));
    if duration > 0.0 {
        s.push_str(&format!(
            "时长：{}\n",
            crate::ask::clock_label(duration as f64)
        ));
    }
    let d = desc.trim();
    if !d.is_empty() {
        let mut cut = 300usize;
        while cut > 0 && !d.is_char_boundary(cut.min(d.len())) {
            cut -= 1;
        }
        s.push_str(&format!("简介：{}\n", &d[..cut.min(d.len())]));
    }
    s.push_str("逐句文字稿（[时间] 文本）：\n");
    for (t, text) in sample_lines(lines, 240) {
        s.push_str(&format!(
            "[{}] {}\n",
            crate::ask::clock_label(t.max(0.0)),
            text
        ));
    }
    s
}

/// 解析 `mm:ss` / `h:mm:ss` / 纯秒数字。
pub fn parse_clock(raw: &str) -> Option<f64> {
    let s = raw
        .trim()
        .trim_matches(|c| c == '[' || c == ']' || c == '(' || c == ')');
    if s.is_empty() {
        return None;
    }
    let mut secs = 0f64;
    let mut parts = 0u32;
    for p in s.split(':') {
        let v: f64 = p.trim().parse().ok()?;
        if v < 0.0 {
            return None;
        }
        secs = secs * 60.0 + v;
        parts += 1;
    }
    if parts == 0 { None } else { Some(secs) }
}

fn scrub(s: &str) -> String {
    let t = s.trim().trim_matches('*').trim();
    t.to_string()
}

fn mention_dedupe_key(kind: &str, name: &str) -> String {
    format!("{}|{}", kind.trim(), name.trim().to_lowercase())
}

/// 归一化类别：模型给的英文或同义词映射到几个固定中文类。
pub fn normalize_kind(kind: &str) -> String {
    let k = kind.trim().to_lowercase();
    match k.as_str() {
        "" | "other" | "其他" | "其他实体" => "其他".into(),
        "book" | "books" | "书" | "书籍" | "图书" | "paper" | "论文" => "书".into(),
        "tool" | "tools" | "工具" | "产品" | "product" | "software" | "软件" => "工具".into(),
        "person" | "people" | "人物" | "人名" => "人物".into(),
        "work" | "作品" | "movie" | "film" | "podcast" | "节目" | "音乐" => "作品".into(),
        "link" | "url" | "链接" => "链接".into(),
        _ => {
            if kind.trim().is_empty() {
                "其他".into()
            } else {
                kind.trim().chars().take(4).collect()
            }
        }
    }
}

/// 解析模型返回的概览 JSON；容忍 ```json 围栏和前后说明文字。
pub fn parse_overview(raw: &str) -> Result<Overview, String> {
    let start = raw
        .find('{')
        .ok_or_else(|| "模型没有返回 JSON".to_string())?;
    let end = raw
        .rfind('}')
        .ok_or_else(|| "模型返回的 JSON 不完整".to_string())?;
    if end <= start {
        return Err("模型返回的 JSON 不完整".into());
    }
    let v: serde_json::Value =
        serde_json::from_str(&raw[start..=end]).map_err(|e| format!("概览 JSON 解析失败：{e}"))?;
    let one_line = ["one_line", "summary", "tldr", "一句话"]
        .iter()
        .find_map(|k| v.get(*k).and_then(|x| x.as_str()))
        .map(scrub)
        .unwrap_or_default();
    let mut points: Vec<OvPoint> = v
        .get("points")
        .or_else(|| v.get("highlights"))
        .and_then(|a| a.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|p| {
                    if let Some(s) = p.as_str() {
                        let s = scrub(s);
                        return if s.is_empty() {
                            None
                        } else {
                            Some(OvPoint { at: 0.0, text: s })
                        };
                    }
                    let text = ["text", "point", "content", "t"]
                        .iter()
                        .find_map(|k| p.get(*k).and_then(|x| x.as_str()))
                        .map(scrub)?;
                    if text.is_empty() {
                        return None;
                    }
                    let at = p
                        .get("at")
                        .or_else(|| p.get("time"))
                        .or_else(|| p.get("t"))
                        .and_then(|x| x.as_f64().or_else(|| x.as_str().and_then(parse_clock)))
                        .unwrap_or(0.0);
                    Some(OvPoint {
                        at: at.max(0.0),
                        text,
                    })
                })
                .collect()
        })
        .unwrap_or_default();
    points.sort_by(|a, b| a.at.total_cmp(&b.at));
    points.truncate(8);

    let mut mentions: Vec<Mention> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    if let Some(arr) = v.get("mentions").and_then(|a| a.as_array()) {
        for m in arr {
            let (kind, name) = if let Some(s) = m.as_str() {
                ("".to_string(), scrub(s))
            } else {
                let name = ["name", "title", "text"]
                    .iter()
                    .find_map(|k| m.get(*k).and_then(|x| x.as_str()))
                    .map(scrub)
                    .unwrap_or_default();
                let kind = ["kind", "type", "category"]
                    .iter()
                    .find_map(|k| m.get(*k).and_then(|x| x.as_str()))
                    .map(normalize_kind)
                    .unwrap_or_default();
                (kind, name)
            };
            if name.is_empty() || name.chars().count() > 48 {
                continue;
            }
            let kind = if kind.is_empty() {
                "其他".to_string()
            } else {
                kind
            };
            if seen.insert(mention_dedupe_key(&kind, &name)) {
                mentions.push(Mention { kind, name });
            }
        }
    }
    mentions.truncate(12);

    if one_line.is_empty() && points.is_empty() {
        return Err("模型没有给出有效的概览内容".into());
    }
    Ok(Overview {
        one_line,
        points,
        mentions,
    })
}

fn take_host(url: &str) -> String {
    let rest = url.split_once("://").map(|(_, r)| r).unwrap_or(url);
    rest.split(['/', '?', '#'])
        .next()
        .unwrap_or("")
        .trim_start_matches("www.")
        .to_string()
}

/// 不依赖模型的「提及」启发式提取：书名号《》、行内代码 `x`、http(s) URL（取域名）。
/// 按出现顺序去重，最多 12 条。
pub fn extract_mentions(text: &str) -> Vec<Mention> {
    let mut out: Vec<Mention> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    let mut push = |out: &mut Vec<Mention>, kind: &str, name: String| {
        let name = name.trim().to_string();
        if name.is_empty() || name.chars().count() > 48 || out.len() >= 12 {
            return;
        }
        if seen.insert(mention_dedupe_key(kind, &name)) {
            out.push(Mention {
                kind: kind.to_string(),
                name,
            });
        }
    };

    // 1) 书名号《…》
    let mut rest = text;
    while let Some(i) = rest.find('《') {
        let after = &rest[i + '《'.len_utf8()..];
        let Some(j) = after.find('》') else { break };
        let inner = &after[..j];
        if !inner.is_empty() && !inner.contains(['\n', '\r', '《']) {
            push(&mut out, "书", inner.to_string());
        }
        rest = &after[j + '》'.len_utf8()..];
    }
    // 2) 行内代码 `…`
    let mut rest = text;
    while let Some(i) = rest.find('`') {
        let after = &rest[i + 1..];
        let Some(j) = after.find('`') else { break };
        let inner = after[..j].trim();
        if inner.chars().count() >= 2
            && inner.chars().count() <= 40
            && !inner.contains(['\n', '\r', '`'])
        {
            let (kind, name) = if inner.contains("://") {
                ("链接", take_host(inner))
            } else {
                ("工具", inner.to_string())
            };
            push(&mut out, kind, name);
        }
        rest = &after[j + 1..];
    }
    // 3) http(s) URL → 域名
    for scheme in ["https://", "http://"] {
        let mut rest = text;
        while let Some(i) = rest.find(scheme) {
            let after = &rest[i + scheme.len()..];
            let end = after
                .find(|c: char| {
                    c.is_whitespace()
                        || matches!(
                            c,
                            ')' | '(' | '，' | '。' | '、' | '）' | '"' | '\'' | '>' | '」' | '】'
                        )
                })
                .unwrap_or(after.len());
            let url = &after[..end];
            let host = take_host(url);
            if host.contains('.') && !host.contains(' ') {
                push(&mut out, "链接", host);
            }
            rest = &after[end..];
        }
    }
    out
}

/// 把概览卡导出为 Markdown：标题 + 引用块一句话 + 带 `[mm:ss]` 的要点 + 提及行。
pub fn to_markdown(title: &str, ov: &Overview) -> String {
    let mut s = String::new();
    let t = title.trim();
    if !t.is_empty() {
        s.push_str(&format!("## {t}\n\n"));
    }
    let one = ov.one_line.trim();
    if !one.is_empty() {
        s.push_str(&format!("> {one}\n\n"));
    }
    let mut any_point = false;
    for p in &ov.points {
        let text = p.text.trim();
        if text.is_empty() {
            continue;
        }
        any_point = true;
        s.push_str(&format!("- [{}] {}\n", crate::ask::clock_label(p.at), text));
    }
    if any_point {
        s.push('\n');
    }
    let mentions: Vec<String> = ov
        .mentions
        .iter()
        .filter(|m| !m.name.trim().is_empty())
        .map(|m| {
            let kind = m.kind.trim();
            if kind.is_empty() {
                m.name.trim().to_string()
            } else {
                format!("{kind} · {}", m.name.trim())
            }
        })
        .collect();
    if !mentions.is_empty() {
        s.push_str(&format!("提及：{}\n", mentions.join("、")));
    }
    s.trim_end().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn markdown_has_title_quote_points_and_mentions() {
        let ov = Overview {
            one_line: "一句话".into(),
            points: vec![
                OvPoint {
                    at: 65.0,
                    text: "要点一".into(),
                },
                OvPoint {
                    at: 0.0,
                    text: "  ".into(),
                },
            ],
            mentions: vec![
                Mention {
                    kind: "书".into(),
                    name: "设计心理学".into(),
                },
                Mention {
                    kind: String::new(),
                    name: "tokio".into(),
                },
            ],
        };
        let md = to_markdown("第 1 期", &ov);
        assert!(md.starts_with("## 第 1 期\n\n> 一句话\n\n"));
        assert!(md.contains("- [1:05] 要点一"));
        assert!(!md.contains("- [0:00]"));
        assert!(md.contains("提及：书 · 设计心理学、tokio"));
        assert!(!md.ends_with('\n'));
        assert_eq!(to_markdown("", &Overview::default()), "");
    }

    #[test]
    fn parse_json_with_fence_and_time_shapes() {
        let raw = "好的，这是概览：\n```json\n{\"one_line\":\"**讲 Rust 的异步生态**\",\"points\":[{\"at\":\"12:30\",\"text\":\"tokio 的调度模型\"},{\"at\":65,\"text\":\"Pin 与自引用\"},{\"at\":\"1:05\",\"text\":\"重复时间\"}],\"mentions\":[{\"kind\":\"book\",\"name\":\"《Rust 程序设计语言》\"},{\"kind\":\"tool\",\"name\":\"tokio\"},\"GPUI\",{\"kind\":\"tool\",\"name\":\"tokio\"}]}\n```";
        let ov = parse_overview(raw).expect("should parse");
        assert!(ov.one_line.contains("Rust 的异步生态"));
        assert_eq!(ov.points.len(), 3);
        assert_eq!(ov.points[0].at, 65.0);
        assert_eq!(ov.points[1].at, 65.0);
        assert_eq!(ov.points[2].at, 750.0);
        assert_eq!(ov.mentions.len(), 3);
        assert_eq!(ov.mentions[0].kind, "书");
        assert_eq!(ov.mentions[1].kind, "工具");
    }

    #[test]
    fn parse_rejects_garbage() {
        assert!(parse_overview("我不知道").is_err());
        assert!(parse_overview("{\"one_line\":\"\",\"points\":[]}").is_err());
    }

    #[test]
    fn extract_mentions_local() {
        let text = "他推荐了《设计心理学》，还提到 `tokio` 和 https://github.com/zed-industries/gpui 以及 《设计心理学》。";
        let ms = extract_mentions(text);
        assert!(ms.iter().any(|m| m.kind == "书" && m.name == "设计心理学"));
        assert!(ms.iter().any(|m| m.kind == "工具" && m.name == "tokio"));
        assert!(
            ms.iter()
                .any(|m| m.kind == "链接" && m.name == "github.com")
        );
        assert_eq!(ms.iter().filter(|m| m.name == "设计心理学").count(), 1);
    }

    #[test]
    fn sample_keeps_ends_and_user_has_clocks() {
        let lines: Vec<(f64, String)> = (0..1000)
            .map(|i| (i as f64 * 2.0, format!("line {i}")))
            .collect();
        let s = sample_lines(&lines, 10);
        assert_eq!(s.len(), 10);
        assert_eq!(s.first().unwrap().0, 0.0);
        assert!(s.last().unwrap().1 == "line 999");
        let u = overview_user("声东击西", "第 1 期", "简介", &lines, 2000.0);
        assert!(u.contains("[0:00] line 0"));
        assert!(u.contains("时长：33:20"));
    }
}
