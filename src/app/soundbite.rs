//! 片段收藏（真壳 `builtin-plugins/soundbite/main.js`）。
//!
//! 「把正在听的 60 秒裁成本机音频片段」：只处理已下载到本机的单集，
//! 用本机 ffmpeg 切片（真壳走宿主 `api.media.cut`，网页版没有这项能力）。
//!
//! 平台能力是显式的：`video::ffmpeg_path()` 拿不到就按真壳网页版的文案降级
//! （「当前壳没有本机媒体能力（网页版不支持裁片段）。」），不假装成功。

use crate::app::*;
use crate::store::{BITE_MAX, Bite};
use std::path::PathBuf;

/// 片段落在应用数据目录 `clips/` 下（真壳同口径）。
pub fn clips_dir() -> PathBuf {
    let dir = crate::store::dir().join("clips");
    let _ = std::fs::create_dir_all(&dir);
    dir
}

/// 已下载单集的本机音频：`media/<safe id>.<原扩展名>`。
pub fn media_dir() -> PathBuf {
    let dir = crate::store::dir().join("media");
    let _ = std::fs::create_dir_all(&dir);
    dir
}

fn id_hash(id: &str) -> u64 {
    let mut h: u64 = 0xcbf2_9ce4_8422_2325;
    for b in id.as_bytes() {
        h ^= u64::from(*b);
        h = h.wrapping_mul(0x0000_0100_0000_01b3);
    }
    h
}

/// 稳定的单射文件名 stem：普通 id（纯 `[A-Za-z0-9_-]` 且不超长）原样保留，
/// 其余 id 用「短安全前缀~64 位哈希」；`~` 不会出现在普通 id 里，避免两类名字相撞。
pub(crate) fn safe_id(id: &str) -> String {
    let simple = !id.is_empty()
        && id.len() <= 80
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_');
    if simple {
        return id.to_string();
    }
    let mut prefix = String::new();
    for c in id.chars() {
        if prefix.len() >= 24 {
            break;
        }
        if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
            prefix.push(c);
        }
    }
    if prefix.is_empty() {
        prefix.push_str("ep");
    }
    format!("{prefix}~{:016x}", id_hash(id))
}

/// 旧版「所有非法字符都换成 `_`」的命名，只用于回退读取历史缓存/已下载文件。
pub(crate) fn legacy_safe_id(id: &str) -> String {
    id.chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect()
}

/// 找这一集已经落到本机的那份音频（下载按钮写进来的）。找不到就是没下载。
pub fn local_audio(ep: &crate::data::Episode) -> Option<PathBuf> {
    let dir = media_dir();
    let canonical = safe_id(&ep.id);
    let legacy = legacy_safe_id(&ep.id);
    for base in [&canonical, &legacy] {
        for ext in ["mp3", "m4a", "aac", "wav", "ogg", "opus", "flac"] {
            let p = dir.join(format!("{base}.{ext}"));
            if p.exists() {
                return Some(p);
            }
        }
    }
    None
}

fn fmt_clock(sec: u32) -> String {
    format!("{}:{:02}", sec / 60, sec % 60)
}

fn fmt_bytes(n: u64) -> String {
    if n < 1024 {
        format!("{n} B")
    } else if n < 1024 * 1024 {
        format!("{:.1} KB", n as f64 / 1024.)
    } else {
        format!("{:.1} MB", n as f64 / 1024. / 1024.)
    }
}

pub fn bytes_label(n: u64) -> String {
    fmt_bytes(n)
}

pub fn clock_label(sec: u32) -> String {
    fmt_clock(sec)
}

