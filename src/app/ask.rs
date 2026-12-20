//! 单集页「本集问答」（真壳 `builtin-plugins/ask`）：本地检索原话 + 复用 AI 学英语的 Key 让模型作答。
//!
//! 规格来源 `builtin-plugins/ask/main.js`：
//! - 「检索原话」纯本地（`mt_core::ask::search`），命中行高亮 + 点行 seek 到 `start - 0.4`，toast「跳到 m:ss」。
//! - 「AI 回答」先取 8 段原话（`pick_context`，命中行 + 下一句），再 `ASK_SYSTEM` + `build_prompt` 交给模型；
//!   回答里的 `[m:ss]` 渲成可点引用。
//! - 四套空态文案与真壳逐字一致（无稿 / 未配置 / 无依据 / 无命中）。

use crate::app::*;
use crate::transcript;
use mt_core::ask::{self, Hit};
use mt_core::crossask::{self, CorpusEp, LibHit};

/// 面板状态（不进存档：换集就重置）。
#[derive(Clone, Debug, Default)]
pub struct AskPanel {
    /// 面板当前绑定的集 id（换集后旧结果不能留在页面上）
    pub ep: String,
    pub hits: Vec<Hit>,
    /// 跨集问答命中（范围 = 本节目 / 全部已索引）
    pub lib_hits: Vec<LibHit>,
    /// 问答范围：0 本集（真壳原版）/ 1 本节目 / 2 全部已索引
    pub scope: u8,
    /// 已经检索过一次（决定是否显示「没有找到相关原话」）
    pub searched: bool,
    pub answer: String,
    pub error: Option<String>,
    pub busy: bool,
    /// 防抖代号：每次输入 +1，定时任务醒来时代号不对就放弃（真壳 `clearTimeout`）
    pub seq: u64,
    /// 跨集检索/问答请求代号：后台结果回来时对不上就丢弃，避免旧查询覆盖新结果。
    pub lib_seq: u64,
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
        match self.rt.doc().as_ref() {
            Some(d) if !d.cues.is_empty() => d
                .cues
                .iter()
                .map(|c| (c.t, c.t, c.en.clone(), c.zh.clone().unwrap_or_default()))
                .collect(),
            _ => Vec::new(),
        }
    }

    fn ask_q(&self) -> String {
        self.ui.ask_input().trim().to_string()
    }

    /// 把面板绑到当前这一集：否则首帧 `reset_for` 会抹掉刚拿到的结果。
    fn ask_bind(&mut self) {
        if let Some(ep) = self.current_episode() {
            let id = ep.id.clone();
            self.ui.ask_mut().reset_for(&id);
        }
    }

    /// 切换问答范围（0 本集 / 1 本节目 / 2 全部已索引）：清空上一次结果，保留输入。
    pub fn ask_set_scope(&mut self, scope: u8, cx: &mut Context<Self>) {
        let a = self.ui.ask_mut();
        a.scope = scope.min(2);
        a.lib_seq += 1;
        a.searched = false;
        a.hits.clear();
        a.lib_hits.clear();
        a.answer.clear();
        a.error = None;
        cx.notify();
    }

    /// 只在内存里筛出跨集问答要看的单集（不读盘）。
    fn cross_eps(&self, scope: u8, cur: &crate::data::Episode) -> Vec<crate::data::Episode> {
        let mut out: Vec<crate::data::Episode> = if scope == 1 {
            self.library
                .episodes()
                .iter()
                .filter(|e| e.slug == cur.slug)
                .cloned()
                .collect()
        } else {
            self.library
                .episodes()
                .iter()
                .filter(|e| e.id == cur.id || self.library.indexed().contains(&e.id))
                .cloned()
                .collect()
        };
        if !out.iter().any(|e| e.id == cur.id) {
            out.insert(0, cur.clone());
        }
        out
    }

    /// 跳到某一集的时间点（跨集命中行 / 引用点击）。
    pub fn lib_jump(&mut self, ep_id: &str, at: f64, cx: &mut Context<Self>) {
        if self.current_episode().is_some_and(|e| e.id == ep_id) {
            self.ask_jump(at, cx);
            return;
        }
        let ep = self
            .library
            .episodes()
            .iter()
            .chain(self.library.queue().iter())
            .find(|e| e.id == ep_id)
            .cloned();
        let Some(ep) = ep else {
            self.toast("找不到这一集", cx);
            return;
        };
        let scope = self.ui.ask().scope;
        let label = ask::clock_label(at);
        let show = ep.show.clone();
        self.start_episode_at(&ep, (at - 0.4).max(0.) as f32);
        self.ui.ask_mut().scope = scope;
        self.toast(format!("跳到 {show} {label}"), cx);
        cx.notify();
    }

    /// 点回答里的 `[节目名 m:ss]` 引用：按节目名/节目标题找到单集再跳，找不到退回当前集。
    pub fn lib_citation_jump(&mut self, name: &str, at: f64, cx: &mut Context<Self>) {
        let name = name.trim();
        if name.is_empty() {
            self.ask_jump(at, cx);
            return;
        }
        let low = name.to_lowercase();
        let found = self
            .library
            .episodes()
            .iter()
            .chain(self.library.queue().iter())
            .find(|e| {
                e.show.trim().to_lowercase() == low
                    || e.title.trim().to_lowercase() == low
                    || e.slug.trim().to_lowercase() == low
            })
            .map(|e| e.id.clone());
        match found {
            Some(id) => self.lib_jump(&id, at, cx),
            None => {
                self.toast(
                    format!(
                        "没找到节目「{name}」，按当前集 {} 跳转",
                        ask::clock_label(at)
                    ),
                    cx,
                );
                self.ask_jump(at, cx);
            }
        }
    }

    /// 输入框防抖：真壳 `input.oninput` 里 `setTimeout(doSearch, 350)`。
    /// 用一次性定时任务而不是 tick 轮询——输入停顿后只跑一次检索。
    pub fn ask_schedule(&mut self, cx: &mut Context<Self>) {
        self.ui.ask_mut().seq += 1;
        let seq = self.ui.ask().seq;
        cx.spawn(async move |this, cx| {
            cx.background_executor()
                .timer(std::time::Duration::from_millis(350))
                .await;
            let _ = this.update(cx, |this, cx| {
                if this.ui.ask().seq != seq {
                    return;
                }
                if this.ask_q().is_empty() {
                    this.ui.ask_mut().lib_seq += 1;
                    this.ui.ask_mut().hits.clear();
                    this.ui.ask_mut().lib_hits.clear();
                    this.ui.ask_mut().searched = false;
                    cx.notify();
                    return;
                }
                this.ask_search(cx);
            });
        })
        .detach();
    }

    /// 「检索原话」：范围 0 只搜本集（真壳原版），1/2 走跨集检索。
    pub fn ask_search(&mut self, cx: &mut Context<Self>) {
        self.ask_bind();
        let q = self.ask_q();
        let scope = self.ui.ask().scope;
        self.ui.ask_mut().searched = true;
        if q.is_empty() {
            self.ui.ask_mut().hits.clear();
            self.ui.ask_mut().lib_hits.clear();
            cx.notify();
            return;
        }
        if scope == 0 {
            let cues = self.ask_cues();
            if cues.is_empty() {
                self.ui.ask_mut().hits.clear();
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
            self.ui.ask_mut().hits = hits.into_iter().take(6).collect();
            self.ui.ask_mut().lib_hits.clear();
        } else {
            let Some(cur) = self.current_episode().cloned() else {
                self.ui.ask_mut().lib_hits.clear();
                cx.notify();
                return;
            };
            let eps = self.cross_eps(scope, &cur);
            let cur_doc = if self.rt.doc_for() == &cur.id {
                self.rt.doc().clone().filter(|d| !d.cues.is_empty())
            } else {
                None
            };
            let req = self.ui.ask().lib_seq + 1;
            self.ui.ask_mut().lib_seq = req;
            self.ui.ask_mut().lib_hits.clear();
            let tx = self.rt.bus().sender();
            let cur_id = cur.id.clone();
            let q2 = q.clone();
            crate::log_debug!("ask", "跨集检索「{q}」已交给后台（范围={scope}）");
            let ok = crate::task::spawn("ask-lib-search", move || {
                let corpus = build_cross_corpus(eps, &cur_id, cur_doc);
                let hits = crossask::search_library(&corpus, &q2, 8);
                let _ = tx.send(crate::events::AppEvent::AskLibHits {
                    ep: cur_id,
                    req,
                    mode: crate::events::AskLibMode::Search,
                    hits,
                    corpus_n: corpus.len(),
                });
            });
            if !ok {
                self.ui.ask_mut().searched = true;
                self.toast("后台检索启动失败，请重试", cx);
            }
        }
        cx.notify();
    }

    /// 跨集检索/问答的后台结果回收（迟到的旧请求直接丢弃）。
    pub(crate) fn ask_lib_hits(
        &mut self,
        ep: String,
        req: u64,
        mode: crate::events::AskLibMode,
        hits: Vec<LibHit>,
        corpus_n: usize,
        cx: &mut Context<Self>,
    ) -> bool {
        if self.ui.ask().ep != ep || self.ui.ask().lib_seq != req {
            return false;
        }
        if mode == crate::events::AskLibMode::Search {
            self.ui.ask_mut().searched = true;
            self.ui.ask_mut().lib_hits = hits;
            self.ui.ask_mut().hits.clear();
            crate::log_debug!(
                "ask",
                "后台跨集检索完成：单集={corpus_n}，命中={}",
                self.ui.ask().lib_hits.len()
            );
            cx.notify();
            return true;
        }
        if corpus_n == 0 {
            self.ui.ask_mut().busy = false;
            self.ui.ask_mut().searched = false;
            self.ui.ask_mut().hits.clear();
            self.ui.ask_mut().lib_hits.clear();
            self.ui.ask_mut().answer =
                "还没有可检索的跨集文字稿。先把节目里的单集打开一遍（加载/索引文字稿）再来问。"
                    .to_string();
            // 不是「没配置 AI」：不要落到带「去 AI 学英语设置」按钮的 setup 分支
            self.ui.ask_mut().error = Some("nocorpus".into());
            cx.notify();
            return true;
        }
        if !self.study_ready() {
            self.ui.ask_mut().busy = false;
            let model = self.study_model();
            self.ui.ask_mut().answer = if model.is_empty() {
                "还没配置 AI。在「设置 → AI 接口」填写 API 地址、Key 和模型（问答与 AI 学英语共用同一份配置）。".to_string()
            } else {
                format!(
                    "还没配置 AI。在「设置 → AI 接口」填写 API 地址、Key 和模型（问答与 AI 学英语共用同一份配置）。（当前模型：{model}）"
                )
            };
            self.ui.ask_mut().error = Some("setup".into());
            cx.notify();
            return true;
        }
        if hits.is_empty() {
            self.ui.ask_mut().busy = false;
            self.ui.ask_mut().searched = false;
            self.ui.ask_mut().hits.clear();
            self.ui.ask_mut().lib_hits.clear();
            self.ui.ask_mut().answer =
                "这些节目里没有和这个问题相关的原话，模型没有依据可讲。换个说法再问。".to_string();
            self.ui.ask_mut().error = None;
            cx.notify();
            return true;
        }
        self.ui.ask_mut().searched = true;
        self.ui.ask_mut().lib_hits = hits;
        self.ui.ask_mut().hits.clear();
        crate::log_info!(
            "ask",
            "跨集问答命中已就绪：单集={corpus_n}，片段={}",
            self.ui.ask().lib_hits.len()
        );
        cx.notify();
        true
    }

    /// 「AI 回答」：本集走真壳原版；跨集装载多集文字稿并标注 `[节目名 m:ss]`。
    pub fn ask_ai(&mut self, cx: &mut Context<Self>) {
        if self.ui.ask().busy {
            return;
        }
        self.ask_bind();
        let scope = self.ui.ask().scope;
        let q = self.ask_q();
        if scope == 0 {
            let cues = self.ask_cues();
            if cues.is_empty() {
                cx.notify();
                return;
            }
            if q.is_empty() {
                self.toast("先写一个问题。", cx);
                return;
            }
            if !self.study_ready() {
                let model = self.study_model();
                self.ui.ask_mut().answer = if model.is_empty() {
                    "还没配置 AI。在「设置 → AI 接口」填写 API 地址、Key 和模型（问答与 AI 学英语共用同一份配置）。".to_string()
                } else {
                    format!(
                        "还没配置 AI。在「设置 → AI 接口」填写 API 地址、Key 和模型（问答与 AI 学英语共用同一份配置）。（当前模型：{model}）"
                    )
                };
                self.ui.ask_mut().error = Some("setup".into());
                cx.notify();
                return;
            }
            let hits = ask::pick_context(&cues, &q, ask::ASK_TOP);
            if hits.is_empty() {
                // 真壳命中为空时直接给「模型没有依据可讲」，不再叠一句「没有找到相关原话」
                self.ui.ask_mut().searched = false;
                self.ui.ask_mut().hits.clear();
                self.ui.ask_mut().answer =
                    "文字稿里没有和这个问题相关的原话，模型没有依据可讲。换个说法再问。"
                        .to_string();
                self.ui.ask_mut().error = None;
                cx.notify();
                return;
            }
            self.ui.ask_mut().searched = true;
            self.ui.ask_mut().hits = hits.iter().take(8).cloned().collect();
            let cfg = self.llm_config();
            let prompt = ask::build_prompt(&q, &hits);
            let tx = self.rt.bus().sender();
            self.ui.ask_mut().busy = true;
            self.ui.ask_mut().answer = String::new();
            self.ui.ask_mut().error = None;
            crate::log_info!("ask", "问答「{q}」送 {} 段原话", hits.len());
            let ok = crate::task::spawn("ask-run", move || {
                let r = crate::ai::chat(&cfg, ask::ASK_SYSTEM, &prompt);
                let _ = tx.send(crate::events::AppEvent::Ask(r));
            });
            if !ok {
                self.ui.ask_mut().busy = false;
                self.ui.ask_mut().answer = "后台问答启动失败，请重试。".to_string();
                self.ui.ask_mut().error = None;
                self.toast("起后台线程失败，请重试", cx);
            }
            cx.notify();
            return;
        }
        // —— 跨集问答 ——
        if q.is_empty() {
            self.toast("先写一个问题。", cx);
            return;
        }
        let Some(cur) = self.current_episode().cloned() else {
            self.ui.ask_mut().answer =
                "还没有可检索的跨集文字稿。先把节目里的单集打开一遍（加载/索引文字稿）再来问。"
                    .to_string();
            self.ui.ask_mut().error = Some("nocorpus".into());
            cx.notify();
            return;
        };
        let eps = self.cross_eps(scope, &cur);
        let cur_doc = if self.rt.doc_for() == &cur.id {
            self.rt.doc().clone().filter(|d| !d.cues.is_empty())
        } else {
            None
        };
        let can_chat = self.study_ready();
        let cfg = if can_chat {
            Some(self.llm_config())
        } else {
            None
        };
        let req = self.ui.ask().lib_seq + 1;
        self.ui.ask_mut().lib_seq = req;
        self.ui.ask_mut().busy = true;
        self.ui.ask_mut().answer = String::new();
        self.ui.ask_mut().error = None;
        let tx = self.rt.bus().sender();
        let cur_id = cur.id.clone();
        let q2 = q.clone();
        crate::log_info!("ask", "跨集问答「{q}」已交给后台（范围={scope}）");
        let ok = crate::task::spawn("ask-lib", move || {
            let corpus = build_cross_corpus(eps, &cur_id, cur_doc);
            if !can_chat || corpus.is_empty() {
                let _ = tx.send(crate::events::AppEvent::AskLibHits {
                    ep: cur_id,
                    req,
                    mode: crate::events::AskLibMode::Ai,
                    hits: Vec::new(),
                    corpus_n: corpus.len(),
                });
                return;
            }
            let hits = crossask::pick_library_context(&corpus, &q2, crossask::LIB_TOP);
            if hits.is_empty() {
                let _ = tx.send(crate::events::AppEvent::AskLibHits {
                    ep: cur_id,
                    req,
                    mode: crate::events::AskLibMode::Ai,
                    hits,
                    corpus_n: corpus.len(),
                });
                return;
            }
            let prompt = crossask::build_library_prompt(&q2, &hits);
            let _ = tx.send(crate::events::AppEvent::AskLibHits {
                ep: cur_id,
                req,
                mode: crate::events::AskLibMode::Ai,
                hits: hits.clone(),
                corpus_n: corpus.len(),
            });
            if let Some(cfg) = cfg {
                let r = crate::ai::chat(&cfg, crossask::LIB_SYSTEM, &prompt);
                let _ = tx.send(crate::events::AppEvent::Ask(r));
            }
        });
        if !ok {
            self.ui.ask_mut().busy = false;
            self.ui.ask_mut().answer = "后台问答启动失败，请重试。".to_string();
            self.ui.ask_mut().error = None;
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 模型回答到了（由 `app::dispatch` 在收到 `AppEvent::Ask` 时调用）。
    pub fn ask_result(&mut self, r: crate::error::AppResult<String>) -> bool {
        self.ui.ask_mut().busy = false;
        match r {
            Ok(text) => {
                crate::log_info!("ask", "回答 {} 字", text.chars().count());
                self.ui.ask_mut().answer = text;
                self.ui.ask_mut().error = None;
            }
            Err(e) => {
                crate::log_warn!("ask", "回答失败：{e}");
                self.ui.ask_mut().answer = format!("回答失败：{e}");
                self.ui.ask_mut().error = Some("api".into());
            }
        }
        true
    }

    /// 把当前回答复制到剪贴板（跨集引用保持原文 `[节目名 m:ss]`）。
    pub fn ask_copy_answer(&mut self, cx: &mut Context<Self>) {
        let a = self.ui.ask().answer.trim().to_string();
        if a.is_empty() {
            self.toast("还没有可复制的回答", cx);
            return;
        }
        crate::app::copy_to_clipboard(&a);
        self.toast("已复制回答到剪贴板", cx);
    }

    /// 点命中行 / 引用：seek 到时间点（真壳 `jumpTo`：`max(0, at - 0.4)`）。
    pub fn ask_jump(&mut self, at: f64, cx: &mut Context<Self>) {
        self.set_elapsed((at - 0.4).max(0.) as f32);
        self.toast(format!("跳到 {}", ask::clock_label(at)), cx);
        cx.notify();
    }
}

/// 在后台线程里把单集列表 + 本地文字稿缓存拼成跨集语料。
fn build_cross_corpus(
    eps: Vec<crate::data::Episode>,
    cur_id: &str,
    cur_doc: Option<crate::transcript::Doc>,
) -> Vec<CorpusEp> {
    let mut out: Vec<CorpusEp> = Vec::new();
    for ep in eps {
        let doc = if ep.id == cur_id {
            cur_doc.clone().or_else(|| transcript::cached(&ep))
        } else {
            transcript::cached(&ep)
        };
        let Some(d) = doc.filter(|d| !d.cues.is_empty()) else {
            continue;
        };
        out.push(CorpusEp {
            id: ep.id.clone(),
            show: ep.show.clone(),
            title: ep.title.clone(),
            cues: d
                .cues
                .iter()
                .map(|c| (c.t, c.t, c.en.clone(), c.zh.clone().unwrap_or_default()))
                .collect(),
        });
    }
    out
}
