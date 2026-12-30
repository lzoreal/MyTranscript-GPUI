//! 跨设备同步的本地 JSON 快照编解码与合并规则（与 Android `SyncCodec` 同口径）。
//!
//! 无云端账号时导出 JSON 到文件、在另一台设备导入；合并策略：进度取较大值、订阅 / 收藏取并集、
//! 偏好以导入文件为准。摘录本 / 广告手动修正 / 精听四步与笔记复用同 crate 的 `excerpt`、`adscan`、
//! `intensive` 编解码，算法一行不重复。

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use crate::adscan::{self, AdEdit};
use crate::excerpt::{self, Excerpt};
use crate::intensive::{self, NoteItem};

/// 同步文件里的偏好（默认值与 Android `SyncPrefs` 一致）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncPrefs {
    pub speed: f32,
    pub bilingual: bool,
    pub auto_next: bool,
    pub skip_intro: bool,
    pub gapless: bool,
    pub seek_back_sec: i64,
    pub seek_forward_sec: i64,
    pub reader_font_sp: f32,
    pub reader_lead: f32,
    /// 字幕/文字稿句段间距（dp）：与 Android `reader_para_dp` 同口径，独立于行距。
    pub reader_para_dp: f32,
    pub auto_scroll: bool,
    pub wall_cols: i64,
    pub wallpaper: String,
    pub tint_strength: f32,
    pub skip_ads: bool,
    pub skip_level: String,
    pub excerpts: Vec<Excerpt>,
    pub ad_edits: Vec<(String, AdEdit)>,
    pub intensive_progress: Vec<(String, Vec<bool>)>,
    pub intensive_collapsed: bool,
    pub notes: Vec<NoteItem>,
    /// 表现力主题开关：`classic` / `expressive`。
    pub expressive_theme: String,
    /// 表现力主题外观：`Dark` / `Light` / `System`。
    pub expressive_appearance: String,
    /// 表现力主题播放页样式：`Expressive` / `Classic` / `Circle` / `Immersive`。
    pub expressive_player_style: String,
    /// 表现力主题文字稿语言：`En` / `Zh`。
    pub expressive_tr_lang: String,
    pub expressive_motion: bool,
    pub expressive_dynamic_color: bool,
}

impl Default for SyncPrefs {
    fn default() -> Self {
        Self {
            speed: 1.0,
            bilingual: true,
            auto_next: true,
            skip_intro: true,
            gapless: false,
            seek_back_sec: 15,
            seek_forward_sec: 30,
            reader_font_sp: 20.0,
            reader_lead: 1.45,
            reader_para_dp: 18.0,
            auto_scroll: true,
            wall_cols: 4,
            wallpaper: "tint".into(),
            tint_strength: 1.0,
            skip_ads: false,
            skip_level: "ads_promo".into(),
            excerpts: Vec::new(),
            ad_edits: Vec::new(),
            intensive_progress: Vec::new(),
            intensive_collapsed: true,
            notes: Vec::new(),
            expressive_theme: "classic".into(),
            expressive_appearance: "Dark".into(),
            expressive_player_style: "Expressive".into(),
            expressive_tr_lang: "En".into(),
            expressive_motion: true,
            expressive_dynamic_color: true,
        }
    }
}

/// 同步携带的主题资源：`path` 相对 `assets/`，`base64` 为文件原始字节。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncThemeAsset {
    pub path: String,
    pub base64: String,
}

/// 同步快照携带的自定义主题声明与可选资源（旧快照缺 `assets` 时为空）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncTheme {
    pub id: String,
    pub theme_json: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub assets: Vec<SyncThemeAsset>,
}

/// 同步快照（`progress` / `ad_edits` / `intensive_progress` 用有序键值对保住写入顺序）。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncSnapshot {
    #[serde(default = "default_version")]
    pub version: i64,
    #[serde(default)]
    pub exported_at: i64,
    #[serde(default)]
    pub progress: Vec<(String, i64)>,
    #[serde(default)]
    pub subscriptions: Vec<String>,
    #[serde(default)]
    pub favorites: Vec<String>,
    #[serde(default)]
    pub prefs: SyncPrefs,
    #[serde(default)]
    pub themes: Vec<SyncTheme>,
    #[serde(default)]
    pub active_theme_id: Option<String>,
    /// 独立播放器样式来源主题 id（null / 缺省 = 跟随当前主题）。
    #[serde(default)]
    pub player_style_id: Option<String>,
    /// 独立歌词样式来源主题 id（null / 缺省 = 跟随当前主题）。
    #[serde(default)]
    pub lyric_style_id: Option<String>,
}

fn default_version() -> i64 {
    1
}

impl Default for SyncSnapshot {
    fn default() -> Self {
        Self {
            version: 1,
            exported_at: 0,
            progress: Vec::new(),
            subscriptions: Vec::new(),
            favorites: Vec::new(),
            prefs: SyncPrefs::default(),
            themes: Vec::new(),
            active_theme_id: None,
            player_style_id: None,
            lyric_style_id: None,
        }
    }
}

