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
use crate::error::{AppError, AppResult};
use crate::events::{AppEvent, Task};
use std::path::Path;

#[derive(Debug, PartialEq, Eq)]
enum ScanReply {
    Stale,
    Apply,
    ApplyAndCleanup,
}

/// 决定一次媒体扫描回包如何落地：旧世代直接丢弃；最新结果回填后按需执行挂起的离线清理。
fn classify_scan_reply(seq: u64, latest: u64, cleanup_pending: bool) -> ScanReply {
    if seq != latest {
        ScanReply::Stale
    } else if cleanup_pending {
        ScanReply::ApplyAndCleanup
    } else {
        ScanReply::Apply
    }
}

/// 面向旧设置页文案的错误文本：IO 错误取底层 `io::Error` 原文，其余保留分类前缀。
fn io_error_text(e: &AppError) -> String {
    match e {
        AppError::Io(io) => io.to_string(),
        other => other.to_string(),
    }
}

fn opml_import_error_toast(e: &AppError) -> String {
    format!("{IO_FAIL_READ}：{}", io_error_text(e))
}

/// 导出事件共用结果文案：成功由调用方拼数量/路径，失败统一剥掉多余的 IO 分类前缀。
fn export_result_toast(
    res: &AppResult<()>,
    fail_prefix: &str,
    on_ok: impl FnOnce() -> String,
) -> String {
    match res {
        Ok(()) => on_ok(),
        Err(e) => format!("{fail_prefix}：{}", io_error_text(e)),
    }
}

fn opml_export_toast(n: usize, path: &Path, res: &AppResult<()>) -> String {
    export_result_toast(res, IO_FAIL_WRITE, || {
        format!("已导出 {n} 条订阅到 {}", path.display())
    })
}

fn anki_export_toast(n: usize, path: &Path, res: &AppResult<()>) -> String {
    export_result_toast(res, IO_FAIL_EXPORT, || {
        format!(
            "已导出 {n} 个生词到 {}（Anki「导入文件」选它）",
            path.display()
        )
    })
}

