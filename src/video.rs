//! 视频单集的画面通路。
//!
//! 真壳的 `#page-video` 是 WebView2 里的原生 `<video>`（硬件解码 + 原生控件），gpui
//! 没有视频元素，所以这里把同一件事拆开做：**画面**用 ffmpeg 把 BGRA 裸帧从 stdout
//! 读进来交给 `RenderImage`，**声音**走 `audio::Audio` 的本地文件音源（symphonia 解
//! 同一份 mp4 的音轨），**字幕**走 `asr` 的本机模型。时钟以声音位置为准，画面按帧号
//! 跟随时钟，漂了超过 0.4s 就重开一次抽帧进程（等价于真壳拖动后 `videoAsrAnchor`）。

use std::path::PathBuf;
use std::process::{Child, Stdio};
use std::sync::mpsc::{Receiver, TryRecvError, sync_channel};

/// 抽帧帧率。真壳是浏览器自己的 60fps 合成；这里 12fps 足够肉眼连续，
/// 又不会把 gpui 的图片上传通道打满。
pub const FPS: f64 = 12.;

/// 本机媒体能力（抽帧 / 裁音频）都靠同一个 ffmpeg。
/// `soundbite` 插件要显式声明这条能力：没有就按真壳网页版的文案降级。
pub fn ffmpeg_path() -> Option<PathBuf> {
    ffmpeg()
}

fn ffmpeg() -> Option<PathBuf> {
    if let Some(p) = crate::probe::var_os("MYT_FFMPEG") {
        let p = PathBuf::from(p);
        if p.exists() {
            return Some(p);
        }
    }
    // 不写死某个用户名的绝对路径：常见安装位置都从环境变量/目录扫描推导。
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
    let p = PathBuf::from(r"C:\ffmpeg\bin\ffmpeg.exe");
    if p.is_file() {
        return Some(p);
    }
    let out = crate::proc::hidden("ffmpeg")
        .arg("-version")
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .status();
    if out.map(|s| s.success()).unwrap_or(false) {
        return Some(PathBuf::from("ffmpeg"));
    }
    None
}
pub fn available() -> bool {
    ffmpeg().is_some()
}

/// 一条正在跑的抽帧流（`ffmpeg ... -f rawvideo -`）。
pub struct Frames {
    pub w: u32,
    pub h: u32,
    /// 这条流从第几秒开始（对应 `-ss`）。
    pub base: f64,
    /// 已经拿到的帧数（时钟 = base + got / FPS）。
    pub got: u64,
    child: Child,
    rx: Receiver<Vec<u8>>,
}

impl Frames {
    pub fn open(path: &str, base: f64, w: u32, h: u32) -> Option<Self> {
        // yuv420 要求偶数尺寸；奇数会让 ffmpeg 自动补一列/一行，rawvideo 的 stride 就和我们的
        // 缓冲区错开一列，画面会跑出一排彩色方块（实际踩到过）。这里先自己取偶数。
        let w = (w.max(2) / 2) * 2;
        let h = (h.max(2) / 2) * 2;
        let ff = ffmpeg()?;
        let mut cmd = crate::proc::hidden(ff);
        cmd.arg("-v")
            .arg("quiet")
            .arg("-ss")
            .arg(format!("{base:.3}"))
            .arg("-i")
            .arg(path)
            .arg("-an")
            .arg("-vf")
            .arg(format!(
                "scale={w}:{h}:force_original_aspect_ratio=decrease,pad={w}:{h}:(ow-iw)/2:(oh-ih)/2:color=black"
            ))
            .arg("-f")
            .arg("rawvideo")
            .arg("-pix_fmt")
            .arg("bgra")
            .arg("-r")
            .arg(format!("{FPS}"))
            .arg("-")
            .stdout(Stdio::piped())
            .stderr(Stdio::null());

        let mut child = cmd.spawn().ok()?;
        let mut out = child.stdout.take()?;
        let (tx, rx) = sync_channel::<Vec<u8>>(4);
        let size = (w as usize) * (h as usize) * 4;
        crate::task::spawn("video-frames", move || {
            use std::io::Read;
            loop {
                let mut buf = vec![0u8; size];
                if out.read_exact(&mut buf).is_err() {
                    break;
                }
                if tx.send(buf).is_err() {
                    break;
                }
            }
        });
        Some(Self {
            w,
            h,
            base,
            got: 0,
            child,
            rx,
        })
    }

