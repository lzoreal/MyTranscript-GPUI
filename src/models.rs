//! 本机识别模型清单与模型目录操作：1:1 对齐真壳 `apps/windows/src-tauri/src/models.rs`
//! 的 7 个内置模型、`model.json` 自定义模型、剩余空间、下载 / 删除 / 导入行为。
//!
//! 模型目录与真壳共用 `C:\ProgramData\MyTranscript\models`。所有磁盘扫描都走这里，
//! 页面只读 [`ModelState`] 缓存，避免 hover 每帧递归量目录。

use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

use crate::events::{AppEvent, DlMsg};

pub struct ModelSpec {
    pub id: &'static str,
    pub name: &'static str,
    pub desc: &'static str,
    pub repo: &'static str,
    pub kind: &'static str,
    pub bytes_hint: u64,
    pub license: &'static str,
    pub files: &'static [(&'static str, &'static str)],
}

pub const SPECS: [ModelSpec; 7] = [
    ModelSpec {
        id: "en-mini",
        name: "英文 · 迷你",
        desc: "约 41 MB · 最快，英文播客日常够用",
        repo: "csukuangfj/sherpa-onnx-streaming-zipformer-en-20M-2023-02-17",
        kind: "transducer",
        bytes_hint: 43_000_000,
        license: "Apache-2.0",
        files: &[
            ("encoder-epoch-99-avg-1.int8.onnx", "encoder.onnx"),
            ("decoder-epoch-99-avg-1.int8.onnx", "decoder.onnx"),
            ("joiner-epoch-99-avg-1.int8.onnx", "joiner.onnx"),
            ("tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "en-standard",
        name: "英文 · 标准",
        desc: "约 69 MB · 比迷你准，口音和背景噪声更稳",
        repo: "csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26",
        kind: "transducer",
        bytes_hint: 72_000_000,
        license: "Apache-2.0",
        files: &[
            (
                "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "encoder.onnx",
            ),
            (
                "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "decoder.onnx",
            ),
            (
                "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "joiner.onnx",
            ),
            ("tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "en-large",
        name: "英文 · 大",
        desc: "约 253 MB · 精度最高，机器较慢时会跟不上实时",
        repo: "csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26",
        kind: "transducer",
        bytes_hint: 265_000_000,
        license: "Apache-2.0",
        files: &[
            (
                "encoder-epoch-99-avg-1-chunk-16-left-128.onnx",
                "encoder.onnx",
            ),
            (
                "decoder-epoch-99-avg-1-chunk-16-left-128.onnx",
                "decoder.onnx",
            ),
            (
                "joiner-epoch-99-avg-1-chunk-16-left-128.onnx",
                "joiner.onnx",
            ),
            ("tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "zh-en",
        name: "中英 · 双语",
        desc: "约 189 MB · 中文播客或中英混说时用",
        repo: "csukuangfj/sherpa-onnx-streaming-zipformer-bilingual-zh-en-2023-02-20",
        kind: "transducer",
        bytes_hint: 198_000_000,
        license: "Apache-2.0",
        files: &[
            ("encoder-epoch-99-avg-1.int8.onnx", "encoder.onnx"),
            ("decoder-epoch-99-avg-1.int8.onnx", "decoder.onnx"),
            ("joiner-epoch-99-avg-1.int8.onnx", "joiner.onnx"),
            ("tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "whisper-tiny-en",
        name: "英文 · Whisper Tiny（离线）",
        desc: "约 99 MB · 整集离线，弱机/快速档",
        repo: "csukuangfj/sherpa-onnx-whisper-tiny.en",
        kind: "whisper",
        bytes_hint: 104_000_000,
        license: "MIT（OpenAI Whisper 权重）",
        files: &[
            ("tiny.en-encoder.int8.onnx", "encoder.onnx"),
            ("tiny.en-decoder.int8.onnx", "decoder.onnx"),
            ("tiny.en-tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "whisper-base-en",
        name: "英文 · Whisper Base（离线）",
        desc: "约 153 MB · 整集离线默认，精度与速度平衡",
        repo: "csukuangfj/sherpa-onnx-whisper-base.en",
        kind: "whisper",
        bytes_hint: 160_000_000,
        license: "MIT（OpenAI Whisper 权重）",
        files: &[
            ("base.en-encoder.int8.onnx", "encoder.onnx"),
            ("base.en-decoder.int8.onnx", "decoder.onnx"),
            ("base.en-tokens.txt", "tokens.txt"),
        ],
    },
    ModelSpec {
        id: "whisper-small-en",
        name: "英文 · Whisper Small（离线）",
        desc: "约 358 MB · 整集离线高精度，较慢",
        repo: "csukuangfj/sherpa-onnx-whisper-small.en",
        kind: "whisper",
        bytes_hint: 375_000_000,
        license: "MIT（OpenAI Whisper 权重）",
        files: &[
            ("small.en-encoder.int8.onnx", "encoder.onnx"),
            ("small.en-decoder.int8.onnx", "decoder.onnx"),
            ("small.en-tokens.txt", "tokens.txt"),
        ],
    },
];

const MIRRORS: [&str; 2] = ["https://hf-mirror.com/", "https://huggingface.co/"];

/// 一张模型卡片的数据（`list_models()` 的 UI 投影）。
#[derive(Clone, Debug)]
pub struct ModelView {
    pub id: String,
    pub name: String,
    pub desc: String,
    pub kind: String,
    pub license: String,
    pub source: String,
    pub installed: bool,
    pub bytes: u64,
    /// 未安装目录里残留的 `.part` 分片总字节；>0 时可显示「已下载 X，可续传」。
    pub part_bytes: u64,
    pub custom: bool,
}

/// 运行时缓存：模型清单 / 剩余空间 / 在飞下载，挂在 `Runtime` 上（不落盘）。
#[derive(Default)]
pub struct ModelState {
    pub loaded: bool,
    pub cards: Vec<ModelView>,
    pub free: Option<u64>,
    /// (模型 id, 已收字节, 总字节)
    pub dl: Option<(String, u64, u64)>,
    pub cancel: Option<(String, Arc<AtomicBool>)>,
    /// 「下载并使用」点出来的，下载完成后切到该档
    pub pending_pick: Option<String>,
}

pub fn root() -> PathBuf {
    crate::settings::model_root()
}

pub fn spec(id: &str) -> Option<&'static ModelSpec> {
    SPECS.iter().find(|s| s.id == id)
}

pub fn source_of(spec: &ModelSpec) -> String {
    format!("https://huggingface.co/{}", spec.repo)
}

pub fn dir_bytes(dir: &Path) -> u64 {
    crate::settings::dir_size(dir)
}

/// 下载中断留下的 `.part` 分片总量（对齐真壳 `model.part_bytes`）。
pub fn part_bytes(dir: &Path) -> u64 {
    let Ok(rd) = std::fs::read_dir(dir) else {
        return 0;
    };
    rd.flatten()
        .filter_map(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            if !name.ends_with(".part") {
                return None;
            }
            let meta = e.metadata().ok()?;
            meta.is_file().then_some(meta.len())
        })
        .sum()
}

pub fn installed(dir: &Path) -> bool {
    let nonempty = |name: &str| {
        std::fs::metadata(dir.join(name))
            .map(|m| m.is_file() && m.len() > 0)
            .unwrap_or(false)
    };
    nonempty("encoder.onnx") && nonempty("decoder.onnx") && nonempty("tokens.txt")
}

pub fn fmt_bytes(bytes: u64) -> String {
    const MB: u64 = 1024 * 1024;
    const GB: u64 = 1024 * MB;
    if bytes >= GB {
        format!("{:.1} GB", bytes as f64 / GB as f64)
    } else if bytes >= MB {
        format!("{} MB", (bytes + MB / 2) / MB)
    } else if bytes >= 1024 {
        format!("{} KB", (bytes + 512) / 1024)
    } else {
        format!("{bytes} B")
    }
}

pub fn free_text(free: Option<u64>) -> Option<String> {
    free.map(|b| format!("剩余空间 {}", fmt_bytes(b)))
}

/// 读取模型根所在分区的可用空间（Windows `GetDiskFreeSpaceExW`）。
#[cfg(windows)]
pub fn free_bytes() -> Option<u64> {
    use std::os::windows::ffi::OsStrExt;
    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn GetDiskFreeSpaceExW(
            lpdirectoryname: *const u16,
            lpfreebytesavailabletocaller: *mut u64,
            lptotalnumberofbytes: *mut u64,
            lptotalnumberoffreebytes: *mut u64,
        ) -> i32;
    }
    let mut root_dir = root();
    if !root_dir.exists() {
        root_dir = PathBuf::from("C:\\");
    }
    let mut wide: Vec<u16> = root_dir.as_os_str().encode_wide().collect();
    wide.push(0);
    let mut free = 0u64;
    // SAFETY: `wide` 是以 NUL 结尾的 UTF-16 路径，`free` 是有效的可写 u64；
    // 其余两个出参传 null，API 不会通过它们写入。
    let ok = unsafe {
        GetDiskFreeSpaceExW(
            wide.as_ptr(),
            &mut free,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
        )
    };
    if ok != 0 { Some(free) } else { None }
}

#[cfg(not(windows))]
pub fn free_bytes() -> Option<u64> {
    None
}

/// 内置 7 档 + 根目录里带 `model.json` 的导入模型。
pub fn list() -> Vec<ModelView> {
    let root = root();
    let mut out = Vec::new();
    for spec in SPECS.iter() {
        let dir = root.join(spec.id);
        let bytes = dir_bytes(&dir);
        out.push(ModelView {
            id: spec.id.to_string(),
            name: spec.name.to_string(),
            desc: spec.desc.to_string(),
            kind: spec.kind.to_string(),
            license: spec.license.to_string(),
            source: source_of(spec),
            installed: installed(&dir),
            bytes,
            part_bytes: part_bytes(&dir),
            custom: false,
        });
    }
    let known: Vec<&str> = SPECS.iter().map(|s| s.id).collect();
    if let Ok(rd) = std::fs::read_dir(&root) {
        let mut customs = Vec::new();
        for e in rd.flatten() {
            let dir = e.path();
            if !dir.is_dir() {
                continue;
            }
            let id = e.file_name().to_string_lossy().to_string();
            if known.contains(&id.as_str()) {
                continue;
            }
            let Ok(text) = std::fs::read_to_string(dir.join("model.json")) else {
                continue;
            };
            let Ok(v) = serde_json::from_str::<serde_json::Value>(&text) else {
                continue;
            };
            let get = |k: &str| v.get(k).and_then(|x| x.as_str()).unwrap_or("").to_string();
            let name = match get("name") {
                s if !s.is_empty() => s,
                _ => id.clone(),
            };
            let kind = match get("type") {
                s if !s.is_empty() => s,
                _ => "transducer".to_string(),
            };
            customs.push(ModelView {
                id,
                name,
                desc: "本地导入".to_string(),
                kind,
                license: match get("license") {
                    s if !s.is_empty() => s,
                    _ => "未知（用户自备）".to_string(),
                },
                source: match get("source") {
                    s if !s.is_empty() => s,
                    _ => "本地导入".to_string(),
                },
                installed: installed(&dir),
                bytes: dir_bytes(&dir),
                part_bytes: part_bytes(&dir),
                custom: true,
            });
        }
        customs.sort_by(|a, b| a.id.cmp(&b.id));
        out.extend(customs);
    }
    out
}

fn slugify(name: &str) -> String {
    let mut out = String::new();
    for ch in name.chars().take(24) {
        let lower = ch.to_ascii_lowercase();
        if lower.is_ascii_alphanumeric() {
            out.push(lower);
        } else if !out.ends_with('-') {
            out.push('-');
        }
    }
    let trimmed = out.trim_matches('-').to_string();
    if trimmed.is_empty() {
        "imported".to_string()
    } else {
        trimmed
    }
}

/// 导入本地 sherpa-onnx 模型目录：要求 tokens.txt + encoder/decoder（可选 joiner），
/// 规范化文件名为 encoder.onnx 等，写到模型根下新目录并补 model.json。
pub fn import_dir(src: &Path) -> Result<(String, String), String> {
    if !src.is_dir() {
        return Err(format!("不是文件夹：{}", src.display()));
    }
    if !src.join("tokens.txt").is_file() {
        return Err("文件夹里没有 tokens.txt，这不像 sherpa-onnx 模型".into());
    }
    let mut found: Vec<(String, String)> = Vec::new();
    if let Ok(rd) = std::fs::read_dir(src) {
        for e in rd.flatten() {
            let name = e.file_name().to_string_lossy().to_string();
            let low = name.to_ascii_lowercase();
            if !low.ends_with(".onnx") {
                continue;
            }
            let slot = if low.contains("encoder") {
                "encoder"
            } else if low.contains("decoder") {
                "decoder"
            } else if low.contains("joiner") {
                "joiner"
            } else {
                continue;
            };
            let int8 = low.contains(".int8.");
            match found.iter().position(|(s, _)| s == slot) {
                Some(i) if int8 && !found[i].1.to_ascii_lowercase().contains(".int8.") => {
                    found[i] = (slot.to_string(), name);
                }
                Some(_) => {}
                None => found.push((slot.to_string(), name)),
            }
        }
    }
    let pick = |slot: &str| {
        found
            .iter()
            .find(|(s, _)| s == slot)
            .map(|(_, n)| n.clone())
    };
    let encoder = pick("encoder").ok_or("文件夹里没有 encoder*.onnx")?;
    let decoder = pick("decoder").ok_or("文件夹里没有 decoder*.onnx")?;
    let joiner = pick("joiner");
    let folder = src
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_else(|| "imported".to_string());
    let root = root();
    std::fs::create_dir_all(&root).map_err(|e| format!("创建模型目录失败：{e}"))?;
    let base = slugify(&folder);
    let mut id = base.clone();
    let mut n = 2;
    while root.join(&id).exists() {
        id = format!("{base}-{n}");
        n += 1;
    }
    let dest = root.join(&id);
    std::fs::create_dir_all(&dest).map_err(|e| format!("创建模型目录失败：{e}"))?;
    let copy = |from: &str, to: &str| -> Result<(), String> {
        std::fs::copy(src.join(from), dest.join(to))
            .map(|_| ())
            .map_err(|e| format!("复制 {from} 失败：{e}"))
    };
    let res = (|| -> Result<(), String> {
        copy(&encoder, "encoder.onnx")?;
        copy(&decoder, "decoder.onnx")?;
        if let Some(j) = joiner.as_deref() {
            copy(j, "joiner.onnx")?;
        }
        copy("tokens.txt", "tokens.txt")?;
        let manifest = serde_json::json!({
            "name": folder,
            "type": "transducer",
            "source": "本地导入",
            "license": "未知（用户自备）",
        });
        std::fs::write(dest.join("model.json"), manifest.to_string())
            .map_err(|e| format!("写入 model.json 失败：{e}"))?;
        Ok(())
    })();
    if let Err(e) = res {
        let _ = std::fs::remove_dir_all(&dest);
        return Err(e);
    }
    Ok((id, folder))
}

pub fn remove_dir(id: &str) -> Result<(), String> {
    if id.is_empty()
        || !id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        return Err(format!("非法的模型标识：{id}"));
    }
    let root = root();
    let dir = root.join(id);
    if !dir.starts_with(&root) || !dir.is_dir() {
        return Err(format!("模型不存在：{id}"));
    }
    std::fs::remove_dir_all(&dir).map_err(|e| format!("删除模型失败：{e}"))
}

/// 后台线程入口：按清单下载缺失文件（先 hf-mirror 再 huggingface），写完 model.json。
pub fn download(
    id: &str,
    cancel: Arc<AtomicBool>,
    tx: std::sync::mpsc::Sender<AppEvent>,
) -> Result<u64, String> {
    let spec = spec(id).ok_or_else(|| format!("未知模型：{id}"))?;
    let dir = root().join(spec.id);
    std::fs::create_dir_all(&dir).map_err(|e| format!("创建模型目录失败：{e}"))?;
    let mut done = 0u64;
    for (_, local) in spec.files {
        let p = dir.join(local);
        if std::fs::metadata(&p).map(|m| m.len() > 0).unwrap_or(false) {
            done += std::fs::metadata(&p).map(|m| m.len()).unwrap_or(0);
        }
    }
    let total = spec.bytes_hint.max(done);
    let agent = ureq::AgentBuilder::new()
        .timeout(std::time::Duration::from_secs(900))
        .user_agent("gpui-probe/0.1")
        .build();
    for (remote, local) in spec.files {
        let target = dir.join(local);
        if std::fs::metadata(&target)
            .map(|m| m.len() > 0)
            .unwrap_or(false)
        {
            continue;
        }
        let part = target.with_file_name(format!("{local}.part"));
        let mut last_err = String::from("没有可用的下载镜像");
        let mut ok = false;
        for base in MIRRORS {
            if cancel.load(Ordering::SeqCst) {
                // 取消不删 .part：保留已下载进度，下次可续传。
                return Err("已取消下载".into());
            }
            let url = format!("{base}{}/resolve/main/{remote}", spec.repo);
            match fetch_to_part(&agent, &url, &part, &cancel, &tx, id, &mut done, total) {
                Ok(_total) => {
                    if target.exists() {
                        let _ = std::fs::remove_file(&target);
                    }
                    if let Err(e) = std::fs::rename(&part, &target) {
                        return Err(format!("重命名模型文件失败：{e}"));
                    }
                    ok = true;
                    break;
                }
                Err(e) if e == "已取消下载" => {
                    return Err(e);
                }
                Err(e) => {
                    // 网络失败也保留 .part，换镜像/下次继续按 Range 续传。
                    last_err = e;
                }
            }
        }
        if !ok {
            return Err(last_err);
        }
    }
    let manifest = serde_json::json!({
        "name": spec.name,
        "type": spec.kind,
        "source": source_of(spec),
        "license": spec.license,
    });
    let _ = std::fs::write(dir.join("model.json"), manifest.to_string());
    Ok(done)
}

#[allow(clippy::too_many_arguments)]
fn fetch_to_part(
    agent: &ureq::Agent,
    url: &str,
    part: &Path,
    cancel: &Arc<AtomicBool>,
    tx: &std::sync::mpsc::Sender<AppEvent>,
    id: &str,
    done: &mut u64,
    total: u64,
) -> Result<u64, String> {
    let mut existing = std::fs::metadata(part).map(|m| m.len()).unwrap_or(0);
    let call = |from: u64| -> Result<ureq::Response, Box<ureq::Error>> {
        let req = agent.get(url);
        let req = if from > 0 {
            req.set("Range", &format!("bytes={from}-"))
        } else {
            req
        };
        req.call().map_err(Box::new)
    };
    let resp = match call(existing) {
        Ok(r) => r,
        Err(e) if existing > 0 && matches!(e.as_ref(), ureq::Error::Status(416, _)) => {
            // 分片已不被服务端接受：丢弃后从头下载。
            let _ = std::fs::remove_file(part);
            existing = 0;
            call(0).map_err(|e| e.to_string())?
        }
        Err(e) => return Err(e.to_string()),
    };
    // 服务端忽略 Range 返回 200 时只能从头来；206 才追加到已有 .part。
    let ranged = existing > 0 && resp.status() == 206;
    let mut f = if ranged {
        std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(part)
            .map_err(|e| e.to_string())?
    } else {
        existing = 0;
        std::fs::File::create(part).map_err(|e| e.to_string())?
    };
    let mut rdr = resp.into_reader();
    let mut buf = vec![0u8; 65536];
    let mut got = 0u64;
    let mut mark = 0u64;
    loop {
        if cancel.load(Ordering::SeqCst) {
            return Err("已取消下载".into());
        }
        let n = rdr.read(&mut buf).map_err(|e| e.to_string())?;
        if n == 0 {
            break;
        }
        f.write_all(&buf[..n]).map_err(|e| e.to_string())?;
        got += n as u64;
        if got - mark >= 262_144 {
            mark = got;
            let _ = tx.send(AppEvent::Model {
                id: id.to_string(),
                msg: DlMsg::Progress(*done + existing + got, total.max(*done + existing + got)),
            });
        }
    }
    let file_size = existing + got;
    if file_size == 0 {
        let _ = std::fs::remove_file(part);
        return Err("下载内容为空".into());
    }
    *done += file_size;
    let _ = tx.send(AppEvent::Model {
        id: id.to_string(),
        msg: DlMsg::Progress(*done, total.max(*done)),
    });
    Ok(file_size)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn catalog_matches_real_shell_order() {
        let ids: Vec<&str> = SPECS.iter().map(|s| s.id).collect();
        assert_eq!(
            ids,
            [
                "en-mini",
                "en-standard",
                "en-large",
                "zh-en",
                "whisper-tiny-en",
                "whisper-base-en",
                "whisper-small-en"
            ]
        );
        assert_eq!(SPECS[0].name, "英文 · 迷你");
        assert_eq!(SPECS[1].name, "英文 · 标准");
        assert_eq!(SPECS[2].name, "英文 · 大");
        assert!(SPECS.iter().all(|s| !s.files.is_empty()));
    }

    #[test]
    fn bytes_format_like_shell() {
        assert_eq!(fmt_bytes(41_600_000), "40 MB");
        assert_eq!(fmt_bytes(43_000_000), "41 MB");
        assert_eq!(fmt_bytes(1024 * 1024 * 1024), "1.0 GB");
        assert_eq!(fmt_bytes(153 * 1024 * 1024), "153 MB");
    }

    #[test]
    fn slug_keeps_ascii_and_collapses_separators() {
        assert_eq!(slugify("My Model / v2"), "my-model-v2");
        assert_eq!(slugify("中文"), "imported");
    }

    fn serve_once(
        response: &'static str,
    ) -> (
        String,
        std::sync::Arc<std::sync::Mutex<String>>,
        std::thread::JoinHandle<()>,
    ) {
        use std::io::{Read, Write};
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let seen = std::sync::Arc::new(std::sync::Mutex::new(String::new()));
        let seen2 = seen.clone();
        let handle = std::thread::spawn(move || {
            let (mut s, _) = listener.accept().unwrap();
            let mut buf = [0u8; 4096];
            let n = s.read(&mut buf).unwrap_or(0);
            *seen2.lock().unwrap() = String::from_utf8_lossy(&buf[..n]).into_owned();
            let _ = s.write_all(response.as_bytes());
            let _ = s.flush();
        });
        (format!("http://{addr}/model"), seen, handle)
    }

    #[test]
    fn part_bytes_sums_partial_files_only() {
        let dir = std::env::temp_dir().join(format!("myt-model-part-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        assert_eq!(part_bytes(&dir), 0);
        std::fs::write(dir.join("encoder.onnx"), b"done").unwrap();
        std::fs::write(dir.join("decoder.onnx.part"), b"12345").unwrap();
        std::fs::write(dir.join("tokens.txt.part"), b"678").unwrap();
        assert_eq!(part_bytes(&dir), 8);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn fetch_to_part_resumes_with_range_and_handles_200_fallback() {
        let dir = std::env::temp_dir().join(format!("myt-model-resume-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let agent = ureq::AgentBuilder::new().build();
        let (tx, _rx) = std::sync::mpsc::channel();
        let cancel = Arc::new(AtomicBool::new(false));

        let part = dir.join("m.bin.part");
        std::fs::write(&part, b"0123").unwrap();
        let (url, seen, handle) = serve_once(
            "HTTP/1.1 206 Partial Content\r\nContent-Length: 6\r\nContent-Range: bytes 4-9/10\r\nConnection: close\r\n\r\n456789",
        );
        let mut done = 10;
        let size = fetch_to_part(&agent, &url, &part, &cancel, &tx, "m", &mut done, 20).unwrap();
        handle.join().unwrap();
        assert_eq!(size, 10);
        assert_eq!(done, 20);
        assert_eq!(std::fs::read_to_string(&part).unwrap(), "0123456789");
        assert!(
            seen.lock()
                .unwrap()
                .to_ascii_lowercase()
                .contains("range: bytes=4-"),
            "有分片时必须带 Range 请求续传"
        );

        // 服务端忽略 Range 返回 200：从头覆盖，不能把整份内容追加到旧分片后面。
        std::fs::write(&part, b"old").unwrap();
        let (url, _seen, handle) = serve_once(
            "HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\nabcdefghij",
        );
        let mut done = 0;
        let size = fetch_to_part(&agent, &url, &part, &cancel, &tx, "m", &mut done, 10).unwrap();
        handle.join().unwrap();
        assert_eq!(size, 10);
        assert_eq!(std::fs::read_to_string(&part).unwrap(), "abcdefghij");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
