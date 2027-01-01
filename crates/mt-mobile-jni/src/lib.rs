//! Android JNI 桥：把 [`mt_mobile`] 的纯函数暴露给 `com.myt.cover.rust.RustCore`。
//!
//! 约定（Kotlin 侧 `RustCore.kt` 按同一套解析）：
//! - 每个业务方法都返回一个 JSON 信封：`{"ok":true, "<key>": ...}` 或 `{"ok":false,"error":"…"}`；
//! - 入参里带 JSON 的字符串由调用方 `JSONObject/JSONArray.toString()` 生成；
//! - 所有入口 `catch_unwind`，Rust 侧 panic 不会穿过 FFI 边界，而是变成 `ok:false` 让 Kotlin 回退。
//!
//! 只做 Android 上用得到的 cdylib：宿主 `cargo check -p mt-mobile-jni` 也能编译（Windows 上就是
//! 一个普通 dll），真正交叉编译见 `tools/build-mobile-core.ps1`。

use std::collections::HashMap;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Mutex, OnceLock};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jdouble, jfloat, jint, jlong, jstring};
use mt_core::adscan::AdRange;
use serde::Serialize;

/// 查找会话表：进程内唯一，所有句柄操作在锁内串行；不保存任何用户数据，仅缓存已解析/折叠的文字稿。
// state-ok: JNI 入口没有宿主实例可挂，每个 Java 句柄按 session id 串行访问这张表；只缓存内存态解析结果，不落盘。
fn search_sessions() -> &'static Mutex<mt_mobile::search::Sessions> {
    static SESSIONS: OnceLock<Mutex<mt_mobile::search::Sessions>> = OnceLock::new();
    SESSIONS.get_or_init(|| Mutex::new(mt_mobile::search::Sessions::new()))
}

fn lock_search_sessions()
-> Result<std::sync::MutexGuard<'static, mt_mobile::search::Sessions>, String> {
    search_sessions()
        .lock()
        .map_err(|_| "search sessions lock poisoned".to_string())
}

fn to_jstring(env: &mut JNIEnv<'_>, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

fn read_jstring(env: &mut JNIEnv<'_>, s: &JString<'_>) -> Result<String, String> {
    env.get_string(s)
        .map(Into::into)
        .map_err(|e| format!("read java string: {e}"))
}

/// `{"ok":true,key:value}` / `{"ok":false,error}`。
fn reply<T: Serialize>(res: Result<T, String>, key: &str) -> String {
    match res {
        Ok(v) => {
            let mut map = serde_json::Map::new();
            map.insert("ok".into(), true.into());
            match serde_json::to_value(v) {
                Ok(val) => {
                    map.insert(key.into(), val);
                }
                Err(e) => return error_json(&format!("serialize: {e}")),
            }
            serde_json::Value::Object(map).to_string()
        }
        Err(e) => error_json(&e),
    }
}

fn error_json(msg: &str) -> String {
    serde_json::json!({ "ok": false, "error": msg }).to_string()
}

/// 跑一个返回 `Result<T, String>` 的闭包；panic 也收成 `ok:false`。
fn guard<T: Serialize>(
    env: &mut JNIEnv<'_>,
    key: &str,
    f: impl FnOnce() -> Result<T, String>,
) -> jstring {
    let out = match catch_unwind(AssertUnwindSafe(f)) {
        Ok(res) => reply(res, key),
        Err(_) => reply::<()>(Err("rust panic in mt-mobile-jni".into()), key),
    };
    to_jstring(env, &out)
}

fn parse_lines_arg(lines_json: &str) -> Result<Vec<mt_mobile::transcript::Line>, String> {
    serde_json::from_str(lines_json).map_err(|e| format!("lines JSON: {e}"))
}

fn parse_ranges_arg(ranges_json: &str) -> Result<Vec<AdRange>, String> {
    serde_json::from_str(ranges_json).map_err(|e| format!("ad ranges JSON: {e}"))
}

// ---------------------------------------------------------------- 基础信息

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAbiVersion(
    _env: JNIEnv<'_>,
    _this: JClass<'_>,
) -> jint {
    mt_mobile::ABI as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeBuildInfo<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
) -> jstring {
    let out = mt_mobile::build_info().to_string();
    to_jstring(&mut env, &out)
}

// ---------------------------------------------------------------- 文件名规则

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeSafeNameStem<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    id: JString<'local>,
) -> jstring {
    let id = match read_jstring(&mut env, &id) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "stem", move || {
        Ok(mt_mobile::safe_names::stem(&id))
    })
}

