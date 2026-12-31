//! 视频/媒体探测与抽帧（nshm `MediaVideo`）：元数据是纯 Rust 解析；
//! 单帧提取调用本机 ffmpeg 子进程（无 ffmpeg 时返回 `ffmpeg_unavailable`，不伪造画面）。

use std::ffi::OsString;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::{Duration, Instant};

use nsh_core::prelude::*;

use crate::media_probe::{self, MediaProbeResult};
use crate::media_util::{self, MediaFailure};

const MAX_BASE64_CHARS: usize = 430 * 1024 * 1024;
const MAX_FILE_BYTES: usize = 320 * 1024 * 1024;
const FRAME_TIMEOUT: Duration = Duration::from_secs(20);

#[derive(Debug, Clone, Default, JsObject)]
/// 本机 ffmpeg 探测状态。
pub struct FfmpegInfo {
    pub available: bool,
    pub path: String,
    pub version: String,
    pub error: String,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 单帧提取结果；`base64` 为 JPEG 数据。
pub struct FrameResult {
    pub ok: bool,
    pub error_code: String,
    pub error: String,
    pub base64: String,
    pub mime: String,
    pub width: u32,
    pub height: u32,
    pub time_secs: f64,
    pub bytes: u64,
}

impl FrameResult {
    fn fail(f: MediaFailure, time_secs: f64) -> Self {
        Self {
            ok: false,
            error_code: f.code,
            error: f.message,
            mime: "image/jpeg".into(),
            time_secs,
            ..Default::default()
        }
    }
}

pub(crate) fn find_ffmpeg() -> Option<PathBuf> {
    if let Some(p) = std::env::var_os("MYT_FFMPEG") {
        let p = PathBuf::from(p);
        if p.is_file() {
            return Some(p);
        }
    }
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        let local = PathBuf::from(local);
        let link = local
            .join("Microsoft")
            .join("WinGet")
            .join("Links")
            .join("ffmpeg.exe");
        if link.is_file() {
            return Some(link);
        }
        let pkgs = local.join("Microsoft").join("WinGet").join("Packages");
        if let Ok(rd) = std::fs::read_dir(&pkgs) {
            for ent in rd.flatten() {
                let name = ent.file_name().to_string_lossy().to_lowercase();
                if !name.contains("ffmpeg") {
                    continue;
                }
                if let Ok(sub) = std::fs::read_dir(ent.path()) {
                    for d in sub.flatten() {
                        let cand = d.path().join("bin").join("ffmpeg.exe");
                        if cand.is_file() {
                            return Some(cand);
                        }
                    }
                }
            }
        }
    }
    let fixed = PathBuf::from(r"C:\ffmpeg\bin\ffmpeg.exe");
    if fixed.is_file() {
        return Some(fixed);
    }
    let out = media_util::hidden_command("ffmpeg")
        .arg("-version")
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .output();
    if out.map(|o| o.status.success()).unwrap_or(false) {
        return Some(PathBuf::from("ffmpeg"));
    }
    None
}

fn ffmpeg_version(path: &Path) -> Option<String> {
    let out = media_util::hidden_command(path)
        .arg("-version")
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .output()
        .ok()?;
    if !out.status.success() {
        return None;
    }
    let text = String::from_utf8_lossy(&out.stdout);
    let first = text.lines().next().unwrap_or("").trim();
    if first.is_empty() {
        return None;
    }
    Some(
        first
            .strip_prefix("ffmpeg version ")
            .unwrap_or(first)
            .to_string(),
    )
}

fn run_ffmpeg_with_timeout(ff: &Path, args: &[OsString], log_path: &Path) -> Result<(), MediaFailure> {
    let log = std::fs::File::create(log_path)
        .map_err(|e| MediaFailure::io(format!("无法创建 ffmpeg 日志：{e}")))?;
    let mut cmd = media_util::hidden_command(ff);
    cmd.args(args)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::from(log));
    let mut child = cmd
        .spawn()
        .map_err(|e| MediaFailure::new("ffmpeg_failed", format!("启动 ffmpeg 失败：{e}")))?;
    let deadline = Instant::now() + FRAME_TIMEOUT;
    loop {
        match child.try_wait() {
            Ok(Some(status)) => {
                if status.success() {
                    return Ok(());
                }
                let err_text = std::fs::read_to_string(log_path).unwrap_or_default();
                let tail: String = err_text
                    .lines()
                    .rev()
                    .take(3)
                    .collect::<Vec<_>>()
                    .into_iter()
                    .rev()
                    .collect::<Vec<_>>()
                    .join(" / ");
                let tail: String = tail.chars().take(300).collect();
                return Err(MediaFailure::new(
                    "ffmpeg_failed",
                    if tail.is_empty() {
                        format!(
                            "ffmpeg 抽帧失败（退出码 {}）",
                            status.code().unwrap_or(-1)
                        )
                    } else {
                        format!("ffmpeg 抽帧失败：{tail}")
                    },
                ));
            }
            Ok(None) => {}
            Err(e) => {
                let _ = child.kill();
                let _ = child.wait();
                return Err(MediaFailure::new("ffmpeg_failed", format!("等待 ffmpeg 失败：{e}")));
            }
        }
        if Instant::now() >= deadline {
            let _ = child.kill();
            let _ = child.wait();
            return Err(MediaFailure::new("timeout", "ffmpeg 抽帧超时（20 秒）"));
        }
        std::thread::sleep(Duration::from_millis(25));
    }
}

