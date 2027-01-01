//! 金句卡片预览浮层（真壳 `#quoteCardWrap`）。
//!
//! 真壳点「生成卡片」后不是直接下载，而是先开一个全屏遮罩 + 居中卡片：
//! ```html
//! <div class="quote-card" role="dialog" aria-label="金句卡片">
//!   <header><span>分享</span><b>00:06 · Office Ladies</b><button data-quote-close>✕</button></header>
//!   <img src="<dataURL>" alt="金句卡片预览">
//!   <div class="study-actions">
//!     <button data-quote-download>下载 PNG</button>
//!     <button data-quote-copy>复制文字</button>
//!   </div>
//! </div>
//! ```
//! 关闭途径三条：✕ / 点遮罩 / Esc（真壳 `studyQuoteEsc`）。
//!
//! 平台能力声明：真壳把 canvas `toDataURL` 直接塞进 `<img>`；我们这边光栅化在
//! `sharecard`（Windows System.Drawing），所以 `<img>` 是本地文件，用 `gpui::img` 画。

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::theme::Palette;

/// 卡片最大宽度（真壳 `.quote-card` 是 `min(420px, 92vw)`）。
const CARD_W: f32 = 420.;
/// 预览图最大高度：真壳 `.quote-card img` 是 `width:100% / max-height:64vh`。
/// 金句卡 1080×1350（3:4），420 宽对应高 525，仍在 64vh（900 高窗口 ≈576）以内，
/// 所以这里按 3:4 直接给 525，不额外夹。
const IMG_MAX: f32 = 525.;

impl AppState {
    /// 视口级浮层（`position:fixed`，挂窗口根）。没有待预览的卡片时返回空元素。
    pub fn quote_card_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> AnyElement {
        let Some(card) = self.ui.quote_card().clone() else {
            return div().into_any_element();
        };
        let panel = div()
            .w(px(CARD_W))
            .flex()
            .flex_col()
            .rounded(p.r(10.))
            .border_1()
            .border_color(p.line)
            .bg(p.panel)
            .overflow_hidden()
            .shadow(vec![BoxShadow {
                color: Hsla::from(crate::theme::tokens::black_90()),
                blur_radius: px(70.),
                spread_radius: px(-30.),
                offset: point(px(0.), px(30.)),
                inset: false,
            }])
            // 点卡片本体不穿透到遮罩（真壳 `event.target === wrap` 才关）
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .child(
                div()
                    .h(px(40.))
                    .px(px(12.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .border_b_1()
                    .border_color(p.line)
                    .child(
                        div()
                            .flex_none()
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.muted)
                            .child("分享"),
                    )
                    .child(
                        div()
                            .flex_1()
                            .min_w_0()
                            .text_size(crate::ui::fs(12.))
                            .text_color(p.ink)
                            .child(card.stamp.clone()),
                    )
                    .child(
                        div()
                            .id("quote-close")
                            .relative()
                            .size(px(24.))
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(p.r(6.))
                            .cursor_pointer()
                            .child(self.rt.motion().hover_probe("quote-close", "quote-close"))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(12.))
                                    .text_color(p.soft)
                                    .child("✕"),
                            )
                            .on_click(cx.listener(|this, _, _, cx| this.quote_card_close(cx))),
                    ),
            )
            .child(
                div().p(px(10.)).flex().justify_center().child(
                    img(card.path.clone())
                        .max_w_full()
                        .max_h(px(IMG_MAX))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line),
                ),
            )
            .child(
                div()
                    .px(px(10.))
                    .pb(px(10.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .child(
                        self.study_btn(p, "quote-download", "下载 PNG", true)
                            .on_click(cx.listener(|this, _, _, cx| this.quote_card_download(cx))),
                    )
                    .child(
                        self.study_btn(p, "quote-copy", "复制文字", false)
                            .on_click(cx.listener(|this, _, _, cx| this.quote_card_copy(cx))),
                    ),
            );

        // 遮罩：全屏 + 居中，点空白处关闭（真壳 `if (event.target === wrap)`）
        div()
            .id("quote-backdrop")
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .bg(p.overlay_scrim(crate::theme::tokens::black_58()))
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|this, _, _, cx| this.quote_card_close(cx)),
            )
            .child(panel)
            .into_any_element()
    }
}
