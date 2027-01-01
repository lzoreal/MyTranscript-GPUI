//! 单集页入口：console 与普通主题共用 `episode_console` 的真壳骨架。

use crate::app::AppState;
use crate::theme::Palette;
use gpui::{Context, Div};

impl AppState {
    pub fn page_episode(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        self.page_episode_detail(p, cx)
    }
}
