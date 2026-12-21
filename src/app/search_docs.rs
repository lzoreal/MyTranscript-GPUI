//! 搜索页文字稿库的后台缓存：渲染线程只读内存，读盘/解析放到后台任务。

use std::sync::Arc;

use crate::app::*;
use crate::events::AppEvent;

impl AppState {
    /// 确保已索引单集的文字稿都已进入内存缓存；缺的批量起一个后台任务去读。
    pub(crate) fn ensure_search_docs(&mut self) {
        let mut missing: Vec<String> = Vec::new();
        for e in self.library.episodes() {
            if !self.library.indexed().contains(&e.id) {
                continue;
            }
            if self.rt.search_docs().contains_key(&e.id)
                || self.rt.search_docs_loading().contains(&e.id)
                || self.rt.search_docs_attempted().contains(&e.id)
            {
                continue;
            }
            missing.push(e.id.clone());
        }
        if missing.is_empty() {
            return;
        }
        let loading = missing.clone();
        for id in &missing {
            self.rt.search_docs_loading_mut().insert(id.clone());
        }
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("search-docs", move || {
            let mut items = Vec::with_capacity(missing.len());
            for id in missing {
                let doc = crate::transcript::cached_by_id(&id);
                items.push((id, doc));
            }
            let _ = tx.send(AppEvent::SearchDocs { items });
        });
        if !ok {
            for id in &loading {
                self.rt.search_docs_loading_mut().remove(id);
            }
        }
    }

    /// 后台读盘结果回填内存缓存（失败也记 attempted，避免每帧重复起任务）。
    pub(crate) fn on_search_docs(&mut self, items: Vec<(String, Option<crate::transcript::Doc>)>) {
        for (id, doc) in items {
            self.rt.search_docs_loading_mut().remove(&id);
            self.rt.search_docs_attempted_mut().insert(id.clone());
            if let Some(d) = doc {
                self.rt.search_docs_mut().insert(id, Arc::new(d));
            }
        }
    }

    /// 某集文字稿更新/删除后让搜索缓存失效，下次搜索重新从磁盘加载。
    pub(crate) fn invalidate_search_doc(&mut self, id: &str) {
        self.rt.search_docs_mut().remove(id);
        self.rt.search_docs_attempted_mut().remove(id);
    }

    /// 起后台线程筛出有本地文字稿的候选集（库页索引扫描只发意图）。
    pub(crate) fn start_index_scan(&self, eligible: Vec<String>) -> bool {
        let tx = self.rt.bus().sender();
        crate::task::spawn("index-scan", move || {
            let ids = eligible
                .into_iter()
                .filter(|id| crate::transcript::cached_by_id(id).is_some())
                .collect();
            let _ = tx.send(AppEvent::IndexScan { ids });
        })
    }
}
