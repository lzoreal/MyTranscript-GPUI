//! 极简插件包 zip 解压：只支持 stored / deflate，带路径、规模和深度限制。
//!
//! 不引入通用 zip 库，目的是把攻击面压到最小：拒绝 zip64、加密条目、符号链接、
//! 绝对路径、`..`、重复路径和超出配额的内容。

use std::fs;
use std::io::Read;
use std::path::{Component, Path, PathBuf};

use crate::error::ManagerError;

pub const MAX_ZIP_FILES: usize = 200;
pub const MAX_ZIP_DEPTH: usize = 6;
pub const MAX_ZIP_TOTAL_BYTES: usize = 16 * 1024 * 1024;
pub const MAX_ZIP_ARCHIVE_BYTES: usize = 32 * 1024 * 1024;
pub const MAX_ZIP_ENTRY_BYTES: usize = 4 * 1024 * 1024;

const EOCD_SIG: u32 = 0x0605_4b50;
const CENTRAL_SIG: u32 = 0x0201_4b50;
const LOCAL_SIG: u32 = 0x0403_4b50;

fn u16_at(data: &[u8], off: usize) -> Result<u16, ManagerError> {
    data.get(off..off + 2)
        .map(|b| u16::from_le_bytes([b[0], b[1]]))
        .ok_or_else(|| ManagerError::Manifest("zip 文件结构损坏".into()))
}

fn u32_at(data: &[u8], off: usize) -> Result<u32, ManagerError> {
    data.get(off..off + 4)
        .map(|b| u32::from_le_bytes([b[0], b[1], b[2], b[3]]))
        .ok_or_else(|| ManagerError::Manifest("zip 文件结构损坏".into()))
}

/// 把 zip 内的相对路径规范化成安全的本地路径；目录条目返回 `None`。
pub fn sanitize_entry_path(raw: &str) -> Result<Option<PathBuf>, ManagerError> {
    if raw.is_empty() || raw.contains('\0') {
        return Err(ManagerError::Manifest("zip 条目路径无效".into()));
    }
    let normalized = raw.replace('\\', "/");
    if normalized.starts_with('/') || normalized.contains(':') {
        return Err(ManagerError::Manifest(format!(
            "zip 条目不能使用绝对路径：{raw}"
        )));
    }
    let is_dir = normalized.ends_with('/');
    let trimmed = normalized.trim_end_matches('/');
    if trimmed.is_empty() {
        return Ok(None);
    }
    let mut path = PathBuf::new();
    let mut depth = 0usize;
    for part in trimmed.split('/') {
        if part.is_empty() || part == "." {
            continue;
        }
        if part == ".." {
            return Err(ManagerError::Manifest(format!(
                "zip 条目不能越出插件目录：{raw}"
            )));
        }
        depth += 1;
        if depth > MAX_ZIP_DEPTH {
            return Err(ManagerError::Manifest(format!(
                "zip 条目目录层级超过 {MAX_ZIP_DEPTH}：{raw}"
            )));
        }
        path.push(part);
    }
    if is_dir {
        return Ok(None);
    }
    if path.extension().is_none() && trimmed.is_empty() {
        return Ok(None);
    }
    Ok(Some(path))
}

struct ZipEntry {
    name: String,
    method: u16,
    compressed_size: usize,
    uncompressed_size: usize,
    local_offset: usize,
}

