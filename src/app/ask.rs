//! 单集页「本集问答」（真壳 `builtin-plugins/ask`）：本地检索原话 + 复用 AI 学英语的 Key 让模型作答。
//!
//! 规格来源 `builtin-plugins/ask/main.js`：
//! - 「检索原话」纯本地（`mt_core::ask::search`），命中行高亮 + 点行 seek 到 `start - 0.4`，toast「跳到 m:ss」。
//! - 「AI 回答」先取 8 段原话（`pick_context`，命中行 + 下一句），再 `ASK_SYSTEM` + `build_prompt` 交给模型；
//!   回答里的 `[m:ss]` 渲成可点引用。
//! - 四套空态文案与真壳逐字一致（无稿 / 未配置 / 无依据 / 无命中）。

use crate::app::*;
use mt_core::ask::{self, Hit};

/// 面板状态（不进存档：换集就重置）。
#[derive(Clone, Debug, Default)]
pub struct AskPanel {
    /// 面板当前绑定的集 id（换集后旧结果不能留在页面上）
    pub ep: String,
    pub hits: Vec<Hit>,
    /// 已经检索过一次（决定是否显示「没有找到相关原话」）
    pub searched: bool,
    pub answer: String,
    pub error: Option<String>,
    pub busy: bool,
    /// 防抖代号：每次输入 +1，定时任务醒来时代号不对就放弃（真壳 `clearTimeout`）
    pub seq: u64,
}

impl AskPanel {
    pub fn reset_for(&mut self, ep: &str) {
        if self.ep == ep {
            return;
        }
        *self = AskPanel {
            ep: ep.to_string(),
            ..Default::default()
        };
    }
}

impl AppState {
    /// 当前这一集的文字稿，转成 ask 需要的四元组（start, end, text, zh）。
    fn ask_cues(&self) -> Vec<(f64, f64, String, String)> {
        match self.rt.doc.as_ref() {
            Some(d) if !d.cues.is_empty() => d
                .cues
                .iter()
                .map(|c| (c.t, c.t, c.en.clone(), c.zh.clone().unwrap_or_default()))
                .collect(),
            _ => Vec::new(),
        }
    }

    fn ask_q(&self) -> String {
        self.ui.ask_input.trim().to_string()
    }

    /// 把面板绑到当前这一集：否则首帧 `reset_for` 会抹掉刚拿到的结果。
    fn ask_bind(&mut self) {
        if let Some(ep) = self.current_episode() {
            let id = ep.id.clone();
            self.ui.ask.reset_for(&id);
        }
    }

    /// 输入框防抖：真壳 `input.oninput` 里 `setTimeout(doSearch, 350)`。
    /// 用一次性定时任务而不是 tick 轮询——输入停顿后只跑一次检索。
    pub fn ask_schedule(&mut self, cx: &mut Context<Self>) {
        self.ui.ask.seq += 1;
        let seq = self.ui.ask.seq;
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(std::time::Duration::from_millis(350))
                .await;
            let _ = this.update(cx, |this, cx| {
                if this.ui.ask.seq != seq {
                    return;
                }
                if this.ask_q().is_empty() {
                    this.ui.ask.hits.clear();
                    this.ui.ask.searched = false;
                    cx.notify();
                    return;
                }
                this.ask_search(cx);
            });
        })
        .detach();
    }

    /// 「检索原话」。
    pub fn ask_search(&mut self, cx: &mut Context<Self>) {
        self.ask_bind();
        let cues = self.ask_cues();
        self.ui.ask.searched = true;
        if cues.is_empty() {
            self.ui.ask.hits.clear();
            cx.notify();
            return;
        }
        let q = self.ask_q();
        if q.is_empty() {
            self.ui.ask.hits.clear();
            cx.notify();
            return;
        }
        let hits = ask::search(&cues, &q);
        crate::log_debug!(
            "ask",
            "检索「{q}」命中 {} 段（cues={}）",
            hits.len(),
            cues.len()
        );
        self.ui.ask.hits = hits.into_iter().take(6).collect();
        cx.notify();
    }

    /// 「AI 回答」：先挑 8 段原话，再让模型按 ASK_SYSTEM 作答。
    pub fn ask_ai(&mut self, cx: &mut Context<Self>) {
        if self.ui.ask.busy {
            return;
        }
        self.ask_bind();
        let cues = self.ask_cues();
        if cues.is_empty() {
            cx.notify();
            return;
        }
        let q = self.ask_q();
        if q.is_empty() {
            self.toast("先写一个问题。", cx);
            return;
        }
        if !self.study_ready() {
            let model = self.study_model();
            self.ui.ask.answer = if model.is_empty() {
                "还没配置 AI。问答和「AI 学英语」共用同一份 API Key 与模型配置。".to_string()
            } else {
                format!(
                    "还没配置 AI。问答和「AI 学英语」共用同一份 API Key 与模型配置。（当前模型：{model}）"
                )
            };
            self.ui.ask.error = Some("setup".into());
            cx.notify();
            return;
        }
        let hits = ask::pick_context(&cues, &q, ask::ASK_TOP);
        if hits.is_empty() {
            // 真壳命中为空时直接给「模型没有依据可讲」，不再叠一句「没有找到相关原话」
            self.ui.ask.searched = false;
            self.ui.ask.hits.clear();
            self.ui.ask.answer =
                "文字稿里没有和这个问题相关的原话，模型没有依据可讲。换个说法再问。".to_string();
            self.ui.ask.error = None;
            cx.notify();
            return;
        }
        self.ui.ask.searched = true;
        self.ui.ask.hits = hits.iter().take(8).cloned().collect();
        let cfg = self.llm_config();
        let prompt = ask::build_prompt(&q, &hits);
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.ask_rx = Some(rx);
        self.ui.ask.busy = true;
        self.ui.ask.answer = String::new();
        self.ui.ask.error = None;
        crate::log_info!("ask", "问答「{q}」送 {} 段原话", hits.len());
        crate::task::spawn("ask-run", move || {
            let r = crate::ai::chat(&cfg, ask::ASK_SYSTEM, &prompt).map_err(|e| e.to_string());
            let _ = tx.send(r);
        });
        cx.notify();
    }

    /// tick 里收模型回答。
    pub fn ask_poll(&mut self) -> bool {
        let got = match self.rt.ask_rx.as_ref() {
            Some(rx) => rx.try_recv().ok(),
            None => None,
        };
        let Some(r) = got else {
            return false;
        };
        self.rt.ask_rx = None;
        self.ui.ask.busy = false;
        match r {
            Ok(text) => {
                crate::log_info!("ask", "回答 {} 字", text.chars().count());
                self.ui.ask.answer = text;
                self.ui.ask.error = None;
            }
            Err(e) => {
                crate::log_warn!("ask", "回答失败：{e}");
                self.ui.ask.answer = format!("回答失败：{e}");
                self.ui.ask.error = Some("api".into());
            }
        }
        true
    }

    /// 点命中行 / 引用：seek 到时间点（真壳 `jumpTo`：`max(0, at - 0.4)`）。
    pub fn ask_jump(&mut self, at: f64, cx: &mut Context<Self>) {
        self.set_elapsed((at - 0.4).max(0.) as f32);
        self.toast(format!("跳到 {}", ask::clock_label(at)), cx);
        cx.notify();
    }
}
