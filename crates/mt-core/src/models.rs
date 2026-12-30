//! 领域模型：节目、单集、目录、订阅与电台。
//!
//! 这些类型被 UI、持久化、网络解析共同使用，因此必须是「无行为依赖」的纯数据：
//! 不带缓存、不带线程、不带 `cx`。任何派生逻辑（排序、筛选、统计）放在
//! [`crate::catalog`] 或调用方，保持类型本身可自由构造与比较。

use std::path::PathBuf;

use serde::{Deserialize, Serialize};

use crate::hash::hash_key;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Show {
    pub slug: String,
    pub name: String,
    /// 站点里这个节目的 RSS 地址（相对站点根，导出 OPML 时补成绝对地址）。
    pub feed: String,
    pub desc: String,
    pub categories: Vec<String>,
    pub episodes: u32,
    pub transcripts: u32,
    /// feed 封面（catalog.json 的 `artwork`，真站 `<img>` 用的就是它）。
    pub art: String,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Episode {
    pub id: String,
    pub show: String,
    pub slug: String,
    pub title: String,
    pub date: String,
    pub stamp: (i32, u32, u32),
    pub seconds: u32,
    pub desc: String,
    pub audio_url: String,
    pub transcript_url: String,
    /// Podcasting 2.0 的 `podcast:person`（谁在这集里）
    pub persons: Vec<Person>,
    /// 视频直链（feed 主 enclosure/media:content 是视频时非空；空表示纯音频）
    pub video_url: String,
    /// Podcasting 2.0 的 `podcast:alternateEnclosure`（其他音源 / 视频源）
    pub alternates: Vec<Alternate>,
    /// 真实章节（Podcasting 2.0 / Podlove；没有就是空，禁止用文字稿均分伪造）
    pub chapters: Vec<Chapter>,
    pub chapters_url: String,
}

/// 一集里的章节（真壳 `chapters: [{start,title}]`）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Chapter {
    #[serde(default)]
    pub start: f32,
    #[serde(default)]
    pub title: String,
    /// 章节封面图（Podcasting 2.0 / Podlove 章节 JSON 的 `img` 字段；没有则 None）
    #[serde(default)]
    pub img: Option<String>,
}

/// 一集里的嘉宾（真壳 `podcast:person` → `{name, role, group}`）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Person {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub role: String,
    #[serde(default)]
    pub group: String,
}

/// 一集的替代音源（真壳 `podcast:alternateEnclosure`）。
#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Alternate {
    /// 是否视频源（真壳按 `type` 里是否带 video 判定）
    #[serde(default)]
    pub video: bool,
    /// 标题（缺省时真壳退回 `type`，UI 再兜「未命名音源」）
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub kind: String,
    #[serde(default)]
    pub bytes: u64,
    #[serde(default)]
    pub uri: String,
}

// —— 用户自己加的订阅 ——

#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct CustomItem {
    /// feed 里的 `<guid>`：内置节目加载完整 feed 时与 catalog latest 的 id 对齐；
    /// 自建订阅的 episode id 仍按索引生成，避免改变既有进度/收藏键。
    #[serde(default)]
    pub guid: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub date: String,
    /// 解析出的年月日（旧存档缺省 (0,0,0)，UI 回退到 `date` 文案）
    #[serde(default)]
    pub stamp: (i32, u32, u32),
    #[serde(default)]
    pub audio: String,
    /// feed 里的视频直链（真壳 parseFeed 的 `videoUrl`）
    #[serde(default, alias = "videoUrl")]
    pub video_url: String,
    #[serde(default)]
    pub seconds: u32,
    #[serde(default)]
    pub desc: String,
    #[serde(default)]
    pub transcript_url: String,
    #[serde(default)]
    pub persons: Vec<Person>,
    #[serde(default)]
    pub alternates: Vec<Alternate>,
    #[serde(default)]
    pub chapters: Vec<Chapter>,
    #[serde(default)]
    pub chapters_url: String,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct CustomShow {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub feed: String,
    #[serde(default)]
    pub art: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub items: Vec<CustomItem>,
}

impl CustomShow {
    /// 稳定 slug：同一个 feed 永远是同一个（重导入不会产生第二条）。
    pub fn slug(&self) -> String {
        format!("u:{}", hash_key(&self.feed))
    }

    pub fn as_show(&self) -> Show {
        Show {
            slug: self.slug(),
            name: self.name.clone(),
            feed: self.feed.clone(),
            desc: self.author.clone(),
            categories: vec!["RSS".into()],
            episodes: self.items.len() as u32,
            transcripts: 0,
            art: self.art.clone(),
        }
    }

