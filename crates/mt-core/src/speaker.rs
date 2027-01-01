//! 说话人分离的纯逻辑：优先用文字稿自带的说话人元数据（VTT `<v 名字>` / JSON `speaker`），
//! 缺失时退到「问答 + 长停顿」启发式轮换，并汇总每位说话人的句数 / 首次出现 / 说话时长，
//! 供阅读页「按说话人浏览」使用。UI 与解析接线在 `src/transcript.rs` 与 `src/player/speakers.rs`。

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

/// 一位说话人的汇总信息（`id` 与 `Cue.speaker` 对应）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct SpeakerInfo {
    #[serde(default)]
    pub id: u16,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub count: usize,
    #[serde(default)]
    pub first_t: f64,
    #[serde(default)]
    pub secs: f64,
}

/// 整集的说话人映射结果。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct SpeakerMap {
    /// 每句的说话人 id（长度与输入句数一致）。
    pub ids: Vec<Option<u16>>,
    /// 按 id 升序的说话人名单。
    pub speakers: Vec<SpeakerInfo>,
    /// true = 没有任何显式元数据，全部由启发式推测（UI 要标注「推测」）。
    pub inferred: bool,
}

/// 说话人改名表的键：`"<epId>:<speakerId>"`。
pub fn override_key(ep_id: &str, id: u16) -> String {
    format!("{ep_id}:{id}")
}

/// 说话人的显示名：用户改过名就用自定义名（裁到 24 字），否则回落到稿子里的原名。
pub fn display_name(custom: &HashMap<String, String>, ep_id: &str, sp: &SpeakerInfo) -> String {
    if let Some(name) = custom.get(&override_key(ep_id, sp.id)) {
        let n: String = name.trim().chars().take(24).collect();
        if !n.is_empty() {
            return n;
        }
    }
    sp.name.clone()
}

/// 从 VTT 行里取 `<v 名字>` / `<v.class 名字>` 的名字（不含尖括号与 class）。
pub fn vtt_voice_name(line: &str) -> Option<String> {
    let i = line.find("<v")?;
    let after = &line[i + 2..];
    let end = after.find('>')?;
    let mut inner = after[..end].trim();
    if inner.starts_with('.') {
        // `<v.loud Alice>`：跳过 class 再取名字
        inner = inner
            .split_once(char::is_whitespace)
            .map(|(_, r)| r.trim())
            .unwrap_or("");
    }
    let name = inner.split('<').next().unwrap_or("").trim();
    if name.is_empty() {
        None
    } else {
        Some(name.chars().take(24).collect())
    }
}

/// 从文字稿 JSON 的 segment 里取显式说话人标签（`speaker` / `speaker_label` / `speaker_name`）。
pub fn json_speaker(seg: &serde_json::Value) -> Option<String> {
    for key in ["speaker", "speaker_label", "speaker_name"] {
        let Some(v) = seg.get(key) else { continue };
        if let Some(s) = v.as_str() {
            let s = s.trim();
            if !s.is_empty() {
                return Some(s.chars().take(24).collect());
            }
        }
        if let Some(n) = v.as_i64() {
            return Some(format!("说话人 {}", n + 1));
        }
    }
    None
}

fn is_question_end(text: &str) -> bool {
    let t = text
        .trim()
        .trim_end_matches(['"', '\'', '”', '’', '」', '）', ')'])
        .trim_end();
    t.ends_with('?') || t.ends_with('？')
}

/// 轮换启发式：长停顿或上一句是问句 → 换人说。
fn turn_switch(gap: f64, prev: &str) -> bool {
    gap >= 1.6 || is_question_end(prev)
}