fn read_entries(data: &[u8]) -> Result<Vec<ZipEntry>, ManagerError> {
    if data.len() > MAX_ZIP_ARCHIVE_BYTES {
        return Err(ManagerError::Manifest(format!(
            "zip 插件包超过 {} MB",
            MAX_ZIP_ARCHIVE_BYTES / (1024 * 1024)
        )));
    }
    let min_eocd = 22usize;
    if data.len() < min_eocd {
        return Err(ManagerError::Manifest("zip 文件过短".into()));
    }
    let search_start = data.len().saturating_sub(22 + 65535);
    let mut eocd = None;
    let mut pos = data.len() - min_eocd;
    loop {
        if u32_at(data, pos)? == EOCD_SIG {
            let comment_len = u16_at(data, pos + 20)? as usize;
            if pos + min_eocd + comment_len == data.len() {
                eocd = Some(pos);
                break;
            }
        }
        if pos <= search_start {
            break;
        }
        pos -= 1;
    }
    let eocd = eocd.ok_or_else(|| ManagerError::Manifest("找不到 zip 结束目录".into()))?;
    let total_entries = u16_at(data, eocd + 10)? as usize;
    let cd_size = u32_at(data, eocd + 12)? as usize;
    let cd_offset = u32_at(data, eocd + 16)? as usize;
    if total_entries == 0xFFFF || cd_size == usize::MAX || cd_offset == u32::MAX as usize {
        return Err(ManagerError::Manifest("暂不支持 zip64 插件包".into()));
    }
    if total_entries > MAX_ZIP_FILES {
        return Err(ManagerError::Manifest(format!(
            "zip 插件包文件数超过上限 {MAX_ZIP_FILES}"
        )));
    }
    if cd_offset
        .checked_add(cd_size)
        .is_none_or(|end| end > data.len())
    {
        return Err(ManagerError::Manifest("zip 中央目录越界".into()));
    }
    let mut entries = Vec::with_capacity(total_entries);
    let mut cursor = cd_offset;
    for _ in 0..total_entries {
        if u32_at(data, cursor)? != CENTRAL_SIG {
            return Err(ManagerError::Manifest("zip 中央目录签名无效".into()));
        }
        let method = u16_at(data, cursor + 10)?;
        let compressed_size = u32_at(data, cursor + 20)? as usize;
        let uncompressed_size = u32_at(data, cursor + 24)? as usize;
        let name_len = u16_at(data, cursor + 28)? as usize;
        let extra_len = u16_at(data, cursor + 30)? as usize;
        let comment_len = u16_at(data, cursor + 32)? as usize;
        let external_attrs = u32_at(data, cursor + 38)?;
        let local_offset = u32_at(data, cursor + 42)? as usize;
        let name_start = cursor + 46;
        let name_bytes = data
            .get(name_start..name_start + name_len)
            .ok_or_else(|| ManagerError::Manifest("zip 条目名称越界".into()))?;
        let name = String::from_utf8_lossy(name_bytes).into_owned();
        if (external_attrs >> 16) & 0o170000 == 0o120000 {
            return Err(ManagerError::Manifest(format!(
                "zip 条目不能是符号链接：{name}"
            )));
        }
        if compressed_size > MAX_ZIP_ENTRY_BYTES || uncompressed_size > MAX_ZIP_ENTRY_BYTES {
            return Err(ManagerError::Manifest(format!(
                "zip 条目超过单文件上限 {} MB：{name}",
                MAX_ZIP_ENTRY_BYTES / (1024 * 1024)
            )));
        }
        if compressed_size == 0xFFFF_FFFF
            || uncompressed_size == 0xFFFF_FFFF
            || local_offset == 0xFFFF_FFFF
        {
            return Err(ManagerError::Manifest("暂不支持 zip64 插件包".into()));
        }
        entries.push(ZipEntry {
            name,
            method,
            compressed_size,
            uncompressed_size,
            local_offset,
        });
        cursor = name_start
            .checked_add(name_len)
            .and_then(|v| v.checked_add(extra_len))
            .and_then(|v| v.checked_add(comment_len))
            .ok_or_else(|| ManagerError::Manifest("zip 中央目录项越界".into()))?;
        if cursor > data.len() {
            return Err(ManagerError::Manifest("zip 中央目录项越界".into()));
        }
    }
    Ok(entries)
}

