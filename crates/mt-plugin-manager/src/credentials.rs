//! 插件凭据的平台加密存储。
//!
//! - Windows 使用 DPAPI（当前用户 + 上下文熵绑定插件 ID/键）；
//! - 非 Windows 默认使用本地随机密钥 + AES-256-GCM（Android 侧由 JNI 注入
//!   Android Keystore 保护器替换默认实现）；
//! - 旧版明文 `credentials.json` 仍可读取，下一次写入时自动升级为加密格式。

use std::fs;
use std::path::Path;
use std::sync::Arc;

use serde_json::{Map, Value};

use crate::registry::write_atomic;

#[derive(Debug, Clone)]
pub struct CredentialError(pub String);

impl CredentialError {
    pub fn new(message: impl Into<String>) -> Self {
        Self(message.into())
    }
}

impl std::fmt::Display for CredentialError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

/// 凭据保护器：由平台或宿主注入，负责把单个键对应的值加密成不透明字节。
pub trait CredentialProtector: Send + Sync {
    fn protect(&self, context: &str, plaintext: &[u8]) -> Result<Vec<u8>, String>;
    fn unprotect(&self, context: &str, ciphertext: &[u8]) -> Result<Vec<u8>, String>;
}

fn context_entropy(context: &str) -> Vec<u8> {
    let mut out = Vec::with_capacity(12 + context.len());
    out.extend_from_slice(b"myt-cred-v1:");
    out.extend_from_slice(context.as_bytes());
    out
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

const CRED_FORMAT: &str = "myt-cred-v1";

fn read_entries_raw(path: &Path) -> Result<(bool, Map<String, Value>), String> {
    if !path.exists() {
        return Ok((true, Map::new()));
    }
    let raw = fs::read_to_string(path).map_err(|err| format!("读取插件凭据失败：{err}"))?;
    let value: Value = serde_json::from_str(&raw).map_err(|err| format!("插件凭据损坏：{err}"))?;
    let Value::Object(mut obj) = value else {
        return Err("插件凭据不是对象".into());
    };
    match obj
        .remove("format")
        .and_then(|v| v.as_str().map(str::to_string))
    {
        Some(f) if f == CRED_FORMAT => {
            let entries = obj
                .remove("entries")
                .and_then(|v| v.as_object().cloned())
                .unwrap_or_default();
            Ok((true, entries))
        }
        _ => Ok((false, obj)),
    }
}

/// 读取并解密插件凭据；兼容旧版明文文件。
pub fn read_credentials(
    path: &Path,
    plugin_id: &str,
    protector: &dyn CredentialProtector,
) -> Result<Map<String, Value>, CredentialError> {
    let (encrypted, entries) = read_entries_raw(path).map_err(CredentialError::new)?;
    if !encrypted {
        return Ok(entries);
    }
    let mut out = Map::new();
    for (key, value) in entries {
        let Some(encoded) = value.as_str() else {
            return Err(CredentialError::new(format!("凭据条目格式无效：{key}")));
        };
        let cipher_bytes = hex_decode(encoded).map_err(CredentialError::new)?;
        let context = format!("{plugin_id}:{key}");
        let plain = protector
            .unprotect(&context, &cipher_bytes)
            .map_err(|err| CredentialError::new(format!("解密凭据失败：{err}")))?;
        let parsed: Value = serde_json::from_slice(&plain)
            .map_err(|err| CredentialError::new(format!("凭据内容损坏：{err}")))?;
        out.insert(key, parsed);
    }
    Ok(out)
}

/// 加密并原子写入插件凭据。
pub fn write_credentials(
    path: &Path,
    plugin_id: &str,
    map: &Map<String, Value>,
    protector: &dyn CredentialProtector,
) -> Result<(), CredentialError> {
    let mut entries = Map::new();
    for (key, value) in map {
        let plain = serde_json::to_vec(value)
            .map_err(|err| CredentialError::new(format!("序列化凭据失败：{err}")))?;
        let context = format!("{plugin_id}:{key}");
        let cipher = protector
            .protect(&context, &plain)
            .map_err(|err| CredentialError::new(format!("加密凭据失败：{err}")))?;
        entries.insert(key.clone(), Value::String(hex_encode(&cipher)));
    }
    let doc = serde_json::json!({
        "format": CRED_FORMAT,
        "entries": Value::Object(entries),
    });
    let raw = serde_json::to_vec_pretty(&doc)
        .map_err(|err| CredentialError::new(format!("序列化凭据失败：{err}")))?;
    write_atomic(path, &raw).map_err(|err| CredentialError::new(err.to_string()))
}

#[cfg(windows)]
mod platform {
    use std::ffi::c_void;
    use std::sync::Arc;

    use super::CredentialProtector;

    #[repr(C)]
    struct DataBlob {
        cb_data: u32,
        pb_data: *mut u8,
    }

    #[link(name = "crypt32")]
    unsafe extern "system" {
        fn CryptProtectData(
            data_in: *const DataBlob,
            description: *const u16,
            optional_entropy: *const DataBlob,
            reserved: *mut c_void,
            prompt: *const c_void,
            flags: u32,
            data_out: *mut DataBlob,
        ) -> i32;
        fn CryptUnprotectData(
            data_in: *const DataBlob,
            description: *mut *mut u16,
            optional_entropy: *const DataBlob,
            reserved: *mut c_void,
            prompt: *const c_void,
            flags: u32,
            data_out: *mut DataBlob,
        ) -> i32;
    }

    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn LocalFree(ptr: *mut c_void) -> *mut c_void;
    }

    const CRYPTPROTECT_UI_FORBIDDEN: u32 = 0x1;

    fn blob_for(bytes: &[u8]) -> DataBlob {
        DataBlob {
            cb_data: bytes.len() as u32,
            pb_data: bytes.as_ptr() as *mut u8,
        }
    }

    fn take_blob(blob: DataBlob) -> Vec<u8> {
        if blob.pb_data.is_null() || blob.cb_data == 0 {
            return Vec::new();
        }
        // SAFETY: 非空指针与长度由 DPAPI 返回的 DataBlob 提供，且只读复制为 Vec 后再释放。
        let out =
            unsafe { std::slice::from_raw_parts(blob.pb_data, blob.cb_data as usize) }.to_vec();
        // SAFETY: blob.pb_data 由 CryptProtectData/CryptUnprotectData 分配的 LocalAlloc 内存，交给 LocalFree 释放一次。
        unsafe {
            LocalFree(blob.pb_data as *mut c_void);
        }
        out
    }

    /// Windows DPAPI 保护器（当前用户作用域 + 上下文熵）。
    pub struct DpapiProtector;

    impl CredentialProtector for DpapiProtector {
        fn protect(&self, context: &str, plaintext: &[u8]) -> Result<Vec<u8>, String> {
            let entropy = super::context_entropy(context);
            let in_blob = blob_for(plaintext);
            let entropy_blob = blob_for(&entropy);
            let mut out = DataBlob {
                cb_data: 0,
                pb_data: std::ptr::null_mut(),
            };
            // SAFETY: in_blob/entropy_blob 指向当前栈上的有效缓冲区，out 为可写的空 DataBlob。
            let ok = unsafe {
                CryptProtectData(
                    &in_blob,
                    std::ptr::null(),
                    &entropy_blob,
                    std::ptr::null_mut(),
                    std::ptr::null(),
                    CRYPTPROTECT_UI_FORBIDDEN,
                    &mut out,
                )
            };
            if ok == 0 {
                return Err(format!(
                    "CryptProtectData 失败：{}",
                    std::io::Error::last_os_error()
                ));
            }
            Ok(take_blob(out))
        }

        fn unprotect(&self, context: &str, ciphertext: &[u8]) -> Result<Vec<u8>, String> {
            let entropy = super::context_entropy(context);
            let in_blob = blob_for(ciphertext);
            let entropy_blob = blob_for(&entropy);
            let mut out = DataBlob {
                cb_data: 0,
                pb_data: std::ptr::null_mut(),
            };
            // SAFETY: in_blob/entropy_blob 指向当前栈上的有效缓冲区，out 为可写的空 DataBlob。
            let ok = unsafe {
                CryptUnprotectData(
                    &in_blob,
                    std::ptr::null_mut(),
                    &entropy_blob,
                    std::ptr::null_mut(),
                    std::ptr::null(),
                    CRYPTPROTECT_UI_FORBIDDEN,
                    &mut out,
                )
            };
            if ok == 0 {
                return Err(format!(
                    "CryptUnprotectData 失败：{}",
                    std::io::Error::last_os_error()
                ));
            }
            Ok(take_blob(out))
        }
    }

    pub fn default_protector() -> Arc<dyn CredentialProtector> {
        Arc::new(DpapiProtector)
    }
}

