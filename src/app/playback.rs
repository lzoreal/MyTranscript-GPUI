use crate::app::*;
use crate::data::Episode;
use crate::transcript;
use gpui::Context;
impl AppState {
    /// 取这一集的文字稿：优先磁盘缓存，其次后台拉，最后退回演示句表。
    pub fn load_doc_for(&mut self, ep: &Episode) {
        // 验收钩子：`MYT_NO_DOC=1` 一律当成「还没加载文字稿」（验空态用）
        if std::env::var("MYT_NO_DOC").is_ok() {
            self.rt.doc_for = ep.id.clone();
            self.rt.doc = None;
            self.rt.doc_rx = None;
            return;
        }
        // 设置里关掉「文字稿」模块：不下载、不显示逐词字幕，只留音频
        if !self.module_on("transcript") {
            self.rt.doc_for = ep.id.clone();
            self.rt.doc = None;
            self.rt.doc_rx = None;
            return;
        }
        if self.rt.doc_for == ep.id && self.rt.doc.is_some() {
            return;
        }
        self.rt.doc_for = ep.id.clone();
        self.rt.doc = transcript::cached(ep);
        if self
            .rt
            .doc
            .as_ref()
            .map(|d| !d.cues.is_empty())
            .unwrap_or(false)
        {
            self.library.indexed.insert(ep.id.clone());
        }
        self.rt.doc_rx = None;
        if self.rt.doc.is_none() {
            self.rt.doc = Some(transcript::demo_cues());
            self.rt.doc_rx = transcript::fetch(ep);
        }
    }
    pub fn cues(&self) -> Vec<transcript::Cue> {
        match self.rt.doc.as_ref() {
            Some(d) if !d.cues.is_empty() => d.cues.clone(),
            _ => transcript::demo_cues().cues,
        }
    }

    /// 真正开始播当前这集：有音频地址就交给解码线程。
    pub fn play_current(&mut self) {
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        self.library.live = false;
        // 换集就重置「本集问答」（真壳 slot 重挂载，问句与结果都不留）
        if self.ui.ask.ep != ep.id {
            self.ui.ask.reset_for(&ep.id);
            self.ui.ask_input.clear();
        }
        self.load_doc_for(&ep);
        // 已下到本机的优先放本地文件（真壳 playOffline：断网也能听）
        let src = match crate::app::download::local_media(&ep.id) {
            Some(p) => p.to_string_lossy().to_string(),
            None => ep_audio(&ep.audio_url),
        };
        if src.is_empty() {
            self.rt.audio.stop();
            self.library.playing = false;
        } else {
            self.rt
                .audio
                .play(&src, &ep.title, ep.seconds as u64 * 1000);
        }
    }

    pub fn toggle_play(&mut self) {
        let next = !self.library.playing;
        self.set_playing(next);
    }
    pub fn set_playing(&mut self, on: bool) {
        self.library.playing = on;
        if on {
            if self
                .rt
                .audio
                .shared
                .len_ms
                .load(std::sync::atomic::Ordering::Relaxed)
                == 0
            {
                self.play_current();
            } else {
                self.rt.audio.resume();
            }
        } else {
            self.rt.audio.pause();
        }
    }
    pub fn set_elapsed(&mut self, secs: f32) {
        let target = secs.max(0.);
        self.library.elapsed = target;
        let cur = self.rt.audio.shared.pos() as f32;
        if (target - cur).abs() > 0.75
            && !self
                .rt
                .audio
                .shared
                .loading
                .load(std::sync::atomic::Ordering::Relaxed)
        {
            self.rt.audio.seek((target * 1000.) as u64);
        }
    }
    pub fn skip_by(&mut self, delta: f32) {
        let d = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        let target = (self.library.elapsed + delta).clamp(0., d);
        self.set_elapsed(target);
    }

    /// 任意直播流：radio-browser / 自建电台都走这里。
    pub fn tune_any(&mut self, name: &str, url: &str, cx: &mut Context<Self>) {
        if url.is_empty() {
            return;
        }
        if self.library.live && self.library.live_url == url {
            self.toggle_play();
            cx.notify();
            return;
        }
        self.prefs.station = None;
        self.library.live = true;
        self.library.playing = true;
        self.library.live_name = name.to_string();
        self.library.live_url = url.to_string();
        self.rt.audio.play(url, name, 0);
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
        if self.prefs.station == Some(i) && self.library.live {
            self.toggle_play();
        } else {
            self.prefs.station = Some(i);
            self.library.live = true;
            self.library.playing = true;
            self.rt.audio.play(URLS[i], NAMES[i], 0);
            self.toast(format!("正在收听 {}", NAMES[i]), cx);
        }
        self.save();
        cx.notify();
    }

