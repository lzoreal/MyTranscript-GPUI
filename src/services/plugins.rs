//! 桌面插件平台服务：插件宿主进程生命周期、安装 / 启用 / 权限确认与面板状态。
//!
//! 业务逻辑都在 `mt-plugin-manager`；这里只负责桌面端目录布局、宿主二进制定位、
//! 内置示例插件落盘与设置页需要的临时确认状态。

use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use mt_plugin_manager::{
    ManagerConfig, ManagerError, OverlayMount, Permission, PluginManager, PluginSummary, UiNode,
};

const SAMPLE_ID: &str = "archive-audio";
const SAMPLE_MANIFEST: &str =
    include_str!("../../assets/plugin-samples/archive-audio/manifest.json");
const SAMPLE_ENTRY: &str = include_str!("../../assets/plugin-samples/archive-audio/main.mjs");
const MUSIC_HOME_ID: &str = "music-home";
const MUSIC_HOME_MANIFEST: &str =
    include_str!("../../assets/plugin-samples/music-home/manifest.json");
const MUSIC_HOME_ENTRY: &str = include_str!("../../assets/plugin-samples/music-home/main.mjs");

static MANAGER: OnceLock<Result<Arc<PluginManager>, String>> = OnceLock::new();
// state-ok: 设置页插件面板交互状态，仅桌面单例进程使用。
static PANEL: OnceLock<Mutex<PanelState>> = OnceLock::new();
static WATCHDOG: OnceLock<()> = OnceLock::new();

#[derive(Default)]
pub struct PanelState {
    pub confirming: Option<String>,
    pub checked: Vec<Permission>,
    pub preview_id: Option<String>,
    pub preview_tree: Option<Result<UiNode, String>>,
    pub overlay_cache: Vec<OverlayMount>,
    pub hidden_overlays: HashSet<String>,
    pub error: Option<String>,
}

fn panel() -> &'static Mutex<PanelState> {
    PANEL.get_or_init(|| Mutex::new(PanelState::default()))
}

pub fn dir() -> PathBuf {
    crate::store::dir().join("plugins")
}

pub fn data_dir() -> PathBuf {
    crate::store::dir().join("plugin-data")
}

/// 确保插件包目录存在并交给系统文件管理器打开。
pub fn open_dir() -> Result<PathBuf, String> {
    let d = dir();
    std::fs::create_dir_all(&d).map_err(|e| format!("创建插件目录失败：{e}"))?;
    #[cfg(windows)]
    {
        std::process::Command::new("explorer")
            .arg(&d)
            .spawn()
            .map_err(|e| format!("打开插件目录失败：{e}"))?;
        Ok(d)
    }
    #[cfg(not(windows))]
    {
        let _ = std::process::Command::new("xdg-open").arg(&d).spawn();
        Ok(d)
    }
}

fn host_binary() -> Result<PathBuf, String> {
    if let Some(path) = std::env::var_os("MYT_PLUGIN_HOST") {
        let path = PathBuf::from(path);
        if path.is_file() {
            return Ok(path);
        }
        return Err(format!(
            "环境变量 MYT_PLUGIN_HOST 指向的宿主程序不存在：{}",
            path.display()
        ));
    }
    let exe = std::env::current_exe().map_err(|e| format!("无法定位主程序路径：{e}"))?;
    let dir = exe
        .parent()
        .ok_or_else(|| "无法定位主程序所在目录".to_string())?;
    let names: &[&str] = if cfg!(windows) {
        &["mt-plugin-host.exe", "mt-plugin-host"]
    } else {
        &["mt-plugin-host", "mt-plugin-host.exe"]
    };
    for name in names {
        let candidate = dir.join(name);
        if candidate.is_file() {
            return Ok(candidate);
        }
    }
    Err(format!(
        "未找到插件宿主程序 mt-plugin-host（应与主程序位于同一目录：{}）",
        dir.display()
    ))
}

fn manager_inner() -> Result<&'static Arc<PluginManager>, String> {
    let cached = MANAGER.get_or_init(|| {
        let binary = host_binary()?;
        std::fs::create_dir_all(dir()).map_err(|e| format!("创建插件目录失败：{e}"))?;
        std::fs::create_dir_all(data_dir()).map_err(|e| format!("创建插件数据目录失败：{e}"))?;
        let mut config = ManagerConfig::new(dir(), data_dir(), binary);
        // 旧版声明式 JSON 音源（store/audio-plugins/*.json）由插件平台自动迁移登记。
        config.legacy_audio_dir = Some(crate::store::dir().join("audio-plugins"));
        config.capability_provider = Some(crate::services::plugin_capabilities::provider());
        let manager = Arc::new(PluginManager::new(config).map_err(|e| e.to_string())?);
        if let Err(error) = manager.start() {
            set_error(format!("插件宿主未能启动：{error}"));
        }
        Ok(manager)
    });
    match cached {
        Ok(manager) => Ok(manager),
        Err(error) => Err(error.clone()),
    }
}

