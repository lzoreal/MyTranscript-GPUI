//! 声明式音源插件：清单解析、模板渲染与 JSON 响应映射（纯逻辑、无 IO）。
//!
//! 对齐 MusicFree / LX Music 自定义音源的能力模型（搜索 → 作品详情 → 可播放音轨），
//! 但不执行第三方 JS：插件只声明 HTTPS 接口、条目路径与字段映射，由宿主统一抓取与解析。
//! Android（`AudioPluginRules.kt`）与 Windows 共用 `assets/audio-plugins/*.json` 里的清单。

use serde::{Deserialize, Serialize};
use serde_json::Value;

pub const MAX_AUDIO_PLUGINS: usize = 20;
pub const MAX_AUDIO_WORKS: usize = 60;
pub const MAX_AUDIO_TRACKS: usize = 300;
pub const MAX_AUDIO_TEXT: usize = 4000;
pub const MAX_AUDIO_RESPONSE_BYTES: usize = 2 * 1024 * 1024;

pub const MEDIA_MUSIC: &str = "music";
pub const MEDIA_AUDIOBOOK: &str = "audiobook";

pub const CAP_MUSIC: &str = "audio.music";
pub const CAP_AUDIOBOOK: &str = "audio.audiobook";

/// 音源插件清单（`plugin.json` 里的 `audioSource` 字段）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioSourceSpec {
    pub media: String,
    pub search: AudioQuerySpec,
    #[serde(default)]
    pub detail: Option<AudioQuerySpec>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioQuerySpec {
    pub url: String,
    pub items: String,
    #[serde(default)]
    pub filter: Option<AudioFilterSpec>,
    pub map: AudioFieldMap,
}

/// 可选条目过滤：同时给出的条件全部满足才保留。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioFilterSpec {
    pub path: String,
    #[serde(default)]
    pub equals: Option<String>,
    #[serde(default)]
    pub ends_with: Option<String>,
    #[serde(default)]
    pub contains: Option<String>,
}

/// 字段映射值：JSON 点路径（如 `authors.0.last_name`），`stream` 还支持
/// `{workId}` / `{name}` 这类模板变量（宿主按 URL 组件转义后拼进直链）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioFieldMap {
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub artist: Option<String>,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub cover: Option<String>,
    #[serde(default)]
    pub stream: Option<String>,
    #[serde(default)]
    pub duration_seconds: Option<String>,
}

/// 搜索结果里的作品（曲目单曲 / 有声书 / 专辑）。搜索响应可直接给出 `stream`。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioWork {
    pub plugin_id: String,
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover: String,
    pub stream: String,
    pub duration_seconds: Option<u32>,
}

/// 作品详情里的一集 / 一首可播放音轨。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioTrack {
    pub plugin_id: String,
    pub work_id: String,
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub cover: String,
    pub stream: String,
    pub duration_seconds: Option<u32>,
}

/// 完整音源插件清单（对应 `assets/audio-plugins/*.json` 与用户安装的 `.json`）。
#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioPluginDoc {
    pub id: String,
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub capabilities: Vec<String>,
    #[serde(default)]
    pub audio_source: Option<AudioSourceSpec>,
}

/// 解析并校验音源插件清单；id / 名称 / 版本边界与现有插件清单一致。
pub fn parse_plugin_doc(raw: &str) -> Result<AudioPluginDoc, String> {
    if raw.len() > 64 * 1024 {
        return Err("插件清单超过 64 KB".into());
    }
    let doc: AudioPluginDoc = serde_json::from_str(raw.trim_start_matches('\u{feff}'))
        .map_err(|e| format!("插件清单不是有效的 JSON：{e}"))?;
    if !valid_plugin_id(&doc.id) {
        return Err("插件 id 需为 2–40 位小写字母、数字、点、横线或下划线".into());
    }
    let name_len = doc.name.trim().chars().count();
    if name_len == 0 || name_len > 40 {
        return Err("插件名称需为 1–40 个字符".into());
    }
    let ver_len = doc.version.trim().chars().count();
    if ver_len == 0 || ver_len > 20 {
        return Err("插件版本需为 1–20 个字符".into());
    }
    let Some(spec) = &doc.audio_source else {
        return Err("插件清单缺少 audioSource".into());
    };
    validate_spec(spec, &doc.capabilities)?;
    for cap in &doc.capabilities {
        if !matches!(
            cap.as_str(),
            "audio.music"
                | "audio.audiobook"
                | "network.fetch"
                | "ui.page"
                | "library.read"
                | "transcript.read"
                | "player.read"
                | "notes.read"
        ) {
            return Err(format!("插件清单请求了宿主不支持的权限：{cap}"));
        }
    }
    Ok(doc)
}