fn jpeg_size(bytes: &[u8]) -> Option<(u32, u32)> {
    if bytes.len() < 4 || bytes[0] != 0xff || bytes[1] != 0xd8 {
        return None;
    }
    let mut i = 2usize;
    while i + 4 <= bytes.len() {
        if bytes[i] != 0xff {
            i += 1;
            continue;
        }
        let mut marker = bytes[i + 1];
        while marker == 0xff && i + 2 < bytes.len() {
            i += 1;
            marker = bytes[i + 1];
        }
        i += 2;
        if marker == 0xd8 || marker == 0x01 || (0xd0..=0xd7).contains(&marker) {
            continue;
        }
        if marker == 0xd9 || marker == 0xda {
            break;
        }
        if i + 2 > bytes.len() {
            break;
        }
        let len = u16::from_be_bytes([bytes[i], bytes[i + 1]]) as usize;
        if len < 2 {
            break;
        }
        let is_sof = matches!(
            marker,
            0xc0 | 0xc1 | 0xc2 | 0xc3 | 0xc5 | 0xc6 | 0xc7 | 0xc9 | 0xca | 0xcb | 0xcd | 0xce | 0xcf
        );
        if is_sof && i + 7 <= bytes.len() {
            let h = u16::from_be_bytes([bytes[i + 3], bytes[i + 4]]) as u32;
            let w = u16::from_be_bytes([bytes[i + 5], bytes[i + 6]]) as u32;
            return Some((w, h));
        }
        if i + len > bytes.len() {
            break;
        }
        i += len;
    }
    None
}

fn extract_frame_from_path(input: &Path, time_secs: f64, max_width: u32) -> FrameResult {
    if !time_secs.is_finite() || time_secs < 0.0 {
        return FrameResult::fail(MediaFailure::invalid("抽帧时间必须是非负秒数"), time_secs);
    }
    let width = if max_width == 0 {
        640
    } else {
        max_width.clamp(64, 4096)
    };
    let Some(ff) = find_ffmpeg() else {
        return FrameResult::fail(
            MediaFailure::new("ffmpeg_unavailable", "本机没有 ffmpeg，无法提取视频帧"),
            time_secs,
        );
    };
    let dir = match media_util::temp_media_dir(&["frame"]) {
        Ok(d) => d,
        Err(f) => return FrameResult::fail(f, time_secs),
    };
    let stamp = media_util::unique_stamp();
    let out_path = dir.join(format!("frame-{stamp}.jpg"));
    let log_path = dir.join(format!("frame-{stamp}.log"));
    let scale = format!("scale='min(iw,{width})':-2");
    let args: Vec<OsString> = vec![
        "-y".into(),
        "-v".into(),
        "error".into(),
        "-ss".into(),
        format!("{time_secs:.3}").into(),
        "-i".into(),
        input.as_os_str().to_os_string(),
        "-frames:v".into(),
        "1".into(),
        "-an".into(),
        "-sn".into(),
        "-vf".into(),
        scale.into(),
        "-q:v".into(),
        "4".into(),
        out_path.as_os_str().to_os_string(),
    ];
    let run = run_ffmpeg_with_timeout(&ff, &args, &log_path);
    let result = match run {
        Ok(()) => match std::fs::read(&out_path) {
            Ok(bytes) if !bytes.is_empty() => {
                let (w, h) = jpeg_size(&bytes).unwrap_or((0, 0));
                FrameResult {
                    ok: true,
                    error_code: String::new(),
                    error: String::new(),
                    base64: media_util::encode_base64(&bytes),
                    mime: "image/jpeg".into(),
                    width: w,
                    height: h,
                    time_secs,
                    bytes: bytes.len() as u64,
                }
            }
            _ => FrameResult::fail(
                MediaFailure::new("ffmpeg_failed", "ffmpeg 没有输出画面（时间点可能超出时长）"),
                time_secs,
            ),
        },
        Err(f) => FrameResult::fail(f, time_secs),
    };
    let _ = std::fs::remove_file(&out_path);
    let _ = std::fs::remove_file(&log_path);
    result
}

fn probe_file_impl(path: &str) -> MediaProbeResult {
    let p = Path::new(path);
    let bytes = match media_util::read_file_limited(p, MAX_FILE_BYTES) {
        Ok(b) => b,
        Err(f) => return media_probe::fail_result(f, 0),
    };
    media_probe::probe_bytes(&bytes, &media_util::file_ext(path))
}

/// `MediaVideo` nshm 模块：媒体元数据探测、ffmpeg 状态与单帧提取。
#[module]
pub struct MediaVideo;

