//! 通用媒体首页契约与数据模型。
//!
//! 桌面宿主页面只依赖 `MediaProvider` 与这里的模型；具体由哪个插件（或本地服务）
//! 提供账号、歌单、搜索、歌词与播放直链由组合根注册的提供者决定。

use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex, OnceLock};
use std::time::Duration;

use gpui::RenderImage;
use serde_json::Value;

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct MediaAccount {
    pub provider: String,
    pub label: String,
    pub logged_in: bool,
    pub uid: String,
    pub nickname: String,
    pub avatar_url: String,
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct MediaPlaylist {
    pub id: String,
    pub provider: String,
    pub name: String,
    pub cover_url: String,
    pub track_count: u32,
    pub creator: String,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct MediaTrack {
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
pub struct MediaQr {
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
pub struct MediaPoll {
    pub state: String,
    pub message: String,
    pub account: Option<MediaAccount>,
}

/// 媒体首页数据提供者契约。宿主仅通过该接口访问账号、歌单、搜索、歌词与播放直链。
pub trait MediaProvider: Send + Sync {
    fn id(&self) -> &str;
    fn available(&self) -> bool;

    /// 让提供者幂等安装/升级自身依赖的运行时组件（默认无事可做）。
    fn ensure_installed(&self) {}

    fn accounts(&self) -> Result<Vec<MediaAccount>, String>;
    fn login_qr(&self, provider: &str) -> Result<MediaQr, String>;
    fn login_poll(&self, provider: &str, key: &str) -> Result<MediaPoll, String>;
    fn logout(&self, provider: &str) -> Result<(), String>;
    fn playlists(&self, provider: &str) -> Result<Vec<MediaPlaylist>, String>;
    fn recommended(&self, provider: &str) -> Result<Vec<MediaPlaylist>, String>;
    fn playlist_tracks(&self, provider: &str, id: &str) -> Result<Vec<MediaTrack>, String>;
    fn search(&self, provider: &str, query: &str) -> Result<Vec<MediaTrack>, String>;
    fn lyrics(&self, track: &MediaTrack) -> Result<String, String>;
    fn resolve_stream(&self, track: &MediaTrack) -> Result<(String, String), String>;
}

/// 未注册任何提供者时的占位实现：所有能力都返回明确不可用错误。
pub struct UnavailableMediaProvider;

impl MediaProvider for UnavailableMediaProvider {
    fn id(&self) -> &str {
        "unavailable"
    }

    fn available(&self) -> bool {
        false
    }

    fn accounts(&self) -> Result<Vec<MediaAccount>, String> {
        Err(unavailable_error())
    }

    fn login_qr(&self, _provider: &str) -> Result<MediaQr, String> {
        Err(unavailable_error())
    }

    fn login_poll(&self, _provider: &str, _key: &str) -> Result<MediaPoll, String> {
        Err(unavailable_error())
    }

    fn logout(&self, _provider: &str) -> Result<(), String> {
        Err(unavailable_error())
    }

    fn playlists(&self, _provider: &str) -> Result<Vec<MediaPlaylist>, String> {
        Err(unavailable_error())
    }

    fn recommended(&self, _provider: &str) -> Result<Vec<MediaPlaylist>, String> {
        Err(unavailable_error())
    }

    fn playlist_tracks(&self, _provider: &str, _id: &str) -> Result<Vec<MediaTrack>, String> {
        Err(unavailable_error())
    }

    fn search(&self, _provider: &str, _query: &str) -> Result<Vec<MediaTrack>, String> {
        Err(unavailable_error())
    }

    fn lyrics(&self, _track: &MediaTrack) -> Result<String, String> {
        Err(unavailable_error())
    }

    fn resolve_stream(&self, _track: &MediaTrack) -> Result<(String, String), String> {
        Err(unavailable_error())
    }
}

fn unavailable_error() -> String {
    "媒体插件未启用".to_string()
}

// state-ok: 媒体提供者进程级注册表，由组合根写入、各线程读取；与 AppState 分离以便提前在后台请求线程访问。
static PROVIDER: OnceLock<Mutex<Option<Arc<dyn MediaProvider>>>> = OnceLock::new();
static UNAVAILABLE: LazyLock<Arc<dyn MediaProvider>> =
    LazyLock::new(|| Arc::new(UnavailableMediaProvider));

fn provider_slot() -> &'static Mutex<Option<Arc<dyn MediaProvider>>> {
    PROVIDER.get_or_init(|| Mutex::new(None))
}

/// 组合根注册当前媒体提供者；重复注册会替换旧实现，便于插件重载与测试。
pub fn install_provider(provider: impl MediaProvider + 'static) {
    if let Ok(mut slot) = provider_slot().lock() {
        *slot = Some(Arc::new(provider));
    }
}

pub fn provider() -> Arc<dyn MediaProvider> {
    provider_slot()
        .lock()
        .ok()
        .and_then(|slot| slot.clone())
        .unwrap_or_else(|| UNAVAILABLE.clone())
}

pub fn ensure_installed() {
    provider().ensure_installed();
}

fn image_cache() -> &'static Mutex<HashMap<String, Arc<RenderImage>>> {
    // state-ok: 封面渲染图缓存，按来源做进程级复用，生命周期跟随桌面应用。
    static CACHE: OnceLock<Mutex<HashMap<String, Arc<RenderImage>>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

/// 解码二维码图片：支持 `data:image/...;base64,` 与 HTTPS 图片地址（离线解码后给 GPUI 用）。
pub fn load_qr_image(qr: &MediaQr) -> Option<Arc<RenderImage>> {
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

fn track_registry() -> &'static Mutex<HashMap<String, MediaTrack>> {
    // state-ok: 音乐曲目元数据表，供播放队列按合成单集 ID 反查，容量固定上限。
    static TRACKS: OnceLock<Mutex<HashMap<String, MediaTrack>>> = OnceLock::new();
    TRACKS.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn episode_id_for(track: &MediaTrack) -> String {
    let raw = format!("audiomusic:{}:{}", track.provider, track.id);
    let digest: String = mt_core::hash::hash_key(&raw).chars().take(12).collect();
    format!("audiomusic:{digest}")
}

pub fn remember_track(episode_id: &str, track: MediaTrack) {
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

pub fn track_for_episode(episode_id: &str) -> Option<MediaTrack> {
    track_registry().lock().ok()?.get(episode_id).cloned()
}

pub fn episode_for_track(track: &MediaTrack, stream_url: &str) -> mt_core::Episode {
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unavailable_provider_reports_clear_error() {
        let p = UnavailableMediaProvider;
        assert!(!p.available());
        assert_eq!(p.accounts().unwrap_err(), "媒体插件未启用");
    }

    #[test]
    fn install_provider_replaces_slot_and_can_reset() {
        struct Dummy;
        impl MediaProvider for Dummy {
            fn id(&self) -> &str {
                "dummy"
            }
            fn available(&self) -> bool {
                true
            }
            fn accounts(&self) -> Result<Vec<MediaAccount>, String> {
                Ok(Vec::new())
            }
            fn login_qr(&self, _: &str) -> Result<MediaQr, String> {
                Err("x".into())
            }
            fn login_poll(&self, _: &str, _: &str) -> Result<MediaPoll, String> {
                Err("x".into())
            }
            fn logout(&self, _: &str) -> Result<(), String> {
                Err("x".into())
            }
            fn playlists(&self, _: &str) -> Result<Vec<MediaPlaylist>, String> {
                Err("x".into())
            }
            fn recommended(&self, _: &str) -> Result<Vec<MediaPlaylist>, String> {
                Err("x".into())
            }
            fn playlist_tracks(&self, _: &str, _: &str) -> Result<Vec<MediaTrack>, String> {
                Err("x".into())
            }
            fn search(&self, _: &str, _: &str) -> Result<Vec<MediaTrack>, String> {
                Err("x".into())
            }
            fn lyrics(&self, _: &MediaTrack) -> Result<String, String> {
                Err("x".into())
            }
            fn resolve_stream(&self, _: &MediaTrack) -> Result<(String, String), String> {
                Err("x".into())
            }
        }
        install_provider(Dummy);
        assert_eq!(provider().id(), "dummy");
        assert!(provider().available());
        if let Ok(mut slot) = provider_slot().lock() {
            *slot = None;
        }
        assert!(!provider().available());
    }
}
