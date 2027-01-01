//! 「章节」「金句」两屏：缓存搬运与分块生成。

use crate::app::*;
use mt_core::study_ai;

impl AppState {
    // ——————————————————————— 章节 / 金句 ———————————————————————

    fn study_ch_key(&self) -> Option<String> {
        Some(format!("ch:{}", self.current_episode()?.id))
    }

    fn study_quote_key(&self) -> Option<String> {
        Some(format!("q:{}", self.current_episode()?.id))
    }

    /// 缓存里的章节（`ch:<epId>`，`data.version == 1`）。
    pub fn study_cached_chapters(&self) -> Option<Vec<study_ai::Chapter>> {
        let e = self
            .library
            .study_store()
            .cache
            .get(&self.study_ch_key()?)?;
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
            .study_store()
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
        if !self.ui.study_ai().chapters.busy
            && let (Some(key), Some(list)) = (self.study_ch_key(), self.study_cached_chapters())
        {
            self.ui.study_ai_mut().chapters = crate::state::ui::AiList {
                key,
                busy: false,
                done: 1,
                total: 1,
                error: None,
                data: Some(list),
            };
        }
        if !self.ui.study_ai().quotes.busy
            && let (Some(key), Some(list)) = (self.study_quote_key(), self.study_cached_quotes())
        {
            self.ui.study_ai_mut().quotes = crate::state::ui::AiList {
                key,
                busy: false,
                done: 1,
                total: 1,
                error: None,
                data: Some(list),
            };
        }
    }

    /// 生成章节：按字数切 1–3 块串行请求，每块完成就回一份合并结果。
    pub fn study_analyze_chapters(&mut self, cx: &mut Context<Self>) {
        if self.ui.study_ai().chapters.busy {
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let key = format!("ch:{}", ep.id);
        let cues = self
            .rt
            .doc()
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
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::StudyCh);
        let key_bg = key.clone();
        self.ui.study_ai_mut().chapters = crate::state::ui::AiList {
            key: key_bg.clone(),
            busy: true,
            done: 0,
            total,
            error: None,
            data: None,
        };
        let ok = crate::task::spawn("study-ch", move || {
            let _end =
                crate::events::StreamEnd::new(tx.clone(), crate::events::AppEvent::StudyChEnd);
            let system = study_ai::chapters_system(&lang);
            let mut acc: Vec<study_ai::Chapter> = Vec::new();
            for (i, (from, to)) in spans.iter().enumerate() {
                let user = study_ai::chapter_user(i, total, *from, *to, &lines);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.extend(study_ai::parse_chapters(&raw, *from, *to, lines.len()));
                        let snap = study_ai::merge_chapters(acc.clone(), 18);
                        if tx
                            .send(crate::events::AppEvent::StudyCh {
                                key: key_bg.clone(),
                                done: i + 1,
                                res: Ok(snap),
                            })
                            .is_err()
                        {
                            return;
                        }
                    }
                    Err(e) => {
                        let _ = tx.send(crate::events::AppEvent::StudyCh {
                            key: key_bg.clone(),
                            done: i,
                            res: Err(format!("第 {} 块失败：{e}", i + 1).into()),
                        });
                        return;
                    }
                }
            }
        });
        if !ok {
            self.done(crate::events::Task::StudyCh);
            let list = &mut self.ui.study_ai_mut().chapters;
            if list.key == key {
                list.busy = false;
                list.error = Some("起后台线程失败，请重试".to_string());
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 挑金句：与章节同一套切块，只是提示词与条数不同（最多 8 句）。
    pub fn study_analyze_quotes(&mut self, cx: &mut Context<Self>) {
        if self.ui.study_ai().quotes.busy {
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let key = format!("q:{}", ep.id);
        let cues = self
            .rt
            .doc()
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
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::StudyQ);
        let key_bg = key.clone();
        self.ui.study_ai_mut().quotes = crate::state::ui::AiList {
            key: key_bg.clone(),
            busy: true,
            done: 0,
            total,
            error: None,
            data: None,
        };
        let ok = crate::task::spawn("study-q", move || {
            let _end =
                crate::events::StreamEnd::new(tx.clone(), crate::events::AppEvent::StudyQEnd);
            let system = study_ai::quotes_system(&lang);
            let mut acc: Vec<study_ai::Quote> = Vec::new();
            for (i, (from, to)) in spans.iter().enumerate() {
                let user = study_ai::chapter_user(i, total, *from, *to, &lines);
                match crate::ai::chat(&cfg, &system, &user) {
                    Ok(raw) => {
                        acc.extend(study_ai::parse_quotes(&raw, *from, *to, lines.len()));
                        let snap = study_ai::merge_quotes(acc.clone(), 8);
                        if tx
                            .send(crate::events::AppEvent::StudyQ {
                                key: key_bg.clone(),
                                done: i + 1,
                                res: Ok(snap),
                            })
                            .is_err()
                        {
                            return;
                        }
                    }
                    Err(e) => {
                        let _ = tx.send(crate::events::AppEvent::StudyQ {
                            key: key_bg.clone(),
                            done: i,
                            res: Err(format!("第 {} 块失败：{e}", i + 1).into()),
                        });
                        return;
                    }
                }
            }
        });
        if !ok {
            self.done(crate::events::Task::StudyQ);
            let list = &mut self.ui.study_ai_mut().quotes;
            if list.key == key {
                list.busy = false;
                list.error = Some("起后台线程失败，请重试".to_string());
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }
}
