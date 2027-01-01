//! 知识库导出（Markdown / Obsidian 友好）：**纯格式化**，不碰文件系统。
//!
//! 应用层把 `Library` / `Study` 里的条目映射成 [`KbInput`]，拿回 `(相对路径, 内容)`
//! 列表后自己写盘（`src/settings/ops.rs::kb_export`）。
//!
//! 目录结构（根目录 [KbInput::root]，默认 `MyTranscript`）：
//!
//! ```text
//! MyTranscript/
//!   index.md          总索引：统计 + 各节目 / 单集链接 + 生词本 / 笔记入口
//!   节目/<name>-<hash>.md   某节目的单集列表
//!   单集/<date>-<title>-<hash>.md   有摘录 / 书签 / 生词的单集正文
//!   生词本.md          按三态分组，每条带出处双链 + 音频时间戳
//!   笔记.md           自由笔记
//! ```
//!
//! 回链口径：单集文件内的时间戳写成 `[12:34](audio#t=754)`，浏览器 / 播放器可直接跳转；
//! 生词本、节目页、索引里指向单集用 Obsidian 双链 `[[单集/<stem>|<标题>]]`。

use std::collections::BTreeMap;

use crate::store::{Bookmark, Excerpt};
use crate::study::VocabItem;

/// 参与导出的单集（由应用层从 `catalog` / `episodes` 映射）。
#[derive(Clone, Debug, Default)]
pub struct KbEpisode {
    pub id: String,
    pub slug: String,
    pub show: String,
    pub show_slug: String,
    pub title: String,
    pub date: String,
    pub audio_url: String,
}

/// 自由笔记（`NoteItem` 的纯数据镜像）。
#[derive(Clone, Debug, Default)]
pub struct KbNote {
    pub title: String,
    pub body: String,
    pub show: String,
    pub at: String,
}

/// 一次导出的全部输入。
#[derive(Clone, Debug, Default)]
pub struct KbInput {
    pub root: String,
    pub now: String,
    pub episodes: Vec<KbEpisode>,
    pub excerpts: Vec<Excerpt>,
    pub bookmarks: Vec<Bookmark>,
    pub notes: Vec<KbNote>,
    pub vocab: Vec<VocabItem>,
}

/// FNV-1a 32 位：给文件名去重 / 稳定后缀，不引外部 crate。
fn hash8(s: &str) -> String {
    let mut h: u32 = 0x811c_9dc5;
    for b in s.as_bytes() {
        h ^= *b as u32;
        h = h.wrapping_mul(0x0100_0193);
    }
    format!("{:08x}", h)
}

/// 文件名净化：去掉 `/\:*?"<>|` 与控制字符，折叠空白；按字符截断到 `max`。
pub fn file_stem(raw: &str, max: usize) -> String {
    let mut out = String::new();
    let mut prev_space = false;
    for c in raw.chars() {
        let bad =
            c.is_control() || matches!(c, '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|');
        if bad {
            if !prev_space {
                out.push('-');
                prev_space = true;
            }
        } else if c.is_whitespace() {
            if !prev_space {
                out.push(' ');
                prev_space = true;
            }
        } else {
            out.push(c);
            prev_space = false;
        }
    }
    let trimmed = out
        .trim()
        .trim_matches(|c| c == '.' || c == '-' || c == ' ')
        .to_string();
    let cut: String = trimmed.chars().take(max).collect();
    let cut = cut.trim().to_string();
    if cut.is_empty() {
        "未命名".to_string()
    } else {
        cut
    }
}

/// 秒 → `mm:ss` / `h:mm:ss`。
pub fn clock_short(sec: f32) -> String {
    let s = sec.max(0.).floor() as u64;
    let (h, m, s) = (s / 3600, (s % 3600) / 60, s % 60);
    if h > 0 {
        format!("{}:{:02}:{:02}", h, m, s)
    } else {
        format!("{:02}:{:02}", m, s)
    }
}

