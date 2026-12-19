//! 实时识别（真壳 `#liveBtn` / `#liveBar` 的 GPUI 落地）。
//!
//! 真壳在 WebView 里用 WASM 流式解码播放音频；GPUI 壳直接复用播放引擎解码出的 PCM
//! （`audio::Shared::tap_push` → 16k 单声道），后台线程每攒够 ~5 秒就交给本机
//! faster-whisper 跑一遍，把最新一句写回 `#liveBar`。开关只控制这次会话，
//! 不再拿「实时识别」按钮去切换 `liveAsr` 模块开关。

use crate::app::*;
use crate::theme::Palette;
use gpui::{Context, Div, MouseButton, div, px};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

/// 每次送进 whisper 的采样数：16k × 5s。
const CHUNK: usize = 16_000 * 5;
/// 上限 10 秒，网络抖动攒多了也只送最近 10 秒。
const MAX_CHUNK: usize = 16_000 * 10;

impl AppState {
    /// 抽屉里的「实时识别」按钮：开 → 起会话；开过再点 → 停。
    pub fn live_toggle(&mut self, cx: &mut Context<Self>) {
        if self.rt.live_on() {
            self.live_stop(cx);
            return;
        }
        if !self.module_on("liveAsr") {
            self.toast("实时识别模块已在设置里关闭", cx);
            return;
        }
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("先选一集，再开启实时识别。", cx);
            return;
        };
        if ep.audio_url.trim().is_empty() {
            self.toast("这一集没有可采集的音频地址。", cx);
            return;
        }
        let eng = self.rt.asr_engine();
        if !eng.ok {
            self.toast("当前平台没有流式实时识别，请用「整集预转写」。", cx);
            return;
        }
        let model = match self.prefs.asr_model().as_str() {
            "en-standard" | "whisper-base-en" => "base.en",
            _ => "small.en",
        }
        .to_string();
        let was_paused = !self.library.playing();
        if was_paused {
            // 先起播再开采样：暂停时音频引擎不出 PCM，实时识别会一直停在「识别中…」。
            // 若这集还没起过播放，play_current 会清一次 live 会话（此时尚未开启，无副作用）。
            self.set_playing(true);
        }
        let seq = self.rt.live_seq() + 1;
        *self.rt.live_seq_mut() = seq;
        let cancel = Arc::new(AtomicBool::new(false));
        *self.rt.live_cancel_mut() = Some(cancel.clone());
        *self.rt.live_on_mut() = true;
        *self.rt.live_err_mut() = false;
        *self.rt.live_text_mut() = "实时识别中…".into();
        self.rt.live_lines_mut().clear();
        *self.rt.live_progress_mut() = 0.35;
        let audio = self.rt.audio().clone();
        audio.live_tap(true);
        let tx = self.rt.bus().sender();
        let ep_id = ep.id.clone();
        crate::task::spawn("live-asr", move || {
            live_worker(seq, ep_id, eng, model, audio, cancel, tx)
        });
        self.toast(
            if was_paused {
                "已开始播放并开启实时识别：每 ~5 秒识别一批，只显示本次结果"
            } else {
                "实时识别已开启：每 ~5 秒识别一批，只显示本次结果，不写回文字稿"
            },
            cx,
        );
        cx.notify();
    }

    /// 实时识别条上的「复制」：把本次会话识别出的全部行（带时间戳）写进剪贴板。
    pub fn live_copy(&mut self, cx: &mut Context<Self>) {
        let lines = self.rt.live_lines().to_vec();
        if lines.is_empty() {
            self.toast("还没有识别出文字，等几秒再复制", cx);
            return;
        }
        let text = lines
            .iter()
            .map(|l| format!("[{}] {}", crate::data::clock(l.at), l.text.trim()))
            .collect::<Vec<_>>()
            .join("\n");
        crate::app::copy_to_clipboard(&text);
        self.toast(format!("已复制 {} 行实时识别文本", lines.len()), cx);
    }

    /// 不通知 UI 的停止（换集 `play_current` 里调用）。
    pub fn live_stop_silent(&mut self) {
        if !self.rt.live_on() {
            return;
        }
        if let Some(c) = self.rt.live_cancel_mut().take() {
            c.store(true, Ordering::Relaxed);
        }
        self.rt.audio().live_tap(false);
        *self.rt.live_on_mut() = false;
        *self.rt.live_err_mut() = false;
        self.rt.live_text_mut().clear();
        self.rt.live_lines_mut().clear();
        *self.rt.live_progress_mut() = 0.;
    }

    /// 收到实时识别结果：追加到本次会话的字幕行（不写回原文字稿）。
    /// whisper 是按 ~5 秒批次识别的，行的起点用「当前播放位置 - 5s」近似。
    pub fn live_append_line(&mut self, text: &str) {
        let at = (self.library.elapsed() - 5.0).max(0.);
        live_push_line(self.rt.live_lines_mut(), at, text);
    }

    pub fn live_stop(&mut self, cx: &mut Context<Self>) {
        if !self.rt.live_on() {
            return;
        }
        self.live_stop_silent();
        cx.notify();
    }

    /// 实时识别条：真壳 `.livebar`（absolute right:20 top:84，圆点 + 最新文本 + 停止 + 底部进度条）。
    pub fn live_bar_layer(&mut self, p: &Palette, cx: &mut Context<Self>) -> Option<Div> {
        if !self.rt.live_on() || self.ui.page() != Page::Reader {
            return None;
        }
        let err = self.rt.live_err();
        let txt = self.rt.live_text().to_string();
        let pct = self.rt.live_progress().clamp(0., 1.);
        let dot_color = if err {
            gpui::Rgba {
                r: 0.788,
                g: 0.388,
                b: 0.388,
                a: 1.,
            }
        } else {
            p.accent
        };
        let stop = div()
            .id("live-stop")
            .tooltip(crate::ui::tip("停止本次实时识别并恢复原文字稿"))
            .px(px(6.))
            .py(px(2.))
            .text_size(px(10.5))
            .font_family("Consolas")
            .text_color(p.accent_ink)
            .cursor_pointer()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.live_stop(cx)))
            .child(if err { "关闭" } else { "停止" });
        let copy = div()
            .id("live-copy")
            .tooltip(crate::ui::tip("复制本次实时识别的全部行（带时间戳）"))
            .px(px(6.))
            .py(px(2.))
            .text_size(px(10.5))
            .font_family("Consolas")
            .text_color(p.muted)
            .cursor_pointer()
            .on_mouse_down(
                MouseButton::Left,
                cx.listener(|_, _, _, cx| cx.stop_propagation()),
            )
            .on_click(cx.listener(|this, _, _, cx| this.live_copy(cx)))
            .child("复制");
        let row = div()
            .flex()
            .items_center()
            .gap(px(8.))
            .child(
                div()
                    .w(px(7.))
                    .h(px(7.))
                    .rounded_full()
                    .flex_none()
                    .bg(dot_color),
            )
            .child(
                div()
                    .flex_1()
                    .min_w_0()
                    .overflow_hidden()
                    .whitespace_nowrap()
                    .text_size(px(10.5))
                    .line_height(px(13.65))
                    .font_family("Consolas")
                    .text_color(p.muted)
                    .child(txt),
            )
            .children((!err).then_some(copy))
            .child(stop);
        let meter = div()
            .w_full()
            .h(px(3.))
            .rounded(px(2.))
            .bg(p.line)
            .overflow_hidden()
            .child(div().h_full().w(px(338. * pct)).bg(p.accent));
        Some(
            div()
                .absolute()
                .top(px(84.))
                .right(px(20.))
                .w(px(360.))
                .flex()
                .flex_col()
                .gap(px(8.))
                .px(px(11.))
                .py(px(7.))
                .pb(px(10.))
                .rounded(px(8.))
                .border_1()
                .border_color(p.line)
                .bg(p.bg)
                .child(row)
                .when(!err, |d| d.child(meter)),
        )
    }
}

