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
        .text_size(crate::ui::fs(11.))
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
    /// 「开发者选项」：把转写模型、插件平台和本地 MCP 收在一处，主菜单不再满屏工程术语。
    pub(crate) fn pane_dev(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        div()
            .flex()
            .flex_col()
            .child(self.pane_models(p, cx))
            .child(div().mt(px(26.)).child(section(p, "插件", "")))
            .child(self.pane_plugins(p, cx))
            .child(div().mt(px(26.)).child(section(p, "AI 客户端接入", "")))
            .child(self.mcp_row(p, cx))
    }

    /// 「AI 学英语」pane：7 家服务商 + 地址 / Key / 模型 + 拉模型列表 + 测试连接 + 讲解语言。
    pub(crate) fn pane_study(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(p, Pick::AiProvider, cx));
        out = out.child(self.input_setting_row(
            p,
            crate::form::Field::AiBase,
            "AI 接口地址",
            "",
            "https://api.openai.com/v1",
            174.,
            cx,
        ));
        out = out.child(self.input_setting_row(
            p,
            crate::form::Field::AiKey,
            "API Key",
            "",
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
            "",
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
                    .text_size(crate::ui::fs(10.5))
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
                        .text_size(crate::ui::fs(10.5))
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
            "",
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
                .text_size(crate::ui::fs(12.5))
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

        out.child(note(p, ""))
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
        out = out.child(row(p, "本机识别模型", "", import));

        let mut list = div().flex().flex_col().gap(px(8.));
        if let Some(txt) = free_line {
            list = list.child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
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
            let meta = div()
                .flex()
                .flex_col()
                .flex_1()
                .min_w(px(0.))
                .child(
                    div()
                        .text_size(crate::ui::fs(13.5))
                        .font_weight(FontWeight::BOLD)
                        .line_height(crate::ui::fs(20.9))
                        .text_color(p.ink)
                        .child(title),
                )
                .child(
                    div()
                        .mt(px(2.))
                        .text_size(crate::ui::fs(12.))
                        .line_height(crate::ui::fs(18.))
                        .text_color(p.muted)
                        .child(status),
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
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(17.6))
                .text_color(if asr_bad { p.accent } else { p.muted })
                .child(asr_txt),
        );

        let offline_name = {
            let id = self.model_offline_active();
            let found = self.rt.models().cards.iter().find(|m| m.id == id);
            let base = found.map(|m| m.name.clone()).unwrap_or_else(|| id.clone());
            let missing = found.map(|m| !m.installed).unwrap_or(true);
            if missing {
                format!("{base}（未安装）")
            } else {
                base
            }
        };
        out = out.child(
            row(
                p,
                "整集预转写（离线）",
                "",
                div()
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
                    .text_color(p.muted)
                    .child(offline_name),
            )
            .mt(px(16.)),
        );
        out.child(
            div()
                .mt(px(10.))
                .text_size(crate::ui::fs(11.))
                .line_height(crate::ui::fs(17.6))
                .text_color(p.muted)
                .child(""),
        )
    }

    pub(crate) fn pane_plugins(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        use crate::services::plugins as ps;
        use mt_plugin_manager::{Permission, PluginSummary};

        let mut out = div().flex().flex_col();
        let motion = self.rt.motion();

        let action_btn = |key: String, label: &str, primary: bool, disabled: bool| {
            asr_btn(motion, p, key.clone(), label, primary, disabled).id(key)
        };
        let pill = |txt: String| {
            div()
                .px(px(6.))
                .py(px(2.))
                .border_1()
                .border_color(p.line2)
                .rounded(p.r(if p.sharp { 0. } else { 8. }))
                .text_size(crate::ui::fs(9.))
                .line_height(crate::ui::fs(12.))
                .font_family(if p.kind == crate::theme::Kind::Console {
                    "Consolas"
                } else {
                    p.font()
                })
                .text_color(p.dim)
                .child(txt)
        };

        // ── 顶栏：宿主状态与全局动作 ─────────────────────────────────────
        let start_result = ps::start();
        let host_on = ps::host_running();
        let panel = ps::panel_snapshot();
        let summaries: Vec<PluginSummary> = match &start_result {
            Ok(manager) => manager.list_plugins(),
            Err(_) => Vec::new(),
        };
        let sample_installed = summaries.iter().any(|s| s.id == "archive-audio");
        let music_installed = summaries.iter().any(|s| s.music_home);

        let mut controls = div().flex().items_center().gap(px(8.)).flex_shrink_0();
        if !music_installed {
            controls = controls.child(
                action_btn("plug-music-home".into(), "安装音乐首页", true, false).on_click(
                    cx.listener(|this, _, _, cx| {
                        match crate::services::plugins::install_music_home_sample() {
                            Ok(s) => {
                                this.toast(format!("已安装「{}」，启用前请确认权限", s.name), cx)
                            }
                            Err(e) => this.toast(e, cx),
                        }
                        cx.notify();
                    }),
                ),
            );
        }
        if !sample_installed {
            controls = controls.child(
                action_btn("plug-sample".into(), "安装示例音源", true, false).on_click(
                    cx.listener(|this, _, _, cx| {
                        match crate::services::plugins::install_sample() {
                            Ok(s) => {
                                this.toast(format!("已安装「{}」，启用前请确认权限", s.name), cx)
                            }
                            Err(e) => this.toast(e, cx),
                        }
                        cx.notify();
                    }),
                ),
            );
        }
        controls = controls.child(
            action_btn("plug-install".into(), "安装本地插件", false, false).on_click(cx.listener(
                |this, _, _, cx| {
                    let Some(dir) = rfd::FileDialog::new()
                        .set_title("选择插件包目录（包含 manifest.json）")
                        .pick_folder()
                    else {
                        return;
                    };
                    if let Err(e) = crate::services::plugins::install_from_dir(&dir) {
                        this.toast(e, cx);
                    } else {
                        this.toast("插件已安装，启用前请确认权限", cx);
                    }
                    cx.notify();
                },
            )),
        );
        controls = controls.child(
            action_btn("plug-zip".into(), "导入 ZIP", false, false).on_click(cx.listener(
                |this, _, _, cx| {
                    let Some(zip) = rfd::FileDialog::new()
                        .set_title("选择插件包（.zip）")
                        .add_filter("插件包", &["zip"])
                        .pick_file()
                    else {
                        return;
                    };
                    match crate::services::plugins::install_from_zip(&zip) {
                        Ok(s) => this.toast(format!("已安装「{}」，启用前请确认权限", s.name), cx),
                        Err(e) => this.toast(e, cx),
                    }
                    cx.notify();
                },
            )),
        );
        controls = controls.child(
            action_btn("plug-lx".into(), "导入洛雪脚本", false, false).on_click(cx.listener(
                |this, _, _, cx| {
                    let Some(script) = rfd::FileDialog::new()
                        .set_title("选择洛雪音源脚本（.js）")
                        .add_filter("洛雪音源脚本", &["js", "mjs"])
                        .pick_file()
                    else {
                        return;
                    };
                    match crate::services::plugins::install_lx_script(&script) {
                        Ok(s) => this.toast(format!("已安装「{}」，启用前请确认权限", s.name), cx),
                        Err(e) => this.toast(e, cx),
                    }
                    cx.notify();
                },
            )),
        );
        controls = controls.child(
            action_btn("plug-audio".into(), "打开音源页", false, false)
                .on_click(cx.listener(|this, _, _, cx| this.go(crate::app::Page::Audio, cx))),
        );
        controls = controls.child(
            action_btn("plug-restart".into(), "重启宿主", false, !host_on).on_click(cx.listener(
                |this, _, _, cx| match crate::services::plugins::restart_host() {
                    Ok(()) => this.toast("插件宿主已重启", cx),
                    Err(e) => this.toast(e, cx),
                },
            )),
        );
        controls = controls.child(
            action_btn("plug-dir".into(), "打开目录", false, false).on_click(cx.listener(
                |this, _, _, cx| match crate::services::plugins::open_dir() {
                    Ok(dir) => this.toast(format!("已打开 {}", dir.display()), cx),
                    Err(e) => this.toast(e, cx),
                },
            )),
        );

        out = out.child(row(
            p,
            "插件平台",
            if host_on {
                "宿主运行中 · 插件在独立进程运行，权限逐项授予"
            } else {
                "宿主未运行"
            },
            controls,
        ));

        if let Err(ref error) = start_result {
            out = out.child(
                div()
                    .mt(px(12.))
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
                    .text_color(p.accent_ink)
                    .child(error.to_string()),
            );
        }
        if let Some(error) = panel.error.or_else(ps::taken_error) {
            out = out.child(
                div()
                    .mt(px(12.))
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
                    .text_color(p.accent_ink)
                    .child(error),
            );
        }
        if summaries.is_empty() && start_result.is_ok() {
            out = out.child(
                div()
                    .mt(px(12.))
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
                    .text_color(p.muted)
                    .child("尚未安装插件。可安装示例音源，或选择包含 manifest.json 的插件包目录。"),
            );
        }

        for summary in &summaries {
            let id = summary.id.clone();
            let perms: Vec<Permission> = summary.permissions.clone();
            let is_confirming = panel.confirming.as_deref() == Some(id.as_str());

            let mut head = div()
                .flex()
                .items_center()
                .gap(px(8.))
                .flex_wrap()
                .child(
                    div()
                        .text_size(crate::ui::fs(14.))
                        .font_weight(FontWeight::MEDIUM)
                        .line_height(crate::ui::fs(19.))
                        .text_color(p.ink)
                        .child(format!("{} {}", summary.name, summary.version)),
                )
                .child(pill(id.clone()));
            let mut status = div()
                .flex()
                .items_center()
                .gap(px(6.))
                .mt(px(6.))
                .flex_wrap();
            if summary.enabled {
                status = status.child(pill("已启用".into()));
                status = status.child(pill(
                    if summary.loaded {
                        "运行中"
                    } else {
                        "未加载"
                    }
                    .into(),
                ));
                if !summary.healthy {
                    status = status.child(pill("异常".into()));
                }
            } else {
                status = status.child(pill("已停用".into()));
            }
            let sig_pill = match summary.signature_status.as_str() {
                "trusted" => {
                    let label = if summary.signature_key_id.is_empty() {
                        "已验证".to_string()
                    } else {
                        format!("已验证 · {}", summary.signature_key_id)
                    };
                    pill(label)
                }
                "untrusted" => pill("公钥不受信".into()),
                _ => pill("未签名".into()),
            };
            head = head.child(sig_pill);
            if !summary.author.is_empty() {
                head = head.child(pill(format!("作者 {}", summary.author)));
            }
            if !summary.description.is_empty() {
                status = status.child(pill(summary.description.clone()));
            }
            if !summary.granted_permissions.is_empty() {
                let granted = summary
                    .granted_permissions
                    .iter()
                    .map(|perm| ps::permission_label(*perm))
                    .collect::<Vec<_>>()
                    .join("、");
                status = status.child(pill(format!("已授权：{granted}")));
            }
            if let Some(error) = &summary.last_error {
                status = status.child(pill(format!("最近错误：{error}")));
            }

            let mut actions = div().flex().items_center().gap(px(8.)).flex_shrink_0();
            if summary.enabled {
                let disable_id = id.clone();
                actions = actions.child(
                    action_btn(format!("plug-off-{id}"), "停用", false, false).on_click(
                        cx.listener(move |this, _, _, cx| {
                            match crate::services::plugins::disable(&disable_id) {
                                Ok(()) => this.toast("插件已停用", cx),
                                Err(e) => this.toast(e, cx),
                            }
                            cx.notify();
                        }),
                    ),
                );
            } else {
                let enable_id = id.clone();
                let enable_perms = perms.clone();
                actions = actions.child(
                    action_btn(format!("plug-on-{id}"), "启用", true, false).on_click(cx.listener(
                        move |this, _, _, cx| {
                            if enable_perms.is_empty() {
                                match crate::services::plugins::enable(&enable_id, &[]) {
                                    Ok(()) => this.toast("插件已启用", cx),
                                    Err(e) => this.toast(e, cx),
                                }
                            } else {
                                crate::services::plugins::begin_confirm(&enable_id, &enable_perms);
                            }
                            cx.notify();
                        },
                    )),
                );
            }
            let uninstall_id = id.clone();
            actions = actions.child(
                action_btn(format!("plug-del-{id}"), "卸载", false, false).on_click(cx.listener(
                    move |this, _, _, cx| {
                        match crate::services::plugins::uninstall(&uninstall_id) {
                            Ok(()) => this.toast("插件与数据已卸载", cx),
                            Err(e) => this.toast(e, cx),
                        }
                        cx.notify();
                    },
                )),
            );

            let row_el = div()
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
                        .items_start()
                        .child(head)
                        .child(status),
                )
                .child(actions);
            out = out.child(row_el);

            // 启用前逐项确认权限：默认全不勾选，全部勾选后才允许启用。
            if is_confirming {
                let mut grant = div()
                    .flex()
                    .flex_col()
                    .gap(px(6.))
                    .py(px(10.))
                    .border_b_1()
                    .border_color(p.line)
                    .child(
                        div()
                            .text_size(crate::ui::fs(11.))
                            .line_height(crate::ui::fs(17.6))
                            .text_color(p.ink)
                            .child(format!("启用「{}」需要授予以下权限：", summary.name)),
                    );
                for perm in &perms {
                    let checked = panel.checked.contains(perm);
                    let perm_key = *perm;
                    let perm_label = ps::permission_label(perm_key);
                    let high = if perm_key.is_high_risk() {
                        "（高风险）"
                    } else {
                        ""
                    };
                    grant = grant.child(
                        div()
                            .id(format!("plug-perm-{id}-{}", perm_key.as_str()))
                            .flex()
                            .items_center()
                            .gap(px(8.))
                            .cursor_pointer()
                            .text_size(crate::ui::fs(11.))
                            .line_height(crate::ui::fs(17.6))
                            .text_color(if checked { p.ink } else { p.muted })
                            .child(if checked { "☑" } else { "☐" })
                            .child(format!("{perm_label}{high} · {}", perm_key.as_str()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                crate::services::plugins::toggle_checked(perm_key);
                                cx.notify();
                                let _ = this;
                            })),
                    );
                }
                let all_checked = ps::all_checked(&perms);
                let confirm_id = id.clone();
                let confirm_perms = perms.clone();
                let cancel_id = id.clone();
                grant = grant.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.))
                        .mt(px(4.))
                        .child(
                            action_btn(
                                format!("plug-confirm-{id}"),
                                "确认授予并启用",
                                true,
                                !all_checked,
                            )
                            .on_click(cx.listener(
                                move |this, _, _, cx| {
                                    if !crate::services::plugins::all_checked(&confirm_perms) {
                                        return;
                                    }
                                    match crate::services::plugins::enable(
                                        &confirm_id,
                                        &confirm_perms,
                                    ) {
                                        Ok(()) => this.toast("权限已授予，插件已启用", cx),
                                        Err(e) => this.toast(e, cx),
                                    }
                                    cx.notify();
                                },
                            )),
                        )
                        .child(
                            action_btn(format!("plug-cancel-{id}"), "取消", false, false).on_click(
                                cx.listener(move |this, _, _, cx| {
                                    crate::services::plugins::cancel_confirm();
                                    cx.notify();
                                    let _ = (&this, &cancel_id);
                                }),
                            ),
                        ),
                );
                out = out.child(grant);
            }
        }

        let slot_mounts = ps::slot_mounts("settings.plugins");
        if !slot_mounts.is_empty() {
            let mut slot_box = div().mt(px(18.)).flex().flex_col().gap(px(8.)).child(
                div()
                    .text_size(crate::ui::fs(12.5))
                    .font_weight(FontWeight::SEMIBOLD)
                    .line_height(crate::ui::fs(17.5))
                    .text_color(p.ink)
                    .child("插件插槽"),
            );
            for mount in &slot_mounts {
                slot_box = slot_box.child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(6.))
                        .child(pill(format!("{} · settings.plugins", mount.plugin_name)))
                        .child(plugin_ui_node(p, &mount.tree, &mount.plugin_id, cx)),
                );
            }
            out = out.child(slot_box);
        }

        // 签名信任策略与受信公钥管理。
        let (trusted_keys, require_sig) = ps::trust_policy();
        out = out.child(
            div()
                .mt(px(18.))
                .text_size(crate::ui::fs(12.5))
                .font_weight(FontWeight::SEMIBOLD)
                .line_height(crate::ui::fs(17.5))
                .text_color(p.ink)
                .child("签名信任"),
        );
        let require_sw = ui::switch(p, require_sig)
            .id("plug-require-sig")
            .cursor_pointer()
            .on_click(cx.listener(|this, _, _, cx| {
                let (_, cur) = crate::services::plugins::trust_policy();
                match crate::services::plugins::set_require_signature(!cur) {
                    Ok(()) => this.toast(
                        if !cur {
                            "已要求插件包签名"
                        } else {
                            "已允许未签名插件包"
                        },
                        cx,
                    ),
                    Err(e) => this.toast(e, cx),
                }
                cx.notify();
            }));
        let trust_head = div()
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
                    .flex()
                    .flex_col()
                    .items_start()
                    .child(
                        div()
                            .text_size(crate::ui::fs(13.))
                            .font_weight(FontWeight::MEDIUM)
                            .line_height(crate::ui::fs(18.))
                            .text_color(p.ink)
                            .child("要求插件包签名"),
                    )
                    .child(pill("安装时校验 Ed25519 签名".into())),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .child(
                        action_btn("plug-import-key".into(), "导入公钥", false, false).on_click(
                            cx.listener(|this, _, _, cx| {
                                let Some(path) = rfd::FileDialog::new()
                                    .set_title("选择公钥文件（64 位十六进制或 signature.json）")
                                    .add_filter("公钥", &["json", "txt", "pub"])
                                    .pick_file()
                                else {
                                    return;
                                };
                                match crate::services::plugins::add_trusted_key_file(&path) {
                                    Ok(key) => {
                                        this.toast(format!("已加入受信公钥 {}", &key[..8]), cx)
                                    }
                                    Err(e) => this.toast(e, cx),
                                }
                                cx.notify();
                            }),
                        ),
                    )
                    .child(require_sw),
            );
        out = out.child(trust_head);
        if trusted_keys.is_empty() {
            out = out.child(
                div()
                    .py(px(8.))
                    .text_size(crate::ui::fs(11.))
                    .line_height(crate::ui::fs(17.6))
                    .text_color(p.muted)
                    .child("尚未添加受信公钥。"),
            );
        }
        for (i, key) in trusted_keys.iter().enumerate() {
            let short = format!(
                "{}…{}",
                &key[..8.min(key.len())],
                &key[key.len().saturating_sub(8)..]
            );
            let key_owned = key.clone();
            out = out.child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .gap(px(16.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line)
                    .child(pill(short))
                    .child(
                        action_btn(format!("plug-key-del-{i}"), "移除", false, false).on_click(
                            cx.listener(move |this, _, _, cx| {
                                match crate::services::plugins::remove_trusted_key(&key_owned) {
                                    Ok(()) => this.toast("已移除受信公钥", cx),
                                    Err(e) => this.toast(e, cx),
                                }
                                cx.notify();
                            }),
                        ),
                    ),
            );
        }

        // 保留内置功能模块开关，旧模块偏好继续生效。
        let plugins: [(&str, &str); 8] = [
            ("podcast20", "Podcasting 2.0 扩展"),
            ("downloads", "下载管理"),
            ("subtitles", "字幕"),
            ("study", "学英语"),
            ("distill", "随手摘录"),
            ("soundbite", "片段收藏"),
            ("ask", "本集问答"),
            ("adscan", "广告区间"),
        ];
        out = out.child(
            div()
                .mt(px(18.))
                .text_size(crate::ui::fs(12.5))
                .font_weight(FontWeight::SEMIBOLD)
                .line_height(crate::ui::fs(17.5))
                .text_color(p.ink)
                .child("内置功能模块"),
        );
        for (i, (mid, name)) in plugins.iter().enumerate() {
            let key = format!("plugin:{mid}");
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
                            this.toast(format!("已启用「{name}」。"), cx);
                        }
                        this.save();
                        cx.notify();
                    }
                }));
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
                        .items_start()
                        .child(
                            div()
                                .text_size(crate::ui::fs(13.))
                                .font_weight(FontWeight::MEDIUM)
                                .line_height(crate::ui::fs(18.))
                                .text_color(p.ink)
                                .child(name.to_string()),
                        )
                        .child(pill(mid.to_string())),
                )
                .child(sw);
            out = out.child(row);
        }
        out
    }
}

