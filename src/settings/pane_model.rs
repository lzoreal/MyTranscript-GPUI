//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::icons;
use crate::theme::Palette;

use crate::settings::*;

fn asr_btn(
    motion: &crate::motion::Motion,
    p: &Palette,
    key: impl Into<String>,
    label: &str,
    primary: bool,
    disabled: bool,
) -> Div {
    let (bg, border, fg) = if primary {
        (p.accent, p.accent_ink, p.on_accent)
    } else if disabled {
        (p.panel, p.line, p.dim)
    } else {
        (p.panel, p.line, p.soft)
    };
    // console 的 `.btn` 是等宽 11px 但**没有**额外字距；早先 `ui::tracked` 把中文
    // 逐字插 thin space，生成「获 取 列 表」比参考宽一截，也把按钮挤出右边界。
    let text = label.to_string();
    let base = div()
        .flex()
        .items_center()
        .justify_center()
        .h(px(32.))
        .px(px(10.))
        .rounded(p.r(8.))
        .border_1()
        .border_color(border)
        .bg(bg)
        .text_color(fg)
        .text_size(px(11.))
        .font_family(if p.kind == crate::theme::Kind::Console {
            "Consolas"
        } else {
            ""
        })
        .when(disabled, |d| d.opacity(0.55))
        .when(!disabled, |d| d.cursor_pointer())
        .child(text);
    let key = key.into();
    if disabled {
        return base;
    }
    if primary {
        motion.hover_fade(format!("asr-btn-{key}"), border, p.accent2, fg, p.on_accent)(base)
    } else {
        motion.hover_fade(format!("asr-btn-{key}"), border, p.accent_ink, fg, p.ink)(base)
    }
}

impl AppState {
    /// 「AI 学英语」pane：7 家服务商 + 地址 / Key / 模型 + 拉模型列表 + 测试连接 + 讲解语言。
    pub(crate) fn pane_study(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(p, Pick::AiProvider, cx));
        out = out.child(self.input_setting_row(
            p,
            crate::form::Field::AiBase,
            "AI 接口地址",
            "选服务商会自动填默认地址；也可填完整 endpoint",
            "https://api.openai.com/v1",
            174.,
            cx,
        ));
        out = out.child(self.input_setting_row(
            p,
            crate::form::Field::AiKey,
            "API Key",
            "只保存在本机，已用当前 Windows 用户加密（DPAPI），界面掩码不可查看",
            "sk-...",
            174.,
            cx,
        ));

        // 模型：输入框 + 「获取列表」同排（真壳 `.setting-row` 右侧一行两件）
        let busy = self.busy(crate::events::Task::AiModels);
        let model_input =
            self.input_box_only(p, crate::form::Field::AiModel, "gpt-4o-mini", 177., cx);
        let pull = asr_btn(
            self.rt.motion(),
            p,
            "ai-models-pull",
            if busy { "拉取中…" } else { "获取列表" },
            false,
            busy,
        )
        .id("ai-models-pull");
        let pull = if busy {
            pull
        } else {
            pull.on_click(cx.listener(|this, _, _, cx| this.pull_models(cx)))
        };
        out = out.child(row(
            p,
            "模型",
            "建议用支持中文的通用模型，如 gpt-4o-mini",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(model_input)
                .child(pull),
        ));

        // 连接测试 + 清空学习缓存（右下，两个 ghost 按钮）
        let probing = self.busy(crate::events::Task::AiProbe);
        let probe = asr_btn(
            self.rt.motion(),
            p,
            "ai-probe",
            if probing {
                "连接中…"
            } else {
                "测试连接"
            },
            false,
            probing,
        )
        .id("ai-probe");
        let probe = if probing {
            probe
        } else {
            probe.on_click(cx.listener(|this, _, _, cx| {
                this.probe_ai(cx);
                cx.notify();
            }))
        };
        let clear = asr_btn(
            self.rt.motion(),
            p,
            "ai-clear-cache",
            "清空学习缓存",
            false,
            false,
        )
        .id("ai-clear-cache")
        .on_click(cx.listener(|this, _, _, cx| {
            this.request_confirm(crate::state::ui::ConfirmAction::ClearStudyCache, cx);
        }));
        out = out.child(
            div()
                .mt(px(8.))
                .flex()
                .justify_end()
                .gap(px(8.))
                .child(probe)
                .child(clear),
        );

