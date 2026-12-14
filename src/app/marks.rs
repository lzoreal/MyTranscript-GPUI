use crate::app::*;
use crate::data::Episode;
use gpui::Context;
impl AppState {
    pub fn toggle_fav(&mut self, id: &str) {
        if !self.library.favorites.remove(id) {
            self.library.favorites.insert(id.to_string());
        }
    }

    /// 当前句的书签秒数（真壳 `round(cue.start + offset)`），没有文字稿就退到播放位置。
    pub(crate) fn bookmark_secs(&self) -> u32 {
        let t = self
            .rt
            .doc
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed as f64)
            })
            .map(|c| c.t as f32)
            .unwrap_or(self.library.elapsed);
        t.round().max(0.) as u32
    }
    pub(crate) fn bookmark_id(&self) -> Option<String> {
        let ep = self.current_episode()?;
        Some(format!("{}|{}|{}", ep.slug, ep.id, self.bookmark_secs()))
    }

    /// 真壳 `syncBookmarkBtn`：同一集里 ±2 秒内已有书签就算「已收藏」。
    pub fn bookmark_on(&self) -> bool {
        let (Some(ep), Some(_)) = (self.current_episode(), self.rt.doc.as_ref()) else {
            return false;
        };
        let t = self.bookmark_secs() as i64;
        self.library
            .bookmarks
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
            .doc
            .as_ref()
            .and_then(|d| {
                d.cues
                    .iter()
                    .rev()
                    .find(|c| c.t <= self.library.elapsed as f64)
            })
            .or_else(|| self.rt.doc.as_ref().and_then(|d| d.cues.first()))
        else {
            self.toast("当前没有可收藏的句子。", cx);
            return;
        };
        let t = self.bookmark_secs();
        let id = format!("{}|{}|{}", ep.slug, ep.id, t);
        if self.library.bookmarks.iter().any(|b| b.id == id) {
            self.library.bookmarks.retain(|b| b.id != id);
            self.toast("已移除书签。", cx);
        } else {
            self.library.bookmarks.insert(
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
        let at = self
            .library
            .episodes
            .iter()
            .position(|e| e.id == ep_id)
            .or_else(|| {
                self.library
                    .queue
                    .iter()
                    .position(|e| e.id == ep_id)
                    .map(|i| {
                        if let Some(e) = self.library.queue.get(i).cloned() {
                            if !self.library.episodes.iter().any(|x| x.id == e.id) {
                                self.library.episodes.push(e);
                            }
                            self.library.episodes.len() - 1
                        } else {
                            0
                        }
                    })
            });
        let Some(index) = at else { return false };
        self.library.current = index;
        if !slug.is_empty() {
            self.library.show_slug = slug.to_string();
        }
        self.play_current();
        self.set_elapsed(secs);
        self.rt.audio.seek((secs as u64) * 1000);
        self.library.playing = true;
        self.ui.page = Page::Reader;
        true
    }
    /// 章节：有文字稿就从句子时间轴上均分六段，标签取该段第一句的前半句；
    /// 没有文字稿就按总时长均分，标签写「第 N 段」。不再用写死的假章节。
    pub fn chapters(&self) -> Vec<(f32, String)> {
        if self.rt.no_chapters {
            return Vec::new();
        }
        let cues = self.cues();
        let duration = self.current_episode().map(|e| e.seconds).unwrap_or(2400) as f32;
        if cues.len() >= 6 {
            let step = cues.len() / 6;
            let mut out = Vec::new();
            let mut i = 0;
            while i < cues.len() && out.len() < 6 {
                // 段首那句可能只是「Yeah.」，往后挑一句像话的当标签
                let pick = cues[i..(i + step).min(cues.len())]
                    .iter()
                    .find(|c| c.en.chars().count() >= 18)
                    .unwrap_or(&cues[i]);
                let en = pick.en.lines().next().unwrap_or("").trim();
                let mut label = String::new();
                for word in en.split_whitespace() {
                    if label.chars().count() + word.chars().count() > 32 {
                        break;
                    }
                    if !label.is_empty() {
                        label.push(' ');
                    }
                    label.push_str(word);
                }
                if label.is_empty() {
                    label = en.chars().take(12).collect();
                }
                label.push('…');
                if label.is_empty() {
                    label = format!("第 {} 段", out.len() + 1);
                }
                out.push((pick.t as f32, label));
                i += step;
            }
            return out;
        }
        (0..6)
            .map(|i| (duration * i as f32 / 6., format!("第 {} 段", i + 1)))
            .collect()
    }
    pub fn ratio(&self, ep: &Episode) -> f32 {
        if let Some((_, v)) = self.library.continued.iter().find(|(id, _)| *id == ep.id) {
            if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
                let d = ep.seconds.max(1) as f32;
                return (self.library.elapsed / d).max(*v);
            }
            return *v;
        }
        if self.current_episode().map(|e| e.id.as_str()) == Some(ep.id.as_str()) {
            let d = ep.seconds.max(1) as f32;
            return (self.library.elapsed / d).clamp(0., 1.);
        }
        0.
    }
}
