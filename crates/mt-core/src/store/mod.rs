//! 存档 schema 与版本迁移：**纯函数**，不碰文件系统。
//!
//! 应用层 `store.rs` 只负责「读哪个文件、坏了怎么隔离」，序列化形状与迁移规则都在这里，
//! 这样迁移可以用老档 JSON 直接单测，不需要写盘。
//!
//! 规则：改动字段语义（不是单纯加字段）必须升 [`SCHEMA`]，并在 [`migrate`] 里补一步。
//!
//! 分层：结构体在 [`items`]，`Saved` 本体 / `parse` / `migrate` 留在这里，单测在 `tests`。

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

use crate::models::{CustomShow, Station};
use crate::study::Study;

mod enums;
mod items;
#[cfg(test)]
mod tests;

pub use enums::*;
pub use items::*;

/// v1：扁平 `Saved`，无版本号；v2：写入 `v`，并修 `subtitles_on` 缺字段导致整档失败的问题；
/// v3：`videos` / `video_pos` / `progress` / `cue_favs` / `listen_log` 从**元组数组**换成
/// **具名结构体数组**——元组加不了字段、也做不了单字段迁移（`listen_log` 的 v1 三元组已经
/// 为此写过一次 `deserialize_with` 补丁）；
/// v4：模块关表 `off_modules` 从旧版图标名（`compass` / `folder` / `list` …）改为真壳
/// `data-module` 语义 id（`discover` / `local` / `queue` / `stats` / `favorites` / `notes` /
/// `listening`），并补订阅自动化的落盘字段。
pub const SCHEMA: u32 = 4;

