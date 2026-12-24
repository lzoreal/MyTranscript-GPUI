//! 播放与统计的纯规则（与 Android `PlaybackRules` / `StatsRules` 同口径）：
//! 逐句复读计时、自动连播、起播位置、收听汇总与文案。不碰平台库，宿主可直接单测。

use serde::{Deserialize, Serialize};

/// 逐句复读状态：在 `[start, end]` 内还剩 `left` 遍（含正在播的这遍）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RepeatLoop {
    pub start_sec: f64,
    pub end_sec: f64,
    pub left: i32,
}

/// 复读单次判定结果：继续（loop 原样）、回跳并消耗一遍、或结束并暂停。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RepeatTick {
    #[serde(rename = "loop")]
    pub loop_: Option<RepeatLoop>,
    pub seek_to_sec: Option<f64>,
    pub pause: bool,
}

/// 复读循环（对齐 MyTranscript `playRange(start,end,loops)`）：
/// 播到 `elapsed >= end - 0.06` 才触发；`left > 1` 时回跳到句首再播，否则清空循环并暂停。
pub fn repeat_tick(loop_: Option<RepeatLoop>, elapsed_sec: f64) -> RepeatTick {
    let Some(mut state) = loop_ else {
        return RepeatTick {
            loop_: None,
            seek_to_sec: None,
            pause: false,
        };
    };
    if elapsed_sec < state.end_sec - 0.06 {
        return RepeatTick {
            loop_: Some(state),
            seek_to_sec: None,
            pause: false,
        };
    }
    if state.left > 1 {
        state.left -= 1;
        let seek = state.start_sec.max(0.0);
        return RepeatTick {
            loop_: Some(state),
            seek_to_sec: Some(seek),
            pause: false,
        };
    }
    RepeatTick {
        loop_: None,
        seek_to_sec: None,
        pause: true,
    }
}

/// 自动连播候选所需的最小单集信息。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EpisodeRef {
    pub id: String,
    pub has_audio: bool,
}

/// 播完当前集后应自动连播的下一集下标；不连播时返回 `None`。
/// 关闭「自动连播下一集」、睡眠定时选中「播完本集」、已是最后一集或下一集没有音频时返回 `None`。
pub fn auto_next_index(
    episodes: &[EpisodeRef],
    current_id: &str,
    auto_next: bool,
    sleep_at_end: bool,
) -> Option<usize> {
    if !auto_next || sleep_at_end {
        return None;
    }
    let index = episodes.iter().position(|e| e.id == current_id)?;
    let next = episodes.get(index + 1)?;
    next.has_audio.then_some(index + 1)
}

/// 决定从哪个位置开始播放一集（毫秒）。
/// 有未听完的进度时从上次位置续播；从头开始（首次、已听完或显式重播）时，
/// 若开启「跳过片头」且音频足够长，则跳到前 `intro_ms` 之后。
pub fn start_position_ms(
    saved_ms: i64,
    duration_ms: i64,
    from_beginning: bool,
    skip_intro: bool,
    intro_ms: i64,
) -> i64 {
    let duration = duration_ms.max(0);
    let saved = saved_ms.clamp(0, duration);
    let restart = from_beginning || saved == 0 || (duration > 0 && saved >= duration - 15_000);
    if !restart {
        return saved;
    }
    if !skip_intro {
        return 0;
    }
    if duration > intro_ms.saturating_mul(2) {
        intro_ms
    } else {
        0
    }
}

