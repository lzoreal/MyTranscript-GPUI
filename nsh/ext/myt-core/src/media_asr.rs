//! ASR 适配（nshm `MediaAsr`）：检测本机 faster-whisper 引擎，后台线程把音频转成
//! 16 kHz WAV 后调用 Python 转写，并通过轮询快照返回进度/分段；取消会终止子进程。
//! 没有 Python/faster-whisper 时返回 `engine_unavailable`，绝不返回伪造识别结果。

use std::collections::HashMap;
use std::io::Read;
use std::path::Path;
use std::process::Stdio;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use nsh_core::prelude::*;

use crate::media_audio;
use crate::media_util::{self, MediaFailure};

const MAX_BASE64_CHARS: usize = 430 * 1024 * 1024;
const JOB_TIMEOUT: Duration = Duration::from_secs(3600);
const MAX_JOBS_KEPT: usize = 16;

#[derive(Debug, Clone, Default, JsObject)]
/// 本机 ASR 引擎检测结果。
pub struct AsrEngineInfo {
    pub ok: bool,
    /// 固定为 `faster-whisper`。
    pub backend: String,
    pub python: String,
    pub version: String,
    pub reason: String,
    pub platform: String,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 一条识别出的分段（秒 + 文本）。
pub struct AsrSegment {
    pub t: f64,
    pub end: f64,
    pub text: String,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 启动转写任务的结果；失败时 `errorCode` 区分 `engine_unavailable`/`busy`/`invalid_input`。
pub struct AsrStartResult {
    pub ok: bool,
    pub job_id: String,
    pub error_code: String,
    pub error: String,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 转写任务快照；`state` 为 `running`/`done`/`error`/`cancelled`/`unknown`。
pub struct AsrJobSnapshot {
    pub job_id: String,
    pub state: String,
    pub phase: String,
    pub pct: f64,
    pub at_secs: f64,
    pub duration_secs: f64,
    pub segments: Vec<AsrSegment>,
    pub error_code: String,
    pub error: String,
    pub model: String,
    pub language: String,
}

#[derive(Clone)]
struct JobState {
    job_id: String,
    state: String,
    phase: String,
    pct: f64,
    at_secs: f64,
    duration_secs: f64,
    segments: Vec<AsrSegment>,
    error_code: String,
    error: String,
    model: String,
    language: String,
    cancel: Arc<AtomicBool>,
}

impl JobState {
    fn snapshot(&self) -> AsrJobSnapshot {
        AsrJobSnapshot {
            job_id: self.job_id.clone(),
            state: self.state.clone(),
            phase: self.phase.clone(),
            pct: self.pct,
            at_secs: self.at_secs,
            duration_secs: self.duration_secs,
            segments: self.segments.clone(),
            error_code: self.error_code.clone(),
            error: self.error.clone(),
            model: self.model.clone(),
            language: self.language.clone(),
        }
    }
}

fn jobs() -> &'static Mutex<HashMap<String, Arc<Mutex<JobState>>>> {
    static JOBS: OnceLock<Mutex<HashMap<String, Arc<Mutex<JobState>>>>> = OnceLock::new();
    JOBS.get_or_init(|| Mutex::new(HashMap::new()))
}

static ENGINE_CACHE: OnceLock<AsrEngineInfo> = OnceLock::new();

fn cached_engine() -> Option<&'static AsrEngineInfo> {
    ENGINE_CACHE.get()
}

/// 探测本机 Python 3.10 + faster-whisper（与桌面端候选顺序一致；成功结果会缓存，
/// 且只做模块定位不真正导入 torch，避免每次检测卡十几秒）。
pub fn detect_engine() -> AsrEngineInfo {
    if let Some(info) = cached_engine() {
        return info.clone();
    }
    let info = detect_engine_uncached();
    if info.ok {
        let _ = ENGINE_CACHE.set(info.clone());
    }
    info
}

fn detect_engine_uncached() -> AsrEngineInfo {
    let mut candidates: Vec<String> = Vec::new();
    if let Some(p) = std::env::var_os("MYT_PY310") {
        let s = p.to_string_lossy().to_string();
        if !s.trim().is_empty() {
            candidates.push(s);
        }
    }
    if let Some(profile) = std::env::var_os("USERPROFILE") {
        candidates.push(
            Path::new(&profile)
                .join("AppData")
                .join("Local")
                .join("Programs")
                .join("Python")
                .join("Python310")
                .join("python.exe")
                .to_string_lossy()
                .to_string(),
        );
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        candidates.push(
            Path::new(&local)
                .join("Programs")
                .join("Python")
                .join("Python310")
                .join("python.exe")
                .to_string_lossy()
                .to_string(),
        );
    }
    candidates.push("python3.10".into());
    candidates.push("python3".into());
    candidates.push("python".into());

    let probe = "import importlib.util, sys\nif importlib.util.find_spec('faster_whisper') is None: sys.exit(2)\ntry:\n    from importlib.metadata import version\n    print(version('faster-whisper'))\nexcept Exception:\n    print('unknown')";
    let mut tried: Vec<String> = Vec::new();
    for py in candidates {
        if !tried.contains(&py) {
            tried.push(py.clone());
        }
        let out = media_util::hidden_command(&py)
            .arg("-c")
            .arg(probe)
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .output();
        if let Ok(o) = out {
            if o.status.success() {
                let version = String::from_utf8_lossy(&o.stdout).trim().to_string();
                if !version.is_empty() {
                    return AsrEngineInfo {
                        ok: true,
                        backend: "faster-whisper".into(),
                        python: py,
                        version,
                        reason: String::new(),
                        platform: std::env::consts::OS.to_string(),
                    };
                }
            }
        }
    }
    AsrEngineInfo {
        ok: false,
        backend: "faster-whisper".into(),
        python: String::new(),
        version: String::new(),
        reason: "本机没有 Python 3.10 + faster-whisper（可用环境变量 MYT_PY310 指定解释器）".into(),
        platform: std::env::consts::OS.to_string(),
    }
}

/// 解析进度文件：`{ "at": 秒, "dur": 秒 }` -> (at, dur, pct)。
pub fn parse_progress_json(body: &str, fallback_dur: f64) -> Option<(f64, f64, f64)> {
    let v: serde_json::Value = serde_json::from_str(body.trim()).ok()?;
    let at = v.get("at").and_then(|x| x.as_f64()).unwrap_or(0.0).max(0.0);
    let dur = v
        .get("dur")
        .and_then(|x| x.as_f64())
        .filter(|d| *d > 0.0)
        .unwrap_or(fallback_dur)
        .max(0.0);
    let pct = if dur > 0.0 {
        ((at / dur) * 100.0).clamp(0.0, 100.0)
    } else {
        0.0
    };
    Some((at, dur, pct))
}

/// 解析 Python 输出的分段数组：`[{"t":1.2,"end":3.4,"text":"..."}]`。
pub fn parse_segments_value(v: &serde_json::Value) -> Result<Vec<AsrSegment>, String> {
    let arr = v.as_array().ok_or_else(|| "分段结果不是数组".to_string())?;
    let mut out = Vec::with_capacity(arr.len());
    for item in arr {
        let text = item
            .get("text")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .trim()
            .to_string();
        if text.is_empty() {
            continue;
        }
        let t = item
            .get("t")
            .and_then(|x| x.as_f64())
            .or_else(|| item.get("start").and_then(|x| x.as_f64()))
            .unwrap_or(0.0)
            .max(0.0);
        let end = item
            .get("end")
            .and_then(|x| x.as_f64())
            .unwrap_or(t)
            .max(t);
        out.push(AsrSegment { t, end, text });
    }
    Ok(out)
}

pub fn parse_segments_json(body: &str) -> Result<Vec<AsrSegment>, String> {
    let v: serde_json::Value =
        serde_json::from_str(body).map_err(|e| format!("分段 JSON 无法解析：{e}"))?;
    parse_segments_value(&v)
}

const TRANSCRIBE_SCRIPT: &str = r#"import sys, json, os
audio, model_name, language, max_secs, out_path, prog_path = sys.argv[1:7]
max_secs = float(max_secs)

def write_atomic(path, obj):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        if isinstance(obj, str):
            f.write(obj)
        else:
            json.dump(obj, f, ensure_ascii=False)
    os.replace(tmp, path)

def write_prog(at, dur):
    try:
        write_atomic(prog_path, {"at": round(float(at), 3), "dur": round(float(dur), 3)})
    except Exception:
        pass

from faster_whisper import WhisperModel
model = WhisperModel(model_name, device="cpu", compute_type="int8")
lang = None if (not language or language == "auto") else language
segments, info = model.transcribe(audio, language=lang, vad_filter=False, beam_size=1)
dur = float(getattr(info, "duration", 0.0) or 0.0)
rows = []
for s in segments:
    text = (s.text or "").strip()
    start = float(s.start or 0.0)
    end = float(getattr(s, "end", None) or start)
    if dur <= 0.0 and end > dur:
        dur = end
    write_prog(start, max(dur, end, 0.001))
    if max_secs > 0 and start > max_secs:
        break
    if text:
        rows.append({"t": round(start, 3), "end": round(end, 3), "text": text})
write_atomic(out_path, rows)
write_prog(dur, max(dur, 0.001))
print(len(rows))
"#;

fn set_state(state: &Arc<Mutex<JobState>>, f: impl FnOnce(&mut JobState)) {
    if let Ok(mut s) = state.lock() {
        f(&mut s);
    }
}

fn finish_error(state: &Arc<Mutex<JobState>>, f: MediaFailure) {
    let cancelled = f.code == "cancelled";
    set_state(state, |s| {
        s.state = if cancelled { "cancelled" } else { "error" }.into();
        s.error_code = f.code;
        s.error = f.message;
    });
}

fn stderr_tail(path: &Path) -> String {
    let mut text = String::new();
    if let Ok(mut f) = std::fs::File::open(path) {
        let _ = f.read_to_string(&mut text);
    }
    let tail: String = text
        .lines()
        .rev()
        .take(4)
        .collect::<Vec<_>>()
        .into_iter()
        .rev()
        .collect::<Vec<_>>()
        .join(" / ");
    tail.chars().take(400).collect()
}

struct PreparedInput {
    input_path: std::path::PathBuf,
    wav_path: std::path::PathBuf,
    duration_secs: f64,
}

fn run_worker(
    job_id: String,
    bytes: Vec<u8>,
    file_name: String,
    model: String,
    language: String,
    max_secs: f64,
    state: Arc<Mutex<JobState>>,
) {
    let cancel_flag = {
        let s = state.lock().unwrap();
        s.cancel.clone()
    };
    let cancelled = || cancel_flag.load(Ordering::Relaxed);
    let workdir = match media_util::temp_media_dir(&["asr", &job_id]) {
        Ok(d) => d,
        Err(f) => {
            finish_error(&state, f);
            return;
        }
    };
    let cleanup = |dir: &Path| {
        let _ = std::fs::remove_dir_all(dir);
    };

    set_state(&state, |s| s.phase = "preparing".into());
    let ext = {
        let e = media_util::file_ext(&file_name);
        if e.is_empty() { "bin".to_string() } else { e }
    };
    let input_path = workdir.join(format!("input.{ext}"));
    let wav_path = workdir.join("audio16k.wav");
    if let Err(e) = std::fs::write(&input_path, &bytes) {
        finish_error(&state, MediaFailure::io(format!("写入临时音频失败：{e}")));
        cleanup(&workdir);
        return;
    }
    if cancelled() {
        finish_error(&state, MediaFailure::new("cancelled", "已取消转写"));
        cleanup(&workdir);
        return;
    }

    // 先内存解码（symphonia）；失败时 convert_file_to_wav16k 会按需回退 ffmpeg。
    let prep: Result<PreparedInput, MediaFailure> =
        match media_audio::convert_bytes_to_wav16k_file(bytes, &ext, &wav_path, &cancelled) {
            Ok(r) => Ok(PreparedInput {
                input_path: input_path.clone(),
                wav_path: wav_path.clone(),
                duration_secs: r.duration_secs,
            }),
            Err(first) => {
                if first.code == "cancelled" {
                    Err(first)
                } else {
                    media_audio::convert_file_to_wav16k(&input_path, Some(&wav_path), &cancelled)
                        .map(|r| PreparedInput {
                            input_path: input_path.clone(),
                            wav_path: wav_path.clone(),
                            duration_secs: r.duration_secs,
                        })
                        .map_err(|_| first)
                }
            }
        };
    let prepared = match prep {
        Ok(p) => p,
        Err(f) => {
            finish_error(&state, f);
            cleanup(&workdir);
            return;
        }
    };
    set_state(&state, |s| {
        s.phase = "loading".into();
        s.duration_secs = prepared.duration_secs;
        s.pct = 0.0;
    });

    let script_path = workdir.join("transcribe.py");
    if let Err(e) = std::fs::write(&script_path, TRANSCRIBE_SCRIPT) {
        finish_error(&state, MediaFailure::io(format!("写入转写脚本失败：{e}")));
        cleanup(&workdir);
        return;
    }
    let out_path = workdir.join("segments.json");
    let prog_path = workdir.join("progress.json");
    let err_path = workdir.join("stderr.log");

    let engine = detect_engine();
    if !engine.ok {
        finish_error(
            &state,
            MediaFailure::new("engine_unavailable", engine.reason),
        );
        cleanup(&workdir);
        return;
    }
    if cancelled() {
        finish_error(&state, MediaFailure::new("cancelled", "已取消转写"));
        cleanup(&workdir);
        return;
    }

    let log_file = match std::fs::File::create(&err_path) {
        Ok(f) => f,
        Err(e) => {
            finish_error(&state, MediaFailure::io(format!("创建转写日志失败：{e}")));
            cleanup(&workdir);
            return;
        }
    };
    let mut cmd = media_util::hidden_command(&engine.python);
    cmd.arg(&script_path)
        .arg(&prepared.wav_path)
        .arg(&model)
        .arg(&language)
        .arg(format!("{:.3}", max_secs.max(0.0)))
        .arg(&out_path)
        .arg(&prog_path)
        .env("HF_HUB_OFFLINE", "1")
        .env("PYTHONIOENCODING", "utf-8")
        .env("KMP_DUPLICATE_LIB_OK", "TRUE")
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::from(log_file));
    let mut child = match cmd.spawn() {
        Ok(c) => c,
        Err(e) => {
            finish_error(
                &state,
                MediaFailure::new("transcription_failed", format!("启动 Python 失败：{e}")),
            );
            cleanup(&workdir);
            return;
        }
    };
    let _ = prepared.input_path;

