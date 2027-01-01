//! 插件注册表与本地插件包安装。
//!
//! 注册表位于主程序数据目录的 `registry.json`，记录：
//! - 已安装插件的清单；
//! - 是否启用；
//! - 用户授予的权限。
//!
//! 安装与启用分离：安装只复制文件并写入清单，默认 `enabled = false`。

use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};

use mt_plugin_protocol::manifest::{CURRENT_HOST_API_MAJOR, MAX_MANIFEST_BYTES};
use mt_plugin_protocol::{ApiCompatibility, Permission, PluginManifest, parse_manifest};
use serde::{Deserialize, Serialize};

use crate::error::ManagerError;

pub(crate) const REGISTRY_SCHEMA_VERSION: u32 = 1;
const MAX_PACKAGE_FILES: usize = 200;
const MAX_PACKAGE_BYTES: u64 = 16 * 1024 * 1024;
const MAX_PACKAGE_DEPTH: usize = 6;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct PluginRecord {
    pub manifest: PluginManifest,
    #[serde(default)]
    pub enabled: bool,
    #[serde(default)]
    pub granted_permissions: Vec<Permission>,
    #[serde(default)]
    pub api_compatibility: String,
    /// 安装时的签名状态：`unsigned` 或 `trusted`。
    #[serde(default)]
    pub signature_state: String,
    #[serde(default)]
    pub signature_key_id: String,
    #[serde(default)]
    pub signature_public_key: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct RegistryFile {
    pub schema_version: u32,
    #[serde(default)]
    pub plugins: HashMap<String, PluginRecord>,
}

impl Default for RegistryFile {
    fn default() -> Self {
        Self {
            schema_version: REGISTRY_SCHEMA_VERSION,
            plugins: HashMap::new(),
        }
    }
}

impl RegistryFile {
    pub fn load(path: &Path) -> Result<Self, ManagerError> {
        if !path.exists() {
            return Ok(Self::default());
        }
        let raw = fs::read_to_string(path)
            .map_err(|err| ManagerError::Io(format!("读取插件注册表失败：{err}")))?;
        let mut registry: RegistryFile = serde_json::from_str(&raw)
            .map_err(|err| ManagerError::Io(format!("解析插件注册表失败：{err}")))?;
        if registry.schema_version == 0 {
            registry.schema_version = REGISTRY_SCHEMA_VERSION;
        }
        if registry.schema_version > REGISTRY_SCHEMA_VERSION {
            return Err(ManagerError::Io(format!(
                "插件注册表版本 {} 高于当前支持的 {}",
                registry.schema_version, REGISTRY_SCHEMA_VERSION
            )));
        }
        Ok(registry)
    }

    pub fn save(&self, path: &Path) -> Result<(), ManagerError> {
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)
                .map_err(|err| ManagerError::Io(format!("创建插件数据目录失败：{err}")))?;
        }
        let raw = serde_json::to_string_pretty(self)
            .map_err(|err| ManagerError::Io(format!("序列化插件注册表失败：{err}")))?;
        write_atomic(path, raw.as_bytes())
    }
}

/// 原子写入文件：先写同目录临时文件，再替换目标。
pub(crate) fn write_atomic(path: &Path, bytes: &[u8]) -> Result<(), ManagerError> {
    let parent = path
        .parent()
        .ok_or_else(|| ManagerError::Io("目标文件没有父目录".to_string()))?;
    fs::create_dir_all(parent).map_err(|err| ManagerError::Io(format!("创建目录失败：{err}")))?;
    let file_name = path
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("data");
    let unique = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let tmp = parent.join(format!(".{file_name}.{}.{unique}.tmp", std::process::id()));
    fs::write(&tmp, bytes).map_err(|err| ManagerError::Io(format!("写入临时文件失败：{err}")))?;
    if let Err(err) = fs::rename(&tmp, path) {
        // Windows 上部分场景 rename 不能覆盖已存在文件，先删除再重试。
        if path.exists() {
            let _ = fs::remove_file(path);
            if fs::rename(&tmp, path).is_ok() {
                return Ok(());
            }
        }
        let _ = fs::remove_file(&tmp);
        return Err(ManagerError::Io(format!("替换文件失败：{err}")));
    }
    Ok(())
}

