//! 字幕中心的真实功能：精听刚才 15 秒（ffmpeg 截取 + 本地 ASR）、桌面字幕会话、应用选择。

use crate::app::*;
use crate::theme::Palette;
use gpui::{Context, Div, MouseButton, div, px};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};

impl AppState {
    fn clip_model(&self) -> &'static str {
        match self.prefs.asr_model().as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            _ => "small.en",
        }
    }

    /// 真壳 `clipNow(span)`：取当前播放位置前 `span` 秒（正在播放则补到 +1s，暂停 +0.4s），
    /// 用 ffmpeg 裁成 16k 单声道 WAV 后交给本机 LiveAsr 重新识别——不依赖文字稿。
    pub fn clip_now_click(&mut self, span: u32, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("没有正在播放的单集。", cx);
            return;
        };
        let dur = ep.seconds as f32;
        let now = self.library.elapsed();
        let mut end = now + if self.library.playing() { 1.0 } else { 0.4 };
        if dur > 0. {
            end = end.min(dur);
        }
        let start = (end - span as f32).max(0.);
        if end - start < 1.5 {
            self.toast("先播放几秒，再来精听刚才这一句。", cx);
            return;
        }
        let Some(ff) = crate::video::ffmpeg_path() else {
            self.toast("没有找到 ffmpeg，无法裁取刚才的音频。", cx);
            return;
        };
        let Some(eng) = ({
            let e = self.rt.asr_engine();
            if e.ok { Some(e) } else { None }
        }) else {
            self.toast("当前平台没有本地识别引擎，无法精听刚才。", cx);
            return;
        };
        let seq = crate::word::now_ms().saturating_add(1);
        *self.rt.clip_now_mut() = Some(crate::state::runtime::ClipNow {
            seq,
            span,
            loading: true,
            text: String::new(),
            error: String::new(),
        });
        let src = crate::app::soundbite::local_audio(&ep)
            .map(|p| p.display().to_string())
            .unwrap_or_else(|| ep.audio_url.clone());
        let model = self.clip_model().to_string();
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("clip-now", move || {
            let dir = crate::store::dir().join("asr");
            let _ = std::fs::create_dir_all(&dir);
            let wav = dir.join(format!("clip-now-{seq}.wav"));
            // 不走 piped stderr：Windows 上并发子进程会继承管道写端，ffmpeg 已退出也会等不到 EOF。
            let errlog = dir.join(format!("clip-err-{seq}.log"));
            let errfile = std::fs::File::create(&errlog);
            let status: Result<bool, String> = match errfile {
                Ok(f) => match crate::proc::hidden(&ff)
                    .args(["-hide_banner", "-loglevel", "error", "-y", "-ss"])
                    .arg(format!("{start:.2}"))
                    .arg("-t")
                    .arg(format!("{:.2}", end - start))
                    .arg("-i")
                    .arg(&src)
                    .args(["-vn", "-ac", "1", "-ar", "16000"])
                    .arg(&wav)
                    .stdin(std::process::Stdio::null())
                    .stdout(std::process::Stdio::null())
                    .stderr(std::process::Stdio::from(f))
                    .spawn()
                {
                    // 不等待子进程句柄：以输出 WAV 稳定落盘为完成信号，避免等待句柄卡死。
                    Ok(child) => wait_for_audio_file(child, &wav, &errlog, 90),
                    Err(e) => Err(e.to_string()),
                },
                Err(e) => Err(e.to_string()),
            };
            let err_text = std::fs::read_to_string(&errlog).unwrap_or_default();
            let _ = std::fs::remove_file(&errlog);
            let res = match status {
                Ok(true) => match crate::asr::LiveAsr::open(&eng, &model, "en") {
                    Ok(mut live) => live.run(&wav).map(|s| s.to_string()),
                    Err(e) => Err(e),
                },
                Ok(false) => Err(format!("裁取刚才的音频失败：{}", err_text.trim()).into()),
                Err(e) => Err(format!("无法运行 ffmpeg：{e}").into()),
            };
            let _ = std::fs::remove_file(&wav);
            let _ = tx.send(crate::events::AppEvent::ClipNow { seq, res });
        });
        if !ok
            && let Some(c) = self.rt.clip_now_mut().as_mut()
            && c.seq == seq
        {
            c.loading = false;
            c.error = "起后台线程失败，请重试".to_string();
        }
        cx.notify();
    }

    /// 关闭「精听刚才」浮层。
    pub fn clip_now_close(&mut self, cx: &mut Context<Self>) {
        *self.rt.clip_now_mut() = None;
        cx.notify();
    }

    /// 精听浮层（真壳 `#clipNowPop`）：标题「精听刚才 · 最近 15 秒 · 模型」+ 正文/加载/错误。
    pub fn clip_now_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        let c = self.rt.clip_now().clone()?;
        let body_text = if c.loading {
            "正在准备音频…".to_string()
        } else if !c.error.is_empty() {
            c.error.clone()
        } else if c.text.trim().is_empty() {
            "没有识别出这段音频里的文字。".to_string()
        } else {
            c.text.clone()
        };
        let body_color = if !c.error.is_empty() {
            gpui::Rgba {
                r: 0.79,
                g: 0.39,
                b: 0.39,
                a: 1.,
            }
        } else if c.loading {
            p.muted
        } else {
            p.ink
        };
        Some(
            div()
                .absolute()
                .right(px(24.))
                .bottom(px(118.))
                .w(px(420.))
                .rounded(p.r(10.))
                .border_1()
                .border_color(p.line)
                .bg(p.panel)
                .shadow(vec![
                    gpui::BoxShadow::new(px(0.), px(14.), p.shadow().into()).blur_radius(px(36.)),
                ])
                .flex()
                .flex_col()
                .on_mouse_down(
                    MouseButton::Left,
                    cx.listener(|_, _, _, cx| cx.stop_propagation()),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .px(px(14.))
                        .py(px(9.))
                        .border_b_1()
                        .border_color(p.hair())
                        .child(
                            div()
                                .text_size(crate::ui::fs(11.5))
                                .font_weight(gpui::FontWeight::MEDIUM)
                                .text_color(p.muted)
                                .child(format!(
                                    "精听刚才 · 最近 {} 秒 · {}",
                                    c.span,
                                    self.clip_model()
                                )),
                        )
                        .child(
                            self.rt.motion().hover_fade(
                                "clip-now-close",
                                p.muted,
                                p.muted,
                                p.muted,
                                p.bright,
                            )(
                                div()
                                    .id("clip-now-close")
                                    .relative()
                                    .size(px(24.))
                                    .rounded(p.r(5.))
                                    .flex()
                                    .items_center()
                                    .justify_center()
                                    .cursor_pointer()
                                    .child(self.rt.motion().hover_wash(
                                        "clip-now-close",
                                        gpui::Hsla::from(p.wash()),
                                        p.r(5.),
                                    ))
                                    .child("✕"),
                            )
                            .on_click(cx.listener(|this, _, _, cx| this.clip_now_close(cx))),
                        ),
                )
                .child(
                    div()
                        .px(px(14.))
                        .py(px(12.))
                        .text_size(crate::ui::fs(13.))
                        .line_height(crate::ui::fs(21.))
                        .text_color(body_color)
                        .child(body_text),
                ),
        )
    }

    /// 「选择应用」：刷新当前正在播放音频的桌面应用列表。
    pub fn caption_refresh_apps(&mut self, cx: &mut Context<Self>) {
        match crate::wasapi::audio_sessions() {
            Ok(list) => {
                let apps = list
                    .into_iter()
                    .map(|s| crate::state::runtime::CaptionApp {
                        pid: s.pid,
                        name: s.name,
                        active: s.active,
                    })
                    .collect();
                self.rt.set_caption_apps(apps);
            }
            Err(e) => self.toast(format!("打开应用选择失败：{e}"), cx),
        }
        cx.notify();
    }

    /// 开始桌面字幕会话；`pid=None` 采集默认输出设备混音。
    pub fn caption_start(&mut self, pid: Option<u32>, cx: &mut Context<Self>) {
        if !crate::wasapi::available() {
            self.toast("当前平台没有桌面字幕能力（仅桌面端可用）。", cx);
            return;
        }
        if !self.module_on("liveAsr") {
            self.toast("实时识别模块已在设置里关闭", cx);
            return;
        }
        self.caption_cancel_worker();
        let eng = self.rt.asr_engine();
        if !eng.ok {
            let msg = format!("桌面字幕失败：{}", eng.why);
            let s = self.rt.caption_mut();
            s.on = false;
            s.error = msg.clone();
            self.toast(msg, cx);
            cx.notify();
            return;
        }
        let seq = self.rt.caption_gen() + 1;
        *self.rt.caption_gen_mut() = seq;
        let cancel = Arc::new(AtomicBool::new(false));
        *self.rt.caption_cancel_mut() = Some(cancel.clone());
        *self.rt.caption_pid_mut() = pid;
        {
            let s = self.rt.caption_mut();
            s.on = true;
            s.listening = true;
            s.silent = false;
            s.text.clear();
            s.error.clear();
        }
        let model = self.clip_model().to_string();
        let tx = self.rt.bus().sender();
        let ok = crate::captions::spawn(eng, model, pid, cancel, tx, seq);
        if !ok {
            *self.rt.caption_cancel_mut() = None;
            *self.rt.caption_pid_mut() = None;
            {
                let s = self.rt.caption_mut();
                s.on = false;
                s.listening = false;
                s.silent = false;
                s.text.clear();
                s.error = "起后台字幕线程失败，请重试".to_string();
            }
            self.toast("起后台字幕线程失败，请重试", cx);
            cx.notify();
            return;
        }
        *self.ui.subs_pick_open_mut() = false;
        let (x, y, w, h) = self.ui.win_box();
        let px_x = (x + (w - 900.) / 2.).max(x + 8.);
        let px_y = (y + h - 210.).max(y + 8.);
        crate::floatwin::caption::publish(self.caption_snap());
        cx.spawn(async move |_, cx| {
            crate::floatwin::caption::open(cx, px_x, px_y);
        })
        .detach();
        let who = match pid {
            Some(p) => self
                .rt
                .caption_apps()
                .iter()
                .find(|a| a.pid == p)
                .map(|a| a.name.clone())
                .unwrap_or_else(|| format!("应用 {p}")),
            None => "整个系统混音".to_string(),
        };
        self.toast(format!("桌面字幕已开启 · 采集：{who}"), cx);
        cx.notify();
    }

    fn caption_snap(&self) -> crate::floatwin::caption::Snap {
        let s = self.rt.caption();
        crate::floatwin::caption::Snap {
            on: s.on,
            listening: s.listening,
            silent: s.silent,
            text: s.text.clone(),
            error: s.error.clone(),
        }
    }

    fn caption_cancel_worker(&mut self) {
        if let Some(c) = self.rt.caption_cancel_mut().take() {
            c.store(true, Ordering::Relaxed);
        }
    }

    /// 停止桌面字幕会话并关闭字幕悬浮窗。
    pub fn caption_stop(&mut self, cx: &mut Context<Self>) {
        // 让停止前排队中的 Caption 事件全部失效，避免旧 worker 的 on=true 把状态又翻回来。
        *self.rt.caption_gen_mut() += 1;
        self.caption_cancel_worker();
        *self.rt.caption_pid_mut() = None;
        {
            let s = self.rt.caption_mut();
            s.on = false;
            s.listening = false;
            s.silent = false;
            s.text.clear();
        }
        crate::floatwin::caption::publish(self.caption_snap());
        cx.spawn(async move |_, cx| {
            cx.update(crate::floatwin::caption::close);
        })
        .detach();
        self.toast("已停止桌面字幕", cx);
        cx.notify();
    }

    pub fn caption_toggle(&mut self, cx: &mut Context<Self>) {
        if self.rt.caption().on {
            self.caption_stop(cx);
        } else {
            let pid = self.rt.caption_pid();
            self.caption_start(pid, cx);
        }
    }

    /// 主窗 tick：字幕会话开着或悬浮窗开着时把最新状态推给字幕窗。
    pub(crate) fn caption_publish_sync(&mut self) {
        if self.rt.caption().on || crate::floatwin::caption::is_open() {
            crate::floatwin::caption::publish(self.caption_snap());
        }
    }
}

