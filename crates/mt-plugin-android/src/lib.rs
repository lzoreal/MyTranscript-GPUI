//! Android 插件平台 JNI 桥。
//!
//! Kotlin 侧在 `:plugin_host` 独立进程 Service 内加载本库并调用 `nativeStart`：
//! - 管理器运行在 Service 进程内，使用共享 Rust 插件管理器与进程内 `HostSession`；
//! - 凭据由 Kotlin `PluginCredentialStore`（Android Keystore AES/GCM）加解密；
//! - 所有业务方法返回 JSON 信封 `{"ok":true,"value":...}` 或 `{"ok":false,"error":"…"}`。

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};

use jni::JNIEnv;
use jni::JavaVM;
use jni::objects::{GlobalRef, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong, jstring};
use mt_plugin_embedded::in_process_host_factory;
use mt_plugin_manager::{
    CredentialProtector, ManagerConfig, Permission, PluginLogEntry, PluginManager, PluginSummary,
    RuntimeKind, SnapshotCapabilityProvider, UiNode,
};
use serde_json::{Value, json};

const SAMPLE_MANIFEST: &str =
    include_str!("../../../assets/plugin-samples/archive-audio/manifest.json");
const SAMPLE_ENTRY: &str = include_str!("../../../assets/plugin-samples/archive-audio/main.mjs");
const MUSIC_HOME_MANIFEST: &str =
    include_str!("../../../assets/plugin-samples/music-home/manifest.json");
const MUSIC_HOME_ENTRY: &str = include_str!("../../../assets/plugin-samples/music-home/main.mjs");
const BUILTIN_LX_SCRIPT: &str =
    include_str!("../../../assets/plugin-samples/lx/lx-music-source.js");
const AGP_PLUGIN_VERSION: jint = 1;

struct AndroidKeystoreProtector {
    vm: JavaVM,
    context: GlobalRef,
    // 必须在 nativeStart 的 Java 调用线程上解析并缓存成 GlobalRef：
    // 凭据读写发生在 Rust 自己 spawn 的线程上，那里 FindClass 只能看到 bootclasspath，
    // 找不到 app 类会导致 :plugin_host 抛 ClassNotFoundException 直接崩溃。
    keystore_class: GlobalRef,
}

fn hex_encode(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        out.push_str(&format!("{b:02x}"));
    }
    out
}

fn hex_decode(text: &str) -> Result<Vec<u8>, String> {
    if !text.len().is_multiple_of(2) {
        return Err("十六进制长度无效".into());
    }
    let bytes = text.as_bytes();
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for pair in bytes.chunks(2) {
        let s = std::str::from_utf8(pair).map_err(|_| "十六进制内容无效".to_string())?;
        out.push(u8::from_str_radix(s, 16).map_err(|_| "十六进制内容无效".to_string())?);
    }
    Ok(out)
}

impl AndroidKeystoreProtector {
    fn call_keystore(&self, method: &str, alias: &str, input_hex: &str) -> Result<String, String> {
        let mut env = self
            .vm
            .attach_current_thread()
            .map_err(|err| format!("attach jni thread: {err}"))?;
        let alias_js = env
            .new_string(alias)
            .map_err(|err| format!("alias string: {err}"))?;
        let input_js = env
            .new_string(input_hex)
            .map_err(|err| format!("input string: {err}"))?;
        let method_name = if method == "encrypt" {
            "encrypt"
        } else {
            "decrypt"
        };
        let sig =
            "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";
        let ret = match env.call_static_method(
            &self.keystore_class,
            method_name,
            sig,
            &[
                JValue::Object(&self.context),
                JValue::Object(&alias_js),
                JValue::Object(&input_js),
            ],
        ) {
            Ok(ret) => ret,
            Err(err) => {
                // JNI 调用失败会留下 pending exception；不清掉的话线程返回 Java 边界时
                // 会再次抛出并杀掉整个 :plugin_host 进程。
                let _ = env.exception_clear();
                return Err(format!("keystore {method_name}: {err}"));
            }
        };
        let obj = ret
            .l()
            .map_err(|_| format!("keystore {method_name} returned non-object"))?;
        if obj.is_null() {
            return Err(format!("keystore {method_name} returned null"));
        }
        let js = JString::from(obj);
        env.get_string(&js)
            .map(Into::into)
            .map_err(|err| format!("keystore result string: {err}"))
    }
}