pub fn valid_plugin_id(id: &str) -> bool {
    let n = id.len();
    (2..=40).contains(&n)
        && id
            .chars()
            .next()
            .is_some_and(|c| c.is_ascii_lowercase() || c.is_ascii_digit())
        && id
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || matches!(c, '.' | '_' | '-'))
        && !id.chars().all(|c| c == '.')
}

/// 校验 `audioSource`，并与插件 `capabilities` 对齐（声明了 media 就必须申请对应能力）。
pub fn validate_spec(spec: &AudioSourceSpec, capabilities: &[String]) -> Result<(), String> {
    if spec.media != MEDIA_MUSIC && spec.media != MEDIA_AUDIOBOOK {
        return Err("audioSource.media 只能是 music 或 audiobook".into());
    }
    let need = if spec.media == MEDIA_MUSIC {
        CAP_MUSIC
    } else {
        CAP_AUDIOBOOK
    };
    if !capabilities.iter().any(|c| c == need) {
        return Err(format!("音源插件需声明 {need} 能力"));
    }
    validate_query(&spec.search, false)?;
    if let Some(d) = &spec.detail {
        validate_query(d, true)?;
    }
    Ok(())
}

pub fn validate_query(q: &AudioQuerySpec, detail: bool) -> Result<(), String> {
    validate_https_template(
        &q.url,
        if detail {
            "audioSource.detail.url"
        } else {
            "audioSource.search.url"
        },
    )?;
    validate_path(&q.items)?;
    if q.items.len() > 120 {
        return Err("audioSource.items 路径过长".into());
    }
    if let Some(f) = &q.filter {
        validate_path(&f.path)?;
        if f.path.len() > 120 {
            return Err("audioSource.filter.path 路径过长".into());
        }
        if f.equals.is_none() && f.ends_with.is_none() && f.contains.is_none() {
            return Err("audioSource.filter 至少需要 equals / endsWith / contains 之一".into());
        }
        for v in [&f.equals, &f.ends_with, &f.contains].into_iter().flatten() {
            if v.len() > 120 {
                return Err("audioSource.filter 条件过长".into());
            }
        }
    }
    validate_path(&q.map.id)?;
    validate_path(&q.map.title)?;
    for (name, v) in [
        ("artist", &q.map.artist),
        ("album", &q.map.album),
        ("cover", &q.map.cover),
        ("stream", &q.map.stream),
        ("durationSeconds", &q.map.duration_seconds),
    ] {
        if let Some(p) = v {
            if p.len() > 200 {
                return Err(format!("audioSource.map.{name} 过长"));
            }
            // stream 允许整体是 URL 模板；其余必须是点路径。
            if !(name == "stream" && p.contains('{')) && !valid_path_text(p) {
                return Err(format!("audioSource.map.{name} 不是合法的字段路径"));
            }
        }
    }
    match &q.map.stream {
        Some(s) if s.is_empty() => return Err("audioSource.map.stream 不能为空".into()),
        _ => {}
    }
    Ok(())
}

fn validate_https_template(url: &str, what: &str) -> Result<(), String> {
    if url.len() > 600 {
        return Err(format!("{what} 过长"));
    }
    if !url.starts_with("https://") {
        return Err(format!("{what} 必须使用 https://"));
    }
    if url.chars().any(|c| c.is_whitespace() || c.is_control()) {
        return Err(format!("{what} 不能包含空白或控制字符"));
    }
    let rest = &url["https://".len()..];
    let host = rest.split(['/', '?', '#']).next().unwrap_or("");
    if host.is_empty() {
        return Err(format!("{what} 缺少主机名"));
    }
    Ok(())
}