/// 初始化并启动插件平台（宿主进程按需启动）。
pub fn start() -> Result<Arc<PluginManager>, String> {
    let manager = manager_inner()?.clone();
    if !manager.host_running()
        && let Err(error) = manager.start()
    {
        set_error(format!("插件宿主未能启动：{error}"));
        return Err(error.to_string());
    }
    WATCHDOG.get_or_init(|| {
        let _ = std::thread::Builder::new()
            .name("mt-plugin-watchdog".to_string())
            .spawn(|| {
                loop {
                    std::thread::sleep(Duration::from_secs(2));
                    let Some(Ok(manager)) = MANAGER.get() else {
                        continue;
                    };
                    if !manager.host_running() {
                        // 宿主崩溃 / 被系统结束后自动重启并重载启用插件；失败插件由管理器计数并自动停用。
                        let _ = manager.watchdog_check();
                    } else {
                        let now_ms = std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_millis() as u64)
                            .unwrap_or(0);
                        let _ = manager.pump_triggers(now_ms);
                        refresh_overlays(manager);
                    }
                }
            });
    });
    refresh_overlays(&manager);
    Ok(manager)
}

fn manager() -> Result<Arc<PluginManager>, String> {
    manager_inner().map(Arc::clone)
}

fn set_error(message: String) {
    if let Ok(mut state) = panel().lock() {
        state.error = Some(message);
    }
}

fn clear_error() {
    if let Ok(mut state) = panel().lock() {
        state.error = None;
    }
}

pub fn panel_snapshot() -> PanelState {
    let state = panel().lock().unwrap_or_else(|e| e.into_inner());
    PanelState {
        confirming: state.confirming.clone(),
        checked: state.checked.clone(),
        preview_id: state.preview_id.clone(),
        preview_tree: state.preview_tree.clone(),
        overlay_cache: state.overlay_cache.clone(),
        hidden_overlays: state.hidden_overlays.clone(),
        error: state.error.clone(),
    }
}

/// 后台刷新全局浮层缓存；由看门狗线程调用，渲染线程只读缓存。
pub fn refresh_overlays(manager: &PluginManager) {
    if let Ok(mounts) = manager.render_overlays()
        && let Ok(mut state) = panel().lock()
    {
        state.overlay_cache = mounts;
    }
}

/// 当前可见的插件全局浮层（用户关闭过的本次运行内隐藏）。
pub fn visible_overlays() -> Vec<OverlayMount> {
    let state = panel().lock().unwrap_or_else(|e| e.into_inner());
    state
        .overlay_cache
        .iter()
        .filter(|m| {
            !state
                .hidden_overlays
                .contains(&overlay_key(&m.plugin_id, &m.overlay))
        })
        .cloned()
        .collect()
}

pub fn hide_overlay(plugin_id: &str, overlay: &str) {
    let mut state = panel().lock().unwrap_or_else(|e| e.into_inner());
    state
        .hidden_overlays
        .insert(overlay_key(plugin_id, overlay));
}

fn overlay_key(plugin_id: &str, overlay: &str) -> String {
    format!("{plugin_id}:{overlay}")
}

/// 渲染宿主插槽内容；单个插件渲染失败会被管理器跳过。
pub fn slot_mounts(slot: &str) -> Vec<mt_plugin_manager::SlotMount> {
    let Ok(manager) = manager() else {
        return Vec::new();
    };
    manager
        .render_slot(slot, serde_json::json!({}))
        .unwrap_or_default()
}

pub fn host_running() -> bool {
    MANAGER
        .get()
        .and_then(|result| result.as_ref().ok())
        .is_some_and(|manager| manager.host_running())
}

/// 当前签名信任策略：(受信公钥列表, 是否要求签名)。
pub fn trust_policy() -> (Vec<String>, bool) {
    let Ok(manager) = manager() else {
        return (Vec::new(), false);
    };
    let (keys, require) = manager.trust_policy();
    (keys, require)
}

pub fn set_require_signature(require: bool) -> Result<(), String> {
    let manager = manager()?;
    manager
        .set_require_signature(require)
        .map_err(|e| e.to_string())
}

