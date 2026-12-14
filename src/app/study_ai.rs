//! AI 学英语的**动作层**：当前句分析、问答、整集总结，以及它们的缓存读写。
//!
//! 每个动作都是「查缓存 → 置忙 → 起线程 → 回主线程由 tick 收结果」四步，
//! 和 `tr_prime` / `transcribe_current` 同一套范式。页面只读 `ui.study_ai`。
//!
//! 缓存（`mt-core::study_store`）与真壳 `studyCache` 同构：
//!
//! - 当前句：`cur:<epId>:<ci>:<hash>`，命中就直接显示，不再发请求；
//! - 整集：`ep:<epId>` 存**完整**结果（`data.version == 4` 才算完整），
//!   `ep:<epId>:partial` 存断点（`sig` + `chunks` + `done`），换模型/换口径自动作废；
//! - 问答线程：`mt-core::study_store::AskStore`，按集分线程、每集 16 轮。
//!
//! 为什么 `sig` 里要塞模型和口径版本：换模型或改提示词后，旧结果不该再被当成
//! 「已缓存」——真壳把 `ads-v1` / `phrases-v1` 也拼进签名，就是这个意思。

use crate::ai::LlmConfig;
use crate::app::*;
use crate::state::ui::{AiCard, AiEpisode, AskTurn};
use gpui::Context;
use mt_core::study_ai::{self, Current, Episode};
use mt_core::study_store::{Entry, Turn};

/// 毫秒时间戳（缓存淘汰排序用）。
pub(crate) fn now_ms() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

