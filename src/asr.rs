//! 整集预转写（离线 ASR）：真壳里实时字幕走 WebView 内的 WASM（`02-live-caption-wasm.js`），
//! GPUI 壳没有 WebView，所以这里用「与仓库同一条管线」的本地引擎：Python 3.10 + faster-whisper
//! （`AGENTS.md` 指定本机转写用它；本机已装 1.2.1，HF 缓存里有 `small.en`）。
//!
//! 显式平台能力：只有 Windows + 本机存在 Python 3.10 且 `import faster_whisper` 成功时可用，
//! 其它情况 `engine()` 返回不可用与原因，设置页照实显示，不做「点了没反应」。
//!
//! 流程：音频（本地路径或先下载到 `store::dir()/asr/`）→ 子进程跑 whisper → 段落 JSON
//! → 调用方转成 `transcript::Cue`，之后自动翻译可以接着把缺的中文补齐。

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};

/// 转写被用户取消时的统一错误文案（UI 用它区分「失败」和「取消」）。
pub const CANCELED: &str = "已取消转写";

pub fn is_canceled(e: &crate::error::AppError) -> bool {
    matches!(e, crate::error::AppError::Other(m) if m == CANCELED)
}

#[derive(Clone, Debug)]
pub struct Seg {
    pub t: f64,
    pub text: String,
}

#[derive(Clone, Debug)]
pub struct Engine {
    pub python: Option<PathBuf>,
    pub ok: bool,
    pub why: String,
}

fn candidates() -> Vec<PathBuf> {
    let mut v = Vec::new();
    if let Some(p) = crate::probe::var("MYT_PY310")
        && !p.trim().is_empty()
    {
        v.push(PathBuf::from(p));
    }
    // 不写死某个用户名下的绝对路径：先看当前用户目录，再退回 PATH。
    if let Ok(home) = std::env::var("USERPROFILE") {
        v.push(PathBuf::from(format!(
            r"{home}\AppData\Local\Programs\Python\Python310\python.exe"
        )));
    }
    v.push(PathBuf::from("python3.10"));
    v.push(PathBuf::from("python"));
    v
}

/// 探测本机 Python 3.10 + faster-whisper（纯环境探测，不缓存；
/// 进程内缓存由 `Runtime::asr_engine()` 持有，不再用全局 `OnceLock`）。
pub fn detect() -> Engine {
    for py in candidates() {
        let out = crate::proc::hidden(&py)
            .args([
                "-c",
                "import faster_whisper,sys;print(faster_whisper.__version__)",
            ])
            .stdin(std::process::Stdio::null())
            .output();
        if let Ok(o) = out
            && o.status.success()
        {
            let ver = String::from_utf8_lossy(&o.stdout).trim().to_string();
            return Engine {
                python: Some(py),
                ok: true,
                why: format!("faster-whisper {ver}"),
            };
        }
    }
    Engine {
        python: None,
        ok: false,
        why: "本机没有 Python 3.10 + faster-whisper".into(),
    }
}

fn script() -> &'static str {
    r#"
import sys, json, os
audio, model, lang, maxs, out, prog = sys.argv[1], sys.argv[2], sys.argv[3], float(sys.argv[4]), sys.argv[5], sys.argv[6]
def write_prog(obj):
    try:
        tmp = prog + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(obj, f, ensure_ascii=False)
        os.replace(tmp, prog)
    except Exception:
        pass
write_prog({"at": 0.0, "dur": 0.0, "phase": "loading"})
from faster_whisper import WhisperModel
m = WhisperModel(model, device="cpu", compute_type="int8")
kw = dict(vad_filter=True, beam_size=1, condition_on_previous_text=False)
if lang and lang != "auto":
    kw["language"] = lang
with open(audio, "rb") as af:
    segs, info = m.transcribe(af, **kw)
