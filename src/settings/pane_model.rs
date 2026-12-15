//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;
use mt_core::llm;

use crate::settings::*;

impl AppState {
    /// 「AI 学英语」pane：7 家服务商 + 地址 / Key / 模型 + 拉模型列表 + 测试连接 + 讲解语言。
    pub(crate) fn pane_study(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let cur = llm::provider(&self.prefs.ai_provider)
            .map(|x| x.id)
            .unwrap_or("custom");

        // —— 状态行：真壳 syncStudySettings 的文案顺序 ——
        let provider_id = self.prefs.ai_provider.trim();
        let (status, bad) = if provider_id == "custom" && self.prefs.ai_base.trim().is_empty() {
            ("还缺接口地址".to_string(), true)
        } else if self.prefs.ai_key.trim().is_empty() {
            ("还缺 API Key".to_string(), true)
        } else if self.study_model().is_empty() {
            ("还缺模型".to_string(), true)
        } else {
            let name = llm::provider(provider_id)
                .map(|x| x.label)
                .unwrap_or("自定义");
            (format!("已配置 · {name} / {}", self.study_model()), false)
        };
        out = out.child(row(
            p,
            "当前状态",
            "三屏（当前句 / 整集 / 问答）都靠这一份配置",
            div()
                .text_size(px(10.5))
                .text_color(if bad { p.accent } else { p.accent2 })
                .child(status),
        ));

        // —— 服务商：七格，点了就把默认地址与模型一起填上（真壳 applyStudyProvider）——
        let mut chips = div().flex().flex_wrap().gap(px(6.)).max_w(px(360.));
        for (i, prov) in llm::PROVIDERS.iter().enumerate() {
            let on = prov.id == cur;
            let id = prov.id;
            let endpoint = prov.endpoint.to_string();
            let model = prov.model.to_string();
            chips = chips.child(
                div()
                    .id(("ai-prov", i))
                    .px(px(9.))
                    .py(px(5.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(if on { p.accent } else { p.line })
                    .when(on, |el| el.bg(p.accent.opacity(0.14)).text_color(p.bright))
                    .when(!on, |el| el.text_color(p.muted))
                    .text_size(px(11.))
                    .cursor_pointer()
                    .child(prov.label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.ai_provider = id.to_string();
                        // 真壳只在换服务商时盖掉地址与模型（custom 留空让用户填）
                        this.prefs.ai_base = endpoint.clone();
                        this.prefs.ai_model = model.clone();
                        this.rt.ai_models.clear();
                        this.rt.ai_models_status = None;
                        this.after_field_edit(crate::form::Field::AiBase);
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(
            p,
            "服务商",
            "选一家就把默认地址与模型填好；「自定义」自己填 OpenAI 兼容的 endpoint",
            chips,
        ));

        let ph_base = llm::provider(&self.prefs.ai_provider)
            .map(|x| x.endpoint)
            .unwrap_or("");
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiBase,
            "接口地址",
            if ph_base.is_empty() {
                "https://example.com/v1"
            } else {
                ph_base
            },
            300.,
            cx,
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiKey,
            "API Key",
            "只存在本机 state.json，不写日志",
            300.,
            cx,
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiModel,
            "模型",
            if self.prefs.ai_model.trim().is_empty() {
                "留空则用服务商默认模型"
            } else {
                "换成别的模型可以点下面的「拉取列表」"
            },
            300.,
            cx,
        ));

        // —— 模型列表：拉一次列前几个，点一下就换成它 ——
        let busy = self.busy(crate::events::Task::AiModels);
        let mut list_row = div().flex().flex_wrap().items_center().gap(px(8.));
        list_row = list_row.child(
            div()
                .id("ai-models-pull")
                .px(px(12.))
                .py(px(6.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(crate::motion::hover_color("ai-models-pull", p.line, p.ink))
                .text_size(px(11.5))
                .text_color(crate::motion::hover_color("ai-models-pull", p.muted, p.ink))
                .cursor_pointer()
                .relative()
                .child(crate::motion::hover_probe(
                    "ai-models-pull",
                    "ai-models-pull",
                ))
                .child(if busy { "拉取中…" } else { "拉取列表" })
                .on_click(cx.listener(|this, _, _, cx| this.pull_models(cx))),
        );
        if let Some((txt, bad)) = self.rt.ai_models_status.clone() {
            list_row = list_row.child(
                div()
                    .text_size(px(10.5))
                    .text_color(if bad { p.accent } else { p.muted })
                    .child(txt),
            );
        }
        out = out.child(row(
            p,
            "模型列表",
            "GET {接口地址}/models；点一个就填进上面的「模型」",
            list_row,
        ));
        if !self.rt.ai_models.is_empty() {
            let models = self.rt.ai_models.clone();
            let mut grid = div().flex().flex_wrap().gap(px(6.)).px(px(14.)).pb(px(10.));
            for (i, (id, name)) in models.iter().take(10).enumerate() {
                let on = self.prefs.ai_model == *id;
                let id2 = id.clone();
                grid = grid.child(
                    div()
                        .id(("ai-model", i))
                        .px(px(8.))
                        .py(px(4.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(if on { p.accent } else { p.line })
                        .when(on, |el| el.bg(p.accent.opacity(0.14)))
                        .font_family(crate::pages::MONO)
                        .text_size(px(10.5))
                        .text_color(if on { p.bright } else { p.muted })
                        .cursor_pointer()
                        .child(if name.is_empty() || name == id {
                            id.clone()
                        } else {
                            format!("{id} · {name}")
                        })
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.prefs.ai_model = id2.clone();
                            this.after_field_edit(crate::form::Field::AiModel);
                            cx.notify();
                        })),
                );
            }
            out = out.child(grid);
        }

        // —— 连接测试 ——
        let probing = self.busy(crate::events::Task::AiProbe);
        out = out.child(row(
            p,
            "连接测试",
            "发一句 OK? 过去，用回复证明 Key、地址与模型这一路都通",
            div()
                .id("ai-probe")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .bg(p.accent)
                .text_color(p.on_accent)
                .text_size(px(11.5))
                .cursor_pointer()
                .child(if probing {
                    "连接中…"
                } else {
                    "测试连接"
                })
                .on_click(cx.listener(|this, _, _, cx| {
                    this.probe_ai(cx);
                    cx.notify();
                })),
        ));

        // —— 讲解语言（真壳原生 select，这里点击轮转，落盘 study_lang）——
        let lang = self.prefs.study_lang.min(2);
        let label = ["简体中文", "繁體中文", "English"][lang as usize];
        out = out.child(row(
            p,
            "讲解语言",
            "释义、语法与整集摘要使用的语言",
            div()
                .id("study-lang")
                .flex()
                .items_center()
                .gap(px(8.))
                .h(px(30.))
                .px(px(10.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(6.))
                .text_size(px(11.5))
                .text_color(p.ink)
                .cursor_pointer()
                .child(label)
                .child(icons::icon("chevron_down", 11., p.muted))
                .on_click(cx.listener(|this, _, _, cx| {
                    this.prefs.study_lang = (this.prefs.study_lang + 1) % 3;
                    cx.notify();
                })),
        ));

        out.child(note(
            p,
            "Key 与地址存在本机 state.json，不进日志、不随主题导出；练习与生词本不联网也能用。",
        ))
    }

    pub(crate) fn pane_models(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let dirs = model_dirs();
        let here = model_root();
        let used = dirs
            .iter()
            .find(|(n, _)| *n == self.prefs.asr_model)
            .map(|(n, _)| n.clone());
        out = out.child(row(
            p,
            "本机识别模型",
            "实时字幕用流式模型；整集预转写用离线 Whisper。与真壳共用同一目录",
            div()
                .text_size(px(10.5))
                .text_color(p.muted)
                .child(if dirs.is_empty() {
                    "未安装".to_string()
                } else {
                    format!("已安装 {} 个", dirs.len())
                }),
        ));
        for (i, (name, size)) in dirs.iter().enumerate() {
            let title = model_label(name);
            let on = used.as_deref() == Some(name.as_str());
            let path = here.join(name);
            let pick_name = name.clone();
            let mut right = div().flex().items_center().gap(px(8.));
            if on {
                right = right.child(
                    div()
                        .px(px(8.))
                        .py(px(3.))
                        .rounded(p.r(5.))
                        .bg(p.accent)
                        .text_size(px(10.))
                        .text_color(p.panel)
                        .child("使用中"),
                );
            }
            right = right
                .child(
                    div()
                        .id(("md-open", i))
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-打开目录", p.line, p.ink))
                        .text_size(px(11.))
                        .text_color(crate::motion::hover_color("set-打开目录", p.muted, p.ink))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe("set-打开目录", "set-打开目录"))
                        .child("打开目录")
                        .on_click(move |_, _, _| {
                            let _ = std::process::Command::new("explorer")
                                .arg(path.to_string_lossy().to_string())
                                .spawn();
                        }),
                )
                .child({
                    // 「已选用 / 设为实时」是条件态：字色随 on 变，所以只让描边渐变，
                    // 字色 from/to 传同一个值（`hover_fade` 就退化成常量）
                    let fg = if on { p.muted } else { p.ink };
                    crate::motion::hover_fade(format!("md-use-{i}"), p.line, p.ink, fg, fg)(
                        div()
                            .id(("md-use", i))
                            .px(px(10.))
                            .py(px(5.))
                            .rounded(p.r(6.))
                            .border_1()
                            .border_color(p.line)
                            .text_size(px(11.))
                            .text_color(fg)
                            .cursor_pointer()
                            .child(if on { "已选用" } else { "设为实时" }),
                    )
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.asr_model = pick_name.clone();
                        this.save();
                        cx.notify();
                    }))
                });
            out = out.child(row(
                p,
                &title,
                &format!("{} · {}", name, human(*size)),
                right,
            ));
        }
        // 整集预转写：真壳靠 WebView 里的 WASM，本机没有 WebView —— 走同一条管线的
        // Python 3.10 + faster-whisper（AGENTS.md 指定），有引擎就真转，没有就照实说原因。
        let eng = crate::asr::engine();
        let (asr_txt, asr_bad) = self.rt.asr_status.clone().unwrap_or_else(|| {
            if eng.ok {
                (format!("引擎就绪 · {}", eng.why), false)
            } else {
                (eng.why.clone(), true)
            }
        });
        let mut asr_right = div().flex().items_center().gap(px(10.)).child(
            div()
                .text_size(px(10.5))
                .text_color(if asr_bad { p.accent } else { p.muted })
                .child(asr_txt),
        );
        if eng.ok {
            asr_right = asr_right.child({
                let fg = if self.busy(crate::events::Task::Asr) {
                    p.dim
                } else {
                    p.ink
                };
                crate::motion::hover_fade("asr-run", p.line, p.ink, fg, fg)(
                    div()
                        .id("asr-run")
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(fg)
                        .cursor_pointer()
                        .child(if self.busy(crate::events::Task::Asr) {
                            "转写中…"
                        } else {
                            "转写当前集"
                        }),
                )
                .on_click(cx.listener(|this, _, _, cx| {
                    this.transcribe_current(cx);
                }))
            });
        }
        out = out.child(row(
            p,
            "整集预转写（离线）",
            "独立于实时字幕模型；整集离线跑完写进本集文字稿，缺中文的句子可接着自动翻译",
            asr_right,
        ));
        out = out.child(row(
            p,
            "模型来源",
            "官方：模型管理只在桌面版可用；网页版固定使用内置的 WASM 模型。",
            div()
                .text_size(px(10.5))
                .text_color(p.muted)
                .child("共享真壳目录"),
        ));
        out.child(note(
            p,
            "这一栏读的是真壳已经装好的模型目录，两边同一份文件；下载与删除留在真壳里做，免得动到真壳正在用的模型。词级文字稿在本探针里直接读站点转好的 JSON。",
        ))
    }

