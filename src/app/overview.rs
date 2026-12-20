//! 单集页「AI 概览卡」+「边听边记」+「提及链接」的数据与动作。
//!
//! 概览结果缓存在 `study_store.cache`（`ov:<epId>`，带签名），看完/重启回来直接显示；
//! 未配置模型时仍展示本地启发式提取的提及（书名号 / 行内代码 / URL 域名）。

use crate::app::*;
use crate::state::library::NoteItem;
use crate::state::ui::OvCard;
use mt_core::overview::{self, Overview};
use mt_core::study_store::Entry;

impl AppState {
    /// 当前单集的概览缓存键。
    pub fn ov_key(&self) -> Option<String> {
        self.current_episode().map(|e| format!("ov:{}", e.id))
    }

    /// 缓存里的概览（`study_store.cache`）。
    pub fn ov_cached(&self, key: &str) -> Option<Overview> {
        let e = self.library.study_store().cache.get(key)?;
        serde_json::from_value(e.data.clone()).ok()
    }

    /// 当前集有效的概览卡状态：正在生成看 `ui.ov`，否则回落到缓存。
    pub fn ov_current(&self) -> OvCard {
        let Some(key) = self.ov_key() else {
            return OvCard::default();
        };
        if self.ui.ov().key == key {
            return self.ui.ov().clone();
        }
        OvCard {
            key: key.clone(),
            busy: false,
            error: None,
            data: self.ov_cached(&key),
        }
    }

