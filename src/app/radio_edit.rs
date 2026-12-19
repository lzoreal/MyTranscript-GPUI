//! 每日 / 每周「个人电台」：从摘录本挑近期片段拼成一期电台（显示在队列页卡片里），
//! 点任意一段就直接跳到那一集的那个时间点开播。选段纯逻辑在 `mt_core::radio_edit`。

use crate::app::*;
use mt_core::radio_edit;

impl AppState {
    /// 生成今日（`days = 1`）/ 本周（`days = 7`）个人电台。
    pub fn radio_build(&mut self, days: u32, cx: &mut Context<Self>) {
        let now = crate::word::now_ms();
        let n = if days >= 7 {
            radio_edit::RADIO_WEEK_N
        } else {
            radio_edit::RADIO_DAY_N
        };
        let segs = radio_edit::pick(self.library.excerpts(), now, days, n);
        if segs.is_empty() {
            self.toast("摘录本还是空的：先摘几句金句，再生成个人电台。", cx);
            return;
        }
        let mins = (radio_edit::total_secs(&segs) / 60.0).round().max(1.0) as u32;
        let label = format!(
            "{}个人电台 · {} 段 · 约 {} 分钟",
            if days >= 7 { "本周" } else { "今日" },
            segs.len(),
            mins
        );
        let count = segs.len();
        self.ui.set_radio(label.clone(), segs);
        self.save();
        self.toast(format!("{label} 已生成（{count} 段可点播）"), cx);
        cx.notify();
    }

    /// 清空当前个人电台（队列页「清空」）。
    pub fn radio_clear(&mut self, cx: &mut Context<Self>) {
        if self.ui.radio_segs().is_empty() {
            return;
        }
        self.ui.set_radio(String::new(), Vec::new());
        self.save();
        self.toast("已清空个人电台", cx);
        cx.notify();
    }

    /// 播放个人电台第 `i` 段：切到对应单集并跳到摘录起点。
    pub fn radio_seg_play(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(seg) = self.ui.radio_segs().get(i).cloned() else {
            return;
        };
        let Some(ep) = self.find_ep_any(&seg.ep) else {
            self.toast("这一段对应的单集不在本地目录里。", cx);
            return;
        };
        self.start_episode_at(&ep, seg.t.max(0.0) as f32);
    }

    /// 「导出混剪 m4a」：把当前电台各段用本机 ffmpeg 裁出并拼成一个离线 m4a。
    /// 每段对应的单集都必须已经下载到本机（没下到的会直接点名提示先下载）。
    pub fn radio_export_mix(&mut self, cx: &mut Context<Self>) {
        let segs = self.ui.radio_segs().clone();
        if segs.is_empty() {
            self.toast("电台是空的：先生成今日或本周个人电台。", cx);
            return;
        }
        let Some(ff) = crate::video::ffmpeg_path() else {
            self.toast("没有找到 ffmpeg，无法导出离线混剪。", cx);
            return;
        };
        let mut inputs: Vec<(std::path::PathBuf, f64, f64)> = Vec::new();
        for seg in &segs {
            let title = if seg.title.is_empty() {
                "（未知单集）".to_string()
            } else {
                short(&seg.title, 20)
            };
            let Some(ep) = self.find_ep_any(&seg.ep) else {
                self.toast(format!("「{title}」不在本地目录里，无法导出混剪。"), cx);
                return;
            };
            let Some(path) = crate::app::soundbite::local_audio(&ep) else {
                self.toast(
                    format!("「{title}」还没下载到本机：先在单集页「⤓ 整集下载」，再导出混剪。"),
                    cx,
                );
                return;
            };
            let start = seg.t.max(0.0);
            let span = (seg.end - start).max(1.0);
            inputs.push((path, start, span));
        }
        let dir = crate::app::dirs_export().join("radio-mix");
        let _ = std::fs::create_dir_all(&dir);
        let out = dir.join(format!("radio-mix-{}.m4a", crate::word::now_ms()));
        let tx = self.rt.bus().sender();
        let n = inputs.len();
        let out_bg = out.clone();
        let ff_bg = ff.clone();
        crate::task::spawn("radio-mix", move || {
            let res = radio_mix_run(&ff_bg, &inputs, &out_bg);
            let _ = tx.send(crate::events::AppEvent::RadioMix(res));
        });
        self.toast(format!("正在把 {n} 段混剪成 m4a…"), cx);
        cx.notify();
    }
}

/// 纯 ffmpeg 调用：每段 `-ss/-t -i` 裁出，`aresample + concat` 拼成一条音轨，输出 AAC 128k m4a。
pub(crate) fn radio_mix_run(
    ff: &std::path::Path,
    inputs: &[(std::path::PathBuf, f64, f64)],
    out: &std::path::Path,
) -> Result<String, String> {
    if inputs.is_empty() {
        return Err("没有可混剪的片段".into());
    }
    let mut cmd = std::process::Command::new(ff);
    cmd.args(["-hide_banner", "-loglevel", "error", "-y"]);
    for (path, start, span) in inputs {
        cmd.arg("-ss")
            .arg(format!("{start:.3}"))
            .arg("-t")
            .arg(format!("{span:.3}"))
            .arg("-i")
            .arg(path);
    }
    let mut fg = String::new();
    for i in 0..inputs.len() {
        fg.push_str(&format!("[{i}:a]aresample=44100,asetpts=N/SR/TB[a{i}];"));
    }
    for i in 0..inputs.len() {
        fg.push_str(&format!("[a{i}]"));
    }
    fg.push_str(&format!("concat=n={}:v=0:a=1[out]", inputs.len()));
    cmd.args(["-filter_complex", &fg, "-map", "[out]"])
        .args(["-c:a", "aac", "-b:a", "128k"])
        .arg(out)
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::piped());
    match cmd.output() {
        Ok(o) if o.status.success() && out.exists() => Ok(out.display().to_string()),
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
        Err(e) => Err(format!("无法运行 ffmpeg：{e}")),
    }
}
