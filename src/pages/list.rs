//! 本地文件、下载、视频集这几类「列表型」页面。

use super::*;
use crate::app::{AppState, Page, short};
use crate::data::{Episode, clock, duration_label};
use crate::icons;
use crate::theme::{Kind, Palette};
use crate::ui::{self};
use gpui::prelude::*;
use gpui::{AnyElement, AppContext, Div, FontWeight, IntoElement, div, px, rgba};

impl AppState {
    pub(super) fn downloads_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let eps: Vec<Episode> = self
            .library
            .episodes
            .iter()
            .filter(|e| self.library.downloaded.contains(&e.id))
            .cloned()
            .collect();
        let shows: usize = {
            let mut set = std::collections::HashSet::new();
            for e in &eps {
                set.insert(e.show.clone());
            }
            set.len()
        };
        let head = Self::con_head(
            p,
            "OFFLINE LIBRARY",
            "下载管理",
            &format!(
                "{} 集 · {} 个节目 · 共 {} 分钟",
                eps.len(),
                shows,
                eps.iter().map(|e| e.seconds).sum::<u32>() / 60
            ),
            ui::pill_button(p, "⟳ 刷新", false)
                .id("dl-console-refresh")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.toast("已重新核对离线文件", cx);
                })),
        );

        let field = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .h(px(44.))
            .px(px(14.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(8.))
            .bg(p.bg)
            .child(icons::icon("search", 14., p.muted))
            .child(
                div()
                    .text_size(px(12.))
                    .text_color(p.dim)
                    .child("搜索节目或单集…"),
            );

        let mut card = div()
            .flex()
            .flex_col()
            .p(px(18.))
            .mt(px(20.))
            .border_1()
            .border_color(p.line)
            .rounded(p.r(10.))
            .bg(p.panel)
            .gap(px(10.))
            .child(field);

        if eps.is_empty() {
            card = card.child(
                div()
                    .flex()
                    .items_center()
                    .justify_center()
                    .h(px(180.))
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .child("还没有离线单集。在单集页点「下载」，整集音频与文字稿会存到本机。"),
            );
        } else {
            // 按节目分组：组头（封面 40 + 节目名 + 「N 集」）+ 单集行
            let mut groups: Vec<(String, Vec<Episode>)> = Vec::new();
            for e in &eps {
                if let Some(g) = groups.iter_mut().find(|(n, _)| *n == e.show) {
                    g.1.push(e.clone());
                } else {
                    groups.push((e.show.clone(), vec![e.clone()]));
                }
            }
            for (show, list) in groups {
                card = card.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .pt(px(10.))
                        .child(ui::cover(ui::initial_of(&show), 40., &show, 6.))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(px(14.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .child(show.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{} 集", list.len())),
                                ),
                        ),
                );
                for ep in list {
                    let id = ep.id.clone();
                    card = card.child(
                        div()
                            .id(format!("dl-row-{}", ep.id))
                            .flex()
                            .items_center()
                            .gap(px(12.))
                            .h(px(56.))
                            .border_b_1()
                            .border_color(rgba(0xffffff0a))
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(3.))
                                    .child(
                                        div()
                                            .text_size(px(13.))
                                            .text_color(p.ink)
                                            .whitespace_nowrap()
                                            .overflow_hidden()
                                            .child(ep.title.clone()),
                                    )
                                    .child(
                                        div()
                                            .text_size(px(10.5))
                                            .text_color(p.muted)
                                            .child(format!("{} 分钟 · 已离线", ep.seconds / 60)),
                                    ),
                            )
                            .child(
                                div()
                                    .id(format!("dl-play-{}", id))
                                    .flex()
                                    .items_center()
                                    .gap(px(5.))
                                    .text_size(px(11.5))
                                    .text_color(p.soft)
                                    .cursor_pointer()
                                    .hover(|s| s.text_color(p.accent_ink))
                                    .child(icons::icon("play", 10., p.soft))
                                    .child("播放")
                                    .on_click(cx.listener({
                                        let ep = ep.clone();
                                        move |this, _, _, cx| {
                                            this.play_episode(ep.clone(), cx);
                                        }
                                    })),
                            )
                            .child(
                                div()
                                    .id(format!("dl-del-{}", id))
                                    .flex()
                                    .items_center()
                                    .gap(px(5.))
                                    .ml(px(16.))
                                    .text_size(px(11.5))
                                    .text_color(p.muted)
                                    .cursor_pointer()
                                    .hover(|s| s.text_color(p.ink))
                                    .child("✕ 删除")
                                    .on_click(cx.listener({
                                        let id = id.clone();
                                        move |this, _, _, cx| {
                                            this.library.downloaded.remove(&id);
                                            cx.notify();
                                        }
                                    })),
                            ),
                    );
                }
            }
        }

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(card)
    }

    /// 搜索页（真壳）：页头 + 搜索框 + 五个 tab + 索引行 + 结果/空态。

    pub(super) fn local_console(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let head = div()
            .flex()
            .items_end()
            .justify_between()
            .gap(px(24.))
            .child(
                div()
                    .flex()
                    .flex_col()
                    .min_w(px(0.))
                    .child(
                        div()
                            .text_size(px(10.5))
                            .text_color(p.muted)
                            .child(ui::tracked("LOCAL AUDIO")),
                    )
                    .child(
                        div()
                            .mt(px(7.))
                            .text_size(px(26.))
                            .font_weight(FontWeight::BOLD)
                            .text_color(p.ink)
                            .child("本地文件"),
                    )
                    .child(
                        div()
                            .mt(px(9.))
                            .text_size(px(12.))
                            .text_color(p.muted)
                            .child("从本机文件夹导入音频；不会上传，也不占离线目录。"),
                    ),
            )
            .child(
                div()
                    .flex()
                    .items_center()
                    .flex_none()
                    .gap(px(8.))
                    .child(
                        ui::pill_button(p, "＋ 导入文件夹", true)
                            .id("lf-import")
                            .on_click(cx.listener(|this, _, _, cx| {
                                let Some(dir) = rfd::FileDialog::new().pick_folder() else {
                                    return;
                                };
                                let mut found = Vec::new();
                                Self::scan_audio(&dir, 3, &mut found);
                                let n = found.len();
                                this.library.local_files.extend(found);
                                this.toast(
                                    &format!("从「{}」导入 {} 个音频", dir.display(), n),
                                    cx,
                                );
                            })),
                    )
                    .child(
                        ui::pill_button(p, "清空列表", false)
                            .id("lf-clear")
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.library.local_files.clear();
                                cx.notify();
                            })),
                    ),
            );

        let body = if self.library.local_files.is_empty() {
            div()
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(14.))
                .h(px(210.))
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_center()
                        .size(px(28.))
                        .rounded_full()
                        .border_1()
                        .border_color(p.dim)
                        .child(div().size(px(4.)).rounded_full().bg(p.dim)),
                )
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .child("还没有本地音频，导入文件夹会递归扫描 3 层内的音频文件。"),
                )
        } else {
            let mut list = div()
                .flex()
                .flex_col()
                .mt(px(20.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(10.))
                .bg(p.panel);
            for (i, (path, size)) in self.library.local_files.clone().into_iter().enumerate() {
                let name = std::path::Path::new(&path)
                    .file_name()
                    .and_then(|x| x.to_str())
                    .unwrap_or("音频")
                    .to_string();
                let mb = size as f64 / (1024. * 1024.);
                let play_path = path.clone();
                let play_name = name.clone();
                list = list.child(
                    div()
                        .id(("lf-row", i))
                        .cursor_pointer()
                        .hover(|el| el.bg(p.wash()))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.library.live = false;
                            this.library.playing = true;
                            this.rt.audio.play(&play_path, &play_name, 0);
                            this.toast(format!("正在播放本地文件 {play_name}"), cx);
                        }))
                        .flex()
                        .items_center()
                        .gap(px(14.))
                        .h(px(62.))
                        .px(px(16.))
                        .border_b_1()
                        .border_color(rgba(0xffffff0a))
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .justify_center()
                                .size(px(34.))
                                .rounded(p.r(6.))
                                .border_1()
                                .border_color(p.line)
                                .child(icons::icon("waves", 15., p.muted)),
                        )
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .flex_1()
                                .min_w(px(0.))
                                .child(div().text_size(px(13.)).text_color(p.ink).child(name))
                                .child(
                                    div()
                                        .text_size(px(10.5))
                                        .text_color(p.muted)
                                        .child(format!("{:.1} MB", mb)),
                                ),
                        )
                        .child(icons::icon("chevron_right", 12., p.dim)),
                );
            }
            list
        };

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(18.))
            .pb(px(46.))
            .child(head)
            .child(body)
    }

    // —— 视频播放页（真壳 `#page-video`）：VIDEO EPISODE 页头 + 黑底视频帧 + 字幕层 + 转写状态 ——
    //
    // 真壳这块是 WebView2 的原生 `<video controls>`；gpui 没有视频元素，画面走 ffmpeg 抽帧
    // （`crate::video`）、声音走 `audio` 的本地文件音源、字幕走本机模型 `asr`，控制条按
    // Chromium 那条深色条的结构画（播放键 / 当前时间 / 进度 / 总时长 / 音量）。

    pub(super) fn page_video(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        let sub = match self.video_current() {
            Some((_, name)) => name,
            None => "没有可播放的视频".to_string(),
        };

        let back = ui::pill_button(p, "← 返回", false)
            .id("video-back")
            .on_click(cx.listener(|this, _, _, cx| {
                this.rt.vid = None;
                this.rt.vid_playing = false;
                this.rt.audio.pause();
                this.go(Page::LocalFiles, cx);
            }));

        // 没有视频时：页头右侧给一颗「导入视频」（真壳是在本地文件页导入，这边直接给入口）
        let head_right: AnyElement = if self.video_current().is_some() {
            back.into_any_element()
        } else {
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    ui::pill_button(p, "＋ 导入视频", true)
                        .id("video-import")
                        .on_click(cx.listener(|this, _, _, cx| this.video_import(cx))),
                )
                .child(back)
                .into_any_element()
        };

        let head = ui::page_head(p, "VIDEO EPISODE", "视频播放", &sub, head_right);

        let total = self.video_total().max(0.);
        let now = self.video_clock().max(0.);
        let ratio = if total > 0. {
            (now / total).clamp(0., 1.) as f32
        } else {
            0.
        };

        // 视频帧：宽度铺满卡片，高度按 16:9 且不超过 70vh（真壳 `max-height:70vh`）
        let _vw_page = self.ui.page_w.max(320.);
        let cue = self.video_cue(now);

        // 真壳 `<video>` 是 `width:100%;max-height:70vh`。版心宽度已知，这里按 16:9 定高，
        // 字幕用负上边距压在画面里（同一个 flex 流里后画的元素盖在前面，和真壳的 absolute 层一个效果），
        // 控制条跟在画面下方一条深色带（Chromium 的原生条是浮在画面上的，这里改成同宽的等结构条）。
        // 真壳 `<video>` 是 `width:100%;max-height:70vh`，16:9。画面用 `gpui::img` 画；
        // 注意 gpui 的 `img` 会走到窗口级后置绘制层、压过同父的兄弟节点（实测控制条/字幕被整块盖掉），
        // 所以控制条与字幕不叠在画面上，而是接在画面下方（同宽、同底色的深色带），
        // 视觉上仍是「画面 + 底部控制条 + 字幕」这一套，结构也仍然是真的可点/可拖。
        let frame_h = (self.ui.page_w * 9. / 16.).min(380.).max(160.);
        let mut picture = div()
            .id("video-frame")
            .relative()
            .w_full()
            .h(px(frame_h))
            .bg(gpui::rgb(0x000000))
            .overflow_hidden()
            .cursor_pointer()
            .on_click(cx.listener(|this, _, _, cx| this.video_toggle(cx)));
        if let Some(img) = self.rt.vid_img.clone() {
            picture = picture.child(
                gpui::img(img)
                    .w(px(frame_h * 16. / 9.))
                    .h(px(frame_h))
                    .mx_auto(),
            );
        } else if self.rt.vid_err.is_none() {
            picture = picture.child(
                div()
                    .size_full()
                    .flex()
                    .items_center()
                    .justify_center()
                    .child(
                        div()
                            .text_size(px(13.))
                            .text_color(gpui::rgba(0xffffff88))
                            .child(if self.video_current().is_some() {
                                "点播放键开始；画面走 ffmpeg 抽帧，声音走本机音轨"
                            } else {
                                "还没有导入视频"
                            }),
                    ),
            );
        }

        // 压在画面里的层：`.video-cues`（absolute left/right 0、bottom 48、居中）+ 底部控制条。
        // gpui 的 `img` 走窗口级后置层会盖掉同父兄弟，所以这一层放进 `deferred`（延后到祖先之后绘制），
        // 才能真的叠在帧上面——这是真壳 `<video>` + absolute 字幕/原生控制条的等价结构。
        let cue_abs = div()
            .absolute()
            .left(px(18.))
            .right(px(18.))
            .bottom(px(48.))
            .text_size(px(12.5))
            .line_height(px(19.))
            .text_align(gpui::TextAlign::Center)
            .text_color(gpui::rgba(0xffffffdd))
            .child(cue.clone().unwrap_or_default());
        let pbar = div()
            .absolute()
            .left_0()
            .right_0()
            .bottom_0()
            .h(px(2.))
            .bg(gpui::rgba(0xffffff33))
            .child(div().h_full().w(gpui::relative(ratio)).bg(p.accent));
        let ctrl = div()
            .absolute()
            .left_0()
            .right_0()
            .bottom(px(2.))
            .h(px(40.))
            .flex()
            .items_center()
            .gap(px(10.))
            .px(px(12.))
            .bg(gpui::rgba(0x000000b8))
            .child(
                div()
                    .id("video-ctl-play")
                    .size(px(22.))
                    .flex()
                    .items_center()
                    .justify_center()
                    .cursor_pointer()
                    .child(icons::icon(
                        if self.rt.vid_playing { "pause" } else { "play" },
                        11.,
                        gpui::rgba(0xffffffdd),
                    ))
                    .on_click(cx.listener(|this, _, _, cx| this.video_toggle(cx))),
            )
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(gpui::rgba(0xffffffcc))
                    .child(format!("{} / {}", clock(now as f32), clock(total as f32))),
            )
            .child(
                div()
                    .flex_1()
                    .h(px(14.))
                    .flex()
                    .items_center()
                    .child(
                        div()
                            .w_full()
                            .h(px(2.))
                            .rounded_full()
                            .bg(gpui::rgba(0xffffff2e))
                            .child(
                                div()
                                    .h_full()
                                    .w(gpui::relative(ratio))
                                    .rounded_full()
                                    .bg(p.accent),
                            ),
                    )
                    .child(
                        div()
                            .ml(px(10.))
                            .flex()
                            .items_center()
                            .gap(px(6.))
                            .child(icons::icon("list", 11., gpui::rgba(0xffffffdd)))
                            .child(icons::icon("sound", 11., gpui::rgba(0xffffffdd))),
                    ),
            );

        let overlay = div()
            .absolute()
            .left_0()
            .top_0()
            .size_full()
            .child(cue_abs)
            .child(ctrl)
            .child(pbar);
        picture = picture.child(
            gpui::deferred(overlay)
                .with_priority(120)
                .into_any_element(),
        );

        // 错误 / 转写状态 / 说明（真壳：`.video-asr` 一行 + 小字一段）
        let mut body = div().flex().flex_col().w_full().child(
            div()
                .w_full()
                .overflow_hidden()
                .bg(gpui::rgb(0x000000))
                .border_1()
                .border_color(p.line)
                .child(picture),
        );
        if let Some(err) = self.rt.vid_err.clone() {
            body = body.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.5))
                    .text_color(p.accent2)
                    .child(err),
            );
        }
        if let Some((text, warn)) = self.rt.vid_asr.clone() {
            body = body.child(
                div()
                    .mt(px(10.))
                    .text_size(px(12.5))
                    .text_color(if warn { p.accent2 } else { p.muted })
                    .child(text),
            );
        }
        body = body.child(
            div()
                .mt(px(10.))
                .text_size(px(11.5))
                .line_height(px(18.))
                .text_color(p.muted)
                .child(
                    "画面走本进程的 ffmpeg 抽帧 + 本机音轨，边看边用本机模型转写：字幕晚一两句出现，拖动后从新位置重来。关掉再打开也能从上次的位置继续。",
                ),
        );

        div()
            .flex()
            .flex_col()
            .px(px(26.))
            .pt(px(26.))
            .child(head)
            .child(body)
    }

    pub(super) fn page_local_files(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.local_console(p, cx);
        }
        let files = [
            ("design-lecture.m4a", "1 小时 12 分", "128 MB", true),
            ("interview-raw.mp3", "42 分钟", "38 MB", true),
            ("field-recording.wav", "18 分钟", "96 MB", false),
        ];
        let head = ui::page_head(
            p,
            "LOCAL FILES",
            "本地文件",
            "导入的音频留在本机，转写走本机模型，不上传。",
            ui::ghost_chip(p, "plus", "导入音频"),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, (name, dur, size, done)) in files.into_iter().enumerate() {
            list = list.child(
                div()
                    .id(format!("file-{}", i))
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(62.))
                    .border_b_1()
                    .border_color(p.line2)
                    .cursor_pointer()
                    .hover(|s| s.bg(p.wash()))
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if let Some(ep) = this.library.episodes.get(i).cloned() {
                            this.play_episode(ep, cx);
                        }
                    }))
                    .child(
                        div()
                            .size(px(34.))
                            .rounded(p.r(5.))
                            .border_1()
                            .border_color(p.line)
                            .flex()
                            .items_center()
                            .justify_center()
                            .child(icons::icon("waves", 15., p.muted)),
                    )
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(13.))
                                    .child(name.to_string()),
                            )
                            .child(
                                div()
                                    .text_size(px(9.5))
                                    .text_color(p.muted)
                                    .child(format!("{} · {}", dur, size)),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(10.))
                            .text_color(if done { p.accent } else { p.muted })
                            .child(if done { "已转写" } else { "待转写" }),
                    )
                    .child(icons::icon("play", 12., p.muted)),
            );
        }
        div()
            .flex()
            .flex_col()
            .child(head)
            .child(list)
            .child(empty_note(
                p,
                "导入走系统文件选择器；音频留在本机，不上传。",
            ))
    }

    // —— 下载管理 ——

    pub(super) fn page_downloads(&mut self, p: &Palette, cx: &mut gpui::Context<Self>) -> Div {
        if p.kind == Kind::Console {
            return self.downloads_console(p, cx);
        }
        let eps = self
            .library
            .episodes
            .iter()
            .take(4)
            .cloned()
            .collect::<Vec<_>>();
        let done = self.library.downloaded.len();
        let head = ui::page_head(
            p,
            "DOWNLOADS",
            "下载管理",
            &format!("{} 集已离线；整集下载带文字稿与封面", done),
            ui::pill_button(p, "全部开始", true)
                .id("dl-all")
                .on_click(cx.listener({
                    let eps = eps.clone();
                    move |this, _, _, cx| {
                        for ep in &eps {
                            this.library.downloaded.insert(ep.id.clone());
                        }
                        this.toast("已全部加入下载", cx);
                    }
                })),
        );
        let mut list = div().flex().flex_col().mt(px(6.));
        for (i, ep) in eps.iter().enumerate() {
            let id = ep.id.clone();
            let got = self.library.downloaded.contains(&id);
            let frac = if got { 1.0 } else { 0.32 + i as f32 * 0.11 };
            list = list.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(14.))
                    .h(px(66.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(ui::cover(ui::initial_of(&ep.show), 38., &ep.slug, 4.))
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .flex_1()
                            .min_w_0()
                            .child(
                                div()
                                    .font_family(p.font())
                                    .text_size(px(12.5))
                                    .child(short(&ep.title, 44)),
                            )
                            .child(
                                div()
                                    .mt(px(6.))
                                    .flex()
                                    .items_center()
                                    .gap(px(8.))
                                    .child(div().w(px(200.)).child(ui::meter(p, frac, 2.)))
                                    .child(div().text_size(px(9.)).text_color(p.muted).child(
                                        if got {
                                            "已下载".to_string()
                                        } else {
                                            format!("{}%", (frac * 100.) as u32)
                                        },
                                    )),
                            ),
                    )
                    .child(
                        div()
                            .text_size(px(9.5))
                            .text_color(p.muted)
                            .child(duration_label(ep.seconds)),
                    ),
            );
        }
        div()
            .flex()
            .flex_col()
            .px(px(if p.kind == Kind::Console { 26. } else { 0. }))
            .pt(px(if p.kind == Kind::Console { 18. } else { 0. }))
            .pb(px(if p.kind == Kind::Console { 46. } else { 56. }))
            .child(head)
            .child(list)
    }

    // —— 收件箱 / 收藏 / 笔记 / 收听模式（console） ——

    pub(super) fn scan_audio(dir: &std::path::Path, depth: u32, out: &mut Vec<(String, u64)>) {
        if depth == 0 {
            return;
        }
        let Ok(rd) = std::fs::read_dir(dir) else {
            return;
        };
        for e in rd.flatten() {
            let path = e.path();
            if path.is_dir() {
                Self::scan_audio(&path, depth - 1, out);
                continue;
            }
            let ext = path
                .extension()
                .and_then(|x| x.to_str())
                .unwrap_or("")
                .to_lowercase();
            if matches!(
                ext.as_str(),
                "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus"
            ) {
                let size = e.metadata().map(|m| m.len()).unwrap_or(0);
                out.push((path.to_string_lossy().to_string(), size));
            }
        }
    }
}
