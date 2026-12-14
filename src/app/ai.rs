use crate::app::*;
use crate::audio;
use crate::transcript;
use gpui::Context;
impl AppState {
    /// 文本框改完之后的副作用：代理立刻生效、CSS 立刻重绘、全部落盘。
    pub fn after_field_edit(&mut self, f: crate::form::Field) {
        use crate::form::Field;
        match f {
            Field::Proxy => audio::set_proxy(&self.prefs.proxy),
            _ => {}
        }
        self.save();
    }

    /// 真连一次 AI 接口：GET {base}/models，带 Bearer key，结果回主线程弹 toast。
    pub fn probe_ai(&mut self, cx: &mut Context<Self>) {
        let base = self.prefs.ai_base.trim().trim_end_matches('/').to_string();
        if base.is_empty() {
            self.toast("先填接口地址", cx);
            return;
        }
        let key = self.prefs.ai_key.trim().to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.ai_probe = Some(rx);
        self.toast("正在连接…", cx);
        std::thread::spawn(move || {
            let url = format!("{}/models", base);
            let req = ureq::get(&url).timeout(std::time::Duration::from_secs(12));
            let req = if key.is_empty() {
                req
            } else {
                req.set("Authorization", &format!("Bearer {}", key))
            };
            let msg = match req.call() {
                Ok(resp) => {
                    let body = resp.into_string().unwrap_or_default();
                    let n = serde_json::from_str::<serde_json::Value>(&body)
                        .ok()
                        .and_then(|v| v.get("data").and_then(|d| d.as_array()).map(|a| a.len()))
                        .unwrap_or(0);
                    if n > 0 {
                        format!("连接成功 · {} 个模型", n)
                    } else {
                        "连接成功（返回里没有模型清单）".to_string()
                    }
                }
                Err(ureq::Error::Status(code, resp)) => {
                    let body = resp.into_string().unwrap_or_default();
                    let tail: String = body.chars().take(80).collect();
                    format!("HTTP {} · {}", code, tail)
                }
                Err(e) => format!("连不上：{}", e),
            };
            let _ = tx.send(msg);
        });
    }

    /// 当前翻译配置（真壳 `trConfig()`）。
    pub fn tr_config(&self) -> crate::translate::Config {
        crate::translate::Config {
            engine: self.prefs.tr_engine.clone(),
            target: self.prefs.tr_target.clone(),
            endpoint: self.prefs.tr_endpoint.clone(),
            key: self.prefs.tr_key.clone(),
            region: self.prefs.tr_region.clone(),
            model: self.prefs.tr_model.clone(),
        }
    }

    /// 真壳 `trReady()`：开关开着、且引擎需要的凭据齐了。
    pub fn tr_ready(&self) -> bool {
        if !self.prefs.translate_auto {
            return false;
        }
        match self.prefs.tr_engine.as_str() {
            "mymemory" | "google" => true,
            _ => !self.prefs.tr_key.trim().is_empty(),
        }
    }

    /// 设置页「测试翻译」：真翻一句，结果显示在状态行。
    pub fn probe_translate(&mut self, cx: &mut Context<Self>) {
        let cfg = self.tr_config();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.tr_probe = Some(rx);
        self.rt.tr_status = Some(("正在翻译…".into(), false));
        std::thread::spawn(move || {
            let _ = tx.send(crate::translate::probe(&cfg));
        });
        cx.notify();
    }

