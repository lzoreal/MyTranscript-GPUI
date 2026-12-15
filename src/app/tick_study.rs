//! tick 里的「学英语后台消息泵」：连接测试 / 模型列表 / 翻译测试与回填 / 当前句分析 /
//! 问答 / 整集 / 章节与金句。
//!
//! 每块只收各自的 channel，收到就回填状态并返回 dirty；主循环只关心「有没有变」。

use crate::app::*;

impl AppState {
    pub(crate) fn study_tick(&mut self) -> bool {
        let mut dirty = false;
            // AI 学英语：连接测试结果（真壳把文案写在设置面的 status 上）
            if let Some(rx) = self.rt.ai_probe.as_ref() {
                if let Ok(msg) = rx.try_recv() {
                    self.rt.ai_probe = None;
                    dirty = true;
                    self.ui.toast = Some(msg);
                    self.ui.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
                }
            }
            // AI 学英语：模型列表
            if let Some(rx) = self.rt.ai_models_rx.as_ref() {
                if let Ok(res) = rx.try_recv() {
                    self.rt.ai_models_rx = None;
                    self.rt.ai_models_busy = false;
                    dirty = true;
                    match res {
                        Ok(list) => {
                            let n = list.len();
                            self.rt.ai_models = list;
                            self.rt.ai_models_status = Some((format!("拉到 {n} 个模型"), false));
                        }
                        Err(e) => {
                            self.rt.ai_models = Vec::new();
                            self.rt.ai_models_status = Some((e, true));
                        }
                    }
                }
            }
            // 自动翻译：设置页「测试」结果
            if let Some(rx) = self.rt.tr_probe.as_ref() {
                if let Ok(res) = rx.try_recv() {
                    self.rt.tr_probe = None;
                    dirty = true;
                    self.rt.tr_status = Some(match res {
                        Ok(msg) => (format!("可用：{msg}"), false),
                        Err(e) => (format!("失败：{e}"), true),
                    });
                }
            }
            // 自动翻译：后台译文回填（真壳 `cue.zh = out[i]` 后重绘对应节点）
            if let Some(rx) = self.rt.tr_rx.as_ref() {
                if let Ok(pairs) = rx.try_recv() {
                    self.rt.tr_rx = None;
                    for (text, zh) in pairs {
                        self.rt.tr_inflight.remove(&text);
                        let mut n = 0;
                        if let Some(doc) = self.rt.doc.as_mut() {
                            for c in doc.cues.iter_mut() {
                                if c.en.trim() == text
                                    && c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true)
                                {
                                    c.zh = Some(zh.clone());
                                    n += 1;
                                }
                            }
                        }
                        if n > 0 {
                            self.ui.toast = Some(format!("已自动翻译 {n} 句"));
                            self.ui.toast_hide_at = Some(
                                std::time::Instant::now() + std::time::Duration::from_millis(2200),
                            );
                            // 译文写进了 doc：必须主动重绘，否则阅读页停在旧帧
                            dirty = true;
                        }
                    }
                }
            }
            // AI 学英语：当前句分析回来
            if let Some(rx) = self.rt.study_card_rx.as_ref() {
                if let Ok((key, r)) = rx.try_recv() {
                    self.rt.study_card_rx = None;
                    dirty = true;
                    let card = &mut self.ui.study_ai.card;
                    if card.key == key {
                        card.busy = false;
                        match r {
                            Ok(data) => {
                                card.data = Some(data);
                                card.error = None;
                            }
                            Err(e) => {
                                card.data = None;
                                card.error = Some(e);
                            }
                        }
                    }
                    // 成功的结果立刻进缓存：换句再回来直接显示（真壳 `studyCache[key] = {at, data}`）
                    if self.ui.study_ai.card.error.is_none() {
                        if let Some(data) = self.ui.study_ai.card.data.clone() {
                            self.study_put_current(&key, &data);
                        }
                    }
                }
            }
            // AI 学英语：问答回来（按 turn 下标回填，防止错位）
            if let Some(rx) = self.rt.study_ask_rx.as_ref() {
                if let Ok((idx, r)) = rx.try_recv() {
                    self.rt.study_ask_rx = None;
                    dirty = true;
                    if let Some(turn) = self.ui.study_ai.ask.turns.get_mut(idx) {
                        turn.busy = false;
                        match r {
                            Ok(a) => {
                                turn.a = if a.answer.is_empty() {
                                    "模型没有返回内容。".to_string()
                                } else {
                                    a.answer
                                };
                                turn.cites = a.cites;
                                turn.error = None;
                            }
                            Err(e) => {
                                turn.a = format!("回答失败：{e}");
                                turn.cites.clear();
                                turn.error = Some(e);
                            }
                        }
                    }
                    // 答案回填后立刻落盘（问句在提问那一刻已经写过一次）
                    self.study_persist_turn(idx);
                }
            }
            // AI 学英语：整集一块一块回来，直到发送端断开才算收工
            if self.rt.study_ep_rx.is_some() {
                let mut ended = false;
                let mut got: Vec<(String, usize, Result<mt_core::study_ai::Episode, String>)> =
                    Vec::new();
                if let Some(rx) = self.rt.study_ep_rx.as_ref() {
                    loop {
                        match rx.try_recv() {
                            Ok(v) => got.push(v),
                            Err(std::sync::mpsc::TryRecvError::Empty) => break,
                            Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                                ended = true;
                                break;
                            }
                        }
                    }
                }
                let ep_sig = self.study_sig("ads-v1|phrases-v1");
                for (key, done, r) in got {
                    if self.ui.study_ai.ep.key != key {
                        continue;
                    }
                    dirty = true;
                    match r {
                        Ok(data) => {
                            // 断点：每块完成就写一次 `ep:<id>:partial`（签名 + 块数 + 已完成数）
                            let total = self.ui.study_ai.ep.total.max(1);
                            let entry = mt_core::study_store::Entry::partial(
                                serde_json::to_value(&data).unwrap_or_default(),
                                crate::app::study_ai::now_ms(),
                                &ep_sig,
                                total,
                                done,
                            );
                            self.library
                                .study_store
                                .cache
                                .put(format!("{key}:partial"), entry);
                            self.ui.study_ai.ep.data = Some(data);
                            self.ui.study_ai.ep.done = done;
                            self.ui.study_ai.ep.error = None;
                            self.study_save();
                        }
                        Err(e) => {
                            self.ui.study_ai.ep.error = Some(e);
                        }
                    }
                }
                if ended {
                    self.rt.study_ep_rx = None;
                    self.ui.study_ai.ep.busy = false;
                    dirty = true;
                    // 全部块到齐：写完整缓存 `ep:<id>`（带 `version: 4`）并删断点。
                    // 「完整」的判据是 `data.version`，不是「有个 ep: 键」——真壳同口径。
                    let done = self.ui.study_ai.ep.done;
                    let total = self.ui.study_ai.ep.total;
                    let ok = self.ui.study_ai.ep.error.is_none();
                    let data = self.ui.study_ai.ep.data.clone();
                    let key = self.ui.study_ai.ep.key.clone();
                    if ok && total > 0 && done >= total {
                        if let Some(data) = data {
                            let sig = self.study_sig("ads-v1|phrases-v1");
                            let full = mt_core::study_store::Entry::signed(
                                episode_flat(&data),
                                crate::app::study_ai::now_ms(),
                                &sig,
                            );
                            self.library.study_store.cache.put(key.clone(), full);
                            self.library
                                .study_store
                                .cache
                                .remove(&format!("{key}:partial"));
                        }
                    }
                    self.study_save();
                }
            }
            // AI 学英语：章节 / 金句（同一套「每块回一份合并结果」的收法）
            if self.rt.study_ch_rx.is_some() {
                let mut ended = false;
                let mut got: Vec<(
                    String,
                    usize,
                    Result<Vec<mt_core::study_ai::Chapter>, String>,
                )> = Vec::new();
                if let Some(rx) = self.rt.study_ch_rx.as_ref() {
                    loop {
                        match rx.try_recv() {
                            Ok(v) => got.push(v),
                            Err(std::sync::mpsc::TryRecvError::Empty) => break,
                            Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                                ended = true;
                                break;
                            }
                        }
                    }
                }
                for (key, done, r) in got {
                    if self.ui.study_ai.chapters.key != key {
                        continue;
                    }
                    dirty = true;
                    match r {
                        Ok(list) => {
                            self.ui.study_ai.chapters.data = Some(list);
                            self.ui.study_ai.chapters.done = done;
                            self.ui.study_ai.chapters.error = None;
                        }
                        Err(e) => self.ui.study_ai.chapters.error = Some(e),
                    }
                }
                if ended {
                    self.rt.study_ch_rx = None;
                    self.ui.study_ai.chapters.busy = false;
                    dirty = true;
                    let ok = self.ui.study_ai.chapters.error.is_none();
                    let done = self.ui.study_ai.chapters.done;
                    let total = self.ui.study_ai.chapters.total;
                    let data = self.ui.study_ai.chapters.data.clone();
                    let key = self.ui.study_ai.chapters.key.clone();
                    let bad = self.ui.study_ai.chapters.error.clone();
                    if ok && total > 0 && done >= total {
                        let list = data.unwrap_or_default();
                        if list.is_empty() {
                            // 真壳 `studyAnalyzeChapters` 末尾：空结果当失败抛
                            // 「模型没有返回可用的章节。」（7000ms）
                            self.ui.study_ai.chapters.error = Some("模型没有返回可用的章节。".into());
                            self.ui.toast = Some("章节生成失败：模型没有返回可用的章节。".into());
                            self.ui.toast_hide_at = Some(
                                std::time::Instant::now() + std::time::Duration::from_millis(7000),
                            );
                        } else {
                            let n = list.len();
                            let sig = self.study_sig("chapter-v1");
                            let entry = mt_core::study_store::Entry::signed(
                                serde_json::json!({ "version": 1, "chapters": list }),
                                crate::app::study_ai::now_ms(),
                                &sig,
                            );
                            self.library.study_store.cache.put(key, entry);
                            self.study_save();
                            self.ui.toast = Some(format!("已生成 {n} 个章节。"));
                            self.ui.toast_hide_at = Some(
                                std::time::Instant::now() + std::time::Duration::from_millis(3000),
                            );
                        }
                    } else if let Some(e) = bad {
                        self.ui.toast = Some(format!("章节生成失败：{e}"));
                        self.ui.toast_hide_at =
                            Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
                    }
                }
            }
            if self.rt.study_q_rx.is_some() {
                let mut ended = false;
                let mut got: Vec<(String, usize, Result<Vec<mt_core::study_ai::Quote>, String>)> =
                    Vec::new();
                if let Some(rx) = self.rt.study_q_rx.as_ref() {
                    loop {
                        match rx.try_recv() {
                            Ok(v) => got.push(v),
                            Err(std::sync::mpsc::TryRecvError::Empty) => break,
                            Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                                ended = true;
                                break;
                            }
                        }
                    }
                }
                for (key, done, r) in got {
                    if self.ui.study_ai.quotes.key != key {
                        continue;
                    }
                    dirty = true;
                    match r {
                        Ok(list) => {
                            self.ui.study_ai.quotes.data = Some(list);
                            self.ui.study_ai.quotes.done = done;
                            self.ui.study_ai.quotes.error = None;
                        }
                        Err(e) => self.ui.study_ai.quotes.error = Some(e),
                    }
                }
                if ended {
                    self.rt.study_q_rx = None;
                    self.ui.study_ai.quotes.busy = false;
                    dirty = true;
                    let ok = self.ui.study_ai.quotes.error.is_none();
                    let done = self.ui.study_ai.quotes.done;
                    let total = self.ui.study_ai.quotes.total;
                    let data = self.ui.study_ai.quotes.data.clone();
                    let key = self.ui.study_ai.quotes.key.clone();
                    let bad = self.ui.study_ai.quotes.error.clone();
                    if ok && total > 0 && done >= total {
                        let list = data.unwrap_or_default();
                        if list.is_empty() {
                            // 真壳 `studyAnalyzeQuotes` 末尾：空结果当失败抛
                            // 「模型没有返回可用的金句。」（7000ms）
                            self.ui.study_ai.quotes.error = Some("模型没有返回可用的金句。".into());
                            self.ui.toast = Some("金句生成失败：模型没有返回可用的金句。".into());
                            self.ui.toast_hide_at = Some(
                                std::time::Instant::now() + std::time::Duration::from_millis(7000),
                            );
                        } else {
                            let n = list.len();
                            let sig = self.study_sig("quote-v1");
                            let entry = mt_core::study_store::Entry::signed(
                                serde_json::json!({ "version": 1, "quotes": list }),
                                crate::app::study_ai::now_ms(),
                                &sig,
                            );
                            self.library.study_store.cache.put(key, entry);
                            self.study_save();
                            self.ui.toast = Some(format!("已挑出 {n} 句金句。"));
                            self.ui.toast_hide_at = Some(
                                std::time::Instant::now() + std::time::Duration::from_millis(3000),
                            );
                        }
                    } else if let Some(e) = bad {
                        self.ui.toast = Some(format!("金句生成失败：{e}"));
                        self.ui.toast_hide_at =
                            Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
                    }
                }
            }
        dirty
    }
}


/// 整集完整结果的落盘形状：扁平 + `version: 4`（与真壳 `merged.version = 4` 同形）。
fn episode_flat(ep: &mt_core::study_ai::Episode) -> serde_json::Value {
    let mut v = serde_json::to_value(ep).unwrap_or_default();
    if let Some(o) = v.as_object_mut() {
        o.insert("version".into(), serde_json::json!(4));
    }
    v
}