fn yaml_quote(s: &str) -> String {
    format!(
        "\"{}\"",
        s.replace('\\', "\\\\")
            .replace('"', "\\\"")
            .replace(['\n', '\r'], " ")
    )
}

fn md_escape_inline(s: &str) -> String {
    s.replace('\n', " ").trim().to_string()
}

/// 按集匹配：优先 `id`，其次 `slug`。
fn ep_index<'a>(eps: &'a [KbEpisode], key: &str) -> Option<&'a KbEpisode> {
    if key.is_empty() {
        return None;
    }
    eps.iter()
        .find(|e| e.id == key)
        .or_else(|| eps.iter().find(|e| e.slug == key))
}

/// 单集文件的相对路径（不含 `.md`），由 `单集/` + 日期 + 净标题 + id 哈希组成。
pub fn episode_stem(ep: &KbEpisode) -> String {
    let date = if ep.date.trim().is_empty() {
        "无日期".to_string()
    } else {
        ep.date.chars().take(10).collect()
    };
    let title = file_stem(&ep.title, 56);
    format!("单集/{date}-{title}-{}", hash8(&ep.id))
}

fn show_stem(slug: &str, name: &str) -> String {
    format!("节目/{}-{}", file_stem(name, 56), hash8(slug))
}

/// 时间戳开链接：有音频地址就指到 `audio#t=N`。
fn stamp_link(audio: &str, sec: f32) -> String {
    let t = clock_short(sec);
    let n = sec.max(0.).round() as u64;
    if audio.is_empty() {
        format!("`{t}`")
    } else {
        format!("[{t}]({}#t={n})", audio.trim())
    }
}

fn vocab_link(ep: &KbEpisode, sec: f32) -> String {
    let stem = episode_stem(ep);
    format!(
        "[[{stem}|{}]] · {}",
        md_escape_inline(&ep.title),
        stamp_link(&ep.audio_url, sec)
    )
}