    /// 离线整集转写（真壳的「打包 ASR」在 GPUI 壳里的落地）：
    /// 有缓存直接读，没有就下载 / 读本地文件，再交给 faster-whisper。
    /// 打开「跳过静音 / 响度均衡」时，给当前集算一次音频图（有缓存直读）。
    /// 真壳在 WebAudio 里实时采样；这里解码整条音轨算 50ms RMS，两种实验开关共用。
    pub fn ensure_graph(&mut self, cx: &mut Context<Self>) {
        if !(self.prefs.skip_silence || self.prefs.loudness) {
            self.rt.graph = None;
            self.rt.graph_key.clear();
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        if self.rt.graph_key == ep.id && (self.rt.graph.is_some() || self.rt.graph_busy) {
            return;
        }
        if self.rt.graph_fail == ep.id {
            return;
        }
        if let Some(g) = crate::audiograph::load_cached(&ep.id) {
            self.rt.graph = Some(g);
            self.rt.graph_key = ep.id;
            return;
        }
        if self.rt.graph_busy {
            return;
        }
        let src = ep_audio(&ep.audio_url);
        if src.is_empty() {
            self.rt.graph_key = ep.id;
            self.rt.graph = None;
            return;
        }
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.graph_rx = Some(rx);
        self.rt.graph_busy = true;
        self.rt.graph_key = ep.id.clone();
        let id = ep.id.clone();
        let url = src;
        std::thread::spawn(move || {
            let r = (|| -> Result<crate::audiograph::Graph, String> {
                let g = if url.starts_with("http") {
                    crate::audiograph::analyze_url(&url, &id)?
                } else {
                    crate::audiograph::analyze_file(std::path::Path::new(&url))?
                };
                crate::audiograph::store_cached(&id, &g);
                Ok(g)
            })();
            let _ = tx.send((id, r));
        });
        cx.notify();
    }

    /// 响度均衡：按当前秒的音频图 RMS 算增益，叠加用户音量与音量上限。
    pub(crate) fn apply_loudness(&mut self) {
        let base = self.rt.volume;
        let want = if self.prefs.loudness {
            if let Some(g) = self.rt.graph.as_ref() {
                (base * g.gain_at(self.library.elapsed)).clamp(0., 1.)
            } else {
                base
            }
        } else {
            base
        };
        if (want - self.rt.loud_gain).abs() > 0.02 {
            self.rt.loud_gain = want;
            self.rt.audio.set_volume(want);
            if std::env::var("MYT_GRAPH_DEBUG").is_ok() {
                use std::io::Write;
                if let Ok(mut f) = std::fs::OpenOptions::new()
                    .create(true)
                    .append(true)
                    .open(crate::store::dir().join("graph-debug.log"))
                {
                    let _ = f.write_all(
                        format!("gain {:.2} @ {:.1}s\n", want, self.library.elapsed).as_bytes(),
                    );
                }
            }
        }
    }
    pub fn transcribe_current(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在播的单集", cx);
            return;
        };
        if self.rt.asr_busy {
            return;
        }
        if let Some(segs) = crate::asr::load_cached(&ep.id) {
            let n = segs.len();
            self.apply_asr(&ep.id, segs);
            self.rt.asr_status = Some((format!("已转写 {n} 段（缓存）"), false));
            self.toast(&format!("已载入缓存转写 · {n} 段"), cx);
            cx.notify();
            return;
        }
        let eng = crate::asr::engine();
        if !eng.ok {
            let why = eng.why.clone();
            self.rt.asr_status = Some((why.clone(), true));
            self.toast(&why, cx);
            cx.notify();
            return;
        }
        let model = match self.prefs.asr_model.as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            _ => "small.en",
        }
        .to_string();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.asr_rx = Some(rx);
        self.rt.asr_busy = true;
        self.rt.asr_status = Some(("转写中…（整集，CPU 跑，可能要几分钟）".into(), false));
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        std::thread::spawn(move || {
            let r = (|| -> Result<Vec<crate::asr::Seg>, String> {
                let path = if url.starts_with("http") {
                    crate::asr::fetch_audio(&url, &id)?
                } else {
                    std::path::PathBuf::from(&url)
                };
                crate::asr::transcribe(&path, &model, "en", 0.)
            })();
            let _ = tx.send((id, r));
        });
        cx.notify();
    }

    /// 把转写结果装成 `transcript::Doc`（只有整句，没有词级时间；真壳词级 JSON 才带 words）。
    pub(crate) fn apply_asr(&mut self, id: &str, segs: Vec<crate::asr::Seg>) {
        let audio_secs = self
            .library
            .episodes
            .iter()
            .find(|e| e.id == id)
            .map(|e| e.seconds as f64)
            .unwrap_or(0.);
        let cues: Vec<transcript::Cue> = segs
            .iter()
            .map(|s| transcript::Cue {
                t: s.t,
                en: s.text.clone(),
                zh: None,
                words: Vec::new(),
            })
            .collect();
        crate::asr::store_cached(id, &segs);
        let is_current = self.current_episode().map(|e| e.id == id).unwrap_or(false);
        if is_current {
            self.rt.doc = Some(transcript::Doc { cues, audio_secs });
            self.rt.doc_for = id.to_string();
        }
    }

    /// 播放时把「当前句 + 后三句」里缺中文的排进后台翻译（真壳 `trPrimeCues`）。
    pub fn tr_prime(&mut self, cx: &mut Context<Self>) {
        if !self.tr_ready() {
            return;
        }
        let Some(doc) = self.rt.doc.as_ref() else {
            return;
        };
        let t = self.library.elapsed as f64;
        let Some(mut i) = doc.cues.iter().rposition(|c| c.t <= t) else {
            return;
        };
        // 缓存命中要立刻回填（真壳 TR_CACHE 命中直接 cue.zh = v，不发请求）
        let mut filled = 0;
        if let Some(doc) = self.rt.doc.as_mut() {
            let mut j = i;
            while j < doc.cues.len() && j < i + 4 {
                let c = &mut doc.cues[j];
                if c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true) {
                    if let Some(zh) = crate::translate::cached(c.en.trim()) {
                        c.zh = Some(zh);
                        filled += 1;
                    }
                }
                j += 1;
            }
        }
        let Some(doc) = self.rt.doc.as_ref() else {
            return;
        };
        if filled > 0 {
            cx.notify();
        }
        let mut want: Vec<String> = Vec::new();
        while i < doc.cues.len() && want.len() < 4 {
            let c = &doc.cues[i];
            let text = c.en.trim();
            let missing = c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true);
            if !text.is_empty()
                && missing
                && !self.rt.tr_inflight.contains(text)
                && crate::translate::cached(text).is_none()
            {
                want.push(text.to_string());
                self.rt.tr_inflight.insert(text.to_string());
            }
            i += 1;
        }
        if want.is_empty() {
            return;
        }
        let cfg = self.tr_config();
        let (tx, rx) = std::sync::mpsc::channel();
        self.rt.tr_rx = Some(rx);
        std::thread::spawn(move || {
            let mut pairs = Vec::new();
            for text in want {
                if let Ok(out) = crate::translate::translate_batch(&cfg, &[text.clone()]) {
                    if let Some(zh) = out.into_iter().next() {
                        if !zh.trim().is_empty() {
                            crate::translate::put(&text, &zh);
                            pairs.push((text, zh));
                        }
                    }
                }
            }
            let _ = tx.send(pairs);
        });
        cx.notify();
    }
}
