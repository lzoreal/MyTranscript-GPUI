use crate::app::*;
use crate::data::Episode;
use crate::transcript;
use gpui::Context;

/// 进度条横坐标 → 0..1。`width` 还没量出来（首帧 / 隐藏页）时给 `None`，
/// 调用方据此跳过这次拖动，别把位置算成 0 让人以为「拖到开头了」。
pub fn seek_frac(x: f32, left: f32, width: f32) -> Option<f32> {
    if width < 1. {
        return None;
    }
    Some(((x - left) / width).clamp(0., 1.))
}

impl AppState {
    /// 取这一集的文字稿：优先磁盘缓存，其次后台拉。没有稿就是空态（界面显示
    /// 「正在加载字幕…」占位）—— 不再填演示句子，假稿会让人以为播的是别的节目。
    pub fn load_doc_for(&mut self, ep: &Episode) {
        self.load_chapters_for(ep);
        // 验收钩子：`MYT_NO_DOC=1` 一律当成「还没加载文字稿」（验空态用）
        if crate::probe::on("MYT_NO_DOC") {
            *self.rt.doc_for_mut() = ep.id.clone();
            *self.rt.doc_mut() = None;
            *self.rt.doc_fetch_mut() = None;
            *self.rt.doc_base_mut() = None;
            return;
        }
        // 设置里关掉「文字稿」模块：不下载、不显示逐词字幕，只留音频
        if !self.module_on("transcript") {
            *self.rt.doc_for_mut() = ep.id.clone();
            *self.rt.doc_mut() = None;
            *self.rt.doc_fetch_mut() = None;
            *self.rt.doc_base_mut() = None;
            return;
        }
        if self.rt.doc_for() == &ep.id && self.rt.doc().is_some() {
            return;
        }
        *self.rt.doc_for_mut() = ep.id.clone();
        *self.rt.doc_base_mut() = None;
        *self.rt.doc_mut() = None;
        // 同一集已经在拉（boot 与 play_current 会连着调两次）就别重复开线程。
        // 缓存读取和远程拉取都在后台线程里做，UI 线程不再同步读盘/解析文字稿。
        if self.rt.doc_fetch().as_deref() != Some(ep.id.as_str()) {
            *self.rt.doc_fetch_mut() = Some(ep.id.clone());
            if !transcript::load_or_fetch(ep, self.rt.bus().sender()) {
                *self.rt.doc_fetch_mut() = None;
            }
        }
    }
    /// 文字稿空态上的「重试」：清掉当前集的完成标记，重新读缓存或拉远程。
    pub(crate) fn retry_doc_for(&mut self, ep: &Episode, cx: &mut Context<Self>) {
        if self.rt.doc_fetch().as_deref() == Some(ep.id.as_str()) {
            return;
        }
        *self.rt.doc_for_mut() = String::new();
        *self.rt.doc_mut() = None;
        *self.rt.doc_base_mut() = None;
        self.load_doc_for(ep);
        cx.notify();
    }

    pub fn cues(&self) -> Vec<transcript::Cue> {
        self.cues_ref().to_vec()
    }

    /// 借用版：阅读页每帧要过一遍全部句子（本集 907 句、上万词），
    /// clone 一遍就是每帧十万字节级分配 —— 这是构树 14ms 里的固定开销。
    /// 没有稿时返回空切片，各页按句数为 0 走空态。
    pub fn cues_ref(&self) -> &[transcript::Cue] {
        match self.rt.doc().as_ref() {
            Some(d) if !d.cues.is_empty() => &d.cues,
            _ => &[],
        }
    }

