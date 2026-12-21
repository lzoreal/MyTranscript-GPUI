//! 整集下载（真壳 downloads 插件）：把 `audio_url` 落到本机 `media/`。
//!
//! 落盘位置与 `soundbite` 共用：`<state>/media/<safe id>.<ext>`。
//! 下载在后台线程里跑，逐块回传进度；`tick` 收进度刷 UI，收终态标 `downloaded` + toast。
//! `media/` 是唯一事实来源：`library.dl_files` 是它的扫描缓存（下载完成、删除、点刷新时重扫），
//! 「下载管理」页与离线播放都读这里，不再依赖 `downloaded` 标记自说自话。

use crate::app::soundbite::{MEDIA_EXTS, bytes_label, media_dir};
use crate::app::*;
use crate::data::{DlFile, Episode};
use crate::state::ui::ConfirmAction;
use mt_core::hash::{SafeStem, safe_id};
use std::io::{Read, Write};
use std::path::PathBuf;
use std::sync::atomic::Ordering;

/// 后台线程 → UI 的消息（定义在 `crate::events`，与其它后台结果共用一条通道）。
pub use crate::events::DlMsg;

/// 从 URL 猜扩展名：走统一白名单，其余回退 mp3。
fn ext_of(url: &str) -> &'static str {
    crate::net::audio_ext(url)
}

/// 音频落盘之后该走哪条路（纯决策，方便单测覆盖无稿单集的全部分支）。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum PostDownload {
    /// 已有可用文字稿（缓存/官方稿），直接 READY
    Ready,
    /// 字幕模块关闭：只保留音频
    AudioOnly,
    /// feed 有文字稿地址：自动补拉
    FetchOfficial,
    /// 没有公开稿，但本机 ASR 可用：弹询问
    AskTranscribe,
    /// 没有公开稿且本机 ASR 不可用：停在仅音频并说明原因
    AudioOnlyUnavailable,
}

pub(crate) fn decide_post_download(
    has_doc: bool,
    module_on: bool,
    has_url: bool,
    engine_ok: bool,
) -> PostDownload {
    if has_doc {
        PostDownload::Ready
    } else if !module_on {
        PostDownload::AudioOnly
    } else if has_url {
        PostDownload::FetchOfficial
    } else if engine_ok {
        PostDownload::AskTranscribe
    } else {
        PostDownload::AudioOnlyUnavailable
    }
}

/// 官方稿补拉失败后的去向：按是否有稿 & 是否有本机音频决定。
#[derive(Debug, PartialEq, Eq)]
pub(crate) enum FetchFailedAction {
    Ready,
    OfferTranscribe,
    DocFailed,
}

pub(crate) fn decide_fetch_failed(has_doc: bool, has_media: bool) -> FetchFailedAction {
    if has_doc {
        FetchFailedAction::Ready
    } else if has_media {
        FetchFailedAction::OfferTranscribe
    } else {
        FetchFailedAction::DocFailed
    }
}

/// 文字稿缓存的大小：真壳行里会写「文字稿 N KB」，没有就只写「仅音频」。
fn transcript_size(id: &str) -> Option<u64> {
    if !crate::transcript::has_valid_cache(id) {
        return None;
    }
    let p = crate::transcript::existing_cache_path(id);
    std::fs::metadata(p).ok().map(|m| m.len())
}

