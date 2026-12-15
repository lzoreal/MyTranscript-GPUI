use crate::app::*;
use gpui::Context;

impl AppState {
    /// 视频页的信号泵：抽帧、时钟对齐、进度落盘、转写结果。
    ///
    /// 从 `tick()` 整块搬出来——它只碰 `rt.vid*` 与 `rt.saved.video_pos`，
    /// 和播放状态机其余部分没有共享局部变量，搬走不改行为。
    pub(crate) fn poll_video(&mut self, cx: &mut Context<Self>) {
        // 视频页：抽帧、时钟对齐、进度落盘、转写结果
        if self.rt.autoplay_video && self.ui.page == Page::Video {
            self.rt.autoplay_video = false;
            self.video_open(cx);
        }
        if self.ui.page == Page::Video {
            let mut latest: Option<Vec<u8>> = None;
            let mut fw = 0u32;
            let mut fh = 0u32;
            if let Some(v) = self.rt.vid.as_mut() {
                while let Some(f) = v.poll() {
                    latest = Some(f);
                }
                fw = v.w;
                fh = v.h;
            }
            if let Some(buf) = latest {
                self.rt.vid_img = crate::video::render(&buf, fw, fh);
            }
            let apos = self.rt.audio.shared.pos();
            let alen = self.rt.audio.shared.len();
            if alen > 0.5 {
                self.rt.vid_dur = alen;
            }
            let mut reopen: Option<f64> = None;
            if self.rt.vid_playing
                && self.rt.vid_dur > 0.5
                && apos > 0.5
                && let Some(v) = self.rt.vid.as_ref()
                && (apos - v.pos()).abs() > 0.8
            {
                reopen = Some(apos);
            }
            if let Some(at) = reopen
                && let Some((path, _)) = self.video_current()
            {
                self.rt.vid = crate::video::Frames::open(&path, at, 640, 360);
            }
            if self.rt.vid_playing
                && self.rt.vid_dur > 1.
                && !self.rt.audio.shared.is_playing()
                && apos >= self.rt.vid_dur - 1.
            {
                self.rt.vid_playing = false;
                self.rt.vid = None;
            }
            // 进度落盘（真壳 timeupdate 里每 2s 写一次 `myt-video-progress:<id>`）
            if self.rt.vid_playing {
                let t = self.video_clock() as f32;
                if let Some((path, _)) = self.video_current() {
                    let should = self
                        .rt
                        .saved
                        .video_pos
                        .iter()
                        .find(|x| x.id == path)
                        .map(|x| (t - x.pos).abs() > 2.)
                        .unwrap_or(t > 2.);
                    if should {
                        if let Some(slot) =
                            self.rt.saved.video_pos.iter_mut().find(|x| x.id == path)
                        {
                            slot.pos = t;
                        } else {
                            self.rt
                                .saved
                                .video_pos
                                .push(crate::store::PosItem { id: path, pos: t });
                        }
                    }
                }
            }
            if let Some(rx) = self.rt.vid_asr_rx.as_ref()
                && let Ok(res) = rx.try_recv()
            {
                self.rt.vid_asr_rx = None;
                match res {
                    Ok(segs) => {
                        let n = segs.len();
                        self.rt.vid_cues = segs;
                        self.rt.vid_asr =
                            Some((format!("转写完成 · {n} 句（拖动后从新位置重来）"), false));
                    }
                    Err(e) => self.rt.vid_asr = Some((format!("转写失败：{e}"), true)),
                }
            }
        }
    }
}
