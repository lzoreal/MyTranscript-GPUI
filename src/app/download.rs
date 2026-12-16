//! 整集下载（真壳 downloads 插件）：把 `audio_url` 落到本机 `media/`。
//!
//! 落盘位置与 `soundbite` 共用：`<state>/media/<safe id>.<ext>`。
//! 下载在后台线程里跑，逐块回传进度；`tick` 收进度刷 UI，收终态标 `downloaded` + toast。
//! `media/` 是唯一事实来源：`library.dl_files` 是它的扫描缓存（下载完成、删除、点刷新时重扫），
//! 「下载管理」页与离线播放都读这里，不再依赖 `downloaded` 标记自说自话。

use crate::app::soundbite::{bytes_label, media_dir, safe_id};
use crate::app::*;
use crate::state::library::DlFile;
use std::io::{Read, Write};
use std::path::PathBuf;

/// 后台线程 → UI 的消息（定义在 `crate::events`，与其它后台结果共用一条通道）。
pub use crate::events::DlMsg;

/// 从 URL 猜扩展名（没有就按 mp3，真壳的音频基本都是 mp3/m4a）。
fn ext_of(url: &str) -> &'static str {
    let low = url.to_lowercase();
    for (pat, ext) in [
        (".mp3", "mp3"),
        (".m4a", "m4a"),
        (".aac", "aac"),
        (".wav", "wav"),
        (".ogg", "ogg"),
        (".opus", "opus"),
        (".flac", "flac"),
    ] {
        if low.contains(pat) {
            return ext;
        }
    }
    "mp3"
}

const MEDIA_EXTS: [&str; 7] = ["mp3", "m4a", "aac", "wav", "ogg", "opus", "flac"];

/// 本机已落盘的这一集：`media/<safe id>.<ext>`。
pub fn local_media(id: &str) -> Option<PathBuf> {
    let dir = media_dir();
    let base = safe_id(id);
    for ext in MEDIA_EXTS {
        let p = dir.join(format!("{base}.{ext}"));
        if p.exists() {
            return Some(p);
        }
    }
    None
}

/// 文字稿缓存的大小：真壳行里会写「文字稿 N KB」，没有就只写「仅音频」。
fn transcript_size(id: &str) -> Option<u64> {
    let safe: String = id
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    let p = crate::transcript::cache_dir().join(format!("{safe}.json"));
    std::fs::metadata(p).ok().map(|m| m.len())
}

impl AppState {
    /// 重扫 `media/`，把结果灌进 `library.dl_files`（真壳 `refreshOffline()`）。
    pub fn refresh_media(&mut self) {
        let dir = media_dir();
        let known: Vec<String> = self
            .library
            .episodes()
            .iter()
            .map(|e| e.id.clone())
            .chain(self.library.queue().iter().map(|e| e.id.clone()))
            .collect();
        let mut out: Vec<DlFile> = Vec::new();
        if let Ok(rd) = std::fs::read_dir(&dir) {
            for e in rd.flatten() {
                let path = e.path();
                if !path.is_file() {
                    continue;
                }
                let ext = path
                    .extension()
                    .and_then(|x| x.to_str())
                    .unwrap_or("")
                    .to_lowercase();
                if !MEDIA_EXTS.contains(&ext.as_str()) {
                    continue;
                }
                let stem = path
                    .file_stem()
                    .and_then(|x| x.to_str())
                    .unwrap_or("")
                    .to_string();
                // 文件名是 safe_id 后的结果（`:`/`#` 等被换成 `_`）；反查真实单集 id，
                // 否则下载页永远认不出这一集属于哪个节目、点播放也找不到对应音频。
                let id = known
                    .iter()
                    .find(|x| safe_id(x) == stem)
                    .cloned()
                    .unwrap_or(stem);
                let Ok(meta) = e.metadata() else { continue };
                let tr = transcript_size(&id);
                out.push(DlFile {
                    id,
                    path,
                    bytes: meta.len(),
                    has_tr: tr.is_some(),
                    tr_bytes: tr.unwrap_or(0),
                });
            }
        }
        out.sort_by(|a, b| a.id.cmp(&b.id));
        crate::log_debug!("download", "media 重扫：{} 个文件", out.len());
        *self.library.dl_files_mut() = out;
    }