#[module]
impl MediaVideo {
    /// 探测 base64 媒体字节的容器/时长/轨道元数据。
    pub fn probe_base64(base64: String, name_hint: String) -> MediaProbeResult {
        if base64.len() > MAX_BASE64_CHARS {
            return media_probe::fail_result(
                MediaFailure::new("input_too_large", "媒体数据过大"),
                0,
            );
        }
        let bytes = match media_util::decode_base64(&base64) {
            Ok(b) => b,
            Err(e) => return media_probe::fail_result(MediaFailure::invalid(e), 0),
        };
        if bytes.is_empty() {
            return media_probe::fail_result(MediaFailure::invalid("媒体数据为空"), 0);
        }
        media_probe::probe_bytes(&bytes, &name_hint)
    }

    /// 探测本地媒体文件的元数据（读取整个文件，上限 320 MB）。
    pub fn probe_file(path: String) -> MediaProbeResult {
        probe_file_impl(&path)
    }

    /// 本机 ffmpeg 状态（路径、版本）；不可用时 `available=false` 并给出原因。
    pub fn ffmpeg_info() -> FfmpegInfo {
        match find_ffmpeg() {
            Some(p) => match ffmpeg_version(&p) {
                Some(v) => FfmpegInfo {
                    available: true,
                    path: p.to_string_lossy().to_string(),
                    version: v,
                    error: String::new(),
                },
                None => FfmpegInfo {
                    available: false,
                    path: p.to_string_lossy().to_string(),
                    version: String::new(),
                    error: "ffmpeg 无法运行（-version 失败）".into(),
                },
            },
            None => FfmpegInfo {
                available: false,
                path: String::new(),
                version: String::new(),
                error: "本机没有 ffmpeg".into(),
            },
        }
    }

    /// 从 base64 媒体提取指定时间点的一帧 JPEG（需要本机 ffmpeg）。
    pub fn extract_frame_base64(
        base64: String,
        name_hint: String,
        time_secs: f64,
        max_width: u32,
    ) -> FrameResult {
        if base64.len() > MAX_BASE64_CHARS {
            return FrameResult::fail(
                MediaFailure::new("input_too_large", "媒体数据过大"),
                time_secs,
            );
        }
        let bytes = match media_util::decode_base64(&base64) {
            Ok(b) => b,
            Err(e) => return FrameResult::fail(MediaFailure::invalid(e), time_secs),
        };
        if bytes.is_empty() {
            return FrameResult::fail(MediaFailure::invalid("媒体数据为空"), time_secs);
        }
        if find_ffmpeg().is_none() {
            return FrameResult::fail(
                MediaFailure::new("ffmpeg_unavailable", "本机没有 ffmpeg，无法提取视频帧"),
                time_secs,
            );
        }
        let dir = match media_util::temp_media_dir(&["input"]) {
            Ok(d) => d,
            Err(f) => return FrameResult::fail(f, time_secs),
        };
        let ext = {
            let e = media_util::file_ext(&name_hint);
            if e.is_empty() { "bin".to_string() } else { e }
        };
        let input = dir.join(format!("in-{}.{ext}", media_util::unique_stamp()));
        if let Err(e) = std::fs::write(&input, &bytes) {
            return FrameResult::fail(MediaFailure::io(format!("写临时输入失败：{e}")), time_secs);
        }
        let result = extract_frame_from_path(&input, time_secs, max_width);
        let _ = std::fs::remove_file(&input);
        result
    }

    /// 从本地媒体文件提取指定时间点的一帧 JPEG。
    pub fn extract_frame_file(path: String, time_secs: f64, max_width: u32) -> FrameResult {
        let p = Path::new(&path);
        if !p.is_file() {
            return FrameResult::fail(
                MediaFailure::io(format!("文件不存在：{}", p.display())),
                time_secs,
            );
        }
        extract_frame_from_path(p, time_secs, max_width)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tiny_jpeg() -> Vec<u8> {
        // SOI + SOF0(16x9) + EOI
        let mut b = vec![0xff, 0xd8];
        b.extend([0xff, 0xc0, 0x00, 0x11, 0x08, 0x00, 0x09, 0x00, 0x10, 0x03]);
        b.extend([0u8; 9]);
        b.extend([0xff, 0xd9]);
        b
    }

    #[test]
    fn parses_jpeg_dimensions() {
        assert_eq!(jpeg_size(&tiny_jpeg()), Some((16, 9)));
        assert_eq!(jpeg_size(&[0u8; 8]), None);
    }

    #[test]
    fn rejects_bad_frame_requests_without_spawning_ffmpeg() {
        let r = MediaVideo::extract_frame_base64("!!!".into(), "x.mp4".into(), 0.0, 320);
        assert!(!r.ok);
        assert_eq!(r.error_code, "invalid_input");
        let r2 = MediaVideo::extract_frame_file(
            std::env::temp_dir().join("definitely-missing-video.mp4").to_string_lossy().into(),
            0.0,
            320,
        );
        assert!(!r2.ok);
        assert_eq!(r2.error_code, "io_error");
    }

    #[test]
    fn probe_reports_bad_base64() {
        let r = MediaVideo::probe_base64("not base64!!".into(), "x.mp4".into());
        assert!(!r.ok);
        assert_eq!(r.error_code, "invalid_input");
    }
}
