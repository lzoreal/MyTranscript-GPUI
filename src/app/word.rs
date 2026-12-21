//! 查词后台任务启动：播放器词面板只负责状态与 UI，不直接起线程。

use crate::ai::LlmConfig;
use crate::app::AppState;

impl AppState {
    /// 起后台查词线程；返回是否成功启动。结果经 `AppEvent::Word` 回到状态机。
    pub(crate) fn spawn_word_lookup(
        &self,
        word: String,
        context: String,
        cfg: Option<LlmConfig>,
        lang: String,
    ) -> bool {
        let tx = self.rt.bus().sender();
        crate::task::spawn("word-lookup", move || {
            let res = crate::word::smart_lookup(&word, &context, cfg.as_ref(), &lang);
            let _ = tx.send(crate::events::AppEvent::Word { word, res });
        })
    }
}
