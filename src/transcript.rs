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
    /// 这一句的语音结束时刻（解析段尾；缺失时用下一句起点或阅读时长估算）。
    pub end: f64,
    pub en: String,
    pub zh: Option<String>,
    pub words: Vec<Word>,
    /// 说话人 id（显式元数据：VTT `<v 名字>` / JSON `speaker`；缺失时由启发式推测）。
    pub speaker: Option<u16>,
}

#[derive(Clone, Debug, Default)]
pub struct Doc {
    pub cues: Vec<Cue>,
    pub audio_secs: f64,
    /// 按 id 升序的说话人名单（`按说话人浏览` 的 chips 用）。
    pub speakers: Vec<mt_core::speaker::SpeakerInfo>,
    /// true = 稿子没有任何说话人元数据，id 全是启发式推测。
    pub speaker_inferred: bool,
}

/// 给整集填 `Cue.speaker` 并汇总说话人名单。
fn assign_speakers(
    cues: &mut [Cue],
    labels: Vec<Option<String>>,
) -> (Vec<mt_core::speaker::SpeakerInfo>, bool) {
    let times: Vec<(f64, f64)> = cues.iter().map(|c| (c.t, c.end)).collect();
    let texts: Vec<String> = cues.iter().map(|c| c.en.clone()).collect();
    let m = mt_core::speaker::resolve(&labels, &times, &texts);
    for (c, id) in cues.iter_mut().zip(m.ids) {
        c.speaker = id;
    }
    (m.speakers, m.inferred)
}

pub fn cache_dir() -> PathBuf {
    // 跟存档同目录：正常运行时就是 `%LOCALAPPDATA%\myt-gpui\transcripts`；
    // 注入 `MYT_STATE_DIR` 验收时也落在靶子目录里，不碰用户真实缓存。
    let dir = crate::store::dir().join("transcripts");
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
    let mut labels: Vec<Option<String>> = Vec::new();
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
        labels.push(mt_core::speaker::json_speaker(seg));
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
            end,
            en,
            zh,
            words,
            speaker: None,
        });
        ends.push(end);
    }
    if cues.is_empty() {
        None
    } else {
        normalize_words(&mut cues, &ends);
        fill_missing_word_timings(&mut cues, &ends);
        let (speakers, speaker_inferred) = assign_speakers(&mut cues, labels);
        Some(Doc {
            cues,
            audio_secs,
            speakers,
            speaker_inferred,
        })
    }
}

/// 阅读时长估算的句尾收束（Folia `estimateLrcLineEndTime`）：长间奏里不让逐词高亮一路拖尾。
pub fn estimate_line_end(text: &str, start: f64, next_start: Option<f64>) -> f64 {
    let mut duration = next_start.map(|n| n - start).unwrap_or(5.).max(0.1);
    let reading = text.chars().count() as f64 * 0.5;
    if duration > reading + 2. && duration > 5. {
        duration = duration.min(reading + 2.);
    }
    start + duration
}

/// 给只有句级时间（没有词时间戳）的老稿补逐词时间（Folia `buildTimedWords`）：
/// 中文/日文/韩文按字（标点权重 0），拉丁文按空格词（权重 `1 + 长度×0.15`），
/// 总时长取活跃区 90%，每词至少 50ms，超出句尾时整体缩回。
pub fn build_timed_words(text: &str, start: f64, end: f64) -> Vec<Word> {
    let duration = (end - start).max(0.1);
    let mut tokens: Vec<(String, f64)> = Vec::new();
    let mut total_weight = 0.;
    for raw in text.split_whitespace().filter(|t| !t.is_empty()) {
        if raw.chars().any(is_cjk) {
            for ch in raw.chars() {
                let punct = matches!(
                    ch,
                    '，' | '。'
                        | '！'
                        | '？'
                        | '、'
                        | '：'
                        | '；'
                        | '"'
                        | '\''
                        | '）'
                        | '（'
                        | ','
                        | '.'
                        | '!'
                        | '?'
                        | ':'
                        | ';'
                );
                let w = if punct { 0. } else { 1. };
                tokens.push((ch.to_string(), w));
                total_weight += w;
            }
        } else {
            let w = 1. + raw.chars().count() as f64 * 0.15;
            tokens.push((raw.to_string(), w));
            total_weight += w;
        }
    }
    if tokens.is_empty() {
        return Vec::new();
    }
    if total_weight <= 0. {
        total_weight = 1.;
    }
    let per_weight = duration * 0.9 / total_weight;
    let mut words = Vec::with_capacity(tokens.len());
    let mut cursor = start;
    for (t, w) in &tokens {
        let d = (w * per_weight).max(0.05);
        words.push(Word {
            text: t.clone(),
            s: cursor,
            e: cursor + d,
        });
        cursor += if *w > 0. { w * per_weight } else { 0.05 };
    }
    if let Some(last) = words.last()
        && last.e > end
        && end > start
    {
        let scale = (end - start) / (last.e - start);
        for w in &mut words {
            w.s = start + (w.s - start) * scale;
            w.e = start + (w.e - start) * scale;
        }
    }
    words
}