dur = float(getattr(info, "duration", 0) or 0)
write_prog({"at": 0.0, "dur": dur, "phase": "running"})
res = []
for s in segs:
    if maxs > 0 and s.start > maxs:
        break
    t = (s.text or "").strip()
    if t:
        res.append({"t": round(float(s.start), 3), "text": t})
    at = float(getattr(s, "end", None) or s.start or 0.0)
    write_prog({"at": round(at, 3), "dur": dur, "phase": "running"})
json.dump(res, open(out, "w", encoding="utf-8"), ensure_ascii=False)
print(len(res))
"#
}

/// 从进度 JSON 里算百分比：进度文件损坏或总时长未知时返回 None。
fn parse_progress_pct(body: &str, dur_hint: f64) -> Option<f32> {
    let v: serde_json::Value = serde_json::from_str(body).ok()?;
    let at = v.get("at").and_then(|x| x.as_f64()).unwrap_or(0.);
    let dur = v
        .get("dur")
        .and_then(|x| x.as_f64())
        .filter(|d| *d > 0.)
        .unwrap_or(dur_hint);
    if dur <= 0. {
        return None;
    }
    Some(((at / dur) * 100.).clamp(0., 100.) as f32)
}

/// [`transcribe_ctl`] 的调用参数集合（避免 8 个位置参数）。
pub struct Ctl<'a> {
    pub e: &'a Engine,
    pub audio: &'a Path,
    pub model: &'a str,
    pub lang: &'a str,
    pub max_secs: f64,
    pub cancel: Option<&'a AtomicBool>,
    pub dur_hint: f64,
}

/// 真跑一次转写。`max_secs<=0` 表示整集。
pub fn transcribe(
    e: &Engine,
    audio: &Path,
    model: &str,
    lang: &str,
    max_secs: f64,
) -> crate::error::AppResult<Vec<Seg>> {
    transcribe_ctl(
        Ctl {
            e,
            audio,
            model,
            lang,
            max_secs,
            cancel: None,
            dur_hint: 0.,
        },
        |_| {},
    )
}

