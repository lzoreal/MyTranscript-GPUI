//! 状态分层的第二块：**内容库**（可落盘的数据 + 播放位置）。
//!
//! 这里是「业务事实」：目录、队列、订阅、收藏、书签、笔记、播放列表、收听流水。
//! 不包含浮层/焦点/窗口几何（那是 `ui`），也不包含音频线程（那是 `runtime`）。
//!
//! 可以在没有窗口的测试里直接构造：`Library::bootstrap(catalog)`。

use std::collections::{HashMap, HashSet};

use crate::data::{Catalog, CustomShow, Episode};
use crate::store::{Bookmark, PlaylistSaved, Study};

#[derive(Clone, Debug, Default, PartialEq)]
pub struct NoteItem {
    pub title: String,
    pub body: String,
    pub show: String,
    pub at: String,
}

/// 本机 `media/` 里的一集（真壳 `app.offline` 的等价物：key + 大小 + 文字稿）。
#[derive(Clone, Debug)]
pub struct DlFile {
    pub id: String,
    pub path: std::path::PathBuf,
    pub bytes: u64,
    pub has_tr: bool,
    pub tr_bytes: u64,
}

/// 内容库：**故意不派生 `Clone`** —— 它是整份目录 + 队列 + 收藏，误克隆一次就是全量深拷贝。
/// 需要快照就往 `Saved` 走（`persist::fill_saved`），需要只读视图就借 `&self.library.xxx`。
#[derive(Debug)]
pub struct Library {
    // —— 目录与队列 ——
    pub catalog: Catalog,
    pub episodes: Vec<Episode>,
    pub queue: Vec<Episode>,
    pub current: usize,
    pub playing: bool,
    pub elapsed: f32,

    // —— 订阅与收藏 ——
    pub favorites: HashSet<String>,
    pub bookmarks: Vec<Bookmark>,
    pub subscribed: HashSet<String>,
    pub downloaded: HashSet<String>,
    /// `media/` 实际落盘的文件（每次下载完成 / 删除 / 点刷新时重扫）
    pub dl_files: Vec<DlFile>,
    pub videos: Vec<crate::store::VideoItem>,
    pub video_i: usize,
    pub local_files: Vec<(String, u64)>,

    // —— 节目页 ——
    pub show_slug: String,
    pub show_tab: u8,
    pub show_all: bool,
    pub show_desc: bool,

    // —— 电台 ——
    pub radio_rows: Vec<crate::feed::Station>,
    pub radio_key: String,
    pub radio_q: String,
    pub radio_tag: String,
    pub radio_favs: Vec<crate::feed::Station>,
    pub my_stations: Vec<crate::feed::Station>,

    // —— 学习 / 笔记 / 摘录 ——
    pub intensive: HashMap<String, Vec<bool>>,
    pub intensive_note: String,
    pub notes: Vec<NoteItem>,
    /// 摘录本（真壳 distill 插件；落 `state.json` 的 `excerpts`）
    pub excerpts: Vec<crate::store::Excerpt>,
    /// 片段收藏（真壳 soundbite 插件；落 `state.json` 的 `bites`）
    pub bites: Vec<crate::store::Bite>,
    pub cue_favs: Vec<crate::store::CueFav>,
    /// 生词本 + 三态（真壳 study 插件的 vocab/status；规则在 mt_core::study）
    pub study: Study,
    /// 学习缓存 + 问答线程（落 `study-cache.json`，不占 `state.json`）。
    pub study_store: mt_core::study_store::StudyStore,

    // —— 播放进度与统计 ——
    pub progress_seed: Vec<(String, f32)>,
    pub continued: Vec<(String, f32)>,
    pub custom: Vec<CustomShow>,
    pub listen_log: Vec<crate::store::ListenEntry>,
    pub echo_year: u32,

    // —— 播放列表 ——
    pub playlists: Vec<PlaylistSaved>,

    // —— 其它 ——
    pub indexed: HashSet<String>,
    pub live: bool,
    pub live_name: String,
    pub live_url: String,
    pub inbox_read: bool,
}