/// 在后台线程扫描 `media/`（真壳 `refreshOffline()` 的事实来源）。
/// 目录扫描 + 文字稿缓存校验都可能读盘，因此只在后台跑，结果经 [`crate::events::AppEvent::MediaScan`] 回填。
fn scan_media(known: &[String]) -> Vec<DlFile> {
    let dir = media_dir();
    let mut out: Vec<DlFile> = Vec::new();
    if let Ok(rd) = std::fs::read_dir(&dir) {
        for e in rd.flatten() {
            let path = e.path();
            if !path.is_file() {
                continue;
            }
            let ext = path
                .extension()
                .and_then(|x| x.to_str())
                .unwrap_or("")
                .to_lowercase();
            if !MEDIA_EXTS.contains(&ext.as_str()) {
                continue;
            }
            let stem = path
                .file_stem()
                .and_then(|x| x.to_str())
                .unwrap_or("")
                .to_string();
            // 文件名是 safe_id 后的结果（`:`/`#` 等被换成 `_`）；反查真实单集 id，
            // 否则下载页永远认不出这一集属于哪个节目、点播放也找不到对应音频。
            let id = known
                .iter()
                .find(|x| SafeStem::new(x).matches(&stem))
                .cloned()
                .unwrap_or(stem);
            let Ok(meta) = e.metadata() else { continue };
            let tr = transcript_size(&id);
            out.push(DlFile {
                id,
                path,
                bytes: meta.len(),
                has_tr: tr.is_some(),
                tr_bytes: tr.unwrap_or(0),
            });
        }
    }
    out.sort_by(|a, b| a.id.cmp(&b.id));
    crate::log_debug!("download", "media 重扫：{} 个文件", out.len());
    out
}

impl AppState {
    /// 异步重扫 `media/`，把结果灌进 `library.dl_files`（真壳 `refreshOffline()`）。
    /// 每次发起递增世代号，分发处只接受最新一次回包，避免旧扫描覆盖新结果。
    /// 返回扫描线程是否成功启动；调用方需要据此决定是否走兜底路径。
    pub fn refresh_media(&mut self) -> bool {
        let known: Vec<String> = self
            .library
            .episodes()
            .iter()
            .map(|e| e.id.clone())
            .chain(self.library.queue().iter().map(|e| e.id.clone()))
            .collect();
        let tx = self.rt.bus().sender();
        let prev = *self.rt.media_scan_gen();
        let seq = prev.wrapping_add(1);
        *self.rt.media_scan_gen_mut() = seq;
        if !crate::task::spawn("media-scan", move || {
            let files = scan_media(&known);
            let _ = tx.send(crate::events::AppEvent::MediaScan { seq, files });
        }) {
            *self.rt.media_scan_gen_mut() = prev;
            crate::log_warn!("download", "media 重扫线程启动失败，保留上一次列表");
            return false;
        }
        true
    }