/// 带进度与取消的整集转写。
///
/// Python 侧边出段边把「已到音频秒数 / 总时长」写进进度文件；这里轮询进度与子进程状态，
/// `cancel` 置位时直接 kill 子进程并返回 [`CANCELED`]。`on_progress` 只在百分比变化时调用。
pub fn transcribe_ctl(
    c: Ctl<'_>,
    mut on_progress: impl FnMut(f32),
) -> crate::error::AppResult<Vec<Seg>> {
    let Ctl {
        e,
        audio,
        model,
        lang,
        max_secs,
        cancel,
        dur_hint,
    } = c;
    let Some(py) = e.python.as_ref() else {
        return Err(e.why.clone().into());
    };
    let dir = crate::store::dir().join("asr");
    let _ = std::fs::create_dir_all(&dir);
    let sc = dir.join("run_transcribe.py");
    if std::fs::read_to_string(&sc).ok().as_deref() != Some(script()) {
        std::fs::write(&sc, script()).map_err(|e| e.to_string())?;
    }
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let out = dir.join(format!("out-{stamp}.json"));
    let prog = dir.join(format!("prog-{stamp}.json"));
    let errlog = dir.join(format!("err-{stamp}.log"));
    let errfile = std::fs::File::create(&errlog).map_err(|e| e.to_string())?;
    let mut cmd = crate::proc::hidden(py);
    cmd.arg(&sc)
        .arg(audio)
        .arg(model)
        .arg(lang)
        .arg(format!("{max_secs}"))
        .arg(&out)
        .arg(&prog)
        .env("HF_HUB_OFFLINE", "1")
        .env("PYTHONIOENCODING", "utf-8")
        .env("KMP_DUPLICATE_LIB_OK", "TRUE")
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::from(errfile));
    // 不调用 status()/wait()/output()：从 GUI 进程拉起的子进程在 Windows 上出现过
    // 子进程已经写完结果并退出、父线程仍卡在等待句柄不返回的情况。这里改成轮询结果文件，
    // 子进程用 try_wait 判断是否已退出，超时直接 kill，不让任何后台线程永久挂住。
    let mut child = cmd.spawn().map_err(|e| format!("起不来 Python：{e}"))?;
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(3600);
    let mut last_pct: Option<f32> = None;
    let parsed = loop {
        if cancel.is_some_and(|c| c.load(Ordering::Relaxed)) {
            let _ = child.kill();
            let _ = child.wait();
            break Err(CANCELED.to_string());
        }
        if let Ok(pbody) = std::fs::read_to_string(&prog)
            && let Some(pct) = parse_progress_pct(&pbody, dur_hint)
            && last_pct != Some(pct)
        {
            last_pct = Some(pct);
            on_progress(pct);
        }
        if let Ok(body) = std::fs::read_to_string(&out)
            && !body.trim().is_empty()
            && let Ok(v) = serde_json::from_str::<serde_json::Value>(&body)
        {
            break Ok(v);
        }
        match child.try_wait() {
            Ok(Some(st)) => {
                if cancel.is_some_and(|c| c.load(Ordering::Relaxed)) {
                    break Err(CANCELED.to_string());
                }
                // 退出瞬间结果文件可能刚落盘，再读最后一次。
                if let Ok(body) = std::fs::read_to_string(&out)
                    && !body.trim().is_empty()
                    && let Ok(v) = serde_json::from_str::<serde_json::Value>(&body)
                {
                    break Ok(v);
                }
                let err = std::fs::read_to_string(&errlog).unwrap_or_default();
                let tail: String = err.lines().rev().take(4).collect::<Vec<_>>().join(" / ");
                break Err(format!(
                    "转写失败（{}）：{tail}",
                    st.code()
                        .map(|c| c.to_string())
                        .unwrap_or_else(|| "已退出".into())
                ));
            }
            Ok(None) => {}
            Err(e) => break Err(format!("等待转写进程失败：{e}")),
        }
        if std::time::Instant::now() >= deadline {
            let _ = child.kill();
            break Err("转写超时（3600 秒没有产出结果）".into());
        }
        std::thread::sleep(std::time::Duration::from_millis(80));
    };
    let _ = std::fs::remove_file(&out);
    let _ = std::fs::remove_file(&prog);
    let _ = std::fs::remove_file(&errlog);
    let v = parsed?;
    let segs = v
        .as_array()
        .map(|a| {
            a.iter()
                .filter_map(|s| {
                    Some(Seg {
                        t: s.get("t")?.as_f64()?,
                        text: s.get("text")?.as_str()?.to_string(),
                    })
                })
                .collect()
        })
        .unwrap_or_default();
    Ok(segs)
}
/// 常驻识别脚本：一次载入模型，按目录里 `in-*.json` 请求逐个识别，
/// 结果写成 `res-*.json`（临时文件 + `os.replace` 原子落盘）。
/// 不用 stdin/stdout 管道：从 GUI 进程拉起 piped Python 在 Windows 上曾偶发卡死。
fn warm_script() -> &'static str {
    r#"
