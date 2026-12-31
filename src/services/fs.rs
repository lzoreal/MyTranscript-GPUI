//! 页面共享的只读文件系统服务：替代 UI/设置层直接 `std::fs`。

use std::path::Path;

/// 确保目录存在并交给系统文件管理器打开。
pub fn open_dir(d: &Path) -> Result<(), String> {
    std::fs::create_dir_all(d).map_err(|e| format!("创建目录失败：{e}"))?;
    #[cfg(windows)]
    let opener = "explorer";
    #[cfg(not(windows))]
    let opener = "xdg-open";
    std::process::Command::new(opener)
        .arg(d)
        .spawn()
        .map_err(|e| format!("打开目录失败：{e}"))?;
    Ok(())
}

/// 目录占用字节数（递归；读不了按 0 计）。
pub fn dir_size(p: &Path) -> u64 {
    let Ok(rd) = std::fs::read_dir(p) else {
        return 0;
    };
    let mut n = 0u64;
    for e in rd.flatten() {
        let q = e.path();
        if q.is_dir() {
            n += dir_size(&q);
        } else if let Ok(m) = e.metadata() {
            n += m.len();
        }
    }
    n
}

/// 递归扫描目录里的音频文件（最多 `depth` 层），输出 (路径, 字节数)。
pub fn scan_audio(dir: &Path, depth: u32, out: &mut Vec<(String, u64)>) {
    if depth == 0 {
        return;
    }
    let Ok(rd) = std::fs::read_dir(dir) else {
        return;
    };
    for e in rd.flatten() {
        let path = e.path();
        if path.is_dir() {
            scan_audio(&path, depth - 1, out);
            continue;
        }
        let ext = path
            .extension()
            .and_then(|x| x.to_str())
            .unwrap_or("")
            .to_lowercase();
        if matches!(
            ext.as_str(),
            "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus"
        ) {
            let size = e.metadata().map(|m| m.len()).unwrap_or(0);
            out.push((path.to_string_lossy().to_string(), size));
        }
    }
}
