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
    // 每句的段尾（秒）：只用来给句尾的零时长词簇定上界（`end` 是毫秒，`endTime` 是秒）。
    let mut ends: Vec<f64> = Vec::new();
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
        let end = seg
            .get("end")
            .and_then(|x| x.as_f64())
            .or_else(|| {
                seg.get("endTime")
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
        ends.push(end);
    }
    if cues.is_empty() {
        None
    } else {
        normalize_words(&mut cues, &ends);
        Some(Doc { cues, audio_secs })
    }
}

/// 零时长词归一化。
///
/// 稿子里有一类零时长词：同一毫秒上挤着好几个词（`["I'm",491890,0] ["on",491890,0] ...`）。
/// 词级高亮按「起点已过的最后一个词」取当前词，同起点的簇只有最后一个词轮得到高亮，
/// 前面的词永远被跳过 —— 看上去就是下划线越过几个词直接落到簇尾，像是「不贴音频」。
/// 解析时把同一簇按 `[起点, 下一词起点)` 均分（句尾簇用段尾；段尾不大于起点时退到下一句起点）。
fn normalize_words(cues: &mut [Cue], ends: &[f64]) {
    let len = cues.len();
    for ci in 0..len {
        let cue_end = ends.get(ci).copied().unwrap_or(0.);
        let next_start = cues.get(ci + 1).map(|c| c.t);
        let ws = &mut cues[ci].words;
        let n = ws.len();
        let mut i = 0;
        while i < n {
            let s = ws[i].s;
            let mut j = i + 1;
            while j < n && ws[j].s == s {
                j += 1;
            }
            let any_zero = (i..j).any(|k| ws[k].e <= ws[k].s);
            if any_zero {
                let mut t_end = if j < n { ws[j].s } else { cue_end };
                if t_end <= s {
                    t_end = next_start.filter(|t| *t > s).unwrap_or(s + 0.4);
                }
                let span = t_end - s;
                if span > 0. {
                    let step = span / (j - i) as f64;
                    for (k, w) in ws[i..j].iter_mut().enumerate() {
                        w.s = s + step * k as f64;
                        w.e = s + step * (k + 1) as f64;
                    }
                }
            }
            i = j;
        }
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
                // 先解析再落盘：错误页 / 截断的响应解析不出来，落盘了只会让
                // `cached()` 以后每次都返回 None（文件却一直在），白占缓存位。
                let d = parse(&body);
                if d.is_some() {
                    let _ = fs::write(&path, &body);
                }
                d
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

    /// 同起点的零时长词簇：不能整簇被跳过，要按 [起点, 下一词起点) 均分，
    /// 这样逐词高亮才会依次经过簇里的每个词。
    #[test]
    fn zero_duration_cluster_is_spread_over_its_slot() {
        let raw = r#"{"audio_seconds": 60, "segments": [{"start": 59870, "end": 61450, "text": "It was on multiple seasons of Hymnium.",
            "words": [["It", 59870, 0], ["was", 59870, 160], ["on", 60030, 200], ["multiple", 60230, 460], ["seasons", 60690, 380], ["of", 61070, 160], ["Hymnium.", 61230, 220]]}]}"#;
        let doc = parse(raw).expect("样例稿要能解析");
        let w = &doc.cues[0].words;
        assert_eq!(w.len(), 7);
        assert!(
            (w[0].s - 59.87).abs() < 1e-6 && (w[0].e - 59.95).abs() < 1e-6,
            "均分前半"
        );
        assert!(
            (w[1].s - 59.95).abs() < 1e-6 && (w[1].e - 60.03).abs() < 1e-6,
            "均分后半"
        );
        assert!((w[2].s - 60.03).abs() < 1e-6, "后面的词原样不动");
        assert!(
            w.windows(2)
                .all(|p| p[0].s < p[1].s && p[0].e <= p[1].s + 1e-9),
            "归一化后起点严格递增、区间首尾相接"
        );
        // 逐词高亮按「起点已过的最后一个词」取词：59.88 → It、59.96 → was、60.04 → on。
        let now_at = |t: f64| w.iter().rposition(|x| x.s <= t);
        assert_eq!(now_at(59.88), Some(0));
        assert_eq!(now_at(59.96), Some(1));
        assert_eq!(now_at(60.04), Some(2));
    }

    /// 句尾簇（段尾 > 词起点）用段尾当上界；段尾不可用时退到下一句起点。
    #[test]
    fn trailing_cluster_uses_segment_end_or_next_cue() {
        let raw = r#"{"audio_seconds": 60, "segments": [
            {"start": 203900, "end": 2039760, "text": "and again.", "words": [["and", 2039600, 0], ["again.", 2039600, 160]]},
            {"start": 2040000, "end": 2042000, "text": "Hmm.", "words": [["Hmm.", 2040000, 0]]}]}"#;
        let doc = parse(raw).expect("样例稿要能解析");
        let w = &doc.cues[0].words;
        // 句子里的 [2039.6, 2039.76) 前两词均分（原本 and 零时长、again. 160ms）
        assert!((w[0].e - w[1].s).abs() < 1e-9 && w[0].e > w[0].s);
        assert!((w[1].s - 2039.68).abs() < 1e-6 && (w[1].e - 2039.76).abs() < 1e-6);
        // 末句单字零时长：end 为 0 → 退到 s + 0.4s，至少不是零长
        let last = &doc.cues[1].words[0];
        assert!(last.e > last.s);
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