/// 从目录读取并校验插件清单。
pub(crate) fn read_manifest_from_dir(
    dir: &Path,
) -> Result<(PluginManifest, ApiCompatibility), ManagerError> {
    let manifest_path = dir.join("manifest.json");
    let meta = fs::metadata(&manifest_path)
        .map_err(|err| ManagerError::Manifest(format!("找不到 manifest.json：{err}")))?;
    if meta.len() as usize > MAX_MANIFEST_BYTES {
        return Err(ManagerError::Manifest("插件清单超过 64 KB".to_string()));
    }
    let raw = fs::read_to_string(&manifest_path)
        .map_err(|err| ManagerError::Manifest(format!("读取 manifest.json 失败：{err}")))?;
    parse_manifest(&raw, CURRENT_HOST_API_MAJOR).map_err(ManagerError::Manifest)
}

/// 把校验过的目录插件包复制到 `plugins_dir/<id>/`。
pub(crate) fn install_package(
    source_dir: &Path,
    plugins_dir: &Path,
) -> Result<PluginRecord, ManagerError> {
    let (manifest, compat) = read_manifest_from_dir(source_dir)?;
    if let Some(entry) = &manifest.entry {
        let entry_path = source_dir.join(entry);
        if !entry_path.is_file() {
            return Err(ManagerError::Manifest(format!(
                "插件入口文件不存在：{entry}"
            )));
        }
    }
    fs::create_dir_all(plugins_dir)
        .map_err(|err| ManagerError::Io(format!("创建插件目录失败：{err}")))?;
    let target = plugins_dir.join(&manifest.id);
    if target.exists() {
        return Err(ManagerError::AlreadyExists(format!(
            "插件 {} 已安装；请先卸载再安装",
            manifest.id
        )));
    }

    let staging = plugins_dir.join(format!(".install-{}-{}", manifest.id, std::process::id()));
    if staging.exists() {
        let _ = fs::remove_dir_all(&staging);
    }
    let mut budget = CopyBudget { files: 0, bytes: 0 };
    if let Err(err) = copy_tree(source_dir, &staging, 0, &mut budget) {
        let _ = fs::remove_dir_all(&staging);
        return Err(err);
    }
    if let Err(err) = fs::rename(&staging, &target) {
        let _ = fs::remove_dir_all(&staging);
        return Err(ManagerError::Io(format!("安装插件文件失败：{err}")));
    }

    let compat_text = match compat {
        ApiCompatibility::Supported => "supported".to_string(),
        ApiCompatibility::Deprecated {
            plugin_major,
            host_major,
        } => {
            format!("deprecated:{plugin_major}->{host_major}")
        }
        ApiCompatibility::Unsupported { reason } => {
            let _ = fs::remove_dir_all(&target);
            return Err(ManagerError::Manifest(reason));
        }
    };
    Ok(PluginRecord {
        manifest,
        enabled: false,
        granted_permissions: Vec::new(),
        api_compatibility: compat_text,
        signature_state: String::new(),
        signature_key_id: String::new(),
        signature_public_key: String::new(),
    })
}

struct CopyBudget {
    files: usize,
    bytes: u64,
}

fn copy_tree(
    src: &Path,
    dst: &Path,
    depth: usize,
    budget: &mut CopyBudget,
) -> Result<(), ManagerError> {
    if depth > MAX_PACKAGE_DEPTH {
        return Err(ManagerError::Manifest("插件包目录层级过深".to_string()));
    }
    fs::create_dir_all(dst)
        .map_err(|err| ManagerError::Io(format!("创建插件包目录失败：{err}")))?;
    let entries =
        fs::read_dir(src).map_err(|err| ManagerError::Io(format!("读取插件包目录失败：{err}")))?;
    for entry in entries {
        let entry = entry.map_err(|err| ManagerError::Io(format!("读取插件包条目失败：{err}")))?;
        let file_type = entry
            .file_type()
            .map_err(|err| ManagerError::Io(format!("读取插件包条目类型失败：{err}")))?;
        if file_type.is_symlink() {
            continue;
        }
        let name = entry.file_name();
        let src_path = entry.path();
        let dst_path = dst.join(&name);
        if file_type.is_dir() {
            copy_tree(&src_path, &dst_path, depth + 1, budget)?;
        } else if file_type.is_file() {
            budget.files += 1;
            if budget.files > MAX_PACKAGE_FILES {
                return Err(ManagerError::Manifest(
                    "插件包文件数量超过上限 200".to_string(),
                ));
            }
            let len = entry
                .metadata()
                .map_err(|err| ManagerError::Io(format!("读取插件包文件信息失败：{err}")))?
                .len();
            budget.bytes += len;
            if budget.bytes > MAX_PACKAGE_BYTES {
                return Err(ManagerError::Manifest(
                    "插件包总大小超过上限 16 MB".to_string(),
                ));
            }
            // 安装到目标目录时保留相对路径；只复制普通文件。
            fs::copy(&src_path, &dst_path)
                .map_err(|err| ManagerError::Io(format!("复制插件文件失败：{err}")))?;
        }
    }
    Ok(())
}