    pub(crate) fn pane_plugins(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(row(
            p,
            "本机插件",
            "桌面版随应用内置若干官方插件，可在这里逐个开关；网页版不加载本地插件",
            div()
                .flex()
                .gap(px(8.))
                .child(
                    div()
                        .id("plug-in")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-导入插件", p.line, p.ink))
                        .text_size(px(11.5))
                        .text_color(crate::motion::hover_color("set-导入插件", p.muted, p.ink))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe("set-导入插件", "set-导入插件"))
                        .child("导入插件")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let Some(dir) = pick_dir("选一个插件目录") else {
                                return;
                            };
                            let files: Vec<String> = std::fs::read_dir(&dir)
                                .map(|rd| {
                                    rd.filter_map(|e| e.ok())
                                        .map(|e| e.file_name().to_string_lossy().to_string())
                                        .filter(|n| {
                                            n.ends_with(".json")
                                                || n.ends_with(".js")
                                                || n.ends_with(".css")
                                        })
                                        .collect()
                                })
                                .unwrap_or_default();
                            let dst = plugins_dir();
                            let _ = std::fs::create_dir_all(&dst);
                            let mut copied = 0;
                            for f in files.iter() {
                                if std::fs::copy(dir.join(f), dst.join(f)).is_ok() {
                                    copied += 1;
                                }
                            }
                            this.toast(
                                format!(
                                    "复制 {copied} 个文件到本机插件目录（共 {}）",
                                    scan_plugins().len()
                                ),
                                cx,
                            );
                        })),
                )
                .child(
                    div()
                        .id("plug-dir")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color(
                            "set-打开插件目录",
                            p.line,
                            p.ink,
                        ))
                        .text_size(px(11.5))
                        .text_color(crate::motion::hover_color(
                            "set-打开插件目录",
                            p.muted,
                            p.ink,
                        ))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe(
                            "set-打开插件目录",
                            "set-打开插件目录",
                        ))
                        .child("打开插件目录")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let dir = plugins_dir();
                            let _ = std::fs::create_dir_all(&dir);
                            let _ = std::process::Command::new("explorer").arg(&dir).spawn();
                            this.toast(format!("已打开 {}", dir.display()), cx);
                        })),
                )
                .child(
                    div()
                        .id("plug-reload")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-重新加载", p.line, p.ink))
                        .text_size(px(11.5))
                        .text_color(crate::motion::hover_color("set-重新加载", p.muted, p.ink))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe("set-重新加载", "set-重新加载"))
                        .child("重新加载")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let list = scan_plugins();
                            this.toast(format!("扫到 {} 个本机插件文件", list.len()), cx);
                        })),
                ),
        ));
        // 内置插件＝播放器那几个可开关模块，开关直接复用模块表
        for (id, name, sub) in [
            (
                "transcript",
                "字幕与文字稿",
                "关闭后书签/生词入口收起，但已有数据仍可看",
            ),
            ("exportShare", "导出与分享", "字幕导出与当前句分享图"),
            ("chapters", "章节", "章节列表与跳转"),
            ("offline", "离线下载", "下载按钮与离线列表"),
        ] {
            let on = self.module_on(id);
            out = out.child(self.toggle_row_module(p, id, name, sub, on, cx));
        }
        // 广告区间 ADSCAN：真壳把这三项放在插件里（纯文本启发式，不碰音频指纹）。
        out = out.child(section(
            p,
            "广告区间 ADSCAN",
            "用字幕里的赞助句式找出疑似广告区间；纯文本启发式，不碰音频指纹",
        ));
        let skip_ads = self.prefs.skip_ads;
        out = out.child(self.toggle_row(p, Togg::SkipAds, skip_ads, cx));
        out = out.child(self.pick_row(p, Pick::SkipLevel, cx));
        let skip_chapters = self.prefs.skip_chapter_ads;
        out = out.child(self.toggle_row(p, Togg::SkipChapterAds, skip_chapters, cx));
        out.child(note(
            p,
            "插件状态跟播放器模块共用一份开关，改完立刻生效，不需要重新加载。",
        ))
    }
}
