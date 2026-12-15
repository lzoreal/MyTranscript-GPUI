//! 词级文字稿：读本地缓存，没有就后台拉一次（raw.githubusercontent 的 data 分支 JSON）。
//! 缓存目录 `%LOCALAPPDATA%\myt-gpui\transcripts\<guid>.json`，抓过一次就离线可用。

use std::fs;
use std::path::PathBuf;

use serde_json::Value;

use crate::data::Episode;

#[derive(Clone, Debug, Default)]
pub struct Word {
    pub text: String,
    pub s: f64,
    pub e: f64,
}

#[derive(Clone, Debug, Default)]
pub struct Cue {
    pub t: f64,
    pub en: String,
    pub zh: Option<String>,
    pub words: Vec<Word>,
}

#[derive(Clone, Debug, Default)]
pub struct Doc {
    pub cues: Vec<Cue>,
    pub audio_secs: f64,
}

pub fn cache_dir() -> PathBuf {
    let base = std::env::var("LOCALAPPDATA")
        .map(PathBuf::from)
        .unwrap_or_else(|_| std::env::temp_dir());
    let dir = base.join("myt-gpui").join("transcripts");
    let _ = fs::create_dir_all(&dir);
    dir
}

fn cache_path(id: &str) -> PathBuf {
    let safe: String = id
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    cache_dir().join(format!("{}.json", safe))
}

fn parse(raw: &str) -> Option<Doc> {
    let v: Value = serde_json::from_str(raw).ok()?;
    let audio_secs = v
        .get("audio_seconds")
        .and_then(|x| x.as_f64())
        .unwrap_or(0.);
    let mut cues = Vec::new();
    for seg in v.get("segments")?.as_array()? {
        let start = seg
            .get("start")
            .and_then(|x| x.as_f64())
            .or_else(|| {
                seg.get("startTime")
                    .and_then(|x| x.as_f64())
                    .map(|s| s * 1000.)
            })
            .unwrap_or(0.)
            / 1000.;
        let text = seg.get("text").and_then(|x| x.as_str()).unwrap_or("");
        let (en, zh) = match text.split_once('\n') {
            Some((a, b)) => (
                a.trim().to_string(),
                if b.trim().is_empty() {
                    None
                } else {
                    Some(b.trim().to_string())
                },
            ),
            None => (text.trim().to_string(), None),
        };
        if en.is_empty() {
            continue;
        }
        let mut words = Vec::new();
        if let Some(ws) = seg.get("words").and_then(|w| w.as_array()) {
            for w in ws {
                if let Some(arr) = w.as_array() {
                    let t = arr
                        .first()
                        .and_then(|x| x.as_str())
                        .unwrap_or("")
                        .to_string();
                    let s = arr.get(1).and_then(|x| x.as_f64()).unwrap_or(0.) / 1000.;
                    // 词表第三位是**时长**（真壳数据形如 ["It's",0,400]：
                    // `It's` 0ms 起、持续 400ms；下一个词 `June` 正好从 400 起）。
                    // 以前当成「结束时刻」解析，`e` 就全落在句首附近，逐词高亮一路
                    // 判定为「已读」，下划线永远停在这句最后一个词上。
                    let dur = arr.get(2).and_then(|x| x.as_f64()).unwrap_or(0.) / 1000.;
                    let e = if dur > 0. { s + dur } else { s };
                    if !t.is_empty() {
                        words.push(Word { text: t, s, e });
                    }
                }
            }
        }
        cues.push(Cue {
            t: start,
            en,
            zh,
            words,
        });
    }
    if cues.is_empty() {
        None
    } else {
        Some(Doc { cues, audio_secs })
    }
}

/// 同步读缓存；没有就返回 None（调用方再走 `fetch`）。
pub fn cached(ep: &Episode) -> Option<Doc> {
    let p = cache_path(&ep.id);
    let raw = fs::read_to_string(&p).ok()?;
    parse(&raw)
}

pub fn has_cache(ep: &Episode) -> bool {
    cache_path(&ep.id).exists()
}

