//! 桌面壁纸进程与主播放器的实时同步（文件 IPC）。
//!
//! - 主进程：每个 tick 把「当前集 id / 标题 / 播放位置 / 是否在播」写进
//!   `store::dir()/desktop-wp-sync.json`（400ms 一次或状态变化立即写）。
//! - 壁纸进程（`MYT_DESKTOP_WP=1`）：每 tick 读一次同步文件，按本地时钟外推进度
//!   与字幕逐词推进；不写 `state.json`（见 `persist::save` 守卫）。

use crate::app::*;
use gpui::Context;
use std::time::Instant;

impl AppState {
    /// 主进程侧：发布当前播放态。
    pub(crate) fn desktop_sync_publish(&mut self) {
        let now = Instant::now();
        // 没有当前集或正在播直播电台：发布空快照，让壁纸退出旧单集，
        // 不能停在上一集继续外推进度。
        let Some(ep) = self
            .current_episode()
            .cloned()
            .filter(|_| !self.library.live())
        else {
            self.ui
                .desktop_sync_mut()
                .publish("", "", "", "", 0, 0, false, now);
            return;
        };
        let elapsed_ms = (self.library.elapsed().max(0.) * 1000.) as u64;
        let playing = self.library.playing();
        self.ui.desktop_sync_mut().publish(
            &ep.id, &ep.title, &ep.show, &ep.slug, ep.seconds, elapsed_ms, playing, now,
        );
    }

    /// 壁纸进程侧：拉取同步并应用到本地视图，返回是否有可见变化。
    pub(crate) fn desktop_sync_apply(&mut self, _cx: &mut Context<Self>) -> bool {
        let now = Instant::now();
        let Some(view) = self.ui.desktop_sync_mut().tick(now) else {
            return false;
        };
        let mut dirty = false;
        if view.id_changed {
            // 单集身份同步：壁纸进程本地队列换成当前集（仅内存，不落盘），字幕换稿。
            let ep = crate::data::Episode {
                id: view.id.clone(),
                title: view.title.clone(),
                show: view.show.clone(),
                slug: view.slug.clone(),
                seconds: view.seconds,
                ..Default::default()
            };
            *self.library.queue_mut() = vec![ep];
            *self.library.current_mut() = 0;
            *self.rt.doc_mut() = crate::transcript::cached_by_id(&view.id);
            dirty = true;
        }
        let secs = (view.elapsed_ms.max(0.) / 1000.) as f32;
        if (self.library.elapsed() - secs).abs() > 0.005 {
            *self.library.elapsed_mut() = secs;
            dirty = true;
        }
        if self.library.playing() != view.playing {
            *self.library.playing_mut() = view.playing;
            dirty = true;
        }
        dirty
    }
}
