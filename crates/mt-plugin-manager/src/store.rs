//! 插件命名空间存储与凭据文件的读写工具。
//!
//! P0 使用按插件 ID 隔离的本地 JSON 文件（`plugin-data/<id>/storage.json`、
//! `plugin-data/<id>/credentials.json`）。凭据文件与普通存储分离，后续平台适配器
//! 可在不改插件协议的前提下替换为 DPAPI / Keystore 加密实现。

use std::fs;
use std::path::{Path, PathBuf};

use mt_plugin_protocol::{RpcError, error_codes};
use serde_json::{Map, Value};

use crate::registry::write_atomic;

const MAX_KEY_BYTES: usize = 200;
const MAX_VALUE_BYTES: usize = 512 * 1024;
const MAX_TOTAL_BYTES: usize = 4 * 1024 * 1024;

pub(crate) fn plugin_data_dir(data_dir: &Path, plugin_id: &str) -> PathBuf {
    data_dir.join("plugin-data").join(plugin_id)
}

pub(crate) fn storage_path(data_dir: &Path, plugin_id: &str) -> PathBuf {
    plugin_data_dir(data_dir, plugin_id).join("storage.json")
}

pub(crate) fn credentials_path(data_dir: &Path, plugin_id: &str) -> PathBuf {
    plugin_data_dir(data_dir, plugin_id).join("credentials.json")
}

pub(crate) fn storage_meta_path(data_dir: &Path, plugin_id: &str) -> PathBuf {
    plugin_data_dir(data_dir, plugin_id).join("storage-meta.json")
}

pub(crate) fn read_schema_version(path: &Path) -> u32 {
    fs::read_to_string(path)
        .ok()
        .and_then(|raw| serde_json::from_str::<Value>(&raw).ok())
        .and_then(|v| v.get("schemaVersion").and_then(Value::as_u64))
        .map(|v| v as u32)
        .unwrap_or(0)
}

pub(crate) fn write_schema_version(path: &Path, version: u32) -> Result<(), RpcError> {
    let raw = serde_json::to_vec_pretty(&serde_json::json!({ "schemaVersion": version })).map_err(
        |err| {
            RpcError::new(
                error_codes::HOST_ERROR,
                format!("序列化存储版本失败：{err}"),
            )
        },
    )?;
    write_atomic(path, &raw).map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))
}

pub(crate) fn validate_key(key: &str) -> Result<(), RpcError> {
    if key.is_empty() || key.len() > MAX_KEY_BYTES {
        return Err(RpcError::invalid_request(format!(
            "键长度需为 1–{MAX_KEY_BYTES} 字节"
        )));
    }
    if key.chars().any(|c| c.is_control()) {
        return Err(RpcError::invalid_request("键不能包含控制字符"));
    }
    Ok(())
}

pub(crate) fn validate_value(value: &Value) -> Result<(), RpcError> {
    let bytes = serde_json::to_vec(value)
        .map_err(|err| RpcError::invalid_request(format!("值无法序列化：{err}")))?
        .len();
    if bytes > MAX_VALUE_BYTES {
        return Err(RpcError::invalid_request(format!(
            "单个值超过上限 {} KB",
            MAX_VALUE_BYTES / 1024
        )));
    }
    Ok(())
}

pub(crate) fn read_map(path: &Path) -> Result<Map<String, Value>, RpcError> {
    if !path.exists() {
        return Ok(Map::new());
    }
    let raw = fs::read_to_string(path).map_err(|err| {
        RpcError::new(error_codes::HOST_ERROR, format!("读取插件数据失败：{err}"))
    })?;
    let value: Value = serde_json::from_str(&raw)
        .map_err(|err| RpcError::new(error_codes::HOST_ERROR, format!("插件数据损坏：{err}")))?;
    match value {
        Value::Object(map) => Ok(map),
        _ => Err(RpcError::new(error_codes::HOST_ERROR, "插件数据不是对象")),
    }
}

pub(crate) fn write_map(path: &Path, map: &Map<String, Value>) -> Result<(), RpcError> {
    let raw = serde_json::to_vec_pretty(&Value::Object(map.clone())).map_err(|err| {
        RpcError::new(
            error_codes::HOST_ERROR,
            format!("序列化插件数据失败：{err}"),
        )
    })?;
    if raw.len() > MAX_TOTAL_BYTES {
        return Err(RpcError::new(
            error_codes::INVALID_REQUEST,
            format!(
                "插件数据总量超过上限 {} MB",
                MAX_TOTAL_BYTES / (1024 * 1024)
            ),
        ));
    }
    write_atomic(path, &raw).map_err(|err| RpcError::new(error_codes::HOST_ERROR, err.to_string()))
}

pub(crate) fn remove_plugin_data(data_dir: &Path, plugin_id: &str) -> Result<(), String> {
    let dir = plugin_data_dir(data_dir, plugin_id);
    if dir.exists() {
        fs::remove_dir_all(&dir).map_err(|err| format!("删除插件数据失败：{err}"))?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn temp_file(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-store-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        dir.join("data.json")
    }

    #[test]
    fn map_roundtrip_and_missing_file() {
        let path = temp_file("roundtrip");
        assert!(read_map(&path).unwrap().is_empty());
        let mut map = Map::new();
        map.insert("token".to_string(), json!("abc"));
        write_map(&path, &map).unwrap();
        let read = read_map(&path).unwrap();
        assert_eq!(read.get("token"), Some(&json!("abc")));
        let _ = fs::remove_dir_all(path.parent().unwrap());
    }

    #[test]
    fn key_and_value_limits() {
        assert!(validate_key("").is_err());
        assert!(validate_key("ok").is_ok());
        assert!(validate_key("bad\nkey").is_err());
        let huge = Value::String("x".repeat(MAX_VALUE_BYTES + 1));
        assert!(validate_value(&huge).is_err());
        assert!(validate_value(&json!({ "a": 1 })).is_ok());
    }

    #[test]
    fn corrupted_file_is_reported() {
        let path = temp_file("corrupt");
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(&path, "not json").unwrap();
        let err = read_map(&path).unwrap_err();
        assert_eq!(err.code, error_codes::HOST_ERROR);
        let _ = fs::remove_dir_all(path.parent().unwrap());
    }
}
