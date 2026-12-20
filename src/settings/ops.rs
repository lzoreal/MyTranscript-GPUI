//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;

use crate::settings::*;

impl AppState {
    /// RSS 面板的 ✕：内置节目退订、自定义 feed 连同已抓单集一起移除。
    pub fn remove_subscription(&mut self, key: &str, cx: &mut Context<Self>) {
        let name = self
            .library
            .catalog()
            .shows
            .iter()
            .find(|s| s.slug == key)
            .map(|s| s.name.clone())
            .or_else(|| {
                self.library
                    .custom()
                    .iter()
                    .find(|c| c.slug() == key)
                    .map(|c| c.name.clone())
            })
            .unwrap_or_else(|| key.to_string());
        let removed = self.library.subscribed_mut().remove(key);
        self.library.custom_mut().retain(|c| c.slug() != key);
        self.sync_custom_episodes();
        self.save();
        if removed {
            self.toast(format!("已移除订阅「{name}」。"), cx);
        }
        cx.notify();
    }

    /// 订阅健康检查（本机、无网络）：重复 feed、非法地址、超过 90 天没更新。
    /// 90 天线按今天 2026-12-13 往前推，`latest` 是 ISO 日期，按字符串比较足够。
    pub fn check_subscriptions(&mut self, cx: &mut Context<Self>) {
        const CUTOFF: &str = "2026-09-14";
        let shows = &self.library.catalog().shows;
        let mut seen = std::collections::HashSet::new();
        let mut dup = 0;
        let mut bad = 0;
        let mut stale = 0;
        for s in shows.iter() {
            if !seen.insert(s.feed.clone()) {
                dup += 1;
            }
            if !s.feed.starts_with("http") {
                bad += 1;
            }
            // 没有 feed 的 lastBuildDate 时用最近一集日期兜底
            if let Some(ep) = self.library.episodes().iter().find(|e| e.slug == s.slug)
                && ep.date.len() >= 10
                && ep.date.as_str() < CUTOFF
            {
                stale += 1;
            }
        }
        let n = shows.len();
        self.toast(
            format!(
                "{n} 个节目：重复 feed {}，非法地址 {}，超过 90 天没更新 {}",
                dup, bad, stale
            ),
            cx,
        );
    }
}
