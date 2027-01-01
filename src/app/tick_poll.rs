use crate::app::*;

/// 睡眠定时渐弱时长：到点前最后 30 秒把音量线性压到 0。
const SLEEP_FADE_SECS: f32 = 30.;

impl AppState {
    /// 广告区间自动跳过（真壳 `adscan`：1 秒轮询，命中就静默 seek 到区间末 +0.2），
    /// 以及「章节标题像广告就跳到下一章」。返回是否改了可见状态。
    pub(crate) fn poll_ads(&mut self) -> bool {
        let mut dirty = false;
        // 广告区间自动跳过（真壳 adscan：1 秒轮询，命中就静默 seek 到区间末 +0.2）
        if self.ad_auto_tick() {
            dirty = true;
        }
        // 跳过广告章节：章节标题含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章。
        // 和广告区间一样 1 秒查一次：`chapters()` 要从整份稿子里挑 6 条标签，每 tick 算纯属浪费。
        if self.library.playing() && self.prefs.skip_chapter_ads() {
            let now = std::time::Instant::now();
            let due = self.rt.ch_ad_at().is_none_or(|at| now >= at);
            if due {
                *self.rt.ch_ad_at_mut() = Some(now + std::time::Duration::from_secs(1));
                // 撤销跳过后处于被压制的区间内 / 已播出区间末尾：本轮不再跳
                if self
                    .rt
                    .ad_skipped()
                    .is_some_and(|(_, e)| self.library.elapsed() >= e)
                {
                    *self.rt.ad_skipped_mut() = None;
                }
                let suppressed = self.rt.ad_skipped().is_some_and(|(s, e)| {
                    self.library.elapsed() >= s && self.library.elapsed() < e
                });
                let chs = self.chapters();
                if !suppressed
                    && chs.len() >= 2
                    && let Some(i) = chs.iter().rposition(|(t, _)| *t <= self.library.elapsed())
                {
                    let title = chs[i].1.to_lowercase();
                    let hit = ["ad", "sponsor", "广告", "赞助", "intro", "outro", "promo"]
                        .iter()
                        .any(|k| title.contains(k));
                    if hit && i + 1 < chs.len() && chs[i + 1].0 > self.library.elapsed() + 1. {
                        let prev = self.library.elapsed();
                        let next = chs[i + 1].0;
                        self.set_elapsed(next);
                        self.ui.set_undo(Some(crate::state::ui::UndoAction::AdSkip {
                            start: prev,
                            end: next,
                        }));
                        self.arm_toast(
                            format!(
                                "已跳过广告章节 {}–{}",
                                crate::app::soundbite::clock_label(prev.max(0.) as u32),
                                crate::app::soundbite::clock_label(next.max(0.) as u32)
                            ),
                            6000,
                        );
                        dirty = true;
                    }
                }
            }
        }
        dirty
    }

    /// 当前章末尾（秒）：临时章节表里当前所在章的下一章起点；没有下一章 / 没有章节返回 None
    /// （调用方退回「本集结束」口径）。
    fn sleep_chapter_end(&self) -> Option<f32> {
        let t = self.library.elapsed();
        let chs = self.chapters();
        let i = chs.iter().rposition(|(s, _)| *s <= t + 0.01)?;
        chs.get(i + 1).map(|(s, _)| *s)
    }

    /// 睡眠定时：分钟档到点暂停；「本章结束」播到当前章末尾暂停；触发前最后 30 秒渐弱。
    pub(crate) fn poll_sleep(&mut self) -> bool {
        let mut dirty = false;
        let now = std::time::Instant::now();
        let mut left: Option<f32> = None;
        if let Some(at) = self.rt.sleep_until() {
            if now >= at {
                *self.rt.sleep_until_mut() = None;
                *self.prefs.sleep_min_mut() = 0;
                self.set_playing(false);
                self.arm_toast("睡眠定时到，已暂停", 2600);
                self.save();
                dirty = true;
            } else {
                left = Some(at.saturating_duration_since(now).as_secs_f32());
            }
        } else if self.prefs.sleep_chapter()
            && self.library.playing()
            && let Some(dur) = self.current_episode().map(|e| e.seconds.max(1) as f32)
        {
            let end = self.sleep_chapter_end().unwrap_or(dur);
            let t = self.library.elapsed();
            if t >= end - 0.05 {
                *self.prefs.sleep_chapter_mut() = false;
                self.set_playing(false);
                self.arm_toast("本章播完，已暂停", 2600);
                self.save();
                crate::log_info!("sleep", "章节结束 {:.1}", end);
                dirty = true;
            } else {
                left = Some((end - t).max(0.));
            }
        }
        // 渐弱：最后 30 秒线性降到 0；暂停 / 没有临期目标时回满。
        let want = match (left, self.library.playing()) {
            (Some(rem), true) => (rem / SLEEP_FADE_SECS).clamp(0., 1.),
            _ => 1.,
        };
        if (want - self.rt.sleep_gain()).abs() > 0.004 {
            *self.rt.sleep_gain_mut() = want;
            self.apply_volume();
            dirty = true;
        }
        dirty
    }

