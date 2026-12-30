//! 收件箱 / 收藏 / 书签 / 笔记 / 模式 / 统计 六个次级页面。

use super::super::*;
use crate::app::{AppState, NoteItem, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, IntoElement, div, px};

impl AppState {
    pub(in crate::pages) fn inbox_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let items = self.inbox_items();
        let hint = if items.is_empty() {
            String::new()
        } else {
            format!("{} 集待处理", items.len())
        };
        let clear_btn: gpui::AnyElement = if items.is_empty() {
            div().into_any_element()
        } else {
            ui::pill_button(self.rt.motion(), p, "清空", false)
                .id("inbox-clear")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.request_confirm(crate::state::ui::ConfirmAction::ClearInbox, cx);
                }))
                .into_any_element()
        };
        let head = ui::page_head(p, "INBOX", "收件箱", &hint, clear_btn);
        // 海报墙空态本身就是唯一面板，不再套外层卡片（避免双框）；
        // 有数据时卡片与全站共用 surface / surface_line 令牌。
        let empty_panel = items.is_empty() && (p.pack.poster() || p.pack.island());
        let mut card = div().flex().flex_col();
        // AES-01：海报墙「去容器」——收件箱外层卡不留底/描边/圆角，行直接落在暗房底上。
        if !empty_panel && !p.pack.poster() {
            card = card
                .border_1()
                .border_color(p.surface_line())
                .rounded(p.card_r())
                .bg(p.surface());
        }
        if items.is_empty() {
            let empty = Self::con_empty(
                p,
                "收件箱是空的。",
                Some(
                    ui::pill_button(self.rt.motion(), p, "去设置", false)
                        .id("inbox-go-set")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.go(Page::Settings, cx);
                        }))
                        .into_any_element(),
                ),
                if p.pack.poster() { 210. } else { 240. },
                if p.pack.poster() { 14. } else { 20. },
            );
            card = if p.pack.poster() {
                card.child(div().my(px(14.)).child(empty))
            } else {
                card.child(empty)
            };
        } else {
            let eps = self.library.episodes().to_vec();
            for (i, item) in items.iter().enumerate() {
                let key = item.key.clone();
                let ep = eps
                    .iter()
                    .find(|e| e.id == item.ep && e.slug == item.show_key)
                    .cloned();
                let show_name = ep
                    .as_ref()
                    .map(|e| e.show.clone())
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| item.show.clone());
                let show_name = if show_name.trim().is_empty() {
                    "未知节目".to_string()
                } else {
                    show_name
                };
                let date_txt = ep
                    .as_ref()
                    .map(|e| e.date.clone())
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| item.date.clone());
                let ep_line = if date_txt.is_empty() {
                    show_name
                } else {
                    format!("{} · {}", show_name, date_txt)
                };
                let title = if item.title.is_empty() {
                    ep.as_ref().map(|e| e.title.clone()).unwrap_or_default()
                } else {
                    item.title.clone()
                };
                let title_missing = title.trim().is_empty();
                let title_txt = if title_missing {
                    "（无标题单集）".to_string()
                } else {
                    short(&title, 56)
                };
                let art_show = item.show.clone();
                let art_slug = item.show_key.clone();
                // 行点击：播放这一集（真壳 playEpisode）
                let play_ep = ep.clone();
                let mut row = div()
                    .id(format!("inbox-row-{}", i))
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .px(px(12.))
                    .py(px(10.))
                    .when(i > 0, |d| d.border_t_1().border_color(p.line2))
                    .when(play_ep.is_some(), |d| d.cursor_pointer())
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&art_show),
                        40.,
                        &art_slug,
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
                                    .text_color(if title_missing { p.dim } else { p.ink })
                                    .overflow_hidden()
                                    .child(title_txt),
                            )
                            .child(
                                div()
                                    .mt(px(2.))
                                    .text_size(crate::ui::fs(9.5))
                                    .text_color(p.muted)
                                    .child(ep_line),
                            ),
                    );
                if let Some(pe) = play_ep.clone() {
                    row = row.on_click(cx.listener(move |this, _, _, cx| {
                        this.play_episode(pe.clone(), cx);
                    }));
                }
                // ＋ 加入队列
                let q_ep = ep.clone();
                let in_queue = ep
                    .as_ref()
                    .map(|e| self.library.queue().iter().any(|x| x.id == e.id))
                    .unwrap_or(false);
                let mini = |id: String, ch: &'static str, ink: gpui::Rgba, label: &'static str| {
                    div()
                        .id(id)
                        .size(px(32.))
                        .rounded_full()
                        .border_1()
                        .border_color(p.line)
                        .flex()
                        .items_center()
                        .justify_center()
                        .tooltip(ui::tip(label))
                        .child(icons::icon(ch, 12., ink))
                };
                let mut q_btn = mini(
                    format!("inbox-q-{}", i),
                    if in_queue { "check" } else { "plus" },
                    if in_queue { p.accent_ink } else { p.soft },
                    if in_queue {
                        "已在播放队列"
                    } else {
                        "加入播放队列"
                    },
                );
                if q_ep.is_some() {
                    q_btn = q_btn
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if let Some(e) = &q_ep
                                && !this.library.queue().iter().any(|x| x.id == e.id)
                            {
                                this.library.queue_mut().push(e.clone());
                                this.save();
                                this.toast("已加入播放队列。", cx);
                            }
                            cx.notify();
                        }));
                } else {
                    q_btn = q_btn.opacity(0.35);
                }
                row = row.child(q_btn);
                // ☆/★ 收藏
                let fav_id = ep.as_ref().map(|e| e.id.clone());
                let fav_on = fav_id
                    .as_ref()
                    .map(|id| self.library.favorites().contains(id))
                    .unwrap_or(false);
                let mut star_btn = mini(
                    format!("inbox-star-{}", i),
                    "star",
                    if fav_on { p.accent_ink } else { p.soft },
                    if fav_on {
                        "取消收藏"
                    } else {
                        "收藏这一集"
                    },
                );
                if fav_id.is_some() {
                    star_btn =
                        star_btn
                            .cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if let Some(id) = &fav_id {
                                    this.toggle_fav(id);
                                    this.save();
                                    cx.notify();
                                }
                            }));
                } else {
                    star_btn = star_btn.opacity(0.35);
                }
                row = row.child(star_btn);
                // ✓ 标记已听并移出收件箱
                let done_ep = ep.clone();
                let done_key = key.clone();
                row = row.child(
                    mini(
                        format!("inbox-done-{}", i),
                        "check",
                        p.soft,
                        "标记已听并移出收件箱",
                    )
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(e) = &done_ep
                            && !this.is_played(e)
                        {
                            this.toggle_played_id(&e.id);
                        }
                        this.inbox_remove(&done_key);
                        this.save();
                        cx.notify();
                    })),
                );
                // ✕ 忽略
                let del_key = key.clone();
                row = row.child(
                    mini(format!("inbox-del-{}", i), "x", p.soft, "忽略并移出收件箱")
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.inbox_remove(&del_key);
                            this.save();
                            cx.notify();
                        })),
                );
                card = card.child(row);
            }
        }
        div()
            .flex()
            .flex_col()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(card)
    }

    pub(in crate::pages) fn favorites_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let head = ui::page_head(p, "FAVORITES", "收藏", "", div());
        let mut favs: Vec<Episode> = self
            .library
            .episodes()
            .iter()
            .filter(|e| self.library.favorites().contains(&e.id))
            .cloned()
            .collect();
        let has_any_fav = !favs.is_empty();
        let q = self.ui.fav_q().trim().to_lowercase();
        if !q.is_empty() {
            favs.retain(|e| {
                e.title.to_lowercase().contains(&q) || e.show.to_lowercase().contains(&q)
            });
        }
        match self.ui.fav_sort() {
            1 => favs.sort_by(|a, b| {
                a.show
                    .to_lowercase()
                    .cmp(&b.show.to_lowercase())
                    .then_with(|| a.title.to_lowercase().cmp(&b.title.to_lowercase()))
            }),
            2 => favs.sort_by_key(|a| std::cmp::Reverse(a.seconds)),
            _ => {}
        }
        let toolbar = if has_any_fav {
            let mut sorts = div().flex().items_center().gap(px(6.)).flex_none();
            for (v, label) in [(0u8, "默认"), (1, "按节目"), (2, "按时长")] {
                let on = self.ui.fav_sort() == v;
                sorts = sorts.child(
                    ui::chip(self.rt.motion(), p, label, on)
                        .id(("fav-sort", v as usize))
                        .when(p.pack.island(), |d| {
                            d.h(px(32.))
                                .px(px(13.))
                                .text_size(crate::ui::fs(12.))
                                .font_weight(FontWeight::MEDIUM)
                        })
                        .when(!p.pack.island(), |d| d.h(px(30.)))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.ui.fav_sort_mut() = v;
                            cx.notify();
                        })),
                );
            }
            Some(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .mb(px(12.))
                    .child(
                        self.filter_bar(p, crate::form::Field::FavQ, cx)
                            .flex_1()
                            .mb(px(0.)),
                    )
                    .child(sorts),
            )
        } else {
            None
        };
        let body = if !has_any_fav {
            Self::con_empty(
                p,
                "还没有收藏的单集。",
                Some(
                    ui::pill_button(self.rt.motion(), p, "去播客库", false)
                        .id("fav-go-lib")
                        .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx)))
                        .into_any_element(),
                ),
                240.,
                20.,
            )
        } else if favs.is_empty() {
            Self::con_empty(
                p,
                "没有匹配的收藏单集。",
                Some(
                    ui::pill_button(self.rt.motion(), p, "清除搜索", false)
                        .id("fav-clear-q")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.fav_q_mut().clear();
                            *this.ui.field_focus_mut() = None;
                            cx.notify();
                        }))
                        .into_any_element(),
                ),
                200.,
                20.,
            )
        } else {
            let mut list = div().flex().flex_col();
            let mut list = if p.pack.island() {
                // Island：真壳 `.card.card-pad`（p18 + 22/26 圆角 + 主题玻璃底）直接包住行。
                card_shell(p, "", "").child(list)
            } else {
                // AES-01：海报墙「去容器」——收藏列表行直接落在暗房底上。
                if !p.pack.poster() {
                    list = list
                        .border_1()
                        .border_color(p.surface_line())
                        .rounded(p.card_r())
                        .bg(p.surface());
                }
                list
            };
            for (i, ep) in favs.iter().enumerate() {
                let _ = i;
                list = list.child(self.episode_row_fav(p, ep, cx));
            }
            list
        };
        // 收藏句子：真壳「收藏」页下半段列的是书签句（带节目与时间）
        let mut cues = div().flex().flex_col().mt(px(22.));
        if !self.library.cue_favs().is_empty() {
            cues = cues.child(
                div()
                    .mb(px(8.))
                    .text_size(crate::ui::fs(9.5))
                    .text_color(p.muted)
                    .child(ui::tracked("收藏的句子")),
            );
            let mut list = div().flex().flex_col();
            // AES-01：海报墙「去容器」——收藏句子行直接落在暗房底上。
            if !p.pack.poster() {
                list = list
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.r(10.))
                    .bg(p.surface());
            }
            for (i, fav) in self.library.cue_favs().clone().iter().enumerate() {
                let idx = i;
                let show = fav.show.clone();
                let title = fav.ep.clone();
                let text = fav.text.clone();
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
                                        .text_size(crate::ui::fs(12.5))
                                        .text_color(p.ink)
                                        .child(short(&text, 64)),
                                )
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(9.5))
                                        .text_color(p.muted)
                                        .child(format!("{} · {}", show, short(&title, 30))),
                                ),
                        )
                        .child(
                            div()
                                .id(format!("cue-unfav-{}", i))
                                .text_size(crate::ui::fs(10.5))
                                .text_color(p.muted)
                                .cursor_pointer()
                                .child("移除")
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if idx < this.library.cue_favs().len() {
                                        this.library.cue_favs_mut().remove(idx);
                                        this.save();
                                        cx.notify();
                                    }
                                })),
                        ),
                );
            }
            cues = cues.child(list);
        }

        let mut root = div()
            .flex()
            .flex_col()
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head);
        if let Some(t) = toolbar {
            root = root.child(t);
        }
        root.child(body).child(cues)
    }

    pub(in crate::pages) fn notes_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let _active = self.ui.note_field();
        let _title = self.ui.note_title().clone();
        let _body = self.ui.note_body().clone();
        let head = ui::page_head(p, "NOTES", "笔记", "", div());

        let label = |t: &str| {
            div()
                .text_size(crate::ui::fs(11.))
                .text_color(p.muted)
                .child(t.to_string())
        };

        // 共享一个 FocusHandle，靠 note_field 决定往哪个字段里写字
        let _typing = |this: &mut Self, ev: &gpui::KeyDownEvent, cx: &mut gpui::Context<Self>| {
            if ev.keystroke.key == "backspace" {
                if this.ui.note_field() == 1 {
                    this.ui.note_title_mut().pop();
                } else if this.ui.note_field() == 2 {
                    this.ui.note_body_mut().pop();
                }
                cx.notify();
                return;
            }
            // 内容框支持回车换行（最近笔记正文按原样多行展示）
            if ev.keystroke.key == "enter" && this.ui.note_field() == 2 {
                this.ui.note_body_mut().push('\n');
                cx.notify();
                return;
            }
            if let Some(ch) = &ev.keystroke.key_char
                && ch.chars().all(|c| !c.is_control())
            {
                if this.ui.note_field() == 1 {
                    this.ui.note_title_mut().push_str(ch);
                } else if this.ui.note_field() == 2 {
                    this.ui.note_body_mut().push_str(ch);
                }
                cx.notify();
            }
        };

        let note_w = if p.pack.island() {
            (self.ui.page_w() * 0.516 - 36.).max(200.)
        } else {
            513.
        };
        let title_field = self.input_row_note(p, crate::form::Field::NoteTitle, "标题", note_w, cx);
        let body_field = self.input_row_note(p, crate::form::Field::NoteBody, "内容", note_w, cx);

        let form = div()
            .flex()
            .flex_col()
            .gap(px(10.))
            // AES-01：海报墙「去容器」——快速记录表单不留外层卡，输入框自己就是控件。
            .when(!p.pack.poster(), |d| {
                d.p(px(18.))
                    .border_1()
                    .border_color(p.surface_line())
                    .rounded(p.card_r())
                    .bg(p.surface())
            })
            // 浮岛主题走真壳 `.card` 玻璃渐变，而不是普通白底卡片。
            .when(p.pack == crate::theme::Pack::Glass2, |d| {
                d.rounded(px(22.))
                    .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                    .bg(gpui::linear_gradient(
                        160.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff8f(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff42(), 1.),
                    ))
            })
            .when(p.pack == crate::theme::Pack::LiquidGlass, |d| {
                d.rounded(px(26.))
                    .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                    .bg(gpui::linear_gradient(
                        155.,
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_ffffff1a(), 0.),
                        gpui::linear_color_stop(crate::theme::tokens::fixed_rgba_0a122038(), 1.),
                    ))
            })
            .child(sub_title(p, "快速记录", ""))
            .child(title_field)
            .child(
                div()
                    .w_full()
                    .flex()
                    .flex_col()
                    .gap(px(5.))
                    .child(label("关联节目"))
                    .child(
                        div()
                            .id("note-show")
                            .flex()
                            .items_center()
                            .justify_between()
                            .h(px(38.))
                            .px(px(11.))
                            .border_1()
                            .border_color(p.line)
                            .rounded(if p.pack.island() {
                                px(12.)
                            } else if p.pack.poster() {
                                p.r(8.)
                            } else {
                                p.r(9.)
                            })
                            .bg(if p.pack.island() || p.pack.poster() {
                                p.panel
                            } else {
                                p.bg
                            })
                            .cursor_pointer()
                            .child(
                                div()
                                    .text_size(crate::ui::fs(12.5))
                                    .text_color(p.ink)
                                    .child(if self.ui.note_show().is_empty() {
                                        "不关联节目".to_string()
                                    } else {
                                        short(self.ui.note_show(), 34)
                                    }),
                            )
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.note_show_open_mut() = !this.ui.note_show_open();
                                cx.notify();
                            })),
                    )
                    .when(self.ui.note_show_open(), |d| {
                        // 真壳 `#noteShow` 是原生 select；此处在原位展开等价列表（不关联 + 已订阅）
                        let mut opts: Vec<(String, String)> =
                            vec![(String::new(), "不关联节目".to_string())];
                        for slug in self.library.subscribed().iter() {
                            if let Some(sh) = self
                                .library
                                .catalog()
                                .shows
                                .iter()
                                .find(|s| &s.slug == slug)
                            {
                                opts.push((sh.name.clone(), sh.name.clone()));
                            }
                        }
                        let mut list = div()
                            .w_full()
                            .mt(px(4.))
                            .rounded(if p.pack.poster() { p.r(8.) } else { p.r(6.) })
                            .border_1()
                            .border_color(if p.pack.poster() {
                                p.surface_line()
                            } else {
                                p.line
                            })
                            .bg(if p.pack.poster() {
                                p.overlay_bg()
                            } else {
                                p.bg
                            })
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
                                    .text_size(crate::ui::fs(11.5))
                                    .text_color(if self.ui.note_show() == &val {
                                        p.accent_ink
                                    } else {
                                        p.soft
                                    })
                                    .relative()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        format!("note-show-{val}"),
                                        gpui::Hsla::from(p.wash()),
                                        px(4.),
                                    ))
                                    .child(label)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        *this.ui.note_show_mut() = val2.clone();
                                        *this.ui.note_show_open_mut() = false;
                                        cx.notify();
                                    })),
                            );
                        }
                        d.child(list)
                    }),
            )
            .child(body_field)
            .child(
                div().flex().justify_end().child(
                    ui::pill_button(self.rt.motion(), p, "保存笔记", true)
                        .id("note-save")
                        .on_click(cx.listener(|this, _, _, cx| {
                            if this.ui.note_title().trim().is_empty()
                                && this.ui.note_body().trim().is_empty()
                            {
                                this.toast("先写点内容再保存", cx);
                                return;
                            }
                            let t = if this.ui.note_title().trim().is_empty() {
                                "未命名笔记".to_string()
                            } else {
                                this.ui.note_title().trim().to_string()
                            };
                            this.library.notes_mut().insert(
                                0,
                                NoteItem {
                                    title: t,
                                    body: this.ui.note_body().trim().to_string(),
                                    show: this.ui.note_show().clone(),
                                    at: "刚刚".into(),
                                },
                            );
                            this.ui.note_title_mut().clear();
                            this.ui.note_body_mut().clear();
                            *this.ui.note_field_mut() = 0;
                            this.save();
                            this.toast("已保存笔记", cx);
                            cx.notify();
                        })),
                ),
            );

        let notes_empty = self.library.notes().is_empty();
        let mut recent = div().flex().flex_col();
        // AES-01：海报墙「去容器」——最近笔记不留外层卡，行直接落在暗房底上。
        // 真壳 `html[data-theme] .card:has(.empty-line){background:transparent;padding:0}`：
        // Island（Glass2 / LG）空态时外层 card 整体透明去内距，标题直接落在页面底上，下方 `.empty-line` 独占虚线框。
        let wrap_card = if notes_empty {
            !p.pack.island() && !p.pack.poster()
        } else {
            !p.pack.poster()
        };
        if wrap_card {
            recent = recent
                .p(px(18.))
                .border_1()
                .border_color(p.surface_line())
                .rounded(p.card_r())
                .bg(p.surface())
                .when(p.pack == crate::theme::Pack::Glass2, |d| {
                    d.rounded(px(22.))
                        .border_color(crate::theme::tokens::fixed_rgba_ffffffb8())
                        .bg(gpui::linear_gradient(
                            160.,
                            gpui::linear_color_stop(
                                crate::theme::tokens::fixed_rgba_ffffff8f(),
                                0.,
                            ),
                            gpui::linear_color_stop(
                                crate::theme::tokens::fixed_rgba_ffffff42(),
                                1.,
                            ),
                        ))
                })
                .when(p.pack == crate::theme::Pack::LiquidGlass, |d| {
                    d.rounded(px(26.))
                        .border_color(crate::theme::tokens::fixed_rgba_ffffff24())
                        .bg(gpui::linear_gradient(
                            155.,
                            gpui::linear_color_stop(
                                crate::theme::tokens::fixed_rgba_ffffff1a(),
                                0.,
                            ),
                            gpui::linear_color_stop(
                                crate::theme::tokens::fixed_rgba_0a122038(),
                                1.,
                            ),
                        ))
                });
        }
        recent = recent.child(sub_title(
            p,
            "最近笔记",
            &format!("{} 条", self.library.notes().len()),
        ));
        if notes_empty {
            recent = if p.pack.island() {
                recent.child(div().mt(px(14.)).mb(px(14.)).child(Self::con_empty(
                    p,
                    "还没有笔记。",
                    None,
                    260.,
                    0.,
                )))
            } else {
                recent.child(Self::con_empty(
                    p,
                    "还没有笔记。",
                    Some(
                        ui::pill_button(self.rt.motion(), p, "开始写笔记", false)
                            .id("note-empty-start")
                            .on_click(cx.listener(|this, _, window, cx| {
                                *this.ui.note_field_mut() = 1;
                                *this.ui.field_focus_mut() = Some(crate::form::Field::NoteTitle);
                                let handle = this.ui.field_handle().clone();
                                window.focus(&handle, cx);
                                cx.notify();
                            }))
                            .into_any_element(),
                    ),
                    210.,
                    0.,
                ))
            };
        } else {
            let notes_snapshot = self.library.notes().clone();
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
                        .border_color(crate::theme::tokens::white_04())
                        .relative()
                        .cursor_pointer()
                        .child(self.rt.motion().hover_wash(
                            format!("note-load-{i}"),
                            gpui::Hsla::from(p.wash()),
                            px(4.),
                        ))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            *this.ui.note_title_mut() = load.title.clone();
                            *this.ui.note_body_mut() = load.body.clone();
                            *this.ui.note_show_mut() = load.show.clone();
                            this.toast("已带入编辑框", cx);
                        }))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .gap(px(5.))
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(13.))
                                        .text_color(p.ink)
                                        .child(n.title.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(11.))
                                        .text_color(p.muted)
                                        .child(format!(
                                            "{} · {}",
                                            if n.show.is_empty() {
                                                "不关联节目"
                                            } else {
                                                n.show.as_str()
                                            },
                                            at
                                        )),
                                ),
                        )
                        .child(
                            div()
                                .id(("note-x", i))
                                .size(px(28.))
                                .flex()
                                .items_center()
                                .justify_center()
                                .rounded_full()
                                .relative()
                                .cursor_pointer()
                                .child(self.rt.motion().hover_wash(
                                    format!("note-x-{i}"),
                                    gpui::Hsla::from(p.wash()),
                                    px(999.),
                                ))
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(11.))
                                        .text_color(p.dim)
                                        .child("✕"),
                                )
                                .tooltip(ui::tip("删除这条笔记"))
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    if i < this.library.notes().len() {
                                        this.library.notes_mut().remove(i);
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
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(
                div()
                    .flex()
                    .items_start()
                    .gap(px(if p.pack.island() { 17. } else { 16. }))
                    .child(
                        div()
                            .when(p.pack.island(), |d| d.w(gpui::relative(0.516)))
                            .when(!p.pack.island(), |d| d.w(px(551.)))
                            .flex_none()
                            .child(form),
                    )
                    .child(div().flex_1().min_w(px(0.)).child(recent)),
            )
    }
}
