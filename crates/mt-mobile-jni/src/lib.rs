//! Android JNI 桥：把 [`mt_mobile`] 的纯函数暴露给 `com.myt.cover.rust.RustCore`。
//!
//! 约定（Kotlin 侧 `RustCore.kt` 按同一套解析）：
//! - 每个业务方法都返回一个 JSON 信封：`{"ok":true, "<key>": ...}` 或 `{"ok":false,"error":"…"}`；
//! - 入参里带 JSON 的字符串由调用方 `JSONObject/JSONArray.toString()` 生成；
//! - 所有入口 `catch_unwind`，Rust 侧 panic 不会穿过 FFI 边界，而是变成 `ok:false` 让 Kotlin 回退。
//!
//! 只做 Android 上用得到的 cdylib：宿主 `cargo check -p mt-mobile-jni` 也能编译（Windows 上就是
//! 一个普通 dll），真正交叉编译见 `tools/build-mobile-core.ps1`。

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Mutex, OnceLock};

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jfloat, jint, jlong, jstring};
use mt_core::adscan::AdRange;
use serde::Serialize;

/// 查找会话表：进程内唯一，所有句柄操作在锁内串行；不保存任何用户数据，仅缓存已解析/折叠的文字稿。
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