pub fn add_trusted_key_file(path: &PathBuf) -> Result<String, String> {
    let raw = std::fs::read_to_string(path).map_err(|e| format!("读取公钥文件失败：{e}"))?;
    let trimmed = raw.trim();
    let key = if trimmed.starts_with('{') {
        serde_json::from_str::<serde_json::Value>(trimmed)
            .ok()
            .and_then(|v| {
                v.get("publicKey")
                    .and_then(|k| k.as_str())
                    .map(str::to_string)
            })
            .ok_or_else(|| "JSON 中缺少 publicKey 字段".to_string())?
    } else {
        trimmed.to_string()
    };
    let manager = manager()?;
    manager
        .add_trusted_public_key(&key)
        .map_err(|e| e.to_string())
}

pub fn remove_trusted_key(key: &str) -> Result<(), String> {
    let manager = manager()?;
    manager
        .remove_trusted_public_key(key)
        .map_err(|e| e.to_string())
}

pub fn list() -> Result<Vec<PluginSummary>, String> {
    let manager = manager()?;
    Ok(manager.list_plugins())
}

pub fn install_from_dir(path: &Path) -> Result<PluginSummary, String> {
    clear_error();
    let manager = start()?;
    manager.install_from_dir(path).map_err(|e| e.to_string())
}

pub fn install_from_zip(path: &Path) -> Result<PluginSummary, String> {
    clear_error();
    let manager = start()?;
    manager.install_from_zip(path).map_err(|e| e.to_string())
}

/// 直接把洛雪音源脚本包装成插件安装（默认停用，等待用户启用并授权）。
pub fn install_lx_script(path: &Path) -> Result<PluginSummary, String> {
    clear_error();
    let manager = start()?;
    manager.install_lx_script(path).map_err(|e| e.to_string())
}

/// 直接调用已启用 JS 插件的方法（音乐首页等专用命名空间也走这里）。
pub fn invoke(
    id: &str,
    method: &str,
    params: serde_json::Value,
) -> Result<serde_json::Value, String> {
    let manager = start()?;
    manager.invoke(id, method, params).map_err(describe_error)
}

/// 安装内置音乐首页插件（网易云 / QQ 音乐登录歌单，不内置音源）。
pub fn install_music_home_sample() -> Result<PluginSummary, String> {
    clear_error();
    let manager = start()?;
    let staging = data_dir().join("sample-staging-music-home");
    let pkg = staging.join(MUSIC_HOME_ID);
    std::fs::create_dir_all(&pkg).map_err(|e| format!("创建音乐首页插件暂存目录失败：{e}"))?;
    std::fs::write(pkg.join("manifest.json"), MUSIC_HOME_MANIFEST)
        .map_err(|e| format!("写入音乐首页清单失败：{e}"))?;
    std::fs::write(pkg.join("main.mjs"), MUSIC_HOME_ENTRY)
        .map_err(|e| format!("写入音乐首页脚本失败：{e}"))?;
    let result = manager.install_from_dir(&pkg);
    let _ = std::fs::remove_dir_all(&staging);
    result.map_err(|e| {
        let message = describe_error(e);
        set_error(message.clone());
        message
    })
}

