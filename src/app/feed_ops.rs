use crate::app::*;
use crate::data::{self};
use gpui::Context;
impl AppState {
    /// 目录节目 + 自定义订阅 + 本次会话按需加载的完整 feed 合成一张单集表
    /// （搜索 / 库 / 队列 / 单集页都读它）。完整 feed 覆盖同 slug 的目录/订阅条目。
    pub fn sync_custom_episodes(&mut self) {
        let full_keys: std::collections::HashSet<String> =
            self.rt.show_feeds().keys().cloned().collect();
        let mut eps = self.library.catalog().episodes.clone();
        if !full_keys.is_empty() {
            eps.retain(|e| !full_keys.contains(&e.slug));
        }
        for c in self.library.custom().iter() {
            if full_keys.contains(&c.slug()) {
                continue;
            }
            eps.extend(c.episodes());
        }
        if !full_keys.is_empty() {
            for list in self.rt.show_feeds().values() {
                eps.extend(list.iter().cloned());
            }
            eps.sort_by_key(|e| std::cmp::Reverse(e.stamp));
        }
        *self.library.episodes_mut() = eps;
        // 队列里的整集换成新合成表里的版本；找不到的保留旧条目
        let synced: Vec<crate::data::Episode> = self
            .library
            .queue()
            .iter()
            .map(|q| {
                self.library
                    .episodes()
                    .iter()
                    .find(|e| e.id == q.id)
                    .cloned()
                    .unwrap_or_else(|| q.clone())
            })
            .collect();
        *self.library.queue_mut() = synced;
    }

    /// 订一档外部 feed：已订过就直接选中；没订过排进后台队列去拉。
    pub fn subscribe_feed(&mut self, url: String, cx: &mut Context<Self>) {
        let url = url.trim().to_string();
        if !url.starts_with("http") {
            self.toast("地址要以 http(s) 开头", cx);
            return;
        }
        let slug = format!("u:{}", crate::art::key_of(&url));
        if let Some(c) = self.library.custom().iter().find(|c| c.slug() == slug) {
            let name = c.name.clone();
            self.library.subscribed_mut().insert(slug);
            self.save();
            self.toast(format!("已在订阅里：{}", name), cx);
            return;
        }
        if self.rt.feed_waiting().as_deref() == Some(url.as_str())
            || self.rt.pending_feeds().iter().any(|u| u == &url)
        {
            self.toast("这一档正在拉取…", cx);
            return;
        }
        self.rt.pending_feeds_mut().push(url);
        self.pump_feed_queue(cx);
        self.toast("正在读取 feed…", cx);
    }