fn valid_path_text(path: &str) -> bool {
    !path.is_empty()
        && path.split('.').all(|seg| {
            !seg.is_empty()
                && seg
                    .chars()
                    .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-' || c == '*')
        })
}

fn validate_path(path: &str) -> Result<(), String> {
    if !valid_path_text(path) {
        return Err("audioSource 条目路径需为点分隔的字段名或数组下标".into());
    }
    Ok(())
}

/// 按点路径取值：对象取键、数组取数字下标或 `*`（仅首层展开不支持，`*` 作 `0` 处理不推荐）。
pub fn resolve_path<'a>(root: &'a Value, path: &str) -> Option<&'a Value> {
    let mut cur = root;
    for seg in path.split('.') {
        if seg.is_empty() {
            return None;
        }
        match cur {
            Value::Object(map) => cur = map.get(seg)?,
            Value::Array(arr) => {
                let idx: usize = seg.parse().ok()?;
                cur = arr.get(idx)?;
            }
            _ => return None,
        }
    }
    Some(cur)
}

fn scalar_string(v: &Value) -> String {
    match v {
        Value::String(s) => s.trim().to_string(),
        Value::Number(n) => n.to_string(),
        Value::Bool(b) => b.to_string(),
        _ => String::new(),
    }
}

/// 取字段值：字符串 / 数字 / 布尔转文本，缺省返回空串。
pub fn field_string(item: &Value, path: Option<&str>) -> String {
    path.and_then(|p| resolve_path(item, p))
        .map(scalar_string)
        .map(|s| s.chars().take(MAX_AUDIO_TEXT).collect())
        .unwrap_or_default()
}

fn work_vars(work: &AudioWork) -> Vec<(String, String)> {
    vec![
        ("workId".into(), work.id.clone()),
        ("id".into(), work.id.clone()),
        ("workTitle".into(), work.title.clone()),
        ("workArtist".into(), work.artist.clone()),
        ("workCover".into(), work.cover.clone()),
    ]
}

fn item_vars(item: &Value) -> Vec<(String, String)> {
    let mut out = Vec::new();
    if let Value::Object(map) = item {
        for (k, v) in map {
            if v.is_string() || v.is_number() || v.is_boolean() {
                out.push((k.clone(), scalar_string(v)));
            }
        }
    }
    out
}

/// `{name}` 模板替换；`encode=true` 时按 URL 组件转义（空格编码为 `%20`）。
pub fn render_template(tpl: &str, vars: &[(String, String)], encode: bool) -> String {
    let mut out = String::with_capacity(tpl.len() + 32);
    let bytes = tpl.as_bytes();
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] == b'{'
            && let Some(end_rel) = tpl[i + 1..].find('}')
        {
            let end = i + 1 + end_rel;
            let key = &tpl[i + 1..end];
            if let Some((_, val)) = vars.iter().find(|(k, _)| k == key) {
                out.push_str(&if encode {
                    encode_component(val)
                } else {
                    val.clone()
                });
                i = end + 1;
                continue;
            }
        }
        let ch = tpl[i..].chars().next().unwrap_or('\0');
        let len = ch.len_utf8();
        out.push_str(&tpl[i..i + len]);
        i += len;
    }
    out
}