#[cfg(not(windows))]
mod platform {
    use std::fs;
    use std::path::PathBuf;
    use std::sync::{Arc, Mutex, OnceLock};

    use ring::aead::{AES_256_GCM, Aad, LessSafeKey, Nonce, UnboundKey};
    use ring::rand::{SecureRandom, SystemRandom};

    use super::CredentialProtector;

    // state-ok: 串行化本机密钥扫描，避免并发访问系统凭据存储。
    static KEY_SCANS: OnceLock<Mutex<()>> = OnceLock::new();

    /// 非 Windows 默认保护器：本地随机 256 位密钥 + AES-256-GCM。
    /// 密钥文件由主程序数据目录持有；Android 侧应注入 Keystore 保护器替换。
    pub struct LocalKeyProtector {
        key_path: PathBuf,
    }

    impl LocalKeyProtector {
        pub fn new(key_path: PathBuf) -> Self {
            Self { key_path }
        }

        fn load_or_create_key(&self) -> Result<[u8; 32], String> {
            let _guard = KEY_SCANS
                .get_or_init(|| Mutex::new(()))
                .lock()
                .map_err(|_| "凭据密钥锁异常".to_string())?;
            if self.key_path.exists() {
                let raw = fs::read_to_string(&self.key_path)
                    .map_err(|err| format!("读取凭据密钥失败：{err}"))?;
                let bytes = super::hex_decode(raw.trim())?;
                return bytes.try_into().map_err(|_| "凭据密钥长度无效".to_string());
            }
            let mut key = [0u8; 32];
            SystemRandom::new()
                .fill(&mut key)
                .map_err(|_| "生成凭据密钥失败".to_string())?;
            if let Some(parent) = self.key_path.parent() {
                fs::create_dir_all(parent).map_err(|err| format!("创建凭据密钥目录失败：{err}"))?;
            }
            write_private_file(&self.key_path, super::hex_encode(&key).as_bytes())?;
            Ok(key)
        }
    }

