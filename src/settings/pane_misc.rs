//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;
use crate::theme::Palette;

use crate::settings::*;

impl AppState {
    pub(crate) fn pane_auto(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(p, Pick::Refresh, cx));
        let subs = self.library.subscribed.len();
        out = out.child(row(
            p,
            "立即刷新",
            "手动检查所有订阅的新单集",
            div()
                .id("refresh-now")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(crate::motion::hover_color("set-立即刷新", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(crate::motion::hover_probe("set-立即刷新", "set-立即刷新"))
                .child("立即刷新")
                .on_click(cx.listener(|this, _, _, cx| {
                    let before = this.library.episodes.len();
                    let fresh = crate::data::load();
                    let mut added = 0usize;
                    for e in fresh.episodes.iter() {
                        if !this.library.episodes.iter().any(|x| x.id == e.id) {
                            this.library.episodes.push(e.clone());
                            added += 1;
                        }
                    }
                    this.library.catalog = fresh;
                    if added > 0 {
                        this.library.inbox_read = false;
                    }
                    let msg = if added > 0 {
                        format!("刷新完成：新增 {added} 集（原来 {before} 集）")
                    } else {
                        "刷新完成：没有新单集".to_string()
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out.child(note(
            p,
            &format!(
                "当前订阅 {subs} 档；刷新读的是本机 catalog.json，所以「新增」只会出现在目录文件被换掉的时候。新单集先进入「收件箱」。"
            ),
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
                        .px(px(14.))
                        .py(px(8.))
                        .rounded(p.r(6.))
                        .bg(p.accent)
                        .text_color(p.on_accent)
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .cursor_pointer()
                        .child("＋ 添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(crate::app::Sheet::AddRss);
                            cx.notify();
                        })),
                )
                .child(
                    div()
                        .id("opml-in")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-⇧ OPML 导入", p.line, p.ink))
                        .text_size(px(11.5))
                        .text_color(crate::motion::hover_color(
                            "set-⇧ OPML 导入",
                            p.muted,
                            p.ink,
                        ))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe(
                            "set-⇧ OPML 导入",
                            "set-⇧ OPML 导入",
                        ))
                        .child("⇧ OPML 导入")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    div()
                        .id("opml-out")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(crate::motion::hover_color("set-⇩ OPML 导出", p.line, p.ink))
                        .text_size(px(11.5))
                        .text_color(crate::motion::hover_color(
                            "set-⇩ OPML 导出",
                            p.muted,
                            p.ink,
                        ))
                        .cursor_pointer()
                        .relative()
                        .child(crate::motion::hover_probe(
                            "set-⇩ OPML 导出",
                            "set-⇩ OPML 导出",
                        ))
                        .child("⇩ OPML 导出")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                ),
        );

        // 订阅清单：官方渲染成一行行 feed 卡片
        let subs: Vec<(String, String)> = self
            .library
            .catalog
            .shows
            .iter()
            .filter(|s| self.library.subscribed.contains(&s.slug))
            .map(|s| {
                (
                    s.name.clone(),
                    format!("已订阅 · {} 集 · {} 篇文字稿", s.episodes, s.transcripts),
                )
            })
            .collect();
        if subs.is_empty() {
            out = out.child(note(
                p,
                "还没有订阅。播客库里点「订阅」，或从上面的按钮加一个 feed。",
            ));
        }
        for (i, (title, author)) in subs.iter().enumerate() {
            out = out.child(
                row(
                    p,
                    title,
                    author.as_str(),
                    div().text_size(px(10.5)).text_color(p.muted).child("RSS"),
                )
                .id(("sub", i)),
            );
        }
        out = out.child(row(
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
                .border_color(p.line)
                .text_size(px(11.5))
                .text_color(p.muted)
                .cursor_pointer()
                .child("检查")
                .on_click(cx.listener(|this, _, _, cx| this.check_subscriptions(cx))),
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::Proxy,
            "网络代理",
            "音频与 feed 的 HTTP 请求都走它；留空直连",
            260.,
            cx,
        ));
        out.child(note(
            p,
            "桌面端没有跨域限制，这一行在官方是给浏览器用的 CORS 代理；这里改成真代理：填 http://host:port 后立刻作用到音频拉流。",
        ))
    }
    pub(crate) fn pane_data(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let path = crate::store::path();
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
                .border_color(crate::motion::hover_color("set-导出 JSON", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(crate::motion::hover_probe("set-导出 JSON", "set-导出 JSON"))
                .child("导出 JSON")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.save();
                    let src = crate::store::path();
                    let dst = crate::store::dir().join("export.json");
                    let msg = match std::fs::copy(&src, &dst) {
                        Ok(_) => format!("已导出到 {}", dst.display()),
                        Err(e) => format!("导出失败：{e}"),
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out = out.child(row(
            p,
            "从文件同步",
            "导入另一台设备导出的 JSON；合并订阅、进度、收藏和已听记录",
            div()
                .id("data-import")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(crate::motion::hover_color("set-导入 JSON", p.line, p.ink))
                .text_size(px(11.5))
                .cursor_pointer()
                .relative()
                .child(crate::motion::hover_probe("set-导入 JSON", "set-导入 JSON"))
                .child("导入 JSON")
                .on_click(cx.listener(|this, _, _, cx| {
                    let Some(path) = pick_file(&["json"], "导入本地数据") else {
                        return;
                    };
                    let msg = match std::fs::read_to_string(&path)
                        .map_err(|e| e.to_string())
                        .and_then(|t| {
                            serde_json::from_str::<crate::store::Saved>(&t)
                                .map_err(|e| e.to_string())
                        }) {
                        Ok(saved) => {
                            let subs = saved.subscribed.len();
                            let favs = saved.favorites.len();
                            this.rt.saved = saved;
                            this.restore();
                            this.save();
                            format!("已导入：{subs} 档订阅、{favs} 条摘录")
                        }
                        Err(e) => format!("导入失败：{e}"),
                    };
                    this.toast(&msg, cx);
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
                .border_color(crate::motion::hover_color("set-清除", p.line, p.accent))
                .text_size(px(11.5))
                .text_color(crate::motion::hover_color("set-清除", p.muted, p.ink))
                .cursor_pointer()
                .relative()
                .child(crate::motion::hover_probe("set-清除", "set-清除"))
                .child("清除")
                .on_click(cx.listener(|this, _, _, cx| {
                    let _ = std::fs::remove_file(crate::store::path());
                    this.library.favorites.clear();
                    this.library.downloaded.clear();
                    this.library.subscribed.clear();
                    this.library.notes.clear();
                    this.prefs.off_modules.clear();
                    this.prefs.nav_hidden.clear();
                    this.prefs.sidebar_order.clear();
                    this.prefs.auto_next = false;
                    this.prefs.remember = true;
                    this.prefs.skip_ads = false;
                    this.prefs.skip_chapter_ads = false;
                    this.prefs.lang = "both".into();
                    this.prefs.queue_order = "sequential".into();
                    this.prefs.vol_cap = 1.;
                    this.prefs.skip_level = 2;
                    this.prefs.auto_refresh_h = 0;
                    this.rt.saved = Default::default();
                    this.save();
                    this.toast("本机数据已清除（存档文件已删）", cx);
                })),
        ));
        out.child(note(p, &format!("存档位置：{}", path.display())))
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
            .child(kv("数据来源", "非官方 transcript 增强 RSS"))
            .child(kv("播放与订阅", "全部保存在本机"))
            .child(kv("重制", "GPUI 探针 · 1440×900"))
            .child(note(
                p,
                "站外播客的 feed 需要允许跨域；不允许时可在 RSS 设置里配置代理，或导入时粘贴 feed 内容。",
            ))
    }
}
