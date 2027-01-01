//! 插件平台 JS 音源接入：把已启用且授予音频权限的 QuickJS 插件适配为现有音源页数据模型。
//!
//! 搜索 / 详情 / 取播放地址都通过 `mt-plugin-manager` 调用 `sources.*`，网络与存储权限由
//! 共享宿主统一约束；这里只做结果映射与 HTTPS 校验。

use std::sync::mpsc::{self, Receiver};

use crate::services::audio_plugins as ap;
use mt_core::Episode;
use mt_core::audio_plugins::{
    self as model, AudioFieldMap, AudioPluginDoc, AudioQuerySpec, AudioSourceSpec, AudioTrack,
    AudioWork, MAX_AUDIO_TRACKS, MAX_AUDIO_WORKS,
};
use mt_plugin_manager::{Permission, PluginSummary};
use serde_json::{Value, json};

fn synthetic_spec(media: &str) -> AudioSourceSpec {
    let query = |url: &str| AudioQuerySpec {
        url: url.to_string(),
        items: String::new(),
        filter: None,
        map: AudioFieldMap {
            id: String::new(),
            title: String::new(),
            artist: None,
            album: None,
            cover: None,
            stream: None,
            duration_seconds: None,
        },
    };
    AudioSourceSpec {
        media: media.to_string(),
        search: query("https://plugin.invalid/search"),
        detail: Some(query("https://plugin.invalid/detail")),
    }
}

fn platform_doc(summary: &PluginSummary, media: &str) -> AudioPluginDoc {
    let mut capabilities = vec![if media == model::MEDIA_AUDIOBOOK {
        model::CAP_AUDIOBOOK.to_string()
    } else {
        model::CAP_MUSIC.to_string()
    }];
    if summary
        .granted_permissions
        .contains(&Permission::NetworkHttp)
    {
        capabilities.push("network.fetch".to_string());
    }
    AudioPluginDoc {
        id: summary.id.clone(),
        name: summary.name.clone(),
        version: summary.version.clone(),
        author: summary.author.clone(),
        description: summary.description.clone(),
        capabilities,
        audio_source: Some(synthetic_spec(media)),
    }
}

fn audio_media(summary: &PluginSummary) -> Option<&'static str> {
    if !summary.enabled {
        return None;
    }
    let g = &summary.granted_permissions;
    if g.contains(&Permission::AudioMusic) {
        Some(model::MEDIA_MUSIC)
    } else if g.contains(&Permission::AudioAudiobook) {
        Some(model::MEDIA_AUDIOBOOK)
    } else {
        None
    }
}

/// 已启用的插件平台音源，映射成音源页可识别的 `AudioPluginDoc`。
pub fn platform_audio_plugins() -> Vec<AudioPluginDoc> {
    let Ok(list) = crate::services::plugins::list() else {
        return Vec::new();
    };
    list.iter()
        .filter(|summary| summary.provides.is_empty())
        .filter_map(|summary| audio_media(summary).map(|media| platform_doc(summary, media)))
        .collect()
}

/// 音源页中的 `AudioPluginDoc` 是否来自插件平台合成描述。
pub fn is_platform_doc(doc: &AudioPluginDoc) -> bool {
    doc.audio_source
        .as_ref()
        .is_some_and(|spec| spec.search.url == "https://plugin.invalid/search")
}

pub fn is_platform_audio(plugin_id: &str) -> bool {
    crate::services::plugins::list()
        .map(|list| {
            list.iter()
                .any(|s| s.id == plugin_id && audio_media(s).is_some())
        })
        .unwrap_or(false)
}

fn manager() -> Result<std::sync::Arc<mt_plugin_manager::PluginManager>, String> {
    crate::services::plugins::start()
}

fn invoke(plugin_id: &str, method: &str, params: Value) -> Result<Value, String> {
    manager()?
        .invoke(plugin_id, method, params)
        .map_err(|err| err.to_string())
}

fn str_field(v: &Value, keys: &[&str]) -> String {
    for key in keys {
        if let Some(s) = v.get(*key).and_then(Value::as_str) {
            let s = s.trim();
            if !s.is_empty() {
                return s.to_string();
            }
        }
    }
    String::new()
}

