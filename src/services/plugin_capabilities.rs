//! 桌面主程序到插件业务能力域的桥接。
//!
//! 每次同步都把真实书库 / 播放器 / 设置 / 笔记快照写入共享
//! [`SnapshotCapabilityProvider`]；插件发起的写命令由本模块在 UI tick 中消费并落实到
//! `AppState`。同步做 1 秒节流，避免 30fps 播放时反复序列化整份书库。

use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use mt_plugin_manager::{CapabilityCommand, SnapshotCapabilityProvider};
use serde_json::{Map, Value, json};

use crate::app::AppState;

static PROVIDER: OnceLock<Arc<SnapshotCapabilityProvider>> = OnceLock::new();
static LAST_SYNC_MS: AtomicU64 = AtomicU64::new(0);
/// 当前已同步到插件快照的（单集 id, 是否已拿到转写缓存）。
// state-ok: 记录上次推送给插件宿主的转写快照，桌面单例进程内串行同步。
static LAST_TRANSCRIPT: Mutex<Option<(String, bool)>> = Mutex::new(None);

const SYNC_INTERVAL: Duration = Duration::from_secs(1);

/// 全局共享的能力域快照提供者（注入 `ManagerConfig.capability_provider`）。
pub fn provider() -> Arc<SnapshotCapabilityProvider> {
    PROVIDER
        .get_or_init(|| Arc::new(SnapshotCapabilityProvider::new()))
        .clone()
}

fn now_unix_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

fn prefs_settings(app: &AppState) -> Map<String, Value> {
    let p = &app.prefs;
    let mut map = Map::new();
    map.insert("sidebar".into(), json!(p.sidebar()));
    map.insert("reducedMotion".into(), json!(p.reduced_motion()));
    map.insert("preservePitch".into(), json!(p.preserve_pitch()));
    map.insert("autoNext".into(), json!(p.auto_next()));
    map.insert("advanceSecs".into(), json!(p.advance_secs()));
    map.insert("singleStream".into(), json!(p.single_stream()));
    map.insert("remember".into(), json!(p.remember()));
    map.insert("skipAds".into(), json!(p.skip_ads()));
    map.insert("skipSilence".into(), json!(p.skip_silence()));
    map.insert("loudness".into(), json!(p.loudness()));
    map.insert("speed".into(), json!(p.speed()));
    map.insert("sleepMin".into(), json!(p.sleep_min()));
    map.insert("bilingual".into(), json!(p.bilingual()));
    map.insert("wordMode".into(), json!(p.word_mode()));
    map.insert("subtitlesOn".into(), json!(p.subtitles_on()));
    map.insert("translateAuto".into(), json!(p.translate_auto()));
    map.insert("autoRefreshH".into(), json!(p.auto_refresh_h()));
    map.insert("autoDownload".into(), json!(p.auto_download()));
    map.insert("offModules".into(), json!(p.off_modules()));
    map.insert("navHidden".into(), json!(p.nav_hidden()));
    map.insert("sidebarOrder".into(), json!(p.sidebar_order()));
    map.insert("navOrder".into(), json!(p.sidebar_order()));
    map
}

fn snapshot_library(app: &AppState) -> Value {
    let library = &app.library;
    let shows: Vec<Value> = library
        .catalog()
        .shows
        .iter()
        .map(|show| {
            json!({
                "slug": show.slug,
                "name": show.name,
                "description": show.desc,
                "categories": show.categories,
                "feed": show.feed,
                "art": show.art,
                "episodes": show.episodes,
                "subscribed": library.subscribed().contains(&show.slug),
            })
        })
        .collect();
    let episodes: Vec<Value> = library
        .episodes()
        .iter()
        .map(|ep| {
            let mut value = serde_json::to_value(ep).unwrap_or_else(|_| json!({}));
            if let Some(obj) = value.as_object_mut() {
                obj.insert(
                    "favorite".into(),
                    json!(library.favorites().contains(&ep.id)),
                );
                obj.insert(
                    "bookmarked".into(),
                    json!(library.bookmarks().iter().any(|b| b.ep == ep.id)),
                );
                obj.insert("displayTitle".into(), json!(ep.title));
            }
            value
        })
        .collect();
    json!({ "shows": shows, "episodes": episodes })
}

fn snapshot_player(app: &AppState) -> Value {
    let current = app.library.current_episode();
    let item = current.map(|ep| {
        json!({
            "id": ep.id,
            "show": ep.show,
            "title": ep.title,
            "durationSec": ep.seconds,
        })
    });
    json!({
        "playing": app.library.playing(),
        "episode": item,
        "elapsedSec": app.library.elapsed(),
        "queueLength": app.library.queue().len(),
        "volume": app.prefs.vol_cap(),
    })
}

fn snapshot_notes(app: &AppState) -> Vec<Value> {
    app.library
        .notes()
        .iter()
        .enumerate()
        .map(|(index, note)| {
            json!({
                "id": format!("note-{index}"),
                "title": note.title,
                "text": note.body,
                "show": note.show,
                "at": note.at,
            })
        })
        .collect()
}