    /// 「⤓ 整集下载」：只声明一个在飞任务，避免重复写同一个文件。
    pub fn ep_download(&mut self, ep_id: &str, cx: &mut Context<Self>) {
        // 按 id 找这一集：目录/自定义合成表优先，其次队列（原实现只查队列，找不到就
        // 退回当前集，会把队列外的另一集下成正在播的那一集）
        let Some(ep) = self
            .library
            .episodes()
            .iter()
            .find(|e| e.id == ep_id)
            .cloned()
            .or_else(|| self.library.queue().iter().find(|e| e.id == ep_id).cloned())
        else {
            self.toast("找不到这一集", cx);
            return;
        };
        if ep.audio_url.is_empty() {
            self.toast("这一集没有音频地址，没法下载。", cx);
            return;
        }
        if let Err(e) = crate::net::validate_url(&ep.audio_url) {
            self.toast(e, cx);
            return;
        }
        if self.busy(crate::events::Task::Download) {
            self.toast("已经在下载另一集，等它下完。", cx);
            return;
        }
        let out = media_dir().join(format!("{}.{}", safe_id(&ep.id), ext_of(&ep.audio_url)));
        let tx = self.rt.bus().sender();
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        // 先写 `.part`，整段收完再改名：半截文件不会被当成「已下载」列出来
        let part = out.with_file_name(format!(
            "{}.part",
            out.file_name().and_then(|x| x.to_str()).unwrap_or("dl")
        ));
        let to = out.clone();
        let tmp = part.clone();
        let ok = crate::task::spawn("download", move || {
            let res = (|| -> crate::error::AppResult<u64> {
                let resp = ureq::AgentBuilder::new()
                    .timeout(std::time::Duration::from_secs(120))
                    .build()
                    .get(&url)
                    .call()
                    .map_err(|e| e.to_string())?;
                let max = crate::net::MAX_DOWNLOAD_BYTES;
                let total = crate::net::checked_content_length(&resp, max, "音频")?;
                let mut rdr = resp.into_reader();
                let mut f = std::fs::File::create(&tmp).map_err(|e| e.to_string())?;
                let mut buf = vec![0u8; 65536];
                let mut got = 0u64;
                let mut mark = 0u64;
                loop {
                    let n = rdr.read(&mut buf).map_err(|e| e.to_string())?;
                    if n == 0 {
                        break;
                    }
                    if got + n as u64 > max {
                        drop(f);
                        let _ = std::fs::remove_file(&tmp);
                        return Err(crate::net::too_large_error("音频", max).into());
                    }
                    f.write_all(&buf[..n]).map_err(|e| e.to_string())?;
                    got += n as u64;
                    // 每 256 KB 回传一次进度，够 60fps 刷新又不至于塞满通道
                    if got - mark >= 262_144 {
                        mark = got;
                        let _ = tx.send(crate::events::AppEvent::Download {
                            id: id.clone(),
                            msg: DlMsg::Progress(got, total),
                        });
                    }
                }
                if got == 0 {
                    let _ = std::fs::remove_file(&tmp);
                    return Err("服务器返回空文件".into());
                }
                std::fs::rename(&tmp, &to).map_err(|e| e.to_string())?;
                Ok(got)
            })();
            let msg = match res {
                Ok(n) => DlMsg::Done(n),
                Err(e) => DlMsg::Err(e.to_string()),
            };
            let _ = tx.send(crate::events::AppEvent::Download { id, msg });
        });
        if !ok {
            self.toast("起后台下载线程失败，请重试", cx);
            cx.notify();
            return;
        }
        self.claim(crate::events::Task::Download);
        *self.rt.dl_progress_mut() = Some((ep.id.clone(), 0, 0));
        *self.rt.dl_err_mut() = None;
        crate::log_info!("download", "开始下载 {}", ep.title);
        self.toast("开始下载整集…", cx);
    }

    /// 删除本机下载时的派生数据规则：
    /// - 音频文件、`downloaded` 标记、在飞/错误状态一律清掉；
    /// - 由本机 ASR 派生的文字稿（有 `asr/<id>.json` 标记）连同 `transcripts/<id>.json` 一起清掉；
    /// - 公开文字稿缓存保留（属于阅读库缓存，重下后可直接 READY，不用再跑 ASR）。
    pub(crate) fn purge_download_artifacts(&mut self, id: &str) {
        if let Some(f) = self.library.dl_files().iter().find(|f| f.id == id).cloned() {
            let _ = std::fs::remove_file(&f.path);
        }
        self.library.dl_files_mut().retain(|f| f.id != id);
        if let Some(p) = crate::app::soundbite::find_local_media(id) {
            let _ = std::fs::remove_file(p);
        }
        // 新名与旧名可能同时存在：删除时两套都清掉。
        let names = SafeStem::new(id);
        for base in names.candidates() {
            for ext in MEDIA_EXTS {
                let _ = std::fs::remove_file(media_dir().join(format!("{base}.{ext}")));
            }
        }
        self.library.downloaded_mut().remove(id);
        self.rt.dl_tr_wait_mut().remove(id);
        self.rt.dl_asr_err_mut().remove(id);
        if self.rt.dl_asr_prog().as_ref().is_some_and(|(x, _)| x == id) {
            *self.rt.dl_asr_prog_mut() = None;
        }
        // 正在单独转写这一集：删除即请求取消，避免结果回来后又把派生稿写回磁盘。
        if self.rt.dl_asr().as_deref() == Some(id)
            && self.rt.dl_asr_batch().is_none()
            && let Some(flag) = self.rt.dl_asr_cancel()
        {
            flag.store(true, Ordering::Relaxed);
        }
        if crate::asr::cache_exists(id) {
            crate::asr::clear_cached(id);
            crate::transcript::clear_cached(id);
            self.invalidate_search_doc(id);
            if self.rt.doc_for() == id {
                *self.rt.doc_mut() = None;
                *self.rt.doc_base_mut() = None;
            }
            crate::log_info!("download", "{id} 删除：同步清理本机转写派生文字稿");
        }
    }

