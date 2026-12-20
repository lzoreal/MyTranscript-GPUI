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

pub fn cache_path(id: &str) -> PathBuf {
    cache_dir().join(format!("{}.json", mt_core::hash::safe_id(id)))
}

fn legacy_cache_path(id: &str) -> PathBuf {
    cache_dir().join(format!("{}.json", mt_core::hash::legacy_safe_id(id)))
}

/// 读缓存时的实际路径：优先新命名，找不到再回退旧版净化名（历史缓存兼容）。
pub fn existing_cache_path(id: &str) -> PathBuf {
    let p = cache_path(id);
    if p.exists() {
        return p;
    }
    let old = legacy_cache_path(id);
    if old != p && old.exists() { old } else { p }
}

/// 只按 id 读缓存（桌面壁纸进程同步字幕时用，不需要完整 Episode）。
pub fn cached_by_id(id: &str) -> Option<Doc> {
    let raw = fs::read_to_string(existing_cache_path(id)).ok()?;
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
    let p = cache_path(id);
    let _ = fs::remove_file(&p);
    let old = legacy_cache_path(id);
    if old != p {
        let _ = fs::remove_file(old);
    }
}

fn remove_legacy(id: &str) {
    let p = cache_path(id);
    let old = legacy_cache_path(id);
    if old != p {
        let _ = fs::remove_file(old);
    }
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
    if let Ok(s) = serde_json::to_string(&body)
        && fs::write(cache_path(id), s).is_ok()
    {
        remove_legacy(id);
    }
}

/// 远程文字稿最大 12MB（与 Android 端上限一致）：既防止异常大响应吃光内存，
/// 也限制一次读取的量；超过上限按拉取失败处理。
const MAX_TRANSCRIPT_BYTES: u64 = 12 * 1024 * 1024;

fn read_body_limited<R: std::io::Read>(r: R) -> Option<String> {
    use std::io::Read;
    let mut bytes = Vec::new();
    r.take(MAX_TRANSCRIPT_BYTES + 1)
        .read_to_end(&mut bytes)
        .ok()?;
    if bytes.len() as u64 > MAX_TRANSCRIPT_BYTES {
        return None;
    }
    String::from_utf8(bytes).ok()
}

/// 启动远程文字稿拉取的结果：把「这一集没有公开稿地址」与「后台线程没起来」区分开，
/// 调用方才能给出准确提示与回滚。
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum FetchStart {
    Started,
    NoUrl,
    SpawnFailed,
}

/// 后台下载并解析，结果走 [`crate::events::AppEvent::Doc`]。
///
/// 事件带单集 id：换集之后迟到的旧稿在分发处被丢掉（以前靠把接收端置 `None` 作废）。
pub fn fetch(ep: &Episode, tx: std::sync::mpsc::Sender<crate::events::AppEvent>) -> FetchStart {
    if ep.transcript_url.is_empty() {
        return FetchStart::NoUrl;
    }
    let ep_id = ep.id.clone();
    let url = ep.transcript_url.clone();
    let path = cache_path(&ep.id);
    if crate::task::spawn("transcript", move || {
        let doc = fetch_official(&ep_id, &url, &path);
        let _ = tx.send(crate::events::AppEvent::Doc { ep: ep_id, doc });
    }) {
        FetchStart::Started
    } else {
        FetchStart::SpawnFailed
    }
}

fn fetch_official(ep_id: &str, url: &str, path: &std::path::Path) -> Option<Doc> {
    let got = ureq::get(url)
        .timeout(std::time::Duration::from_secs(25))
        .call()
        .ok()
        .and_then(|r| read_body_limited(r.into_reader()));
    match got {
        Some(body) => {
            // 先解析再落盘：错误页 / 截断的响应解析不出来，落盘了只会让
            // `cached()` 以后每次都返回 None（文件却一直在），白占缓存位。
            let d = parse(&body);
            if d.is_some() {
                // 官方稿落地即撤掉本机 ASR 派生标记：并行的 ASR 若稍后回来，
                // `apply_asr` 会看到「有官方稿、无 ASR 标记」并拒绝覆盖。
                crate::asr::clear_cached(ep_id);
                if fs::write(path, &body).is_ok() {
                    remove_legacy(ep_id);
                }
            }
            d
        }
        None => None,
    }
}

/// 打开单集时的文字稿入口：**磁盘缓存读取也放后台**，UI 线程不再同步读盘/解析。
///
/// 有合法缓存 → 发 `DocCached`；没有且有远程地址 → 直接接着拉官方稿并发 `Doc`；
/// 两者都没有 → 发一个空的 `DocCached` 清掉在飞标记。
pub fn load_or_fetch(ep: &Episode, tx: std::sync::mpsc::Sender<crate::events::AppEvent>) -> bool {
    let ep_id = ep.id.clone();
    let url = ep.transcript_url.clone();
    let path = cache_path(&ep.id);
    crate::task::spawn("transcript-load", move || {
        let cached = cached_by_id(&ep_id);
        if cached.is_some() {
            let _ = tx.send(crate::events::AppEvent::DocCached {
                ep: ep_id,
                doc: cached,
            });
            return;
        }
        if url.is_empty() {
            let _ = tx.send(crate::events::AppEvent::DocCached {
                ep: ep_id,
                doc: None,
            });
            return;
        }
        let doc = fetch_official(&ep_id, &url, &path);
        let _ = tx.send(crate::events::AppEvent::Doc { ep: ep_id, doc });
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn remote_body_is_capped_at_12mb() {
        let ok = r#"{"segments":[]}"#.to_string();
        assert_eq!(
            read_body_limited(std::io::Cursor::new(ok.as_bytes())).as_deref(),
            Some(ok.as_str())
        );
        let huge = vec![b'a'; MAX_TRANSCRIPT_BYTES as usize + 1];
        assert!(read_body_limited(std::io::Cursor::new(huge)).is_none());
        let exact = vec![b'a'; MAX_TRANSCRIPT_BYTES as usize];
        assert!(read_body_limited(std::io::Cursor::new(exact)).is_some());
    }
}