impl Default for Library {
    fn default() -> Self {
        Self {
            catalog: Catalog::default(),
            episodes: Vec::new(),
            queue: Vec::new(),
            current: 0,
            playing: false,
            elapsed: 0.,
            favorites: HashSet::new(),
            bookmarks: Vec::new(),
            subscribed: HashSet::new(),
            downloaded: HashSet::new(),
            dl_files: Vec::new(),
            videos: Vec::new(),
            video_i: 0,
            local_files: Vec::new(),
            show_slug: String::new(),
            show_tab: 0,
            show_all: false,
            show_desc: false,
            radio_rows: Vec::new(),
            radio_key: String::new(),
            radio_q: String::new(),
            radio_tag: "pop".into(),
            radio_favs: Vec::new(),
            my_stations: Vec::new(),
            intensive: HashMap::new(),
            intensive_note: String::new(),
            notes: Vec::new(),
            excerpts: Vec::new(),
            bites: Vec::new(),
            cue_favs: Vec::new(),
            study: Study::default(),
            study_store: Default::default(),
            progress_seed: Vec::new(),
            continued: Vec::new(),
            custom: Vec::new(),
            listen_log: Vec::new(),
            echo_year: 0,
            playlists: Vec::new(),
            indexed: HashSet::new(),
            live: false,
            live_name: String::new(),
            live_url: String::new(),
            inbox_read: false,
        }
    }
}

impl Library {
    /// 首启装配：目录 → 单集 → 队列（优先有音频且有词级文字稿）→ 演示进度/收藏/订阅。
    ///
    /// 这些「首启种子」是真壳对齐用的：队列一打开就能真播真读，首页两条继续收听、
    /// 播客库全部订阅。用户存档存在时，`AppState::restore()` 会覆盖它们。
    pub fn bootstrap(catalog: Catalog) -> Self {
        let episodes = catalog.episodes.clone();
        let mut queue: Vec<Episode> = episodes
            .iter()
            .filter(|e| !e.audio_url.is_empty() && !e.transcript_url.is_empty())
            .take(6)
            .cloned()
            .collect();
        for e in episodes.iter() {
            if queue.len() >= 6 {
                break;
            }
            if !queue.iter().any(|q| q.id == e.id) {
                queue.push(e.clone());
            }
        }

        let mut favorites = HashSet::new();
        if let Some(e) = episodes.get(2) {
            favorites.insert(e.id.clone());
        }

        let continued: Vec<(String, f32)> = episodes
            .iter()
            .take(2)
            .enumerate()
            .map(|(i, e)| (e.id.clone(), if i == 0 { 0.62 } else { 0.28 }))
            .collect();

        let subscribed: HashSet<String> = catalog.shows.iter().map(|s| s.slug.clone()).collect();

        Self {
            catalog,
            episodes,
            queue,
            favorites,
            progress_seed: continued.clone(),
            continued,
            subscribed,
            ..Self::default()
        }
    }

    pub fn current_episode(&self) -> Option<&Episode> {
        self.queue.get(self.current)
    }

    /// 播放进度比例（0..1），`Prefs::remember` 关闭时由调用方忽略。
    pub fn ratio(&self, ep: &Episode) -> f32 {
        if ep.seconds == 0 {
            return 0.;
        }
        let seen = if self
            .current_episode()
            .map(|e| e.id == ep.id)
            .unwrap_or(false)
        {
            self.elapsed
        } else {
            self.progress_seed
                .iter()
                .find(|(id, _)| id == &ep.id)
                .map(|(_, p)| p * ep.seconds as f32)
                .unwrap_or(0.)
        };
        (seen / ep.seconds as f32).clamp(0., 1.)
    }

    /// 预置「继续收听」：真壳首启的两条进度。
    pub fn seed_progress(&mut self) {
        if self.progress_seed.is_empty() {
            self.progress_seed = self.continued.clone();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_core::catalog::demo;

    #[test]
    fn bootstrap_seeds_queue_and_subscriptions() {
        let lib = Library::bootstrap(demo());
        assert!(!lib.queue.is_empty());
        assert_eq!(lib.subscribed.len(), lib.catalog.shows.len());
        assert_eq!(lib.progress_seed.len(), 2);
        assert_eq!(lib.radio_tag, "pop");
    }

    #[test]
    fn ratio_reads_current_or_seed() {
        let lib = Library::bootstrap(demo());
        let ep = lib.queue[0].clone();
        assert!(lib.ratio(&ep) >= 0.);
        assert!(lib.ratio(&ep) <= 1.);
    }
}