    /// 非阻塞取最新一帧（中间丢掉的帧不补，视觉上就是掉帧而不是卡住）。
    pub fn poll(&mut self) -> Option<Vec<u8>> {
        let mut last = None;
        loop {
            match self.rx.try_recv() {
                Ok(f) => {
                    self.got += 1;
                    last = Some(f);
                }
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) => break,
            }
        }
        last
    }

    /// 画面时钟（秒）。
    pub fn pos(&self) -> f64 {
        self.base + self.got as f64 / FPS
    }

    pub fn ended(&mut self) -> bool {
        matches!(self.child.try_wait(), Ok(Some(_)))
    }
}

impl Drop for Frames {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

/// 把视频的音轨抽成 44.1k 双声道 PCM WAV（缓存一份）。
///
/// 真壳是 WebView 直接解 mp4 的音轨；gpui 这版的 symphonia 没带 AAC 解码，
/// 所以音轨先交给同一个 ffmpeg 落成 WAV（我们的 `audio` 能解 WAV），
/// 转写用的是同一份 WAV，画面和声音仍然是同一条时间轴。
pub fn prepare_audio(path: &str) -> Option<PathBuf> {
    let ff = ffmpeg()?;
    // 缓存键包含路径 + 大小 + 修改时间：同名文件被替换后不能继续拿旧 wav。
    let mut h: u64 = 1469598103934665603;
    for b in path.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(1099511628211);
    }
    if let Ok(m) = std::fs::metadata(path) {
        h ^= m.len();
        h = h.wrapping_mul(1099511628211);
        let mt = m
            .modified()
            .ok()
            .and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok())
            .map(|d| d.as_nanos() as u64)
            .unwrap_or(0);
        h ^= mt;
        h = h.wrapping_mul(1099511628211);
    }
    let dir = crate::store::dir().join("video");
    let _ = std::fs::create_dir_all(&dir);
    let out = dir.join(format!("{:x}.wav", h));
    if out.exists() && out.metadata().map(|m| m.len() > 1024).unwrap_or(false) {
        return Some(out);
    }
    // 先写临时文件，成功后原子改名：崩溃或中途退出不会留下被当缓存的半截 wav。
    let seq = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let tmp = dir.join(format!("{:x}.{}-{seq}.part.wav", h, std::process::id()));
    let mut cmd = crate::proc::hidden(ff);
    cmd.arg("-y")
        .arg("-v")
        .arg("quiet")
        .arg("-i")
        .arg(path)
        .arg("-vn")
        .arg("-ac")
        .arg("2")
        .arg("-ar")
        .arg("44100")
        .arg("-f")
        .arg("wav")
        .arg(&tmp)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    let ok = cmd.status().map(|s| s.success()).unwrap_or(false);
    if ok && tmp.exists() && std::fs::rename(&tmp, &out).is_ok() {
        Some(out)
    } else {
        let _ = std::fs::remove_file(&tmp);
        None
    }
}

/// BGRA 裸帧 → `RenderImage`（gpui 这边要的是 RGBA 字节序，和 `art.rs` 反向）。
pub fn render(buf: &[u8], w: u32, h: u32) -> Option<std::sync::Arc<gpui::RenderImage>> {
    let mut b = buf.to_vec();
    for px in b.as_chunks_mut::<4>().0 {
        px.swap(0, 2);
    }
    let img = image::RgbaImage::from_raw(w, h, b)?;
    Some(std::sync::Arc::new(gpui::RenderImage::new(vec![
        image::Frame::new(img),
    ])))
}