    /// 音频线程冒出来的错误（解码失败 / 拉流 404）转成一次 toast。
    pub(crate) fn poll_audio_error(&mut self) -> bool {
        let mut dirty = false;
        if let Some(err) = self.rt.audio().shared.take_error() {
            self.arm_toast(err, 3600);
            dirty = true;
        }
        dirty
    }
}

impl AppState {
    /// 自动化钩子 `MYT_QUOTE=<句下标>`：文字稿到位后生成金句卡并开预览（只做一次）。
    pub(crate) fn poll_quote(&mut self, cx: &mut gpui::Context<Self>) -> bool {
        if let Some(ci) = self.rt.quote_demo()
            && self
                .rt
                .doc()
                .as_ref()
                .map(|d| ci < d.cues.len())
                .unwrap_or(false)
        {
            *self.rt.quote_demo_mut() = None;
            self.study_quote_card(ci, cx);
            return true;
        }
        false
    }

    /// 播放进度泵：听本句收手、复读回跳/起播纠偏、真实音频位置覆盖与模拟进度。
    ///
    /// 顺序敏感：必须**先**让 `pos()` 覆盖 `elapsed`，再处理 `loop_armed` 的起点钉住，
    /// 否则音频线程 `pos()` 会把复读起点拉回开头，练习的 key 会当场被判成换句。
    pub(crate) fn poll_practice(&mut self) -> bool {
        let mut dirty = false;
        let duration = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        // 听本句：播到句尾就收手（真壳 studyRuntime.audioTick 的 loop 分支）
        if let Some(end) = self.ui.practice().stop_at
            && self.library.playing()
            && self.library.elapsed() >= end - 0.05
        {
            self.ui.practice_mut().stop_at = None;
            self.set_playing(false);
            dirty = true;
        }
        // 复读（真壳 `playRange(start, end, loops)`）：到 end 要么倒回去再播一遍，要么停
        // 起播阶段（`loop_armed`）由下面「音频位置覆盖」之后统一处理 ——
        // 那里的 `pos()` 会把 elapsed 拉回去，必须先覆盖再纠偏。
        if self.ui.study().loop_armed.is_none()
            && let Some((start, end, left)) = self.ui.study().loop_range
            && self.library.playing()
            && self.library.elapsed() >= end - 0.06
        {
            if left > 1 {
                crate::log_debug!(
                    "study",
                    "复读重播 {start:.2}..{end:.2}，还剩 {} 遍",
                    left - 1
                );
                self.ui.study_mut().loop_range = Some((start, end, left - 1));
                self.set_elapsed(start.max(0.));
            } else {
                crate::log_debug!("study", "复读结束 {start:.2}..{end:.2}");
                self.ui.study_mut().loop_range = None;
                self.set_playing(false);
            }
            dirty = true;
        }
        if self.library.playing() {
            if self.rt.audio().shared.is_playing() {
                // 真实解码线程给的位置（可被拖动/暂停）。拖动中不回写：
                // 那期间 `elapsed` 是手按住的那根线，回写会把它拽回去。
                if !self.ui.scrubbing() {
                    *self.library.elapsed_mut() = self.rt.audio().shared.pos() as f32;
                }
            } else if self
                .current_episode()
                .map(|e| e.audio_url.is_empty())
                .unwrap_or(true)
            {
                // 这集没有音频地址：按倍速走模拟进度
                *self.library.elapsed_mut() += 0.25 * self.prefs.speed();
                if self.library.elapsed() >= duration {
                    if let Some(id) = self.current_episode().map(|e| e.id.clone()) {
                        self.auto_delete_played(&id);
                    }
                    self.next_episode();
                }
            } else if !self
                .rt
                .audio()
                .shared
                .loading
                .load(std::sync::atomic::Ordering::Relaxed)
                && self.library.elapsed() >= duration - 1.
            {
                if let Some(id) = self.current_episode().map(|e| e.id.clone()) {
                    self.auto_delete_played(&id);
                }
                self.next_episode();
            }
        }
        // 复读起播：音频线程真起来前先把时间钉在起点（`pos()` 会把 elapsed 拉回开头，
        // 练习的 key 就会当场被判成换句），真起来了再 seek 过去。
        if let Some(at) = self.ui.study().loop_armed
            && self.library.playing()
        {
            *self.library.elapsed_mut() = at.max(0.);
            if self.rt.audio().shared.is_playing() {
                self.set_elapsed(at.max(0.));
                self.ui.study_mut().loop_armed = None;
            }
            dirty = true;
        }
        dirty
    }

