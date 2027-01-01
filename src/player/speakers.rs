//! 阅读页「按说话人浏览」：顶部一排说话人 chips（全部 / 名字 · 句数）+ 每位说话人的 ✎ 改名。
//! 没有显式说话人元数据时标「推测」；点 chip 跳到这位说话人的下一句（按当前时间循环），
//! 并在 `reader_page` 只显示此人的句子、在 `reader_full` 把其余句子压暗。
//! 自定义改名存在 `Saved.speaker_names`（`"<epId>:<speakerId>"` → 显示名），可清除恢复默认。

use crate::app::{AppState, short};
use crate::theme::Palette;
use crate::ui;
use gpui::prelude::*;
use gpui::{Context, Div, Window, div, px};
use mt_core::speaker::{SpeakerInfo, display_name, override_key};

impl AppState {
    fn spk_ep_id(&self) -> Option<String> {
        self.current_episode().map(|e| e.id.clone())
    }

    /// 说话人的显示名：自定义改名优先，否则用稿子里的原名。
    pub fn speaker_name(&self, sp: &SpeakerInfo) -> String {
        match self.spk_ep_id() {
            Some(ep) => display_name(self.library.speaker_names(), &ep, sp),
            None => sp.name.clone(),
        }
    }

    /// 当前句的说话人短名（只在多人稿里显示标签）。
    pub fn speaker_label_of(&self, id: Option<u16>) -> Option<String> {
        let id = id?;
        let d = self.rt.doc().as_ref()?;
        if d.speakers.len() < 2 {
            return None;
        }
        let sp = d.speakers.get(id as usize)?;
        Some(short(&self.speaker_name(sp), 8).to_string())
    }

