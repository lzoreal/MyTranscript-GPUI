//! 「下载管理」页（真壳 `page-downloads` + downloads 插件 `renderDownloads`）。
//!
//! 数据一律以 `media/` 实际落盘为准（`library.dl_files` 是它的扫描缓存）：
//! 不再看 `downloaded` 标记自说自话，删文件也会真的删磁盘。
//! 分组 / 排序 / 文案与真壳 `downloadInfo` + `downloadsHTML` 对齐。

use super::super::*;
use crate::app::{AppState, Page, short};
use crate::data::Episode;
use crate::icons;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, FontWeight, div, px};

/// 一集的展示信息（真壳 `downloadInfo`）：节目名 + 集标题 + 封面种子。
#[derive(Clone)]
struct Row {
    id: String,
    show: String,
    title: String,
    bytes: u64,
    tr_bytes: u64,
    has_tr: bool,
    /// 这一集有公开文字稿 URL（真壳 `canAddTranscript`），可点「＋ 字幕」补拉
    can_add: bool,
}

impl AppState {
    /// 按 id 反查目录里的这一集；没有（例如 feed 换过）就返回 None。
    fn ep_by_id(&self, id: &str) -> Option<Episode> {
        self.library
            .episodes()
            .iter()
            .find(|e| e.id == id)
            .cloned()
            .or_else(|| self.library.queue().iter().find(|e| e.id == id).cloned())
    }

    fn dl_rows(&self) -> Vec<Row> {
        self.library
            .dl_files()
            .iter()
            .map(|f| {
                let ep = self.ep_by_id(&f.id);
                Row {
                    id: f.id.clone(),
                    show: ep
                        .as_ref()
                        .map(|e| e.show.clone())
                        .unwrap_or_else(|| "未知节目".into()),
                    title: ep
                        .as_ref()
                        .map(|e| e.title.clone())
                        .unwrap_or_else(|| format!("单集 {}", short(&f.id, 12))),
                    bytes: f.bytes,
                    tr_bytes: f.tr_bytes,
                    has_tr: f.has_tr,
                    can_add: ep
                        .as_ref()
                        .map(|e| !e.transcript_url.is_empty())
                        .unwrap_or(false),
                }
            })
            .collect()
    }

    /// 在飞 / 失败行的标题（真壳 `downloadInfo().groupName + title`）。
    /// 这些行还没有落盘文件，所以不能走 `dl_rows()`，直接查目录。
    fn dl_label(&self, id: &str) -> String {
        match self.ep_by_id(id) {
            Some(ep) => format!("{} · {}", ep.show, ep.title),
            None => format!("单集 {}", short(id, 12)),
        }
    }

