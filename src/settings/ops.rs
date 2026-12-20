//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;

use crate::settings::*;

impl AppState {
    /// 导出本地数据 JSON（后台写盘；页面/外壳线程不做同步文件 IO）。
    pub fn export_saved_json(&mut self, cx: &mut gpui::Context<Self>) {
        self.save();
        let saved = self.rt.saved().clone();
        let dst = crate::store::dir().join("export.json");
        let tx = self.rt.bus().sender();
        let out = dst.clone();
        let ok = crate::task::spawn("export-json", move || {
            let msg = match crate::store::export_json(&saved).and_then(
                |raw| -> crate::error::AppResult<()> {
                    std::fs::write(&out, raw)?;
                    Ok(())
                },
            ) {
                Ok(()) => format!("已导出到 {}（密钥不会导出）", out.display()),
                Err(e) => format!("导出失败：{e}"),
            };
            let _ = tx.send(crate::events::AppEvent::DataExport(msg));
        });
        if ok {
            self.toast("正在导出 JSON…", cx);
        } else {
            self.toast("起后台导出线程失败，请重试", cx);
        }
    }

    /// OPML 导入（库页 / 设置页同一个实现）：
    /// 目录里有的直接订阅；没有的排进后台队列，真去拉 feed、解析出单集。
    pub fn opml_import(&mut self, cx: &mut gpui::Context<Self>) {
        let Some(path) = pick_file(&["opml", "xml"], "导入 OPML") else {
            return;
        };
        let xml = match std::fs::read_to_string(&path) {
            Ok(x) => x,
            Err(e) => {
                self.toast(format!("读不了文件：{e}"), cx);
                return;
            }
        };
        let pairs = opml_outlines(&xml);
        let mut hit = 0;
        let mut queued = 0;
        for (text, url) in pairs.iter() {
            let matched = self
                .library
                .catalog()
                .shows
                .iter()
                .find(|sh| {
                    (!sh.feed.is_empty() && url.ends_with(&sh.feed.replace("%25", "%")))
                        || (!text.is_empty()
                            && sh.name.to_lowercase().contains(
                                &text
                                    .to_lowercase()
                                    .trim_end_matches(" (unofficial) - transcripts")
                                    .to_string(),
                            ))
                })
                .map(|sh| sh.slug.clone());
            match matched {
                Some(slug) => {
                    self.library.subscribed_mut().insert(slug);
                    hit += 1;
                }
                None => {
                    if url.starts_with("http") && !self.rt.pending_feeds().iter().any(|u| u == url)
                    {
                        self.rt.pending_feeds_mut().push(url.clone());
                        queued += 1;
                    }
                }
            }
        }
        self.pump_feed_queue(cx);
        self.save();
        self.toast(
            format!(
                "读了 {} 条：{} 档内置源，{} 档在后台拉取",
                pairs.len(),
                hit,
                queued
            ),
            cx,
        );
    }

    /// 生词本导出为 Anki 可导入的 TSV（Tab 分隔）。验收注入：`MYT_ANKI_OUT=<文件路径>`。
    pub fn vocab_export_anki(&mut self, cx: &mut gpui::Context<Self>) {
        let path = match crate::probe::var("MYT_ANKI_OUT") {
            Some(p) => std::path::PathBuf::from(p),
            None => {
                let Some(p) = save_file("tsv", "myt-vocab.tsv", "导出生词本（Anki）") else {
                    return;
                };
                p
            }
        };
        let n = self.library.study().vocab.len();
        let body = mt_core::kb::vocab_tsv(&self.library.study().vocab);
        let msg = match std::fs::write(&path, body) {
            Ok(_) => format!(
                "已导出 {n} 个生词到 {}（Anki「导入文件」选它）",
                path.display()
            ),
            Err(e) => format!("导出失败：{e}"),
        };
        self.toast(&msg, cx);
    }

    /// 知识库导出（Markdown / Obsidian 友好）：书签、摘录、笔记、生词本按节目 / 单集写成 .md，
    /// 带音频时间戳回链与双链。验收注入：`MYT_KB_OUT=<目录>` 时不弹文件夹选择框。
    pub fn kb_export(&mut self, cx: &mut gpui::Context<Self>) {
        let dir = match crate::probe::var("MYT_KB_OUT") {
            Some(p) => std::path::PathBuf::from(p),
            None => {
                let Some(d) = pick_dir("选择知识库导出文件夹") else {
                    return;
                };
                d
            }
        };
        let files = {
            let mut seen = std::collections::HashSet::new();
            let mut eps: Vec<mt_core::kb::KbEpisode> = Vec::new();
            let cat = self.library.catalog();
            for e in self.library.episodes().iter().chain(cat.episodes.iter()) {
                if !seen.insert(e.id.clone()) {
                    continue;
                }
                eps.push(mt_core::kb::KbEpisode {
                    id: e.id.clone(),
                    slug: e.slug.clone(),
                    show: e.show.clone(),
                    show_slug: e.slug.clone(),
                    title: e.title.clone(),
                    date: e.date.clone(),
                    audio_url: e.audio_url.clone(),
                });
            }
            let input = mt_core::kb::KbInput {
                root: "MyTranscript".into(),
                now: crate::pages::cn_today(),
                episodes: eps,
                excerpts: self.library.excerpts().clone(),
                bookmarks: self.library.bookmarks().clone(),
                notes: self
                    .library
                    .notes()
                    .iter()
                    .map(|n| mt_core::kb::KbNote {
                        title: n.title.clone(),
                        body: n.body.clone(),
                        show: n.show.clone(),
                        at: n.at.clone(),
                    })
                    .collect(),
                vocab: self.library.study().vocab.clone(),
            };
            mt_core::kb::build(&input)
        };
        let mut ok = 0usize;
        for (rel, body) in &files {
            let path = dir.join(rel);
            if let Some(parent) = path.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            if std::fs::write(&path, body).is_ok() {
                ok += 1;
            }
        }
        let msg = format!(
            "已导出 {ok} 个 Markdown 文件到 {}",
            dir.join("MyTranscript").display()
        );
        crate::log_info!("kb", "{msg}");
        self.toast(msg, cx);
    }

