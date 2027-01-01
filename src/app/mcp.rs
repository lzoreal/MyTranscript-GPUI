//! 本地 MCP / API 动作队列：`mcp` 命令行把 `add_excerpt` / `play_episode` 追加到
//! `<state_dir>/mcp-outbox.jsonl`，桌面端每秒轮询一次并真正执行（落盘摘录 / 切集播放）。

use crate::app::*;
use crate::data::Episode;
use crate::store::{EXCERPT_MAX, Excerpt};

/// 从 outbox JSONL 里解析出来的一条动作。纯解析，便于单测。
#[derive(Debug, PartialEq)]
enum OutboxAction {
    PlayEpisode(String),
    AddExcerpt {
        episode: String,
        at: f32,
        text: String,
    },
    Unknown(String),
}

/// 逐行解析 outbox；空白行与坏 JSON 直接跳过，缺字段走默认值（与线上行为一致）。
fn parse_outbox(raw: &str) -> Vec<OutboxAction> {
    let mut out = Vec::new();
    for line in raw.lines() {
        let Ok(v) = serde_json::from_str::<serde_json::Value>(line) else {
            continue;
        };
        let ep_id = v.get("episode").and_then(|x| x.as_str()).unwrap_or("");
        let action = v.get("action").and_then(|x| x.as_str()).unwrap_or("");
        match action {
            "play_episode" => out.push(OutboxAction::PlayEpisode(ep_id.to_string())),
            "add_excerpt" => out.push(OutboxAction::AddExcerpt {
                episode: ep_id.to_string(),
                at: v.get("at").and_then(|x| x.as_f64()).unwrap_or(0.) as f32,
                text: v
                    .get("text")
                    .and_then(|x| x.as_str())
                    .unwrap_or("")
                    .to_string(),
            }),
            other => out.push(OutboxAction::Unknown(if other.is_empty() {
                "（缺少 action）".to_string()
            } else {
                other.to_string()
            })),
        }
    }
    out
}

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
        let base = format!("dst-mcp-{:x}", crate::word::now_ms());
        let mut id = base.clone();
        let mut n = 1usize;
        while self.library.excerpts().iter().any(|e| e.id == id) {
            id = format!("{base}-{n}");
            n += 1;
        }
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
        let dir = crate::store::dir();
        let path = dir.join("mcp-outbox.jsonl");
        // 先原子改名再读：mcp.exe 可能在我们 read 之后、remove 之前追加新动作，
        // 直接 remove 会把那条新动作一起删掉。改名后新追加会落到新的 outbox，下次轮询再处理。
        let work = dir.join(format!(
            "mcp-outbox.reading-{}.jsonl",
            crate::word::now_ms()
        ));
        if std::fs::rename(&path, &work).is_err() {
            return false;
        }
        let Ok(raw) = std::fs::read_to_string(&work) else {
            // 读失败：尽量把队列放回去，不吞动作；若期间已有新 outbox 就留给下次。
            if !path.exists() {
                let _ = std::fs::rename(&work, &path);
            } else {
                let _ = std::fs::remove_file(&work);
            }
            return false;
        };
        let _ = std::fs::remove_file(&work);
        if raw.trim().is_empty() {
            return false;
        }
        let mut dirty = false;
        let mut missing: Option<String> = None;
        let mut unknown: Option<String> = None;
        let mut disabled: Option<&'static str> = None;
        for act in parse_outbox(&raw) {
            match act {
                OutboxAction::PlayEpisode(ep_id) => {
                    if self.find_ep_any(&ep_id).is_none() {
                        missing = Some(ep_id);
                        continue;
                    }
                    if let Some(ep) = self.find_ep_any(&ep_id) {
                        self.start_episode_at(&ep, 0.);
                        self.toast(format!("MCP：播放「{}」", short(&ep.title, 18)), cx);
                        dirty = true;
                    }
                }
                OutboxAction::AddExcerpt { episode, at, text } => {
                    if self.find_ep_any(&episode).is_none() {
                        missing = Some(episode);
                        continue;
                    }
                    if !self.plugin_on("distill") {
                        disabled = Some("随手摘录");
                        continue;
                    }
                    if self.mcp_add_excerpt(&episode, at, &text) {
                        let n = self.library.excerpts().len();
                        self.toast(format!("MCP：已收进摘录本 · 共 {n} 条"), cx);
                        dirty = true;
                    }
                }
                OutboxAction::Unknown(action) => {
                    unknown = Some(action);
                }
            }
        }
        if let Some(ep) = missing {
            self.toast(
                format!("MCP：找不到单集「{}」，动作已忽略。", short(&ep, 24)),
                cx,
            );
        }
        if let Some(action) = unknown {
            self.toast(format!("MCP：不支持的动作「{action}」，已忽略。"), cx);
        }
        if let Some(name) = disabled {
            self.toast(
                format!("MCP：「{name}」插件已停用，动作已忽略（设置 → 插件 可启用）。"),
                cx,
            );
        }
        dirty
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_outbox_keeps_order_and_skips_garbage() {
        let raw = concat!(
            "\n",
            "not json\n",
            r#"{"action":"play_episode","episode":"ep-1"}"#,
            "\n",
            r#"{"action":"add_excerpt","episode":"ep-2","at":12.5,"text":"重点"}"#,
            "\n",
            r#"{"action":"bogus","episode":"ep-3"}"#,
            "\n",
        );
        assert_eq!(
            parse_outbox(raw),
            vec![
                OutboxAction::PlayEpisode("ep-1".into()),
                OutboxAction::AddExcerpt {
                    episode: "ep-2".into(),
                    at: 12.5,
                    text: "重点".into(),
                },
                OutboxAction::Unknown("bogus".into()),
            ]
        );
    }

    #[test]
    fn parse_outbox_defaults_and_missing_action() {
        let raw = concat!(
            r#"{"action":"add_excerpt","episode":"ep-1"}"#,
            "\n",
            r#"{"episode":"ep-2"}"#,
            "\n",
            r#"{"action":"play_episode"}"#,
        );
        assert_eq!(
            parse_outbox(raw),
            vec![
                OutboxAction::AddExcerpt {
                    episode: "ep-1".into(),
                    at: 0.,
                    text: String::new(),
                },
                OutboxAction::Unknown("（缺少 action）".into()),
                OutboxAction::PlayEpisode(String::new()),
            ]
        );
    }

    #[test]
    fn parse_outbox_empty_input() {
        assert!(parse_outbox("").is_empty());
        assert!(parse_outbox("\n\n").is_empty());
    }
}