fn schema_version() -> u32 {
    SCHEMA
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Saved {
    /// 存档格式版本（缺省=1，兼容老档）
    #[serde(default = "schema_version")]
    pub v: u32,
    #[serde(default)]
    pub favorites: Vec<String>,
    /// 收件箱（真壳 `myt-inbox`）：订阅刷新发现的新单集，用户决定入队/收藏/已听/忽略
    #[serde(default)]
    pub inbox: Vec<InboxItem>,
    /// 句级书签（「书签」页与阅读页 ☆ 同源）
    #[serde(default)]
    pub bookmarks: Vec<Bookmark>,
    /// 摘录本（真壳 distill 插件；版本迁移：老档没有这个字段就走 default 空表）
    #[serde(default)]
    pub excerpts: Vec<Excerpt>,
    /// 片段收藏（真壳 soundbite 插件；老档没有这个字段就走 default 空表）
    #[serde(default)]
    pub bites: Vec<Bite>,
    /// 导入到本机的视频（绝对路径 + 显示名）
    #[serde(default, deserialize_with = "de_videos")]
    pub videos: Vec<VideoItem>,
    /// 视频播放位置（`id` = 路径）。真壳是 `myt-video-progress:<id>` 一条一个 key
    #[serde(default, deserialize_with = "de_pos")]
    pub video_pos: Vec<PosItem>,
    #[serde(default)]
    pub subscribed: Vec<String>,
    /// 用户是否动过订阅集合（含「退订全部」）。老档没有该字段：`subscribed` 为空时
    /// 仍按首启默认保留全部内置订阅；有存档且显式为 true 时空列表也是用户的明确状态。
    #[serde(default)]
    pub subscribed_explicit: bool,
    /// 节目级设置：key 是节目 slug（真壳 `myt-showprefs`）。纯加字段，老档缺省为空表。
    #[serde(default, skip_serializing_if = "HashMap::is_empty")]
    pub show_prefs: HashMap<String, ShowPref>,
    #[serde(default)]
    pub downloaded: Vec<String>,
    #[serde(default)]
    pub queue: Vec<String>,
    /// 播放列表（版本迁移：老存档没有这个字段就走 default 空表）
    #[serde(default)]
    pub playlists: Vec<PlaylistSaved>,
    /// 播放进度（`id` = 集 id, `pos` = 秒）
    #[serde(default, deserialize_with = "de_pos")]
    pub progress: Vec<PosItem>,
    #[serde(default)]
    pub notes: Vec<NoteSaved>,
    /// 收藏的句子
    #[serde(default, deserialize_with = "de_cue")]
    pub cue_favs: Vec<CueFav>,
    #[serde(default = "default_kind")]
    pub kind: ThemeKind,
    #[serde(default)]
    pub pack: ThemePack,
    #[serde(default = "default_page")]
    pub page: String,
    #[serde(default = "default_speed")]
    pub speed: f32,
    #[serde(default)]
    pub sleep_min: u32,
    #[serde(default = "default_font")]
    pub font_size: f32,
    #[serde(default = "default_true")]
    pub bilingual: bool,
    /// 高亮模式：true=逐词、false=逐句（官方 `state.mode`）。
    #[serde(default = "default_true")]
    pub word_mode: bool,
    /// 讲解语言：0 简体中文 / 1 繁體中文 / 2 English（官方 `state.studyTarget`）
    #[serde(default)]
    pub study_lang: StudyLang,
    #[serde(default)]
    pub translate_auto: bool,
    /// 自动翻译引擎：mymemory / google / azure / openai（真壳 `TR.engine`）
    #[serde(default = "d_tr_engine")]
    pub tr_engine: String,
    /// 目标语言（显示名，真壳 `TR.target` 存码，这里存名、用时再换码）
    #[serde(default = "d_tr_target")]
    pub tr_target: String,
    #[serde(default)]
    pub tr_endpoint: String,
    #[serde(default)]
    pub tr_key: String,
    #[serde(default)]
    pub tr_region: String,
    #[serde(default)]
    pub tr_model: String,
    #[serde(default = "d_asr_model")]
    pub asr_model: String,
    #[serde(default = "default_true")]
    pub subtitles_on: bool,
    #[serde(default = "default_true")]
    pub sidebar: bool,
    /// 设置页「减弱动效」：开 = 悬停渐变 / 侧栏 / dock / 墙面弹簧 / 定时动画全部直接跳位
    /// （等价 CSS `prefers-reduced-motion`）。纯加字段 `#[serde(default)]`：老档缺省为关，不升 SCHEMA。
    #[serde(default)]
    pub reduced_motion: bool,
    /// 无障碍：高对比度。默认关，老档缺省为关。
    #[serde(default)]
    pub high_contrast: bool,
    /// 无障碍：E-Ink 模式（灰度化并关闭背景/材质/特效）。默认关。
    #[serde(default)]
    pub eink: bool,
    /// 无障碍：全局字体缩放（0.8..=1.6）。默认 1.0。
    #[serde(default = "default_font_scale")]
    pub font_scale: f32,
    /// 全局热键与系统媒体控制（SMTC）：默认开。纯加字段 `#[serde(default = "default_true")]`，
    /// 老档缺省为开（旧版本没有这项能力，新版本默认启用），不升 SCHEMA。
    #[serde(default = "default_true")]
    pub global_hotkeys: bool,
    /// 保音高变速：倍速 ≠ 1 时用 WSOLA 保持音高（默认开）。老档缺省为开，不升 SCHEMA。
    #[serde(default = "default_true")]
    pub preserve_pitch: bool,
    /// 手动修正的广告区间（按单集 id）：`AdEdit{ added, hidden }`，缺省空表
    #[serde(default)]
    pub ad_edits: HashMap<String, AdEdit>,
    /// 阅读页说话人自定义改名：`"<epId>:<speakerId>"` → 显示名；缺省空表
    #[serde(default)]
    pub speaker_names: HashMap<String, String>,
    /// 队列页「个人电台」标题文案（缺省空；老档不升 SCHEMA）
    #[serde(default)]
    pub radio_label: String,
    /// 队列页「个人电台」选段列表（最近一次生成的结果，重启后还在）
    #[serde(default)]
    pub radio_segs: Vec<crate::radio_edit::RadioSeg>,
    #[serde(default)]
    pub mode: usize,
    #[serde(default)]
    pub station: Option<usize>,
    #[serde(default)]
    pub auto_next: bool,
    #[serde(default = "default_true")]
    pub remember: bool,
    #[serde(default = "default_lang")]
    pub lang: LangMode,
    #[serde(default = "default_order")]
    pub queue_order: QueueOrder,
    #[serde(default = "default_cap")]
    pub vol_cap: f32,
    #[serde(default)]
    pub skip_ads: bool,
    /// 实时字幕提前量（秒）：高亮跑在播放前面多少秒（真壳默认 60）。
    #[serde(default = "default_advance")]
    pub advance_secs: u32,
    /// 播完行为：0 停 / 1 连续 / 2 同节目
    #[serde(default = "default_cont")]
    pub cont_mode: ContMode,
    /// 睡眠定时「本集结束」
    #[serde(default)]
    pub sleep_episode: bool,
    /// 睡眠定时「本章结束」（当前章播完暂停）
    #[serde(default)]
    pub sleep_chapter: bool,
    /// 收藏的电台（整条 Station，离线也能列）
    #[serde(default)]
    pub radio_favs: Vec<Station>,
    /// 自建电台（「我的电台」）
    #[serde(default)]
    pub my_stations: Vec<Station>,
    /// 精听四步：episode id -> [bool;4]
    #[serde(default)]
    pub intensive: std::collections::HashMap<String, Vec<bool>>,
    /// 精听四步内联栏是否收起（真壳 localStorage `myt-intensive-collapsed`）；
    /// 旧档缺省收起，保持现有阅读页参考基线，点顶栏「精听」即可展开。
    #[serde(default = "default_true")]
    pub intensive_collapsed: bool,
    /// 单流播放：视频集只取音轨（真壳默认开）。
    #[serde(default = "default_true")]
    pub single_stream: bool,
    #[serde(default = "default_level")]
    pub skip_level: SkipLevel,
    #[serde(default)]
    pub skip_chapter_ads: bool,
    /// 跳过静音（实验）：音频图里超过 1.2s 的静音直接跳到末尾
    #[serde(default)]
    pub skip_silence: bool,
    /// 响度均衡（实验）：按音频图 RMS 动态压增益
    #[serde(default)]
    pub loudness: bool,
    #[serde(default)]
    pub off_modules: Vec<String>,
    #[serde(default)]
    pub nav_hidden: Vec<String>,
    #[serde(default)]
    pub sidebar_order: Vec<String>,
    #[serde(default)]
    pub auto_refresh_h: u32,
    /// 订阅自动化（真壳 `myt-auto`）：自动下载、每档上限、播完删除、收藏保护、容量上限、通知
    #[serde(default)]
    pub auto_download: bool,
    #[serde(default = "default_auto_count")]
    pub auto_download_count: u32,
    #[serde(default)]
    pub auto_delete_played: bool,
    #[serde(default)]
    pub auto_delete_not_in_queue: bool,
    #[serde(default = "default_true")]
    pub auto_keep_favorites: bool,
    #[serde(default = "default_auto_cap")]
    pub auto_cap_mb: u32,
    #[serde(default = "default_true")]
    pub auto_notify: bool,
    #[serde(default)]
    pub last_refresh_at: u64,
    #[serde(default = "default_scale")]
    pub reader_scale: f32,
    #[serde(default = "default_lh")]
    pub reader_lh: f32,
    #[serde(default = "default_rw")]
    pub reader_w: f32,
    #[serde(default = "default_gap")]
    pub reader_gap: f32,
    #[serde(default = "default_pending")]
    pub reader_pending: f32,
    /// 字间距（真壳 `#rdLs`，0–2px，默认 0.06）
    #[serde(default = "default_ls")]
    pub reader_ls: f32,
    /// 按句拆分（真壳 `#rdSegment`，默认开）
    #[serde(default = "default_true")]
    pub rd_segment: bool,
    #[serde(default)]
    pub ai_key: String,
    #[serde(default)]
    pub ai_base: String,
    #[serde(default)]
    pub ai_model: String,
    /// AI 学英语服务商（`mt_core::llm` 的 provider id，空=openai）
    #[serde(default)]
    pub ai_provider: String,
    #[serde(default)]
    pub proxy: String,
    #[serde(default)]
    pub css_override: String,
    #[serde(default)]
    pub theme_name: String,
    #[serde(default)]
    pub theme_mobile: String,
    #[serde(default = "d_skeleton")]
    pub skeleton: String,
    #[serde(default)]
    pub html_override: String,
    #[serde(default)]
    pub region_json: String,
    /// 自定义主题库：多主题对象 + 当前启用的自定义主题与亮暗模式；老档缺省为空库。
    #[serde(default)]
    pub theme_library: crate::theme::ThemeLibrary,
    /// 收听流水 —— 统计页的真数据源
    #[serde(default, deserialize_with = "de_listen")]
    pub listen_log: Vec<ListenEntry>,
    /// 用户自己加的订阅（OPML / 手填 RSS / 在线搜索解析出来的）
    #[serde(default)]
    pub custom: Vec<CustomShow>,
    /// 生词本 + 三态（真壳 study 插件的 vocab/status 两份 localStorage，合成一份存档）
    #[serde(default)]
    pub study: Study,
    #[serde(default)]
    pub last_id: String,
    #[serde(default)]
    pub last_pos: f32,
    /// 本地文件列表：`(路径, 字节)`（真壳 `app.local` 同样持久化在 localStorage）
    #[serde(default)]
    pub local_files: Vec<(String, u64)>,
    /// 智能规则列表（自动队列 / 自动续播）
    #[serde(default)]
    pub rules: Vec<crate::rules::SmartRule>,
    /// 播客库节目分组
    #[serde(default)]
    pub show_groups: Vec<crate::rules::ShowGroup>,
}

fn default_kind() -> ThemeKind {
    ThemeKind::News
}
fn default_page() -> String {
    "home".into()
}
fn default_speed() -> f32 {
    1.0
}
fn default_font() -> f32 {
    17.
}
fn default_font_scale() -> f32 {
    1.0
}
fn default_cont() -> ContMode {
    ContMode::Continuous
}

fn default_advance() -> u32 {
    60
}

fn default_true() -> bool {
    true
}
fn default_lang() -> LangMode {
    LangMode::En
}
fn default_order() -> QueueOrder {
    QueueOrder::Sequential
}
fn default_cap() -> f32 {
    1.
}
fn default_level() -> SkipLevel {
    SkipLevel::AdsPromo
}
fn default_scale() -> f32 {
    100.
}
fn default_lh() -> f32 {
    1.78
}
fn default_rw() -> f32 {
    780.
}
fn default_gap() -> f32 {
    4.
}
fn default_pending() -> f32 {
    42.
}
fn default_ls() -> f32 {
    0.06
}
fn default_auto_count() -> u32 {
    1
}
fn default_auto_cap() -> u32 {
    2048
}

fn d_asr_model() -> String {
    "en-mini".to_string()
}

fn d_tr_engine() -> String {
    "mymemory".to_string()
}

fn d_tr_target() -> String {
    "简体中文".to_string()
}

fn d_skeleton() -> String {
    "base".to_string()
}

impl Default for Saved {
    fn default() -> Self {
        Self {
            v: SCHEMA,
            favorites: vec![],
            inbox: vec![],
            bookmarks: vec![],
            excerpts: vec![],
            bites: vec![],
            subscribed: vec![],
            subscribed_explicit: false,
            downloaded: vec![],
            queue: vec![],
            playlists: vec![],
            progress: vec![],
            notes: vec![],
            cue_favs: vec![],
            kind: default_kind(),
            pack: ThemePack::None,
            page: default_page(),
            speed: default_speed(),
            sleep_min: 0,
            font_size: default_font(),
            bilingual: false,
            word_mode: true,
            study_lang: StudyLang::ZhHans,
            translate_auto: false,
            tr_engine: d_tr_engine(),
            tr_target: d_tr_target(),
            tr_endpoint: String::new(),
            tr_key: String::new(),
            tr_region: String::new(),
            tr_model: String::new(),
            asr_model: d_asr_model(),
            subtitles_on: true,
            sidebar: true,
            reduced_motion: false,
            high_contrast: false,
            eink: false,
            font_scale: 1.0,
            global_hotkeys: true,
            preserve_pitch: true,
            ad_edits: HashMap::new(),
            speaker_names: HashMap::new(),
            radio_label: String::new(),
            radio_segs: Vec::new(),
            mode: 0,
            station: None,
            auto_next: true,
            remember: true,
            lang: default_lang(),
            queue_order: default_order(),
            vol_cap: default_cap(),
            skip_ads: false,
            advance_secs: default_advance(),
            cont_mode: default_cont(),
            sleep_episode: false,
            sleep_chapter: false,
            radio_favs: vec![],
            my_stations: vec![],
            intensive: Default::default(),
            intensive_collapsed: true,
            single_stream: true,
            skip_level: default_level(),
            skip_chapter_ads: false,
            skip_silence: false,
            loudness: false,
            videos: vec![],
            show_prefs: HashMap::new(),
            video_pos: vec![],
            off_modules: vec![],
            nav_hidden: vec![],
            sidebar_order: vec![],
            auto_refresh_h: 0,
            auto_download: false,
            auto_download_count: default_auto_count(),
            auto_delete_played: false,
            auto_delete_not_in_queue: false,
            auto_keep_favorites: true,
            auto_cap_mb: default_auto_cap(),
            auto_notify: true,
            last_refresh_at: 0,
            reader_scale: default_scale(),
            reader_lh: default_lh(),
            reader_w: default_rw(),
            reader_gap: default_gap(),
            reader_pending: default_pending(),
            reader_ls: default_ls(),
            rd_segment: true,
            ai_key: String::new(),
            ai_base: String::new(),
            ai_model: String::new(),
            ai_provider: String::new(),
            proxy: String::new(),
            css_override: String::new(),
            theme_name: String::new(),
            theme_mobile: String::new(),
            skeleton: d_skeleton(),
            html_override: String::new(),
            region_json: String::new(),
            theme_library: crate::theme::ThemeLibrary::default(),
            listen_log: vec![],
            custom: vec![],
            study: Study::default(),
            last_id: String::new(),
            last_pos: 0.,
            local_files: Vec::new(),
            rules: Vec::new(),
            show_groups: Vec::new(),
        }
    }
}

/// 解析 + 迁移。抽成纯函数，方便单测喂老档 JSON。
pub fn parse(raw: &str) -> Result<Saved, serde_json::Error> {
    #[derive(Deserialize)]
    struct VersionPeek {
        #[serde(default)]
        v: Option<u32>,
    }

    // 快速路径：只有显式写着当前版本的档才直接反序列化。不能看反序列化后的 `Saved.v`：
    // `Saved.v` 带 `default = schema_version`，缺少 `v` 的 v1 老档会被默认成当前版本，
    // 从而跳过下面的 `migrate()`。走 `Value` 会为整份档多建一棵树（`listen_log` 上万条时
    // 是实打实的内存与一次全遍历），而 99% 的档都是自己刚写的当前版本。
    let explicit_version = serde_json::from_str::<VersionPeek>(raw)
        .ok()
        .and_then(|x| x.v);
    if explicit_version == Some(SCHEMA)
        && let Ok(s) = serde_json::from_str::<Saved>(raw)
    {
        return Ok(s);
    }
    let mut val: serde_json::Value = serde_json::from_str(raw)?;
    let from = val.get("v").and_then(|x| x.as_u64()).unwrap_or(1) as u32;
    if from > SCHEMA {
        // 新版本存档里的字段我们还不认识：绝不能当成旧档迁移后静默丢掉未知数据。
        return Err(<serde_json::Error as serde::de::Error>::custom(format!(
            "存档版本 v{from} 高于当前支持的 v{SCHEMA}，请升级应用后再打开"
        )));
    }
    if let Some(obj) = val.as_object_mut() {
        migrate(obj, from);
    }
    serde_json::from_value(val)
}

/// 导出/导入合并策略的字段表：新增 `Saved` 集合字段时必须同步登记（`merge_saved` 单测会拦截漏项）。
pub(crate) const STRING_SETS: &[&str] = &["favorites", "subscribed", "downloaded", "queue"];
pub(crate) const ITEM_SETS: &[(&str, &[&[&str]])] = &[
    ("inbox", &[&["key"], &["show_key", "ep"]]),
    ("bookmarks", &[&["id"], &["ep", "t", "en"]]),
    ("excerpts", &[&["id"], &["ep", "t", "text"]]),
    ("bites", &[&["id"], &["ep", "t", "end"]]),
    ("notes", &[&["title", "body", "show", "at"]]),
    ("playlists", &[&["id"], &["name"]]),
    ("videos", &[&["path"]]),
    ("radio_favs", &[&["url"]]),
    ("my_stations", &[&["url"]]),
    ("rules", &[&["id", "name"]]),
    ("show_groups", &[&["id", "name"]]),
    ("custom", &[&["feed"]]),
    ("listen_log", &[&["at", "show", "ep", "secs"]]),
    ("cue_favs", &[&["show", "ep", "text"]]),
    ("radio_segs", &[&["ep", "t", "text"]]),
];
pub(crate) const POSITION_KEYS: &[&str] = &["progress", "video_pos"];
pub(crate) const MAP_KEYS: &[&str] = &["show_prefs", "ad_edits", "speaker_names", "intensive"];
/// 本机路径与本机密钥不属于可同步数据。
pub(crate) const EXCLUDED_SYNC_KEYS: &[&str] = &["local_files", "v", "ai_key", "tr_key"];

/// 合并另一台设备导出的存档：数据集合取并集/较新进度，设置项只在本地仍是默认值时补入，
/// 密钥永不覆盖。供「从文件同步」使用，避免整档替换抹掉本机数据。
pub fn merge_saved(local: &Saved, incoming: &Saved) -> Saved {
    use serde_json::Value;
    use std::collections::HashSet;

    fn key_part(v: &Value, field: &str) -> String {
        match v.get(field) {
            Some(Value::String(s)) => s.clone(),
            Some(Value::Number(n)) => n.to_string(),
            Some(Value::Bool(b)) => b.to_string(),
            _ => String::new(),
        }
    }

    fn key_for(v: &Value, sets: &[&[&str]]) -> String {
        if let Some(s) = v.as_str() {
            return s.to_string();
        }
        for fields in sets {
            let parts: Vec<String> = fields.iter().map(|f| key_part(v, f)).collect();
            if parts.iter().any(|p| !p.is_empty()) {
                return parts.join("\u{1f}");
            }
        }
        format!("#json:{v}")
    }

    fn union_strings(dest: &mut Vec<Value>, inc: &[Value]) {
        let mut seen: HashSet<String> = dest
            .iter()
            .filter_map(|v| v.as_str().map(str::to_string))
            .collect();
        for v in inc {
            if let Some(s) = v.as_str() {
                if seen.insert(s.to_string()) {
                    dest.push(v.clone());
                }
            } else if !dest.contains(v) {
                dest.push(v.clone());
            }
        }
    }

    fn union_items(dest: &mut Vec<Value>, inc: &[Value], sets: &[&[&str]]) {
        let mut seen: HashSet<String> = dest.iter().map(|v| key_for(v, sets)).collect();
        for v in inc {
            if seen.insert(key_for(v, sets)) {
                dest.push(v.clone());
            }
        }
    }

    fn merge_positions(dest: &mut Vec<Value>, inc: &[Value]) {
        for item in inc {
            let id = key_part(item, "id");
            if id.is_empty() {
                continue;
            }
            let pos = item.get("pos").and_then(Value::as_f64).unwrap_or(0.);
            if let Some(old) = dest
                .iter_mut()
                .find(|x| key_part(x, "id") == id)
                .filter(|x| x.is_object())
            {
                let old_pos = old.get("pos").and_then(Value::as_f64).unwrap_or(0.);
                if pos > old_pos {
                    old["pos"] = serde_json::json!(pos);
                }
            } else {
                dest.push(item.clone());
            }
        }
    }

    fn extend_missing(dest: &mut serde_json::Map<String, Value>, inc: &Value) {
        if let Some(m) = inc.as_object() {
            for (k, v) in m {
                if !dest.contains_key(k) {
                    dest.insert(k.clone(), v.clone());
                }
            }
        }
    }

    let Ok(local_v) = serde_json::to_value(local) else {
        return local.clone();
    };
    let Ok(inc_v) = serde_json::to_value(incoming) else {
        return local.clone();
    };
    let (Some(mut l), Some(inc)) = (local_v.as_object().cloned(), inc_v.as_object().cloned())
    else {
        return local.clone();
    };
    let default_v = serde_json::to_value(Saved::default()).ok();
    let default_map = default_v.as_ref().and_then(Value::as_object);

    for key in STRING_SETS {
        if let Some(arr) = inc.get(*key).and_then(Value::as_array) {
            let dest = l
                .entry((*key).to_string())
                .or_insert_with(|| Value::Array(vec![]));
            if let Some(dest) = dest.as_array_mut() {
                union_strings(dest, arr);
            }
        }
    }
    for (key, sets) in ITEM_SETS {
        if let Some(arr) = inc.get(*key).and_then(Value::as_array) {
            let dest = l
                .entry((*key).to_string())
                .or_insert_with(|| Value::Array(vec![]));
            if let Some(dest) = dest.as_array_mut() {
                union_items(dest, arr, sets);
            }
        }
    }
    for &key in POSITION_KEYS {
        if let Some(arr) = inc.get(key).and_then(Value::as_array) {
            let dest = l
                .entry(key.to_string())
                .or_insert_with(|| Value::Array(vec![]));
            if let Some(dest) = dest.as_array_mut() {
                merge_positions(dest, arr);
            }
        }
    }
    for key in MAP_KEYS {
        if let Some(v) = inc.get(*key) {
            let dest = l
                .entry((*key).to_string())
                .or_insert_with(|| Value::Object(Default::default()));
            if let Some(dest) = dest.as_object_mut() {
                extend_missing(dest, v);
            }
        }
    }
    if let Some(inc_study) = inc.get("study") {
        let dest = l
            .entry("study".to_string())
            .or_insert_with(|| serde_json::json!({}));
        if let Some(dest_obj) = dest.as_object_mut() {
            let local_vocab = dest_obj
                .entry("vocab".to_string())
                .or_insert_with(|| Value::Array(vec![]));
            if let (Some(vocab), Some(inc_vocab)) = (
                local_vocab.as_array_mut(),
                inc_study.get("vocab").and_then(Value::as_array),
            ) {
                let mut seen: HashSet<String> = vocab
                    .iter()
                    .filter_map(|v| v.get("word").and_then(Value::as_str))
                    .map(|w| w.trim().to_lowercase())
                    .filter(|w| !w.is_empty())
                    .collect();
                for item in inc_vocab {
                    let word = item
                        .get("word")
                        .and_then(Value::as_str)
                        .map(|w| w.trim().to_lowercase())
                        .unwrap_or_default();
                    if word.is_empty() {
                        if !vocab.contains(item) {
                            vocab.push(item.clone());
                        }
                    } else if seen.insert(word) {
                        vocab.push(item.clone());
                    }
                }
            }
            if let Some(status) = dest_obj.get_mut("status").and_then(Value::as_object_mut) {
                extend_missing(status, inc_study.get("status").unwrap_or(&Value::Null));
            } else if let Some(status) = inc_study.get("status") {
                dest_obj.insert("status".to_string(), status.clone());
            }
        }
    }

    if let Some(inc_lib) = inc
        .get("theme_library")
        .and_then(|v| serde_json::from_value::<crate::theme::ThemeLibrary>(v.clone()).ok())
    {
        let mut merged = l
            .get("theme_library")
            .and_then(|v| serde_json::from_value::<crate::theme::ThemeLibrary>(v.clone()).ok())
            .unwrap_or_default();
        for theme in inc_lib.themes {
            if merged.get(&theme.id).is_none() {
                merged.themes.push(theme);
            }
        }
        if merged.active.is_empty()
            && !inc_lib.active.is_empty()
            && merged.get(&inc_lib.active).is_some()
        {
            merged.active = inc_lib.active;
            merged.active_mode = inc_lib.active_mode;
        }
        if let Ok(v) = serde_json::to_value(&merged) {
            l.insert("theme_library".to_string(), v);
        }
    }

    let handled: HashSet<&str> = STRING_SETS
        .iter()
        .copied()
        .chain(ITEM_SETS.iter().map(|(k, _)| *k))
        .chain(["study", "theme_library"])
        .chain(POSITION_KEYS.iter().copied())
        .chain(MAP_KEYS.iter().copied())
        .chain(EXCLUDED_SYNC_KEYS.iter().copied())
        .collect();
    for (k, iv) in &inc {
        if handled.contains(k.as_str()) {
            continue;
        }
        let local_is_default = l.get(k) == default_map.and_then(|d| d.get(k));
        if local_is_default {
            l.insert(k.clone(), iv.clone());
        }
    }

    serde_json::from_value(Value::Object(l)).unwrap_or_else(|_| local.clone())
}

/// 逐版本补字段。只做「不改语义」的补齐：加缺省值、把旧形状搬成新形状。
/// 语义变了的字段不要在这里猜，宁可写 `v3` 分支。
pub fn migrate(obj: &mut serde_json::Map<String, serde_json::Value>, from: u32) {
    // v2 → v3：元组数组 → 具名对象数组。搬这一次之后，再加字段就只是加一个
    // `#[serde(default)]` 字段，不用再为"第几个位置才是集 id"写容错。
    fn lift(obj: &mut serde_json::Map<String, serde_json::Value>, key: &str, names: &[&str]) {
        let Some(arr) = obj.get_mut(key).and_then(|v| v.as_array_mut()) else {
            return;
        };
        for item in arr.iter_mut() {
            let Some(tup) = item.as_array() else { continue };
            let mut m = serde_json::Map::new();
            for (i, name) in names.iter().enumerate() {
                // 缺位的（v1 三元组 listen_log 没有 `ep`）不写键，交给 `#[serde(default)]`
                if let Some(x) = tup.get(i) {
                    m.insert((*name).to_string(), x.clone());
                }
            }
            *item = serde_json::Value::Object(m);
        }
    }
    if from < 4 {
        // v3 → v4：旧版拿图标名当模块 id，折成真壳 data-module 语义 id。
        // 已经是语义 id 的（或未知 id）原样保留。
        if let Some(arr) = obj.get_mut("off_modules").and_then(|v| v.as_array_mut()) {
            for item in arr.iter_mut() {
                let Some(old) = item.as_str() else { continue };
                let new = match old {
                    "compass" => "discover",
                    "folder" => "local",
                    "list" => "queue",
                    "chart" => "stats",
                    "star" => "favorites",
                    "note" => "notes",
                    "modes" | "headphones" => "listening",
                    other => other,
                };
                if new != old {
                    *item = serde_json::Value::String(new.to_string());
                }
            }
            // 迁移后可能出现重复项（例如同时关了 compass 与 discover），去重保序
            let mut seen = std::collections::HashSet::new();
            arr.retain(|v| v.as_str().is_none_or(|s| seen.insert(s.to_string())));
        }
    }
    if from < 3 {
        lift(obj, "videos", &["path", "name"]);
        lift(obj, "video_pos", &["id", "pos"]);
        lift(obj, "progress", &["id", "pos"]);
        lift(obj, "cue_favs", &["show", "ep", "text"]);
        lift(obj, "listen_log", &["at", "secs", "show", "ep"]);
    }
    if from < 2 {
        // v1 的 `subtitles_on` 没有 `#[serde(default)]`，老档少这个字段就整档失败 —— 补上默认。
        obj.entry("subtitles_on")
            .or_insert(serde_json::Value::Bool(true));
        // v1 的 listen_log 可能是 `[ms, sec, slug]` 三元组，由 `log_entries` 容错读，这里不搬。
    }
    obj.insert("v".to_string(), serde_json::Value::from(SCHEMA));
}

/// 一条记录可能是**老形状**（`[a, b, c]` 元组）也可能是**新形状**（`{"k": ...}` 对象）：
/// 两种都读，别让整份存档因为一条记录退回默认值。坏记录逐条跳过，不连坐整份档。
fn entry_list<'de, D, T>(
    d: D,
    from_obj: fn(&serde_json::Value) -> Option<T>,
    from_tup: fn(&[serde_json::Value]) -> Option<T>,
) -> Result<Vec<T>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let raw: Vec<serde_json::Value> = Vec::deserialize(d)?;
    Ok(raw
        .iter()
        .filter_map(|v| match v.as_array() {
            Some(a) => from_tup(a),
            None => from_obj(v),
        })
        .collect())
}