fn read_entry_data(data: &[u8], entry: &ZipEntry) -> Result<Vec<u8>, ManagerError> {
    let off = entry.local_offset;
    if u32_at(data, off)? != LOCAL_SIG {
        return Err(ManagerError::Manifest(format!(
            "zip 本地文件头签名无效：{}",
            entry.name
        )));
    }
    let name_len = u16_at(data, off + 26)? as usize;
    let extra_len = u16_at(data, off + 28)? as usize;
    let start = off
        .checked_add(30 + name_len + extra_len)
        .ok_or_else(|| ManagerError::Manifest("zip 本地文件头越界".into()))?;
    let end = start
        .checked_add(entry.compressed_size)
        .ok_or_else(|| ManagerError::Manifest("zip 条目数据越界".into()))?;
    let compressed = data
        .get(start..end)
        .ok_or_else(|| ManagerError::Manifest("zip 条目数据越界".into()))?;
    let out = match entry.method {
        0 => compressed.to_vec(),
        8 => {
            let mut decoder = flate2::read::DeflateDecoder::new(compressed);
            let mut out = Vec::with_capacity(entry.uncompressed_size.min(64 * 1024));
            let limit = (entry.uncompressed_size as u64).min(MAX_ZIP_ENTRY_BYTES as u64);
            decoder
                .by_ref()
                .take(limit + 1)
                .read_to_end(&mut out)
                .map_err(|err| ManagerError::Manifest(format!("解压 zip 条目失败：{err}")))?;
            if out.len() > limit as usize {
                return Err(ManagerError::Manifest(format!(
                    "zip 条目解压后超过声明大小：{}",
                    entry.name
                )));
            }
            out
        }
        other => {
            return Err(ManagerError::Manifest(format!(
                "不支持的 zip 压缩方式 {other}（仅支持 stored / deflate）"
            )));
        }
    };
    if out.len() != entry.uncompressed_size {
        return Err(ManagerError::Manifest(format!(
            "zip 条目大小与声明不一致：{}",
            entry.name
        )));
    }
    Ok(out)
}

/// 把 zip 解压到 `dest`；`dest` 必须不存在或为空目录，由调用方负责清理。
pub fn extract_zip(zip_bytes: &[u8], dest: &Path) -> Result<(), ManagerError> {
    let entries = read_entries(zip_bytes)?;
    fs::create_dir_all(dest)
        .map_err(|err| ManagerError::Io(format!("创建插件暂存目录失败：{err}")))?;
    let mut seen = std::collections::HashSet::new();
    let mut total = 0usize;
    for entry in &entries {
        let Some(rel) = sanitize_entry_path(&entry.name)? else {
            continue;
        };
        if !seen.insert(rel.clone()) {
            return Err(ManagerError::Manifest(format!(
                "zip 包含重复条目：{}",
                entry.name
            )));
        }
        let content = read_entry_data(zip_bytes, entry)?;
        total = total
            .checked_add(content.len())
            .ok_or_else(|| ManagerError::Manifest("zip 解压总大小溢出".into()))?;
        if total > MAX_ZIP_TOTAL_BYTES {
            return Err(ManagerError::Manifest(format!(
                "zip 解压后总大小超过 {} MB",
                MAX_ZIP_TOTAL_BYTES / (1024 * 1024)
            )));
        }
        let path = dest.join(&rel);
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)
                .map_err(|err| ManagerError::Io(format!("创建插件目录失败：{err}")))?;
        }
        fs::write(&path, &content)
            .map_err(|err| ManagerError::Io(format!("写入插件文件失败：{err}")))?;
    }
    Ok(())
}

/// 在解压目录中定位包含 `manifest.json` 的包根（支持 zip 内单层包装目录）。
pub fn locate_package_root(extracted: &Path) -> Result<PathBuf, ManagerError> {
    if extracted.join("manifest.json").is_file() {
        return Ok(extracted.to_path_buf());
    }
    let mut dirs = Vec::new();
    let rd = fs::read_dir(extracted)
        .map_err(|err| ManagerError::Io(format!("读取插件暂存目录失败：{err}")))?;
    for ent in rd.flatten() {
        let path = ent.path();
        if path.is_dir() {
            dirs.push(path);
        }
    }
    if dirs.len() == 1 && dirs[0].join("manifest.json").is_file() {
        return Ok(dirs.remove(0));
    }
    Err(ManagerError::Manifest(
        "zip 插件包根目录缺少 manifest.json".into(),
    ))
}

/// 规范化路径检查：拒绝任何会逃出根目录的组件（供测试与防御性断言）。
#[allow(dead_code)]
pub fn is_safe_relative(path: &Path) -> bool {
    path.components().all(|c| matches!(c, Component::Normal(_)))
}

#[cfg(test)]
mod tests {
    use super::*;
    use flate2::Compression;
    use flate2::write::DeflateEncoder;
    use std::io::Write;