    /// 提示条到点先走 150ms 退场淡出，随后由独立定时器清理，避免透明层残留可点；
    /// 减弱动效下直接收起。
    pub(crate) fn poll_toast(&mut self, cx: &mut Context<Self>) -> bool {
        let now = std::time::Instant::now();
        if let Some(at) = self.ui.toast_hide_at()
            && now >= at
        {
            if self.ui.toast().is_none() {
                *self.ui.toast_hide_at_mut() = None;
                *self.ui.toast_fading_mut() = false;
                return true;
            }
            if crate::motion::reduced_motion() {
                *self.ui.toast_mut() = None;
                *self.ui.toast_hide_at_mut() = None;
                *self.ui.toast_fading_mut() = false;
                if self.ui.undo().is_some() {
                    self.ui.set_undo(None);
                }
                return true;
            }
            if !self.ui.toast_fading() {
                *self.ui.toast_fading_mut() = true;
                *self.ui.toast_hide_at_mut() = None;
                let generation = self.ui.toast_gen();
                let ms = crate::motion::anim_ms(crate::motion::TOAST_EXIT_MS + 20);
                cx.spawn(async move |this, cx| {
                    cx.background_executor()
                        .timer(std::time::Duration::from_millis(ms))
                        .await;
                    let _ = this.update(cx, |this, cx| {
                        if this.ui.toast_fading() && this.ui.toast_gen() == generation {
                            *this.ui.toast_mut() = None;
                            *this.ui.toast_hide_at_mut() = None;
                            *this.ui.toast_fading_mut() = false;
                            if this.ui.undo().is_some() {
                                this.ui.set_undo(None);
                            }
                            cx.notify();
                        }
                    });
                })
                .detach();
                return true;
            }
            return false;
        }
        false
    }

    /// 翻译/ASR 自动测试钩子，以及「当前句变化」触发的前瞻翻译（真壳 `trPrimeCues`）。
    pub(crate) fn poll_tr_prime(&mut self, cx: &mut gpui::Context<Self>) {
        if self.rt.tr_autotest() {
            *self.rt.tr_autotest_mut() = false;
            self.probe_translate(cx);
        }
        if self.rt.asr_autotest() {
            *self.rt.asr_autotest_mut() = false;
            self.transcribe_current(cx);
        }
        // 真壳 `trPrimeCues` 是按「当前句变化」触发，暂停在阅读页也照翻，不只播放时
        if self.tr_ready() && !self.busy(crate::events::Task::TrPrime) {
            let now = std::time::Instant::now();
            if now.duration_since(self.rt.tr_last_prime()) > std::time::Duration::from_millis(1500)
            {
                *self.rt.tr_last_prime_mut() = now;
                self.tr_prime(cx);
            }
        }
    }

    /// 进度钳制、音频图按需计算、跳过静音与响度均衡。
    pub(crate) fn poll_silence(&mut self, cx: &mut gpui::Context<Self>) {
        let duration = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        *self.library.elapsed_mut() = self.library.elapsed().min(duration);
        // 音频图：开关或单集变化时算一次（结果由 `AppEvent::Graph` 回填）
        self.ensure_graph(cx);
        // 跳过静音：超过 1.2s 的静音直接跳到区间末尾（真壳 `skipSilence`）
        if self.library.playing()
            && self.prefs.skip_silence()
            && let Some(end) = self
                .rt
                .graph()
                .as_ref()
                .and_then(|g| g.silence_end(self.library.elapsed()))
            && end > self.library.elapsed() + 0.05
        {
            if crate::probe::on("MYT_GRAPH_DEBUG") {
                crate::log_debug!("graph", "skip {:.2} -> {:.2}", self.library.elapsed(), end);
            }
            self.set_elapsed(end);
            self.arm_toast("跳过静音", 2400);
        }
        self.apply_loudness();
    }

    /// 自动化钩子：`MYT_BITE_TEST`（下载落地后裁片段）与 `MYT_DL_TEST`（起来就下当前集）。
    pub(crate) fn poll_probe_hooks(&mut self, cx: &mut gpui::Context<Self>) {
        if self.rt.bite_want() {
            let done = self
                .current_episode()
                .map(|e| self.library.downloaded().contains(e.id.as_str()))
                .unwrap_or(false);
            if done {
                *self.rt.bite_want_mut() = false;
                self.bite_cut(cx);
            }
        }
        if let Some(id) = self.rt.dl_want_mut().take() {
            self.ep_download(&id, cx);
        }
    }

    /// 封面后台下载完成时标 dirty。
    /// hover 渐变已改由 `drive_hover` 独立驱动，不再从这里按 tick 推进（否则和
    /// 16ms 驱动叠加会按 2 倍速走完，而且空闲 tick 的 400ms 会让 hover 先卡半秒）。
    pub(crate) fn poll_art_motion(&mut self) -> bool {
        if self.rt.art().version() != self.rt.art_seen() {
            *self.rt.art_seen_mut() = self.rt.art().version();
            return true;
        }
        false
    }
}