    fn write_private_file(path: &std::path::Path, bytes: &[u8]) -> Result<(), String> {
        use std::io::Write;
        let mut options = fs::OpenOptions::new();
        options.write(true).create_new(true);
        #[cfg(unix)]
        {
            use std::os::unix::fs::OpenOptionsExt;
            options.mode(0o600);
        }
        let mut file = options
            .open(path)
            .map_err(|err| format!("写入凭据密钥失败：{err}"))?;
        file.write_all(bytes)
            .map_err(|err| format!("写入凭据密钥失败：{err}"))?;
        Ok(())
    }

    impl CredentialProtector for LocalKeyProtector {
        fn protect(&self, context: &str, plaintext: &[u8]) -> Result<Vec<u8>, String> {
            let key_bytes = self.load_or_create_key()?;
            let key = LessSafeKey::new(
                UnboundKey::new(&AES_256_GCM, &key_bytes)
                    .map_err(|_| "初始化凭据密钥失败".to_string())?,
            );
            let mut nonce_bytes = [0u8; 12];
            SystemRandom::new()
                .fill(&mut nonce_bytes)
                .map_err(|_| "生成凭据随机数失败".to_string())?;
            let nonce = Nonce::assume_unique_for_key(nonce_bytes);
            let mut in_out = plaintext.to_vec();
            key.seal_in_place_append_tag(nonce, Aad::from(context.as_bytes()), &mut in_out)
                .map_err(|_| "加密凭据失败".to_string())?;
            let mut out = nonce_bytes.to_vec();
            out.extend_from_slice(&in_out);
            Ok(out)
        }