/// 生成全部导出文件。返回 `(相对路径, 文件内容)`，相对路径用 `/` 分隔且不含根目录本身
/// （根目录名由 [`KbInput::root`] 提供，应用层拼到目标目录下）。
pub fn build(input: &KbInput) -> Vec<(String, String)> {
    let root = input.root.trim();
    let root = if root.is_empty() {
        "MyTranscript"
    } else {
        root
    };
    // 目录里找不到的单集（比如另一台设备同步过来的书签）按条目自带字段补一份，
    // 保证用户内容一条也不丢。
    let mut all_eps: Vec<KbEpisode> = input.episodes.clone();
    for ex in &input.excerpts {
        if ep_index(&all_eps, &ex.ep).is_none() {
            all_eps.push(KbEpisode {
                id: ex.ep.clone(),
                slug: ex.show.clone(),
                show: if ex.show_name.is_empty() {
                    ex.show.clone()
                } else {
                    ex.show_name.clone()
                },
                show_slug: ex.show.clone(),
                title: ex.title.clone(),
                date: String::new(),
                audio_url: String::new(),
            });
        }
    }
    for b in &input.bookmarks {
        if ep_index(&all_eps, &b.ep).is_none() {
            let slug = b.key.split(':').next().unwrap_or("").to_string();
            all_eps.push(KbEpisode {
                id: b.ep.clone(),
                slug: slug.clone(),
                show: b.show.clone(),
                show_slug: slug,
                title: b.title.clone(),
                date: String::new(),
                audio_url: String::new(),
            });
        }
    }
    for v in &input.vocab {
        if !v.episode_id.is_empty() && ep_index(&all_eps, &v.episode_id).is_none() {
            all_eps.push(KbEpisode {
                id: v.episode_id.clone(),
                slug: v.show_slug.clone(),
                show: v.show_slug.clone(),
                show_slug: v.show_slug.clone(),
                title: v.episode_title.clone(),
                date: String::new(),
                audio_url: String::new(),
            });
        }
    }
    let eps = &all_eps;

    // 每集要写的摘录 / 书签 / 生词
    let mut ep_excerpts: BTreeMap<String, Vec<&Excerpt>> = BTreeMap::new();
    for ex in &input.excerpts {
        if let Some(e) = ep_index(eps, &ex.ep) {
            ep_excerpts.entry(e.id.clone()).or_default().push(ex);
        }
    }
    let mut ep_bookmarks: BTreeMap<String, Vec<&Bookmark>> = BTreeMap::new();
    for b in &input.bookmarks {
        if let Some(e) = ep_index(eps, &b.ep) {
            ep_bookmarks.entry(e.id.clone()).or_default().push(b);
        }
    }
    let mut ep_vocab: BTreeMap<String, Vec<&VocabItem>> = BTreeMap::new();
    for v in &input.vocab {
        if let Some(e) = ep_index(eps, &v.episode_id) {
            ep_vocab.entry(e.id.clone()).or_default().push(v);
        }
    }

    let mut files: Vec<(String, String)> = Vec::new();
    let mut ep_stems: Vec<(String, String)> = Vec::new(); // (ep id, stem)

    // ---- 单集文件（只给有用户内容的集写正文） ----
    for ep in eps {
        let exs = ep_excerpts.get(&ep.id).cloned().unwrap_or_default();
        let bms = ep_bookmarks.get(&ep.id).cloned().unwrap_or_default();
        let vcs = ep_vocab.get(&ep.id).cloned().unwrap_or_default();
        if exs.is_empty() && bms.is_empty() && vcs.is_empty() {
            continue;
        }
        let stem = episode_stem(ep);
        ep_stems.push((ep.id.clone(), stem.clone()));
        let mut s = String::new();
        s.push_str("---\n");
        s.push_str(&format!("title: {}\n", yaml_quote(&ep.title)));
        s.push_str(&format!("show: {}\n", yaml_quote(&ep.show)));
        if !ep.date.is_empty() {
            s.push_str(&format!("date: {}\n", ep.date));
        }
        if !ep.audio_url.is_empty() {
            s.push_str(&format!("audio: {}\n", ep.audio_url.trim()));
        }
        s.push_str(&format!(
            "tags: [{}, podcast, {}]\n",
            root.replace(' ', "-"),
            file_stem(&ep.show_slug, 40).replace(' ', "-")
        ));
        s.push_str("---\n\n");
        s.push_str(&format!("# {}\n\n", md_escape_inline(&ep.title)));
        s.push_str(&format!("- 节目：{}\n", md_escape_inline(&ep.show)));
        if !ep.date.is_empty() {
            s.push_str(&format!("- 日期：{}\n", ep.date));
        }
        if !ep.audio_url.is_empty() {
            s.push_str(&format!("- 原声：[打开音频]({})\n", ep.audio_url.trim()));
        }
        s.push_str(&format!("- 知识库：[[{}]]\n", root));

        if !exs.is_empty() {
            let mut sorted = exs.clone();
            sorted.sort_by(|a, b| a.t.partial_cmp(&b.t).unwrap_or(std::cmp::Ordering::Equal));
            s.push_str(&format!("\n## 摘录（{}）\n", sorted.len()));
            for ex in sorted {
                s.push_str(&format!("\n### {}\n\n", clock_short(ex.t)));
                s.push_str(&format!("> {}\n\n", ex.text.replace('\n', "\n> ")));
                let span = if ex.end > ex.t {
                    format!(" – {}", clock_short(ex.end))
                } else {
                    String::new()
                };
                s.push_str(&format!(
                    "- 时间：{}{span}\n",
                    stamp_link(&ep.audio_url, ex.t)
                ));
            }
        }
        if !bms.is_empty() {
            let mut sorted = bms.clone();
            sorted.sort_by_key(|b| b.t);
            s.push_str(&format!("\n## 书签（{}）\n\n", sorted.len()));
            for b in sorted {
                let en = if b.en.is_empty() {
                    md_escape_inline(&b.title)
                } else {
                    md_escape_inline(&b.en)
                };
                s.push_str(&format!(
                    "- {} — {}\n",
                    stamp_link(&ep.audio_url, b.t as f32),
                    en
                ));
                if !b.zh.trim().is_empty() {
                    s.push_str(&format!("  - {}\n", md_escape_inline(&b.zh)));
                }
            }
        }
        if !vcs.is_empty() {
            s.push_str(&format!("\n## 生词（{}）\n\n", vcs.len()));
            for v in vcs {
                s.push_str(&vocab_bullet(v));
            }
        }
        files.push((format!("{root}/{stem}.md"), s));
    }

    // ---- 节目页：列出该节目所有有内容的单集 ----
    let mut shows: BTreeMap<String, (String, Vec<&KbEpisode>)> = BTreeMap::new();
    for ep in eps {
        let shown = !ep_excerpts.contains_key(&ep.id)
            && !ep_bookmarks.contains_key(&ep.id)
            && !ep_vocab.contains_key(&ep.id);
        if shown {
            continue;
        }
        let ent = shows
            .entry(ep.show_slug.clone())
            .or_insert_with(|| (ep.show.clone(), Vec::new()));
        ent.1.push(ep);
    }
    let mut show_links: Vec<String> = Vec::new();
    for (slug, (name, mut list)) in shows {
        list.sort_by(|a, b| b.date.cmp(&a.date));
        let stem = show_stem(&slug, &name);
        show_links.push(format!(
            "- [[{stem}|{}]] · {} 集\n",
            md_escape_inline(&name),
            list.len()
        ));
        let mut s = format!(
            "---\ntitle: {}\nshow_slug: {}\n---\n\n# {}\n\n返回 [[{}]]\n\n",
            yaml_quote(&name),
            yaml_quote(&slug),
            md_escape_inline(&name),
            root
        );
        for ep in list {
            let est = episode_stem(ep);
            let nx = ep_excerpts.get(&ep.id).map(|v| v.len()).unwrap_or(0);
            let nb = ep_bookmarks.get(&ep.id).map(|v| v.len()).unwrap_or(0);
            let nv = ep_vocab.get(&ep.id).map(|v| v.len()).unwrap_or(0);
            let mut bits = Vec::new();
            if nx > 0 {
                bits.push(format!("{nx} 摘录"));
            }
            if nb > 0 {
                bits.push(format!("{nb} 书签"));
            }
            if nv > 0 {
                bits.push(format!("{nv} 生词"));
            }
            let meta = if ep.date.is_empty() {
                bits.join(" · ")
            } else {
                format!("{} · {}", ep.date, bits.join(" · "))
            };
            s.push_str(&format!(
                "- [[{est}|{}]] — {}\n",
                md_escape_inline(&ep.title),
                meta
            ));
        }
        files.push((format!("{root}/{stem}.md"), s));
    }

    // ---- 生词本 ----
    if !input.vocab.is_empty() {
        let mut s = format!(
            "---\ntitle: 生词本\ntags: [{}, vocab]\n---\n\n# 生词本（{}）\n\n返回 [[{}]]\n",
            root.replace(' ', "-"),
            input.vocab.len(),
            root
        );
        let groups: [(&str, &str); 3] = [
            (crate::study::STATUS_LEARNING, "学习中"),
            (crate::study::STATUS_KNOWN, "已掌握"),
            (crate::study::STATUS_IGNORED, "已忽略"),
        ];
        for (st, label) in groups {
            let mut items: Vec<&VocabItem> = input
                .vocab
                .iter()
                .filter(|v| {
                    v.status == st || (v.status.is_empty() && st == crate::study::STATUS_LEARNING)
                })
                .collect();
            if items.is_empty() {
                continue;
            }
            items.sort_by_key(|a| a.word.to_lowercase());
            s.push_str(&format!("\n## {label}（{}）\n\n", items.len()));
            for v in items {
                s.push_str(&vocab_bullet(v));
                if let Some(ep) = ep_index(eps, &v.episode_id) {
                    // 该集可能因为没有任何内容没有单独成文，这里补一行出处说明
                    s.push_str(&format!("  - 出处：{}\n", vocab_link(ep, v.start)));
                } else if !v.episode_title.trim().is_empty() {
                    s.push_str(&format!(
                        "  - 出处：{} · `{}`\n",
                        md_escape_inline(&v.episode_title),
                        clock_short(v.start)
                    ));
                }
            }
        }
        files.push((format!("{root}/生词本.md"), s));
    }

    // ---- 笔记 ----
    if !input.notes.is_empty() {
        let mut s = format!(
            "---\ntitle: 笔记\ntags: [{}, notes]\n---\n\n# 笔记（{}）\n\n返回 [[{}]]\n",
            root.replace(' ', "-"),
            input.notes.len(),
            root
        );
        for n in &input.notes {
            s.push_str(&format!("\n## {}\n\n", md_escape_inline(&n.title)));
            let mut meta = Vec::new();
            if !n.show.trim().is_empty() {
                meta.push(n.show.trim().to_string());
            }
            if !n.at.trim().is_empty() {
                meta.push(n.at.trim().to_string());
            }
            if !meta.is_empty() {
                s.push_str(&format!("*{}*\n\n", meta.join(" · ")));
            }
            s.push_str(n.body.trim());
            s.push('\n');
        }
        files.push((format!("{root}/笔记.md"), s));
    }

    // ---- 索引 ----
    let mut idx = format!(
        "---\ntitle: 知识库\ntags: [{}, index]\n---\n\n# {} 知识库\n\n",
        root.replace(' ', "-"),
        root
    );
    if !input.now.trim().is_empty() {
        idx.push_str(&format!("导出于 {}\n\n", input.now.trim()));
    }
    idx.push_str(&format!(
        "- 单集 {} 篇 · 摘录 {} 条 · 书签 {} 条 · 生词 {} 个 · 笔记 {} 条\n",
        ep_stems.len(),
        input.excerpts.len(),
        input.bookmarks.len(),
        input.vocab.len(),
        input.notes.len()
    ));
    if !show_links.is_empty() {
        idx.push_str("\n## 节目\n\n");
        for l in show_links {
            idx.push_str(&l);
        }
    }
    if !ep_stems.is_empty() {
        idx.push_str("\n## 单集\n\n");
        for (id, stem) in &ep_stems {
            if let Some(ep) = ep_index(eps, id) {
                let mut meta = Vec::new();
                if !ep.date.is_empty() {
                    meta.push(ep.date.clone());
                }
                meta.push(md_escape_inline(&ep.show));
                idx.push_str(&format!(
                    "- [[{stem}|{}]] — {}\n",
                    md_escape_inline(&ep.title),
                    meta.join(" · ")
                ));
            }
        }
    }
    if !input.vocab.is_empty() || !input.notes.is_empty() {
        idx.push_str("\n## 其他\n\n");
        if !input.vocab.is_empty() {
            idx.push_str("- [[生词本]]\n");
        }
        if !input.notes.is_empty() {
            idx.push_str("- [[笔记]]\n");
        }
    }
    files.insert(0, (format!("{root}/index.md"), idx));

    files
}

