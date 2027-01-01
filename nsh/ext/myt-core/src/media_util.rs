//! 媒体扩展共用的小工具：Base64、隐藏子进程、临时工作目录与统一错误形状。
//!
//! 仅服务于 `media_audio` / `media_video` / `media_asr` 三个 nshm 模块；不联网、不碰 UI。

use std::path::{Path, PathBuf};
use std::process::Command;

/// 统一失败形状：`code` 供 TS 侧分支（降级/提示），`message` 给人看。
#[derive(Debug, Clone)]
pub struct MediaFailure {
    pub code: String,
    pub message: String,
}

impl MediaFailure {
    pub fn new(code: &str, message: impl Into<String>) -> Self {
        Self {
            code: code.to_string(),
            message: message.into(),
        }
    }

    pub fn invalid(message: impl Into<String>) -> Self {
        Self::new("invalid_input", message)
    }

    pub fn io(message: impl Into<String>) -> Self {
        Self::new("io_error", message)
    }
}

/// Base64 解码：接受标准字母表、空白换行与 `data:*;base64,` 前缀。
pub fn decode_base64(text: &str) -> Result<Vec<u8>, String> {
    let trimmed = text.trim();
    let body = if trimmed.starts_with("data:") {
        match trimmed.find(";base64,") {
            Some(i) => &trimmed[i + 8..],
            None => return Err("data URL 缺少 ;base64, 前缀".to_string()),
        }
    } else {
        trimmed
    };
    let mut out = Vec::with_capacity((body.len() / 4) * 3);
    let mut buffer: u32 = 0;
    let mut bits: u32 = 0;
    for b in body.bytes() {
        if b.is_ascii_whitespace() {
            continue;
        }
        if b == b'=' {
            break;
        }
        let value = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            _ => return Err(format!("Base64 含非法字符：{}", b as char)),
        };
        buffer = (buffer << 6) | value as u32;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buffer >> bits) & 0xff) as u8);
        }
    }
    Ok(out)
}

/// 标准 Base64 编码（带 `=` 填充）。
pub fn encode_base64(bytes: &[u8]) -> String {
    const ALPHABET: &[u8; 64] =
        b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    let mut i = 0;
    while i + 3 <= bytes.len() {
        let n = ((bytes[i] as u32) << 16) | ((bytes[i + 1] as u32) << 8) | bytes[i + 2] as u32;
        out.push(ALPHABET[((n >> 18) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 12) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 6) & 63) as usize] as char);
        out.push(ALPHABET[(n & 63) as usize] as char);
        i += 3;
    }
    let rest = bytes.len() - i;
    if rest == 1 {
        let n = (bytes[i] as u32) << 16;
        out.push(ALPHABET[((n >> 18) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 12) & 63) as usize] as char);
        out.push('=');
        out.push('=');
    } else if rest == 2 {
        let n = ((bytes[i] as u32) << 16) | ((bytes[i + 1] as u32) << 8);
        out.push(ALPHABET[((n >> 18) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 12) & 63) as usize] as char);
        out.push(ALPHABET[((n >> 6) & 63) as usize] as char);
        out.push('=');
    }
    out
}

/// 构造子进程命令：Windows 下不弹控制台窗口（CREATE_NO_WINDOW）。
pub fn hidden_command(program: impl AsRef<std::ffi::OsStr>) -> Command {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let mut cmd = Command::new(program);
        cmd.creation_flags(CREATE_NO_WINDOW);
        cmd
    }
    #[cfg(not(windows))]
    {
        Command::new(program)
    }
}

/// 媒体模块的临时目录根：`<系统临时目录>/myt-media/...`。
pub fn temp_media_dir(parts: &[&str]) -> Result<PathBuf, MediaFailure> {
    let mut dir = std::env::temp_dir();
    dir.push("myt-media");
    for p in parts {
        dir.push(p);
    }
    std::fs::create_dir_all(&dir)
        .map_err(|e| MediaFailure::io(format!("无法创建临时目录 {}：{e}", dir.display())))?;
    Ok(dir)
}

/// 唯一时间戳（纳秒）+ 进程号，避免并发任务互相覆盖。
pub fn unique_stamp() -> String {
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    format!("{}-{nanos}", std::process::id())
}

/// 从文件名/路径里取小写扩展名（仅 `[a-z0-9]`，最多 8 字符）。
pub fn file_ext(name: &str) -> String {
    let base = name.rsplit(['/', '\\']).next().unwrap_or(name);
    let ext = match base.rsplit_once('.') {
        Some((_, e)) => e,
        None => "",
    };
    let clean: String = ext
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .map(|c| c.to_ascii_lowercase())
        .take(8)
        .collect();
    clean
}

/// 读取文件（检查是普通文件且不超过 `max_bytes`）。
pub fn read_file_limited(path: &Path, max_bytes: usize) -> Result<Vec<u8>, MediaFailure> {
    let meta = std::fs::metadata(path)
        .map_err(|e| MediaFailure::io(format!("无法打开文件 {}：{e}", path.display())))?;
    if !meta.is_file() {
        return Err(MediaFailure::io(format!("不是普通文件：{}", path.display())));
    }
    if meta.len() > max_bytes as u64 {
        return Err(MediaFailure::new(
            "input_too_large",
            format!(
                "文件过大（{} 字节，上限 {} 字节）",
                meta.len(),
                max_bytes
            ),
        ));
    }
    std::fs::read(path).map_err(|e| MediaFailure::io(format!("读取文件失败：{e}")))
}