fn is_cjk(c: char) -> bool {
    matches!(c as u32, 0x4E00..=0x9FFF | 0x3040..=0x30FF | 0xAC00..=0xD7AF | 0x3400..=0x4DBF)
}

/// 补齐缺失词时间的句子；已经有词时间戳的句子不动。
fn fill_missing_word_timings(cues: &mut [Cue], ends: &[f64]) {
    let len = cues.len();
    for i in 0..len {
        let has_timed = cues[i].words.iter().any(|w| w.e > w.s);
        if has_timed {
            continue;
        }
        let start = cues[i].t;
        let next = cues.get(i + 1).map(|c| c.t);
        let raw_end = ends.get(i).copied().filter(|e| *e > start);
        let end = match raw_end {
            Some(e) => e,
            None => estimate_line_end(&cues[i].en, start, next),
        };
        let text = cues[i].en.clone();
        cues[i].words = build_timed_words(&text, start, end);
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

/// 只按 id 读缓存（桌面壁纸进程同步字幕时用，不需要完整 Episode）。
pub fn cached_by_id(id: &str) -> Option<Doc> {
    let raw = fs::read_to_string(cache_path(id)).ok()?;
    parse(&raw)
}

/// 同步读缓存；没有就返回 None（调用方再走 `fetch`）。
pub fn cached(ep: &Episode) -> Option<Doc> {
    cached_by_id(&ep.id)
}

/// 解析 VTT 时间戳：`HH:MM:SS.mmm` / `MM:SS.mmm`（允许逗号小数与行尾 cue 设置）。
fn vtt_time(s: &str) -> Option<f64> {
    let tok = s.split_whitespace().next()?;
    let parts: Vec<&str> = tok.split(':').collect();
    let (h, m, sec) = match parts.as_slice() {
        [h, m, s] => (h.parse::<f64>().ok()?, m.parse::<f64>().ok()?, *s),
        [m, s] => (0., m.parse::<f64>().ok()?, *s),
        _ => return None,
    };
    let sec: f64 = sec.replace(',', ".").parse().ok()?;
    Some(h * 3600. + m * 60. + sec)
}

fn strip_vtt_tags(s: &str) -> String {
    let mut out = String::new();
    let mut in_tag = false;
    for c in s.chars() {
        match c {
            '<' | '{' => in_tag = true,
            '>' | '}' => in_tag = false,
            _ if !in_tag => out.push(c),
            _ => {}
        }
    }
    out.trim().to_string()
}

fn looks_vtt(text: &str) -> bool {
    let t = text.trim_start_matches('\u{feff}').trim_start();
    t.starts_with("WEBVTT") || t.contains("-->")
}

/// 解析标准 VTT（含双语两行：拉丁行归英文、CJK 行归中文）。
pub fn parse_vtt(raw: &str) -> Vec<Cue> {
    let text = raw.replace("\r\n", "\n").replace('\r', "\n");
    let lines: Vec<&str> = text.lines().collect();
    let mut cues: Vec<Cue> = Vec::new();
    let mut labels: Vec<Option<String>> = Vec::new();
    let mut i = 0usize;
    while i < lines.len() {
        let trimmed = lines[i].trim();
        if trimmed.starts_with("NOTE")
            || trimmed.starts_with("STYLE")
            || trimmed.starts_with("REGION")
        {
            while i < lines.len() && !lines[i].trim().is_empty() {
                i += 1;
            }
            continue;
        }
        if !trimmed.contains("-->") {
            i += 1;
            continue;
        }
        let mut parts = trimmed.split("-->");
        let start = vtt_time(parts.next().unwrap_or(""));
        let end = vtt_time(parts.next().unwrap_or(""));
        i += 1;
        let mut body: Vec<String> = Vec::new();
        let mut voice: Option<String> = None;
        while i < lines.len() && !lines[i].trim().is_empty() && !lines[i].contains("-->") {
            if voice.is_none() {
                voice = mt_core::speaker::vtt_voice_name(lines[i]);
            }
            let l = strip_vtt_tags(lines[i]);
            if !l.is_empty() {
                body.push(l);
            }
            i += 1;
        }
        let (Some(start), Some(end)) = (start, end) else {
            continue;
        };
        let cjk: Vec<String> = body
            .iter()
            .filter(|l| l.chars().any(is_cjk))
            .cloned()
            .collect();
        let latin: Vec<String> = body
            .iter()
            .filter(|l| !l.chars().any(is_cjk))
            .cloned()
            .collect();
        let (en, zh) = if !latin.is_empty() {
            (
                latin.join(" "),
                if cjk.is_empty() {
                    None
                } else {
                    Some(cjk.join(" "))
                },
            )
        } else {
            (String::new(), Some(cjk.join(" ")))
        };
        cues.push(Cue {
            t: start,
            end,
            en,
            zh,
            words: Vec::new(),
            speaker: None,
        });
        labels.push(voice);
    }
    let ends: Vec<f64> = cues.iter().map(|c| c.end).collect();
    normalize_words(&mut cues, &ends);
    fill_missing_word_timings(&mut cues, &ends);
    let (_speakers, _inferred) = assign_speakers(&mut cues, labels);
    cues
}

fn merge_zh_into(base: &[Cue], zh_cues: &[Cue]) -> Vec<Cue> {
    let mut out = base.to_vec();
    let zh_text = |c: &Cue| -> Option<String> {
        let z = c.zh.clone().unwrap_or_default();
        if !z.trim().is_empty() {
            Some(z)
        } else if !c.en.trim().is_empty() && c.en.chars().any(is_cjk) {
            Some(c.en.clone())
        } else {
            None
        }
    };
    if out.len() == zh_cues.len() {
        for (o, z) in out.iter_mut().zip(zh_cues.iter()) {
            if let Some(t) = zh_text(z) {
                o.zh = Some(t);
            }
        }
        return out;
    }
    for o in out.iter_mut() {
        let best = zh_cues
            .iter()
            .filter(|z| zh_text(z).is_some())
            .min_by(|a, b| {
                (a.t - o.t)
                    .abs()
                    .partial_cmp(&(b.t - o.t).abs())
                    .unwrap_or(std::cmp::Ordering::Equal)
            });
        if let Some(z) = best
            && (z.t - o.t).abs() <= 2.5
            && let Some(t) = zh_text(z)
        {
            o.zh = Some(t);
        }
    }
    out
}

fn import_vtt_text(raw: &str, base: Option<&Doc>) -> Result<Doc, String> {
    let cues = parse_vtt(raw);
    if cues.is_empty() {
        return Err("VTT 解析为空".into());
    }
    let has_latin = cues.iter().any(|c| !c.en.trim().is_empty());
    if !has_latin {
        let Some(base) = base else {
            return Err("这是中文字幕，请先加载一集再导入".into());
        };
        if base.cues.is_empty() {
            return Err("当前没有可套用的英文字幕".into());
        }
        let mut out = base.clone();
        out.cues = merge_zh_into(&base.cues, &cues);
        return Ok(out);
    }
    let audio_secs = base.map(|b| b.audio_secs).unwrap_or(0.);
    Ok(Doc {
        cues,
        audio_secs,
        ..Default::default()
    })
}

/// 实验数据导入（真壳 `importExperimentFile` / `applyExperiment` / `applyVttExperiment`）：
/// 支持 `.vtt`、带 `segments` / `sidecar.segments` / `timings.segments` 或 `vtt`/`vttText`
/// 字段的实验包 JSON；中文 VTT 会按时间合并到当前英文字幕上。
pub fn import_experiment(raw: &str, file_name: &str, base: Option<&Doc>) -> Result<Doc, String> {
    let text = raw.trim_start_matches('\u{feff}');
    let is_vtt = file_name.to_ascii_lowercase().ends_with(".vtt") || looks_vtt(text);
    if is_vtt && !text.trim_start().starts_with('{') {
        return import_vtt_text(text, base);
    }
    let v: Value = serde_json::from_str(text).map_err(|e| format!("JSON 解析失败：{e}"))?;
    let segs = v
        .get("segments")
        .or_else(|| v.get("sidecar").and_then(|s| s.get("segments")))
        .or_else(|| v.get("timings").and_then(|s| s.get("segments")));
    if let Some(arr) = segs.and_then(|x| x.as_array()) {
        let audio = v
            .get("audio_seconds")
            .and_then(|x| x.as_f64())
            .or_else(|| base.map(|b| b.audio_secs))
            .unwrap_or(0.);
        let mut obj = serde_json::Map::new();
        obj.insert("segments".into(), Value::Array(arr.clone()));
        if audio > 0. {
            obj.insert("audio_seconds".into(), Value::from(audio));
        }
        if let Some(doc) = parse(&Value::Object(obj).to_string()) {
            let mut out = doc;
            if let Some(zh_s) = v
                .get("zh")
                .or_else(|| v.get("zhText"))
                .and_then(|x| x.as_str())
                && looks_vtt(zh_s)
            {
                let zh_cues = parse_vtt(zh_s);
                if !zh_cues.is_empty() {
                    out.cues = merge_zh_into(&out.cues, &zh_cues);
                }
            }
            return Ok(out);
        }
        return Err("segments 解析为空".into());
    }
    let vtt_s = v
        .get("vtt")
        .or_else(|| v.get("vttText"))
        .and_then(|x| x.as_str())
        .filter(|s| looks_vtt(s));
    if let Some(vs) = vtt_s {
        let mut doc = import_vtt_text(vs, base)?;
        if let Some(zh_s) = v
            .get("zh")
            .or_else(|| v.get("zhText"))
            .and_then(|x| x.as_str())
            && looks_vtt(zh_s)
        {
            let zh_cues = parse_vtt(zh_s);
            if !zh_cues.is_empty() {
                doc.cues = merge_zh_into(&doc.cues, &zh_cues);
            }
        }
        return Ok(doc);
    }
    Err("找不到 segments 或 vtt 字段".into())
}

pub fn has_cache(ep: &Episode) -> bool {
    cache_path(&ep.id).exists()
}

/// 缓存里有没有一份**可解析且非空**的文字稿。
/// 只看文件存在会把截断/空稿当成已有稿，导致离线流程跳过补拉或转写。
pub fn has_valid_cache(id: &str) -> bool {
    cached_by_id(id)
        .map(|d| !d.cues.is_empty())
        .unwrap_or(false)
}

/// 删掉某集的文字稿缓存（删除本机转写派生稿、或由官方稿替换后的清理入口）。
pub fn clear_cached(id: &str) {
    let _ = fs::remove_file(cache_path(id));
}

/// 把本机 ASR 产出的文字稿按缓存 JSON 形状落盘（下载管理页「文字稿 N」与离线阅读都读它）。
pub fn store_doc(id: &str, doc: &Doc) {
    let segments: Vec<Value> = doc
        .cues
        .iter()
        .filter(|c| !c.en.trim().is_empty())
        .map(|c| {
            let text = match &c.zh {
                Some(z) if !z.trim().is_empty() => format!("{}\n{}", c.en, z),
                _ => c.en.clone(),
            };
            let words: Vec<Value> = c
                .words
                .iter()
                .map(|w| serde_json::json!([w.text, w.s * 1000., ((w.e - w.s).max(0.)) * 1000.]))
                .collect();
            serde_json::json!({
                "start": c.t * 1000.,
                "end": c.end * 1000.,
                "text": text,
                "words": words,
            })
        })
        .collect();
    if segments.is_empty() {
        return;
    }
    let body = serde_json::json!({
        "audio_seconds": doc.audio_secs,
        "segments": segments,
    });
    if let Ok(s) = serde_json::to_string(&body) {
        let _ = fs::write(cache_path(id), s);
    }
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
                    // 官方稿落地即撤掉本机 ASR 派生标记：并行的 ASR 若稍后回来，
                    // `apply_asr` 会看到「有官方稿、无 ASR 标记」并拒绝覆盖。
                    crate::asr::clear_cached(&ep_id);
                    let _ = fs::write(&path, &body);
                }
                d
            }
            None => None,
        };
        let _ = tx.send(crate::events::AppEvent::Doc { ep: ep_id, doc });
    });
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

    /// 缺 `words` 的老稿不能因为缺字段整句丢掉；按句级时间补逐词时间（Folia 加权口径）。
    #[test]
    fn segments_without_words_still_parse() {
        let raw = r#"{"segments": [{"start": 1234, "end": 4000, "text": "Hello there.\n你好。"}]}"#;
        let doc = parse(raw).expect("老稿要能解析");
        assert_eq!(doc.cues.len(), 1);
        assert!((doc.cues[0].t - 1.234).abs() < 1e-6);
        let w = &doc.cues[0].words;
        assert_eq!(
            w.iter().map(|x| x.text.as_str()).collect::<Vec<_>>(),
            vec!["Hello", "there."]
        );
        assert!((w[0].s - 1.234).abs() < 1e-6, "首词从句子起点开始");
        assert!(
            w.windows(2)
                .all(|p| p[0].e <= p[1].s + 1e-9 && p[0].s < p[0].e)
        );
        assert!(w.last().unwrap().e <= 4.0 + 1e-9, "估算不越过段尾");
        assert_eq!(doc.cues[0].zh.as_deref(), Some("你好。"));
    }

    /// 逐词估时：CJK 按字、标点零权重，拉丁按空格词加权，句尾长间奏按阅读时长收束。
    #[test]
    fn estimated_word_timings_follow_folia_weights() {
        let w = build_timed_words("你好，世界", 0., 2.);
        assert_eq!(w.len(), 5, "每个汉字/标点各一个 token");
        assert_eq!(w[2].text, "，");
        assert!((w[0].e - w[0].s - 0.45).abs() < 1e-6, "活跃区 90% / 4 个字");
        let en = build_timed_words("hello wonderful", 10., 12.);
        assert_eq!(en.len(), 2);
        let d0 = en[0].e - en[0].s;
        let d1 = en[1].e - en[1].s;
        assert!(d1 > d0, "长词权重更高（1 + 长度×0.15）");
        assert!(en.last().unwrap().e <= 12. + 1e-9);
        let end = estimate_line_end("abc", 0., Some(30.));
        assert!((end - 3.5).abs() < 1e-9, "阅读时长 = 3×0.5 + 2");
        let short = estimate_line_end("abc", 0., Some(2.));
        assert!((short - 2.).abs() < 1e-9, "正常间隔不压缩");
    }

    #[test]
    fn import_experiment_json_and_vtt() {
        // 实验包 JSON：sidecar.segments + zh VTT
        let json = r#"{"sidecar":{"segments":[{"start":1000,"end":3000,"text":"Hello world."}]},
            "zh":"WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n你好世界。"}"#;
        let doc = import_experiment(json, "pack.json", None).unwrap();
        assert_eq!(doc.cues.len(), 1);
        assert_eq!(doc.cues[0].en, "Hello world.");
        assert_eq!(doc.cues[0].zh.as_deref(), Some("你好世界。"));
        assert!(doc.cues[0].words.len() == 2, "英文行补全逐词时间");

        // 纯中文 VTT 需要基线，合并到已有英文 cue
        let base = Doc {
            cues: vec![Cue {
                t: 1.0,
                end: 3.0,
                en: "Hello world.".into(),
                zh: None,
                words: Vec::new(),
                speaker: None,
            }],
            audio_secs: 10.,
            ..Default::default()
        };
        let zh_only = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n你好世界。";
        assert!(import_experiment(zh_only, "zh.vtt", None).is_err());
        let merged = import_experiment(zh_only, "zh.vtt", Some(&base)).unwrap();
        assert_eq!(merged.cues[0].zh.as_deref(), Some("你好世界。"));

        // vtt/vttText 字段
        let v = r#"{"vttText":"WEBVTT\n\n00:00:02.000 --> 00:00:04.000\nHi there."}"#;
        let d2 = import_experiment(v, "v.json", None).unwrap();
        assert_eq!(d2.cues[0].t, 2.0);
        assert_eq!(d2.cues[0].en, "Hi there.");
        // 缺失字段错误
        assert!(import_experiment("{}", "x.json", None).is_err());
        assert!(import_experiment("{bad", "x.json", None).is_err());
    }
}
