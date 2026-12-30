//! 音源页：声明式音源插件（音乐 / 有声书）的搜索、作品详情与就地播放。
//!
//! 与 Android `ExpressiveAudioSources` 对齐同一份插件协议与内置清单：
//! 搜索 → 作品；作品可直出音频则直接播，否则拉详情列出音轨。播放复用全局队列 / 迷你条，
//! 合成条目只进播放队列，不写入订阅或播客库。

use std::sync::mpsc;

use gpui::prelude::*;
use gpui::*;
use mt_core::audio_plugins::{
    AudioPluginDoc, AudioSourceSpec, AudioTrack, AudioWork, MEDIA_AUDIOBOOK, MEDIA_MUSIC,
};

use crate::app::{AppState, short};
use crate::form::Field;
use crate::services::audio_plugins as ap;
use crate::services::plugin_audio as pa;
use crate::theme::Palette;
use crate::ui;

impl AppState {
    fn audio_list_all() -> Vec<AudioPluginDoc> {
        let mut all = ap::list();
        let mut known: std::collections::HashSet<String> =
            all.iter().map(|p| p.id.clone()).collect();
        for plugin in pa::platform_audio_plugins() {
            if known.insert(plugin.id.clone()) {
                all.push(plugin);
            }
        }
        all
    }

    fn audio_ensure_plugins(&mut self) {
        if !self.ui.audio().loaded {
            let plugins = Self::audio_list_all();
            let a = self.ui.audio_mut();
            a.plugins = plugins;
            a.loaded = true;
        }
    }

    fn audio_reload_plugins(&mut self) {
        let plugins = Self::audio_list_all();
        let a = self.ui.audio_mut();
        a.plugins = plugins;
        a.loaded = true;
        if !a.active_plugin.is_empty() && !a.plugins.iter().any(|p| p.id == a.active_plugin) {
            a.active_plugin.clear();
        }
    }

    fn audio_plugin(&self, id: &str) -> Option<AudioPluginDoc> {
        self.ui.audio().plugins.iter().find(|p| p.id == id).cloned()
    }

    fn audio_plugin_name(&self, id: &str) -> String {
        self.ui
            .audio()
            .plugins
            .iter()
            .find(|p| p.id == id)
            .map(|p| p.name.clone())
            .unwrap_or_else(|| id.to_string())
    }

    fn audio_active_plugins(&self) -> Vec<AudioPluginDoc> {
        let a = self.ui.audio();
        a.plugins
            .iter()
            .filter(|p| {
                let spec = p.audio_source.as_ref();
                let plugin_ok = a.active_plugin.is_empty() || a.active_plugin == p.id;
                let media_ok =
                    a.media_filter.is_empty() || spec.is_some_and(|s| s.media == a.media_filter);
                plugin_ok && media_ok && spec.is_some()
            })
            .cloned()
            .collect()
    }

    /// 导入音源插件（.json）并刷新列表。
    fn audio_import_plugin(&mut self, cx: &mut Context<Self>) {
        let Some(path) = crate::settings::pick_file(&["json"], "导入音源插件") else {
            return;
        };
        match ap::install_from_file(&path) {
            Ok(doc) => {
                self.audio_reload_plugins();
                self.toast(format!("已安装音源：{}", doc.name), cx);
            }
            Err(e) => self.toast(e, cx),
        }
        cx.notify();
    }

