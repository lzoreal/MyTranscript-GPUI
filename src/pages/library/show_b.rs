//! 节目页下部：单集行、节目资料卡、节目级设置卡（对齐真壳 `renderPodcast`）。

use super::super::*;
use crate::app::{AppState, Page};
use crate::theme::Palette;
use crate::ui;
use gpui::{Context, Div, FontWeight, Hsla, div, px};

impl AppState {
    /// 列表点进来查看单集详情（不影响正在播放的队列位置）。
    pub(crate) fn open_episode_detail(&mut self, id: String, cx: &mut Context<Self>) {
        *self.ui.episode_preview_mut() = Some(id);
        *self.ui.ep_more_menu_mut() = None;
        *self.ui.sheet_mut() = None;
        *self.ui.page_mut() = Page::Episode;
        cx.notify();
    }

    /// console 卡片标题行：顶部细线 + mono 小标（真壳 `.section-title`）。
    pub(in crate::pages) fn show_card_title(
        &self,
        p: &Palette,
        title: &str,
        mid: Option<gpui::AnyElement>,
        right: Option<gpui::AnyElement>,
    ) -> Div {
        let left = if p.sharp {
            div()
                .font_family(MONO)
                .text_size(px(11.))
                .line_height(px(14.3))
                .text_color(p.muted)
                .child(ui::tracked(title))
        } else {
            div()
                .text_size(px(13.))
                .line_height(px(16.9))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(p.ink)
                .child(title.to_string())
        };
        let base = div()
            .flex()
            .items_center()
            .justify_between()
            .gap(px(12.))
            .w_full()
            .pt(px(9.))
            .pb(px(13.))
            .border_t_1()
            .border_color(p.line);
        match (mid, right) {
            (Some(m), Some(r)) => base.child(left.into_any_element()).child(m).child(r),
            (Some(m), None) => base.child(left.into_any_element()).child(m),
            (None, Some(r)) => base.child(left.into_any_element()).child(r),
            (None, None) => base.child(left),
        }
    }

