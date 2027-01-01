use crate::app::*;
use gpui::Context;
impl AppState {
    pub(crate) fn start_clock(&mut self, cx: &mut Context<Self>) {
        cx.spawn(async move |this, cx| {
            let mut idle = 0u32;
            // 轮次的「起点」：按起点算下一轮该在什么时候醒，而不是「睡满 X ms 再干活」——
            // 后者把本帧花掉的时间叠在间隔上（睡 50 + 干 15 就是 15fps），
            // 阅读页那种重构树页面尤其吃亏。扣掉干活时间，节奏才是真的 50ms/轮。
            let mut turn = std::time::Instant::now();
            loop {
                let delay = this
                    .update(cx, |this, _| this.tick_delay())
                    .unwrap_or(std::time::Duration::from_millis(200));
                let due = turn + delay;
                let now = std::time::Instant::now();
                if due > now {
                    cx.background_executor().timer(due - now).await;
                }
                turn = due.max(now);

                let res = this.update(cx, |this, cx| {
                    let t0 = std::time::Instant::now();
                    let dirty = this.tick(cx);
                    let us = t0.elapsed().as_micros();
                    if us > 1500 {
                        crate::log_debug!("tick", "{}us", us);
                    }
                    let busy = this.library.playing()
                        || this.rt.vid_playing()
                        || this.ui.float_open()
                        || this.rt.caption().on;
                    (dirty, busy)
                });
                let Ok((dirty, busy)) = res else { break };
                // 空闲时只保证 0.25Hz 的安全重绘（真正的交互各自 notify），
                // 这样静置不再每秒重建 10 次整棵树。
                idle += 1;
                if dirty || busy || idle.is_multiple_of(20) {
                    let _ = this.update(cx, |_, cx| cx.notify());
                }
                if dirty {
                    idle = 0;
                }
            }
        })
        .detach();
    }

    // ---------------- 视频播放页（真壳 #page-video / renderVideo） ----------------

    /// 当前视频：(路径或远程直链, 页头副标)。
    pub fn video_current(&self) -> Option<(String, String)> {
        if let Some(ep) = self.rt.video_ep()
            && !ep.video_url.is_empty()
        {
            let sub = [ep.show.as_str(), ep.title.as_str()]
                .into_iter()
                .filter(|s| !s.is_empty())
                .collect::<Vec<_>>()
                .join(" · ");
            return Some((ep.video_url.clone(), sub));
        }
        self.library
            .videos()
            .get(self.library.video_i())
            .map(|v| (v.path.clone(), v.name.clone()))
    }

    /// 从单集页「▶ 视频」进：记住 feed 视频单集并开播。
    pub(crate) fn video_play_episode(&mut self, ep: crate::data::Episode, cx: &mut Context<Self>) {
        if ep.video_url.is_empty() {
            self.toast("这一集没有可播放的视频。", cx);
            return;
        }
        *self.rt.video_ep_mut() = Some(ep);
        self.go(Page::Video, cx);
        self.video_open(cx);
    }

    /// 真壳的 `myt-video-progress:<id>`，这里用 (路径, 秒) 存。
    pub(crate) fn video_saved_pos(&self, path: &str) -> f64 {
        self.rt
            .saved()
            .video_pos
            .iter()
            .find(|x| x.id == path)
            .map(|x| x.pos as f64)
            .unwrap_or(0.)
    }

    /// 导入一个视频（真壳是本地文件页拖入；这边用系统文件对话框）。
    pub fn video_import(&mut self, cx: &mut Context<Self>) {
        let mut dlg = rfd::FileDialog::new().set_title("导入视频");
        for e in ["mp4", "m4v", "mov", "webm", "mkv", "avi"] {
            dlg = dlg.add_filter(e.to_uppercase(), &[e]);
        }
        let picked = dlg.pick_file();
        let Some(path) = picked else {
            if let Some(v) = crate::probe::var("MYT_VIDEO")
                && !v.is_empty()
            {
                *self.rt.video_ep_mut() = None;
                let name = std::path::Path::new(&v)
                    .file_name()
                    .map(|s| s.to_string_lossy().to_string())
                    .unwrap_or_else(|| v.clone());
                if !self.library.videos().iter().any(|x| x.path == v) {
                    self.library
                        .videos_mut()
                        .push(crate::store::VideoItem { path: v, name });
                    *self.library.video_i_mut() = self.library.videos().len() - 1;
                    self.video_open(cx);
                }
            }
            return;
        };
        let p = path.to_string_lossy().to_string();
        *self.rt.video_ep_mut() = None;
        let name = path
            .file_name()
            .map(|s| s.to_string_lossy().to_string())
            .unwrap_or_else(|| p.clone());
        if !self.library.videos().iter().any(|x| x.path == p) {
            self.library
                .videos_mut()
                .push(crate::store::VideoItem { path: p, name });
        }
        *self.library.video_i_mut() = self.library.videos().len() - 1;
        self.video_open(cx);
    }