pub(crate) fn plugin_ui_node(
    p: &Palette,
    node: &mt_plugin_manager::UiNode,
    plugin_id: &str,
    cx: &mut Context<AppState>,
) -> Div {
    use mt_plugin_manager::UiComponent;
    let prop = |key: &str| -> String {
        node.props
            .get(key)
            .and_then(|v| v.as_str())
            .unwrap_or_default()
            .to_string()
    };
    match node.component {
        UiComponent::Text => div()
            .text_size(crate::ui::fs(12.))
            .line_height(crate::ui::fs(18.))
            .text_color(p.ink)
            .child(prop("text")),
        UiComponent::Button | UiComponent::IconButton => {
            let label = {
                let l = prop("label");
                if l.is_empty() { prop("text") } else { l }
            };
            let primary = prop("variant") == "primary";
            let node_id = {
                let id = prop("id");
                if id.is_empty() { label.clone() } else { id }
            };
            let event_id = format!("plug-node-{plugin_id}-{node_id}");
            let event = serde_json::json!({
                "component": node.component.as_str(),
                "nodeId": node_id,
                "event": "click",
                "action": prop("action"),
            });
            let plugin = plugin_id.to_string();
            div().child(
                div()
                    .id(event_id)
                    .px(px(10.))
                    .h(px(28.))
                    .flex()
                    .items_center()
                    .rounded(p.r(if p.sharp { 0. } else { 7. }))
                    .border_1()
                    .border_color(if primary { p.accent } else { p.line2 })
                    .text_size(crate::ui::fs(11.))
                    .text_color(if primary { p.on_accent } else { p.ink })
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Err(error) =
                            crate::services::plugins::dispatch_ui_event(&plugin, event.clone())
                        {
                            this.toast(error, cx);
                        }
                        cx.notify();
                    }))
                    .child(label)
                    .into_any_element(),
            )
        }
        UiComponent::Row => {
            let mut d = div().flex().items_center().gap(px(8.));
            for child in &node.children {
                d = d.child(plugin_ui_node(p, child, plugin_id, cx));
            }
            d
        }
        UiComponent::List
        | UiComponent::ListItem
        | UiComponent::Page
        | UiComponent::Section
        | UiComponent::Stack => {
            let mut d = div().flex().flex_col().gap(px(4.));
            if node.component == UiComponent::Page {
                d = d.gap(px(8.));
            }
            for child in &node.children {
                d = d.child(plugin_ui_node(p, child, plugin_id, cx));
            }
            d
        }
        UiComponent::Badge => div()
            .px(px(6.))
            .py(px(2.))
            .rounded(p.r(if p.sharp { 0. } else { 8. }))
            .border_1()
            .border_color(p.line2)
            .text_size(crate::ui::fs(9.))
            .text_color(p.dim)
            .child(prop("label")),
        UiComponent::Image => {
            let alt = prop("alt");
            div()
                .text_size(crate::ui::fs(11.))
                .text_color(p.muted)
                .child(if alt.is_empty() {
                    "[图片]".into()
                } else {
                    alt
                })
        }
        UiComponent::Progress => {
            let ratio = node
                .props
                .get("value")
                .and_then(|v| v.as_f64())
                .unwrap_or(0.0)
                .clamp(0.0, 1.0) as f32;
            let label = prop("label");
            let mut d = div().flex().flex_col().gap(px(4.));
            if !label.is_empty() {
                d = d.child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                );
            }
            d.child(
                div()
                    .w(px(160.))
                    .h(px(5.))
                    .rounded(px(999.))
                    .bg(p.line)
                    .child(
                        div()
                            .w(px(160. * ratio))
                            .h(px(5.))
                            .rounded(px(999.))
                            .bg(p.accent),
                    ),
            )
        }
        UiComponent::Slider => {
            let ratio = node
                .props
                .get("value")
                .and_then(|v| v.as_f64())
                .unwrap_or(0.0)
                .clamp(0.0, 1.0) as f32;
            let label = {
                let l = prop("label");
                if l.is_empty() { prop("value") } else { l }
            };
            div()
                .flex()
                .flex_col()
                .gap(px(4.))
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                )
                .child(
                    div()
                        .w(px(160.))
                        .h(px(4.))
                        .rounded(px(999.))
                        .bg(p.line)
                        .child(
                            div()
                                .w(px(160. * ratio))
                                .h(px(4.))
                                .rounded(px(999.))
                                .bg(p.accent),
                        ),
                )
        }
        UiComponent::Switch => {
            let on = node
                .props
                .get("checked")
                .or_else(|| node.props.get("value"))
                .and_then(|v| v.as_bool())
                .unwrap_or(false);
            let label = prop("label");
            let switch_id = {
                let id = prop("id");
                let suffix = if id.is_empty() { label.clone() } else { id };
                format!("plug-switch-{plugin_id}-{suffix}")
            };
            let track = div().child(
                div()
                    .id(switch_id)
                    .w(px(28.))
                    .h(px(16.))
                    .rounded(px(999.))
                    .bg(if on { p.accent } else { p.line2 })
                    .flex()
                    .items_center()
                    .px(px(2.))
                    .cursor_pointer()
                    .on_click({
                        let plugin = plugin_id.to_string();
                        let node_id = {
                            let id = prop("id");
                            if id.is_empty() { label.clone() } else { id }
                        };
                        let event = serde_json::json!({
                            "component": "switch",
                            "nodeId": node_id,
                            "event": "change",
                            "value": !on,
                        });
                        cx.listener(move |this, _, _, cx| {
                            if let Err(error) =
                                crate::services::plugins::dispatch_ui_event(&plugin, event.clone())
                            {
                                this.toast(error, cx);
                            }
                            cx.notify();
                        })
                    })
                    .child(
                        div()
                            .w(px(12.))
                            .h(px(12.))
                            .rounded(px(999.))
                            .bg(p.on_accent),
                    )
                    .into_any_element(),
            );
            div().flex().items_center().gap(px(8.)).child(track).child(
                div()
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.ink)
                    .child(label),
            )
        }
        UiComponent::TextField => {
            let value = prop("value");
            let placeholder = prop("placeholder");
            let label = prop("label");
            let shown = if value.is_empty() { placeholder } else { value };
            let mut d = div().flex().flex_col().gap(px(4.));
            if !label.is_empty() {
                d = d.child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                );
            }
            d.child(
                div()
                    .w(px(180.))
                    .h(px(28.))
                    .px(px(8.))
                    .flex()
                    .items_center()
                    .rounded(p.r(if p.sharp { 0. } else { 7. }))
                    .border_1()
                    .border_color(p.line2)
                    .text_size(crate::ui::fs(11.))
                    .text_color(p.ink)
                    .child(shown),
            )
        }
        UiComponent::Select => {
            let value = prop("value");
            let label = prop("label");
            let shown = if value.is_empty() {
                label.clone()
            } else {
                value
            };
            div()
                .flex()
                .flex_col()
                .gap(px(4.))
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                )
                .child(
                    div()
                        .w(px(180.))
                        .h(px(28.))
                        .px(px(8.))
                        .flex()
                        .items_center()
                        .justify_between()
                        .rounded(p.r(if p.sharp { 0. } else { 7. }))
                        .border_1()
                        .border_color(p.line2)
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.ink)
                        .child(shown)
                        .child(
                            div()
                                .text_size(crate::ui::fs(9.))
                                .text_color(p.muted)
                                .child("▾"),
                        ),
                )
        }
        UiComponent::Spacer => div().h(px(4.)),
    }
}