    /// 单集行：44 封面 + 标题/副行 + ▶ / ＋ 两枚 32 透明小钮。
    pub(in crate::pages) fn show_episode_row(
        &mut self,
        p: &Palette,
        show_name: &str,
        ep: &crate::data::Episode,
        row_key: usize,
        last: bool,
        cx: &mut Context<Self>,
    ) -> gpui::Stateful<Div> {
        let ep_row = ep.clone();
        let ep_play = ep.clone();
        let ep_add = ep.clone();
        let key_wash = format!("show-ep-wash-{row_key}");
        let play_key = format!("show-ep-play-{row_key}");
        let add_key = format!("show-ep-add-{row_key}");
        let play_col = self
            .rt
            .motion()
            .hover_color(&play_key, p.muted, p.accent_ink);
        let add_col = self
            .rt
            .motion()
            .hover_color(&add_key, p.muted, p.accent_ink);
        let cover_r = if p.sharp { px(0.) } else { px(8.) };
        let art = ui::cover(
            self.rt.art(),
            ui::initial_of(show_name),
            44.,
            &ep.slug,
            if p.sharp { 0. } else { 8. },
        );
        let row_bg = div()
            .id(("show-ep-row", row_key))
            .relative()
            .w_full()
            .flex()
            .items_center()
            .gap(px(12.))
            .py(px(8.))
            .cursor_pointer()
            .child(
                self.rt
                    .motion()
                    .hover_wash(key_wash, Hsla::from(p.wash()), px(0.)),
            );
        let mut row = row_bg;
        if !last {
            row = row.border_b_1().border_color(p.line);
        }
        row.child(
            div()
                .flex_none()
                .w(px(44.))
                .h(px(44.))
                .overflow_hidden()
                .rounded(cover_r)
                .border_1()
                .border_color(if p.sharp { p.line } else { p.line2 })
                .child(art),
        )
        .child(
            div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .gap(px(3.))
                .child(
                    div()
                        .font_family("Segoe UI")
                        .text_size(px(13.))
                        .line_height(px(17.5))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(p.ink)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .text_ellipsis()
                        .child(ep.title.clone()),
                )
                .child(
                    div()
                        .font_family(MONO)
                        .text_size(px(10.5))
                        .line_height(px(14.))
                        .text_color(p.muted)
                        .whitespace_nowrap()
                        .overflow_hidden()
                        .child(format!(
                            "{} · {} · {}",
                            ep.show.to_uppercase(),
                            crate::app::episode_date(ep),
                            crate::app::show_time(ep.seconds)
                        )),
                ),
        )
        .child(
            div()
                .flex_none()
                .flex()
                .items_center()
                .child(
                    div()
                        .id(("show-ep-play-btn", row_key))
                        .relative()
                        .flex_none()
                        .size(px(32.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .text_size(px(11.))
                        .text_color(play_col)
                        .child("▶")
                        .child(self.rt.motion().hover_probe(&play_key, &play_key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            this.play_episode(ep_play.clone(), cx);
                        })),
                )
                .child(
                    div()
                        .id(("show-ep-add-btn", row_key))
                        .relative()
                        .flex_none()
                        .size(px(32.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .cursor_pointer()
                        .text_size(px(15.))
                        .font_family(MONO)
                        .text_color(add_col)
                        .child("＋")
                        .child(self.rt.motion().hover_probe(&add_key, &add_key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            cx.stop_propagation();
                            if !this.library.queue().iter().any(|q| q.id == ep_add.id) {
                                this.library.queue_mut().push(ep_add.clone());
                                this.save();
                            }
                            this.toast("已加入队列", cx);
                        })),
                ),
        )
        .on_click(cx.listener(move |this, _, _, cx| {
            this.open_episode_detail(ep_row.id.clone(), cx);
        }))
    }

    /// 右卡：节目资料（类型 / Feed / 文字稿 / 宿主）+ 复制 Feed。
    pub(in crate::pages) fn show_info_card(
        &mut self,
        p: &Palette,
        show: &crate::data::Show,
        builtin: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let kind = if builtin { "内置" } else { "站外" };
        let feed_kind = if builtin {
            "增强 RSS"
        } else if show.feed.trim().is_empty() {
            "—"
        } else {
            "站外 RSS"
        };
        let transcript = if builtin { "双语词级" } else { "无" };
        let host = if builtin {
            "本站 GitHub Pages".to_string()
        } else {
            let h = crate::app::show_host(&show.feed);
            if h.is_empty() { "—".to_string() } else { h }
        };
        let rows: [(&str, String); 4] = [
            ("类型", kind.to_string()),
            ("Feed", feed_kind.to_string()),
            ("文字稿", transcript.to_string()),
            ("宿主", host),
        ];
        let mut kv = div().flex().flex_col().w_full();
        for (k, v) in rows.into_iter() {
            let r = div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.))
                .py(px(9.))
                .border_b_1()
                .border_color(p.line);
            kv = kv.child(
                r.child(
                    div()
                        .text_size(px(12.5))
                        .line_height(px(19.375))
                        .text_color(p.muted)
                        .child(k),
                )
                .child(
                    div()
                        .text_size(px(12.5))
                        .line_height(px(19.375))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(p.ink)
                        .text_align(gpui::TextAlign::Right)
                        .child(v),
                ),
            );
        }
        let mut card = div()
            .w_full()
            .p(px(18.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .rounded(if p.sharp { px(0.) } else { px(12.) })
            .flex()
            .flex_col()
            .child(self.show_card_title(p, "节目资料", None, None))
            .child(kv);
        let feed_url = crate::app::show_absolute_feed(&show.feed);
        if !show.feed.trim().is_empty() {
            let key = "show-copy-feed";
            let col = self.rt.motion().hover_color(key, p.muted, p.ink);
            card = card.child(
                div().flex().pt(px(14.)).child(
                    div()
                        .id(key)
                        .relative()
                        .h(px(32.))
                        .px(px(12.))
                        .flex()
                        .items_center()
                        .gap(px(6.))
                        .border_1()
                        .border_color(p.line)
                        .rounded(p.r(8.))
                        .font_family(MONO)
                        .text_size(px(10.5))
                        .text_color(col)
                        .cursor_pointer()
                        .child("复制 FEED 地址")
                        .child(self.rt.motion().hover_probe(key, key))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            crate::app::copy_to_clipboard(&feed_url);
                            this.toast("已复制 Feed 地址", cx);
                            cx.notify();
                        })),
                ),
            );
        }
        card
    }
}