impl CredentialProtector for AndroidKeystoreProtector {
    fn protect(&self, context: &str, plaintext: &[u8]) -> Result<Vec<u8>, String> {
        let out = self.call_keystore("encrypt", context, &hex_encode(plaintext))?;
        hex_decode(out.trim())
    }

    fn unprotect(&self, context: &str, ciphertext: &[u8]) -> Result<Vec<u8>, String> {
        let out = self.call_keystore("decrypt", context, &hex_encode(ciphertext))?;
        hex_decode(out.trim())
    }
}

// state-ok: Android JNI 进程内插件管理器单例，生命周期跟随应用进程。
static MANAGER: OnceLock<Mutex<Option<Arc<PluginManager>>>> = OnceLock::new();
static CAPABILITIES: OnceLock<Arc<SnapshotCapabilityProvider>> = OnceLock::new();

fn manager_slot() -> &'static Mutex<Option<Arc<PluginManager>>> {
    MANAGER.get_or_init(|| Mutex::new(None))
}

fn capability_provider() -> Arc<SnapshotCapabilityProvider> {
    CAPABILITIES
        .get_or_init(|| Arc::new(SnapshotCapabilityProvider::new()))
        .clone()
}

fn current_manager() -> Result<Arc<PluginManager>, String> {
    manager_slot()
        .lock()
        .map_err(|_| "plugin manager lock poisoned".to_string())?
        .clone()
        .ok_or_else(|| "插件平台尚未启动".to_string())
}

fn to_jstring(env: &mut JNIEnv<'_>, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn read_jstring(env: &mut JNIEnv<'_>, s: &JString<'_>) -> Result<String, String> {
    env.get_string(s)
        .map(Into::into)
        .map_err(|err| format!("read java string: {err}"))
}

fn error_json(message: &str) -> String {
    json!({ "ok": false, "error": message }).to_string()
}

fn ok_json(value: Value) -> String {
    json!({ "ok": true, "value": value }).to_string()
}

fn guard(env: &mut JNIEnv<'_>, f: impl FnOnce() -> Result<Value, String>) -> jstring {
    let out = match catch_unwind(AssertUnwindSafe(f)) {
        Ok(Ok(value)) => ok_json(value),
        Ok(Err(err)) => error_json(&err),
        Err(_) => error_json("rust panic in mt-plugin-android"),
    };
    to_jstring(env, &out)
}

fn runtime_name(kind: RuntimeKind) -> &'static str {
    match kind {
        RuntimeKind::Declarative => "declarative",
        RuntimeKind::QuickJs => "quickjs",
    }
}

fn permission_name(permission: Permission) -> &'static str {
    permission.as_str()
}

fn summary_json(summary: &PluginSummary) -> Value {
    json!({
        "id": summary.id,
        "name": summary.name,
        "version": summary.version,
        "author": summary.author,
        "description": summary.description,
        "runtime": runtime_name(summary.runtime),
        "enabled": summary.enabled,
        "loaded": summary.loaded,
        "healthy": summary.healthy,
        "lastError": summary.last_error,
        "consecutiveFailures": summary.consecutive_failures,
        "apiCompatibility": summary.api_compatibility,
        "signatureStatus": summary.signature_status,
        "signatureKeyId": summary.signature_key_id,
        "signaturePublicKey": summary.signature_public_key,
        "permissions": summary.permissions.iter().map(|p| permission_name(*p)).collect::<Vec<_>>(),
        "grantedPermissions": summary.granted_permissions.iter().map(|p| permission_name(*p)).collect::<Vec<_>>(),
        "musicHome": summary.music_home,
        "lxCompat": summary.lx_compat,
    })
}

fn log_json(entry: &PluginLogEntry) -> Value {
    json!({
        "timestampUnixMs": entry.timestamp_unix_ms,
        "level": entry.level,
        "message": entry.message,
    })
}

