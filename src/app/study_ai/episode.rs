//! 「整集总结」屏：缓存、断点续做、复制总结。

use super::{ep_topics_total, episode_from_data};
use crate::app::*;
use crate::state::ui::AiEpisode;
use mt_core::study_ai::{self, Episode};

impl AppState {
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
            for v in &self.library.study().vocab {
                add(&v.word, "");
            }
            if let Some((key, _)) = self.study_card_key()
                && let Some(e) = self.library.study_store().cache.get(&key)
            {
                for (t, k) in mt_core::study_ai::terms_of_data(&e.data) {
                    add(&t, &k);
                }
            }
            if let Some((full, partial)) = self.study_ep_key() {
                for k in [full, partial] {
                    if let Some(e) = self.library.study_store().cache.get(&k) {
                        // 整集旧档是 `{version, ep:{…}}`，词汇在 `ep` 里。
                        // **借用**：整集档是逐句分析（几百 KB 到几 MB），这个函数阅读页每帧
                        // 都要调一次，clone 一次就是一次整档深拷贝。
                        let d = e.data.get("ep").unwrap_or(&e.data);
                        for (t, kind) in mt_core::study_ai::terms_of_data(d) {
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
        let e = self.library.study_store().cache.get(&key)?;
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
        if self.ui.study_ai().ep.busy {
            return;
        }
        if let Some(ep) = self.study_cached_episode() {
            let total = ep_topics_total(&ep);
            self.ui.study_ai_mut().ep = AiEpisode {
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
        if let Some(entry) = self.library.study_store().cache.get(&partial_key) {
            let done = entry.resume(&sig, total);
            if done > 0 {
                let part = episode_from_data(&entry.data);
                self.ui.study_ai_mut().ep = AiEpisode {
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
        if self.ui.study_ai().ep.busy {
            return;
        }
        if let Some((key, partial_key)) = self.study_ep_key() {
            self.library.study_store_mut().cache.remove(&partial_key);
            crate::log_info!("study", "丢弃断点 {key}，从头重算");
            self.ui.study_ai_mut().ep.done = 0;
            self.ui.study_ai_mut().ep.error = None;
            self.study_save();
        }
        self.study_episode_go(true, cx);
    }

    fn study_episode_go(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先选一集", cx);
            return;
        };
        if self.ui.study_ai().ep.busy {
            return;
        }
        let key = format!("ep:{}", ep.id);
        if !force && let Some(data) = self.study_cached_episode() {
            self.ui.study_ai_mut().ep = AiEpisode {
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
        if !self.study_ready() {
            self.ui.study_ai_mut().ep = AiEpisode {
                key,
                error: Some("请先在「设置 → AI 学英语」填写 API Key 和模型。".into()),
                ..Default::default()
            };
            cx.notify();
            return;
        }
        let cues = self
            .rt
            .doc()
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
        if cues.is_empty() {
            self.ui.study_ai_mut().ep = AiEpisode {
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
        if !force
            && let Some(entry) = self
                .library
                .study_store()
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
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::StudyEp);
        let key_bg = key.clone();
        self.ui.study_ai_mut().ep = AiEpisode {
            key: key_bg.clone(),
            busy: true,
            done: resume,
            total,
            error: None,
            data: kept,
        };
        let ok = crate::task::spawn("study-ep", move || {
            // 结束事件走 RAII：正常收工、提前 return、panic 都会发出去
            let _end =
                crate::events::StreamEnd::new(tx.clone(), crate::events::AppEvent::StudyEpEnd);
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
                            .send(crate::events::AppEvent::StudyEp {
                                key: key_bg.clone(),
                                done,
                                res: Ok(acc.clone().finish()),
                            })
                            .is_err()
                        {
                            return;
                        }
                    }
                    Err(e) => {
                        let _ = tx.send(crate::events::AppEvent::StudyEp {
                            key: key_bg.clone(),
                            done: done.saturating_sub(1),
                            res: Err(format!("第 {} 块失败：{e}", done).into()),
                        });
                        return;
                    }
                }
            }
        });
        if !ok {
            self.done(crate::events::Task::StudyEp);
            let ep_ui = &mut self.ui.study_ai_mut().ep;
            if ep_ui.key == key {
                ep_ui.busy = false;
                ep_ui.error = Some("起后台线程失败，请重试".to_string());
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }
    /// 「复制总结」：真壳 `studyCopyEpisode` → `studyEpisodeText` 的纯文本进剪贴板。
    ///
    /// 无缓存 / 空总结的两种文案与真壳逐字一致（`还没有整集总结。` / `总结为空。`）。
    pub fn study_copy_episode(&mut self, cx: &mut Context<Self>) {
        let Some((key, _partial)) = self.study_ep_key() else {
            return;
        };
        let Some(entry) = self.library.study_store().cache.get(&key) else {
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
}