impl AppState {
    /// 「✂ 片段」：按真壳 `cutNow` 的五条前置条件依次判定，然后真裁。
    pub fn bite_cut(&mut self, cx: &mut Context<Self>) {
        if !self.plugin_on("soundbite") {
            self.toast("「片段收藏」插件已停用，可在设置 → 插件重新启用。", cx);
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先点「▶ 播放单集」，播放这一集时再裁片段。", cx);
            return;
        };
        if crate::video::ffmpeg_path().is_none() {
            self.toast("当前壳没有本机媒体能力（网页版不支持裁片段）。", cx);
            return;
        }
        let Some(src) = local_audio(&ep) else {
            self.toast("这一集还没下到本机。先点「⤓ 整集下载」，再回来裁片段。", cx);
            return;
        };
        let duration = ep.seconds.max(1) as f32;
        let (start, end) = mt_core::store::bite_window(self.library.elapsed(), duration);
        let dir = clips_dir();
        let out = dir.join(format!(
            "sbt-{}-{}.m4a",
            safe_id(&ep.id),
            crate::word::now_ms()
        ));
        let span = (end.saturating_sub(start)).max(1);
        let ff = crate::video::ffmpeg_path().expect("上面已判定存在");
        // -ss 在 -i 前是快速定位；-c copy 不重编码（真壳 media.cut 也是切片不重编码）
        let status = std::process::Command::new(ff)
            .args(["-hide_banner", "-loglevel", "error", "-y"])
            .arg("-ss")
            .arg(start.to_string())
            .arg("-t")
            .arg(span.to_string())
            .arg("-i")
            .arg(&src)
            .args(["-vn", "-c", "copy"])
            .arg(&out)
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::piped())
            .output();
        match status {
            Ok(o) if o.status.success() && out.exists() => {
                let bytes = std::fs::metadata(&out).map(|m| m.len()).unwrap_or(0);
                let id = format!(
                    "sbt-{}-{:04x}",
                    base36(crate::word::now_ms()),
                    (crate::word::now_ms() % 0xffff) as u16
                );
                let bite = Bite {
                    id,
                    show: ep.slug.clone(),
                    show_name: ep.show.clone(),
                    ep: ep.id.clone(),
                    title: ep.title.clone(),
                    t: start,
                    end,
                    seconds: span,
                    bytes,
                    path: out.display().to_string(),
                    at: crate::word::now_ms(),
                };
                self.library.bites_mut().insert(0, bite);
                self.library.bites_mut().truncate(BITE_MAX);
                let n = self.library.bites().len();
                self.save();
                crate::log_info!(
                    "soundbite",
                    "裁好片段 {start}..{end}（{span}s，{bytes} B）→ {}",
                    out.display()
                );
                self.toast(format!("已裁好 {} 片段 · 共 {n} 个", fmt_clock(span)), cx);
            }
            Ok(o) => {
                let err = String::from_utf8_lossy(&o.stderr)
                    .lines()
                    .next()
                    .unwrap_or("")
                    .to_string();
                crate::log_warn!("soundbite", "裁片段失败：{err}");
                self.toast(format!("裁片段失败：{err}"), cx);
            }
            Err(e) => {
                crate::log_warn!("soundbite", "调 ffmpeg 失败：{e}");
                self.toast(format!("裁片段失败：{e}"), cx);
            }
        }
    }

    /// 片段库「删除」：只从清单里去掉，不动磁盘文件（真壳也不删文件）。
    pub fn bite_remove(&mut self, id: &str, cx: &mut Context<Self>) {
        let before = self.library.bites().len();
        self.library.bites_mut().retain(|b| b.id != id);
        if self.library.bites().len() != before {
            self.save();
            crate::log_info!("soundbite", "删除片段 {id}");
            cx.notify();
        }
    }

    /// 「复制路径」：写进剪贴板（Windows 走 clip.exe；失败就 toast 报错）。
    pub fn bite_copy_path(&mut self, path: &str, cx: &mut Context<Self>) {
        let ok = std::process::Command::new("cmd")
            .args(["/c", "clip"])
            .stdin(std::process::Stdio::piped())
            .spawn()
            .and_then(|mut c| {
                use std::io::Write;
                if let Some(si) = c.stdin.as_mut() {
                    si.write_all(path.as_bytes())?;
                }
                c.wait()
            })
            .map(|s| s.success())
            .unwrap_or(false);
        if ok {
            self.toast("片段路径已复制", cx);
        } else {
            self.toast("复制失败：剪贴板不可用", cx);
        }
    }

    /// 片段库页头副标（真壳同口径）。
    pub fn bites_subtitle(&self) -> String {
        let n = self.library.bites().len();
        if n == 0 {
            "还没有片段。在单集页点「✂ 片段」。".to_string()
        } else {
            format!("{n} 个片段 · 文件在应用数据目录 clips/ 下")
        }
    }
}

/// 36 进制（与摘录本同形，真壳 `Date.now().toString(36)`）。
fn base36(mut n: u64) -> String {
    const DIGITS: &[u8] = b"0123456789abcdefghijklmnopqrstuvwxyz";
    if n == 0 {
        return "0".to_string();
    }
    let mut out = Vec::new();
    while n > 0 {
        out.push(DIGITS[(n % 36) as usize]);
        n /= 36;
    }
    out.reverse();
    String::from_utf8(out).unwrap_or_default()
}

/// 片段库空态文案（真壳）：只对已下载到本机的单集生效。
pub const BITES_EMPTY_HINT: &str = "片段只对已下载到本机的单集生效：远程单集先点「⤓ 整集下载」。";

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn safe_id_stays_injective_and_bounded_for_url_guids() {
        assert_eq!(safe_id("guid-123_abc"), "guid-123_abc");
        let a = safe_id("https://cdn.example/ep?id=1");
        let b = safe_id("https://cdn.example/ep?id=2");
        assert_ne!(a, b, "旧版会把两个 URL GUID 都净化成同一个名字");
        assert!(a.len() <= 48);
        assert!(!a.contains(['/', ':', '?', '#']));
        assert!(a.contains('~'));
        assert_ne!(safe_id(""), safe_id("a"));
        // 普通 id 里不含 `~`，不会与哈希名撞类。
        assert!(!safe_id("a_b-c").contains('~'));
        assert!(!legacy_safe_id("https://x/1").is_empty());
    }
}
