//! 本地文件、下载管理两张「列表型」页面。
//! 所有主题统一走真实实现（`local_console` / `downloads_console`）：它们直接读
//! 本机扫描结果、`media/` 下的真实离线文件与下载进度，不再有静态假行 / 假进度条。

use crate::app::AppState;
use crate::theme::Palette;
use gpui::Div;

impl AppState {
    pub(in crate::pages) fn page_local_files(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.local_console(p, cx)
    }

    pub(in crate::pages) fn page_downloads(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        self.downloads_console(p, cx)
    }
}
