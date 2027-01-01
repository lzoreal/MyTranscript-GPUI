use crate::app::*;
use crate::data::Episode;
use gpui::Context;
impl AppState {
    pub fn toggle_fav(&mut self, id: &str) {
        if !self.library.favorites_mut().remove(id) {
            self.library.favorites_mut().insert(id.to_string());
        }
    }

    /// 当前句的书签秒数（真壳 `round(cue.start + offset)`），没有文字稿就退到播放位置。
    pub(crate) fn bookmark_secs(&self) -> u32 {
        let t = self
            .rt
            .doc()
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed() as f64)
            })
            .map(|c| c.t as f32)
            .unwrap_or(self.library.elapsed());
        t.round().max(0.) as u32
    }

    /// 真壳 `syncBookmarkBtn`：同一集里 ±2 秒内已有书签就算「已收藏」。
    pub fn bookmark_on(&self) -> bool {
        let (Some(ep), Some(_)) = (self.current_episode(), self.rt.doc().as_ref()) else {
            return false;
        };
        let t = self.bookmark_secs() as i64;
        self.library
            .bookmarks()
            .iter()
            .any(|b| b.key == ep.slug && b.ep == ep.id && (b.t as i64 - t).abs() <= 2)
    }

    /// 真壳 `toggleBookmarkCue`：有就删、没有就把当前句 `unshift` 到最前。
    pub fn toggle_bookmark_cue(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先播放一集。", cx);
            return;
        };
        let Some(cue) = self
            .rt
            .doc()
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed() as f64)
            })
            .or_else(|| self.rt.doc().as_ref().and_then(|d| d.cues.first()))
        else {
            self.toast("当前没有可收藏的句子。", cx);
            return;
        };
        let t = self.bookmark_secs();
        let id = format!("{}|{}|{}", ep.slug, ep.id, t);
        if self.library.bookmarks().iter().any(|b| b.id == id) {
            self.library.bookmarks_mut().retain(|b| b.id != id);
            self.toast("已移除书签。", cx);
        } else {
            self.library.bookmarks_mut().insert(
                0,
                crate::store::Bookmark {
                    id,
                    key: ep.slug.clone(),
                    ep: ep.id.clone(),
                    show: ep.show.clone(),
                    title: ep.title.clone(),
                    t,
                    en: cue.en.clone(),
                    zh: cue.zh.clone().unwrap_or_default(),
                    at: std::time::SystemTime::now()
                        .duration_since(std::time::UNIX_EPOCH)
                        .map(|d| d.as_millis() as u64)
                        .unwrap_or(0),
                },
            );
            self.toast("已收藏当前句。", cx);
        }
    }

    /// 书签行点回：选中那集、从书签秒数接着放，并落到阅读页（真壳 `data-resume` +
    /// `resumeEp/resumeAt` → `loadedmetadata` 里 `audio.currentTime = t`）。
    pub fn jump_to_bookmark(&mut self, slug: &str, ep_id: &str, secs: f32) -> bool {
        let Some(ep) = self
            .library
            .episodes()
            .iter()
            .find(|e| e.id == ep_id)
            .cloned()
            .or_else(|| self.library.queue().iter().find(|e| e.id == ep_id).cloned())
        else {
            return false;
        };
        if !slug.is_empty() {
            *self.library.show_slug_mut() = slug.to_string();
        }
        // `current` 是队列下标：交给 start_episode_at 先入队/找队列位再起播，
        // 位置在起播前设好，play_current 会按 elapsed 补一次 seek。
        self.start_episode_at(&ep, secs);
        *self.ui.page_mut() = Page::Reader;
        true
    }

    /// 章节：优先认真实章节（Podcasting 2.0 / Podlove；没有就显示空态，不拿文字稿均分伪造）。
    /// 真实章节缺失时，回退到「AI 按文字稿生成」并缓存在 `study_store.cache["ch:<ep>"]`。
    /// 节目源/远程 JSON 提供的官方章节（不含 AI）。
    pub(crate) fn feed_chapter_list(&self) -> Vec<crate::data::Chapter> {
        if self.rt.no_chapters() || !self.module_on("chapters") {
            return Vec::new();
        }
        let Some(e) = self.current_episode() else {
            return Vec::new();
        };
        if !e.chapters.is_empty() {
            return e.chapters.clone();
        }
        if !e.chapters_url.is_empty()
            && let Some((u, v)) = self.rt.remote_chapters().get(&e.id)
            && u == &e.chapters_url
        {
            return v.clone();
        }
        Vec::new()
    }

    /// 节目源/远程 JSON 提供的官方章节（不含 AI）。
    pub(crate) fn feed_chapters(&self) -> Vec<(f32, String)> {
        self.feed_chapter_list()
            .into_iter()
            .map(|c| (c.start, c.title))
            .collect()
    }

    /// 章节 + 封面图（官方章节的 `img` 字段；AI 章节没有图）。供章节面板画缩略图。
    pub fn chapters_with_img(&self) -> Vec<(f32, String, Option<String>)> {
        if self.rt.no_chapters() || !self.module_on("chapters") {
            return Vec::new();
        }
        let official = self.feed_chapter_list();
        if !official.is_empty() {
            return official
                .into_iter()
                .map(|c| (c.start, c.title, c.img))
                .collect();
        }
        self.ai_chapters_timed()
            .unwrap_or_default()
            .into_iter()
            .map(|(s, t)| (s, t, None))
            .collect()
    }

    /// AI 生成且已缓存的章节（把 cue 下标换算成时间轴）。
    pub fn ai_chapters_timed(&self) -> Option<Vec<(f32, String)>> {
        let chs = self.study_cached_chapters()?;
        let doc = self.rt.doc().as_ref()?;
        let times: Vec<f32> = doc.cues.iter().map(|c| c.t as f32).collect();
        let list = mt_core::ai_extra::chapters_to_times(&chs, &times);
        if list.is_empty() { None } else { Some(list) }
    }

    /// 当前章节列表是否来自 AI（没有官方章节、但已有 AI 缓存）。
    pub(crate) fn chapters_is_ai(&self) -> bool {
        self.module_on("chapters")
            && !self.rt.no_chapters()
            && self.feed_chapters().is_empty()
            && self.ai_chapters_timed().is_some()
    }

    pub fn chapters(&self) -> Vec<(f32, String)> {
        if self.rt.no_chapters() || !self.module_on("chapters") {
            return Vec::new();
        }
        let official = self.feed_chapters();
        if !official.is_empty() {
            return official;
        }
        self.ai_chapters_timed().unwrap_or_default()
    }
    pub fn ratio(&self, ep: &Episode) -> f32 {
        if let Some((_, v)) = self.library.continued().iter().find(|(id, _)| *id == ep.id) {
            if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
                let d = ep.seconds.max(1) as f32;
                return (self.library.elapsed() / d).max(*v);
            }
            return *v;
        }
        if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
            let d = ep.seconds.max(1) as f32;
            return (self.library.elapsed() / d).clamp(0., 1.);
        }
        0.
    }
}
