#![allow(clippy::print_stdout)] // 命令行诊断工具：stdout 就是它唯一的输出通道
//! 播放链路诊断：不开窗口，直接跑音频线程，逐秒打印「听到哪 vs 墙钟」。
//!
//! - `lead` = 报的位置 − 墙钟。稳态下应该是一条水平线（起播那点延迟体现在前几行），
//!   一旦它随秒数变大，说明位置口径又领先到听感前面去了。
//! - 每秒前进不足 0.9s 就打一行 `!! 卡住`，网络/解码欠载当场看得见。
//!
//! 用法：`at [url] [秒数] [第几秒 seek 到 30s]`
use std::sync::atomic::Ordering;
use std::time::{Duration, Instant};

const DEFAULT_URL: &str =
    "https://serve.castfire.com/audio/8238845/8238845_2026-04-14-014345.192.mp3?rssID=6399";

fn main() {
    mytranscript::log::init_from_env();
    let mut args = std::env::args().skip(1);
    let url = args.next().unwrap_or_else(|| DEFAULT_URL.to_string());
    let secs: u64 = args.next().and_then(|s| s.parse().ok()).unwrap_or(15);
    let seek_at: u64 = args.next().and_then(|s| s.parse().ok()).unwrap_or(u64::MAX);

    let a = mytranscript::audio::Audio::new();
    println!("play {url}  ({secs}s, seek@{seek_at}s -> 30s)");
    let t0 = Instant::now();
    a.play(&url, "test", 60_000);

    let mut last = 0.0f64;
    let mut worst: f64 = 1.0;
    for i in 0..secs {
        std::thread::sleep(Duration::from_millis(1000));
        let wall = t0.elapsed().as_secs_f64();
        let pos = a.shared.pos();
        println!(
            "{i:>2}s wall={wall:5.2} pos={pos:6.2} lead={:+5.2} len={:.1} playing={} loading={} err={:?}",
            pos - wall,
            a.shared.len(),
            a.shared.is_playing(),
            a.shared.loading.load(Ordering::Relaxed),
            a.shared.err.lock().unwrap().clone(),
        );
        if i > 0 && pos > last {
            let step = pos - last;
            if step < 0.9 {
                println!("      !! 卡住：这一秒只前进 {step:.2}s");
            }
            worst = worst.min(step);
        }
        last = pos;
        if i == seek_at {
            a.seek(30_000);
            println!("      seek -> 30s");
        }
    }
    println!("worst_step={worst:.2}s");
}
