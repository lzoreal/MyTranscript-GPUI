//! 节目级设置（真壳 `myt-showprefs`）与节目/单集页共用的小工具。

use super::*;
use crate::data::{Episode, Show};
use crate::store::ShowPref;

impl AppState {
    /// 单集详情页当前展示哪一集：从列表点进来优先预览 id；无预览跟随播放当前集。
    /// 预览 id 存在但查不到时返回 `None`（真壳「找不到这一集。」空态）。
    pub(crate) fn detail_episode(&self) -> Option<Episode> {
        if let Some(id) = self.ui.episode_preview() {
            return self
                .library
                .episodes()
                .iter()
                .find(|e| &e.id == id)
                .cloned();
        }
        self.current_episode().cloned()
    }

    /// 单集详情页对应的节目（先看当前单集，再看路由 slug）。
    pub(crate) fn detail_show(&self) -> Option<Show> {
        if let Some(ep) = self.detail_episode()
            && let Some(s) = self.show_by_slug(&ep.slug)
        {
            return Some(s);
        }
        self.show_by_slug(self.library.show_slug())
    }

    pub(crate) fn episode_by_id(&self, id: &str) -> Option<Episode> {
        self.library.episodes().iter().find(|e| e.id == id).cloned()
    }

    /// 真壳 `isPlayed`：该集进度已到结尾（按秒数容差 1 秒）。
    pub(crate) fn is_played(&self, ep: &Episode) -> bool {
        let near = (ep.seconds as f32 - 1.).max(1.);
        self.rt
            .saved()
            .progress
            .iter()
            .any(|p| p.id == ep.id && p.pos >= near)
    }

    /// 收件箱（真壳 `myt-inbox`）：订阅刷新发现的新单集先落这里。
    pub(crate) fn inbox_items(&self) -> Vec<crate::store::InboxItem> {
        self.rt.saved().inbox.clone()
    }

    pub(crate) fn inbox_add(&mut self, slug: &str, ep: &Episode) {
        let key = format!("{slug}:{}", ep.id);
        if self.rt.saved().inbox.iter().any(|x| x.key == key) {
            return;
        }
        let show_name = self
            .show_by_slug(slug)
            .map(|s| s.name)
            .unwrap_or_else(|| slug.to_string());
        let item = crate::store::InboxItem {
            key,
            show_key: slug.to_string(),
            ep: ep.id.clone(),
            show: show_name,
            title: ep.title.clone(),
            date: ep.date.clone(),
            at: Self::now_ms(),
        };
        self.rt.saved_mut().inbox.insert(0, item);
    }

    pub(crate) fn inbox_remove(&mut self, key: &str) {
        self.rt.saved_mut().inbox.retain(|x| x.key != key);
    }

    pub(crate) fn inbox_clear(&mut self) {
        self.rt.saved_mut().inbox.clear();
    }

    pub(crate) fn toggle_played_id(&mut self, id: &str) {
        let Some(ep) = self.episode_by_id(id) else {
            return;
        };
        let done = self.is_played(&ep);
        if done {
            self.rt.saved_mut().progress.retain(|p| p.id != id);
        } else {
            let pos = (ep.seconds as f32).max(1.);
            if let Some(p) = self.rt.saved_mut().progress.iter_mut().find(|p| p.id == id) {
                p.pos = pos;
            } else {
                self.rt.saved_mut().progress.push(crate::store::PosItem {
                    id: id.to_string(),
                    pos,
                });
            }
        }
    }

    /// 按 slug 找节目（内置目录 + 自建 RSS 订阅）。
    pub(crate) fn show_by_slug(&self, slug: &str) -> Option<Show> {
        self.library
            .catalog()
            .shows
            .iter()
            .find(|s| s.slug == slug)
            .cloned()
            .or_else(|| {
                self.library
                    .custom()
                    .iter()
                    .find(|c| c.slug() == slug)
                    .map(|c| c.as_show())
            })
    }

    pub(crate) fn show_pref(&self, slug: &str) -> ShowPref {
        self.library
            .show_prefs()
            .get(slug)
            .cloned()
            .unwrap_or_default()
            .normalized()
    }

