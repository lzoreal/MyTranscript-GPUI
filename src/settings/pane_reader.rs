//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::Palette;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_reader(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let scale = format!("{:.0}%", self.prefs.reader_scale);
        out = out.child(self.slider_row(p, Slide::Scale, "字号", "文字稿缩放", &scale, cx));
        let lh = format!("{:.2}", self.prefs.reader_lh);
        out = out.child(self.slider_row(p, Slide::Lh, "行距", "行与行之间的距离", &lh, cx));
        let w = format!("{:.0}", self.prefs.reader_w);
        out = out.child(self.slider_row(p, Slide::Width, "阅读宽度", "正文最大宽度", &w, cx));
        let gap = format!("{:.0}", self.prefs.reader_gap);
        out = out.child(self.slider_row(p, Slide::Gap, "段间距", "句子之间的空隙", &gap, cx));
        let pend = format!("{:.0}%", self.prefs.reader_pending);
        out = out.child(self.slider_row(
            p,
            Slide::Pending,
            "未读文字强度",
            "未读词的不透明度",
            &pend,
            cx,
        ));
        let bi = self.prefs.bilingual;
        out = out.child(self.toggle_row(
            p,
            Togg::Bilingual,
            "双语对照",
            "中文行来自词级稿的 zh 字段",
            bi,
            cx,
        ));
        let subs = self.prefs.subtitles_on;
        out = out.child(self.toggle_row(
            p,
            Togg::Subtitles,
            "实时字幕",
            "播放器的逐词滚动条",
            subs,
            cx,
        ));
        let models_n = model_dirs().len();
        out = out.child(row(
            p,
            "识别模型",
            "实时字幕与整集预转写使用的模型，可下载、导入、删除",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(format!("本机 {} 个", models_n)),
                )
                .child(
                    div()
                        .id("go-models")
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-模型管理", p.line, p.ink))
                        .text_size(px(11.))
                        .text_color(crate::motion::hover_color("set-模型管理", p.muted, p.ink))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe("set-模型管理", "set-模型管理"))
                        .child("模型管理")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.set_sec = 5;
                            cx.notify();
                        })),
                ),
        ));
        let tr = self.prefs.translate_auto;
        out = out.child(self.toggle_row(
            p,
            Togg::Translate,
            "自动翻译",
            "实时识别与缺失中文的句子自动译成目标语言（桌面版可用，网页版受跨域限制）",
            tr,
            cx,
        ));
        // ---- 翻译引擎（真壳 `TR.engine`：mymemory / google / azure / openai 兼容）----
        let engines: [(&str, &str); 4] = [
            ("mymemory", "MyMemory"),
            ("google", "Google"),
            ("azure", "Azure"),
            ("openai", "兼容接口"),
        ];
        let mut echips = div().flex().items_center().gap(px(6.));
        for (i, (id, label)) in engines.iter().enumerate() {
            let on = self.prefs.tr_engine == *id;
            let val = id.to_string();
            echips = echips.child(
                div()
                    .id(("tr-eng", i))
                    .px(px(11.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .when(on, |el| el.bg(p.accent).text_color(p.on_accent))
                    .when(!on, |el| {
                        el.border_1().border_color(p.line).text_color(p.muted)
                    })
                    .text_size(px(11.5))
                    .cursor_pointer()
                    .child(*label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.tr_engine = val.clone();
                        this.save();
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(
            p,
            "翻译引擎",
            "MyMemory / Google 免 Key；Azure 要 Key + 区域；兼容接口走 /chat/completions",
            echips,
        ));
        let mut tchips = div().flex().items_center().gap(px(6.));
        for (i, label) in ["简体中文", "繁體中文", "English"].into_iter().enumerate() {
            let on = self.prefs.tr_target == label;
            tchips = tchips.child(
                div()
                    .id(("tr-tgt", i))
                    .px(px(11.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .when(on, |el| el.bg(p.accent).text_color(p.on_accent))
                    .when(!on, |el| {
                        el.border_1().border_color(p.line).text_color(p.muted)
                    })
                    .text_size(px(11.5))
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.tr_target = label.to_string();
                        this.save();
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(p, "目标语言", "缺失中文的句子译成哪种语言", tchips));
        if self.prefs.tr_engine == "azure" || self.prefs.tr_engine == "openai" {
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrEndpoint,
                "翻译接口地址",
                if self.prefs.tr_engine == "openai" {
                    "OpenAI 兼容的 /v1 根地址（留空用 AI 接口那栏）"
                } else {
                    "Azure 翻译资源地址（留空用官方 global 端点）"
                },
                260.,
                cx,
            ));
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrKey,
                "翻译 Key",
                "只存在本机存档里；Azure 与兼容接口必填",
                260.,
                cx,
            ));
            if self.prefs.tr_engine == "openai" {
                out = out.child(self.input_row(
                    p,
                    crate::form::Field::TrModel,
                    "翻译模型",
                    "留空用 gpt-4o-mini",
                    260.,
                    cx,
                ));
            } else {
                out = out.child(row(
                    p,
                    "Azure 区域",
                    "资源所在区域，如 eastasia；全球资源可留空",
                    div()
                        .id("tr-region")
                        .px(px(10.))
                        .py(px(6.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(if self.prefs.tr_region.is_empty() {
                            p.dim
                        } else {
                            p.ink
                        })
                        .cursor_text()
                        .child(if self.prefs.tr_region.is_empty() {
                            "eastasia".to_string()
                        } else {
                            self.prefs.tr_region.clone()
                        })
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.tr_region = if this.prefs.tr_region.is_empty() {
                                "eastasia".into()
                            } else {
                                String::new()
                            };
                            this.save();
                            cx.notify();
                        })),
                ));
            }
        }
        let cache_n = crate::translate::cache_len();
        out = out.child(row(
            p,
            "翻译缓存",
            "译过的句子落本机 translate-cache.json，跨集复用；清空后下次播放重新翻",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(format!("{cache_n} 条")),
                )
                .child(
                    div()
                        .id("tr-clear")
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-清空", p.line, p.ink))
                        .text_size(px(11.))
                        .text_color(crate::motion::hover_color("set-清空", p.muted, p.ink))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe("set-清空", "set-清空"))
                        .child("清空")
                        .on_click(cx.listener(|this, _, _, cx| {
                            crate::translate::clear_cache();
                            this.toast("翻译缓存已清空", cx);
                            cx.notify();
                        })),
                ),
        ));
        let probing = self.rt.tr_probe.is_some();
        let (status, bad) = self.rt.tr_status.clone().unwrap_or_else(|| {
            if !self.prefs.translate_auto {
                ("未开启".to_string(), false)
            } else if !self.tr_ready() {
                ("还缺 API Key".to_string(), true)
            } else {
                ("就绪".to_string(), false)
            }
        });
        let mut test = div().flex().items_center().gap(px(10.)).child(
            div()
                .id("tr-probe")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .bg(p.accent)
                .text_color(p.on_accent)
                .text_size(px(11.5))
                .cursor_pointer()
                .child(if probing {
                    "翻译中…"
                } else {
                    "测试翻译"
                })
                .on_click(cx.listener(|this, _, _, cx| {
                    this.probe_translate(cx);
                })),
        );
        test = test.child(
            div()
                .text_size(px(11.))
                .text_color(if bad { p.accent } else { p.muted })
                .child(status),
        );
        out = out.child(row(
            p,
            "翻译测试",
            "真发一次请求，翻一句固定英文；结果显示在右侧",
            test,
        ));
        out
    }
}
