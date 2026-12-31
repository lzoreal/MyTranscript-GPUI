//! 音源插件服务（Windows）：内置清单、HTTPS JSON 抓取、作品/音轨解析与播放条目构造。
//!
//! 清单协议与 Android 共用 `assets/audio-plugins/*.json` 及 `mt-core::audio_plugins` 的纯解析；
//! 不执行第三方 JS，网络出口统一 HTTPS + 响应大小上限。播放音源只由插件管理统一接入，不再从本地目录导入。

use std::io::Read;
use std::time::Duration;

use mt_core::Episode;
use mt_core::audio_plugins::{
    self as ap, AudioPluginDoc, AudioSourceSpec, AudioTrack, AudioWork, MAX_AUDIO_RESPONSE_BYTES,
};
use serde_json::Value;

const BUILTIN_RAW: [(&str, &str); 3] = [
    (
        "librivox",
        include_str!("../../assets/audio-plugins/librivox.json"),
    ),
    (
        "openverse",
        include_str!("../../assets/audio-plugins/openverse.json"),
    ),
    (
        "archive-music",
        include_str!("../../assets/audio-plugins/archive-music.json"),
    ),
];

pub fn builtin() -> Vec<AudioPluginDoc> {
    BUILTIN_RAW
        .iter()
        .filter_map(|(_, raw)| ap::parse_plugin_doc(raw).ok())
        .collect()
}

pub fn builtin_ids() -> Vec<String> {
    BUILTIN_RAW
        .iter()
        .map(|(id, _)| (*id).to_string())
        .collect()
}

fn validate_https_url(url: &str) -> Result<(), String> {
    if !url.starts_with("https://") {
        return Err("音源接口必须使用 HTTPS".into());
    }
    crate::net::validate_url(url)
}

fn get_json(url: &str) -> Result<Value, String> {
    validate_https_url(url)?;
    let agent = ureq::AgentBuilder::new()
        .timeout(Duration::from_secs(12))
        .build();
    let resp = agent
        .get(url)
        .set("User-Agent", "MyTranscript/1.0 (audio-plugin)")
        .set("Accept", "application/json")
        .call()
        .map_err(|e| match e {
            ureq::Error::Status(code, _) => format!("网络请求失败（HTTP {code}）"),
            _ => "网络请求失败".to_string(),
        })?;
    if !resp.get_url().starts_with("https://") {
        return Err("音源接口重定向到非 HTTPS 地址".into());
    }
    let mut raw = String::new();
    resp.into_reader()
        .take((MAX_AUDIO_RESPONSE_BYTES + 1) as u64)
        .read_to_string(&mut raw)
        .map_err(|e| format!("读取响应失败：{e}"))?;
    if raw.len() > MAX_AUDIO_RESPONSE_BYTES {
        return Err("音源响应过大".into());
    }
    ap::parse_json(&raw)
}

pub fn search(plugin: &AudioPluginDoc, query: &str) -> Result<Vec<AudioWork>, String> {
    let spec = plugin
        .audio_source
        .as_ref()
        .ok_or_else(|| "插件未声明音源".to_string())?;
    let q = query.trim();
    if q.is_empty() {
        return Ok(Vec::new());
    }
    let url = ap::search_url(spec, q);
    let root = get_json(&url)?;
    ap::parse_works(&plugin.id, spec, &root)
}

pub fn detail(plugin: &AudioPluginDoc, work: &AudioWork) -> Result<Vec<AudioTrack>, String> {
    let spec: &AudioSourceSpec = plugin
        .audio_source
        .as_ref()
        .ok_or_else(|| "插件未声明音源".to_string())?;
    let url = ap::detail_url(spec, work).ok_or_else(|| "该音源没有声明详情接口".to_string())?;
    let root = get_json(&url)?;
    ap::parse_tracks(&plugin.id, spec, work, &root)
}

fn episode_id(plugin_id: &str, work_id: &str, track_id: &str) -> String {
    let mut raw = format!("audioplugin:{plugin_id}:{work_id}:{track_id}");
    if raw.len() > 180 {
        raw.truncate(180);
    }
    raw
}