import sys, os, json, time, glob, re
model, lang, d = sys.argv[1], sys.argv[2], sys.argv[3]
err = open(os.path.join(d, "err.log"), "w", encoding="utf-8", buffering=1)
try:
    from faster_whisper import WhisperModel
    m = WhisperModel(model, device="cpu", compute_type="int8")
    kw = dict(vad_filter=True, beam_size=1, condition_on_previous_text=False)
    if lang and lang != "auto":
        kw["language"] = lang
    open(os.path.join(d, "ready"), "w").close()
    stop = os.path.join(d, "stop")
    while not os.path.exists(stop):
        files = glob.glob(os.path.join(d, "in-*.json"))
        if not files:
            time.sleep(0.02)
            continue
        files.sort(key=lambda p: int(re.search(r"in-(\d+)\.json$", p).group(1)))
        for p in files:
            if os.path.exists(stop):
                break
            try:
                with open(p, "r", encoding="utf-8") as f:
                    req = json.load(f)
                os.remove(p)
            except Exception as e:
                err.write("req: %r\n" % (e,))
                continue
            out = os.path.join(d, req["out"])
            try:
                res = []
                with open(req["wav"], "rb") as af:
                    segs, info = m.transcribe(af, **kw)
                for s in segs:
                    t = (s.text or "").strip()
                    if t:
                        res.append({"t": round(float(s.start), 3), "text": t})
            except Exception as e:
                err.write("asr: %r\n" % (e,))
                res = {"error": str(e)}
            tmp = out + ".tmp"
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump(res, f, ensure_ascii=False)
            os.replace(tmp, out)
except Exception:
    import traceback
    traceback.print_exc(file=err)
    open(os.path.join(d, "failed"), "w").close()
"#
}

struct Warm {
    dir: PathBuf,
    child: std::process::Child,
    seq: u64,
}

impl Warm {
    fn spawn(e: &Engine, model: &str, lang: &str) -> Option<Self> {
        let py = e.python.clone()?;
        let base = crate::store::dir().join("asr");
        let _ = std::fs::create_dir_all(&base);
        let sc = base.join("run_warm.py");
        if std::fs::read_to_string(&sc).ok().as_deref() != Some(warm_script()) {
            std::fs::write(&sc, warm_script()).ok()?;
        }
        let stamp = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let dir = base
            .join(format!("warm-{stamp}-{:?}", std::thread::current().id()))
            .to_string_lossy()
            .replace(['(', ')', ' '], "");
        let dir = PathBuf::from(dir);
        let _ = std::fs::create_dir_all(&dir);
        let errlog = dir.join("spawn-err.log");
        let errfile = std::fs::File::create(&errlog).ok()?;
        let mut cmd = crate::proc::hidden(&py);
        cmd.arg(&sc)
            .arg(model)
            .arg(lang)
            .arg(&dir)
            .env("HF_HUB_OFFLINE", "1")
            .env("PYTHONIOENCODING", "utf-8")
            .env("KMP_DUPLICATE_LIB_OK", "TRUE")
            .stdin(std::process::Stdio::null())
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::from(errfile));
        let mut child = cmd.spawn().ok()?;
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(45);
        loop {
            if dir.join("ready").exists() {
                break;
            }
            if dir.join("failed").exists() || matches!(child.try_wait(), Ok(Some(_))) {
                let _ = std::fs::remove_dir_all(&dir);
                return None;
            }
            if std::time::Instant::now() >= deadline {
                // 超时必须真正结束子进程再删目录：只写 stop 就 remove_dir_all 会留下
                // 已经结束等待但仍在后台加载模型的孤儿 Python。
                stop_warm_child(&mut child, &dir);
                let _ = std::fs::remove_dir_all(&dir);
                return None;
            }
            std::thread::sleep(std::time::Duration::from_millis(30));
        }
        Some(Self { dir, child, seq: 0 })
    }

    fn run(&mut self, wav: &Path) -> crate::error::AppResult<String> {
        self.seq += 1;
        let in_name = format!("in-{}.json", self.seq);
        let out_name = format!("res-{}.json", self.seq);
        let in_path = self.dir.join(&in_name);
        let tmp = self.dir.join(format!("{in_name}.tmp"));
        let body = serde_json::json!({
            "wav": wav.to_string_lossy(),
            "out": out_name,
        });
        std::fs::write(&tmp, serde_json::to_string(&body).unwrap_or_default())
            .map_err(|e| e.to_string())?;
        std::fs::rename(&tmp, &in_path).map_err(|e| e.to_string())?;
        let out_path = self.dir.join(&out_name);
        let deadline = std::time::Instant::now() + std::time::Duration::from_secs(120);
        loop {
            if let Ok(text) = std::fs::read_to_string(&out_path) {
                let _ = std::fs::remove_file(&out_path);
                let v: serde_json::Value =
                    serde_json::from_str(&text).map_err(|e| e.to_string())?;
                if let Some(err) = v.get("error").and_then(|x| x.as_str()) {
                    return Err(format!("识别失败：{err}").into());
                }
                let segs = v
                    .as_array()
                    .map(|a| {
                        a.iter()
                            .filter_map(|s| {
                                Some(Seg {
                                    t: s.get("t")?.as_f64()?,
                                    text: s.get("text")?.as_str()?.to_string(),
                                })
                            })
                            .collect::<Vec<_>>()
                    })
                    .unwrap_or_default();
                let parts: Vec<String> = segs
                    .into_iter()
                    .map(|s| s.text.trim().to_string())
                    .filter(|t| !t.is_empty())
                    .collect();
                return Ok(parts.join(" "));
            }
            if let Ok(Some(_)) = self.child.try_wait() {
                return Err("识别进程已退出".into());
            }
            if std::time::Instant::now() >= deadline {
                return Err("识别超时（120 秒没有产出结果）".into());
            }
            std::thread::sleep(std::time::Duration::from_millis(25));
        }
    }
}