    /// 启动搜索（后台线程并发查询已选音源，主线程定时收结果）。
    pub fn audio_start_search(&mut self, cx: &mut Context<Self>) {
        self.audio_ensure_plugins();
        let query = self.ui.audio().query.trim().to_string();
        let plugins = self.audio_active_plugins();
        let a = self.ui.audio_mut();
        a.search_seq = a.search_seq.wrapping_add(1);
        let seq = a.search_seq;
        a.error = None;
        a.detail_work = None;
        a.detail_tracks.clear();
        a.detail_error = None;
        a.detail_loading = false;
        a.searched = !query.is_empty();
        if query.is_empty() {
            a.results.clear();
            a.loading = false;
            cx.notify();
            return;
        }
        if plugins.is_empty() {
            a.results.clear();
            a.loading = false;
            a.error = Some("没有可用的音源插件".into());
            cx.notify();
            return;
        }
        a.loading = true;
        a.results.clear();
        cx.notify();

        let (tx, rx) = mpsc::channel::<(String, Result<Vec<AudioWork>, String>)>();
        let total = plugins.len();
        for plugin in plugins {
            let tx = tx.clone();
            let q = query.clone();
            std::thread::spawn(move || {
                let res = if pa::is_platform_doc(&plugin) {
                    pa::search(&plugin.id, &q)
                } else {
                    ap::search(&plugin, &q)
                };
                let _ = tx.send((plugin.name, res));
            });
        }
        drop(tx);

        cx.spawn(async move |this, cx| {
            let mut got = 0usize;
            let mut err_text = String::new();
            let mut ticks = 0usize;
            while got < total && ticks < 300 {
                ticks += 1;
                cx.background_executor()
                    .timer(std::time::Duration::from_millis(80))
                    .await;
                let mut batch: Vec<(String, Result<Vec<AudioWork>, String>)> = Vec::new();
                while let Ok(msg) = rx.try_recv() {
                    got += 1;
                    batch.push(msg);
                }
                let disconnected = got < total
                    && matches!(rx.try_recv(), Err(mpsc::TryRecvError::Disconnected));
                let done = disconnected || got >= total;
                if done || !batch.is_empty() {
                    let _ = this.update(cx, |this, cx| {
                        if this.ui.audio().search_seq != seq {
                            return;
                        }
                        let a = this.ui.audio_mut();
                        for (name, res) in batch {
                            match res {
                                Ok(mut list) => a.results.append(&mut list),
                                Err(e) => {
                                    if !err_text.is_empty() {
                                        err_text.push_str("；");
                                    }
                                    err_text.push_str(&format!("{name}：{e}"));
                                }
                            }
                        }
                        if !err_text.is_empty() {
                            a.error = Some(err_text.clone());
                        }
                        if done {
                            a.loading = false;
                        }
                        cx.notify();
                    });
                }
                if done {
                    break;
                }
            }
        })
        .detach();
    }

