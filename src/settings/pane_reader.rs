//! 设置页：1:1 对齐官方 `#pane-reader`——五根排版滑杆 + 识别模型 + 翻译区。
//!
//! 翻译区结构与真壳 DOM 一致：自动翻译开关（模块关闭时整行隐藏）→ 翻译引擎 →
//! 目标语言 → 按引擎显隐的接口地址 / API Key / 微软区域 / 模型 → 右下角状态 + 测试按钮。

use crate::app::AppState;
use crate::theme::Palette;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_reader(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(
            div().flex().items_center().justify_end().pb(px(6.)).child(
                div()
                    .id("reader-reset-default")
                    .h(px(28.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .tooltip(crate::ui::tip("恢复默认字号、行高、栏宽、段距与未读透明度"))
                    .child("恢复默认排版")
                    .on_click(cx.listener(|this, _, _, cx| {
                        *this.prefs.reader_scale_mut() = 100.;
                        *this.prefs.reader_lh_mut() = 1.78;
                        *this.prefs.reader_w_mut() = 780.;
                        *this.prefs.reader_gap_mut() = 4.;
                        *this.prefs.reader_pending_mut() = 42.;
                        *this.prefs.reader_ls_mut() = 0.06;
                        *this.prefs.rd_segment_mut() = true;
                        this.save();
                        this.toast("阅读排版已恢复默认", cx);
                        cx.notify();
                    })),
            ),
        );
        let scale = format!("{:.0}%", self.prefs.reader_scale());
        out = out.child(self.slider_row(p, Slide::Scale, &scale, cx));
        let lh = format!("{:.2}", self.prefs.reader_lh());
        out = out.child(self.slider_row(p, Slide::Lh, &lh, cx));
        let w = format!("{:.0} px", self.prefs.reader_w());
        out = out.child(self.slider_row(p, Slide::Width, &w, cx));
        let gap = format!("{:.0} px", self.prefs.reader_gap());
        out = out.child(self.slider_row(p, Slide::Gap, &gap, cx));
        let pend = format!("{:.0}%", self.prefs.reader_pending());
        out = out.child(self.slider_row(p, Slide::Pending, &pend, cx));

        out = out.child(row(
            p,
            "识别模型",
            "实时字幕与整集预转写使用的模型，可下载、导入、删除",
            div()
                .id("go-models")
                .px(px(10.))
                .py(px(5.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-模型管理", p.line, p.ink))
                .text_size(px(11.))
                .text_color(self.rt.motion().hover_color("set-模型管理", p.muted, p.ink))
                .cursor_pointer()
                .relative()
                .child(self.rt.motion().hover_probe("set-模型管理", "set-模型管理"))
                .child("模型管理")
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.ui.set_sec_mut() = 5;
                    cx.notify();
                })),
        ));

        // 真壳 `body.mod-off-translate #trToggleRow { display:none }`：模块关闭时只藏开关
        if self.module_on("translate") {
            let tr = self.prefs.translate_auto();
            out = out.child(self.toggle_row(p, Togg::Translate, tr, cx));
        }

        out = out.child(self.pick_row(p, Pick::TrEngine, cx));
        out = out.child(self.pick_row(p, Pick::TrTarget, cx));

        let engine = self.prefs.tr_engine().clone();
        let builtin = engine == "google" || engine == "mymemory";
        if !builtin {
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrEndpoint,
                "接口地址",
                "OpenAI 填 .../v1；LibreTranslate 填服务根地址；微软填 .../translate；留空用官方默认",
                260.,
                cx,
            ));
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrKey,
                "API Key",
                "只保存在本机，不会写进日志",
                260.,
                cx,
            ));
        }
        if engine == "microsoft" {
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrRegion,
                "微软区域",
                "Azure 资源的 Region（如 eastasia）；单区域资源可留空",
                260.,
                cx,
            ));
        }
        if engine == "openai" {
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrModel,
                "模型",
                "兼容 Chat Completions 的模型名",
                260.,
                cx,
            ));
        }

        let probing = self.busy(crate::events::Task::TrProbe);
        let (status, bad) = if probing {
            ("翻译中…".to_string(), false)
        } else if let Some(s) = self.rt.tr_status().clone() {
            s
        } else if !self.prefs.translate_auto() {
            ("未开启".to_string(), false)
        } else if !self.tr_ready() {
            ("还缺 API Key".to_string(), true)
        } else {
            ("就绪".to_string(), false)
        };
        let test = div()
            .flex()
            .items_center()
            .justify_end()
            .gap(px(10.))
            .mt(px(8.))
            .w_full()
            .child(
                div()
                    .text_size(px(11.))
                    .text_color(if bad { p.accent } else { p.muted })
                    .child(status),
            )
            .child(
                div()
                    .id("tr-probe")
                    .px(px(12.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .child("测试翻译")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.probe_translate(cx);
                    })),
            );
        out = out.child(test);
        out
    }
}