/// 先给常驻进程 600ms 优雅退出（stop 文件），超时直接 kill + wait，再允许删目录。
fn stop_warm_child(child: &mut std::process::Child, dir: &Path) {
    let _ = std::fs::write(dir.join("stop"), "1");
    let deadline = std::time::Instant::now() + std::time::Duration::from_millis(600);
    loop {
        match child.try_wait() {
            Ok(Some(_)) => return,
            Ok(None) => {}
            Err(_) => break,
        }
        if std::time::Instant::now() >= deadline {
            break;
        }
        std::thread::sleep(std::time::Duration::from_millis(20));
    }
    let _ = child.kill();
    let _ = child.wait();
}

impl Drop for Warm {
    fn drop(&mut self) {
        // 加载模型慢时 600ms 内未必响应 stop：必须 kill + wait，不能丢下孤儿进程。
        stop_warm_child(&mut self.child, &self.dir);
        let _ = std::fs::remove_dir_all(&self.dir);
    }
}

/// 实时识别 / 精听刚才共用的识别入口。
///
/// `open` 只校验引擎；第一次 `run` 惰性启动一个常驻 Python 识别进程，模型只在启动时
/// 加载一次，后续窗口复用同一模型（桌面字幕每 2.5 秒一次滑窗，冷启动每次 4 秒会一直
/// 追不上采样）。常驻进程走目录文件收发请求，不碰 stdio 管道——以前管道方案在 Windows
/// GUI 进程里偶发卡在启动/等待。若常驻进程起不来或中途失败，自动回退到已验证可靠的
/// 一次性 `transcribe`，功能不会因此不可用。
pub struct LiveAsr {
    engine: Engine,
    model: String,
    lang: String,
    warm: Option<Warm>,
}

impl LiveAsr {
    pub fn open(e: &Engine, model: &str, lang: &str) -> crate::error::AppResult<Self> {
        if !e.ok || e.python.is_none() {
            return Err(e.why.clone().into());
        }
        Ok(Self {
            engine: e.clone(),
            model: model.to_string(),
            lang: lang.to_string(),
            warm: None,
        })
    }
}

