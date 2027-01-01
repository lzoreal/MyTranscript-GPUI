//! LRC 歌词解析与时间轴定位（纯算法，桌面/测试复用）。

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LyricLine {
    pub time_ms: u64,
    pub text: String,
}

/// 解析 LRC 文本：支持一行多时间标签、毫秒/厘秒时间戳，忽略元数据标签与空行。
pub fn parse_lrc(raw: &str) -> Vec<LyricLine> {
    let mut out = Vec::new();
    for line in raw.lines() {
        let mut rest = line.trim();
        if rest.is_empty() {
            continue;
        }
        let mut stamps = Vec::new();
        while rest.starts_with('[') {
            let Some(end) = rest.find(']') else { break };
            let tag = &rest[1..end];
            if let Some(ms) = parse_stamp(tag) {
                stamps.push(ms);
                rest = rest[end + 1..].trim_start();
            } else {
                // 元数据标签（ti/ar/al/by/offset 等）整行跳过。
                stamps.clear();
                rest = "";
                break;
            }
        }
        if rest.is_empty() && stamps.is_empty() {
            continue;
        }
        if rest.is_empty() {
            continue;
        }
        for ms in stamps {
            out.push(LyricLine {
                time_ms: ms,
                text: rest.to_string(),
            });
        }
    }
    out.sort_by_key(|l| l.time_ms);
    out
}

fn parse_stamp(tag: &str) -> Option<u64> {
    let (min, rest) = tag.split_once(':')?;
    if min.is_empty() || !min.chars().all(|c| c.is_ascii_digit()) {
        return None;
    }
    let minutes: u64 = min.parse().ok()?;
    let (sec, frac) = rest
        .split_once('.')
        .or_else(|| rest.split_once(':'))
        .unwrap_or((rest, ""));
    if sec.is_empty() || !sec.chars().all(|c| c.is_ascii_digit()) {
        return None;
    }
    let seconds: u64 = sec.parse().ok()?;
    let frac_digits: String = frac.chars().take_while(|c| c.is_ascii_digit()).collect();
    let millis = match frac_digits.len() {
        0 => 0,
        1 => frac_digits.parse::<u64>().ok()? * 100,
        2 => frac_digits.parse::<u64>().ok()? * 10,
        _ => frac_digits[..3].parse::<u64>().ok()?,
    };
    Some(minutes * 60_000 + seconds * 1000 + millis)
}

/// 当前时间对应的歌词行下标（最后一个 time_ms <= position 的行）。
pub fn active_line(lines: &[LyricLine], position_ms: u64) -> Option<usize> {
    if lines.is_empty() {
        return None;
    }
    let mut active = None;
    for (i, line) in lines.iter().enumerate() {
        if line.time_ms <= position_ms {
            active = Some(i);
        } else {
            break;
        }
    }
    active
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn parses_multi_stamp_and_picks_active() {
        let raw = "[ti:晴天]\n[00:12.20]故事的小黄花\n[00:20.5][01:00.00]从出生那年就飘着\n";
        let lines = parse_lrc(raw);
        assert_eq!(lines.len(), 3);
        assert_eq!(lines[0].time_ms, 12_200);
        assert_eq!(lines[1].time_ms, 20_500);
        assert_eq!(lines[2].time_ms, 60_000);
        assert_eq!(active_line(&lines, 25_000), Some(1));
        assert_eq!(active_line(&lines, 5_000), None);
    }
}