    let started = Instant::now();
    let mut last_pct = 0.0f64;
    loop {
        if cancelled() {
            let _ = child.kill();
            let _ = child.wait();
            finish_error(&state, MediaFailure::new("cancelled", "已取消转写"));
            cleanup(&workdir);
            return;
        }
        if let Ok(body) = std::fs::read_to_string(&prog_path) {
            if let Some((at, dur, pct)) = parse_progress_json(&body, prepared.duration_secs) {
                if pct + 0.01 >= last_pct || at > 0.0 {
                    last_pct = pct;
                    let dur = if dur > 0.0 { dur } else { prepared.duration_secs };
                    set_state(&state, |s| {
                        s.phase = "running".into();
                        s.pct = pct;
                        s.at_secs = at;
                        if dur > 0.0 {
                            s.duration_secs = dur;
                        }
                    });
                }
            }
        }
        match child.try_wait() {
            Ok(Some(status)) => {
                if status.success() {
                    match std::fs::read_to_string(&out_path)
                        .map_err(|e| format!("读取转写结果失败：{e}"))
                        .and_then(|body| parse_segments_json(&body))
                    {
                        Ok(segments) => {
                            set_state(&state, |s| {
                                s.state = "done".into();
                                s.phase = "done".into();
                                s.pct = 100.0;
                                s.segments = segments;
                                s.error_code.clear();
                                s.error.clear();
                                if s.duration_secs <= 0.0 {
                                    s.duration_secs = s
                                        .segments
                                        .last()
                                        .map(|seg| seg.end)
                                        .unwrap_or(0.0);
                                }
                            });
                        }
                        Err(msg) => {
                            finish_error(
                                &state,
                                MediaFailure::new("transcription_failed", msg),
                            );
                        }
                    }
                } else {
                    let tail = stderr_tail(&err_path);
                    let msg = if tail.is_empty() {
                        format!(
                            "转写失败（退出码 {}）",
                            status.code().unwrap_or(-1)
                        )
                    } else {
                        format!("转写失败：{tail}")
                    };
                    finish_error(&state, MediaFailure::new("transcription_failed", msg));
                }
                cleanup(&workdir);
                return;
            }
            Ok(None) => {}
            Err(e) => {
                let _ = child.kill();
                let _ = child.wait();
                finish_error(
                    &state,
                    MediaFailure::new("transcription_failed", format!("等待转写进程失败：{e}")),
                );
                cleanup(&workdir);
                return;
            }
        }
        if started.elapsed() > JOB_TIMEOUT {
            let _ = child.kill();
            let _ = child.wait();
            finish_error(
                &state,
                MediaFailure::new("timeout", "转写超时（超过 1 小时）"),
            );
            cleanup(&workdir);
            return;
        }
        std::thread::sleep(Duration::from_millis(80));
    }
}