/// 解析整集说话人：`labels` 是每句的显式标签（可缺），`times` 是 `(start, end)`，
/// `texts` 是每句文本。返回每句 speaker id + 汇总名单。
pub fn resolve(labels: &[Option<String>], times: &[(f64, f64)], texts: &[String]) -> SpeakerMap {
    let n = times.len().min(texts.len());
    let mut ids: Vec<Option<u16>> = vec![None; n];
    if n == 0 {
        return SpeakerMap::default();
    }
    let has_explicit = (0..n).any(|i| {
        labels
            .get(i)
            .and_then(|l| l.as_deref())
            .is_some_and(|s| !s.trim().is_empty())
    });
    let mut name_to_id: HashMap<String, u16> = HashMap::new();
    let mut names: Vec<String> = Vec::new();
    let mut intern = |label: &str, names: &mut Vec<String>| -> u16 {
        if let Some(&id) = name_to_id.get(label) {
            return id;
        }
        let id = names.len() as u16;
        names.push(label.to_string());
        name_to_id.insert(label.to_string(), id);
        id
    };

    if has_explicit {
        let mut cur: u16 = 0;
        for i in 0..n {
            if let Some(l) = labels.get(i).and_then(|l| l.as_deref()) {
                let l = l.trim();
                if !l.is_empty() {
                    cur = intern(l, &mut names);
                    ids[i] = Some(cur);
                    continue;
                }
            }
            // 缺失句：沿用上一位说话人；长停顿/问句后且已有多人时换一位已知说话人。
            if i == 0 {
                cur = intern("说话人 1", &mut names);
            } else if names.len() >= 2 {
                let prev_text = &texts[i - 1];
                let gap = times[i].0 - times[i - 1].1;
                if turn_switch(gap, prev_text) {
                    let other = names.len() as u16;
                    cur = (cur + 1) % other;
                }
            }
            ids[i] = Some(cur);
        }
    } else {
        let mut cur: u16 = 0;
        let mut name1 = None;
        let mut name2 = None;
        for i in 0..n {
            if i > 0 {
                let gap = times[i].0 - times[i - 1].1;
                if turn_switch(gap, &texts[i - 1]) {
                    cur = 1 - cur;
                }
            }
            if cur == 0 {
                let id = *name1.get_or_insert_with(|| intern("说话人 1", &mut names));
                ids[i] = Some(id);
            } else {
                let id = *name2.get_or_insert_with(|| intern("说话人 2", &mut names));
                ids[i] = Some(id);
            }
        }
    }

    let mut speakers: Vec<SpeakerInfo> = names
        .iter()
        .enumerate()
        .map(|(i, nm)| SpeakerInfo {
            id: i as u16,
            name: nm.clone(),
            count: 0,
            first_t: f64::INFINITY,
            secs: 0.0,
        })
        .collect();
    for i in 0..n {
        let Some(id) = ids[i] else { continue };
        let Some(sp) = speakers.get_mut(id as usize) else {
            continue;
        };
        sp.count += 1;
        sp.first_t = sp.first_t.min(times[i].0);
        let mut d = times[i].1 - times[i].0;
        if !(d.is_finite()) || d <= 0.0 {
            let next = times.get(i + 1).map(|x| x.0).unwrap_or(times[i].0 + 2.0);
            d = (next - times[i].0).clamp(0.2, 6.0);
        }
        sp.secs += d.min(120.0);
    }
    speakers.retain(|s| s.count > 0);
    for s in &mut speakers {
        if !s.first_t.is_finite() {
            s.first_t = 0.0;
        }
    }
    SpeakerMap {
        ids,
        speakers,
        inferred: !has_explicit,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn explicit_labels_preserve_order() {
        let labels = vec![
            Some("主持人".to_string()),
            None,
            Some("Alice".to_string()),
            Some("主持人".to_string()),
        ];
        let times = vec![(0., 4.), (4.5, 8.), (12., 16.), (16.2, 20.)];
        let texts = vec![
            "hi".into(),
            "how are you".into(),
            "fine".into(),
            "bye".into(),
        ];
        let m = resolve(&labels, &times, &texts);
        assert!(!m.inferred);
        assert_eq!(m.ids[0], Some(0));
        assert_eq!(m.ids[1], Some(0));
        assert_eq!(m.ids[2], Some(1));
        assert_eq!(m.ids[3], Some(0));
        assert_eq!(m.speakers.len(), 2);
        assert_eq!(m.speakers[0].name, "主持人");
        assert_eq!(m.speakers[0].count, 3);
        assert_eq!(m.speakers[1].name, "Alice");
        assert_eq!(m.speakers[1].first_t, 12.);
        assert!((m.speakers[0].secs - 11.3).abs() < 1e-6);
    }

    #[test]
    fn heuristic_switches_on_question_and_long_gap() {
        let labels = vec![None; 4];
        let times = vec![(0., 3.), (3.2, 6.), (10., 12.), (12.1, 15.)];
        let texts = vec![
            "What do you think?".into(),
            "I think it works.".into(),
            "Short line.".into(),
            "Another short line.".into(),
        ];
        let m = resolve(&labels, &times, &texts);
        assert!(m.inferred);
        assert_eq!(m.ids, vec![Some(0), Some(1), Some(0), Some(0)]);
        assert_eq!(m.speakers.len(), 2);
        assert_eq!(m.speakers[0].name, "说话人 1");
        assert_eq!(m.speakers[1].count, 1);
    }

    #[test]
    fn monologue_stays_one_speaker() {
        let labels = vec![None; 3];
        let times = vec![(0., 3.), (3.1, 6.), (6.2, 9.)];
        let texts = vec!["a".into(), "b".into(), "c".into()];
        let m = resolve(&labels, &times, &texts);
        assert!(m.inferred);
        assert_eq!(m.speakers.len(), 1);
        assert_eq!(m.ids, vec![Some(0), Some(0), Some(0)]);
    }

    #[test]
    fn custom_display_name_overrides_and_trims() {
        let mut custom = HashMap::new();
        let sp = SpeakerInfo {
            id: 1,
            name: "说话人 2".into(),
            count: 3,
            first_t: 0.,
            secs: 1.,
        };
        assert_eq!(display_name(&custom, "ep1", &sp), "说话人 2");
        custom.insert(override_key("ep1", 1), " 主持人 小明 ".into());
        assert_eq!(display_name(&custom, "ep1", &sp), "主持人 小明");
        assert_eq!(display_name(&custom, "ep2", &sp), "说话人 2");
        custom.insert(override_key("ep1", 1), "   ".into());
        assert_eq!(display_name(&custom, "ep1", &sp), "说话人 2");
    }

    #[test]
    fn vtt_and_json_labels() {
        assert_eq!(vtt_voice_name("<v Alice>hello"), Some("Alice".into()));
        assert_eq!(
            vtt_voice_name("<v.loud Bob Smith>hi"),
            Some("Bob Smith".into())
        );
        assert_eq!(vtt_voice_name("plain"), None);
        let seg = serde_json::json!({"speaker": 2});
        assert_eq!(json_speaker(&seg), Some("说话人 3".into()));
        let seg = serde_json::json!({"speaker_label": " 主持人 "});
        assert_eq!(json_speaker(&seg), Some("主持人".into()));
    }
}
