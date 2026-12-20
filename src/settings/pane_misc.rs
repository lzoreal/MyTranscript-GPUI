//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::Palette;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_auto(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(p, Pick::Refresh, cx));
        let auto_dl = self.prefs.auto_download();
        out = out.child(self.toggle_row(p, Togg::AutoDownload, auto_dl, cx));
        out = out.child(self.pick_row(p, Pick::AutoCount, cx));
        let del_played = self.prefs.auto_delete_played();
        out = out.child(if auto_dl {
            self.toggle_row(p, Togg::AutoDeletePlayed, del_played, cx)
        } else {
            self.toggle_row_disabled(p, Togg::AutoDeletePlayed, del_played)
        });
        let del_queue = self.prefs.auto_delete_not_in_queue();
        out = out.child(if auto_dl {
            self.toggle_row(p, Togg::AutoDeleteNotInQueue, del_queue, cx)
        } else {
            self.toggle_row_disabled(p, Togg::AutoDeleteNotInQueue, del_queue)
        });
        let keep_fav = self.prefs.auto_keep_favorites();
        out = out.child(if auto_dl {
            self.toggle_row(p, Togg::AutoKeepFavorites, keep_fav, cx)
        } else {
            self.toggle_row_disabled(p, Togg::AutoKeepFavorites, keep_fav)
        });
        out = out.child(self.pick_row(p, Pick::AutoCap, cx));
        let notify = self.prefs.auto_notify();
        out = out.child(self.toggle_row(p, Togg::AutoNotify, notify, cx));

        let busy = self.busy(crate::events::Task::Feed) || !self.rt.pending_feeds().is_empty();
        let last = self.prefs.last_refresh_at();
        let inbox_n = self.library.episodes().len();
        let status = if busy {
            "正在刷新…".to_string()
        } else if last > 0 {
            let ago_ms = crate::app::AppState::now_ms().saturating_sub(last);
            let mins = ago_ms / 60_000;
            let ago = if mins < 1 {
                "刚刚".to_string()
            } else if mins < 60 {
                format!("{mins} 分钟前")
            } else if mins < 1440 {
                format!("{} 小时前", mins / 60)
            } else {
                format!("{} 天前", mins / 1440)
            };
            format!("上次刷新：{ago} · 收件箱 {inbox_n} 集")
        } else {
            format!("尚未刷新 · 收件箱 {inbox_n} 集")
        };
        let refresh_ctl = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .child(
                div()
                    .id("auto-status")
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(status),
            )
            .child(
                div()
                    .id("refresh-now")
                    .px(px(12.))
                    .py(px(7.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color("set-立即刷新", p.line, p.ink))
                    .text_size(px(11.5))
                    .text_color(self.rt.motion().hover_color("set-立即刷新", p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(self.rt.motion().hover_probe("set-立即刷新", "set-立即刷新"))
                    .child(if busy { "刷新中…" } else { "立即刷新" })
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.refresh_subscriptions_now(cx);
                    })),
            );
        out = out.child(row(p, "立即刷新", "手动检查所有订阅的新单集", refresh_ctl));
        out.child(note(
            p,
            "新单集先进入「收件箱」；自动清理不会动正在播放的单集。",
        ))
    }

    pub(crate) fn pane_rss(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(
            div()
                .flex()
                .gap(px(8.))
                .mb(px(14.))
                .child(
                    div()
                        .id("rss-add")
                        .h(px(36.))
                        .px(px(14.))
                        .flex()
                        .items_center()
                        .rounded(p.r(6.))
                        .bg(p.accent)
                        .text_color(p.on_accent)
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .cursor_pointer()
                        .child("＋ 添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.sheet_mut() = Some(crate::app::Sheet::AddRss);
                            cx.notify();
                        })),
                )
                .child(
                    div()
                        .id("opml-in")
                        .h(px(36.))
                        .px(px(14.))
                        .flex()
                        .items_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(self.rt.motion().hover_color(
                            "set-⇧ OPML 导入",
                            p.line,
                            p.ink,
                        ))
                        .text_size(px(11.5))
                        .text_color(
                            self.rt
                                .motion()
                                .hover_color("set-⇧ OPML 导入", p.muted, p.ink),
                        )
                        .cursor_pointer()
                        .relative()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe("set-⇧ OPML 导入", "set-⇧ OPML 导入"),
                        )
                        .child("⇧ OPML 导入")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    div()
                        .id("opml-out")
                        .h(px(36.))
                        .px(px(14.))
                        .flex()
                        .items_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(self.rt.motion().hover_color(
                            "set-⇩ OPML 导出",
                            p.line,
                            p.ink,
                        ))
                        .text_size(px(11.5))
                        .text_color(
                            self.rt
                                .motion()
                                .hover_color("set-⇩ OPML 导出", p.muted, p.ink),
                        )
                        .cursor_pointer()
                        .relative()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe("set-⇩ OPML 导出", "set-⇩ OPML 导出"),
                        )
                        .child("⇩ OPML 导出")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                ),
        );

        // 订阅清单：按真壳 renderSettings 的 `#settingsSubs` 结构渲染 `.ep-row`
        // （标题 + 大写 feed 地址 + 内置/站外 pill + ✕ 移除）。
        let mut subs: Vec<(String, String, String, bool)> = Vec::new();
        for s in self.library.catalog().shows.iter() {
            if !self.library.subscribed().contains(&s.slug) {
                continue;
            }
            let url = if s.feed.is_empty() {
                "仅保存链接".to_string()
            } else if s.feed.starts_with("http://") || s.feed.starts_with("https://") {
                s.feed.clone()
            } else {
                // 真壳桌面端 `absoluteUrl(feed)` 以 Tauri 本地源为 base，内置 feed 显示为
                // `http://tauri.localhost/<相对路径>`；这里只影响设置页展示口径。
                format!("http://tauri.localhost/{}", s.feed.trim_start_matches('/'))
            };
            subs.push((s.slug.clone(), s.name.clone(), url, true));
        }
        for c in self.library.custom().iter() {
            let key = c.slug();
            if !self.library.subscribed().contains(&key) {
                continue;
            }
            let url = if c.feed.is_empty() {
                "仅保存链接".to_string()
            } else {
                crate::app::show_absolute_feed(&c.feed)
            };
            subs.push((key, c.name.clone(), url, false));
        }
        if subs.is_empty() {
            out = out.child(
                div()
                    .py(px(10.))
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child("还没有订阅。"),
            );
        }
        for (i, (key, title, url, builtin)) in subs.iter().enumerate() {
            let key_rm = key.clone();
            let pill = div()
                .px(px(7.))
                .py(px(3.))
                .rounded(p.r(if p.sharp { 0. } else { 8. }))
                .border_1()
                .border_color(p.line2)
                .text_size(px(11.))
                .line_height(px(11.))
                .font_family(if p.kind == crate::theme::Kind::Console {
                    "Consolas"
                } else {
                    p.font()
                })
                .text_color(p.dim)
                .child(ui::tracked(if *builtin { "内置" } else { "站外" }));
            let rm = div()
                .id(("sub-rm", i))
                .size(px(32.))
                .flex()
                .items_center()
                .justify_center()
                .rounded(p.r(if p.sharp { 0. } else { 6. }))
                .cursor_pointer()
                .relative()
                .child(self.rt.motion().hover_wash(
                    format!("sub-rm-{i}"),
                    gpui::Hsla::from(p.wash()),
                    p.r(8.),
                ))
                .child(crate::icons::icon(
                    "x",
                    12.,
                    gpui::Rgba::from(self.rt.motion().hover_color(
                        format!("sub-rm-{i}"),
                        p.muted,
                        p.ink,
                    )),
                ))
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.request_confirm(
                        crate::state::ui::ConfirmAction::RemoveSubscription(key_rm.clone()),
                        cx,
                    );
                }));
            out = out.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(8.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .child(
                                div()
                                    .text_size(px(15.))
                                    .font_weight(FontWeight::MEDIUM)
                                    .line_height(px(20.))
                                    .text_color(p.ink)
                                    .child(title.clone()),
                            )
                            .child(
                                div()
                                    .mt(px(4.))
                                    .overflow_hidden()
                                    .whitespace_nowrap()
                                    .text_size(px(11.))
                                    .line_height(px(16.))
                                    .text_color(p.muted)
                                    .child(url.clone()),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .flex_shrink_0()
                            .child(pill)
                            .child(rm),
                    ),
            );
        }
        out = out.child(
            row(
                p,
                "订阅健康检查",
                "检查失效、重复和超过 90 天没更新的 feed",
                div()
                    .id("sub-health")
                    .flex()
                    .items_center()
                    .h(px(30.))
                    .px(px(12.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color("set-检查", p.line, p.ink))
                    .text_size(px(11.5))
                    .text_color(self.rt.motion().hover_color("set-检查", p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(self.rt.motion().hover_probe("set-检查", "set-检查"))
                    .child("检查")
                    .on_click(cx.listener(|this, _, _, cx| this.check_subscriptions(cx))),
            )
            .mt(px(12.)),
        );
        out = out.child(
            self.input_setting_row(
                p,
                crate::form::Field::Proxy,
                "CORS 代理",
                "站外 feed 直连失败时使用；用 {url} 代表编码后的 feed 地址",
                "https://proxy.example/?url={url}",
                230.,
                cx,
            )
            .mt(px(12.)),
        );
        out.child(
            div().mt(px(8.)).flex().justify_end().child(
                div()
                    .id("cors-save")
                    .h(px(26.))
                    .px(px(9.))
                    .flex()
                    .items_center()
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(self.rt.motion().hover_color("set-保存代理", p.line, p.ink))
                    .text_size(px(11.))
                    .text_color(self.rt.motion().hover_color("set-保存代理", p.muted, p.ink))
                    .cursor_pointer()
                    .relative()
                    .child(self.rt.motion().hover_probe("set-保存代理", "set-保存代理"))
                    .child("保存代理")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.save();
                        this.toast("已保存 CORS 代理。", cx);
                    })),
            ),
        )
    }
    pub(crate) fn pane_data(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(row(
            p,
            "导出本地数据",
            "订阅、进度、笔记、主题与排版设置",
            div()
                .id("data-export")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-导出 JSON", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(
                    self.rt
                        .motion()
                        .hover_probe("set-导出 JSON", "set-导出 JSON"),
                )
                .child("导出 JSON")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.save();
                    let saved = this.rt.saved().clone();
                    let dst = crate::store::dir().join("export.json");
                    let msg = match crate::store::export_json(&saved)
                        .map_err(|e| e.to_string())
                        .and_then(|raw| std::fs::write(&dst, raw).map_err(|e| e.to_string()))
                    {
                        Ok(()) => format!("已导出到 {}（密钥不会导出）", dst.display()),
                        Err(e) => format!("导出失败：{e}"),
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out = out.child(row(
            p,
            "导出知识库（Markdown）",
            "书签、摘录、笔记、生词本按节目 / 单集写成 .md，带音频时间戳回链与双链；可直接放进 Obsidian Vault",
            div()
                .id("data-kb-export")
                .flex_none()
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-导出 KB", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(
                    self.rt
                        .motion()
                        .hover_probe("set-导出 KB", "set-导出 KB"),
                )
                .child("选择文件夹")
                .on_click(cx.listener(|this, _, _, cx| this.kb_export(cx))),
        ));
        out = out.child(row(
            p,
            "导出生词本（Anki）",
            "Tab 分隔 TSV：单词 / 音标 / 释义 / 例句 / 译文 / 状态 / 出处；Anki「导入文件」选它即可",
            div()
                .id("data-anki-export")
                .flex_none()
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-导出 Anki", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(
                    self.rt
                        .motion()
                        .hover_probe("set-导出 Anki", "set-导出 Anki"),
                )
                .child("导出 TSV")
                .on_click(cx.listener(|this, _, _, cx| this.vocab_export_anki(cx))),
        ));
        out = out.child(
            row(
                p,
                "从文件同步",
                "导入另一台设备导出的 JSON；合并订阅、进度、收藏和已听记录",
                // 真壳 `.setting-row>div{flex:1 1 0}`：包在 flex:1 的 div 里，按钮从右半栏左缘起排
                div().flex_1().flex().child(
                    div()
                        .id("data-import")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(self.rt.motion().hover_color("set-导入 JSON", p.line, p.ink))
                        .text_size(px(11.5))
                        .cursor_pointer()
                        .relative()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe("set-导入 JSON", "set-导入 JSON"),
                        )
                        .child("选择文件")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let Some(path) = pick_file(&["json"], "导入本地数据") else {
                                return;
                            };
                            this.save();
                            let msg = match std::fs::read_to_string(&path)
                                .map_err(|e| e.to_string())
                                .and_then(|t| {
                                    crate::store::import_json(&t, this.rt.saved())
                                        .map_err(|e| e.to_string())
                                }) {
                                Ok(saved) => {
                                    let subs = saved.subscribed.len();
                                    let favs = saved.favorites.len();
                                    let notes = saved.notes.len();
                                    this.restore_from(saved);
                                    this.save();
                                    format!("已合并：{subs} 档订阅、{favs} 条收藏、{notes} 条笔记")
                                }
                                Err(e) => format!("导入失败：{e}"),
                            };
                            this.toast(&msg, cx);
                        })),
                ),
            )
            .items_start(),
        );
        let mcp_ready = std::env::current_exe()
            .ok()
            .and_then(|p| p.parent().map(|d| d.join("mcp.exe").exists()))
            .unwrap_or(false);
        let mcp_sub = if mcp_ready {
            "一键复制 stdio 配置（指向同目录 mcp.exe）；外部 AI 客户端可检索文字稿与笔记，并投递摘录 / 点播单集（应用需保持运行）".to_string()
        } else {
            "同目录未找到 mcp.exe（请先 cargo build --bin mcp）；外部 AI 客户端可检索文字稿与笔记，并投递摘录 / 点播单集".to_string()
        };
        out = out.child(row(
            p,
            "本地 MCP · AI 客户端接入",
            &mcp_sub,
            div()
                .id("data-mcp-config")
                .flex_none()
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-MCP 配置", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(self.rt.motion().hover_probe("set-MCP 配置", "set-MCP 配置"))
                .child("复制配置")
                .on_click(cx.listener(|this, _, _, cx| {
                    let mcp = std::env::current_exe()
                        .ok()
                        .and_then(|p| p.parent().map(|d| d.join("mcp.exe")));
                    let Some(path) = mcp else {
                        this.toast("找不到当前程序目录，无法定位 mcp.exe。", cx);
                        return;
                    };
                    if !path.exists() {
                        this.toast(
                            format!("未找到 {}；请先构建 mcp 可执行文件。", path.display()),
                            cx,
                        );
                        return;
                    }
                    let cfg = mt_core::mcp::client_config(&path.to_string_lossy());
                    crate::app::copy_to_clipboard(&cfg);
                    this.toast("已复制 MCP 客户端配置。", cx);
                })),
        ));
        out = out.child(row(
            p,
            "清除本地数据",
            "只影响本机这份数据，不会动站点上的内容",
            div()
                .id("data-clear")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(self.rt.motion().hover_color("set-清除", p.line, p.accent))
                .text_size(px(11.5))
                .text_color(self.rt.motion().hover_color("set-清除", p.muted, p.ink))
                .cursor_pointer()
                .relative()
                .child(self.rt.motion().hover_probe("set-清除", "set-清除"))
                .child("清除")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.request_confirm(crate::state::ui::ConfirmAction::ClearLocalData, cx);
                })),
        ));
        let archive_size = std::fs::metadata(crate::store::path())
            .map(|m| m.len())
            .unwrap_or(0);
        let size_txt = if archive_size >= 1024 * 1024 {
            format!("{:.1} MB", archive_size as f64 / (1024. * 1024.))
        } else if archive_size >= 1024 {
            format!("{:.1} KB", archive_size as f64 / 1024.)
        } else {
            format!("{archive_size} B")
        };
        let exported = std::fs::metadata(crate::store::dir().join("export.json"))
            .and_then(|m| m.modified())
            .ok()
            .and_then(|t| t.elapsed().ok())
            .map(|d| {
                if d.as_secs() < 60 {
                    "刚刚".to_string()
                } else if d.as_secs() < 3600 {
                    format!("{} 分钟前", d.as_secs() / 60)
                } else if d.as_secs() < 86_400 {
                    format!("{} 小时前", d.as_secs() / 3600)
                } else {
                    format!("{} 天前", d.as_secs() / 86_400)
                }
            })
            .unwrap_or_else(|| "尚未导出".to_string());
        out = out.child(note(
            p,
            &format!(
                "当前本机存档 {size_txt}；上次导出：{exported}（写入应用数据目录的 export.json）。"
            ),
        ));
        out
    }
    pub(crate) fn pane_about(p: &Palette) -> Div {
        let kv = |k: &'static str, v: &'static str| {
            div()
                .flex()
                .justify_between()
                .gap(px(12.))
                .py(px(9.))
                .border_b_1()
                .border_color(p.line)
                .text_size(px(12.5))
                .text_color(p.muted)
                .child(k)
                .child(
                    div()
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child(v),
                )
        };
        div()
            .flex()
            .flex_col()
            .child(kv("站点", "MyTranscript"))
            .child(kv("应用版本", concat!("v", env!("CARGO_PKG_VERSION"))))
            .child(kv(
                "构建",
                if cfg!(debug_assertions) {
                    "调试构建"
                } else {
                    "发布构建"
                },
            ))
            .child(kv("界面引擎", "GPUI 0.3"))
            .child(kv("数据来源", "非官方 transcript 增强 RSS"))
            .child(kv("播放与订阅", "全部保存在本机"))
            .child(note(
                p,
                "当前为本地构建，不自动联网检查更新；需要更新时拉取仓库后重新构建即可。",
            ))
            .child(note(
                p,
                "站外播客的 feed 需要允许跨域；不允许时可在 RSS 设置里配置代理，或导入时粘贴 feed 内容。",
            ))
    }
}
