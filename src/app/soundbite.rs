//! 片段收藏（真壳 `builtin-plugins/soundbite/main.js`）。
//!
//! 「把正在听的 60 秒裁成本机音频片段」：只处理已下载到本机的单集，
//! 用本机 ffmpeg 切片（真壳走宿主 `api.media.cut`，网页版没有这项能力）。
//!
//! 平台能力是显式的：`video::ffmpeg_path()` 拿不到就按真壳网页版的文案降级
//! （「当前壳没有本机媒体能力（网页版不支持裁片段）。」），不假装成功。

use crate::app::*;
use crate::store::Bite;
use mt_core::hash::{SafeStem, safe_id};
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

/// 本机下载音频允许的扩展名（下载、扫描、片段裁剪共用同一口径）。
pub(crate) const MEDIA_EXTS: [&str; 7] = ["mp3", "m4a", "aac", "wav", "ogg", "opus", "flac"];

/// 找这一集已经落到本机的音频：`media/<safe id>.<ext>`（优先新命名，兼容旧版净化名）。
pub(crate) fn find_local_media(id: &str) -> Option<PathBuf> {
    let dir = media_dir();
    let names = SafeStem::new(id);
    for base in names.candidates() {
        for ext in MEDIA_EXTS {
            let p = dir.join(format!("{base}.{ext}"));
            if p.exists() {
                return Some(p);
            }
        }
    }
    None
}

/// 找这一集已经落到本机的那份音频（下载按钮写进来的）。找不到就是没下载。
pub fn local_audio(ep: &crate::data::Episode) -> Option<PathBuf> {
    find_local_media(&ep.id)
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
        let now = crate::word::now_ms();
        let id = format!("sbt-{}-{:04x}", base36(now), (now % 0xffff) as u16);
        let bite = Bite {
            id,
            show: ep.slug.clone(),
            show_name: ep.show.clone(),
            ep: ep.id.clone(),
            title: ep.title.clone(),
            t: start,
            end,
            seconds: span,
            bytes: 0,
            path: out.display().to_string(),
            at: now,
        };
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("soundbite-cut", move || {
            // -ss 在 -i 前是快速定位；-c copy 不重编码（真壳 media.cut 也是切片不重编码）
            let status = crate::proc::hidden(ff)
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
            let res = match status {
                Ok(o) if o.status.success() && out.exists() => {
                    Ok(std::fs::metadata(&out).map(|m| m.len()).unwrap_or(0))
                }
                Ok(o) => {
                    let err = String::from_utf8_lossy(&o.stderr)
                        .lines()
                        .next()
                        .unwrap_or("")
                        .to_string();
                    Err(if err.is_empty() {
                        format!("ffmpeg 退出码 {:?}", o.status.code())
                    } else {
                        err
                    })
                }
                Err(e) => Err(e.to_string()),
            };
            let _ = tx.send(crate::events::AppEvent::SoundBite { bite, res });
        });
        if !ok {
            self.toast("裁片段失败：起后台线程失败，请重试。", cx);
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

    /// 「复制路径」：写进剪贴板
    pub fn bite_copy_path(&mut self, path: &str, cx: &mut Context<Self>) {
        let ok = crate::clipboard::set_text(path);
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
            String::new()
        } else {
            format!("{n} 个片段")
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