fn sync_transcript(app: &AppState, provider: &SnapshotCapabilityProvider) {
    let current_id = app.library.current_episode().map(|ep| ep.id.clone());
    let mut guard = match LAST_TRANSCRIPT.lock() {
        Ok(guard) => guard,
        Err(_) => return,
    };
    let need_load = match (&*guard, &current_id) {
        (Some((last_id, had_doc)), Some(id)) => last_id != id || !had_doc,
        (None, Some(_)) => true,
        (_, None) => false,
    };
    if need_load {
        if let Some(id) = current_id.clone() {
            let doc = crate::transcript::cached_by_id(&id);
            if let Some(doc) = doc {
                let cues: Vec<Value> = doc
                    .cues
                    .iter()
                    .map(|cue| {
                        json!({
                            "startMs": (cue.t * 1000.0).round() as i64,
                            "endMs": (cue.end * 1000.0).round() as i64,
                            "text": cue.en,
                            "translation": cue.zh,
                        })
                    })
                    .collect();
                provider.set_transcript(
                    &id,
                    Some(json!({
                        "episodeId": id,
                        "audioSeconds": doc.audio_secs,
                        "cues": cues,
                    })),
                );
                *guard = Some((id, true));
            } else {
                provider.set_transcript(&id, None);
                *guard = Some((id, false));
            }
        } else {
            *guard = None;
        }
    }
}

fn sync_now(app: &AppState) {
    let provider = provider();
    provider.set_library(snapshot_library(app));
    provider.set_settings(prefs_settings(app));
    provider.set_player_state(snapshot_player(app));
    provider.set_notes(snapshot_notes(app));
    sync_transcript(app, &provider);
}

fn apply_command(app: &mut AppState, command: CapabilityCommand) -> bool {
    match command.method.as_str() {
        "player.control" => {
            let action = command
                .params
                .get("action")
                .and_then(Value::as_str)
                .unwrap_or("");
            match action {
                "play" => {
                    if !app.library.playing() {
                        app.toggle_play();
                    }
                    true
                }
                "pause" => {
                    if app.library.playing() {
                        app.toggle_play();
                    }
                    true
                }
                "toggle" => {
                    app.toggle_play();
                    true
                }
                "next" => {
                    app.next_episode();
                    true
                }
                "prev" => {
                    app.prev_episode();
                    true
                }
                "stop" => {
                    app.set_playing(false);
                    app.scrub_to(0.0);
                    true
                }
                "seek" => {
                    if let Some(seconds) = command.params.get("value").and_then(Value::as_f64) {
                        let max = app
                            .current_episode()
                            .map(|ep| ep.seconds as f64)
                            .filter(|max| *max > 0.0)
                            .unwrap_or(seconds);
                        app.scrub_to(seconds.clamp(0.0, max) as f32);
                        true
                    } else {
                        false
                    }
                }
                "volume" => {
                    if let Some(volume) = command.params.get("value").and_then(Value::as_f64) {
                        app.set_volume(volume.clamp(0.0, 1.0) as f32);
                        true
                    } else {
                        false
                    }
                }
                _ => false,
            }
        }
        "settings.set" => {
            let key = command
                .params
                .get("key")
                .and_then(Value::as_str)
                .unwrap_or("");
            let value = command.params.get("value").cloned().unwrap_or(Value::Null);
            let p = &mut app.prefs;
            match key {
                "reducedMotion" => value
                    .as_bool()
                    .map(|v| {
                        *p.reduced_motion_mut() = v;
                    })
                    .is_some(),
                "preservePitch" => value
                    .as_bool()
                    .map(|v| {
                        *p.preserve_pitch_mut() = v;
                    })
                    .is_some(),
                "autoNext" => value
                    .as_bool()
                    .map(|v| {
                        *p.auto_next_mut() = v;
                    })
                    .is_some(),
                "advanceSecs" => value
                    .as_u64()
                    .map(|v| {
                        *p.advance_secs_mut() = v.min(120) as u32;
                    })
                    .is_some(),
                "singleStream" => value
                    .as_bool()
                    .map(|v| {
                        *p.single_stream_mut() = v;
                    })
                    .is_some(),
                "remember" => value
                    .as_bool()
                    .map(|v| {
                        *p.remember_mut() = v;
                    })
                    .is_some(),
                "skipAds" => value
                    .as_bool()
                    .map(|v| {
                        *p.skip_ads_mut() = v;
                    })
                    .is_some(),
                "skipSilence" => value
                    .as_bool()
                    .map(|v| {
                        *p.skip_silence_mut() = v;
                    })
                    .is_some(),
                "loudness" => value
                    .as_bool()
                    .map(|v| {
                        *p.loudness_mut() = v;
                    })
                    .is_some(),
                "speed" => value
                    .as_f64()
                    .map(|v| {
                        *p.speed_mut() = (v as f32).clamp(0.5, 4.0);
                    })
                    .is_some(),
                "bilingual" => value
                    .as_bool()
                    .map(|v| {
                        *p.bilingual_mut() = v;
                    })
                    .is_some(),
                "wordMode" => value
                    .as_bool()
                    .map(|v| {
                        *p.word_mode_mut() = v;
                    })
                    .is_some(),
                "subtitlesOn" => value
                    .as_bool()
                    .map(|v| {
                        *p.subtitles_on_mut() = v;
                    })
                    .is_some(),
                "translateAuto" => value
                    .as_bool()
                    .map(|v| {
                        *p.translate_auto_mut() = v;
                    })
                    .is_some(),
                "autoDownload" => value
                    .as_bool()
                    .map(|v| {
                        *p.auto_download_mut() = v;
                    })
                    .is_some(),
                _ => false,
            }
        }
        _ => false,
    }
}

/// 在 UI tick 中同步快照并消费插件写命令；返回是否有可见状态变化。
pub fn tick(app: &mut AppState) -> bool {
    let now = now_unix_ms();
    let last = LAST_SYNC_MS.load(Ordering::Relaxed);
    if now.saturating_sub(last) >= SYNC_INTERVAL.as_millis() as u64
        && LAST_SYNC_MS
            .compare_exchange(last, now, Ordering::Relaxed, Ordering::Relaxed)
            .is_ok()
    {
        sync_now(app);
    }
    let commands = provider().drain_commands();
    let mut changed = false;
    for command in commands {
        if apply_command(app, command) {
            changed = true;
        }
    }
    changed
}
