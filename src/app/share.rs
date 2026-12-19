use crate::app::*;
use crate::data::clock;
impl AppState {
    /// 分享浮层三项：复制单集链接 / 导出双语文字稿（SRT）/ 分享当前句。
    /// 都是真动作：剪贴板走 `cmd /C clip`，导出真写文件，当前句取 `doc.cues` 里正在播的那条。
    pub fn share_action(&mut self, which: usize, cx: &mut gpui::Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在播的单集", cx);
            return;
        };
        match which {
            0 => {
                let url = format!("myt://episode/{}/{}", ep.slug, ep.id);
                copy_to_clipboard(&url);
                self.toast("单集链接已复制", cx);
            }
            1 => {
                // 兼容旧入口：直接按默认 SRT 导出（新流程走 export_subtitle 三选一）
                self.export_subtitle("srt", cx);
            }
            _ => {
                let t = self.library.elapsed() as f64;
                let cue = self
                    .rt
                    .doc()
                    .as_ref()
                    .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t).cloned());
                let text = match cue {
                    Some(c) => format!(
                        "{} @ {}\n{}\n{}",
                        short(&ep.title, 40),
                        clock(c.t as f32),
                        c.en.trim(),
                        c.zh.clone().unwrap_or_default().trim()
                    ),
                    None => format!(
                        "{} @ {}",
                        short(&ep.title, 40),
                        clock(self.library.elapsed())
                    ),
                };
                copy_to_clipboard(&text);
                self.toast("当前句已复制（带时间戳）", cx);
            }
        }
    }

    /// 真壳 `exportSubtitle(kind)`（06-catalog-feeds-search.js:421）：SRT / VTT / 纯文本三选一。
    /// `srt` 序号 + 逗号毫秒；`vtt` 前缀 `WEBVTT\n\n` + 点毫秒；`txt` cues 的 text(+zh) 用 `\n\n` 连接。
    pub fn export_subtitle(&mut self, kind: &str, cx: &mut gpui::Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在播的单集", cx);
            return;
        };
        let Some(doc) = self.rt.doc().as_ref() else {
            self.toast("当前单集没有可导出的文字稿。", cx);
            return;
        };
        if doc.cues.is_empty() {
            self.toast("当前单集没有可导出的文字稿。", cx);
            return;
        }
        let out = build_subtitle_export(&doc.cues, kind);
        let dir = dirs_export();
        let _ = std::fs::create_dir_all(&dir);
        let safe = export_safe_name(&ep.title);
        let ext = match kind {
            "vtt" => "vtt",
            "txt" => "txt",
            _ => "srt",
        };
        let path = dir.join(format!("{safe}.{ext}"));
        match std::fs::write(&path, out) {
            Ok(_) => self.toast(format!("已导出 {}", path.display()), cx),
            Err(e) => self.toast(format!("导出失败：{e}"), cx),
        }
    }

    /// 精听第 3 步：当前句连播 `times` 遍（真 seek 回句首，不靠 UI 假装）。
    pub fn repeat_cue(&mut self, times: u8) {
        let t = self.library.elapsed() as f64;
        let range = self.rt.doc().as_ref().and_then(|doc| {
            let cue = doc.cues.iter().rev().find(|c| c.t <= t)?;
            let start = (cue.t * 1000.).max(0.) as u64;
            let end = cue
                .words
                .last()
                .map(|w| w.e * 1000.)
                .unwrap_or((cue.t + 6.) * 1000.)
                .max(start as f64 + 800.) as u64;
            Some((start, end))
        });
        let Some((start, end)) = range else {
            return;
        };
        let audio = self.rt.audio().clone();
        crate::task::spawn("share-card", move || {
            for _ in 0..times {
                audio.seek(start);
                audio.resume();
                let t0 = std::time::Instant::now();
                while (audio.shared.pos() * 1000.) < end as f64 && t0.elapsed().as_secs_f64() < 40.
                {
                    std::thread::sleep(std::time::Duration::from_millis(80));
                }
            }
            audio.pause();
        });
    }

    /// 真壳 `shareCurrentCue()`：把当前句画成 1080×1080 分享图并落盘（Downloads），弹 toast。
    /// 当前句为空时只弹警告，不弹任何面板。
    pub fn share_cue_card(&mut self, cx: &mut Context<Self>) {
        let t = self.library.elapsed() as f64;
        let hit = self
            .rt
            .doc()
            .as_ref()
            .and_then(|d| d.cues.iter().rev().find(|c| c.t <= t).cloned());
        let Some(cue) = hit else {
            self.toast("先播放到一句再分享。", cx);
            return;
        };
        if cue.en.trim().is_empty() && cue.zh.as_deref().unwrap_or("").trim().is_empty() {
            self.toast("先播放到一句再分享。", cx);
            return;
        }
        let show = self
            .current_episode()
            .map(|e| e.show.clone())
            .unwrap_or_else(|| "MyTranscript".into());
        let sec = cue.t.max(0.).round() as i64;
        let card = crate::sharecard::Card {
            kind: crate::sharecard::Kind::Share,
            show: &show,
            title: "",
            en: cue.en.trim(),
            zh: cue.zh.as_deref().unwrap_or("").trim(),
            time: &clock(cue.t as f32),
            stem: format!("cue-{sec}"),
        };
        match crate::sharecard::render(&card) {
            Ok(path) => self.toast(format!("分享图已保存：{}", path.display()), cx),
            Err(e) => {
                // 平台没有 System.Drawing 时如实降级，并仍然给出可用的文本。
                let text = format!(
                    "{} @ {}\n{}\n{}",
                    show,
                    clock(cue.t as f32),
                    cue.en.trim(),
                    cue.zh.as_deref().unwrap_or("").trim()
                );
                copy_to_clipboard(&text);
                self.toast(format!("分享图不可用（{e}），已复制文本"), cx);
            }
        }
    }

    /// 导出格式选择弹层主体：说明 + SRT / VTT / 纯文本 / 取消（真壳 openModal 版式）。
    pub(crate) fn sheet_arm_export_sub(
        &mut self,
        mut body: gpui::Div,
        p: &crate::theme::Palette,
        cx: &mut gpui::Context<Self>,
    ) -> gpui::Div {
        use gpui::{MouseButton, div, px};
        let label = |t: &'static str, id: &'static str| {
            div()
                .id(id)
                .px(px(14.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(12.))
                .text_color(p.ink)
                .cursor_pointer()
                .hover(move |s| s.bg(p.wash()))
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|_, _, _, cx| cx.stop_propagation()),
                )
                .child(t)
        };
        let b_srt = label("SRT", "ex-srt").on_click(cx.listener(|this, _, _, cx| {
            *this.ui.sheet_mut() = None;
            this.export_subtitle("srt", cx);
        }));
        let b_vtt = label("VTT", "ex-vtt").on_click(cx.listener(|this, _, _, cx| {
            *this.ui.sheet_mut() = None;
            this.export_subtitle("vtt", cx);
        }));
        let b_txt = label("纯文本", "ex-txt").on_click(cx.listener(|this, _, _, cx| {
            *this.ui.sheet_mut() = None;
            this.export_subtitle("txt", cx);
        }));
        let b_cancel = label("取消", "ex-cancel").on_click(cx.listener(|this, _, _, cx| {
            *this.ui.sheet_mut() = None;
            cx.notify();
        }));
        body = body.child(
            div()
                .text_size(px(12.))
                .text_color(p.muted)
                .line_height(px(18.))
                .child("导出当前单集的文字稿；双语会同时写入两种语言。"),
        );
        body.child(
            div()
                .flex()
                .flex_wrap()
                .items_center()
                .gap(px(8.))
                .mt(px(12.))
                .child(b_srt)
                .child(b_vtt)
                .child(b_txt)
                .child(b_cancel),
        )
    }
}

