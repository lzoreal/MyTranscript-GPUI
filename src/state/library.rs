//! 状态分层的第二块：**内容库**（可落盘的数据 + 播放位置）。
//!
//! 这里是「业务事实」：目录、队列、订阅、收藏、书签、笔记、播放列表、收听流水。
//! 不包含浮层/焦点/窗口几何（那是 `ui`），也不包含音频线程（那是 `runtime`）。
//!
//! 可以在没有窗口的测试里直接构造：`Library::bootstrap(catalog)`。

use std::collections::{HashMap, HashSet};

use crate::data::{Catalog, CustomShow, Episode};
use crate::store::{Bookmark, PlaylistSaved, ShowGroup, SmartRule, Study};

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
    catalog: Catalog,
    episodes: Vec<Episode>,
    queue: Vec<Episode>,
    current: usize,
    playing: bool,
    elapsed: f32,

    // —— 订阅与收藏 ——
    favorites: HashSet<String>,
    bookmarks: Vec<Bookmark>,
    subscribed: HashSet<String>,
    downloaded: HashSet<String>,
    /// `media/` 实际落盘的文件（每次下载完成 / 删除 / 点刷新时重扫）
    dl_files: Vec<DlFile>,
    videos: Vec<crate::store::VideoItem>,
    video_i: usize,
    local_files: Vec<(String, u64)>,

    // —— 节目页 ——
    show_slug: String,
    show_tab: u8,
    show_all: bool,
    show_desc: bool,
    /// 节目级偏好（真壳 `myt-showprefs`），key = 节目 slug
    show_prefs: HashMap<String, crate::store::ShowPref>,
    /// 手动修正的广告区间（按单集 id）：`AdEdit{ added, hidden }`
    ad_edits: HashMap<String, crate::store::AdEdit>,
    /// 阅读页说话人自定义改名：`"<epId>:<speakerId>"` → 显示名
    speaker_names: HashMap<String, String>,

    // —— 电台 ——
    radio_rows: Vec<crate::feed::Station>,
    radio_key: String,
    radio_q: String,
    radio_tag: String,
    radio_favs: Vec<crate::feed::Station>,
    my_stations: Vec<crate::feed::Station>,

    // —— 学习 / 笔记 / 摘录 ——
    intensive: HashMap<String, Vec<bool>>,
    intensive_collapsed: bool,
    intensive_note: String,
    notes: Vec<NoteItem>,
    /// 摘录本（真壳 distill 插件；落 `state.json` 的 `excerpts`）
    excerpts: Vec<crate::store::Excerpt>,
    /// 片段收藏（真壳 soundbite 插件；落 `state.json` 的 `bites`）
    bites: Vec<crate::store::Bite>,
    cue_favs: Vec<crate::store::CueFav>,
    /// 生词本 + 三态（真壳 study 插件的 vocab/status；规则在 mt_core::study）
    study: Study,
    /// 学习缓存 + 问答线程（落 `study-cache.json`，不占 `state.json`）。
    study_store: mt_core::study_store::StudyStore,

    // —— 播放进度与统计 ——
    progress_seed: Vec<(String, f32)>,
    continued: Vec<(String, f32)>,
    custom: Vec<CustomShow>,
    listen_log: Vec<crate::store::ListenEntry>,
    echo_year: u32,

    // —— 播放列表 ——
    playlists: Vec<PlaylistSaved>,
    /// 智能规则列表（自动队列 / 自动续播）
    rules: Vec<SmartRule>,
    /// 播客库节目分组
    show_groups: Vec<ShowGroup>,
    /// 当前选中的分组筛选（None = 全部）
    group_filter: Option<u32>,

    // —— 其它 ——
    indexed: HashSet<String>,
    live: bool,
    live_name: String,
    live_url: String,
    inbox_read: bool,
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
            show_prefs: HashMap::new(),
            ad_edits: HashMap::new(),
            speaker_names: HashMap::new(),
            radio_rows: Vec::new(),
            radio_key: String::new(),
            radio_q: String::new(),
            radio_tag: "pop".into(),
            radio_favs: Vec::new(),
            my_stations: Vec::new(),
            intensive: HashMap::new(),
            intensive_collapsed: true,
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
            rules: Vec::new(),
            show_groups: Vec::new(),
            group_filter: None,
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

