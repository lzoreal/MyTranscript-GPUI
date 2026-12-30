//! 插件包可选签名校验。
//!
//! 包根目录的 `signature.json` 描述发布者 Ed25519 公钥与签名：
//! `{ "algorithm": "ed25519", "keyId": "publisher", "publicKey": "<64 hex>", "signature": "<128 hex>" }`。
//! 签名消息是包内除 `signature.json` 外全部文件按相对路径排序后的 SHA-256 摘要；
//! 摘要输入为每个文件的 `path + NUL + length(u64 BE) + bytes + NUL`，路径统一使用 `/`。

use std::fs;
use std::path::{Path, PathBuf};

use ring::digest;
use ring::signature::{ED25519, UnparsedPublicKey};
use serde::Deserialize;

use crate::error::ManagerError;

const SIGNATURE_FILE: &str = "signature.json";
const MAX_SIGNATURE_FILES: usize = 200;
const MAX_SIGNATURE_BYTES: u64 = 16 * 1024 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum SignatureStatus {
    Unsigned,
    Trusted { key_id: String, public_key: String },
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SignatureFile {
    algorithm: String,
    #[serde(default)]
    key_id: String,
    public_key: String,
    signature: String,
}

/// 规范化并校验 Ed25519 公钥（64 位十六进制，返回小写、无 0x 前缀）。
pub fn normalize_public_key(input: &str) -> Result<String, ManagerError> {
    let bytes = decode_hex(input, 32, "publicKey")?;
    Ok(encode_hex(&bytes))
}

/// 校验插件目录的签名；`require` 为 true 时未签名包直接拒绝。
pub fn verify_plugin_package(
    dir: &Path,
    trusted_public_keys: &[String],
    require: bool,
) -> Result<SignatureStatus, ManagerError> {
    let signature_path = dir.join(SIGNATURE_FILE);
    if !signature_path.is_file() {
        if require {
            return Err(ManagerError::Manifest(
                "插件包未签名，当前策略要求签名后才能安装".into(),
            ));
        }
        return Ok(SignatureStatus::Unsigned);
    }
    let raw = fs::read_to_string(&signature_path)
        .map_err(|err| ManagerError::Manifest(format!("读取 signature.json 失败：{err}")))?;
    let parsed: SignatureFile = serde_json::from_str(&raw)
        .map_err(|err| ManagerError::Manifest(format!("signature.json 格式无效：{err}")))?;
    if parsed.algorithm != "ed25519" {
        return Err(ManagerError::Manifest(format!(
            "不支持的插件签名算法：{}",
            parsed.algorithm
        )));
    }
    let public_key = decode_hex(&parsed.public_key, 32, "publicKey")?;
    let signature = decode_hex(&parsed.signature, 64, "signature")?;
    let public_hex = encode_hex(&public_key);
    let trusted = trusted_public_keys.iter().any(|key| {
        let key = key.trim().trim_start_matches("0x");
        key.eq_ignore_ascii_case(&parsed.public_key.trim().trim_start_matches("0x"))
            || key.eq_ignore_ascii_case(&public_hex)
    });
    if !trusted {
        return Err(ManagerError::Manifest(
            "插件签名公钥不在宿主受信列表中".into(),
        ));
    }
    let digest = package_digest(dir)?;
    UnparsedPublicKey::new(&ED25519, &public_key)
        .verify(digest.as_ref(), &signature)
        .map_err(|_| ManagerError::Manifest("插件签名校验失败：文件内容已被修改".into()))?;
    Ok(SignatureStatus::Trusted {
        key_id: parsed.key_id,
        public_key: public_hex,
    })
}

fn package_digest(dir: &Path) -> Result<digest::Digest, ManagerError> {
    let mut files = Vec::new();
    let mut total_bytes = 0u64;
    collect_files(dir, dir, &mut files, &mut total_bytes)?;
    files.sort_by(|a, b| a.0.cmp(&b.0));
    let mut ctx = digest::Context::new(&digest::SHA256);
    for (relative, path, size) in files {
        ctx.update(relative.as_bytes());
        ctx.update(&[0]);
        ctx.update(&size.to_be_bytes());
        let bytes = fs::read(&path)
            .map_err(|err| ManagerError::Io(format!("读取签名文件 {relative} 失败：{err}")))?;
        if bytes.len() as u64 != size {
            return Err(ManagerError::Manifest(format!(
                "签名过程中文件发生变化：{relative}"
            )));
        }
        ctx.update(&bytes);
        ctx.update(&[0]);
    }
    Ok(ctx.finish())
}

fn collect_files(
    current: &Path,
    root: &Path,
    out: &mut Vec<(String, PathBuf, u64)>,
    total_bytes: &mut u64,
) -> Result<(), ManagerError> {
    let mut entries: Vec<_> = fs::read_dir(current)
        .map_err(|err| ManagerError::Io(format!("读取插件目录失败：{err}")))?
        .collect::<Result<Vec<_>, _>>()
        .map_err(|err| ManagerError::Io(format!("遍历插件目录失败：{err}")))?;
    entries.sort_by_key(|entry| entry.file_name());
    for entry in entries {
        let path = entry.path();
        let meta = fs::symlink_metadata(&path)
            .map_err(|err| ManagerError::Io(format!("读取插件文件信息失败：{err}")))?;
        if meta.file_type().is_symlink() {
            return Err(ManagerError::Manifest(
                "插件包不能包含符号链接".into(),
            ));
        }
        let relative = path
            .strip_prefix(root)
            .map_err(|_| ManagerError::Manifest("插件包路径异常".into()))?
            .to_string_lossy()
            .replace('\\', "/");
        if meta.is_dir() {
            collect_files(&path, root, out, total_bytes)?;
            continue;
        }
        if !meta.is_file() || relative == SIGNATURE_FILE {
            continue;
        }
        if out.len() >= MAX_SIGNATURE_FILES {
            return Err(ManagerError::Manifest(format!(
                "插件包文件数超过 {MAX_SIGNATURE_FILES}"
            )));
        }
        *total_bytes = total_bytes.saturating_add(meta.len());
        if *total_bytes > MAX_SIGNATURE_BYTES {
            return Err(ManagerError::Manifest(format!(
                "插件包总大小超过 {} MB",
                MAX_SIGNATURE_BYTES / (1024 * 1024)
            )));
        }
        out.push((relative, path, meta.len()));
    }
    Ok(())
}

fn decode_hex(input: &str, expected_bytes: usize, field: &str) -> Result<Vec<u8>, ManagerError> {
    let text = input.trim().trim_start_matches("0x");
    if text.len() != expected_bytes * 2 {
        return Err(ManagerError::Manifest(format!(
            "签名字段 {field} 长度无效"
        )));
    }
    let mut out = Vec::with_capacity(expected_bytes);
    let bytes = text.as_bytes();
    for chunk in bytes.chunks_exact(2) {
        let hi = hex_nibble(chunk[0])?;
        let lo = hex_nibble(chunk[1])?;
        out.push((hi << 4) | lo);
    }
    Ok(out)
}

fn hex_nibble(byte: u8) -> Result<u8, ManagerError> {
    match byte {
        b'0'..=b'9' => Ok(byte - b'0'),
        b'a'..=b'f' => Ok(byte - b'a' + 10),
        b'A'..=b'F' => Ok(byte - b'A' + 10),
        _ => Err(ManagerError::Manifest("签名十六进制字段无效".into())),
    }
}

pub fn encode_hex(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for byte in bytes {
        out.push_str(&format!("{byte:02x}"));
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use ring::rand::SystemRandom;
    use ring::signature::{Ed25519KeyPair, KeyPair};

    fn test_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-signature-{name}-{}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn write_signature(dir: &Path, keypair: &Ed25519KeyPair, key_id: &str) {
        let digest = package_digest(dir).unwrap();
        let signature = keypair.sign(digest.as_ref());
        let body = serde_json::json!({
            "algorithm": "ed25519",
            "keyId": key_id,
            "publicKey": encode_hex(keypair.public_key().as_ref()),
            "signature": encode_hex(signature.as_ref()),
        });
        fs::write(dir.join(SIGNATURE_FILE), body.to_string()).unwrap();
    }

    fn keypair() -> Ed25519KeyPair {
        let rng = SystemRandom::new();
        let pkcs8 = Ed25519KeyPair::generate_pkcs8(&rng).unwrap();
        Ed25519KeyPair::from_pkcs8(pkcs8.as_ref()).unwrap()
    }

    #[test]
    fn verifies_trusted_signature_and_rejects_tampering() {
        let dir = test_dir("valid");
        fs::write(dir.join("manifest.json"), "{\"name\":\"demo\"}").unwrap();
        fs::create_dir_all(dir.join("src")).unwrap();
        fs::write(dir.join("src").join("index.js"), "export default {}").unwrap();
        let pair = keypair();
        write_signature(&dir, &pair, "publisher");
        let public_key = encode_hex(pair.public_key().as_ref());
        let status =
            verify_plugin_package(&dir, std::slice::from_ref(&public_key), true).unwrap();
        assert_eq!(
            status,
            SignatureStatus::Trusted {
                key_id: "publisher".into(),
                public_key: public_key.clone(),
            }
        );
        fs::write(dir.join("src").join("index.js"), "export default { hacked: true }").unwrap();
        let tampered = verify_plugin_package(&dir, &[public_key], true)
            .expect_err("tampered package must fail");
        assert!(tampered.to_string().contains("签名校验失败"));
        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn rejects_untrusted_key_and_unsigned_policy() {
        let dir = test_dir("untrusted");
        fs::write(dir.join("manifest.json"), "{}").unwrap();
        let pair = keypair();
        write_signature(&dir, &pair, "unknown");
        let err = verify_plugin_package(&dir, &[], true).expect_err("untrusted rejected");
        assert!(err.to_string().contains("受信列表"));
        let _ = fs::remove_dir_all(&dir);

        let unsigned = test_dir("unsigned");
        fs::write(unsigned.join("manifest.json"), "{}").unwrap();
        let err = verify_plugin_package(&unsigned, &[], true).expect_err("unsigned rejected");
        assert!(err.to_string().contains("未签名"));
        assert_eq!(
            verify_plugin_package(&unsigned, &[], false).unwrap(),
            SignatureStatus::Unsigned
        );
        let _ = fs::remove_dir_all(&unsigned);
    }
}