//! 原生音乐首页数据层：账号、歌单、搜索与歌词来自音乐首页插件；
//! 播放直链由音乐首页插件自身（免费音频）或已启用的落雪（兼容 LX）插件解析，歌词使用原生播放器展示。

use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use gpui::RenderImage;
use mt_plugin_manager::{Permission, PluginSummary};
use serde_json::{Value, json};

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct MusicAccount {
    pub provider: String,
    pub label: String,
    pub logged_in: bool,
    pub uid: String,
    pub nickname: String,
    pub avatar_url: String,
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct MusicPlaylist {
    pub id: String,
    pub provider: String,
    pub name: String,
    pub cover_url: String,
    pub track_count: u32,
    pub creator: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct MusicTrack {
    pub id: String,
    pub provider: String,
    pub source: String,
    pub info: Value,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover_url: String,
    pub duration: u32,
}

#[derive(Clone, Debug, Default)]
pub struct LoginQr {
    pub provider: String,
    pub kind: String,
    pub image_url: String,
    pub image_data: String,
    pub url: String,
    pub key: String,
    pub tip: String,
    pub image: Option<Arc<RenderImage>>,
}

#[derive(Clone, Debug, Default)]
pub struct LoginPoll {
    pub state: String,
    pub message: String,
    pub account: Option<MusicAccount>,
}

pub fn music_plugins() -> Vec<PluginSummary> {
    crate::services::plugins::list()
        .unwrap_or_default()
        .into_iter()
        .filter(|s| {
            s.enabled
                && s.provides.iter().any(|role| role == "media.home")
                && s.granted_permissions.contains(&Permission::AudioMusic)
        })
        .collect()
}

/// 已启用且声明兼容 LX 的音源插件（用于解析播放直链）。
pub fn lx_plugins() -> Vec<PluginSummary> {
    crate::services::plugins::list()
        .unwrap_or_default()
        .into_iter()
        .filter(|s| {
            s.enabled && s.lx_compat && s.granted_permissions.contains(&Permission::AudioMusic)
        })
        .collect()
}

pub fn invoke_music(plugin_id: &str, method: &str, params: Value) -> Result<Value, String> {
    crate::services::plugins::invoke(plugin_id, method, params).map_err(|e| clean_plugin_error(&e))
}

fn clean_plugin_error(raw: &str) -> String {
    let mut text = raw.trim();
    if let Some(rest) = text.strip_prefix("[plugin_error] plugin call `")
        && let Some((_, msg)) = rest.split_once("` failed: ")
    {
        text = msg;
    }
    text.lines().next().unwrap_or(text).trim().to_string()
}

fn field_str(v: &Value, keys: &[&str]) -> String {
    for key in keys {
        if let Some(s) = v.get(*key).and_then(Value::as_str) {
            let s = s.trim();
            if !s.is_empty() && s != "null" {
                return s.to_string();
            }
        }
    }
    String::new()
}

fn field_u32(v: &Value, keys: &[&str]) -> u32 {
    for key in keys {
        let Some(value) = v.get(*key) else { continue };
        let n = value
            .as_u64()
            .or_else(|| value.as_str()?.parse().ok())
            .unwrap_or(0);
        if n > 0 {
            return n.min(u32::MAX as u64) as u32;
        }
    }
    0
}

pub fn parse_accounts(v: &Value) -> Vec<MusicAccount> {
    let mut out = Vec::new();
    let Some(items) = v.get("accounts").and_then(Value::as_array) else {
        return out;
    };
    for item in items {
        let provider = field_str(item, &["provider"]);
        if provider.is_empty() {
            continue;
        }
        let label = field_str(item, &["label"]);
        out.push(MusicAccount {
            label: if label.is_empty() {
                match provider.as_str() {
                    "netease" => "网易云音乐".into(),
                    "qq" => "QQ 音乐".into(),
                    _ => provider.clone(),
                }
            } else {
                label
            },
            provider,
            logged_in: item
                .get("loggedIn")
                .and_then(Value::as_bool)
                .unwrap_or(false),
            uid: field_str(item, &["uid"]),
            nickname: field_str(item, &["nickname"]),
            avatar_url: field_str(item, &["avatarUrl"]),
        });
    }
    out
}

pub fn parse_qr(v: &Value) -> LoginQr {
    LoginQr {
        provider: field_str(v, &["provider"]),
        kind: field_str(v, &["kind"]),
        image_url: field_str(v, &["imageUrl"]),
        image_data: field_str(v, &["imageData"]),
        url: field_str(v, &["url"]),
        key: field_str(v, &["key"]),
        tip: field_str(v, &["tip"]),
        image: None,
    }
}

pub fn parse_poll(v: &Value) -> LoginPoll {
    LoginPoll {
        state: field_str(v, &["state"]),
        message: field_str(v, &["message"]),
        account: v.get("account").and_then(|a| {
            parse_accounts(&json!({ "accounts": [a] }))
                .into_iter()
                .next()
        }),
    }
}

pub fn parse_playlists(v: &Value) -> Vec<MusicPlaylist> {
    let mut out = Vec::new();
    let Some(items) = v.get("items").and_then(Value::as_array) else {
        return out;
    };
    for item in items {
        let id = field_str(item, &["id"]);
        if id.is_empty() {
            continue;
        }
        out.push(MusicPlaylist {
            id,
            provider: field_str(item, &["provider"]),
            name: field_str(item, &["name"]),
            cover_url: field_str(item, &["coverUrl", "cover"]),
            track_count: field_u32(item, &["trackCount", "track_count"]),
            creator: field_str(item, &["creator"]),
        });
    }
    out
}

pub fn parse_tracks(v: &Value) -> Vec<MusicTrack> {
    let mut out = Vec::new();
    let Some(items) = v.get("items").and_then(Value::as_array) else {
        return out;
    };
    for item in items {
        let id = field_str(item, &["id"]);
        if id.is_empty() {
            continue;
        }
        let provider = field_str(item, &["provider"]);
        let source = field_str(item, &["source"]).to_lowercase();
        if source.is_empty() {
            continue;
        }
        out.push(MusicTrack {
            id,
            info: item.get("info").cloned().unwrap_or_else(|| json!({})),
            title: field_str(item, &["title", "name"]),
            artist: field_str(item, &["artist", "singer"]),
            album: field_str(item, &["album"]),
            cover_url: field_str(item, &["coverUrl", "cover"]),
            duration: field_u32(item, &["duration", "durationSeconds"]),
            provider,
            source,
        });
    }
    out
}

pub fn parse_lyrics(v: &Value) -> String {
    field_str(v, &["lyrics", "lrc"])
}

/// 把音乐曲目转成落雪插件 getStream 可识别的 track 负载。
pub fn track_payload(track: &MusicTrack) -> Value {
    json!({
        "id": track.id,
        "source": track.source,
        "info": track.info,
        "title": track.title,
        "artist": track.artist,
        "album": track.album,
        "coverUrl": track.cover_url,
        "duration": track.duration,
        "provider": track.provider,
    })
}

/// 解析播放直链：免费音频由音乐首页插件自身直出，其余依次尝试已启用的 LX 音源；返回 (插件 id, 直链)。
pub fn resolve_stream(track: &MusicTrack) -> Result<(String, String), String> {
    if track.source == "archive" || track.provider == "archive" {
        let plugin = music_plugins()
            .into_iter()
            .next()
            .ok_or_else(|| "音乐首页插件未启用".to_string())?;
        let v = invoke_music(
            &plugin.id,
            "sources.getStream",
            json!({ "track": track_payload(track), "quality": "standard" }),
        )?;
        let url = field_str(&v, &["url", "streamUrl"]);
        if url.starts_with("https://") {
            return Ok((plugin.id, url));
        }
        return Err(if url.is_empty() {
            "音源没有返回可播放地址".into()
        } else {
            "音源返回的播放地址必须使用 HTTPS".into()
        });
    }
    let plugins = lx_plugins();
    if plugins.is_empty() {
        return Err("没有启用的落雪音源插件".into());
    }
    let mut last = String::from("音源没有返回可播放地址");
    for plugin in plugins {
        match invoke_music(
            &plugin.id,
            "sources.getStream",
            json!({ "track": track_payload(track), "quality": "standard" }),
        ) {
            Ok(v) => {
                let url = field_str(&v, &["url", "streamUrl"]);
                if url.starts_with("https://") {
                    return Ok((plugin.id, url));
                }
                if !url.is_empty() {
                    last = "音源返回的播放地址必须使用 HTTPS".into();
                }
            }
            Err(e) => last = e,
        }
    }
    Err(last)
}

pub fn fetch_lyrics(music_plugin: &str, track: &MusicTrack) -> Result<String, String> {
    let value = invoke_music(
        music_plugin,
        "media.home.lyrics",
        json!({ "provider": track.provider, "track": track_payload(track) }),
    )?;
    Ok(parse_lyrics(&value))
}

fn image_cache() -> &'static Mutex<HashMap<String, Arc<RenderImage>>> {
    // state-ok: 封面渲染图缓存，按来源做进程级复用，生命周期跟随桌面应用。
    static CACHE: OnceLock<Mutex<HashMap<String, Arc<RenderImage>>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

/// 解码二维码图片：支持 `data:image/...;base64,` 与 HTTPS 图片地址（离线解码后给 GPUI 用）。
pub fn load_qr_image(qr: &LoginQr) -> Option<Arc<RenderImage>> {
    let source = if !qr.image_data.is_empty() {
        qr.image_data.clone()
    } else if !qr.image_url.is_empty() {
        qr.image_url.clone()
    } else {
        return None;
    };
    if let Some(hit) = image_cache().lock().ok()?.get(&source).cloned() {
        return Some(hit);
    }
    let bytes = if let Some(rest) = source.strip_prefix("data:") {
        let (_, b64) = rest.split_once(";base64,")?;
        base64_decode(b64)?
    } else if source.starts_with("https://") {
        crate::net::validate_url(&source).ok()?;
        let agent = ureq::AgentBuilder::new()
            .timeout(Duration::from_secs(12))
            .build();
        let resp = agent.get(&source).call().ok()?;
        let mut reader = std::io::Read::take(resp.into_reader(), 1024 * 1024 + 1);
        let mut bytes = Vec::new();
        std::io::Read::read_to_end(&mut reader, &mut bytes).ok()?;
        if bytes.len() > 1024 * 1024 {
            return None;
        }
        bytes
    } else {
        return None;
    };
    let mut rgba = image::load_from_memory(&bytes).ok()?.to_rgba8();
    let (w, h) = rgba.dimensions();
    if w == 0 || h == 0 {
        return None;
    }
    // GPUI RenderImage 使用 BGRA 字节序。
    for px in rgba.as_chunks_mut::<4>().0 {
        px.swap(0, 2);
    }
    let buffer = image::RgbaImage::from_raw(w, h, rgba.into_raw())?;
    let render = Arc::new(RenderImage::new(vec![image::Frame::new(buffer)]));
    if let Ok(mut map) = image_cache().lock() {
        map.insert(source, render.clone());
    }
    Some(render)
}

fn base64_decode(text: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(text.len() * 3 / 4);
    let mut buf = 0u32;
    let mut bits = 0u32;
    for ch in text.bytes() {
        let v = match ch {
            b'A'..=b'Z' => ch - b'A',
            b'a'..=b'z' => ch - b'a' + 26,
            b'0'..=b'9' => ch - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            b'=' => break,
            b'\n' | b'\r' | b' ' | b'\t' => continue,
            _ => return None,
        };
        buf = (buf << 6) | v as u32;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push((buf >> bits) as u8);
            buf &= (1 << bits) - 1;
        }
    }
    Some(out)
}

fn track_registry() -> &'static Mutex<HashMap<String, MusicTrack>> {
    // state-ok: 音乐曲目元数据表，供播放队列按合成单集 ID 反查，容量固定上限。
    static TRACKS: OnceLock<Mutex<HashMap<String, MusicTrack>>> = OnceLock::new();
    TRACKS.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn episode_id_for(track: &MusicTrack) -> String {
    let raw = format!("audiomusic:{}:{}", track.provider, track.id);
    let digest: String = mt_core::hash::hash_key(&raw).chars().take(12).collect();
    format!("audiomusic:{digest}")
}

pub fn remember_track(episode_id: &str, track: MusicTrack) {
    if let Ok(mut map) = track_registry().lock() {
        if map.len() > 128
            && !map.contains_key(episode_id)
            && let Some(oldest) = map.keys().next().cloned()
        {
            map.remove(&oldest);
        }
        map.insert(episode_id.to_string(), track);
    }
}

pub fn track_for_episode(episode_id: &str) -> Option<MusicTrack> {
    track_registry().lock().ok()?.get(episode_id).cloned()
}

pub fn episode_for_track(track: &MusicTrack, stream_url: &str) -> mt_core::Episode {
    let provider_label = match track.provider.as_str() {
        "netease" => "网易云音乐",
        "qq" => "QQ 音乐",
        _ => "音乐",
    };
    let show = if track.artist.is_empty() {
        provider_label.to_string()
    } else {
        format!("{} · {}", provider_label, track.artist)
    };
    let episode_id = episode_id_for(track);
    remember_track(&episode_id, track.clone());
    mt_core::Episode {
        id: episode_id,
        show,
        slug: format!("{}:{}", track.provider, track.id),
        title: track.title.clone(),
        date: "音乐".into(),
        stamp: (0, 0, 0),
        seconds: track.duration.max(1),
        desc: if track.album.is_empty() {
            track.artist.clone()
        } else {
            format!("{} · {}", track.artist, track.album)
        },
        audio_url: stream_url.to_string(),
        transcript_url: String::new(),
        persons: Vec::new(),
        video_url: String::new(),
        alternates: Vec::new(),
        chapters: Vec::new(),
        chapters_url: String::new(),
    }
}