// ---------------------------------------------------------------- 文字稿

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptParse<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "lines", move || {
        mt_mobile::transcript::parse_lines(&raw)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptSample<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
) -> jstring {
    guard(&mut env, "lines", || {
        Ok(mt_mobile::transcript::sample_lines())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptSearch<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
    query: JString<'local>,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "hits", move || {
        let lines = parse_lines_arg(&lines_json)?;
        Ok(mt_mobile::search::find(&lines, &query))
    })
}

/// 打开一份查找会话：解析并折叠一次文字稿，返回 `{"ok":true,"handle":1}`。句柄 0 永不用作有效值。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptSearchOpen<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "handle", move || {
        let lines = parse_lines_arg(&lines_json)?;
        let mut sessions = lock_search_sessions()?;
        Ok(sessions.open(&lines))
    })
}

/// 在已打开的会话里查找（不再传 lines JSON）；句柄未知 / 已关闭返回 `ok:false`。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptSearchHandle<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    handle: jlong,
    query: JString<'local>,
) -> jstring {
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "hits", move || {
        let Ok(handle) = u64::try_from(handle) else {
            return Err(format!("invalid search handle: {handle}"));
        };
        let sessions = lock_search_sessions()?;
        sessions
            .find(handle, &query)
            .ok_or_else(|| format!("unknown search handle: {handle}"))
    })
}

/// 关闭查找会话并释放缓存的文字稿；`{"ok":true,"closed":true|false}`。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeTranscriptSearchClose<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    handle: jlong,
) -> jstring {
    guard(&mut env, "closed", move || {
        let Ok(handle) = u64::try_from(handle) else {
            return Ok(false);
        };
        let mut sessions = lock_search_sessions()?;
        Ok(sessions.close(handle))
    })
}

// ---------------------------------------------------------------- 学习卡片 / 阅读排版

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeStudyPick<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
    count: jint,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "lines", move || {
        let lines = parse_lines_arg(&lines_json)?;
        let n = usize::try_from(count).unwrap_or(0);
        Ok(mt_mobile::study::pick(&lines, n))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeReaderMetrics<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    font_sp: jfloat,
    lead: jfloat,
) -> jstring {
    guard(&mut env, "metrics", move || {
        Ok(mt_mobile::reader::metrics(font_sp, lead))
    })
}