fn as_str(v: &serde_json::Value) -> Option<String> {
    v.as_str().map(str::to_string)
}

fn de_videos<'de, D>(d: D) -> Result<Vec<VideoItem>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    entry_list(
        d,
        |v| serde_json::from_value(v.clone()).ok(),
        |a| {
            Some(VideoItem {
                path: as_str(a.first()?)?,
                name: a.get(1).and_then(as_str).unwrap_or_default(),
            })
        },
    )
}

fn de_pos<'de, D>(d: D) -> Result<Vec<PosItem>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    entry_list(
        d,
        |v| serde_json::from_value(v.clone()).ok(),
        |a| {
            Some(PosItem {
                id: as_str(a.first()?)?,
                pos: a.get(1).and_then(|x| x.as_f64()).unwrap_or(0.) as f32,
            })
        },
    )
}

fn de_cue<'de, D>(d: D) -> Result<Vec<CueFav>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    entry_list(
        d,
        |v| serde_json::from_value(v.clone()).ok(),
        |a| {
            Some(CueFav {
                show: as_str(a.first()?)?,
                ep: a.get(1).and_then(as_str).unwrap_or_default(),
                text: a.get(2).and_then(as_str).unwrap_or_default(),
            })
        },
    )
}

fn de_listen<'de, D>(d: D) -> Result<Vec<ListenEntry>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    entry_list(
        d,
        |v| serde_json::from_value(v.clone()).ok(),
        |a| {
            // v1 是三元组 `[ms, sec, slug]`，没有集 id
            Some(ListenEntry {
                at: a.first()?.as_u64()?,
                secs: a.get(1).and_then(|x| x.as_u64()).unwrap_or(0) as u32,
                show: a.get(2).and_then(as_str).unwrap_or_default(),
                ep: a.get(3).and_then(as_str).unwrap_or_default(),
            })
        },
    )
}
