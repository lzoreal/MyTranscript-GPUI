//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use crate::app::{AppState, Page};

impl AppState {
    pub(in crate::pages) fn open_show_latest(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        if let Some(ep) = self
            .library
            .episodes()
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
        }
    }

    /// 直接进阅读页（左列双语文字稿 + 右侧 rail + 底部控制条）。
    pub(in crate::pages) fn open_reader_latest(
        &mut self,
        slug: &str,
        cx: &mut gpui::Context<Self>,
    ) {
        if let Some(ep) = self
            .library
            .episodes()
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
            *self.ui.player_open_mut() = false;
            *self.ui.page_mut() = Page::Reader;
            cx.notify();
        }
    }

    // —— 发现 ——

    /// 发现页（真壳）：页头 + 三个 tab（排行榜 / 在线搜索 / 本站目录）+ 一张大卡。
    /// 排行榜走 Apple Marketing Tools 的公开 top50（`feed::ensure_top`），
    /// 行是「序号 + 64 封面 + 名称 + 作者·分类」+ 右侧订阅。
    pub(in crate::pages) fn index_episodes(
        &mut self,
        only_slug: Option<String>,
        cx: &mut gpui::Context<Self>,
    ) {
        if self.busy(crate::events::Task::IndexScan) {
            return;
        }
        // 只读地筛出候选 id（纯内存），逐个读文字稿缓存交给后台线程，
        // 避免点一下按钮就把 UI 线程卡在磁盘 IO/JSON 解析上。
        let mut eligible: Vec<String> = Vec::new();
        for e in self.library.episodes() {
            if let Some(slug) = only_slug.as_ref()
                && &e.slug != slug
            {
                continue;
            }
            if !self.library.subscribed().contains(&e.slug) && only_slug.is_none() {
                continue;
            }
            eligible.push(e.id.clone());
        }
        self.claim(crate::events::Task::IndexScan);
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("index-scan", move || {
            let ids = eligible
                .into_iter()
                .filter(|id| crate::transcript::cached_by_id(id).is_some())
                .collect();
            let _ = tx.send(crate::events::AppEvent::IndexScan { ids });
        });
        if !ok {
            self.done(crate::events::Task::IndexScan);
            self.toast("起后台线程失败，请重试", cx);
            return;
        }
        self.toast("正在检查文字稿缓存…", cx);
    }
}
