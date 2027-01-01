//! 「问答」屏：线程装载、每轮落盘、发起请求。

use super::now_ms;
use crate::app::*;
use crate::state::ui::AskTurn;
use mt_core::study_ai;
use mt_core::study_store::Turn;

impl AppState {
    /// 把该集的问答线程从存档搬进 UI（打开问答屏时调用；同一集不重复搬）。
    pub fn study_load_ask(&mut self) {
        let Some(ep) = self.current_episode().map(|e| e.id.clone()) else {
            return;
        };
        if self.ui.study_ai().ask.ep == ep {
            return;
        }
        let turns: Vec<AskTurn> = self
            .library
            .study_store()
            .ask
            .turns(&ep)
            .iter()
            .map(|t| AskTurn {
                q: t.q.clone(),
                a: t.a.clone(),
                cites: t.cites.clone(),
                busy: false,
                error: None,
            })
            .collect();
        self.ui.study_ai_mut().ask = crate::state::ui::AskBoard {
            ep,
            input: String::new(),
            turns,
        };
    }

    /// 一轮（问/答）落进存档线程。
    pub(crate) fn study_persist_turn(&mut self, idx: usize) {
        let Some(ep) = self.current_episode().map(|e| e.id.clone()) else {
            return;
        };
        let Some(t) = self.ui.study_ai().ask.turns.get(idx) else {
            return;
        };
        let turn = Turn {
            q: t.q.clone(),
            a: t.a.clone(),
            cites: t.cites.clone(),
            at: now_ms(),
        };
        self.library.study_store_mut().ask.upsert(&ep, turn);
        self.study_save();
    }

    /// 「问答」：把问题塞进 thread 立刻渲染，结果回来后填这一轮。
    pub fn study_ask(&mut self, question: &str, cx: &mut Context<Self>) {
        let q = question.trim().to_string();
        if q.is_empty() || self.ui.study_ai().ask.turns.iter().any(|t| t.busy) {
            return;
        }
        let cues: Vec<(f64, String)> = self
            .rt
            .doc()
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
            .study_ai()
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
        let idx = self.ui.study_ai().ask.turns.len();
        self.ui.study_ai_mut().ask.turns.push(AskTurn {
            q: q.clone(),
            busy: true,
            ..Default::default()
        });
        self.ui.study_ai_mut().ask.input.clear();
        // 问句先落盘：线程里最要紧的是「我问过什么」，答案可以后补。
        self.study_persist_turn(idx);
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::StudyAsk);
        let ok = crate::task::spawn("study-ask", move || {
            let r = crate::ai::chat(&cfg, &system, &user).map(|raw| study_ai::parse_answer(&raw));
            let _ = tx.send(crate::events::AppEvent::StudyAsk { idx, res: r });
        });
        if !ok {
            self.done(crate::events::Task::StudyAsk);
            if let Some(turn) = self.ui.study_ai_mut().ask.turns.get_mut(idx) {
                turn.busy = false;
                turn.a = "起后台线程失败，请重试".to_string();
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }
}
