//! 存档 schema 与版本迁移：**纯函数**，不碰文件系统。
//!
//! 应用层 `store.rs` 只负责「读哪个文件、坏了怎么隔离」，序列化形状与迁移规则都在这里，
//! 这样迁移可以用老档 JSON 直接单测，不需要写盘。
//!
//! 规则：改动字段语义（不是单纯加字段）必须升 [`SCHEMA`]，并在 [`migrate`] 里补一步。

use serde::{Deserialize, Serialize};

use crate::models::{CustomShow, Station};
use crate::study::Study;

/// v1：扁平 `Saved`，无版本号；v2：写入 `v`，并修 `subtitles_on` 缺字段导致整档失败的问题。
pub const SCHEMA: u32 = 2;

fn schema_version() -> u32 {
    SCHEMA
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct NoteSaved {
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub body: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub at: String,
}

/// 句级书签：真壳 `app.bookmarks` 一条 = `{id, key, ep, show, title, t, en, zh, at}`，
/// `id` 是 `slug|epId|秒`，所以同一句重复点两次是「移除」而不是新增。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Bookmark {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub t: u32,
    #[serde(default)]
    pub en: String,
    #[serde(default)]
    pub zh: String,
    /// 毫秒时间戳（真壳 `Date.now()`）
    #[serde(default)]
    pub at: u64,
}

/// 摘录本一条（真壳 distill 插件 `cards`）：`{id, showKey, showName, episodeId,
/// title, t, end, text, createdAt, clipPath}`，最多 500 条，新的在前。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Excerpt {
    /// `dst-<36 进制时间>-<4 位随机>`，与真壳同形
    #[serde(default)]
    pub id: String,
    /// 节目 slug（真壳 `showKey`）
    #[serde(default)]
    pub show: String,
    /// 节目显示名（真壳 `showName`）
    #[serde(default)]
    pub show_name: String,
    /// 单集 id（真壳 `episodeId`）
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub title: String,
    /// 摘录窗口第一句的起点（秒）
    #[serde(default)]
    pub t: f32,
    /// 摘录窗口最后一句的终点（秒）
    #[serde(default)]
    pub end: f32,
    /// 窗口内三句拼接、空白压成一个空格后的原文
    #[serde(default)]
    pub text: String,
    /// 毫秒时间戳（真壳 `createdAt`）
    #[serde(default)]
    pub at: u64,
    /// 本机裁好的音频片段路径（真壳 `clipPath`，没有能力时留空）
    #[serde(default)]
    pub clip: String,
}

/// 摘录本上限（真壳 `DST_MAX = 500`）
pub const EXCERPT_MAX: usize = 500;

/// 片段收藏一条（真壳 soundbite 插件 `bites`）：
/// `{id, showKey, showName, episodeId, title, t, end, seconds, bytes, path, createdAt}`。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Bite {
    /// `sbt-<36 进制时间>-<4 位随机>`，与真壳同形
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub show_name: String,
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub title: String,
    /// 片段起点（秒，整秒）
    #[serde(default)]
    pub t: u32,
    /// 片段终点（秒）
    #[serde(default)]
    pub end: u32,
    /// 实际时长（秒，ffmpeg 返回）
    #[serde(default)]
    pub seconds: u32,
    /// 文件大小（字节）
    #[serde(default)]
    pub bytes: u64,
    /// 本机片段路径（绝对路径，方便复制分享）
    #[serde(default)]
    pub path: String,
    #[serde(default)]
    pub at: u64,
}

/// 片段上限（真壳 `SBT_MAX = 60`）
pub const BITE_MAX: usize = 60;
/// 片段窗口长度（真壳 `SBT_SPAN = 60` 秒）
pub const BITE_SPAN: u32 = 60;

/// 裁片段的时间窗（真壳 `cutNow` 的算法）：
/// 默认从当前播放位置往前 20 秒起 60 秒；靠尾部时整体前移，且至少留 5 秒。
/// 返回 `(start, end)`，单位秒。
pub fn bite_window(now: f32, duration: f32) -> (u32, u32) {
    let span = BITE_SPAN as f32;
    let mut start = (now - span / 3.).max(0.);
    let mut end = start + span;
    if duration > 0. && end > duration - 1. {
        end = (start + 5.).max(duration - 1.);
        start = (end - span).max(0.);
    }
    (start.round() as u32, end.round() as u32)
}

