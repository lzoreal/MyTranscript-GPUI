//! 发现页、电台页（含自建电台 / 订阅面板）。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px, rgba};

impl AppState {
    pub(in crate::pages) fn page_radio(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        // 主题页与播控台共用同一份数据层：精选 / 本地 / 分类 / 搜索 / 收藏 / 自建台
        // 全部走 radio-browser 真目录，样式差异只由 palette（字体 / 圆角 / 强调色）承担。
        self.radio_console(p, cx)
    }
}
