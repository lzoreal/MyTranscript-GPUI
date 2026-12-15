use crate::app::*;
use gpui::Context;
impl AppState {
    /// 每帧/每 tick 的信号泵。返回 `true` 表示「这一 tick 改了可见状态」，
    /// 调用方据此决定是否 `cx.notify()`——空闲时不再无脑重绘（旧版 100ms 必 notify，
    /// 一秒钟重建 10 次整棵树，任务管理器里能稳定看到 10%+ 单核占用）。
    pub fn tick(&mut self, cx: &mut Context<Self>) -> bool {
        let mut dirty = false;
        self.float_sync(cx);
        // 文字稿后台拉取完成？
        if let Some(rx) = self.rt.doc_rx.as_ref() {
            if let Ok(doc) = rx.try_recv() {
                if doc.is_some() {
                    self.rt.doc = doc;
                }
                // 真壳语义：打开过的单集自动进「文字稿库」索引
                if self
                    .rt
                    .doc
                    .as_ref()
                    .map(|d| !d.cues.is_empty())
                    .unwrap_or(false)
                {
                    let id = self.rt.doc_for.clone();
                    self.library.indexed.insert(id);
                }
                self.rt.doc_rx = None;
            }
        }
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
            if self.rt.vid_playing && self.rt.vid_dur > 0.5 && apos > 0.5 {
                if let Some(v) = self.rt.vid.as_ref() {
                    if (apos - v.pos()).abs() > 0.8 {
                        reopen = Some(apos);
                    }
                }
            }
            if let Some(at) = reopen {
                if let Some((path, _)) = self.video_current() {
                    self.rt.vid = crate::video::Frames::open(&path, at, 640, 360);
                }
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
                        .find(|(p, _)| p == &path)
                        .map(|(_, v)| (t - *v).abs() > 2.)
                        .unwrap_or(t > 2.);
                    if should {
                        if let Some(slot) =
                            self.rt.saved.video_pos.iter_mut().find(|(p, _)| p == &path)
                        {
                            slot.1 = t;
                        } else {
                            self.rt.saved.video_pos.push((path, t));
                        }
                    }
                }
            }
            if let Some(rx) = self.rt.vid_asr_rx.as_ref() {
                if let Ok(res) = rx.try_recv() {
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
        let duration = self
            .current_episode()
            .map(|e| e.seconds.max(1) as f32)
            .unwrap_or(1.);
        // 听本句：播到句尾就收手（真壳 studyRuntime.audioTick 的 loop 分支）
        if let Some(end) = self.ui.practice.stop_at {
            if self.library.playing && self.library.elapsed >= end - 0.05 {
                self.ui.practice.stop_at = None;
                self.set_playing(false);
                dirty = true;
            }
        }
        // 复读（真壳 `playRange(start, end, loops)`）：到 end 要么倒回去再播一遍，要么停
        // 起播阶段（`loop_armed`）由下面「音频位置覆盖」之后统一处理 ——
        // 那里的 `pos()` 会把 elapsed 拉回去，必须先覆盖再纠偏。
        if self.ui.study.loop_armed.is_none() {
            if let Some((start, end, left)) = self.ui.study.loop_range {
                if self.library.playing && self.library.elapsed >= end - 0.06 {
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
            }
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
        if let Some(at) = self.ui.study.loop_armed {
            if self.library.playing {
                self.library.elapsed = at.max(0.);
                if self.rt.audio.shared.is_playing() {
                    self.set_elapsed(at.max(0.));
                    self.ui.study.loop_armed = None;
                }
                dirty = true;
            }
        }
        if let Some(at) = self.ui.toast_hide_at {
            if std::time::Instant::now() >= at {
                self.ui.toast = None;
                self.ui.toast_hide_at = None;
                dirty = true;
            }
        }
        if let Some(rx) = self.rt.ai_probe.as_ref() {
            if let Ok(msg) = rx.try_recv() {
                self.rt.ai_probe = None;
                self.ui.toast = Some(msg);
                dirty = true;
                self.ui.toast_hide_at =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
            }
        }
        // 查词结果（真壳 `lookupWord` 的 await 回来）：只有当前面板的词才收
        if let Some(rx) = self.rt.word_rx.as_ref() {
            if let Ok((w, res)) = rx.try_recv() {
                self.rt.word_rx = None;
                if let Some(panel) = self.ui.word.as_mut() {
                    if panel.word == w {
                        panel.state = match res {
                            Ok(e) => crate::state::ui::WordState::Ready(e),
                            Err(msg) => crate::state::ui::WordState::Failed(msg),
                        };
                        dirty = true;
                    }
                }
            }
        }
        if self.rt.tr_autotest {
            self.rt.tr_autotest = false;
            self.probe_translate(cx);
        }
        if self.rt.asr_autotest {
            self.rt.asr_autotest = false;
            self.transcribe_current(cx);
        }
        // 离线 ASR 结果
        if let Some(rx) = self.rt.asr_rx.as_ref() {
            if let Ok((id, res)) = rx.try_recv() {
                self.rt.asr_rx = None;
                self.rt.asr_busy = false;
                dirty = true;
                match res {
                    Ok(segs) => {
                        let n = segs.len();
                        self.apply_asr(&id, segs);
                        self.rt.asr_status = Some((format!("转写完成 · {n} 段"), false));
                        self.ui.toast = Some(format!("离线转写完成 · {n} 段，可继续自动翻译"));
                        self.ui.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(3200),
                        );
                    }
                    Err(e) => {
                        self.rt.asr_status = Some((format!("失败：{e}"), true));
                        self.ui.toast = Some(format!("离线转写失败：{e}"));
                        self.ui.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(4000),
                        );
                    }
                }
            }
        }
        // AI 学英语：连接测试结果（真壳把文案写在设置面的 status 上）
        if let Some(rx) = self.rt.ai_probe.as_ref() {
            if let Ok(msg) = rx.try_recv() {
                self.rt.ai_probe = None;
                dirty = true;
                self.ui.toast = Some(msg);
                self.ui.toast_hide_at =
                    Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
            }
        }
        // AI 学英语：模型列表
        if let Some(rx) = self.rt.ai_models_rx.as_ref() {
            if let Ok(res) = rx.try_recv() {
                self.rt.ai_models_rx = None;
                self.rt.ai_models_busy = false;
                dirty = true;
                match res {
                    Ok(list) => {
                        let n = list.len();
                        self.rt.ai_models = list;
                        self.rt.ai_models_status = Some((format!("拉到 {n} 个模型"), false));
                    }
                    Err(e) => {
                        self.rt.ai_models = Vec::new();
                        self.rt.ai_models_status = Some((e, true));
                    }
                }
            }
        }
        // 自动翻译：设置页「测试」结果
        if let Some(rx) = self.rt.tr_probe.as_ref() {
            if let Ok(res) = rx.try_recv() {
                self.rt.tr_probe = None;
                dirty = true;
                self.rt.tr_status = Some(match res {
                    Ok(msg) => (format!("可用：{msg}"), false),
                    Err(e) => (format!("失败：{e}"), true),
                });
            }
        }
        // 自动翻译：后台译文回填（真壳 `cue.zh = out[i]` 后重绘对应节点）
        if let Some(rx) = self.rt.tr_rx.as_ref() {
            if let Ok(pairs) = rx.try_recv() {
                self.rt.tr_rx = None;
                for (text, zh) in pairs {
                    self.rt.tr_inflight.remove(&text);
                    let mut n = 0;
                    if let Some(doc) = self.rt.doc.as_mut() {
                        for c in doc.cues.iter_mut() {
                            if c.en.trim() == text
                                && c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true)
                            {
                                c.zh = Some(zh.clone());
                                n += 1;
                            }
                        }
                    }
                    if n > 0 {
                        self.ui.toast = Some(format!("已自动翻译 {n} 句"));
                        self.ui.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(2200),
                        );
                        // 译文写进了 doc：必须主动重绘，否则阅读页停在旧帧
                        dirty = true;
                    }
                }
            }
        }
        // AI 学英语：当前句分析回来
        if let Some(rx) = self.rt.study_card_rx.as_ref() {
            if let Ok((key, r)) = rx.try_recv() {
                self.rt.study_card_rx = None;
                dirty = true;
                let card = &mut self.ui.study_ai.card;
                if card.key == key {
                    card.busy = false;
                    match r {
                        Ok(data) => {
                            card.data = Some(data);
                            card.error = None;
                        }
                        Err(e) => {
                            card.data = None;
                            card.error = Some(e);
                        }
                    }
                }
                // 成功的结果立刻进缓存：换句再回来直接显示（真壳 `studyCache[key] = {at, data}`）
                if self.ui.study_ai.card.error.is_none() {
                    if let Some(data) = self.ui.study_ai.card.data.clone() {
                        self.study_put_current(&key, &data);
                    }
                }
            }
        }
        // AI 学英语：问答回来（按 turn 下标回填，防止错位）
        if let Some(rx) = self.rt.study_ask_rx.as_ref() {
            if let Ok((idx, r)) = rx.try_recv() {
                self.rt.study_ask_rx = None;
                dirty = true;
                if let Some(turn) = self.ui.study_ai.ask.turns.get_mut(idx) {
                    turn.busy = false;
                    match r {
                        Ok(a) => {
                            turn.a = if a.answer.is_empty() {
                                "模型没有返回内容。".to_string()
                            } else {
                                a.answer
                            };
                            turn.cites = a.cites;
                            turn.error = None;
                        }
                        Err(e) => {
                            turn.a = format!("回答失败：{e}");
                            turn.cites.clear();
                            turn.error = Some(e);
                        }
                    }
                }
                // 答案回填后立刻落盘（问句在提问那一刻已经写过一次）
                self.study_persist_turn(idx);
            }
        }
        // AI 学英语：整集一块一块回来，直到发送端断开才算收工
        if self.rt.study_ep_rx.is_some() {
            let mut ended = false;
            let mut got: Vec<(String, usize, Result<mt_core::study_ai::Episode, String>)> =
                Vec::new();
            if let Some(rx) = self.rt.study_ep_rx.as_ref() {
                loop {
                    match rx.try_recv() {
                        Ok(v) => got.push(v),
                        Err(std::sync::mpsc::TryRecvError::Empty) => break,
                        Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                            ended = true;
                            break;
                        }
                    }
                }
            }
            let ep_sig = self.study_sig("ads-v1|phrases-v1");
            for (key, done, r) in got {
                if self.ui.study_ai.ep.key != key {
                    continue;
                }
                dirty = true;
                match r {
                    Ok(data) => {
                        // 断点：每块完成就写一次 `ep:<id>:partial`（签名 + 块数 + 已完成数）
                        let total = self.ui.study_ai.ep.total.max(1);
                        let entry = mt_core::study_store::Entry::partial(
                            serde_json::to_value(&data).unwrap_or_default(),
                            crate::app::study_ai::now_ms(),
                            &ep_sig,
                            total,
                            done,
                        );
                        self.library
                            .study_store
                            .cache
                            .put(format!("{key}:partial"), entry);
                        self.ui.study_ai.ep.data = Some(data);
                        self.ui.study_ai.ep.done = done;
                        self.ui.study_ai.ep.error = None;
                        self.study_save();
                    }
                    Err(e) => {
                        self.ui.study_ai.ep.error = Some(e);
                    }
                }
            }
            if ended {
                self.rt.study_ep_rx = None;
                self.ui.study_ai.ep.busy = false;
                dirty = true;
                // 全部块到齐：写完整缓存 `ep:<id>`（带 `version: 4`）并删断点。
                // 「完整」的判据是 `data.version`，不是「有个 ep: 键」——真壳同口径。
                let done = self.ui.study_ai.ep.done;
                let total = self.ui.study_ai.ep.total;
                let ok = self.ui.study_ai.ep.error.is_none();
                let data = self.ui.study_ai.ep.data.clone();
                let key = self.ui.study_ai.ep.key.clone();
                if ok && total > 0 && done >= total {
                    if let Some(data) = data {
                        let sig = self.study_sig("ads-v1|phrases-v1");
                        let full = mt_core::study_store::Entry::signed(
                            episode_flat(&data),
                            crate::app::study_ai::now_ms(),
                            &sig,
                        );
                        self.library.study_store.cache.put(key.clone(), full);
                        self.library
                            .study_store
                            .cache
                            .remove(&format!("{key}:partial"));
                    }
                }
                self.study_save();
            }
        }
        // AI 学英语：章节 / 金句（同一套「每块回一份合并结果」的收法）
        if self.rt.study_ch_rx.is_some() {
            let mut ended = false;
            let mut got: Vec<(
                String,
                usize,
                Result<Vec<mt_core::study_ai::Chapter>, String>,
            )> = Vec::new();
            if let Some(rx) = self.rt.study_ch_rx.as_ref() {
                loop {
                    match rx.try_recv() {
                        Ok(v) => got.push(v),
                        Err(std::sync::mpsc::TryRecvError::Empty) => break,
                        Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                            ended = true;
                            break;
                        }
                    }
                }
            }
            for (key, done, r) in got {
                if self.ui.study_ai.chapters.key != key {
                    continue;
                }
                dirty = true;
                match r {
                    Ok(list) => {
                        self.ui.study_ai.chapters.data = Some(list);
                        self.ui.study_ai.chapters.done = done;
                        self.ui.study_ai.chapters.error = None;
                    }
                    Err(e) => self.ui.study_ai.chapters.error = Some(e),
                }
            }
            if ended {
                self.rt.study_ch_rx = None;
                self.ui.study_ai.chapters.busy = false;
                dirty = true;
                let ok = self.ui.study_ai.chapters.error.is_none();
                let done = self.ui.study_ai.chapters.done;
                let total = self.ui.study_ai.chapters.total;
                let data = self.ui.study_ai.chapters.data.clone();
                let key = self.ui.study_ai.chapters.key.clone();
                let bad = self.ui.study_ai.chapters.error.clone();
                if ok && total > 0 && done >= total {
                    if let Some(list) = data {
                        if !list.is_empty() {
                            let sig = self.study_sig("chapter-v1");
                            let entry = mt_core::study_store::Entry::signed(
                                serde_json::json!({ "version": 1, "chapters": list }),
                                crate::app::study_ai::now_ms(),
                                &sig,
                            );
                            self.library.study_store.cache.put(key, entry);
                            self.study_save();
                        }
                    }
                } else if let Some(e) = bad {
                    self.ui.toast = Some(format!("章节生成失败：{e}"));
                    self.ui.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(5000));
                }
            }
        }
        if self.rt.study_q_rx.is_some() {
            let mut ended = false;
            let mut got: Vec<(String, usize, Result<Vec<mt_core::study_ai::Quote>, String>)> =
                Vec::new();
            if let Some(rx) = self.rt.study_q_rx.as_ref() {
                loop {
                    match rx.try_recv() {
                        Ok(v) => got.push(v),
                        Err(std::sync::mpsc::TryRecvError::Empty) => break,
                        Err(std::sync::mpsc::TryRecvError::Disconnected) => {
                            ended = true;
                            break;
                        }
                    }
                }
            }
            for (key, done, r) in got {
                if self.ui.study_ai.quotes.key != key {
                    continue;
                }
                dirty = true;
                match r {
                    Ok(list) => {
                        self.ui.study_ai.quotes.data = Some(list);
                        self.ui.study_ai.quotes.done = done;
                        self.ui.study_ai.quotes.error = None;
                    }
                    Err(e) => self.ui.study_ai.quotes.error = Some(e),
                }
            }
            if ended {
                self.rt.study_q_rx = None;
                self.ui.study_ai.quotes.busy = false;
                dirty = true;
                let ok = self.ui.study_ai.quotes.error.is_none();
                let done = self.ui.study_ai.quotes.done;
                let total = self.ui.study_ai.quotes.total;
                let data = self.ui.study_ai.quotes.data.clone();
                let key = self.ui.study_ai.quotes.key.clone();
                let bad = self.ui.study_ai.quotes.error.clone();
                if ok && total > 0 && done >= total {
                    if let Some(list) = data {
                        if !list.is_empty() {
                            let sig = self.study_sig("quote-v1");
                            let entry = mt_core::study_store::Entry::signed(
                                serde_json::json!({ "version": 1, "quotes": list }),
                                crate::app::study_ai::now_ms(),
                                &sig,
                            );
                            self.library.study_store.cache.put(key, entry);
                            self.study_save();
                        }
                    }
                } else if let Some(e) = bad {
                    self.ui.toast = Some(format!("金句生成失败：{e}"));
                    self.ui.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(5000));
                }
            }
        }
        // 真壳 `trPrimeCues` 是按「当前句变化」触发，暂停在阅读页也照翻，不只播放时
        if self.tr_ready() && self.rt.tr_rx.is_none() {
            let now = std::time::Instant::now();
            if now.duration_since(self.rt.tr_last_prime) > std::time::Duration::from_millis(1500) {
                self.rt.tr_last_prime = now;
                self.tr_prime(cx);
            }
        }
        self.library.elapsed = self.library.elapsed.min(duration);
        // 音频图：结果回填 / 开关或单集变化时算一次
        if let Some(rx) = self.rt.graph_rx.as_ref() {
            if let Ok((id, res)) = rx.try_recv() {
                self.rt.graph_rx = None;
                self.rt.graph_busy = false;
                match res {
                    Ok(g) => {
                        if self.current_episode().map(|e| e.id == id).unwrap_or(false) {
                            self.rt.graph = Some(g);
                            self.rt.graph_key = id;
                        }
                    }
                    Err(e) => {
                        self.rt.graph_fail = id.clone();
                        self.ui.toast = Some(format!("音频图分析失败：{e}"));
                        self.ui.toast_hide_at = Some(
                            std::time::Instant::now() + std::time::Duration::from_millis(3200),
                        );
                    }
                }
                dirty = true;
            }
        }
        self.ensure_graph(cx);
        // 跳过静音：超过 1.2s 的静音直接跳到区间末尾（真壳 `skipSilence`）
        if self.library.playing && self.prefs.skip_silence {
            if let Some(end) = self
                .rt
                .graph
                .as_ref()
                .and_then(|g| g.silence_end(self.library.elapsed))
            {
                if end > self.library.elapsed + 0.05 {
                    if std::env::var("MYT_GRAPH_DEBUG").is_ok() {
                        use std::io::Write;
                        if let Ok(mut f) = std::fs::OpenOptions::new()
                            .create(true)
                            .append(true)
                            .open(crate::store::dir().join("graph-debug.log"))
                        {
                            let _ = f.write_all(
                                format!("skip {:.2} -> {:.2}\n", self.library.elapsed, end)
                                    .as_bytes(),
                            );
                        }
                    }
                    self.set_elapsed(end);
                    self.ui.toast = Some("跳过静音".into());
                }
            }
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
        // 整集下载：后台线程回报（成功即标已下载 + toast 大小）
        if self.ep_download_poll() {
            dirty = true;
        }
        // 本集问答：模型回答回来就贴进面板
        if self.ask_poll() {
            dirty = true;
        }
        // 广告区间自动跳过（真壳 adscan：1 秒轮询，命中就静默 seek 到区间末 +0.2）
        if self.ad_auto_tick() {
            dirty = true;
        }
        // 跳过广告章节：章节标题含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章
        if self.library.playing && self.prefs.skip_chapter_ads {
            let chs = self.chapters();
            if chs.len() >= 2 {
                if let Some(i) = chs.iter().rposition(|(t, _)| *t <= self.library.elapsed) {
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
        }
        if let Some(at) = self.rt.sleep_until {
            if std::time::Instant::now() >= at {
                self.rt.sleep_until = None;
                dirty = true;
                self.prefs.sleep_min = 0;
                self.set_playing(false);
                self.ui.toast = Some("睡眠定时到，已暂停".to_string());
            }
        }
        if let Some(err) = self.rt.audio.shared.take_error() {
            self.ui.toast = Some(err);
            dirty = true;
        }
        // 手填 RSS / OPML 导入的 feed 解析结果
        if let Some(rx) = self.rt.feed_rx.as_ref() {
            match rx.try_recv() {
                Ok(Ok(show)) => {
                    self.rt.feed_rx = None;
                    self.rt.feed_waiting = None;
                    let n = show.items.len();
                    let name = show.name.clone();
                    let slug = show.slug();
                    self.library.custom.retain(|c| c.slug() != slug);
                    self.library.custom.insert(0, show);
                    self.library.subscribed.insert(slug);
                    self.sync_custom_episodes();
                    dirty = true;
                    self.save();
                    self.ui.toast = Some(format!("已订阅「{}」· {} 集", name, n));
                    self.ui.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(2600));
                }
                Ok(Err(e)) => {
                    self.rt.feed_rx = None;
                    self.rt.feed_waiting = None;
                    self.ui.toast = Some(e);
                    self.ui.toast_hide_at =
                        Some(std::time::Instant::now() + std::time::Duration::from_millis(3200));
                }
                Err(std::sync::mpsc::TryRecvError::Empty) => {}
                Err(_) => {
                    self.rt.feed_rx = None;
                    self.rt.feed_waiting = None;
                }
            }
        }
        // 在线搜索（Apple Podcasts）
        if let Some(rx) = self.rt.search_rx.as_ref() {
            match rx.try_recv() {
                Ok(Ok(hits)) => {
                    self.rt.search_rx = None;
                    dirty = true;
                    self.ui.searching = false;
                    self.ui.search_err = None;
                    self.ui.search_hits = hits;
                }
                Ok(Err(e)) => {
                    self.rt.search_rx = None;
                    dirty = true;
                    self.ui.searching = false;
                    self.ui.search_hits.clear();
                    self.ui.search_err = Some(e);
                }
                Err(std::sync::mpsc::TryRecvError::Empty) => {}
                Err(_) => {
                    self.rt.search_rx = None;
                    self.ui.searching = false;
                }
            }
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

/// 整集完整结果的落盘形状：扁平 + `version: 4`（与真壳 `merged.version = 4` 同形）。
fn episode_flat(ep: &mt_core::study_ai::Episode) -> serde_json::Value {
    let mut v = serde_json::to_value(ep).unwrap_or_default();
    if let Some(o) = v.as_object_mut() {
        o.insert("version".into(), serde_json::json!(4));
    }
    v
}
