//! 端到端：PluginManager 启动真实的 `mt-plugin-host` 子进程，完成
//! 安装 → 启用 → 宿主能力 → UI 校验 → 权限撤销 → 宿主重启 → 停用 / 卸载。

use std::fs;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::time::{Duration, Instant};

use mt_plugin_manager::{ManagerConfig, ManagerError, PluginManager};
use mt_plugin_protocol::rpc::error_codes;
use mt_plugin_protocol::{Permission, UiComponent};
use serde_json::json;

fn temp_root(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!(
        "mt-plugin-e2e-{name}-{}-{}",
        std::process::id(),
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos()
    ));
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn write_package(root: &Path, id: &str) -> PathBuf {
    let pkg = root.join(format!("pkg-{id}"));
    fs::create_dir_all(&pkg).unwrap();
    fs::write(
        pkg.join("manifest.json"),
        format!(
            r#"{{
                "manifestVersion": 1,
                "id": "{id}",
                "name": "E2E Source",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": "quickjs",
                "entry": "main.mjs",
                "permissions": ["audio.music", "storage", "credentials", "commands", "ui.slots"]
            }}"#
        ),
    )
    .unwrap();
    fs::write(
        pkg.join("main.mjs"),
        r#"
        import { storage, credentials } from "mytranscript";

        export default {
            async activate(ctx) {
                ctx.sources.register({
                    async search(query) {
                        const last = storage.get("last");
                        return { items: [{ id: "1", title: String(last === null ? "none" : last), query }] };
                    },
                    async getStream(track) {
                        return { url: "https://cdn.example.invalid/" + track.id };
                    },
                });
                ctx.commands.register({
                    id: "remember",
                    title: "Remember",
                    async handler(args) {
                        storage.set("last", args.value);
                        credentials.set("token", "secret-" + args.value);
                        return { saved: storage.get("last"), token: credentials.get("token") };
                    },
                });
                ctx.commands.register({
                    id: "forget",
                    title: "Forget",
                    async handler() {
                        storage.remove("last");
                        credentials.delete("token");
                        return { removed: true };
                    },
                });
                ctx.ui.register({
                    render() {
                        return {
                            component: "page",
                            props: {},
                            children: [
                                { component: "text", props: { text: "E2E" }, children: [] },
                            ],
                        };
                    },
                });
            },
        };
        "#,
    )
    .unwrap();
    pkg
}

fn full_permissions() -> Vec<Permission> {
    vec![
        Permission::AudioMusic,
        Permission::Storage,
        Permission::Credentials,
        Permission::Commands,
        Permission::UiSlots,
    ]
}

fn new_manager(root: &Path) -> PluginManager {
    let mut config = ManagerConfig::new(
        root.join("plugins"),
        root.join("data"),
        PathBuf::from(env!("CARGO_BIN_EXE_mt-plugin-host")),
    );
    config.limits.invocation_timeout_ms = 2_000;
    PluginManager::new(config).unwrap()
}

