//! 搜索页：所有主题统一走 `search_console`（真实搜索：单集 / 节目 / 文字稿 / 全文索引）。
//! 旧版非播控台分支只在本机前 6 集里做 `title.contains`，且空查询会列出 6 条单集冒充结果，
//! 与真壳的「搜索我的播客 / 单集 / 文字稿」标签页和实时检索差距太大，已移除。

use super::*;

impl AppState {
    pub(in crate::pages) fn page_search(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.search_console(p, cx)
    }
}