    /// 顶部「按说话人浏览」chips 条；稿子没有说话人信息时返回 None。
    pub(crate) fn speaker_bar(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        let (speakers, inferred) = {
            let d = self.rt.doc().as_ref()?;
            (d.speakers.clone(), d.speaker_inferred)
        };
        if speakers.is_empty() {
            return None;
        }
        let cur = self.ui.speaker_filter();
        let active = cur.filter(|id| speakers.iter().any(|s| s.id == *id));
        let title = if inferred {
            "按说话人浏览（推测）"
        } else {
            "按说话人浏览"
        };
        let mut row = div()
            .w_full()
            .flex()
            .flex_wrap()
            .items_center()
            .gap(px(6.))
            .px(px(26.))
            .py(px(8.))
            .child(
                div()
                    .text_size(crate::ui::fs(10.5))
                    .text_color(p.dim)
                    .child(title),
            )
            .child(self.spk_chip(p, "全部".to_string(), None, active.is_none(), cx));
        for sp in &speakers {
            let name = self.speaker_name(sp);
            let label = format!("{} · {}", short(&name, 10), sp.count);
            row = row
                .child(self.spk_chip(p, label, Some(sp.id), active == Some(sp.id), cx))
                .child(self.spk_rename_btn(p, sp.id, cx));
        }

        let ep_now = self.spk_ep_id();
        let editing = match self.ui.spk_edit() {
            Some((ep, id)) if Some(ep) == ep_now.as_ref() => Some(*id),
            _ => None,
        };
        let mut col = div().w_full().flex().flex_col().child(row);
        if let Some(id) = editing {
            let skey = format!("spk-rename-tag-{id}");
            let cur_name = speakers
                .iter()
                .find(|s| s.id == id)
                .map(|s| short(&self.speaker_name(s), 12).to_string())
                .unwrap_or_else(|| format!("说话人 {}", id + 1));
            let editor = div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .px(px(26.))
                .pb(px(8.))
                .child(
                    div()
                        .text_size(crate::ui::fs(10.5))
                        .text_color(p.dim)
                        .child(format!("给「{cur_name}」改名（Enter 保存 · Esc 取消）")),
                )
                .child(self.input_row(
                    p,
                    crate::form::Field::SpeakerRename,
                    "显示名",
                    "例如：主持人 小明",
                    240.,
                    cx,
                ))
                .child(
                    ui::pill_button(self.rt.motion(), p, "保存", true)
                        .id(skey)
                        .on_click(cx.listener(|this, _, _, cx| this.speaker_rename_commit(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "清除", false)
                        .id("spk-rename-clear")
                        .on_click(cx.listener(|this, _, _, cx| this.speaker_rename_clear(cx))),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "取消", false)
                        .id("spk-rename-cancel")
                        .on_click(cx.listener(|this, _, _, cx| this.speaker_rename_cancel(cx))),
                );
            col = col.child(editor);
        }
        Some(col)
    }

    fn spk_chip(
        &self,
        p: &Palette,
        label: String,
        id: Option<u16>,
        active: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let key = id.map(|x| x as usize + 1).unwrap_or(0);
        let hkey = format!("spk-chip-{key}");
        let hkey2 = hkey.clone();
        div().child(
            div()
                .id(("spk-chip", key))
                .flex()
                .items_center()
                .px(px(9.))
                .py(px(3.))
                .rounded(p.r(99.))
                .border_1()
                .border_color(if active { p.accent } else { p.line })
                .cursor_pointer()
                .text_size(crate::ui::fs(10.5))
                .text_color(if active {
                    p.accent.into()
                } else {
                    self.rt.motion().hover_color(hkey.as_str(), p.muted, p.ink)
                })
                .child(self.rt.motion().hover_probe(hkey2.clone(), hkey2))
                .child(label)
                .on_click(cx.listener(move |this, _, _, cx| this.speaker_pick(id, cx))),
        )
    }

    fn spk_rename_btn(&self, p: &Palette, id: u16, cx: &mut Context<Self>) -> Div {
        let key = format!("spk-rename-{id}");
        let key2 = key.clone();
        div().child(
            div()
                .id(("spk-rename", id as usize))
                .flex()
                .items_center()
                .justify_center()
                .size(px(20.))
                .rounded(p.r(99.))
                .border_1()
                .border_color(p.line)
                .cursor_pointer()
                .text_size(crate::ui::fs(10.5))
                .text_color(
                    self.rt
                        .motion()
                        .hover_color(key.as_str(), p.muted, p.accent),
                )
                .child(self.rt.motion().hover_probe(key2.clone(), key2))
                .child("✎")
                .tooltip(ui::tip(&format!("给「说话人 {}」改名", id + 1)))
                .on_click(cx.listener(move |this, _, window, cx| {
                    this.speaker_begin_rename(id, window, cx)
                })),
        )
    }

    /// 点 ✎：打开改名输入行，草稿预填当前显示名并聚焦输入框。
    pub(crate) fn speaker_begin_rename(
        &mut self,
        id: u16,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(ep) = self.spk_ep_id() else {
            return;
        };
        let Some(sp) = self
            .rt
            .doc()
            .as_ref()
            .and_then(|d| d.speakers.iter().find(|s| s.id == id).cloned())
        else {
            return;
        };
        let draft = self
            .library
            .speaker_names()
            .get(&override_key(&ep, id))
            .cloned()
            .unwrap_or(sp.name);
        *self.ui.spk_edit_mut() = Some((ep, id));
        *self.ui.spk_draft_mut() = draft.chars().take(24).collect();
        *self.ui.field_focus_mut() = Some(crate::form::Field::SpeakerRename);
        let handle = self.ui.field_handle().clone();
        window.focus(&handle, cx);
        cx.notify();
    }

    /// 「保存」：写入自定义名；留空或与原名相同即删除覆盖（恢复默认名）。
    pub(crate) fn speaker_rename_commit(&mut self, cx: &mut Context<Self>) {
        let Some((ep, id)) = self.ui.spk_edit().clone() else {
            return;
        };
        let base = self
            .rt
            .doc()
            .as_ref()
            .and_then(|d| {
                d.speakers
                    .iter()
                    .find(|s| s.id == id)
                    .map(|s| s.name.clone())
            })
            .unwrap_or_default();
        let draft: String = self.ui.spk_draft().trim().chars().take(24).collect();
        let key = override_key(&ep, id);
        let restored = draft.is_empty() || draft == base;
        if restored {
            self.library.speaker_names_mut().remove(&key);
        } else {
            self.library.speaker_names_mut().insert(key, draft.clone());
        }
        self.save();
        *self.ui.spk_edit_mut() = None;
        self.ui.spk_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        if restored {
            self.toast("已恢复默认名", cx);
        } else {
            self.toast(format!("已改名为「{draft}」"), cx);
        }
        cx.notify();
    }

    /// 「清除」：清空草稿并立刻恢复默认名。
    pub(crate) fn speaker_rename_clear(&mut self, cx: &mut Context<Self>) {
        if self.ui.spk_edit().is_none() {
            return;
        }
        self.ui.spk_draft_mut().clear();
        self.speaker_rename_commit(cx);
    }

    /// 「取消」：关掉输入行，不改名。
    pub(crate) fn speaker_rename_cancel(&mut self, cx: &mut Context<Self>) {
        *self.ui.spk_edit_mut() = None;
        self.ui.spk_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        cx.notify();
    }

    /// 点说话人 chip：`None` 清除筛选；`Some(id)` 选中并跳到此人下一句（循环）。
    pub(crate) fn speaker_pick(&mut self, id: Option<u16>, cx: &mut Context<Self>) {
        *self.ui.speaker_filter_mut() = id;
        let Some(id) = id else {
            cx.notify();
            return;
        };
        let now = self.library.elapsed() as f64;
        let next_t = {
            let cues = self.cues_ref();
            cues.iter()
                .find(|c| c.speaker == Some(id) && c.t > now + 0.25)
                .or_else(|| cues.iter().find(|c| c.speaker == Some(id)))
                .map(|c| c.t)
        };
        if let Some(t) = next_t {
            self.ask_jump(t, cx);
        } else {
            cx.notify();
        }
    }
}