/// 返回插件包目录。
pub(crate) fn package_dir(plugins_dir: &Path, plugin_id: &str) -> PathBuf {
    plugins_dir.join(plugin_id)
}

/// 读取 QuickJS 入口源码，并保证最终路径仍位于插件包目录内。
pub(crate) fn read_entry_source(
    plugins_dir: &Path,
    plugin_id: &str,
    entry: &str,
) -> Result<String, ManagerError> {
    let root = package_dir(plugins_dir, plugin_id);
    let path = root.join(entry);
    let canonical_root = fs::canonicalize(&root)
        .map_err(|err| ManagerError::Io(format!("插件包目录不存在：{err}")))?;
    let canonical_entry = fs::canonicalize(&path)
        .map_err(|err| ManagerError::Manifest(format!("插件入口不存在：{err}")))?;
    if !canonical_entry.starts_with(&canonical_root) {
        return Err(ManagerError::Manifest("插件入口越出插件包目录".to_string()));
    }
    let meta = fs::metadata(&canonical_entry)
        .map_err(|err| ManagerError::Io(format!("读取插件入口信息失败：{err}")))?;
    if meta.len() > 4 * 1024 * 1024 {
        return Err(ManagerError::Manifest("插件入口文件超过 4 MB".to_string()));
    }
    fs::read_to_string(&canonical_entry)
        .map_err(|err| ManagerError::Io(format!("读取插件入口失败：{err}")))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-manager-test-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn write_sample_package(dir: &Path) {
        fs::create_dir_all(dir.join("assets")).unwrap();
        fs::write(
            dir.join("manifest.json"),
            r#"{
                "manifestVersion": 1,
                "id": "com.example.demo",
                "name": "Demo",
                "version": "1.0.0",
                "apiVersion": "1",
                "runtime": "quickjs",
                "entry": "main.mjs",
                "permissions": ["storage", "commands"]
            }"#,
        )
        .unwrap();
        fs::write(dir.join("main.mjs"), "export default {};").unwrap();
        fs::write(dir.join("assets/icon.txt"), "icon").unwrap();
    }

    #[test]
    fn registry_roundtrips_and_rejects_future_schema() {
        let dir = temp_dir("registry");
        let pkg = dir.join("pkg-src");
        write_sample_package(&pkg);
        let manifest = read_manifest_from_dir(&pkg).unwrap().0;
        let path = dir.join("registry.json");
        let mut registry = RegistryFile::default();
        registry.plugins.insert(
            "com.example.demo".to_string(),
            PluginRecord {
                manifest,
                enabled: false,
                granted_permissions: vec![Permission::Storage],
                api_compatibility: "supported".to_string(),
                signature_state: String::new(),
                signature_key_id: String::new(),
                signature_public_key: String::new(),
            },
        );
        registry.save(&path).unwrap();
        let loaded = RegistryFile::load(&path).unwrap();
        assert_eq!(loaded.plugins.len(), 1);
        assert_eq!(loaded.schema_version, REGISTRY_SCHEMA_VERSION);

        fs::write(&path, r#"{"schemaVersion":999,"plugins":{}}"#).unwrap();
        assert!(RegistryFile::load(&path).is_err());
        let _ = fs::remove_dir_all(dir);
    }

    #[test]
    fn installs_package_disabled_by_default_and_rejects_duplicate() {
        let root = temp_dir("install");
        let pkg = root.join("source");
        let plugins = root.join("plugins");
        write_sample_package(&pkg);

        let record = install_package(&pkg, &plugins).unwrap();
        assert!(!record.enabled);
        assert!(record.granted_permissions.is_empty());
        assert!(plugins.join("com.example.demo/main.mjs").is_file());
        assert!(plugins.join("com.example.demo/assets/icon.txt").is_file());

        let err = install_package(&pkg, &plugins).unwrap_err();
        assert!(matches!(err, ManagerError::AlreadyExists(_)));
        let _ = fs::remove_dir_all(root);
    }

    #[test]
    fn entry_must_stay_inside_package() {
        let root = temp_dir("entry");
        let pkg = root.join("source");
        let plugins = root.join("plugins");
        write_sample_package(&pkg);
        install_package(&pkg, &plugins).unwrap();
        let err = read_entry_source(&plugins, "com.example.demo", "../manifest.json").unwrap_err();
        assert!(matches!(err, ManagerError::Manifest(_)));
        let _ = fs::remove_dir_all(root);
    }
}