    /// 选中某条视频并开播（真壳 renderVideo + bindVideoExtras 的合并动作）。
    pub fn video_open(&mut self, cx: &mut Context<Self>) {
        *self.rt.vid_mut() = None;
        *self.rt.vid_img_mut() = None;
        self.rt.vid_cues_mut().clear();
        *self.rt.vid_err_mut() = None;
        *self.rt.vid_dur_mut() = 0.;
        let Some((path, _)) = self.video_current() else {
            return;
        };
        let remote = path.starts_with("http://") || path.starts_with("https://");
        if !remote && !std::path::Path::new(&path).exists() {
            *self.rt.vid_err_mut() = Some("这个本地视频文件不见了，请重新导入。".into());
            cx.notify();
            return;
        }
        let base = self.video_saved_pos(&path);
        *self.rt.vid_loading_mut() = true;
        let tx = self.rt.bus().sender();
        let p = path.clone();
        let ok = crate::task::spawn("video-prepare", move || {
            let wav = crate::video::prepare_audio(&p).map(|x| x.to_string_lossy().to_string());
            let _ = tx.send(crate::events::AppEvent::VideoReady { path: p, wav, base });
        });
        if !ok {
            *self.rt.vid_loading_mut() = false;
            *self.rt.vid_err_mut() = Some("起后台线程失败，请重试".into());
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 后台音轨抽取完成：回到 UI 线程后再起音频与抽帧，避免远程视频卡死界面。
    pub(crate) fn video_ready(
        &mut self,
        path: String,
        wav: Option<String>,
        base: f64,
        cx: &mut Context<Self>,
    ) {
        if self.ui.page() != Page::Video {
            *self.rt.vid_loading_mut() = false;
            return;
        }
        if self.video_current().map(|(p, _)| p) != Some(path.clone()) {
            return;
        }
        *self.rt.vid_loading_mut() = false;
        let play_path = wav.unwrap_or_else(|| path.clone());
        self.rt.audio().stop();
        self.rt.audio().set_eq(0);
        self.rt.audio().play(&play_path, "video", 0);
        *self.rt.vid_mut() = crate::video::Frames::open(&path, base, 640, 360);
        *self.rt.vid_playing_mut() = true;
        if base >= 8. && self.video_saved_pos(&path) > 0. {
            self.toast(format!("从 {} 继续", crate::data::clock(base as f32)), cx);
        }
        self.start_video_asr();
        cx.notify();
    }

    /// 视频页暂停 / 继续：画面流跟着停 / 从当前时钟重开。
    pub fn video_toggle(&mut self, cx: &mut Context<Self>) {
        let Some((path, _)) = self.video_current() else {
            return;
        };
        if self.rt.vid_loading() {
            return;
        }
        if self.rt.vid_playing() {
            self.rt.audio().pause();
            *self.rt.vid_playing_mut() = false;
            *self.rt.vid_mut() = None;
        } else {
            let at = if self.rt.vid_dur() > 1. {
                self.rt.audio().shared.pos()
            } else {
                self.video_saved_pos(&path)
            };
            if self.rt.vid_dur() <= 1. {
                let wav = crate::video::prepare_audio(&path)
                    .map(|p| p.to_string_lossy().to_string())
                    .unwrap_or_else(|| path.clone());
                self.rt.audio().set_eq(0);
                self.rt.audio().play(&wav, "video", 0);
                self.rt.audio().seek((at * 1000.) as u64);
            } else {
                self.rt.audio().resume();
            }
            *self.rt.vid_mut() = crate::video::Frames::open(&path, at, 640, 360);
            *self.rt.vid_img_mut() = None;
            *self.rt.vid_playing_mut() = true;
            self.start_video_asr();
        }
        cx.notify();
    }
    pub fn video_seek(&mut self, secs: f64, cx: &mut Context<Self>) {
        let Some((path, _)) = self.video_current() else {
            return;
        };
        self.rt.audio().seek((secs.max(0.) * 1000.) as u64);
        if self.rt.vid_playing() {
            *self.rt.vid_mut() = crate::video::Frames::open(&path, secs, 640, 360);
            *self.rt.vid_img_mut() = None;
        }
        cx.notify();
    }

    /// 视频页进度条点击/拖动：按进度条实测几何把鼠标 x 换算成秒并 seek。
    pub fn video_scrub_x(&mut self, x: f32, dragging: bool, cx: &mut Context<Self>) {
        if self.video_current().is_none() {
            return;
        }
        let b = self.ui.video_track().bounds();
        let total = self.video_total();
        let Some(target) =
            video_scrub_secs(x, f32::from(b.origin.x), f32::from(b.size.width), total)
        else {
            return;
        };
        if dragging && (target - self.video_clock()).abs() < 0.15 {
            return;
        }
        if !self.ui.video_scrub_allow(!dragging) {
            return;
        }
        self.video_seek(target, cx);
    }

    /// 本机模型整条转写（真壳是 `video_asr_start` 流式；这里一次出结果，
    /// 状态行写清楚，符合「字幕晚一两句出现」的口径）。
    pub(crate) fn start_video_asr(&mut self) {
        if self.rt.vid_asr().is_some()
            || !self.rt.vid_cues().is_empty()
            || self.busy(crate::events::Task::VidAsr)
        {
            return;
        }
        let Some((path, _)) = self.video_current() else {
            return;
        };
        let eng = self.rt.asr_engine();
        if !eng.ok {
            *self.rt.vid_asr_mut() = Some(("本机识别模型未就绪（设置 › 模型管理）".into(), true));
            return;
        }
        let tx = self.rt.bus().sender();
        let asr_path = path.clone();
        // 存档里的模型名是界面口径（en-mini / en-standard），faster-whisper 只认尺寸名
        let model = match self.prefs.asr_model().as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            "zh-standard" => "medium",
            _ => "small.en",
        }
        .to_string();
        // 视频是现场音，语言交给模型自己判（真壳也是浏览器侧模型自适应）
        let lang = "auto".to_string();
        let ok = crate::task::spawn("video-open", move || {
            // 转写用抽出来的音轨（WAV），避免再依赖视频容器解码器
            let wav = crate::video::prepare_audio(&path);
            let target = wav.unwrap_or_else(|| std::path::PathBuf::from(path));
            let r = crate::asr::transcribe(&eng, &target, &model, &lang, 0.);
            let _ = tx.send(crate::events::AppEvent::VidAsr {
                path: asr_path,
                res: r,
            });
        });
        if !ok {
            *self.rt.vid_asr_mut() = Some(("起后台线程失败，请重试".into(), true));
            return;
        }
        self.claim(crate::events::Task::VidAsr);
        *self.rt.vid_asr_mut() = Some(("正在用本机模型转写…（晚一两句出现）".into(), false));
    }
    pub fn video_clock(&self) -> f64 {
        if self.rt.vid_dur() > 0.5 && self.rt.audio().shared.len() > 0.5 {
            self.rt.audio().shared.pos()
        } else {
            self.rt.vid().as_ref().map(|v| v.pos()).unwrap_or(0.)
        }
    }
    pub fn video_total(&self) -> f64 {
        let a = self.rt.audio().shared.len();
        if a > 0.5 { a } else { self.rt.vid_dur() }
    }

    /// 当前句字幕（按时间轴取，和阅读页同一套 cue 语义）。
    pub fn video_cue(&self, t: f64) -> Option<String> {
        let i = self.rt.vid_cues().iter().rposition(|c| c.t <= t + 0.05)?;
        self.rt.vid_cues().get(i).map(|c| c.text.clone())
    }
}

/// 视频进度条：鼠标 x → 目标秒数。宽度不足或总时长未知时返回 None。
pub(crate) fn video_scrub_secs(x: f32, left: f32, width: f32, total: f64) -> Option<f64> {
    if width < 1. || total <= 0.5 {
        return None;
    }
    let f = ((x - left) / width).clamp(0., 1.);
    Some(total * f as f64)
}

#[cfg(test)]
mod tests {
    use super::video_scrub_secs;

    #[test]
    fn scrub_maps_x_to_clamped_seconds() {
        assert_eq!(video_scrub_secs(100., 100., 200., 60.), Some(0.));
        assert_eq!(video_scrub_secs(200., 100., 200., 60.), Some(30.));
        assert_eq!(video_scrub_secs(999., 100., 200., 60.), Some(60.));
        assert_eq!(video_scrub_secs(0., 100., 200., 60.), Some(0.));
        assert_eq!(video_scrub_secs(150., 100., 0., 60.), None);
        assert_eq!(video_scrub_secs(150., 100., 200., 0.), None);
    }
}
