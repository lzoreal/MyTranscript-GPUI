//! 整集下载（真壳 downloads 插件）：把 `audio_url` 落到本机 `media/`。
//!
//! 落盘位置与 `soundbite` 共用：`<state>/media/<safe id>.<ext>`。
//! 下载在后台线程里跑，完成后由 `tick` 收结果、标 `downloaded`、toast 报大小。

use crate::app::soundbite::{bytes_label, media_dir, safe_id};
use crate::app::*;
use std::io::{Read, Write};
use std::sync::mpsc::channel;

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

impl AppState {
    /// 「⤓ 整集下载」：只声明一个在飞任务，避免重复写同一个文件。
    pub fn ep_download(&mut self, ep_id: &str, cx: &mut Context<Self>) {
        let Some(ep) = self
            .library
            .queue
            .iter()
            .find(|e| e.id == ep_id)
            .cloned()
            .or_else(|| self.current_episode().cloned())
        else {
            self.toast("找不到这一集", cx);
            return;
        };
        if ep.audio_url.is_empty() {
            self.toast("这一集没有音频地址，没法下载。", cx);
            return;
        }
        if self.rt.dl_rx.is_some() {
            self.toast("已经在下载另一集，等它下完。", cx);
            return;
        }
        let out = media_dir().join(format!("{}.{}", safe_id(&ep.id), ext_of(&ep.audio_url)));
        let (tx, rx) = channel();
        let id = ep.id.clone();
        let url = ep.audio_url.clone();
        let to = out.clone();
        std::thread::spawn(move || {
            let res = (|| -> Result<u64, String> {
                let resp = ureq::AgentBuilder::new()
                    .timeout(std::time::Duration::from_secs(120))
                    .build()
                    .get(&url)
                    .call()
                    .map_err(|e| e.to_string())?;
                let mut rdr = resp.into_reader();
                let mut f = std::fs::File::create(&to).map_err(|e| e.to_string())?;
                let mut buf = vec![0u8; 65536];
                let mut total = 0u64;
                loop {
                    let n = rdr.read(&mut buf).map_err(|e| e.to_string())?;
                    if n == 0 {
                        break;
                    }
                    f.write_all(&buf[..n]).map_err(|e| e.to_string())?;
                    total += n as u64;
                }
                if total == 0 {
                    let _ = std::fs::remove_file(&to);
                    return Err("服务器返回空文件".into());
                }
                Ok(total)
            })();
            let _ = tx.send((id, res));
        });
        self.rt.dl_rx = Some(rx);
        crate::log_info!("download", "开始下载 {}", ep.title);
        self.toast("开始下载整集…", cx);
    }

    /// tick 里收下载结果。
    pub fn ep_download_poll(&mut self) -> bool {
        let got = match self.rt.dl_rx.as_ref() {
            Some(rx) => rx.try_recv().ok(),
            None => None,
        };
        let Some((id, res)) = got else {
            return false;
        };
        self.rt.dl_rx = None;
        match res {
            Ok(n) => {
                self.library.downloaded.insert(id.clone());
                self.save();
                crate::log_info!("download", "完成 {id} · {n} B");
                self.ui.toast = Some(format!("已下载到本机 · {}", bytes_label(n)));
            }
            Err(e) => {
                crate::log_warn!("download", "失败 {id}：{e}");
                self.ui.toast = Some(format!("下载失败：{e}"));
            }
        }
        true
    }
}
