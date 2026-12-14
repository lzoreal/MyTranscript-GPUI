//! AI 学英语的**网络侧动作**：当前句分析、问答、整集总结。
//!
//! 每个动作都是「查缓存 → 置忙 → 起线程 → 回主线程由 tick 收结果」的四步，
//! 和 `tr_prime` / `transcribe_current` 同一套范式。页面只读 `ui.study_ai`。

use crate::app::*;
use crate::ai::LlmConfig;
use crate::state::ui::{AiCard, AiEpisode, AskTurn};
use gpui::Context;
use mt_core::study_ai;

impl AppState {
    /// 一次对话的四件套（真壳 `studyRuntime().config()`）。
    pub fn llm_config(&self) -> LlmConfig {
        LlmConfig {
            provider: self.prefs.ai_provider.clone(),
            endpoint: self.prefs.ai_base.clone(),
            key: self.prefs.ai_key.clone(),
            model: self.prefs.ai_model.clone(),
        }
    }

    /// 讲解语言名（真壳 `studyLangName()`）：0 简中 / 1 繁中 / 2 English。
    pub fn study_lang_name(&self) -> &'static str {
        study_ai::lang_name(match self.prefs.study_lang.min(2) {
            1 => "zh-TW",
            2 => "en",
            _ => "zh-CN",
        })
    }

    /// 真正要发的模型名：留空就落到服务商默认（真壳设置面默认也填好）。
    pub fn study_model(&self) -> String {
        let m = self.prefs.ai_model.trim();
        if !m.is_empty() {
            return m.to_string();
        }
        mt_core::llm::provider(&self.prefs.ai_provider)
            .map(|x| x.model.to_string())
            .unwrap_or_default()
    }

    /// 真壳 `studyReady()`：Key 必填；自定义服务商还得填地址；模型可落到服务商默认。
    pub fn study_ready(&self) -> bool {
        let p = self.prefs.ai_provider.trim();
        !self.prefs.ai_key.trim().is_empty()
            && !self.study_model().is_empty()
            && (p != "custom" || !self.prefs.ai_base.trim().is_empty())
    }

    /// 当前句的缓存键 `epId:ci:hash(句子)`（真壳 `currentKey`）。
    pub fn study_card_key(&self) -> Option<(String, usize)> {
        let ep = self.current_episode()?.id.clone();
        let cues = self.rt.doc.as_ref()?.cues.clone();
        if cues.is_empty() {
            return None;
        }
        let ci = self.cue_index_at(self.library.elapsed)?;
        let text = cues.get(ci).map(|c| c.en.clone()).unwrap_or_default();
        Some((
            format!("{ep}:{ci}:{}", mt_core::hash::hash_key(&text)),
            ci,
        ))
    }

    /// 「分析当前句」：点一次发一次（`force` 为假且有缓存时直接复用）。
    pub fn study_analyze_current(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some((key, ci)) = self.study_card_key() else {
            self.toast("这一集还没有文字稿", cx);
            return;
        };
        if self.ui.study_ai.card.busy {
            return;
        }
        if !force && self.ui.study_ai.card.at(&key).is_some() {
            cx.notify();
            return;
        }
        if !self.study_ready() {
            self.ui.study_ai.card = AiCard {
                key: key.clone(),
                busy: false,
                error: Some(
                    "请先在「设置 → AI 学英语」填写 API Key 和模型。".to_string(),
                ),
                data: None,
            };
            cx.notify();
            return;
        }
        let cues = self.rt.doc.as_ref().map(|d| d.cues.clone()).unwrap_or_default();
        let target = cues.get(ci).map(|c| c.en.clone()).unwrap_or_default();
        let prev = if ci > 0 {
            cues.get(ci - 1).map(|c| c.en.clone()).unwrap_or_default()
        } else {
            String::new()
        };
        let next = cues.get(ci + 1).map(|c| c.en.clone()).unwrap_or_default();
        let (show, episode) = self
            .current_episode()
            .map(|e| (e.show.clone(), e.title.clone()))
            .unwrap_or_default();
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_card_rx = Some(rx);
        self.ui.study_ai.card = AiCard {
            key: key.clone(),
            busy: true,
            error: None,
            data: None,
        };
        std::thread::spawn(move || {
            let system = study_ai::current_system(&lang);
            let user = study_ai::current_user(&target, &prev, &next, &show, &episode);
            let r = crate::ai::chat(&cfg, &system, &user)
                .map(|raw| study_ai::parse_current(&raw))
                .map_err(|e| e.to_string());
            let _ = tx.send((key, r));
        });
        cx.notify();
    }

    /// 「问答」：把问题塞进 thread 立刻渲染，结果回来后填这一轮。
    pub fn study_ask(&mut self, question: &str, cx: &mut Context<Self>) {
        let q = question.trim().to_string();
        if q.is_empty() || self.ui.study_ai.ask.turns.iter().any(|t| t.busy) {
            return;
        }
        let cues: Vec<(f64, String)> = self
            .rt
            .doc
            .as_ref()
            .map(|d| d.cues.iter().map(|c| (c.t, c.en.clone())).collect())
            .unwrap_or_default();
        if cues.is_empty() {
            self.toast("这一集没有文字稿，无法问答", cx);
            return;
        }
        if !self.study_ready() {
            self.toast("请先在「设置 → AI 学英语」填写 API Key 和模型", cx);
            return;
        }
        let (show, episode) = self
            .current_episode()
            .map(|e| (e.show.clone(), e.title.clone()))
            .unwrap_or_default();
        // 前两轮做上下文（真壳取最后 5 条消息里的非当前项）
        let history: Vec<(String, String)> = self
            .ui
            .study_ai
            .ask
            .turns
            .iter()
            .rev()
            .take(2)
            .rev()
            .flat_map(|t| {
                let mut out = vec![("user".to_string(), t.q.clone())];
                if !t.a.is_empty() {
                    out.push(("bot".to_string(), t.a.clone()));
                }
                out
            })
            .collect();
        let ctx = study_ai::ask_context(&cues, &q);
        let system = study_ai::ask_system(self.study_lang_name());
        let user = study_ai::ask_user(&show, &episode, &q, &ctx, &history);
        let cfg = self.llm_config();
        let idx = self.ui.study_ai.ask.turns.len();
        self.ui.study_ai.ask.turns.push(AskTurn {
            q: q.clone(),
            busy: true,
            ..Default::default()
        });
        self.ui.study_ai.ask.input.clear();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_ask_rx = Some(rx);
        std::thread::spawn(move || {
            let r = crate::ai::chat(&cfg, &system, &user)
                .map(|raw| study_ai::parse_answer(&raw))
                .map_err(|e| e.to_string());
            let _ = tx.send((idx, r));
        });
        cx.notify();
    }

    /// 「总结整集」：3 块串行，边做边更新 `done/total`（真壳 1184 的循环）。
    pub fn study_analyze_episode(&mut self, cx: &mut Context<Self>) {
        self.study_episode_go(true, cx);
    }

    fn study_episode_go(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先选一集", cx);
            return;
        };
        if self.ui.study_ai.ep.busy {
            return;
        }
        let key = format!("ep:{}", ep.id);
        if !force && self.ui.study_ai.ep.at(&key).is_some() {
            cx.notify();
            return;
        }
        if !self.study_ready() {
            self.ui.study_ai.ep = AiEpisode {
                key,
                error: Some("请先在「设置 → AI 学英语」填写 API Key 和模型。".into()),
                ..Default::default()
            };
            cx.notify();
            return;
        }
        let cues = self.rt.doc.as_ref().map(|d| d.cues.clone()).unwrap_or_default();
        if cues.is_empty() {
            self.ui.study_ai.ep = AiEpisode {
                key,
                error: Some("这一集没有文字稿，无法分析整集。".into()),
                ..Default::default()
            };
            cx.notify();
            return;
        }
        let offset = 0.0_f64; // 真壳要叠 offset；播放偏移恒为 0，保持字面量清楚
        let lines: Vec<String> = cues
            .iter()
            .map(|c| format!("[{}] {}", mt_core::clock((c.t + offset) as f32), c.en))
            .collect();
        let chunks = study_ai::split_chunks(&lines, 3);
        let total = chunks.len();
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_ep_rx = Some(rx);
        self.ui.study_ai.ep = AiEpisode {
            key: key.clone(),
            busy: true,
            done: 0,
            total,
            error: None,
            data: None,
        };
        std::thread::spawn(move || {
            let system = study_ai::episode_system(&lang);
            let mut acc = study_ai::EpisodeAcc::default();
            for (i, chunk) in chunks.iter().enumerate() {
                let user = format!("Chunk {} of {}:\n{chunk}", i + 1, total);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.push(study_ai::parse_episode(&raw));
                        // 每完成一块就把快照发回去：界面能立刻看到前两块的内容
                        let snap = acc.clone().finish();
                        if tx.send((key.clone(), i + 1, Ok(snap))).is_err() {
                            return;
                        }
                    }
                    Err(e) => {
                        let _ = tx.send((key.clone(), i, Err(format!("第 {} 块失败：{e}", i + 1))));
                        return;
                    }
                }
            }
        });
        cx.notify();
    }
}