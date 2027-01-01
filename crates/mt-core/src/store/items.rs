//! 存档里的条目结构（笔记 / 书签 / 摘录 / 片段 / 播放列表）与片段窗口算法。

use serde::{Deserialize, Serialize};

/// 广告区间的手动修正（按单集 id 落盘）：面板里「✕ 删除」自动区间、「⏺ 标记起点/到此为止」
/// 手动加段都记在这里；`ad_ranges()` 合并自动结果时先滤掉 `hidden` 再并入 `added`。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct AdEdit {
    /// 用户手动标记的广告区间（why 固定「手动标记」）
    #[serde(default)]
    pub added: Vec<crate::adscan::AdRange>,
    /// 用户删掉的自动区间 `(start, end)`，匹配时按 1 秒容差
    #[serde(default)]
    pub hidden: Vec<(f32, f32)>,
}

impl AdEdit {
    pub fn is_empty(&self) -> bool {
        self.added.is_empty() && self.hidden.is_empty()
    }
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

/// 收件箱条目（真壳 `myt-inbox` 一条）：新刷出来的单集先落这里，
/// `key = showKey:ep`，`at` 是发现时的毫秒时间戳（新的在前）。
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct InboxItem {
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub show_key: String,
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub date: String,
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

/// 节目级偏好（真壳 localStorage `myt-showprefs` 里一条）：只影响单个节目。
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct ShowPref {
    /// 进入本节目时采用的播放速度；0 表示未设置（跟随播放器当前速度）
    pub speed: f32,
    /// 刷新发现新单集时自动下载
    pub auto_download: bool,
    /// 这档节目有新集时发通知
    pub notify: bool,
    /// 从第几秒开始播放（0 关闭，最大 600）
    pub skip_intro: u32,
    /// 剩余多少秒时结束或续播（0 关闭，最大 600）
    pub skip_outro: u32,
    /// 本节目音效预设：0 原声 / 1 人声增强 / 2 低音增强 / 3 清晰高音 / 4 柔和护耳（0..=EQ_PRESET_MAX）
    #[serde(default)]
    pub eq: u8,
}

/// 节目级音效预设的最大编号（新增预设时同步 `audio::EQ_NAMES`）。
pub const EQ_PRESET_MAX: u8 = 4;

impl Default for ShowPref {
    fn default() -> Self {
        Self {
            speed: 0.0,
            auto_download: true,
            notify: true,
            skip_intro: 0,
            skip_outro: 0,
            eq: 0,
        }
    }
}

impl ShowPref {
    /// 把外部/旧档数据收进合法范围（速度只认 0 或 0.5..=3；跳过秒数 0..=600；音效 0..=EQ_PRESET_MAX）。
    pub fn normalized(mut self) -> Self {
        if !self.speed.is_finite() || self.speed <= 0.0 {
            self.speed = 0.0;
        } else {
            self.speed = self.speed.clamp(0.5, 3.0);
        }
        self.skip_intro = self.skip_intro.min(600);
        self.skip_outro = self.skip_outro.min(600);
        self.eq = self.eq.min(EQ_PRESET_MAX);
        self
    }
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
/// 导入/打开过的本地视频（v3 起，原来是 `(path, name)` 元组）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct VideoItem {
    #[serde(default)]
    pub path: String,
    #[serde(default)]
    pub name: String,
}

/// 一个「位置」：集进度秒数 / 视频秒数共用（v3 起，原来是 `(id, pos)` 元组）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct PosItem {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub pos: f32,
}

/// 收藏的句子（v3 起，原来是 `(show, ep, text)` 元组）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct CueFav {
    #[serde(default)]
    pub show: String,
    #[serde(default)]
    pub ep: String,
    #[serde(default)]
    pub text: String,
}

/// 收听流水一行（v3 起，原来是 `(at, secs, show, ep)` 元组）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct ListenEntry {
    /// 毫秒时间戳
    #[serde(default)]
    pub at: u64,
    /// 这段听了多少秒
    #[serde(default)]
    pub secs: u32,
    /// 节目 slug
    #[serde(default)]
    pub show: String,
    /// 集 id
    #[serde(default)]
    pub ep: String,
}