/// 追加一句实时识别文本。连续重复（同一批被重跑）跳过；新结果若包含上一行
/// （滑窗把同一句识别得更完整）则就地覆盖；最多保留 240 行与真壳一致。
pub(crate) fn live_push_line(
    lines: &mut Vec<crate::state::runtime::LiveLine>,
    at: f32,
    text: &str,
) -> bool {
    let text = text.trim();
    if text.is_empty() {
        return false;
    }
    if let Some(last) = lines.last_mut() {
        if last.text == text {
            return false;
        }
        if text.starts_with(last.text.as_str()) {
            last.text = text.to_string();
            return true;
        }
    }
    lines.push(crate::state::runtime::LiveLine {
        at: at.max(0.),
        text: text.to_string(),
    });
    if lines.len() > 240 {
        let cut = lines.len() - 240;
        lines.drain(..cut);
    }
    true
}

fn live_worker(
    seq: u64,
    ep: String,
    eng: Arc<crate::asr::Engine>,
    model: String,
    audio: crate::audio::Audio,
    cancel: Arc<AtomicBool>,
    tx: std::sync::mpsc::Sender<crate::events::AppEvent>,
) {
    let dir = crate::store::dir().join("asr");
    let _ = std::fs::create_dir_all(&dir);
    let mut stream = match crate::asr::LiveAsr::open(&eng, &model, "en") {
        Ok(s) => s,
        Err(e) => {
            let _ = tx.send(crate::events::AppEvent::LiveAsr {
                ep,
                seq,
                res: Err(e),
            });
            return;
        }
    };
    let mut pending: Vec<i16> = Vec::new();
    let mut idx: u64 = 0;
    loop {
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        pending.extend(audio.live_pcm());
        if pending.len() < CHUNK {
            std::thread::sleep(Duration::from_millis(250));
            continue;
        }
        if pending.len() > MAX_CHUNK {
            let cut = pending.len() - MAX_CHUNK;
            pending.drain(..cut);
        }
        let batch: Vec<i16> = std::mem::take(&mut pending);
        // 静音不送模型（whisper 对纯静音容易幻觉出固定句子）
        let rms = (batch.iter().map(|&s| (s as f64) * (s as f64)).sum::<f64>()
            / batch.len().max(1) as f64)
            .sqrt();
        crate::log_debug!("live", "batch {} samples rms={:.0}", batch.len(), rms);
        if rms < 150. {
            continue;
        }
        idx += 1;
        let path = dir.join(format!("live-{seq}-{idx}.wav"));
        let res = (|| -> crate::error::AppResult<String> {
            std::fs::write(&path, crate::asr::wav_bytes_16k(&batch)).map_err(|e| e.to_string())?;
            stream.run(&path)
        })();
        let _ = std::fs::remove_file(&path);
        crate::log_debug!("live", "transcribe ok={}", res.is_ok());
        if cancel.load(Ordering::Relaxed) {
            break;
        }
        match res {
            Ok(text) => {
                if !text.is_empty() {
                    let _ = tx.send(crate::events::AppEvent::LiveAsr {
                        ep: ep.clone(),
                        seq,
                        res: Ok(text),
                    });
                }
            }
            Err(e) => {
                let _ = tx.send(crate::events::AppEvent::LiveAsr {
                    ep: ep.clone(),
                    seq,
                    res: Err(e),
                });
                break;
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::live_push_line;
    use crate::state::runtime::LiveLine;

    #[test]
    fn live_lines_dedupe_grow_and_cap() {
        let mut v: Vec<LiveLine> = Vec::new();
        assert!(!live_push_line(&mut v, 0., "   "));
        assert!(live_push_line(&mut v, 1., " hello"));
        assert!(!live_push_line(&mut v, 2., "hello"));
        assert!(live_push_line(&mut v, 3., "hello world"));
        assert_eq!(v.len(), 1);
        assert_eq!(v[0].text, "hello world");
        assert!(live_push_line(&mut v, 4., "next"));
        assert_eq!(v.len(), 2);
        for i in 0..300 {
            live_push_line(&mut v, i as f32, &format!("line {i}"));
        }
        assert_eq!(v.len(), 240);
        assert_eq!(v.last().unwrap().text, "line 299");
    }
}