    /// 真正开始播当前这集：有音频地址就交给解码线程。
    pub fn play_current(&mut self) {
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        self.apply_show_start_prefs(&ep);
        *self.library.live_mut() = false;
        self.reset_radio_live();
        // 换集就重置「本集问答」（真壳 slot 重挂载，问句与结果都不留）
        if self.ui.ask().ep != ep.id {
            self.ui.ask_mut().reset_for(&ep.id);
            self.ui.ask_input_mut().clear();
            // 换集同时清掉阅读页「按说话人浏览」筛选，避免上一集的筛选串到新的一集
            *self.ui.speaker_filter_mut() = None;
            *self.ui.reader_page_span_mut() = (0, 0);
        }
        // 换集/重开流：实时识别采样对应的是旧音频，直接停掉会话
        self.live_stop_silent();
        self.load_doc_for(&ep);
        // 已下到本机的优先放本地文件（真壳 playOffline：断网也能听）；本地文件解不开时
        // 由引擎退回远程流（`play_alt` 的备选音源）。
        // 自动化钩子 `MYT_SKIP_AUDIO` 必须压过离线文件：否则隔离状态目录里那份
        // `media/<id>.*` 会把跳过钩子顶掉，剖面/验收时放的其实不是指定文件。
        let remote = ep.audio_url.clone();
        let (src, alt) = match crate::probe::var("MYT_SKIP_AUDIO") {
            Some(p) => (p, None),
            None => match crate::app::soundbite::find_local_media(&ep.id) {
                Some(p) => (p.to_string_lossy().to_string(), Some(remote)),
                None => (remote, None),
            },
        };
        if src.is_empty() {
            self.rt.audio().stop();
            *self.library.playing_mut() = false;
        } else {
            self.rt
                .audio()
                .play_alt(&src, alt.as_deref(), &ep.title, ep.seconds as u64 * 1000);
            // 预热队列里的下一集（2 集）与上一集（1 集）：后台解析重定向并把首块拉进缓存，
            // 顺序播放切到下一集时省掉几秒的广告跳转链和首包等待（Folia prefetchService）。
            if crate::probe::var("MYT_SKIP_AUDIO").is_none() {
                let cur = self.library.current();
                let queue = self.library.queue();
                let neighbors: Vec<String> = [1isize, 2, -1]
                    .iter()
                    .filter_map(|off| {
                        let idx = cur as isize + off;
                        (idx >= 0).then(|| queue.get(idx as usize)).flatten()
                    })
                    .filter(|e| crate::app::soundbite::find_local_media(&e.id).is_none())
                    .map(|e| e.audio_url.clone())
                    .filter(|u| !u.is_empty())
                    .collect();
                self.rt.audio().prefetch_urls(&neighbors);
            }
            // 续听：`elapsed` 是上次听到的位置（启动时从存档恢复），起播后补一次拖动，
            // 否则声音从头开始、进度条却被 tick 拉回 0，稿子也跟着跳回第一句。
            let at = self.library.elapsed();
            if at > 1. {
                self.rt.audio().seek((at * 1000.) as u64);
            }
        }
    }

    /// 把某一集设为当前播放并从头（或指定秒数）重新起播。
    ///
    /// 两类易错点在这里收口：`library.current` 是**队列下标**（不是 episodes 下标），
    /// 不在队列里要先追加；换集必须 `play_current()` 重新开流 —— 旧音频还在时
    /// `set_playing(true)` 只会 resume 上一集的声音（len_ms 不为 0 走 resume 分支）。
    pub fn start_episode_at(&mut self, ep: &Episode, secs: f32) {
        let idx = match self.library.queue().iter().position(|e| e.id == ep.id) {
            Some(i) => i,
            None => {
                self.library.queue_mut().push(ep.clone());
                self.library.queue().len() - 1
            }
        };
        *self.library.current_mut() = idx;
        *self.library.elapsed_mut() = secs.max(0.);
        *self.library.playing_mut() = true;
        self.play_current();
    }
    pub fn start_episode(&mut self, ep: &Episode) {
        self.start_episode_at(ep, 0.);
    }
    pub fn toggle_play(&mut self) {
        let next = !self.library.playing();
        self.set_playing(next);
    }
    pub fn set_playing(&mut self, on: bool) {
        *self.library.playing_mut() = on;
        if on {
            if self
                .rt
                .audio()
                .shared
                .len_ms
                .load(std::sync::atomic::Ordering::Relaxed)
                == 0
            {
                self.play_current();
            } else {
                self.rt.audio().resume();
            }
        } else {
            self.rt.audio().pause();
        }
    }
    pub fn set_elapsed(&mut self, secs: f32) {
        let target = secs.max(0.);
        *self.library.elapsed_mut() = target;
        self.seek_audio(target);
    }

