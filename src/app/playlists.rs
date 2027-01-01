use crate::app::*;
use crate::data::Episode;
use gpui::Context;
impl AppState {
    /// 统一入口：单集若不在队列里就追加到队尾再播，避免「点了没进队列」。
    /// 文件拖进窗口：音频进「本地文件」，视频进「视频/本地」，和真壳一样落地即用。
    pub fn import_paths(&mut self, paths: &[std::path::PathBuf], cx: &mut Context<Self>) {
        let mut audio = 0usize;
        let mut video = 0usize;
        for path in paths {
            let ext = path
                .extension()
                .and_then(|e| e.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            let size = std::fs::metadata(path).map(|m| m.len()).unwrap_or(0);
            match ext.as_str() {
                "mp3" | "m4a" | "aac" | "wav" | "flac" | "ogg" | "opus" => {
                    let p = path.to_string_lossy().to_string();
                    if !self.library.local_files().iter().any(|(x, _)| *x == p) {
                        self.library.local_files_mut().push((p, size));
                        audio += 1;
                    }
                }
                "mp4" | "mov" | "mkv" | "webm" | "m4v" => {
                    let p = path.to_string_lossy().to_string();
                    let name = path
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_else(|| p.clone());
                    if !self.library.videos().iter().any(|x| x.path == p) {
                        self.library
                            .videos_mut()
                            .push(crate::store::VideoItem { path: p, name });
                        video += 1;
                    }
                }
                _ => {}
            }
        }
        if audio + video == 0 {
            self.toast("拖进来的文件不是音频或视频。", cx);
            return;
        }
        self.save();
        self.toast(format!("已导入 {} 个音频、{} 个视频", audio, video), cx);
        cx.notify();
    }

    // ---------------- 播放列表（真壳 myt-playlists） ----------------

    /// 新建一个空列表（真壳 `defaultPlaylist()` / 对话框「或新建」）
    pub fn pl_new(&mut self, name: &str) -> usize {
        let at = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        self.library.playlists_mut().insert(
            0,
            crate::store::PlaylistSaved {
                id: format!("pl-{}", at),
                name: name.to_string(),
                items: Vec::new(),
                at,
            },
        );
        0
    }

    /// 真壳 `addToPlaylist(show, ep, listId)`：已在列表里就不重复加。
    pub fn pl_add(&mut self, list: Option<usize>, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先打开一集再收藏。", cx);
            return;
        };
        let idx = match list {
            Some(i) if i < self.library.playlists().len() => i,
            _ => {
                if self.library.playlists().is_empty() {
                    self.pl_new("稍后听");
                }
                0
            }
        };
        let p = &mut self.library.playlists_mut()[idx];
        if p.items.iter().any(|it| it.key == ep.slug && it.ep == ep.id) {
            let n = p.name.clone();
            self.toast(format!("已在「{}」里。", n), cx);
            return;
        }
        p.items.push(crate::store::PlItemSaved {
            key: ep.slug.clone(),
            ep: ep.id.clone(),
            title: ep.title.clone(),
            show: ep.show.clone(),
            date: ep.date.clone(),
            duration: format!("{}:{:02}", ep.seconds / 60, ep.seconds % 60),
        });
        let name = p.name.clone();
        *self.ui.sheet_mut() = None;
        self.ui.pl_name_mut().clear();
        self.save();
        self.toast(format!("已加入播放列表「{}」。", name), cx);
    }

    /// 对话框「加入」：填了名字就新建再纳入，否则进选中的列表。
    pub fn pl_confirm(&mut self, pick: usize, cx: &mut Context<Self>) {
        let name = self.ui.pl_name().trim().to_string();
        if name.is_empty() {
            self.pl_add(Some(pick), cx);
        } else {
            self.pl_new(&name);
            self.pl_add(Some(0), cx);
        }
    }

    /// 真壳 `playPlaylist(id)`：替换队列并播第一集。
    pub fn pl_play(&mut self, idx: usize, cx: &mut Context<Self>) {
        let Some(p) = self.library.playlists().get(idx).cloned() else {
            return;
        };
        if p.items.is_empty() {
            self.toast("这个播放列表是空的。", cx);
            return;
        }
        let playable: Vec<Episode> = p
            .items
            .iter()
            .filter_map(|it| {
                self.library
                    .episodes()
                    .iter()
                    .find(|e| e.slug == it.key && e.id == it.ep)
                    .cloned()
            })
            .collect();
        if playable.is_empty() {
            self.toast("播放列表里的单集都已经失效了。", cx);
            return;
        }
        let n = playable.len();
        let replaced = self.library.queue().len();
        *self.library.queue_mut() = playable;
        // 换队列后必须走 play_current（会重新起播 + 拉这集文字稿 + 支持本地离线文件回退）；
        // 光 set_playing(true) 在上一集音频还在内存时只会 resume 旧音频。
        *self.library.current_mut() = 0;
        *self.library.elapsed_mut() = 0.;
        *self.library.playing_mut() = true;
        self.play_current();
        self.save();
        self.toast(
            format!(
                "播放列表「{}」开始播放，共 {} 集。{}",
                p.name,
                n,
                if replaced > 0 {
                    format!("已替换原来的 {} 集队列。", replaced)
                } else {
                    String::new()
                }
            ),
            cx,
        );
    }
    pub fn pl_del(&mut self, idx: usize, cx: &mut Context<Self>) {
        if idx >= self.library.playlists().len() {
            return;
        }
        let p = self.library.playlists_mut().remove(idx);
        self.save();
        self.toast(format!("已删除播放列表「{}」。", p.name), cx);
    }
}
