//! 收件箱页：所有主题统一走 `inbox_console`（真实收件箱数据）。
//! 真壳页面骨架见 `#page-inbox`：标题 + 清空按钮 + `#inboxList`，每行是单集行加
//! ＋（入队）/ ☆（收藏）/ ✓（标记已听并移出）/ ✕（忽略）四个按钮。

use crate::app::AppState;
use crate::theme::Palette;
use gpui::Div;

impl AppState {
    pub(in crate::pages) fn page_inbox(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.inbox_console(p, cx)
    }
}