    pub(in crate::pages) fn downloads_console(
        &mut self,
        p: &Palette,
        cx: &mut gpui::Context<Self>,
    ) -> Div {
        let rows = self.dl_rows();
        let total_bytes: u64 = rows.iter().map(|r| r.bytes + r.tr_bytes).sum();
        let mut shows: Vec<&str> = rows.iter().map(|r| r.show.as_str()).collect();
        shows.sort_unstable();
        shows.dedup();
        let show_n = shows.len();
        let in_flight = self.rt.dl_progress().is_some();
        let failed = self.rt.dl_err().is_some();
        let subtitle_on = self.module_on("transcript");
        let batch_asr = self.rt.dl_asr_batch();
        let cur_asr = self.rt.dl_asr().clone();
        let cur_pct = self
            .rt
            .dl_asr_prog()
            .as_ref()
            .and_then(|(id, pct)| (cur_asr.as_deref() == Some(id.as_str())).then_some(*pct))
            .flatten();
        let stopping_asr = self.rt.dl_asr_stopping();

        // 真壳 `downloadsHint`：段落按「有条目 → 下载中 → 转写中 → 失败」拼
        let hint = {
            let mut parts: Vec<String> = Vec::new();
            if !rows.is_empty() {
                parts.push(format!(
                    "{} 集 · {} 个节目 · 共 {}",
                    rows.len(),
                    show_n,
                    crate::app::soundbite::bytes_label(total_bytes)
                ));
            }
            if in_flight {
                parts.push("1 个下载中".into());
            }
            if let Some((_, total)) = batch_asr {
                parts.push(format!("{total} 个转写中"));
            } else if cur_asr.is_some() {
                parts.push("1 个转写中".into());
            }
            if failed {
                parts.push("1 个失败".into());
            }
            if parts.is_empty() {
                String::new()
            } else {
                parts.join(" · ")
            }
        };

        let head = ui::page_head(
            p,
            "OFFLINE LIBRARY",
            "下载管理",
            &hint,
            ui::pill_button(self.rt.motion(), p, "↻ 刷新", false)
                .id("dl-console-refresh")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.refresh_media();
                    this.toast("已重新核对离线文件", cx);
                })),
        );

        let focused = self.ui.field_focus() == Some(crate::form::Field::DlQ);
        let field = self.input_row_bare_grow(p, crate::form::Field::DlQ, 39., cx);
        let search = div()
            .id("dl-search")
            .flex()
            .items_center()
            .gap(px(8.))
            .when(p.pack.poster(), |d| d.h(px(45.4)).py(px(5.)))
            .when(!p.pack.poster(), |d| d.h(px(41.)))
            .pl(px(13.))
            .pr(px(6.))
            .when(p.pack == crate::theme::Pack::LiquidGlass, |d| {
                d.rounded_full()
                    .border_1()
                    .border_color(if focused {
                        p.accent
                    } else {
                        crate::theme::tokens::fixed_rgba_ffffff20()
                    })
                    .bg(crate::theme::tokens::fixed_rgba_060b1566())
            })
            .when(p.pack == crate::theme::Pack::Glass2, |d| {
                d.rounded(px(14.))
                    .border_1()
                    .border_color(if focused {
                        p.accent
                    } else {
                        crate::theme::tokens::white_80()
                    })
                    .bg(crate::theme::tokens::fixed_rgba_ffffffb8())
            })
            .when(!p.pack.island(), |d| {
                d.rounded(px(11.))
                    .border_1()
                    .border_color(if focused {
                        p.accent
                    } else if p.pack.poster() {
                        crate::theme::tokens::fixed_rgba_ffffff1a()
                    } else {
                        p.line
                    })
                    .bg(if p.pack.poster() {
                        crate::theme::tokens::fixed_rgba_ffffff0b()
                    } else {
                        p.panel
                    })
            })
            .cursor_text()
            .child(icons::icon("search", 14., p.dim))
            .child(field)
            .on_mouse_down(
                gpui::MouseButton::Left,
                cx.listener(|this, _, window, cx| {
                    *this.ui.field_focus_mut() = Some(crate::form::Field::DlQ);
                    let handle = this.ui.field_handle().clone();
                    window.focus(&handle, cx);
                    cx.stop_propagation();
                    cx.notify();
                }),
            );

        // 空态不需要搜索框，避免「只有一个下拉框却什么都搜不到」的困惑；
        // 海报墙下空态本身就是唯一面板，外层再从卡片改成无框容器，避免双框。
        let has_entries = !rows.is_empty() || in_flight || failed;
        // 真壳 `.card:has(.empty-line)` 会去掉外层卡片底/边/内距：浮岛空态下只留
        // 独立的搜索条和 `.empty-line` 虚线空态框，避免大卡里再套一层卡。
        let bare = p.pack.island() && !has_entries;
        let mut card = div().flex().flex_col().gap(px(if bare { 0. } else { 10. }));
        // AES-01：海报墙「去容器」——下载列表不留外层卡，行直接落在暗房底上。
        if !p.pack.poster() && !bare {
            card = card
                .p(px(18.))
                .border_1()
                .border_color(p.surface_line())
                .rounded(p.r(10.))
                .bg(p.surface());
        }
        if has_entries || p.pack.island() {
            card = card.child(search);
        }

        let q = self.ui.dl_q().trim().to_lowercase();
        let match_q = |r: &Row| {
            q.is_empty()
                || format!("{} {}", r.show, r.title)
                    .to_lowercase()
                    .contains(&q)
        };

        // —— 批量转写条（真壳 `downloadsBatchHTML`）——
        let missing_n = rows.iter().filter(|r| !r.has_tr).count();
        if subtitle_on && has_entries && (missing_n > 0 || cur_asr.is_some()) {
            let cur_title = cur_asr
                .as_ref()
                .and_then(|id| rows.iter().find(|r| &r.id == id).map(|r| r.title.clone()));
            let pct_note = if stopping_asr {
                " · 正在停止…".to_string()
            } else {
                cur_pct.map(|p| format!(" · {:.0}%", p)).unwrap_or_default()
            };
            let label = if let Some((done, total)) = batch_asr {
                format!(
                    "正在批量转写 {done}/{total} · {}{pct_note}",
                    cur_title.unwrap_or_else(|| "本机音频".into())
                )
            } else if cur_asr.is_some() {
                format!(
                    "正在转写 · {}{pct_note}",
                    cur_title.unwrap_or_else(|| "本机音频".into())
                )
            } else {
                format!("{missing_n} 集缺文字稿")
            };
            let mut bar = div()
                .flex()
                .items_center()
                .gap(px(10.))
                .when(p.pack.island(), |d| d.mt(px(4.)).mb(px(6.)))
                .when(!p.pack.island(), |d| {
                    d.px(px(11.))
                        .py(px(8.))
                        .rounded(px(8.))
                        .border_1()
                        .border_color(p.line)
                        .when(p.pack.poster(), |x| {
                            x.bg(crate::theme::tokens::fixed_rgba_ffffff0b())
                        })
                })
                .child(
                    div()
                        .flex_1()
                        .min_w(px(0.))
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.muted)
                        .child(label),
                );
            if cur_asr.is_some() {
                bar = bar.child(
                    div()
                        .id("dl-asr-stop")
                        .tooltip(ui::tip("停止当前转写任务（结束后已完成的集保留文字稿）"))
                        .flex()
                        .items_center()
                        .gap(px(5.))
                        .px(px(9.))
                        .h(px(26.))
                        .rounded(px(6.))
                        .border_1()
                        .border_color(
                            self.rt
                                .motion()
                                .hover_color("dl-asr-stop", p.line, p.accent),
                        )
                        .text_size(crate::ui::fs(11.))
                        .text_color(if stopping_asr { p.accent_ink } else { p.ink })
                        .cursor_pointer()
                        .relative()
                        .child(self.rt.motion().hover_probe("dl-asr-stop", "dl-asr-stop"))
                        .child(if stopping_asr {
                            "正在停止…"
                        } else {
                            "■ 停止"
                        })
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.cancel_download_asr(cx);
                        })),
                );
            } else if batch_asr.is_none() {
                bar = bar.child(
                    div()
                        .id("dl-transcribe-missing")
                        .tooltip(ui::tip(
                            "用本机 Whisper 逐集转写这些已下载但缺文字稿的单集；一次只跑一集",
                        ))
                        .flex()
                        .items_center()
                        .gap(px(5.))
                        .px(px(9.))
                        .h(px(26.))
                        .rounded(px(6.))
                        .border_1()
                        .border_color(self.rt.motion().hover_color(
                            "dl-transcribe-missing",
                            p.line,
                            p.accent,
                        ))
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.ink)
                        .cursor_pointer()
                        .relative()
                        .child(
                            self.rt
                                .motion()
                                .hover_probe("dl-transcribe-missing", "dl-transcribe-missing"),
                        )
                        .child(format!("⚡ 批量转写缺稿 {missing_n} 集"))
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.transcribe_missing_downloads(cx);
                        })),
                );
            }
            card = card.child(bar);
        }

        // —— 失败行（真壳 `dl-error-row`）——
        if let Some((id, msg)) = self.rt.dl_err().clone() {
            let label = self.dl_label(&id);
            card = card.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(10.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(3.))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(13.))
                                    .text_color(p.ink)
                                    .child(label),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(msg),
                            ),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.accent)
                            .child("失败"),
                    )
                    .child(
                        div()
                            .id("dl-retry")
                            .ml(px(10.))
                            .px(px(9.))
                            .h(px(24.))
                            .flex()
                            .items_center()
                            .rounded(px(6.))
                            .border_1()
                            .border_color(self.rt.motion().hover_color("dl-retry", p.line, p.line2))
                            .text_size(crate::ui::fs(11.))
                            .text_color(p.ink)
                            .cursor_pointer()
                            .relative()
                            .child(self.rt.motion().hover_probe("dl-retry", "dl-retry"))
                            .child(self.rt.motion().hover_wash(
                                "dl-retry",
                                gpui::Hsla::from(p.soft),
                                px(6.),
                            ))
                            .child("↻ 重试")
                            .on_click(cx.listener({
                                let id = id.clone();
                                move |this, _, _, cx| {
                                    *this.rt.dl_err_mut() = None;
                                    this.ep_download(&id, cx);
                                }
                            })),
                    ),
            );
        }

        // —— 下载中行（真壳 `dl-active-row`：进度条 + 已收/总量）——
        if let Some((id, got, total)) = self.rt.dl_progress().clone() {
            let label = self.dl_label(&id);
            let pct = if total > 0 {
                (got as f32 / total as f32) * 100.
            } else {
                0.
            };
            let size = if total > 0 {
                format!(
                    "{} / {}",
                    crate::app::soundbite::bytes_label(got),
                    crate::app::soundbite::bytes_label(total)
                )
            } else {
                "准备中".to_string()
            };
            let state = if total > 0 {
                format!("下载中 {}% · {}", pct.round() as u32, size)
            } else {
                format!("正在准备 · {}", size)
            };
            card = card.child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(12.))
                    .py(px(10.))
                    .border_b_1()
                    .border_color(p.line2)
                    .child(
                        div()
                            .flex_1()
                            .min_w(px(0.))
                            .flex()
                            .flex_col()
                            .gap(px(5.))
                            .child(
                                div()
                                    .text_size(crate::ui::fs(13.))
                                    .text_color(p.ink)
                                    .child(label),
                            )
                            .child(
                                div()
                                    .text_size(crate::ui::fs(10.5))
                                    .text_color(p.muted)
                                    .child(state),
                            )
                            .child(
                                div().h(px(4.)).w_full().rounded(px(2.)).bg(p.line).child(
                                    div()
                                        .h(px(4.))
                                        .w(gpui::relative(pct / 100.))
                                        .rounded(px(2.))
                                        .bg(p.accent),
                                ),
                            ),
                    )
                    .child(
                        div()
                            .text_size(crate::ui::fs(10.5))
                            .text_color(p.accent)
                            .child("下载中"),
                    ),
            );
        }

        // —— 分组列表 / 空态 ——
        // 真壳：有在飞/失败的行时不再显示空态（否则「还没有下载」和进度行会同时出现）
        if rows.is_empty() && !in_flight && !failed {
            let mut cta = div().flex().items_center().gap(px(8.)).child(
                ui::pill_button(self.rt.motion(), p, "去播客库", false)
                    .id("dl-go-lib")
                    .on_click(cx.listener(|this, _, _, cx| this.go(Page::Library, cx))),
            );
            if self.current_episode().is_some() {
                cta = cta.child(
                    ui::pill_button(self.rt.motion(), p, "打开当前单集", false)
                        .id("dl-go-ep")
                        .on_click(cx.listener(|this, _, _, cx| {
                            *this.ui.page_mut() = Page::Episode;
                            cx.notify();
                        })),
                );
            }
            let empty_text = "还没有下载到本机的单集。";
            if p.pack.island() {
                card = card.child(
                    div()
                        .my(px(14.))
                        .child(Self::con_empty(p, empty_text, None, 260., 0.)),
                );
            } else if p.pack.poster() {
                card = card.child(div().my(px(14.)).child(Self::con_empty(
                    p,
                    empty_text,
                    Some(cta.into_any_element()),
                    210.,
                    14.,
                )));
            } else {
                card = card.child(
                    div()
                        .flex()
                        .flex_col()
                        .items_center()
                        .justify_center()
                        .gap(px(12.))
                        .h(px(190.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child(empty_text)
                        .child(cta),
                );
            }
        } else if !rows.is_empty() {
            let visible: Vec<Row> = rows.iter().filter(|r| match_q(r)).cloned().collect();
            if visible.is_empty() {
                card = card.child(
                    div()
                        .flex()
                        .items_center()
                        .justify_center()
                        .h(px(140.))
                        .text_size(crate::ui::fs(11.5))
                        .text_color(p.muted)
                        .child("没有匹配的下载。"),
                );
            }
            // 按节目分组（真壳：组名 localeCompare(zh) 排序，组内按集标题排序）
            let mut groups: Vec<(String, Vec<Row>)> = Vec::new();
            for r in visible {
                match groups.iter_mut().find(|(n, _)| *n == r.show) {
                    Some(g) => g.1.push(r),
                    None => groups.push((r.show.clone(), vec![r])),
                }
            }
            groups.sort_by(|a, b| a.0.cmp(&b.0));
            for (show, mut list) in groups {
                list.sort_by(|a, b| a.title.cmp(&b.title));
                let gtotal: u64 = list.iter().map(|r| r.bytes + r.tr_bytes).sum();
                card = card.child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(12.))
                        .pt(px(10.))
                        .child(ui::cover(
                            self.rt.art(),
                            ui::initial_of(&show),
                            44.,
                            &show,
                            6.,
                        ))
                        .child(
                            div()
                                .flex()
                                .flex_col()
                                .gap(px(3.))
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(15.))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(p.ink)
                                        .child(show.clone()),
                                )
                                .child(
                                    div()
                                        .text_size(crate::ui::fs(10.5))
                                        .text_color(p.muted)
                                        .child(format!(
                                            "{} 集 · {}",
                                            list.len(),
                                            crate::app::soundbite::bytes_label(gtotal)
                                        )),
                                ),
                        ),
                );
                for r in list {
                    let id = r.id.clone();
                    let row_asr_err = self.rt.dl_asr_err().get(&id).cloned();
                    let row_transcribing = self.rt.dl_asr().as_deref() == Some(id.as_str());
                    let row_pct = self
                        .rt
                        .dl_asr_prog()
                        .as_ref()
                        .and_then(|(pid, pct)| (pid == &id).then_some(*pct))
                        .flatten();
                    let row_stopping = row_transcribing && self.rt.dl_asr_stopping();
                    let meta = if r.has_tr {
                        format!(
                            "{} · 文字稿 {}",
                            crate::app::soundbite::bytes_label(r.bytes),
                            crate::app::soundbite::bytes_label(r.tr_bytes)
                        )
                    } else {
                        format!("{} · 仅音频", crate::app::soundbite::bytes_label(r.bytes))
                    };
                    let meta = match &row_asr_err {
                        Some(e) => format!("转写失败：{e}"),
                        None => meta,
                    };
                    card = card.child(
                        div()
                            .id(format!("dl-row-{}", r.id))
                            .flex()
                            .items_center()
                            .gap(px(12.))
                            .h(px(56.))
                            .border_b_1()
                            .border_color(crate::theme::tokens::white_04())
                            .child(
                                div()
                                    .flex_1()
                                    .min_w(px(0.))
                                    .flex()
                                    .flex_col()
                                    .gap(px(3.))
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(13.))
                                            .text_color(p.ink)
                                            .whitespace_nowrap()
                                            .overflow_hidden()
                                            .child(r.title.clone()),
                                    )
                                    .child(
                                        div()
                                            .text_size(crate::ui::fs(10.5))
                                            .text_color(if row_asr_err.is_some() {
                                                p.accent
                                            } else {
                                                p.muted
                                            })
                                            .whitespace_nowrap()
                                            .overflow_hidden()
                                            .child(meta),
                                    ),
                            )
                            .when(subtitle_on && !r.has_tr && r.can_add, |d| {
                                let id2 = id.clone();
                                d.child(
                                    div()
                                        .id(format!("dl-sub-{}", id))
                                        .tooltip(ui::tip("从公开源重新拉取这一集的官方文字稿"))
                                        .flex()
                                        .items_center()
                                        .gap(px(5.))
                                        .text_size(crate::ui::fs(11.5))
                                        .relative()
                                        .cursor_pointer()
                                        .text_color(self.rt.motion().hover_color(
                                            format!("dl-sub-{}", id),
                                            p.muted,
                                            p.ink,
                                        ))
                                        .child(self.rt.motion().hover_probe(
                                            format!("dl-sub-{}", id),
                                            format!("dl-sub-{}", id),
                                        ))
                                        .child("＋ 字幕")
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            this.fetch_download_transcript(&id2, cx);
                                        })),
                                )
                            })
                            .when(subtitle_on && !r.has_tr, |d| {
                                if row_transcribing {
                                    let txt = if row_stopping {
                                        "正在停止…".to_string()
                                    } else if let Some(pct) = row_pct {
                                        format!("转写中 {pct:.0}%")
                                    } else {
                                        "转写中…".to_string()
                                    };
                                    d.child(
                                        div().text_size(crate::ui::fs(11.5)).text_color(p.accent).child(txt),
                                    )
                                } else {
                                    let id2 = id.clone();
                                    let failed = row_asr_err.is_some();
                                    d.child(
                                        div()
                                            .id(format!("dl-tr-{}", id))
                                            .tooltip(ui::tip(
                                                "用本机 Whisper 模型转写这一集（不联网；CPU 跑，可能几分钟）",
                                            ))
                                            .when(self.busy(crate::events::Task::Asr), |d| {
                                                d.opacity(0.5)
                                            })
                                            .flex()
                                            .items_center()
                                            .gap(px(5.))
                                            .text_size(crate::ui::fs(11.5))
                                            .relative()
                                            .cursor_pointer()
                                            .text_color(self.rt.motion().hover_color(
                                                format!("dl-tr-{}", id),
                                                p.muted,
                                                p.accent_ink,
                                            ))
                                            .child(self.rt.motion().hover_probe(
                                                format!("dl-tr-{}", id),
                                                format!("dl-tr-{}", id),
                                            ))
                                            .child(if failed { "↻ 转写" } else { "✎ 转写" })
                                            .on_click(cx.listener(move |this, _, _, cx| {
                                                this.transcribe_downloaded(&id2, cx);
                                            })),
                                    )
                                }
                            })
                            .child(
                                div()
                                    .id(format!("dl-play-{}", id))
                                    .tooltip(ui::tip("播放本机音频文件"))
                                    .flex()
                                    .items_center()
                                    .gap(px(5.))
                                    .text_size(crate::ui::fs(11.5))
                                    .relative()
                                    .cursor_pointer()
                                    .text_color(self.rt.motion().hover_color(
                                        format!("dl-play-{}", id),
                                        p.soft,
                                        p.accent_ink,
                                    ))
                                    .child(self.rt.motion().hover_probe(
                                        format!("dl-play-{}", id),
                                        format!("dl-play-{}", id),
                                    ))
                                    .child(icons::icon("play", 10., p.soft))
                                    .child("播放")
                                    .on_click(cx.listener({
                                        let id = id.clone();
                                        move |this, _, _, cx| {
                                            // 已离线的集直接放本机文件（真壳 playOffline）
                                            let ep =
                                                this.ep_by_id(&id).unwrap_or_else(|| Episode {
                                                    id: id.clone(),
                                                    title: format!("单集 {}", short(&id, 12)),
                                                    ..Default::default()
                                                });
                                            this.play_episode(ep, cx);
                                            *this.ui.page_mut() = Page::Reader;
                                            cx.notify();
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
                                    .text_size(crate::ui::fs(11.5))
                                    .relative()
                                    .cursor_pointer()
                                    .text_color(self.rt.motion().hover_color(
                                        format!("dl-del-{}", id),
                                        p.muted,
                                        p.ink,
                                    ))
                                    .child(self.rt.motion().hover_probe(
                                        format!("dl-del-{}", id),
                                        format!("dl-del-{}", id),
                                    ))
                                    .child("✕ 删除")
                                    .on_click(cx.listener({
                                        let id = id.clone();
                                        move |this, _, _, cx| {
                                            this.dl_remove(&id, cx);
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
            .px(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pt(px(
                if p.kind == crate::theme::Kind::Console && !p.pack.poster() {
                    26.
                } else {
                    0.
                },
            ))
            .pb(px(46.))
            .child(head)
            .child(card)
    }
}
