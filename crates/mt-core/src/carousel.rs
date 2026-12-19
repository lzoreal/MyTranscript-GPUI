//! 金句轮播图选句：把本集摘录（按时间）放最前，再从文字稿里按「信息量」挑几句，
//! 保证时间分散、句子完整，输出 1..=n 张卡片的内容（1080×1350 由 `sharecard` 光栅化）。

/// 一张轮播卡片（对应 `sharecard::Kind::Quote`）。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct CarouselCard {
    pub t: f64,
    pub en: String,
    pub zh: String,
}

fn text_len(en: &str, zh: &str) -> usize {
    let e = en.trim().chars().count();
    if e > 0 { e } else { zh.trim().chars().count() }
}

fn ends_sentence(s: &str) -> bool {
    s.trim()
        .trim_end_matches(['"', '\'', '”', '’', '」', '）', ')', ']'])
        .trim_end()
        .chars()
        .last()
        .is_some_and(|c| matches!(c, '.' | '!' | '?' | '。' | '！' | '？'))
}

fn card_of(t: f64, en: &str, zh: Option<&str>) -> Option<CarouselCard> {
    let en = en.trim().to_string();
    let zh = zh.unwrap_or("").trim().to_string();
    if en.is_empty() && zh.is_empty() {
        return None;
    }
    Some(CarouselCard { t, en, zh })
}

/// 选 `n`（钳到 3..=8）张卡片：先取本集摘录时间点命中的句子，再按长度+句末标点打分，
/// 与已选时间相距 >= 15 秒；不足时用剩余句子补齐；结果按时间升序。
pub fn pick_cards(
    cues: &[(f64, String, Option<String>)],
    excerpt_ts: &[f64],
    n: usize,
) -> Vec<CarouselCard> {
    let n = n.clamp(3, 8);
    let mut picked: Vec<CarouselCard> = Vec::new();
    let mut used_cue: Vec<usize> = Vec::new();
    let nearest = |t: f64| -> Option<usize> {
        cues.iter()
            .enumerate()
            .filter_map(|(i, (ct, en, zh))| {
                if en.trim().is_empty() && zh.as_deref().unwrap_or("").trim().is_empty() {
                    None
                } else {
                    Some((i, (ct - t).abs()))
                }
            })
            .min_by(|a, b| a.1.total_cmp(&b.1))
            .filter(|(_, d)| *d <= 2.5)
            .map(|(i, _)| i)
    };
    // 1) 摘录优先
    for &t in excerpt_ts {
        if picked.len() >= n {
            break;
        }
        let Some(i) = nearest(t) else { continue };
        if used_cue.contains(&i) {
            continue;
        }
        let (ct, ref en, ref zh) = cues[i];
        if let Some(c) = card_of(ct, en, zh.as_deref()) {
            used_cue.push(i);
            picked.push(c);
        }
    }
    // 2) 文字稿打分（信息量）
    let i = picked.len();
    if i < n {
        let mut cands: Vec<(usize, f64)> = Vec::new();
        for (idx, (t, en, zh)) in cues.iter().enumerate() {
            if used_cue.contains(&idx) {
                continue;
            }
            let len = text_len(en, zh.as_deref().unwrap_or(""));
            if len < 25 {
                continue;
            }
            if picked.iter().any(|p| (p.t - t).abs() < 15.0) {
                continue;
            }
            let mut score = len.min(150) as f64;
            if ends_sentence(en) {
                score += 25.0;
            }
            if len > 220 {
                score -= 40.0;
            }
            cands.push((idx, score));
        }
        cands.sort_by(|a, b| b.1.total_cmp(&a.1).then(a.0.cmp(&b.0)));
        for (idx, _) in cands {
            if picked.len() >= n {
                break;
            }
            let (t, ref en, ref zh) = cues[idx];
            if picked.iter().any(|p| (p.t - t).abs() < 15.0) {
                continue;
            }
            if let Some(c) = card_of(t, en, zh.as_deref()) {
                used_cue.push(idx);
                picked.push(c);
            }
        }
    }
    // 3) 不足 3 张时用其余句子按均匀间隔补齐
    if picked.len() < 3 && !cues.is_empty() {
        let want = 3.min(cues.len());
        for k in 0..want {
            if picked.len() >= n {
                break;
            }
            let idx = k * cues.len() / want;
            if used_cue.contains(&idx) {
                continue;
            }
            let (t, ref en, ref zh) = cues[idx];
            if let Some(c) = card_of(t, en, zh.as_deref()) {
                used_cue.push(idx);
                picked.push(c);
            }
        }
    }
    picked.sort_by(|a, b| a.t.total_cmp(&b.t));
    picked.truncate(n);
    picked
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mk(lines: &[(f64, &str, Option<&str>)]) -> Vec<(f64, String, Option<String>)> {
        lines
            .iter()
            .map(|(t, en, zh)| (*t, en.to_string(), zh.map(|s| s.to_string())))
            .collect()
    }

    #[test]
    fn excerpts_come_first_and_dedupe() {
        let cues = mk(&[
            (0.0, "Short one.", None),
            (
                20.0,
                "This is a much longer sentence that talks about the main idea in detail.",
                Some("这是关于主旨的一句话。"),
            ),
            (
                40.0,
                "Another fairly long line that explains the second major point clearly.",
                None,
            ),
            (
                60.0,
                "Third complete sentence with a little more context for listeners.",
                None,
            ),
        ]);
        let cards = pick_cards(&cues, &[40.2, 40.4], 4);
        assert_eq!(cards.len(), 3);
        assert!(cards.iter().filter(|c| (c.t - 40.0).abs() < 1.0).count() == 1);
        assert_eq!(cards[0].t, 20.0);
        assert!(cards[0].en.contains("main idea"));
    }

    #[test]
    fn picks_long_full_sentences_spaced_apart() {
        let cues = mk(&[
            (0.0, "Yeah.", None),
            (
                10.0,
                "Short answer that is long enough to qualify as a sentence here.",
                None,
            ),
            (
                30.0,
                "A deeper explanation that clearly deserves to be highlighted as a quote card!",
                None,
            ),
            (
                31.0,
                "Back to back interruption that should be skipped by spacing rules.",
                None,
            ),
            (
                80.0,
                "Closing thought that wraps up the episode with a memorable summary.",
                None,
            ),
        ]);
        let cards = pick_cards(&cues, &[], 3);
        assert_eq!(cards.len(), 3);
        let ts: Vec<f64> = cards.iter().map(|c| c.t).collect();
        assert_eq!(ts, vec![10.0, 30.0, 80.0]);
    }

    #[test]
    fn short_transcript_fills_up_to_three() {
        let cues = mk(&[
            (0.0, "Hello", None),
            (5.0, "World", None),
            (9.0, "Bye", None),
        ]);
        let cards = pick_cards(&cues, &[], 5);
        assert_eq!(cards.len(), 3);
        assert_eq!(cards[0].en, "Hello");
        assert!(pick_cards(&[], &[1.0], 5).is_empty());
    }
}