    /// 队列里一次只拉一条，拉完在 tick 里接着下一条。
    pub fn pump_feed_queue(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::Feed) {
            return;
        }
        let Some(url) = self.rt.pending_feeds().first().cloned() else {
            return;
        };
        self.rt.pending_feeds_mut().remove(0);
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::Feed);
        *self.rt.feed_waiting_mut() = Some(url.clone());
        let art = self.rt.art().clone();
        crate::task::spawn("feed-refresh", move || {
            let out = crate::feed::fetch_feed(&url);
            if let Ok(show) = &out
                && !show.art.is_empty()
            {
                let _ = art.fetch_one(&show.slug(), &show.art);
            }
            let _ = tx.send(crate::events::AppEvent::Feed(out));
        });
        cx.notify();
    }

    /// 在线搜索：Apple Podcasts 的公开目录（真网络请求，结果里带 feed 与封面）。
    pub fn online_search(&mut self, term: String, cx: &mut Context<Self>) {
        if self.ui.searching() {
            return;
        }
        let term = term.trim().to_string();
        if term.is_empty() {
            self.toast("先输入关键词", cx);
            return;
        }
        *self.ui.searching_mut() = true;
        *self.ui.search_err_mut() = None;
        let tx = self.rt.bus().sender();
        let art = self.rt.art().clone();
        crate::task::spawn("feed-radio", move || {
            let out = crate::feed::itunes_search(&term);
            if let Ok(hits) = &out {
                for h in hits.iter().filter(|h| !h.art.is_empty()) {
                    let key = format!("u:{}", crate::art::key_of(&h.feed));
                    let _ = art.fetch_one(&key, &h.art);
                }
            }
            let _ = tx.send(crate::events::AppEvent::Search(out));
        });
        cx.notify();
    }

    /// 节目页「加载全部单集 / 重新读取 feed」：真正去拉完整 RSS（不按 30 集截断），
    /// 结果在 `AppEvent::ShowFeed` 回来后再合成进 `library.episodes`。
    pub fn load_show_feed(&mut self, slug: &str, cx: &mut Context<Self>) {
        let Some(show) = self.show_by_slug(slug) else {
            return;
        };
        if self.rt.show_feeds().contains_key(slug) {
            return;
        }
        if self.rt.show_feed_loading().contains(slug) {
            self.toast("正在读取 feed…", cx);
            return;
        }
        let feed_url = show_absolute_feed(&show.feed);
        if !feed_url.starts_with("http") {
            self.toast("这档节目没有可读取的 feed 地址", cx);
            return;
        }
        self.rt.show_feed_loading_mut().insert(slug.to_string());
        self.rt.show_feed_errors_mut().remove(slug);
        let tx = self.rt.bus().sender();
        let slug_own = slug.to_string();
        crate::task::spawn("show-feed", move || {
            let out = crate::feed::fetch_feed_all(&feed_url);
            let _ = tx.send(crate::events::AppEvent::ShowFeed {
                slug: slug_own,
                res: out,
            });
        });
        self.toast("正在读取 feed，可能较慢…", cx);
        cx.notify();
    }

    /// 把完整 feed 的 items 转成该节目的 `Episode` 列表：
    /// 与 catalog latest 有相同 guid / (标题+日期) 的复用目录条目（保留文字稿、嘉宾、目录 id），
    /// 其余（更早的历史单集）用 feed 里的 guid 与 Podcasting 2.0 字段补齐。
    pub fn show_full_episodes(
        &self,
        slug: &str,
        feed: &data::CustomShow,
    ) -> Vec<crate::data::Episode> {
        let show_name = self
            .show_by_slug(slug)
            .map(|s| s.name)
            .unwrap_or_else(|| feed.name.clone());
        let latest: Vec<&crate::data::Episode> = self
            .library
            .catalog()
            .episodes
            .iter()
            .filter(|e| e.slug == slug)
            .collect();
        let mut out = Vec::with_capacity(feed.items.len());
        for (i, it) in feed.items.iter().enumerate() {
            let matched = (!it.guid.trim().is_empty())
                .then(|| latest.iter().find(|e| e.id == it.guid))
                .flatten()
                .or_else(|| {
                    latest
                        .iter()
                        .find(|e| e.title == it.title && (e.date == it.date || e.stamp == it.stamp))
                })
                .copied();
            if let Some(base) = matched {
                let mut ep = base.clone();
                if ep.audio_url.is_empty() {
                    ep.audio_url = it.audio.clone();
                }
                if ep.video_url.is_empty() {
                    ep.video_url = it.video_url.clone();
                }
                if ep.transcript_url.is_empty() {
                    ep.transcript_url = it.transcript_url.clone();
                }
                if ep.persons.is_empty() {
                    ep.persons = it.persons.clone();
                }
                if ep.alternates.is_empty() {
                    ep.alternates = it.alternates.clone();
                }
                if ep.chapters.is_empty() {
                    ep.chapters = it.chapters.clone();
                }
                if ep.chapters_url.is_empty() {
                    ep.chapters_url = it.chapters_url.clone();
                }
                if ep.stamp == (0, 0, 0) {
                    ep.stamp = it.stamp;
                }
                if ep.seconds == 0 {
                    ep.seconds = it.seconds;
                }
                out.push(ep);
            } else {
                let id = if !it.guid.trim().is_empty() {
                    it.guid.trim().to_string()
                } else if !it.transcript_url.trim().is_empty() {
                    it.transcript_url.trim().to_string()
                } else {
                    format!("{}#feed-{}", slug, i)
                };
                out.push(crate::data::Episode {
                    id,
                    show: show_name.clone(),
                    slug: slug.to_string(),
                    title: it.title.clone(),
                    date: if it.date.is_empty() {
                        "—".into()
                    } else {
                        it.date.clone()
                    },
                    stamp: it.stamp,
                    seconds: it.seconds,
                    desc: it.desc.clone(),
                    audio_url: it.audio.clone(),
                    transcript_url: it.transcript_url.clone(),
                    persons: it.persons.clone(),
                    video_url: it.video_url.clone(),
                    alternates: it.alternates.clone(),
                    chapters: it.chapters.clone(),
                    chapters_url: it.chapters_url.clone(),
                });
            }
        }
        out.sort_by_key(|e| std::cmp::Reverse(e.stamp));
        let mut seen = std::collections::HashSet::new();
        out.retain(|e| seen.insert(e.id.clone()));
        out
    }

    /// 在线结果点「订阅」：先用搜索里的元信息立即建一档，再后台补齐最近单集。
    pub fn subscribe_hit(
        &mut self,
        feed: String,
        name: String,
        art: String,
        author: String,
        cx: &mut Context<Self>,
    ) {
        let slug = format!("u:{}", crate::art::key_of(&feed));
        if !self.library.custom().iter().any(|c| c.slug() == slug) {
            self.library.custom_mut().insert(
                0,
                data::CustomShow {
                    name: name.clone(),
                    feed: feed.clone(),
                    art,
                    author,
                    items: Vec::new(),
                },
            );
        }
        self.library.subscribed_mut().insert(slug);
        self.sync_custom_episodes();
        // 启动时按磁盘缓存重建「文字稿库」索引（与真壳 IndexedDB 的恢复语义一致）
        *self.library.indexed_mut() = self
            .library
            .episodes()
            .iter()
            .filter(|e| crate::transcript::cached(e).is_some())
            .map(|e| e.id.clone())
            .collect();
        self.save();
        self.toast(format!("已订阅「{}」，正在补齐单集…", name), cx);
        if !self.rt.pending_feeds().iter().any(|u| u == &feed) {
            self.rt.pending_feeds_mut().push(feed);
        }
        self.pump_feed_queue(cx);
    }
}