    fn make_zip(entries: &[(&str, &[u8], bool)]) -> Vec<u8> {
        let mut out = Vec::new();
        let mut central = Vec::new();
        for (name, content, deflate) in entries {
            let local_offset = out.len() as u32;
            let (method, data): (u16, Vec<u8>) = if *deflate {
                let mut enc = DeflateEncoder::new(Vec::new(), Compression::default());
                enc.write_all(content).unwrap();
                (8, enc.finish().unwrap())
            } else {
                (0, content.to_vec())
            };
            let name_bytes = name.as_bytes();
            out.extend_from_slice(&LOCAL_SIG.to_le_bytes());
            out.extend_from_slice(&20u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&method.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(&0u32.to_le_bytes());
            out.extend_from_slice(&(data.len() as u32).to_le_bytes());
            out.extend_from_slice(&(content.len() as u32).to_le_bytes());
            out.extend_from_slice(&(name_bytes.len() as u16).to_le_bytes());
            out.extend_from_slice(&0u16.to_le_bytes());
            out.extend_from_slice(name_bytes);
            out.extend_from_slice(&data);

            central.extend_from_slice(&CENTRAL_SIG.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&20u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&method.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&(data.len() as u32).to_le_bytes());
            central.extend_from_slice(&(content.len() as u32).to_le_bytes());
            central.extend_from_slice(&(name_bytes.len() as u16).to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u16.to_le_bytes());
            central.extend_from_slice(&0u32.to_le_bytes());
            central.extend_from_slice(&local_offset.to_le_bytes());
            central.extend_from_slice(name_bytes);
        }
        let cd_offset = out.len() as u32;
        let cd_size = central.len() as u32;
        out.extend_from_slice(&central);
        out.extend_from_slice(&EOCD_SIG.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
        out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
        out.extend_from_slice(&cd_size.to_le_bytes());
        out.extend_from_slice(&cd_offset.to_le_bytes());
        out.extend_from_slice(&0u16.to_le_bytes());
        out
    }

    fn temp_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-zip-{name}-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn extracts_stored_and_deflated_entries() {
        let dir = temp_dir("ok");
        let zip = make_zip(&[
            ("pkg/manifest.json", br#"{"id":"demo"}"#, false),
            (
                "pkg/main.mjs",
                b"export default {}; // hello hello hello",
                true,
            ),
        ]);
        extract_zip(&zip, &dir).unwrap();
        let root = locate_package_root(&dir).unwrap();
        assert_eq!(root, dir.join("pkg"));
        assert_eq!(
            fs::read_to_string(root.join("main.mjs")).unwrap(),
            "export default {}; // hello hello hello"
        );
        let _ = fs::remove_dir_all(dir);
    }

    #[test]
    fn rejects_traversal_absolute_and_duplicate_paths() {
        assert!(sanitize_entry_path("../evil.mjs").is_err());
        assert!(sanitize_entry_path("a/../../evil.mjs").is_err());
        assert!(sanitize_entry_path("/abs.mjs").is_err());
        assert!(sanitize_entry_path("C:/evil.mjs").is_err());
        assert_eq!(
            sanitize_entry_path("a/b.mjs").unwrap(),
            Some(PathBuf::from("a/b.mjs"))
        );

        let dir = temp_dir("bad");
        let zip = make_zip(&[("../evil.mjs", b"x", false)]);
        assert!(extract_zip(&zip, &dir).is_err());

        let dir2 = temp_dir("dup");
        let zip = make_zip(&[("a.mjs", b"1", false), ("a.mjs", b"2", false)]);
        assert!(extract_zip(&zip, &dir2).is_err());
        let _ = fs::remove_dir_all(dir);
        let _ = fs::remove_dir_all(dir2);
    }

    #[test]
    fn rejects_missing_and_corrupt_archives() {
        let dir = temp_dir("corrupt");
        assert!(extract_zip(b"not a zip", &dir).is_err());
        let zip = make_zip(&[("readme.txt", b"hello", false)]);
        extract_zip(&zip, &dir).unwrap();
        assert!(locate_package_root(&dir).is_err());
        let _ = fs::remove_dir_all(dir);
    }
}
