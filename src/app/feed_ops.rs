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

    /// 属于用户已订阅节目的单集（内置订阅 + 自建 RSS）：首页等对外展示用它，
    /// 未订阅的内置目录单集不进「最近更新 / 继续收听」。
    pub fn visible_episodes(&self) -> Vec<crate::data::Episode> {
        let subscribed = self.library.subscribed();
        let custom: std::collections::HashSet<String> =
            self.library.custom().iter().map(|c| c.slug()).collect();
        self.library
            .episodes()
            .iter()
            .filter(|e| subscribed.contains(&e.slug) || custom.contains(&e.slug))
            .cloned()
            .collect()
    }

    /// 发现页「在线搜索」：取输入框关键词，走 Apple 目录检索并给一条进度提示。
    /// 按钮点击与输入框回车共用这一条路径。
    pub fn disc_online_search(&mut self, cx: &mut Context<Self>) {
        let q = self.ui.disc_q().trim().to_string();
        if q.is_empty() {
            self.toast("先输入关键词", cx);
            return;
        }
        self.rt.feed().run_search(&q);
        self.toast(format!("正在 Apple 目录检索「{}」…", q), cx);
    }

    /// 订一档外部 feed：已订过就直接选中；命中内置目录的节目只订内置条目（不新建重复 RSS）；
    /// 没订过排进后台队列去拉。
    pub fn subscribe_feed(&mut self, url: String, cx: &mut Context<Self>) {
        self.subscribe_feed_named(url, "", cx);
    }

    /// 带节目名的订阅入口（在线搜索 / 榜单 / 节目详情）：先按规范化 feed 与归一后的节目名
    /// 去内置目录里找；命中就只把内置 slug 放进订阅，不再新建一条同名的 `u:…` 自定义 RSS。
    pub(crate) fn subscribe_feed_named(&mut self, url: String, name: &str, cx: &mut Context<Self>) {
        let url = url.trim().to_string();
        if let Err(e) = crate::net::validate_url(&url) {
            self.toast(e, cx);
            return;
        }
        if let Some(show) = self.builtin_show_for(&url, name) {
            let fresh = self.library.subscribed_mut().insert(show.slug.clone());
            if fresh {
                self.save();
                cx.notify();
            }
            let msg = if fresh {
                format!("已订阅「{}」", show.name)
            } else {
                format!("已在订阅里：{}", show.name)
            };
            self.toast(msg, cx);
            return;
        }
        let key = feed_key(&url);
        let slug = format!("u:{}", crate::art::key_of(&url));
        if let Some(c) = self
            .library
            .custom()
            .iter()
            .find(|c| c.slug() == slug || (!c.feed.is_empty() && feed_key(&c.feed) == key))
        {
            let c_slug = c.slug();
            let name = c.name.clone();
            self.library.subscribed_mut().insert(c_slug);
            self.save();
            self.toast(format!("已在订阅里：{}", name), cx);
            return;
        }
        if self
            .rt
            .feed_waiting()
            .as_deref()
            .is_some_and(|u| feed_key(u) == key)
            || self.rt.pending_feeds().iter().any(|u| feed_key(u) == key)
        {
            self.toast("这一档正在拉取…", cx);
            return;
        }
        self.rt.pending_feeds_mut().push(url);
        self.pump_feed_queue(cx);
        self.toast("正在读取 feed…", cx);
    }

    /// 内置目录里与给定 feed 地址或节目名对应的节目：先按规范化 feed 比，再按归一后的
    /// 节目名比（内置 feed 是站点相对路径，在线搜索拿到的是原站 feed，只能靠名字对上）。
    pub(crate) fn builtin_show_for(&self, feed: &str, name: &str) -> Option<crate::data::Show> {
        let catalog = self.library.catalog();
        let key = feed_key(feed);
        if !feed.trim().is_empty()
            && let Some(s) = catalog
                .shows
                .iter()
                .find(|s| !s.feed.is_empty() && feed_key(&s.feed) == key)
        {
            return Some(s.clone());
        }
        let nk = show_name_key(name);
        if nk.is_empty() {
            return None;
        }
        catalog
            .shows
            .iter()
            .find(|s| show_name_key(&s.name) == nk)
            .cloned()
    }

    /// 这档节目是否已经在订阅里（内置 / 自定义 RSS / 正在拉取的队列都算）。
    pub(crate) fn feed_subscribed(&self, feed: &str, name: &str) -> bool {
        if let Some(b) = self.builtin_show_for(feed, name)
            && self.library.subscribed().contains(&b.slug)
        {
            return true;
        }
        if feed.trim().is_empty() {
            return false;
        }
        let key = feed_key(feed);
        self.library
            .custom()
            .iter()
            .any(|c| !c.feed.is_empty() && feed_key(&c.feed) == key)
            || self.rt.pending_feeds().iter().any(|u| feed_key(u) == key)
            || self
                .rt
                .feed_waiting()
                .as_deref()
                .is_some_and(|u| feed_key(u) == key)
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
        let proxy = self.rt.audio().proxy_setting();
        let ok = crate::task::net_pool().submit(move || {
            let out = crate::feed::fetch_feed(&url, &proxy);
            if let Ok(show) = &out
                && !show.art.is_empty()
            {
                let _ = art.fetch_one(&show.slug(), &show.art);
            }
            let _ = tx.send(crate::events::AppEvent::Feed(out));
        });
        if !ok {
            self.done(crate::events::Task::Feed);
            *self.rt.feed_waiting_mut() = None;
            self.toast("起后台线程失败，请重试", cx);
        }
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
        if crate::net::validate_url(&feed_url).is_err() {
            self.toast("这档节目没有可读取的 feed 地址", cx);
            return;
        }
        self.rt.show_feed_loading_mut().insert(slug.to_string());
        self.rt.show_feed_errors_mut().remove(slug);
        let tx = self.rt.bus().sender();
        let slug_own = slug.to_string();
        let proxy = self.rt.audio().proxy_setting();
        let ok = crate::task::net_pool().submit(move || {
            let out = crate::feed::fetch_feed_all(&feed_url, &proxy);
            let _ = tx.send(crate::events::AppEvent::ShowFeed {
                slug: slug_own,
                res: out,
            });
        });
        if !ok {
            self.rt.show_feed_loading_mut().remove(slug);
            self.rt
                .show_feed_errors_mut()
                .insert(slug.to_string(), "起后台线程失败，请重试".to_string());
            self.toast("起后台线程失败，请重试", cx);
            cx.notify();
            return;
        }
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
                // 目录里的简介是站点截短的摘要（约 400 字），完整 feed 有全文时用全文。
                if it.desc.chars().count() > ep.desc.chars().count() {
                    ep.desc = it.desc.clone();
                }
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
}

