use crate::app::*;
use crate::state::ui::SearchTab;
use gpui::Context;
impl AppState {
    /// 每帧/每 tick 的信号泵。返回 `true` 表示「这一 tick 改了可见状态」，
    /// 调用方据此决定是否 `cx.notify()`——空闲时不再无脑重绘（旧版 100ms 必 notify，
    /// 一秒钟重建 10 次整棵树，任务管理器里能稳定看到 10%+ 单核占用）。
    ///
    /// 各段按原顺序调 `poll_*`（实现在 `tick_poll.rs` / `tick_video.rs`）；
    /// 状态机里**顺序敏感**的段（复读/起播纠偏、翻译前瞻、静音跳过）不要交叉。
    pub fn tick(&mut self, cx: &mut Context<Self>) -> bool {
        let prof = crate::log::boot_on();
        let mut last = std::time::Instant::now();
        let mut parts: Vec<(&'static str, u128)> = Vec::new();
        let mark = |name: &'static str,
                    parts: &mut Vec<(&'static str, u128)>,
                    last: &mut std::time::Instant| {
            if prof {
                let now = std::time::Instant::now();
                parts.push((name, now.duration_since(*last).as_micros()));
                *last = now;
            }
        };
        let mut dirty = false;
        let mut why = 0u8;
        if self.poll_theme_hot() {
            dirty = true;
        }
        if self.theme_fx_active() {
            *self.ui.fx_phase_mut() = self.ui.fx_phase().wrapping_add(1);
            dirty = true;
        }
        let radio_catalog_updated = crate::feed::take_radio_catalog_updated();
        if crate::data::take_year_end_updated() || radio_catalog_updated {
            dirty = true;
        }
        if radio_catalog_updated {
            // 完整目录刚下载/替换：当前若停留在某电台目录 key，重新从本地目录取一次，避免停在旧兜底列表。
            let key = self.library.radio_key().to_string();
            let url = if key == "all" {
                crate::feed::radio_top_url()
            } else if let Some(cat) = key.strip_prefix("cat:") {
                crate::feed::radio_category_url(cat)
            } else if let Some(q) = key.strip_prefix("q:") {
                crate::feed::radio_search_url(q)
            } else {
                String::new()
            };
            if !url.is_empty() {
                self.radio_load(key, url, cx);
            }
        }
        self.float_sync(cx);
        self.caption_publish_sync();
        mark("pre", &mut parts, &mut last);
        // 后台结果统一在这里泵干（单通道，见 `app::dispatch`）
        if self.drain_events(cx) {
            dirty = true;
            why |= 1;
        }
        mark("drain", &mut parts, &mut last);
        // 搜索页文字稿库需要读索引集缓存：只在 tick 里发起后台读盘，页面渲染只读内存。
        if self.ui.page() == Page::Search
            && self.ui.search_tab() == SearchTab::Library
            && !self.ui.query().is_empty()
        {
            self.ensure_search_docs();
        }
        // 截图/自动化：`MYT_QUOTE=<句下标>`，等文字稿到位后生成金句卡并开预览（只做一次）。
        if self.poll_quote(cx) {
            dirty = true;
        }
        self.poll_video(cx);
        if self.poll_practice() {
            dirty = true;
        }
        if self.poll_show_skip() {
            dirty = true;
        }
        if self.tick_radio(cx) {
            dirty = true;
        }
        if self.poll_toast(cx) {
            dirty = true;
        }
        self.poll_tr_prime(cx);
        self.poll_silence(cx);
        self.poll_probe_hooks(cx);
        if self.poll_ads() {
            dirty = true;
        }
        if self.poll_mcp_outbox(cx) {
            dirty = true;
        }
        if self.poll_sleep() {
            dirty = true;
        }
        // 订阅自动化：定时刷新（间隔到点才发网络，不等同每 tick 请求）
        self.poll_auto_refresh(cx);
        if self.poll_audio_error() {
            dirty = true;
        }
        // 拖动进度条收尾：正常是 `mouse_up` 提交；鼠标甩出控件就收不到那个事件，
        // 这里按「400ms 没有新的拖动事件」判松手，免得进度条被冻在手上。
        if self
            .ui
            .scrub_at()
            .is_some_and(|t| t.elapsed() >= std::time::Duration::from_millis(400))
        {
            self.scrub_end();
            dirty = true;
        }
        if self.poll_art_motion() {
            dirty = true;
            why |= 2;
        }
        mark("polls", &mut parts, &mut last);
        if self.chrome_tick() {
            dirty = true;
            why |= 4;
        }
        mark("chrome", &mut parts, &mut last);
        // 桌面壁纸实时同步：主进程发布播放态；壁纸进程拉取并按本地时钟外推。
        if crate::probe::on("MYT_DESKTOP_WP") {
            if self.desktop_sync_apply(cx) {
                dirty = true;
            }
        } else {
            self.desktop_sync_publish();
        }
        // 插件业务能力域：同步真实书库/设置/播放器/笔记快照，并落实插件写命令。
        if crate::services::plugin_capabilities::tick(self) {
            dirty = true;
        }
        // 系统媒体卡片（SMTC）：只在状态变化时发命令
        self.smtc_sync();
        // 播放时 5s 一存（进度最多丢 5s），静置 20s 一存。写盘本身已在后台线程，
        // 这里省的是主线程上构造 Saved 快照的那几 ms。
        let save_every = if self.library.playing() { 5 } else { 20 };
        if self.rt.last_save().elapsed().as_secs() >= save_every {
            self.save();
        }
        mark("save", &mut parts, &mut last);
        if prof {
            let total: u128 = parts.iter().map(|p| p.1).sum();
            if dirty {
                crate::log::boot(&format!("tickdirty why={why} total={total}us"));
            }
            if total > 2500 {
                let line: Vec<String> = parts
                    .iter()
                    .filter(|p| p.1 > 300)
                    .map(|p| format!("{}={}us", p.0, p.1))
                    .collect();
                crate::log::boot(&format!("tickprof {}", line.join(" ")));
            }
        }
        dirty
    }

    /// 下一次 tick 的间隔：播放/迷你窗要跟帧，空闲时放慢到 400ms。
    /// hover 渐变由 `drive_hover` 自己的 16ms 循环驱动，不再把主 tick 拉紧。
    pub(crate) fn tick_delay(&self) -> std::time::Duration {
        if self.theme_fx_active() {
            std::time::Duration::from_millis(33)
        } else if self.ui.chrome_animating() {
            std::time::Duration::from_millis(16)
        } else if self.library.playing() || self.rt.vid_playing() || self.ui.float_open() {
            // 30fps。以前是 50ms（20fps），因为那时阅读页一帧要重排 900 多句、单帧
            // 十几毫秒，30fps 会吃掉三分之一颗核；虚拟化之后单帧构树只要 1.7ms、
            // 实测 30fps 常驻约 0.15 核，逐词下划线才跟得上说话的节奏。
            std::time::Duration::from_millis(33)
        } else {
            std::time::Duration::from_millis(400)
        }
    }
}
