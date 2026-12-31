//! 插件平台媒体首页适配器：把提供 `media.home` 角色的插件与落雪音源适配为 `MediaProvider`。
//!
//! `media.home.*` 方法名、权限过滤、落雪取链与错误清洗都收敛在本文件；
//! 宿主页面与播放流程只依赖 `services::media` 契约。

use mt_plugin_manager::{Permission, PluginSummary};
use serde_json::{Value, json};

use super::media::{MediaAccount, MediaPlaylist, MediaPoll, MediaProvider, MediaQr, MediaTrack};

pub struct PluginMediaProvider;

impl MediaProvider for PluginMediaProvider {
    fn id(&self) -> &str {
        "music-home"
    }

    fn available(&self) -> bool {
        !music_plugins().is_empty()
    }

    fn ensure_installed(&self) {
        // 幂等安装/升级随桌面端打包的内置媒体首页插件；不改变用户的启停与授权选择。
        let _ = crate::services::plugins::install_builtin("music-home");
    }

    fn accounts(&self) -> Result<Vec<MediaAccount>, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(&plugin.id, "media.home.accounts", json!({}))?;
        Ok(parse_accounts(&v))
    }

    fn login_qr(&self, provider: &str) -> Result<MediaQr, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(
            &plugin.id,
            "media.home.loginQr",
            json!({ "provider": provider }),
        )?;
        Ok(parse_qr(&v))
    }

    fn login_poll(&self, provider: &str, key: &str) -> Result<MediaPoll, String> {
        let plugin = primary_plugin()?;
        let mut params = json!({ "provider": provider });
        if !key.is_empty() {
            params["key"] = json!(key);
        }
        let v = invoke_music(&plugin.id, "media.home.loginPoll", params)?;
        Ok(parse_poll(&v))
    }

    fn logout(&self, provider: &str) -> Result<(), String> {
        let plugin = primary_plugin()?;
        invoke_music(
            &plugin.id,
            "media.home.logout",
            json!({ "provider": provider }),
        )
        .map(|_| ())
    }

    fn playlists(&self, provider: &str) -> Result<Vec<MediaPlaylist>, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(
            &plugin.id,
            "media.home.playlists",
            json!({ "provider": provider }),
        )?;
        Ok(parse_playlists(&v))
    }

    fn recommended(&self, provider: &str) -> Result<Vec<MediaPlaylist>, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(
            &plugin.id,
            "media.home.recommended",
            json!({ "provider": provider }),
        )?;
        Ok(parse_playlists(&v))
    }

    fn playlist_tracks(&self, provider: &str, id: &str) -> Result<Vec<MediaTrack>, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(
            &plugin.id,
            "media.home.playlistTracks",
            json!({ "provider": provider, "id": id }),
        )?;
        Ok(parse_tracks(&v))
    }

    fn search(&self, provider: &str, query: &str) -> Result<Vec<MediaTrack>, String> {
        let plugin = primary_plugin()?;
        let v = invoke_music(
            &plugin.id,
            "media.home.search",
            json!({ "provider": provider, "query": query }),
        )?;
        Ok(parse_tracks(&v))
    }

    fn lyrics(&self, track: &MediaTrack) -> Result<String, String> {
        let plugin = primary_plugin()?;
        let value = invoke_music(
            &plugin.id,
            "media.home.lyrics",
            json!({ "provider": track.provider, "track": track_payload(track) }),
        )?;
        Ok(parse_lyrics(&value))
    }

    fn resolve_stream(&self, track: &MediaTrack) -> Result<(String, String), String> {
        if track.source == "archive" || track.provider == "archive" {
            let plugin = primary_plugin()?;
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
}

fn primary_plugin() -> Result<PluginSummary, String> {
    music_plugins()
        .into_iter()
        .next()
        .ok_or_else(|| "音乐首页插件未启用".to_string())
}

fn music_plugins() -> Vec<PluginSummary> {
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
fn lx_plugins() -> Vec<PluginSummary> {
    crate::services::plugins::list()
        .unwrap_or_default()
        .into_iter()
        .filter(|s| {
            s.enabled && s.lx_compat && s.granted_permissions.contains(&Permission::AudioMusic)
        })
        .collect()
}

fn invoke_music(plugin_id: &str, method: &str, params: Value) -> Result<Value, String> {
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

fn parse_accounts(v: &Value) -> Vec<MediaAccount> {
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
        out.push(MediaAccount {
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

fn parse_qr(v: &Value) -> MediaQr {
    MediaQr {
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

fn parse_poll(v: &Value) -> MediaPoll {
    MediaPoll {
        state: field_str(v, &["state"]),
        message: field_str(v, &["message"]),
        account: v.get("account").and_then(|a| {
            parse_accounts(&json!({ "accounts": [a] }))
                .into_iter()
                .next()
        }),
    }
}

fn parse_playlists(v: &Value) -> Vec<MediaPlaylist> {
    let mut out = Vec::new();
    let Some(items) = v.get("items").and_then(Value::as_array) else {
        return out;
    };
    for item in items {
        let id = field_str(item, &["id"]);
        if id.is_empty() {
            continue;
        }
        out.push(MediaPlaylist {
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

fn parse_tracks(v: &Value) -> Vec<MediaTrack> {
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
        out.push(MediaTrack {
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

fn parse_lyrics(v: &Value) -> String {
    field_str(v, &["lyrics", "lrc"])
}

/// 把音乐曲目转成落雪插件 getStream 可识别的 track 负载。
fn track_payload(track: &MediaTrack) -> Value {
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_accounts_and_tracks_from_provider_payload() {
        let accounts = parse_accounts(&json!({
            "accounts": [{
                "provider": "netease",
                "label": "",
                "loggedIn": true,
                "uid": "42",
                "nickname": "听友",
                "avatarUrl": "https://example.test/a.jpg"
            }]
        }));
        assert_eq!(accounts.len(), 1);
        assert_eq!(accounts[0].label, "网易云音乐");
        assert!(accounts[0].logged_in);

        let tracks = parse_tracks(&json!({
            "items": [{
                "id": "t1",
                "provider": "qq",
                "source": "netease",
                "title": "歌曲",
                "artist": "歌手",
                "album": "专辑",
                "duration": 180,
                "info": { "x": 1 }
            }]
        }));
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].source, "netease");
        assert_eq!(track_payload(&tracks[0])["provider"], "qq");
    }
}