// ---------------------------------------------------------------- 广告区间（mt-core::adscan）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAdScanAnalyze<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    cues_json: JString<'local>,
) -> jstring {
    let cues_json = match read_jstring(&mut env, &cues_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "ranges", move || {
        let cues: Vec<mt_mobile::adscan::AdCue> =
            serde_json::from_str(&cues_json).map_err(|e| format!("ad cues JSON: {e}"))?;
        Ok(mt_mobile::adscan::analyze_cues(&cues))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAdScanMerge<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    base_json: JString<'local>,
    ai_json: JString<'local>,
) -> jstring {
    let base_json = match read_jstring(&mut env, &base_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let ai_json = match read_jstring(&mut env, &ai_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "ranges", move || {
        let base = parse_ranges_arg(&base_json)?;
        let ai = parse_ranges_arg(&ai_json)?;
        Ok(mt_mobile::adscan::merge(base, ai))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAdScanApplyEdits<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    auto_json: JString<'local>,
    hidden_json: JString<'local>,
    added_json: JString<'local>,
) -> jstring {
    let auto_json = match read_jstring(&mut env, &auto_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let hidden_json = match read_jstring(&mut env, &hidden_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let added_json = match read_jstring(&mut env, &added_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "ranges", move || {
        let auto = parse_ranges_arg(&auto_json)?;
        let hidden: Vec<(f32, f32)> =
            serde_json::from_str(&hidden_json).map_err(|e| format!("hidden JSON: {e}"))?;
        let added = parse_ranges_arg(&added_json)?;
        Ok(mt_mobile::adscan::edit(auto, &hidden, &added))
    })
}

// ---------------------------------------------------------------- 本集问答检索（mt-mobile::ask）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskSearch<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    cues_json: JString<'local>,
    query: JString<'local>,
) -> jstring {
    let cues_json = match read_jstring(&mut env, &cues_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "hits", move || {
        let cues: Vec<mt_mobile::ask::AskCue> =
            serde_json::from_str(&cues_json).map_err(|e| format!("ask cues JSON: {e}"))?;
        Ok(mt_mobile::ask::search(&cues, &query))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskPickContext<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    cues_json: JString<'local>,
    query: JString<'local>,
    limit: jint,
) -> jstring {
    let cues_json = match read_jstring(&mut env, &cues_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "hits", move || {
        let cues: Vec<mt_mobile::ask::AskCue> =
            serde_json::from_str(&cues_json).map_err(|e| format!("ask cues JSON: {e}"))?;
        let n = usize::try_from(limit).unwrap_or(0);
        Ok(mt_mobile::ask::pick_context(&cues, &query, n))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskQueryTerms<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    query: JString<'local>,
) -> jstring {
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "result", move || {
        let (phrase, terms) = mt_mobile::ask::query_terms(&query);
        Ok(serde_json::json!({ "phrase": phrase, "terms": terms }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskBuildPrompt<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    question: JString<'local>,
    hits_json: JString<'local>,
) -> jstring {
    let question = match read_jstring(&mut env, &question) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let hits_json = match read_jstring(&mut env, &hits_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "prompt", move || {
        let hits: Vec<mt_mobile::ask::AskHit> =
            serde_json::from_str(&hits_json).map_err(|e| format!("ask hits JSON: {e}"))?;
        Ok(mt_mobile::ask::build_prompt(&question, &hits))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskClockLabel<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    sec: jdouble,
) -> jstring {
    guard(&mut env, "text", move || {
        Ok(mt_mobile::ask::clock_label(sec))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskParseClock<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    text: JString<'local>,
) -> jstring {
    let text = match read_jstring(&mut env, &text) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "sec", move || {
        Ok(mt_mobile::ask::parse_clock(&text))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskSplitCitations<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    answer: JString<'local>,
) -> jstring {
    let answer = match read_jstring(&mut env, &answer) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "parts", move || {
        Ok(mt_mobile::ask::split_citations(&answer))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAskHighlight<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    text: JString<'local>,
    query: JString<'local>,
) -> jstring {
    let text = match read_jstring(&mut env, &text) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let query = match read_jstring(&mut env, &query) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "ranges", move || {
        Ok(mt_mobile::ask::highlight_ranges(&text, &query))
    })
}

// ---------------------------------------------------------------- 播放 / 统计规则（mt-mobile::rules）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePlaybackRepeatTick<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    has_loop: jboolean,
    start_sec: jdouble,
    end_sec: jdouble,
    left: jint,
    elapsed_sec: jdouble,
) -> jstring {
    guard(&mut env, "tick", move || {
        let loop_ = if has_loop != 0 {
            Some(mt_mobile::rules::RepeatLoop {
                start_sec,
                end_sec,
                left,
            })
        } else {
            None
        };
        Ok(mt_mobile::rules::repeat_tick(loop_, elapsed_sec))
    })
}

#[derive(serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct EpisodesGroup {
    show_id: String,
    episodes: Vec<mt_mobile::rules::EpisodeDuration>,
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePlaybackAutoNext<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    episodes_json: JString<'local>,
    current_id: JString<'local>,
    auto_next: jboolean,
    sleep_at_end: jboolean,
) -> jstring {
    let episodes_json = match read_jstring(&mut env, &episodes_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let current_id = match read_jstring(&mut env, &current_id) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "index", move || {
        let eps: Vec<mt_mobile::rules::EpisodeRef> =
            serde_json::from_str(&episodes_json).map_err(|e| format!("episodes JSON: {e}"))?;
        // -1 表示没有下一集（与「内核不可用返回 ok:false」区分开）
        Ok(
            mt_mobile::rules::auto_next_index(&eps, &current_id, auto_next != 0, sleep_at_end != 0)
                .map_or(-1i64, |i| i as i64),
        )
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePlaybackStartPosition<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    saved_ms: jlong,
    duration_ms: jlong,
    from_beginning: jboolean,
    skip_intro: jboolean,
    intro_ms: jlong,
) -> jstring {
    guard(&mut env, "ms", move || {
        Ok(mt_mobile::rules::start_position_ms(
            saved_ms,
            duration_ms,
            from_beginning != 0,
            skip_intro != 0,
            intro_ms,
        ))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeStatsSummarize<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    shows_json: JString<'local>,
    episodes_json: JString<'local>,
    progress_json: JString<'local>,
) -> jstring {
    let shows_json = match read_jstring(&mut env, &shows_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let episodes_json = match read_jstring(&mut env, &episodes_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let progress_json = match read_jstring(&mut env, &progress_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "summary", move || {
        let shows: Vec<mt_mobile::rules::ShowRef> =
            serde_json::from_str(&shows_json).map_err(|e| format!("shows JSON: {e}"))?;
        let groups: Vec<EpisodesGroup> =
            serde_json::from_str(&episodes_json).map_err(|e| format!("episodes JSON: {e}"))?;
        let progress: HashMap<String, i64> =
            serde_json::from_str(&progress_json).map_err(|e| format!("progress JSON: {e}"))?;
        let episodes_by_show: Vec<(String, Vec<mt_mobile::rules::EpisodeDuration>)> = groups
            .into_iter()
            .map(|g| (g.show_id, g.episodes))
            .collect();
        let progress_pairs: Vec<(String, i64)> = progress.into_iter().collect();
        Ok(mt_mobile::rules::summarize(
            &shows,
            &episodes_by_show,
            &progress_pairs,
        ))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeStatsFormatListened<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    total_ms: jlong,
) -> jstring {
    guard(&mut env, "text", move || {
        Ok(mt_mobile::rules::format_listened(total_ms))
    })
}

// ---------------------------------------------------------------- OPML（mt-mobile::opml）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeOpmlParse<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    xml: JString<'local>,
) -> jstring {
    let xml = match read_jstring(&mut env, &xml) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "feeds", move || mt_mobile::opml::parse(&xml))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeOpmlBuild<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    title: JString<'local>,
    feeds_json: JString<'local>,
) -> jstring {
    let title = match read_jstring(&mut env, &title) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let feeds_json = match read_jstring(&mut env, &feeds_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "xml", move || {
        let feeds: Vec<mt_mobile::opml::OpmlFeed> =
            serde_json::from_str(&feeds_json).map_err(|e| format!("feeds JSON: {e}"))?;
        Ok(mt_mobile::opml::build(&title, &feeds))
    })
}

// ---------------------------------------------------------------- 摘录本（mt-mobile::excerpt）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsCueIndex<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
    time_sec: jdouble,
    hint: jint,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "index", move || {
        let lines = parse_lines_arg(&lines_json)?;
        let hint = if hint < 0 { None } else { Some(hint as i64) };
        Ok(mt_mobile::excerpt::cue_index_at(&lines, time_sec, hint))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsWindow<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
    idx: jint,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "window", move || {
        let lines = parse_lines_arg(&lines_json)?;
        Ok(mt_mobile::excerpt::window(&lines, idx as i64))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsCueEnd<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    lines_json: JString<'local>,
    idx: jint,
) -> jstring {
    let lines_json = match read_jstring(&mut env, &lines_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "sec", move || {
        let lines = parse_lines_arg(&lines_json)?;
        Ok(mt_mobile::excerpt::cue_end(&lines, idx as i64))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsAppend<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    items_json: JString<'local>,
    item_json: JString<'local>,
    max: jint,
) -> jstring {
    let items_json = match read_jstring(&mut env, &items_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let item_json = match read_jstring(&mut env, &item_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "excerpts", move || {
        let items: Vec<mt_mobile::excerpt::Excerpt> =
            serde_json::from_str(&items_json).map_err(|e| format!("excerpts JSON: {e}"))?;
        let item: mt_mobile::excerpt::Excerpt =
            serde_json::from_str(&item_json).map_err(|e| format!("excerpt JSON: {e}"))?;
        Ok(mt_mobile::excerpt::append(&items, item, max as i64))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsNewId(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    now_ms: jlong,
    nonce: jlong,
) -> jstring {
    guard(&mut env, "text", move || {
        Ok(mt_mobile::excerpt::new_id(now_ms, nonce))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsEncode<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    items_json: JString<'local>,
) -> jstring {
    let items_json = match read_jstring(&mut env, &items_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let items: Vec<mt_mobile::excerpt::Excerpt> =
            serde_json::from_str(&items_json).map_err(|e| format!("excerpts JSON: {e}"))?;
        Ok(mt_mobile::excerpt::encode(&items))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsDecode<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "excerpts", move || {
        Ok(mt_mobile::excerpt::decode(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeExcerptsExport<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    items_json: JString<'local>,
    exported_at: jlong,
) -> jstring {
    let items_json = match read_jstring(&mut env, &items_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let items: Vec<mt_mobile::excerpt::Excerpt> =
            serde_json::from_str(&items_json).map_err(|e| format!("excerpts JSON: {e}"))?;
        Ok(mt_mobile::excerpt::export_json(&items, exported_at))
    })
}

// ---------------------------------------------------------------- 精听四步（mt-mobile::intensive）

fn steps_from_mask(mask: jint) -> Vec<bool> {
    (0..4).map(|i| (mask >> i) & 1 == 1).collect()
}

fn mask_from_steps(steps: &[bool]) -> i64 {
    steps
        .iter()
        .take(4)
        .enumerate()
        .fold(0i64, |m, (i, &b)| if b { m | (1 << i) } else { m })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveNames<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
) -> jstring {
    guard(&mut env, "names", || Ok(mt_mobile::intensive::NAMES))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveHints<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
) -> jstring {
    guard(&mut env, "hints", || Ok(mt_mobile::intensive::HINTS))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveNextStep(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    mask: jint,
) -> jstring {
    guard(&mut env, "index", move || {
        let steps = steps_from_mask(mask);
        Ok(mt_mobile::intensive::next_step(&steps).map_or(-1i64, |i| i as i64))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveDoneCount(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    mask: jint,
) -> jstring {
    guard(&mut env, "count", move || {
        let steps = steps_from_mask(mask);
        Ok(mt_mobile::intensive::done_count(&steps) as i64)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveHint(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    mask: jint,
) -> jstring {
    guard(&mut env, "text", move || {
        let steps = steps_from_mask(mask);
        Ok(mt_mobile::intensive::hint(&steps))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveMarkStep(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    mask: jint,
    index: jint,
) -> jstring {
    guard(&mut env, "mask", move || {
        let steps = steps_from_mask(mask);
        let out = mt_mobile::intensive::mark_step(&steps, index as i64);
        Ok(mask_from_steps(&out))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveEncodeProgress<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    pairs_json: JString<'local>,
) -> jstring {
    let pairs_json = match read_jstring(&mut env, &pairs_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let pairs: Vec<(String, Vec<bool>)> =
            serde_json::from_str(&pairs_json).map_err(|e| format!("progress pairs JSON: {e}"))?;
        Ok(mt_mobile::intensive::encode_progress(&pairs))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveDecodeProgress<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "entries", move || {
        Ok(mt_mobile::intensive::decode_progress(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveEncodeNotes<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    notes_json: JString<'local>,
) -> jstring {
    let notes_json = match read_jstring(&mut env, &notes_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let notes: Vec<mt_mobile::intensive::NoteItem> =
            serde_json::from_str(&notes_json).map_err(|e| format!("notes JSON: {e}"))?;
        Ok(mt_mobile::intensive::encode_notes(&notes))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeIntensiveDecodeNotes<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "notes", move || {
        Ok(mt_mobile::intensive::decode_notes(&raw))
    })
}

// ---------------------------------------------------------------- 广告手动修正（mt-mobile::adscan）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAdScanEncodeEdits<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    edits_json: JString<'local>,
) -> jstring {
    let edits_json = match read_jstring(&mut env, &edits_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let edits: Vec<(String, mt_mobile::adscan::AdEdit)> =
            serde_json::from_str(&edits_json).map_err(|e| format!("ad edits JSON: {e}"))?;
        Ok(mt_mobile::adscan::encode_edits(&edits))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeAdScanDecodeEdits<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "entries", move || {
        Ok(mt_mobile::adscan::decode_edits(&raw))
    })
}

// ---------------------------------------------------------------- 跨设备同步（mt-mobile::sync）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeSyncEncode<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    snapshot_json: JString<'local>,
) -> jstring {
    let snapshot_json = match read_jstring(&mut env, &snapshot_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "json", move || {
        let snapshot: mt_mobile::sync::SyncSnapshot =
            serde_json::from_str(&snapshot_json).map_err(|e| format!("snapshot JSON: {e}"))?;
        mt_mobile::sync::encode(&snapshot)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeSyncDecode<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "snapshot", move || mt_mobile::sync::decode(&raw))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeSyncMerge<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    local_json: JString<'local>,
    incoming_json: JString<'local>,
) -> jstring {
    let local_json = match read_jstring(&mut env, &local_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let incoming_json = match read_jstring(&mut env, &incoming_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "snapshot", move || {
        let local: mt_mobile::sync::SyncSnapshot =
            serde_json::from_str(&local_json).map_err(|e| format!("local snapshot JSON: {e}"))?;
        let incoming: mt_mobile::sync::SyncSnapshot = serde_json::from_str(&incoming_json)
            .map_err(|e| format!("incoming snapshot JSON: {e}"))?;
        Ok(mt_mobile::sync::merge(&local, &incoming))
    })
}

// ---------------------------------------------------------------- 播客 RSS（mt-mobile::podcast）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseFeed<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    xml: JString<'local>,
    max_items: jint,
) -> jstring {
    let xml = match read_jstring(&mut env, &xml) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "feed", move || {
        mt_mobile::podcast::parse_feed(&xml, i64::from(max_items))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParsePersons<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    block: JString<'local>,
) -> jstring {
    let block = match read_jstring(&mut env, &block) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "persons", move || {
        Ok(mt_mobile::podcast::parse_persons(&block))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseAlternates<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    block: JString<'local>,
) -> jstring {
    let block = match read_jstring(&mut env, &block) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "alternates", move || {
        Ok(mt_mobile::podcast::parse_alternates(&block))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseChaptersJson<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "chapters", move || {
        Ok(mt_mobile::podcast::parse_chapters_json(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseInlineChapters<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    block: JString<'local>,
) -> jstring {
    let block = match read_jstring(&mut env, &block) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "chapters", move || {
        Ok(mt_mobile::podcast::parse_inline_chapters(&block))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseTimecode<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "sec", move || {
        Ok(mt_mobile::podcast::parse_timecode(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseDurationSeconds<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "sec", move || {
        Ok(mt_mobile::podcast::parse_duration_seconds(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastParseDateMillis<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    raw: JString<'local>,
) -> jstring {
    let raw = match read_jstring(&mut env, &raw) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "ms", move || {
        Ok(mt_mobile::podcast::parse_date_millis(&raw))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastRelativeDate(
    mut env: JNIEnv<'_>,
    _this: JClass<'_>,
    epoch_ms: jlong,
    now_ms: jlong,
    offset_secs: jint,
) -> jstring {
    guard(&mut env, "text", move || {
        Ok(mt_mobile::podcast::relative_date_label(
            epoch_ms,
            now_ms,
            offset_secs,
        ))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastStableHash<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    value: JString<'local>,
    length: jint,
) -> jstring {
    let value = match read_jstring(&mut env, &value) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "text", move || {
        Ok(mt_mobile::podcast::stable_hash(&value, i64::from(length)))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastHostOf<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    url: JString<'local>,
) -> jstring {
    let url = match read_jstring(&mut env, &url) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "text", move || {
        Ok(mt_mobile::podcast::host_of(&url))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastStripHtml<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    value: JString<'local>,
) -> jstring {
    let value = match read_jstring(&mut env, &value) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "text", move || {
        Ok(mt_mobile::podcast::strip_html(&value))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativePodcastDecodeEntities<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    value: JString<'local>,
) -> jstring {
    let value = match read_jstring(&mut env, &value) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "text", move || {
        Ok(mt_mobile::podcast::decode_entities(&value))
    })
}

// ---------------------------------------------------------------- 主题 schema（mt-mobile::theme）

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeThemeSchema<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
) -> jstring {
    guard(&mut env, "schema", || Ok(mt_mobile::theme::schema()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeThemeCheck<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    theme_json: JString<'local>,
) -> jstring {
    let theme_json = match read_jstring(&mut env, &theme_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "check", move || {
        Ok(mt_mobile::theme::check(&theme_json))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_rust_RustCore_nativeThemeResolve<'local>(
    mut env: JNIEnv<'local>,
    _this: JClass<'local>,
    theme_json: JString<'local>,
    mode: JString<'local>,
) -> jstring {
    let theme_json = match read_jstring(&mut env, &theme_json) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    let mode = match read_jstring(&mut env, &mode) {
        Ok(s) => s,
        Err(e) => return to_jstring(&mut env, &error_json(&e)),
    };
    guard(&mut env, "theme", move || {
        mt_mobile::theme::resolve(&theme_json, &mode).map_err(|issues| {
            issues
                .into_iter()
                .map(|i| {
                    if i.field.is_empty() {
                        i.message
                    } else {
                        format!("{}: {}", i.field, i.message)
                    }
                })
                .collect::<Vec<_>>()
                .join("; ")
        })
    })
}