    /// 真壳 `#dockSleepBtn`：点一下就是**循环切换**睡眠档位，弹 toast，不开任何面板。
    /// 顺序：关 → 30 分 → 60 分 → 本集结束 → 关。
    pub fn sleep_cycle(&mut self, cx: &mut Context<Self>) {
        if self.prefs.sleep_episode {
            self.prefs.sleep_episode = false;
            self.set_sleep(0, cx);
            self.toast("已关闭睡眠定时。", cx);
        } else if self.prefs.sleep_min == 0 {
            self.set_sleep(30, cx);
            self.toast("已设置 30 分钟睡眠定时。", cx);
        } else if self.prefs.sleep_min <= 30 {
            self.set_sleep(60, cx);
            self.toast("已设置 60 分钟睡眠定时。", cx);
        } else {
            self.set_sleep(0, cx);
            self.prefs.sleep_episode = true;
            self.toast("本集结束后自动暂停。", cx);
        }
        self.save();
        cx.notify();
    }

    /// 睡眠定时：0 表示关；到点自动暂停。
    pub fn set_sleep(&mut self, minutes: u32, cx: &mut Context<Self>) {
        self.prefs.sleep_min = minutes;
        self.rt.sleep_until = if minutes == 0 {
            None
        } else {
            Some(std::time::Instant::now() + std::time::Duration::from_secs(minutes as u64 * 60))
        };
        let msg = if minutes == 0 {
            "睡眠定时已关闭".to_string()
        } else {
            format!("{} 分钟后暂停播放", minutes)
        };
        self.toast(msg, cx);
    }
    pub fn set_volume(&mut self, v: f32) {
        self.rt.volume = v.clamp(0., 1.);
        self.rt.audio.set_volume(self.rt.volume);
        self.rt.audio.set_speed(self.prefs.speed);
    }
    pub fn current_episode(&self) -> Option<&Episode> {
        self.library.queue.get(self.library.current)
    }
    pub fn next_episode(&mut self) {
        let n = self.library.queue.len();
        if n == 0 {
            return;
        }
        // 自动连续播放关掉就是「播完即停」
        if !self.prefs.auto_next {
            self.library.playing = false;
            self.library.elapsed = 0.;
            return;
        }
        // 队列顺序：顺序 / 优先未听 / 随机
        let next = match self.prefs.queue_order.as_str() {
            "shuffle" => {
                let seed =
                    ((self.library.elapsed as u64) << 7) ^ (n as u64).wrapping_mul(2654435761);
                let mut i = (seed as usize) % n;
                if i == self.library.current && n > 1 {
                    i = (i + 1) % n;
                }
                i
            }
            "unplayed" => {
                let heard: Vec<String> = self
                    .library
                    .continued
                    .iter()
                    .map(|(id, _)| id.clone())
                    .collect();
                (1..=n)
                    .map(|k| (self.library.current + k) % n)
                    .find(|&i| !heard.iter().any(|h| h == &self.library.queue[i].id))
                    .unwrap_or((self.library.current + 1) % n)
            }
            _ => self.library.current + 1,
        };
        if next < n && (self.prefs.queue_order != "sequential" || self.library.current + 1 < n) {
            self.library.current = next;
            self.set_elapsed(0.);
            self.play_current();
        } else {
            self.library.playing = false;
            self.library.elapsed = 0.;
        }
    }
    pub fn prev_episode(&mut self) {
        if self.library.current > 0 {
            self.library.current -= 1;
            self.set_elapsed(0.);
            self.play_current();
        } else {
            self.library.elapsed = 0.;
        }
    }
    /// 打开播放页：桌面壳是「阅读页」（逐句稿 + 底 dock），覆盖层只在 MYT_KEEP_OVERLAY 下用于设计比对。
    pub fn open_player(&mut self, cx: &mut Context<Self>) {
        if std::env::var("MYT_KEEP_OVERLAY").is_ok() {
            self.ui.player_open = true;
        } else {
            self.ui.player_open = false;
            self.ui.page = Page::Reader;
        }
        cx.notify();
    }

    pub fn play_index(&mut self, index: usize, cx: &mut Context<Self>) {
        if index < self.library.queue.len() {
            self.library.current = index;
            self.set_elapsed(0.);
            self.library.playing = true;
            // 真桌面壳点单集是进「阅读页」（body.player-open 的逐句稿 + 底部 dock），
            // 不是手机原型的 #pv-cover 覆盖层；这里跟桌面走。覆盖层只在 MYT_PLAYER 下用于设计比对。
            if std::env::var("MYT_KEEP_OVERLAY").is_ok() {
                self.ui.player_open = true;
            } else {
                self.ui.player_open = false;
                self.ui.page = Page::Reader;
            }
            self.ui.sheet = None;
            self.play_current();
            cx.notify();
        }
    }

    pub fn play_episode(&mut self, ep: Episode, cx: &mut Context<Self>) {
        let index = match self.library.queue.iter().position(|e| e.id == ep.id) {
            Some(i) => i,
            None => {
                self.library.queue.push(ep);
                self.library.queue.len() - 1
            }
        };
        self.play_index(index, cx);
    }
    pub fn enqueue(&mut self, ep: &Episode, cx: &mut Context<Self>) {
        if self.library.queue.iter().any(|e| e.id == ep.id) {
            self.toast(format!("「{}」已在队列里", short(&ep.title, 18)), cx);
            return;
        }
        self.library.queue.push(ep.clone());
        self.toast(format!("已加入队列：{}", short(&ep.title, 20)), cx);
    }
}
