//! 播放器覆盖层、底部浮层、单集页。
use crate::app::{AppState, Sheet, short};
use crate::icons;
use crate::player::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Context, Div, div, px};
impl AppState {
    pub(crate) fn sheet_arm_type(
        &mut self,
        body: Div,
        _p: &Palette,
        _cx: &mut Context<Self>,
    ) -> Div {
        body
    }
    pub(crate) fn sheet_arm_builtin(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        // 官方 `.sheet` 里的内置源清单：每行封面 + 名称 + 集数，右侧「导入 / 已订阅」，
        // 点一下真的并入/移出订阅（与库页同一份 subscribed 集合）。
        let shows = &self.library.catalog().shows;
        let subs = self.library.subscribed().clone();
        // 真壳：全部订阅后浮层只剩一句「所有内置源都已订阅。」+ 关闭
        let all_on = !shows.is_empty() && shows.iter().all(|x| subs.contains(&x.slug));
        let mut list = div()
            .flex()
            .flex_col()
            .id("bi-list")
            .max_h(px(420.))
            .overflow_y_scroll()
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .pb(px(6.))
                    .child("内置目录 14 档：勾选后并入「我的播客」，与 OPML 导入同一套订阅表。"),
            );
        for show in shows.iter() {
            let slug = show.slug.clone();
            let feed = show.feed.clone();
            let on = subs.contains(&slug);
            list = list.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .py(px(7.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(
                        self.rt.art(),
                        ui::initial_of(&show.name),
                        34.,
                        &show.slug,
                        0.,
                    ))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .child(
                                div()
                                    .text_size(px(12.5))
                                    .text_color(p.ink)
                                    .overflow_hidden()
                                    .child(short(&show.name, 34)),
                            )
                            .child(
                                div()
                                    .font_family("Consolas")
                                    .text_size(px(9.5))
                                    .text_color(p.dim)
                                    .child(format!(
                                        "{} 集 · {}",
                                        show.episodes,
                                        show.categories.first().cloned().unwrap_or_default()
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .id(format!("bi-{}", slug))
                            .h(px(26.))
                            .px(px(12.))
                            .rounded(px(999.))
                            .border_1()
                            .border_color(if on { p.line } else { p.accent })
                            .bg(if on { p.panel } else { p.accent })
                            .flex()
                            .items_center()
                            .text_size(px(11.))
                            .text_color(if on { p.muted } else { p.on_accent })
                            .cursor_pointer()
                            .child(if on { "已订阅" } else { "导入" })
                            .on_click(cx.listener(move |this, _, _, cx| {
                                if this.library.subscribed().contains(&slug) {
                                    this.library.subscribed_mut().remove(&slug);
                                    this.toast(format!("已移出订阅：{}", short(&slug, 24)), cx);
                                } else {
                                    this.library.subscribed_mut().insert(slug.clone());
                                    let _ = feed;
                                    this.toast(format!("已订阅：{}", short(&slug, 24)), cx);
                                }
                                this.save();
                                cx.notify();
                            })),
                    ),
            );
        }
        let all = self.library.catalog().shows.len() as i32;
        let footer = div()
            .flex()
            .items_center()
            .justify_between()
            .pt(px(10.))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("导入是本地动作，不重新下载音频。"),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "全部导入", true)
                    .id("bi-all")
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.library.subscribed_mut() = this
                            .library
                            .catalog()
                            .shows
                            .iter()
                            .map(|s| s.slug.clone())
                            .collect();
                        this.save();
                        this.toast(format!("已订阅全部 {all} 档内置源"), cx);
                    })),
            );
        if all_on {
            body = body
                .child(
                    div().py(px(34.)).flex().justify_center().child(
                        div()
                            .text_size(px(12.5))
                            .text_color(p.muted)
                            .child("所有内置源都已订阅。"),
                    ),
                )
                .child(
                    div().flex().justify_end().pt(px(22.)).child(
                        ui::pill_button(self.rt.motion(), p, "关闭", false)
                            .id("bi-close")
                            .on_click(cx.listener(|this, _, _, cx| {
                                *this.ui.sheet_mut() = None;
                                cx.notify();
                            })),
                    ),
                );
        } else {
            body = body.child(list).child(footer);
        }
        body
    }
    pub(crate) fn sheet_arm_tools(
        &mut self,
        mut body: Div,
        p: &Palette,
        cx: &mut Context<Self>,
    ) -> Div {
        // 真壳这块没有「播放速度」（倍速在播放设置 / dock 的 1× 循环里）
        let tiles: [(&str, &str, Sheet); 2] = [
            ("note", "剧集信息", Sheet::Chapters),
            ("list", "全部单集", Sheet::Queue),
        ];
        let mut grid = div().flex().gap(px(8.)).flex_wrap();
        for (ico, label, target) in tiles {
            grid = grid.child(
                div()
                    .id(label)
                    .relative()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .h(px(40.))
                    .px(px(12.))
                    .rounded(p.r(8.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(12.))
                    .text_color(p.ink)
                    .cursor_pointer()
                    .child(self.rt.motion().hover_wash(
                        format!("tile-{label}"),
                        gpui::Hsla::from(p.wash()),
                        p.r(8.),
                    ))
                    .child(icons::icon(ico, 14., p.muted))
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.sheet_mut() = Some(target);
                        cx.notify();
                    })),
            );
        }
        body = body.child(grid);
        body
    }
}