/// 轮询 ffmpeg 输出文件：大小 >44 且连续 6 次轮询（约 180ms）不再变化视为写完，
/// 错误日志非空且无产出则失败；超时不等待子进程句柄。绕开 Windows 上 GUI 进程等待子进程句柄卡死的问题。
fn wait_for_audio_file(
    mut child: std::process::Child,
    wav: &std::path::Path,
    errlog: &std::path::Path,
    secs: u64,
) -> Result<bool, String> {
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(secs);
    let mut last_len = 0u64;
    let mut stable = 0u32;
    loop {
        let len = std::fs::metadata(wav).map(|m| m.len()).unwrap_or(0);
        if len > 44 {
            if len == last_len {
                stable += 1;
                if stable >= 6 {
                    let err = std::fs::read_to_string(errlog).unwrap_or_default();
                    return Ok(err.trim().is_empty());
                }
            } else {
                last_len = len;
                stable = 0;
            }
        } else {
            let err = std::fs::read_to_string(errlog).unwrap_or_default();
            if !err.trim().is_empty() {
                std::thread::sleep(std::time::Duration::from_millis(400));
                let len2 = std::fs::metadata(wav).map(|m| m.len()).unwrap_or(0);
                if len2 <= 44 {
                    let _ = child.kill();
                    let _ = child.wait();
                    return Ok(false);
                }
            }
        }
        if std::time::Instant::now() >= deadline {
            let _ = child.kill();
            let _ = child.wait();
            return Err(format!("ffmpeg {secs} 秒内没有产出音频"));
        }
        std::thread::sleep(std::time::Duration::from_millis(30));
    }
}
