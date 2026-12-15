use crate::app::*;
use crate::data::{self};
use gpui::Context;
impl AppState {
    /// 目录节目 + 自定义订阅合成一张单集表（搜索 / 库 / 队列都读它）。
    pub fn sync_custom_episodes(&mut self) {
        let mut eps = self.library.catalog.episodes.clone();
        for c in self.library.custom.iter() {
            eps.extend(c.episodes());
        }
        self.library.episodes = eps;
        for q in self.library.queue.iter_mut() {
            if let Some(e) = self.library.episodes.iter().find(|e| e.id == q.id) {
                *q = e.clone();
            }
        }
    }

    /// 订一档外部 feed：已订过就直接选中；没订过排进后台队列去拉。
    pub fn subscribe_feed(&mut self, url: String, cx: &mut Context<Self>) {
        let url = url.trim().to_string();
        if !url.starts_with("http") {
            self.toast("地址要以 http(s) 开头", cx);
            return;
        }
        let slug = format!("u:{}", crate::art::key_of(&url));
        if let Some(c) = self.library.custom.iter().find(|c| c.slug() == slug) {
            let name = c.name.clone();
            self.library.subscribed.insert(slug);
            self.save();
            self.toast(format!("已在订阅里：{}", name), cx);
            return;
        }
        if self.rt.feed_waiting.as_deref() == Some(url.as_str())
            || self.rt.pending_feeds.iter().any(|u| u == &url)
        {
            self.toast("这一档正在拉取…", cx);
            return;
        }
        self.rt.pending_feeds.push(url);
        self.pump_feed_queue(cx);
        self.toast("正在读取 feed…", cx);
    }

    /// 队列里一次只拉一条，拉完在 tick 里接着下一条。
    pub fn pump_feed_queue(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::Feed) {
            return;
        }
        let Some(url) = self.rt.pending_feeds.first().cloned() else {
            return;
        };
        self.rt.pending_feeds.remove(0);
        let tx = self.rt.bus.sender();
        self.claim(crate::events::Task::Feed);
        self.rt.feed_waiting = Some(url.clone());
        crate::task::spawn("feed-refresh", move || {
            let out = crate::feed::fetch_feed(&url);
            if let Ok(show) = &out
                && !show.art.is_empty()
            {
                let _ = crate::art::fetch_one(&show.slug(), &show.art);
            }
            let _ = tx.send(crate::events::AppEvent::Feed(out));
        });
        cx.notify();
    }

    /// 在线搜索：Apple Podcasts 的公开目录（真网络请求，结果里带 feed 与封面）。
    pub fn online_search(&mut self, term: String, cx: &mut Context<Self>) {
        if self.ui.searching {
            return;
        }
        let term = term.trim().to_string();
        if term.is_empty() {
            self.toast("先输入关键词", cx);
            return;
        }
        self.ui.searching = true;
        self.ui.search_err = None;
        let tx = self.rt.bus.sender();
        crate::task::spawn("feed-radio", move || {
            let out = crate::feed::itunes_search(&term);
            if let Ok(hits) = &out {
                for h in hits.iter().filter(|h| !h.art.is_empty()) {
                    let key = format!("u:{}", crate::art::key_of(&h.feed));
                    let _ = crate::art::fetch_one(&key, &h.art);
                }
            }
            let _ = tx.send(crate::events::AppEvent::Search(out));
        });
        cx.notify();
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
        if !self.library.custom.iter().any(|c| c.slug() == slug) {
            self.library.custom.insert(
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
        self.library.subscribed.insert(slug);
        self.sync_custom_episodes();
        // 启动时按磁盘缓存重建「文字稿库」索引（与真壳 IndexedDB 的恢复语义一致）
        self.library.indexed = self
            .library
            .episodes
            .iter()
            .filter(|e| crate::transcript::cached(e).is_some())
            .map(|e| e.id.clone())
            .collect();
        self.save();
        self.toast(format!("已订阅「{}」，正在补齐单集…", name), cx);
        if !self.rt.pending_feeds.iter().any(|u| u == &feed) {
            self.rt.pending_feeds.push(feed);
        }
        self.pump_feed_queue(cx);
    }
}