/// 播放列表（真壳 `app.playlists`，localStorage key `myt-playlists`）
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct PlaylistSaved {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub items: Vec<PlItemSaved>,
    #[serde(default)]
    pub at: u64,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct PlItemSaved {
    /// 节目 slug（真壳叫 `key`）
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub date: String,
    #[serde(default)]
    pub duration: String,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Saved {
    /// 存档格式版本（缺省=1，兼容老档）
    #[serde(default = "schema_version")]
    pub v: u32,
    #[serde(default)]
    pub favorites: Vec<String>,
    /// 句级书签（「书签」页与阅读页 ☆ 同源）
    #[serde(default)]
    pub bookmarks: Vec<Bookmark>,
    /// 摘录本（真壳 distill 插件；版本迁移：老档没有这个字段就走 default 空表）
    #[serde(default)]
    pub excerpts: Vec<Excerpt>,
    /// 片段收藏（真壳 soundbite 插件；老档没有这个字段就走 default 空表）
    #[serde(default)]
    pub bites: Vec<Bite>,
    /// 导入到本机的视频：(绝对路径, 显示名)
    #[serde(default)]
    pub videos: Vec<(String, String)>,
    /// 视频播放位置：(路径, 秒)。真壳是 `myt-video-progress:<id>` 一条一个 key
    #[serde(default)]
    pub video_pos: Vec<(String, f32)>,
    #[serde(default)]
    pub subscribed: Vec<String>,
    #[serde(default)]
    pub downloaded: Vec<String>,
    #[serde(default)]
    pub queue: Vec<String>,
    /// 播放列表（版本迁移：老存档没有这个字段就走 default 空表）
    #[serde(default)]
    pub playlists: Vec<PlaylistSaved>,
    #[serde(default)]
    pub progress: Vec<(String, f32)>,
    #[serde(default)]
    pub notes: Vec<NoteSaved>,
    /// 收藏的句子：(节目, 集标题, 句子原文)
    #[serde(default)]
    pub cue_favs: Vec<(String, String, String)>,
    #[serde(default = "default_kind")]
    pub kind: String,
    #[serde(default)]
    pub pack: String,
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
    pub study_lang: u8,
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
    #[serde(default)]
    pub mode: usize,
    #[serde(default)]
    pub station: Option<usize>,
    #[serde(default)]
    pub auto_next: bool,
    #[serde(default = "default_true")]
    pub remember: bool,
    #[serde(default = "default_lang")]
    pub lang: String,
    #[serde(default = "default_order")]
    pub queue_order: String,
    #[serde(default = "default_cap")]
    pub vol_cap: f32,
    #[serde(default)]
    pub skip_ads: bool,
    /// 实时字幕提前量（秒）：高亮跑在播放前面多少秒（真壳默认 60）。
    #[serde(default = "default_advance")]
    pub advance_secs: u32,
    /// 播完行为：0 停 / 1 连续 / 2 同节目
    #[serde(default = "default_cont")]
    pub cont_mode: u8,
    /// 睡眠定时「本集结束」
    #[serde(default)]
    pub sleep_episode: bool,
    /// 收藏的电台（整条 Station，离线也能列）
    #[serde(default)]
    pub radio_favs: Vec<Station>,
    /// 自建电台（「我的电台」）
    #[serde(default)]
    pub my_stations: Vec<Station>,
    /// 精听四步：episode id -> [bool;4]
    #[serde(default)]
    pub intensive: std::collections::HashMap<String, Vec<bool>>,
    /// 单流播放：视频集只取音轨（真壳默认开）。
    #[serde(default = "default_true")]
    pub single_stream: bool,
    #[serde(default = "default_level")]
    pub skip_level: u8,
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
    /// 收听流水：(毫秒时间戳, 这段听了多少秒, 节目 slug, 集 id) —— 统计页的真数据源
    #[serde(default, deserialize_with = "log_entries")]
    pub listen_log: Vec<(u64, u32, String, String)>,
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
}

fn default_kind() -> String {
    "news".into()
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
fn default_cont() -> u8 {
    1
}

fn default_advance() -> u32 {
    60
}

fn default_true() -> bool {
    true
}
fn default_lang() -> String {
    "both".into()
}
fn default_order() -> String {
    "sequential".into()
}
fn default_cap() -> f32 {
    1.
}
fn default_level() -> u8 {
    2
}
fn default_scale() -> f32 {
    100.
}
fn default_lh() -> f32 {
    1.78
}
fn default_rw() -> f32 {
    720.
}
fn default_gap() -> f32 {
    10.
}
fn default_pending() -> f32 {
    38.
}
fn default_ls() -> f32 {
    0.06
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
            bookmarks: vec![],
            excerpts: vec![],
            bites: vec![],
            subscribed: vec![],
            downloaded: vec![],
            queue: vec![],
            playlists: vec![],
            progress: vec![],
            notes: vec![],
            cue_favs: vec![],
            kind: default_kind(),
            pack: String::new(),
            page: default_page(),
            speed: default_speed(),
            sleep_min: 0,
            font_size: default_font(),
            bilingual: true,
            word_mode: true,
            study_lang: 0,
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
            mode: 0,
            station: None,
            auto_next: false,
            remember: true,
            lang: default_lang(),
            queue_order: default_order(),
            vol_cap: default_cap(),
            skip_ads: false,
            advance_secs: default_advance(),
            cont_mode: default_cont(),
            sleep_episode: false,
            radio_favs: vec![],
            my_stations: vec![],
            intensive: Default::default(),
            single_stream: true,
            skip_level: default_level(),
            skip_chapter_ads: false,
            skip_silence: false,
            loudness: false,
            videos: vec![],
            video_pos: vec![],
            off_modules: vec![],
            nav_hidden: vec![],
            sidebar_order: vec![],
            auto_refresh_h: 0,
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
            listen_log: vec![],
            custom: vec![],
            study: Study::default(),
            last_id: String::new(),
            last_pos: 0.,
        }
    }
}

/// 解析 + 迁移。抽成纯函数，方便单测喂老档 JSON。
pub fn parse(raw: &str) -> Result<Saved, serde_json::Error> {
    let mut val: serde_json::Value = serde_json::from_str(raw)?;
    let from = val.get("v").and_then(|x| x.as_u64()).unwrap_or(1) as u32;
    if let Some(obj) = val.as_object_mut() {
        migrate(obj, from);
    }
    serde_json::from_value(val)
}

/// 逐版本补字段。只做「不改语义」的补齐：加缺省值、把旧形状搬成新形状。
/// 语义变了的字段不要在这里猜，宁可写 `v3` 分支。
pub fn migrate(obj: &mut serde_json::Map<String, serde_json::Value>, from: u32) {
    if from < 2 {
        // v1 的 `subtitles_on` 没有 `#[serde(default)]`，老档少这个字段就整档失败 —— 补上默认。
        obj.entry("subtitles_on")
            .or_insert(serde_json::Value::Bool(true));
        // v1 的 listen_log 可能是 `[ms, sec, slug]` 三元组，由 `log_entries` 容错读，这里不搬。
    }
    obj.insert("v".to_string(), serde_json::Value::from(SCHEMA));
}

/// 收听流水：兼容早期的 3 元组 `[ms, sec, slug]` 与现在的 4 元组，
/// 形状变了也照读，别让整份存档因为一条记录退回默认值。
fn log_entries<'de, D>(d: D) -> Result<Vec<(u64, u32, String, String)>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let raw: Vec<serde_json::Value> = Vec::deserialize(d)?;
    Ok(raw
        .into_iter()
        .filter_map(|v| {
            let a = v.as_array()?;
            let ms = a.first()?.as_u64()?;
            let sec = a.get(1)?.as_u64()? as u32;
            let slug = a.get(2)?.as_str()?.to_string();
            let ep = a.get(3).and_then(|x| x.as_str()).unwrap_or("").to_string();
            Some((ms, sec, slug, ep))
        })
        .collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 裁片段窗口：正常位置往前 20 秒起 60 秒；靠尾部时整体前移，至少 5 秒。
    #[test]
    fn bite_window_matches_shell() {
        assert_eq!(bite_window(100., 3600.), (80, 140));
        assert_eq!(bite_window(5., 3600.), (0, 60), "开头不能为负");
        // 尾部：end 夹到 duration-1，start 前移一整个窗口
        let (s, e) = bite_window(3595., 3600.);
        assert_eq!(e, 3599);
        assert_eq!(s, 3539);
        // 很短的集：至少留 5 秒
        let (s2, e2) = bite_window(0., 10.);
        assert_eq!(e2, 9);
        assert_eq!(s2, 0);
    }

    /// 老档（v1，无 `subtitles_on`、无 `v`）要能完整读出来，且其余字段不能被默认值吃掉。
    #[test]
    fn v1_doc_upgrades_without_losing_fields() {
        let raw = r#"{"favorites":["a","b"],"speed":1.75,"queue":["x"],"listen_log":[[1700000000000,42,"show-a"]]}"#;
        let s = parse(raw).expect("老档必须能解析");
        assert_eq!(s.v, SCHEMA);
        assert_eq!(s.favorites, vec!["a", "b"]);
        assert!((s.speed - 1.75).abs() < 1e-6);
        assert!(s.subtitles_on, "缺字段应补 true，而不是整档失败");
        assert_eq!(s.listen_log.len(), 1);
        assert_eq!(s.listen_log[0].3, "", "三元组老记录的集名应为空");
    }

    /// 未知字段不能被写坏：反序列化忽略，但迁移后版本号必须是当前版本。
    #[test]
    fn unknown_fields_are_tolerated() {
        let raw = r#"{"v":1,"whatever_new":123,"word_mode":false}"#;
        let s = parse(raw).expect("未知字段不该阻塞读档");
        assert!(!s.word_mode);
        assert_eq!(s.v, SCHEMA);
    }

    /// 新档存进去再读出来，字段与版本都不能漂。
    #[test]
    fn roundtrip_keeps_version_and_values() {
        let mut s = Saved::default();
        s.speed = 2.0;
        s.bilingual = false;
        s.queue = vec!["ep1".into()];
        let raw = serde_json::to_string(&s).unwrap();
        let back = parse(&raw).unwrap();
        assert_eq!(back.v, SCHEMA);
        assert!((back.speed - 2.0).abs() < 1e-6);
        assert!(!back.bilingual);
        assert_eq!(back.queue, vec!["ep1".to_string()]);
    }
}