    /// 删除本机文件（真壳 `data-del-offline`）：按 [`Self::purge_download_artifacts`] 规则清理。
    pub fn dl_remove(&mut self, id: &str, cx: &mut Context<Self>) {
        self.purge_download_artifacts(id);
        self.refresh_media();
        crate::log_info!("download", "删除本机文件 {id}");
        self.save();
        self.toast("已从本机删除", cx);
    }

    /// 下载进度 / 结果（由 `app::dispatch` 在收到 `AppEvent::Download` 时调用）。
    pub fn download_msg(&mut self, id: String, msg: DlMsg, cx: &mut Context<Self>) -> bool {
        if let DlMsg::Progress(got, total) = msg {
            *self.rt.dl_progress_mut() = Some((id, got, total));
            return true;
        }
        self.done(crate::events::Task::Download);
        *self.rt.dl_progress_mut() = None;
        match msg {
            DlMsg::Done(n) => {
                self.library.downloaded_mut().insert(id.clone());
                self.save();
                crate::log_info!("download", "完成 {id} · {n} B");
                self.after_audio_done(&id, n, cx);
            }
            DlMsg::Err(e) => {
                crate::log_warn!("download", "失败 {id}：{e}");
                *self.rt.dl_err_mut() = Some((id, e.clone()));
                self.toast_ms(format!("下载失败：{e}"), 4200, cx);
            }
            DlMsg::Progress(..) => {}
        }
        // 自动下载队列接着下一集；离线容量 / 队列外清理也在完成时落一次
        self.cleanup_offline();
        self.pump_auto_download(cx);
        true
    }

    /// 音频下载完成后的离线流水线编排：
    /// 有稿直通 → 有公开稿地址自动补拉 → 无稿且本机 ASR 可用则询问转写 → 否则停在仅音频。
    /// 文字稿缓存校验在后台线程做完再回传（UI 线程不读盘/解析）。
    pub(crate) fn after_audio_done(&mut self, id: &str, n: u64, cx: &mut Context<Self>) {
        let id_owned = id.to_string();
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("post-download", move || {
            let has_doc = crate::transcript::has_valid_cache(&id_owned);
            let _ = tx.send(crate::events::AppEvent::PostDownload {
                id: id_owned,
                n,
                has_doc,
                fetch_failed: false,
            });
        });
        if !ok {
            self.toast_ms(
                format!(
                    "已下载到本机 · {}（未能检查文字稿，可到下载管理补拉或转写）",
                    bytes_label(n)
                ),
                4200,
                cx,
            );
        }
    }

