//! 浮层骨架：430 宽面板、头部（标题 / AI 状态 / 关闭）、六个 tab、「现在」标签。

use super::*;

impl AppState {
    pub fn study_sheet_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        if !self.ui.study().open {
            return div().into_any_element();
        }
        let sheet = self.study_sheet(p, cx);
        div()
            .absolute()
            .right(px(26.))
            .top(px(58.))
            .bottom(px(109.))
            .w(px(W))
            .child(sheet)
            // 面板自己吃掉鼠标按下：不然点在按钮之间的空白处会穿透到下面的
            // 阅读页，正文的「点句跳转」会顺手把播放位置改掉（练习做到一半，
            // 当前句就跑了）。
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .into_any_element()
    }

    fn study_sheet(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let view = self.ui.study().view;
        let body = match view {
            StudyView::Vocab => self.study_vocab_view(p, cx),
            StudyView::Review => self.study_review_view(p, cx),
            StudyView::Card => self.study_card_view(p, cx),
            StudyView::Practice => self.study_practice_view(p, cx),
            StudyView::Ask => self.study_ask_view(p, cx),
            StudyView::Episode => self.study_episode_view(p, cx),
        };
        div()
            .flex()
            .flex_col()
            .size_full()
            .rounded(p.r(8.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel.opacity(0.97))
            .overflow_hidden()
            .shadow(vec![BoxShadow {
                color: Hsla::from(crate::theme::tokens::black_90()),
                blur_radius: px(70.),
                spread_radius: px(-34.),
                offset: point(px(0.), px(30.)),
                inset: false,
            }])
            .child(self.study_head(p, cx))
            .child(self.study_tabs(p, cx))
            .child(body)
    }

    /// header：`AI 学英语` 小标题 + 当前句预览 + 关闭。
    fn study_head(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let now = self.study_now_label();
        div()
            .flex()
            .items_center()
            .gap(px(8.))
            .px(px(14.))
            .py(px(11.))
            .border_b_1()
            .border_color(p.line)
            .child(
                div()
                    .flex_shrink_0()
                    .font_family(MONO)
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .text_color(p.muted)
                    .child("AI 学英语"),
            )
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(15.4))
                    .font_weight(FontWeight::SEMIBOLD)
                    .text_color(p.accent2)
                    .overflow_hidden()
                    .child(now),
            )
            .child(
                div()
                    .id("study-x")
                    .relative()
                    .size(px(24.))
                    .rounded(p.r(10.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(
                        self.rt
                            .motion()
                            .hover_wash("study-x", Hsla::from(p.wash()), p.r(10.)),
                    )
                    .child(icons::icon(
                        "x",
                        12.,
                        gpui::Rgba::from(self.rt.motion().hover_color("study-x", p.muted, p.ink)),
                    ))
                    .on_click(cx.listener(|this, _, _, cx| this.study_close(cx))),
            )
    }

    /// 六个 tab（真壳 `.study-tabs`）：`flex:1 1 58px`，选中底色 accent 16%。
    fn study_tabs(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let cur = self.ui.study().view;
        let mut row = div()
            .flex()
            .flex_wrap()
            .gap(px(2.))
            .px(px(10.))
            .py(px(7.))
            .border_b_1()
            .border_color(p.line2);
        for v in StudyView::ALL {
            let on = v == cur;
            row = row.child(
                div()
                    .id(format!("study-tab-{}", v.key()))
                    .flex_1()
                    .min_w(px(58.))
                    .h(px(30.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .rounded(p.r(10.))
                    .text_size(crate::ui::fs(11.))
                    .cursor_pointer()
                    .when(on, |d| d.bg(p.accent.opacity(0.16)))
                    .text_color(if on { p.bright } else { p.muted })
                    .child(v.label())
                    .on_click(cx.listener(move |this, _, _, cx| this.study_set_view(v, cx))),
            );
        }
        row
    }

    /// header 里的「当前句」预览：`12:34 · 前 34 字…`（真壳 `studyRenderNow`）。
    fn study_now_label(&self) -> String {
        let Some(cue) = self.study_current_cue() else {
            return "—".to_string();
        };
        let text = cue.en.split_whitespace().collect::<Vec<_>>().join(" ");
        let cut = if text.chars().count() > 34 {
            // 按词边界截断，别留半截词
            let head: String = text.chars().take(34).collect();
            let head = match head.rfind(' ') {
                Some(i) if i > 0 => head[..i].to_string(),
                _ => head,
            };
            format!(
                "{}…",
                head.trim_end_matches([',', '.', ';', ':', '!', '?', '\'', '’', '"', '-'])
            )
        } else {
            text
        };
        format!("{} · {}", crate::data::clock(cue.t as f32), cut)
    }
}