// ---------------------------------------------------------------------------
// 访问器：字段私有，读写一律走方法（getter / `_mut`），外部模块不能绕过方法直接动状态。
// ---------------------------------------------------------------------------
impl Library {
    pub fn catalog(&self) -> &Catalog {
        &self.catalog
    }
    pub fn catalog_mut(&mut self) -> &mut Catalog {
        &mut self.catalog
    }
    pub fn episodes(&self) -> &Vec<Episode> {
        &self.episodes
    }
    pub fn episodes_mut(&mut self) -> &mut Vec<Episode> {
        &mut self.episodes
    }
    pub fn queue(&self) -> &Vec<Episode> {
        &self.queue
    }
    pub fn queue_mut(&mut self) -> &mut Vec<Episode> {
        &mut self.queue
    }
    pub fn current(&self) -> usize {
        self.current
    }
    pub fn current_mut(&mut self) -> &mut usize {
        &mut self.current
    }
    pub fn playing(&self) -> bool {
        self.playing
    }
    pub fn playing_mut(&mut self) -> &mut bool {
        &mut self.playing
    }
    pub fn elapsed(&self) -> f32 {
        self.elapsed
    }
    pub fn elapsed_mut(&mut self) -> &mut f32 {
        &mut self.elapsed
    }
    pub fn favorites(&self) -> &HashSet<String> {
        &self.favorites
    }
    pub fn favorites_mut(&mut self) -> &mut HashSet<String> {
        &mut self.favorites
    }
    pub fn bookmarks(&self) -> &Vec<Bookmark> {
        &self.bookmarks
    }
    pub fn bookmarks_mut(&mut self) -> &mut Vec<Bookmark> {
        &mut self.bookmarks
    }
    pub fn subscribed(&self) -> &HashSet<String> {
        &self.subscribed
    }
    pub fn subscribed_mut(&mut self) -> &mut HashSet<String> {
        &mut self.subscribed
    }
    pub fn downloaded(&self) -> &HashSet<String> {
        &self.downloaded
    }
    pub fn downloaded_mut(&mut self) -> &mut HashSet<String> {
        &mut self.downloaded
    }
    pub fn dl_files(&self) -> &Vec<DlFile> {
        &self.dl_files
    }
    pub fn dl_files_mut(&mut self) -> &mut Vec<DlFile> {
        &mut self.dl_files
    }
    pub fn videos(&self) -> &Vec<crate::store::VideoItem> {
        &self.videos
    }
    pub fn videos_mut(&mut self) -> &mut Vec<crate::store::VideoItem> {
        &mut self.videos
    }
    pub fn video_i(&self) -> usize {
        self.video_i
    }
    pub fn video_i_mut(&mut self) -> &mut usize {
        &mut self.video_i
    }
    pub fn local_files(&self) -> &Vec<(String, u64)> {
        &self.local_files
    }
    pub fn local_files_mut(&mut self) -> &mut Vec<(String, u64)> {
        &mut self.local_files
    }
    pub fn show_slug(&self) -> &String {
        &self.show_slug
    }
    pub fn show_slug_mut(&mut self) -> &mut String {
        &mut self.show_slug
    }
    pub fn show_tab(&self) -> u8 {
        self.show_tab
    }
    pub fn show_tab_mut(&mut self) -> &mut u8 {
        &mut self.show_tab
    }
    pub fn show_all(&self) -> bool {
        self.show_all
    }
    pub fn show_all_mut(&mut self) -> &mut bool {
        &mut self.show_all
    }
    pub fn show_desc(&self) -> bool {
        self.show_desc
    }
    pub fn show_desc_mut(&mut self) -> &mut bool {
        &mut self.show_desc
    }
    pub fn show_prefs(&self) -> &HashMap<String, crate::store::ShowPref> {
        &self.show_prefs
    }
    pub fn ad_edits(&self) -> &HashMap<String, crate::store::AdEdit> {
        &self.ad_edits
    }
    pub fn ad_edits_mut(&mut self) -> &mut HashMap<String, crate::store::AdEdit> {
        &mut self.ad_edits
    }
    pub fn speaker_names(&self) -> &HashMap<String, String> {
        &self.speaker_names
    }
    pub fn speaker_names_mut(&mut self) -> &mut HashMap<String, String> {
        &mut self.speaker_names
    }
    pub fn show_prefs_mut(&mut self) -> &mut HashMap<String, crate::store::ShowPref> {
        &mut self.show_prefs
    }
    pub fn radio_rows(&self) -> &Vec<crate::feed::Station> {
        &self.radio_rows
    }
    pub fn radio_rows_mut(&mut self) -> &mut Vec<crate::feed::Station> {
        &mut self.radio_rows
    }
    pub fn radio_key(&self) -> &String {
        &self.radio_key
    }
    pub fn radio_key_mut(&mut self) -> &mut String {
        &mut self.radio_key
    }
    pub fn radio_q(&self) -> &String {
        &self.radio_q
    }
    pub fn radio_q_mut(&mut self) -> &mut String {
        &mut self.radio_q
    }
    pub fn radio_tag(&self) -> &String {
        &self.radio_tag
    }
    pub fn radio_tag_mut(&mut self) -> &mut String {
        &mut self.radio_tag
    }
    pub fn radio_favs(&self) -> &Vec<crate::feed::Station> {
        &self.radio_favs
    }
    pub fn radio_favs_mut(&mut self) -> &mut Vec<crate::feed::Station> {
        &mut self.radio_favs
    }
    pub fn my_stations(&self) -> &Vec<crate::feed::Station> {
        &self.my_stations
    }
    pub fn my_stations_mut(&mut self) -> &mut Vec<crate::feed::Station> {
        &mut self.my_stations
    }
    pub fn intensive(&self) -> &HashMap<String, Vec<bool>> {
        &self.intensive
    }
    pub fn intensive_mut(&mut self) -> &mut HashMap<String, Vec<bool>> {
        &mut self.intensive
    }
    pub fn intensive_collapsed(&self) -> bool {
        self.intensive_collapsed
    }
    pub fn intensive_collapsed_mut(&mut self) -> &mut bool {
        &mut self.intensive_collapsed
    }
    pub fn intensive_note(&self) -> &String {
        &self.intensive_note
    }
    pub fn intensive_note_mut(&mut self) -> &mut String {
        &mut self.intensive_note
    }
    pub fn notes(&self) -> &Vec<NoteItem> {
        &self.notes
    }
    pub fn notes_mut(&mut self) -> &mut Vec<NoteItem> {
        &mut self.notes
    }
    pub fn excerpts(&self) -> &Vec<crate::store::Excerpt> {
        &self.excerpts
    }
    pub fn excerpts_mut(&mut self) -> &mut Vec<crate::store::Excerpt> {
        &mut self.excerpts
    }
    pub fn bites(&self) -> &Vec<crate::store::Bite> {
        &self.bites
    }
    pub fn bites_mut(&mut self) -> &mut Vec<crate::store::Bite> {
        &mut self.bites
    }
    pub fn cue_favs(&self) -> &Vec<crate::store::CueFav> {
        &self.cue_favs
    }
    pub fn cue_favs_mut(&mut self) -> &mut Vec<crate::store::CueFav> {
        &mut self.cue_favs
    }
    pub fn study(&self) -> &Study {
        &self.study
    }
    pub fn study_mut(&mut self) -> &mut Study {
        &mut self.study
    }
    pub fn study_store(&self) -> &mt_core::study_store::StudyStore {
        &self.study_store
    }
    pub fn study_store_mut(&mut self) -> &mut mt_core::study_store::StudyStore {
        &mut self.study_store
    }
    pub fn progress_seed(&self) -> &Vec<(String, f32)> {
        &self.progress_seed
    }
    pub fn progress_seed_mut(&mut self) -> &mut Vec<(String, f32)> {
        &mut self.progress_seed
    }
    pub fn continued(&self) -> &Vec<(String, f32)> {
        &self.continued
    }
    pub fn continued_mut(&mut self) -> &mut Vec<(String, f32)> {
        &mut self.continued
    }
    pub fn custom(&self) -> &Vec<CustomShow> {
        &self.custom
    }
    pub fn custom_mut(&mut self) -> &mut Vec<CustomShow> {
        &mut self.custom
    }
    pub fn listen_log(&self) -> &Vec<crate::store::ListenEntry> {
        &self.listen_log
    }
    pub fn listen_log_mut(&mut self) -> &mut Vec<crate::store::ListenEntry> {
        &mut self.listen_log
    }
    pub fn echo_year(&self) -> u32 {
        self.echo_year
    }
    pub fn echo_year_mut(&mut self) -> &mut u32 {
        &mut self.echo_year
    }
    pub fn playlists(&self) -> &Vec<PlaylistSaved> {
        &self.playlists
    }
    pub fn playlists_mut(&mut self) -> &mut Vec<PlaylistSaved> {
        &mut self.playlists
    }
    pub fn rules(&self) -> &Vec<SmartRule> {
        &self.rules
    }
    pub fn rules_mut(&mut self) -> &mut Vec<SmartRule> {
        &mut self.rules
    }
    pub fn show_groups(&self) -> &Vec<ShowGroup> {
        &self.show_groups
    }
    pub fn show_groups_mut(&mut self) -> &mut Vec<ShowGroup> {
        &mut self.show_groups
    }
    pub fn group_filter(&self) -> Option<u32> {
        self.group_filter
    }
    pub fn group_filter_mut(&mut self) -> &mut Option<u32> {
        &mut self.group_filter
    }
    pub fn indexed(&self) -> &HashSet<String> {
        &self.indexed
    }
    pub fn indexed_mut(&mut self) -> &mut HashSet<String> {
        &mut self.indexed
    }
    pub fn live(&self) -> bool {
        self.live
    }
    pub fn live_mut(&mut self) -> &mut bool {
        &mut self.live
    }
    pub fn live_name(&self) -> &String {
        &self.live_name
    }
    pub fn live_name_mut(&mut self) -> &mut String {
        &mut self.live_name
    }
    pub fn live_url(&self) -> &String {
        &self.live_url
    }
    pub fn live_url_mut(&mut self) -> &mut String {
        &mut self.live_url
    }
    pub fn inbox_read(&self) -> bool {
        self.inbox_read
    }
    pub fn inbox_read_mut(&mut self) -> &mut bool {
        &mut self.inbox_read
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