/// 生词本 → Anki（或任意表格软件）可导入的 TSV：每行一个词，Tab 分隔，无表头。
/// 列：`word, phonetic, meaning, example, example_zh, status, episode_title, start(秒), start(mm:ss)`。
/// 单元格里的 Tab / 换行压成空格，避免列错位。
pub fn vocab_tsv(vocab: &[VocabItem]) -> String {
    fn cell(s: &str) -> String {
        s.replace(['\t', '\r', '\n'], " ").trim().to_string()
    }
    let mut out = String::new();
    for v in vocab {
        let start = format!("{}", v.start.max(0.).round() as u64);
        let cols = [
            cell(&v.word),
            cell(&v.phonetic),
            cell(&v.meaning),
            cell(&v.example),
            cell(&v.example_zh),
            cell(&v.status),
            cell(&v.episode_title),
            start,
            clock_short(v.start),
        ];
        out.push_str(&cols.join("\t"));
        out.push('\n');
    }
    out
}

fn vocab_bullet(v: &VocabItem) -> String {
    let mut line = format!("- **{}**", md_escape_inline(&v.word));
    if !v.phonetic.trim().is_empty() {
        line.push_str(&format!(" `{}`", md_escape_inline(&v.phonetic)));
    }
    if !v.meaning.trim().is_empty() {
        line.push_str(&format!(" {}", md_escape_inline(&v.meaning)));
    }
    if !v.root_breakdown.trim().is_empty() {
        line.push_str(&format!(
            "（词根：{} {}）",
            v.root_breakdown.trim(),
            v.root_meaning.trim()
        ));
    }
    line.push('\n');
    if !v.example.trim().is_empty() {
        line.push_str(&format!("  - 例句：{}\n", md_escape_inline(&v.example)));
    }
    if !v.example_zh.trim().is_empty() {
        line.push_str(&format!("  - 译文：{}\n", md_escape_inline(&v.example_zh)));
    }
    if !v.memory_hook.trim().is_empty() {
        line.push_str(&format!("  - 记忆：{}\n", md_escape_inline(&v.memory_hook)));
    }
    line
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ep(id: &str, title: &str) -> KbEpisode {
        KbEpisode {
            id: id.into(),
            slug: "the-daily".into(),
            show: "The Daily".into(),
            show_slug: "the-daily".into(),
            title: title.into(),
            date: "2026-12-01".into(),
            audio_url: "https://example.com/a.mp3".into(),
        }
    }

    #[test]
    fn builds_obsidian_friendly_files_with_backlinks() {
        let mut v = VocabItem::new("Resilient", 1);
        v.phonetic = "/rɪˈzɪliənt/".into();
        v.meaning = "有韧性的".into();
        v.example = "Kids are resilient.".into();
        v.episode_id = "ep-1".into();
        v.episode_title = "A Title".into();
        v.start = 754.;
        v.status = "learning".into();
        let input = KbInput {
            root: "MyTranscript".into(),
            now: "2026-12-19 06:00".into(),
            episodes: vec![ep("ep-1", "A Title"), ep("ep-2", "No Content")],
            excerpts: vec![Excerpt {
                ep: "ep-1".into(),
                title: "A Title".into(),
                show_name: "The Daily".into(),
                t: 754.,
                end: 770.,
                text: "Hello world.".into(),
                ..Default::default()
            }],
            bookmarks: vec![Bookmark {
                ep: "ep-1".into(),
                t: 12,
                en: "First line.".into(),
                zh: "第一句".into(),
                ..Default::default()
            }],
            notes: vec![KbNote {
                title: "想法".into(),
                body: "值得再看".into(),
                show: "The Daily".into(),
                at: "2026-12-19".into(),
            }],
            vocab: vec![v],
        };
        let files = build(&input);
        let map: BTreeMap<_, _> = files.into_iter().collect();

        let idx = map.get("MyTranscript/index.md").expect("index");
        assert!(idx.contains("单集 1 篇 · 摘录 1 条 · 书签 1 条 · 生词 1 个 · 笔记 1 条"));
        assert!(idx.contains("[[生词本]]"));
        assert!(idx.contains("[[笔记]]"));

        let ep_stem = episode_stem(&ep("ep-1", "A Title"));
        let body = map
            .get(&format!("MyTranscript/{ep_stem}.md"))
            .expect("episode file");
        assert!(body.contains("title: \"A Title\""));
        assert!(body.contains("[12:34](https://example.com/a.mp3#t=754)"));
        assert!(body.contains("> Hello world."));
        assert!(body.contains("## 书签（1）"));
        assert!(body.contains("第一句"));
        assert!(!map.contains_key(&format!(
            "MyTranscript/{}.md",
            episode_stem(&ep("ep-2", "No Content"))
        )));

        let vocab = map.get("MyTranscript/生词本.md").expect("vocab");
        assert!(vocab.contains("## 学习中（1）"));
        assert!(vocab.contains("**Resilient** `/rɪˈzɪliənt/` 有韧性的"));
        assert!(vocab.contains(&format!("[[{ep_stem}|A Title]]")));
        assert!(vocab.contains("#t=754"));

        let notes = map.get("MyTranscript/笔记.md").expect("notes");
        assert!(notes.contains("## 想法"));
        assert!(notes.contains("值得再看"));
    }

    #[test]
    fn sanitizes_file_names_and_hashes_keep_duplicates_apart() {
        assert_eq!(
            file_stem("a/b\\c:d*e?f\"g<h>i|j", 60),
            "a-b-c-d-e-f-g-h-i-j"
        );
        assert_eq!(file_stem("   ...   ", 10), "未命名");
        assert_eq!(file_stem(&"长".repeat(80), 10).chars().count(), 10);
        let a = episode_stem(&ep("ep-1", "Same / Title"));
        let b = episode_stem(&ep("ep-2", "Same / Title"));
        assert_ne!(a, b);
        assert!(!a.contains('/') || a.starts_with("单集/"));
        assert_eq!(a.matches('/').count(), 1);
        assert_eq!(clock_short(754.), "12:34");
        assert_eq!(clock_short(3723.), "1:02:03");
    }

    #[test]
    fn episode_stem_handles_multibyte_dates() {
        let mut e = ep("ep-cn", "中文日期");
        e.date = "二〇二六年十一月十三日".into();
        let stem = episode_stem(&e);
        assert!(stem.starts_with("单集/二〇二六年十一月十三-"));
    }

    #[test]
    fn vocab_tsv_is_one_word_per_line_with_sanitized_cells() {
        let mut a = VocabItem::new("Resilient", 1);
        a.phonetic = "/rɪˈzɪliənt/".into();
        a.meaning = "有韧性的\n耐用的".into();
        a.example = "Kids\tare resilient.".into();
        a.example_zh = "孩子有韧性".into();
        a.episode_title = "A Title".into();
        a.start = 754.;
        let b = VocabItem::new("ephemeral", 2);
        let tsv = vocab_tsv(&[a, b]);
        let lines: Vec<&str> = tsv.lines().collect();
        assert_eq!(lines.len(), 2);
        assert_eq!(
            lines[0],
            "Resilient\t/rɪˈzɪliənt/\t有韧性的 耐用的\tKids are resilient.\t孩子有韧性\tlearning\tA Title\t754\t12:34"
        );
        assert!(lines[1].starts_with("ephemeral\t"));
        assert!(lines.iter().all(|l| l.split('\t').count() == 9));
    }

    #[test]
    fn show_page_groups_episodes_with_content_only() {
        let input = KbInput {
            root: "KB".into(),
            episodes: vec![ep("ep-1", "One"), ep("ep-2", "Two")],
            bookmarks: vec![Bookmark {
                ep: "ep-1".into(),
                t: 5,
                title: "One".into(),
                ..Default::default()
            }],
            ..Default::default()
        };
        let files: BTreeMap<_, _> = build(&input).into_iter().collect();
        let show = files
            .iter()
            .find(|(k, _)| k.starts_with("KB/节目/"))
            .map(|(_, v)| v.clone())
            .expect("show page");
        assert!(show.contains("One"));
        assert!(!show.contains("Two"));
        assert!(show.contains("1 书签"));
        // 没有内容的两集不生成单集文件，但索引仍只有 1 篇
        let idx = files.get("KB/index.md").unwrap();
        assert!(idx.contains("单集 1 篇"));
    }
}