    /// 打开作品：没有详情接口且直出音频时直接进播放队列；否则拉详情音轨。
    fn audio_open_work(&mut self, work: AudioWork, cx: &mut Context<Self>) {
        let Some(plugin) = self.audio_plugin(&work.plugin_id) else {
            self.toast("找不到对应的音源插件", cx);
            return;
        };
        let spec: Option<&AudioSourceSpec> = plugin.audio_source.as_ref();
        let has_detail = spec.and_then(|s| s.detail.as_ref()).is_some();
        if !has_detail {
            if let Some(ep) = ap::episode_for_work(&plugin, &work) {
                self.start_episode(&ep);
                self.toast(format!("正在播放：{}", short(&ep.title, 22)), cx);
            } else {
                self.toast("该音源没有返回可播放地址", cx);
            }
            cx.notify();
            return;
        }
        let a = self.ui.audio_mut();
        a.detail_seq = a.detail_seq.wrapping_add(1);
        let seq = a.detail_seq;
        a.detail_work = Some(work.clone());
        a.detail_loading = true;
        a.detail_error = None;
        a.detail_tracks.clear();
        cx.notify();

        let (tx, rx) = mpsc::channel::<Result<Vec<AudioTrack>, String>>();
        let w = work.clone();
        std::thread::spawn(move || {
            let res = if pa::is_platform_doc(&plugin) {
                pa::detail(&plugin.id, &w)
            } else {
                ap::detail(&plugin, &w)
            };
            let _ = tx.send(res);
        });
        cx.spawn(async move |this, cx| {
            for _ in 0..300 {
                cx.background_executor()
                    .timer(std::time::Duration::from_millis(80))
                    .await;
                match rx.try_recv() {
                    Ok(res) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().detail_seq != seq {
                                return;
                            }
                            let a = this.ui.audio_mut();
                            a.detail_loading = false;
                            match res {
                                Ok(tracks) => {
                                    if tracks.is_empty() {
                                        a.detail_error = Some("没有找到可播放的音轨".into());
                                    }
                                    a.detail_tracks = tracks;
                                }
                                Err(e) => a.detail_error = Some(e),
                            }
                            cx.notify();
                        });
                        break;
                    }
                    Err(mpsc::TryRecvError::Empty) => {}
                    Err(mpsc::TryRecvError::Disconnected) => {
                        let _ = this.update(cx, |this, cx| {
                            if this.ui.audio().detail_seq != seq {
                                return;
                            }
                            let a = this.ui.audio_mut();
                            a.detail_loading = false;
                            if a.detail_error.is_none() {
                                a.detail_error = Some("音轨加载中断".into());
                            }
                            cx.notify();
                        });
                        break;
                    }
                }
            }
        })
        .detach();
    }

    fn audio_play_track(&mut self, work: &AudioWork, track: &AudioTrack, cx: &mut Context<Self>) {
        let Some(plugin) = self.audio_plugin(&work.plugin_id) else {
            self.toast("找不到对应的音源插件", cx);
            return;
        };
        if pa::is_platform_doc(&plugin) {
            match pa::episode_for_track(&plugin, work, track) {
                Ok(ep) => {
                    self.start_episode(&ep);
                    self.toast(format!("正在播放：{}", short(&ep.title, 22)), cx);
                }
                Err(e) => self.toast(e, cx),
            }
        } else {
            match ap::episode_for_track(&plugin, work, track) {
                Some(ep) => {
                    self.start_episode(&ep);
                    self.toast(format!("正在播放：{}", short(&ep.title, 22)), cx);
                }
                None => self.toast("音轨地址无效，无法播放", cx),
            }
        }
        cx.notify();
    }

    pub(in crate::pages) fn page_audio(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        self.music_ensure_loaded(cx);
        if !self.ui.audio().music.plugin_id.is_empty() {
            return self.page_music_home(p, cx);
        }
        self.audio_ensure_plugins();
        let plugins_snapshot = self.ui.audio().plugins.clone();
        let active_plugin = self.ui.audio().active_plugin.clone();
        let media_filter = self.ui.audio().media_filter.clone();
        let loading = self.ui.audio().loading;
        let searched = self.ui.audio().searched;
        let error = self.ui.audio().error.clone();
        let results = self.ui.audio().results.clone();
        let detail_work = self.ui.audio().detail_work.clone();
        let detail_loading = self.ui.audio().detail_loading;
        let detail_error = self.ui.audio().detail_error.clone();
        let detail_tracks = self.ui.audio().detail_tracks.clone();
        let count = plugins_snapshot.len();

        let sub = if detail_work.is_some() {
            String::new()
        } else if count > 0 {
            format!("{count} 个音源")
        } else {
            String::new()
        };
        let acts = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                ui::pill_button(self.rt.motion(), p, "导入音源", false)
                    .id("audio-import")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| this.audio_import_plugin(cx))),
            )
            .child(
                ui::pill_button(self.rt.motion(), p, "打开插件目录", false)
                    .id("audio-dir")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| match ap::open_dir() {
                        Ok(dir) => this.toast(format!("已打开 {}", dir.display()), cx),
                        Err(e) => this.toast(e, cx),
                    })),
            );
        let head = ui::page_head(p, "SOURCES", "音源", &sub, acts);
        let mut root = div().flex().flex_col().w_full().child(head);

        if let Some(work) = detail_work {
            // 作品详情：返回结果 + 作品信息 + 音轨列表
            root = root.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(10.))
                    .pb(px(12.))
                    .child(
                        ui::pill_button(self.rt.motion(), p, "← 返回结果", false)
                            .id("audio-back-results")
                            .cursor_pointer()
                            .on_click(cx.listener(|this, _, _, cx| {
                                let a = this.ui.audio_mut();
                                a.detail_work = None;
                                a.detail_tracks.clear();
                                a.detail_error = None;
                                a.detail_loading = false;
                                a.detail_seq = a.detail_seq.wrapping_add(1);
                                cx.notify();
                            })),
                    ),
            );
            let meta = {
                let mut parts: Vec<String> = Vec::new();
                if !work.artist.is_empty() {
                    parts.push(work.artist.clone());
                }
                if !work.album.is_empty() {
                    parts.push(work.album.clone());
                }
                parts.push(self.audio_plugin_name(&work.plugin_id));
                parts.join(" · ")
            };
            root = root.child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(4.))
                    .pb(px(14.))
                    .child(
                        div()
                            .font_family(p.font())
                            .text_size(px(20.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child(work.title.clone()),
                    )
                    .child(div().text_size(px(12.)).text_color(p.muted).child(meta)),
            );
            let mut card = crate::pages::common::card_shell(p, "", "").w_full();
            if detail_loading {
                card = card.child(
                    div()
                        .py(px(14.))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child("正在加载音轨…"),
                );
            } else if let Some(err) = &detail_error {
                card = card.child(
                    div()
                        .py(px(14.))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child(err.clone()),
                );
            } else if detail_tracks.is_empty() {
                card = card.child(
                    div()
                        .py(px(14.))
                        .text_size(px(12.))
                        .text_color(p.muted)
                        .child("没有找到可播放的音轨。"),
                );
            } else {
                for (i, tr) in detail_tracks.iter().enumerate() {
                    let idx = i + 1;
                    let w = work.clone();
                    let t = tr.clone();
                    let mut meta_line = Vec::new();
                    if !tr.artist.is_empty() {
                        meta_line.push(tr.artist.clone());
                    }
                    if let Some(sec) = tr.duration_seconds {
                        meta_line.push(mt_core::clock(sec as f32));
                    }
                    card = card.child(
                        div()
                            .id(format!("audio-track-{i}"))
                            .flex()
                            .items_center()
                            .gap(px(10.))
                            .py(px(9.))
                            .when(i > 0, |d| d.border_t_1().border_color(p.line))
                            .cursor_pointer()
                            .hover(|d| d.bg(p.wash()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.audio_play_track(&w, &t, cx);
                            }))
                            .child(
                                div()
                                    .w(px(26.))
                                    .flex_none()
                                    .font_family("Consolas")
                                    .text_size(px(10.5))
                                    .text_color(p.dim)
                                    .child(format!("{idx:02}")),
                            )
                            .child(
                                div()
                                    .flex()
                                    .flex_col()
                                    .flex_1()
                                    .min_w_0()
                                    .gap(px(2.))
                                    .child(
                                        div()
                                            .text_size(px(13.))
                                            .text_color(p.ink)
                                            .overflow_hidden()
                                            .child(tr.title.clone()),
                                    )
                                    .when(!meta_line.is_empty(), |d| {
                                        d.child(
                                            div()
                                                .text_size(px(11.))
                                                .text_color(p.muted)
                                                .child(meta_line.join(" · ")),
                                        )
                                    }),
                            )
                            .child(
                                div()
                                    .flex_none()
                                    .text_size(px(11.5))
                                    .font_weight(FontWeight::BOLD)
                                    .text_color(p.accent)
                                    .child("播放"),
                            ),
                    );
                }
            }
            return root.child(card);
        }

        // 搜索栏：输入框 + 搜索按钮
        let search_row = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(self.input_box_only(p, Field::AudioQ, "搜索音乐或有声书…", 420., cx))
            .child(
                ui::pill_button(self.rt.motion(), p, "搜索", true)
                    .id("audio-search")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| this.audio_start_search(cx))),
            );
        root = root.child(div().pb(px(12.)).child(search_row));

        // 媒体类型筛选 + 音源筛选
        let mut filters = div().flex().items_center().gap(px(6.)).flex_wrap();
        let media_opts: [(&str, &str); 3] =
            [("", "全部"), (MEDIA_MUSIC, "音乐"), (MEDIA_AUDIOBOOK, "有声书")];
        for (key, label) in media_opts {
            let key_s = key.to_string();
            let selected = media_filter == key;
            let id = match key {
                "" => "audio-m-all",
                MEDIA_MUSIC => "audio-m-music",
                _ => "audio-m-audiobook",
            };
            filters = filters.child(
                ui::pill_button(self.rt.motion(), p, label, selected)
                    .id(id)
                    .cursor_pointer()
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.audio_mut().media_filter = key_s.clone();
                        if !this.ui.audio().query.trim().is_empty() {
                            this.audio_start_search(cx);
                        } else {
                            cx.notify();
                        }
                    })),
            );
        }
        if !plugins_snapshot.is_empty() {
            filters = filters.child(
                div()
                    .w(px(1.))
                    .h(px(18.))
                    .mx(px(2.))
                    .bg(p.line)
                    .flex_none(),
            );
            let all_selected = active_plugin.is_empty();
            filters = filters.child(
                ui::pill_button(self.rt.motion(), p, "全部音源", all_selected)
                    .id("audio-p-all")
                    .cursor_pointer()
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.ui.audio_mut().active_plugin.clear();
                        if !this.ui.audio().query.trim().is_empty() {
                            this.audio_start_search(cx);
                        } else {
                            cx.notify();
                        }
                    })),
            );
            for (i, plugin) in plugins_snapshot.iter().enumerate() {
                let pid = plugin.id.clone();
                let selected = active_plugin == pid;
                let label = plugin.name.clone();
                filters = filters.child(
                    ui::pill_button(self.rt.motion(), p, &label, selected)
                        .id(format!("audio-p-{i}"))
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.ui.audio_mut().active_plugin = pid.clone();
                            if !this.ui.audio().query.trim().is_empty() {
                                this.audio_start_search(cx);
                            } else {
                                cx.notify();
                            }
                        })),
                );
            }
        }
        root = root.child(div().pb(px(14.)).child(filters));

        // 状态与结果
        if loading {
            root = root.child(
                div()
                    .py(px(18.))
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child("正在搜索…"),
            );
        } else if let Some(err) = error {
            root = root.child(
                div()
                    .pb(px(12.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(err),
            );
        }

        if !loading && results.is_empty() && searched && self.ui.audio().error.is_none() {
            root = root.child(
                div()
                    .py(px(18.))
                    .text_size(px(12.5))
                    .text_color(p.muted)
                    .child("没有找到结果。"),
            );
        }

        if !results.is_empty() {
            let mut card = crate::pages::common::card_shell(p, "", "").w_full();
            for (i, work) in results.iter().enumerate() {
                let w = work.clone();
                let plugin_name = self.audio_plugin_name(&work.plugin_id);
                let plugin_doc = self.audio_plugin(&work.plugin_id);
                let has_detail = plugin_doc
                    .as_ref()
                    .and_then(|d| d.audio_source.as_ref())
                    .and_then(|s| s.detail.as_ref())
                    .is_some();
                let direct = !has_detail && !work.stream.is_empty();
                let action = if direct { "播放" } else { "查看" };
                let mut meta_parts: Vec<String> = Vec::new();
                if !work.artist.is_empty() {
                    meta_parts.push(work.artist.clone());
                }
                if !work.album.is_empty() {
                    meta_parts.push(work.album.clone());
                }
                meta_parts.push(plugin_name);
                if let Some(sec) = work.duration_seconds {
                    meta_parts.push(mt_core::clock(sec as f32));
                }
                card = card.child(
                    div()
                        .id(format!("audio-work-{i}"))
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .py(px(10.))
                        .when(i > 0, |d| d.border_t_1().border_color(p.line))
                        .cursor_pointer()
                        .hover(|d| d.bg(p.wash()))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.audio_open_work(w.clone(), cx);
                        }))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w_0()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(px(13.))
                                        .line_height(px(18.))
                                        .font_weight(FontWeight::MEDIUM)
                                        .text_color(p.ink)
                                        .overflow_hidden()
                                        .child(work.title.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.))
                                        .text_color(p.muted)
                                        .overflow_hidden()
                                        .child(meta_parts.join(" · ")),
                                ),
                        )
                        .child(
                            div()
                                .flex_none()
                                .text_size(px(11.5))
                                .font_weight(FontWeight::BOLD)
                                .text_color(p.accent)
                                .child(action),
                        ),
                );
            }
            root = root.child(card);
        } else if !searched && !loading {
            root = root.child(
                div()
                    .pt(px(8.))
                    .text_size(px(12.))
                    .text_color(p.muted)
                    .child(format!(
                        "可用音源：{}",
                        if plugins_snapshot.is_empty() {
                            "无".to_string()
                        } else {
                            plugins_snapshot
                                .iter()
                                .map(|x| x.name.clone())
                                .collect::<Vec<_>>()
                                .join("、")
                        }
                    )),
            );
        }
        root
    }
}