    pub(crate) fn set_show_pref(
        &mut self,
        slug: &str,
        f: impl FnOnce(&mut ShowPref),
        cx: &mut Context<Self>,
    ) {
        let mut pref = self.show_pref(slug);
        f(&mut pref);
        let pref = pref.normalized();
        self.library
            .show_prefs_mut()
            .insert(slug.to_string(), pref.clone());
        // 改的是当前正在播的这档：速度/音效/跳过头尾立刻生效（与真壳 setShowPref 同步）
        if self.current_episode().is_some_and(|ep| ep.slug == slug) {
            if pref.speed > 0.0 {
                *self.prefs.speed_mut() = pref.speed;
                self.rt.audio().set_speed(pref.speed);
            }
            self.rt.audio().set_eq(pref.eq);
            *self.rt.intro_done_mut() = false;
            *self.rt.outro_done_mut() = false;
        }
        self.save();
        cx.notify();
    }

    /// `play_current` 进入某档节目时套用其节目级设置（速度 / 跳过开头）。
    pub(crate) fn apply_show_start_prefs(&mut self, ep: &Episode) {
        let pref = self.show_pref(&ep.slug);
        *self.rt.intro_done_mut() = false;
        *self.rt.outro_done_mut() = false;
        if pref.speed > 0.0 {
            *self.prefs.speed_mut() = pref.speed;
        }
        self.rt.audio().set_speed(self.prefs.speed());
        // 每节目音效预设：进入本节目时套用
        self.rt.audio().set_eq(pref.eq);
        if pref.skip_intro > 0 && self.library.elapsed() <= 0.2 {
            let at = pref.skip_intro as f32;
            *self.library.elapsed_mut() = at;
            *self.rt.intro_done_mut() = true;
        }
    }

    /// 播放 tick 里执行节目级「跳过开头 / 跳过结尾」规则（对应真壳 `applySkipRules`）。
    pub(crate) fn poll_show_skip(&mut self) -> bool {
        if !self.library.playing() || self.library.live() {
            return false;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return false;
        };
        let pref = self.show_pref(&ep.slug);
        if pref.skip_intro == 0 && pref.skip_outro == 0 {
            return false;
        }
        let pos = self.library.elapsed();
        let dur = if ep.seconds > 0 {
            ep.seconds as f32
        } else {
            self.rt
                .audio()
                .shared
                .len_ms
                .load(std::sync::atomic::Ordering::Relaxed) as f32
                / 1000.
        };
        let mut dirty = false;
        if pref.skip_intro > 0 && !self.rt.intro_done() && pos > 0.2 && pos < pref.skip_intro as f32
        {
            self.set_elapsed(pref.skip_intro as f32);
            *self.rt.intro_done_mut() = true;
            dirty = true;
        }
        if pref.skip_outro > 0
            && dur > pref.skip_outro as f32 + 1.0
            && !self.rt.outro_done()
            && dur - pos <= pref.skip_outro as f32
        {
            *self.rt.outro_done_mut() = true;
            self.next_episode();
            dirty = true;
        }
        dirty
    }
}

/// 真壳 `hostOf`：去掉协议、www. 和路径，只留宿主名。
pub(crate) fn show_host(feed: &str) -> String {
    let s = feed.trim();
    let s = s.split("://").nth(1).unwrap_or(s);
    let host = s.split(['/', '?', '#']).next().unwrap_or("");
    host.trim_start_matches("www.").to_string()
}

/// 真壳 `absoluteFeed`：内置节目 feed 是相对路径，拼站点地址；自定义订阅本身是绝对 URL。
pub(crate) fn show_absolute_feed(feed: &str) -> String {
    let f = feed.trim();
    if f.starts_with("http://") || f.starts_with("https://") {
        f.to_string()
    } else {
        format!("{}{}", data::SITE, f.trim_start_matches('/'))
    }
}

/// 真壳 `formatDate`：`2026-11-15` → `2026/11/15`。
pub(crate) fn show_date(raw: &str) -> String {
    raw.replace('-', "/")
}

/// 单集行/详情页的日期：由 `stamp` 输出 `YYYY/MM/DD`（真壳 `formatDate`）。
pub(crate) fn episode_date(ep: &Episode) -> String {
    let (y, m, d) = ep.stamp;
    if y > 0 && m > 0 && d > 0 {
        format!("{y:04}/{m:02}/{d:02}")
    } else {
        show_date(&ep.date)
    }
}

/// 单集行/页头用的时长：与目录 `duration` 原始字符串一致（`00:42:28`）。
pub(crate) fn show_time(secs: u32) -> String {
    clock_short(secs as f32)
}