fn value_text(v: Option<&Value>, fallback: &str) -> String {
    match v {
        None | Some(Value::Null) => fallback.to_string(),
        Some(Value::String(s)) => s.clone(),
        Some(other) => other.to_string(),
    }
}

fn opt_double(v: Option<&Value>, fallback: f64) -> f64 {
    match v {
        Some(Value::Number(n)) => n.as_f64().unwrap_or(fallback),
        Some(Value::String(s)) => s.trim().parse::<f64>().unwrap_or(fallback),
        _ => fallback,
    }
}

fn opt_bool(v: Option<&Value>, fallback: bool) -> bool {
    match v {
        Some(Value::Bool(b)) => *b,
        Some(Value::String(s)) if s.eq_ignore_ascii_case("true") => true,
        Some(Value::String(s)) if s.eq_ignore_ascii_case("false") => false,
        _ => fallback,
    }
}

fn opt_long(v: Option<&Value>, fallback: i64) -> i64 {
    match v {
        Some(Value::Number(n)) => n
            .as_i64()
            .or_else(|| n.as_f64().map(|f| f as i64))
            .unwrap_or(fallback),
        Some(Value::String(s)) => s
            .trim()
            .parse::<i64>()
            .ok()
            .or_else(|| s.trim().parse::<f64>().ok().map(|f| f as i64))
            .unwrap_or(fallback),
        _ => fallback,
    }
}

fn opt_int(v: Option<&Value>, fallback: i64) -> i64 {
    match v {
        Some(Value::Number(n)) => n
            .as_i64()
            .map(|x| x as i32 as i64)
            .or_else(|| n.as_f64().map(|f| f as i32 as i64))
            .unwrap_or(fallback),
        Some(Value::String(s)) => s
            .trim()
            .parse::<i64>()
            .ok()
            .or_else(|| s.trim().parse::<f64>().ok().map(|f| f as i32 as i64))
            .unwrap_or(fallback),
        _ => fallback,
    }
}

fn normalize_skip_level(key: &str) -> String {
    match key {
        "ads" => "ads".into(),
        "all" => "all".into(),
        "ads_promo" => "ads_promo".into(),
        _ => "ads_promo".into(),
    }
}

const MIN_READER_PARA_DP: f32 = 6.0;
const MAX_READER_PARA_DP: f32 = 36.0;
const DEFAULT_READER_PARA_DP: f32 = 18.0;

/// 字幕段间距取值域与 Android `ReaderStyle.clampPara` 同口径；非有限值回落默认。
fn clamp_reader_para_dp(dp: f32) -> f32 {
    if dp.is_finite() {
        dp.clamp(MIN_READER_PARA_DP, MAX_READER_PARA_DP)
    } else {
        DEFAULT_READER_PARA_DP
    }
}

/* ------------------------------------------------------------ 表现力主题同步字段取值域（Kotlin SyncCodec 同口径） */

/// 主题开关：只认 `expressive`，其余（含旧备份缺省、乱码）一律 `classic`。
fn normalize_expressive_theme(raw: &str) -> String {
    if raw.trim() == "expressive" {
        "expressive".into()
    } else {
        "classic".into()
    }
}

/// 外观模式：Dark / Light / System，未知回落 Dark。
fn normalize_expressive_appearance(raw: &str) -> String {
    match raw.trim() {
        "Dark" | "Light" | "System" => raw.trim().into(),
        _ => "Dark".into(),
    }
}

/// 播放页样式：Expressive / Classic / Circle / Immersive，未知回落 Expressive。
fn normalize_expressive_player_style(raw: &str) -> String {
    match raw.trim() {
        "Expressive" | "Classic" | "Circle" | "Immersive" => raw.trim().into(),
        _ => "Expressive".into(),
    }
}

/// 文字稿语言：En / Zh，未知回落 En。
fn normalize_expressive_tr_lang(raw: &str) -> String {
    match raw.trim() {
        "En" | "Zh" => raw.trim().into(),
        _ => "En".into(),
    }
}

fn sort_utf16(list: &mut [String]) {
    list.sort_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
}

/// 归一化主题元数据：去空白 id、按 id 去重（后者覆盖）并按 UTF-16 排序。
fn normalize_themes(raw: &[SyncTheme]) -> Vec<SyncTheme> {
    let mut out: Vec<SyncTheme> = Vec::new();
    for t in raw {
        let id = t.id.trim();
        if id.is_empty() {
            continue;
        }
        let mut assets = t.assets.clone();
        assets.retain(|a| !a.path.trim().is_empty() && !a.base64.is_empty());
        for a in &mut assets {
            a.path = a.path.trim().to_string();
        }
        assets.sort_by(|a, b| a.path.encode_utf16().cmp(b.path.encode_utf16()));
        let item = SyncTheme {
            id: id.to_string(),
            theme_json: t.theme_json.clone(),
            assets,
        };
        if let Some(pos) = out.iter().position(|x| x.id == item.id) {
            out[pos] = item;
        } else {
            out.push(item);
        }
    }
    out.sort_by(|a, b| a.id.encode_utf16().cmp(b.id.encode_utf16()));
    out
}