    /// 把音频拖到 `target`。差得不多就不动（拖动过程里每像素一次 seek 会把设备
    /// 反复 reset + 重新拉流，反而更卡）。
    ///
    /// 不再用「还在 loading 就丢掉」那个判断：加载期间拖的进度也得算数，命令通道
    /// 本来就是按序处理的（Play 在 open 那次阻塞之后才轮到 Seek），丢了反而会
    /// 「松手后从 0 开始播」。
    fn seek_audio(&mut self, target: f32) {
        let cur = self.rt.audio().shared.pos() as f32;
        if (target - cur).abs() > 0.75 {
            self.rt.audio().seek((target * 1000.) as u64);
        }
    }

    /// 拖动进度条：只动 UI 上的位置，**不**碰音频。
    /// 松手那一刻才 `scrub_end` 真跳，这样一次拖动只产生一次 seek。
    pub fn scrub_to(&mut self, secs: f32) {
        self.ui.scrub_touch();
        *self.library.elapsed_mut() = secs.max(0.);
    }

    /// 按下/拖动时把鼠标横坐标换算成播放位置。`x` 是窗口坐标。
    pub fn scrub_from_x(&mut self, x: f32) {
        let b = self.ui.seek_track().bounds();
        let Some(frac) = seek_frac(x, f32::from(b.origin.x), f32::from(b.size.width)) else {
            return;
        };
        let d = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        self.scrub_to(frac * d);
    }

    /// 松手：按手停的位置真跳一次（哪怕只差一点也跳，用户预期就是「拖到哪听到哪」）。
    /// 播放/暂停状态保持不变——暂停中拖动只挪位置，松手不会自己响起来。
    pub fn scrub_end(&mut self) {
        if !self.ui.scrubbing() {
            return;
        }
        self.ui.scrub_clear();
        let at = self.library.elapsed();
        self.rt.audio().seek((at * 1000.) as u64);
        if self.library.playing() {
            self.rt.audio().resume();
        } else {
            self.rt.audio().pause();
        }
    }
    pub fn skip_by(&mut self, delta: f32) {
        let d = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        let target = (self.library.elapsed() + delta).clamp(0., d);
        self.set_elapsed(target);
    }

    /// 任意直播流：radio-browser / 自建电台都走这里。
    pub fn tune_any(&mut self, name: &str, url: &str, cx: &mut Context<Self>) {
        if url.is_empty() {
            return;
        }
        if self.library.live() && self.library.live_url() == url {
            self.toggle_play();
            cx.notify();
            return;
        }
        *self.prefs.station_mut() = None;
        *self.library.live_mut() = true;
        *self.library.playing_mut() = true;
        *self.library.live_name_mut() = name.to_string();
        *self.library.live_url_mut() = url.to_string();
        // 电台/本地临时音源不属于任何节目：音效回到原声
        self.rt.audio().set_eq(0);
        self.rt.audio().play(url, name, 0);
        self.toast(format!("正在收听 {name}"), cx);
        cx.notify();
    }

    /// 选台：同一个台再点是暂停/继续，换台直接切流。
    pub fn tune_station(&mut self, i: usize, cx: &mut Context<Self>) {
        const URLS: [&str; 3] = [
            "https://stream.live.vc.bbcmedia.co.uk/bbc_world_service",
            "https://npr-ice.streamguys1.com/live.mp3",
            "https://stream.srg-ssr.ch/m/rsc_de/mp3_128",
        ];
        const NAMES: [&str; 3] = ["BBC World Service", "NPR News Now", "Radio Swiss Classic"];
        if i >= URLS.len() {
            return;
        }
        if self.prefs.station() == Some(i) && self.library.live() {
            self.toggle_play();
        } else {
            *self.prefs.station_mut() = Some(i);
            *self.library.live_mut() = true;
            *self.library.playing_mut() = true;
            *self.library.live_name_mut() = NAMES[i].to_string();
            *self.library.live_url_mut() = URLS[i].to_string();
            self.rt.audio().set_eq(0);
            self.rt.audio().play(URLS[i], NAMES[i], 0);
            self.toast(format!("正在收听 {}", NAMES[i]), cx);
        }
        self.save();
        cx.notify();
    }