fn duration_seconds(v: &Value) -> Option<u32> {
    let raw = v.get("duration").or_else(|| v.get("durationSeconds"))?;
    if let Some(n) = raw.as_u64() {
        return u32::try_from(n).ok().filter(|n| *n > 0);
    }
    if let Some(n) = raw.as_f64() {
        if n.is_finite() && n > 0.0 && n < u32::MAX as f64 {
            return Some(n.round() as u32);
        }
        return None;
    }
    raw.as_str()
        .and_then(|s| s.trim().parse::<f64>().ok())
        .filter(|n| n.is_finite() && *n > 0.0)
        .map(|n| n.round() as u32)
}

fn parse_works(plugin_id: &str, result: &Value) -> Vec<AudioWork> {
    let items = result
        .get("items")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default();
    items
        .iter()
        .filter_map(|item| {
            let id = str_field(item, &["id"]);
            if id.is_empty() {
                return None;
            }
            let title = {
                let t = str_field(item, &["title", "name"]);
                if t.is_empty() { id.clone() } else { t }
            };
            let stream = str_field(item, &["stream", "streamUrl", "url"]);
            Some(AudioWork {
                plugin_id: plugin_id.to_string(),
                id,
                title,
                artist: str_field(item, &["artist", "creator", "author"]),
                album: str_field(item, &["album", "collection"]),
                cover: str_field(item, &["coverUrl", "cover", "cover_url", "thumbnail"]),
                stream,
                duration_seconds: duration_seconds(item),
            })
        })
        .take(MAX_AUDIO_WORKS)
        .collect()
}

pub fn search(plugin_id: &str, query: &str) -> Result<Vec<AudioWork>, String> {
    let q = query.trim();
    if q.is_empty() {
        return Ok(Vec::new());
    }
    let result = invoke(
        plugin_id,
        "sources.search",
        json!({ "query": q, "options": { "page": 1 } }),
    )?;
    Ok(parse_works(plugin_id, &result))
}

fn parse_tracks(plugin_id: &str, work: &AudioWork, result: &Value) -> Vec<AudioTrack> {
    let items = result
        .get("items")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default();
    items
        .iter()
        .filter_map(|item| {
            let id = str_field(item, &["id"]);
            if id.is_empty() {
                return None;
            }
            let title = {
                let t = str_field(item, &["title", "name"]);
                if t.is_empty() { work.title.clone() } else { t }
            };
            let cover = {
                let c = str_field(item, &["coverUrl", "cover", "cover_url"]);
                if c.is_empty() { work.cover.clone() } else { c }
            };
            Some(AudioTrack {
                plugin_id: plugin_id.to_string(),
                work_id: work.id.clone(),
                id,
                title,
                artist: {
                    let a = str_field(item, &["artist", "creator", "author"]);
                    if a.is_empty() { work.artist.clone() } else { a }
                },
                album: {
                    let a = str_field(item, &["album"]);
                    if a.is_empty() { work.album.clone() } else { a }
                },
                cover,
                stream: str_field(item, &["stream", "streamUrl", "url"]),
                duration_seconds: duration_seconds(item),
            })
        })
        .take(MAX_AUDIO_TRACKS)
        .collect()
}

pub fn detail(plugin_id: &str, work: &AudioWork) -> Result<Vec<AudioTrack>, String> {
    let result = invoke(
        plugin_id,
        "sources.getTracks",
        json!({ "workId": work.id, "page": { "offset": 0, "limit": 100 } }),
    )?;
    let mut tracks = parse_tracks(plugin_id, work, &result);
    if tracks.is_empty() {
        let detail = invoke(
            plugin_id,
            "sources.getDetail",
            json!({ "workId": work.id, "id": work.id }),
        )?;
        tracks = parse_tracks(plugin_id, work, &detail);
    }
    Ok(tracks)
}

// 单次搜索的后台线程结果通过局部通道回传，由调用方轮询消费，不构成进程级状态。
pub fn spawn_search(
    plugins: Vec<AudioPluginDoc>,
    query: String,
) -> Receiver<(String, Result<Vec<AudioWork>, String>)> {
    // state-ok: 页面层只读通道接收端。
    let (tx, rx) = mpsc::channel::<(String, Result<Vec<AudioWork>, String>)>();
    for plugin in plugins {
        let tx = tx.clone();
        let q = query.clone();
        std::thread::spawn(move || {
            let res = if is_platform_doc(&plugin) {
                search(&plugin.id, &q)
            } else {
                ap::search(&plugin, &q)
            };
            let _ = tx.send((plugin.name, res));
        });
    }
    rx
}

