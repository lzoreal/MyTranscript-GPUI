use crate::app::*;
use gpui::Context;
impl AppState {
    /// 迷你窗快照：真壳 `mini` 页面收到的就是这几个字段（标题 / meta / 当前句 / 进度）。
    pub(crate) fn mini_snap(&self) -> crate::floatwin::Snap {
        let ep = self.current_episode();
        let title = if self.library.live() {
            self.library.live_name().clone()
        } else {
            ep.map(|e| e.title.clone())
                .unwrap_or_else(|| "未在播放".into())
        };
        let meta = if self.library.live() {
            "直播".to_string()
        } else {
            match ep {
                Some(e) => format!("{} · {}", e.show, e.date),
                None => String::new(),
            }
        };
        let (en, zh) = if self.prefs.subtitles_on() {
            self.rt
                .doc()
                .as_ref()
                .and_then(|d| {
                    d.cues
                        .iter()
                        .rev()
                        .find(|c| c.t <= self.library.elapsed() as f64)
                })
                .map(|c| (c.en.clone(), c.zh.clone().unwrap_or_default()))
                .unwrap_or_default()
        } else {
            (String::new(), String::new())
        };
        crate::floatwin::Snap {
            title,
            meta,
            en,
            zh,
            pos: self.library.elapsed(),
            dur: ep.map(|e| e.seconds as f32).unwrap_or(0.),
            playing: self.library.playing(),
            live: self.library.live(),
            seed: ep.map(|e| e.slug.clone()).unwrap_or_default(),
            kind: self.prefs.kind(),
            pack: self.prefs.pack(),
        }
    }

    /// 主窗每 tick：推快照 + 执行迷你窗点下的按钮（真壳的 `mini-cmd` 回程）。
    pub(crate) fn float_sync(&mut self, cx: &mut Context<Self>) {
        *self.ui.float_open_mut() = crate::floatwin::is_open();
        // 迷你窗没开就别每 tick 克隆一份快照（标题/双语串/封面键都在里头）：主窗静置时的
        // 常驻开销大头之一。开着才推，开的那一帧由 toggle_float 负责首推。
        if self.ui.float_open() {
            crate::floatwin::publish(self.mini_snap());
        }
        let cmds = crate::floatwin::take_cmds();
        if cmds.is_empty() {
            return;
        }
        for c in cmds {
            match c {
                crate::floatwin::Cmd::Toggle => self.toggle_play(),
                crate::floatwin::Cmd::Prev => self.prev_episode(),
                crate::floatwin::Cmd::Next => self.next_episode(),
                crate::floatwin::Cmd::Back => self.skip_by(-15.),
                crate::floatwin::Cmd::Fwd => self.skip_by(30.),
                crate::floatwin::Cmd::Seek(s) => self.set_elapsed(s),
                crate::floatwin::Cmd::Close => {}
            }
        }
        cx.notify();
    }

    /// 打开桌面迷你窗（真壳 `open_mini`）：贴主窗右下角，已开则只激活。
    pub fn toggle_float(&mut self, cx: &mut Context<Self>) {
        if !self.module_on("floatWindow") {
            self.toast("悬浮窗模块已在设置里关闭", cx);
            return;
        }
        if crate::floatwin::is_open() {
            self.toast("迷你窗已经开着（右上角 ✕ 关掉）", cx);
            return;
        }
        let (x, y, w, h) = self.ui.win_box();
        let px_x = (x + w - 360.).max(x + 8.);
        let px_y = (y + h - 176.).max(y + 8.);
        *self.ui.float_open_mut() = true;
        let art = self.rt.art().clone();
        let motion = self.rt.motion().clone();
        cx.spawn(async move |_, cx| {
            crate::floatwin::open(cx, px_x, px_y, art, motion);
        })
        .detach();
        self.toast("已打开迷你窗（置顶、不占任务栏）", cx);
    }
}