/// 收听统计的纯计算规则输入：节目（只用到 id / name）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ShowRef {
    pub id: String,
    pub name: String,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EpisodeDuration {
    pub id: String,
    pub duration_sec: i64,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ShowListening {
    pub show_id: String,
    pub show_name: String,
    pub listened_ms: i64,
    pub episodes_listened: i32,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ListeningSummary {
    pub total_ms: i64,
    pub listened_count: i32,
    pub finished_count: i32,
    pub top_shows: Vec<ShowListening>,
}

pub const MIN_LISTENED_MS: i64 = 5_000;
pub const FINISH_MARGIN_MS: i64 = 15_000;

/// 汇总收听时长：`episodes_by_show` 按节目 id 分组的单集（只用到 id / 时长），`progress` 为单集 id → 毫秒。
pub fn summarize(
    shows: &[ShowRef],
    episodes_by_show: &[(String, Vec<EpisodeDuration>)],
    progress: &[(String, i64)],
) -> ListeningSummary {
    let mut total_ms = 0i64;
    let mut listened_count = 0i32;
    let mut finished_count = 0i32;
    let mut per_show: Vec<ShowListening> = Vec::new();
    for show in shows {
        let mut show_total = 0i64;
        let mut show_count = 0i32;
        let episodes = episodes_by_show
            .iter()
            .find(|(sid, _)| *sid == show.id)
            .map(|(_, eps)| eps.as_slice())
            .unwrap_or(&[]);
        for ep in episodes {
            let duration = ep.duration_sec.saturating_mul(1000);
            let raw = progress
                .iter()
                .find(|(id, _)| *id == ep.id)
                .map(|(_, ms)| *ms)
                .unwrap_or(0);
            let listened = raw.clamp(0, duration.max(0));
            if listened > 0 {
                total_ms += listened;
            }
            if listened >= MIN_LISTENED_MS {
                listened_count += 1;
                show_count += 1;
                show_total += listened;
            }
            if duration > 0 && listened >= duration - FINISH_MARGIN_MS {
                finished_count += 1;
            }
        }
        if show_total > 0 {
            per_show.push(ShowListening {
                show_id: show.id.clone(),
                show_name: show.name.clone(),
                listened_ms: show_total,
                episodes_listened: show_count,
            });
        }
    }
    per_show.sort_by_key(|a| std::cmp::Reverse(a.listened_ms));
    per_show.truncate(5);
    ListeningSummary {
        total_ms,
        listened_count,
        finished_count,
        top_shows: per_show,
    }
}

/// 汇总的收听时长文案：不足 1 小时显示分钟，以上显示小时 + 分钟。
pub fn format_listened(total_ms: i64) -> String {
    let minutes = (total_ms.max(0) + 30_000) / 60_000;
    if minutes < 60 {
        return format!("{minutes} 分钟");
    }
    let hours = minutes / 60;
    let rem = minutes % 60;
    if rem == 0 {
        format!("{hours} 小时")
    } else {
        format!("{hours} 小时 {rem} 分钟")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ep(id: &str, has_audio: bool) -> EpisodeRef {
        EpisodeRef {
            id: id.to_string(),
            has_audio,
        }
    }

    #[test]
    fn repeat_tick_waits_then_rewinds_then_ends() {
        let state = RepeatLoop {
            start_sec: -2.0,
            end_sec: 10.0,
            left: 2,
        };
        let wait = repeat_tick(Some(state.clone()), 9.0);
        assert_eq!(wait.loop_, Some(state.clone()));
        assert!(!wait.pause);
        let back = repeat_tick(Some(state.clone()), 9.95);
        assert_eq!(back.loop_.as_ref().unwrap().left, 1);
        assert_eq!(back.seek_to_sec, Some(0.0));
        assert!(!back.pause);
        let done = repeat_tick(Some(RepeatLoop { left: 1, ..state }), 10.0);
        assert_eq!(done.loop_, None);
        assert!(done.pause);
        assert_eq!(repeat_tick(None, 100.0).loop_, None);
    }

    #[test]
    fn auto_next_respects_flags_and_audio() {
        let list = [ep("a", true), ep("b", true), ep("c", false)];
        assert_eq!(auto_next_index(&list, "a", true, false), Some(1));
        assert_eq!(auto_next_index(&list, "b", true, false), None);
        assert_eq!(auto_next_index(&list, "a", false, false), None);
        assert_eq!(auto_next_index(&list, "a", true, true), None);
        assert_eq!(auto_next_index(&list, "missing", true, false), None);
    }

    #[test]
    fn start_position_matches_kotlin_rules() {
        assert_eq!(start_position_ms(0, 3_600_000, false, true, 15_000), 15_000);
        assert_eq!(start_position_ms(0, 3_600_000, false, false, 15_000), 0);
        assert_eq!(
            start_position_ms(123_000, 3_600_000, false, true, 15_000),
            123_000
        );
        assert_eq!(
            start_position_ms(3_595_000, 3_600_000, false, true, 15_000),
            15_000
        );
        assert_eq!(
            start_position_ms(120_000, 3_600_000, true, true, 15_000),
            15_000
        );
        assert_eq!(start_position_ms(0, 20_000, true, true, 15_000), 0);
        assert_eq!(start_position_ms(0, 0, false, true, 15_000), 0);
    }

    #[test]
    fn summarize_counts_and_caps_top_shows() {
        let shows = vec![
            ShowRef {
                id: "a".into(),
                name: "Alpha".into(),
            },
            ShowRef {
                id: "b".into(),
                name: "Beta".into(),
            },
            ShowRef {
                id: "c".into(),
                name: "Gamma".into(),
            },
        ];
        let eps = vec![
            (
                "a".to_string(),
                vec![
                    EpisodeDuration {
                        id: "a1".into(),
                        duration_sec: 100,
                    },
                    EpisodeDuration {
                        id: "a2".into(),
                        duration_sec: 60,
                    },
                ],
            ),
            (
                "b".to_string(),
                vec![EpisodeDuration {
                    id: "b1".into(),
                    duration_sec: 120,
                }],
            ),
            (
                "c".to_string(),
                vec![EpisodeDuration {
                    id: "c1".into(),
                    duration_sec: 200,
                }],
            ),
        ];
        let progress = vec![
            ("a1".to_string(), 90_000),
            ("a2".to_string(), 4_000),
            ("b1".to_string(), 120_000),
            ("c1".to_string(), 5_000),
            ("unknown".to_string(), 99_000),
        ];
        let summary = summarize(&shows, &eps, &progress);
        assert_eq!(summary.total_ms, 219_000);
        assert_eq!(summary.listened_count, 3);
        assert_eq!(summary.finished_count, 2);
        assert_eq!(
            summary
                .top_shows
                .iter()
                .map(|s| s.show_id.as_str())
                .collect::<Vec<_>>(),
            vec!["b", "a", "c"]
        );
        assert_eq!(summary.top_shows[1].listened_ms, 90_000);
    }

    #[test]
    fn formats_minutes_and_hours() {
        assert_eq!(format_listened(0), "0 分钟");
        assert_eq!(format_listened(40_000), "1 分钟");
        assert_eq!(format_listened(59 * 60_000), "59 分钟");
        assert_eq!(format_listened(60 * 60_000), "1 小时");
        assert_eq!(format_listened(125 * 60_000), "2 小时 5 分钟");
    }
}