/// 规范化 feed 地址用于判重：内置相对路径先拼成站点绝对地址，统一 scheme / host 大小写，
/// 去掉 `www.` / 默认端口 / 尾部斜杠 / 跟踪参数，忽略 http 与 https 的差别。
pub(crate) fn feed_key(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    let abs = show_absolute_feed(trimmed);
    let s = abs.trim();
    let (before, rest) = match s.find("://") {
        Some(i) => (&s[..i], &s[i + 3..]),
        None => ("", s),
    };
    let scheme = before.to_ascii_lowercase();
    let (authority, tail) = match rest.find(['/', '?', '#']) {
        Some(i) => (&rest[..i], &rest[i..]),
        None => (rest, ""),
    };
    let mut host = authority.to_ascii_lowercase();
    if let Some(h) = host.strip_prefix("www.") {
        host = h.to_string();
    }
    for port in [":443", ":80"] {
        if let Some(h) = host.strip_suffix(port) {
            host = h.to_string();
            break;
        }
    }
    let (path, query) = match tail.find('?') {
        Some(i) => (&tail[..i], &tail[i + 1..]),
        None => (tail, ""),
    };
    let path = path.split('#').next().unwrap_or("").trim_end_matches('/');
    let mut kept: Vec<&str> = query
        .split('&')
        .filter(|kv| {
            if kv.is_empty() {
                return false;
            }
            let k = kv.split('=').next().unwrap_or("").to_ascii_lowercase();
            !(k.starts_with("utm_")
                || k == "fbclid"
                || k == "gclid"
                || k == "mc_cid"
                || k == "mc_eid")
        })
        .collect();
    kept.sort_unstable();
    let scheme = if scheme.is_empty() || scheme == "http" || scheme == "https" {
        String::new()
    } else {
        format!("{scheme}:")
    };
    if kept.is_empty() {
        format!("{scheme}//{host}{path}")
    } else {
        format!("{scheme}//{host}{path}?{}", kept.join("&"))
    }
}

/// 节目名归一（判重）：小写、去站点后缀、只留字母数字。
pub(crate) fn show_name_key(raw: &str) -> String {
    let mut s = raw.trim().to_lowercase().replace("(unofficial)", "");
    for suffix in ["- transcripts", "- transcript"] {
        if let Some(rest) = s.strip_suffix(suffix) {
            s = rest.trim().to_string();
        }
    }
    s.chars().filter(|c| c.is_alphanumeric()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn feed_key_folds_scheme_www_slash_and_tracking() {
        assert_eq!(
            feed_key("http://www.Example.com/feed.xml/?utm_source=x"),
            feed_key("https://example.com/feed.xml")
        );
        assert_eq!(
            feed_key("/99%25-invisible/feed.xml"),
            feed_key("https://lzoreal.github.io/MyTranscript/99%25-invisible/feed.xml")
        );
        assert_ne!(
            feed_key("https://example.com/a.xml"),
            feed_key("https://example.com/b.xml")
        );
    }

    #[test]
    fn show_name_key_matches_cleaned_builtin_names() {
        assert_eq!(
            show_name_key("99% Invisible (Unofficial) - Transcripts"),
            show_name_key("99% Invisible")
        );
        assert_eq!(show_name_key("Hidden Brain"), "hiddenbrain");
        assert_ne!(show_name_key("Hidden Brain"), show_name_key("Hidden"));
    }
}
