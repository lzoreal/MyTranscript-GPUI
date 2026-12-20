//! 广告区间（真壳 `builtin-plugins/adscan/main.js` + AI 语义补充）。
//!
//! 启发式扫字幕里的赞助句式 → 合并成区间；另可让 AI 按整篇文字稿找主持人软广 /
//! 品牌口播，结果缓存到 `study_store.cache["ads:<ep>"]`，与启发式区间合并后供
//! 单集页面板、跳过按钮与自动跳过共用。
//!
//! 判定与合并规则都在 `mt_core::adscan` / `mt_core::ai_extra`（有单测），
//! 这一层只做「取当前集字幕 + 落到播放器 + toast」。

use crate::app::*;
use crate::transcript::Cue;

use mt_core::adscan::AdRange;
use mt_core::ai_extra;

impl AppState {
    fn ai_ads_key(&self) -> Option<String> {
        Some(format!("ads:{}", self.current_episode()?.id))
    }

    /// 从 `study_store.cache` 读回某集的 AI 广告区间（仅 `version == 1` 认）。
    fn ai_ads_cached_for(&self, key: &str) -> Option<Vec<AdRange>> {
        let e = self.library.study_store().cache.get(key)?;
        if !e.is_ver(1) {
            return None;
        }
        e.data
            .get("ads")
            .and_then(|v| serde_json::from_value(v.clone()).ok())
    }

    /// 换集/首次打开面板时把缓存里的 AI 结果搬进会话态（避免每帧反序列化）。
    pub fn ai_ads_ensure(&mut self) {
        let Some(key) = self.ai_ads_key() else {
            return;
        };
        if self.ui.study_ai().ads.key == key {
            return;
        }
        let data = self.ai_ads_cached_for(&key);
        self.ui.study_ai_mut().ads = crate::state::ui::AiList {
            key,
            busy: false,
            done: 1,
            total: 1,
            error: None,
            data,
        };
    }

    /// 当前集 AI 广告识别状态（面板显示用）。
    pub fn ai_ads_view(&self) -> (bool, Option<usize>, Option<String>) {
        let Some(key) = self.ai_ads_key() else {
            return (false, None, None);
        };
        let a = &self.ui.study_ai().ads;
        if a.key != key {
            return (false, None, None);
        }
        (a.busy, a.data.as_ref().map(|v| v.len()), a.error.clone())
    }

