//! `AppEvent` 的分发点：tick 里**只**在这里收后台结果。
//!
//! 规矩（新增异步任务照抄这几步）：
//! 1. `src/events.rs` 加一个 `AppEvent` 变体（带 `ep`/`path`/`key` 这类身份字段）；
//! 2. 需要「在飞」判断就加一个 `Task` 变体，spawn 前 `claim`、收结果时 `done`；
//! 3. 在下面 `on_event` 的 `match` 里加一个分支——只有这一处需要改。
//!
//! 过去是「`Runtime` 加一个 `Option<Receiver<T>>` + spawn 点自建通道 + tick 里补一段
//! `try_recv`」，三步漏一步就静默失效；现在漏的只有编译错误。

use crate::app::*;
use crate::events::{AppEvent, Task};

impl AppState {
    /// 任务在飞？（替代以前「`Option<Receiver>` 是 `Some` 就当在飞」的读法）
    pub(crate) fn busy(&self, t: Task) -> bool {
        self.rt.inflight().contains(&t)
    }

    pub(crate) fn claim(&mut self, t: Task) {
        self.rt.inflight_mut().insert(t);
    }

    pub(crate) fn done(&mut self, t: Task) {
        self.rt.inflight_mut().remove(&t);
    }

    /// 把通道里的消息全部消化掉。返回 `true` 表示这一 tick 有可见变化。
    pub(crate) fn drain_events(&mut self, cx: &mut Context<Self>) -> bool {
        let mut dirty = false;
        while let Ok(ev) = self.rt.bus().try_recv() {
            crate::log_debug!("event", "{}", ev.name());
            if self.on_event(ev, cx) {
                dirty = true;
            }
        }
        dirty
    }

    fn toast_for(&mut self, msg: String, ms: u64) {
        *self.ui.toast_mut() = Some(msg);
        *self.ui.toast_hide_at_mut() =
            Some(std::time::Instant::now() + std::time::Duration::from_millis(ms));
    }