fn prune_jobs(map: &mut HashMap<String, Arc<Mutex<JobState>>>) {
    while map.len() >= MAX_JOBS_KEPT {
        let victim = map.iter().find_map(|(k, v)| {
            let finished = v
                .lock()
                .map(|s| s.state != "running")
                .unwrap_or(true);
            if finished { Some(k.clone()) } else { None }
        });
        match victim {
            Some(k) => {
                map.remove(&k);
            }
            None => break,
        }
    }
}

/// `MediaAsr` nshm 模块：引擎检测 + 异步转写作业（轮询进度/取消）。
#[module]
pub struct MediaAsr;

#[module]
impl MediaAsr {
    /// 检测本机 Python 3.10 + faster-whisper 是否可用。
    pub fn detect() -> AsrEngineInfo {
        detect_engine()
    }

    /// 启动后台转写：`base64` 为音频/视频字节（上限约 320 MB），返回 `jobId`。
    pub fn start_transcribe_base64(
        base64: String,
        file_name: String,
        model: String,
        language: String,
        max_secs: f64,
    ) -> AsrStartResult {
        if base64.len() > MAX_BASE64_CHARS {
            return AsrStartResult {
                ok: false,
                error_code: "input_too_large".into(),
                error: "媒体数据过大".into(),
                ..Default::default()
            };
        }
        let bytes = match media_util::decode_base64(&base64) {
            Ok(b) => b,
            Err(e) => {
                return AsrStartResult {
                    ok: false,
                    error_code: "invalid_input".into(),
                    error: e,
                    ..Default::default()
                }
            }
        };
        if bytes.is_empty() {
            return AsrStartResult {
                ok: false,
                error_code: "invalid_input".into(),
                error: "媒体数据为空".into(),
                ..Default::default()
            };
        }
        let engine = detect_engine();
        if !engine.ok {
            return AsrStartResult {
                ok: false,
                error_code: "engine_unavailable".into(),
                error: engine.reason,
                ..Default::default()
            };
        }
        let model = {
            let m = model.trim();
            if m.is_empty() { "small.en".to_string() } else { m.to_string() }
        };
        let language = {
            let l = language.trim();
            if l.is_empty() { "en".to_string() } else { l.to_string() }
        };
        let job_id = format!("asr-{}", media_util::unique_stamp());
        let state = Arc::new(Mutex::new(JobState {
            job_id: job_id.clone(),
            state: "running".into(),
            phase: "starting".into(),
            pct: 0.0,
            at_secs: 0.0,
            duration_secs: 0.0,
            segments: Vec::new(),
            error_code: String::new(),
            error: String::new(),
            model: model.clone(),
            language: language.clone(),
            cancel: Arc::new(AtomicBool::new(false)),
        }));
        {
            let mut map = match jobs().lock() {
                Ok(m) => m,
                Err(_) => {
                    return AsrStartResult {
                        ok: false,
                        error_code: "internal".into(),
                        error: "转写任务表不可用".into(),
                        ..Default::default()
                    }
                }
            };
            let busy = map.values().any(|v| {
                v.lock().map(|s| s.state == "running").unwrap_or(false)
            });
            if busy {
                return AsrStartResult {
                    ok: false,
                    error_code: "busy".into(),
                    error: "已有转写任务在运行".into(),
                    ..Default::default()
                };
            }
            prune_jobs(&mut map);
            map.insert(job_id.clone(), state.clone());
        }
        let thread_state = state.clone();
        let thread_job = job_id.clone();
        let spawn = std::thread::Builder::new()
            .name("myt-asr".into())
            .spawn(move || {
                run_worker(
                    thread_job,
                    bytes,
                    file_name,
                    model,
                    language,
                    max_secs,
                    thread_state,
                );
            });
        if let Err(e) = spawn {
            finish_error(
                &state,
                MediaFailure::new("internal", format!("无法启动转写线程：{e}")),
            );
            return AsrStartResult {
                ok: false,
                error_code: "internal".into(),
                error: format!("无法启动转写线程：{e}"),
                ..Default::default()
            };
        }
        AsrStartResult {
            ok: true,
            job_id,
            error_code: String::new(),
            error: String::new(),
        }
    }

