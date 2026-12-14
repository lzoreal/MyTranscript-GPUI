//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, Sheet, short};
use crate::data::{Episode, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self, SERIF};
use gpui::{AnyElement, Div, FontWeight, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn open_show_latest(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        if let Some(ep) = self
            .library
            .episodes
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
        }
    }

    /// 直接进阅读页（左列双语文字稿 + 右侧 rail + 底部控制条）。

    pub(in crate::pages) fn open_reader_latest(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        if let Some(ep) = self
            .library
            .episodes
            .iter()
            .find(|e| e.slug == slug)
            .cloned()
        {
            self.play_episode(ep, cx);
            self.ui.player_open = false;
            self.ui.page = Page::Reader;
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
        let mut added = 0usize;
        let mut ids = Vec::new();
        for e in self.library.episodes.iter() {
            if let Some(slug) = only_slug.as_ref() {
                if &e.slug != slug {
                    continue;
                }
            }
            if !self.library.subscribed.contains(&e.slug) && only_slug.is_none() {
                continue;
            }
            if crate::transcript::cached(e).is_some() && self.library.indexed.insert(e.id.clone()) {
                added += 1;
                ids.push(e.id.clone());
            }
        }
        let total = self.library.indexed.len();
        if added == 0 {
            self.toast(
                format!("索引已是最新：{total} 集（没有文字稿缓存的单集不会被索引）"),
                cx,
            );
        } else {
            self.toast(format!("已索引 {added} 集，共 {total} 集"), cx);
        }
    }

}
