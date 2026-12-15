use crate::app::*;

impl AppState {
    /// 广告区间自动跳过（真壳 `adscan`：1 秒轮询，命中就静默 seek 到区间末 +0.2），
    /// 以及「章节标题像广告就跳到下一章」。返回是否改了可见状态。
    pub(crate) fn poll_ads(&mut self) -> bool {
        let mut dirty = false;
        // 广告区间自动跳过（真壳 adscan：1 秒轮询，命中就静默 seek 到区间末 +0.2）
        if self.ad_auto_tick() {
            dirty = true;
        }
        // 跳过广告章节：章节标题含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章
        if self.library.playing && self.prefs.skip_chapter_ads {
            let chs = self.chapters();
            if chs.len() >= 2
                && let Some(i) = chs.iter().rposition(|(t, _)| *t <= self.library.elapsed)
            {
                let title = chs[i].1.to_lowercase();
                let hit = ["ad", "sponsor", "广告", "赞助", "intro", "outro", "promo"]
                    .iter()
                    .any(|k| title.contains(k));
                if hit && i + 1 < chs.len() && chs[i + 1].0 > self.library.elapsed + 1. {
                    let next = chs[i + 1].0;
                    self.set_elapsed(next);
                    self.ui.toast = Some("跳过广告章节".into());
                }
            }
        }
        dirty
    }

    /// 睡眠定时到点：清掉定时、暂停、给 toast。
    pub(crate) fn poll_sleep(&mut self) -> bool {
        let mut dirty = false;
        if let Some(at) = self.rt.sleep_until
            && std::time::Instant::now() >= at
        {
            self.rt.sleep_until = None;
            dirty = true;
            self.prefs.sleep_min = 0;
            self.set_playing(false);
            self.ui.toast = Some("睡眠定时到，已暂停".to_string());
        }
        dirty
    }

    /// 音频线程冒出来的错误（解码失败 / 拉流 404）转成一次 toast。
    pub(crate) fn poll_audio_error(&mut self) -> bool {
        let mut dirty = false;
        if let Some(err) = self.rt.audio.shared.take_error() {
            self.ui.toast = Some(err);
            dirty = true;
        }
        dirty
    }
}
