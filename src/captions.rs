//! 桌面字幕会话：WASAPI loopback 采集 → 本地实时识别（faster-whisper）→ `AppEvent::Caption`。
//!
//! 与播放器的「实时识别」不同：这里采集的是**系统混音**（或指定应用进程树），
//! 不依赖播放器解码 tap；真壳 `captions.rs` 的 100ms 分块这里通过 2.5s 滑窗
//! 交给本机 LiveAsr，采集线程与识别线程分开，识别时不会停止泵采样。

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc;
use std::time::{Duration, Instant};

use crate::asr::{Engine, LiveAsr, wav_bytes_16k};
use crate::events::AppEvent;

/// 送识别的窗口长度（16k 单声道采样数）：最近 8 秒。
const WINDOW: usize = 16_000 * 8;
/// 每次送识别的间隔（16k 采样）：约 2.5 秒。
const STEP: usize = 16_000 * 5 / 2;

/// 起一个桌面字幕会话线程；`pid=None` 采集默认输出设备混音。
pub fn spawn(
    engine: Arc<Engine>,
    model: String,
    pid: Option<u32>,
    cancel: Arc<AtomicBool>,
    tx: mpsc::Sender<AppEvent>,
    seq: u64,
) -> bool {
    crate::task::spawn("desktop-captions", move || {
        run(engine, &model, pid, cancel, tx, seq);
    })
}

fn send(
    tx: &mpsc::Sender<AppEvent>,
    seq: u64,
    text: String,
    listening: bool,
    silent: bool,
    active: bool,
    err: Option<String>,
) {
    let _ = tx.send(AppEvent::Caption {
        seq,
        text,
        listening,
        silent,
        active,
        err,
    });
}