    /// 「✦ AI 识别广告」：整篇文字稿发模型，返回互补的广告区间并落缓存。
    pub fn ai_scan_ads(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let key = format!("ads:{}", ep.id);
        if self.ui.study_ai().ads.key == key && self.ui.study_ai().ads.busy {
            return;
        }
        let cues: Vec<(f32, String)> = self
            .rt
            .doc()
            .as_ref()
            .map(|d| d.cues.iter().map(|c| (c.t as f32, c.en.clone())).collect())
            .unwrap_or_default();
        if cues.is_empty() {
            self.toast("这一集没有文字稿，无法让 AI 识别广告。", cx);
            return;
        }
        if !self.study_ready() {
            self.toast("请先在「设置 → AI 接口」填写 API 地址、Key 和模型。", cx);
            return;
        }
        let duration = if ep.seconds > 0 {
            ep.seconds as f32
        } else {
            cues.last().map(|(t, _)| t + 4.).unwrap_or(0.)
        };
        let system = ai_extra::ads_system(self.study_lang_name());
        let user = ai_extra::ads_user(duration, &cues);
        let cfg = self.llm_config();
        let tx = self.rt.bus().sender();
        let ep_id = ep.id.clone();
        self.ui.study_ai_mut().ads = crate::state::ui::AiList {
            key,
            busy: true,
            done: 0,
            total: 1,
            error: None,
            data: None,
        };
        let ok = crate::task::spawn("ai-ads", move || {
            let res = crate::ai::chat(&cfg, &system, &user).and_then(|raw| {
                ai_extra::parse_ads(&raw, duration).map_err(crate::error::AppError::ai)
            });
            let _ = tx.send(crate::events::AppEvent::AiAds { ep: ep_id, res });
        });
        if !ok {
            self.ui.study_ai_mut().ads.busy = false;
            self.ui.study_ai_mut().ads.error = Some("起后台线程失败，请重试".to_string());
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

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

    /// 启发式区间（不含 AI）。
    pub(crate) fn ad_heuristic_ranges(&self) -> Vec<AdRange> {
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

    /// 当前集的疑似广告区间（启发式 + AI 缓存合并，再套上用户手动修正）；没文字稿就是空。
    pub fn ad_ranges(&self) -> Vec<AdRange> {
        if !self.plugin_on("adscan") {
            return Vec::new();
        }
        let h = self.ad_heuristic_ranges();
        let auto = {
            let Some(key) = self.ai_ads_key() else {
                return h;
            };
            let a = &self.ui.study_ai().ads;
            if a.key == key
                && let Some(ai) = a.data.as_ref()
            {
                mt_core::adscan::merge_ad_ranges(h, ai.clone())
            } else {
                h
            }
        };
        let Some(ep) = self.current_episode() else {
            return auto;
        };
        match self.library.ad_edits().get(&ep.id) {
            Some(ed) if !ed.is_empty() => {
                mt_core::adscan::apply_ad_edits(auto, &ed.hidden, &ed.added)
            }
            _ => auto,
        }
    }

    /// 「⏺ 标记广告起点」：记下此刻（当前集 + 秒数），等播到广告结束处点「⏹ 到此为止」。
    pub fn ad_mark_begin(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode() else {
            self.toast("先播放这一集。", cx);
            return;
        };
        let id = ep.id.clone();
        let at = self.library.elapsed();
        *self.ui.ad_mark_mut() = Some((id, at));
        self.toast(
            format!(
                "已记广告起点 {}；播到结束处点「到此为止」",
                crate::data::clock(at)
            ),
            cx,
        );
        cx.notify();
    }

    /// 取消进行中的手动标记。
    pub fn ad_mark_cancel(&mut self, cx: &mut Context<Self>) {
        *self.ui.ad_mark_mut() = None;
        cx.notify();
    }

    /// 「⏹ 到此为止」：把 `[起点, 当前时间]` 记成手动广告区间（落盘，自动跳过立即认）。
    pub fn ad_mark_finish(&mut self, cx: &mut Context<Self>) {
        let Some((id, start)) = self.ui.ad_mark().clone() else {
            return;
        };
        let Some(ep) = self.current_episode().cloned() else {
            *self.ui.ad_mark_mut() = None;
            cx.notify();
            return;
        };
        if ep.id != id {
            *self.ui.ad_mark_mut() = None;
            self.toast("已换集，手动标记作废。", cx);
            cx.notify();
            return;
        }
        let mut end = self.library.elapsed();
        if ep.seconds > 0 {
            end = end.min(ep.seconds as f32);
        }
        if end - start < 1.0 {
            self.toast("区间太短（至少 1 秒），等播到广告结束处再点。", cx);
            return;
        }
        let r = AdRange {
            start,
            end,
            why: "手动标记".into(),
            strong: true,
            ai: false,
            tag: "ad".into(),
        };
        let ed = self.library.ad_edits_mut().entry(id).or_default();
        // 这段如果以前被「忽略」过同位置，顺手撤掉那条忽略
        ed.hidden
            .retain(|(s, e)| !((r.start - *s).abs() <= 1.0 && (r.end - *e).abs() <= 1.5));
        ed.added.push(r);
        *self.ui.ad_mark_mut() = None;
        self.save();
        crate::log_info!("adscan", "手动添加区间 {start:.1}..{end:.1}");
        self.toast(
            format!(
                "已添加广告区间 {}–{}，自动跳过会认它",
                crate::data::clock(start),
                crate::data::clock(end)
            ),
            cx,
        );
        cx.notify();
    }

    /// 面板行上的「✕ 删除」：自己标的从 `added` 里删；自动识别的记进 `hidden` 让结果不再出现。
    pub fn ad_remove_range(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        let ranges = self.ad_ranges();
        let Some(r) = ranges.get(i).cloned() else {
            return;
        };
        let mut manual = false;
        let mut gone = false;
        if let Some(ed) = self.library.ad_edits_mut().get_mut(&ep.id) {
            if let Some(pos) = ed
                .added
                .iter()
                .position(|x| (x.start - r.start).abs() < 0.05 && (x.end - r.end).abs() < 0.05)
            {
                ed.added.remove(pos);
                manual = true;
            } else {
                ed.hidden.push((r.start, r.end));
            }
            gone = ed.is_empty();
        }
        if gone {
            self.library.ad_edits_mut().remove(&ep.id);
        }
        self.save();
        crate::log_info!(
            "adscan",
            "删除区间 {:.1}..{:.1}（手动={manual}）",
            r.start,
            r.end
        );
        self.toast(
            if manual {
                "已删除手动标记的广告区间".to_string()
            } else {
                format!(
                    "已忽略 {}–{} 这段",
                    crate::data::clock(r.start),
                    crate::data::clock(r.end)
                )
            },
            cx,
        );
        cx.notify();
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
        self.ai_ads_ensure();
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
        self.ai_ads_ensure();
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
        self.toast(
            format!("已跳到广告开头前 1 秒（{}）", crate::data::clock(r.start)),
            cx,
        );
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
        self.ai_ads_ensure();
        let ranges = self.ad_ranges();
        let level = self.prefs.skip_level();
        let Some(r) = ranges
            .iter()
            .find(|r| {
                t >= r.start
                    && t < r.end - 0.5
                    && mt_core::adscan::skip_allowed(level, r.tag_name())
            })
            .cloned()
        else {
            return false;
        };
        let (start, end) = (r.start, r.end);
        let kind = match r.tag_name() {
            mt_core::adscan::TAG_PROMO => "自我推广",
            mt_core::adscan::TAG_FILLER => "寒暄",
            _ => "广告",
        };
        self.set_elapsed(end + 0.2);
        *self.rt.ad_skipped_mut() = Some((start, end));
        self.ui
            .set_undo(Some(crate::state::ui::UndoAction::AdSkip { start, end }));
        self.arm_toast(
            format!(
                "已跳过{kind} {}–{}",
                crate::app::soundbite::clock_label(start.max(0.) as u32),
                crate::app::soundbite::clock_label(end.max(0.) as u32)
            ),
            6000,
        );
        crate::log_info!("adscan", "自动跳过({kind} {:.1}..{:.1})", start, end);
        true
    }
}