pub fn install_sample() -> Result<PluginSummary, String> {
    clear_error();
    let manager = start()?;
    let staging = crate::store::dir()
        .join("plugin-staging")
        .join(format!("{SAMPLE_ID}-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&staging);
    std::fs::create_dir_all(&staging).map_err(|e| format!("创建示例暂存目录失败：{e}"))?;
    let write = || -> Result<(), String> {
        std::fs::write(staging.join("manifest.json"), SAMPLE_MANIFEST)
            .map_err(|e| format!("写入示例清单失败：{e}"))?;
        std::fs::write(staging.join("main.mjs"), SAMPLE_ENTRY)
            .map_err(|e| format!("写入示例脚本失败：{e}"))?;
        Ok(())
    };
    let result = write().and_then(|_| {
        manager
            .install_from_dir(&staging)
            .map_err(|e| e.to_string())
    });
    let _ = std::fs::remove_dir_all(&staging);
    result
}

pub fn enable(id: &str, granted: &[Permission]) -> Result<(), String> {
    clear_error();
    let manager = start()?;
    let result = manager.enable_plugin(id, granted).map_err(describe_error);
    if let Ok(mut state) = panel().lock() {
        state.confirming = None;
        state.checked.clear();
    }
    result
}

pub fn disable(id: &str) -> Result<(), String> {
    clear_error();
    let manager = manager()?;
    manager.disable_plugin(id).map_err(describe_error)
}

pub fn uninstall(id: &str) -> Result<(), String> {
    clear_error();
    let manager = manager()?;
    let result = manager.uninstall_plugin(id, true).map_err(describe_error);
    if let Ok(mut state) = panel().lock() {
        if state.confirming.as_deref() == Some(id) {
            state.confirming = None;
            state.checked.clear();
        }
        if state.preview_id.as_deref() == Some(id) {
            state.preview_id = None;
            state.preview_tree = None;
        }
    }
    result
}

pub fn restart_host() -> Result<(), String> {
    clear_error();
    let manager = manager()?;
    manager.restart_host().map_err(describe_error)
}

pub fn render_ui(id: &str) -> Result<UiNode, String> {
    let manager = manager()?;
    manager
        .render_ui(id, serde_json::json!({}))
        .map_err(describe_error)
}

pub fn toggle_preview(id: &str) {
    let mut state = panel().lock().unwrap_or_else(|e| e.into_inner());
    if state.preview_id.as_deref() == Some(id) {
        state.preview_id = None;
        state.preview_tree = None;
        return;
    }
    state.preview_id = Some(id.to_string());
    state.preview_tree = Some(render_ui(id));
}

/// 把插件 UI 事件回传给插件，并刷新当前打开的预览组件树。
pub fn dispatch_ui_event(id: &str, event: serde_json::Value) -> Result<(), String> {
    let manager = manager()?;
    manager
        .dispatch_ui_event(id, event)
        .map_err(describe_error)?;
    if let Ok(mut state) = panel().lock()
        && state.preview_id.as_deref() == Some(id)
    {
        let tree = manager
            .render_ui(id, serde_json::json!({}))
            .map_err(describe_error);
        state.preview_tree = Some(tree);
    }
    Ok(())
}

pub fn begin_confirm(id: &str, permissions: &[Permission]) {
    let mut state = panel().lock().unwrap_or_else(|e| e.into_inner());
    state.error = None;
    if permissions.is_empty() {
        state.confirming = None;
        state.checked.clear();
        return;
    }
    state.confirming = Some(id.to_string());
    state.checked.clear();
}

pub fn cancel_confirm() {
    let mut state = panel().lock().unwrap_or_else(|e| e.into_inner());
    state.confirming = None;
    state.checked.clear();
}

pub fn toggle_checked(permission: Permission) {
    let mut state = panel().lock().unwrap_or_else(|e| e.into_inner());
    if let Some(pos) = state.checked.iter().position(|p| *p == permission) {
        state.checked.remove(pos);
    } else {
        state.checked.push(permission);
    }
}

pub fn all_checked(permissions: &[Permission]) -> bool {
    let state = panel().lock().unwrap_or_else(|e| e.into_inner());
    let checked: HashSet<Permission> = state.checked.iter().copied().collect();
    permissions.iter().all(|p| checked.contains(p))
}

pub fn taken_error() -> Option<String> {
    panel().lock().ok().and_then(|mut state| state.error.take())
}

fn describe_error(error: ManagerError) -> String {
    match &error {
        ManagerError::Rpc(rpc) if rpc.code == "plugin_timeout" => {
            "插件调用超时（已中断本次运行）".to_string()
        }
        _ => error.to_string(),
    }
}

/// 权限的中文说明，用于启用确认与已授权列表。
pub fn permission_label(permission: Permission) -> &'static str {
    match permission {
        Permission::NetworkHttp => "访问网络（仅 HTTPS）",
        Permission::Storage => "读写插件独立存储",
        Permission::Credentials => "保存账号凭据",
        Permission::Background => "后台常驻运行",
        Permission::AudioMusic => "音乐音源",
        Permission::AudioAudiobook => "有声书音源",
        Permission::LibraryRead => "读取播客库",
        Permission::LibraryWrite => "修改播客库",
        Permission::TranscriptRead => "读取文字稿",
        Permission::TranscriptWrite => "写入文字稿",
        Permission::PlayerRead => "读取播放状态",
        Permission::PlayerControl => "控制播放",
        Permission::SettingsRead => "读取设置",
        Permission::SettingsWrite => "修改设置",
        Permission::UiSlots => "在宿主界面展示插件视图",
        Permission::UiOverlay => "显示悬浮层",
        Permission::Commands => "注册命令",
        Permission::EventsSubscribe => "订阅应用事件",
        Permission::FilesUserSelected => "访问用户选中的文件",
        Permission::NotesRead => "读取笔记",
    }
}

/// 退出时显式关闭插件宿主进程。
pub fn shutdown() {
    if let Some(Ok(manager)) = MANAGER.get() {
        manager.shutdown();
    }
}
