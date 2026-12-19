//! 阅读页「按说话人浏览」：顶部一排说话人 chips（全部 / 名字 · 句数）。
//! 没有显式说话人元数据时标「推测」；点 chip 跳到这位说话人的下一句（按当前时间循环），
//! 并在 `reader_page` 只显示此人的句子、在 `reader_full` 把其余句子压暗。

use crate::app::{AppState, short};
use crate::theme::Palette;
use gpui::prelude::*;
use gpui::{Context, Div, div, px};

impl AppState {
    /// 当前句的说话人短名（只在多人稿里显示标签）。
    pub fn speaker_label_of(&self, id: Option<u16>) -> Option<String> {
        let id = id?;
        let d = self.rt.doc().as_ref()?;
        if d.speakers.len() < 2 {
            return None;
        }
        d.speakers
            .get(id as usize)
            .map(|s| short(&s.name, 8).to_string())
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
            .child(div().text_size(px(10.5)).text_color(p.dim).child(title))
            .child(self.spk_chip(p, "全部".to_string(), None, active.is_none(), cx));
        for sp in &speakers {
            let label = format!("{} · {}", short(&sp.name, 10), sp.count);
            row = row.child(self.spk_chip(p, label, Some(sp.id), active == Some(sp.id), cx));
        }
        Some(row)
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
                .text_size(px(10.5))
                .text_color(if active { p.accent } else { p.muted })
                .child(label)
                .on_click(cx.listener(move |this, _, _, cx| this.speaker_pick(id, cx))),
        )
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