pub fn encode_component(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 16);
    for b in s.as_bytes() {
        let keep = b.is_ascii_alphanumeric() || matches!(*b, b'-' | b'_' | b'.' | b'~');
        if keep {
            out.push(*b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

/// 路由字段：普通字段用点路径取值；`stream` 若带 `{...}` 则先取模板本身再渲染。
fn map_field(item: &Value, spec: &str, vars: &[(String, String)], template: bool) -> String {
    if template && spec.contains('{') {
        let mut all = vars.to_vec();
        all.extend(item_vars(item));
        return render_template(spec, &all, true);
    }
    let raw = field_string(item, Some(spec));
    if template && raw.contains('{') {
        let mut all = vars.to_vec();
        all.extend(item_vars(item));
        return render_template(&raw, &all, true);
    }
    raw
}

/// 直链只接受 https（插件协议统一只走 HTTPS）。
fn https_or_empty(v: &str) -> String {
    let s = v.trim();
    if s.starts_with("https://") && !s.chars().any(|c| c.is_whitespace() || c.is_control()) {
        s.to_string()
    } else {
        String::new()
    }
}

fn parse_duration(raw: &str) -> Option<u32> {
    let s = raw.trim();
    if s.is_empty() {
        return None;
    }
    if s.contains(':') {
        let mut total = 0f64;
        let mut parts = 0usize;
        for seg in s.split(':') {
            let n = seg.trim().parse::<f64>().ok()?;
            if !n.is_finite() || n < 0.0 {
                return None;
            }
            total = total * 60.0 + n;
            parts += 1;
        }
        if parts >= 2 && total < 86_400.0 * 30.0 {
            return Some(total.round() as u32);
        }
        return None;
    }
    if let Ok(n) = s.parse::<f64>()
        && n.is_finite()
        && (0.0..86_400.0 * 30.0).contains(&n)
    {
        return Some(n.round() as u32);
    }
    None
}

fn filter_pass(filter: &Option<AudioFilterSpec>, item: &Value) -> bool {
    let Some(f) = filter else { return true };
    let val = field_string(item, Some(&f.path));
    if let Some(eq) = &f.equals
        && &val != eq
    {
        return false;
    }
    if let Some(end) = &f.ends_with
        && !val.ends_with(end.as_str())
    {
        return false;
    }
    if let Some(needle) = &f.contains
        && !val.contains(needle.as_str())
    {
        return false;
    }
    true
}

fn array_at<'a>(root: &'a Value, path: &str) -> Result<&'a Vec<Value>, String> {
    match resolve_path(root, path) {
        Some(Value::Array(arr)) => Ok(arr),
        Some(_) => Err("响应里的条目路径不是数组".into()),
        None => Err("响应里没有找到条目路径".into()),
    }
}

/// 由搜索响应解析作品列表；条目必须至少有 id / title，直链（若给出）必须为 https。
pub fn parse_works(
    plugin_id: &str,
    spec: &AudioSourceSpec,
    root: &Value,
) -> Result<Vec<AudioWork>, String> {
    let arr = array_at(root, &spec.search.items)?;
    let mut out: Vec<AudioWork> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for item in arr {
        if out.len() >= MAX_AUDIO_WORKS {
            break;
        }
        if !item.is_object() || !filter_pass(&spec.search.filter, item) {
            continue;
        }
        let map = &spec.search.map;
        let id = field_string(item, Some(&map.id));
        let title = field_string(item, Some(&map.title));
        if id.is_empty() || title.is_empty() || !seen.insert(id.clone()) {
            continue;
        }
        let stream_spec = map.stream.as_deref().unwrap_or("");
        let stream = https_or_empty(&map_field(item, stream_spec, &[], true));
        let cover = https_or_empty(&field_string(item, map.cover.as_deref()));
        out.push(AudioWork {
            plugin_id: plugin_id.to_string(),
            id,
            title,
            artist: field_string(item, map.artist.as_deref()),
            album: field_string(item, map.album.as_deref()),
            cover,
            stream,
            duration_seconds: map
                .duration_seconds
                .as_deref()
                .and_then(|p| parse_duration(&field_string(item, Some(p)))),
        });
    }
    Ok(out)
}

/// 由详情响应解析音轨列表；工作上下文用于 `{workId}` 等模板变量与缺省艺人/封面。
pub fn parse_tracks(
    plugin_id: &str,
    spec: &AudioSourceSpec,
    work: &AudioWork,
    root: &Value,
) -> Result<Vec<AudioTrack>, String> {
    let detail = spec
        .detail
        .as_ref()
        .ok_or_else(|| "该音源没有声明详情接口".to_string())?;
    let arr = array_at(root, &detail.items)?;
    let vars = work_vars(work);
    let mut out: Vec<AudioTrack> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for item in arr {
        if out.len() >= MAX_AUDIO_TRACKS {
            break;
        }
        if !item.is_object() || !filter_pass(&detail.filter, item) {
            continue;
        }
        let map = &detail.map;
        let id = field_string(item, Some(&map.id));
        let mut title = field_string(item, Some(&map.title));
        if id.is_empty() {
            continue;
        }
        if title.is_empty() {
            title = id.clone();
        }
        if !seen.insert(id.clone()) {
            continue;
        }
        let stream_spec = map.stream.as_deref().unwrap_or("");
        let stream = https_or_empty(&map_field(item, stream_spec, &vars, true));
        if stream.is_empty() {
            continue;
        }
        let cover = https_or_empty(&field_string(item, map.cover.as_deref()));
        let artist = {
            let a = field_string(item, map.artist.as_deref());
            if a.is_empty() { work.artist.clone() } else { a }
        };
        let album = {
            let a = field_string(item, map.album.as_deref());
            if a.is_empty() { work.title.clone() } else { a }
        };
        out.push(AudioTrack {
            plugin_id: plugin_id.to_string(),
            work_id: work.id.clone(),
            id,
            title,
            artist,
            album,
            cover: if cover.is_empty() {
                work.cover.clone()
            } else {
                cover
            },
            stream,
            duration_seconds: map
                .duration_seconds
                .as_deref()
                .and_then(|p| parse_duration(&field_string(item, Some(p)))),
        });
    }
    Ok(out)
}

/// 搜索 URL：`{query}` 按组件转义后填入模板。
pub fn search_url(spec: &AudioSourceSpec, query: &str) -> String {
    let q = encode_component(query.trim());
    spec.search.url.replace("{query}", &q)
}

/// 详情 URL：`{id}` / `{workId}` / `{query}` 等模板变量按组件转义后填入。
pub fn detail_url(spec: &AudioSourceSpec, work: &AudioWork) -> Option<String> {
    let d = spec.detail.as_ref()?;
    let vars = work_vars(work);
    Some(render_template(&d.url, &vars, true))
}

/// 把响应文本解析为 JSON 根。
pub fn parse_json(raw: &str) -> Result<Value, String> {
    serde_json::from_str(raw).map_err(|e| format!("响应不是有效的 JSON：{e}"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn librivox_spec() -> AudioSourceSpec {
        serde_json::from_value(json!({
            "media": "audiobook",
            "search": {
                "url": "https://librivox.org/api/feed/audiobooks?format=json&title={query}",
                "items": "books",
                "map": {
                    "id": "id",
                    "title": "title",
                    "artist": "authors.0.last_name"
                }
            },
            "detail": {
                "url": "https://librivox.org/api/feed/audiobooks?id={id}&extended=1",
                "items": "books.0.sections",
                "map": {
                    "id": "id",
                    "title": "title",
                    "artist": "readers.0.display_name",
                    "stream": "listen_url",
                    "durationSeconds": "playtime"
                }
            }
        }))
        .unwrap()
    }

    #[test]
    fn search_url_encodes_query() {
        let s = librivox_spec();
        assert_eq!(
            search_url(&s, "three musketeers"),
            "https://librivox.org/api/feed/audiobooks?format=json&title=three%20musketeers"
        );
        assert!(search_url(&s, "a&b=c").contains("a%26b%3Dc"));
    }

    #[test]
    fn parses_librivox_works_and_tracks() {
        let s = librivox_spec();
        let works = parse_works(
            "librivox",
            &s,
            &json!({
                "books": [{
                    "id": "123",
                    "title": "Test Book",
                    "authors": [{ "first_name": "Alex", "last_name": "Dumas" }]
                }]
            }),
        )
        .unwrap();
        assert_eq!(works.len(), 1);
        assert_eq!(works[0].title, "Test Book");
        assert_eq!(works[0].artist, "Dumas");
        assert_eq!(works[0].stream, "");
        let work = works[0].clone();
        assert_eq!(
            detail_url(&s, &work).unwrap(),
            "https://librivox.org/api/feed/audiobooks?id=123&extended=1"
        );
        let tracks = parse_tracks(
            "librivox",
            &s,
            &work,
            &json!({
                "books": [{
                    "sections": [{
                        "id": "456",
                        "title": "Chapter 1",
                        "listen_url": "https://archive.org/download/x/1.mp3",
                        "playtime": "1234",
                        "readers": [{ "display_name": "Reader A" }]
                    }]
                }]
            }),
        )
        .unwrap();
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].stream, "https://archive.org/download/x/1.mp3");
        assert_eq!(tracks[0].duration_seconds, Some(1234));
        assert_eq!(tracks[0].artist, "Reader A");
    }

    #[test]
    fn archive_detail_filter_and_stream_template() {
        let s: AudioSourceSpec = serde_json::from_value(json!({
            "media": "music",
            "search": {
                "url": "https://archive.org/advancedsearch.php?q={query}&output=json",
                "items": "response.docs",
                "map": { "id": "identifier", "title": "title" }
            },
            "detail": {
                "url": "https://archive.org/metadata/{id}",
                "items": "files",
                "filter": { "path": "format", "equals": "VBR MP3" },
                "map": {
                    "id": "name",
                    "title": "title",
                    "stream": "https://archive.org/download/{workId}/{name}"
                }
            }
        }))
        .unwrap();
        let work = AudioWork {
            plugin_id: "archive".into(),
            id: "abc".into(),
            title: "Album".into(),
            artist: String::new(),
            album: String::new(),
            cover: String::new(),
            stream: String::new(),
            duration_seconds: None,
        };
        let tracks = parse_tracks(
            "archive",
            &s,
            &work,
            &json!({
                "files": [
                    { "name": "cover.jpg", "format": "JPEG", "title": "Cover" },
                    { "name": "01 track.mp3", "format": "VBR MP3", "title": "Track One" }
                ]
            }),
        )
        .unwrap();
        assert_eq!(tracks.len(), 1);
        assert_eq!(tracks[0].title, "Track One");
        assert_eq!(
            tracks[0].stream,
            "https://archive.org/download/abc/01%20track.mp3"
        );
    }

    #[test]
    fn rejects_http_urls_and_invalid_specs() {
        let mut s = librivox_spec();
        s.search.url = "http://insecure.example/x?q={query}".into();
        assert!(validate_spec(&s, &[CAP_AUDIOBOOK.to_string()]).is_err());
        let mut s2 = librivox_spec();
        assert!(validate_spec(&s2, &[]).is_err());
        s2.search.items = "books..x".into();
        assert!(validate_spec(&s2, &[CAP_AUDIOBOOK.to_string()]).is_err());
        let mut s3 = librivox_spec();
        s3.search.filter = Some(AudioFilterSpec {
            path: "format".into(),
            equals: None,
            ends_with: None,
            contains: None,
        });
        assert!(validate_spec(&s3, &[CAP_AUDIOBOOK.to_string()]).is_err());
    }

    #[test]
    fn builtin_manifests_validate_and_librivox_maps_archive_items() {
        for raw in [
            include_str!("../../../assets/audio-plugins/librivox.json"),
            include_str!("../../../assets/audio-plugins/openverse.json"),
            include_str!("../../../assets/audio-plugins/archive-music.json"),
        ] {
            parse_plugin_doc(raw).expect("内置音源清单应通过校验");
        }
        let doc =
            parse_plugin_doc(include_str!("../../../assets/audio-plugins/librivox.json")).unwrap();
        let spec = doc.audio_source.unwrap();
        assert_eq!(spec.media, MEDIA_AUDIOBOOK);
        let works = parse_works(
            "librivox",
            &spec,
            &json!({
                "response": { "docs": [{
                    "identifier": "adventures_sherlock",
                    "title": "Adventures of Sherlock Holmes",
                    "creator": "Arthur Conan Doyle"
                }] }
            }),
        )
        .unwrap();
        assert_eq!(works.len(), 1);
        assert_eq!(works[0].id, "adventures_sherlock");
        assert_eq!(works[0].artist, "Arthur Conan Doyle");
        assert_eq!(
            detail_url(&spec, &works[0]).unwrap(),
            "https://archive.org/metadata/adventures_sherlock"
        );
        let tracks = parse_tracks(
            "librivox",
            &spec,
            &works[0],
            &json!({
                "files": [
                    { "name": "01.mp3", "format": "VBR MP3", "title": "Chapter 1", "length": "1234" },
                    { "name": "01_64kb.mp3", "format": "64Kbps MP3", "title": "Chapter 1", "length": "1234" }
                ]
            }),
        )
        .unwrap();
        assert_eq!(tracks.len(), 1);
        assert_eq!(
            tracks[0].stream,
            "https://archive.org/download/adventures_sherlock/01.mp3"
        );
        assert_eq!(tracks[0].duration_seconds, Some(1234));
    }
}