fn decode_themes(v: Option<&Value>) -> Vec<SyncTheme> {
    let Some(Value::Array(arr)) = v else {
        return Vec::new();
    };
    let mut raw = Vec::new();
    for item in arr {
        let Value::Object(o) = item else {
            continue;
        };
        let id = value_text(o.get("id"), "");
        if id.trim().is_empty() {
            continue;
        }
        let mut assets = Vec::new();
        if let Some(Value::Array(aa)) = o.get("assets") {
            for a in aa {
                let Value::Object(ao) = a else {
                    continue;
                };
                let path = value_text(ao.get("path"), "");
                let base64 = value_text(ao.get("base64"), "");
                if !path.trim().is_empty() && !base64.is_empty() {
                    assets.push(SyncThemeAsset { path, base64 });
                }
            }
        }
        raw.push(SyncTheme {
            id,
            theme_json: value_text(o.get("themeJson"), ""),
            assets,
        });
    }
    normalize_themes(&raw)
}

fn normalize_active(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
}

fn opt_theme_id(v: Option<&Value>) -> Option<String> {
    match v {
        Some(Value::String(s)) => normalize_active(Some(s.as_str())),
        _ => None,
    }
}

fn key_array(root: &Map<String, Value>, key: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    if let Some(Value::Array(arr)) = root.get(key) {
        for item in arr {
            let s = match item {
                Value::Null => String::new(),
                Value::String(s) => s.clone(),
                other => other.to_string(),
            };
            let s = s.trim().to_string();
            if !s.is_empty() && !out.contains(&s) {
                out.push(s);
            }
        }
    }
    out
}

fn f64_of(x: f32) -> Value {
    Value::from(f64::from(x))
}

/// 编码为同步快照 JSON（`app` 固定 `MyTranscript-Android`）。
pub fn encode(snapshot: &SyncSnapshot) -> Result<String, String> {
    let mut root = Map::new();
    root.insert("app".into(), Value::from("MyTranscript-Android"));
    root.insert("version".into(), Value::from(snapshot.version));
    root.insert("exportedAt".into(), Value::from(snapshot.exported_at));
    let mut progress = Map::new();
    for (k, v) in &snapshot.progress {
        if *v > 0 {
            progress.insert(k.clone(), Value::from(*v));
        }
    }
    root.insert("progress".into(), Value::Object(progress));
    let mut subs = snapshot.subscriptions.clone();
    sort_utf16(&mut subs);
    let mut favs = snapshot.favorites.clone();
    sort_utf16(&mut favs);
    root.insert(
        "subscriptions".into(),
        serde_json::to_value(subs).map_err(|e| e.to_string())?,
    );
    root.insert(
        "favorites".into(),
        serde_json::to_value(favs).map_err(|e| e.to_string())?,
    );

    let p = &snapshot.prefs;
    let mut prefs = Map::new();
    prefs.insert("speed".into(), f64_of(p.speed));
    prefs.insert("bilingual".into(), Value::from(p.bilingual));
    prefs.insert("autoNext".into(), Value::from(p.auto_next));
    prefs.insert("skipIntro".into(), Value::from(p.skip_intro));
    prefs.insert("gapless".into(), Value::from(p.gapless));
    prefs.insert("seekBackSec".into(), Value::from(p.seek_back_sec));
    prefs.insert("seekForwardSec".into(), Value::from(p.seek_forward_sec));
    prefs.insert("readerFontSp".into(), f64_of(p.reader_font_sp));
    prefs.insert("readerLead".into(), f64_of(p.reader_lead));
    prefs.insert("readerParaDp".into(), f64_of(p.reader_para_dp));
    prefs.insert("autoScroll".into(), Value::from(p.auto_scroll));
    prefs.insert("wallCols".into(), Value::from(p.wall_cols));
    prefs.insert("wallpaper".into(), Value::from(p.wallpaper.clone()));
    prefs.insert("tintStrength".into(), f64_of(p.tint_strength));
    prefs.insert("skipAds".into(), Value::from(p.skip_ads));
    prefs.insert("skipLevel".into(), Value::from(p.skip_level.clone()));
    prefs.insert(
        "intensiveCollapsed".into(),
        Value::from(p.intensive_collapsed),
    );
    prefs.insert(
        "excerpts".into(),
        serde_json::to_value(&p.excerpts).map_err(|e| e.to_string())?,
    );
    prefs.insert(
        "adEdits".into(),
        serde_json::from_str(&adscan::encode_edits(&p.ad_edits))
            .unwrap_or_else(|_| Value::Object(Map::new())),
    );
    prefs.insert(
        "intensiveProgress".into(),
        serde_json::from_str(&intensive::encode_progress(&p.intensive_progress))
            .unwrap_or_else(|_| Value::Object(Map::new())),
    );
    prefs.insert(
        "notes".into(),
        serde_json::to_value(&p.notes).map_err(|e| e.to_string())?,
    );
    prefs.insert(
        "expressiveTheme".into(),
        Value::from(p.expressive_theme.clone()),
    );
    prefs.insert(
        "expressiveAppearance".into(),
        Value::from(p.expressive_appearance.clone()),
    );
    prefs.insert(
        "expressivePlayerStyle".into(),
        Value::from(p.expressive_player_style.clone()),
    );
    prefs.insert(
        "expressiveTrLang".into(),
        Value::from(p.expressive_tr_lang.clone()),
    );
    prefs.insert("expressiveMotion".into(), Value::from(p.expressive_motion));
    prefs.insert(
        "expressiveDynamicColor".into(),
        Value::from(p.expressive_dynamic_color),
    );
    root.insert("prefs".into(), Value::Object(prefs));
    let themes = normalize_themes(&snapshot.themes);
    root.insert(
        "themes".into(),
        serde_json::to_value(themes).map_err(|e| e.to_string())?,
    );
    let active = normalize_active(snapshot.active_theme_id.as_deref())
        .map(Value::from)
        .unwrap_or(Value::Null);
    root.insert("activeThemeId".into(), active);
    let player_style = normalize_active(snapshot.player_style_id.as_deref())
        .map(Value::from)
        .unwrap_or(Value::Null);
    root.insert("playerStyleId".into(), player_style);
    let lyric_style = normalize_active(snapshot.lyric_style_id.as_deref())
        .map(Value::from)
        .unwrap_or(Value::Null);
    root.insert("lyricStyleId".into(), lyric_style);
    Ok(Value::Object(root).to_string())
}