impl LiveAsr {
    /// 跑一段 WAV，返回拼好的文本（空串表示这段没识别出词）。
    pub fn run(&mut self, wav: &Path) -> crate::error::AppResult<String> {
        if self.warm.is_none() {
            self.warm = Warm::spawn(&self.engine, &self.model, &self.lang);
        }
        if let Some(w) = self.warm.as_mut() {
            match w.run(wav) {
                Ok(text) => return Ok(text),
                Err(_) => {
                    // 常驻进程坏了就丢掉，本次立刻用一次性链路兜底。
                    self.warm = None;
                }
            }
        }
        let segs = transcribe(&self.engine, wav, &self.model, &self.lang, 0.0)?;
        let parts: Vec<String> = segs
            .into_iter()
            .map(|s| s.text.trim().to_string())
            .filter(|t| !t.is_empty())
            .collect();
        Ok(parts.join(" "))
    }
}
/// 16k 单声道 16bit PCM 的 WAV 字节（实时识别每段写临时文件喂 whisper）。
pub fn wav_bytes_16k(samples: &[i16]) -> Vec<u8> {
    let data_len = (samples.len() * 2) as u32;
    let mut out = Vec::with_capacity(44 + data_len as usize);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&(36 + data_len).to_le_bytes());
    out.extend_from_slice(b"WAVEfmt ");
    out.extend_from_slice(&16u32.to_le_bytes());
    out.extend_from_slice(&1u16.to_le_bytes()); // PCM
    out.extend_from_slice(&1u16.to_le_bytes()); // mono
    out.extend_from_slice(&16000u32.to_le_bytes());
    out.extend_from_slice(&32000u32.to_le_bytes());
    out.extend_from_slice(&2u16.to_le_bytes());
    out.extend_from_slice(&16u16.to_le_bytes());
    out.extend_from_slice(b"data");
    out.extend_from_slice(&data_len.to_le_bytes());
    for s in samples {
        out.extend_from_slice(&s.to_le_bytes());
    }
    out
}

/// 把远端音频落到本地（真壳是流式播，不落盘；离线转写得先有文件）。
pub fn fetch_audio(url: &str, id: &str) -> crate::error::AppResult<PathBuf> {
    crate::net::validate_url(url)?;
    let dir = crate::store::dir().join("asr");
    let _ = std::fs::create_dir_all(&dir);
    let ext = crate::net::audio_ext(url);
    let names = mt_core::hash::SafeStem::new(id);
    let path = dir.join(format!("{}.{ext}", names.canonical));
    let legacy = dir.join(format!("{}.{ext}", names.legacy));
    // 新名命中，或旧版缓存已可用，都直接复用。
    for candidate in [&path, &legacy] {
        if std::fs::metadata(candidate).map(|m| m.len()).unwrap_or(0) > 1024 {
            return Ok(candidate.clone());
        }
    }
    let resp = ureq::get(url)
        .timeout(std::time::Duration::from_secs(120))
        .call()
        .map_err(|e| format!("下载音频失败：{e}"))?;
    let max = crate::net::MAX_DOWNLOAD_BYTES;
    let _ = crate::net::checked_content_length(&resp, max, "音频")?;
    let tmp = path.with_extension(format!("{ext}.tmp"));
    let mut f = std::fs::File::create(&tmp).map_err(|e| e.to_string())?;
    use std::io::Read as _;
    let copied =
        std::io::copy(&mut resp.into_reader().take(max + 1), &mut f).map_err(|e| e.to_string())?;
    drop(f);
    if copied > max {
        let _ = std::fs::remove_file(&tmp);
        return Err(crate::net::too_large_error("音频", max).into());
    }
    if copied <= 1024 {
        let _ = std::fs::remove_file(&tmp);
        return Err("下载音频失败：文件为空或过小".into());
    }
    std::fs::rename(&tmp, &path).map_err(|e| e.to_string())?;
    if legacy != path {
        let _ = std::fs::remove_file(&legacy);
    }
    Ok(path)
}

/// 转写产物缓存路径（同一集的新命名与旧版净化名）。
fn cache_paths(id: &str) -> [PathBuf; 2] {
    let dir = crate::store::dir().join("asr");
    let names = mt_core::hash::SafeStem::new(id);
    [
        dir.join(format!("{}.json", names.canonical)),
        dir.join(format!("{}.json", names.legacy)),
    ]
}

