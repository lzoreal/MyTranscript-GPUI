//! 本地文件页条目投影：从存档里的 `(路径, 字节)` 推导 id / 标题 / 视频标记。
//! 纯函数，页面与后台批量转写共用；不改变落盘形状（仍兼容旧 `local_files` 元组）。

use std::path::Path;

#[derive(Clone, Debug, PartialEq)]
pub struct LocalItem {
    pub id: String,
    pub path: String,
    pub title: String,
    pub name: String,
    pub size: u64,
    pub video: bool,
}

/// 真壳 `hash32` 的稳定替代：FNV-1a 32 位，仅用于本地条目 id / 转写缓存键。
pub fn local_id(path: &str) -> String {
    let mut h: u32 = 0x811c9dc5;
    for b in path.as_bytes() {
        h ^= *b as u32;
        h = h.wrapping_mul(0x0100_0193);
    }
    format!("local-{h:08x}")
}

pub fn is_video(path: &str) -> bool {
    let ext = Path::new(path)
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    matches!(ext.as_str(), "mp4" | "m4v" | "webm" | "mov" | "mkv")
}

pub fn item(path: &str, size: u64) -> LocalItem {
    let p = Path::new(path);
    let name = p
        .file_name()
        .and_then(|x| x.to_str())
        .unwrap_or("音频")
        .to_string();
    let title = p
        .file_stem()
        .and_then(|x| x.to_str())
        .filter(|s| !s.is_empty())
        .unwrap_or(&name)
        .to_string();
    LocalItem {
        id: local_id(path),
        path: path.to_string(),
        title,
        name,
        size,
        video: is_video(path),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn derives_title_and_video_flag() {
        let it = item(r"C:\Audio\Episode 12.MP4", 2048);
        assert_eq!(it.title, "Episode 12");
        assert!(it.video);
        assert!(it.id.starts_with("local-"));
        assert_eq!(it.id, local_id(r"C:\Audio\Episode 12.MP4"));
        assert!(!item(r"C:\Audio\a.mp3", 1).video);
    }
}