    pub fn episodes(&self) -> Vec<Episode> {
        let slug = self.slug();
        self.items
            .iter()
            .enumerate()
            .map(|(i, it)| Episode {
                id: format!("{}#{}", slug, i),
                show: self.name.clone(),
                slug: slug.clone(),
                title: it.title.clone(),
                date: if it.date.is_empty() {
                    "—".into()
                } else {
                    it.date.clone()
                },
                stamp: it.stamp,
                seconds: it.seconds,
                desc: it.desc.chars().take(240).collect(),
                audio_url: it.audio.clone(),
                transcript_url: it.transcript_url.clone(),
                persons: it.persons.clone(),
                video_url: it.video_url.clone(),
                alternates: it.alternates.clone(),
                chapters: it.chapters.clone(),
                chapters_url: it.chapters_url.clone(),
            })
            .collect()
    }
}

// —— 在线搜索 / 榜单 ——

/// 在线搜索结果（Apple Podcasts Search API 的真实字段）。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Hit {
    pub name: String,
    pub author: String,
    pub feed: String,
    pub art: String,
    pub count: u32,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Rank {
    pub name: String,
    pub artist: String,
    pub genre: String,
    pub art: String,
    pub feed: String,
    /// 节目总集数（Apple lookup 的 trackCount；0 表示未解析）
    pub count: u32,
}

// —— 本机离线媒体 ——

/// 本机 `media/` 里的一集（真壳 `app.offline` 的等价物：key + 大小 + 文字稿）。
/// 扫描在后台线程完成，结果通过事件回填 `Library::dl_files`，因此模型放在领域层。
#[derive(Clone, Debug)]
pub struct DlFile {
    pub id: String,
    pub path: PathBuf,
    pub bytes: u64,
    pub has_tr: bool,
    pub tr_bytes: u64,
}

// —— 电台（radio-browser）——

#[derive(Clone, Debug, Default, Serialize, Deserialize, PartialEq)]
pub struct Station {
    /// 共享目录 id（COOL 电台形如 `cooltv:<sid>_<urlHash>`；radio-browser 同步 `stationuuid`）。
    #[serde(default, alias = "stationuuid")]
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub country: String,
    /// 标准化 ISO 3166-1 alpha-2 国家代码（P1 数据治理新增，缺失可为空）。
    #[serde(default)]
    pub country_code: String,
    /// 上游语言名称，小写逗号分隔（如 `english,spanish`，缺失可为空）。
    #[serde(default)]
    pub language: String,
    /// 去重合并后保留的旧 stationuuid 列表，用于兼容旧收藏/旧引用。
    #[serde(default)]
    pub legacy_ids: Vec<String>,
    #[serde(default)]
    pub city: String,
    #[serde(default)]
    pub tags: String,
    #[serde(default)]
    pub bitrate: u32,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub favicon: String,
    /// 官网地址（在线补全字段）。
    #[serde(default)]
    pub homepage: String,
    /// 音频编码，如 MP3 / AAC（在线补全字段）。
    #[serde(default)]
    pub codec: String,
    /// 备用直播线路（主线路优先，失败时按顺序尝试）。
    #[serde(default)]
    pub alt_urls: Vec<String>,
    /// COOL 声明式 EPG 配置（JSON 字符串）。
    #[serde(default)]
    pub epg_config: String,
    /// COOL 声明式在播曲目配置（JSON 字符串）。
    #[serde(default)]
    pub now_playing_config: String,
    #[serde(default)]
    pub meta_type: String,
    /// 歌词与歌曲开始时间的对齐偏移（毫秒）。
    #[serde(default)]
    pub lyrics_offset_ms: i64,
    #[serde(default)]
    pub hq: bool,
}

impl Station {
    /// 主线路优先、备用线路随后且去重。
    pub fn playable_urls(&self) -> Vec<String> {
        let mut out = Vec::new();
        for u in std::iter::once(&self.url).chain(self.alt_urls.iter()) {
            let u = u.trim();
            if (u.starts_with("http://") || u.starts_with("https://"))
                && !out.iter().any(|x| x == u)
            {
                out.push(u.to_string());
            }
        }
        if out.is_empty() && !self.url.trim().is_empty() {
            out.push(self.url.trim().to_string());
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn custom_show_slug_is_stable() {
        let a = CustomShow {
            feed: "https://example.com/rss".into(),
            ..Default::default()
        };
        assert_eq!(a.slug(), a.slug());
        assert!(a.slug().starts_with("u:"));
    }

    #[test]
    fn custom_show_episodes_are_namespaced() {
        let s = CustomShow {
            name: "Show".into(),
            feed: "f".into(),
            items: vec![CustomItem {
                title: "Ep".into(),
                ..Default::default()
            }],
            ..Default::default()
        };
        let eps = s.episodes();
        assert_eq!(eps.len(), 1);
        assert_eq!(eps[0].show, "Show");
        assert!(eps[0].id.starts_with(&s.slug()));
    }
}