/// 整集结果的缓存形状有两种：
/// - 真壳（也是我们现在写盘的形状）：扁平，`version` 与 `summary`/`topics`/… 同层；
/// - 早期我们自己写的：`{"version":4,"ep":{…}}`。
/// 读一律走这里，旧档不用迁移，下次写盘自动变成扁平。
fn episode_from_data(d: &serde_json::Value) -> Option<Episode> {
    let v = d.get("ep").cloned().unwrap_or_else(|| d.clone());
    serde_json::from_value(v).ok()
}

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

    /// 请求签名：服务商 + 端点 + 模型 + 语言 + 口径。缓存/断点都靠它判新鲜度。
    pub fn study_sig(&self, tag: &str) -> String {
        format!(
            "{}|{}|{}|{}|{}",
            self.prefs.ai_provider.trim(),
            self.prefs.ai_base.trim(),
            self.study_model(),
            self.study_lang_name(),
            tag
        )
    }

    /// 当前句的缓存键 `cur:<epId>:<ci>:<hash(句子)>`（真壳 `studyCurrentKey`）。
    pub fn study_card_key(&self) -> Option<(String, usize)> {
        let ep = self.current_episode()?.id.clone();
        let cues = self.rt.doc.as_ref()?.cues.clone();
        if cues.is_empty() {
            return None;
        }
        let ci = self.cue_index_at(self.library.elapsed)?;
        let text = cues.get(ci).map(|c| c.en.clone()).unwrap_or_default();
        Some((
            format!("cur:{ep}:{ci}:{}", mt_core::hash::hash_key(&text)),
            ci,
        ))
    }

    /// 打开「当前句」屏：命中缓存就直接显示，换句了就退回「按需调用」。
    ///
    /// 真壳 `studyRenderCurrent` 一进来就查 `studyCache[currentKey()]`，
    /// 所以切回这一屏不该是空白，也不该重发请求。
    pub fn study_open_current(&mut self) {
        let Some((key, _)) = self.study_card_key() else {
            return;
        };
        if self.ui.study_ai.card.busy {
            return;
        }
        if let Some(data) = self.study_cached_current(&key) {
            self.ui.study_ai.card = AiCard {
                key,
                busy: false,
                error: None,
                data: Some(data),
            };
        } else if self.ui.study_ai.card.key != key {
            // 换句了：上一句的结果不能顶着显示
            self.ui.study_ai.card = AiCard {
                key,
                ..Default::default()
            };
        }
    }

    /// 缓存里的当前句分析（换句/重启后仍能直接显示）。
    pub fn study_cached_current(&self, key: &str) -> Option<Current> {
        let e = self.library.study_store.cache.get(key)?;
        serde_json::from_value(e.data.clone()).ok()
    }

    pub(crate) fn study_put_current(&mut self, key: &str, data: &Current) {
        let at = now_ms();
        let v = serde_json::to_value(data).unwrap_or(serde_json::Value::Null);
        self.library.study_store.cache.put(
            key.to_string(),
            Entry::signed(v, at, &self.study_sig("cur-v1")),
        );
        self.study_save();
    }

    /// 「分析当前句」：命中缓存直接显示；`force` 才重算（按钮文案「重新分析当前句」）。
    pub fn study_analyze_current(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some((key, ci)) = self.study_card_key() else {
            self.toast("这一集还没有文字稿", cx);
            return;
        };
        if self.ui.study_ai.card.busy {
            return;
        }
        if !force {
            if let Some(data) = self.study_cached_current(&key) {
                self.ui.study_ai.card = AiCard {
                    key: key.clone(),
                    busy: false,
                    error: None,
                    data: Some(data),
                };
                cx.notify();
                return;
            }
        }
        if !self.study_ready() {
            self.ui.study_ai.card = AiCard {
                key: key.clone(),
                busy: false,
                error: Some("请先在「设置 → AI 学英语」填写 API Key 和模型。".to_string()),
                data: None,
            };
            cx.notify();
            return;
        }
        let cues = self
            .rt
            .doc
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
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

    /// 把该集的问答线程从存档搬进 UI（打开问答屏时调用；同一集不重复搬）。
    pub fn study_load_ask(&mut self) {
        let Some(ep) = self.current_episode().map(|e| e.id.clone()) else {
            return;
        };
        if self.ui.study_ai.ask.ep == ep {
            return;
        }
        let turns: Vec<AskTurn> = self
            .library
            .study_store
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
        self.ui.study_ai.ask = crate::state::ui::AskBoard {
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
        let Some(t) = self.ui.study_ai.ask.turns.get(idx) else {
            return;
        };
        let turn = Turn {
            q: t.q.clone(),
            a: t.a.clone(),
            cites: t.cites.clone(),
            at: now_ms(),
        };
        self.library.study_store.ask.upsert(&ep, turn);
        self.study_save();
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
        // 问句先落盘：线程里最要紧的是「我问过什么」，答案可以后补。
        self.study_persist_turn(idx);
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

    /// 整集缓存键。
    fn study_ep_key(&self) -> Option<(String, String)> {
        let ep = self.current_episode()?.id.clone();
        Some((format!("ep:{ep}"), format!("ep:{ep}:partial")))
    }

    /// 正文标记用的术语表：`clean_word(词/短语) → kind`（空串 = 只有记号、没有分类）。
    ///
    /// 与真壳 `studyTranscriptMarkData` 同源：生词本 + 当前句分析缓存 + 整集缓存（含断点）。
    /// 生词本条目本身没有 kind（真壳 `studyAddVocab` 也不传），所以只会有 accent 记号。
    pub fn study_term_map(&self) -> std::collections::HashMap<String, String> {
        let mut map = std::collections::HashMap::new();
        {
            let mut add = |term: &str, kind: &str| {
                // 用 mt-core 的 clean 而不是 word::clean_word：后者拒收含空白的
                // 短语，而短语正是这里最需要的一条（真壳宿主 cleanWord 也是删空格连写）
                if let Some(k) = mt_core::study::clean(term) {
                    map.entry(k).or_insert_with(|| kind.to_string());
                }
            };
            for v in &self.library.study.vocab {
                add(&v.word, "");
            }
            if let Some((key, _)) = self.study_card_key() {
                if let Some(e) = self.library.study_store.cache.get(&key) {
                    for (t, k) in mt_core::study_ai::terms_of_data(&e.data) {
                        add(&t, &k);
                    }
                }
            }
            if let Some((full, partial)) = self.study_ep_key() {
                for k in [full, partial] {
                    if let Some(e) = self.library.study_store.cache.get(&k) {
                        // 整集旧档是 `{version, ep:{…}}`，词汇在 `ep` 里
                        let d = e.data.get("ep").cloned().unwrap_or_else(|| e.data.clone());
                        for (t, kind) in mt_core::study_ai::terms_of_data(&d) {
                            add(&t, &kind);
                        }
                    }
                }
            }
        }
        map
    }

    /// 缓存里的整集结果（`data.version == 4` 才算完整）。
    pub fn study_cached_episode(&self) -> Option<Episode> {
        let (key, _) = self.study_ep_key()?;
        let e = self.library.study_store.cache.get(&key)?;
        if !e.is_ver(4) {
            return None;
        }
        episode_from_data(&e.data)
    }

    /// 打开整集屏：完整缓存直接显示；只有断点就显示「继续剩余块」。
    pub fn study_open_episode(&mut self) {
        let Some((key, partial_key)) = self.study_ep_key() else {
            return;
        };
        if self.ui.study_ai.ep.busy {
            return;
        }
        if let Some(ep) = self.study_cached_episode() {
            let total = ep_topics_total(&ep);
            self.ui.study_ai.ep = AiEpisode {
                key,
                busy: false,
                done: total,
                total,
                error: None,
                data: Some(ep),
            };
            return;
        }
        // 断点：签名与块数都对上才认（与真正续做时同一口径，不会「显示能续、点了从头」）
        let sig = self.study_sig("ads-v1|phrases-v1");
        let total = study_ai::EPISODE_CHUNKS;
        if let Some(entry) = self.library.study_store.cache.get(&partial_key) {
            let done = entry.resume(&sig, total);
            if done > 0 {
                let part = episode_from_data(&entry.data);
                self.ui.study_ai.ep = AiEpisode {
                    key,
                    busy: false,
                    done,
                    total,
                    error: None,
                    data: part,
                };
            }
        }
    }

    /// 「总结整集」：3 块串行，边做边更新 `done/total`（真壳 1184 的循环）。
    pub fn study_analyze_episode(&mut self, cx: &mut Context<Self>) {
        self.study_episode_go(true, cx);
    }

    /// 「继续剩余块」：保留已完成的部分，从断点接着做（真壳 `data-study-act="episode"`）。
    pub fn study_episode_resume(&mut self, cx: &mut Context<Self>) {
        self.study_episode_go(false, cx);
    }

    /// 「从头开始」：直接扔掉断点再重算（真壳 `studyRestartEpisodeSummary`
    /// = `delete studyCache['ep:<id>:partial']` → `studyAnalyzeEpisode()`）。
    pub fn study_episode_fresh(&mut self, cx: &mut Context<Self>) {
        if self.ui.study_ai.ep.busy {
            return;
        }
        if let Some((key, partial_key)) = self.study_ep_key() {
            self.library.study_store.cache.remove(&partial_key);
            crate::log_info!("study", "丢弃断点 {key}，从头重算");
            self.ui.study_ai.ep.done = 0;
            self.ui.study_ai.ep.error = None;
            self.study_save();
        }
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
        if !force {
            if let Some(data) = self.study_cached_episode() {
                self.ui.study_ai.ep = AiEpisode {
                    key,
                    busy: false,
                    total: ep_topics_total(&data),
                    done: ep_topics_total(&data),
                    error: None,
                    data: Some(data),
                };
                cx.notify();
                return;
            }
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
        let cues = self
            .rt
            .doc
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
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
        let total = chunks.len().max(1);
        let sig = self.study_sig("ads-v1|phrases-v1");
        // 断点：签名与块数都对上才续做，否则从头来（真壳 1160 的口径）。
        let mut acc = study_ai::EpisodeAcc::default();
        let mut resume = 0usize;
        let mut kept: Option<Episode> = None;
        if !force {
            if let Some(entry) = self
                .library
                .study_store
                .cache
                .get(&format!("{key}:partial"))
            {
                resume = entry.resume(&sig, total);
                if resume > 0 {
                    if let Some(ep_part) = episode_from_data(&entry.data) {
                        acc = study_ai::EpisodeAcc::restore(&ep_part);
                        kept = Some(ep_part);
                    } else {
                        resume = 0;
                    }
                }
            }
        }
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_ep_rx = Some(rx);
        self.ui.study_ai.ep = AiEpisode {
            key: key.clone(),
            busy: true,
            done: resume,
            total,
            error: None,
            data: kept,
        };
        std::thread::spawn(move || {
            let system = study_ai::episode_system(&lang);
            let mut acc = acc;
            for (i, chunk) in chunks.iter().enumerate().skip(resume) {
                let done = i + 1;
                let user = format!("Chunk {} of {}:\n{chunk}", done, total);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.push(study_ai::parse_episode(&raw));
                        // 每完成一块就把快照发回去：界面能立刻看到前两块的内容，
                        // 主线程收到就写一次断点（崩溃/关窗最多重算最后一块）。
                        if tx
                            .send((key.clone(), done, Ok(acc.clone().finish())))
                            .is_err()
                        {
                            return;
                        }
                    }
                    Err(e) => {
                        let _ = tx.send((
                            key.clone(),
                            done.saturating_sub(1),
                            Err(format!("第 {} 块失败：{e}", done)),
                        ));
                        return;
                    }
                }
            }
        });
        cx.notify();
    }

    /// 「生成卡片」：把这一句画成 1080×1080 卡片（真壳 `studyQuoteCard` 的 canvas 等价物），
    /// **先落缓存目录并开预览浮层**（真壳点「生成卡片」→ `#quoteCardWrap` 里带「下载 PNG / 复制文字」），
    /// 是否进「下载」目录由浮层里的「下载 PNG」决定。
    ///
    /// 平台能力声明：GPUI 没有 canvas 2D，光栅化走 `sharecard`（Windows System.Drawing）；
    /// 非 Windows 返回 Err，由这里降级成 toast 说明，不静默失败。
    pub fn study_quote_card(&mut self, ci: usize, cx: &mut Context<Self>) {
        let Some(cue) = self.rt.doc.as_ref().and_then(|d| d.cues.get(ci).cloned()) else {
            return;
        };
        let show = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_default();
        let title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        let time = mt_core::clock(cue.t as f32);
        let stem = format!("myt-quote-{}", cue.t as u32);
        let card = crate::sharecard::Card {
            show: &show,
            en: &cue.en,
            zh: cue.zh.as_deref().unwrap_or(""),
            time: &time,
            stem: stem.clone(),
        };
        // 预览缓存：跟存档同目录（`MYT_STATE_DIR` 注入时也落在 verify-state 里，不污染用户下载夹）
        let dir = crate::store::dir().join("quote-cards");
        match crate::sharecard::render_to(&card, &dir) {
            Ok(path) => {
                // 复制文字：真壳 `cue.text / cue.zh / — 节目 · 集 · 时间`
                let mut lines: Vec<String> = vec![cue.en.clone()];
                if let Some(zh) = cue.zh.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
                    lines.push(zh.to_string());
                }
                let meta = [show.as_str(), title.as_str(), time.as_str()]
                    .iter()
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .collect::<Vec<_>>()
                    .join(" · ");
                if !meta.is_empty() {
                    lines.push(format!("— {meta}"));
                }
                let stamp = [time.as_str(), show.as_str()]
                    .iter()
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .collect::<Vec<_>>()
                    .join(" · ");
                self.ui.quote_card = Some(crate::state::ui::QuoteCard {
                    path,
                    text: lines.join("\n"),
                    stamp,
                    stem,
                });
                cx.notify();
            }
            Err(e) => self.toast(format!("生成失败：{e}"), cx),
        }
    }

    /// 关掉金句卡预览（真壳 `studyCloseQuoteCard`：✕、点遮罩、Esc 都走这里）。
    pub fn quote_card_close(&mut self, cx: &mut Context<Self>) {
        if self.ui.quote_card.take().is_some() {
            cx.notify();
        }
    }

    /// 「复制文字」：真壳 `data-quote-copy` → `已复制卡片文字。` / `复制失败，请手动选择文本。`
    pub fn quote_card_copy(&mut self, cx: &mut Context<Self>) {
        let Some(card) = self.ui.quote_card.as_ref() else {
            return;
        };
        if card.text.trim().is_empty() {
            self.toast("复制失败，请手动选择文本。", cx);
            return;
        }
        crate::app::copy_to_clipboard(&card.text);
        self.toast("已复制卡片文字。", cx);
    }

    /// 「下载 PNG」：把预览图拷进「下载」目录（真壳 `data-quote-download` 的浏览器下载），
    /// 成功给 `金句卡片已保存。`，失败如实说清是哪一步。
    pub fn quote_card_download(&mut self, cx: &mut Context<Self>) {
        let Some(card) = self.ui.quote_card.as_ref() else {
            return;
        };
        let out = std::env::var_os("USERPROFILE")
            .map(std::path::PathBuf::from)
            .map(|h| h.join("Downloads"))
            .unwrap_or_else(std::env::temp_dir);
        let dst = out.join(format!("{}.png", card.stem));
        let msg = match std::fs::copy(&card.path, &dst) {
            // 真壳 `金句卡片已保存。`（浏览器下载完的 toast），路径只进日志
            Ok(_) => {
                crate::log_info!("study", "金句卡已保存 {}", dst.display());
                "金句卡片已保存。".to_string()
            }
            Err(e) => format!("保存失败：{e}"),
        };
        self.toast(msg, cx);
    }

    /// 「复制总结」：真壳 `studyCopyEpisode` → `studyEpisodeText` 的纯文本进剪贴板。
    ///
    /// 无缓存 / 空总结的两种文案与真壳逐字一致（`还没有整集总结。` / `总结为空。`）。
    pub fn study_copy_episode(&mut self, cx: &mut Context<Self>) {
        let Some((key, _partial)) = self.study_ep_key() else {
            return;
        };
        let Some(entry) = self.library.study_store.cache.get(&key) else {
            self.toast("还没有整集总结。", cx);
            return;
        };
        let title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        // 缓存本身就是扁平 data（真壳 `studyCache[key].data`），直接按纯文本版式渲染
        let text = mt_core::study_ai::episode_text(&entry.data, &title);
        if text.trim().is_empty() {
            self.toast("总结为空。", cx);
            return;
        }
        crate::app::copy_to_clipboard(&text);
        self.toast("已复制整集总结。", cx);
    }

    // ——————————————————————— 章节 / 金句 ———————————————————————

    fn study_ch_key(&self) -> Option<String> {
        Some(format!("ch:{}", self.current_episode()?.id))
    }

    fn study_quote_key(&self) -> Option<String> {
        Some(format!("q:{}", self.current_episode()?.id))
    }

    /// 缓存里的章节（`ch:<epId>`，`data.version == 1`）。
    pub fn study_cached_chapters(&self) -> Option<Vec<study_ai::Chapter>> {
        let e = self.library.study_store.cache.get(&self.study_ch_key()?)?;
        if !e.is_ver(1) {
            return None;
        }
        e.data
            .get("chapters")
            .and_then(|v| serde_json::from_value(v.clone()).ok())
    }

    /// 缓存里的金句（`q:<epId>`，`data.version == 1`）。
    pub fn study_cached_quotes(&self) -> Option<Vec<study_ai::Quote>> {
        let e = self
            .library
            .study_store
            .cache
            .get(&self.study_quote_key()?)?;
        if !e.is_ver(1) {
            return None;
        }
        e.data
            .get("quotes")
            .and_then(|v| serde_json::from_value(v.clone()).ok())
    }

    /// 打开整集屏时把章节/金句的缓存搬进 UI。
    pub fn study_open_extra(&mut self) {
        if !self.ui.study_ai.chapters.busy {
            if let (Some(key), Some(list)) = (self.study_ch_key(), self.study_cached_chapters()) {
                self.ui.study_ai.chapters = crate::state::ui::AiList {
                    key,
                    busy: false,
                    done: 1,
                    total: 1,
                    error: None,
                    data: Some(list),
                };
            }
        }
        if !self.ui.study_ai.quotes.busy {
            if let (Some(key), Some(list)) = (self.study_quote_key(), self.study_cached_quotes()) {
                self.ui.study_ai.quotes = crate::state::ui::AiList {
                    key,
                    busy: false,
                    done: 1,
                    total: 1,
                    error: None,
                    data: Some(list),
                };
            }
        }
    }

    /// 生成章节：按字数切 1–3 块串行请求，每块完成就回一份合并结果。
    pub fn study_analyze_chapters(&mut self, cx: &mut Context<Self>) {
        if self.ui.study_ai.chapters.busy {
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let key = format!("ch:{}", ep.id);
        let cues = self
            .rt
            .doc
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
        if cues.is_empty() {
            self.toast("这一集没有文字稿，无法生成章节。", cx);
            return;
        }
        if !self.study_ready() {
            self.toast("请先在「设置 → AI 学英语」填写 API Key 和模型。", cx);
            return;
        }
        let lines: Vec<String> = cues
            .iter()
            .enumerate()
            .map(|(i, c)| format!("#{i} [{}] {}", mt_core::clock(c.t as f32), c.en))
            .collect();
        let total_len: usize = lines.iter().map(|l| l.len()).sum();
        let chunks = study_ai::chunk_count(total_len);
        let spans = study_ai::chunk_spans(lines.len(), chunks);
        let total = spans.len().max(1);
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_ch_rx = Some(rx);
        self.ui.study_ai.chapters = crate::state::ui::AiList {
            key: key.clone(),
            busy: true,
            done: 0,
            total,
            error: None,
            data: None,
        };
        std::thread::spawn(move || {
            let system = study_ai::chapters_system(&lang);
            let mut acc: Vec<study_ai::Chapter> = Vec::new();
            for (i, (from, to)) in spans.iter().enumerate() {
                let user = study_ai::chapter_user(i, total, *from, *to, &lines);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.extend(study_ai::parse_chapters(&raw, *from, *to, lines.len()));
                        let snap = study_ai::merge_chapters(acc.clone(), 18);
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

    /// 挑金句：与章节同一套切块，只是提示词与条数不同（最多 8 句）。
    pub fn study_analyze_quotes(&mut self, cx: &mut Context<Self>) {
        if self.ui.study_ai.quotes.busy {
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let key = format!("q:{}", ep.id);
        let cues = self
            .rt
            .doc
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
        if cues.is_empty() {
            self.toast("这一集没有文字稿。", cx);
            return;
        }
        if !self.study_ready() {
            self.toast("请先在「设置 → AI 学英语」填写 API Key 和模型。", cx);
            return;
        }
        let lines: Vec<String> = cues
            .iter()
            .enumerate()
            .map(|(i, c)| format!("#{i} [{}] {}", mt_core::clock(c.t as f32), c.en))
            .collect();
        let total_len: usize = lines.iter().map(|l| l.len()).sum();
        let chunks = study_ai::chunk_count(total_len);
        let spans = study_ai::chunk_spans(lines.len(), chunks);
        let total = spans.len().max(1);
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.study_q_rx = Some(rx);
        self.ui.study_ai.quotes = crate::state::ui::AiList {
            key: key.clone(),
            busy: true,
            done: 0,
            total,
            error: None,
            data: None,
        };
        std::thread::spawn(move || {
            let system = study_ai::quotes_system(&lang);
            let mut acc: Vec<study_ai::Quote> = Vec::new();
            for (i, (from, to)) in spans.iter().enumerate() {
                let user = study_ai::chapter_user(i, total, *from, *to, &lines);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.extend(study_ai::parse_quotes(&raw, *from, *to, lines.len()));
                        let snap = study_ai::merge_quotes(acc.clone(), 8);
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

/// 整集数据里「主题数」当作进度分母的兜底（缓存命中时用）。
fn ep_topics_total(ep: &Episode) -> usize {
    // 完整缓存的 done/total 只影响进度文案；用 3 块口径与真壳一致。
    let _ = ep;
    study_ai::EPISODE_CHUNKS
}
