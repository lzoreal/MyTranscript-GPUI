//! 订阅自动化（真壳 `pane-auto` / `myt-auto`）：定时与手动刷新、新集自动下载、
//! 播完删除、队列外清理、收藏保护、离线容量上限、新集通知。
//!
//! 刷新复用 `feed_ops` 的串行拉取队列：把所有已订阅 RSS 的 feed 排进 `pending_feeds`，
//! `AppEvent::Feed` 回来时对比旧单集算出新集；队列排空后收尾清理与汇总。

use crate::app::*;
use crate::data::CustomShow;
use std::time::{SystemTime, UNIX_EPOCH};

impl AppState {
    pub fn now_ms() -> u64 {
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0)
    }

    /// 「立即刷新」/ 定时刷新：把所有已订阅的自定义 RSS 重新拉一遍。
    pub fn refresh_subscriptions_now(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::Feed) || !self.rt.pending_feeds().is_empty() {
            self.toast("正在刷新订阅…", cx);
            return;
        }
        let urls: Vec<String> = self
            .library
            .custom()
            .iter()
            .filter(|c| self.library.subscribed().contains(&c.slug()))
            .map(|c| c.feed.clone())
            .filter(|u| u.starts_with("http"))
            .collect();
        *self.prefs.last_refresh_at_mut() = Self::now_ms();
        *self.rt.refreshing_subs_mut() = true;
        *self.rt.refresh_new_mut() = 0;
        *self.rt.refresh_notify_new_mut() = 0;
        self.save();
        if urls.is_empty() {
            self.maybe_finish_refresh(cx);
            return;
        }
        for u in urls {
            if !self.rt.pending_feeds().iter().any(|x| x == &u) {
                self.rt.pending_feeds_mut().push(u);
            }
        }
        cx.notify();
        self.pump_feed_queue(cx);
    }

    /// 一条订阅源刷新回来：统计新集，按「每档最多下载」入自动下载队列。
    /// 新集判定用音频地址（没有则标题）——`slug#index` 会随条目增删整体位移，不能当身份。
    pub fn on_feed_refreshed(&mut self, old_keys: &[String], show: &CustomShow) {
        if !self.rt.refreshing_subs() {
            return;
        }
        let key_of = |e: &crate::data::Episode| {
            if e.audio_url.is_empty() {
                e.title.clone()
            } else {
                e.audio_url.clone()
            }
        };
        let mut fresh: Vec<String> = show
            .episodes()
            .into_iter()
            .filter(|e| !old_keys.iter().any(|k| k == &key_of(e)))
            .map(|e| e.id)
            .collect();
        if fresh.is_empty() {
            return;
        }
        *self.rt.refresh_new_mut() += fresh.len();
        // 新单集先进收件箱（真壳 `addInboxItem`），由用户决定入队 / 收藏 / 标记已听 / 忽略。
        {
            let slug = show.slug();
            let eps = show.episodes();
            for id in fresh.iter() {
                if let Some(ep) = eps.iter().find(|e| &e.id == id) {
                    self.inbox_add(&slug, ep);
                }
            }
        }
        let pref = self.show_pref(&show.slug());
        if pref.notify {
            *self.rt.refresh_notify_new_mut() += fresh.len();
        }
        if self.prefs.auto_download() && pref.auto_download {
            // 最新几集：items 以日期倒序排好，缺失时按原始顺序兜底
            let n = self.prefs.auto_download_count() as usize;
            fresh.truncate(n.max(1));
            for id in fresh {
                if !self.library.downloaded().contains(&id)
                    && !self.rt.auto_dl_queue().contains(&id)
                {
                    self.rt.auto_dl_queue_mut().push(id);
                }
            }
        }
    }

    /// 队列排空后结束一轮刷新：通知、清理、开始自动下载。
    pub fn maybe_finish_refresh(&mut self, cx: &mut Context<Self>) {
        if !self.rt.refreshing_subs() {
            return;
        }
        if self.busy(crate::events::Task::Feed) || !self.rt.pending_feeds().is_empty() {
            return;
        }
        *self.rt.refreshing_subs_mut() = false;
        let new = self.rt.refresh_new();
        if new > 0 {
            *self.library.inbox_read_mut() = false;
            if self.prefs.auto_notify() && self.rt.refresh_notify_new() > 0 {
                self.toast(format!("刷新完成：发现 {new} 集新单集"), cx);
                crate::log_info!("subs", "刷新发现新单集 {new}");
            }
        } else {
            self.toast("刷新完成：没有新单集", cx);
        }
        self.cleanup_offline(cx);
        self.save();
        self.pump_auto_download(cx);
        cx.notify();
    }

    /// 自动下载队列：一次只跑一集（下载通道是单飞），完成事件里继续下一集。
    pub fn pump_auto_download(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::Download) {
            return;
        }
        loop {
            if self.rt.auto_dl_queue().is_empty() {
                return;
            }
            let id = self.rt.auto_dl_queue_mut().remove(0);
            if self.library.downloaded().contains(&id) {
                continue;
            }
            let ep = self.library.episodes().iter().find(|e| e.id == id).cloned();
            let Some(ep) = ep else { continue };
            if ep.audio_url.is_empty() {
                continue;
            }
            self.ep_download(&id, cx);
            return;
        }
    }

    /// 请求离线清理：先重扫 `media/`，等最新扫描结果回填 `dl_files` 后再按真实文件执行。
    /// 扫描线程起不来时退回现有列表立即清理，避免挂起标记一直悬着。
    pub fn cleanup_offline(&mut self, cx: &mut Context<Self>) {
        *self.rt.media_cleanup_pending_mut() = true;
        if !self.refresh_media() {
            *self.rt.media_cleanup_pending_mut() = false;
            crate::log_warn!("subs", "离线清理前重扫启动失败，按现有列表清理");
            self.cleanup_offline_now();
        }
        let _ = cx;
    }

    /// 在最新 `dl_files` 上执行自动清理：队列外离线 / 收藏保护 / 容量上限（都不动正在播放的单集）。
    pub(crate) fn cleanup_offline_now(&mut self) {
        let playing = self.current_episode().map(|e| e.id.clone());
        let queue_ids: Vec<String> = self.library.queue().iter().map(|e| e.id.clone()).collect();
        let fav_ids: Vec<String> = self.library.favorites().iter().cloned().collect();
        let keep = |id: &str,
                    playing: &Option<String>,
                    queue: &[String],
                    favs: &[String],
                    keep_played: bool,
                    keep_fav: bool| {
            if playing.as_deref() == Some(id) {
                return true;
            }
            if keep_played && queue.iter().any(|q| q == id) {
                return true;
            }
            if keep_fav && favs.iter().any(|f| f == id) {
                return true;
            }
            false
        };
        let mut victims: Vec<String> = Vec::new();
        if self.prefs.auto_delete_not_in_queue() {
            for id in self.library.downloaded().iter() {
                if !keep(
                    id,
                    &playing,
                    &queue_ids,
                    &fav_ids,
                    false,
                    self.prefs.auto_keep_favorites(),
                ) {
                    victims.push(id.clone());
                }
            }
        }
        let cap_mb = self.prefs.auto_cap_mb();
        if cap_mb > 0 {
            let cap = cap_mb as u64 * 1024 * 1024;
            let mut files: Vec<(String, u64, std::time::SystemTime)> = self
                .library
                .dl_files()
                .iter()
                .filter(|f| !victims.contains(&f.id))
                .map(|f| {
                    let sz = std::fs::metadata(&f.path).map(|m| m.len()).unwrap_or(0);
                    let mt = std::fs::metadata(&f.path)
                        .and_then(|m| m.modified())
                        .unwrap_or(UNIX_EPOCH);
                    (f.id.clone(), sz, mt)
                })
                .collect();
            let mut total: u64 = files.iter().map(|(_, s, _)| *s).sum();
            if total > cap {
                // 最旧的先清（除非正在播 / 在队列 / 收藏受保护）
                files.sort_by_key(|(_, _, mt)| *mt);
                for (id, sz, _) in files {
                    if total <= cap {
                        break;
                    }
                    if keep(
                        &id,
                        &playing,
                        &queue_ids,
                        &fav_ids,
                        true,
                        self.prefs.auto_keep_favorites(),
                    ) {
                        continue;
                    }
                    victims.push(id);
                    total = total.saturating_sub(sz);
                }
            }
        }
        if victims.is_empty() {
            return;
        }
        for id in &victims {
            self.remove_download_file(id);
        }
        self.refresh_media();
        self.save();
        crate::log_info!("subs", "自动清理 {} 个离线文件", victims.len());
    }

    /// 播完删除离线：单集自然播完（切下一集/回到开头前）调用。
    pub fn auto_delete_played(&mut self, id: &str) {
        if !self.prefs.auto_delete_played() {
            return;
        }
        if self.library.favorites().iter().any(|f| f == id) {
            return;
        }
        if self.library.downloaded().contains(id) {
            self.remove_download_file(id);
            self.refresh_media();
            self.save();
            crate::log_info!("subs", "播完删除离线 {id}");
        }
    }

    /// 只删文件与标记，不弹逐条 toast（自动清理用，避免刷屏）。
    pub(crate) fn remove_download_file(&mut self, id: &str) {
        self.purge_download_artifacts(id);
    }

    /// 定时刷新：tick 里按 `auto_refresh_h` 判定是否到点。
    pub fn poll_auto_refresh(&mut self, cx: &mut Context<Self>) {
        let h = self.prefs.auto_refresh_h();
        if h == 0 || self.rt.refreshing_subs() {
            return;
        }
        let last = self.prefs.last_refresh_at();
        let due = last == 0 || Self::now_ms().saturating_sub(last) >= h as u64 * 3_600_000;
        if !due {
            return;
        }
        if self.busy(crate::events::Task::Feed) || !self.rt.pending_feeds().is_empty() {
            return;
        }
        self.refresh_subscriptions_now(cx);
    }
}