// 单次作品详情请求的后台结果通道，生命周期与页面当前请求绑定。
pub fn spawn_detail(
    plugin: AudioPluginDoc,
    work: AudioWork,
) -> Receiver<Result<Vec<AudioTrack>, String>> {
    // state-ok: 页面层只读通道接收端。
    let (tx, rx) = mpsc::channel::<Result<Vec<AudioTrack>, String>>();
    std::thread::spawn(move || {
        let res = if is_platform_doc(&plugin) {
            detail(&plugin.id, &work)
        } else {
            ap::detail(&plugin, &work)
        };
        let _ = tx.send(res);
    });
    rx
}

fn track_payload(work: &AudioWork, track: &AudioTrack) -> Value {
    json!({
        "id": track.id,
        "title": track.title,
        "artist": track.artist,
        "album": track.album,
        "coverUrl": track.cover,
        "duration": track.duration_seconds,
        "workId": work.id,
        "work": { "id": work.id, "title": work.title, "artist": work.artist, "coverUrl": work.cover },
    })
}

/// 通过插件解析音轨播放地址并构造播放队列条目；仅接受 HTTPS 地址。
pub fn episode_for_track(
    plugin: &AudioPluginDoc,
    work: &AudioWork,
    track: &AudioTrack,
) -> Result<Episode, String> {
    let mut resolved = track.clone();
    if resolved.stream.is_empty() {
        let result = invoke(
            &plugin.id,
            "sources.getStream",
            json!({ "track": track_payload(work, track), "quality": "standard" }),
        )?;
        resolved.stream = str_field(&result, &["url", "streamUrl"]);
        if let Some(mime) = result.get("mime").and_then(Value::as_str) {
            let _ = mime;
        }
    }
    if resolved.stream.is_empty() {
        return Err("音源没有返回可播放地址".to_string());
    }
    if !resolved.stream.starts_with("https://") {
        return Err("音源返回的播放地址必须使用 HTTPS".to_string());
    }
    crate::net::validate_url(&resolved.stream)?;
    ap::episode_for_track(plugin, work, &resolved)
        .ok_or_else(|| "音轨地址无效，无法播放".to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_works_and_tracks_from_plugin_shapes() {
        let result = json!({
            "items": [
                { "id": "archive:demo", "title": "Demo", "creator": "Ada", "coverUrl": "https://archive.org/cover.jpg" },
                { "id": "" }
            ]
        });
        let works = parse_works("archive-audio", &result);
        assert_eq!(works.len(), 1);
        assert_eq!(works[0].artist, "Ada");
        assert_eq!(works[0].cover, "https://archive.org/cover.jpg");

        let work = works[0].clone();
        let tracks = parse_tracks(
            "archive-audio",
            &work,
            &json!({ "items": [
                { "id": "demo/a.mp3", "title": "Track A", "duration": 12.6 },
                { "id": "demo/b.mp3", "title": "Track B", "durationSeconds": 7 }
            ] }),
        );
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].work_id, "archive:demo");
        assert_eq!(tracks[0].artist, "Ada");
        assert_eq!(tracks[0].duration_seconds, Some(13));
        assert_eq!(tracks[1].duration_seconds, Some(7));
    }

    #[test]
    fn synthetic_doc_exposes_detail_and_media() {
        let doc = platform_doc(
            &PluginSummary {
                id: "archive-audio".into(),
                name: "Archive".into(),
                version: "1.0.0".into(),
                author: "MyTranscript".into(),
                description: String::new(),
                runtime: mt_plugin_manager::RuntimeKind::QuickJs,
                enabled: true,
                loaded: true,
                healthy: true,
                last_error: None,
                consecutive_failures: 0,
                api_compatibility: "1".into(),
                permissions: vec![Permission::AudioMusic],
                granted_permissions: vec![Permission::AudioMusic, Permission::NetworkHttp],
                provides: Vec::new(),
                lx_compat: false,
                signature_status: "unsigned".into(),
                signature_key_id: String::new(),
                signature_public_key: String::new(),
            },
            model::MEDIA_MUSIC,
        );
        let spec = doc.audio_source.as_ref().unwrap();
        assert_eq!(spec.media, model::MEDIA_MUSIC);
        assert!(spec.detail.is_some());
        assert!(doc.capabilities.iter().any(|c| c == model::CAP_MUSIC));
    }
}