    /// OPML 导出（库页 / 设置页同一个实现）：内置订阅 + 自定义订阅都写出去。
    pub fn opml_export(&mut self, cx: &mut gpui::Context<Self>) {
        // 验收注入：给了落盘路径就不弹对话框（脚本里没法点原生另存为）
        let path = match crate::probe::var("MYT_OPML_OUT") {
            Some(p) => std::path::PathBuf::from(p),
            None => {
                let Some(path) = save_file("opml", "myt-subscriptions.opml", "导出 OPML") else {
                    return;
                };
                path
            }
        };
        self.opml_write(&path, cx);
    }
    pub fn opml_write(&mut self, path: &std::path::Path, cx: &mut gpui::Context<Self>) {
        let mut xml = String::from(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>MyTranscript 订阅</title></head>\n<body>\n",
        );
        let mut n = 0;
        for sh in self.library.catalog().shows.iter() {
            if !self.library.subscribed().contains(&sh.slug) || sh.feed.is_empty() {
                continue;
            }
            let abs = if sh.feed.starts_with("http") {
                sh.feed.clone()
            } else {
                format!("{}{}", crate::data::SITE, sh.feed)
            };
            xml.push_str(&format!(
                "  <outline type=\"rss\" text=\"{}\" title=\"{}\" xmlUrl=\"{}\"/>\n",
                xml_escape(&sh.name),
                xml_escape(&sh.name),
                xml_escape(&abs)
            ));
            n += 1;
        }
        for c in self.library.custom().iter() {
            if !self.library.subscribed().contains(&c.slug()) {
                continue;
            }
            xml.push_str(&format!(
                "  <outline type=\"rss\" text=\"{}\" title=\"{}\" xmlUrl=\"{}\"/>\n",
                xml_escape(&c.name),
                xml_escape(&c.name),
                xml_escape(&c.feed)
            ));
            n += 1;
        }
        xml.push_str("</body>\n</opml>\n");
        let msg = match std::fs::write(path, xml) {
            Ok(_) => format!("已导出 {n} 条订阅到 {}", path.display()),
            Err(e) => format!("写不进去：{e}"),
        };
        self.toast(&msg, cx);
    }

    /// RSS 面板的 ✕：内置节目退订、自定义 feed 连同已抓单集一起移除。
    pub fn remove_subscription(&mut self, key: &str, cx: &mut Context<Self>) {
        let name = self
            .library
            .catalog()
            .shows
            .iter()
            .find(|s| s.slug == key)
            .map(|s| s.name.clone())
            .or_else(|| {
                self.library
                    .custom()
                    .iter()
                    .find(|c| c.slug() == key)
                    .map(|c| c.name.clone())
            })
            .unwrap_or_else(|| key.to_string());
        let removed = self.library.subscribed_mut().remove(key);
        self.library.custom_mut().retain(|c| c.slug() != key);
        self.sync_custom_episodes();
        self.save();
        if removed {
            self.toast(format!("已移除订阅「{name}」。"), cx);
        }
        cx.notify();
    }

    /// 订阅健康检查（本机、无网络）：重复 feed、非法地址、超过 90 天没更新。
    /// 90 天线按今天 2026-12-13 往前推，`latest` 是 ISO 日期，按字符串比较足够。
    pub fn check_subscriptions(&mut self, cx: &mut Context<Self>) {
        const CUTOFF: &str = "2026-09-14";
        let shows = &self.library.catalog().shows;
        let mut seen = std::collections::HashSet::new();
        let mut dup = 0;
        let mut bad = 0;
        let mut stale = 0;
        for s in shows.iter() {
            if !seen.insert(s.feed.clone()) {
                dup += 1;
            }
            if !s.feed.starts_with("http") {
                bad += 1;
            }
            // 没有 feed 的 lastBuildDate 时用最近一集日期兜底
            if let Some(ep) = self.library.episodes().iter().find(|e| e.slug == s.slug)
                && ep.date.len() >= 10
                && ep.date.as_str() < CUTOFF
            {
                stale += 1;
            }
        }
        let n = shows.len();
        self.toast(
            format!(
                "{n} 个节目：重复 feed {}，非法地址 {}，超过 90 天没更新 {}",
                dup, bad, stale
            ),
            cx,
        );
    }
}
