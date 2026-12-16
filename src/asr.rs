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
    v.push(PathBuf::from(
        r"C:\Users\游梦\AppData\Local\Programs\Python\Python310\python.exe",
    ));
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
        let out = std::process::Command::new(&py)
            .args([
                "-c",
                "import faster_whisper,sys;print(faster_whisper.__version__)",
            ])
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
audio, model, lang, maxs, out = sys.argv[1], sys.argv[2], sys.argv[3], float(sys.argv[4]), sys.argv[5]
from faster_whisper import WhisperModel
m = WhisperModel(model, device="cpu", compute_type="int8")
kw = dict(vad_filter=True, beam_size=1, condition_on_previous_text=False)
if lang and lang != "auto":
    kw["language"] = lang
segs, info = m.transcribe(audio, **kw)
res = []
for s in segs:
    if maxs > 0 and s.start > maxs:
        break
    t = (s.text or "").strip()
    if t:
        res.append({"t": round(float(s.start), 3), "text": t})
json.dump(res, open(out, "w", encoding="utf-8"), ensure_ascii=False)
print(len(res))
"#
}

/// 真跑一次转写。`max_secs<=0` 表示整集。
pub fn transcribe(
    e: &Engine,
    audio: &Path,
    model: &str,
    lang: &str,
    max_secs: f64,
) -> crate::error::AppResult<Vec<Seg>> {
    let Some(py) = e.python.as_ref() else {
        return Err(e.why.clone().into());
    };
    let dir = crate::store::dir().join("asr");
    let _ = std::fs::create_dir_all(&dir);
    let sc = dir.join("run_transcribe.py");
    if std::fs::read_to_string(&sc).ok().as_deref() != Some(script()) {
        std::fs::write(&sc, script()).map_err(|e| e.to_string())?;
    }
    let out = dir.join(format!(
        "out-{}.json",
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0)
    ));
    let mut cmd = std::process::Command::new(py);
    cmd.arg(&sc)
        .arg(audio)
        .arg(model)
        .arg(lang)
        .arg(format!("{max_secs}"))
        .arg(&out)
        .env("HF_HUB_OFFLINE", "1")
        .env("PYTHONIOENCODING", "utf-8")
        .env("KMP_DUPLICATE_LIB_OK", "TRUE");
    #[cfg(windows)]
    {
        // 别弹出黑窗
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000);
    }
    let res = cmd.output().map_err(|e| format!("起不来 Python：{e}"))?;
    if !res.status.success() {
        // 失败时 Python 可能已经写了个空结果 `out-*.json`，不删就会一直堆在 `asr/` 里。
        let _ = std::fs::remove_file(&out);
        let err = String::from_utf8_lossy(&res.stderr);
        let tail: String = err.lines().rev().take(4).collect::<Vec<_>>().join(" / ");
        return Err(format!("转写失败：{tail}").into());
    }
    let body = match std::fs::read_to_string(&out) {
        Ok(b) => b,
        Err(e) => {
            let _ = std::fs::remove_file(&out);
            return Err(e.to_string().into());
        }
    };
    let _ = std::fs::remove_file(&out);
    let v: serde_json::Value =
        serde_json::from_str(&body).map_err(|e| format!("结果不是 JSON：{e}"))?;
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

fn live_script() -> &'static str {
    r#"
import sys, json
model, lang = sys.argv[1], sys.argv[2]
from faster_whisper import WhisperModel
m = WhisperModel(model, device="cpu", compute_type="int8")
print("READY", flush=True)
kw = dict(vad_filter=True, beam_size=1, condition_on_previous_text=False)
if lang and lang != "auto":
    kw["language"] = lang
for line in sys.stdin:
    p = line.strip()
    if not p or p == "QUIT":
        break
    try:
        segs, info = m.transcribe(p, **kw)
        res = [{"t": round(float(s.start), 3), "text": (s.text or "").strip()} for s in segs if (s.text or "").strip()]
        print(json.dumps(res, ensure_ascii=False), flush=True)
    except Exception as e:
        print("ERR:" + str(e).replace("\n", " "), flush=True)
"#
}

/// 实时识别常驻进程：模型只加载一次，之后每段 WAV 只做一次推理（不像整集转写每次冷启动）。
pub struct LiveAsr {
    child: std::process::Child,
    stdin: std::process::ChildStdin,
    stdout: std::io::BufReader<std::process::ChildStdout>,
}

