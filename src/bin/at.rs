#![allow(clippy::print_stdout)] // 命令行诊断工具：stdout 就是它唯一的输出通道
use std::sync::atomic::Ordering;
use std::time::Duration;

fn main() {
    let a = gpui_probe::audio::Audio::new();
    let url = std::env::args().nth(1).unwrap_or_else(|| {
        "https://serve.castfire.com/audio/8238845/8238845_2026-04-14-014345.192.mp3?rssID=6399"
            .to_string()
    });
    println!("play {url}");
    a.play(&url, "test", 60_000);
    for i in 0..15 {
        std::thread::sleep(Duration::from_millis(1000));
        println!(
            "{i}s pos={:.2} len={:.2} playing={} paused={} loading={} err={:?}",
            a.shared.pos(),
            a.shared.len(),
            a.shared.is_playing(),
            a.shared.paused.load(Ordering::Relaxed),
            a.shared.loading.load(Ordering::Relaxed),
            a.shared.err.lock().unwrap().clone(),
        );
        if i == 6 {
            a.seek(30_000);
            println!("seek -> 30s");
        }
    }
}
