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
use std::sync::OnceLock;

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

/// 探测一次（进程内缓存）：Python 3.10 + faster-whisper。
pub fn engine() -> &'static Engine {
    static E: OnceLock<Engine> = OnceLock::new();
    E.get_or_init(|| {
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
    })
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
    audio: &Path,
    model: &str,
    lang: &str,
    max_secs: f64,
) -> Result<Vec<Seg>, String> {
    let e = engine();
    let Some(py) = e.python.as_ref() else {
        return Err(e.why.clone());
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
        let err = String::from_utf8_lossy(&res.stderr);
        let tail: String = err.lines().rev().take(4).collect::<Vec<_>>().join(" / ");
        return Err(format!("转写失败：{tail}"));
    }
    let body = std::fs::read_to_string(&out).map_err(|e| e.to_string())?;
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

/// 把远端音频落到本地（真壳是流式播，不落盘；离线转写得先有文件）。
pub fn fetch_audio(url: &str, id: &str) -> Result<PathBuf, String> {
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
    #[allow(clippy::print_stdout)] // 手工跑 `--ignored --nocapture`，stdout 就是这个测试的产物
    fn engine_reports_reason() {
        let e = engine();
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
        let segs = transcribe(Path::new(&p), "small.en", "en", 0.).expect("转写失败");
        println!("segs = {:#?}", segs);
        assert!(!segs.is_empty());
    }
}