/// 转写产物缓存（同一集不重复跑）。
pub fn cached_path(id: &str) -> PathBuf {
    cache_paths(id)[0].clone()
}

pub fn cache_exists(id: &str) -> bool {
    let [p, old] = cache_paths(id);
    p.exists() || (old != p && old.exists())
}

pub fn clear_cached(id: &str) {
    for p in cache_paths(id) {
        let _ = std::fs::remove_file(&p);
    }
}

pub fn load_cached(id: &str) -> Option<Vec<Seg>> {
    let [canonical, legacy] = cache_paths(id);
    let path = if canonical.exists() {
        canonical
    } else if legacy.exists() {
        legacy
    } else {
        canonical
    };
    let body = std::fs::read_to_string(path).ok()?;
    let v: serde_json::Value = serde_json::from_str(&body).ok()?;
    let segs: Vec<Seg> = v
        .as_array()?
        .iter()
        .filter_map(|s| {
            Some(Seg {
                t: s.get("t")?.as_f64()?,
                text: s.get("text")?.as_str()?.to_string(),
            })
        })
        .collect();
    // 空结果不是可用转写（旧版本会把 [] 落盘），当没有缓存处理
    if segs.is_empty() { None } else { Some(segs) }
}

pub fn store_cached(id: &str, segs: &[Seg]) {
    if segs.is_empty() {
        return;
    }
    let p = cached_path(id);
    if let Some(d) = p.parent() {
        let _ = std::fs::create_dir_all(d);
    }
    let arr: Vec<serde_json::Value> = segs
        .iter()
        .map(|s| serde_json::json!({ "t": s.t, "text": s.text }))
        .collect();
    if let Ok(s) = serde_json::to_string(&arr) {
        let _ = std::fs::write(p, s);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn progress_pct_prefers_reported_duration() {
        assert_eq!(parse_progress_pct(r#"{"at":15,"dur":60}"#, 0.), Some(25.0));
        assert_eq!(
            parse_progress_pct(r#"{"at":50,"dur":100}"#, 200.),
            Some(50.0)
        );
    }

    #[test]
    fn progress_pct_falls_back_to_hint_and_clamps() {
        assert_eq!(parse_progress_pct(r#"{"at":30,"dur":0}"#, 60.), Some(50.0));
        assert_eq!(parse_progress_pct(r#"{"at":80,"dur":60}"#, 0.), Some(100.0));
        assert_eq!(parse_progress_pct("not json", 60.), None);
        assert_eq!(parse_progress_pct(r#"{"at":1,"dur":0}"#, 0.), None);
    }

    #[test]
    fn canceled_error_is_distinguishable() {
        let e: crate::error::AppError = CANCELED.into();
        assert!(is_canceled(&e));
        assert!(e.to_string().contains(CANCELED));
        let other: crate::error::AppError = "转写失败".into();
        assert!(!is_canceled(&other));
    }

    #[test]
    fn wav_header_is_16k_mono_pcm() {
        let b = wav_bytes_16k(&[1, -1, 2]);
        assert_eq!(&b[..4], b"RIFF");
        assert_eq!(u32::from_le_bytes([b[24], b[25], b[26], b[27]]), 16000);
        assert_eq!(u16::from_le_bytes([b[22], b[23]]), 1);
        assert_eq!(u32::from_le_bytes([b[40], b[41], b[42], b[43]]), 6);
        assert_eq!(b.len(), 50);
    }

    #[test]
    #[allow(clippy::print_stdout)] // 手工跑 `--ignored --nocapture`，stdout 就是这个测试的产物
    fn engine_reports_reason() {
        let e = detect();
        println!("engine ok={} why={}", e.ok, e.why);
        if !e.ok {
            assert!(!e.why.is_empty());
        }
    }

    /// 真跑一次：`cargo test --lib asr_live -- --ignored --nocapture`
    /// 需要 `MYT_ASR_AUDIO` 指向一段人声 wav/mp3。
    #[test]
    #[ignore]
    #[allow(clippy::print_stdout)] // 手工跑 `--ignored --nocapture`，stdout 就是这个测试的产物
    fn asr_live() {
        let p = crate::probe::var("MYT_ASR_AUDIO").expect("设 MYT_ASR_AUDIO=<音频路径>");
        let e = detect();
        let segs = transcribe(&e, Path::new(&p), "small.en", "en", 0.).expect("转写失败");
        println!("segs = {:#?}", segs);
        assert!(!segs.is_empty());
    }

    /// 真跑整集转写并收集进度回调：`cargo test --lib asr_progress_live -- --ignored --nocapture`
    #[test]
    #[ignore]
    #[allow(clippy::print_stdout)]
    fn asr_progress_live() {
        let p = crate::probe::var("MYT_ASR_AUDIO").expect("设 MYT_ASR_AUDIO=<音频路径>");
        let e = detect();
        let model = std::env::var("MYT_ASR_MODEL").unwrap_or_else(|_| "base.en".into());
        let mut pcts: Vec<f32> = Vec::new();
        let segs = transcribe_ctl(
            Ctl {
                e: &e,
                audio: Path::new(&p),
                model: &model,
                lang: "en",
                max_secs: 0.,
                cancel: None,
                dur_hint: 0.,
            },
            |p| pcts.push(p),
        )
        .expect("转写失败");
        println!("progress = {pcts:?}, segs = {}", segs.len());
        assert!(!segs.is_empty());
        assert!(!pcts.is_empty(), "至少应收到运行阶段进度");
        assert!(pcts.windows(2).all(|w| w[0] <= w[1]), "进度不应回退");
    }

    /// 真跑一次并中途取消：`cargo test --lib asr_cancel_live -- --ignored --nocapture`
    #[test]
    #[ignore]
    #[allow(clippy::print_stdout)]
    fn asr_cancel_live() {
        let p = crate::probe::var("MYT_ASR_AUDIO").expect("设 MYT_ASR_AUDIO=<音频路径>");
        let e = detect();
        let model = std::env::var("MYT_ASR_MODEL").unwrap_or_else(|_| "small.en".into());
        let cancel = std::sync::Arc::new(AtomicBool::new(false));
        let c2 = cancel.clone();
        std::thread::spawn(move || {
            std::thread::sleep(std::time::Duration::from_millis(1500));
            c2.store(true, Ordering::Relaxed);
        });
        let t0 = std::time::Instant::now();
        let r = transcribe_ctl(
            Ctl {
                e: &e,
                audio: Path::new(&p),
                model: &model,
                lang: "en",
                max_secs: 0.,
                cancel: Some(cancel.as_ref()),
                dur_hint: 0.,
            },
            |_| {},
        );
        let err = r.expect_err("应当被取消");
        println!("canceled in {:?}: {err}", t0.elapsed());
        assert!(is_canceled(&err));
        assert!(t0.elapsed() < std::time::Duration::from_secs(20));
    }

    /// 真跑两次常驻识别：同一实例第二次应复用已加载模型。
    /// `cargo test --lib asr_warm -- --ignored --nocapture`
    #[test]
    #[ignore]
    #[allow(clippy::print_stdout)]
    fn asr_warm() {
        let p = crate::probe::var("MYT_ASR_AUDIO").expect("设 MYT_ASR_AUDIO=<音频路径>");
        let e = detect();
        let mut live = LiveAsr::open(&e, "small.en", "en").expect("引擎不可用");
        let t0 = std::time::Instant::now();
        let a = live.run(Path::new(&p)).expect("第一次识别失败");
        let t1 = t0.elapsed();
        let b = live.run(Path::new(&p)).expect("第二次识别失败");
        let t2 = t0.elapsed();
        println!("first={a:?} in {t1:?}; second={b:?} at {t2:?}");
        assert!(!a.is_empty());
        assert_eq!(a, b);
    }
}