fn parse_permissions(raw: &str) -> Result<Vec<Permission>, String> {
    let names: Vec<String> =
        serde_json::from_str(raw).map_err(|err| format!("权限列表 JSON 无效：{err}"))?;
    names
        .iter()
        .map(|name| Permission::parse(name))
        .collect::<Result<Vec<_>, _>>()
}

fn jstr_or_error(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<String, jstring> {
    read_jstring(env, value).map_err(|err| to_jstring(env, &error_json(&err)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeAbiVersion(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jint {
    AGP_PLUGIN_VERSION
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeStart<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    context: JObject<'local>,
    plugins_dir: JString<'local>,
    data_dir: JString<'local>,
    legacy_dir: JString<'local>,
) -> jstring {
    let plugins_dir = match jstr_or_error(&mut env, &plugins_dir) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let data_dir = match jstr_or_error(&mut env, &data_dir) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let legacy_dir = match jstr_or_error(&mut env, &legacy_dir) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let vm = match env.get_java_vm() {
        Ok(v) => v,
        Err(err) => return to_jstring(&mut env, &error_json(&format!("get java vm: {err}"))),
    };
    let context_global = match env.new_global_ref(&context) {
        Ok(v) => v,
        Err(err) => {
            return to_jstring(&mut env, &error_json(&format!("global ref context: {err}")));
        }
    };
    // 趁还在 Java 调用线程（FindClass 能沿调用方 ClassLoader 找到 app 类）把凭据类缓存下来，
    // 后续网络/存储线程只用这个 GlobalRef 调静态方法。
    let keystore_class = match env.find_class("com/myt/cover/plugin/PluginCredentialStore") {
        Ok(class) => match env.new_global_ref(&class) {
            Ok(v) => v,
            Err(err) => {
                let _ = env.exception_clear();
                return to_jstring(
                    &mut env,
                    &error_json(&format!("global ref keystore: {err}")),
                );
            }
        },
        Err(err) => {
            let _ = env.exception_clear();
            return to_jstring(
                &mut env,
                &error_json(&format!("find PluginCredentialStore: {err}")),
            );
        }
    };
    guard(&mut env, move || {
        {
            let slot = manager_slot()
                .lock()
                .map_err(|_| "plugin manager lock poisoned".to_string())?;
            if let Some(existing) = slot.as_ref() {
                return Ok(
                    json!({ "alreadyStarted": true, "hostRunning": existing.host_running() }),
                );
            }
        }
        let protector: Arc<dyn CredentialProtector> = Arc::new(AndroidKeystoreProtector {
            vm,
            context: context_global,
            keystore_class,
        });
        let mut config = ManagerConfig::new(
            PathBuf::from(&plugins_dir),
            PathBuf::from(&data_dir),
            PathBuf::new(),
        );
        config.credential_protector = protector;
        config.embedded_host = Some(in_process_host_factory());
        config.legacy_audio_dir = Some(PathBuf::from(legacy_dir));
        config.capability_provider = Some(capability_provider());
        // 洛雪脚本单次 musicUrl 解析内部最多尝试多个 upstream（每个 4~5s，总预算 8s）；
        // 默认 10s 的 QuickJS 执行上限会在脚本自己的超时/重试逻辑跑完前把它打断。
        // QQ 公开/算法歌单走 musicu 分页单页可能 8~13s，Kotlin 歌单桥接等待 30s，
        // 宿主 QuickJS 执行上限放宽到 35s 才能让分页请求完整返回。
        config.limits.invocation_timeout_ms = 35_000;
        let manager = Arc::new(
            PluginManager::new(config).map_err(|err| format!("初始化插件管理器失败：{err}"))?,
        );
        let start_result = manager.start();
        let host_running = manager.host_running();
        let start_error = start_result.err().map(|err| err.to_string());
        let mut slot = manager_slot()
            .lock()
            .map_err(|_| "plugin manager lock poisoned".to_string())?;
        *slot = Some(manager);
        Ok(json!({ "started": true, "hostRunning": host_running, "startError": start_error }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeShutdown<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let old = manager_slot()
            .lock()
            .map_err(|_| "plugin manager lock poisoned".to_string())?
            .take();
        if let Some(manager) = old {
            manager.shutdown();
        }
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeHostRunning<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jboolean {
    let running = current_manager().map(|m| m.host_running()).unwrap_or(false);
    if running { 1 } else { 0 }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeList<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let list: Vec<Value> = manager.list_plugins().iter().map(summary_json).collect();
        Ok(json!(list))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallSample<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let staging = manager
            .config()
            .data_dir
            .join("sample-staging-archive-audio");
        std::fs::create_dir_all(staging.join("archive-audio"))
            .map_err(|err| format!("创建示例暂存目录失败：{err}"))?;
        std::fs::write(staging.join("archive-audio/manifest.json"), SAMPLE_MANIFEST)
            .map_err(|err| format!("写入示例清单失败：{err}"))?;
        std::fs::write(staging.join("archive-audio/main.mjs"), SAMPLE_ENTRY)
            .map_err(|err| format!("写入示例脚本失败：{err}"))?;
        let result = manager.install_from_dir(&staging.join("archive-audio"));
        let _ = std::fs::remove_dir_all(&staging);
        let summary = result.map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallMusicHome<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let staging = manager.config().data_dir.join("sample-staging-music-home");
        std::fs::create_dir_all(staging.join("music-home"))
            .map_err(|err| format!("创建音乐首页暂存目录失败：{err}"))?;
        std::fs::write(
            staging.join("music-home/manifest.json"),
            MUSIC_HOME_MANIFEST,
        )
        .map_err(|err| format!("写入音乐首页清单失败：{err}"))?;
        std::fs::write(staging.join("music-home/main.mjs"), MUSIC_HOME_ENTRY)
            .map_err(|err| format!("写入音乐首页脚本失败：{err}"))?;
        // 内置音乐首页随 APK 升级：已安装且内容一致时直接返回，避免每次启动重载；
        // 内容变化时保留数据、启停状态与已授予权限，替换成打包进 APK 的新脚本。
        if let Ok(existing) = manager.summary("music-home") {
            let installed = manager.config().plugins_dir.join("music-home");
            let same_manifest = std::fs::read(installed.join("manifest.json"))
                .map(|bytes| bytes == MUSIC_HOME_MANIFEST.as_bytes())
                .unwrap_or(false);
            let same_entry = std::fs::read(installed.join("main.mjs"))
                .map(|bytes| bytes == MUSIC_HOME_ENTRY.as_bytes())
                .unwrap_or(false);
            if same_manifest && same_entry {
                let _ = std::fs::remove_dir_all(&staging);
                return Ok(summary_json(&existing));
            }
            let was_enabled = existing.enabled;
            let previous_grants = existing.granted_permissions.clone();
            manager
                .uninstall_plugin("music-home", false)
                .map_err(|err| format!("替换音乐首页插件失败：{err}"))?;
            let summary = manager
                .install_from_dir(&staging.join("music-home"))
                .map_err(|err| format!("安装新版音乐首页插件失败：{err}"))?;
            let _ = std::fs::remove_dir_all(&staging);
            let grantable: Vec<Permission> = summary
                .permissions
                .iter()
                .copied()
                .filter(|permission| previous_grants.contains(permission))
                .collect();
            if was_enabled && grantable.len() == summary.permissions.len() {
                manager
                    .enable_plugin("music-home", &grantable)
                    .map_err(|err| format!("重新启用音乐首页插件失败：{err}"))?;
            } else if !grantable.is_empty() {
                let _ = manager.update_granted_permissions("music-home", &grantable);
            }
            let updated = manager.summary("music-home").unwrap_or(summary);
            return Ok(summary_json(&updated));
        }
        let result = manager.install_from_dir(&staging.join("music-home"));
        let _ = std::fs::remove_dir_all(&staging);
        let summary = result.map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallDir<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    dir: JString<'local>,
) -> jstring {
    let dir = match jstr_or_error(&mut env, &dir) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        let summary = manager
            .install_from_dir(&PathBuf::from(dir))
            .map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallZip<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    zip: JString<'local>,
) -> jstring {
    let zip = match jstr_or_error(&mut env, &zip) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        let summary = manager
            .install_from_zip(&PathBuf::from(zip))
            .map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallLxScript<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    path: JString<'local>,
) -> jstring {
    let path = match jstr_or_error(&mut env, &path) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        let summary = manager
            .install_lx_script(&PathBuf::from(path))
            .map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

/// 测试期内置洛雪脚本：与音乐首页一样随 APK 自带，已装过同一脚本时直接复用，不重复安装。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInstallBuiltinLxScript<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let summary = manager
            .ensure_lx_script_bytes(BUILTIN_LX_SCRIPT.as_bytes(), "lx-music-source")
            .map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeTrustPolicy<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let (keys, require_signature) = manager.trust_policy();
        Ok(json!({
            "requireSignature": require_signature,
            "trustedPublicKeys": keys,
        }))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeSetRequireSignature<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    require: jboolean,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        manager
            .set_require_signature(require != 0)
            .map_err(|err| err.to_string())?;
        Ok(Value::Bool(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeAddTrustedKey<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    key: JString<'local>,
) -> jstring {
    let key = match jstr_or_error(&mut env, &key) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        let normalized = manager
            .add_trusted_public_key(&key)
            .map_err(|err| err.to_string())?;
        Ok(Value::String(normalized))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeRemoveTrustedKey<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    key: JString<'local>,
) -> jstring {
    let key = match jstr_or_error(&mut env, &key) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        manager
            .remove_trusted_public_key(&key)
            .map_err(|err| err.to_string())?;
        Ok(Value::Bool(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeNextTriggerDueMs<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        let due = manager.next_trigger_due_ms().unwrap_or(0);
        serde_json::to_value(due).map_err(|err| err.to_string())
    })
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeEnable<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
    permissions_json: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let permissions_raw = match jstr_or_error(&mut env, &permissions_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let permissions = parse_permissions(&permissions_raw)?;
        let manager = current_manager()?;
        manager
            .enable_plugin(&plugin_id, &permissions)
            .map_err(|err| err.to_string())?;
        let summary = manager.summary(&plugin_id).map_err(|err| err.to_string())?;
        Ok(summary_json(&summary))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeDisable<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        manager
            .disable_plugin(&plugin_id)
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeUpdatePermissions<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
    permissions_json: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let permissions_raw = match jstr_or_error(&mut env, &permissions_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let permissions = parse_permissions(&permissions_raw)?;
        let manager = current_manager()?;
        manager
            .update_granted_permissions(&plugin_id, &permissions)
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeUninstall<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
    delete_data: jboolean,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        manager
            .uninstall_plugin(&plugin_id, delete_data != 0)
            .map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeInvoke<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
    method: JString<'local>,
    params_json: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let method = match jstr_or_error(&mut env, &method) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let params_raw = match jstr_or_error(&mut env, &params_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let params: Value =
            serde_json::from_str(&params_raw).map_err(|err| format!("参数 JSON 无效：{err}"))?;
        let manager = current_manager()?;
        manager
            .invoke(&plugin_id, &method, params)
            .map_err(|err| err.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeRenderUi<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
    params_json: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let params_raw = match jstr_or_error(&mut env, &params_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let params: Value =
            serde_json::from_str(&params_raw).map_err(|err| format!("参数 JSON 无效：{err}"))?;
        let manager = current_manager()?;
        let node: UiNode = manager
            .render_ui(&plugin_id, params)
            .map_err(|err| err.to_string())?;
        serde_json::to_value(node).map_err(|err| err.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeRenderSlot<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    slot: JString<'local>,
    params_json: JString<'local>,
) -> jstring {
    let slot = match jstr_or_error(&mut env, &slot) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let params_raw = match jstr_or_error(&mut env, &params_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let params: Value =
            serde_json::from_str(&params_raw).map_err(|err| format!("参数 JSON 无效：{err}"))?;
        let manager = current_manager()?;
        let mounts = manager
            .render_slot(&slot, params)
            .map_err(|err| err.to_string())?;
        serde_json::to_value(mounts).map_err(|err| err.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeRenderOverlays<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, move || {
        let manager = current_manager()?;
        let mounts = manager.render_overlays().map_err(|err| err.to_string())?;
        serde_json::to_value(mounts).map_err(|err| err.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeLogs<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        let logs: Vec<Value> = manager.logs(&plugin_id).iter().map(log_json).collect();
        Ok(json!(logs))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeClearLogs<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    plugin_id: JString<'local>,
) -> jstring {
    let plugin_id = match jstr_or_error(&mut env, &plugin_id) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let manager = current_manager()?;
        manager.clear_logs(&plugin_id);
        Ok(json!(true))
    })
}

/// 主程序把真实书库 / 设置 / 播放器 / 笔记快照 JSON 写入共享能力提供者。
/// JSON 形状：`{ "library": {shows, episodes}, "settings": {...}, "player": {...}, "notes": [...] }`。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeUpdateCapabilities<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    snapshot_json: JString<'local>,
) -> jstring {
    let raw = match jstr_or_error(&mut env, &snapshot_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let value: Value =
            serde_json::from_str(&raw).map_err(|err| format!("能力快照 JSON 无效：{err}"))?;
        let provider = capability_provider();
        if let Some(library) = value.get("library").filter(|v| v.is_object()) {
            provider.set_library(library.clone());
        }
        if let Some(settings) = value.get("settings").and_then(Value::as_object) {
            provider.set_settings(settings.clone());
        }
        if let Some(player) = value.get("player").filter(|v| v.is_object()) {
            provider.set_player_state(player.clone());
        }
        if let Some(notes) = value.get("notes").and_then(Value::as_array) {
            provider.set_notes(notes.clone());
        }
        if let Some(transcript) = value.get("transcript").filter(|v| v.is_object())
            && let Some(episode_id) = transcript.get("episodeId").and_then(Value::as_str)
        {
            let data = transcript.get("data").filter(|v| !v.is_null()).cloned();
            provider.set_transcript(episode_id, data);
        }
        Ok(json!(true))
    })
}

/// 取走插件发起的写命令（JSON 数组），由主程序 UI 线程序列化应用。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeDrainCommands<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let commands: Vec<Value> = capability_provider()
            .drain_commands()
            .into_iter()
            .map(|cmd| {
                json!({
                    "pluginId": cmd.plugin_id,
                    "method": cmd.method,
                    "params": cmd.params,
                })
            })
            .collect();
        Ok(json!(commands))
    })
}

/// 推动后台触发器（启动 / 定时）；由宿主 Service 周期调用。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativePumpTriggers<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    now_unix_ms: jlong,
) -> jstring {
    guard(&mut env, move || {
        let now = if now_unix_ms > 0 {
            now_unix_ms as u64
        } else {
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_millis() as u64)
                .unwrap_or(0)
        };
        let manager = current_manager()?;
        let runs = manager.pump_triggers(now);
        serde_json::to_value(runs).map_err(|err| err.to_string())
    })
}

/// 派发事件触发，payload 为 JSON 字符串。
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeEmitEvent<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    topic: JString<'local>,
    payload_json: JString<'local>,
) -> jstring {
    let topic = match jstr_or_error(&mut env, &topic) {
        Ok(v) => v,
        Err(e) => return e,
    };
    let payload_raw = match jstr_or_error(&mut env, &payload_json) {
        Ok(v) => v,
        Err(e) => return e,
    };
    guard(&mut env, move || {
        let payload: Value = serde_json::from_str(&payload_raw)
            .map_err(|err| format!("事件载荷 JSON 无效：{err}"))?;
        let manager = current_manager()?;
        let runs = manager.emit_event(&topic, payload);
        serde_json::to_value(runs).map_err(|err| err.to_string())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_myt_cover_plugin_PluginPlatformBridge_nativeRestartHost<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jstring {
    guard(&mut env, || {
        let manager = current_manager()?;
        manager.restart_host().map_err(|err| err.to_string())?;
        Ok(json!(true))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hex_round_trips() {
        let bytes = [0u8, 1, 15, 16, 255];
        let encoded = hex_encode(&bytes);
        assert_eq!(encoded, "00010f10ff");
        assert_eq!(hex_decode(&encoded).unwrap(), bytes);
        assert!(hex_decode("0").is_err());
    }
}