fn kb_export_toast(ok: usize, root: &Path) -> String {
    format!("已导出 {ok} 个 Markdown 文件到 {}", root.display())
}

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
        self.arm_toast(msg, ms);
    }

    fn on_event(&mut self, ev: AppEvent, cx: &mut Context<Self>) -> bool {
        match ev {
            AppEvent::Doc { ep, doc } => {
                // 这一集的拉稿回来了（成功失败都算结束），清掉在飞标记
                if self.rt.doc_fetch().as_deref() == Some(ep.as_str()) {
                    *self.rt.doc_fetch_mut() = None;
                }
                let wait = self.rt.dl_tr_wait_mut().remove(&ep);
                if doc.is_some() {
                    // 官方稿到达：清掉本机 ASR 派生标记，确保迟到/并行的 ASR 结果不会覆盖它。
                    // 若 ASR 恰好在官方稿落盘之后、本事件分发之前覆盖了缓存，这里用官方稿再写回一次。
                    crate::asr::clear_cached(&ep);
                    if let Some(d) = doc.as_ref() {
                        crate::transcript::store_doc(&ep, d);
                    }
                    self.invalidate_search_doc(&ep);
                    self.rt.dl_asr_err_mut().remove(&ep);
                    self.library.indexed_mut().insert(ep.clone());
                }
                if let Some(auto) = wait {
                    self.refresh_media();
                    if doc.is_some() {
                        self.toast_for(
                            if auto {
                                "已下载音频与文字稿，断网也能跟读".into()
                            } else {
                                "文字稿已保存到本机".into()
                            },
                            3200,
                        );
                    } else if auto {
                        if self.library.downloaded().contains(&ep)
                            || crate::app::soundbite::find_local_media(&ep).is_some()
                        {
                            // 拉稿失败时先异步复核磁盘缓存：可能已有可用稿或 ASR 缓存，
                            // 有稿直接 READY，无稿才询问本机转写（不重新拉远程稿）。
                            let id = ep.clone();
                            let tx = self.rt.bus().sender();
                            if !crate::task::pool().submit(move || {
                                let has_doc = crate::transcript::has_valid_cache(&id);
                                let _ = tx.send(AppEvent::PostDownload {
                                    id,
                                    n: 0,
                                    has_doc,
                                    fetch_failed: true,
                                });
                            }) {
                                self.toast_for("文字稿下载失败".into(), 3600);
                            }
                        } else {
                            self.toast_for("文字稿下载失败".into(), 3600);
                        }
                    } else {
                        self.toast_for("文字稿下载失败".into(), 3600);
                    }
                }
                // 换集之后迟到的旧文字稿：当前集不采用；但下载补拉的稿已落盘，
                // 需要刷新本机媒体列表并通知页面重绘。
                if self.rt.doc_for() != &ep {
                    if doc.is_some() {
                        if wait.is_none() && self.ui.page() == Page::Downloads {
                            self.refresh_media();
                            self.toast_for("文字稿已保存到本机".into(), 2800);
                        }
                        return true;
                    }
                    return wait.is_some();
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
            AppEvent::DocCached { ep, doc } => {
                if self.rt.doc_fetch().as_deref() == Some(ep.as_str()) {
                    *self.rt.doc_fetch_mut() = None;
                }
                if self.rt.doc_for() != &ep {
                    return false;
                }
                if let Some(d) = doc {
                    if self.rt.doc_base().is_some() {
                        *self.rt.doc_base_mut() = Some(d);
                    } else {
                        *self.rt.doc_mut() = Some(d);
                    }
                    if self
                        .rt
                        .doc()
                        .as_ref()
                        .map(|d| !d.cues.is_empty())
                        .unwrap_or(false)
                    {
                        self.library.indexed_mut().insert(ep);
                    }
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
            AppEvent::TrPrime { attempted, pairs } => {
                self.done(Task::TrPrime);
                let mut dirty = false;
                let ok_texts: std::collections::HashSet<&str> =
                    pairs.iter().map(|(t, _)| t.as_str()).collect();
                // 在飞标记必须按「本次尝试的全部原文」清理：失败/空译文不清理会让这些句子
                // 永远留在 tr_inflight 里，之后再也不重试。
                let now = std::time::Instant::now();
                for text in &attempted {
                    self.rt.tr_inflight_mut().remove(text);
                    if ok_texts.contains(text.as_str()) {
                        self.rt.tr_failed_mut().remove(text);
                    } else {
                        let fails = self
                            .rt
                            .tr_failed()
                            .get(text)
                            .map(|(n, _)| n.saturating_add(1))
                            .unwrap_or(1);
                        let shift = fails.saturating_sub(1).min(4);
                        let secs = 15u64.saturating_mul(1u64 << shift).min(240);
                        self.rt.tr_failed_mut().insert(
                            text.clone(),
                            (fails, now + std::time::Duration::from_secs(secs)),
                        );
                    }
                }
                if self.rt.tr_failed().len() > 512 {
                    self.rt.tr_failed_mut().retain(|_, (_, until)| *until > now);
                }
                for (text, zh) in pairs {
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
                if self.rt.dl_asr().as_deref() == Some(ep.as_str()) {
                    *self.rt.dl_asr_mut() = None;
                    *self.rt.dl_asr_batch_mut() = None;
                    *self.rt.dl_asr_prog_mut() = None;
                    *self.rt.dl_asr_cancel_mut() = None;
                }
                match res {
                    Ok(segs) if segs.is_empty() => {
                        let e = "没有识别出语音（确认音频可播放）".to_string();
                        *self.rt.asr_status_mut() = Some((format!("失败：{e}"), true));
                        self.toast_for(format!("离线转写失败：{e}"), 4200);
                    }
                    Ok(segs) => {
                        let n = segs.len();
                        if self.apply_asr(&ep, segs) {
                            self.refresh_media();
                            *self.rt.asr_status_mut() = Some((format!("转写完成 · {n} 段"), false));
                            self.toast_for(format!("离线转写完成 · {n} 段，可继续自动翻译"), 3200);
                        } else {
                            self.refresh_media();
                            *self.rt.asr_status_mut() =
                                Some(("已有公开文字稿，未覆盖本机转写".into(), false));
                            self.toast_for("已有公开文字稿，未覆盖本机转写".into(), 3600);
                        }
                    }
                    Err(e) if crate::asr::is_canceled(&e) => {
                        *self.rt.asr_status_mut() = Some(("已取消转写".into(), false));
                        self.toast_for("已取消转写".into(), 2600);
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
            AppEvent::LiveAsr {
                ep,
                seq,
                at,
                ahead,
                res,
            } => {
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
                        let lead = self.prefs.advance_secs();
                        *self.rt.live_ahead_mut() = ahead.max(0.);
                        // 进度条口径对齐真壳：提前量 > 0 时按 已提前 / 提前量 填充，0 时满格
                        *self.rt.live_progress_mut() = live::live_pct(ahead, lead);
                        if !text.trim().is_empty() {
                            *self.rt.live_text_mut() = text.clone();
                            self.live_append_line_at(at, &text);
                        }
                    }
                    Err(e) => {
                        *self.rt.live_err_mut() = true;
                        *self.rt.live_progress_mut() = 0.;
                        *self.rt.live_ahead_mut() = 0.;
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
                // 只缓存 AI 结果：词典回退可能是 AI 临时失败时的降级，不能把缓存毒化。
                if let Ok(e) = &res
                    && e.ai
                {
                    let key = crate::word::cache_key(&word);
                    let sig = self.study_sig("word-v1");
                    let entry = mt_core::study_store::Entry::signed(
                        serde_json::to_value(e).unwrap_or_default(),
                        crate::word::now_ms(),
                        &sig,
                    );
                    self.library.study_store_mut().cache.put(key, entry);
                    self.study_save();
                }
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
            AppEvent::RadioNowPlaying { station_id, now } => {
                let live = self.library.radio_live();
                let is_active = live.station_id == station_id;
                let changed_key = now.as_ref().map(|n| format!("{}|{}", n.artist, n.title));
                let prev_key = live.lyrics_for.clone();
                {
                    let live = self.library.radio_live_mut();
                    if live.poll_for == station_id {
                        live.poll_for.clear();
                        live.loading = false;
                    }
                    if is_active {
                        if now.is_some() {
                            live.now = now;
                        }
                        live.next_poll_ms = crate::feed::now_ms() + 20_000;
                    }
                }
                if is_active && let Some(key) = changed_key {
                    let should_fetch = key != prev_key && !key.ends_with('|');
                    if should_fetch {
                        let (artist, title) = self
                            .library
                            .radio_live()
                            .now
                            .as_ref()
                            .map(|n| (n.artist.clone(), n.title.clone()))
                            .unwrap_or_default();
                        {
                            let live = self.library.radio_live_mut();
                            live.lyrics_for = key.clone();
                            live.lyrics = Vec::new();
                            live.lyrics_versions.clear();
                            live.lyrics_version = 0;
                            live.lyrics_search_open = false;
                            live.lyrics_searching = false;
                            live.lyrics_search_miss = false;
                            live.lyrics_loading = !title.trim().is_empty();
                        }
                        if !title.trim().is_empty() {
                            let tx = self.rt.bus().sender();
                            crate::task::net_pool().submit(move || {
                                let versions = crate::feed::fetch_lyric_versions(&artist, &title);
                                let _ = tx.send(AppEvent::RadioLyrics { key, versions });
                            });
                        }
                    }
                }
                true
            }
            AppEvent::RadioSchedule {
                station_id,
                schedule,
            } => {
                let live = self.library.radio_live_mut();
                if live.schedule_for == station_id {
                    live.schedule_for.clear();
                    live.schedule_loading = false;
                }
                if live.station_id == station_id {
                    match schedule {
                        Some(s) => {
                            live.schedule = Some(s);
                            live.schedule_error.clear();
                        }
                        None => {
                            live.schedule = None;
                            live.schedule_error = "今天暂无节目单".to_string();
                        }
                    }
                }
                true
            }
            AppEvent::RadioDetailSchedule { url, schedule } => {
                let d = self.ui.radio_detail_mut();
                if d.requested_for == url {
                    d.requested_for.clear();
                    d.loading = false;
                    if d.url == url {
                        match schedule {
                            Some(s) => {
                                d.schedule = Some(s);
                                d.error.clear();
                            }
                            None => {
                                d.schedule = None;
                                d.error = "今天暂无节目单".to_string();
                            }
                        }
                    }
                }
                true
            }
            AppEvent::RadioLyrics { key, versions } => {
                if self.library.radio_live().lyrics_for == key {
                    let idx = crate::feed::preferred_version_index(&versions).unwrap_or(0);
                    self.apply_radio_lyrics_version(versions, idx);
                    let live = self.library.radio_live_mut();
                    live.lyrics_loading = false;
                    live.lyrics_search_open = false;
                }
                true
            }
            AppEvent::RadioLyricsSearch { query, versions } => {
                let current = self.ui.lyrics_q().trim().to_string();
                if query == current {
                    let applied = {
                        let live = self.library.radio_live_mut();
                        live.lyrics_searching = false;
                        if versions.is_empty() {
                            live.lyrics_search_miss = true;
                            false
                        } else {
                            live.lyrics_search_miss = false;
                            live.lyrics_search_open = false;
                            true
                        }
                    };
                    if applied {
                        let idx = crate::feed::preferred_version_index(&versions).unwrap_or(0);
                        self.apply_radio_lyrics_version(versions, idx);
                    }
                }
                true
            }
            AppEvent::Ov { key, res } => {
                self.ov_done(key, res);
                true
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
                        // 拉回来的其实是内置目录里已有的节目（OPML 导入 / 手动 RSS / 旧重复条目）：
                        // 并入内置订阅并清掉同 feed 的自定义副本，不再多出一条同名 RSS。
                        if let Some(b) = self.builtin_show_for(&show.feed, &show.name) {
                            self.library.custom_mut().retain(|c| c.slug() != slug);
                            self.library.subscribed_mut().insert(b.slug.clone());
                            self.sync_custom_episodes();
                            self.save();
                            self.toast_for(format!("已订阅「{}」", b.name), 2600);
                        } else {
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
            AppEvent::PodcastPreview { key, res } => {
                let current = self.ui.podcast_detail().is_some_and(|p| p.key == key);
                if !current {
                    return false;
                }
                if let Some(p) = self.ui.podcast_detail_mut().as_mut() {
                    match res {
                        Ok(show) => {
                            if p.author.trim().is_empty() && !show.author.trim().is_empty() {
                                p.author = show.author.clone();
                            }
                            if p.name.trim().is_empty() && !show.name.trim().is_empty() {
                                p.name = show.name.clone();
                            }
                            let eps = show
                                .items
                                .iter()
                                .take(8)
                                .map(|it| crate::state::ui::PodcastPreviewEpisode {
                                    title: it.title.clone(),
                                    date: it.date.clone(),
                                    seconds: it.seconds,
                                })
                                .collect();
                            p.status = crate::state::ui::PodcastPreviewStatus::Ready(eps);
                        }
                        Err(e) => {
                            p.status =
                                crate::state::ui::PodcastPreviewStatus::Failed(e.to_string());
                        }
                    }
                }
                cx.notify();
                true
            }
            AppEvent::AskLibHits {
                ep,
                req,
                mode,
                hits,
                corpus_n,
            } => self.ask_lib_hits(ep, req, mode, hits, corpus_n, cx),
            AppEvent::SearchDocs { items } => {
                self.on_search_docs(items);
                true
            }
            AppEvent::IndexScan { ids } => {
                self.done(Task::IndexScan);
                let mut added = 0usize;
                for id in ids {
                    if self.library.indexed_mut().insert(id) {
                        added += 1;
                    }
                }
                let total = self.library.indexed().len();
                if added == 0 {
                    self.toast_for(
                        format!("索引已是最新：{total} 集（没有文字稿缓存的单集不会被索引）"),
                        2600,
                    );
                } else {
                    self.toast_for(format!("已索引 {added} 集，共 {total} 集"), 2600);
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
            AppEvent::DlAsr {
                id,
                next,
                done,
                total,
                res,
                finished,
            } => {
                let mut last_err: Option<String> = None;
                let mut canceled = false;
                let mut skipped = false;
                // 删除本机文件可能发生在转写进行中：音频没了就不允许再把派生稿写回磁盘。
                let still_downloaded = crate::app::soundbite::find_local_media(&id).is_some();
                match res {
                    Ok(segs) if segs.is_empty() => {
                        let e = "没有识别出语音（确认音频可播放）".to_string();
                        if still_downloaded {
                            self.rt.dl_asr_err_mut().insert(id.clone(), e.clone());
                            last_err = Some(e);
                        }
                    }
                    Ok(segs) => {
                        if still_downloaded {
                            if self.apply_asr(&id, segs) {
                                self.rt.dl_asr_err_mut().remove(&id);
                            } else {
                                skipped = true;
                                self.rt.dl_asr_err_mut().remove(&id);
                            }
                        } else {
                            skipped = true;
                        }
                    }
                    Err(e) if crate::asr::is_canceled(&e) => {
                        canceled = true;
                        self.rt.dl_asr_err_mut().remove(&id);
                    }
                    Err(e) => {
                        let es = e.to_string();
                        if still_downloaded {
                            self.rt.dl_asr_err_mut().insert(id.clone(), es.clone());
                            last_err = Some(es);
                        }
                    }
                }
                self.refresh_media();
                if !finished {
                    *self.rt.dl_asr_mut() = next;
                    *self.rt.dl_asr_prog_mut() = None;
                    *self.rt.dl_asr_batch_mut() = Some((done as u64, total as u64));
                    *self.rt.asr_status_mut() = Some((
                        format!("批量转写中… {done}/{total}（CPU 跑，可能要几分钟）"),
                        false,
                    ));
                    return true;
                }
                self.done(Task::Asr);
                *self.rt.dl_asr_mut() = None;
                *self.rt.dl_asr_batch_mut() = None;
                *self.rt.dl_asr_prog_mut() = None;
                *self.rt.dl_asr_cancel_mut() = None;
                let err_n = self.rt.dl_asr_err().len();
                *self.rt.asr_status_mut() = Some((
                    if canceled {
                        "已取消转写".into()
                    } else {
                        format!("转写完成 · {done}/{total} 集")
                    },
                    !canceled && err_n > 0,
                ));
                if canceled {
                    self.toast_for("已取消转写".into(), 2600);
                } else if total > 1 {
                    let msg = if err_n > 0 {
                        format!("批量转写完成 · {err_n} 集失败，其余文字稿已保存")
                    } else {
                        format!("批量转写完成 · {total} 集文字稿已保存")
                    };
                    self.toast_for(msg, 3600);
                } else if skipped {
                    self.toast_for("已有公开文字稿，未覆盖本机转写".into(), 3600);
                } else if let Some(e) = last_err {
                    self.toast_for(format!("转写失败：{e}"), 4000);
                } else {
                    self.toast_for("转写完成 · 文字稿已保存到本机".into(), 3200);
                }
                true
            }
            AppEvent::DlAsrProg { id, pct } => {
                if self.rt.dl_asr().as_deref() == Some(id.as_str()) {
                    *self.rt.dl_asr_prog_mut() = Some((id, Some(pct)));
                    true
                } else {
                    false
                }
            }
            AppEvent::AiAds { ep, res } => {
                let key = format!("ads:{ep}");
                let cur = self.current_episode().map(|e| e.id.as_str()) == Some(ep.as_str());
                {
                    let ads = &mut self.ui.study_ai_mut().ads;
                    if ads.key == key {
                        ads.busy = false;
                        match &res {
                            Ok(list) => {
                                ads.data = Some(list.clone());
                                ads.error = None;
                                ads.done = 1;
                                ads.total = 1;
                            }
                            Err(e) => {
                                ads.data = None;
                                ads.error = Some(e.to_string());
                            }
                        }
                    }
                }
                match res {
                    Ok(list) => {
                        let n = list.len();
                        let sig = self.study_sig("ads-ai-v1");
                        let entry = mt_core::study_store::Entry::signed(
                            serde_json::json!({ "version": 1, "ads": list }),
                            crate::word::now_ms(),
                            &sig,
                        );
                        self.library.study_store_mut().cache.put(key, entry);
                        self.study_save();
                        if cur {
                            let msg = if n == 0 {
                                "AI 没有找到广告段".to_string()
                            } else {
                                format!("AI 找到 {n} 段疑似广告")
                            };
                            self.toast_for(msg, 3000);
                        }
                    }
                    Err(e) => {
                        if cur {
                            self.toast_for(format!("AI 识别失败：{e}"), 5000);
                        }
                    }
                }
                true
            }
            AppEvent::Chapters { ep, url, res } => self.chapters_msg(ep, url, res),
            AppEvent::VideoReady { path, wav, base } => {
                self.video_ready(path, wav, base, cx);
                true
            }
            AppEvent::RadioMix(res) => {
                match res {
                    Ok(path) => {
                        crate::log_info!("radio", "离线混剪已导出 → {path}");
                        self.toast(format!("已导出离线混剪：{path}"), cx);
                    }
                    Err(e) => {
                        crate::log_warn!("radio", "离线混剪失败：{e}");
                        self.toast(format!("导出混剪失败：{e}"), cx);
                    }
                }
                true
            }
            AppEvent::ShareCard {
                show,
                time,
                en,
                zh,
                res,
            } => {
                match res {
                    Ok(path) => self.toast(format!("分享图已保存：{}", path.display()), cx),
                    Err(e) => {
                        // 平台没有 System.Drawing 时如实降级，并仍然给出可用的文本。
                        let text = format!("{show} @ {time}\n{en}\n{zh}");
                        copy_to_clipboard(&text);
                        self.toast(format!("分享图不可用（{e}），已复制文本"), cx);
                    }
                }
                true
            }
            AppEvent::StudyQuoteCard {
                seq,
                stem,
                text,
                stamp,
                res,
            } => {
                if seq != self.ui.quote_seq() {
                    return false;
                }
                match res {
                    Ok(path) => {
                        *self.ui.quote_card_mut() = Some(crate::state::ui::QuoteCard {
                            path,
                            text,
                            stamp,
                            stem,
                        });
                        cx.notify();
                    }
                    Err(e) => self.toast(format!("生成失败：{e}"), cx),
                }
                true
            }
            AppEvent::Carousel(res) => {
                match res {
                    Ok(msg) => self.toast(msg, cx),
                    Err(msg) => self.toast(msg, cx),
                }
                true
            }
            AppEvent::SoundBite { bite, res } => {
                match res {
                    Ok(bytes) => {
                        let (t, end, secs, path) =
                            (bite.t, bite.end, bite.seconds, bite.path.clone());
                        let mut bite = bite;
                        bite.bytes = bytes;
                        self.library.bites_mut().insert(0, bite);
                        self.library.bites_mut().truncate(crate::store::BITE_MAX);
                        let n = self.library.bites().len();
                        self.save();
                        crate::log_info!(
                            "soundbite",
                            "裁好片段 {t}..{end}（{secs}s，{bytes} B）→ {path}"
                        );
                        self.toast(
                            format!(
                                "已裁好 {} 片段 · 共 {n} 个",
                                crate::app::soundbite::clock_label(secs)
                            ),
                            cx,
                        );
                    }
                    Err(err) => {
                        crate::log_warn!("soundbite", "裁片段失败：{err}");
                        self.toast(format!("裁片段失败：{err}"), cx);
                    }
                }
                true
            }
            AppEvent::HotkeyFail { id, err } => {
                crate::log_warn!("hotkey", "热键 {id} 注册失败：{err}");
                if let Some(a) = crate::hotkey::HotkeyAction::from_id(id) {
                    let idx = a as usize;
                    if !self.rt.hotkey_failed().contains(&idx) {
                        self.rt.hotkey_failed_mut().push(idx);
                        let key = crate::hotkey::GLOBAL_HOTKEYS
                            .get(idx)
                            .map(|(k, _)| *k)
                            .unwrap_or("全局热键");
                        // 启动那几秒内被别的程序占用的失败只记进设置页，不在首屏弹技术向 toast；
                        // 用户自己打开开关后仍失败才提示。
                        let booting = T0
                            .get()
                            .is_some_and(|t| t.elapsed() < std::time::Duration::from_secs(8));
                        if !booting {
                            self.toast(
                                format!("全局热键 {key} 暂不可用，可在 设置 → 播放设置 查看"),
                                cx,
                            );
                        }
                    }
                }
                true
            }
            AppEvent::HotkeyOk { id } => {
                if let Some(a) = crate::hotkey::HotkeyAction::from_id(id) {
                    let idx = a as usize;
                    if let Some(pos) = self.rt.hotkey_failed().iter().position(|&i| i == idx) {
                        self.rt.hotkey_failed_mut().remove(pos);
                        let key = crate::hotkey::GLOBAL_HOTKEYS
                            .get(idx)
                            .map(|(k, _)| *k)
                            .unwrap_or("全局热键");
                        self.toast(format!("全局热键 {key} 已恢复可用。"), cx);
                    }
                }
                true
            }
            AppEvent::Hotkey(a) => {
                self.on_hotkey(a, cx);
                true
            }
            AppEvent::MediaButton(b) => self.on_media_button(b, cx),
            AppEvent::DataExport(res) => {
                let msg = match res {
                    Ok(path) => format!("已导出到 {}（密钥不会导出）", path.display()),
                    Err(e) => format!("导出失败：{e}"),
                };
                self.toast(msg, cx);
                true
            }
            AppEvent::OpmlImport(res) => {
                match res {
                    Ok(pairs) => self.apply_opml_import(&pairs, cx),
                    Err(e) => self.toast(opml_import_error_toast(&e), cx),
                }
                true
            }
            AppEvent::OpmlExport { n, path, res } => {
                let msg = opml_export_toast(n, &path, &res);
                self.toast(&msg, cx);
                true
            }
            AppEvent::AnkiExport { n, path, res } => {
                let msg = anki_export_toast(n, &path, &res);
                self.toast(&msg, cx);
                true
            }
            AppEvent::KbExport { ok, root } => {
                let msg = kb_export_toast(ok, &root);
                crate::log_info!("kb", "{msg}");
                self.toast(msg, cx);
                true
            }
            AppEvent::MediaScan { seq, files } => {
                // 旧扫描晚到会覆盖新结果（例如下载后立刻删除），按世代号丢弃。
                match classify_scan_reply(
                    seq,
                    *self.rt.media_scan_gen(),
                    *self.rt.media_cleanup_pending(),
                ) {
                    ScanReply::Stale => return false,
                    ScanReply::Apply => *self.library.dl_files_mut() = files,
                    ScanReply::ApplyAndCleanup => {
                        *self.library.dl_files_mut() = files;
                        *self.rt.media_cleanup_pending_mut() = false;
                        self.cleanup_offline_now();
                    }
                }
                true
            }
            AppEvent::PostDownload {
                id,
                n,
                has_doc,
                fetch_failed,
            } => {
                self.after_audio_done_checked(&id, n, has_doc, fetch_failed, cx);
                true
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{
        ScanReply, anki_export_toast, classify_scan_reply, io_error_text, kb_export_toast,
        opml_export_toast, opml_import_error_toast,
    };
    use crate::error::AppError;
    use std::path::Path;

    fn io_err(kind: std::io::ErrorKind, msg: &str) -> AppError {
        std::io::Error::new(kind, msg).into()
    }

    #[test]
    fn stale_scan_reply_is_dropped_even_when_cleanup_is_pending() {
        assert_eq!(classify_scan_reply(1, 2, false), ScanReply::Stale);
        assert_eq!(classify_scan_reply(1, 2, true), ScanReply::Stale);
    }

    #[test]
    fn latest_scan_reply_runs_cleanup_only_when_pending() {
        assert_eq!(classify_scan_reply(2, 2, false), ScanReply::Apply);
        assert_eq!(classify_scan_reply(2, 2, true), ScanReply::ApplyAndCleanup);
    }

    #[test]
    fn io_toast_text_matches_legacy_io_error_copy() {
        let io = io_err(std::io::ErrorKind::NotFound, "文件不存在");
        assert_eq!(io_error_text(&io), "文件不存在");
        assert_eq!(opml_import_error_toast(&io), "读不了文件：文件不存在");
        let other = AppError::parse("bad xml");
        assert_eq!(
            opml_import_error_toast(&other),
            "读不了文件：parse: bad xml"
        );
    }

    #[test]
    fn export_event_toasts_cover_success_and_failure_copy() {
        let opml = Path::new("subs.opml");
        assert_eq!(
            opml_export_toast(2, opml, &Ok(())),
            "已导出 2 条订阅到 subs.opml"
        );
        let opml_err = io_err(std::io::ErrorKind::PermissionDenied, "拒绝访问");
        assert_eq!(
            opml_export_toast(2, opml, &Err(opml_err)),
            "写不进去：拒绝访问"
        );
        assert_eq!(
            opml_export_toast(2, opml, &Err(AppError::parse("bad xml"))),
            "写不进去：parse: bad xml"
        );

        let anki = Path::new("vocab.tsv");
        assert_eq!(
            anki_export_toast(3, anki, &Ok(())),
            "已导出 3 个生词到 vocab.tsv（Anki「导入文件」选它）"
        );
        let anki_err = io_err(std::io::ErrorKind::PermissionDenied, "拒绝访问");
        assert_eq!(
            anki_export_toast(3, anki, &Err(anki_err)),
            "导出失败：拒绝访问"
        );
        assert_eq!(
            anki_export_toast(3, anki, &Err(AppError::net("timeout"))),
            "导出失败：net: timeout"
        );

        assert_eq!(
            kb_export_toast(4, Path::new("MyTranscript")),
            "已导出 4 个 Markdown 文件到 MyTranscript"
        );
    }
}
