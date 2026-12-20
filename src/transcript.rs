//! 词级文字稿：读本地缓存，没有就后台拉一次（raw.githubusercontent 的 data 分支 JSON）。
//! 缓存目录 `%LOCALAPPDATA%\myt-gpui\transcripts\<guid>.json`，抓过一次就离线可用。
//!
//! 解析本身（segments / VTT / 实验包 / 逐词估时）已经收进共享内核 [`mt_core::transcript`]，
//! 桌面端与 Android 的 `mt-mobile` 共用同一份实现；这里只保留桌面端的文件缓存、网络拉取与落盘。
//! 纯解析逻辑的测试在 `crates/mt-core/src/transcript.rs`。

use std::fs;
use std::path::PathBuf;

use serde_json::Value;

use mt_core::transcript::parse;
pub use mt_core::transcript::{
    Cue, Doc, Word, build_timed_words, estimate_line_end, import_experiment, parse_vtt,
};

use crate::data::Episode;

pub fn cache_dir() -> PathBuf {
    // 跟存档同目录：正常运行时就是 `%LOCALAPPDATA%\myt-gpui\transcripts`；
    // 注入 `MYT_STATE_DIR` 验收时也落在靶子目录里，不碰用户真实缓存。
    let dir = crate::store::dir().join("transcripts");
    let _ = fs::create_dir_all(&dir);
    dir
}

fn cache_path(id: &str) -> PathBuf {
    let safe: String = id
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    cache_dir().join(format!("{}.json", safe))
}

/// 只按 id 读缓存（桌面壁纸进程同步字幕时用，不需要完整 Episode）。
pub fn cached_by_id(id: &str) -> Option<Doc> {
    let raw = fs::read_to_string(cache_path(id)).ok()?;
    parse(&raw)
}

/// 同步读缓存；没有就返回 None（调用方再走 `fetch`）。
pub fn cached(ep: &Episode) -> Option<Doc> {
    cached_by_id(&ep.id)
}

/// 缓存里有没有一份**可解析且非空**的文字稿。
/// 只看文件存在会把截断/空稿当成已有稿，导致离线流程跳过补拉或转写。
pub fn has_valid_cache(id: &str) -> bool {
    cached_by_id(id)
        .map(|d| !d.cues.is_empty())
        .unwrap_or(false)
}

/// 删掉某集的文字稿缓存（删除本机转写派生稿、或由官方稿替换后的清理入口）。
pub fn clear_cached(id: &str) {
    let _ = fs::remove_file(cache_path(id));
}

/// 把本机 ASR 产出的文字稿按缓存 JSON 形状落盘（下载管理页「文字稿 N」与离线阅读都读它）。
pub fn store_doc(id: &str, doc: &Doc) {
    let segments: Vec<Value> = doc
        .cues
        .iter()
        .filter(|c| !c.en.trim().is_empty())
        .map(|c| {
            let text = match &c.zh {
                Some(z) if !z.trim().is_empty() => format!("{}\n{}", c.en, z),
                _ => c.en.clone(),
            };
            let words: Vec<Value> = c
                .words
                .iter()
                .map(|w| serde_json::json!([w.text, w.s * 1000., ((w.e - w.s).max(0.)) * 1000.]))
                .collect();
            serde_json::json!({
                "start": c.t * 1000.,
                "end": c.end * 1000.,
                "text": text,
                "words": words,
            })
        })
        .collect();
    if segments.is_empty() {
        return;
    }
    let body = serde_json::json!({
        "audio_seconds": doc.audio_secs,
        "segments": segments,
    });
    if let Ok(s) = serde_json::to_string(&body) {
        let _ = fs::write(cache_path(id), s);
    }
}

/// 后台下载并解析，结果走 [`crate::events::AppEvent::Doc`]。
///
/// 事件带单集 id：换集之后迟到的旧稿在分发处被丢掉（以前靠把接收端置 `None` 作废）。
pub fn fetch(ep: &Episode, tx: std::sync::mpsc::Sender<crate::events::AppEvent>) {
    if ep.transcript_url.is_empty() {
        return;
    }
    let ep_id = ep.id.clone();
    let url = ep.transcript_url.clone();
    let path = cache_path(&ep.id);
    crate::task::spawn("transcript", move || {
        let got = ureq::get(&url)
            .timeout(std::time::Duration::from_secs(25))
            .call()
            .ok()
            .and_then(|r| {
                let mut body = String::new();
                use std::io::Read;
                r.into_reader().read_to_string(&mut body).ok().map(|_| body)
            });
        let doc = match got {
            Some(body) => {
                // 先解析再落盘：错误页 / 截断的响应解析不出来，落盘了只会让
                // `cached()` 以后每次都返回 None（文件却一直在），白占缓存位。
                let d = parse(&body);
                if d.is_some() {
                    // 官方稿落地即撤掉本机 ASR 派生标记：并行的 ASR 若稍后回来，
                    // `apply_asr` 会看到「有官方稿、无 ASR 标记」并拒绝覆盖。
                    crate::asr::clear_cached(&ep_id);
                    let _ = fs::write(&path, &body);
                }
                d
            }
            None => None,
        };
        let _ = tx.send(crate::events::AppEvent::Doc { ep: ep_id, doc });
    });
}
