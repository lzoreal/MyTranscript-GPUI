//! 「学英语」后台结果的处理函数（由 `app::dispatch` 在收到 `AppEvent` 时调用）。
//!
//! 以前这里是 `study_tick()`：自己 `try_recv` 五条通道、还要靠「发送端断开」判断
//! 多块流结束。现在收消息在 `dispatch::on_event`，这里只剩「拿到一块 / 整条结束」的落地逻辑。

use crate::app::*;

impl AppState {
    /// 当前句分析回来了：`key` 对得上才填卡（换句之后迟到的结果直接丢）。
    pub(crate) fn study_card_done(
        &mut self,
        key: String,
        r: crate::error::AppResult<mt_core::study_ai::Current>,
    ) {
        let card = &mut self.ui.study_ai_mut().card;
        if card.key == key {
            card.busy = false;
            match r {
                Ok(data) => {
                    card.data = Some(data);
                    card.error = None;
                }
                Err(e) => {
                    card.data = None;
                    card.error = Some(e.to_string());
                }
            }
        }
        // 成功的结果立刻进缓存：换句再回来直接显示（真壳 `studyCache[key] = {at, data}`）
        if self.ui.study_ai().card.error.is_none()
            && let Some(data) = self.ui.study_ai().card.data.clone()
        {
            self.study_put_current(&key, &data);
        }
    }

