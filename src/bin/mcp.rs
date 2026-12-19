//! `mcp` —— MyTranscript 本地 MCP 服务器（JSON-RPC 2.0 over stdio）。
//!
//! 用法：让外部 AI 客户端以 stdio 方式启动本可执行文件即可，例如：
//! `{"command":"D:\\gpui-target\\debug\\mcp.exe","args":[]}`。
//! 读 `%LOCALAPPDATA%\\myt-gpui\\state.json`、目录与文字稿缓存；写动作
//! （`add_excerpt` / `play_episode`）追加到 `mcp-outbox.jsonl`，桌面端运行时每秒
//! 轮询一次并真正执行。

use gpui_probe::store;
use gpui_probe::transcript;
use mt_core::mcp::{self, McpBackend};
use mt_core::models::Episode;
use serde_json::{Value, json};
use std::collections::HashMap;
use std::io::{BufRead, Write};
use std::path::PathBuf;

struct FsBackend {
    episodes: Vec<Episode>,
    subs: Vec<(String, String)>,
    transcripts: HashMap<String, Vec<(f64, f64, String, String)>>,
    excerpt_json: Value,
    notes_json: Value,
    outbox: PathBuf,
}

impl FsBackend {
    fn load() -> Self {
        let saved = store::load().unwrap_or_default();
        let cat = gpui_probe::data::load();
        let episodes: Vec<Episode> = cat.episodes.clone();
        let mut subs: Vec<(String, String)> = Vec::new();
        for slug in &saved.subscribed {
            let name = cat
                .show(slug)
                .map(|s| s.name.clone())
                .or_else(|| {
                    episodes
                        .iter()
                        .find(|e| &e.slug == slug)
                        .map(|e| e.show.clone())
                })
                .unwrap_or_else(|| slug.clone());
            subs.push((slug.clone(), name));
        }
        // 装载所有已缓存文字稿：transcripts/<id>.json
        let mut transcripts: HashMap<String, Vec<(f64, f64, String, String)>> = HashMap::new();
        let tdir = store::dir().join("transcripts");
        if let Ok(rd) = std::fs::read_dir(&tdir) {
            for ent in rd.flatten() {
                let p = ent.path();
                if p.extension().and_then(|x| x.to_str()) != Some("json") {
                    continue;
                }
                let Some(id) = p.file_stem().and_then(|x| x.to_str()) else {
                    continue;
                };
                if let Some(doc) = transcript::cached_by_id(id)
                    && !doc.cues.is_empty()
                {
                    transcripts.insert(
                        id.to_string(),
                        doc.cues
                            .iter()
                            .map(|c| (c.t, c.t, c.en.clone(), c.zh.clone().unwrap_or_default()))
                            .collect(),
                    );
                }
            }
        }
        let outbox = store::dir().join("mcp-outbox.jsonl");
        Self {
            episodes,
            subs,
            transcripts,
            excerpt_json: serde_json::to_value(&saved.excerpts).unwrap_or(json!([])),
            notes_json: serde_json::to_value(&saved.notes).unwrap_or(json!([])),
            outbox,
        }
    }

    fn queue_action(&self, action: Value) -> Result<Value, String> {
        if let Some(parent) = self.outbox.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        let mut f = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(&self.outbox)
            .map_err(|e| format!("写动作队列失败：{e}"))?;
        writeln!(f, "{action}").map_err(|e| format!("写动作队列失败：{e}"))?;
        Ok(json!({ "queued": true, "outbox": self.outbox.display().to_string(), "action": action }))
    }

    fn find(&self, id: &str) -> Option<&Episode> {
        self.episodes.iter().find(|e| e.id == id)
    }
}

impl McpBackend for FsBackend {
    fn list_subscriptions(&self) -> Value {
        Value::Array(
            self.subs
                .iter()
                .map(|(slug, name)| {
                    let n = self.episodes.iter().filter(|e| &e.slug == slug).count();
                    json!({ "slug": slug, "show": name, "episodes": n })
                })
                .collect(),
        )
    }

    fn search_transcripts(&self, query: &str, episode: Option<&str>, limit: usize) -> Value {
        mcp::search_json(&self.episodes, &self.transcripts, query, episode, limit)
    }

    fn get_episode(&self, id: &str) -> Option<Value> {
        let ep = self.find(id)?;
        let has_doc = self.transcripts.contains_key(id);
        let cues = self.transcripts.get(id).map(|c| c.len()).unwrap_or(0);
        Some(json!({
            "id": ep.id,
            "show": ep.show,
            "slug": ep.slug,
            "title": ep.title,
            "date": ep.date,
            "seconds": ep.seconds,
            "desc": ep.desc,
            "audio_url": ep.audio_url,
            "has_transcript": has_doc,
            "cues": cues,
        }))
    }

    fn get_transcript(&self, id: &str, start: Option<f64>, end: Option<f64>) -> Option<Value> {
        let ep = self.find(id)?;
        let cues = self.transcripts.get(id)?;
        let segs: Vec<Value> = cues
            .iter()
            .filter(|(t, _, _, _)| start.is_none_or(|s| *t >= s) && end.is_none_or(|e| *t <= e))
            .map(|(t, _, en, zh)| {
                json!({
                    "start": t,
                    "clock": mt_core::ask::clock_label(*t),
                    "text": en,
                    "zh": zh,
                })
            })
            .collect();
        Some(json!({
            "id": ep.id,
            "title": ep.title,
            "show": ep.show,
            "cues": segs,
        }))
    }

    fn get_notes(&self, limit: usize) -> Value {
        let ex = self
            .excerpt_json
            .as_array()
            .map(|a| a.iter().take(limit).cloned().collect::<Vec<_>>())
            .unwrap_or_default();
        let notes = self
            .notes_json
            .as_array()
            .map(|a| a.iter().take(limit).cloned().collect::<Vec<_>>())
            .unwrap_or_default();
        json!({ "excerpts": ex, "notes": notes })
    }

    fn add_excerpt(&mut self, episode: &str, at: f64, text: &str) -> Result<Value, String> {
        if self.find(episode).is_none() {
            return Err(format!("找不到单集 {episode}"));
        }
        self.queue_action(json!({
            "action": "add_excerpt",
            "episode": episode,
            "at": at,
            "text": text,
        }))
    }

    fn play_episode(&mut self, episode: &str) -> Result<Value, String> {
        if self.find(episode).is_none() {
            return Err(format!("找不到单集 {episode}"));
        }
        self.queue_action(json!({ "action": "play_episode", "episode": episode }))
    }
}

fn main() {
    let mut be = FsBackend::load();
    let stdin = std::io::stdin();
    let mut out = std::io::stdout().lock();
    for line in stdin.lock().lines().map_while(Result::ok) {
        if let Some(resp) = mcp::handle_line(&line, &mut be) {
            let _ = writeln!(out, "{resp}");
            let _ = out.flush();
        }
    }
}
