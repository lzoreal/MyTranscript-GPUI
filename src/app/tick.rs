use crate::app::*;
use gpui::Context;
impl AppState {
    /// 每帧/每 tick 的信号泵。返回 `true` 表示「这一 tick 改了可见状态」，
    /// 调用方据此决定是否 `cx.notify()`——空闲时不再无脑重绘（旧版 100ms 必 notify，
    /// 一秒钟重建 10 次整棵树，任务管理器里能稳定看到 10%+ 单核占用）。
    pub fn tick(&mut self, cx: &mut Context<Self>) -> bool {
        let mut dirty = false;
        self.float_sync(cx);
        // 后台结果统一在这里泵干（单通道，见 `app::dispatch`）
        if self.drain_events(cx) {
            dirty = true;
        }
        // 截图/自动化：`MYT_QUOTE=<句下标>`，等文字稿到位后生成金句卡并开预览（只做一次）。
        if let Some(ci) = self.rt.quote_demo
            && self
                .rt
                .doc
                .as_ref()
                .map(|d| ci < d.cues.len())
                .unwrap_or(false)
        {
            self.rt.quote_demo = None;
            self.study_quote_card(ci, cx);
            dirty = true;
        }
        self.poll_video(cx);
        let duration = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        // 听本句：播到句尾就收手（真壳 studyRuntime.audioTick 的 loop 分支）
        if let Some(end) = self.ui.practice.stop_at
            && self.library.playing
            && self.library.elapsed >= end - 0.05
        {
            self.ui.practice.stop_at = None;
            self.set_playing(false);
            dirty = true;
        }
        // 复读（真壳 `playRange(start, end, loops)`）：到 end 要么倒回去再播一遍，要么停
        // 起播阶段（`loop_armed`）由下面「音频位置覆盖」之后统一处理 ——
        // 那里的 `pos()` 会把 elapsed 拉回去，必须先覆盖再纠偏。
        if self.ui.study.loop_armed.is_none()
            && let Some((start, end, left)) = self.ui.study.loop_range
            && self.library.playing
            && self.library.elapsed >= end - 0.06
        {
            if left > 1 {
                crate::log_debug!(
                    "study",
                    "复读重播 {start:.2}..{end:.2}，还剩 {} 遍",
                    left - 1
                );
                self.ui.study.loop_range = Some((start, end, left - 1));
                self.set_elapsed(start.max(0.));
            } else {
                crate::log_debug!("study", "复读结束 {start:.2}..{end:.2}");
                self.ui.study.loop_range = None;
                self.set_playing(false);
            }
            dirty = true;
        }
        if self.library.playing {
            if self.rt.audio.shared.is_playing() {
                // 真实解码线程给的位置（可被拖动/暂停）
                self.library.elapsed = self.rt.audio.shared.pos() as f32;
            } else if self
                .current_episode()
                .map(|e| e.audio_url.is_empty())
                .unwrap_or(true)
            {
                // 这集没有音频地址：按倍速走模拟进度
                self.library.elapsed += 0.25 * self.prefs.speed;
                if self.library.elapsed >= duration {
                    self.next_episode();
                }
            } else if !self
                .rt
                .audio
                .shared
                .loading
                .load(std::sync::atomic::Ordering::Relaxed)
                && self.library.elapsed >= duration - 1.
            {
                self.next_episode();
            }
        }
        // 复读起播：音频线程真起来前先把时间钉在起点（`pos()` 会把 elapsed 拉回开头，
        // 练习的 key 就会当场被判成换句），真起来了再 seek 过去。
        if let Some(at) = self.ui.study.loop_armed
            && self.library.playing
        {
            self.library.elapsed = at.max(0.);
            if self.rt.audio.shared.is_playing() {
                self.set_elapsed(at.max(0.));
                self.ui.study.loop_armed = None;
            }
            dirty = true;
        }
        if let Some(at) = self.ui.toast_hide_at
            && std::time::Instant::now() >= at
        {
            self.ui.toast = None;
            self.ui.toast_hide_at = None;
            dirty = true;
        }
        if self.rt.tr_autotest {
            self.rt.tr_autotest = false;
            self.probe_translate(cx);
        }
        if self.rt.asr_autotest {
            self.rt.asr_autotest = false;
            self.transcribe_current(cx);
        }
        // 真壳 `trPrimeCues` 是按「当前句变化」触发，暂停在阅读页也照翻，不只播放时
        if self.tr_ready() && !self.busy(crate::events::Task::TrPrime) {
            let now = std::time::Instant::now();
            if now.duration_since(self.rt.tr_last_prime) > std::time::Duration::from_millis(1500) {
                self.rt.tr_last_prime = now;
                self.tr_prime(cx);
            }
        }
        self.library.elapsed = self.library.elapsed.min(duration);
        // 音频图：开关或单集变化时算一次（结果由 `AppEvent::Graph` 回填）
        self.ensure_graph(cx);
        // 跳过静音：超过 1.2s 的静音直接跳到区间末尾（真壳 `skipSilence`）
        if self.library.playing
            && self.prefs.skip_silence
            && let Some(end) = self
                .rt
                .graph
                .as_ref()
                .and_then(|g| g.silence_end(self.library.elapsed))
            && end > self.library.elapsed + 0.05
        {
            if crate::probe::on("MYT_GRAPH_DEBUG") {
                crate::log_debug!("graph", "skip {:.2} -> {:.2}", self.library.elapsed, end);
            }
            self.set_elapsed(end);
            self.ui.toast = Some("跳过静音".into());
        }
        self.apply_loudness();
        // 自动化钩子：MYT_BITE_TEST 等下载落地后裁一个片段
        if self.rt.bite_want {
            let done = self
                .current_episode()
                .map(|e| self.library.downloaded.contains(e.id.as_str()))
                .unwrap_or(false);
            if done {
                self.rt.bite_want = false;
                self.bite_cut(cx);
            }
        }
        // 自动化钩子：MYT_DL_TEST 起来就下当前这一集
        if let Some(id) = self.rt.dl_want.take() {
            self.ep_download(&id, cx);
        }
        if self.poll_ads() {
            dirty = true;
        }
        if self.poll_sleep() {
            dirty = true;
        }
        if self.poll_audio_error() {
            dirty = true;
        }
        // 封面后台下载完，重绘一帧把真图换上去
        if crate::art::version() != self.rt.art_seen {
            self.rt.art_seen = crate::art::version();
            dirty = true;
        }
        // hover 描边/字色的表驱动渐变：还在动就标 dirty，`tick_delay` 会自动切到 16ms。
        if crate::motion::advance(0.05) {
            dirty = true;
        }
        // 播放时 5s 一存（进度最多丢 5s），静置 20s 一存。写盘本身已在后台线程，
        // 这里省的是主线程上构造 Saved 快照的那几 ms。
        let save_every = if self.library.playing { 5 } else { 20 };
        if self.rt.last_save.elapsed().as_secs() >= save_every {
            self.save();
        }
        dirty
    }

    /// 下一次 tick 的间隔：播放/迷你窗要跟帧，空闲时放慢到 200ms。
    pub(crate) fn tick_delay(&self) -> std::time::Duration {
        if self.library.playing || self.rt.vid_playing || self.ui.float_open {
            // 20fps：进度条一格 0.05s，视觉上连续；30fps 会让整页重排占掉 1/3 颗核。
            std::time::Duration::from_millis(50)
        } else if crate::motion::animating() {
            // hover 渐变的约 180ms 窗口内跟 16ms，收敛后自动回到 400ms，不额外吃常驻 CPU。
            std::time::Duration::from_millis(16)
        } else {
            std::time::Duration::from_millis(400)
        }
    }
}