    /// 生成（或强制重算）当前集的 AI 概览卡。
    pub fn ov_generate(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some(key) = self.ov_key() else {
            self.toast("还没有在看的单集", cx);
            return;
        };
        if self.ui.ov().busy {
            return;
        }
        if !force && let Some(data) = self.ov_cached(&key) {
            *self.ui.ov_mut() = OvCard {
                key,
                busy: false,
                error: None,
                data: Some(data),
            };
            cx.notify();
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let cues = self
            .rt
            .doc()
            .as_ref()
            .map(|d| d.cues.clone())
            .unwrap_or_default();
        if cues.is_empty() {
            self.toast("这一集还没有文字稿，生成不了概览", cx);
            return;
        }
        if !self.study_ready() {
            *self.ui.ov_mut() = OvCard {
                key,
                busy: false,
                error: Some("setup".to_string()),
                data: None,
            };
            cx.notify();
            return;
        }
        let lines: Vec<(f64, String)> = cues
            .iter()
            .map(|c| {
                let zh = c.zh.clone().unwrap_or_default();
                let text = if c.en.trim().is_empty() {
                    zh
                } else {
                    c.en.clone()
                };
                (c.t, text)
            })
            .collect();
        let duration = ep.seconds as f32;
        let (show, title, desc) = (ep.show.clone(), ep.title.clone(), ep.desc.clone());
        let cfg = self.llm_config();
        let lang = self.study_lang_name().to_string();
        let tx = self.rt.bus().sender();
        let key_bg = key.clone();
        // 重新生成时保留旧卡，边看旧概览边等新结果（失败也不至于空白）。
        let keep = self.ov_cached(&key);
        *self.ui.ov_mut() = OvCard {
            key: key.clone(),
            busy: true,
            error: None,
            data: keep,
        };
        let ok = crate::task::spawn("ov-card", move || {
            let system = overview::overview_system(&lang);
            let user = overview::overview_user(&show, &title, &desc, &lines, duration);
            let res = crate::ai::chat(&cfg, &system, &user).and_then(|raw| {
                overview::parse_overview(&raw).map_err(crate::error::AppError::other)
            });
            let _ = tx.send(crate::events::AppEvent::Ov { key: key_bg, res });
        });
        if !ok {
            let card = self.ui.ov_mut();
            if card.key == key {
                card.busy = false;
                card.error = Some("起后台线程失败，请重试".to_string());
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 取消正在进行的概览生成：丢掉本次请求的状态，迟到的结果因 key 不匹配被忽略。
    pub fn ov_cancel(&mut self, cx: &mut Context<Self>) {
        if !self.ui.ov().busy {
            return;
        }
        *self.ui.ov_mut() = OvCard::default();
        self.toast("已取消生成概览", cx);
        cx.notify();
    }

    /// 把当前概览复制为 Markdown（有缓存卡也可直接复制）。
    pub fn ov_copy_md(&mut self, cx: &mut Context<Self>) {
        let card = self.ov_current();
        let Some(data) = card.data.as_ref() else {
            self.toast("还没有概览可复制：先生成一次概览", cx);
            return;
        };
        let title = self
            .current_episode()
            .map(|e| e.title.clone())
            .unwrap_or_default();
        let md = overview::to_markdown(&title, data);
        if md.trim().is_empty() {
            self.toast("概览是空的，没有可复制的内容", cx);
            return;
        }
        crate::app::copy_to_clipboard(&md);
        self.toast("已复制概览 Markdown 到剪贴板", cx);
    }

    /// 概览结果回流：只接受当前 key 的结果；成功即写缓存并落盘。
    pub(crate) fn ov_done(&mut self, key: String, res: crate::error::AppResult<Overview>) {
        if self.ui.ov().key != key {
            return;
        }
        let mut saved: Option<Overview> = None;
        {
            let card = self.ui.ov_mut();
            card.busy = false;
            match res {
                Ok(data) => {
                    card.data = Some(data.clone());
                    card.error = None;
                    saved = Some(data);
                }
                Err(e) => {
                    // 保留旧卡（重新生成失败时不清空已有概览）。
                    card.error = Some(e.to_string());
                }
            }
        }
        if let Some(data) = saved {
            let at = crate::word::now_ms();
            let v = serde_json::to_value(&data).unwrap_or(serde_json::Value::Null);
            let sig = self.study_sig("ov-v1");
            self.library
                .study_store_mut()
                .cache
                .put(key, Entry::signed(v, at, &sig));
            self.study_save();
        }
    }

    /// 当前集的提及列表：模型给的优先；没有就用本地启发式（书名号 / 行内代码 / URL）。
    pub fn ov_mentions(&self) -> Vec<overview::Mention> {
        if let Some(d) = self.ov_current().data
            && !d.mentions.is_empty()
        {
            return d.mentions;
        }
        let text: String = self
            .cues_ref()
            .iter()
            .take(400)
            .map(|c| format!("{} {} ", c.en, c.zh.as_deref().unwrap_or("")))
            .collect();
        overview::extract_mentions(&text)
    }

    /// 点提及：把名称填进搜索框并跳到搜索页（全文索引 / 在线搜索都能接着用）。
    pub fn ov_open_mention(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(m) = self.ov_mentions().get(i).cloned() else {
            return;
        };
        *self.ui.query_mut() = m.name;
        self.go(crate::app::Page::Search, cx);
    }

    /// 当前时间点所在那句文字稿（最多回看 30 秒），用于「边听边记」。
    pub fn sentence_at_elapsed(&self) -> String {
        let t = self.library.elapsed() as f64;
        let cues = self.cues_ref();
        let ci = cues
            .iter()
            .rposition(|c| c.t <= t && t - c.t <= 30.0)
            .or_else(|| cues.iter().rposition(|c| c.t <= t));
        let Some(c) = ci.and_then(|i| cues.get(i)) else {
            return String::new();
        };
        let mut s = String::new();
        let en = c.en.trim();
        if !en.is_empty() {
            s.push_str(en);
        }
        let zh = c.zh.as_deref().unwrap_or("").trim();
        if !zh.is_empty() {
            if !s.is_empty() {
                s.push('\n');
            }
            s.push_str(zh);
        }
        s
    }

    /// 「边听边记」：把此刻时间 + 当前句一键追加进笔记（可在笔记页 / 摘录本查看）。
    pub fn quick_note_now(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在看的单集", cx);
            return;
        };
        let t = self.library.elapsed().max(0.0) as f64;
        let clock = mt_core::ask::clock_label(t);
        let mut body = self.sentence_at_elapsed();
        if !body.is_empty() {
            body.push('\n');
        }
        body.push_str(&format!("—— {} · {}", short(&ep.title, 42), clock));
        let title = format!("边听边记 · {}", short(&ep.title, 30));
        self.library.notes_mut().push(NoteItem {
            title,
            body,
            show: if ep.show.trim().is_empty() {
                ep.slug.clone()
            } else {
                ep.show.clone()
            },
            at: clock.clone(),
        });
        self.save();
        self.toast(format!("已记下 {clock} 这句到笔记"), cx);
        cx.notify();
    }
}