    /// 「⤓ 整集下载」：只声明一个在飞任务，避免重复写同一个文件。
    pub fn ep_download(&mut self, ep_id: &str, cx: &mut Context<Self>) {
        // 按 id 找这一集：目录/自定义合成表优先，其次队列（原实现只查队列，找不到就
        // 退回当前集，会把队列外的另一集下成正在播的那一集）
        let Some(ep) = self
            .library
            .episodes()
            .iter()
            .find(|e| e.id == ep_id)
            .cloned()
            .or_else(|| self.library.queue().iter().find(|e| e.id == ep_id).cloned())
        else {
            self.toast("找不到这一集", cx);
            return;
        };
        if ep.audio_url.is_empty() {
            self.toast("这一集没有音频地址，没法下载。", cx);
            return;
        }
        if self.busy(crate::events::Task::Download) {
            self.toast("已经在下载另一集，等它下完。", cx);
            return;
        }
        let out = media_dir().join(format!("{}.{}", safe_id(&ep.id), ext_of(&ep.audio_url)));
        let tx = self.rt.bus().sender();
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        // 先写 `.part`，整段收完再改名：半截文件不会被当成「已下载」列出来
        let part = out.with_file_name(format!(
            "{}.part",
            out.file_name().and_then(|x| x.to_str()).unwrap_or("dl")
        ));
        let to = out.clone();
        let tmp = part.clone();
        crate::task::spawn("download", move || {
            let res = (|| -> crate::error::AppResult<u64> {
                let resp = ureq::AgentBuilder::new()
                    .timeout(std::time::Duration::from_secs(120))
                    .build()
                    .get(&url)
                    .call()
                    .map_err(|e| e.to_string())?;
                let total: u64 = resp
                    .header("content-length")
                    .and_then(|v| v.parse().ok())
                    .unwrap_or(0);
                let mut rdr = resp.into_reader();
                let mut f = std::fs::File::create(&tmp).map_err(|e| e.to_string())?;
                let mut buf = vec![0u8; 65536];
                let mut got = 0u64;
                let mut mark = 0u64;
                loop {
                    let n = rdr.read(&mut buf).map_err(|e| e.to_string())?;
                    if n == 0 {
                        break;
                    }
                    f.write_all(&buf[..n]).map_err(|e| e.to_string())?;
                    got += n as u64;
                    // 每 256 KB 回传一次进度，够 60fps 刷新又不至于塞满通道
                    if got - mark >= 262_144 {
                        mark = got;
                        let _ = tx.send(crate::events::AppEvent::Download {
                            id: id.clone(),
                            msg: DlMsg::Progress(got, total),
                        });
                    }
                }
                if got == 0 {
                    let _ = std::fs::remove_file(&tmp);
                    return Err("服务器返回空文件".into());
                }
                std::fs::rename(&tmp, &to).map_err(|e| e.to_string())?;
                Ok(got)
            })();
            let msg = match res {
                Ok(n) => DlMsg::Done(n),
                Err(e) => DlMsg::Err(e.to_string()),
            };
            let _ = tx.send(crate::events::AppEvent::Download { id, msg });
        });
        self.claim(crate::events::Task::Download);
        *self.rt.dl_progress_mut() = Some((ep.id.clone(), 0, 0));
        *self.rt.dl_err_mut() = None;
        crate::log_info!("download", "开始下载 {}", ep.title);
        self.toast("开始下载整集…", cx);
    }

    /// 删除本机文件（真壳 `data-del-offline`）：文件、缓存、`downloaded` 标记一起清。
    pub fn dl_remove(&mut self, id: &str, cx: &mut Context<Self>) {
        let before = self.library.dl_files().len();
        if let Some(f) = self.library.dl_files().iter().find(|f| f.id == id).cloned() {
            let _ = std::fs::remove_file(&f.path);
        }
        // 文件名可能和集 id 不完全同名（safe_id 会替换非法字符），两种都试一次
        if let Some(p) = local_media(id) {
            let _ = std::fs::remove_file(p);
        }
        self.library.downloaded_mut().remove(id);
        self.refresh_media();
        let gone = before.saturating_sub(self.library.dl_files().len());
        crate::log_info!("download", "删除本机文件 {id} · 移除 {gone} 个");
        self.save();
        self.toast("已从本机删除", cx);
    }

    /// 下载进度 / 结果（由 `app::dispatch` 在收到 `AppEvent::Download` 时调用）。
    pub fn download_msg(&mut self, id: String, msg: DlMsg, cx: &mut Context<Self>) -> bool {
        if let DlMsg::Progress(got, total) = msg {
            *self.rt.dl_progress_mut() = Some((id, got, total));
            return true;
        }
        self.done(crate::events::Task::Download);
        *self.rt.dl_progress_mut() = None;
        match msg {
            DlMsg::Done(n) => {
                self.library.downloaded_mut().insert(id.clone());
                self.refresh_media();
                self.save();
                crate::log_info!("download", "完成 {id} · {n} B");
                *self.ui.toast_mut() = Some(format!("已下载到本机 · {}", bytes_label(n)));
            }
            DlMsg::Err(e) => {
                crate::log_warn!("download", "失败 {id}：{e}");
                *self.rt.dl_err_mut() = Some((id, e.clone()));
                *self.ui.toast_mut() = Some(format!("下载失败：{e}"));
            }
            DlMsg::Progress(..) => {}
        }
        // 自动下载队列接着下一集；离线容量 / 队列外清理也在完成时落一次
        self.cleanup_offline(cx);
        self.pump_auto_download(cx);
        true
    }

    /// 下载中那一行的进度百分比；总大小未知时返回 None（表里显示「准备中」）。
    pub fn dl_pct(&self) -> Option<(f32, u64, u64)> {
        let (_, got, total) = self.rt.dl_progress().as_ref()?;
        if *total == 0 {
            return None;
        }
        Some(((*got as f32 / *total as f32) * 100., *got, *total))
    }
}