        fn unprotect(&self, context: &str, ciphertext: &[u8]) -> Result<Vec<u8>, String> {
            if ciphertext.len() < 12 + 16 {
                return Err("凭据密文过短".into());
            }
            let key_bytes = self.load_or_create_key()?;
            let key = LessSafeKey::new(
                UnboundKey::new(&AES_256_GCM, &key_bytes)
                    .map_err(|_| "初始化凭据密钥失败".to_string())?,
            );
            let (nonce_bytes, body) = ciphertext.split_at(12);
            let nonce = Nonce::try_assume_unique_for_key(nonce_bytes)
                .map_err(|_| "凭据随机数无效".to_string())?;
            let mut in_out = body.to_vec();
            let plain = key
                .open_in_place(nonce, Aad::from(context.as_bytes()), &mut in_out)
                .map_err(|_| "解密凭据失败".to_string())?;
            Ok(plain.to_vec())
        }
    }

    pub fn default_protector(data_dir: &std::path::Path) -> Arc<dyn CredentialProtector> {
        Arc::new(LocalKeyProtector::new(data_dir.join(".credential-key")))
    }
}

#[cfg(windows)]
pub fn default_protector(_data_dir: &Path) -> Arc<dyn CredentialProtector> {
    platform::default_protector()
}

#[cfg(not(windows))]
pub fn default_protector(data_dir: &Path) -> Arc<dyn CredentialProtector> {
    platform::default_protector(data_dir)
}

/// 明文保护器仅用于测试或显式禁用加密的场景。
pub struct PlainProtector;

impl CredentialProtector for PlainProtector {
    fn protect(&self, _context: &str, plaintext: &[u8]) -> Result<Vec<u8>, String> {
        Ok(plaintext.to_vec())
    }
    fn unprotect(&self, _context: &str, ciphertext: &[u8]) -> Result<Vec<u8>, String> {
        Ok(ciphertext.to_vec())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    use std::path::PathBuf;

    fn test_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "mt-plugin-cred-{name}-{}-{}",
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
    fn default_protector_encrypts_and_roundtrips() {
        let dir = test_dir("dpapi");
        let protector = default_protector(&dir);
        let cipher = protector
            .protect("com.example:pkg:token", b"secret-token")
            .unwrap();
        assert_ne!(cipher, b"secret-token");
        assert_eq!(
            protector
                .unprotect("com.example:pkg:token", &cipher)
                .unwrap(),
            b"secret-token"
        );
        assert!(protector.unprotect("other:token", &cipher).is_err());
        let _ = fs::remove_dir_all(dir);
    }

    #[test]
    fn write_encrypts_file_and_read_compat_plaintext() {
        let dir = test_dir("store");
        let protector = default_protector(&dir);
        let path = dir.join("credentials.json");
        let mut map = Map::new();
        map.insert("apiKey".into(), json!("super-secret"));
        write_credentials(&path, "com.example.p", &map, protector.as_ref()).unwrap();
        let raw = fs::read_to_string(&path).unwrap();
        assert!(!raw.contains("super-secret"));
        assert!(raw.contains("myt-cred-v1"));
        let read = read_credentials(&path, "com.example.p", protector.as_ref()).unwrap();
        assert_eq!(read.get("apiKey"), Some(&json!("super-secret")));

        let legacy = dir.join("legacy.json");
        fs::write(&legacy, r#"{"token":"plain-old"}"#).unwrap();
        let read_legacy = read_credentials(&legacy, "com.example.p", protector.as_ref()).unwrap();
        assert_eq!(read_legacy.get("token"), Some(&json!("plain-old")));
        assert!(read_credentials(&path, "com.example.other", protector.as_ref()).is_err());
        let _ = fs::remove_dir_all(dir);
    }
}