/// 真壳 `exportSubtitle(kind)`：把文字稿拼成对应格式。
pub(crate) fn build_subtitle_export(cues: &[crate::transcript::Cue], kind: &str) -> String {
    let end_of = |i: usize, c: &crate::transcript::Cue| -> f64 {
        c.words
            .last()
            .map(|w| w.e)
            .or_else(|| cues.get(i + 1).map(|n| n.t))
            .unwrap_or(c.t + 4.)
    };
    if kind == "txt" {
        return cues
            .iter()
            .map(|c| {
                let zh = c.zh.as_deref().unwrap_or("").trim();
                if zh.is_empty() {
                    c.en.trim().to_string()
                } else {
                    format!("{}\n{}", c.en.trim(), zh)
                }
            })
            .collect::<Vec<_>>()
            .join("\n\n");
    }
    let mut out = String::new();
    if kind == "vtt" {
        out.push_str("WEBVTT\n\n");
    }
    for (i, c) in cues.iter().enumerate() {
        let end = end_of(i, c);
        let biling = |c: &crate::transcript::Cue| {
            let zh = c.zh.as_deref().unwrap_or("").trim();
            if zh.is_empty() {
                c.en.trim().to_string()
            } else {
                format!("{}\n{}", c.en.trim(), zh)
            }
        };
        if kind == "vtt" {
            out.push_str(&format!(
                "{} --> {}\n{}\n\n",
                export_stamp(c.t, false),
                export_stamp(end, false),
                biling(c)
            ));
        } else {
            out.push_str(&format!(
                "{}\n{} --> {}\n{}\n\n",
                i + 1,
                export_stamp(c.t, true),
                export_stamp(end, true),
                biling(c)
            ));
        }
    }
    out
}

