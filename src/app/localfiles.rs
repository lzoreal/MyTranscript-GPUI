//! 本地文件页的动作：删除条目、点击播放/看视频、批量预转写。
//! 长耗时转写在后台线程跑，进度经 `AppEvent::LocalAsr` 回 UI。

use crate::app::*;
use gpui::Context;

impl AppState {
    /// 从本地文件列表删一条（读路径与当前存档项对应）。
    pub(crate) fn local_remove(&mut self, path: &str, cx: &mut Context<Self>) {
        let before = self.library.local_files().len();
        self.library.local_files_mut().retain(|(p, _)| p != path);
        if self.library.local_files().len() != before {
            self.save();
            self.toast("已从本地文件列表移除。", cx);
        }
    }

    /// 点击本地条目：视频进视频页，音频直接播放。
    pub(crate) fn local_open(
        &mut self,
        path: &str,
        title: &str,
        video: bool,
        cx: &mut Context<Self>,
    ) {
        if video {
            *self.rt.video_ep_mut() = None;
            if !self.library.videos().iter().any(|x| x.path == path) {
                self.library.videos_mut().push(crate::store::VideoItem {
                    path: path.to_string(),
                    name: title.to_string(),
                });
            }
            let idx = self
                .library
                .videos()
                .iter()
                .position(|x| x.path == path)
                .unwrap_or(0);
            *self.library.video_i_mut() = idx;
            self.go(Page::Video, cx);
            self.video_open(cx);
            return;
        }
        self.rt.audio().stop();
        *self.library.live_mut() = false;
        self.reset_radio_live();
        *self.library.playing_mut() = true;
        self.rt.audio().set_eq(0);
        self.rt.audio().play(path, title, 0);
        self.toast(format!("正在播放本地文件 {title}"), cx);
    }

    /// 顶部「⚡ 批量预转写」：跳过已有文字稿，其余逐个用本机模型转写并缓存。
    pub(crate) fn local_batch_transcribe(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::LocalAsr) {
            self.toast("批量预转写正在进行中。", cx);
            return;
        }
        let files = self.library.local_files().clone();
        if files.is_empty() {
            self.toast("列表里还没有本地文件。", cx);
            return;
        }
        let eng = self.rt.asr_engine();
        if !eng.ok {
            self.toast("本机识别模型未就绪（设置 › 模型管理）。", cx);
            return;
        }
        let mut todo: Vec<(String, String)> = Vec::new();
        let mut had = 0usize;
        for (path, size) in files {
            let it = crate::local::item(&path, size);
            if crate::asr::load_cached(&it.id).is_some() {
                had += 1;
            } else {
                todo.push((it.id, path));
            }
        }
        if todo.is_empty() {
            self.toast(
                if had > 0 {
                    "这些文件都已经有文字稿了。"
                } else {
                    "没有可预转写的文件。"
                },
                cx,
            );
            return;
        }
        let total = todo.len();
        let model = match self.prefs.asr_model().as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            "zh-standard" => "medium",
            _ => "small.en",
        }
        .to_string();
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("local-asr", move || {
            for (i, (id, path)) in todo.into_iter().enumerate() {
                let r =
                    crate::asr::transcribe(&eng, std::path::Path::new(&path), &model, "auto", 0.)
                        .map(|segs| {
                            crate::asr::store_cached(&id, &segs);
                            segs.len()
                        });
                let _ = tx.send(crate::events::AppEvent::LocalAsr {
                    id,
                    done: i + 1,
                    total,
                    res: r,
                });
            }
        });
        if !ok {
            self.toast("起后台预转写线程失败，请重试", cx);
            cx.notify();
            return;
        }
        self.claim(crate::events::Task::LocalAsr);
        *self.rt.local_asr_mut() = Some((0, total as u64));
        *self.rt.local_asr_fail_mut() = 0;
        let skip = if had > 0 {
            format!("（跳过 {had} 个已有文字稿）")
        } else {
            String::new()
        };
        self.toast(format!("已加入批量预转写：{total} 个{skip}"), cx);
        cx.notify();
    }

    /// `AppEvent::LocalAsr` 分发：更新进度，最后一个收尾并释放任务。
    pub(crate) fn local_asr_msg(
        &mut self,
        id: String,
        done: usize,
        total: usize,
        res: crate::error::AppResult<usize>,
        cx: &mut Context<Self>,
    ) -> bool {
        *self.rt.local_asr_mut() = Some((done as u64, total as u64));
        match res {
            Ok(n) => crate::log_info!("local-asr", "{} 条文字稿", n),
            Err(e) => {
                *self.rt.local_asr_fail_mut() += 1;
                crate::log_warn!("local-asr", "{id}: {e}");
            }
        }
        if done >= total {
            let fail = self.rt.local_asr_fail();
            self.done(crate::events::Task::LocalAsr);
            *self.rt.local_asr_mut() = None;
            *self.rt.local_asr_fail_mut() = 0;
            if fail > 0 {
                self.toast(
                    format!(
                        "批量预转写完成：成功 {} 个，失败 {fail} 个",
                        total.saturating_sub(fail)
                    ),
                    cx,
                );
            } else {
                self.toast(format!("批量预转写完成：{total} 个"), cx);
            }
        }
        cx.notify();
        true
    }
}
