//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, NoteItem, short};
use crate::data::{Episode, clock};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::{Div, div, px};

impl AppState {
    pub(in crate::pages) fn page_favorites(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.favorites_console(p, cx);
        }
        let favs: Vec<Episode> = self
            .library
            .episodes()
            .iter()
            .filter(|e| self.library.favorites().contains(&e.id))
            .cloned()
            .collect();
        let head = ui::page_head(
            p,
            "FAVORITES",
            "收藏",
            "收藏是单集级的书签位；播放器里点亮星标就会出现在这里。",
            div()
                .text_size(px(11.))
                .text_color(p.muted)
                .child(format!("{} 条", favs.len())),
        );
        if favs.is_empty() {
            return div().flex().flex_col().child(head).child(empty_card(
                p,
                "还没有收藏：在单集页点「收藏」，或在播放器里点星标。",
            ));
        }
        let mut list = div().flex().flex_col();
        for ep in favs {
            let id = ep.id.clone();
            let rm = id.clone();
            list = list.child(
                div()
                    .id(format!("fav-{}", id))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(60.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&ep.show),
                        38.,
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
                                    .text_size(px(12.5))
                                    .child(short(&ep.title, 48)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", ep.show, ep.date)),
                            ),
                    )
                    .child(icons::icon("star", 14., p.accent))
                    .child(
                        div()
                            .id(format!("unfav-{}", rm))
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .child("移除")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.favorites_mut().remove(&rm);
                                cx.notify();
                            })),
                    ),
            );
        }
        div().flex().flex_col().child(head).child(list)
    }

    // —— 书签（真壳 `#page-bookmarks`）——

    /// 行结构照 `renderBookmarks()`：`ep-dur` 时间码 + `ep-body`（“句子” 大标题 /
    /// 节目 · 单集 · 译文 小字）+ 右侧 ✕ 删除；点整行跳回那集的该秒数。
    pub(in crate::pages) fn page_bookmarks(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let items = self.library.bookmarks().clone();
        let count = div()
            .text_size(px(11.))
            .text_color(p.muted)
            .child(format!("{} 条", items.len()));
        let head = if p.kind == Kind::Console {
            ui::page_head(
                p,
                "BOOKMARKS",
                "书签",
                "播放器里点 ☆ 收藏当前句，随时跳回。",
                div(),
            )
        } else {
            ui::page_head(
                p,
                "BOOKMARKS",
                "书签",
                "播放器里点 ☆ 收藏当前句，随时跳回。",
                count,
            )
        };
        let pad = if p.kind == Kind::Console { 26. } else { 0. };
        if items.is_empty() {
            let empty = if p.kind == Kind::Console {
                Self::con_empty(p, "还没有书签。播放时点 ☆ 收藏当前句。", None, 240., 20.)
            } else {
                empty_card(p, "还没有书签。播放时点 ☆ 收藏当前句。")
            };
            return div()
                .flex()
                .flex_col()
                .px(px(pad))
                .pt(px(if p.kind == Kind::Console { 26. } else { 0. }))
                .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
                .child(head)
                .child(empty);
        }
        let mut list = div()
            .flex()
            .flex_col()
            .mt(px(if p.kind == Kind::Console { 20. } else { 10. }))
            .when(p.kind == Kind::Console, |d| {
                // 真壳 `#bookmarkList.card.card-pad`：卡内 18px，行是 .ep-row（padding 8px 0）
                d.p(px(18.))
                    .border_1()
                    .border_color(p.line)
                    .rounded(p.r(13.))
                    .bg(p.panel)
            });
        for (n, b) in items.iter().enumerate() {
            let key = b.key.clone();
            let ep_id = b.ep.clone();
            let secs = b.t as f32;
            let del = b.id.clone();
            let sub = if b.zh.trim().is_empty() {
                format!("{} · {}", b.show, b.title).to_uppercase()
            } else {
                format!(
                    "{} · {} · {}",
                    b.show.to_uppercase(),
                    b.title.to_uppercase(),
                    b.zh
                )
            };
            list = list.child(
                div()
                    .id(format!("bm-{}", n))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(8.))
                    .when(p.kind == Kind::Console, |d| {
                        d.px(px(0.)).when(n + 1 < items.len(), |r| {
                            r.border_b_1().border_color(p.line2)
                        })
                    })
                    .when(p.kind != Kind::Console, |d| {
                        d.px(px(0.))
                            .min_h(px(64.))
                            .when(n + 1 < items.len(), |r| r.border_b_1().border_color(p.line))
                    })
                    .relative()
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("bm-{}", n),
                        gpui::Hsla::from(p.wash()),
                        px(0.),
                    ))
                    .child(
                        div()
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .line_height(px(15.))
                            .text_color(p.muted)
                            .child(clock(secs)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .font_weight(gpui::FontWeight::MEDIUM)
                                    .text_size(px(if p.kind == Kind::Console { 15. } else { 12.5 }))
                                    .line_height(px(if p.kind == Kind::Console {
                                        20.
                                    } else {
                                        18.
                                    }))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(format!("“{}”", short(&b.en, 72))),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .font_family("Consolas")
                                    .text_size(px(11.))
                                    .line_height(px(14.))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(sub),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("bm-del-{}", n))
                            .relative()
                            .size(px(32.))
                            .flex_none()
                            .flex()
                            .items_center()
                            .justify_center()
                            .cursor_pointer()
                            .child(self.rt.motion().hover_wash(
                                format!("bm-x-{}", n),
                                gpui::Hsla::from(p.wash()),
                                p.r(8.),
                            ))
                            .child(icons::icon(
                                "x",
                                12.,
                                gpui::Rgba::from(self.rt.motion().hover_color(
                                    format!("bm-x-{}", n),
                                    p.muted,
                                    p.ink,
                                )),
                            ))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                cx.stop_propagation();
                                this.library.bookmarks_mut().retain(|b| b.id != del);
                                this.save();
                                cx.notify();
                            })),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        let slug = key.clone();
                        if this.jump_to_bookmark(&slug, &ep_id, secs) {
                            cx.notify();
                        }
                    })),
            );
        }
        div()
            .flex()
            .flex_col()
            .px(px(pad))
            .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
            .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
            .child(head)
            .child(list)
    }

    // —— 笔记 ——

    pub(in crate::pages) fn page_notes(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.notes_console(p, cx);
        }
        let notes = self.library.notes().len();
        let head = ui::page_head(
            p,
            "NOTES",
            "笔记",
            "笔记按节目归档；阅读页点「⋯」摘录当前句，也可在这里新建。",
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(format!("{} 条", notes)),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 新建笔记", true)
                        .id("new-note")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let (title, show) = this
                                .current_episode()
                                .map(|e| (short(&e.title, 24), e.show.clone()))
                                .unwrap_or(("未命名笔记".into(), "未关联节目".into()));
                            this.library.notes_mut().insert(
                                0,
                                NoteItem {
                                    title,
                                    body:
                                        "（空白草稿）写下没听懂的那句，保存后会带时间戳回到文字稿。"
                                            .into(),
                                    show,
                                    at: "刚刚".into(),
                                },
                            );
                            this.toast("已新建一条笔记", cx);
                        })),
                ),
        );

        let mut list = div().flex().flex_col().mt(px(6.));
        if self.library.notes().is_empty() {
            list = list.child(empty_card(p, "还没有笔记：点右上「新建笔记」。"));
        }
        for note in self.library.notes() {
            list = list.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .p(px(14.))
                    .mb(px(10.))
                    .rounded(p.r(8.))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.accent)
                                    .child(ui::tracked("NOTE")),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", note.show, note.at)),
                            ),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(15.))
                            .child(note.title.clone()),
                    )
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(12.5))
                            .text_color(p.muted)
                            .child(note.body.clone()),
                    ),
            );
        }
        div().flex().flex_col().child(head).child(list)
    }

    // —— 收听模式 ——

    pub(in crate::pages) fn page_modes(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        if p.kind == Kind::Console {
            return self.modes_console(p, cx);
        }
        let modes = [
            (
                "默认",
                "完整播放器：封面、芯片、进度都在。",
                "封面 300 · 芯片 8 枚 · 进度可见",
            ),
            ("通勤", "大按钮、简化文案，单手可点。", "按钮 56 · 封面 220"),
            (
                "简洁驾驶",
                "只留标题与播放键，封面缩小不消失。",
                "封面 96 · 芯片收起 · 播放键 84",
            ),
            (
                "睡前",
                "压低亮度、30 分钟后自动停。",
                "睡眠 30 分 · 音量 40%",
            ),
        ];
        let current = self.prefs.mode();
        let head = ui::page_head(
            p,
            "LISTENING MODE",
            "收听模式",
            "一套预设的外观与时长；切回「默认」即恢复完整播放器。",
            ui::ghost_chip(self.rt.motion(), p, "headphones", "4 种模式"),
        );

        let mut grid = div().flex().flex_col().gap(px(12.)).mt(px(6.));
        for (i, (name, desc, knobs)) in modes.into_iter().enumerate() {
            let on = current == i;
            grid = grid.child(
                div()
                    .id(("mode", i))
                    .flex()
                    .items_center()
                    .gap(px(16.))
                    .p(px(16.))
                    .rounded(p.r(8.))
                    .bg(if on { p.wash() } else { p.panel })
                    .border_1()
                    .border_color(if on { p.accent } else { p.line2 })
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.prefs.mode_mut() = i;
                        this.set_sleep(if i == 3 { 30 } else { 0 }, cx);
                        this.toast(format!("已切到「{}」", name), cx);
                    }))
                    .child(
                        div()
                            .size(px(38.))
                            .rounded_full()
                            .border_1()
                            .border_color(if on { p.accent } else { p.line })
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon(
                                if i == 3 { "moon" } else { "headphones" },
                                17.,
                                if on { p.accent } else { p.muted },
                            )),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(16.))
                                    .child(name.to_string()),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(px(11.))
                                    .text_color(p.muted)
                                    .child(desc.to_string()),
                            )
                            .child(
                                div()
                                    .mt(px(6.))
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(knobs.to_string()),
                            ),
                    )
                    .child(if on {
                        div()
                            .flex()
                            .items_center()
                            .gap(px(5.))
                            .text_size(px(10.5))
                            .text_color(p.accent)
                            .child(icons::icon("check", 13., p.accent))
                            .child("当前")
                    } else {
                        div().text_size(px(10.5)).text_color(p.muted).child("切换")
                    }),
            );
        }

        div().flex().flex_col().child(head).child(grid)
    }
}