impl LiveAsr {
    pub fn open(e: &Engine, model: &str, lang: &str) -> crate::error::AppResult<Self> {
        use std::io::{BufRead, BufReader};
        use std::process::Stdio;
        let Some(py) = e.python.as_ref() else {
            return Err(e.why.clone().into());
        };
        let dir = crate::store::dir().join("asr");
        let _ = std::fs::create_dir_all(&dir);
        let sc = dir.join("run_live.py");
        if std::fs::read_to_string(&sc).ok().as_deref() != Some(live_script()) {
            std::fs::write(&sc, live_script()).map_err(|e| e.to_string())?;
        }
        let mut cmd = std::process::Command::new(py);
        cmd.arg("-u")
            .arg(&sc)
            .arg(model)
            .arg(lang)
            .env("HF_HUB_OFFLINE", "1")
            .env("PYTHONIOENCODING", "utf-8")
            .env("KMP_DUPLICATE_LIB_OK", "TRUE")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null());
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x0800_0000);
        }
        let mut child = cmd
            .spawn()
            .map_err(|e| format!("起不来实时识别进程：{e}"))?;
        let stdin = child.stdin.take().ok_or("实时识别进程没有 stdin")?;
        let stdout = child.stdout.take().ok_or("实时识别进程没有 stdout")?;
        let mut reader = BufReader::new(stdout);
        let mut first = String::new();
        reader
            .read_line(&mut first)
            .map_err(|e| format!("实时识别进程启动失败：{e}"))?;
        if first.trim() != "READY" {
            let _ = child.kill();
            let _ = child.wait();
            return Err(format!("实时识别进程没就绪：{}", first.trim()).into());
        }
        Ok(Self {
            child,
            stdin,
            stdout: reader,
        })
    }
}

impl LiveAsr {
    /// 跑一段 WAV，返回拼好的文本（空串表示这段没识别出词）。
    pub fn run(&mut self, wav: &Path) -> crate::error::AppResult<String> {
        use std::io::{BufRead, Write};
        let line = format!("{}\n", wav.to_string_lossy());
        self.stdin
            .write_all(line.as_bytes())
            .and_then(|_| self.stdin.flush())
            .map_err(|e| format!("实时识别进程写入失败：{e}"))?;
        let mut out = String::new();
        self.stdout
            .read_line(&mut out)
            .map_err(|e| format!("实时识别进程读取失败：{e}"))?;
        let t = out.trim();
        if let Some(msg) = t.strip_prefix("ERR:") {
            return Err(format!("实时识别失败：{msg}").into());
        }
        let v: serde_json::Value =
            serde_json::from_str(t).map_err(|e| format!("实时识别结果不是 JSON：{e}"))?;
        let mut parts = Vec::new();
        if let Some(arr) = v.as_array() {
            for s in arr {
                if let Some(text) = s.get("text").and_then(|x| x.as_str())
                    && !text.trim().is_empty()
                {
                    parts.push(text.trim().to_string());
                }
            }
        }
        Ok(parts.join(" "))
    }
}

impl Drop for LiveAsr {
    fn drop(&mut self) {
        use std::io::Write;
        let _ = self.stdin.write_all(b"QUIT\n");
        let _ = self.stdin.flush();
        let _ = self.child.kill();
        let _ = self.child.wait();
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
    let dir = crate::store::dir().join("asr");
    let _ = std::fs::create_dir_all(&dir);
    let ext = url
        .split('?')
        .next()
        .and_then(|u| u.rsplit('.').next())
        .filter(|e| e.len() <= 4)
        .unwrap_or("mp3");
    let safe: String = id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { '_' })
        .take(64)
        .collect();
    let path = dir.join(format!("{safe}.{ext}"));
    if std::fs::metadata(&path).map(|m| m.len()).unwrap_or(0) > 1024 {
        return Ok(path);
    }
    let resp = ureq::get(url)
        .timeout(std::time::Duration::from_secs(120))
        .call()
        .map_err(|e| format!("下载音频失败：{e}"))?;
    let mut f = std::fs::File::create(&path).map_err(|e| e.to_string())?;
    std::io::copy(&mut resp.into_reader(), &mut f).map_err(|e| e.to_string())?;
    Ok(path)
}

/// 转写产物缓存（同一集不重复跑）。
pub fn cached_path(id: &str) -> PathBuf {
    let safe: String = id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() { c } else { '_' })
        .take(64)
        .collect();
    crate::store::dir().join("asr").join(format!("{safe}.json"))
}

pub fn load_cached(id: &str) -> Option<Vec<Seg>> {
    let body = std::fs::read_to_string(cached_path(id)).ok()?;
    let v: serde_json::Value = serde_json::from_str(&body).ok()?;
    Some(
        v.as_array()?
            .iter()
            .filter_map(|s| {
                Some(Seg {
                    t: s.get("t")?.as_f64()?,
                    text: s.get("text")?.as_str()?.to_string(),
                })
            })
            .collect(),
    )
}

pub fn store_cached(id: &str, segs: &[Seg]) {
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
}