    /// 睡眠定时：0 表示关（同时清掉「本集 / 本章」档）；到点自动暂停。
    pub fn set_sleep(&mut self, minutes: u32, cx: &mut Context<Self>) {
        *self.prefs.sleep_min_mut() = minutes;
        *self.prefs.sleep_episode_mut() = false;
        *self.prefs.sleep_chapter_mut() = false;
        *self.rt.sleep_until_mut() = if minutes == 0 {
            None
        } else {
            Some(std::time::Instant::now() + std::time::Duration::from_secs(minutes as u64 * 60))
        };
        *self.rt.sleep_gain_mut() = 1.0;
        self.apply_volume();
        self.save();
        let msg = if minutes == 0 {
            "睡眠定时已关闭".to_string()
        } else {
            format!("{} 分钟后暂停播放", minutes)
        };
        self.toast(msg, cx);
    }

    /// 睡眠定时「本章结束」：播到当前章节末尾就暂停，最后 30 秒渐弱。
    pub fn set_sleep_chapter(&mut self, cx: &mut Context<Self>) {
        *self.prefs.sleep_episode_mut() = false;
        *self.prefs.sleep_chapter_mut() = true;
        *self.prefs.sleep_min_mut() = 0;
        *self.rt.sleep_until_mut() = None;
        *self.rt.sleep_gain_mut() = 1.0;
        self.apply_volume();
        self.save();
        self.toast("本章播完就停（最后 30 秒渐弱）", cx);
    }

    /// 把当前音量（静音 / 音量上限 / 睡眠渐弱后的值由调用方处理）推给音频引擎。
    pub(crate) fn apply_volume(&mut self) {
        let v = if self.rt.muted() {
            0.
        } else {
            self.rt.volume().min(self.prefs.vol_cap()) * self.rt.sleep_gain()
        };
        self.rt.audio().set_volume(v);
    }
    pub fn set_volume(&mut self, v: f32) {
        *self.rt.volume_mut() = v.clamp(0., 1.);
        if v > 0. {
            *self.rt.muted_mut() = false;
        }
        self.apply_volume();
        self.rt.audio().set_speed(self.prefs.speed());
    }
    /// 工具抽屉 `#muteBtn`：静音只压输出，不动滑杆记着的音量。
    pub fn toggle_mute(&mut self, cx: &mut Context<Self>) {
        *self.rt.muted_mut() = !self.rt.muted();
        self.apply_volume();
        cx.notify();
    }
    pub fn current_episode(&self) -> Option<&Episode> {
        self.library.queue().get(self.library.current())
    }
    /// 顺序队列播到末尾时，接播当前节目（同一 podcast）的下一集。
    /// 下一集已在队列里就直接跳过去，否则追加到队尾；返回是否找到了下一集。
    fn play_next_in_same_show(&mut self) -> bool {
        let Some(cur_id) = self.current_episode().map(|e| e.id.clone()) else {
            return false;
        };
        let Some(next_ep) = mt_core::next_in_same_show(self.library.episodes(), &cur_id).cloned()
        else {
            return false;
        };
        let existing = self.library.queue().iter().position(|e| e.id == next_ep.id);
        let index = match existing {
            Some(i) => i,
            None => {
                self.library.queue_mut().push(next_ep);
                self.library.queue().len() - 1
            }
        };
        *self.library.current_mut() = index;
        self.set_elapsed(0.);
        self.play_current();
        self.save();
        true
    }
    pub fn next_episode(&mut self) {
        let n = self.library.queue().len();
        if n == 0 {
            return;
        }
        // 自动连续播放关掉就是「播完即停」：暂停引擎并把位置归零（别只改 UI）
        if !self.prefs.auto_next() {
            self.set_playing(false);
            self.set_elapsed(0.);
            return;
        }
        // 队列顺序：顺序 / 优先未听 / 随机
        use crate::store::QueueOrder;
        let next = match self.prefs.queue_order() {
            QueueOrder::Shuffle => {
                let seed =
                    ((self.library.elapsed() as u64) << 7) ^ (n as u64).wrapping_mul(2654435761);
                let mut i = (seed as usize) % n;
                if i == self.library.current() && n > 1 {
                    i = (i + 1) % n;
                }
                i
            }
            QueueOrder::Unplayed => {
                let heard: Vec<String> = self
                    .library
                    .continued()
                    .iter()
                    .map(|(id, _)| id.clone())
                    .collect();
                (1..=n)
                    .map(|k| (self.library.current() + k) % n)
                    .find(|&i| !heard.iter().any(|h| h == &self.library.queue()[i].id))
                    .unwrap_or((self.library.current() + 1) % n)
            }
            QueueOrder::Sequential => self.library.current() + 1,
        };
        if next < n
            && (self.prefs.queue_order() != QueueOrder::Sequential
                || self.library.current() + 1 < n)
        {
            *self.library.current_mut() = next;
            self.set_elapsed(0.);
            self.play_current();
        } else if next >= n && self.play_next_in_same_show() {
            // 顺序队列播完：同一 podcast 的下一集接上（已切好队列并起播）
        } else if next >= n && self.rule_auto_next() {
            // 顺序队列播完且同节目没有下一集：从开了「自动续播」的智能规则取下一集，追加到队尾接着播
            *self.library.current_mut() = self.library.queue().len() - 1;
            self.set_elapsed(0.);
            self.play_current();
            self.save();
        } else {
            self.set_playing(false);
            self.set_elapsed(0.);
        }
    }
    pub fn prev_episode(&mut self) {
        if self.library.current() > 0 {
            *self.library.current_mut() -= 1;
            self.set_elapsed(0.);
            self.play_current();
        } else {
            // 已经是第一集：回到开头重播，得让音频跟着 seek，不能只把进度条归零
            self.set_elapsed(0.);
        }
    }
    /// 打开播放页：桌面壳是「阅读页」（逐句稿 + 底 dock），覆盖层只在 MYT_KEEP_OVERLAY 下用于设计比对。
    pub fn open_player(&mut self, cx: &mut Context<Self>) {
        if crate::probe::on("MYT_KEEP_OVERLAY") {
            *self.ui.player_open_mut() = true;
        } else {
            *self.ui.player_open_mut() = false;
            *self.ui.page_mut() = Page::Reader;
        }
        cx.notify();
    }

