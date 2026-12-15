//! 广告区间（真壳 `builtin-plugins/adscan/main.js`）。
//!
//! 纯文本启发式：扫字幕里的赞助句式 → 合并成区间 → 单集页面板列出 →
//! 「跳过这段 / 听开头」+「自动跳过」开关（只在播放当前这一集时生效）。
//!
//! 判定与合并规则都在 `mt_core::adscan`（有单测），这一层只做「取当前集字幕 +
//! 落到播放器 + toast」。

use crate::app::*;
use crate::transcript::Cue;

use mt_core::adscan::AdRange;

impl AppState {
    /// 一句的结束时间：词级时间戳 → 下一句起点 → +4 秒。
    fn ad_cue_end(cues: &[Cue], i: usize) -> f32 {
        if let Some(w) = cues[i].words.last()
            && w.e > cues[i].t
        {
            return w.e as f32;
        }
        if let Some(next) = cues.get(i + 1) {
            return next.t as f32;
        }
        cues[i].t as f32 + 4.
    }

    /// 当前集的疑似广告区间；没文字稿就是空（面板整块不渲染，同真壳 `node.innerHTML=''`）。
    pub fn ad_ranges(&self) -> Vec<AdRange> {
        // 只借用当前稿的 cues：这里每帧都会被面板调用，clone 整份 1300+ 句是白烧。
        let Some(doc) = self.rt.doc().as_ref() else {
            return Vec::new();
        };
        let cues = &doc.cues;
        if cues.is_empty() {
            return Vec::new();
        }
        let mut flat: Vec<(f32, f32, &str)> = Vec::with_capacity(cues.len());
        for i in 0..cues.len() {
            flat.push((
                cues[i].t as f32,
                Self::ad_cue_end(cues, i),
                cues[i].en.as_str(),
            ));
        }
        mt_core::adscan::analyze(&flat)
    }

    /// 面板与自动跳过都要用同一份结果，这里只判断「当前集是否已载入字幕」。
    pub fn ad_ready(&self) -> bool {
        self.rt
            .doc()
            .as_ref()
            .map(|d| !d.cues.is_empty())
            .unwrap_or(false)
    }

    /// 「跳过这段」：seek 到区间末 +0.2（真壳 `api.player.seek(r.end + 0.2)`）。
    pub fn ad_skip_range(&mut self, i: usize, cx: &mut Context<Self>) {
        let ranges = self.ad_ranges();
        let Some(r) = ranges.get(i) else {
            return;
        };
        if self.current_episode().is_none() {
            self.toast("先播放这一集。", cx);
            return;
        }
        let to = r.end + 0.2;
        let len = r.end - r.start;
        self.set_elapsed(to);
        crate::log_info!("adscan", "跳过区间 {:.1}..{:.1}", r.start, r.end);
        self.toast(format!("已跳过 {} 的疑似广告", crate::data::clock(len)), cx);
    }

    /// 「听开头」：回到区间起点前 1 秒（真壳 `seek(max(0, r.start - 1))`）。
    pub fn ad_jump_range(&mut self, i: usize, cx: &mut Context<Self>) {
        let ranges = self.ad_ranges();
        let Some(r) = ranges.get(i) else {
            return;
        };
        if self.current_episode().is_none() {
            self.toast("先播放这一集。", cx);
            return;
        }
        self.set_elapsed((r.start - 1.).max(0.));
        crate::log_info!("adscan", "听开头 {:.1}", r.start);
        cx.notify();
    }

    /// 面板上的「自动跳过」：与设置页 `Togg::SkipAds` 同一个字段。
    pub fn ad_auto_toggle(&mut self, cx: &mut Context<Self>) {
        *self.prefs.skip_ads_mut() = !self.prefs.skip_ads();
        let on = self.prefs.skip_ads();
        *self.rt.ad_scan_at_mut() = None;
        self.save();
        crate::log_info!("adscan", "自动跳过{}", if on { "开启" } else { "关闭" });
        self.toast(
            if on {
                "自动跳过已开启（仅本集播放时）"
            } else {
                "自动跳过已关闭"
            },
            cx,
        );
    }

    /// tick 里每秒一次的自动跳过（真壳 1s interval + `st.time < r.end - 0.5`）。
    /// 返回是否真的跳了，便于调用方标脏。
    pub fn ad_auto_tick(&mut self) -> bool {
        if !self.library.playing() || !self.prefs.skip_ads() {
            return false;
        }
        let now = std::time::Instant::now();
        if let Some(at) = self.rt.ad_scan_at()
            && now < at
        {
            return false;
        }
        *self.rt.ad_scan_at_mut() = Some(now + std::time::Duration::from_secs(1));
        let t = self.library.elapsed();
        // 同一段只跳一次：无音频源时 pos() 会把 elapsed 拉回起点，否则会来回跳
        if let Some((s, e)) = self.rt.ad_skipped() {
            if t >= s && t < e {
                return false;
            }
            if t >= e {
                *self.rt.ad_skipped_mut() = None;
            }
        }
        let ranges = self.ad_ranges();
        let Some(r) = ranges
            .iter()
            .find(|r| t >= r.start && t < r.end - 0.5)
            .cloned()
        else {
            return false;
        };
        self.set_elapsed(r.end + 0.2);
        *self.rt.ad_skipped_mut() = Some((r.start, r.end));
        crate::log_info!("adscan", "自动跳过 {:.1}..{:.1}", r.start, r.end);
        true
    }
}
