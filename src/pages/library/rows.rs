//! 播客库 + 单集页：卡片网格、单集信息、单集/章节列表。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, duration_label};
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{AnyElement, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn episode_row(
        &self,
        p: &Palette,
        ep: &Episode,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        self.episode_row_ex(p, ep, cx, false)
    }

    /// 收藏页专用行：右侧多一个明确的「取消收藏」按钮，不再只靠点整行播放入口。
    pub(in crate::pages) fn episode_row_fav(
        &self,
        p: &Palette,
        ep: &Episode,
        cx: &mut gpui::Context<Self>,
    ) -> AnyElement {
        self.episode_row_ex(p, ep, cx, true)
    }

    fn episode_row_ex(
        &self,
        p: &Palette,
        ep: &Episode,
        cx: &mut gpui::Context<Self>,
        removable: bool,
    ) -> AnyElement {
        let id = ep.id.clone();
        let click_id = id.clone();
        let fav_id = id.clone();
        let unfav_key = format!("eprow-unfav-{}", id);
        let unfav_fg = if p.pack == crate::theme::Pack::LiquidGlass {
            crate::theme::tokens::fixed_rgba_ffffffb0()
        } else {
            p.muted
        };
        let playing = self
            .current_episode()
            .map(|e| e.id == id && self.library.playing())
            .unwrap_or(false);
        if removable && p.pack.island() {
            // 真壳收藏页 `.ep-row`：封面 + 标题 + `show · 日期`，右侧只有星标取消按钮。
            return div()
                .id(format!("eprow-{}", id))
                .relative()
                .flex()
                .items_center()
                .gap(px(12.))
                .min_h(px(64.))
                // Island 的外层 `.card.card-pad` 已给 18px 横向内距，行内不再横向加距。
                .when(p.pack.island(), |d| d.px(px(0.)))
                .when(!p.pack.island(), |d| d.px(px(16.)))
                .py(px(12.))
                .border_b_1()
                .border_color(p.line2)
                .cursor_pointer()
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(found) = this
                        .library
                        .episodes()
                        .iter()
                        .find(|e| e.id == click_id)
                        .cloned()
                    {
                        this.play_episode(found, cx);
                    }
                }))
                .child(ui::cover(
                    self.rt.art(),
                    ui::initial_of(&ep.show),
                    40.,
                    &ep.slug,
                    6.,
                ))
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .flex_1()
                        .min_w_0()
                        .child(
                            div()
                                .font_family(p.font())
                                .text_size(crate::ui::fs(13.))
                                .line_height(crate::ui::fs(18.85))
                                .overflow_hidden()
                                .child(short(&ep.title, 52)),
                        )
                        .child(
                            div()
                                .mt(px(4.))
                                .text_size(crate::ui::fs(10.))
                                .text_color(p.muted)
                                .child(format!("{} · {}", ep.show, ep.date)),
                        ),
                )
                .child(
                    self.rt.motion().hover_fade(
                        unfav_key.clone(),
                        crate::theme::tokens::clear(),
                        crate::theme::tokens::clear(),
                        unfav_fg,
                        p.accent,
                    )(
                        div()
                            .id(unfav_key.clone())
                            .size(px(30.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .text_size(crate::ui::fs(16.))
                            .text_color(unfav_fg)
                            .cursor_pointer()
                            .child("★"),
                    )
                    .tooltip(crate::ui::tip("取消收藏"))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        cx.stop_propagation();
                        this.library.favorites_mut().remove(&fav_id);
                        this.save();
                        let undo_id = fav_id.clone();
                        this.toast_undo(
                            "已取消收藏",
                            crate::state::ui::UndoAction::FavEpisode { id: undo_id },
                            cx,
                        );
                        cx.notify();
                    })),
                )
                .into_any_element();
        }
        div()
            .id(format!("eprow-{}", id))
            .relative()
            .flex()
            .items_center()
            .gap(px(14.))
            .h(px(64.))
            .border_b_1()
            .border_color(p.line2)
            .cursor_pointer()
            .child(self.rt.motion().hover_wash(
                format!("eprow-{}", id),
                gpui::Hsla::from(p.wash()),
                px(0.),
            ))
            .on_click(cx.listener(move |this, _, _, cx| {
                if let Some(found) = this
                    .library
                    .episodes()
                    .iter()
                    .find(|e| e.id == click_id)
                    .cloned()
                {
                    this.play_episode(found, cx);
                }
            }))
            .child(ui::cover(
                self.rt.art(),
                ui::initial_of(&ep.show),
                40.,
                &ep.slug,
                4.,
            ))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .flex_1()
                    .min_w_0()
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(crate::ui::fs(13.))
                            .overflow_hidden()
                            .child(short(&ep.title, 52)),
                    )
                    .child(
                        div()
                            .mt(px(2.))
                            .text_size(crate::ui::fs(9.5))
                            .text_color(p.muted)
                            .child(format!(
                                "{} · {} · {}",
                                ep.show,
                                ep.date,
                                duration_label(ep.seconds)
                            )),
                    ),
            )
            .child(
                div()
                    .id(format!("eprow-play-{}", id))
                    .size(px(30.))
                    .rounded_full()
                    .border_1()
                    .border_color(p.line)
                    .flex()
                    .items_center()
                    .justify_center()
                    .tooltip(crate::ui::tip(if playing { "暂停" } else { "播放" }))
                    .child(icons::icon(
                        if playing { "pause" } else { "play" },
                        11.,
                        p.muted,
                    )),
            )
            .when(removable, |row| {
                let unfav2_key = format!("eprow-unfav-{}", id);
                row.child(
                    self.rt.motion().hover_fade(
                        unfav2_key.clone(),
                        p.line,
                        p.accent,
                        p.muted,
                        p.ink,
                    )(
                        div()
                            .id(unfav2_key)
                            .h(px(30.))
                            .px(px(10.))
                            .rounded(px(8.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .child("取消收藏"),
                    )
                    .tooltip(crate::ui::tip("取消收藏"))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        cx.stop_propagation();
                        this.library.favorites_mut().remove(&fav_id);
                        this.save();
                        let undo_id = fav_id.clone();
                        this.toast_undo(
                            "已取消收藏",
                            crate::state::ui::UndoAction::FavEpisode { id: undo_id },
                            cx,
                        );
                        cx.notify();
                    })),
                )
            })
            .into_any_element()
    }

    /// 节目页（真壳 `#/podcast/<slug>`）：头图 + 订阅态 + 全部单集列表。
    /// 库页卡片、「管理中」、发现页订阅后的节目都走这里。
    pub fn open_show(&mut self, slug: &str, cx: &mut gpui::Context<Self>) {
        let from = self.ui.page();
        // 真壳 pageTrail：从哪个页面打开，返回按钮就回哪一页
        if from != Page::Show && from != Page::Episode && from != Page::Reader {
            *self.ui.show_back_mut() = from;
        }
        *self.library.show_slug_mut() = slug.to_string();
        *self.library.show_tab_mut() = 0;
        *self.library.show_all_mut() = false;
        *self.library.show_desc_mut() = false;
        *self.ui.show_speed_menu_mut() = None;
        self.go(Page::Show, cx);
    }
}
