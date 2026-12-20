use crate::app::*;
use crate::transcript;
use gpui::Context;
impl AppState {
    /// 文本框改完之后的副作用：代理立刻生效、CSS 立刻重绘、全部落盘。
    pub fn after_field_edit(&mut self, f: crate::form::Field) {
        use crate::form::Field;
        if f == Field::Proxy {
            self.rt.audio().set_proxy(self.prefs.proxy())
        }
        self.save();
    }

    /// 真壳 `studyTestConnection`：一句 `OK?` 发过去，回来的前 40 字挂在状态行。
    pub fn probe_ai(&mut self, cx: &mut Context<Self>) {
        let cfg = self.llm_config();
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::AiProbe);
        let ok = crate::task::spawn("ai-probe", move || {
            let msg = match crate::ai::test_connection(&cfg) {
                Ok(ok) => ok,
                Err(e) => format!("连接失败：{e}"),
            };
            let _ = tx.send(crate::events::AppEvent::AiProbe(msg));
        });
        if !ok {
            self.done(crate::events::Task::AiProbe);
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 「拉模型列表」：GET {base}/models，结果填进设置面的模型芯片。
    pub fn pull_models(&mut self, cx: &mut Context<Self>) {
        if self.busy(crate::events::Task::AiModels) {
            return;
        }
        let cfg = self.llm_config();
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::AiModels);
        *self.rt.ai_models_status_mut() = Some(("正在拉模型列表…".to_string(), false));
        let ok = crate::task::spawn("ai-models", move || {
            let _ = tx.send(crate::events::AppEvent::AiModels(crate::ai::models(&cfg)));
        });
        if !ok {
            self.done(crate::events::Task::AiModels);
            *self.rt.ai_models_status_mut() =
                Some(("起后台线程失败，请稍后重试".to_string(), true));
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 当前翻译配置（真壳 `trConfig()`）。
    pub fn tr_config(&self) -> crate::translate::Config {
        crate::translate::Config {
            engine: self.prefs.tr_engine().clone(),
            target: self.prefs.tr_target().clone(),
            endpoint: self.prefs.tr_endpoint().clone(),
            key: self.prefs.tr_key().clone(),
            region: self.prefs.tr_region().clone(),
            model: self.prefs.tr_model().clone(),
        }
    }

    /// 真壳 `trReady()`：开关开着、且引擎需要的凭据齐了。
    pub fn tr_ready(&self) -> bool {
        if !self.prefs.translate_auto() || !self.module_on("translate") {
            return false;
        }
        match self.prefs.tr_engine().as_str() {
            "mymemory" | "google" => true,
            _ => !self.prefs.tr_key().trim().is_empty(),
        }
    }

    /// 设置页「测试翻译」：真翻一句，结果显示在状态行。
    pub fn probe_translate(&mut self, cx: &mut Context<Self>) {
        let cfg = self.tr_config();
        let tx = self.rt.bus().sender();
        let cache = self.rt.tr_cache().clone();
        self.claim(crate::events::Task::TrProbe);
        *self.rt.tr_status_mut() = Some(("正在翻译…".into(), false));
        let ok = crate::task::spawn("tr-probe", move || {
            let _ = tx.send(crate::events::AppEvent::TrProbe(crate::translate::probe(
                &cfg, &cache,
            )));
        });
        if !ok {
            self.done(crate::events::Task::TrProbe);
            *self.rt.tr_status_mut() = Some(("起后台线程失败，请稍后重试".into(), true));
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 离线整集转写（真壳的「打包 ASR」在 GPUI 壳里的落地）：
    /// 有缓存直接读，没有就下载 / 读本地文件，再交给 faster-whisper。
    /// 打开「跳过静音 / 响度均衡」时，给当前集算一次音频图（有缓存直读）。
    /// 真壳在 WebAudio 里实时采样；这里解码整条音轨算 50ms RMS，两种实验开关共用。
    pub fn ensure_graph(&mut self, cx: &mut Context<Self>) {
        if !(self.prefs.skip_silence() || self.prefs.loudness()) {
            *self.rt.graph_mut() = None;
            self.rt.graph_key_mut().clear();
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            return;
        };
        if self.rt.graph_key() == &ep.id
            && (self.rt.graph().is_some() || self.busy(crate::events::Task::Graph))
        {
            return;
        }
        if self.rt.graph_fail() == &ep.id {
            return;
        }
        if let Some(g) = crate::audiograph::load_cached(&ep.id) {
            *self.rt.graph_mut() = Some(g);
            *self.rt.graph_key_mut() = ep.id;
            return;
        }
        if self.busy(crate::events::Task::Graph) {
            return;
        }
        let src = ep_audio(&ep.audio_url);
        if src.is_empty() {
            *self.rt.graph_key_mut() = ep.id;
            *self.rt.graph_mut() = None;
            return;
        }
        let tx = self.rt.bus().sender();
        self.claim(crate::events::Task::Graph);
        *self.rt.graph_key_mut() = ep.id.clone();
        let id = ep.id.clone();
        let url = src;
        let ok = crate::task::spawn("audiograph", move || {
            let r = (|| -> crate::error::AppResult<crate::audiograph::Graph> {
                let g = if url.starts_with("http") {
                    crate::audiograph::analyze_url(&url, &id)?
                } else {
                    crate::audiograph::analyze_file(std::path::Path::new(&url))?
                };
                crate::audiograph::store_cached(&id, &g);
                Ok(g)
            })();
            let _ = tx.send(crate::events::AppEvent::Graph { ep: id, res: r });
        });
        if !ok {
            self.done(crate::events::Task::Graph);
            self.rt.graph_key_mut().clear();
        }
        cx.notify();
    }

    /// 响度均衡：按当前秒的音频图 RMS 算增益，叠加用户音量与音量上限。
    pub(crate) fn apply_loudness(&mut self) {
        let base = if self.rt.muted() {
            0.
        } else {
            self.rt.volume().min(self.prefs.vol_cap())
        };
        let want = if self.prefs.loudness() {
            if let Some(g) = self.rt.graph().as_ref() {
                (base * g.gain_at(self.library.elapsed())).clamp(0., 1.)
            } else {
                base
            }
        } else {
            base
        };
        if (want - self.rt.loud_gain()).abs() > 0.02 {
            *self.rt.loud_gain_mut() = want;
            self.rt.audio().set_volume(want);
            if crate::probe::on("MYT_GRAPH_DEBUG") {
                use std::io::Write;
                if let Ok(mut f) = std::fs::OpenOptions::new()
                    .create(true)
                    .append(true)
                    .open(crate::store::dir().join("graph-debug.log"))
                {
                    let _ = f.write_all(
                        format!("gain {:.2} @ {:.1}s\n", want, self.library.elapsed()).as_bytes(),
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
        if self.busy(crate::events::Task::Asr) {
            self.toast("已有转写任务在跑，请稍候", cx);
            return;
        }
        if let Some(segs) = crate::asr::load_cached(&ep.id) {
            let n = segs.len();
            self.apply_asr(&ep.id, segs);
            *self.rt.asr_status_mut() = Some((format!("已转写 {n} 段（缓存）"), false));
            self.toast(format!("已载入缓存转写 · {n} 段"), cx);
            cx.notify();
            return;
        }
        let eng = self.rt.asr_engine();
        if !eng.ok {
            let why = eng.why.clone();
            *self.rt.asr_status_mut() = Some((why.clone(), true));
            self.toast(&why, cx);
            cx.notify();
            return;
        }
        let model = self.dl_asr_model();
        let tx = self.rt.bus().sender();
        let cancel = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
        self.claim(crate::events::Task::Asr);
        // 和「下载管理 → 整集转写」共用同一套在飞状态：进度、取消、「正在转写」行都能对上
        *self.rt.dl_asr_mut() = Some(ep.id.clone());
        *self.rt.dl_asr_batch_mut() = None;
        *self.rt.dl_asr_cancel_mut() = Some(cancel.clone());
        *self.rt.dl_asr_prog_mut() = Some((ep.id.clone(), None));
        self.rt.dl_asr_err_mut().remove(&ep.id);
        *self.rt.asr_status_mut() = Some(("转写中…（整集，CPU 跑，可能要几分钟）".into(), false));
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        let dur_hint = ep.seconds as f64;
        let ok = crate::task::spawn("asr-run", move || {
            let r = (|| -> crate::error::AppResult<Vec<crate::asr::Seg>> {
                // 本机已下载过音频就优先用本地文件：断网也能转写，不重复拉一遍
                let path = match crate::probe::var("MYT_SKIP_AUDIO") {
                    Some(p) => std::path::PathBuf::from(p),
                    None => match crate::app::soundbite::find_local_media(&id) {
                        Some(p) => p,
                        None if url.starts_with("http") => crate::asr::fetch_audio(&url, &id)?,
                        None => std::path::PathBuf::from(&url),
                    },
                };
                let tx_cb = tx.clone();
                let id_cb = id.clone();
                crate::asr::transcribe_ctl(
                    crate::asr::Ctl {
                        e: &eng,
                        audio: &path,
                        model: &model,
                        lang: "en",
                        max_secs: 0.,
                        cancel: Some(cancel.as_ref()),
                        dur_hint,
                    },
                    |pct| {
                        let _ = tx_cb.send(crate::events::AppEvent::DlAsrProg {
                            id: id_cb.clone(),
                            pct,
                        });
                    },
                )
            })();
            let _ = tx.send(crate::events::AppEvent::Asr { ep: id, res: r });
        });
        if !ok {
            self.done(crate::events::Task::Asr);
            *self.rt.dl_asr_mut() = None;
            *self.rt.dl_asr_batch_mut() = None;
            *self.rt.dl_asr_cancel_mut() = None;
            *self.rt.dl_asr_prog_mut() = None;
            *self.rt.asr_status_mut() = Some(("起后台线程失败，请稍后重试".into(), true));
            self.toast("起后台线程失败，请重试", cx);
        }
        cx.notify();
    }

    /// 官方公开文字稿优先：已有缓存且没有本机 ASR 派生标记时，迟到/并行的 ASR 结果不能覆盖。
    /// 本机 ASR 自己写成缓存时一定同时写 `asr/<id>.json`，官方稿到达时会清掉这个标记。
    fn asr_would_clobber_official(has_doc: bool, has_asr_cache: bool) -> bool {
        has_doc && !has_asr_cache
    }

    /// 把转写结果装成 `transcript::Doc`（只有整句，没有词级时间；真壳词级 JSON 才带 words）。
    /// 返回 false 表示没有落盘（空结果，或已有公开文字稿、拒绝覆盖）。
    pub(crate) fn apply_asr(&mut self, id: &str, segs: Vec<crate::asr::Seg>) -> bool {
        if segs.is_empty() {
            return false;
        }
        let has_doc = crate::transcript::has_valid_cache(id);
        let has_asr = crate::asr::cached_path(id).exists();
        if Self::asr_would_clobber_official(has_doc, has_asr) {
            crate::log_info!("asr", "{id} 已有公开文字稿，忽略本机转写结果");
            return false;
        }
        let audio_secs = self
            .library
            .episodes()
            .iter()
            .find(|e| e.id == id)
            .map(|e| e.seconds as f64)
            .unwrap_or(0.);
        let cues: Vec<transcript::Cue> = segs
            .iter()
            .enumerate()
            .map(|(i, s)| {
                let end = segs
                    .get(i + 1)
                    .map(|n| n.t)
                    .filter(|n| *n > s.t)
                    .map(|n| transcript::estimate_line_end(&s.text, s.t, Some(n)))
                    .unwrap_or_else(|| transcript::estimate_line_end(&s.text, s.t, None));
                transcript::Cue {
                    t: s.t,
                    end,
                    en: s.text.clone(),
                    zh: None,
                    words: transcript::build_timed_words(&s.text, s.t, end),
                    speaker: None,
                }
            })
            .collect();
        crate::asr::store_cached(id, &segs);
        let doc = transcript::Doc {
            cues,
            audio_secs,
            ..Default::default()
        };
        crate::transcript::store_doc(id, &doc);
        self.invalidate_search_doc(id);
        let is_current = self.current_episode().map(|e| e.id == id).unwrap_or(false);
        if is_current {
            *self.rt.doc_mut() = Some(doc);
            *self.rt.doc_for_mut() = id.to_string();
        }
        true
    }

    /// 播放时把「当前句 + 后三句」里缺中文的排进后台翻译（真壳 `trPrimeCues`）。
    pub fn tr_prime(&mut self, cx: &mut Context<Self>) {
        if !self.tr_ready() {
            return;
        }
        let Some(doc) = self.rt.doc().as_ref() else {
            return;
        };
        let t = self.library.elapsed() as f64;
        let Some(mut i) = doc.cues.iter().rposition(|c| c.t <= t) else {
            return;
        };
        // 缓存命中要立刻回填（真壳 TR_CACHE 命中直接 cue.zh = v，不发请求）
        let mut filled = 0;
        let tr_cache = self.rt.tr_cache().clone();
        if let Some(doc) = self.rt.doc_mut().as_mut() {
            let mut j = i;
            while j < doc.cues.len() && j < i + 4 {
                let c = &mut doc.cues[j];
                if c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true)
                    && let Some(zh) = tr_cache.cached(c.en.trim())
                {
                    c.zh = Some(zh);
                    filled += 1;
                }
                j += 1;
            }
        }
        let Some(doc) = self.rt.doc().as_ref() else {
            return;
        };
        if filled > 0 {
            cx.notify();
        }
        let mut want: Vec<String> = Vec::new();
        let now = std::time::Instant::now();
        while i < doc.cues.len() && want.len() < 4 {
            let c = &doc.cues[i];
            let text = c.en.trim();
            let missing = c.zh.as_deref().map(|z| z.trim().is_empty()).unwrap_or(true);
            let backing_off = self
                .rt
                .tr_failed()
                .get(text)
                .is_some_and(|(_, until)| now < *until);
            if !text.is_empty()
                && missing
                && !self.rt.tr_inflight().contains(text)
                && !backing_off
                && self.rt.tr_cache().cached(text).is_none()
            {
                want.push(text.to_string());
            }
            i += 1;
        }
        if want.is_empty() {
            return;
        }
        // 先只读地收集（doc 还借着 self.rt），再统一标记在飞
        self.rt.tr_inflight_mut().extend(want.iter().cloned());
        let cfg = self.tr_config();
        let tx = self.rt.bus().sender();
        let cache = self.rt.tr_cache().clone();
        self.claim(crate::events::Task::TrPrime);
        let want_bg = want.clone();
        let ok = crate::task::spawn("tr-prime", move || {
            let attempted = want_bg.clone();
            let mut pairs = Vec::new();
            for text in want_bg {
                if let Ok(out) =
                    crate::translate::translate_batch(&cfg, std::slice::from_ref(&text), &cache)
                    && let Some(zh) = out.into_iter().next()
                    && !zh.trim().is_empty()
                {
                    cache.put(&text, &zh);
                    pairs.push((text, zh));
                }
            }
            let _ = tx.send(crate::events::AppEvent::TrPrime { attempted, pairs });
        });
        if !ok {
            self.done(crate::events::Task::TrPrime);
            for text in &want {
                self.rt.tr_inflight_mut().remove(text);
            }
        }
        cx.notify();
    }
}

#[cfg(test)]
mod tests {
    use super::AppState;

    #[test]
    fn official_transcript_beats_local_asr() {
        assert!(AppState::asr_would_clobber_official(true, false));
    }

    #[test]
    fn asr_cache_can_refresh_its_own_doc() {
        assert!(!AppState::asr_would_clobber_official(true, true));
    }

    #[test]
    fn missing_doc_is_filled_by_asr() {
        assert!(!AppState::asr_would_clobber_official(false, false));
    }
}