/// SRT 用逗号毫秒，VTT 用点毫秒。
pub(crate) fn export_stamp(secs: f64, comma: bool) -> String {
    let s = secs.max(0.);
    let total_ms = (s * 1000.).round() as u64;
    let ms = total_ms % 1000;
    let total_s = total_ms / 1000;
    let h = total_s / 3600;
    let m = (total_s % 3600) / 60;
    let sec = total_s % 60;
    let sep = if comma { ',' } else { '.' };
    format!("{h:02}:{m:02}:{sec:02}{sep}{ms:03}")
}

/// 真壳文件名：标题替换 `[\\/:*?"<>|]+` 为 `_` 并截 60 字符。
pub(crate) fn export_safe_name(title: &str) -> String {
    let mut out = String::new();
    let mut prev_us = false;
    for ch in title.trim().chars() {
        if "\\/:*?\"<>|".contains(ch) {
            if !prev_us {
                out.push('_');
                prev_us = true;
            }
        } else {
            out.push(ch);
            prev_us = false;
        }
        if out.chars().count() >= 60 {
            break;
        }
    }
    if out.is_empty() {
        "transcript".into()
    } else {
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn cue(t: f64, en: &str, zh: Option<&str>) -> crate::transcript::Cue {
        crate::transcript::Cue {
            t,
            end: t + 1.,
            en: en.into(),
            zh: zh.map(|s| s.to_string()),
            words: Vec::new(),
            speaker: None,
        }
    }

    #[test]
    fn export_formats_match_true_shell() {
        let cues = vec![cue(1.5, "Hello", Some("你好")), cue(4.0, "World", None)];
        let srt = build_subtitle_export(&cues, "srt");
        assert!(srt.starts_with("1\n00:00:01,500 --> 00:00:04,000\nHello\n你好\n\n"));
        let vtt = build_subtitle_export(&cues, "vtt");
        assert!(vtt.starts_with("WEBVTT\n\n00:00:01.500 --> 00:00:04.000\nHello\n你好\n\n"));
        let txt = build_subtitle_export(&cues, "txt");
        assert_eq!(txt, "Hello\n你好\n\nWorld");
        assert_eq!(export_safe_name("a/b:c?"), "a_b_c_");
    }
}
