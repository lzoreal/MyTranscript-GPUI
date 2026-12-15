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
                let Some(doc) = self.rt.doc.as_ref() else {
                    self.toast("这一集还没有文字稿，导出不了", cx);
                    return;
                };
                let mut out = String::new();
                for (i, c) in doc.cues.iter().enumerate() {
                    let end = c.words.last().map(|w| w.e).unwrap_or(c.t + 4.);
                    out.push_str(&format!(
                        "{}\n{} --> {}\n{}\n{}\n\n",
                        i + 1,
                        srt_time(c.t),
                        srt_time(end),
                        c.en.trim(),
                        c.zh.clone().unwrap_or_default().trim()
                    ));
                }
                let dir = dirs_export();
                let _ = std::fs::create_dir_all(&dir);
                let name =
                    format!("{}-{}.srt", ep.slug, ep.id).replace(['/', '\\', ':', '*', '?'], "_");
                let path = dir.join(name);
                match std::fs::write(&path, out) {
                    Ok(_) => self.toast(format!("已导出 {}", path.display()), cx),
                    Err(e) => self.toast(format!("导出失败：{e}"), cx),
                }
            }
            _ => {
                let t = self.library.elapsed as f64;
                let cue = self
                    .rt
                    .doc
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
                    None => format!("{} @ {}", short(&ep.title, 40), clock(self.library.elapsed)),
                };
                copy_to_clipboard(&text);
                self.toast("当前句已复制（带时间戳）", cx);
            }
        }
    }

    /// 精听第 3 步：当前句连播 `times` 遍（真 seek 回句首，不靠 UI 假装）。
    pub fn repeat_cue(&mut self, times: u8) {
        let t = self.library.elapsed as f64;
        let range = self.rt.doc.as_ref().and_then(|doc| {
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
        let audio = self.rt.audio.clone();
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
        let t = self.library.elapsed as f64;
        let hit = self
            .rt
            .doc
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
}