    /// 后台已确认这集有没有可用文字稿，据此继续下载完成后的分流。
    pub(crate) fn after_audio_done_checked(
        &mut self,
        id: &str,
        n: u64,
        has_doc: bool,
        fetch_failed: bool,
        cx: &mut Context<Self>,
    ) {
        if fetch_failed {
            let has_media = !has_doc
                && (self.library.downloaded().contains(id)
                    || crate::app::soundbite::find_local_media(id).is_some());
            match decide_fetch_failed(has_doc, has_media) {
                FetchFailedAction::Ready => {
                    self.toast_ms("已下载音频与文字稿，断网也能跟读", 3600, cx)
                }
                FetchFailedAction::OfferTranscribe => {
                    self.offer_transcribe_after_download(id, true, cx)
                }
                FetchFailedAction::DocFailed => self.toast_ms("文字稿下载失败", 3600, cx),
            }
            return;
        }
        let module_on = self.module_on("transcript");
        let ep = self.find_episode(id);
        let has_url = ep
            .as_ref()
            .map(|e| !e.transcript_url.is_empty())
            .unwrap_or(false);
        let engine = if module_on && !has_doc && !has_url {
            Some(self.rt.asr_engine())
        } else {
            None
        };
        let engine_ok = engine.as_ref().map(|e| e.ok).unwrap_or(false);
        match decide_post_download(has_doc, module_on, has_url, engine_ok) {
            PostDownload::Ready => {
                self.toast_ms("已下载音频与文字稿，断网也能跟读", 3600, cx);
            }
            PostDownload::AudioOnly => {
                self.toast_ms(
                    format!("已下载到本机 · {}（仅音频）", bytes_label(n)),
                    3200,
                    cx,
                );
            }
            PostDownload::FetchOfficial => {
                if self.rt.dl_tr_wait().contains_key(id) {
                    self.toast_ms("音频已下载，正在补拉文字稿…", 3200, cx);
                    return;
                }
                let Some(ep) = ep else {
                    self.toast_ms(format!("已下载到本机 · {}", bytes_label(n)), 3200, cx);
                    return;
                };
                self.rt.dl_tr_wait_mut().insert(id.to_string(), true);
                match crate::transcript::fetch(&ep, self.rt.bus().sender()) {
                    crate::transcript::FetchStart::Started => {
                        crate::log_info!("download", "{id} 音频完成，自动补拉公开文字稿");
                        self.toast_ms("音频已下载，正在补拉文字稿…", 3200, cx);
                    }
                    crate::transcript::FetchStart::NoUrl => {
                        self.rt.dl_tr_wait_mut().remove(id);
                        self.toast_ms(
                            format!("已下载到本机 · {}（仅音频）", bytes_label(n)),
                            3200,
                            cx,
                        );
                    }
                    crate::transcript::FetchStart::SpawnFailed => {
                        self.rt.dl_tr_wait_mut().remove(id);
                        self.toast_ms("起后台补拉文字稿线程失败，请稍后重试", 3200, cx);
                    }
                }
            }
            PostDownload::AskTranscribe => {
                self.offer_transcribe_after_download(id, false, cx);
            }
            PostDownload::AudioOnlyUnavailable => {
                let why = engine
                    .map(|e| e.why.clone())
                    .unwrap_or_else(|| "本机未检测到可用的转写引擎".into());
                self.toast_ms(
                    format!("已下载到本机（仅音频）· 本机转写不可用：{why}"),
                    4600,
                    cx,
                );
            }
        }
    }

    /// 下载完成后询问是否本机转写（或公开稿拉取失败后追问）。
    pub(crate) fn offer_transcribe_after_download(
        &mut self,
        id: &str,
        fetch_failed: bool,
        cx: &mut Context<Self>,
    ) {
        // 调用方已经确认没有可用文字稿（下载后分流 / 官方稿补拉失败），这里不再同步读盘。
        if !self.module_on("transcript") {
            self.toast_ms("已下载到本机（仅音频）", 3200, cx);
            return;
        }
        if self.busy(crate::events::Task::Asr) {
            self.toast_ms(
                "音频已下载；本机正在转写别的单集，可稍后在下载管理里补转写",
                3800,
                cx,
            );
            return;
        }
        let eng = self.rt.asr_engine();
        if !eng.ok {
            let why = eng.why.clone();
            self.toast_ms(
                format!("已下载到本机（仅音频）· 本机转写不可用：{why}"),
                4600,
                cx,
            );
            return;
        }
        self.request_confirm(
            ConfirmAction::TranscribeAfterDownload {
                id: id.to_string(),
                fetch_failed,
            },
            cx,
        );
    }

    fn find_episode(&self, id: &str) -> Option<Episode> {
        self.library
            .episodes()
            .iter()
            .find(|e| e.id == id)
            .cloned()
            .or_else(|| self.library.queue().iter().find(|e| e.id == id).cloned())
    }