    pub fn play_index(&mut self, index: usize, cx: &mut Context<Self>) {
        if index < self.library.queue().len() {
            *self.library.current_mut() = index;
            self.set_elapsed(0.);
            *self.library.playing_mut() = true;
            // 真桌面壳点单集是进「阅读页」（body.player-open 的逐句稿 + 底部 dock），
            // 不是手机原型的 #pv-cover 覆盖层；这里跟桌面走。覆盖层只在 MYT_PLAYER 下用于设计比对。
            if crate::probe::on("MYT_KEEP_OVERLAY") {
                *self.ui.player_open_mut() = true;
            } else {
                *self.ui.player_open_mut() = false;
                *self.ui.page_mut() = Page::Reader;
            }
            *self.ui.sheet_mut() = None;
            self.play_current();
            cx.notify();
        }
    }

    pub fn play_episode(&mut self, ep: Episode, cx: &mut Context<Self>) {
        let index = match self.library.queue().iter().position(|e| e.id == ep.id) {
            Some(i) => i,
            None => {
                self.library.queue_mut().push(ep);
                self.library.queue().len() - 1
            }
        };
        self.play_index(index, cx);
    }
    pub fn enqueue(&mut self, ep: &Episode, cx: &mut Context<Self>) {
        if self.library.queue().iter().any(|e| e.id == ep.id) {
            self.toast(format!("「{}」已在队列里", short(&ep.title, 18)), cx);
            return;
        }
        self.library.queue_mut().push(ep.clone());
        self.toast(format!("已加入队列：{}", short(&ep.title, 20)), cx);
    }
}

#[cfg(test)]
mod tests {
    use super::seek_frac;

    #[test]
    fn frac_maps_track_geometry() {
        // 轨道 100..500：左端 0、右端 1、中间 0.5
        assert_eq!(seek_frac(100., 100., 400.), Some(0.));
        assert_eq!(seek_frac(300., 100., 400.), Some(0.5));
        assert_eq!(seek_frac(500., 100., 400.), Some(1.));
    }

    #[test]
    fn frac_clamps_outside_track() {
        // 鼠标甩到轨道外面：夹到两端，不能算出负数/超过 1 的位置
        assert_eq!(seek_frac(20., 100., 400.), Some(0.));
        assert_eq!(seek_frac(900., 100., 400.), Some(1.));
    }

    #[test]
    fn frac_is_none_before_geometry_measured() {
        // 首帧 bounds 还是 0：宁可这次不跳，也不能把位置算成 0
        assert_eq!(seek_frac(300., 0., 0.), None);
        assert_eq!(seek_frac(300., 0., 0.5), None);
    }
}