    /// 问答回来（按 turn 下标回填，防止错位）。
    pub(crate) fn study_ask_done(
        &mut self,
        idx: usize,
        r: crate::error::AppResult<mt_core::study_ai::Answer>,
    ) {
        if let Some(turn) = self.ui.study_ai_mut().ask.turns.get_mut(idx) {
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
                    turn.error = Some(e.to_string());
                }
            }
        }
        // 答案回填后立刻落盘（问句在提问那一刻已经写过一次）
        self.study_persist_turn(idx);
    }

    /// 整集：一块回来（`key` 是这一轮的签名，换集/换配置后的旧块直接丢）。
    pub(crate) fn study_ep_chunk(
        &mut self,
        key: String,
        done: usize,
        r: crate::error::AppResult<mt_core::study_ai::Episode>,
    ) {
        if self.ui.study_ai().ep.key != key {
            return;
        }
        match r {
            Ok(data) => {
                // 断点：每块完成就写一次 `ep:<id>:partial`（签名 + 块数 + 已完成数）
                let total = self.ui.study_ai().ep.total.max(1);
                let sig = self.study_sig("ads-v1|phrases-v1");
                let entry = mt_core::study_store::Entry::partial(
                    serde_json::to_value(&data).unwrap_or_default(),
                    crate::app::study_ai::now_ms(),
                    &sig,
                    total,
                    done,
                );
                self.library
                    .study_store_mut()
                    .cache
                    .put(format!("{key}:partial"), entry);
                self.ui.study_ai_mut().ep.data = Some(data);
                self.ui.study_ai_mut().ep.done = done;
                self.ui.study_ai_mut().ep.error = None;
                self.study_save();
            }
            Err(e) => {
                self.ui.study_ai_mut().ep.error = Some(e.to_string());
            }
        }
    }

    /// 整集：这一轮结束（正常收工、提前 return、panic 都会走到——见 `events::StreamEnd`）。
    pub(crate) fn study_ep_end(&mut self) -> bool {
        self.ui.study_ai_mut().ep.busy = false;
        // 全部块到齐：写完整缓存 `ep:<id>`（带 `version: 4`）并删断点。
        // 「完整」的判据是 `data.version`，不是「有个 ep: 键」——真壳同口径。
        let done = self.ui.study_ai().ep.done;
        let total = self.ui.study_ai().ep.total;
        let ok = self.ui.study_ai().ep.error.is_none();
        let data = self.ui.study_ai().ep.data.clone();
        let key = self.ui.study_ai().ep.key.clone();
        if ok
            && total > 0
            && done >= total
            && let Some(data) = data
        {
            let sig = self.study_sig("ads-v1|phrases-v1");
            let full = mt_core::study_store::Entry::signed(
                episode_flat(&data),
                crate::app::study_ai::now_ms(),
                &sig,
            );
            self.library.study_store_mut().cache.put(key.clone(), full);
            self.library
                .study_store_mut()
                .cache
                .remove(&format!("{key}:partial"));
        }
        self.study_save();
        true
    }

    /// 章节：一块回来。
    pub(crate) fn study_ch_chunk(
        &mut self,
        key: String,
        done: usize,
        r: crate::error::AppResult<Vec<mt_core::study_ai::Chapter>>,
    ) {
        if self.ui.study_ai().chapters.key != key {
            return;
        }
        match r {
            Ok(list) => {
                self.ui.study_ai_mut().chapters.data = Some(list);
                self.ui.study_ai_mut().chapters.done = done;
                self.ui.study_ai_mut().chapters.error = None;
            }
            Err(e) => self.ui.study_ai_mut().chapters.error = Some(e.to_string()),
        }
    }

    /// 章节：这一轮结束。
    pub(crate) fn study_ch_end(&mut self) -> bool {
        self.ui.study_ai_mut().chapters.busy = false;
        let ok = self.ui.study_ai().chapters.error.is_none();
        let done = self.ui.study_ai().chapters.done;
        let total = self.ui.study_ai().chapters.total;
        let data = self.ui.study_ai().chapters.data.clone();
        let key = self.ui.study_ai().chapters.key.clone();
        let bad = self.ui.study_ai().chapters.error.clone();
        if ok && total > 0 && done >= total {
            let list = data.unwrap_or_default();
            if list.is_empty() {
                // 真壳 `studyAnalyzeChapters` 末尾：空结果当失败抛
                // 「模型没有返回可用的章节。」（7000ms）
                self.ui.study_ai_mut().chapters.error = Some("模型没有返回可用的章节。".into());
                *self.ui.toast_mut() = Some("章节生成失败：模型没有返回可用的章节。".into());
                *self.ui.toast_hide_at_mut() =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
            } else {
                let n = list.len();
                let sig = self.study_sig("chapter-v1");
                let entry = mt_core::study_store::Entry::signed(
                    serde_json::json!({ "version": 1, "chapters": list }),
                    crate::app::study_ai::now_ms(),
                    &sig,
                );
                self.library.study_store_mut().cache.put(key, entry);
                self.study_save();
                *self.ui.toast_mut() = Some(format!("已生成 {n} 个章节。"));
                *self.ui.toast_hide_at_mut() =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(3000));
            }
        } else if let Some(e) = bad {
            *self.ui.toast_mut() = Some(format!("章节生成失败：{e}"));
            *self.ui.toast_hide_at_mut() =
                Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
        }
        true
    }

    /// 金句：一块回来。
    pub(crate) fn study_q_chunk(
        &mut self,
        key: String,
        done: usize,
        r: crate::error::AppResult<Vec<mt_core::study_ai::Quote>>,
    ) {
        if self.ui.study_ai().quotes.key != key {
            return;
        }
        match r {
            Ok(list) => {
                self.ui.study_ai_mut().quotes.data = Some(list);
                self.ui.study_ai_mut().quotes.done = done;
                self.ui.study_ai_mut().quotes.error = None;
            }
            Err(e) => self.ui.study_ai_mut().quotes.error = Some(e.to_string()),
        }
    }

    /// 金句：这一轮结束。
    pub(crate) fn study_q_end(&mut self) -> bool {
        self.ui.study_ai_mut().quotes.busy = false;
        let ok = self.ui.study_ai().quotes.error.is_none();
        let done = self.ui.study_ai().quotes.done;
        let total = self.ui.study_ai().quotes.total;
        let data = self.ui.study_ai().quotes.data.clone();
        let key = self.ui.study_ai().quotes.key.clone();
        let bad = self.ui.study_ai().quotes.error.clone();
        if ok && total > 0 && done >= total {
            let list = data.unwrap_or_default();
            if list.is_empty() {
                // 真壳 `studyAnalyzeQuotes` 末尾：空结果当失败抛
                // 「模型没有返回可用的金句。」（7000ms）
                self.ui.study_ai_mut().quotes.error = Some("模型没有返回可用的金句。".into());
                *self.ui.toast_mut() = Some("金句生成失败：模型没有返回可用的金句。".into());
                *self.ui.toast_hide_at_mut() =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
            } else {
                let n = list.len();
                let sig = self.study_sig("quote-v1");
                let entry = mt_core::study_store::Entry::signed(
                    serde_json::json!({ "version": 1, "quotes": list }),
                    crate::app::study_ai::now_ms(),
                    &sig,
                );
                self.library.study_store_mut().cache.put(key, entry);
                self.study_save();
                *self.ui.toast_mut() = Some(format!("已挑出 {n} 句金句。"));
                *self.ui.toast_hide_at_mut() =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(3000));
            }
        } else if let Some(e) = bad {
            *self.ui.toast_mut() = Some(format!("金句生成失败：{e}"));
            *self.ui.toast_hide_at_mut() =
                Some(std::time::Instant::now() + std::time::Duration::from_millis(7000));
        }
        true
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
