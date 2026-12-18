//! 发现页报头与 tab 条。

use super::*;
use crate::app::Sheet;

impl AppState {
    /// 报头：左标题组，右侧「导入内置源 / RSS 添加」。
    pub(in crate::pages) fn disc_head(&self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        ui::page_head(
            p,
            "FIND YOUR NEXT LISTEN",
            "发现好节目",
            "搜索本站增强目录，或在线检索全网播客并订阅。",
            div()
                .flex()
                .items_center()
                .flex_none()
                .gap(px(8.))
                .child(
                    ui::pill_button(self.rt.motion(), p, "选择导入内置源", false)
                        .id("dc-builtin")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(crate::app::Sheet::Builtin);
                            cx.notify();
                        })),
                )
                .child(
                    ui::pill_button(self.rt.motion(), p, "＋ 通过 RSS 添加", false)
                        .id("dc-rss")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(Sheet::AddRss);
                            this.toast("粘贴 RSS 地址即可订阅新节目", cx);
                        })),
                ),
        )
    }

    /// tab 条：激活项 11.5 + 2px 强调下划线，容器一条 hairline。
    pub(in crate::pages) fn disc_tabs(
        &self,
        p: &Palette,
        tab: usize,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let names = ["排行榜", "在线搜索", "本站目录"];
        let mut tabs = div()
            .flex()
            .items_center()
            .gap(px(16.))
            .mt(px(20.))
            .border_b_1()
            .border_color(p.line);
        for (i, name) in names.iter().enumerate() {
            let on = i == tab;
            tabs = tabs.child(
                div()
                    .id(("dc-tab", i))
                    .h(px(31.))
                    .flex()
                    .items_center()
                    .cursor_pointer()
                    .text_size(px(12.5))
                    .font_weight(if on {
                        FontWeight::BOLD
                    } else {
                        FontWeight::NORMAL
                    })
                    .text_color(if on { p.accent_ink } else { p.muted })
                    .border_b_2()
                    .border_color(if on {
                        p.accent_ink
                    } else {
                        crate::theme::tokens::clear()
                    })
                    .mb(px(-1.))
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        *this.ui.disc_tab_mut() = i as u8;
                        cx.notify();
                    })),
            );
        }
        tabs
    }
}