    fn episode_seconds(&self, id: &str) -> f64 {
        self.find_episode(id)
            .map(|e| e.seconds as f64)
            .unwrap_or(0.)
    }

    pub(super) fn dl_episode_title(&self, id: &str) -> String {
        self.find_episode(id)
            .map(|e| e.title)
            .or_else(|| {
                self.library
                    .dl_files()
                    .iter()
                    .find(|f| f.id == id)
                    .map(|_| format!("单集 {}", id.chars().take(12).collect::<String>()))
            })
            .unwrap_or_else(|| format!("单集 {}", id.chars().take(12).collect::<String>()))
    }

    pub(super) fn dl_asr_model(&self) -> String {
        match self.prefs.asr_model().as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            _ => "small.en",
        }
        .to_string()
    }

    pub(super) fn dl_asr_model_label(&self) -> String {
        format!("Whisper {}", self.dl_asr_model())
    }

    /// 下载管理页单行「✎ 转写」：对已落盘的音频跑本机 ASR，完成后写文字稿并刷新行状态。
    pub fn transcribe_downloaded(&mut self, id: &str, cx: &mut Context<Self>) {
        if !self.module_on("transcript") {
            self.toast("字幕/转写模块已关闭", cx);
            return;
        }
        let Some(f) = self.library.dl_files().iter().find(|f| f.id == id).cloned() else {
            self.toast("找不到本机音频文件", cx);
            return;
        };
        if f.has_tr {
            self.toast("这一集已有文字稿", cx);
            return;
        }
        if self.busy(crate::events::Task::Asr) {
            self.toast("已有转写任务在跑，请稍候", cx);
            return;
        }
        if let Some(segs) = crate::asr::load_cached(id) {
            let n = segs.len();
            if !self.apply_asr(id, segs) {
                self.refresh_media();
                self.toast("已有公开文字稿，未覆盖本机转写", cx);
                cx.notify();
                return;
            }
            self.rt.dl_asr_err_mut().remove(id);
            self.refresh_media();
            *self.rt.asr_status_mut() = Some((format!("已转写 {n} 段（缓存）"), false));
            self.save();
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
        *self.rt.dl_asr_mut() = Some(id.to_string());
        *self.rt.dl_asr_batch_mut() = None;
        *self.rt.dl_asr_cancel_mut() = Some(cancel.clone());
        *self.rt.dl_asr_prog_mut() = Some((id.to_string(), None));
        self.rt.dl_asr_err_mut().remove(id);
        *self.rt.asr_status_mut() = Some(("转写中…（整集，CPU 跑，可能要几分钟）".into(), false));
        let id_s = id.to_string();
        let path = f.path.clone();
        let dur_hint = self.episode_seconds(id);
        let ok = crate::task::spawn("dl-asr", move || {
            let tx_cb = tx.clone();
            let id_cb = id_s.clone();
            let res = crate::asr::transcribe_ctl(
                crate::asr::Ctl {
                    e: &eng,
                    audio: &path,
                    model: &model,
                    lang: "auto",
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
            );
            let _ = tx.send(crate::events::AppEvent::DlAsr {
                id: id_s,
                next: None,
                done: 1,
                total: 1,
                res,
                finished: true,
            });
        });
        if !ok {
            self.done(crate::events::Task::Asr);
            *self.rt.dl_asr_mut() = None;
            *self.rt.dl_asr_batch_mut() = None;
            *self.rt.dl_asr_cancel_mut() = None;
            *self.rt.dl_asr_prog_mut() = None;
            *self.rt.asr_status_mut() = Some(("起后台线程失败，请稍后重试".into(), true));
            self.toast("起后台转写线程失败，请重试", cx);
            cx.notify();
            return;
        }
        self.toast("开始转写整集…", cx);
        cx.notify();
    }

    /// 下载管理页正在进行的转写（单个或批量）停止：置取消位，后台线程会 kill 子进程并回取消事件。
    pub fn cancel_download_asr(&mut self, cx: &mut Context<Self>) {
        let Some(flag) = self.rt.dl_asr_cancel().clone() else {
            self.toast("当前没有在跑的转写任务", cx);
            return;
        };
        if flag.swap(true, Ordering::Relaxed) {
            return;
        }
        *self.rt.asr_status_mut() = Some(("正在停止转写…".into(), false));
        self.toast("正在停止转写…", cx);
        cx.notify();
    }

    /// 下载管理页批量条「⚡ 批量转写缺稿 N 集」：按行顺序逐集转写（同一时间只跑一条）。
    pub fn transcribe_missing_downloads(&mut self, cx: &mut Context<Self>) {
        if !self.module_on("transcript") {
            self.toast("字幕/转写模块已关闭", cx);
            return;
        }
        if self.busy(crate::events::Task::Asr) {
            self.toast("已有转写任务在跑，请稍候", cx);
            return;
        }
        let eng = self.rt.asr_engine();
        if !eng.ok {
            let why = eng.why.clone();
            self.toast(&why, cx);
            cx.notify();
            return;
        }
        let todo: Vec<(String, PathBuf)> = self
            .library
            .dl_files()
            .iter()
            .filter(|f| !f.has_tr && f.path.exists())
            .map(|f| (f.id.clone(), f.path.clone()))
            .collect();
        if todo.is_empty() {
            self.toast("所有本机单集都已有文字稿", cx);
            return;
        }
        let mut cached_n = 0usize;
        let mut pending = Vec::new();
        for (id, path) in todo {
            if let Some(segs) = crate::asr::load_cached(&id) {
                if self.apply_asr(&id, segs) {
                    self.rt.dl_asr_err_mut().remove(&id);
                    cached_n += 1;
                }
            } else {
                pending.push((id, path));
            }
        }
        if cached_n > 0 {
            self.refresh_media();
            self.save();
        }
        if pending.is_empty() {
            self.toast(format!("已载入缓存文字稿 · {cached_n} 集"), cx);
            cx.notify();
            return;
        }
        let total = pending.len();
        let ids: Vec<String> = pending.iter().map(|(id, _)| id.clone()).collect();
        let first = ids[0].clone();
        let durations: Vec<f64> = ids.iter().map(|id| self.episode_seconds(id)).collect();
        let model = self.dl_asr_model();
        let tx = self.rt.bus().sender();
        let cancel = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false));
        self.claim(crate::events::Task::Asr);
        *self.rt.dl_asr_mut() = Some(first.clone());
        *self.rt.dl_asr_batch_mut() = Some((0, total as u64));
        *self.rt.dl_asr_cancel_mut() = Some(cancel.clone());
        *self.rt.dl_asr_prog_mut() = Some((first, None));
        for id in &ids {
            self.rt.dl_asr_err_mut().remove(id);
        }
        *self.rt.asr_status_mut() = Some((
            format!("批量转写中… 0/{total}（CPU 跑，可能要几分钟）"),
            false,
        ));
        let ok = crate::task::spawn("dl-asr-batch", move || {
            for (i, (id, path)) in pending.into_iter().enumerate() {
                if cancel.load(Ordering::Relaxed) {
                    let _ = tx.send(crate::events::AppEvent::DlAsr {
                        id,
                        next: None,
                        done: i,
                        total,
                        res: Err(crate::asr::CANCELED.into()),
                        finished: true,
                    });
                    break;
                }
                let dur_hint = durations.get(i).copied().unwrap_or(0.);
                let tx_cb = tx.clone();
                let id_cb = id.clone();
                let res = crate::asr::transcribe_ctl(
                    crate::asr::Ctl {
                        e: &eng,
                        audio: &path,
                        model: &model,
                        lang: "auto",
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
                );
                let was_cancel = res.as_ref().err().is_some_and(crate::asr::is_canceled);
                let finished = i + 1 >= total || was_cancel || cancel.load(Ordering::Relaxed);
                let next = if finished {
                    None
                } else {
                    ids.get(i + 1).cloned()
                };
                let _ = tx.send(crate::events::AppEvent::DlAsr {
                    id,
                    next,
                    done: i + 1,
                    total,
                    res,
                    finished,
                });
                if finished {
                    break;
                }
            }
        });
        if !ok {
            self.done(crate::events::Task::Asr);
            *self.rt.dl_asr_mut() = None;
            *self.rt.dl_asr_batch_mut() = None;
            *self.rt.dl_asr_cancel_mut() = None;
            *self.rt.dl_asr_prog_mut() = None;
            *self.rt.asr_status_mut() = Some(("起后台线程失败，请稍后重试".into(), true));
            self.toast("起后台转写线程失败，请重试", cx);
            cx.notify();
            return;
        }
        self.toast(format!("开始批量转写 · {total} 集"), cx);
        cx.notify();
    }

    /// 下载管理页「＋ 字幕」：按单集 transcript URL 后台补拉文字稿。
    pub fn fetch_download_transcript(&mut self, id: &str, cx: &mut Context<Self>) {
        if !self.module_on("transcript") {
            self.toast("字幕/转写模块已关闭", cx);
            return;
        }
        let Some(ep) = self.library.episodes().iter().find(|e| e.id == id).cloned() else {
            self.toast("找不到这一集的节目信息", cx);
            return;
        };
        if ep.transcript_url.is_empty() {
            self.toast("这一集没有公开文字稿地址", cx);
            return;
        }
        if self.rt.dl_tr_wait().contains_key(id) {
            self.toast("正在补拉文字稿…", cx);
            return;
        }
        self.rt.dl_tr_wait_mut().insert(id.to_string(), false);
        match crate::transcript::fetch(&ep, self.rt.bus().sender()) {
            crate::transcript::FetchStart::Started => self.toast("正在补拉文字稿…", cx),
            crate::transcript::FetchStart::NoUrl => {
                self.rt.dl_tr_wait_mut().remove(id);
                self.toast("这一集没有公开文字稿地址", cx);
            }
            crate::transcript::FetchStart::SpawnFailed => {
                self.rt.dl_tr_wait_mut().remove(id);
                self.toast("起后台线程失败，请重试", cx);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{FetchFailedAction, PostDownload, decide_fetch_failed, decide_post_download};

    #[test]
    fn ready_when_transcript_already_cached() {
        assert_eq!(
            decide_post_download(true, true, true, true),
            PostDownload::Ready
        );
        assert_eq!(
            decide_post_download(true, false, false, false),
            PostDownload::Ready
        );
    }

    #[test]
    fn module_off_stays_audio_only_without_prompt() {
        assert_eq!(
            decide_post_download(false, false, true, true),
            PostDownload::AudioOnly
        );
        assert_eq!(
            decide_post_download(false, false, false, true),
            PostDownload::AudioOnly
        );
    }

    #[test]
    fn official_url_is_fetched_before_asking_asr() {
        assert_eq!(
            decide_post_download(false, true, true, true),
            PostDownload::FetchOfficial
        );
        assert_eq!(
            decide_post_download(false, true, true, false),
            PostDownload::FetchOfficial
        );
    }

    #[test]
    fn no_url_asks_only_when_engine_is_ready() {
        assert_eq!(
            decide_post_download(false, true, false, true),
            PostDownload::AskTranscribe
        );
        assert_eq!(
            decide_post_download(false, true, false, false),
            PostDownload::AudioOnlyUnavailable
        );
    }

    #[test]
    fn fetch_failure_prefers_cached_doc_then_asks_when_audio_exists() {
        assert_eq!(decide_fetch_failed(true, false), FetchFailedAction::Ready);
        assert_eq!(decide_fetch_failed(true, true), FetchFailedAction::Ready);
        assert_eq!(
            decide_fetch_failed(false, true),
            FetchFailedAction::OfferTranscribe
        );
        assert_eq!(
            decide_fetch_failed(false, false),
            FetchFailedAction::DocFailed
        );
    }
}