fn run(
    engine: Arc<Engine>,
    model: &str,
    pid: Option<u32>,
    cancel: Arc<AtomicBool>,
    tx: mpsc::Sender<AppEvent>,
    seq: u64,
) {
    let mut capture = match match pid {
        Some(p) => crate::wasapi::Capture::open_process(p),
        None => crate::wasapi::Capture::open(),
    } {
        Ok(c) => c,
        Err(e) => {
            send(&tx, seq, String::new(), false, true, false, Some(e));
            return;
        }
    };
    let mut device_id = capture.device_id.clone();
    let mut pending: Vec<f32> = Vec::with_capacity(STEP * 2);
    let mut window: Vec<i16> = Vec::with_capacity(WINDOW + STEP * 2);
    let last_text = Arc::new(std::sync::Mutex::new(String::new()));
    let mut quiet_since: Option<Instant> = None;
    let mut last_packet = Instant::now();
    let mut last_check = Instant::now();
    let mut last_emit = Instant::now();
    let mut since_asr = 0usize;
    send(&tx, seq, String::new(), true, false, true, None);

    // 识别线程：滑窗拷贝 → WAV → LiveAsr；结果通过同一条 UI 通道回传。
    // 识别慢于采样间隔时只保留最新一段滑窗，避免无界队列堆积导致字幕延迟越拖越大。
    let (sample_tx, sample_rx) = mpsc::sync_channel::<Vec<i16>>(1);
    let asr_cancel = cancel.clone();
    let asr_tx = tx.clone();
    let asr_model = model.to_string();
    let asr_seq = seq;
    let asr_last_text = last_text.clone();
    let ok = crate::task::spawn("desktop-captions-asr", move || {
        let mut live = match LiveAsr::open(&engine, &asr_model, "en") {
            Ok(l) => l,
            Err(e) => {
                send(
                    &asr_tx,
                    asr_seq,
                    String::new(),
                    false,
                    true,
                    false,
                    Some(e.to_string()),
                );
                return;
            }
        };
        let dir = crate::store::dir().join("asr");
        let _ = std::fs::create_dir_all(&dir);
        let mut n = 0u64;
        while let Ok(samples) = sample_rx.recv() {
            if asr_cancel.load(Ordering::Relaxed) {
                break;
            }
            n += 1;
            let path = dir.join(format!("cap-{asr_seq}-{n}.wav"));
            let res = (|| -> crate::error::AppResult<String> {
                std::fs::write(&path, wav_bytes_16k(&samples)).map_err(|e| e.to_string())?;
                live.run(&path)
            })();
            let _ = std::fs::remove_file(&path);
            if asr_cancel.load(Ordering::Relaxed) {
                break;
            }
            match res {
                Ok(text) if !text.trim().is_empty() => {
                    *asr_last_text.lock().unwrap_or_else(|p| p.into_inner()) = text.clone();
                    send(&asr_tx, asr_seq, text, false, false, true, None);
                }
                Ok(_) => {
                    send(&asr_tx, asr_seq, String::new(), true, false, true, None);
                }
                Err(e) => {
                    send(
                        &asr_tx,
                        asr_seq,
                        String::new(),
                        false,
                        true,
                        false,
                        Some(e.to_string()),
                    );
                }
            }
        }
    });
    if !ok {
        cancel.store(true, Ordering::Relaxed);
        send(
            &tx,
            seq,
            String::new(),
            false,
            true,
            false,
            Some("起后台识别线程失败，请重试".into()),
        );
        return;
    }

    while !cancel.load(Ordering::Relaxed) {
        if let Err(e) = capture.pump(&mut pending) {
            match match pid {
                Some(p) => crate::wasapi::Capture::open_process(p),
                None => crate::wasapi::Capture::open(),
            } {
                Ok(c) => {
                    device_id = c.device_id.clone();
                    capture = c;
                    pending.clear();
                    quiet_since = None;
                    last_packet = Instant::now();
                    send(&tx, seq, String::new(), true, false, true, None);
                }
                Err(e2) => {
                    send(
                        &tx,
                        seq,
                        String::new(),
                        false,
                        true,
                        false,
                        Some(format!("音频设备不可用（{e}）；重连失败：{e2}")),
                    );
                    break;
                }
            }
        }
        if pid.is_none() && last_check.elapsed() > Duration::from_secs(2) {
            last_check = Instant::now();
            if let Ok(current) = crate::wasapi::default_render_id()
                && !current.is_empty()
                && current != device_id
                && let Ok(c) = crate::wasapi::Capture::open()
            {
                device_id = c.device_id.clone();
                capture = c;
                pending.clear();
                quiet_since = None;
                last_packet = Instant::now();
                send(&tx, seq, String::new(), true, false, true, None);
            }
        }
        if !pending.is_empty() {
            last_packet = Instant::now();
            let sum: f64 = pending.iter().map(|&s| (s as f64) * (s as f64)).sum();
            let rms = (sum / pending.len().max(1) as f64).sqrt() as f32;
            if rms < 0.0005 {
                quiet_since.get_or_insert_with(Instant::now);
            } else {
                quiet_since = None;
            }
            for s in pending.drain(..) {
                let v = (s.clamp(-1.0, 1.0) * 32767.0) as i16;
                window.push(v);
            }
            if window.len() > WINDOW + STEP {
                let cut = window.len() - WINDOW;
                window.drain(..cut);
            }
            since_asr += 1;
            if since_asr >= STEP && window.len() >= STEP && quiet_since.is_none() {
                since_asr = 0;
                let samples: Vec<i16> = window[window.len().saturating_sub(WINDOW)..].to_vec();
                let _ = sample_tx.try_send(samples);
            }
        }
        let silent = quiet_since
            .map(|t| t.elapsed() > Duration::from_secs(2))
            .unwrap_or(false)
            || last_packet.elapsed() > Duration::from_secs(2);
        let current = last_text.lock().unwrap_or_else(|p| p.into_inner()).clone();
        let listening = current.is_empty();
        if last_emit.elapsed() > Duration::from_secs(1) {
            last_emit = Instant::now();
            send(&tx, seq, current, listening, silent, true, None);
        }
        std::thread::sleep(Duration::from_millis(if silent { 30 } else { 10 }));
    }
    drop(sample_tx);
    capture.stop();
    send(&tx, seq, String::new(), false, false, false, None);
}