/// 解码同步快照 JSON；`app` 不是 `MyTranscript*` 时报错（对齐 Kotlin `require`）。
pub fn decode(raw: &str) -> Result<SyncSnapshot, String> {
    let v: Value = serde_json::from_str(raw.trim()).map_err(|e| format!("sync JSON: {e}"))?;
    let Value::Object(root) = v else {
        return Err("sync JSON root must be an object".into());
    };
    let app = value_text(root.get("app"), "MyTranscript-Android");
    if !app.starts_with("MyTranscript") {
        return Err("不是 MyTranscript 导出的同步文件".into());
    }

    let mut progress = Vec::new();
    if let Some(Value::Object(obj)) = root.get("progress") {
        for (k, v) in obj {
            let n = opt_long(Some(v), 0);
            if n > 0 {
                progress.push((k.clone(), n));
            }
        }
    }
    let subscriptions = key_array(&root, "subscriptions");
    let favorites = key_array(&root, "favorites");
    let empty = Map::new();
    let p = match root.get("prefs") {
        Some(Value::Object(o)) => o,
        _ => &empty,
    };
    let d = SyncPrefs::default();
    let wallpaper = {
        let w = value_text(p.get("wallpaper"), &d.wallpaper);
        if w.chars().all(char::is_whitespace) {
            d.wallpaper.clone()
        } else {
            w
        }
    };
    let excerpts = match p.get("excerpts") {
        Some(v @ Value::Array(_)) => excerpt::decode(&v.to_string()),
        _ => Vec::new(),
    };
    let ad_edits = match p.get("adEdits") {
        Some(v @ Value::Object(_)) => adscan::decode_edits(&v.to_string()),
        _ => Vec::new(),
    };
    let intensive_progress = match p.get("intensiveProgress") {
        Some(v @ Value::Object(_)) => intensive::decode_progress(&v.to_string()),
        _ => Vec::new(),
    };
    let notes = match p.get("notes") {
        Some(v @ Value::Array(_)) => intensive::decode_notes(&v.to_string()),
        _ => Vec::new(),
    };
    let prefs = SyncPrefs {
        speed: opt_double(p.get("speed"), f64::from(d.speed)) as f32,
        bilingual: opt_bool(p.get("bilingual"), d.bilingual),
        auto_next: opt_bool(p.get("autoNext"), d.auto_next),
        skip_intro: opt_bool(p.get("skipIntro"), d.skip_intro),
        gapless: opt_bool(p.get("gapless"), d.gapless),
        seek_back_sec: opt_int(p.get("seekBackSec"), d.seek_back_sec),
        seek_forward_sec: opt_int(p.get("seekForwardSec"), d.seek_forward_sec),
        reader_font_sp: opt_double(p.get("readerFontSp"), f64::from(d.reader_font_sp)) as f32,
        reader_lead: opt_double(p.get("readerLead"), f64::from(d.reader_lead)) as f32,
        reader_para_dp: clamp_reader_para_dp(opt_double(
            p.get("readerParaDp"),
            f64::from(d.reader_para_dp),
        ) as f32),
        auto_scroll: opt_bool(p.get("autoScroll"), d.auto_scroll),
        wall_cols: opt_int(p.get("wallCols"), d.wall_cols),
        wallpaper,
        tint_strength: opt_double(p.get("tintStrength"), f64::from(d.tint_strength)) as f32,
        skip_ads: opt_bool(p.get("skipAds"), d.skip_ads),
        skip_level: normalize_skip_level(&value_text(p.get("skipLevel"), &d.skip_level)),
        excerpts,
        ad_edits,
        intensive_progress,
        intensive_collapsed: opt_bool(p.get("intensiveCollapsed"), d.intensive_collapsed),
        notes,
        expressive_theme: normalize_expressive_theme(&value_text(
            p.get("expressiveTheme"),
            &d.expressive_theme,
        )),
        expressive_appearance: normalize_expressive_appearance(&value_text(
            p.get("expressiveAppearance"),
            &d.expressive_appearance,
        )),
        expressive_player_style: normalize_expressive_player_style(&value_text(
            p.get("expressivePlayerStyle"),
            &d.expressive_player_style,
        )),
        expressive_tr_lang: normalize_expressive_tr_lang(&value_text(
            p.get("expressiveTrLang"),
            &d.expressive_tr_lang,
        )),
        expressive_motion: opt_bool(p.get("expressiveMotion"), d.expressive_motion),
        expressive_dynamic_color: opt_bool(
            p.get("expressiveDynamicColor"),
            d.expressive_dynamic_color,
        ),
    };
    let themes = decode_themes(root.get("themes"));
    let active_theme_id = opt_theme_id(root.get("activeThemeId"));
    let player_style_id = opt_theme_id(root.get("playerStyleId"));
    let lyric_style_id = opt_theme_id(root.get("lyricStyleId"));
    Ok(SyncSnapshot {
        version: opt_int(root.get("version"), 1),
        exported_at: opt_long(root.get("exportedAt"), 0),
        progress,
        subscriptions,
        favorites,
        prefs,
        themes,
        active_theme_id,
        player_style_id,
        lyric_style_id,
    })
}