    fn on_event(&mut self, ev: AppEvent, cx: &mut Context<Self>) -> bool {
        match ev {
            AppEvent::Doc { ep, doc } => {
                // 这一集的拉稿回来了（成功失败都算结束），清掉在飞标记
                if self.rt.doc_fetch().as_deref() == Some(ep.as_str()) {
                    *self.rt.doc_fetch_mut() = None;
                }
                // 换集之后迟到的旧文字稿：直接丢（以前是把接收端置 `None` 来作废）
                if self.rt.doc_for() != &ep {
                    return false;
                }
                if doc.is_some() {
                    if self.rt.doc_base().is_some() {
                        // 已套用实验数据：后台原稿回来只更新还原基线，不覆盖当前实验稿
                        *self.rt.doc_base_mut() = doc;
                    } else {
                        *self.rt.doc_mut() = doc;
                    }
                }
                // 真壳语义：打开过的单集自动进「文字稿库」索引
                if self
                    .rt
                    .doc()
                    .as_ref()
                    .map(|d| !d.cues.is_empty())
                    .unwrap_or(false)
                {
                    let id = self.rt.doc_for().clone();
                    self.library.indexed_mut().insert(id);
                }
                true
            }
            AppEvent::Graph { ep, res } => {
                self.done(Task::Graph);
                match res {
                    Ok(g) => {
                        if self.current_episode().map(|e| e.id == ep).unwrap_or(false) {
                            *self.rt.graph_mut() = Some(g);
                            *self.rt.graph_key_mut() = ep;
                        }
                    }
                    Err(e) => {
                        *self.rt.graph_fail_mut() = ep;
                        self.toast_for(format!("音频图分析失败：{e}"), 3200);
                    }
                }
                true
            }
            AppEvent::AiProbe(msg) => {
                self.done(Task::AiProbe);
                self.toast_for(msg, 2600);
                true
            }
            AppEvent::AiModels(res) => {
                self.done(Task::AiModels);
                match res {
                    Ok(list) => {
                        let n = list.len();
                        *self.rt.ai_models_mut() = list;
                        *self.rt.ai_models_status_mut() = Some((format!("拉到 {n} 个模型"), false));
                    }
                    Err(e) => {
                        *self.rt.ai_models_mut() = Vec::new();
                        *self.rt.ai_models_status_mut() = Some((e.to_string(), true));
                    }
                }
                true
            }
            AppEvent::TrProbe(res) => {
                self.done(Task::TrProbe);
                *self.rt.tr_status_mut() = Some(match res {
                    Ok(msg) => (format!("可用：{msg}"), false),
                    Err(e) => (format!("失败：{e}"), true),
                });
                true
            }
            AppEvent::TrPrime(pairs) => {
                self.done(Task::TrPrime);
                let mut dirty = false;
                for (text, zh) in pairs {
                    self.rt.tr_inflight_mut().remove(&text);
                    let mut n = 0;
                    if let Some(doc) = self.rt.doc_mut().as_mut() {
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
                        self.toast_for(format!("已自动翻译 {n} 句"), 2200);
                        // 译文写进了 doc：必须主动重绘，否则阅读页停在旧帧
                        dirty = true;
                    }
                }
                dirty
            }
            AppEvent::Asr { ep, res } => {
                self.done(Task::Asr);
                match res {
                    Ok(segs) => {
                        let n = segs.len();
                        self.apply_asr(&ep, segs);
                        *self.rt.asr_status_mut() = Some((format!("转写完成 · {n} 段"), false));
                        self.toast_for(format!("离线转写完成 · {n} 段，可继续自动翻译"), 3200);
                    }
                    Err(e) => {
                        *self.rt.asr_status_mut() = Some((format!("失败：{e}"), true));
                        self.toast_for(format!("离线转写失败：{e}"), 4000);
                    }
                }
                true
            }
            AppEvent::ClipNow { seq, res } => {
                let Some(c) = self.rt.clip_now_mut().as_mut() else {
                    return false;
                };
                if c.seq != seq {
                    return false;
                }
                c.loading = false;
                match res {
                    Ok(text) => {
                        c.text = text;
                        c.error.clear();
                    }
                    Err(e) => {
                        c.text.clear();
                        c.error = e.to_string();
                    }
                }
                true
            }
            AppEvent::Caption {
                seq,
                text,
                listening,
                silent,
                active,
                err,
            } => {
                if self.rt.caption_gen() != seq {
                    return false;
                }
                let mut err_msg = None;
                {
                    let s = self.rt.caption_mut();
                    if let Some(msg) = err {
                        s.on = false;
                        s.listening = false;
                        s.silent = true;
                        s.error = msg.clone();
                        err_msg = Some(msg);
                    } else {
                        s.on = active;
                        s.listening = listening;
                        s.silent = silent;
                        if !text.trim().is_empty() {
                            s.text = text;
                        }
                        if !active {
                            s.listening = false;
                        }
                    }
                }
                if let Some(msg) = err_msg {
                    self.toast_for(format!("桌面字幕失败：{msg}"), 3600);
                }
                true
            }
            AppEvent::LiveAsr { ep, seq, res } => {
                // 旧会话/换集后的迟到结果丢弃
                if !self.rt.live_on()
                    || self.rt.live_seq() != seq
                    || self.current_episode().map(|e| e.id.as_str()) != Some(ep.as_str())
                {
                    return false;
                }
                match res {
                    Ok(text) => {
                        *self.rt.live_err_mut() = false;
                        *self.rt.live_progress_mut() = 0.8;
                        if !text.trim().is_empty() {
                            *self.rt.live_text_mut() = text.clone();
                            self.live_append_line(&text);
                        }
                    }
                    Err(e) => {
                        *self.rt.live_err_mut() = true;
                        *self.rt.live_progress_mut() = 0.;
                        *self.rt.live_text_mut() = format!("实时识别不可用：{e}");
                    }
                }
                true
            }
            AppEvent::VidAsr { path, res } => {
                self.done(Task::VidAsr);
                // 换过视频：旧结果不该贴到新视频上
                if self.video_current().map(|(p, _)| p).as_deref() != Some(path.as_str()) {
                    return false;
                }
                match res {
                    Ok(segs) => {
                        let n = segs.len();
                        *self.rt.vid_cues_mut() = segs;
                        *self.rt.vid_asr_mut() =
                            Some((format!("转写完成 · {n} 句（拖动后从新位置重来）"), false));
                    }
                    Err(e) => *self.rt.vid_asr_mut() = Some((format!("转写失败：{e}"), true)),
                }
                true
            }
            AppEvent::Word { word, res } => {
                // 只有当前面板的词才收（用户可能已经换词或关掉面板）
                if let Some(panel) = self.ui.word_mut().as_mut()
                    && panel.word == word
                {
                    panel.state = match res {
                        Ok(e) => crate::state::ui::WordState::Ready(e),
                        Err(msg) => crate::state::ui::WordState::Failed(msg.to_string()),
                    };
                    return true;
                }
                false
            }
            AppEvent::StudyCard { key, res } => {
                self.done(Task::StudyCard);
                self.study_card_done(key, res);
                true
            }
            AppEvent::StudyAsk { idx, res } => {
                self.done(Task::StudyAsk);
                self.study_ask_done(idx, res);
                true
            }
            AppEvent::StudyEp { key, done, res } => {
                self.study_ep_chunk(key, done, res);
                true
            }
            AppEvent::StudyEpEnd => {
                self.done(Task::StudyEp);
                self.study_ep_end()
            }
            AppEvent::StudyCh { key, done, res } => {
                self.study_ch_chunk(key, done, res);
                true
            }
            AppEvent::StudyChEnd => {
                self.done(Task::StudyCh);
                self.study_ch_end()
            }
            AppEvent::StudyQ { key, done, res } => {
                self.study_q_chunk(key, done, res);
                true
            }
            AppEvent::StudyQEnd => {
                self.done(Task::StudyQ);
                self.study_q_end()
            }
            AppEvent::Feed(res) => {
                self.done(Task::Feed);
                *self.rt.feed_waiting_mut() = None;
                match res {
                    Ok(show) => {
                        let n = show.items.len();
                        let name = show.name.clone();
                        let slug = show.slug();
                        let old_keys: Vec<String> = self
                            .library
                            .custom()
                            .iter()
                            .find(|c| c.slug() == slug)
                            .map(|c| {
                                c.episodes()
                                    .iter()
                                    .map(|e| {
                                        if e.audio_url.is_empty() {
                                            e.title.clone()
                                        } else {
                                            e.audio_url.clone()
                                        }
                                    })
                                    .collect()
                            })
                            .unwrap_or_default();
                        self.on_feed_refreshed(&old_keys, &show);
                        self.library.custom_mut().retain(|c| c.slug() != slug);
                        self.library.custom_mut().insert(0, show);
                        self.library.subscribed_mut().insert(slug);
                        self.sync_custom_episodes();
                        self.save();
                        self.toast_for(format!("已订阅「{}」· {} 集", name, n), 2600);
                    }
                    Err(e) => self.toast_for(e.to_string(), 3200),
                }
                // 队列里还有下一条就接着拉
                self.pump_feed_queue(cx);
                self.maybe_finish_refresh(cx);
                true
            }
            AppEvent::ShowFeed { slug, res } => {
                self.rt.show_feed_loading_mut().remove(&slug);
                match res {
                    Ok(feed) => {
                        let eps = self.show_full_episodes(&slug, &feed);
                        let n = eps.len();
                        self.rt.show_feed_errors_mut().remove(&slug);
                        self.cache_show_feed(&slug, &eps);
                        self.rt.show_feeds_mut().insert(slug, eps);
                        *self.library.show_all_mut() = true;
                        self.sync_custom_episodes();
                        self.toast_for(format!("已加载 {n} 集"), 2600);
                    }
                    Err(e) => {
                        let msg = e.to_string();
                        self.rt.show_feed_errors_mut().insert(slug, msg.clone());
                        self.toast_for(format!("读取 feed 失败：{msg}"), 3600);
                    }
                }
                cx.notify();
                true
            }
            AppEvent::Search(res) => {
                *self.ui.searching_mut() = false;
                match res {
                    Ok(hits) => {
                        *self.ui.search_err_mut() = None;
                        *self.ui.search_hits_mut() = hits;
                    }
                    Err(e) => {
                        self.ui.search_hits_mut().clear();
                        *self.ui.search_err_mut() = Some(e.to_string());
                    }
                }
                true
            }
            AppEvent::Ask(res) => self.ask_result(res),
            AppEvent::Download { id, msg } => self.download_msg(id, msg, cx),
            AppEvent::Model { id, msg } => self.model_msg(id, msg, cx),
            AppEvent::LocalAsr {
                id,
                done,
                total,
                res,
            } => self.local_asr_msg(id, done, total, res, cx),
            AppEvent::Chapters { ep, url, res } => self.chapters_msg(ep, url, res),
            AppEvent::VideoReady { path, wav, base } => {
                self.video_ready(path, wav, base, cx);
                true
            }
        }
    }
}
