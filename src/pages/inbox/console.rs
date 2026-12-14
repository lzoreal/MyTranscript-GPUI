//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, NoteItem, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, IntoElement, div, px, rgba};
use mt_core::time::{fmt_hours, ymd};

impl AppState {
    pub(in crate::pages) fn inbox_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let head = Self::con_head(
            p,
            "INBOX",
            "收件箱",
            "新单集先放这里，决定入队、收藏或标记已听。",
            div(),
        );
        let empty = Self::con_empty(
            p,
            "收件箱是空的。开启「订阅自动化」并定时刷新后，新单集会自动进来。",
            Some(
                ui::pill_button(p, "去设置", false)
                    .id("inbox-go-set")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.go(Page::Settings, cx);
                    }))
                    .into_any_element(),
            ),
            240.,
            20.,
        );
        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(empty)
    }

    pub(in crate::pages) fn favorites_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let head = Self::con_head(
            p,
            "FAVORITES",
            "收藏",
            "单集级收藏；书签收藏的是文字稿里的句子。",
            div(),
        );
        let favs: Vec<Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| self.library.favorites.contains(&e.id))
            .cloned()
            .collect();
        let body = if favs.is_empty() {
            Self::con_empty(
                p,
                "还没有收藏的单集。在单集页点「☆ 收藏」。",
                None,
                240.,
                20.,
            )
        } else {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for (i, ep) in favs.iter().enumerate() {
                let _ = i;
                list = list.child(self.episode_row(p, ep, cx));
            }
            list
        };
        // 收藏句子：真壳「收藏」页下半段列的是书签句（带节目与时间）
        let mut cues = div().flex().flex_col().mt(px(22.));
        if !self.library.cue_favs.is_empty() {
            cues = cues.child(
                div()
                    .mb(px(8.))
                    .text_size(px(9.5))
                    .text_color(p.muted)
                    .child(ui::tracked("收藏的句子")),
            );
            let mut list = div()
                .flex()
                .flex_col()
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for (i, (show, title, text)) in self.library.cue_favs.clone().iter().enumerate() {
                let idx = i;
                let show = show.clone();
                let title = title.clone();
                let text = text.clone();
                list = list.child(
                    div()
                        .id(format!("cue-fav-{}", i))
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .px(px(14.))
                        .py(px(10.))
                        .border_b_1()
                        .border_color(p.line2)
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .text_color(p.ink)
                                        .child(short(&text, 64)),
                                )
                                .child(
                                    div().text_size(px(9.5)).text_color(p.muted).child(format!(
                                        "{} · {}",
                                        show,
                                        short(&title, 30)
                                    )),
                                ),
                        )
                        .child(
                            div()
                                .id(format!("cue-unfav-{}", i))
                                .text_size(px(10.5))
                                .text_color(p.muted)
                                .cursor_pointer()
                                .child("移除")
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if idx < this.library.cue_favs.len() {
                                        this.library.cue_favs.remove(idx);
                                        this.save();
                                        cx.notify();
                                    }
                                })),
                        ),
                );
            }
            cues = cues.child(list);
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(body)
            .child(cues)
    }

    pub(in crate::pages) fn notes_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let _active = self.ui.note_field;
        let _title = self.ui.note_title.clone();
        let _body = self.ui.note_body.clone();
        let head = Self::con_head(
            p,
            "NOTES",
            "笔记",
            "记录一条摘录或想法，保存在本机。",
            div(),
        );

        let label = |t: &str| {
            div()
                .text_size(px(11.))
                .text_color(p.muted)
                .child(t.to_string())
        };

        // 共享一个 FocusHandle，靠 note_field 决定往哪个字段里写字
        let _typing = |this: &mut Self, ev: &gpui::KeyDownEvent, cx: &mut gpui::Context<Self>| {
            if ev.keystroke.key == "backspace" {
                if this.ui.note_field == 1 {
                    this.ui.note_title.pop();
                } else if this.ui.note_field == 2 {
                    this.ui.note_body.pop();
                }
                cx.notify();
                return;
            }
            if let Some(ch) = &ev.keystroke.key_char {
                if ch.chars().all(|c| !c.is_control()) {
                    if this.ui.note_field == 1 {
                        this.ui.note_title.push_str(ch);
                    } else if this.ui.note_field == 2 {
                        this.ui.note_body.push_str(ch);
                    }
                    cx.notify();
                }
            }
        };

        let title_field = self.input_row(p, crate::form::Field::NoteTitle, "标题", "", 900., cx);
        let body_field = self.input_row(p, crate::form::Field::NoteBody, "内容", "", 900., cx);

        let form = div()
            .flex()
            .flex_col()
            .gap(px(8.))
            .p(px(18.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(10.))
            .bg(p.panel)
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(p.soft)
                    .child(ui::tracked("QUICK NOTE")),
            )
            .child(title_field)
            .child(label("关联节目"))
            .child(
                div()
                    .w_full()
                    .flex()
                    .flex_col()
                    .child(
                        div()
                            .id("note-show")
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(38.))
                            .px(px(12.))
                            .border_1()
                            .border_color(p.line)
                            .rounded(p.r(6.))
                            .bg(p.bg)
                            .cursor_pointer()
                            .child(div().text_size(px(12.)).text_color(p.soft).child(
                                if self.ui.note_show.is_empty() {
                                    "不关联节目".to_string()
                                } else {
                                    short(&self.ui.note_show, 34)
                                },
                            ))
                            .child(icons::icon("chevron_down", 11., p.muted))
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.ui.note_show_open = !this.ui.note_show_open;
                                cx.notify();
                            })),
                    )
                    .when(self.ui.note_show_open, |d| {
                        // 真壳 `#noteShow` 是原生 select；此处在原位展开等价列表（不关联 + 已订阅）
                        let mut opts: Vec<(String, String)> =
                            vec![(String::new(), "不关联节目".to_string())];
                        for slug in self.library.subscribed.iter() {
                            if let Some(sh) =
                                self.library.catalog.shows.iter().find(|s| &s.slug == slug)
                            {
                                opts.push((sh.name.clone(), sh.name.clone()));
                            }
                        }
                        let mut list = div()
                            .w_full()
                            .mt(px(4.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .bg(p.bg)
                            .flex()
                            .flex_col()
                            .overflow_hidden();
                        for (k, (val, label)) in opts.into_iter().enumerate() {
                            let val2 = val.clone();
                            list = list.child(
                                div()
                                    .id(("note-show-opt", k))
                                    .h(px(32.))
                                    .px(px(12.))
                                    .flex()
                                    .items_center()
                                    .text_size(px(11.5))
                                    .text_color(if self.ui.note_show == val {
                                        p.accent_ink
                                    } else {
                                        p.soft
                                    })
                                    .relative()
                                    .cursor_pointer()
                                    .child(crate::motion::hover_wash(
                                        format!("note-show-{val}"),
                                        gpui::Hsla::from(p.wash()),
                                        px(4.),
                                    ))
                                    .child(label)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.ui.note_show = val2.clone();
                                        this.ui.note_show_open = false;
                                        cx.notify();
                                    })),
                            );
                        }
                        d.child(list)
                    }),
            )
            .child(body_field)
            .child(
                div().flex().justify_end().pt(px(4.)).child(
                    ui::pill_button(p, "保存笔记", true)
                        .id("note-save")
                        .on_click(cx.listener(|this, _, _, cx| {
                            if this.ui.note_title.trim().is_empty()
                                && this.ui.note_body.trim().is_empty()
                            {
                                this.toast("先写点内容再保存", cx);
                                return;
                            }
                            let t = if this.ui.note_title.trim().is_empty() {
                                "未命名笔记".to_string()
                            } else {
                                this.ui.note_title.trim().to_string()
                            };
                            this.library.notes.insert(
                                0,
                                NoteItem {
                                    title: t,
                                    body: this.ui.note_body.trim().to_string(),
                                    show: this.ui.note_show.clone(),
                                    at: "刚刚".into(),
                                },
                            );
                            this.ui.note_title.clear();
                            this.ui.note_body.clear();
                            this.ui.note_field = 0;
                            this.toast("已保存笔记", cx);
                        })),
                ),
            );

        let mut recent = div()
            .flex()
            .flex_col()
            .p(px(18.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(10.))
            .bg(p.panel)
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.soft)
                            .child(ui::tracked("RECENT")),
                    )
                    .child(
                        div()
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(format!("{} 条", self.library.notes.len())),
                    ),
            );
        if self.library.notes.is_empty() {
            recent = recent.child(
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(10.))
                    .h(px(200.))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(28.))
                            .rounded_full()
                            .border_1()
                            .border_color(p.dim)
                            .child(div().size(px(4.)).rounded_full().bg(p.dim)),
                    )
                    .child(
                        div()
                            .text_size(px(11.5))
                            .text_color(p.muted)
                            .child("还没有笔记。"),
                    ),
            );
        } else {
            let notes_snapshot = self.library.notes.clone();
            for (i, n) in notes_snapshot.iter().enumerate() {
                let load = n.clone();
                let at = n.at.clone();
                recent = recent.child(
                    div()
                        .id(("note-row", i))
                        .flex()
                        .items_start()
                        .gap(px(8.))
                        .py(px(10.))
                        .border_b_1()
                        .border_color(rgba(0xffffff0a))
                        .relative()
                        .cursor_pointer()
                        .child(crate::motion::hover_wash(
                            format!("note-load-{i}"),
                            gpui::Hsla::from(p.wash()),
                            px(4.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.ui.note_title = load.title.clone();
                            this.ui.note_body = load.body.clone();
                            this.ui.note_show = load.show.clone();
                            this.toast("已带入左侧编辑框，改完点「保存笔记」", cx);
                        }))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .gap(px(5.))
                                .child(
                                    div()
                                        .text_size(px(13.))
                                        .text_color(p.ink)
                                        .child(n.title.clone()),
                                )
                                .child(div().text_size(px(11.)).text_color(p.muted).child(
                                    format!(
                                        "{} · {}",
                                        if n.show.is_empty() {
                                            "不关联节目"
                                        } else {
                                            n.show.as_str()
                                        },
                                        at
                                    ),
                                )),
                        )
                        .child(
                            div()
                                .id(("note-x", i))
                                .size(px(20.))
                                .flex()
                                .items_center()
                                .justify_center()
                                .rounded_full()
                                .relative()
                                .cursor_pointer()
                                .child(crate::motion::hover_wash(
                                    format!("note-x-{i}"),
                                    gpui::Hsla::from(p.wash()),
                                    px(999.),
                                ))
                                .child(div().text_size(px(11.)).text_color(p.dim).child("✕"))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if i < this.library.notes.len() {
                                        this.library.notes.remove(i);
                                        this.save();
                                        this.toast("已删除这条笔记", cx);
                                    }
                                })),
                        ),
                );
            }
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(
                div()
                    .flex()
                    .items_start()
                    .gap(px(8.))
                    .mt(px(20.))
                    .child(div().w(px(540.)).flex_none().child(form))
                    .child(div().flex_1().min_w(px(0.)).child(recent)),
            )
    }
}
