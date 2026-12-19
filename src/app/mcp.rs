//! 本地 MCP / API 动作队列：`mcp` 命令行把 `add_excerpt` / `play_episode` 追加到
//! `<state_dir>/mcp-outbox.jsonl`，桌面端每秒轮询一次并真正执行（落盘摘录 / 切集播放）。

use crate::app::*;
use crate::data::Episode;
use crate::store::{EXCERPT_MAX, Excerpt};

impl AppState {
    pub(crate) fn find_ep_any(&self, id: &str) -> Option<Episode> {
        self.library
            .episodes()
            .iter()
            .chain(self.library.queue().iter())
            .chain(self.library.catalog().episodes.iter())
            .find(|e| e.id == id)
            .cloned()
    }

    /// 把 MCP 投递的一段话收进摘录本（文字为空时按时间点取最近一句字幕）。
    fn mcp_add_excerpt(&mut self, ep_id: &str, at: f32, text: &str) -> bool {
        let Some(ep) = self.find_ep_any(ep_id) else {
            return false;
        };
        let mut body = text.trim().to_string();
        if body.is_empty() {
            let doc = crate::transcript::cached(&ep);
            if let Some(d) = doc
                && let Some(c) = d
                    .cues
                    .iter()
                    .min_by(|a, b| (a.t - at as f64).abs().total_cmp(&(b.t - at as f64).abs()))
            {
                body = c.en.clone();
            }
        }
        if body.is_empty() {
            body = format!(
                "{}（{}）",
                ep.title,
                crate::app::soundbite::clock_label(at.max(0.) as u32)
            );
        }
        let id = format!("dst-mcp-{:x}", crate::word::now_ms());
        let card = Excerpt {
            id,
            show: ep.slug.clone(),
            show_name: ep.show.clone(),
            ep: ep.id.clone(),
            title: ep.title.clone(),
            t: at.max(0.),
            end: at.max(0.) + 4.,
            text: body,
            at: crate::word::now_ms(),
            clip: String::new(),
        };
        self.library.excerpts_mut().insert(0, card);
        self.library.excerpts_mut().truncate(EXCERPT_MAX);
        self.save();
        true
    }

    /// 轮询 `mcp-outbox.jsonl`（1 秒节流）。返回是否改了可见状态。
    pub(crate) fn poll_mcp_outbox(&mut self, cx: &mut Context<Self>) -> bool {
        let now = std::time::Instant::now();
        if self.rt.mcp_at().is_some_and(|t| now < t) {
            return false;
        }
        *self.rt.mcp_at_mut() = Some(now + std::time::Duration::from_secs(1));
        let path = crate::store::dir().join("mcp-outbox.jsonl");
        let Ok(raw) = std::fs::read_to_string(&path) else {
            return false;
        };
        if raw.trim().is_empty() {
            return false;
        }
        let _ = std::fs::remove_file(&path);
        let mut dirty = false;
        for line in raw.lines() {
            let Ok(v) = serde_json::from_str::<serde_json::Value>(line) else {
                continue;
            };
            let ep_id = v.get("episode").and_then(|x| x.as_str()).unwrap_or("");
            match v.get("action").and_then(|x| x.as_str()).unwrap_or("") {
                "play_episode" => {
                    if let Some(ep) = self.find_ep_any(ep_id) {
                        self.start_episode_at(&ep, 0.);
                        self.toast(format!("MCP：播放「{}」", short(&ep.title, 18)), cx);
                        dirty = true;
                    }
                }
                "add_excerpt" => {
                    let at = v.get("at").and_then(|x| x.as_f64()).unwrap_or(0.) as f32;
                    let text = v.get("text").and_then(|x| x.as_str()).unwrap_or("");
                    if self.mcp_add_excerpt(ep_id, at, text) {
                        let n = self.library.excerpts().len();
                        self.toast(format!("MCP：已收进摘录本 · 共 {n} 条"), cx);
                        dirty = true;
                    }
                }
                _ => {}
            }
        }
        dirty
    }
}
