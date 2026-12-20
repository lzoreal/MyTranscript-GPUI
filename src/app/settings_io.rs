//! 设置页文件导入导出编排：页面/回调只发意图，起线程与落盘走 app 层与 store IO 边界。

use crate::app::*;
use crate::events::AppEvent;
use crate::settings::{opml_outlines, pick_dir, pick_file, save_file, xml_escape};
use std::path::PathBuf;

#[derive(Copy, Clone, Debug, PartialEq, Eq)]
enum SpawnOp {
    OpmlImport,
    OpmlWrite,
    Export,
}

/// 后台线程启动失败时的提示：与对应异步失败共用同一前缀常量。
fn spawn_failed_toast(op: SpawnOp) -> String {
    let prefix = match op {
        SpawnOp::OpmlImport => IO_FAIL_READ,
        SpawnOp::OpmlWrite => IO_FAIL_WRITE,
        SpawnOp::Export => IO_FAIL_EXPORT,
    };
    format!("{prefix}：后台线程启动失败")
}

fn opml_import_success_toast(total: usize, hit: usize, queued: usize) -> String {
    format!("读了 {total} 条：{hit} 档内置源，{queued} 档在后台拉取")
}

impl AppState {
    /// OPML 导入（库页 / 设置页共用）：文件选择在 UI 线程，读盘与解析在后台完成。
    pub fn opml_import(&mut self, cx: &mut Context<Self>) {
        let Some(path) = pick_file(&["opml", "xml"], "导入 OPML") else {
            return;
        };
        let tx = self.rt.bus().sender();
        let started = crate::task::spawn("opml-import", move || {
            let res = crate::store::read_text_file(&path).map(|xml| opml_outlines(&xml));
            let _ = tx.send(AppEvent::OpmlImport(res));
        });
        if !started {
            self.toast(spawn_failed_toast(SpawnOp::OpmlImport), cx);
        }
    }

    /// 后台读回 OPML 后，在状态机里匹配目录订阅并排队拉取外部 feed。
    pub(crate) fn apply_opml_import(&mut self, pairs: &[(String, String)], cx: &mut Context<Self>) {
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
        self.toast(opml_import_success_toast(pairs.len(), hit, queued), cx);
    }

    /// OPML 导出（库页 / 设置页共用）：内置订阅 + 自定义订阅都写出去。
    pub fn opml_export(&mut self, cx: &mut Context<Self>) {
        // 验收注入：给了落盘路径就不弹对话框（脚本里没法点原生另存为）
        let path = match crate::probe::var("MYT_OPML_OUT") {
            Some(p) => PathBuf::from(p),
            None => {
                let Some(path) = save_file("opml", "myt-subscriptions.opml", "导出 OPML") else {
                    return;
                };
                path
            }
        };
        self.opml_write(&path, cx);
    }

    /// 生成 OPML 文本后交给后台线程落盘（`MYT_OPML_EXPORT` 注入也走这里）。
    pub fn opml_write(&mut self, path: &std::path::Path, cx: &mut Context<Self>) {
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
        let out = path.to_path_buf();
        let tx = self.rt.bus().sender();
        let started = crate::task::spawn("opml-export", move || {
            let res = crate::store::write_text_file(&out, &xml);
            let _ = tx.send(AppEvent::OpmlExport { n, path: out, res });
        });
        if !started {
            self.toast(spawn_failed_toast(SpawnOp::OpmlWrite), cx);
        }
    }

    /// 生词本导出为 Anki 可导入的 TSV（Tab 分隔）。验收注入：`MYT_ANKI_OUT=<文件路径>`。
    pub fn vocab_export_anki(&mut self, cx: &mut Context<Self>) {
        let path = match crate::probe::var("MYT_ANKI_OUT") {
            Some(p) => PathBuf::from(p),
            None => {
                let Some(p) = save_file("tsv", "myt-vocab.tsv", "导出生词本（Anki）") else {
                    return;
                };
                p
            }
        };
        let n = self.library.study().vocab.len();
        let body = mt_core::kb::vocab_tsv(&self.library.study().vocab);
        let out = path.clone();
        let tx = self.rt.bus().sender();
        let started = crate::task::spawn("anki-export", move || {
            let res = crate::store::write_text_file(&out, &body);
            let _ = tx.send(AppEvent::AnkiExport { n, path: out, res });
        });
        if !started {
            self.toast(spawn_failed_toast(SpawnOp::Export), cx);
        }
    }

    /// 知识库导出（Markdown / Obsidian 友好）：书签、摘录、笔记、生词本按节目 / 单集写成 .md，
    /// 带音频时间戳回链与双链。验收注入：`MYT_KB_OUT=<目录>` 时不弹文件夹选择框。
    pub fn kb_export(&mut self, cx: &mut Context<Self>) {
        let dir = match crate::probe::var("MYT_KB_OUT") {
            Some(p) => PathBuf::from(p),
            None => {
                let Some(d) = pick_dir("选择知识库导出文件夹") else {
                    return;
                };
                d
            }
        };
        let input = {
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
            mt_core::kb::KbInput {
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
            }
        };
        let root = dir.join("MyTranscript");
        let tx = self.rt.bus().sender();
        let started = crate::task::spawn("kb-export", move || {
            let files = mt_core::kb::build(&input);
            let ok = crate::store::write_dir_files(&dir, &files);
            let _ = tx.send(AppEvent::KbExport { ok, root });
        });
        if !started {
            self.toast(spawn_failed_toast(SpawnOp::Export), cx);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{SpawnOp, opml_import_success_toast, spawn_failed_toast};

    #[test]
    fn spawn_failure_toasts_match_each_export_prefix() {
        assert_eq!(
            spawn_failed_toast(SpawnOp::OpmlImport),
            "读不了文件：后台线程启动失败"
        );
        assert_eq!(
            spawn_failed_toast(SpawnOp::OpmlWrite),
            "写不进去：后台线程启动失败"
        );
        assert_eq!(
            spawn_failed_toast(SpawnOp::Export),
            "导出失败：后台线程启动失败"
        );
    }

    #[test]
    fn opml_import_success_toast_matches_copy() {
        assert_eq!(
            opml_import_success_toast(5, 2, 3),
            "读了 5 条：2 档内置源，3 档在后台拉取"
        );
    }
}