        if let Some((txt, bad)) = self.rt.ai_models_status().clone() {
            out = out.child(
                div()
                    .mt(px(8.))
                    .text_size(px(10.5))
                    .text_color(if bad { p.accent } else { p.muted })
                    .child(txt),
            );
        }
        if !self.rt.ai_models().is_empty() {
            let models = self.rt.ai_models().clone();
            let mut grid = div().flex().flex_wrap().gap(px(6.)).mt(px(8.));
            for (i, (id, name)) in models.iter().take(10).enumerate() {
                let on = self.prefs.ai_model() == id;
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
                            *this.prefs.ai_model_mut() = id2.clone();
                            this.after_field_edit(crate::form::Field::AiModel);
                            cx.notify();
                        })),
                );
            }
            out = out.child(grid);
        }

        // 讲解语言（真壳原生 select，这里点击轮转，落盘 study_lang）
        let label = self.prefs.study_lang().label();
        out = out.child(row(
            p,
            "讲解语言",
            "释义、语法与整集摘要使用的语言",
            div()
                .id("study-lang")
                .flex()
                .items_center()
                .gap(px(8.))
                .h(px(32.))
                .px(px(10.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(if p.sharp { 0. } else { 4. }))
                .text_size(px(12.5))
                .text_color(p.ink)
                .cursor_pointer()
                .child(label)
                .child(icons::icon("chev-d", 10., p.muted))
                .on_click(cx.listener(|this, _, _, cx| {
                    *this.prefs.study_lang_mut() = this.prefs.study_lang().next();
                    this.save();
                    cx.notify();
                })),
        ));

        out.child(note(
            p,
            "输入即保存，无需额外提交；改完可点「测试连接」确认接口可用。按需调用，不分析就不消耗 token；API Key 在界面只显示掩码、以当前 Windows 用户 DPAPI 加密存进本机 state.json（换用户/换机无法解密），不进日志、不随主题导出；接口地址仍为明文。",
        ))
    }

    pub(crate) fn pane_models(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        self.models_ensure();
        let cards = self.rt.models().cards.clone();
        let free_line = crate::models::free_text(self.rt.models().free);
        let dl = self.rt.models().dl.clone();
        let mut out = div().flex().flex_col();

        let import = asr_btn(
            self.rt.motion(),
            p,
            "mdl-import",
            "导入本地模型",
            false,
            false,
        )
        .id("mdl-import")
        .on_click(cx.listener(|this, _, _, cx| this.model_import(cx)));
        out = out.child(row(
            p,
            "本机识别模型",
            "实时字幕用流式 zipformer；整集预转写用离线 Whisper，两套模型分开选。迷你最快、标准更准，大模型最吃 CPU。",
            import,
        ));

        let mut list = div().flex().flex_col().gap(px(8.));
        if let Some(txt) = free_line {
            list = list.child(
                div()
                    .text_size(px(11.))
                    .line_height(px(17.6))
                    .text_color(p.muted)
                    .child(txt),
            );
        }
        for m in cards.iter() {
            let active = self.model_is_active(m);
            let in_use = self.model_in_use(m);
            let busy = dl.as_ref().filter(|(cur, _, _)| cur == &m.id);
            let title = if active {
                format!("{} · 使用中", m.name)
            } else {
                m.name.clone()
            };
            let status = if let Some((_, got, total)) = busy {
                if *total > 0 {
                    format!(
                        "下载中 {}%（{} / {}）",
                        ((*got as f32 / *total as f32) * 100.).min(100.) as u32,
                        crate::models::fmt_bytes(*got),
                        crate::models::fmt_bytes(*total)
                    )
                } else {
                    "下载中…".to_string()
                }
            } else if m.installed {
                format!("已安装 {}", crate::models::fmt_bytes(m.bytes))
            } else if m.part_bytes > 0 {
                format!("已下载 {}，可续传", crate::models::fmt_bytes(m.part_bytes))
            } else {
                "未安装".to_string()
            };
            let src = m
                .source
                .strip_prefix("https://")
                .or_else(|| m.source.strip_prefix("http://"))
                .unwrap_or(&m.source);
            let meta = div()
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
                .child(
                    div()
                        .text_size(px(13.5))
                        .font_weight(FontWeight::BOLD)
                        .line_height(px(20.9))
                        .text_color(p.ink)
                        .child(title),
                )
                .child(
                    div()
                        .mt(px(2.))
                        .text_size(px(12.5))
                        .line_height(px(19.4))
                        .text_color(p.muted)
                        .child(format!("{} · {}", m.desc, status)),
                )
                .child(
                    div()
                        .mt(px(3.))
                        .text_size(px(11.))
                        .line_height(px(17.6))
                        .text_color(p.muted)
                        .child(format!("{} · {}", m.license, src)),
                );

            let mut ops = div().flex().items_center().gap(px(4.)).flex_none();
            if busy.is_some() {
                ops = ops.child(
                    asr_btn(
                        self.rt.motion(),
                        p,
                        format!("{}-cancel", m.id),
                        "取消",
                        false,
                        false,
                    )
                    .id(format!("mdl-cancel-{}", m.id))
                    .on_click(cx.listener({
                        let id = m.id.clone();
                        move |this, _, _, cx| this.model_cancel(&id, cx)
                    })),
                );
            } else {
                if !m.installed {
                    let id = m.id.clone();
                    let dl_label = if m.part_bytes > 0 {
                        "继续下载"
                    } else {
                        "下载"
                    };
                    ops = ops.child(
                        asr_btn(
                            self.rt.motion(),
                            p,
                            format!("{}-dl", m.id),
                            dl_label,
                            true,
                            false,
                        )
                        .id(format!("mdl-dl-{}", m.id))
                        .on_click(
                            cx.listener(move |this, _, _, cx| this.model_download(&id, false, cx)),
                        ),
                    );
                }
                if !active {
                    let id = m.id.clone();
                    let label = if m.installed {
                        "使用"
                    } else {
                        "下载并使用"
                    };
                    ops = ops.child(
                        asr_btn(
                            self.rt.motion(),
                            p,
                            format!("{}-use", m.id),
                            label,
                            false,
                            false,
                        )
                        .id(format!("mdl-use-{}", m.id))
                        .on_click(cx.listener(move |this, _, _, cx| this.model_use(&id, cx))),
                    );
                }
                if m.installed {
                    let open_id = m.id.clone();
                    ops = ops.child(
                        asr_btn(
                            self.rt.motion(),
                            p,
                            format!("{}-dir", m.id),
                            "目录",
                            false,
                            false,
                        )
                        .id(format!("mdl-dir-{}", m.id))
                        .tooltip(crate::ui::tip("在资源管理器里打开模型目录"))
                        .on_click(
                            cx.listener(move |this, _, _, cx| this.model_open_dir(&open_id, cx)),
                        ),
                    );
                    let del_disabled = active || in_use;
                    let del_tip = if active {
                        Some("正在使用，先切到别的模型再删")
                    } else if in_use {
                        Some("有任务正用着这个模型，等它跑完再删")
                    } else {
                        None
                    };
                    let id = m.id.clone();
                    let btn = asr_btn(
                        self.rt.motion(),
                        p,
                        format!("{}-del", m.id),
                        "删除",
                        false,
                        del_disabled,
                    )
                    .id(format!("mdl-del-{}", m.id));
                    let btn = if let Some(tip) = del_tip {
                        btn.tooltip(crate::ui::tip(tip))
                    } else {
                        btn
                    };
                    let btn = if del_disabled {
                        btn
                    } else {
                        btn.on_click(cx.listener(move |this, _, _, cx| {
                            this.request_confirm(
                                crate::state::ui::ConfirmAction::RemoveModel(id.clone()),
                                cx,
                            );
                        }))
                    };
                    ops = ops.child(btn);
                }
            }

            let card = div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(10.))
                .px(px(11.))
                .py(px(9.))
                .rounded(px(8.))
                .border_1()
                .border_color(if active {
                    p.accent.opacity(0.55)
                } else {
                    p.line
                })
                .bg(p.panel2)
                .child(meta)
                .child(ops);
            list = list.child(card);
        }
        out = out.child(list.mt(px(10.)));

        // #asrModelStatus：引擎探测/整集转写状态（真壳空态为空行，有状态才显示）
        let eng = self.rt.asr_engine();
        let (asr_txt, asr_bad) = self.rt.asr_status().clone().unwrap_or_else(|| {
            if eng.ok {
                (format!("引擎就绪 · {}", eng.why), false)
            } else {
                (eng.why.clone(), true)
            }
        });
        out = out.child(
            div()
                .mt(px(8.))
                .text_size(px(11.))
                .line_height(px(17.6))
                .text_color(if asr_bad { p.accent } else { p.muted })
                .child(asr_txt),
        );

        let offline_name = {
            let id = self.model_offline_active();
            let found = self.rt.models().cards.iter().find(|m| m.id == id);
            let base = found.map(|m| m.name.clone()).unwrap_or_else(|| id.clone());
            let missing = found.map(|m| !m.installed).unwrap_or(true);
            if missing {
                format!("{base}（未安装，会先下载） · 整集预转写会用这一档")
            } else {
                format!("{base} · 整集预转写会用这一档")
            }
        };
        out = out.child(
            row(
                p,
                "整集预转写（离线）",
                "独立于实时字幕模型；首次使用会下载，之后整集离线跑，支持断点续转。",
                div()
                    .text_size(px(11.))
                    .line_height(px(17.6))
                    .text_color(p.muted)
                    .child(offline_name),
            )
            .mt(px(16.)),
        );
        out.child(
            div()
                .mt(px(10.))
                .text_size(px(11.))
                .line_height(px(17.6))
                .text_color(p.muted)
                .child(
                    "模型存在 C:\\ProgramData\\MyTranscript\\models，删掉也能在这里重新下载。识别不准时优先换「Whisper Small」，人名和术语的改善比调参数明显。",
                ),
        )
    }

    pub(crate) fn pane_plugins(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let ghost =
            |motion: &crate::motion::Motion, key: &str, label: &str| -> gpui::Stateful<Div> {
                div()
                    .id(format!("plug-{key}"))
                    .h(px(30.))
                    .px(px(10.))
                    .flex()
                    .items_center()
                    .rounded(p.r(if p.sharp { 0. } else { 7. }))
                    .border_1()
                    .border_color(motion.hover_color(format!("set-{label}"), p.line, p.ink))
                    .text_size(px(11.))
                    .text_color(motion.hover_color(format!("set-{label}"), p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(motion.hover_probe(format!("set-{label}"), format!("set-{label}")))
                    .child(label.to_string())
            };
        let import =
            ghost(self.rt.motion(), "in", "导入插件").on_click(cx.listener(|this, _, _, cx| {
                let Some(dir) = pick_dir("选一个插件目录") else {
                    return;
                };
                let files: Vec<String> = std::fs::read_dir(&dir)
                    .map(|rd| {
                        rd.filter_map(|e| e.ok())
                            .map(|e| e.file_name().to_string_lossy().to_string())
                            .filter(|n| {
                                n.ends_with(".json") || n.ends_with(".js") || n.ends_with(".css")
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
            }));
        let open_dir = ghost(self.rt.motion(), "dir", "打开插件目录").on_click(cx.listener(
            |this, _, _, cx| {
                let dir = plugins_dir();
                let _ = std::fs::create_dir_all(&dir);
                let _ = std::process::Command::new("explorer").arg(&dir).spawn();
                this.toast(format!("已打开 {}", dir.display()), cx);
            },
        ));
        let reload = ghost(self.rt.motion(), "reload", "重新加载").on_click(cx.listener(
            |this, _, _, cx| {
                let list = scan_plugins();
                this.toast(
                    format!(
                        "已重新加载：内置插件开关生效；插件目录共 {} 个本机文件",
                        list.len()
                    ),
                    cx,
                );
            },
        ));
        let sample = ghost(self.rt.motion(), "sample", "生成示例插件").on_click(cx.listener(
            |this, _, _, cx| {
                let dir = plugins_dir().join("search-echo");
                let _ = std::fs::create_dir_all(&dir);
                let manifest = "{\n  \"id\": \"search-echo\",\n  \"name\": \"搜索回显示例\",\n  \"version\": \"0.1.0\",\n  \"description\": \"官方示例插件：把当前搜索词显示在页面顶部。\",\n  \"author\": \"MyTranscript\",\n  \"enabled\": false,\n  \"apiVersion\": \"2.2\",\n  \"permissions\": [\"ui.dom\"],\n  \"main\": \"main.js\"\n}\n";
                let main = "// MyTranscript 示例插件：入口文件\nmodule.exports = { activate() {} };\n";
                let ok = std::fs::write(dir.join("plugin.json"), manifest).is_ok()
                    && std::fs::write(dir.join("main.js"), main).is_ok();
                if ok {
                    this.toast("已生成示例插件：plugins/search-echo", cx);
                } else {
                    this.toast("生成示例插件失败（插件目录不可写）", cx);
                }
            },
        ));
        out = out.child(row(
            p,
            "本机插件",
            "桌面版随应用内置若干官方插件，可在这里逐个开关，也可以手动导入第三方插件文件夹；网页版不加载本地插件。插件拥有完整页面与网络权限，只装自己信得过的代码。",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .flex_shrink_0()
                .child(import)
                .child(open_dir)
                .child(reload)
                .child(sample),
        ));
        out = out.child(
            div()
                .mt(px(10.))
                .text_size(px(11.))
                .line_height(px(17.6))
                .text_color(p.muted)
                .child("开关即时生效，启用状态随本机设置一起保存；「重新加载」会重新扫描插件目录里的本机文件。"),
        );

        let plugins: [(&str, &str, &str, &str); 8] = [
            (
                "podcast20",
                "Podcasting 2.0 扩展",
                "v0.1.0 · MyTranscript · 把 feed 里的嘉宾（podcast:person）和替代音源（podcast:alternateEnclosure）显示到单集页，可复制直链。",
                "权限：UI.DOM、PLAYER",
            ),
            (
                "downloads",
                "下载管理",
                "v0.1.0 · MyTranscript · 本机下载、离线队列、分组与清理。",
                "权限：全部（老清单未声明）",
            ),
            (
                "subtitles",
                "字幕",
                "v0.3.0 · MyTranscript · 接管播放器与桌面的全部字幕功能；停用后只保留音频播放。",
                "权限：全部（内置）",
            ),
            (
                "study",
                "学英语",
                "v0.1.0 · MyTranscript · AI 学英语：句子卡、整集总结、复习、生词本与词卡。",
                "权限：全部（内置）",
            ),
            (
                "distill",
                "随手摘录",
                "v0.1.0 · MyTranscript · 听到就摘：把当前句前后一小段收进摘录本，可回跳、可导出。",
                "权限：UI.DOM、STORAGE、PLAYER、MEDIA",
            ),
            (
                "soundbite",
                "片段收藏",
                "v0.1.0 · MyTranscript · 把正在听的 60 秒裁成本机音频片段，留路径可分享。",
                "权限：UI.DOM、STORAGE、PLAYER、MEDIA",
            ),
            (
                "ask",
                "本集问答",
                "v0.2.0 · MyTranscript · 在当前这一集的文字稿里检索并让模型作答。",
                "权限：UI.DOM、PLAYER、LLM",
            ),
            (
                "adscan",
                "广告区间",
                "v0.1.0 · MyTranscript · 用字幕里的赞助句式找出疑似广告区间，可一键跳过。",
                "权限：UI.DOM、STORAGE、PLAYER",
            ),
        ];
        for (i, (id, name, meta, perms)) in plugins.iter().enumerate() {
            let key = format!("plugin:{id}");
            let on = self.module_on(&key);
            let sw = ui::switch(p, on)
                .id(("plug-sw", i))
                .cursor_pointer()
                .on_click(cx.listener({
                    let key = key.clone();
                    let name = name.to_string();
                    move |this, _, _, cx| {
                        let was = this.module_on(&key);
                        let ckey = crate::settings::canonical_module(&key).to_string();
                        if was {
                            if !this
                                .prefs
                                .off_modules()
                                .iter()
                                .any(|m| crate::settings::canonical_module(m) == ckey)
                            {
                                this.prefs.off_modules_mut().push(key.clone());
                            }
                            this.toast(format!("已停用「{name}」。"), cx);
                        } else {
                            this.prefs
                                .off_modules_mut()
                                .retain(|m| crate::settings::canonical_module(m) != ckey);
                            this.toast(format!("已授权并启用「{name}」。"), cx);
                        }
                        this.save();
                        cx.notify();
                    }
                }));
            let pill = |txt: String| {
                div()
                    .px(px(6.))
                    .py(px(2.))
                    .border_1()
                    .border_color(p.line2)
                    .rounded(p.r(if p.sharp { 0. } else { 8. }))
                    .text_size(px(9.))
                    .line_height(px(12.))
                    .font_family(if p.kind == crate::theme::Kind::Console {
                        "Consolas"
                    } else {
                        p.font()
                    })
                    .text_color(p.dim)
                    .child(txt)
            };
            let mut pills1 = div().flex().items_center().gap(px(6.)).mt(px(4.));
            if on {
                pills1 = pills1.child(pill("已授权运行".to_string()));
                let key_rev = key.clone();
                let name_rev = name.to_string();
                pills1 = pills1.child(
                    div()
                        .id(("plug-rev", i))
                        .text_size(px(10.))
                        .text_color(p.muted)
                        .border_b_1()
                        .border_color(p.line2)
                        .cursor_pointer()
                        .child("撤销授权")
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.request_confirm(
                                crate::state::ui::ConfirmAction::RevokePlugin(
                                    key_rev.clone(),
                                    name_rev.clone(),
                                ),
                                cx,
                            );
                        })),
                );
            } else {
                pills1 = pills1.child(pill("已停用".to_string()));
            }
            let row = div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(16.))
                .py(px(10.))
                .border_b_1()
                .border_color(p.line)
                .child(
                    div()
                        .flex_1()
                        .min_w(px(0.))
                        .flex()
                        .flex_col()
                        // 徽标 / 权限 / 授权状态都按内容收缩，不能被 flex_col 默认 stretch 拉成整行边框。
                        .items_start()
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(8.))
                                .child(
                                    div()
                                        .text_size(px(14.))
                                        .font_weight(FontWeight::MEDIUM)
                                        .line_height(px(19.))
                                        .text_color(p.ink)
                                        .child(name.to_string()),
                                )
                                .child(pill(id.to_string())),
                        )
                        .child(
                            div()
                                .mt(px(3.))
                                .overflow_hidden()
                                .whitespace_nowrap()
                                .text_size(px(9.5))
                                .line_height(px(13.))
                                .font_family(p.font())
                                .text_color(p.muted)
                                .child(meta.to_string()),
                        )
                        .child(pills1)
                        .child(
                            div()
                                .mt(px(4.))
                                .child(pill("未签名（首次启用需授权）".to_string())),
                        )
                        .child(div().mt(px(4.)).child(pill(perms.to_string()))),
                )
                .child(sw);
            out = out.child(row);
        }
        out
    }
}