/// 合并两份快照：版本取较大值，进度取较大值，订阅 / 收藏取并集，偏好以导入文件为准。
pub fn merge(local: &SyncSnapshot, incoming: &SyncSnapshot) -> SyncSnapshot {
    let mut progress = local.progress.clone();
    for (k, v) in &incoming.progress {
        match progress.iter_mut().find(|(key, _)| key == k) {
            Some((_, old)) => {
                if *v > *old {
                    *old = *v;
                }
            }
            None => progress.push((k.clone(), *v)),
        }
    }
    let mut subscriptions = local.subscriptions.clone();
    for s in &incoming.subscriptions {
        if !subscriptions.contains(s) {
            subscriptions.push(s.clone());
        }
    }
    let mut favorites = local.favorites.clone();
    for s in &incoming.favorites {
        if !favorites.contains(s) {
            favorites.push(s.clone());
        }
    }
    let mut all_themes = local.themes.clone();
    for t in &incoming.themes {
        let mut next = t.clone();
        if next.assets.is_empty()
            && let Some(prev) = local.themes.iter().find(|x| x.id.trim() == next.id.trim())
        {
            next.assets = prev.assets.clone();
        }
        all_themes.push(next);
    }
    let themes = normalize_themes(&all_themes);
    let active_theme_id = normalize_active(incoming.active_theme_id.as_deref())
        .or_else(|| normalize_active(local.active_theme_id.as_deref()));
    let player_style_id = normalize_active(incoming.player_style_id.as_deref())
        .or_else(|| normalize_active(local.player_style_id.as_deref()));
    let lyric_style_id = normalize_active(incoming.lyric_style_id.as_deref())
        .or_else(|| normalize_active(local.lyric_style_id.as_deref()));
    SyncSnapshot {
        version: local.version.max(incoming.version),
        exported_at: incoming.exported_at,
        progress,
        subscriptions,
        favorites,
        prefs: incoming.prefs.clone(),
        themes,
        active_theme_id,
        player_style_id,
        lyric_style_id,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::adscan::AdEdit;
    use mt_core::adscan::AdRange;

    #[test]
    fn encode_decode_roundtrip_all_fields() {
        let mut snapshot = SyncSnapshot {
            version: 1,
            exported_at: 1_700_000_000_000,
            progress: vec![
                ("ep1".into(), 123_000),
                ("ep2".into(), 456_000),
                ("zero".into(), 0),
            ],
            subscriptions: vec!["smartless".into(), "office".into()],
            favorites: vec!["smartless:abc".into()],
            themes: vec![SyncTheme {
                id: "paper".into(),
                theme_json: "{\"schema\":1,\"id\":\"paper\",\"name\":\"Paper\"}".into(),
                assets: Vec::new(),
            }],
            active_theme_id: Some("paper".into()),
            player_style_id: Some("paper".into()),
            lyric_style_id: Some("style-pack".into()),
            prefs: SyncPrefs {
                speed: 1.5,
                bilingual: false,
                auto_next: false,
                skip_intro: false,
                gapless: true,
                seek_back_sec: 30,
                seek_forward_sec: 45,
                reader_font_sp: 24.0,
                reader_lead: 1.65,
                reader_para_dp: 32.0,
                auto_scroll: false,
                wall_cols: 6,
                wallpaper: "noir".into(),
                tint_strength: 1.25,
                expressive_theme: "expressive".into(),
                expressive_appearance: "Light".into(),
                expressive_player_style: "Circle".into(),
                expressive_tr_lang: "Zh".into(),
                expressive_motion: false,
                expressive_dynamic_color: false,
                ..SyncPrefs::default()
            },
        };
        let raw = encode(&snapshot).unwrap();
        let decoded = decode(&raw).unwrap();
        assert_eq!(decoded.exported_at, snapshot.exported_at);
        assert_eq!(
            decoded.progress,
            vec![("ep1".into(), 123_000), ("ep2".into(), 456_000)]
        );
        assert_eq!(decoded.prefs, snapshot.prefs);
        assert_eq!(decoded.subscriptions, vec!["office", "smartless"]);
        assert_eq!(decoded.favorites, snapshot.favorites);
        assert_eq!(decoded.themes, snapshot.themes);
        assert_eq!(decoded.active_theme_id, Some("paper".into()));
        assert_eq!(decoded.player_style_id, Some("paper".into()));
        assert_eq!(decoded.lyric_style_id, Some("style-pack".into()));
        // subscriptions/favorites 输出时排序
        let v: Value = serde_json::from_str(&raw).unwrap();
        assert_eq!(v["subscriptions"][0], "office");
        assert_eq!(v["prefs"]["readerParaDp"], 32.0);
        let _ = &mut snapshot;
    }

    #[test]
    fn decode_tolerates_missing_and_invalid_fields() {
        let d = decode(r#"{"app":"MyTranscript-Android","version":1}"#).unwrap();
        assert_eq!(d.prefs, SyncPrefs::default());
        assert!(d.progress.is_empty());
        let d =
            decode(r#"{"app":"MyTranscript-Android","version":1,"prefs":{"speed":1.5}}"#).unwrap();
        assert_eq!(d.prefs.speed, 1.5);
        assert_eq!(d.prefs.reader_para_dp, 18.0);
        assert!(!d.prefs.gapless);
        // 旧备份 prefs 里没有表现力字段 → 全默认（保持经典主题、原外观默认）
        assert_eq!(d.prefs.expressive_theme, "classic");
        assert_eq!(d.prefs.expressive_appearance, "Dark");
        assert_eq!(d.prefs.expressive_player_style, "Expressive");
        assert_eq!(d.prefs.expressive_tr_lang, "En");
        assert!(d.prefs.expressive_motion && d.prefs.expressive_dynamic_color);
        let d = decode(
            r#"{"app":"MyTranscript-Android","version":1,"prefs":{"skipLevel":"bogus","excerpts":"oops","adEdits":{},"intensiveProgress":{},"notes":[]}}"#,
        )
        .unwrap();
        assert_eq!(d.prefs.skip_level, "ads_promo");
        assert!(d.prefs.excerpts.is_empty());
        assert!(d.prefs.ad_edits.is_empty());
        assert!(d.prefs.intensive_progress.is_empty());
        assert!(d.prefs.notes.is_empty());
        // 表现力字段：旧备份缺省 → 默认；乱码 → 回落默认值
        assert_eq!(d.prefs.expressive_theme, "classic");
        let d = decode(
            r#"{"app":"MyTranscript-Android","version":1,"prefs":{"expressiveTheme":"bogus","expressiveAppearance":"Neon","expressivePlayerStyle":"3D","expressiveTrLang":"Fr","expressiveMotion":"maybe","expressiveDynamicColor":0}}"#,
        )
        .unwrap();
        assert_eq!(d.prefs.expressive_theme, "classic");
        assert_eq!(d.prefs.expressive_appearance, "Dark");
        assert_eq!(d.prefs.expressive_player_style, "Expressive");
        assert_eq!(d.prefs.expressive_tr_lang, "En");
        assert!(d.prefs.expressive_motion);
        assert!(d.prefs.expressive_dynamic_color);
        // 段间距：旧备份缺省 18dp；越界值夹到 6..36，非法值回落默认 18dp
        let d = decode(r#"{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":2}}"#)
            .unwrap();
        assert_eq!(d.prefs.reader_para_dp, 6.0);
        let d = decode(r#"{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":99}}"#)
            .unwrap();
        assert_eq!(d.prefs.reader_para_dp, 36.0);
        let d =
            decode(r#"{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":"oops"}}"#)
                .unwrap();
        assert_eq!(d.prefs.reader_para_dp, 18.0);
        assert!(decode(r#"{"app":"OtherApp","version":1}"#).is_err());
    }

    #[test]
    fn roundtrip_expressive_theme_fields() {
        let prefs = SyncPrefs {
            expressive_theme: "expressive".into(),
            expressive_appearance: "System".into(),
            expressive_player_style: "Immersive".into(),
            expressive_tr_lang: "Zh".into(),
            expressive_motion: false,
            expressive_dynamic_color: false,
            ..SyncPrefs::default()
        };
        let snapshot = SyncSnapshot {
            exported_at: 1_700_000_000_000,
            prefs: prefs.clone(),
            ..SyncSnapshot::default()
        };
        let raw = encode(&snapshot).unwrap();
        let v: Value = serde_json::from_str(&raw).unwrap();
        assert_eq!(v["prefs"]["expressiveTheme"], "expressive");
        assert_eq!(v["prefs"]["expressiveAppearance"], "System");
        assert_eq!(v["prefs"]["expressivePlayerStyle"], "Immersive");
        assert_eq!(v["prefs"]["expressiveTrLang"], "Zh");
        assert_eq!(v["prefs"]["expressiveMotion"], false);
        assert_eq!(v["prefs"]["expressiveDynamicColor"], false);
        let decoded = decode(&raw).unwrap();
        assert_eq!(decoded.prefs, prefs);
        // 合并：偏好以导入文件为准，主题开关随 incoming 走
        let merged = merge(&SyncSnapshot::default(), &decoded);
        assert_eq!(merged.prefs.expressive_theme, "expressive");
        assert_eq!(merged.prefs.expressive_player_style, "Immersive");
    }

    #[test]
    fn roundtrip_new_nested_fields() {
        let prefs = SyncPrefs {
            skip_ads: true,
            skip_level: "all".into(),
            excerpts: vec![Excerpt {
                id: "dst-abc-1a2b".into(),
                episode_id: "smartless:ep1".into(),
                title: "Episode 1".into(),
                show_name: "SmartLess".into(),
                start: 12.5,
                end: 19.0,
                text: "Hello   world".into(),
                at: 1_700_000_000_000,
                clip: String::new(),
            }],
            ad_edits: vec![(
                "smartless:ep1".into(),
                AdEdit {
                    added: vec![AdRange {
                        start: 100.0,
                        end: 120.0,
                        why: "手动标记".into(),
                        strong: true,
                        ai: false,
                        tag: "ad".into(),
                    }],
                    hidden: vec![(10.0, 20.0)],
                },
            )],
            intensive_progress: vec![("smartless:ep1".into(), vec![true, false, true, false])],
            intensive_collapsed: false,
            notes: vec![NoteItem {
                episode_id: "smartless:ep1".into(),
                title: "精听复述".into(),
                body: "一句话复述".into(),
                at: 123,
            }],
            ..SyncPrefs::default()
        };
        let snapshot = SyncSnapshot {
            exported_at: 1_700_000_000_000,
            progress: vec![("smartless:ep1".into(), 60_000)],
            prefs: prefs.clone(),
            ..SyncSnapshot::default()
        };
        let decoded = decode(&encode(&snapshot).unwrap()).unwrap();
        assert_eq!(decoded.prefs, prefs);
    }

    #[test]
    fn merge_keeps_max_progress_unions_sets_and_uses_incoming_prefs() {
        let local = SyncSnapshot {
            progress: vec![("a".into(), 100), ("b".into(), 500)],
            subscriptions: vec!["s1".into()],
            favorites: vec!["f1".into()],
            prefs: SyncPrefs {
                speed: 1.0,
                wallpaper: "tint".into(),
                ..SyncPrefs::default()
            },
            ..SyncSnapshot::default()
        };
        let incoming = SyncSnapshot {
            version: 2,
            progress: vec![("a".into(), 300), ("b".into(), 200), ("c".into(), 50)],
            subscriptions: vec!["s2".into()],
            favorites: vec!["f2".into()],
            prefs: SyncPrefs {
                speed: 2.0,
                wallpaper: "dusk".into(),
                wall_cols: 3,
                ..SyncPrefs::default()
            },
            ..SyncSnapshot::default()
        };
        let merged = merge(&local, &incoming);
        assert_eq!(merged.version, 2);
        assert_eq!(
            merged.progress,
            vec![("a".into(), 300), ("b".into(), 500), ("c".into(), 50)]
        );
        assert_eq!(merged.subscriptions, vec!["s1", "s2"]);
        assert_eq!(merged.favorites, vec!["f1", "f2"]);
        assert_eq!(merged.prefs, incoming.prefs);
    }

    #[test]
    fn roundtrip_theme_assets_and_merge_preserves_local_when_incoming_empty() {
        let asset = SyncThemeAsset {
            path: "bg/hero.png".into(),
            base64: "aGVsbG8=".into(),
        };
        let local = SyncSnapshot {
            themes: vec![SyncTheme {
                id: "paper".into(),
                theme_json: "{\"id\":\"paper\"}".into(),
                assets: vec![asset.clone()],
            }],
            ..SyncSnapshot::default()
        };
        let raw = encode(&local).unwrap();
        let v: Value = serde_json::from_str(&raw).unwrap();
        assert_eq!(v["themes"][0]["assets"][0]["path"], "bg/hero.png");
        assert_eq!(v["themes"][0]["assets"][0]["base64"], "aGVsbG8=");
        assert_eq!(decode(&raw).unwrap(), local);

        let incoming = SyncSnapshot {
            themes: vec![SyncTheme {
                id: "paper".into(),
                theme_json: "{\"id\":\"paper\",\"name\":\"v2\"}".into(),
                assets: Vec::new(),
            }],
            ..SyncSnapshot::default()
        };
        let merged = merge(&local, &incoming);
        assert_eq!(merged.themes[0].assets, vec![asset]);
        // 旧快照缺 assets 字段也能解码
        let old =
            decode(r#"{"app":"MyTranscript-Android","themes":[{"id":"paper","themeJson":"{}"}]}"#)
                .unwrap();
        assert!(old.themes[0].assets.is_empty());
    }

    #[test]
    fn roundtrip_theme_library_metadata_and_merge() {
        let snapshot = SyncSnapshot {
            themes: vec![
                SyncTheme {
                    id: "paper".into(),
                    theme_json: "{\"schema\":1,\"id\":\"paper\",\"name\":\"Paper\"}".into(),
                    assets: Vec::new(),
                },
                SyncTheme {
                    id: "midnight".into(),
                    theme_json: "{\"schema\":1,\"id\":\"midnight\",\"name\":\"Midnight\"}".into(),
                    assets: Vec::new(),
                },
                SyncTheme {
                    id: "paper".into(),
                    theme_json: "{\"schema\":1,\"id\":\"paper\",\"name\":\"Paper v2\"}".into(),
                    assets: Vec::new(),
                },
            ],
            active_theme_id: Some("paper".into()),
            ..SyncSnapshot::default()
        };
        let raw = encode(&snapshot).unwrap();
        let v: Value = serde_json::from_str(&raw).unwrap();
        assert_eq!(v["themes"][0]["id"], "midnight");
        assert_eq!(v["themes"][1]["themeJson"], snapshot.themes[2].theme_json);
        assert_eq!(v["activeThemeId"], "paper");
        let decoded = decode(&raw).unwrap();
        assert_eq!(decoded.themes.len(), 2);
        assert_eq!(decoded.themes[1].theme_json, snapshot.themes[2].theme_json);
        assert_eq!(decoded.active_theme_id, Some("paper".into()));

        // 旧同步文件缺省主题字段 → 空库/未激活，不报错。
        let old = decode(r#"{"app":"MyTranscript-Android","version":1}"#).unwrap();
        assert!(old.themes.is_empty());
        assert_eq!(old.active_theme_id, None);

        // 合并：同 id 以导入文件为准，local 独有主题保留；激活 id 以导入文件为准，缺省保留本地。
        let local = SyncSnapshot {
            themes: vec![
                SyncTheme {
                    id: "local".into(),
                    theme_json: "{\"schema\":1,\"id\":\"local\",\"name\":\"Local\"}".into(),
                    assets: Vec::new(),
                },
                SyncTheme {
                    id: "paper".into(),
                    theme_json: "{\"schema\":1,\"id\":\"paper\",\"name\":\"Paper old\"}".into(),
                    assets: Vec::new(),
                },
            ],
            active_theme_id: Some("local".into()),
            player_style_id: Some("local".into()),
            lyric_style_id: Some("local".into()),
            ..SyncSnapshot::default()
        };
        let incoming = SyncSnapshot {
            themes: vec![SyncTheme {
                id: "paper".into(),
                theme_json: "{\"schema\":1,\"id\":\"paper\",\"name\":\"Paper new\"}".into(),
                assets: Vec::new(),
            }],
            active_theme_id: None,
            player_style_id: Some("paper".into()),
            lyric_style_id: None,
            ..SyncSnapshot::default()
        };
        let merged = merge(&local, &incoming);
        assert_eq!(merged.themes.len(), 2);
        assert_eq!(merged.themes[0].id, "local");
        assert_eq!(merged.themes[1].theme_json, incoming.themes[0].theme_json);
        assert_eq!(merged.active_theme_id, Some("local".into()));
        assert_eq!(merged.player_style_id, Some("paper".into()));
        assert_eq!(merged.lyric_style_id, Some("local".into()));
        let incoming_active = SyncSnapshot {
            active_theme_id: Some("paper".into()),
            ..SyncSnapshot::default()
        };
        assert_eq!(
            merge(&local, &incoming_active).active_theme_id,
            Some("paper".into())
        );
    }
}