#[test]
fn end_to_end_plugin_lifecycle_with_real_host_process() {
    let root = temp_root("lifecycle");
    let id = "com.example.e2e";
    let pkg = write_package(&root, id);
    let manager = new_manager(&root);

    let summary = manager.install_from_dir(&pkg).unwrap();
    assert!(!summary.enabled);
    assert_eq!(summary.id, id);
    assert!(manager.list_plugins().len() == 1);

    let err = manager
        .enable_plugin(id, &[Permission::AudioMusic, Permission::Storage])
        .unwrap_err();
    assert!(matches!(err, ManagerError::PermissionDenied(_)));

    manager.enable_plugin(id, &full_permissions()).unwrap();
    assert!(manager.host_running());
    let summary = manager.summary(id).unwrap();
    assert!(summary.enabled && summary.loaded && summary.healthy);

    let remembered = manager
        .invoke(
            id,
            "commands.invoke",
            json!({ "id": "remember", "args": { "value": "alpha" } }),
        )
        .unwrap();
    assert_eq!(
        remembered,
        json!({ "saved": "alpha", "token": "secret-alpha" })
    );

    let search = manager
        .invoke(id, "sources.search", json!({ "query": "jazz" }))
        .unwrap();
    assert_eq!(search["items"][0]["title"], "alpha");
    assert_eq!(search["items"][0]["query"], "jazz");

    let commands = manager.invoke(id, "commands.list", json!({})).unwrap();
    assert_eq!(commands.as_array().unwrap().len(), 2);

    let ui = manager.render_ui(id, json!({})).unwrap();
    assert_eq!(ui.component, UiComponent::Page);

    // 数据按插件命名空间落盘。
    assert!(
        root.join("data/plugin-data")
            .join(id)
            .join("storage.json")
            .is_file()
    );
    assert!(
        root.join("data/plugin-data")
            .join(id)
            .join("credentials.json")
            .is_file()
    );

    // 撤销 storage / commands / ui.slots，只留音频权限：
    manager
        .update_granted_permissions(id, &[Permission::AudioMusic])
        .unwrap();
    let err = manager
        .invoke(
            id,
            "commands.invoke",
            json!({ "id": "remember", "args": { "value": "x" } }),
        )
        .unwrap_err();
    assert!(matches!(err, ManagerError::PermissionDenied(_)));
    let err = manager.render_ui(id, json!({})).unwrap_err();
    assert!(matches!(err, ManagerError::PermissionDenied(_)));

    // sources.* 仍允许，但插件内部调用 storage.get 被宿主代理拒绝。
    let err = manager
        .invoke(id, "sources.search", json!({ "query": "x" }))
        .unwrap_err();
    let text = err.to_string();
    assert!(
        text.contains("permission_denied"),
        "unexpected error: {text}"
    );

    // 撤销全部权限：连 sources.* 也在主程序侧被拦截。
    manager.update_granted_permissions(id, &[]).unwrap();
    let err = manager
        .invoke(id, "sources.search", json!({ "query": "x" }))
        .unwrap_err();
    assert!(matches!(err, ManagerError::PermissionDenied(_)));

    // 恢复权限并重启宿主：看门狗路径重载已启用插件。
    manager
        .update_granted_permissions(id, &full_permissions())
        .unwrap();
    manager.restart_host().unwrap();
    assert!(manager.host_running());
    assert!(manager.summary(id).unwrap().loaded);
    let search = manager
        .invoke(id, "sources.search", json!({ "query": "again" }))
        .unwrap();
    assert_eq!(search["items"][0]["title"], "alpha");

    // 新管理器实例从注册表恢复启用状态与存储。
    drop(manager);
    let manager = new_manager(&root);
    assert!(manager.summary(id).unwrap().enabled);
    assert!(!manager.host_running());
    manager.start().unwrap();
    let search = manager
        .invoke(id, "sources.search", json!({ "query": "persisted" }))
        .unwrap();
    assert_eq!(search["items"][0]["title"], "alpha");

    // 停用后调用被拒绝，宿主卸载插件。
    manager.disable_plugin(id).unwrap();
    let err = manager
        .invoke(id, "sources.search", json!({ "query": "x" }))
        .unwrap_err();
    assert!(matches!(err, ManagerError::InvalidRequest(_)));

    manager.uninstall_plugin(id, true).unwrap();
    assert!(!root.join("plugins").join(id).exists());
    assert!(!root.join("data/plugin-data").join(id).exists());
    assert!(manager.list_plugins().is_empty());
    manager.shutdown();

    let _ = fs::remove_dir_all(root);
}