#[allow(clippy::too_many_arguments)]
fn make_episode(
    plugin: &AudioPluginDoc,
    work: &AudioWork,
    track_id: &str,
    title: &str,
    show: &str,
    stream: &str,
    seconds: Option<u32>,
    desc: &str,
) -> Option<Episode> {
    if !stream.starts_with("https://") {
        return None;
    }
    Some(Episode {
        id: episode_id(&plugin.id, &work.id, track_id),
        show: show.to_string(),
        slug: String::new(),
        title: title.to_string(),
        date: String::new(),
        stamp: (0, 0, 0),
        seconds: seconds.unwrap_or(0),
        desc: desc.to_string(),
        audio_url: stream.to_string(),
        transcript_url: String::new(),
        persons: Vec::new(),
        video_url: String::new(),
        alternates: Vec::new(),
        chapters: Vec::new(),
        chapters_url: String::new(),
    })
}

fn show_label(plugin: &AudioPluginDoc, artist: &str) -> String {
    let a = artist.trim();
    if a.is_empty() {
        plugin.name.clone()
    } else {
        format!("{} · {}", plugin.name, a)
    }
}

/// 搜索结果的单曲 / 直接可播条目：`stream` 非空才可播。
pub fn episode_for_work(plugin: &AudioPluginDoc, work: &AudioWork) -> Option<Episode> {
    if work.stream.is_empty() {
        return None;
    }
    let show = show_label(plugin, &work.artist);
    make_episode(
        plugin,
        work,
        &work.id,
        &work.title,
        &show,
        &work.stream,
        work.duration_seconds,
        &work.album,
    )
}

pub fn episode_for_track(
    plugin: &AudioPluginDoc,
    work: &AudioWork,
    track: &AudioTrack,
) -> Option<Episode> {
    let show = show_label(plugin, &work.artist);
    let desc = if work.artist.is_empty() {
        work.title.clone()
    } else {
        format!("{} · {}", work.title, work.artist)
    };
    make_episode(
        plugin,
        work,
        &track.id,
        &track.title,
        &show,
        &track.stream,
        track.duration_seconds,
        &desc,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builtin_manifests_load_and_cover_both_media() {
        let list = builtin();
        assert_eq!(list.len(), 3);
        assert!(
            list.iter()
                .any(|p| p.audio_source.as_ref().unwrap().media == ap::MEDIA_MUSIC)
        );
        assert!(
            list.iter()
                .any(|p| p.audio_source.as_ref().unwrap().media == ap::MEDIA_AUDIOBOOK)
        );
        let ids: Vec<_> = list.iter().map(|p| p.id.as_str()).collect();
        assert!(ids.contains(&"librivox"));
        assert!(ids.contains(&"openverse"));
        assert!(ids.contains(&"archive-music"));
    }

    #[test]
    fn builtin_librivox_episode_requires_https_stream() {
        let p = builtin().into_iter().find(|p| p.id == "librivox").unwrap();
        let work = AudioWork {
            plugin_id: "librivox".into(),
            id: "1".into(),
            title: "Book".into(),
            artist: "Author".into(),
            album: String::new(),
            cover: String::new(),
            stream: String::new(),
            duration_seconds: None,
        };
        assert!(episode_for_work(&p, &work).is_none());
        let track = AudioTrack {
            plugin_id: "librivox".into(),
            work_id: "1".into(),
            id: "2".into(),
            title: "Chapter".into(),
            artist: "Reader".into(),
            album: String::new(),
            cover: String::new(),
            stream: "https://archive.org/download/x/1.mp3".into(),
            duration_seconds: Some(60),
        };
        let ep = episode_for_track(&p, &work, &track).unwrap();
        assert_eq!(ep.audio_url, "https://archive.org/download/x/1.mp3");
        assert_eq!(ep.seconds, 60);
        assert!(ep.show.contains("LibriVox"));
    }
}
