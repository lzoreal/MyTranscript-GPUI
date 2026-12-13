//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::*;
use crate::app::{AppState, NoteItem, Page, short};
use crate::data::{Episode, clock};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::prelude::*;
use gpui::{AppContext, Div, FontWeight, IntoElement, div, px, rgba};
use mt_core::time::{fmt_hours, ymd};

impl AppState {
    pub(super) fn inbox_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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

    pub(super) fn favorites_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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

    pub(super) fn notes_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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
                                    .cursor_pointer()
                                    .hover(|s| s.bg(p.wash()))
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
                        .cursor_pointer()
                        .hover(|el| el.bg(p.wash()))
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
                                .cursor_pointer()
                                .hover(|el| el.bg(p.wash()))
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

    pub(super) fn modes_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        // 官方 #page-listening 的骨架：
        //   界面（2 张卡：默认界面 / 简洁驾驶）
        //   播完行为（3 张卡：播完即停 / 连续播放 / 节目电台）
        //   睡眠定时（6 枚 chip + 当前状态）
        //   队列（行内 ▶ / ✕）+ 底部「去播客库」
        let head = div().flex().child(
            div()
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(ui::tracked("LISTEN YOUR WAY")),
                )
                .child(
                    div()
                        .mt(px(7.))
                        .text_size(px(26.))
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child("收听模式"),
                )
                .child(
                    div()
                        .mt(px(9.))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child("切换只影响播放体验，不改变订阅或收听记录。"),
                ),
        );

        // 真壳 #page-listening：一张大卡包住「界面 / 播完之后」，下面依次是
        // 「睡眠定时」「播放列表」「离线单集」三张独立卡；卡宽 1068、内距 19。
        let big_card = |p: &Palette| {
            div()
                .flex()
                .flex_col()
                .gap(px(18.))
                .p(px(19.))
                .border_1()
                .border_color(p.line2)
                .bg(p.panel)
        };
        let indep_card = |p: &Palette| {
            div()
                .flex()
                .flex_col()
                .gap(px(14.))
                .p(px(19.))
                .border_1()
                .border_color(p.line2)
                .bg(p.panel)
        };
        let sechead = |p: &Palette, title: &str, note: &str| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .h(px(26.))
                .child(
                    div()
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.dim)
                        .child(note.to_string()),
                )
        };

        // 预览块（真壳 listen-ico：476×483，圆角 17）：默认界面画「封面 + 芯片 + 进度」的小播放器，简洁驾驶画一颗大播放键
        let preview = |p: &Palette, car: bool, on: bool| {
            let tint = if on { rgba(0xd8a33c1f) } else { p.bg };
            let inner = if car {
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(16.))
                    .w_full()
                    .h(px(483.))
                    .flex_none()
                    .rounded(p.r(17.))
                    .bg(tint)
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(132.))
                            .rounded_full()
                            .bg(p.accent)
                            .child(icons::icon("play", 52., p.on_accent)),
                    )
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(p.muted)
                            .child("大按钮 · 封面 96 · 芯片收起"),
                    )
            } else {
                // 真壳默认界面那张：外层淡色衬底，中间一块近黑的预览板
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .w_full()
                    .h(px(483.))
                    .flex_none()
                    .rounded(p.r(17.))
                    .bg(tint)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .justify_between()
                            .w(px(352.))
                            .h(px(440.))
                            .flex_none()
                            .p(px(18.))
                            .rounded(p.r(26.))
                            .bg(p.bg)
                            .child(
                                div()
                                    .flex()
                                    .gap(px(14.))
                                    .child(div().size(px(66.)).rounded(p.r(9.)).bg(p.line2))
                                    .child(
                                        div()
                                            .flex()
                                            .flex_col()
                                            .gap(px(9.))
                                            .pt(px(7.))
                                            .child(
                                                div()
                                                    .w(px(186.))
                                                    .h(px(10.))
                                                    .rounded(px(999.))
                                                    .bg(p.line),
                                            )
                                            .child(
                                                div()
                                                    .w(px(118.))
                                                    .h(px(8.))
                                                    .rounded(px(999.))
                                                    .bg(p.line2),
                                            ),
                                    ),
                            )
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(7.))
                                    .child(ui::chip(p, "−15″", false))
                                    .child(ui::chip(p, "播放", true))
                                    .child(ui::chip(p, "+30″", false))
                                    .child(ui::chip(p, "1×", false))
                                    .child(ui::chip(p, "EN", false)),
                            )
                            .child(
                                div()
                                    .w_full()
                                    .child(
                                        div()
                                            .h(px(5.))
                                            .w_full()
                                            .rounded(px(999.))
                                            .bg(p.line2)
                                            .child(
                                                div()
                                                    .h(px(5.))
                                                    .w(px(120.))
                                                    .rounded(px(999.))
                                                    .bg(p.accent),
                                            ),
                                    )
                                    .child(
                                        div()
                                            .flex()
                                            .justify_between()
                                            .mt(px(8.))
                                            .child(
                                                div()
                                                    .font_family(MONO)
                                                    .text_size(px(10.))
                                                    .text_color(p.dim)
                                                    .child("12:04"),
                                            )
                                            .child(
                                                div()
                                                    .font_family(MONO)
                                                    .text_size(px(10.))
                                                    .text_color(p.dim)
                                                    .child("39:53"),
                                            ),
                                    ),
                            ),
                    )
            };
            inner.id("listen-preview")
        };

        let appearance = [
            (
                "默认界面",
                false,
                "正文与底栏都在，适合边听边读。",
                "日常使用",
            ),
            (
                "简洁驾驶",
                true,
                "隐藏正文，放大核心播放按钮。",
                "驾驶或走路时用",
            ),
        ];
        let mut cards = div().flex().gap(px(12.));
        for (i, (label, car, desc, scene)) in appearance.into_iter().enumerate() {
            let on = (self.prefs.mode == 1) == car;
            cards = cards.child(
                div()
                    .id(("l-app", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .h(px(582.))
                    .flex_1()
                    .min_w(px(0.))
                    .rounded(p.r(13.))
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .bg(if on { rgba(0xd8a33c0f) } else { p.panel })
                    .cursor_pointer()
                    .child(preview(p, car, on))
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(13.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child(label),
                    )
                    .child(div().text_size(px(11.5)).text_color(p.muted).child(desc))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(if on { p.accent } else { p.dim })
                            .child(scene),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.mode = if car { 1 } else { 0 };
                        this.save();
                        this.toast(
                            if car {
                                "界面：简洁驾驶（封面缩小、芯片收起）"
                            } else {
                                "界面：默认"
                            },
                            cx,
                        );
                    })),
            );
        }

        let behaviors = [
            (
                "播完即停",
                "这一集播完就停下，不自动往下走。",
                "适合精听一集",
                "pause",
            ),
            (
                "连续播放",
                "播完接着放队列里的下一集。",
                "适合长时间收听",
                "list",
            ),
            (
                "节目电台",
                "围绕当前节目连续往下播。",
                "适合连听一档节目",
                "radio",
            ),
        ];
        let mut bc = div().flex().flex_wrap().gap(px(12.));
        for (i, (label, desc, scene, icon)) in behaviors.into_iter().enumerate() {
            let on = self.prefs.cont_mode as usize == i;
            bc = bc.child(
                div()
                    .id(("l-cont", i))
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .p(px(16.))
                    .w(px(509.))
                    .h(px(582.))
                    .rounded(p.r(13.))
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .bg(if on { rgba(0xd8a33c0f) } else { p.bg })
                    .cursor_pointer()
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .justify_center()
                            .w_full()
                            .h(px(483.))
                            .flex_none()
                            .rounded(p.r(17.))
                            .bg(p.bg)
                            .child(icons::icon(icon, 64., if on { p.accent } else { p.dim })),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(13.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(p.ink)
                            .child(label),
                    )
                    .child(div().text_size(px(11.5)).text_color(p.muted).child(desc))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(if on { p.accent } else { p.dim })
                            .child(scene),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.cont_mode = i as u8;
                        this.prefs.auto_next = i != 0;
                        this.save();
                        this.toast(format!("播完行为：{label}"), cx);
                    })),
            );
        }

        // 睡眠定时：15/30/45/60 分钟、本集结束、关闭（真壳 chip 36 高，左对齐一行）
        let mut sleep = div().flex().items_center().gap(px(8.)).flex_wrap();
        for (mins, label) in [
            (15u32, "15 分钟"),
            (30, "30 分钟"),
            (45, "45 分钟"),
            (60, "60 分钟"),
        ] {
            let on = self.prefs.sleep_min == mins && !self.prefs.sleep_episode;
            sleep = sleep.child(
                ui::chip(p, label, on)
                    .id(("l-sleep", mins as usize))
                    .h(px(36.))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.sleep_episode = false;
                        this.set_sleep(mins, cx);
                    })),
            );
        }
        sleep = sleep
            .child(
                ui::chip(p, "本集结束", self.prefs.sleep_episode)
                    .id("l-sleep-ep")
                    .h(px(36.))
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sleep_episode = true;
                        this.prefs.sleep_min = 0;
                        this.rt.sleep_until = None;
                        this.toast("本集播完就停", cx);
                    })),
            )
            .child(
                ui::chip(
                    p,
                    "关闭",
                    self.prefs.sleep_min == 0 && !self.prefs.sleep_episode,
                )
                .id("l-sleep-off")
                .h(px(36.))
                .on_click(cx.listener(|this, _, _, cx| this.set_sleep(0, cx))),
            );
        let sleep_state = if self.prefs.sleep_episode {
            "本集播完就暂停".to_string()
        } else if self.prefs.sleep_min > 0 {
            format!("{} 分钟后暂停", self.prefs.sleep_min)
        } else {
            "未设置睡眠定时".to_string()
        };

        // 播放列表（真壳 renderPlaylists()：qrow 54 高，名字 + N 集 · 首集 + 预览，右侧 ▶ 播放 / ✕）
        let lists = self.library.playlists.clone();
        let mut pl_rows = div().flex().flex_col();
        if lists.is_empty() {
            pl_rows = pl_rows.child(
                div()
                    .flex()
                    .flex_col()
                    .items_center()
                    .justify_center()
                    .gap(px(14.))
                    .h(px(210.))
                    .w_full()
                    .child(
                        div()
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("还没有播放列表。在单集页点「＋ 列表」建一个。"),
                    )
                    .child(
                        ui::pill_button(p, "去播客库", false)
                            .id("l-go-lib")
                            .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx))),
                    ),
            );
        }
        for (i, l) in lists.iter().enumerate() {
            let first = l
                .items
                .first()
                .map(|it| it.title.clone())
                .unwrap_or_else(|| "还是空的：单集页点「＋ 列表」加入。".into());
            let preview: Vec<String> = l.items.iter().take(3).map(|it| it.title.clone()).collect();
            let more = l.items.len().saturating_sub(3);
            pl_rows = pl_rows.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .px(px(8.))
                    .h(px(54.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(3.))
                            .child(
                                div()
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(
                                        div()
                                            .text_size(px(12.5))
                                            .font_weight(FontWeight::SEMIBOLD)
                                            .text_color(p.ink)
                                            .child(l.name.clone()),
                                    )
                                    .child(
                                        div()
                                            .font_family(MONO)
                                            .text_size(px(9.5))
                                            .text_color(p.dim)
                                            .child(format!(
                                                "{} 集 · 首集 {}",
                                                l.items.len(),
                                                short(&first, 28)
                                            )),
                                    ),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .overflow_hidden()
                                    .child(format!(
                                        "{}{}",
                                        preview.join(" / "),
                                        if more > 0 {
                                            format!(" …其余 {} 集", more)
                                        } else {
                                            String::new()
                                        }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(("pl-play", i))
                            .flex()
                            .items_center()
                            .gap(px(5.))
                            .h(px(30.))
                            .px(px(10.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .cursor_pointer()
                            .hover(|el| el.border_color(p.accent))
                            .child(icons::icon("play", 11., p.muted))
                            .child(div().text_size(px(10.5)).text_color(p.muted).child("播放"))
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_play(i, cx))),
                    )
                    .child(
                        div()
                            .id(("pl-del", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(24.))
                            .rounded_full()
                            .cursor_pointer()
                            .hover(|el| el.bg(p.wash()))
                            .child(div().text_size(px(12.)).text_color(p.dim).child("✕"))
                            .on_click(cx.listener(move |this, _, _, cx| this.pl_del(i, cx))),
                    ),
            );
        }
        let pl_note = if lists.is_empty() {
            "保存在本机".to_string()
        } else {
            format!("{} 个列表", lists.len())
        };
        let playlists = indep_card(p)
            .child(sechead(p, "播放列表", &pl_note))
            .child(pl_rows);

        // 离线单集：本机已下载的单集（真壳 qrow 54 高、行内 ▶ 播放 / ✕）
        let off: Vec<crate::data::Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| self.library.downloaded.contains(&e.id))
            .cloned()
            .collect();
        let mut off_rows = div().flex().flex_col();
        if off.is_empty() {
            off_rows = off_rows.child(
                div()
                    .flex()
                    .items_center()
                    .h(px(54.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child("还没有下载的单集：在单集页点「⤓ 下载」。"),
            );
        }
        for (i, ep) in off.iter().take(6).enumerate() {
            let e = ep.clone();
            let idx = self
                .library
                .episodes
                .iter()
                .position(|x| x.id == ep.id)
                .unwrap_or(0);
            off_rows = off_rows.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .px(px(8.))
                    .h(px(54.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w(px(0.))
                            .gap(px(4.))
                            .child(
                                div()
                                    .text_size(px(12.))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(format!("{} · 单集 {}", e.show, short(&e.id, 8))),
                            )
                            .child(
                                div()
                                    .font_family(MONO)
                                    .text_size(px(9.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} MB · 文字稿 {} KB · 存在本机",
                                        (e.seconds / 60).max(1),
                                        if e.transcript_url.is_empty() { 0 } else { 333 }
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(("loff-play", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .h(px(30.))
                            .px(px(10.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .cursor_pointer()
                            .hover(|el| el.border_color(p.accent))
                            .child(icons::icon("play", 11., p.muted))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if let Some(ep) = this.library.episodes.get(idx).cloned() {
                                    this.play_episode(ep, cx);
                                }
                            })),
                    )
                    .child(
                        div()
                            .id(("loff-x", i))
                            .flex()
                            .items_center()
                            .justify_center()
                            .size(px(24.))
                            .rounded_full()
                            .cursor_pointer()
                            .hover(|el| el.bg(p.wash()))
                            .child(div().text_size(px(12.)).text_color(p.dim).child("✕"))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.downloaded.remove(&e.id);
                                this.save();
                                this.toast("已移出离线", cx);
                            })),
                    ),
            );
        }
        let off_note = format!(
            "{} 集 · {} MB · {} 集含字幕",
            off.len(),
            off.len() * 32,
            off.iter().filter(|e| !e.transcript_url.is_empty()).count()
        );
        let offline = indep_card(p)
            .child(sechead(p, "离线单集", &off_note))
            .child(off_rows);

        let big = big_card(p)
            .child(sechead(p, "界面", "正文与底栏怎么显示"))
            .child(cards)
            .child(sechead(p, "播完之后", "自动续播到哪里"))
            .child(bc);

        let sleepp = indep_card(p)
            .child(sechead(p, "睡眠定时", "结束后自动暂停"))
            .child(sleep)
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.dim)
                    .child(sleep_state),
            );

        div()
            .flex()
            .flex_col()
            .gap(px(20.))
            .px(px(26.))
            .pt(px(22.))
            .pb(px(46.))
            .child(head)
            .child(div().mt(px(20.)).child(big))
            .child(sleepp)
            .child(playlists)
            .child(offline)
    }

    pub(super) fn page_inbox(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.inbox_console(p, cx);
        }
        let eps = self
            .library
            .episodes
            .iter()
            .take(6)
            .cloned()
            .collect::<Vec<_>>();
        let read = self.library.inbox_read;
        let head = ui::page_head(
            p,
            "INBOX",
            "收件箱",
            "订阅节目的新单集先落到这里，听过就自动归档。",
            div()
                .flex()
                .items_center()
                .gap(px(12.))
                .child(
                    div()
                        .id("inbox-read")
                        .text_size(px(10.5))
                        .text_color(p.accent2)
                        .cursor_pointer()
                        .child("全部标为已读")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.library.inbox_read = true;
                            cx.notify();
                        })),
                )
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(if read {
                            "0 条未读".to_string()
                        } else {
                            "4 条未读".to_string()
                        }),
                ),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, ep) in eps.iter().enumerate() {
            let ep2 = ep.clone();
            let unread = !read && i < 4;
            list = list.child(
                div()
                    .id(format!("inbox-{}", ep.id))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .h(px(62.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .when(unread, |el| el.bg(p.wash()))
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.play_episode(ep2.clone(), cx);
                    }))
                    .child(div().size(px(6.)).rounded_full().bg(if unread {
                        p.accent2
                    } else {
                        p.line
                    }))
                    .child(ui::cover(ui::initial_of(&ep.show), 36., &ep.slug, 4.))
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
                                    .font_weight(if unread {
                                        FontWeight::MEDIUM
                                    } else {
                                        FontWeight::NORMAL
                                    })
                                    .child(short(&ep.title, 50)),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", ep.show, ep.date)),
                            ),
                    )
                    .child(icons::icon("chevron_right", 12., p.muted)),
            );
        }
        div().flex().flex_col().child(head).child(list)
    }
    // —— 统计 ——

    pub(super) fn page_stats(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        // 官方 renderStats()：三张 .stat → 「听最多的节目」卡 → 「最近 7 天」卡 → 年度回顾
        let now_ms = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        let day_ms: u64 = 86_400_000;
        let today0 = now_ms - (now_ms % day_ms);
        let (cur_year, _, _) = ymd(now_ms);

        // —— 最近 7 天（`for (i = 6; i >= 0; i--)`，label 是周几短名） ——
        let mut days: Vec<(String, u32, u32)> = Vec::new();
        for i in (0..7).rev() {
            let start = today0.saturating_sub(i * day_ms);
            let end = start + day_ms;
            let mut secs = 0u32;
            let mut n = 0u32;
            for (at, sec, _, _) in self.library.listen_log.iter() {
                if *at >= start && *at < end {
                    secs += *sec;
                    n += 1;
                }
            }
            let weekday = (start / day_ms + 4) % 7;
            let label = ["日", "一", "二", "三", "四", "五", "六"][weekday as usize].to_string();
            days.push((label, secs, n));
        }
        let max_day = days.iter().map(|d| d.1).max().unwrap_or(0).max(1) as f32;

        // —— 逐集累计（听最多 / 听完 / 年度都从这一份派生） ——
        use std::collections::HashMap;
        let mut ep_secs: HashMap<String, u32> = HashMap::new();
        for (_, sec, _, id) in self.library.listen_log.iter() {
            *ep_secs.entry(id.clone()).or_insert(0) += *sec;
        }
        let listened_eps = ep_secs.len();
        let dur_of = |id: &str| -> u32 {
            self.library
                .episodes
                .iter()
                .find(|e| e.id == id)
                .map(|e| e.seconds as u32)
                .unwrap_or(0)
        };
        let finished = ep_secs
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                d > 0 && **sec >= d / 100 * 95
            })
            .count();
        let total_sec: u32 = self.library.listen_log.iter().map(|(_, s, _, _)| *s).sum();

        let head = ui::page_head(
            p,
            "LISTENING STATS",
            "统计与年度回顾",
            "根据本机播放位置和已听记录估算，换设备不会自动合并。",
            div(),
        );

        let kvs = div()
            .flex()
            .items_stretch()
            .gap(px(0.))
            .mb(px(16.))
            .child(ui::kv_card(
                p,
                "累计收听",
                &format!("{:.1} 小时", total_sec as f32 / 3600.),
                "按播放位置估算",
            ))
            .child(ui::kv_card(
                p,
                "听过的单集",
                &listened_eps.to_string(),
                "有播放记录",
            ))
            .child(ui::kv_card(p, "听完", &finished.to_string(), "接近结尾"));

        // —— 卡一：听最多的节目 ——
        let mut by_show: HashMap<String, (u32, u32)> = HashMap::new();
        for (_, sec, slug, _) in self.library.listen_log.iter() {
            let e = by_show.entry(slug.clone()).or_insert((0, 0));
            e.0 += *sec;
            e.1 += 1;
        }
        let mut top: Vec<(String, u32, u32)> = by_show
            .into_iter()
            .map(|(k, (sec, n))| (k, sec, n))
            .collect();
        top.sort_by(|a, b| b.1.cmp(&a.1));
        let top: Vec<(String, u32, u32)> = top.into_iter().take(6).collect();
        let max_sec = top.first().map(|t| t.1).unwrap_or(0).max(1);
        let shows_card = {
            let mut body = div().flex().flex_col();
            if top.is_empty() {
                body = body.child(empty_card(p, "还没有足够的收听记录。"));
            }
            for (_idx, (slug, sec, n)) in top.iter().enumerate() {
                let name = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom
                            .iter()
                            .find(|c| &c.slug() == slug)
                            .map(|c| c.name.clone())
                    })
                    .unwrap_or_else(|| slug.clone());
                let frac = (*sec as f32 / max_sec as f32).clamp(0.02, 1.);
                body = body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(
                                    div()
                                        .text_size(px(12.5))
                                        .text_color(p.ink)
                                        .child(short(&name, 40)),
                                )
                                .child(
                                    div().text_size(px(11.)).text_color(p.muted).child(format!(
                                        "{} · {} 集",
                                        fmt_hours(*sec),
                                        n
                                    )),
                                ),
                        )
                        .child(ui::meter(p, frac, 5.)),
                );
            }
            card_shell(p, "听最多的节目", "全部时间").child(body)
        };

        // —— 卡二：最近 7 天 ——
        let mut week_body = div().flex().flex_col();
        for (i, (label, secs, n)) in days.iter().enumerate() {
            let _today = i == 6;
            let label = label.clone();
            let label_for_click = label.clone();
            let secs = *secs;
            let n = *n;
            let frac = if secs > 0 {
                (secs as f32 / max_day).clamp(0.02, 1.)
            } else {
                0.
            };
            let last = i + 1 == days.len();
            let mut row =
                div()
                    .id(format!("day-{}", i))
                    .flex()
                    .flex_col()
                    .py(px(8.))
                    // week-row-border：真壳 `.stat-bar` 行间 0.67px 线，最后一行没有
                    .when(!last, |el| el.border_b_1().border_color(p.line2))
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.toast(
                            if secs == 0 {
                                format!("周{} · 这天没有收听记录", label_for_click)
                            } else {
                                format!(
                                    "周{} · 听了 {}（{} 段）",
                                    label_for_click,
                                    fmt_hours(secs),
                                    n
                                )
                            },
                            cx,
                        );
                    }))
                    .child(
                        div()
                            .flex()
                            .items_baseline()
                            .justify_between()
                            .gap(px(12.))
                            .mb(px(9.))
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .child(format!("周{}", label)),
                            )
                            .child(div().text_size(px(11.)).text_color(p.muted).child(
                                if secs == 0 {
                                    "—".to_string()
                                } else {
                                    format!("{} · {} 集", fmt_hours(secs), n)
                                },
                            )),
                    );
            if secs > 0 {
                row = row.child(ui::meter(p, frac, 5.));
            }
            week_body = week_body.child(row);
        }
        // 标题里的空格在这套 CJK 字体里是 0 宽，三段拼出来才有官方那两处间隙
        let week_title = div()
            .flex()
            .items_baseline()
            .mb(px(13.))
            .font_family(p.font())
            .text_size(px(13.))
            .font_weight(FontWeight::BOLD)
            .child(div().child("最近"))
            .child(div().mx(px(4.)).child("7"))
            .child(div().child("天"));
        let week_card = card_shell(p, "", "")
            .child(week_title)
            .child(week_body)
            .mt(px(15.));

        // —— 年度回顾 ——
        let mut years: Vec<i32> = self
            .library
            .listen_log
            .iter()
            .map(|(at, _, _, _)| ymd(*at).0)
            .collect();
        years.push(cur_year);
        years.sort_unstable();
        years.dedup();
        years.reverse();
        let want = if self.library.echo_year == 0 {
            cur_year
        } else {
            self.library.echo_year as i32
        };
        let want = if years.contains(&want) {
            want
        } else {
            cur_year
        };

        let mut year_sec = 0u32;
        let mut year_count = 0u32;
        let mut months = [0u32; 12];
        let mut by_show_year: HashMap<String, (u32, u32)> = HashMap::new();
        let mut year_eps: HashMap<String, u32> = HashMap::new();
        for (at, sec, slug, id) in self.library.listen_log.iter() {
            let (y, m, _) = ymd(*at);
            if y != want {
                continue;
            }
            year_sec += *sec;
            year_count += 1;
            if (1..=12).contains(&m) {
                months[(m - 1) as usize] += *sec;
            }
            let e = by_show_year.entry(slug.clone()).or_insert((0, 0));
            e.0 += *sec;
            e.1 += 1;
            *year_eps.entry(id.clone()).or_insert(0) += *sec;
        }
        let year_finished = year_eps
            .iter()
            .filter(|(id, sec)| {
                let d = dur_of(id);
                d > 0 && **sec >= d / 100 * 95
            })
            .count();
        let busiest = months
            .iter()
            .enumerate()
            .max_by_key(|(_, v)| **v)
            .map(|(i, v)| (i + 1, *v))
            .unwrap_or((0, 0));

        let echo_cards = div()
            .flex()
            .items_stretch()
            .gap(px(14.))
            .mb(px(16.))
            .child(ui::kv_card(
                p,
                "这一年听了",
                &fmt_hours(year_sec),
                &format!("{} 集有记录", year_eps.len()),
            ))
            .child(ui::kv_card(
                p,
                "听完",
                &year_finished.to_string(),
                "接近结尾",
            ))
            .child(ui::kv_card(
                p,
                "最忙月份",
                &if year_sec == 0 {
                    "—".to_string()
                } else {
                    format!("{} 月", busiest.0)
                },
                &if year_sec == 0 {
                    String::new()
                } else {
                    fmt_hours(busiest.1)
                },
            ));

        let mut echo_body = div().flex().flex_col();
        if year_eps.is_empty() {
            echo_body = echo_body.child(empty_card(p, "这一年还没有收听记录。"));
        } else {
            let mut tops: Vec<(String, u32, u32)> = by_show_year
                .into_iter()
                .map(|(k, (sec, n))| (k, sec, n))
                .collect();
            tops.sort_by(|a, b| b.1.cmp(&a.1));
            let tops: Vec<(String, u32, u32)> = tops.into_iter().take(5).collect();
            let max_top = tops.first().map(|t| t.1).unwrap_or(1).max(1);
            echo_body = echo_body.child(sub_title(p, "年度最常听", "按累计播放位置"));
            for (i, (slug, sec, n)) in tops.iter().enumerate() {
                let name = self
                    .library
                    .catalog
                    .shows
                    .iter()
                    .find(|s| &s.slug == slug)
                    .map(|s| s.name.clone())
                    .or_else(|| {
                        self.library
                            .custom
                            .iter()
                            .find(|c| &c.slug() == slug)
                            .map(|c| c.name.clone())
                    })
                    .unwrap_or_else(|| slug.clone());
                echo_body = echo_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(
                                    div()
                                        .flex()
                                        .items_baseline()
                                        .text_size(px(12.))
                                        .child(format!("{}.", i + 1))
                                        .child(div().ml(px(4.)).child(short(&name, 40))),
                                )
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{} · {} 集", fmt_hours(*sec), n)),
                                ),
                        )
                        .child(ui::meter(
                            p,
                            (*sec as f32 / max_top as f32).clamp(0.02, 1.),
                            5.,
                        )),
                );
            }
            let max_month = months.iter().copied().max().unwrap_or(0).max(1);
            echo_body = echo_body.child(div().mt(px(22.)).child(sub_title(
                p,
                "每月收听",
                "按最后播放时间归属",
            )));
            for (i, sec) in months.iter().enumerate() {
                echo_body = echo_body.child(
                    div()
                        .flex()
                        .flex_col()
                        .py(px(8.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .child(
                            div()
                                .flex()
                                .items_baseline()
                                .justify_between()
                                .gap(px(12.))
                                .mb(px(6.))
                                .child(div().text_size(px(12.)).child(format!("{} 月", i + 1)))
                                .child(
                                    div()
                                        .font_family("Consolas")
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(fmt_hours(*sec)),
                                ),
                        )
                        .when(*sec > 0, |d| {
                            d.child(ui::meter(
                                p,
                                (*sec as f32 / max_month as f32).clamp(0.02, 1.),
                                5.,
                            ))
                        }),
                );
            }
        }
        let echo_card = card_shell(p, "", "").child(echo_body).mt(px(15.));

        let year_head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(16.))
            .mt(px(28.))
            .mb(px(16.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.accent)
                            .child(ui::tracked("YOUR YEAR IN LISTENING")),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(20.))
                            .font_weight(FontWeight::SEMIBOLD)
                            .child("年度回顾"),
                    )
                    .child(
                        div()
                            .mt(px(4.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child("按最后播放时间归属年份；没有记录的月份显示为 —。"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(4.))
                    .children(years.iter().map(|y| {
                        let y = *y;
                        let on = y == want;
                        div()
                            .id(("echo-year", y as usize))
                            .flex()
                            .items_center()
                            .h(px(30.))
                            .px(px(11.))
                            .rounded(if p.sharp { px(0.) } else { px(6.) })
                            .border_1()
                            .border_color(if on { p.ink } else { p.line })
                            .text_size(px(11.5))
                            .text_color(if on { p.ink } else { p.muted })
                            .cursor_pointer()
                            .child(format!("{} 年", y))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.echo_year = y as u32;
                                cx.notify();
                            }))
                    })),
            );

        div()
            .flex()
            .flex_col()
            // 官方 console：`.page{padding:26px 26px 46px}`
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(kvs)
            .child(shows_card)
            .child(week_card)
            .child(year_head)
            .child(echo_cards)
            .child(echo_card)
    }

    // —— 收藏 ——

    pub(super) fn page_favorites(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.favorites_console(p, cx);
        }
        let favs: Vec<Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| self.library.favorites.contains(&e.id))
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
                    .child(ui::cover(ui::initial_of(&ep.show), 38., &ep.slug, 4.))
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
                                this.library.favorites.remove(&rm);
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

    pub(super) fn page_bookmarks(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let items = self.library.bookmarks.clone();
        let count = div()
            .text_size(px(11.))
            .text_color(p.muted)
            .child(format!("{} 条", items.len()));
        let head = if p.kind == Kind::Console {
            Self::con_head(
                p,
                "BOOKMARKS",
                "书签",
                "播放器里点 ☆ 收藏当前句，随时跳回。",
                count,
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
                .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
                .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
                .child(head)
                .child(empty);
        }
        let mut list = div()
            .flex()
            .flex_col()
            .mt(px(if p.kind == Kind::Console { 20. } else { 10. }))
            .when(p.kind == Kind::Console, |d| {
                d.border_1()
                    .border_color(p.line)
                    .rounded(p.r(10.))
                    .bg(p.panel)
            });
        for (n, b) in items.iter().enumerate() {
            let key = b.key.clone();
            let ep_id = b.ep.clone();
            let secs = b.t as f32;
            let del = b.id.clone();
            let sub = if b.zh.trim().is_empty() {
                format!("{} · {}", b.show, b.title)
            } else {
                format!("{} · {} · {}", b.show, b.title, b.zh)
            };
            list = list.child(
                div()
                    .id(format!("bm-{}", n))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .min_h(px(60.))
                    .py(px(8.))
                    .px(px(if p.kind == Kind::Console { 14. } else { 0. }))
                    .when(p.kind != Kind::Console, |d| {
                        d.border_b_1().border_color(p.line2)
                    })
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .child(
                        div()
                            .w(px(54.))
                            .flex_none()
                            .font_family("Consolas")
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(clock(secs as f32)),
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
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .child(format!("“{}”", short(&b.en, 72))),
                            )
                            .child(
                                div()
                                    .mt(px(3.))
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(sub),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("bm-del-{}", n))
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .cursor_pointer()
                            .hover(|s| s.text_color(p.ink))
                            .child("✕")
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.library.bookmarks.retain(|b| b.id != del);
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

    pub(super) fn page_notes(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.notes_console(p, cx);
        }
        let notes = self.library.notes.len();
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
                    ui::pill_button(p, "＋ 新建笔记", true)
                        .id("new-note")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let (title, show) = this
                                .current_episode()
                                .map(|e| (short(&e.title, 24), e.show.clone()))
                                .unwrap_or(("未命名笔记".into(), "未关联节目".into()));
                            this.library.notes.insert(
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
        if self.library.notes.is_empty() {
            list = list.child(empty_card(p, "还没有笔记：点右上「新建笔记」。"));
        }
        for note in &self.library.notes {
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

    pub(super) fn page_modes(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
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
        let current = self.prefs.mode;
        let head = ui::page_head(
            p,
            "LISTENING MODE",
            "收听模式",
            "一套预设的外观与时长；切回「默认」即恢复完整播放器。",
            ui::ghost_chip(p, "headphones", "4 种模式"),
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
                        this.prefs.mode = i;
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

    // —— 设置页在 `settings.rs` ——
}
