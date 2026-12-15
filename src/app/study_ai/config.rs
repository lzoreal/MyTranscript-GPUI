//! AI 学英语的配置三条：模型名 / 就绪判定 / 请求签名，以及当前句的缓存键。

use crate::ai::LlmConfig;
use crate::app::*;
use mt_core::study_ai;

impl AppState {
    /// 一次对话的四件套（真壳 `studyRuntime().config()`）。
    pub fn llm_config(&self) -> LlmConfig {
        LlmConfig {
            provider: self.prefs.ai_provider().clone(),
            endpoint: self.prefs.ai_base().clone(),
            key: self.prefs.ai_key().clone(),
            model: self.prefs.ai_model().clone(),
        }
    }

    /// 讲解语言名（真壳 `studyLangName()`）：0 简中 / 1 繁中 / 2 English。
    pub fn study_lang_name(&self) -> &'static str {
        study_ai::lang_name(match self.prefs.study_lang() {
            crate::store::StudyLang::ZhHant => "zh-TW",
            crate::store::StudyLang::English => "en",
            crate::store::StudyLang::ZhHans => "zh-CN",
        })
    }

    /// 真正要发的模型名：留空就落到服务商默认（真壳设置面默认也填好）。
    pub fn study_model(&self) -> String {
        let m = self.prefs.ai_model().trim();
        if !m.is_empty() {
            return m.to_string();
        }
        mt_core::llm::provider(self.prefs.ai_provider())
            .map(|x| x.model.to_string())
            .unwrap_or_default()
    }

    /// 真壳 `studyReady()`：Key 必填；自定义服务商还得填地址；模型可落到服务商默认。
    pub fn study_ready(&self) -> bool {
        let p = self.prefs.ai_provider().trim();
        !self.prefs.ai_key().trim().is_empty()
            && !self.study_model().is_empty()
            && (p != "custom" || !self.prefs.ai_base().trim().is_empty())
    }

    /// 请求签名：服务商 + 端点 + 模型 + 语言 + 口径。缓存/断点都靠它判新鲜度。
    pub fn study_sig(&self, tag: &str) -> String {
        format!(
            "{}|{}|{}|{}|{}",
            self.prefs.ai_provider().trim(),
            self.prefs.ai_base().trim(),
            self.study_model(),
            self.study_lang_name(),
            tag
        )
    }

    /// 当前句的缓存键 `cur:<epId>:<ci>:<hash(句子)>`（真壳 `studyCurrentKey`）。
    pub fn study_card_key(&self) -> Option<(String, usize)> {
        let ep = self.current_episode()?.id.clone();
        let ci = self.cue_index_at(self.library.elapsed())?;
        // 借句子而不是 `rt.doc().cues.clone()`：整份稿子 907 句、上万词，
        // 这函数在阅读页每帧都要调一次，克隆一次就是几十万次 String 分配。
        let text = self
            .cues_ref()
            .get(ci)
            .map(|c| c.en.clone())
            .unwrap_or_default();
        Some((
            format!("cur:{ep}:{ci}:{}", mt_core::hash::hash_key(&text)),
            ci,
        ))
    }
}