#[test]
fn plugin_runtime_failure_is_reported_and_unknown_method_rejected() {
    let root = temp_root("failure");
    let id = "com.example.bad";
    let pkg = root.join("pkg-bad");
    fs::create_dir_all(&pkg).unwrap();
    fs::write(
        pkg.join("manifest.json"),
        format!(
            r#"{{
                "manifestVersion": 1,
                "id": "{id}",
                "name": "Bad Source",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": "quickjs",
                "entry": "main.mjs",
                "permissions": ["audio.music"]
            }}"#
        ),
    )
    .unwrap();
    fs::write(
        pkg.join("main.mjs"),
        r#"
        export default {
            sources: {
                async search() { throw new Error("boom from plugin"); },
            },
            async activate(ctx) {
                ctx.commands.register({
                    id: "noop",
                    async handler() { return 1; },
                });
            },
        };
        "#,
    )
    .unwrap();

    let manager = new_manager(&root);
    manager.install_from_dir(&pkg).unwrap();
    manager
        .enable_plugin(id, &[Permission::AudioMusic])
        .unwrap();

    let err = manager
        .invoke(id, "sources.search", json!({ "query": "x" }))
        .unwrap_err();
    match err {
        ManagerError::Rpc(error) => {
            assert_eq!(error.code, error_codes::PLUGIN_ERROR);
            assert!(error.message.contains("boom from plugin"));
        }
        other => panic!("unexpected error: {other:?}"),
    }
    assert!(manager.summary(id).unwrap().last_error.is_some());

    // commands 未声明也未授予 → 主程序直接拒绝，不进入宿主。
    let err = manager
        .invoke(id, "commands.invoke", json!({ "id": "noop" }))
        .unwrap_err();
    assert!(matches!(err, ManagerError::PermissionDenied(_)));

    manager.shutdown();
    let _ = fs::remove_dir_all(root);
}

#[test]
fn host_process_exits_when_parent_closes_stdin() {
    let mut child = Command::new(env!("CARGO_BIN_EXE_mt-plugin-host"))
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
        .unwrap();
    drop(child.stdin.take());
    let deadline = Instant::now() + Duration::from_secs(3);
    loop {
        if let Some(status) = child.try_wait().unwrap() {
            assert!(status.success());
            break;
        }
        if Instant::now() >= deadline {
            let _ = child.kill();
            panic!("mt-plugin-host did not exit after stdin closed");
        }
        std::thread::sleep(Duration::from_millis(50));
    }
}

#[test]
fn bundled_archive_audio_sample_loads_and_answers_offline_calls() {
    let root = temp_root("sample");
    let pkg = root.join("sample-archive-audio");
    fs::create_dir_all(&pkg).unwrap();
    fs::copy(
        concat!(
            env!("CARGO_MANIFEST_DIR"),
            "/../../assets/plugin-samples/archive-audio/manifest.json"
        ),
        pkg.join("manifest.json"),
    )
    .unwrap();
    fs::copy(
        concat!(
            env!("CARGO_MANIFEST_DIR"),
            "/../../assets/plugin-samples/archive-audio/main.mjs"
        ),
        pkg.join("main.mjs"),
    )
    .unwrap();

    let manager = new_manager(&root);
    let summary = manager.install_from_dir(&pkg).unwrap();
    assert_eq!(summary.id, "archive-audio");
    let perms: Vec<Permission> = summary.permissions.clone();
    assert!(perms.contains(&Permission::NetworkHttp));
    manager.enable_plugin("archive-audio", &perms).unwrap();
    let summary = manager.summary("archive-audio").unwrap();
    assert!(summary.enabled && summary.loaded && summary.healthy);

    let commands = manager
        .invoke("archive-audio", "commands.list", json!({}))
        .unwrap();
    assert_eq!(commands.as_array().unwrap().len(), 1);
    assert_eq!(commands[0]["id"], "browse-curated");

    let stream = manager
        .invoke(
            "archive-audio",
            "sources.getStream",
            json!({ "track": { "id": "demo_item/audio track.mp3", "mime": "audio/mpeg" } }),
        )
        .unwrap();
    assert_eq!(
        stream["url"],
        "https://archive.org/download/demo_item/audio%20track.mp3"
    );

    let cover = manager
        .invoke(
            "archive-audio",
            "sources.getCover",
            json!({ "track": { "id": "archive:demo_item" } }),
        )
        .unwrap();
    assert_eq!(cover["url"], "https://archive.org/services/img/demo_item");

    let playlists = manager
        .invoke(
            "archive-audio",
            "sources.getPlaylists",
            json!({ "query": "有声书" }),
        )
        .unwrap();
    assert_eq!(playlists["items"][0]["id"], "collection:librivoxaudio");

    let lyrics = manager
        .invoke(
            "archive-audio",
            "sources.getLyrics",
            json!({ "track": { "id": "demo_item/a.mp3" } }),
        )
        .unwrap();
    assert!(lyrics.is_null());

    let ui = manager.render_ui("archive-audio", json!({})).unwrap();
    assert_eq!(ui.component, UiComponent::Page);

    manager.shutdown();
    let _ = fs::remove_dir_all(root);
}