    /// 查询转写任务的当前快照。
    pub fn poll_transcribe(job_id: String) -> AsrJobSnapshot {
        let map = match jobs().lock() {
            Ok(m) => m,
            Err(_) => {
                return AsrJobSnapshot {
                    job_id,
                    state: "unknown".into(),
                    error_code: "internal".into(),
                    error: "转写任务表不可用".into(),
                    ..Default::default()
                }
            }
        };
        match map.get(&job_id) {
            Some(state) => match state.lock() {
                Ok(s) => s.snapshot(),
                Err(_) => AsrJobSnapshot {
                    job_id,
                    state: "unknown".into(),
                    error_code: "internal".into(),
                    error: "任务状态损坏".into(),
                    ..Default::default()
                },
            },
            None => AsrJobSnapshot {
                job_id: job_id.clone(),
                state: "unknown".into(),
                error_code: "job_not_found".into(),
                error: "任务不存在或已过期".into(),
                ..Default::default()
            },
        }
    }

    /// 取消正在运行的转写任务；返回是否找到该任务。
    pub fn cancel_transcribe(job_id: String) -> bool {
        let map = match jobs().lock() {
            Ok(m) => m,
            Err(_) => return false,
        };
        let Some(state) = map.get(&job_id) else {
            return false;
        };
        let is_running = state
            .lock()
            .map(|s| s.state == "running")
            .unwrap_or(false);
        if is_running {
            if let Ok(s) = state.lock() {
                s.cancel.store(true, Ordering::Relaxed);
            }
            true
        } else {
            false
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_progress_and_segments() {
        let p = parse_progress_json(r#"{"at": 12.5, "dur": 50}"#, 0.0).unwrap();
        assert_eq!(p.0, 12.5);
        assert_eq!(p.1, 50.0);
        assert!((p.2 - 25.0).abs() < 0.001);
        let p2 = parse_progress_json(r#"{"at": 2}"#, 8.0).unwrap();
        assert!((p2.2 - 25.0).abs() < 0.001);
        assert!(parse_progress_json("not json", 1.0).is_none());

        let segs = parse_segments_json(
            r#"[{"t":0.5,"end":2.0,"text":" hello "},{"t":3,"text":""},{"start":4,"text":"world"}]"#,
        )
        .unwrap();
        assert_eq!(segs.len(), 2);
        assert_eq!(segs[0].text, "hello");
        assert_eq!(segs[0].end, 2.0);
        assert_eq!(segs[1].t, 4.0);
        assert!(parse_segments_json("{}").is_err());
    }

    #[test]
    fn start_rejects_invalid_input() {
        let r = MediaAsr::start_transcribe_base64("!!!".into(), "a.wav".into(), "".into(), "".into(), 0.0);
        assert!(!r.ok);
        assert_eq!(r.error_code, "invalid_input");
        let r2 = MediaAsr::start_transcribe_base64(String::new(), "a.wav".into(), "".into(), "".into(), 0.0);
        assert!(!r2.ok);
        assert_eq!(r2.error_code, "invalid_input");
    }

    #[test]
    fn poll_unknown_job_is_explicit() {
        let s = MediaAsr::poll_transcribe("no-such-job".into());
        assert_eq!(s.state, "unknown");
        assert_eq!(s.error_code, "job_not_found");
        assert!(!MediaAsr::cancel_transcribe("no-such-job".into()));
    }

    #[test]
    fn detect_returns_structured_result() {
        let e = MediaAsr::detect();
        assert_eq!(e.backend, "faster-whisper");
        assert!(!e.platform.is_empty());
        if !e.ok {
            assert!(!e.reason.is_empty());
        } else {
            assert!(!e.python.is_empty());
        }
    }

    /// 手动运行的真实转写冒烟：MYT_ASR_LIVE_WAV=<wav 路径> cargo test live_transcribe -- --ignored --nocapture
    #[test]
    #[ignore]
    fn live_transcribe_file() {
        let Some(path) = std::env::var_os("MYT_ASR_LIVE_WAV") else {
            panic!("需要设置 MYT_ASR_LIVE_WAV");
        };
        let bytes = std::fs::read(&path).expect("read wav");
        let b64 = media_util::encode_base64(&bytes);
        let start = MediaAsr::start_transcribe_base64(
            b64,
            "speech.wav".into(),
            "small.en".into(),
            "en".into(),
            0.0,
        );
        assert!(start.ok, "start failed: {} {}", start.error_code, start.error);
        let deadline = Instant::now() + Duration::from_secs(180);
        loop {
            let snap = MediaAsr::poll_transcribe(start.job_id.clone());
            eprintln!("state={} phase={} pct={:.1}", snap.state, snap.phase, snap.pct);
            match snap.state.as_str() {
                "done" => {
                    assert!(!snap.segments.is_empty());
                    assert!(!snap.segments[0].text.trim().is_empty());
                    eprintln!("segments={:?}", snap.segments.iter().map(|s| &s.text).collect::<Vec<_>>());
                    break;
                }
                "error" | "cancelled" => panic!("failed: {} {}", snap.error_code, snap.error),
                _ => {}
            }
            assert!(Instant::now() < deadline, "timeout waiting transcription");
            std::thread::sleep(Duration::from_millis(150));
        }
    }

    #[test]
    fn unavailable_engine_reports_engine_unavailable() {
        // 只有在引擎确实不可用时才断言该降级分支，避免污染装有模型的开发机。
        let engine = detect_engine();
        if engine.ok {
            return;
        }
        // 构造 0.02 秒 16k 单声道静音 WAV
        let data_len = 640u32;
        let mut wav = Vec::new();
        wav.extend(b"RIFF");
        wav.extend(&(36 + data_len).to_le_bytes());
        wav.extend(b"WAVEfmt ");
        wav.extend(&16u32.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&16_000u32.to_le_bytes());
        wav.extend(&32_000u32.to_le_bytes());
        wav.extend(&2u16.to_le_bytes());
        wav.extend(&16u16.to_le_bytes());
        wav.extend(b"data");
        wav.extend(&data_len.to_le_bytes());
        wav.extend(vec![0u8; 640]);
        let b64 = media_util::encode_base64(&wav);
        let r = MediaAsr::start_transcribe_base64(b64, "a.wav".into(), "tiny".into(), "en".into(), 0.0);
        assert!(!r.ok);
        assert_eq!(r.error_code, "engine_unavailable");
        assert!(r.error.contains("faster-whisper"));
    }
}
