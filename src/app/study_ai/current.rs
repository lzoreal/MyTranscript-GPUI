//! 「当前句分析」屏：查缓存、置忙、起线程。

use super::now_ms;
use crate::app::*;
use crate::state::ui::AiCard;
use mt_core::study_ai::{self, Current};
use mt_core::study_store::Entry;

impl AppState {
    /// 打开「当前句」屏：命中缓存就直接显示，换句了就退回「按需调用」。
    ///
    /// 真壳 `studyRenderCurrent` 一进来就查 `studyCache[currentKey()]`，
    /// 所以切回这一屏不该是空白，也不该重发请求。
    pub fn study_open_current(&mut self) {
        let Some((key, _)) = self.study_card_key() else {
            return;
        };
        if self.ui.study_ai().card.busy {
            return;
        }
        if let Some(data) = self.study_cached_current(&key) {
            self.ui.study_ai_mut().card = AiCard {
                key,
                busy: false,
                error: None,
                data: Some(data),
            };
        } else if self.ui.study_ai().card.key != key {
            // 换句了：上一句的结果不能顶着显示
            self.ui.study_ai_mut().card = AiCard {
                key,
                ..Default::default()
            };
        }
    }

    /// 缓存里的当前句分析（换句/重启后仍能直接显示）。
    pub fn study_cached_current(&self, key: &str) -> Option<Current> {
        let e = self.library.study_store().cache.get(key)?;
        serde_json::from_value(e.data.clone()).ok()
    }

    pub(crate) fn study_put_current(&mut self, key: &str, data: &Current) {
        let at = now_ms();
        let v = serde_json::to_value(data).unwrap_or(serde_json::Value::Null);
        let sig = self.study_sig("cur-v1");
        self.library
            .study_store_mut()
            .cache
            .put(key.to_string(), Entry::signed(v, at, &sig));
        self.study_save();
    }

    /// 「分析当前句」：命中缓存直接显示；`force` 才重算（按钮文案「重新分析当前句」）。
    pub fn study_analyze_current(&mut self, force: bool, cx: &mut Context<Self>) {
        let Some((key, ci)) = self.study_card_key() else {
            self.toast("这一集还没有文字稿", cx);
            return;
        };
        if self.ui.study_ai().card.busy {
            return;
        }
        if !force && let Some(data) = self.study_cached_current(&key) {
            self.ui.study_ai_mut().card = AiCard {
                key: key.clone(),
                busy: false,
                error: None,
                data: Some(data),
            };
            cx.notify();
            return;
        }
        if !self.study_ready() {
            self.ui.study_ai_mut().card = AiCard {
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
            .doc()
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
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::StudyCard);
        let key_bg = key.clone();
        self.ui.study_ai_mut().card = AiCard {
            key: key.clone(),
            busy: true,
            error: None,
            data: None,
        };
        let ok = crate::task::spawn("study-card", move || {
            let system = study_ai::current_system(&lang);
            let user = study_ai::current_user(&target, &prev, &next, &show, &episode);
            let r = crate::ai::chat(&cfg, &system, &user).map(|raw| study_ai::parse_current(&raw));
            let _ = tx.send(crate::events::AppEvent::StudyCard {
                key: key_bg,
                res: r,
            });
        });
        if !ok {
            self.done(crate::events::Task::StudyCard);
            let card = &mut self.ui.study_ai_mut().card;
            if card.key == key {
                card.busy = false;
                card.error = Some("起后台线程失败，请重试".to_string());
            }
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }
}