/// 后台下载并解析，结果走 [`crate::events::AppEvent::Doc`]。
///
/// 事件带单集 id：换集之后迟到的旧稿在分发处被丢掉（以前靠把接收端置 `None` 作废）。
pub fn fetch(ep: &Episode, tx: std::sync::mpsc::Sender<crate::events::AppEvent>) {
    if ep.transcript_url.is_empty() {
        return;
    }
    let ep_id = ep.id.clone();
    let url = ep.transcript_url.clone();
    let path = cache_path(&ep.id);
    crate::task::spawn("transcript", move || {
        let got = ureq::get(&url)
            .timeout(std::time::Duration::from_secs(25))
            .call()
            .ok()
            .and_then(|r| {
                let mut body = String::new();
                use std::io::Read;
                r.into_reader().read_to_string(&mut body).ok().map(|_| body)
            });
        let doc = match got {
            Some(body) => {
                let _ = fs::write(&path, &body);
                parse(&body)
            }
            None => None,
        };
        let _ = tx.send(crate::events::AppEvent::Doc { ep: ep_id, doc });
    });
}

/// 演示用：没有网络也没有缓存时，至少让阅读页有内容。
///
/// 草稿只造一次（`OnceLock` 是纯不可变初始化闩，不持有可变全局状态）：阅读页每帧
/// 都要过一遍句子，`demo_cues()` 原来每帧重建一遍结构体，空档期白烧 CPU。
pub fn demo_cues() -> Doc {
    demo_doc().clone()
}

/// 借用版演示稿：`cues_ref()` 需要 `&[Cue]`，不能返回临时值。
pub fn demo_doc() -> &'static Doc {
    static DEMO: std::sync::OnceLock<Doc> = std::sync::OnceLock::new();
    DEMO.get_or_init(build_demo)
}

fn build_demo() -> Doc {
    let raw = [
        (
            "Design is everywhere in our lives, especially where we stopped noticing.",
            "设计无处不在，尤其是那些我们不再留意的地方。",
            0.,
        ),
        (
            "This is a show about the built world and the choices baked into it.",
            "这档节目讲的是被建造出来的世界，以及其中的取舍。",
            42.,
        ),
        (
            "Every curb, every sign, every door handle is an argument.",
            "每一道路缘、每一块标牌、每一个门把手，都是一次主张。",
            86.,
        ),
        (
            "We rarely ask who the city was designed for, and who it quietly excludes.",
            "我们很少问：这座城市为谁设计，又悄悄把谁排除在外。",
            124.,
        ),
        (
            "The best infrastructure disappears into habit, until the day it breaks.",
            "最好的基础设施会融进习惯里，直到坏掉的那一天。",
            168.,
        ),
    ];
    Doc {
        audio_secs: 240.,
        cues: raw
            .iter()
            .map(|(en, zh, t)| Cue {
                t: *t,
                en: en.to_string(),
                zh: Some(zh.to_string()),
                words: Vec::new(),
            })
            .collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 真壳字幕稿的词表是 `["It's", 0, 400]`：起点 + **时长**。
    /// 抬成 `(text, s, e)` 时必须是 `s + dur`，否则逐词高亮会一路判定「已读」。
    #[test]
    fn words_third_field_is_duration_not_end() {
        let raw = r#"{"audio_seconds": 60, "segments": [{"start": 0, "text": "It's June 1979.\n那是1979年6月。",
            "words": [["It's", 0, 400], ["June", 400, 300], ["1979.", 700, 680]]}]}"#;
        let doc = parse(raw).expect("样例稿要能解析");
        let w = &doc.cues[0].words;
        assert_eq!(w.len(), 3);
        assert_eq!(w[1].s, 0.4);
        assert!((w[1].e - 0.7).abs() < 1e-6, "e = s + dur");
        assert!((w[2].e - 1.38).abs() < 1e-6, "e = s + dur");
        assert!(
            w.windows(2).all(|p| p[0].e <= p[1].e + 1e-9),
            "结束时刻要单调"
        );
    }

    /// 缺 `words` 的老稿不能因为缺字段整句丢掉。
    #[test]
    fn segments_without_words_still_parse() {
        let raw = r#"{"segments": [{"start": 1234, "text": "Hello there.\n你好。"}]}"#;
        let doc = parse(raw).expect("老稿要能解析");
        assert_eq!(doc.cues.len(), 1);
        assert!((doc.cues[0].t - 1.234).abs() < 1e-6);
        assert!(doc.cues[0].words.is_empty());
        assert_eq!(doc.cues[0].zh.as_deref(), Some("你好。"));
    }
}
